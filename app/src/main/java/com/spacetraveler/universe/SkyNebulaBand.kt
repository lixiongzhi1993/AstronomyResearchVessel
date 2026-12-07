package com.spacetraveler.universe

import kotlin.math.exp

/**
 * 星云**能长在哪**：跟着星系自己的盘面与核球方向走，而不是按天图的 `v` 值均匀撒。
 *
 * ## 为什么不能按 `v`（2026-12-06 审查）
 *
 * 旧实现用的是 `planeBias(v) = f(|v − 0.5|)`，即"天图的水平中线 = 银道面"。
 * 这条假设只对**我们自己烘的程序化天图**成立：那张图以 `u = 0.5` 为银心、
 * `v = 0.5` 为银道面（`GalaxySkyTexture` 的积分就是按银经银纬采样）。
 *
 * 但窗外那张**母星系贴图**（`stars/home_galaxy_equirect_*.jpg`）不是这个坐标系：
 * 它由 `tools/sky/bake_home_sky.py` 对齐到**换天前那张 ESO 全景照片的朝向**，
 * 而那张照片是**赤道系**（RA/Dec）的 —— 银河带在图上是一条**斜穿整张图的窄带**。
 * 2026-12-06 实测（2K 档）：把每个像素的亮度按"到下面这条大圆的角度"分箱，
 * 峰值落在 0 附近（0.178），而沿天图水平中线分箱只有 0.06 的平缓起伏 ——
 * 也就是说按 `v` 撒云会把星云铺在**没有银河带的地方**，肉眼一眼看出"云和带不属于同一个星系"。
 *
 * ## 怎么定这个坐标系（量出来，不猜）
 *
 * 一个等距柱面图里的"盘面"由两个方向锁定：
 *
 * | 参数 | 含义 | 怎么量 |
 * | --- | --- | --- |
 * | [pole] | 盘面法向（银河极） | 取最亮的 3% 像素做方向向量的 PCA，最小方差方向就是这条带所在大圆的法向 |
 * | [bulge] | 核球方向（"星云最密的那一侧"） | 平滑后取亮度最大的方向 |
 *
 * 两档的参数都在下面写死（[GALACTIC] / [HOME_PANORAMA]），量法在
 * `tools/sky/inspect_band_orientation.py`（同一份估计器与 `bake_home_sky.py` 共用）。
 *
 * 这两个数**解不了图就核不了**：Android 单测的 bootclasspath 里没有 `javax.imageio`
 * （`TestPngDecoder` 头注释同一条理由），所以核对归工具：
 *
 * ```powershell
 * python tools/sky/inspect_band_orientation.py --check
 * ```
 *
 * 它会把本文件里的常量与贴图重新量一遍，夹角 > 3° 或"盘面/高纬 < 3 倍"就退出码 1。
 *
 * ## 权重怎么用
 *
 * ```
 * sinB    = d · pole                      // 银纬的正弦
 * 纬度项  = exp(−(sinB / sin 12°)²)        // 薄盘：HII 区与尘埃云几乎全在 |b| ≲ 10°
 * 内侧项  = 0.25 + 0.75 · ((1 + d·bulge)/2)
 * 权重    = 0.06 + 0.94 · 纬度项 · 内侧项  // 0.06 = 高纬残量（高纬分子云 / 行星状星云）
 * ```
 *
 * 依据（`docs/design/sky-generation-research.md` §5.4、`docs/changes/2026-12-06-milky-way-nebula-distribution.md`）：
 *
 * - 银河系内的 HII 区是**薄盘**天体：|b| 的中位数约 1–2°，绝大多数在 |b| < 10°；
 *   只有 Orion（b ≈ −19°）、Rho Oph（+17°）、Witch Head（−33°）这类近距离分子云跑出带外，
 *   所以高纬不能归零，但要压到 6% 量级。
 * - 面密度向**银心一侧**集中：内银河（|l| ≲ 60°，穿过分子环 / 盾牌-半人马臂）的
 *   HII 区数密度约为反银心一侧的 3–5 倍。
 * - 12° 的 σ：10° 处权重约 0.50、20° 处约 0.06，正好让带缘柔和但不拖到中纬。
 *
 * @param pole 盘面法向（天图坐标系，单位向量）
 * @param bulge 核球方向（天图坐标系，单位向量）
 * @param label 日志 / 测试用的档名
 */
class SkyNebulaBand(
    val pole: FloatArray,
    val bulge: FloatArray,
    val label: String,
) {

    /**
     * 某个天球方向上的星云允许权重（0–1）。
     *
     * @param x 方向向量 x（单位向量，天图坐标系）
     * @param y 方向向量 y
     * @param z 方向向量 z
     * @return 0–1；`1` = 盘面 + 核球方向（星云最该出现的地方）
     */
    fun weightAt(x: Float, y: Float, z: Float): Float {
        val sinLatitude = x * pole[0] + y * pole[1] + z * pole[2]
        val normalized = sinLatitude / PLANE_SIN_SIGMA
        val latitudeWeight = exp(-(normalized * normalized))
        val towardBulge = ((1f + x * bulge[0] + y * bulge[1] + z * bulge[2]) * 0.5f).coerceIn(0f, 1f)
        val innerWeight = INNER_FLOOR + (1f - INNER_FLOOR) * towardBulge
        return POLAR_FLOOR + (1f - POLAR_FLOOR) * latitudeWeight * innerWeight
    }

    /**
     * 等距柱面 `(u, v)` 上的允许权重（`u = 0.5` 是这张图自己的经度零点，`v = 0` 是北极）。
     *
     * @param u 横向归一化坐标（0–1）
     * @param v 纵向归一化坐标（0–1）
     */
    fun weightAtUv(u: Float, v: Float): Float {
        val longitude = (u - 0.5f) * TWO_PI
        val latitude = (0.5f - v) * PI_F
        val cosLatitude = kotlin.math.cos(latitude)
        return weightAt(
            cosLatitude * kotlin.math.cos(longitude),
            cosLatitude * kotlin.math.sin(longitude),
            kotlin.math.sin(latitude),
        )
    }

    /**
     * 只取**薄盘纬度项**（不含核球方向、不含高纬残量）：`exp(−(sin b / sin 12°)²)`。
     *
     * 存在的理由：「这条云在不在这条银河带上」与「它在银心的哪一侧」是两件事。
     * [weightAtUv] 把两者乘在一起，于是反银心一侧**贴着盘面**的方向权重也会低到 0.3 以下；
     * 用它判"带内/带外"会把对的云判成错的（2026-12-06 实测：按 [weightAtUv] > 0.3 判，
     * 叠加层的亮度只有 65% 算"带内"，而那 35% 大多正是盘面靠反银心的部分）。
     *
     * @param u 横向归一化坐标（0–1）
     * @param v 纵向归一化坐标（0–1，0 = 北极）
     * @return 0–1；`1` = 正好在盘面，`0.3` ≈ 距盘面 13°
     */
    fun latitudeWeightAtUv(u: Float, v: Float): Float {
        val longitude = (u - 0.5f) * TWO_PI
        val latitude = (0.5f - v) * PI_F
        val cosLatitude = kotlin.math.cos(latitude)
        val sinLatitude =
            cosLatitude * kotlin.math.cos(longitude) * pole[0] +
                cosLatitude * kotlin.math.sin(longitude) * pole[1] +
                kotlin.math.sin(latitude) * pole[2]
        val normalized = sinLatitude / PLANE_SIN_SIGMA
        return exp(-(normalized * normalized))
    }

    override fun toString(): String = label

    companion object {

        /**
         * 程序化天图的坐标系：`u = 0.5` 是银心（+X）、`v = 0.5` 是银道面，法向 +Z。
         *
         * 与 `GalaxySkyTexture` 的积分口径、`SkyNebula.linearColorAtUv` 的方向换算同一套
         * （两处都写着"0.5 = 银心"），所以这里不需要另量一次。
         */
        val GALACTIC =
            SkyNebulaBand(
                pole = floatArrayOf(0f, 0f, 1f),
                bulge = floatArrayOf(1f, 0f, 0f),
                label = "银道系",
            )

        /**
         * 母星系贴图（`home_galaxy_equirect_2048.jpg`，2K 档）的坐标系。
         *
         * 2026-12-06 用 `tools/sky/inspect_band_orientation.py` 量出：
         *
         * ```
         * 盘面法向 = ( 0.87231,  0.44619,  0.19998)   // 在赤道系里 ≈ 北银极（Dec +26.5°）
         * 核球方向 = ( 0.42194, -0.45098, -0.78650)   // 贴图里最亮的那一片
         * ```
         *
         * 法向的 y 分量 ≈ NGP 的赤纬 +27.1° —— 这正是"照片是赤道系"的自证：
         * 银极在赤道坐标里就落在那个位置。**换贴图（重烘三档）必须重跑工具并改这两个数**，
         * 否则星云会整体偏出银河带；`SkyNebulaBandTest` 会重新解图核对。
         *
         * 注意 `bulge` 是"贴图里最亮的方向"，**不是**测出来的银心：母星系贴图里最亮的
         * 那一片是模型自己的核球投到照片朝向后的位置（ESO 参考图里最亮处也不是银心，
         * 见 `tools/sky/bake_home_sky.py` 的"为什么最亮方向的对齐不是银心对齐"）。
         * 所以这一项只承诺"星云跟着**这张图里**星光最密的方向变多"，不承诺"跟着真实银心"。
         */
        val HOME_PANORAMA =
            SkyNebulaBand(
                pole = floatArrayOf(0.87231f, 0.44619f, 0.19998f),
                bulge = floatArrayOf(0.42194f, -0.45098f, -0.78650f),
                label = "母星系贴图系",
            )

        /** 薄盘宽度：12° 的正弦。10° 处约 0.50、20° 处约 0.06。 */
        private const val PLANE_SIN_SIGMA = 0.208f

        /** 高纬残量：6%（与星点权重的 `UNIFORM_SHARE` 同档，见 `SkyStarPlacement`）。 */
        private const val POLAR_FLOOR = 0.06f

        /** 反银心一侧的残量：0.25 ⇒ 银心 : 反银心 ≈ 4 : 1。 */
        private const val INNER_FLOOR = 0.25f

        private const val PI_F = 3.1415927f

        private const val TWO_PI = 6.2831855f
    }
}

package com.spacetraveler.planet

import kotlin.math.asin
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 一颗天体的**真实尺度与表面参数**，是整个"降落 / 地表"功能的唯一真值（`design/landing-and-terrain.md` §3）。
 *
 * ## 为什么必须有一个这样的对象
 *
 * 分带（`SurfaceBand`）、地形 LOD、碰撞采样、地平线距离，全都要用同一个半径。
 * 如果各层自己写 `6_371_000` 或 `planet.radiusEarth * 某个系数`，改一处就会留下另一处不一致 ——
 * 表现是"远处的山脚不见了"或"贴地时穿模"，而且极难定位。
 * 所以出现散落的半径常量一律视为缺陷（与 ADR-0003 "不允许把 ly 喂给 setPosition" 同类）。
 *
 * ## 单位与精度
 *
 * - 一切长度是**米**，`Double`。半径量级 2.5e6–8.3e7 m，`float` 在那只分辨到 0.25–8 m，
 *   算不了"离地 5 m"这种量（ADR-0003 §4）。**任何派生量都不许先转 float 再算。**
 * - 角度是**弧度**（对外方法名带 `Rad` / `M` 单位后缀，避免"这个数是度还是弧度"的反复确认）。
 * - 坐标系：本类只处理**天体中心为原点**的径向量（高度、张角、弦长），
 *   不涉及任何世界坐标；体固定坐标见 `design/landing-and-terrain.md` §4。
 *
 * ## 这是什么、不是什么
 *
 * 它是**纯数据 + 纯函数**，零 SDK 依赖、零 Android 依赖 —— 因此可以在 JVM 单测里把
 * "地球在 5 m 高度看多远"这类事实钉死，不需要模拟器。
 *
 * @param radiusM 真实半径（米）。**平均球面**，不含地形起伏；地形高度另行叠加（§4.1）
 * @param gravityG 表面重力（以地球 g 为单位）。只影响手感与叙事文案，**不参与任何几何**
 * @param hasAtmosphere 是否有大气。有大气 → 天际线要渐变色带；无大气 → 白天也能看到星
 * @param seed 地形种子。由 `BodyAddress` 派生，**跨会话不变**；卸载地形缓存时它必须留下（§6.4）
 * @param climate 气候档（温带 / 干旱 / 浓云 / 无大气），决定用哪一套表面色板与海平面。
 *   默认 [SurfaceClimate.TEMPERATE] 保持"只有 `hasAtmosphere` 一个判据"的旧行为，
 *   生产路径必须由 `PlanetLanding.bodyScaleOf` 显式传入（否则火星又会拿地球色板）。
 */
data class BodyScale(
    val radiusM: Double,
    val gravityG: Double,
    val hasAtmosphere: Boolean,
    val seed: Long,
    val climate: SurfaceClimate = SurfaceClimate.TEMPERATE,
    /** 可选外观记录；旧 seed 继续定位地形、环和专属资产。 */
    val surface: SurfaceIdentity? = null,
    /** 可见光散射层。没有分配资料的旧调用点沿用气候配色。 */
    val scattering: LimbScattering? = null,
    /** 已有着陆地貌使用的旧气候，避免修正大气时重排撞击坑或沙丘。 */
    val reliefClimate: SurfaceClimate = climate,
) {
    init {
        require(radiusM > 0.0) { "天体半径必须为正：$radiusM" }
        require(radiusM.isFinite()) { "天体半径必须是有限值：$radiusM" }
    }

    /** 只供外观采样。高度场与已有资源仍使用 [seed]。 */
    val appearanceSeed: Long get() = surface?.seed ?: seed

    /** 图集按完整路径隔离，旧天体仍能只按种子查找。 */
    val skinKey: String = surface?.let { "${it.bodyId}/${it.style.name}/$seed" } ?: "v1/$seed"

    /** 半径（千米），只用于日志与面板文案 —— 计算一律走 [radiusM]。 */
    val radiusKm: Double get() = radiusM / 1_000.0

    /** 半径（地球半径），只为和生成侧（`Planet.radiusEarth`）对账时好看。 */
    val radiusEarth: Double get() = radiusM / EARTH_RADIUS_M

    /**
     * 在高度 [altitudeM] 处看到的天体**半角**（弧度）。
     *
     * `θ = asin(R / (R + h))`：h→0 时 θ→90°（地面把下半球全占满），h→∞ 时 θ→0。
     * 这是**选带的唯一判据**（§2）：用张角而不是绝对距离，同一个"20 km"对小行星与巨行星才有可比性。
     *
     * @param altitudeM 离**平均球面**的高度（米，可负 —— 表示"钻到球面以下"，按 0 处理）
     * @return 半角，范围 `[0, π/2]`
     */
    fun halfAngleRad(altitudeM: Double): Double {
        val altitude = altitudeM.coerceAtLeast(0.0)
        // 分母恒 ≥ 半径，所以比值恒在 (0, 1]，asin 不会越界
        return asin(radiusM / (radiusM + altitude))
    }

    /**
     * 反算：想要得到半角 [halfAngleRad] 需要多高（米）。
     *
     * `h = R · (1 / sinθ − 1)`。用于"落点该放多远"（要求中心天体落在 T1 带，θ ≥ 12°）。
     *
     * @param halfAngleRad 目标半角（弧度）
     * @return 高度（米）；`θ ≥ 90°` 时为 0（已在地面上），`θ ≤ 0` 时为 [Double.POSITIVE_INFINITY]
     */
    fun altitudeForHalfAngleM(halfAngleRad: Double): Double {
        val sine = sin(halfAngleRad)
        // sin 极小 → 高度发散：这不是异常，而是"要看到这么大的天体只能退到无穷远"
        if (sine <= 1e-9) return Double.POSITIVE_INFINITY
        return radiusM * (1.0 / sine - 1.0)
    }

    /**
     * 在高度 [altitudeM] 处的**地平距**（米）：到几何地平线的直线距离。
     *
     * `D = √(2Rh + h²)`。用途是校验"像不像真天体"（§2.2）：地球在 5 m 高度应当是 7.98 km，
     * 若实现里只有 3 km 就消失，那做出来的是小行星，不是类地行星。
     *
     * @param altitudeM 离平均球面的高度（米）；负值按 0 处理
     */
    fun horizonDistanceM(altitudeM: Double): Double {
        val altitude = altitudeM.coerceAtLeast(0.0)
        return sqrt(2.0 * radiusM * altitude + altitude * altitude)
    }

    /**
     * 球面**下垂量**（米）：沿弦走 [chordDistanceM] 时，真球面比切平面低多少。
     *
     * `sag = R − √(R² − d²) ≈ d² / (2R)`。地形要按真曲率弯下去，否则远处的地面会像一块
     * 悬在空中的平板（§5.3 的"曲率 sag 误差 ≤ 1%"就是拿它当尺子）。
     *
     * @param chordDistanceM 沿切平面的距离（米）；超过 `R` 时按 `R` 截断（那样的距离已绕到球背面，
     *   不在任何一条带的视野里）
     */
    fun chordSagM(chordDistanceM: Double): Double {
        val distance = chordDistanceM.coerceIn(0.0, radiusM)
        return radiusM - sqrt(radiusM * radiusM - distance * distance)
    }

    /** 一行说明，例如 `半径 6371.0 km · 1.00 g · 有大气`。用于日志与面板。 */
    fun describe(): String =
        String.format(
            java.util.Locale.US,
            "半径 %.1f km · %.2f g · %s",
            radiusKm,
            gravityG,
            if (hasAtmosphere) "有大气" else "无大气",
        )

    companion object {
        /**
         * 地球平均半径（米）。**唯一的一份**，任何"地球半径"都必须引用它。
         *
         * 取值 6,371 km：IUGG 的平均半径 6,371.0088 km 取整到 km。
         * 精度远超本项目需要（生成侧的半径本身只有两三位有效数字）。
         */
        const val EARTH_RADIUS_M = 6_371_000.0

        /**
         * 由生成侧的 `Planet` / `Star` 半径（地球半径为单位）构造。
         *
         * @param radiusEarth 半径（地球半径），必须 > 0
         * @param gravityG 表面重力（地球 g），只参与手感
         * @param hasAtmosphere 是否有大气
         * @param seed 地形种子（由 `BodyAddress` 派生，跨会话不变）
         * @param climate 气候档，默认温带（旧调用点的行为不变）
         */
        fun fromRadiusEarth(
            radiusEarth: Double,
            gravityG: Double,
            hasAtmosphere: Boolean,
            seed: Long,
            climate: SurfaceClimate = SurfaceClimate.TEMPERATE,
            surface: SurfaceIdentity? = null,
            scattering: LimbScattering? = null,
            reliefClimate: SurfaceClimate = climate,
        ): BodyScale =
            BodyScale(
                radiusM = radiusEarth * EARTH_RADIUS_M,
                gravityG = gravityG,
                hasAtmosphere = hasAtmosphere,
                seed = seed,
                climate = climate,
                surface = surface,
                scattering = scattering,
                reliefClimate = reliefClimate,
            )
    }
}

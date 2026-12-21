package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin

/**
 * 程序化天图里的**星点**：把"一颗颗分开的星"烘进贴图，补上程序化档缺亮星层的缺口。
 *
 * ## 为什么需要（2026-12-06 负责人需求 3b）
 *
 * `SkyProfile.PROCEDURAL` 明确写着："程序化档本轮只做弥散星光，亮星层还没做，
 * 所以那一片天是'有带、有核球、有尘埃，但没有一颗颗星'。这是已知缺口。"
 *
 * 需求 3b 要求"星光贴图用在立体空间"，落到窗外这一层，最低限度是：
 * **别的星系的天上也有一顆顆星**，而不是一张只有弥散雾气的图。
 *
 * ## 为什么烘进贴图，而不是另建一层星点网格
 *
 * HYG 星表只对太阳邻域成立（`SkyProfile.usesStarCatalog` 的依据），
 * 程序化档不能用。另建一层网格意味着"方向 × 星等 × 颜色"要再从 CPU 传到 GPU，
 * 而这张贴图**反正要重烘**（观察点位移阈值），把星点一起写进去是零额外资源的
 * （`sky-generation-research.md` §4.8 的下一步也是这个方向）。
 *
 * ## 分布与亮度（有依据，不是随手撒点）
 *
 * | 项 | 做法 | 依据 |
 * | --- | --- | --- |
 * | 位置 | **跟着银河带的亮度场聚**（[SkyStarPlacement] 的权重表）；没有权重表时才退化成球面均匀 | 星系里的星几乎全在盘内，带上 1.72 颗/平方度 vs 高纬 0.23–0.40（母星系全景实测） |
 * | 数量 | [DEFAULT_COUNT] 颗 / 整张图 | 2048×1024 上约每平方度 0.5 颗，与母星系全景的孤立亮斑同量级 |
 * | 亮度 | 幂律 `brightness = ξ^[MAGNITUDE_EXPONENT]` | 亮星远少于暗星（真实星野的直视观感） |
 * | 颜色 | 色温 4200–14000 K 的黑体，权重偏红矮星 | 与 `StarColor.blackbodySrgb` 同一条色度链 |
 *
 * 单颗星就是一个**亚像素高斯**（[CORE_RADIUS_PX] < 1 px），只有最亮的一小撮
 * 带 1.4 px 淡晕（[HALO_RADIUS_PX]），不做十字星芒 —— 星芒属于"观感"，
 * 而且会被等距柱面的像素密度差异拉歪。
 *
 * ## 核心纹素必须不透明（2026-12-06 负责人反馈）
 *
 * "星光模糊，主要原因应该是星点整体半透明导致的，星点中心位置必须为不透明光点，
 * 至少是包含 1 个不透明发光像素"。
 *
 * 旧的点绘把整份亮度摊在一个 3×3 的高斯核上：星心若落在纹素边界（`d²` 最大 0.5），
 * 最近的纹素只拿到 `exp(−0.5/0.605) ≈ 0.44` 份亮度，最亮也只有 0.44×255 ≈ 112，
 * 再乘 [MAGNITUDE_EXPONENT] 压过之后的暗星亮度 —— 结果整片星野是"半透明的糊点"。
 * 现在把最近纹素单独拎出来给**整份亮度**（[stamp] 里的 `isCore` 分支），
 * 相邻纹素只留 [CORE_SIDE_SHARE] 的余光；暗星就该是"一个暗点"，不是"一团灰雾"。
 */
object SkyStarSpeckle {

    /**
     * 一张 2048×1024 天图默认的星点数。
     *
     * 24000 颗 → 约每平方度 0.5 颗，与母星系全景贴图里**实测**的孤立亮斑数
     * （2048×1024 上 26497 个、中位 1 px）是同一量级 —— 负责人要的是
     * "上一版那种细密的星点"，数量与颗粒度都按那张图对齐。
     *
     * 旧的 4096 颗配 1 px 核 + 2.2 px 晕，在 1024 宽贴图上每颗星占 3–5 纹素
     * （0.7–1.7°），上屏就是一团团糊光；细密感来自"多而小"，不是"少而大"。
     */
    const val DEFAULT_COUNT: Int = 24000

    /**
     * 亚像素高斯的核心半径（像素）。
     *
     * 0.55：核心只点亮 1 个纹素，四邻得到 0.19× 的软边 —— 与母星系全景里
     * 中位 1 px 的星点是同一颗粒度。取 1.0 时一颗星会吃掉 3×3 纹素。
     */
    const val CORE_RADIUS_PX: Float = 0.55f

    /** 亮星的淡晕半径（像素）：只给最亮的一小撮，超出即视为 0。 */
    const val HALO_RADIUS_PX: Float = 1.4f

    /**
     * 核心周边纹素保留的余光份额（相对整份亮度）。
     *
     * 0.30：星心落在纹素边界时，第二亮的纹素最多 0.30（旧的高斯是 0.44，整颗星摊成
     * 2×2 的软块）；落在纹素正中时第二亮只有 0.30×0.19 ≈ 0.06，肉眼就是"一个点"。
     * 这一份不是装饰：它负责**抗锯齿**（亚像素位置不会因为取整而跳动半个纹素），
     * 也顺手给星点一圈极淡的边，避免硬边的锯齿在等距柱面上被纬线拉成横条。
     */
    const val CORE_SIDE_SHARE: Float = 0.30f

    /**
     * 只有亮度高于此比例的星点才画淡晕。
     *
     * 0.90 ⇒ 幂律下约 3% 的星（`0.90^(1/3.2)`）；旧值 0.45 让 22% 的星都带 2.2 px 晕，
     * 那正是"星光太粗"的主要来源。
     */
    const val HALO_BRIGHTNESS_THRESHOLD: Float = 0.90f

    /** 亮度幂律指数：指数越大，暗星越多、亮星越少。 */
    const val MAGNITUDE_EXPONENT: Float = 3.2f

    /**
     * 一颗烘出来的星点。
     *
     * @param u 横向归一化坐标（0–1，自动环绕）
     * @param v 纵向归一化坐标（0–1，夹紧；不会落在两极之外）
     * @param brightness 相对亮度 `0..1`（幂律采样）
     * @param red 线性颜色红分量 `0..1`
     * @param green 绿色分量
     * @param blue 蓝色分量
     */
    data class Speck(
        val u: Float,
        val v: Float,
        val brightness: Float,
        val red: Float,
        val green: Float,
        val blue: Float,
    )

    /**
     * 生成一张天图的全部星点（确定性）。
     *
     * ## 位置从哪来（2026-12-06 起）
     *
     * | 调用方 | `field` | 结果 |
     * | --- | --- | --- |
     * | 程序化天图（`createGalaxySkyBitmap`） | 该星系的 [SkyStarPlacement.Field] | 星点沿银河带聚，带 : 高纬 ≈ 16 : 1（反银心一侧约 6 : 1） |
     * | 单测 / 没有星系模型的场景 | `null` | 退化成球面均匀（本类最初的行为） |
     *
     * "球面均匀"这条退路仍然要留：它是不依赖任何星系模型的纯几何基线，
     * 单测用它锁"等距柱面撒点不会在两极堆积"。产品路径不再走它。
     *
     * @param seed 星系种子（与 [SkyNebula.seedOf] 同一个：同一片天同一批星）
     * @param count 星点数；`<= 0` 时返回空表
     * @param field 星点采样权重表；`null` = 球面均匀
     */
    fun specks(
        seed: Long,
        count: Int = DEFAULT_COUNT,
        field: SkyStarPlacement.Field? = null,
    ): List<Speck> {
        if (count <= 0) return emptyList()
        val random = SplitMix64(seed xor SPECK_SEED_SALT)
        val result = ArrayList<Speck>(count)
        for (index in 0 until count) {
            val direction = if (field == null) uniformDirection(random) else bandDirection(random, field)
            val u = direction.first
            val v = direction.second
            // 亮度：ξ^3.2 —— 暗星占多数
            val brightness = Math.pow(random.nextFloat().toDouble(), MAGNITUDE_EXPONENT.toDouble()).toFloat()
            // 色温：偏红的权重更高（真实星野里 K/M 型占多数）
            val temperatureRoll = random.nextFloat()
            val kelvin =
                when {
                    temperatureRoll < 0.62f -> lerp(4200f, 5600f, random.nextFloat())
                    temperatureRoll < 0.90f -> lerp(5600f, 8000f, random.nextFloat())
                    else -> lerp(8000f, 14000f, random.nextFloat())
                }
            val (red, green, blue) = blackbodySrgb(kelvin)
            result += Speck(u = u, v = v, brightness = brightness, red = red, green = green, blue = blue)
        }
        return result
    }

    /**
     * 星点在**天球上的方向**（赤道坐标，Stage 坐标系的单位向量）。
     *
     * ## (u, v) → (银经, 银纬) 的约定
     *
     * 天图是**银道**等距柱面：`u` = 银经（0.5 ↔ `l = 0`，即银心），
     * `v` = 银纬（0 ↔ `b = +90°`，即北银极）。这条口径与 [GalaxySkyTexture] 烘包络时
     * 逐像素的取样完全一致（`longitude = (column+0.5)·360/W − 180`、
     * `latitude = 90 − (row+0.5)·180/H`），所以**同一颗星烘在贴图里与画成几何四边形时
     * 落在同一条视线上** —— 这是几何星点层能与贴图里的星点叠合（不出现"双星"）的前提。
     *
     * 换成方向时必须走 [galacticToEquatorialDirection]：HYG 星点 / 深空 / 系统天体
     * 都在赤道坐标里（`celestialDirection`），只有经过银道—赤道变换才能与它们同框。
     *
     * ## 为什么需要它（2026-12-06）
     *
     * 贴图方案有个绕不过去的下限：`u` 方向 2048 纹素 → 每纹素 0.176°，舷窗里
     * 一个纹素约占 4–5 屏幕像素，一颗"1 纹素亮"的星被双线性放成 9 px 的软方块
     * （负责人反馈"像素太低、有明显方格"）。几何四边形由 GPU 光栅化，
     * 与贴图分辨率无关，恒为 1–3 屏幕像素。
     *
     * @param speck 烘进贴图的那颗星（同一份种子、同一片星野）
     * @return 单位方向向量（Stage 坐标系：+Y = 北天极，赤经 0h → +X、6h → −Z）
     */
    fun directionOf(speck: Speck): Vec3 =
        galacticToEquatorialDirection(
            galacticLongitudeDeg = speck.u * 360f - LONGITUDE_OFFSET_DEGREES,
            galacticLatitudeDeg = LATITUDE_POLE_DEGREES - speck.v * LATITUDE_SPAN_DEGREES,
        )

    /**
     * 球面均匀方向（`cos(θ)` 在 `[-1, 1]` 均匀）。
     *
     * 不能对 `v` 直接均匀：等距柱面按 `v` 均匀会让星点堆在两极。
     *
     * @param random 随机流（消耗 2 个数）
     * @return `(u, v)`，`v = 0` 是北极
     */
    private fun uniformDirection(random: SplitMix64): Pair<Float, Float> {
        val u = random.nextFloat()
        val cosine = 1.0 - 2.0 * random.nextFloat()
        val v = (acos(cosine) / Math.PI).toFloat().coerceIn(0f, 1f)
        return u to v
    }

    /**
     * 按 [SkyStarPlacement.Field] 采样方向：逆 CDF 定格子，再在格子内抖一下。
     *
     * 抖动是必要的：只取格心会让星点落在 1.4° 的网格上，一眼看出规则排列。
     *
     * @param random 随机流（消耗 3 个数）
     * @param field 权重表（已含格面积权重与带内亮度权重）
     * @return `(u, v)`，`v = 0` 是北极
     */
    private fun bandDirection(
        random: SplitMix64,
        field: SkyStarPlacement.Field,
    ): Pair<Float, Float> {
        val cell = field.cellIndexOf(random.nextFloat())
        val row = cell / field.widthPx
        val column = cell % field.widthPx
        val u = (column + random.nextFloat()) / field.widthPx
        val v = ((row + random.nextFloat()) / field.heightPx).coerceIn(0f, 1f)
        return u to v
    }

    /**
     * 把一颗星点涂到像素数组上（线性加色，行优先 ARGB 已有内容上叠加）。
     *
     * ## 为什么是"加"而不是"覆盖"
     *
     * 星点是**发光体叠在背景上**；覆盖会把背后的星云擦出一个洞。
     * 加法也让"亮星落在亮的银河带里仍然更亮"，与真实观感一致。
     *
     * ## 核心纹素拿到整份亮度（2026-12-06 负责人要求）
     *
     * 最近的纹素（`floor(center)`）单独给 `coverage = 1`，其余纹素只留
     * [CORE_SIDE_SHARE] 的高斯余光 + 亮星淡晕。这保证"每颗星至少有一个不透明发光像素"，
     * 不会再因为星心落在纹素边界而整颗星摊成半透明的糊点。
     *
     * @param pixels 目标像素数组（长度 = width×height）
     * @param width 贴图宽
     * @param height 贴图高
     * @param speck 星点
     * @param gain 整体增益（`1` = 标准亮度；贴图分辨率更高时可以调大）
     */
    fun stamp(
        pixels: IntArray,
        width: Int,
        height: Int,
        speck: Speck,
        gain: Float = 1f,
    ) {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return
        val centerX = speck.u * width
        val centerY = speck.v * height
        val hasHalo = speck.brightness >= HALO_BRIGHTNESS_THRESHOLD
        val radius = if (hasHalo) HALO_RADIUS_PX else CORE_RADIUS_PX
        val radiusCeiling = kotlin.math.ceil(radius).toInt()
        val x0 = kotlin.math.floor(centerX).toInt() - radiusCeiling
        val x1 = kotlin.math.floor(centerX).toInt() + radiusCeiling
        val y0 = kotlin.math.floor(centerY).toInt() - radiusCeiling
        val y1 = kotlin.math.floor(centerY).toInt() + radiusCeiling
        val peak = speck.brightness * gain
        // 星心最近的那个纹素：它必须拿到整份亮度（见 KDoc"核心纹素拿到整份亮度"）
        val coreX = kotlin.math.floor(centerX).toInt().mod(width)
        val coreY = kotlin.math.floor(centerY).toInt().coerceIn(0, height - 1)
        for (y in y0..y1) {
            if (y < 0 || y >= height) continue
            for (x in x0..x1) {
                val wrappedX = x.mod(width)
                val dx = (x + 0.5f) - centerX
                val dy = (y + 0.5f) - centerY
                val distanceSquared = dx * dx + dy * dy
                // 高斯的余量：核心那一格被下面单独给满，这里只服务抗锯齿与一点点外扩
                val core = kotlin.math.exp(-distanceSquared / (2f * CORE_RADIUS_PX * CORE_RADIUS_PX))
                val halo =
                    if (hasHalo) {
                        val haloFalloff = 1f - (kotlin.math.sqrt(distanceSquared) / HALO_RADIUS_PX)
                        if (haloFalloff > 0f) haloFalloff * haloFalloff * HALO_STRENGTH else 0f
                    } else {
                        0f
                    }
                // 星心那一格给满（1），其余只留余光 + 淡晕
                val coverage =
                    if (wrappedX == coreX && y == coreY) {
                        1f
                    } else {
                        (core * CORE_SIDE_SHARE + halo).coerceIn(0f, 1f)
                    }
                if (coverage <= 0.002f) continue
                val index = y * width + wrappedX
                val existing = pixels[index]
                val existingRed = (existing shr 16) and 0xFF
                val existingGreen = (existing shr 8) and 0xFF
                val existingBlue = existing and 0xFF
                // 线性加法：先把 8 位当"已经编码"的近似（贴图本身就在编码空间里烘）
                val red = (existingRed + coverage * peak * speck.red * 255f).toInt().coerceIn(0, 255)
                val green = (existingGreen + coverage * peak * speck.green * 255f).toInt().coerceIn(0, 255)
                val blue = (existingBlue + coverage * peak * speck.blue * 255f).toInt().coerceIn(0, 255)
                pixels[index] = (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
            }
        }
    }

    /** 淡晕相对核心的强度上限：0.22 保证"晕是晕、不是第二颗星"。 */
    private const val HALO_STRENGTH = 0.22f

    /** 等距柱面横向的起点：`u = 0.5` 对应银经 `l = 0`（银心），所以 `l = u·360 − 180`。 */
    private const val LONGITUDE_OFFSET_DEGREES = 180f

    /** 等距柱面纵向上边：`v = 0` 对应银纬 `b = +90°`（北银极）。 */
    private const val LATITUDE_POLE_DEGREES = 90f

    /** 等距柱面纵向跨度（度）：`b = 90 − v·180`。 */
    private const val LATITUDE_SPAN_DEGREES = 180f

    /** 星点种子与星云种子分开（同一星系但用的是两套独立序列）。 */
    private const val SPECK_SEED_SALT = 0x5DEECE66DL

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    /**
     * SplitMix64：小而确定的伪随机，用于"同种子同星野"。
     *
     * 不用 `java.util.Random`：它的算法在 JDK 里可以变（`Random` 的规范只保证
     * 具体实现一致，但对 `nextFloat` 的位拼接没有跨版本承诺），
     * 而这里的输出要进**烘好的贴图**，跨版本必须一模一样。
     */
    private class SplitMix64(private var state: Long) {
        fun nextLong(): Long {
            state += -0x61c8864680b583ebL
            var z = state
            z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
            z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
            return z xor (z ushr 31)
        }

        /** 均匀分布于 `[0, 1)`。 */
        fun nextFloat(): Float = ((nextLong() ushr 40) / 16777216.0).toFloat()
    }
}

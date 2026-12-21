package com.spacetraveler.star

import com.spacetraveler.math.LinearRgb
import com.spacetraveler.math.SeededNoise
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * 日冕的**程序化强度函数**（贴图由适配层用这里的结果逐纹素生成，本文件不碰 Bitmap）。
 *
 * ## 真实日冕为什么长这样
 *
 * | 成分 | 物理 | 这里怎么近似 |
 * | --- | --- | --- |
 * | 色球亮环 | 圆面外一两角秒内是 Hα 色球 / 内冕，亮度陡降 | 紧贴轮廓的一条高斯亮环（[RIM_SIGMA_RADII]） |
 * | K 冕 | 自由电子散射光球辐射，亮度随距日心距离**陡降** | 指数径向剖面（[plumeProfile]） |
 * | 冕流（streamer） | 磁场约束等离子体，沿径向拉出**放射状条纹** | 角向多谐波叠加出的细密"流苏"（[streamerShape]） |
 * | 盔状冕流（helmet） | 底部宽、顶端尖，旁边常有一道暗腔 | 少量宽瓣 + 侧向暗腔（[helmetShape]） |
 * | 针状体（spicule） | 色球边缘一圈短毛刺，轮廓不是干净的正圆 | 亮环上的高次谐波（[spiculeModulation]） |
 * | 极区冕洞 | 开放磁力线区，日冕稀薄 ⇒ 更暗 | 角向调制里留出的暗谷 |
 *
 * ## 2026-11-26 改版：从"雾"改成"冕流"（负责人反馈）
 *
 * 旧版把 Baumbach (1937) 的三项幂律直接当显示剖面用。那条律是给 1–10 R☉ 的
 * 真实观测拟合的，尾巴很长（`r⁻¹` 项），在本项目的公告板上只剩下一件事：
 * **整扇窗糊上一层没有结构的灰雾**（负责人截图："日冕效果很差"）。
 *
 * 现在改成两层：
 *
 * 1. **指数衰减的冕流**（`e^{-(r−1)/0.18}`）：1.5 R 处降到边缘的 6%，2 R 处 1.6% ——
 *    亮度集中在轮廓外 0.1–0.3 R，不会铺满窗面；
 * 2. **角向条纹**（5 个高次谐波，* 幂次拉开对比）：条纹随高度逐渐"分叉"出来
 *    （[RAY_SPREAD_RADII]），近处仍是一条均匀的亮环。
 *
 * 板子同时收紧：圆面占 58%（板 = 1.72 R），比旧版 2.22 R 少铺 40% 的填充面积。
 *
 * ## 关键取舍：亮度写在哪一层
 *
 * 这张图只负责**形状**（0–1 的相对强度），实际亮度由材质的基色与顶点色决定。
 * 理由与 `StarGlareTexture.kt` 相同：加法混合下引擎按 `src×a + dst` 还是 `src + dst`
 * 实现没有文档，把强度全写进 RGB 才能两种实现都成立。
 *
 * ## 为什么角向用"谐波叠加"而不是噪声
 *
 * 冕流是**径向**的，用 3D 噪声会得到一团团斑块而不是条纹（这也是把它做成
 * 2D 极坐标贴图而不是球面噪声的原因）。多谐波 `cos(nθ + φ)` 天然给出
 * "沿半径方向不变、随角度起伏"的条纹，正是冕流的形状。
 *
 * ## 日珥不在这张图里（2026-11-26 第二版说明）
 *
 * 旧的"3 条抛物线弧"（`prominenceIntensityAt` + 环形排布的公告板）在 25° 圆面上
 * 读作"三条白色钩子"，负责人判定为低质量并去掉（见 `docs/bugs/BUG-0202`）。
 * 日珥是**圆面之外的立体结构**，现在由独立的一层加法贴图负责：
 * [com.spacetraveler.star.StarLimbStructures]（多股柔边细丝 + 针状体毛边，
 * 与光球同速自转）。日冕这张图只画冕流、盔状结构与暗腔 ——
 * 两者叠在一起才是参考图上那颗太阳：内圈是亮环 + 毛边，外圈是放射状冕流。
 */
object StarCorona {

    /**
     * 圆面在这张贴图里的归一化半径（= 1 / 贴图相对圆面的放大倍数）。
     *
     * **0.58（2026-11-26 起）**：板 = 1.72 R☉。旧值 0.45（板 = 2.22 R☉）是为
     * Baumbach 的长尾巴留的空间；换成指数剖面后尾巴在 1.5 R 就没了，
     * 板子铺那么大只会白烧填充率。
     *
     * 再小（例如 0.35）会让圆面只占贴图的 35%，边缘附近的纹素被浪费在空白上，
     * 而且板子铺得太开时加法混合会把整扇窗糊成一片亮雾。
     */
    const val DISC_EDGE_RATIO = 0.58f

    /**
     * 冕流用到的角向谐波次数。
     *
     * 7 / 13 / 23 / 41 / 67：低次给出"大冕流"（宽花瓣），高次给出细密条纹。
     * 全部取质数，避免谐波之间出现周期性重合（会出现"花瓣等距"的机械感）。
     * 上限 67 在 1024² 贴图上仍是一个条纹约 2.7 纹素 —— 再高就细于贴图，
     * 会退化成锯齿。
     */
    private val STREAMER_HARMONICS = intArrayOf(7, 13, 23, 41, 67)

    /** 各谐波的权重（与 [STREAMER_HARMONICS] 一一对应，总和为 1）。 */
    private val STREAMER_WEIGHTS = floatArrayOf(0.26f, 0.26f, 0.21f, 0.16f, 0.11f)

    /**
     * 归一化半径 [radius] 处的日冕强度。
     *
     * @param radius 归一化半径：0 = 贴图中心（= 恒星中心），1 = 贴图边界
     * @param angleRadians 该纹素相对贴图中心的角度（弧度，0..2π）
     * @param seed 种子：同一种子给出同一套冕流相位
     * @param discEdgeRatio 圆面在这张贴图里的归一化半径。默认 [DISC_EDGE_RATIO]；
     *   外圈日冕用更小的值（圆面相对贴图更小 ⇒ 冕流铺得更远），见 `StarLayerLayout`
     * @return 强度 0–1；圆面内部（`r < discEdgeRatio`）恒为 0，边界处严格归零
     */
    fun intensityAt(
        radius: Float,
        angleRadians: Double,
        seed: Long,
        discEdgeRatio: Float = DISC_EDGE_RATIO,
    ): Float {
        val edge = discEdgeRatio
        if (!(edge > 0f) || edge >= 1f) return 0f
        if (radius <= edge || radius >= 1f) return 0f

        // 从圆面边缘到贴图边界的归一化进度：0 = 紧贴圆面，1 = 贴图边界
        val t = ((radius - edge) / (1f - edge)).toDouble()
        // 物理半径：1 = 光球轮廓（贴图归一化半径与物理半径成反比）
        val physicalRadius = (radius / edge).toDouble()
        val height = physicalRadius - 1.0

        // ① 色球亮环：紧贴轮廓，宽度是光球半径的 4.5%，再叠一层针状体的"毛边"
        val rimShape = exp(-((height / RIM_SIGMA_RADII) * (height / RIM_SIGMA_RADII)))
        val rim = rimShape * (1.0 + SPICULE_RIM_AMPLITUDE * spiculeModulation(angleRadians, seed))

        // ② 冕流：指数径向剖面 × 角向条纹 × 赤道偏置 × 盔状大结构。
        //    条纹在近处不明显（内冕还没分叉），随高度按 smoothstep 淡入，见 [RAY_SPREAD_RADII]
        val rays = streamerShape(angleRadians, seed).toDouble()
        val spread = smoothStepUnit(height / RAY_SPREAD_RADII)
        val structured = (1.0 - spread) + spread * (RAY_FLOOR + (1.0 - RAY_FLOOR) * rays)
        // 赤道冕流比极区更强（太阳活动峰年）：读起来像"沿黄道铺开的一圈羽流"，
        // 而不是一个各向同性的光晕 —— 后者正是"糊了一层灰"的观感来源
        val equatorial = EQUATOR_FLOOR + (1.0 - EQUATOR_FLOOR) * kotlin.math.abs(cos(angleRadians))
        // 盔状冕流：宽瓣 + 侧向暗腔。条纹负责"细"，这一层负责"大"，两者叠起来才像太阳
        val helmet = helmetShape(angleRadians, seed, height)
        val plume = plumeProfile(physicalRadius) * structured * equatorial * helmet

        // 贴图边界必须严格归零：板子的四边是直角，留一点值就能看到"方形光辉"的角
        val boundary = boundaryFade(t)

        return (RIM_WEIGHT * rim + PLUME_WEIGHT * plume * boundary).toFloat().coerceIn(0f, 1f)
    }

    /**
     * 冕流的**径向剖面**：`e^{-(r−1)/PLUME_SCALE_RADII}`，`r = 1` 处为 1。
     *
     * 为什么用指数而不是幂律：幂律（Baumbach 的 `r⁻¹` 项）在 1–10 R☉ 上是真实的，
     * 但 1.7 R☉ 的板子里它等价于"整窗一层灰"。指数剖面在 1.5 R 降到 6%、
     * 2 R 降到 1.6%，视觉上就是"只在轮廓外一圈有东西"。
     *
     * @param physicalRadius 物理半径（1 = 光球轮廓）；小于 1 按 1 处理（被圆面挡住）
     * @return 0–1 的相对亮度
     */
    fun plumeProfile(physicalRadius: Double): Double {
        if (!physicalRadius.isFinite()) return 0.0
        val height = (physicalRadius.coerceAtLeast(1.0) - 1.0)
        return exp(-height / PLUME_SCALE_RADII)
    }

    /** 取自同一光谱色，略提高晕光色度，避免和白色高光叠加后丢掉恒星的冷暖差别。 */
    internal fun glowTint(base: LinearRgb): LinearRgb = base.lerp(base.modulate(base), 0.65f)

    /**
     * 光球面上的散射光。宽分量向中心增亮，窄分量沿轮廓抬升，取样变量为距盘心距离的平方。
     * 与 [intensityAt] 的外部冕流分开，近到只看见表面时也能用相同的内侧剖面。
     */
    internal fun surfaceScatter(radiusSquared: Float): Float {
        val r2 = radiusSquared.coerceIn(0f, 1f)
        val r6 = r2 * r2 * r2
        return 0.54f - 0.31f * r2 + 0.52f * r6 * r6
    }

    /** 光球、亮边与外晕共用原有日冕板。所有分量在线性光强下叠加后一次编码。 */
    internal fun glowAt(radius: Float, angle: Double, seed: Long, edge: Float = DISC_EDGE_RATIO): Float {
        if (edge <= 0f || edge >= 1f || radius >= 1f) return 0f
        val r = radius / edge
        if (r <= 1f) return surfaceScatter(r * r)
        val height = r - 1f
        // 从内侧的 0.75 连续接入两种尺度的外晕。宽晕在板边界以前完全淡出。
        val broad = 0.40f * exp(-height / 0.19f)
        val narrow = 0.35f * exp(-height * height / 0.0064f)
        val t = (radius - edge) / (1f - edge)
        val fade = (1.0 - smoothStepUnit((t - 0.30) / 0.70)).toFloat()
        val streams = intensityAt(radius, angle, seed, edge) * smoothStepUnit(height / 0.028).toFloat()
        return ((broad + narrow) * fade + 0.68f * streams).coerceIn(0f, 1f)
    }

    /**
     * 把整张日冕贴图烘成**行优先 ARGB**（纯 Kotlin，可 JVM 单测，不碰 `Bitmap`）。
     *
     * 逐纹素只做"极坐标 → 强度 → 字节"，没有平台对象；放在领域层以后，
     * 后台烘焙线程（`star/adapter/StarSurfaceBakeJob`）、同步兜底路径与单测共用同一份光栅。
     *
     * **alpha 恒为 255**：加法混合下强度只能写在 RGB 里（见 `StarAdapter` 的文件头），
     * 而且几乎全透明的位图 `TextureResource.create` 会报 `INVALID_CONTENT`。
     *
     * @param sizePx 边长（纹素，≥ 1）
     * @param seed 冕流相位种子
     * @param discEdgeRatio 圆面在这张图里的归一化半径
     * @return 长度 `sizePx²` 的 ARGB（灰度，R = G = B = 强度）
     */
    fun renderArgb(
        sizePx: Int,
        seed: Long,
        discEdgeRatio: Float = DISC_EDGE_RATIO,
        photosphereGlow: Boolean = true,
    ): IntArray {
        require(sizePx > 0) { "贴图边长必须为正：$sizePx" }
        val pixels = IntArray(sizePx * sizePx)
        val center = (sizePx - 1) * 0.5f
        val invCenter = if (center > 0f) 1f / center else 0f
        for (y in 0 until sizePx) {
            val dy = (y - center) * invCenter
            for (x in 0 until sizePx) {
                val dx = (x - center) * invCenter
                val radius = sqrt(dx * dx + dy * dy)
                val angle = if (radius > discEdgeRatio && radius < 1f) atan2(dy.toDouble(), dx.toDouble()) else 0.0
                val value = if (photosphereGlow) {
                    StarSurfaceDisc.encode(glowAt(radius, angle, seed, discEdgeRatio), srgbEncoded = true)
                } else {
                    intensityAt(radius, angle, seed, discEdgeRatio)
                }
                val level = (value * 255f).toInt().coerceIn(0, 255)
                pixels[y * sizePx + x] = (0xFF shl 24) or (level shl 16) or (level shl 8) or level
            }
        }
        return pixels
    }

    /**
     * 贴图边界的归零淡出：`t` 从 [BOUNDARY_FADE_START] 到 1 时从 1 压到 0。
     *
     * 指数剖面在板边已经只剩 1–2%，这一层是兜底：万一日后把
     * [PLUME_SCALE_RADII] 调大，也不会在板上留下看得见的直角边。
     *
     * @param t 归一化进度（0 = 圆面边缘，1 = 贴图边界）
     */
    private fun boundaryFade(t: Double): Double {
        if (t <= BOUNDARY_FADE_START) return 1.0
        val u = ((t - BOUNDARY_FADE_START) / (1.0 - BOUNDARY_FADE_START)).coerceIn(0.0, 1.0)
        return 1.0 - smoothStepUnit(u)
    }

    /**
     * 角向条纹形状（0–1）：多个谐波叠加，再用幂次拉开对比。
     *
     * @param angleRadians 极角（弧度）
     * @param seed 种子（决定每个谐波的相位）
     */
    fun streamerShape(angleRadians: Double, seed: Long): Float {
        var sum = 0.0
        for (index in STREAMER_HARMONICS.indices) {
            val harmonic = STREAMER_HARMONICS[index]
            // 相位取自确定性哈希：同一个种子 + 同一个谐波次数 → 永远同一个相位
            val phase = SeededNoise.hashToUnit(seed, harmonic, CORONA_PHASE_CHANNEL, 0) * 2.0 * PI
            val wave = cos(harmonic * angleRadians + phase) * 0.5 + 0.5
            // 幂次把波峰拉窄：一次方是圆滑的"花瓣"，三次方才是"流苏"
            sum += STREAMER_WEIGHTS[index] * wave.pow(STREAMER_SHARPNESS)
        }
        return sum.toFloat().coerceIn(0f, 1f)
    }

    /**
     * **盔状冕流**（helmet streamer）的角向倍增系数。
     *
     * 真实日冕最显眼的大尺度结构是几条"头盔"：底部贴着色球很宽，向外收成尖顶，
     * 旁边常有一条更暗的**冕腔**（cavity）。只看多谐波条纹会得到一圈均匀的"流苏"，
     * 少掉这层大结构，远看仍像光晕。
     *
     * 实现：
     * 1. 取 [HELMET_COUNT] 个按种子定相位的中心角；
     * 2. 每个中心给一个高斯亮瓣，宽度随高度从 [HELMET_BASE_WIDTH] 张到 [HELMET_WIDE_WIDTH]
     *    （底部窄、顶部宽 —— 与"收成尖顶"的方向相反，但在这个尺度上视觉上读作"向外张开"）；
     * 3. 在亮瓣一侧 `1.5 × 宽度` 处压一道暗腔，负贡献不超过 [HELMET_CAVITY_DEPTH]。
     *
     * @param angleRadians 极角（弧度）
     * @param seed 相位种子
     * @param heightRadii 距光球轮廓的高度（光球半径为单位，≥ 0）
     * @return 倍增系数（约 0.55–1.4），乘在冕流剖面上
     */
    fun helmetShape(angleRadians: Double, seed: Long, heightRadii: Double): Double {
        val widen = (heightRadii / HELMET_SPREAD_RADII).coerceIn(0.0, 1.0)
        val width = HELMET_BASE_WIDTH + (HELMET_WIDE_WIDTH - HELMET_BASE_WIDTH) * widen
        var best = 0.0
        for (index in 0 until HELMET_COUNT) {
            val center = SeededNoise.hashToUnit(seed, index, HELMET_PHASE_CHANNEL, 0) * 2.0 * PI
            val lobe = exp(-square(angularDelta(angleRadians, center) / width))
            val cavityCenter = center + width * HELMET_CAVITY_OFFSET
            val cavityWidth = width * HELMET_CAVITY_WIDTH
            val cavity = exp(-square(angularDelta(angleRadians, cavityCenter) / cavityWidth))
            val contribution = HELMET_LOBE_GAIN * lobe - HELMET_CAVITY_DEPTH * cavity
            if (contribution > best) best = contribution
        }
        return (1.0 + best).coerceIn(HELMET_MIN, HELMET_MAX)
    }

    /**
     * 亮环上的**针状体**调制（0–1）：两支高次谐波相乘，只有波峰重叠处才亮。
     *
     * 相乘而不是相加：相加会把整圈亮环均匀抬亮（又变成"一圈光"），
     * 相乘得到稀疏的短毛刺。频率取 97 / 53（互质），避免出现等距的齿。
     *
     * @param angleRadians 极角（弧度）
     * @param seed 相位种子
     * @return 0（无毛刺）– 1（毛刺峰）
     */
    fun spiculeModulation(angleRadians: Double, seed: Long): Double {
        val first = SeededNoise.hashToUnit(seed, 3, SPICULE_PHASE_CHANNEL, 0) * 2.0 * PI
        val second = SeededNoise.hashToUnit(seed, 5, SPICULE_PHASE_CHANNEL, 1) * 2.0 * PI
        val a = cos(97.0 * angleRadians + first) * 0.5 + 0.5
        val b = cos(53.0 * angleRadians + second) * 0.5 + 0.5
        return a * b
    }

    /** 两个角度之间的最小夹角（弧度，0..π）。 */
    private fun angularDelta(first: Double, second: Double): Double {
        val wrapped = (first - second) % (2.0 * PI)
        val positive = if (wrapped < 0.0) wrapped + 2.0 * PI else wrapped
        return if (positive > PI) 2.0 * PI - positive else positive
    }

    /** 平方（写成函数是为了让上面三处高斯式读起来一致）。 */
    private fun square(value: Double): Double = value * value

    /** smoothstep：`3t² − 2t³`，端点一阶导为 0。入参按 0..1 钳制。 */
    private fun smoothStepUnit(value: Double): Double {
        val t = value.coerceIn(0.0, 1.0)
        return t * t * (3.0 - 2.0 * t)
    }

    /**
     * 贴边亮环的宽度（光球半径的比例）。
     *
     * ## 0.03 → 0.045（2026-11-26，负责人报"近看一圈黑边"）
     *
     * 0.03 在 25° 圆面上只有 1.3° 宽（512² 贴图里约 9 纹素），放大到整墙舷窗上是
     * 一条**发丝**。发丝太窄时，轮廓外侧紧跟着就掉进冕流的低亮度区
     * （`intensityAt` 在 1.01 R 处只剩约 0.2），人眼把"极亮的一条线 + 外侧陡降"
     * 读成"球外面围了一圈暗边"—— 这就是红圈里那圈黑的第二个来源（第一个是
     * [com.spacetraveler.star.StarLayerLayout.CORONA_SEAM_OVERLAP] 说的几何缝）。
     *
     * 0.045 ≈ 1.9°（约 14 纹素）：色球读起来是一条有宽度的亮带，
     * 从轮廓向内、向外都是平缓过渡；再宽（>0.06）就会开始盖掉米粒与冕流的分界。
     */
    private const val RIM_SIGMA_RADII = 0.045

    /** 贴边亮环的权重。与 [PLUME_WEIGHT] 不必相加为 1：轮廓处本来就该更亮。 */
    private const val RIM_WEIGHT = 0.38

    /** 冕流整体的权重（乘法，不改径向形状）。 */
    private const val PLUME_WEIGHT = 0.62

    /**
     * 冕流的径向 e 折长度（单位：光球半径）。
     *
     * 0.15：1.2 R 处 26%、1.3 R 处 13.5%、1.5 R 处 3.6%、1.7 R（板边）处 1%。
     * 2026-11-26 从 0.11 放宽：0.11 在 25° 圆面上只剩一圈贴边的细环（预览 PNG 实测），
     * 参考图（太阳）上冕流在 1.3 R 仍清晰可见。放宽后靠角向条纹与盔状暗腔维持结构，
     * 而不是靠把整圈抬亮 —— 调到 0.25 以上会重新出现"整窗灰雾"。
     */
    private const val PLUME_SCALE_RADII = 0.15

    /**
     * 条纹从"看不见"到"完全分叉"所需的高度（光球半径）。
     *
     * 0.06：紧贴轮廓的内冕是一条均匀亮环（真实内冕在 1.1 R 内几乎无条纹），
     * 1.06 R 以外很快看出放射状结构。取 0.05–0.08 是因为指数剖面本身就短，
     * 分叉太晚（0.12）时条纹只出现在已经看不见的高度上，外圈仍然是一圈灰。
     */
    private const val RAY_SPREAD_RADII = 0.06

    /**
     * 条纹最暗处的残留亮度（0 = 纯黑缝）。
     *
     * 0.06：让条纹之间接近全黑 —— 参考图上冕流之间是深空，不是"淡一点的灰"。
     * 残留 0.16 时五条谐波叠在一起仍然平均成一片平滑的光晕。
     */
    private const val RAY_FLOOR = 0.06

    /**
     * 极区冕流的残留系数（赤道 vs 极区）。
     *
     * 0.35：赤道方向（cos θ ≈ ±1）满强度，极区只剩 35%。太阳活动峰年的冕流
     * 集中在赤道附近，极区是冕洞（暗）。各向同性的光晕会读成"雾"。
     */
    private const val EQUATOR_FLOOR = 0.35

    /** 谐波幂次：1 = 圆滑花瓣，3 = 细流苏。见 [streamerShape]。 */
    private const val STREAMER_SHARPNESS = 3.0

    /** 相位哈希用的通道号（与其它调用方错开，避免相位序列重合）。 */
    private const val CORONA_PHASE_CHANNEL = 7

    /** 盔状冕流的条数：3–5 条是参考图上同时看得见的量级（4 条取中）。 */
    private const val HELMET_COUNT = 4

    /** 盔状冕流从"底部宽度"张开到"顶部宽度"所需的高度（光球半径）。 */
    private const val HELMET_SPREAD_RADII = 0.35

    /** 盔状冕流的底部半宽（弧度）。0.16 ≈ 9°。 */
    private const val HELMET_BASE_WIDTH = 0.16

    /** 盔状冕流的顶部半宽（弧度）。0.34 ≈ 19.5°。 */
    private const val HELMET_WIDE_WIDTH = 0.34

    /** 亮瓣的最大增量（乘在 1 上）。0.45 ⇒ 最亮处是平均的 1.45 倍。 */
    private const val HELMET_LOBE_GAIN = 0.45

    /** 暗腔中心相对亮瓣中心的偏移（以瓣宽为单位）。 */
    private const val HELMET_CAVITY_OFFSET = 1.5

    /** 暗腔半宽相对瓣宽的比例。 */
    private const val HELMET_CAVITY_WIDTH = 0.6

    /** 暗腔的最大减量。0.55 ⇒ 腔底降到平均的 0.45（再夹到 [HELMET_MIN]）。 */
    private const val HELMET_CAVITY_DEPTH = 0.55

    /** 盔状倍增系数的下限：暗腔不能把冕流压成纯黑（否则读成"裂缝"）。 */
    private const val HELMET_MIN = 0.55

    /** 盔状倍增系数的上限。 */
    private const val HELMET_MAX = 1.45

    /** 亮环上的针状体幅度（±22%）。 */
    private const val SPICULE_RIM_AMPLITUDE = 0.22

    /** 盔状冕流的相位通道号。 */
    private const val HELMET_PHASE_CHANNEL = 10

    /** 针状体的相位通道号。 */
    private const val SPICULE_PHASE_CHANNEL = 9

    /** 贴图边界的淡出起点（归一化进度）。0.88 ⇒ 最后 12% 半径收掉直角边。 */
    private const val BOUNDARY_FADE_START = 0.80
}


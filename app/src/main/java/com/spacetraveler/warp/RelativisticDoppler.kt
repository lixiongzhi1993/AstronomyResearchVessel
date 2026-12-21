package com.spacetraveler.warp

import com.spacetraveler.drive.ThrottleTier
import kotlin.math.acos
import kotlin.math.exp
import kotlin.math.expm1
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * 相对论多普勒：速度档 → `β` → 多普勒因子 `D` → **光谱位移后的颜色**。
 *
 * ## 为什么重做（2026-12-06 负责人需求 3a）
 *
 * 旧实现（[WarpShearVision] 的 `FRONT_RGB` / `REAR_RGB` 两张手调色表）只保证
 * "越高速越蓝 / 越红"，没有任何物理依据：档与档之间是拍脑袋的色相，
 * 前后两片各一个**单色**，同一片里方向不同也没有差别。
 *
 * 现在改为照 [Relativity Park](https://rivendell.dmitrybrant.com/relativity/) 的做法
 * （MIT，`dbrant/relativity`，README 的「The computation」一节）：
 *
 * 1. 把天光看成**光谱**（5800 K 黑体照射下的一块反射率），按 `D` 做波长位移
 *    （`λ_观测 = λ_发出 / D`）；
 * 2. 位移后的光谱对 **CIE 1931 配色函数**重新积分，得到新的三刺激值，再转线性 sRGB；
 * 3. 整条链对 `D` 是光滑的，所以颜色随 `D` 连续变化 —— 不需要"档 → 色"的对照表。
 *
 * 配色函数用 Wyman–Sloan–Shirley (JCGT 2013) 的**解析多瓣拟合**（公开文献，
 * 见 `algorithm-provenance.mdc` 第 1 档），不依赖任何第三方代码。
 *
 * ## 速度 → `β` 的映射（负责人钉死两个端点 + 我选的分度方式）
 *
 * 飞船是**超光速**的，`β = v/c` 没有字面意义；这里 `β` 只作为"红移有多强"的无量纲标尺。
 *
 * | 档 | `β` | 依据 |
 * | --- | --- | --- |
 * | 巡航（`SUBLIGHT` / `SUPERCRUISE`） | `0` | 需求："巡航速度无红移现象" |
 * | 最低跃迁档 `JUMP_STELLAR` | `0.12` | 需求："跃迁速度最低红移值 v/c = 12.00%" |
 * | 顶档 `JUMP_OBSERVABLE`（75.72 Mly/s） | `0.9999` | 需求："上限为 99.99%" |
 *
 * 中间六档**按快度（rapidity）`η = artanh β` 等分**。理由是可读性：
 * `D = √((1+β)/(1−β))`，`log D` 与 `η` 严格成正比，所以按 `η` 等分等价于
 * "每升一档，画面变化量相同"。若按 `β` 等分，前几档几乎看不出差别，
 * 而最后两档之间 `D` 会从 35 跳到 141（色调直接跳一截）。
 *
 * | 档 | `β` | 前向 `D` | 后向 `D` |
 * | --- | --- | --- | --- |
 * | 恒星际 | 0.120 | 1.13 | 0.886 |
 * | 星区 | 0.670 | 2.25 | 0.445 |
 * | 星系内 | 0.905 | 4.49 | 0.223 |
 * | 星系际 | 0.975 | 8.94 | 0.112 |
 * | 星系群 | 0.994 | 17.8 | 0.056 |
 * | 星系团 | 0.9984 | 35.6 | 0.028 |
 * | 超星系团 | 0.9996 | 70.9 | 0.014 |
 * | 可观测宇宙 | 0.9999 | 141.4 | 0.0071 |
 *
 * ## 为什么必须逐方向算（而不是"前一片蓝、后一片红"）
 *
 * `D = 1 / (γ (1 − β cosθ))`。`β ≈ 1` 时 `γ` 很大，所以除正前方一个**很窄**的锥
 * （`β = 0.9999` 时半角只有 **9.6°**，见 [blueshiftConeHalfAngleDegrees]）之外，
 * 整个天空都是**红移**的 —— 这就是相对论"探照灯效应"：正前方一团刺眼的蓝白，
 * 侧后方一片压暗的深红。旧实现把这条连续曲线拍成两段常数，
 * 结果"侧视舷窗"（最常见的看出去方向）什么都看不出来。
 *
 * ## 加法层画不出"变暗"
 *
 * 物理上极端红移的结果是**变暗到黑**（`T_观测 = D × T`，`D = 0.007` 时可见光几乎为零）。
 * 本项目窗外的前景层全是加法（[com.spacetraveler.universe.SkyLayerDrawStyle]），
 * 加法只能加亮、不能减暗。所以对外提供两种取色：
 *
 * - [shiftRgb]：**含亮度**（物理正确、能变暗）—— 给将来有半透明 / 着色器通道的路径，
 *   也是"红移到黑"这条现象的数值判据；
 * - [chromaticRgb]：**只保色相**（归一化到最亮通道 = 255）—— 给现在的加法遮罩用。
 *   极端红移因此画成"饱和深红"而不是全黑。这是**渲染能力的限制**，不是物理结论；
 *   真机 GPU 版（`gpu-dual-path.mdc`）可以换回 [shiftRgb]。
 *
 * ## 一句话口径
 *
 * 这里的每个函数都是纯函数、无状态、可在 JVM 上断言；组合根只负责
 * "每帧算一个 `β`"。
 */
object RelativisticDoppler {

    /**
     * 最低跃迁档的 `β`（负责人 2026-12-06 指定：`v/c = 12.00%`）。
     *
     * 它是**设定值**，不是"飞船速度 ÷ 光速"：飞船实际是超光速的（顶档 75.72 Mly/s）。
     */
    const val BETA_LOWEST_WARP: Float = 0.12f

    /** 顶档（可观测宇宙跃迁）的 `β`：负责人指定 `99.99%`。 */
    const val BETA_TOP_WARP: Float = 0.9999f

    /**
     * 位移后可见光已经几乎为零、色相失去意义的判据（相对 5800 K 的亮度比）。
     *
     * `D = 0.11` 时相对亮度约 `9e-5`（实测于本模块的光谱积分）；
     * 在这个量级上再分"红得多红"只会在 8 位色阶上跳来跳去，
     * 所以统一退回 [DEEPEST_RED_RGB]。
     */
    private const val NEAR_BLACK_LUMINANCE = 1e-4f

    /**
     * 显示级的**色相夸张系数**（`1` = 不夸张）。
     *
     * `β = 0.12` 的真实色偏在低不透明度的加法遮罩上很淡（`D = 1.13`，5800 K → 6550 K），
     * 而负责人要的是"能一眼读出来的红移现象"。这里把人眼看到的色差放大
     * [CHROMA_DISPLAY_GAIN] 倍再上屏。
     *
     * 这是与色调映射同一性质的**显示变换**：数值链 [shiftRgb] 仍是物理的，
     * 只有 [chromaticRgb] 这条"上屏路径"乘它。
     */
    const val CHROMA_DISPLAY_GAIN: Float = 2.2f

    /**
     * 人眼适应的时间常数（秒）：Relativity Park 用 0.3 s，同一量级下不闪。
     */
    const val ADAPTATION_SECONDS: Float = 0.3f

    /**
     * 窗外光线补偿的上限（倍）。
     *
     * 1.5：顶档侧后方被 `D⁴` 压暗到千分之一以下，仍需能分辨出"红还在"；
     * 再高会把加法遮罩推过 `CENTER_CEILING`，变成一片糊的亮斑。
     */
    const val EXTERIOR_LIGHT_BOOST_MAX: Float = 1.5f

    /**
     * 某一个速度档的 `β`。
     *
     * - `SUBLIGHT` / `SUPERCRUISE` → `0`（需求：巡航无红移）；
     * - 跃迁档 → 快度等分（见类注释的映射表）。
     *
     * @param tier 速度档
     * @return `0..0.9999`
     */
    fun betaOf(tier: ThrottleTier): Float {
        if (!tier.isJump) return 0f
        val index = tier.ordinal - ThrottleTier.JUMP_STELLAR.ordinal
        val lastIndex = ThrottleTier.JUMP_OBSERVABLE.ordinal - ThrottleTier.JUMP_STELLAR.ordinal
        val fraction = if (lastIndex <= 0) 1f else (index.toFloat() / lastIndex).coerceIn(0f, 1f)
        val lowRapidity = rapidity(BETA_LOWEST_WARP)
        val highRapidity = rapidity(BETA_TOP_WARP)
        return tanh(lowRapidity + (highRapidity - lowRapidity) * fraction)
    }

    /**
     * 快度 `η = artanh β`（无量纲）。
     *
     * @param beta `0 ≤ β < 1`；越界会夹到 `0.999999`
     */
    fun rapidity(beta: Float): Float {
        val clamped = beta.coerceIn(0f, 0.999999f)
        return 0.5f * ln((1f + clamped) / (1f - clamped))
    }

    /**
     * 洛伦兹因子 `γ = 1/√(1−β²)`。
     *
     * @param beta `0 ≤ β < 1`
     */
    fun gamma(beta: Float): Float {
        val clamped = beta.coerceIn(0f, 0.999999f)
        return 1f / sqrt(1f - clamped * clamped)
    }

    /**
     * 多普勒因子 `D = 1 / (γ (1 − β cosθ))`。
     *
     * @param beta 速度比 `0..0.9999`
     * @param cosTheta 视线与船头的夹角余弦：`+1` 正前、`0` 侧向、`−1` 正后
     * @return `D > 0`；`D > 1` 蓝移、`D < 1` 红移、`D = 1` 无位移
     */
    fun dopplerFactor(beta: Float, cosTheta: Float): Float {
        val clampedBeta = beta.coerceIn(0f, 0.9999f)
        if (clampedBeta <= 0f) return 1f
        val cos = cosTheta.coerceIn(-1f, 1f)
        val denominator = gamma(clampedBeta) * (1f - clampedBeta * cos)
        if (!(denominator > 1e-6f)) return 1f
        return 1f / denominator
    }

    /**
     * 探照灯效应下的辐射增亮：`D⁴`（bolometric beaming，Relativity Park 同一条定律）。
     *
     * 正前方 `D = 141` 时是 `4×10⁸` 倍 —— 物理上就是"gamma 波段糊脸"，
     * 所以**必须**配上人眼适应 [adaptationStep]，否则加法层直接把画面烧成白板。
     *
     * @param doppler 多普勒因子
     * @param ceiling 上限（默认 8：再亮也只是"过曝"，不必继续算）
     */
    fun beamingGain(doppler: Float, ceiling: Float = 8f): Float {
        if (!(doppler > 0f) || !doppler.isFinite()) return 1f
        val squared = doppler * doppler
        val fourth = squared * squared
        return fourth.coerceIn(0f, ceiling)
    }

    /**
     * 人眼适应的一步（纯函数，组合根每帧喂一次）。
     *
     * 遮罩同时受"前向暴涨亮"和"后向暴跌亮"挤压，画面上会失去层次。Relativity Park
     * 的做法是：取视场内 `log` 平均增亮倍数，用 0.3 s 时间常数**追上它**，
     * 只调整体亮度、不改前后梯度。这里照抄成一个可单测的纯函数。
     *
     * @param current 当前适应增益
     * @param target 目标增益（通常 `1 / logAverageBeaming`）
     * @param deltaSeconds 本帧秒数；非正 / 非有限时原样返回
     * @param timeConstantSeconds 时间常数（秒），默认 [ADAPTATION_SECONDS]
     */
    fun adaptationStep(
        current: Float,
        target: Float,
        deltaSeconds: Float,
        timeConstantSeconds: Float = ADAPTATION_SECONDS,
    ): Float {
        if (!(deltaSeconds > 0f) || !deltaSeconds.isFinite()) return current
        if (!target.isFinite()) return current
        val tau = if (timeConstantSeconds > 0f) timeConstantSeconds else ADAPTATION_SECONDS
        val alpha = 1f - exp(-deltaSeconds / tau)
        return current + (target - current) * alpha
    }

    /**
     * 窗外光线补偿系数（`1..[EXTERIOR_LIGHT_BOOST_MAX]`）。
     *
     * 需求："如果窗外由于光线不足导致红移现象不明显，可以酌情增加外部光照"。
     * 物理上 `β → 1` 时侧后方整体被压暗（`D⁴ beaming`），窗外越来越黑；
     * 这里给出一条**单调**补偿曲线，让"红移还在、但看得见"。
     *
     * 用 `β²`（`= 1 − 1/γ²`，相对论动能占比的同构量）而不是 `β`：
     * 低档（0.12）几乎不补（1.02），顶档补到 1.5 倍。
     *
     * @param beta 速度比
     */
    fun exteriorLightGain(beta: Float): Float {
        val clamped = beta.coerceIn(0f, 1f)
        return 1f + (EXTERIOR_LIGHT_BOOST_MAX - 1f) * clamped * clamped
    }

    /**
     * 把一条 `0xRRGGBB` 颜色按多普勒因子 `D` 位移（**含亮度**，物理口径）。
     *
     * @param rgb 发出的颜色（sRGB 8 位）
     * @param doppler 多普勒因子；`1` ≈ 恒等（误差 ≤ 3 级，来自三原色近似的白平衡残差）
     * @return 观测到的颜色（sRGB 8 位，已夹紧）
     */
    fun shiftRgb(rgb: Int, doppler: Float): Int {
        val linear = linearOf(rgb)
        val observed = observedLinear(linear, doppler) ?: return 0
        return pack(
            encodeSrgb(observed[0].coerceIn(0f, 1f)),
            encodeSrgb(observed[1].coerceIn(0f, 1f)),
            encodeSrgb(observed[2].coerceIn(0f, 1f)),
        )
    }

    /**
     * 只保**色相**的位移（归一化到最亮通道 = 255），给加法遮罩用。
     *
     * 把色相偏离最亮通道的分量放大 [CHROMA_DISPLAY_GAIN] 倍（见该常量的说明）。
     * 可见光已几乎为零时（极端红移）退回 [DEEPEST_RED_RGB]：加法层画不出"变暗"。
     *
     * @param rgb 发出的颜色（sRGB 8 位）
     * @param doppler 多普勒因子
     */
    fun chromaticRgb(rgb: Int, doppler: Float): Int {
        val observed = observedLinear(linearOf(rgb), doppler) ?: return DEEPEST_RED_RGB
        return chromaticOfObserved(observed)
    }

    /**
     * 把 [observedLinear] 的四分量结果做成"只保色相"的显示色。
     *
     * 从 [chromaticRgb] 里抽出来，是因为 1 维色表（[DopplerColorTable]）插值出的是
     * **线性四分量**，最后这一段（归一化 → 色相夸张 → sRGB 编码）必须与直接积分**逐位共用**，
     * 否则表路径与参照实现会各有一套取整规则。
     *
     * @param observed `[r, g, b, 相对亮度]`，见 [observedLinear]
     * @return `0xRRGGBB`；亮度退化 / 最亮通道非正时返回 [DEEPEST_RED_RGB]
     */
    internal fun chromaticOfObserved(observed: FloatArray): Int =
        chromaticOfComponents(observed[0], observed[1], observed[2])

    /**
     * [chromaticOfObserved] 的标量版本（查表路径用，避免每顶点分配一个 `FloatArray`）。
     *
     * @param red 线性 `r`（可负：超出 sRGB 色域）
     * @param green 线性 `g`
     * @param blue 线性 `b`
     * @return `0xRRGGBB`；最亮通道非正时返回 [DEEPEST_RED_RGB]
     */
    internal fun chromaticOfComponents(red: Float, green: Float, blue: Float): Int {
        val maximum = max(red, max(green, blue))
        if (!(maximum > 0f)) return DEEPEST_RED_RGB
        var r = (red / maximum).coerceAtLeast(0f)
        var g = (green / maximum).coerceAtLeast(0f)
        var b = (blue / maximum).coerceAtLeast(0f)
        // 色相夸张：以"最亮通道 = 1"为支点把偏离拉开，再夹回 0..1
        r = (1f + (r - 1f) * CHROMA_DISPLAY_GAIN).coerceIn(0f, 1f)
        g = (1f + (g - 1f) * CHROMA_DISPLAY_GAIN).coerceIn(0f, 1f)
        b = (1f + (b - 1f) * CHROMA_DISPLAY_GAIN).coerceIn(0f, 1f)
        return pack(encodeSrgb(r), encodeSrgb(g), encodeSrgb(b))
    }

    /**
     * 该档在**正前方**的色相（`0xRRGGBB`）：遮罩中轴用它。
     *
     * @param tier 速度档；非跃迁档返回中性白（无红移）
     */
    fun frontChromatic(tier: ThrottleTier): Int = directionChromatic(betaOf(tier), 1f)

    /**
     * 该档在**正后方**的色相（`0xRRGGBB`）。
     *
     * @param tier 速度档；非跃迁档返回中性白（无红移）
     */
    fun rearChromatic(tier: ThrottleTier): Int = directionChromatic(betaOf(tier), -1f)

    /**
     * 某个方向上的色相：`cosTheta` 是视线与船头的夹角余弦。
     *
     * 这是遮罩**逐顶点**取色的入口 —— 同一片遮罩里不同方向因此不再同色，
     * "侧视看不到红移"那条缺陷由它修掉。
     *
     * @param beta 速度比
     * @param cosTheta `+1` 正前、`0` 侧向、`−1` 正后
     */
    fun directionChromatic(beta: Float, cosTheta: Float): Int =
        chromaticRgb(NEUTRAL_SKY_RGB, dopplerFactor(beta, cosTheta))

    /**
     * [directionChromatic] 的**热路径等价实现**：先算 `D`，再查 [DopplerColorTable]。
     *
     * 两者只差"色相怎么得到"：这里查 1 维表，那里现场做 81 波段两遍积分。
     * 数学上同一个函数（`D` 是唯一输入，见 [DopplerColorTable] 的类注释），
     * 8-bit 偏差由单测锁在 ≤ 1 级（色域夹紧窄带 ≤ 6 级）。
     *
     * 只对**基色 = [NEUTRAL_SKY_RGB]** 成立 —— 遮罩是唯一调用方；别的基色请用
     * [shiftRgb] / [chromaticRgb] 的现场积分。
     *
     * @param beta 速度比 `0..0.9999`
     * @param cosTheta `+1` 正前、`0` 侧向、`−1` 正后
     */
    internal fun directionChromaticFast(beta: Float, cosTheta: Float): Int =
        DopplerColorTable.chromatic(dopplerFactor(beta, cosTheta))

    /**
     * 蓝移锥的**半角**（度）：`D > 1` 的方向范围，超出它就是红移。
     *
     * 由 `1 − β cosθ < 1/γ` 解出 `cosθ > (1 − 1/γ)/β`。`β = 0.9999` 时只有 **9.61°** ——
     * 这是"探照灯效应"最直接的读数，调试与单测都用它。
     *
     * @param beta 速度比
     * @return `0..180`；`β = 0` 时返回 180（处处无位移）
     */
    fun blueshiftConeHalfAngleDegrees(beta: Float): Float {
        val clamped = beta.coerceIn(0f, 0.9999f)
        if (clamped <= 1e-6f) return 180f
        val threshold = (1f - 1f / gamma(clamped)) / clamped
        val cosine = threshold.coerceIn(-1f, 1f)
        return Math.toDegrees(acos(cosine).toDouble()).toFloat()
    }

    // ---------------------------------------------------------------- 光谱管线

    /**
     * 光谱位移后再积分，得到**相对 5800 K 白**的线性 sRGB。
     *
     * ## 计算顺序（每一步都对得上类注释的 1–2 条）
     *
     * 1. 黑体：观测到的光谱是 `B(λ·D; T₀)`，等价于**温度乘 `D`** 的黑体
     *    （维恩位移：`B(λD, T) ∝ B(λ, T·D)`）—— 这是"位移"的物理等价写法，
     *    好处是永远不会因为"光谱被移出可见区"而整块变零；
     * 2. 反射率：三个高斯瓣叠在一条宽中性底上（底不能为 0，否则"中性白"一移位就塌）；
     * 3. 观测光谱 = 黑体 × 反射率(λ·D)；
     * 4. 对 CIE 1931 配色函数积分 → XYZ → 线性 sRGB；
     * 5. 除以"纯白在 `D = 1`"的同一积分，使静止时约为恒等。
     *
     * 黑体用**对数空间**算（先减最大值再取指数）：`T` 从 5800 K 到 82 万 K、
     * 或低到 41 K，直接算指数会溢出或全为 0。
     *
     * @param linear 发出的线性 sRGB（三分量，`0..1`）
     * @param doppler 多普勒因子
     * @return 四分量 `[r, g, b, 相对亮度 y / y_ref]`（前三个可为负：表示超出 sRGB 色域）；
     *   可见光几乎为零时返回 `null`
     */
    private fun observedLinear(linear: FloatArray, doppler: Float): FloatArray? {
        if (!(doppler > 0f) || !doppler.isFinite()) {
            return floatArrayOf(linear[0], linear[1], linear[2], 1f)
        }
        val temperature = ILLUMINANT_KELVIN * doppler
        var maxLog = -Double.MAX_VALUE
        for (sample in 0 until SPECTRUM_SAMPLES) {
            val log = logPlanck(wavelengthAt(sample), temperature)
            if (log > maxLog) maxLog = log
        }
        if (!maxLog.isFinite()) return null
        var x = 0.0
        var y = 0.0
        var z = 0.0
        for (sample in 0 until SPECTRUM_SAMPLES) {
            val observedNm = wavelengthAt(sample)
            val planck = exp(logPlanck(observedNm, temperature) - maxLog)
            val reflectance = reflectanceAt((observedNm * doppler).toFloat(), linear)
            if (reflectance <= 0f) continue
            val intensity = (planck * reflectance).toDouble()
            x += intensity * colorMatchX(observedNm)
            y += intensity * colorMatchY(observedNm)
            z += intensity * colorMatchZ(observedNm)
        }
        val reference = whiteReference
        val red = (3.2406 * x - 1.5372 * y - 0.4986 * z) / reference[0]
        val green = (-0.9689 * x + 1.8758 * y + 0.0415 * z) / reference[1]
        val blue = (0.0557 * x - 0.2040 * y + 1.0570 * z) / reference[2]
        if (!red.isFinite() || !green.isFinite() || !blue.isFinite()) return null
        // 可见光亮度已经低到 8 位色阶上无意义：色相不再有定义（极端红移）
        val relativeLuminance = (y / referenceLuminance).toFloat()
        if (relativeLuminance < NEAR_BLACK_LUMINANCE) return null
        return floatArrayOf(
            red.toFloat(),
            green.toFloat(),
            blue.toFloat(),
            relativeLuminance,
        )
    }

    /**
     * **[NEUTRAL_SKY_RGB] 在 `doppler` 下的线性四分量**（供 [DopplerColorTable] 建表）。
     *
     * 与 [observedLinear] 同一套公式，只是基色固定成"中性天光"：
     * 色相因此只是 `D` 的一维函数，这张表才有意义。
     *
     * @param doppler 多普勒因子；可见光几乎为零时返回 `null`（调用方据此判定兜底色边界）
     */
    internal fun neutralObserved(doppler: Float): FloatArray? =
        observedLinear(NEUTRAL_LINEAR, doppler)

    /** [NEUTRAL_SKY_RGB] 的线性三通道（懒建：建表只用它一次）。 */
    private val NEUTRAL_LINEAR: FloatArray by lazy { linearOf(NEUTRAL_SKY_RGB) }

    /** 第 `sample` 个采样点的波长（nm）。 */
    private fun wavelengthAt(sample: Int): Double = WAVELENGTH_START_NM + sample * WAVELENGTH_STEP_NM

    /**
     * 普朗克函数（相对值，省略常数因子），**对数空间**输出。
     *
     * `log B = −5 ln λ − ln(e^{c₂/(λT)} − 1)`。指数量级过大时（`λT` 很小）夹到 700，
     * 避免 `expm1` 溢出成 `Infinity`。
     */
    private fun logPlanck(wavelengthNm: Double, temperatureKelvin: Double): Double {
        val exponent = SECOND_RADIATION_CONSTANT_NM_KELVIN / (wavelengthNm * temperatureKelvin)
        return -5.0 * ln(wavelengthNm) - ln(expm1(exponent.coerceAtMost(700.0)))
    }

    /**
     * 三个高斯瓣叠在一条宽中性底上的反射率。
     *
     * 底色 [REFLECTANCE_FLOOR] 不能为 0：纯三峰反射率在 `D` 稍大时整块塌进 UV，
     * 颜色会突然变黑（2026-12-06 试算：`D = 2.25` 时整块 `(0,0,0)`）。
     *
     * @param emittedNm 发出端波长（nm）
     * @param linear 三分量权重
     */
    private fun reflectanceAt(emittedNm: Float, linear: FloatArray): Float {
        var value = REFLECTANCE_FLOOR
        for (primary in 0 until 3) {
            val offset = (emittedNm - PRIMARY_CENTERS_NM[primary]) / PRIMARY_SIGMAS_NM[primary]
            // 超出 4 个标准差的峰贡献小于 3e-4，直接跳过能省掉大部分 exp
            if (offset > 4f || offset < -4f) continue
            value += linear[primary] * exp(-0.5f * offset * offset)
        }
        return value
    }

    /** CIE 1931 `x̄(λ)`：Wyman–Sloan–Shirley (JCGT 2013) 多瓣拟合。 */
    private fun colorMatchX(wavelengthNm: Double): Double =
        1.056 * multiLobe(wavelengthNm, 599.8, 37.9, 31.0) +
            0.362 * multiLobe(wavelengthNm, 442.0, 16.0, 26.7) -
            0.065 * multiLobe(wavelengthNm, 501.1, 20.4, 26.2)

    /** CIE 1931 `ȳ(λ)`（同一份拟合）。 */
    private fun colorMatchY(wavelengthNm: Double): Double =
        0.821 * multiLobe(wavelengthNm, 568.8, 46.9, 40.5) +
            0.286 * multiLobe(wavelengthNm, 530.9, 16.3, 31.1)

    /** CIE 1931 `z̄(λ)`（同一份拟合）。 */
    private fun colorMatchZ(wavelengthNm: Double): Double =
        1.217 * multiLobe(wavelengthNm, 437.0, 11.8, 36.0) +
            0.681 * multiLobe(wavelengthNm, 459.0, 26.0, 13.8)

    /** 非对称高斯瓣：`λ < μ` 用 `sigmaLow`、`λ ≥ μ` 用 `sigmaHigh`（Wyman 拟合的标准写法）。 */
    private fun multiLobe(wavelengthNm: Double, centerNm: Double, sigmaLow: Double, sigmaHigh: Double): Double {
        val sigma = if (wavelengthNm < centerNm) sigmaLow else sigmaHigh
        val offset = (wavelengthNm - centerNm) / sigma
        return exp(-0.5 * offset * offset)
    }

    /** `0xRRGGBB` → 线性空间三分量 `0..1`（sRGB 逆变换）。 */
    private fun linearOf(rgb: Int): FloatArray =
        floatArrayOf(
            decodeSrgb((rgb shr 16) and 0xFF),
            decodeSrgb((rgb shr 8) and 0xFF),
            decodeSrgb(rgb and 0xFF),
        )

    /** sRGB 8 位 → 线性 `0..1`。 */
    private fun decodeSrgb(value: Int): Float {
        val normalized = value.coerceIn(0, 255) / 255f
        return if (normalized <= 0.04045f) {
            normalized / 12.92f
        } else {
            Math.pow(((normalized + 0.055) / 1.055).toDouble(), 2.4).toFloat()
        }
    }

    /** 线性 `0..1` → sRGB 8 位。 */
    private fun encodeSrgb(value: Float): Int {
        val clamped = value.coerceIn(0f, 1f)
        val encoded =
            if (clamped <= 0.0031308f) {
                clamped * 12.92f
            } else {
                1.055f * Math.pow(clamped.toDouble(), 1.0 / 2.4).toFloat() - 0.055f
            }
        return (encoded * 255f + 0.5f).toInt().coerceIn(0, 255)
    }

    /** 打包 `0xRRGGBB`。 */
    private fun pack(red: Int, green: Int, blue: Int): Int =
        (red shl 16) or (green shl 8) or blue

    /**
     * "纯白"在 `D = 1` 时的积分结果（三分量）：作为白平衡基准。
     *
     * 除以它的意义是"静止时一个像素都不改"。不用"基色自己"做基准 ——
     * 那样 `D = 1` 会得到纯白，基色自身的色相被抹掉。
     */
    private val whiteReference: DoubleArray by lazy {
        val linear = floatArrayOf(1f, 1f, 1f)
        val temperature = ILLUMINANT_KELVIN
        var maxLog = -Double.MAX_VALUE
        for (sample in 0 until SPECTRUM_SAMPLES) {
            val log = logPlanck(wavelengthAt(sample), temperature)
            if (log > maxLog) maxLog = log
        }
        var x = 0.0
        var y = 0.0
        var z = 0.0
        for (sample in 0 until SPECTRUM_SAMPLES) {
            val observedNm = wavelengthAt(sample)
            val planck = exp(logPlanck(observedNm, temperature) - maxLog)
            val reflectance = reflectanceAt(observedNm.toFloat(), linear)
            val intensity = (planck * reflectance).toDouble()
            x += intensity * colorMatchX(observedNm)
            y += intensity * colorMatchY(observedNm)
            z += intensity * colorMatchZ(observedNm)
        }
        doubleArrayOf(
            (3.2406 * x - 1.5372 * y - 0.4986 * z).coerceAtLeast(1e-9),
            (-0.9689 * x + 1.8758 * y + 0.0415 * z).coerceAtLeast(1e-9),
            (0.0557 * x - 0.2040 * y + 1.0570 * z).coerceAtLeast(1e-9),
        )
    }

    /** 白平衡基准的亮度分量（判"可见光是否几乎为零"用）。 */
    private val referenceLuminance: Double by lazy { whiteReference[1] }

    /** 光谱采样数：380–780 nm、步长 5 nm（CIE 可见光区间的标准粗采样）。 */
    private const val SPECTRUM_SAMPLES = 81

    /** 光谱采样起点（nm）。 */
    private const val WAVELENGTH_START_NM = 380.0

    /** 光谱采样步长（nm）。 */
    private const val WAVELENGTH_STEP_NM = 5.0

    /** 第二辐射常数 `c₂ = hc/k`（nm·K）。 */
    private const val SECOND_RADIATION_CONSTANT_NM_KELVIN = 1.4387769e7

    /**
     * 照射天光用的黑体温度（K）。
     *
     * 5800 K 与 Relativity Park 用的太阳照明一致；它只影响"中性白"落在哪，
     * 不影响 `D` 带来的色偏方向。
     */
    private const val ILLUMINANT_KELVIN = 5800.0

    /** 三个原色的中心波长（nm）：sRGB 三通道的代表波长。 */
    private val PRIMARY_CENTERS_NM = floatArrayOf(610f, 545f, 455f)

    /**
     * 三个原色的高斯宽度（nm）。
     *
     * 取 95 / 80 / 72 而不是更窄的 50 / 42 / 38：窄峰在 `D = 1.13` 时就会把整个红通道
     * 推进绿区（2026-12-06 试算：红分量从 1.0 掉到 0.08，一档跳成纯蓝）。
     * 真实表面反射率是宽的，60–100 nm 才符合"近白表面"的观感。
     */
    private val PRIMARY_SIGMAS_NM = floatArrayOf(95f, 80f, 72f)

    /**
     * 反射率的中性底（无量纲）。
     *
     * 0.5：与三个高斯的峰值同量级 ⇒ 近白表面在位移时"整体色调随温度走"，
     * 而不是"三个峰各自跑掉"。取 0 会让 `D = 2.25` 直接变全黑（试算记录见 [reflectanceAt]）。
     */
    private const val REFLECTANCE_FLOOR = 0.5f

    /**
     * "中性天光"的基色（`0xRRGGBB`）：5800 K 太阳光在 sRGB 下的近似暖白。
     *
     * 遮罩要把**中性白光**位移成什么颜色，所以基色取白而不是某一颗星的颜色：
     * 位移是线性的，任何星色都可以用 [shiftRgb] 单独算。
     */
    const val NEUTRAL_SKY_RGB: Int = 0xFFF6EA

    /**
     * 极端红移（可见光已几乎为零）时加法层用的颜色：饱和深红，而不是纯黑。
     *
     * 绿 / 蓝取 0：这样"档越高越红"在**逐通道**上仍然单调（`WarpShearVisionTest`
     * 锁的就是这条），不会因为退回兜底色而让绿分量回弹。
     */
    const val DEEPEST_RED_RGB: Int = 0x800000

    /**
     * 调试读数用的一个快照：某个档位下前 / 后向的 `D` 与色相。
     *
     * @param beta `β`
     * @param frontDoppler 前向 `D`
     * @param rearDoppler 后向 `D`
     * @param coneHalfAngleDegrees 蓝移锥半角（度）
     * @param frontRgb 前向色相 `0xRRGGBB`
     * @param rearRgb 后向色相 `0xRRGGBB`
     */
    data class Probe(
        val beta: Float,
        val frontDoppler: Float,
        val rearDoppler: Float,
        val coneHalfAngleDegrees: Float,
        val frontRgb: Int,
        val rearRgb: Int,
    )

    /**
     * 收集一个档位的读数（调试指令用）。
     *
     * @param tier 速度档
     */
    fun probe(tier: ThrottleTier): Probe {
        val beta = betaOf(tier)
        return Probe(
            beta = beta,
            frontDoppler = dopplerFactor(beta, 1f),
            rearDoppler = dopplerFactor(beta, -1f),
            coneHalfAngleDegrees = blueshiftConeHalfAngleDegrees(beta),
            frontRgb = directionChromatic(beta, 1f),
            rearRgb = directionChromatic(beta, -1f),
        )
    }
}

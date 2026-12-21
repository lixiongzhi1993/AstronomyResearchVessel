package com.spacetraveler.blackhole

import com.spacetraveler.celestial.color.LinearColor
import com.spacetraveler.celestial.color.blackbodyLinearColor
import com.spacetraveler.math.SeededNoise
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 吸积盘的**辐射模型**：温度剖面 + 湍流 + 相对论频移（多普勒 + 引力红移）。
 *
 * ## 它替代了什么
 *
 * 旧实现（[com.spacetraveler.star.AccretionRing]）是一张"极坐标强度图"：阴影内为 0、
 * 0.45 处一圈高斯细环、外面按 `r^-2.2` 衰减，再叠几条角向条纹。那是**从正面看的平面示意**，
 * 没有盘面倾角、没有透镜、没有相对论频移 —— 一旦镜头离开"正对盘面"就露馅。
 *
 * 这里的模型是**三维的**：温度只依赖盘面半径，亮度依赖"光子离开盘面时的方向与
 * 盘面物质速度的夹角"，所以同一个半径上朝观察者运动的一侧更亮、更蓝。
 *
 * ## 温度剖面
 *
 * `T(r) ∝ (r_in/r)^{3/4} · (1 − √(r_in/r))^{1/4}`（Novikov–Thorne 薄盘的牛顿化近似，
 * 见 Shakura & Sunyaev 1973 的标准写法）。它在 `r = 49/36 · r_in ≈ 1.361 r_in` 处取极大，
 * 内缘处因为 `(1 − √(r_in/r))` 归零而降温 —— 这正是"内缘不是最亮"的物理原因。
 *
 * ## 为什么亮度是 `T⁴`
 *
 * 玻尔兹曼：单位面积的辐射通量 `∝ T⁴`。多普勒 / 引力红移按 Liouville 定理
 * 同时改"温度"和"强度"：`T_obs = g·T`、`I_obs = g⁴·I`。用同一个 `g` 两处相乘，
 * 蓝色一侧才不会出现"很亮但不蓝"或"很蓝但不亮"的假象。
 *
 * ## 画面温度 ≠ 物理亮温
 *
 * 工程里黑洞盘温取 `SystemCenterKind.BLACK_HOLE_DISK_TEMPERATURE_K = 3×10⁵ K`
 * （见那里的注释：那是为了让黑洞系统里的行星有可读的温度，不是盘面的真实温度）。
 * 可见光色标定（`blackbodyLinearColor`）只覆盖 1500–40000 K，3×10⁵ K 会一律钳成同一个蓝白。
 * 所以**画面**用一个独立的显示峰值 [DISPLAY_PEAK_TEMPERATURE_K]，剖面形状与物理量一致，
 * 只把绝对温度换成可见光能分辨的量级。这是**显示参数**，不参与任何模拟判定
 * （行星温度、光度仍走 `SystemCenterKind` 的物理值）。
 */
object AccretionDiskLight {

    /** 盘面内缘半径（史瓦西半径的倍数）：ISCO = 3 R_s。 */
    const val INNER_RADIUS_RS = SchwarzschildLens.ISCO_RADIUS_RS

    /**
     * 盘面外缘半径（史瓦西半径的倍数）：8.5 R_s。
     *
     * 为什么不是常见的 10–80 R_s：薄盘通量按 `r^-3` 衰减，`r = 8.5 R_s` 处只剩峰值的
     * **32%**，再往外是 10% 以下的长尾；而贴图板覆盖的碰撞参数范围由阴影比例决定
     * （[BlackHoleImage.SHADOW_RATIO_IN_IMAGE]），再大会在板边上切出一条直边。
     * 想画更远的盘必须先放大贴图板，那是 [com.spacetraveler.blackhole.BlackHoleGlowPath] 的事。
     */
    const val OUTER_RADIUS_RS = 8.5

    /**
     * 画面温度峰值（K）：3700 K —— **暗金**的主色来源。
     *
     * ## 为什么是 3700 K（2026-11-26，负责人要求吸积盘为暗金色）
     *
     * `blackbodyLinearColor` 返回"最大通道归一化为 1"的相对色，所以这个常量只决定**色相**，
     * 亮度仍由 `flux · g⁴` 与 [com.spacetraveler.blackhole.BlackHoleImage.DEFAULT_EXPOSURE] 决定。
     *
     * 3700 K 配上 [DISPLAY_CHROMA] 的色离度夸张后，盘面本体的线性色约
     * `(1.00, 0.72, 0.42)`、显示值约 `(184, 152, 82)` —— 即"暗金 / 黄铜"。
     *
     * 多普勒把色相沿这条轨迹拉开，而不是推到蓝色平台：
     * - 蓝移侧 `g ≈ 1.21` ⇒ 约 4480 K（浅金 / 米黄，display ≈ (184, 162, 127)），
     * - 红移侧 `g ≈ 0.60` ⇒ 约 2220 K（深橙红，display ≈ (184, 110, 0)）。
     * 两条都落在暖色区，冷的那侧只是更浅、不是更蓝 —— 这正是"暗金色盘"该有的样子。
     *
     * ## 历史值（不要随手改回去）
     *
     * 24 000 K（2026-11-25 之前）两侧都钳在蓝色平台，多普勒色差为 0；
     * 8000 K 给出中性白盘（盘面均值 93），2026-11-26 被负责人判为"灰白、不像吸积盘"。
     */
    const val DISPLAY_PEAK_TEMPERATURE_K = 3_700.0

    /**
     * 盘面黑体色的**色离度夸张倍数**：1.55。
     *
     * 3700 K 附近的黑体色本身已是暖色，但不夸张时经 sRGB 编码会读成"米白"。
     * `luma + (c − luma) × k` 只放大色相、不改亮度剖面，所以暗的一侧不会被压成黑。
     *
     * 1.55 的取值依据（`tools/blackhole/inspect_preview.py` 与 `tools/blackhole/tune_sweep.py`
     * 的同一套公式扫参）：盘面本体显示值 `(184, 152, 82)`（B/R ≈ 0.45），
     * 蓝移侧 `(184, 162, 127)`（B/R ≈ 0.69），红移侧 `(184, 110, 0)`（深橙红）。
     * 再高（1.7+）中间调 B 被钳到 0，盘面变"酱油色"；再低（1.2）盘面回落到米白。
     */
    const val DISPLAY_CHROMA = 1.55

    /**
     * 湍流对通量的调制幅度（±）：0.85。
     *
     * `1 + 0.85 × fbm`，而 `fbm` 的实际标准差约 0.10–0.15（5 层加权平均），
     * 所以盘面亮度被调制约 ±10–13%：静态看起来是"有结构的湍流盘"而不是塑料环，
     * 动画（见 [com.spacetraveler.blackhole.BlackHoleGlowPaths.ANIMATION_PHASE_STEP_RS]）
     * 一帧之间的局部变化约 7–8/255，看得出"在流"。
     *
     * 旧值 0.45 时局部变化只有 3.5/255，实测（360² 预览逐像素比对）接近"看不出在动"。
     * 再大（>1.2）噪声谷底会被钳到 0，盘面开始出现黑斑，像是"盘碎了"。
     */
    const val PATTERN_AMPLITUDE = 0.85

    /**
     * 湍流的"曝光时间"（`R_s/c`）：55。
     *
     * 差分转动把噪声剪成螺旋臂的强度由它决定：太小 = 看不出转动，
     * 太大 = 每隔一两个特征就绕满一圈，螺旋挤成同心圆。
     */
    const val PATTERN_SHEAR_TIME_RS = 55.0

    /** 湍流噪声的种子通道偏移（与星体其它噪声错开）。 */
    private const val PATTERN_SEED_STRIDE = 0x51ED27L

    /** `M = 0.5 R_s`：开普勒速度 `β = √(M/(r − R_s))` 里的质量项。 */
    private const val KEPLERIAN_MASS_RS = 0.5

    /** 剖面峰值（`y = 6/7` 处），用来把形状归一化到 1。 */
    private val PROFILE_PEAK: Double = profile(6.0 / 7.0)

    /**
     * 盘面某一半径处的**画面对温度**（K），不含频移。
     *
     * @param radiusRs 半径（史瓦西半径的倍数）；落在盘面之外返回 0
     * @return 温度（K），0..[DISPLAY_PEAK_TEMPERATURE_K]
     */
    fun temperatureK(radiusRs: Double): Double {
        if (radiusRs <= INNER_RADIUS_RS || radiusRs >= OUTER_RADIUS_RS) return 0.0
        return DISPLAY_PEAK_TEMPERATURE_K * profile(sqrt(INNER_RADIUS_RS / radiusRs)) / PROFILE_PEAK
    }

    /**
     * 盘面某一半径处的**相对通量**（峰值归一化为 1），不含频移与湍流。
     *
     * @param radiusRs 半径（史瓦西半径的倍数）；落在盘面之外返回 0
     */
    fun flux(radiusRs: Double): Double {
        if (radiusRs <= INNER_RADIUS_RS || radiusRs >= OUTER_RADIUS_RS) return 0.0
        val ratio = profile(sqrt(INNER_RADIUS_RS / radiusRs)) / PROFILE_PEAK
        return ratio * ratio * ratio * ratio
    }

    /**
     * 盘面物质的**轨道速度**（`β = v/c`，局部静态观测者测得）。
     *
     * `β = √(M/(r − R_s))`：`r = 3 R_s`（ISCO）处是 0.5c，往外迅速下降。
     * 上限 0.95 只是防御（`r → R_s` 时公式发散，而那里已经在视界以内）。
     *
     * @param radiusRs 半径（史瓦西半径的倍数）
     */
    fun orbitalBeta(radiusRs: Double): Double =
        sqrt(KEPLERIAN_MASS_RS / (radiusRs - SchwarzschildLens.HORIZON_RADIUS_RS).coerceAtLeast(1e-6))
            .coerceAtMost(0.95)

    /**
     * **总频移因子** `g = ν_obs / ν_emit`（远场静态观察者相对盘面物质）。
     *
     * `g = √(1 − R_s/r) / (γ (1 − β cosθ))`：
     * 分子是引力红移（越靠近视界越红），分母是相对论多普勒（朝观察者运动 ⇒ `cosθ > 0` ⇒ `g > 1`）。
     *
     * @param radiusRs 半径（史瓦西半径的倍数）
     * @param orbitalCosine `β̂ · n̂_photon`：轨道速度方向与光子离开方向的夹角余弦（-1..1）
     * @return 频移因子（> 0）；盘面之外返回 0
     */
    fun observedShift(radiusRs: Double, orbitalCosine: Double): Double {
        if (radiusRs <= INNER_RADIUS_RS || radiusRs >= OUTER_RADIUS_RS) return 0.0
        val beta = orbitalBeta(radiusRs)
        val gamma = 1.0 / sqrt((1.0 - beta * beta).coerceAtLeast(1e-9))
        val gravity = sqrt((1.0 - SchwarzschildLens.HORIZON_RADIUS_RS / radiusRs).coerceAtLeast(1e-6))
        val denominator = (gamma * (1.0 - beta * orbitalCosine.coerceIn(-1.0, 1.0)))
        if (denominator <= 1e-9) return 0.0
        return gravity / denominator
    }

    /**
     * 盘面物质在半径 [radiusRs] 处的**开普勒角速度**（`rad / (R_s/c)`）。
     *
     * `Ω = √(M/r³)`，`M = 0.5 R_s`。这个量同时决定两件事，所以单独抽成函数：
     * 1. 差分转动剪切出的螺旋强度（[patternGain] 的静态曝光项）；
     * 2. 动画帧之间花纹扫过的角度（`Δφ = Ω·Δt`，`Δt` 见
     *    [com.spacetraveler.blackhole.BlackHoleGlowPaths.ANIMATION_PHASE_STEP_RS]）。
     *
     * @param radiusRs 半径（史瓦西半径的倍数）；必须 > 0
     * @return 角速度（无量纲，单位是"每 `R_s/c` 弧度"）
     */
    fun orbitalAngularSpeed(radiusRs: Double): Double =
        sqrt(KEPLERIAN_MASS_RS / (radiusRs * radiusRs * radiusRs))

    /**
     * 湍流对通量的调制系数（无量纲，典型 0.55–1.45）。
     *
     * ## 为什么是"被剪切的噪声"而不是几条角向条纹
     *
     * 盘面物质按开普勒角速度 `Ω = √(M/r³)` 差速转动，同一个图案在两圈之后会被拉成螺旋。
     * 这里把噪声采样点取成 `(log r, cos(φ + Ω·T), sin(φ + Ω·T))`：
     * **同一半径整圈相位相同**（所以图案是绕轴的螺旋带，不是散点），
     * 不同半径的相位差随 `Ω(r)` 变（所以带被剪弯）。
     *
     * ## 时间参数与动画
     *
     * [timeRs] 以 `R_s/c` 为单位加在静态曝光时间 [PATTERN_SHEAR_TIME_RS] 上。
     * `timeRs = 0` 时结果与"引入时间参数之前"**逐位相同**（静态烘焙 / 预览基线的口径）。
     * 动画帧就是同一套几何 + 不同 `timeRs` 重新着色（见
     * [com.spacetraveler.blackhole.BlackHoleLensPixels.bakeGeometry]）。
     *
     * 为什么动画**不必**重跑零测地线：光线的路径与时间无关，只有盘面花纹在变；
     * 每帧重跑 ODE 要 5.6 s/帧，而重新着色只要几十毫秒（`gpu-dual-path.mdc` 的取舍）。
     *
     * @param radiusRs 半径（史瓦西半径的倍数）
     * @param azimuthRadians 盘面方位角（弧度，[SchwarzschildLens.diskAzimuthRadians] 给出）
     * @param seed 种子：同一个黑洞永远同一套花纹
     * @param timeRs 动画时间（`R_s/c`，0 = 静态烘焙的那一帧）
     * @return 调制系数，已钳到 ≥ 0
     */
    fun patternGain(
        radiusRs: Double,
        azimuthRadians: Double,
        seed: Long,
        timeRs: Double = 0.0,
    ): Double {
        val omega = orbitalAngularSpeed(radiusRs)
        val sheared = azimuthRadians + omega * (PATTERN_SHEAR_TIME_RS + timeRs)
        val logRadius = kotlin.math.ln(radiusRs / INNER_RADIUS_RS)
        val noise =
            SeededNoise.fbm(
                seed = seed + PATTERN_SEED_STRIDE,
                x = logRadius * PATTERN_RADIAL_FREQUENCY,
                y = cos(sheared) * PATTERN_AZIMUTH_SCALE,
                z = sin(sheared) * PATTERN_AZIMUTH_SCALE,
                frequency = PATTERN_NOISE_FREQUENCY,
                octaves = PATTERN_OCTAVES,
            )
        return (1.0 + PATTERN_AMPLITUDE * noise).coerceAtLeast(0.0)
    }

    /**
     * 盘面某点的**观测辐亮度**（线性 HDR）。
     *
     * 结果 = 黑体色(频移后的温度) × 通量 × 湍流 × g⁴。
     * 盘面之外与遮蔽区一律写 0（调用方不需要再判）。
     *
     * @param radiusRs 半径（史瓦西半径的倍数）
     * @param orbitalCosine `β̂ · n̂_photon`（-1..1）
     * @param azimuthRadians 盘面方位角（弧度）
     * @param seed 湍流种子
     * @param out 复用的输出实例
     * @param timeRs 动画时间（`R_s/c`，0 = 静态帧；见 [patternGain]）
     */
    fun radiance(
        radiusRs: Double,
        orbitalCosine: Double,
        azimuthRadians: Double,
        seed: Long,
        out: HdrRgb,
        timeRs: Double = 0.0,
    ) {
        val baseFlux = flux(radiusRs)
        if (baseFlux <= 0.0) {
            out.clear()
            return
        }
        val shift = observedShift(radiusRs, orbitalCosine)
        if (shift <= 0.0) {
            out.clear()
            return
        }
        val temperature = temperatureK(radiusRs) * shift
        val colour = exaggeratedChroma(blackbodyLinearColor(temperature))
        val gain =
            baseFlux * patternGain(radiusRs, azimuthRadians, seed, timeRs) *
                shift * shift * shift * shift
        out.set(colour.r * gain, colour.g * gain, colour.b * gain)
    }

    /**
     * 把黑体色的色离度按 [DISPLAY_CHROMA] 放大（保持色相角，最大通道仍归一化为 1）。
     *
     * **为什么要夸张**：8000 K 附近的黑体色本身接近白（CIE 拟合下 B/R ≈ 1.05），
     * 多普勒蓝移侧（≈11 000 K）也只有 B/R ≈ 1.2，实拍出来是"整体偏白、只有一点点冷暖"。
     * 实测（`inspect_preview.py`，512²、72°）：亮侧与暗侧的 B/R 之比从不夸张的 1.20
     * 提到 1.43，而盘面平均亮度只降 2（49.7 → 48.1）。
     * 与恒星的 [com.spacetraveler.celestial.color.vividStellarColor] 是同一个手法，
     * 但不需要 3.6 那么狠：2.6 倍时盘面外侧会发紫（黑体色被推离可见光色域）。
     */
    private fun exaggeratedChroma(physical: LinearColor): LinearColor {
        val luma = physical.luminance()
        val red = chromaChannel(physical.r, luma)
        val green = chromaChannel(physical.g, luma)
        val blue = chromaChannel(physical.b, luma)
        val peak = maxOf(red, green, blue)
        if (peak <= 0.0) return physical
        return LinearColor(red / peak, green / peak, blue / peak)
    }

    /** 单个通道的色离度放大：`luma + (c − luma) × k`，夹到非负。 */
    private fun chromaChannel(channel: Double, luma: Double): Double =
        (luma + (channel - luma) * DISPLAY_CHROMA).coerceAtLeast(0.0)

    /** 温度剖面的形状函数，`y = √(r_in/r)`；峰值在 `y = 6/7`。 */
    private fun profile(y: Double): Double {
        if (y <= 0.0 || y >= 1.0) return 0.0
        return y.pow(1.5) * (1.0 - y).pow(0.25)
    }

    /** 湍流沿半径方向的频率：`log r` 每单位 4.5 个特征（与原型脚本一致）。 */
    private const val PATTERN_RADIAL_FREQUENCY = 4.5

    /** 湍流沿方位方向的尺度。 */
    private const val PATTERN_AZIMUTH_SCALE = 2.2

    /** 值噪声的基础频率。 */
    private const val PATTERN_NOISE_FREQUENCY = 3.4

    /** fBm 叠加层数：5 层在 512² 贴图上刚好不出现可见格点。 */
    private const val PATTERN_OCTAVES = 5
}

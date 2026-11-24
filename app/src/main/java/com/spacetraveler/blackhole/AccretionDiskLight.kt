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
     * 画面温度峰值（K）：8000 K。
     *
     * **为什么从 24000 K 降下来（2026-11-25，预览 PNG 扫参得结论）**：
     * `blackbodyLinearColor` 返回的是"最大通道归一化为 1"的相对色，
     * 24 000 K 时多普勒蓝移侧（≈33 000 K）与红移侧（≈17 000 K）**都落在蓝色平台区**，
     * 两侧的 B/R 比值都是 1.39 —— 蓝移侧只更亮、不更蓝，多普勒色差在画面上完全消失
     * （`tools/blackhole/inspect_preview.py` 实测 `blue_side_ratio ≈ 1.00`）。
     *
     * 降到 8000 K 后：盘面本体是中性白（≈8000 K），蓝移侧升到 ≈11 000 K（偏蓝白）、
     * 红移侧降到 ≈4500–5000 K（暖橙）。实测色相展布 +0.217、盘面均值 93、过曝 0.00%。
     * 再低于 6000 K 盘面整体偏橙，"蓝移侧发蓝"会读成"整条盘是橙色"。
     */
    const val DISPLAY_PEAK_TEMPERATURE_K = 8_000.0

    /**
     * 盘面黑体色的**色离度夸张倍数**：1.8。
     *
     * 黑体色在 6000–9000 K 这一段本身就接近白，多普勒造成的冷热差在画面上只剩"一点点"。
     * 1.8 是实测折中（512²、倾角 72°、e=1.10；判据取自 `inspect_preview.py` 的
     * 「亮侧 B/R ÷ 暗侧 B/R」）：不夸张时 1.20，1.8 时 **1.43**，盘面平均亮度只降 2；
     * 2.6 时比值继续上升但盘面外侧开始发紫（黑体色被推离可见光色域）。
     *
     * 只放大**色相**、不改亮度剖面：`luma + (c − luma) × k` 后重新归一化，
     * 所以不会把"暗的一侧压成黑"。
     */
    const val DISPLAY_CHROMA = 1.8

    /** 湍流对通量的调制幅度（±）：0.45 = 最亮与最暗处相差近一倍，读得出"在流动"。 */
    const val PATTERN_AMPLITUDE = 0.45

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
     * 湍流对通量的调制系数（无量纲，典型 0.55–1.45）。
     *
     * ## 为什么是"被剪切的噪声"而不是几条角向条纹
     *
     * 盘面物质按开普勒角速度 `Ω = √(M/r³)` 差速转动，同一个图案在两圈之后会被拉成螺旋。
     * 这里把噪声采样点取成 `(log r, cos(φ + Ω·T), sin(φ + Ω·T))`：
     * **同一半径整圈相位相同**（所以图案是绕轴的螺旋带，不是散点），
     * 不同半径的相位差随 `Ω(r)` 变（所以带被剪弯）。
     *
     * @param radiusRs 半径（史瓦西半径的倍数）
     * @param azimuthRadians 盘面方位角（弧度，[SchwarzschildLens.diskAzimuthRadians] 给出）
     * @param seed 种子：同一个黑洞永远同一套花纹
     * @return 调制系数，已钳到 ≥ 0
     */
    fun patternGain(radiusRs: Double, azimuthRadians: Double, seed: Long): Double {
        val omega = sqrt(KEPLERIAN_MASS_RS / (radiusRs * radiusRs * radiusRs))
        val sheared = azimuthRadians + omega * PATTERN_SHEAR_TIME_RS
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
     */
    fun radiance(
        radiusRs: Double,
        orbitalCosine: Double,
        azimuthRadians: Double,
        seed: Long,
        out: HdrRgb,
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
        val gain = baseFlux * patternGain(radiusRs, azimuthRadians, seed) * shift * shift * shift * shift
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

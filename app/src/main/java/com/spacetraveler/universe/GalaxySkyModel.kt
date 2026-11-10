package com.spacetraveler.universe

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 程序化天空的**一次视线积分结果**。
 *
 * 单位说明：`radiance` 是任意单位的面亮度（沿视线积出的发射率 × 透过率，
 * 只用于相对比较与标定，不是物理的 `erg/s/cm²/arcsec²`）；颜色分量已含消光红化，0–1。
 *
 * @param radiance 沿视线的积分面亮度（任意单位）
 * @param red 红化后的红分量（0–1）
 * @param green 红化后的绿分量（0–1）
 * @param blue 红化后的蓝分量（0–1）
 * @param extinctionAv 该视线的总消光 `A_V`（星等），用于日志与判据
 */
data class GalaxySkySample(
    val radiance: Float,
    val red: Float,
    val green: Float,
    val blue: Float,
    val extinctionAv: Float,
)

/**
 * 从**星系内部**看出去的天空：把恒星密度场与尘埃沿视线积起来。
 *
 * ## 这是阶段 D 的物理核心，也是最容易被读错的一段
 *
 * 它**不是**"画一张好看的星空"：模型给的是面亮度的**平滑包络**
 * （盘在哪、多宽、多亮、核球多大、尘埃挡掉多少）。真实照片里的丝状结构与斑块
 * 是分形的，任何解析式都复现不了 —— 那部分由 `GalaxySkyTexture` 的细节层补，
 * 并且必须承认它是生成的（调研稿 §4.7）。
 *
 * ## 坐标系与观察者
 *
 * 用星系盘坐标：盘面 `z = 0`，原点在星系中心。积分在"观察者本地"的切平面基里做：
 *
 * - 观察者位于 `(-R₀, 0, z₀)`，所以**从观察者指向星系中心**的方向是 `+x`；
 * - 视线方向 `d = (cos b·cos l, cos b·sin l, sin b)`，于是 `l = 0°, b = 0°`
 *   就是"看向银心"（与天文学约定一致）；
 * - 观察者方位角 [GalaxySkyParameters.observerAzimuthDegrees] 只旋转星系的旋臂相位，
 *   因为轨道方位等价于把整张天图绕盘轴转一圈。
 *
 * 于是"银河带横穿哪里、核球在哪个方向"全部由观察者位置决定，
 * 而不是靠美术摆位 —— 换一个观察点，天就真的变了。
 *
 * ## 亮度标定（Leinert 1998）
 *
 * 模型形状定好之后只留**一个**标定常数：把 `l=0°, b=0°`（银心方向）钉到
 * 22.92 mag/arcsec²，再用北银极 23.83 mag/arcsec² 验收。
 * 已知模型误差 1.0–1.7 mag（调研稿 §4.5），所以验收容差是 **±1.2 mag**，
 * 不要把它当 bug 修。
 *
 * ## 成本
 *
 * 一条视线 [INTEGRATION_STEPS] 步；包络分辨率由调用方定（256×128 ≈ 3.1 M 次密度求值）。
 *
 * @param parameters 该星系的形态与观察点（由 [GalaxySkyParametersDerivation] 派生）
 */
class GalaxySkyModel(val parameters: GalaxySkyParameters) {

    /**
     * 银心方向的积分面亮度，作为该星系亮度标定的基准。
     *
     * 只算一次并缓存：每张天图只生成一次，而它会被每个像素的显示映射用到。
     */
    val centerRadiance: Float by lazy { sample(0f, 0f).radiance }

    /**
     * 标定零点：让 `l = 0°, b = 0°` 的视星等恰好等于 [REFERENCE_CENTER_MAG]。
     *
     * `m = -2.5·log10(L) + zeroPoint`。
     */
    private val zeroPoint: Float
        get() = REFERENCE_CENTER_MAG + 2.5f * log10(centerRadiance.coerceAtLeast(MIN_RADIANCE))

    /**
     * 一条视线的积分。
     *
     * @param longitudeDegrees 银经（度），`0` = 指向星系中心
     * @param latitudeDegrees 银纬（度），`0` = 盘面
     * @return 面亮度、颜色与总消光；任何输入（含 NaN）都返回有限值
     */
    fun sample(longitudeDegrees: Float, latitudeDegrees: Float): GalaxySkySample {
        // 非有限输入（NaN / ±Inf）直接给一个安全的暗天空：下面的 exp/ln 会把 NaN
        // 一路传到面亮度与消光，而调用方（纹理生成）没有第二道防线 —— 一个 NaN
        // 就会让整张位图出现非法像素，`TextureResource.create` 直接判 INVALID_CONTENT。
        if (!longitudeDegrees.isFinite() || !latitudeDegrees.isFinite()) {
            return EMPTY_SAMPLE
        }
        val l = Math.toRadians(longitudeDegrees.toDouble())
        val b = Math.toRadians(latitudeDegrees.toDouble())
        val dx = cos(b) * cos(l)
        val dy = cos(b) * sin(l)
        val dz = sin(b)

        val observerX = -parameters.observerRadiusKpc.toDouble()
        val observerY = 0.0
        val observerZ = parameters.observerHeightKpc.toDouble()
        val azimuth = Math.toRadians(parameters.observerAzimuthDegrees.toDouble())

        val stepKpc = MAX_DISTANCE_KPC / INTEGRATION_STEPS
        var opticalDepth = 0.0
        var radiance = 0.0
        var red = 0.0
        var green = 0.0
        var blue = 0.0
        var colorWeight = 0.0

        for (index in 0 until INTEGRATION_STEPS) {
            val distance = (index + 0.5) * stepKpc
            val x = observerX + distance * dx
            val y = observerY + distance * dy
            val z = observerZ + distance * dz
            val density = densitiesAt(x, y, z, azimuth)

            // 透过率用**加尘之前**的光程：这一步发出的光要先穿过前面已有的尘埃
            val transmittance = exp(-EXTINCTION_COEFFICIENT * opticalDepth)
            val emissivity = density.emissivity()
            if (emissivity > 0.0 && transmittance > 1e-4) {
                val contribution = emissivity * transmittance * stepKpc
                radiance += contribution
                // 颜色权重**不乘透过率**：亮度已经由 radiance 承担一次消光，
                // 颜色若要再乘一次透过率就是双重衰减 —— 实测银心方向 (A_V≈120)
                // 会得到 RGB≈(1e-37, 0, 0)，贴图上是一个纯黑洞而不是"最亮的核心"。
                // 这里让颜色只反映"沿视线发光的是哪些星族"，红化在积分后单独做。
                val channelWeight = emissivity * stepKpc
                val (kr, kg, kb) = density.color()
                red += kr * channelWeight
                green += kg * channelWeight
                blue += kb * channelWeight
                colorWeight += channelWeight
            }
            opticalDepth += density.dustDensity * stepKpc
        }

        val extinctionAv = (1.086 * EXTINCTION_COEFFICIENT * opticalDepth).toFloat()
        val safeWeight = colorWeight.coerceAtLeast(1e-9)
        // 选择性消光（红化）：只做**相对红移**，不再整体压暗（压暗已由上面透过率完成）。
        // 归一化到红通道，于是红保持原色、绿蓝按尘埃量衰减；
        // A_V 超过 [COLOR_REDDENING_MAX_AV] 后绿蓝已接近 0，再算下去只会得到一个纯红团块，
        // 所以对参与红化的消光做上限截断（不影响亮度的物理积分）。
        val colorAv = extinctionAv.coerceAtMost(COLOR_REDDENING_MAX_AV)
        val redTransmission = exp(-0.921 * colorAv * 0.75)
        val greenTransmission = exp(-0.921 * colorAv * 1.0)
        val blueTransmission = exp(-0.921 * colorAv * 1.32)
        val redReference = redTransmission.coerceAtLeast(MIN_COLOR_TRANSMISSION)
        return GalaxySkySample(
            radiance = radiance.toFloat().coerceAtLeast(MIN_RADIANCE),
            red = (red / safeWeight * (redTransmission / redReference)).toFloat().coerceIn(0f, 1f),
            green = (green / safeWeight * (greenTransmission / redReference)).toFloat().coerceIn(0f, 1f),
            blue = (blue / safeWeight * (blueTransmission / redReference)).toFloat().coerceIn(0f, 1f),
            extinctionAv = extinctionAv,
        )
    }

    /**
     * 面亮度换成视星等（mag/arcsec²）。
     *
     * @param radiance [sample] 给出的积分面亮度
     * @return 视星等；`radiance <= 0` 时返回 [MAX_MAGNITUDE]
     */
    fun magnitudeOf(radiance: Float): Float =
        if (radiance <= MIN_RADIANCE) {
            MAX_MAGNITUDE
        } else {
            (-2.5f * log10(radiance) + zeroPoint).coerceIn(-30f, MAX_MAGNITUDE)
        }

    /**
     * 面亮度 → 贴图亮度（0–1）。
     *
     * 用相对银心的辐射比再开方（γ = [DISPLAY_GAMMA]）：真实天空的亮度动态范围远大于
     * 8 位贴图，直接线性映射会让整片天不是全黑就是一片灰。
     * 这个映射**只影响观感，不参与亮度验收** —— 验收用的是 [magnitudeOf]。
     *
     * @param radiance [sample] 给出的积分面亮度
     * @return 贴图亮度，0–[DISPLAY_PEAK]
     */
    fun displayBrightness(radiance: Float): Float {
        val relative = (radiance / centerRadiance.coerceAtLeast(MIN_RADIANCE)).coerceAtLeast(0f)
        return (relative.toDouble().pow(DISPLAY_GAMMA.toDouble()) * DISPLAY_PEAK)
            .toFloat()
            .coerceIn(0f, DISPLAY_PEAK)
    }

    /**
     * 某一点的三类密度（任意单位，观察者处的薄盘 = 1）。
     *
     * @param xKpc 盘坐标 x（kpc）
     * @param yKpc 盘坐标 y（kpc）
     * @param zKpc 盘坐标 z（kpc）
     * @param azimuthRad 观察者方位角（弧度），只旋转旋臂相位
     */
    private fun densitiesAt(xKpc: Double, yKpc: Double, zKpc: Double, azimuthRad: Double): GalaxyDensities {
        val radius = sqrt(xKpc * xKpc + yKpc * yKpc)
        val safeRadius = radius.coerceAtLeast(1e-3)
        val phi = atan2(yKpc, xKpc) + azimuthRad
        val observerRadius = parameters.observerRadiusKpc.toDouble()
        val observerHeight = parameters.observerHeightKpc.toDouble()
        val zFromPlane = zKpc - observerHeight

        val thinBase =
            exp(-(radius - observerRadius) / parameters.thinScaleLengthKpc) *
                exp(-abs(zFromPlane) / parameters.thinScaleHeightKpc)
        val spiral =
            if (parameters.armStrength <= 0f) {
                1.0
            } else {
                val pitch = Math.toRadians(parameters.pitchAngleDegrees.toDouble())
                val phase =
                    parameters.armCount *
                        (phi - ln(safeRadius / observerRadius) / kotlin.math.tan(pitch))
                1.0 + parameters.armStrength * cos(phase)
            }
        val thin = thinBase * spiral.coerceAtLeast(0.0)
        val thick =
            parameters.thickFraction *
                exp(-(radius - observerRadius) / parameters.thickScaleLengthKpc) *
                exp(-abs(zFromPlane) / parameters.thickScaleHeightKpc)
        val haloRadius =
            sqrt(radius * radius + (zKpc / parameters.haloFlattening).let { it * it })
        val halo =
            parameters.haloFraction *
                (haloRadius.coerceAtLeast(0.3) / observerRadius).pow(-parameters.haloExponent.toDouble())
        val bulgeRadius =
            sqrt(radius * radius + (zKpc / parameters.bulgeFlattening).let { it * it })
        val bulge =
            parameters.bulgeWeight *
                exp(-(bulgeRadius / parameters.bulgeRadiusKpc).let { it * it })

        // Drimmel & Spergel 2001：指数盘 + 线性张开；中心再乘一个"尘埃洞"，
        // 因为真实尘埃面密度在 4–5 kpc 有峰，中心的尘埃并不比太阳附近多 30 倍
        val dustHeight =
            parameters.dustHeightKpc +
                parameters.dustFlareKpcPerKpc * (radius - 4.4).coerceAtLeast(0.0)
        val hole =
            1.0 - (1.0 - parameters.dustInnerHoleFraction) * exp(
                -(radius / parameters.dustInnerHoleKpc).let { it * it },
            )
        val dust =
            parameters.dustStrength *
                exp(-(radius - observerRadius) / parameters.dustScaleLengthKpc) *
                sechSquared(zKpc / dustHeight) * hole

        return GalaxyDensities(thin, thick, halo, bulge, dust)
    }

    /**
     * 双曲正割的平方：`1 / cosh²(x)`。
     *
     * 直接写 `1 / cosh(x)²` 而不是 `sech`：Kotlin 标准库没有 `sech`，
     * 而 `cosh` 在 `|x| > 350` 时会溢出成 Infinity，取倒数正好是 0（尘埃盘外）。
     *
     * @param value `z / h`，无量纲
     */
    private fun sechSquared(value: Double): Double {
        if (abs(value) > 350.0) return 0.0
        val cosh = kotlin.math.cosh(value)
        return 1.0 / (cosh * cosh)
    }

    /**
     * 三类密度的容器：把"发光"与"遮光"分开，便于积分时只算一次。
     *
     * 权重的依据见类注释：Jurić 2008 拟合的是**M 矮星数量密度**，
     * 直接当光度用会让盘相对核球偏亮，所以核球 / 晕 / 厚盘各给一个光度权重。
     */
    private data class GalaxyDensities(
        val thin: Double,
        val thick: Double,
        val halo: Double,
        val bulge: Double,
        val dustDensity: Double,
    ) {
        /** 沿视线的发射率（任意单位）：薄盘最亮，核球最重。 */
        fun emissivity(): Double =
            thin * THIN_LUMINOSITY + thick * THICK_LUMINOSITY +
                halo * HALO_LUMINOSITY + bulge * BULGE_LUMINOSITY

        /**
         * 发射的混合颜色（0–1），按各分量权重加权。
         *
         * B−V：薄盘 0.45（年轻星族）、厚盘 0.65、晕 0.60、核球 0.85（老年星族）。
         * 再经 Ballesteros 2012 换成色温、普朗克 × CIE 换成 sRGB（`StarColor`）。
         *
         * **用预先算好的颜色**（[POPULATION_COLORS]）：一次天图生成要调这里 3.1 M 次，
         * 每次再做 4 组色温 → sRGB 换算是纯浪费 —— 输入只有 4 个固定 B−V。
         */
        fun color(): Triple<Double, Double, Double> {
            val weights = doubleArrayOf(
                thin * THIN_LUMINOSITY,
                thick * THICK_LUMINOSITY,
                halo * HALO_LUMINOSITY,
                bulge * BULGE_LUMINOSITY,
            )
            var total = 0.0
            var red = 0.0
            var green = 0.0
            var blue = 0.0
            for (index in weights.indices) {
                val weight = weights[index]
                if (weight <= 0.0) continue
                val (r, g, b) = POPULATION_COLORS[index]
                red += r * weight
                green += g * weight
                blue += b * weight
                total += weight
            }
            val safeTotal = total.coerceAtLeast(1e-9)
            return Triple(red / safeTotal, green / safeTotal, blue / safeTotal)
        }
    }

    companion object {
        /** 沿视线积分的最远距离（kpc）。25 kpc 已覆盖银河系盘的大部分。 */
        const val MAX_DISTANCE_KPC = 25.0

        /**
         * 积分步数。
         *
         * 96 步 → 每步 0.26 kpc，薄盘标高 0.3 kpc：再少会让"贴着盘面看出去"的
         * 采样跳过错开尘埃带的机会；再多对 256×128 包络的分辨率没有意义。
         */
        const val INTEGRATION_STEPS = 96

        /**
         * 消光系数：把尘埃密度换成消光。
         *
         * `A_V = 1.086 · κ · ∫ρ_d ds`。尘埃密度在观察者处归一到 1，
         * 所以 `κ = 1 / 1.086 = 0.9208` 正好给出"银道面内 A_V ≈ 1 mag/kpc"。
         */
        const val EXTINCTION_COEFFICIENT = 0.9208

        /** 薄盘的光度权重（相对）。 */
        const val THIN_LUMINOSITY = 1.0

        /** 厚盘的光度权重：老星族，单位质量更亮。 */
        const val THICK_LUMINOSITY = 1.2

        /** 晕的光度权重：星少但很亮，且几乎无尘埃。 */
        const val HALO_LUMINOSITY = 0.5

        /** 核球的光度权重：老年星族 + 高密度，是"银心方向最亮"的来源。 */
        const val BULGE_LUMINOSITY = 1.6

        /** 薄盘的 B−V：年轻星族（旋臂里的 A/F 型星）。 */
        const val B_MINUS_V_THIN_DISK = 0.45f

        /** 厚盘的 B−V：较老的星族。 */
        const val B_MINUS_V_THICK_DISK = 0.65f

        /** 晕的 B−V：金属贫乏的老星族。 */
        const val B_MINUS_V_HALO = 0.60f

        /** 核球的 B−V：老年星族（G/K 型为主）。 */
        const val B_MINUS_V_BULGE = 0.85f

        /**
         * 四个星族的 sRGB 颜色，顺序与 [GalaxyDensities.color] 的权重一致：
         * 薄盘 / 厚盘 / 晕 / 核球。
         *
         * **只算一次**：一次天图生成要调颜色混合 3.1 M 次，而输入只有这 4 个固定 B−V。
         * 每次重算色温 → 普朗克 × CIE 换算，实测占生成时间的一大半（见修改报告 §2.4）。
         */
        private val POPULATION_COLORS: Array<Triple<Double, Double, Double>> =
            arrayOf(
                    B_MINUS_V_THIN_DISK,
                    B_MINUS_V_THICK_DISK,
                    B_MINUS_V_HALO,
                    B_MINUS_V_BULGE,
                )
                .map { bv ->
                    val (r, g, b) = kelvinToRgb(colorIndexToKelvin(bv))
                    Triple(r.toDouble(), g.toDouble(), b.toDouble())
                }
                .toTypedArray()

        /** 银心方向的面亮度锚点（mag/arcsec²），Leinert 1998 Table 24。 */
        const val REFERENCE_CENTER_MAG = 22.92f

        /** 北银极的面亮度锚点（mag/arcsec²），Leinert 1998 Table 24。 */
        const val REFERENCE_POLE_MAG = 23.83f

        /** 锚点验收容差（星等）：调研稿 §4.5 记录的模型系统误差是 1.0–1.7 mag。 */
        const val ANCHOR_TOLERANCE_MAG = 1.2f

        /** 贴图亮度映射的伽马。
         *
         * 1.5 的依据：银心与北银极的真实面亮度只差约 0.9 mag（辐射比约 2.3），
         * 线性或 0.45 这类"压对比度"的曲线会把整片天压成一片 86/255 的灰墙
         * （2026-11-02 模拟器导出的第一版天图实测：75% 像素亮于 80/255，看不出带）。
         * 1.5 让银极落到约 20/255、带的核心保持 180/255，既保留"整片天只有一条带"的观感，
         * 又不会把暗部推到 0（[GALAXY_SKY_FLOOR] 兜住）。
         * 这个曲线**只影响观感，不参与亮度验收** —— 验收用的是 [magnitudeOf]。
         */
        const val DISPLAY_GAMMA = 1.5f

        /** 银心方向的贴图亮度上限。到 1.0 会让球面贴图在窗面上过曝成白墙。 */
        const val DISPLAY_PEAK = 0.72f

        /** 面亮度下限，防止 log(0)。 */
        const val MIN_RADIANCE = 1e-9f

        /**
         * 参与"颜色红化"的最大消光（星等）。
         *
         * 超过约 6 mag 后绿、蓝通道已分别衰减到约 25% 与 4%，再往上只是一个纯红团块，
         * 8 位贴图分辨不出差别。截断只作用于**颜色**，幅度仍由真实消光积分决定。
         */
        const val COLOR_REDDENING_MAX_AV = 6f

        /** 红通道透过率的下限，避免红化归一化时除零（A_V=6 时为 0.016，正常到不了这里）。 */
        private const val MIN_COLOR_TRANSMISSION = 1e-3

        /** 视星等上限：比这更暗的一律当作背景。 */
        const val MAX_MAGNITUDE = 40f

        /**
         * 非有限输入（NaN / ±Inf）的返回值：最暗、无色偏、零消光的天空。
         *
         * 为什么必须有一个确定值：纹理生成逐像素写 RGB，
         * 一个 NaN 通道转 `Int` 是 0（黑），但消光 NaN 会污染后续比较；
         * 显式返回"暗且干净"比依赖 `Int` 转换的偶然行为可靠。
         */
        private val EMPTY_SAMPLE =
            GalaxySkySample(radiance = MIN_RADIANCE, red = 1f, green = 1f, blue = 1f, extinctionAv = 0f)
    }
}

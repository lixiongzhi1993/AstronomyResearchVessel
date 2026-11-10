package com.spacetraveler.predev.sky.galaxy

import com.spacetraveler.predev.sky.color.LinearColor
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * 星系的**三维连续密度模型**：给定 kpc 坐标，返回发光强度与尘埃密度。
 *
 * ## 坐标系
 *
 * - 银心在原点，盘面是 **XZ 平面**，**+Y 是盘面法线**（"上"）。
 * - 方位角 `θ = atan2(z, x)`：从 +X 轴转向 +Z 轴（右手系）。
 * - 棒沿 `θ = barAngleDegrees` 方向。
 *
 * ## 五个分量（各自独立，不互相归一化）
 *
 * | 分量 | 形状 | 作用 |
 * | --- | --- | --- |
 * | 薄盘 / 厚盘 | 指数盘 × 指数标高 | 大尺度盘面亮度与边缘 |
 * | 旋臂 | 对数螺线的高斯横截面 | 蓝色年轻星、HII 区、尘埃带的位置 |
 * | 棒 | 超椭圆（长轴平顶） | 银河系最显眼的"横杠" |
 * | 核球 | 压扁的核幂律 | 高光核心 |
 * | 星晕 | 球状幂律 | 极淡的大尺度包层 |
 *
 * ## 为什么把密度写成纯函数
 *
 * 光线步进、粒子采样、单元测试三处要用**同一套**分布，否则星点会飘到没有光的
 * 地方（或反过来）。这里所有函数都只依赖 [parameters] 与坐标，没有随机数、没有状态。
 *
 * @param parameters 配方
 */
class GalaxyModel(val parameters: GalaxyParameters) {

    /** 螺距角的正切：`d(ln R)/dθ` 的倒数，旋臂相位里反复用到，预先算好。 */
    private val pitchTangent: Double = tan(Math.toRadians(parameters.armPitchDegrees))

    /** 螺距角的余弦：把角距离换算成垂直臂脊的物理距离时用到。 */
    private val pitchCosine: Double = cos(Math.toRadians(parameters.armPitchDegrees))

    /** 主旋臂起始相位（弧度）。 */
    private val armPhaseRadians: Double = Math.toRadians(parameters.armPhaseDegrees)

    /** 棒方向的 cos / sin，避免每次采样都算。 */
    private val barCosine: Double = cos(Math.toRadians(parameters.barAngleDegrees))
    private val barSine: Double = sin(Math.toRadians(parameters.barAngleDegrees))

    /** 棒方向的二倍角：盒状 / 花生状核球要用 `cos(2(θ − θ_bar))`，预存后逐样本只需两次乘加。 */
    private val barCosineTwo: Double = barCosine * barCosine - barSine * barSine
    private val barSineTwo: Double = 2.0 * barCosine * barSine

    /** 尘埃带相对旋臂的角偏移（弧度）。正值 = 沿旋转方向偏，视觉上是臂的内缘。 */
    private val dustOffsetRadians: Double = Math.toRadians(parameters.dustArmOffsetDegrees)

    /** 翘曲相位（弧度）。 */
    private val warpPhaseRadians: Double = Math.toRadians(parameters.warpPhaseDegrees)

    /** 盘面在半径方向的平滑截断起点（kpc）：从这里开始向 [GalaxyParameters.diskRadiusKpc] 归零。 */
    private val diskTaperStartKpc: Double = parameters.diskRadiusKpc * 0.84

    // ------------------------------------------------------------------
    // 宏观结构：预先解算，逐样本只做算术
    // ------------------------------------------------------------------

    /** 环（核环 / 内环 / 外环）。通常 0–2 条。 */
    private val resolvedRings: List<ResolvedRing> =
        parameters.features.filterIsInstance<RingFeature>().map { ResolvedRing(it) }

    /** 臂刺 / 羽毛。 */
    private val resolvedBranches: List<ResolvedBranch> =
        parameters.features.filterIsInstance<ArmBranchFeature>()
            .map { ResolvedBranch(it, armPhaseRadians) }

    /** m=1 不对称。多条时取振幅最大的一条（叠加会互相抵消，反而不像观测）。 */
    private val lopsided: LopsidednessFeature? =
        parameters.features.filterIsInstance<LopsidednessFeature>()
            .maxByOrNull { it.amplitude }

    /** m=1 不对称的相位（弧度）；无该结构时为 0。 */
    private val lopsidedPhaseRadians: Double = lopsided?.let { Math.toRadians(it.phaseDegrees) } ?: 0.0

    /** 外盘增厚强度；0 = 不增厚。 */
    private val flareStrength: Double =
        parameters.features.filterIsInstance<DiskFlareFeature>().maxOfOrNull { it.strength } ?: 0.0

    /** 盒状 / 花生状核球；null = 普通椭球核球。 */
    private val boxyBulge: BoxyBulgeFeature? =
        parameters.features.filterIsInstance<BoxyBulgeFeature>().firstOrNull()

    /** 棒端亮结。 */
    private val ansae: AnsaeFeature? =
        parameters.features.filterIsInstance<AnsaeFeature>().firstOrNull()

    /** 核星团 / AGN。 */
    private val nuclearCluster: NuclearClusterFeature? =
        parameters.features.filterIsInstance<NuclearClusterFeature>().firstOrNull()

    /** 巨 HII 链（只影响离散采样器，不改连续密度）。 */
    private val hiiChain: HiiChainFeature? =
        parameters.features.filterIsInstance<HiiChainFeature>().firstOrNull()

    /** 潮汐尾 / 壳层。 */
    private val resolvedTails: List<ResolvedTail> =
        parameters.features.filterIsInstance<TidalTailFeature>().map { ResolvedTail(it) }

    /** 环里年轻星的加权占比：环亮时按各环自己的 `youngStarShare` 混色。 */
    private val ringYoungStarShare: Double = run {
        val totalStrength = resolvedRings.sumOf { it.strength }
        if (totalStrength <= 0.0) 0.0
        else resolvedRings.sumOf { it.youngStarShare * it.strength } / totalStrength
    }

    /**
     * 环的平面权重（不含垂直方向）。
     *
     * 椭圆环用"沿长轴 / 短轴拉伸后的半径"判断，否则一个 axisRatio = 0.7 的环
     * 会在短轴方向被画成和长轴一样宽的正圆。
     *
     * @return 0（不在环上）到约 1.5（多条环叠加）
     */
    fun ringProfile(radiusKpc: Double, azimuthRadians: Double): Double {
        if (resolvedRings.isEmpty()) return 0.0
        var total = 0.0
        for (ring in resolvedRings) {
            val delta = azimuthRadians - ring.angleRadians
            val major = radiusKpc * cos(delta)
            val minor = radiusKpc * sin(delta) * ring.inverseAxisRatio
            val ellipticalRadius = sqrt(major * major + minor * minor)
            val normalized = (ellipticalRadius - ring.radiusKpc) / ring.sigmaKpc
            val radial = exp(-0.5 * normalized * normalized)
            if (radial < 1.0e-4) continue
            val azimuthal = if (ring.harmonic <= 0) {
                1.0
            } else {
                // 0.5 + 0.5cos 在 [0,1]；平方后暗段更暗、亮弧更集中，读起来才像"断开的环"。
                val arc = 0.5 + 0.5 * cos(ring.harmonic * (azimuthRadians - ring.angleRadians))
                0.15 + 0.85 * arc * arc
            }
            total += radial * azimuthal * ring.strength
        }
        return total.coerceAtMost(1.5)
    }

    /**
     * 臂刺 / 羽毛的平面权重。
     *
     * 与主臂同一套对数螺线相位，但螺距更陡、只在 `[start, end]` 的径向窗口内生效。
     * 观感上是从主臂"甩出去"的短支；`feather` 变体的螺距更小（更接近平行拖尾）。
     */
    fun branchProfile(radiusKpc: Double, azimuthRadians: Double): Double {
        if (resolvedBranches.isEmpty()) return 0.0
        var total = 0.0
        for (branch in resolvedBranches) {
            if (radiusKpc < branch.startKpc * 0.82 || radiusKpc > branch.endKpc * 1.05) continue
            val appear = smoothstep(branch.startKpc * 0.86, branch.startKpc, radiusKpc)
            val disappear = 1.0 - smoothstep(branch.endKpc * 0.90, branch.endKpc, radiusKpc)
            val window = appear * disappear
            if (window <= 0.0) continue
            val logRadius = ln(max(radiusKpc, branch.startKpc * 0.5) / branch.startKpc)
            val phase = branch.count * (azimuthRadians - branch.phaseRadians) +
                logRadius / branch.pitchTangent
            val residual = wrapToPi(phase)
            val crossDistanceKpc = radiusKpc * abs(residual / branch.count) * branch.pitchCosine
            val normalized = crossDistanceKpc / branch.widthSigmaKpc
            total += exp(-0.5 * normalized * normalized) * window * branch.strength
        }
        return total.coerceAtMost(1.5)
    }

    /**
     * m=1 不对称的乘性因子。
     *
     * 观测上 A1 随半径增大，所以写成 `(R/Rd)^growth`；`coerceAtLeast(0.15)` 防止
     * 一侧被乘成负密度（负密度会在步进里变成减法，画面出现黑斑）。
     */
    fun lopsidedFactor(radiusKpc: Double, azimuthRadians: Double): Double {
        val feature = lopsided ?: return 1.0
        val growth = (radiusKpc / parameters.diskScaleLengthKpc).pow(feature.radialGrowth)
            .coerceAtMost(6.0)
        return (1.0 + feature.amplitude * growth * cos(azimuthRadians - lopsidedPhaseRadians))
            .coerceAtLeast(0.15)
    }

    /**
     * 巨 HII 链沿半径的成串权重：`1` = 正好在结上，`1 - concentration` = 结间。
     *
     * 只给 [GalaxySampler] 做接受概率，不参与弥散光——否则整条盘会被改成一条亮链。
     */
    fun hiiChainWeight(radiusKpc: Double): Double {
        val chain = hiiChain ?: return 1.0
        if (radiusKpc < chain.startRadiusKpc || radiusKpc > chain.endRadiusKpc) return 0.5
        val t = (radiusKpc - chain.startRadiusKpc) / (chain.endRadiusKpc - chain.startRadiusKpc)
        val wave = 0.5 + 0.5 * cos(2.0 * PI * chain.beadCount * t)
        return (1.0 - chain.concentration) + chain.concentration * wave * wave
    }

    /** 结构摘要，写进日志与指标 md。 */
    fun featureSummary(): String = GalaxyStructureFactory.summary(parameters.features)

    // ------------------------------------------------------------------
    // 基本几何
    // ------------------------------------------------------------------

    /** 盘面内的半径（kpc）。 */
    fun radiusKpc(xKpc: Double, zKpc: Double): Double = sqrt(xKpc * xKpc + zKpc * zKpc)

    /** 盘面内的方位角（弧度），范围 `(-π, π]`。 */
    fun azimuthRadians(xKpc: Double, zKpc: Double): Double = atan2(zKpc, xKpc)

    /**
     * 盘面翘曲高度（kpc）：外盘整体上下偏移一点。
     *
     * 真实外盘会因卫星星系与暗物质晕的力矩翘起；这里用一个随半径平方增长的
     * 正弦，让侧视时盘面边缘不是一条数学直线。
     */
    fun warpHeightKpc(radiusKpc: Double, azimuthRadians: Double): Double {
        if (parameters.warpAmplitudeKpc == 0.0) return 0.0
        val normalized = radiusKpc / parameters.diskRadiusKpc
        return parameters.warpAmplitudeKpc * normalized * normalized *
            sin(azimuthRadians - warpPhaseRadians)
    }

    // ------------------------------------------------------------------
    // 旋臂
    // ------------------------------------------------------------------

    /**
     * 单组旋臂的高斯权重：`1` 在臂脊上，远离时指数衰减。
     *
     * 对数螺线的臂脊满足 `m·(θ - θ0) + ln(R/R_start)/tan(p) = const`。
     * 相位残差换算成"横跨臂脊的物理距离"时乘上 `cos(p)`：螺距角越小，
     * 同样的角偏差对应的垂直距离越大（臂更"横向"）。
     *
     * @param featherPhase 相位抖动强度；0 = 完美对数螺线
     */
    private fun armWeight(
        radiusKpc: Double,
        azimuthRadians: Double,
        armCount: Int,
        phaseOffsetRadians: Double,
        widthKpc: Double,
        featherPhase: Double,
    ): Double {
        val safeRadius = max(radiusKpc, 0.30)
        val logRadius = ln(safeRadius / parameters.armStartRadiusKpc)
        // 沿半径的慢抖动：真实旋臂有分叉与"羽毛"，不是一条数学曲线。
        val feather = featherPhase * sin(2.6 * logRadius + 1.1)
        val phase = armCount * (azimuthRadians - armPhaseRadians - phaseOffsetRadians) +
            logRadius / pitchTangent + feather

        val residual = wrapToPi(phase)
        val crossDistanceKpc = safeRadius * abs(residual / armCount) * pitchCosine
        val sigmaKpc = max(0.08, widthKpc) / 2.355
        val normalized = crossDistanceKpc / sigmaKpc
        return exp(-0.5 * normalized * normalized)
    }

    /**
     * 旋臂总权重：2 条主臂 + 4 条弱臂，两端在起始半径与盘边缘平滑淡出。
     *
     * @return `0`（臂间）到约 `1`（臂脊）
     */
    fun armProfile(radiusKpc: Double, azimuthRadians: Double): Double {
        // 没有旋臂的星系（椭圆 / 透镜）直接返回 0：相位残差里会除以 armCount，不能留零。
        if (parameters.armCount <= 0) return 0.0
        if (radiusKpc < parameters.armStartRadiusKpc * 0.40) return 0.0
        if (radiusKpc > parameters.diskRadiusKpc * 1.02) return 0.0

        val startFade = smoothstep(
            parameters.armStartRadiusKpc * 0.40,
            parameters.armStartRadiusKpc * 0.95,
            radiusKpc,
        )
        val endFade = 1.0 - smoothstep(diskTaperStartKpc, parameters.diskRadiusKpc * 1.02, radiusKpc)
        if (startFade <= 0.0 || endFade <= 0.0) return 0.0

        val widthKpc = parameters.armWidthKpc +
            parameters.armWidthGrowth * max(0.0, radiusKpc - parameters.armStartRadiusKpc)
        val primary = armWeight(
            radiusKpc, azimuthRadians,
            armCount = parameters.armCount,
            phaseOffsetRadians = 0.0,
            widthKpc = widthKpc,
            featherPhase = parameters.armFeathering,
        )
        if (parameters.secondaryArmCount <= 0 || parameters.secondaryArmContrast <= 0.0) {
            return primary * startFade * endFade
        }
        val secondary = armWeight(
            radiusKpc, azimuthRadians,
            armCount = parameters.secondaryArmCount,
            // 错开半个臂间距：相位差 π 对应方位差 π / secondaryArmCount。
            phaseOffsetRadians = PI / parameters.secondaryArmCount,
            widthKpc = widthKpc * 0.72,
            featherPhase = parameters.armFeathering * 0.6,
        )
        val blended = max(primary, secondary * parameters.secondaryArmContrast)
        return blended * startFade * endFade
    }

    /**
     * 尘埃带权重：和旋臂同一条对数螺线，但沿旋转方向偏移几度、更窄。
     *
     * 观测上尘埃带贴在旋臂的**凹侧内缘**，所以偏移方向与旋臂卷曲方向一致。
     */
    fun dustArmProfile(radiusKpc: Double, azimuthRadians: Double): Double {
        if (parameters.armCount <= 0) return 0.0
        if (radiusKpc < parameters.armStartRadiusKpc * 0.30) return 0.0
        if (radiusKpc > parameters.diskRadiusKpc * 1.02) return 0.0
        val endFade = 1.0 - smoothstep(diskTaperStartKpc, parameters.diskRadiusKpc * 1.02, radiusKpc)
        if (endFade <= 0.0) return 0.0
        val primary = armWeight(
            radiusKpc, azimuthRadians + dustOffsetRadians,
            armCount = parameters.armCount,
            phaseOffsetRadians = 0.0,
            widthKpc = parameters.dustArmWidthKpc,
            featherPhase = parameters.armFeathering,
        )
        if (parameters.secondaryArmCount <= 0 || parameters.secondaryArmContrast <= 0.0) {
            return primary * endFade
        }
        val secondary = armWeight(
            radiusKpc, azimuthRadians + dustOffsetRadians,
            armCount = parameters.secondaryArmCount,
            phaseOffsetRadians = PI / parameters.secondaryArmCount,
            widthKpc = parameters.dustArmWidthKpc * 0.8,
            featherPhase = parameters.armFeathering * 0.6,
        )
        return max(primary, secondary * parameters.secondaryArmContrast) * endFade
    }

    // ------------------------------------------------------------------
    // 密度分量
    // ------------------------------------------------------------------

    /** 薄盘 + 厚盘的体积密度（不含旋臂调制）。 */
    fun diskDensity(xKpc: Double, yKpc: Double, zKpc: Double): Double {
        val radius = radiusKpc(xKpc, zKpc)
        if (radius > parameters.diskRadiusKpc * 1.06) return 0.0
        val azimuth = azimuthRadians(xKpc, zKpc)
        return diskDensityWithArm(xKpc, yKpc, zKpc, radius, azimuth, armProfile(radius, azimuth))
    }

    /**
     * 已知旋臂权重时的盘密度：光线步进里一次采样要同时算盘、臂、核球，
     * 旋臂权重只算一次，避免重复的 `atan2` / `ln` / `exp`。
     */
    fun diskDensityWithArm(
        xKpc: Double,
        yKpc: Double,
        zKpc: Double,
        radiusKpc: Double,
        azimuthRadians: Double,
        armWeight: Double,
    ): Double {
        if (radiusKpc > parameters.diskRadiusKpc * 1.06) return 0.0
        val warpedHeight = yKpc - warpHeightKpc(radiusKpc, azimuthRadians)
        val thinScaleHeight = thinScaleHeightAt(radiusKpc)
        val thickScaleHeight = parameters.thickDiskScaleHeightKpc *
            (1.0 + 0.40 * flareStrength * (radiusKpc / parameters.diskRadiusKpc))
        val thin = exp(-radiusKpc / parameters.diskScaleLengthKpc) *
            exp(-abs(warpedHeight) / thinScaleHeight)
        val thick = parameters.thickDiskFraction *
            exp(-radiusKpc / (parameters.diskScaleLengthKpc * 1.35)) *
            exp(-abs(warpedHeight) / thickScaleHeight)
        val taper = 1.0 - smoothstep(diskTaperStartKpc, parameters.diskRadiusKpc * 1.06, radiusKpc)
        // 0.22 是臂间底光，2.10 是臂脊增量：臂脊亮度约为臂间的 5.5 倍。
        // 这是"旋臂是亮带"的主要来源——暗纹只负责切出细节，不能靠压暗臂间来制造对比。
        // 两者都是配方的量：絮状星系要压成 1.0 / 0.35，椭圆星系要压成 0 / 1。
        // lopsidedFactor 乘在整块盘上：m=1 不对称是"一侧更亮 / 更延展"，不是只在臂上。
        return (thin + thick) *
            (parameters.interArmFloor + parameters.armBoost * armWeight) * taper *
            lopsidedFactor(radiusKpc, azimuthRadians)
    }

    /**
     * 薄盘标高（kpc）：有 flare 时随半径增大。
     *
     * 观测上 HI 盘标高从中心几百 pc 增到外缘 1–2 kpc，近似线性；这里用 `R^1.5`
     * 是为了让内侧几乎不变、外侧明显变厚——线性增长会把内盘也一起吹厚。
     */
    private fun thinScaleHeightAt(radiusKpc: Double): Double {
        if (flareStrength <= 0.0) return parameters.diskScaleHeightKpc
        val normalized = radiusKpc / parameters.diskRadiusKpc
        return parameters.diskScaleHeightKpc *
            (1.0 + flareStrength * normalized * sqrt(normalized))
    }

    /**
     * 棒的密度：长轴方向"平顶 + 软切"，横截面为指数。
     *
     * 超椭圆的长轴项用四次方而不是二次方，棒才会像"杠"而不是"椭球"。
     */
    fun barDensity(xKpc: Double, yKpc: Double, zKpc: Double): Double {
        val along = xKpc * barCosine + zKpc * barSine
        val across = -xKpc * barSine + zKpc * barCosine
        val halfLength = parameters.barHalfLengthKpc
        if (abs(along) > halfLength * 1.35) return 0.0
        val normalizedAcross = across / parameters.barHalfWidthKpc
        val normalizedHeight = yKpc / parameters.barHalfHeightKpc
        val normalizedAlong = along / halfLength
        val crossSection = exp(-1.2 * (normalizedAcross * normalizedAcross + normalizedHeight * normalizedHeight))
        val alongSquare = normalizedAlong * normalizedAlong
        val endTaper = exp(-alongSquare * alongSquare)
        return crossSection * endTaper
    }

    /**
     * 核球：压扁的核幂律 `(1 + (r/Re)²)^-2`，并在 3.5 Re 处平滑截断。
     *
     * 指数取 -2 而不是 -1.5：-1.5 的尾巴在 8 kpc 处仍有可观亮度，
     * 会把外盘旋臂糊成一片轴对称的光——这正是第一版"看不出旋臂"的原因。
     * 真实核球在大约 3–5 个有效半径外就基本结束。
     */
    fun bulgeDensity(xKpc: Double, yKpc: Double, zKpc: Double): Double {
        val boxy = boxyBulge
        // 花生状核球：沿棒方向（θ = barAngle）把竖直尺度放大，于是侧视时核球在棒端更厚。
        // 用二倍角公式而不是 atan2：这是逐样本调用的热路径，一次 atan2 比几次乘加贵得多。
        val heightScale = if (boxy != null && boxy.peanutAmplitude > 0.0) {
            val planarSquared = xKpc * xKpc + zKpc * zKpc
            if (planarSquared < 1.0e-12) {
                1.0 + boxy.peanutAmplitude
            } else {
                val cosTwoTheta = (xKpc * xKpc - zKpc * zKpc) / planarSquared
                val sinTwoTheta = 2.0 * xKpc * zKpc / planarSquared
                val cosTwoDelta = cosTwoTheta * barCosineTwo + sinTwoTheta * barSineTwo
                1.0 + boxy.peanutAmplitude * cosTwoDelta
            }
        } else {
            1.0
        }
        val flattenedHeight = yKpc / (parameters.bulgeFlattening * heightScale)
        // 盒状核球：把等相线从椭球 (p = 2) 换成超椭圆 (p = 2.6–3.6)。
        // 只在 boxy 存在时走 pow 分支；椭圆 / 普通核球仍用便宜的平方和。
        val normalized = if (boxy != null && boxy.exponent > 2.02) {
            val power = boxy.exponent
            val superRadius = (abs(xKpc).pow(power) + abs(zKpc).pow(power) +
                abs(flattenedHeight).pow(power)).pow(1.0 / power)
            superRadius / parameters.bulgeEffectiveRadiusKpc
        } else {
            val radius = sqrt(xKpc * xKpc + zKpc * zKpc + flattenedHeight * flattenedHeight)
            radius / parameters.bulgeEffectiveRadiusKpc
        }
        if (normalized > 5.0) return 0.0
        val squared = 1.0 + normalized * normalized
        val profile = 1.0 / (squared * squared)
        val cutoff = 1.0 - smoothstep(2.0, 3.2, normalized)
        return profile * cutoff
    }

    /** 恒星晕：球状幂律，极淡；只负责"盘外面还有一点光"。 */
    fun haloDensity(xKpc: Double, yKpc: Double, zKpc: Double): Double {
        val radiusSquared = xKpc * xKpc + yKpc * yKpc + zKpc * zKpc
        if (radiusSquared > 25.0 * 25.0) return 0.0
        val coreKpc = 3.0
        val normalized = 1.0 + radiusSquared / (coreKpc * coreKpc)
        return 1.0 / (normalized * sqrt(normalized))
    }

    /** 尘埃体积密度（未乘吸收系数）。 */
    fun dustDensity(xKpc: Double, yKpc: Double, zKpc: Double): Double {
        val radius = radiusKpc(xKpc, zKpc)
        if (radius > parameters.diskRadiusKpc * 1.02) return 0.0
        val azimuth = azimuthRadians(xKpc, zKpc)
        return dustDensityAt(xKpc, yKpc, zKpc, radius, azimuth)
    }

    /** 已知半径 / 方位角的尘埃密度（步进内部用，省一次 `atan2`）。 */
    fun dustDensityAt(
        xKpc: Double,
        yKpc: Double,
        zKpc: Double,
        radiusKpc: Double,
        azimuthRadians: Double,
    ): Double {
        val warpedHeight = yKpc - warpHeightKpc(radiusKpc, azimuthRadians)
        val sheet = exp(-radiusKpc / parameters.dustScaleLengthKpc) *
            exp(-abs(warpedHeight) / parameters.dustScaleHeightKpc)
        val arm = dustArmProfile(radiusKpc, azimuthRadians)
        // 0.18：臂间也有稀薄尘埃（真实盘面到处是尘埃，不是只在臂里）。
        return sheet * (0.05 + arm) * parameters.dustGain
    }

    /** 棒端亮结的权重（两个棒端各一个高斯结）。 */
    private fun ansaeWeight(xKpc: Double, yKpc: Double, zKpc: Double): Double {
        val feature = ansae ?: return 0.0
        val along = xKpc * barCosine + zKpc * barSine
        val across = -xKpc * barSine + zKpc * barCosine
        val end = parameters.barHalfLengthKpc * 0.96
        if (abs(along) > end + feature.widthKpc * 3.2) return 0.0
        val fromEnd = abs(along) - end
        val planarDistance = sqrt(fromEnd * fromEnd + across * across)
        val planarNormalized = planarDistance / feature.widthKpc
        val verticalNormalized = yKpc / (feature.widthKpc * 0.9)
        return exp(-0.5 * planarNormalized * planarNormalized) *
            exp(-0.5 * verticalNormalized * verticalNormalized) * feature.strength
    }

    /** 核星团 / AGN 点源的权重。 */
    private fun nucleusWeight(xKpc: Double, yKpc: Double, zKpc: Double): Double {
        val feature = nuclearCluster ?: return 0.0
        val distanceSquared = xKpc * xKpc + yKpc * yKpc + zKpc * zKpc
        if (distanceSquared > feature.radiusKpc * feature.radiusKpc * 12.0) return 0.0
        val normalized = sqrt(distanceSquared) / feature.radiusKpc
        return exp(-0.5 * normalized * normalized) * feature.strength
    }

    /**
     * 潮汐尾 / 壳层的平面权重。
     *
     * 脊线是 `θ(R) = phase + ln(R/Rstart)/tan(pitch)`；`count = 2` 时第二条差 180°。
     * 只在盘缘外生效，避免与盘面重叠成"多出来的一圈亮环"。
     */
    private fun tidalTailProfile(radiusKpc: Double, azimuthRadians: Double): Double {
        if (resolvedTails.isEmpty()) return 0.0
        var total = 0.0
        for (tail in resolvedTails) {
            if (radiusKpc < tail.startKpc * 0.86 || radiusKpc > tail.endKpc * 1.06) continue
            val window = smoothstep(tail.startKpc * 0.86, tail.startKpc * 1.04, radiusKpc) *
                (1.0 - smoothstep(tail.endKpc * 0.90, tail.endKpc, radiusKpc))
            if (window <= 0.0) continue
            val logRadius = ln(max(radiusKpc, tail.startKpc * 0.55) / tail.startKpc)
            for (index in 0 until tail.count) {
                val curve = tail.phaseRadians + PI * index + logRadius / tail.pitchTangent
                val residual = wrapToPi(azimuthRadians - curve)
                val crossDistanceKpc = radiusKpc * abs(residual) * tail.pitchCosine
                val normalized = crossDistanceKpc / tail.widthSigmaKpc
                total += exp(-0.5 * normalized * normalized) * window * tail.strength
            }
        }
        return total.coerceAtMost(1.0)
    }

    // ------------------------------------------------------------------
    // 发光累积
    // ------------------------------------------------------------------

    /**
     * 累加一点的**弥散光**（未分辨星光的积分）到 `out[0..2]`。
     *
     * 不做任何对象分配：光线步进会调用几亿次，`LinearColor` 的临时对象会让 GC 成为瓶颈。
     *
     * 星族分配（按亮度权重，不是质量）：
     * - 盘面老星族：整体暖白；
     * - 旋臂：混入年轻蓝白，臂脊处最多占一半；
     * - 核球 / 棒：黄橙，核球中心额外加一点白色（真实核球中心有更热的星族）。
     *
     * @param scale 采样权重（步进里传 `Δs`，把"每 kpc 的发光"积成"沿视线的总发光"）
     */
    fun accumulateEmissivity(
        xKpc: Double,
        yKpc: Double,
        zKpc: Double,
        out: DoubleArray,
        scale: Double = 1.0,
    ) {
        if (scale <= 0.0) return
        val radius = radiusKpc(xKpc, zKpc)
        // 盘外的点只可能有核球 / 晕的贡献；用便宜的包围盒先排除，省掉昂贵的 atan2。
        if (radius > parameters.diskRadiusKpc * 1.06 && abs(yKpc) > 4.0) return
        val azimuth = azimuthRadians(xKpc, zKpc)
        val arm = armProfile(radius, azimuth)
        // 臂刺 / 羽毛只加在发光上，不改 `armProfile` 本身：主臂结构测试仍只测主臂，
        // 而观感上短支会像"从亮带上甩出去的刻丝"。
        val branch = branchProfile(radius, azimuth)
        val armCombined = (arm + 0.55 * branch).coerceAtMost(1.25)

        val disk = diskDensityWithArm(xKpc, yKpc, zKpc, radius, azimuth, armCombined)
        if (disk > 1e-6) {
            val youngShare = (parameters.diskYoungStarShare + parameters.armYoungStarBoost * armCombined)
                .coerceAtMost(0.92)
            val oldShare = 1.0 - youngShare
            addColor(out, GalaxyPalette.oldDisk, disk * oldShare * parameters.diskGain * scale)
            addColor(out, GalaxyPalette.youngArm, disk * youngShare * parameters.youngDiskGain * scale)
        }

        // 环：盘内的另一套发光分量。垂直方向很薄（环是盘面里的结构，不是球壳）。
        val ring = ringProfile(radius, azimuth)
        if (ring > 1e-6) {
            val warpedHeight = yKpc - warpHeightKpc(radius, azimuth)
            val vertical = exp(-abs(warpedHeight) / max(0.08, parameters.diskScaleHeightKpc * 1.1))
            val ringYoung = (parameters.diskYoungStarShare + ringYoungStarShare * ring).coerceIn(0.0, 0.95)
            val ringOld = 1.0 - ringYoung
            val ringLight = ring * vertical * 0.90
            addColor(out, GalaxyPalette.oldDisk, ringLight * ringOld * parameters.diskGain * scale)
            addColor(out, GalaxyPalette.youngArm, ringLight * ringYoung * parameters.youngDiskGain * scale)
        }

        val bar = barDensity(xKpc, yKpc, zKpc)
        if (bar > 1e-6) {
            addColor(out, GalaxyPalette.bulge, bar * parameters.barGain * scale)
        }

        // 棒端亮结：多数是年老星族，少数是蓝色星暴结。
        val knot = ansaeWeight(xKpc, yKpc, zKpc)
        if (knot > 1e-6) {
            val feature = ansae
            if (feature != null && feature.starForming) {
                addColor(out, GalaxyPalette.youngArm, knot * parameters.barGain * 0.9 * scale)
                addColor(out, GalaxyPalette.hotYoung, knot * 0.6 * scale)
            } else {
                addColor(out, GalaxyPalette.bulge, knot * parameters.barGain * 1.1 * scale)
            }
        }

        val bulge = bulgeDensity(xKpc, yKpc, zKpc)
        if (bulge > 1e-6) {
            // 核球最内侧（r < 0.4 Re）再叠 40% 白色，制造"过曝的核心"。
            val coreBoost = 1.0 + 0.4 * exp(-9.0 * (radius / parameters.bulgeEffectiveRadiusKpc).let { it * it })
            addColor(out, GalaxyPalette.bulge, bulge * parameters.bulgeGain * coreBoost * scale)
            addColor(out, GalaxyPalette.coreWhite, bulge * parameters.bulgeGain * 0.35 * scale)
        }

        // 核星团 / AGN：比核球更小、更白；AGN 再叠一个更蓝的点源。
        val nucleus = nucleusWeight(xKpc, yKpc, zKpc)
        if (nucleus > 1e-6) {
            addColor(out, GalaxyPalette.coreWhite, nucleus * 3.4 * scale)
            if (nuclearCluster?.activeNucleus == true) {
                addColor(out, GalaxyPalette.hotYoung, nucleus * 1.2 * scale)
            }
        }

        // 潮汐尾 / 壳层：盘外很淡的年老星族，用暖白而不是蓝白（并合遗迹里年轻星少）。
        val tail = tidalTailProfile(radius, azimuth)
        if (tail > 1e-6) {
            addColor(out, GalaxyPalette.oldDisk, tail * parameters.diskGain * 0.055 * scale)
        }

        val halo = haloDensity(xKpc, yKpc, zKpc)
        if (halo > 1e-6) {
            addColor(out, GalaxyPalette.halo, halo * parameters.haloGain * scale)
        }
    }

    /** 三阶 smoothstep：`edge0` 处 0，`edge1` 处 1。 */
    fun smoothstep(edge0: Double, edge1: Double, value: Double): Double {
        if (edge1 <= edge0) return if (value < edge0) 0.0 else 1.0
        val t = ((value - edge0) / (edge1 - edge0)).coerceIn(0.0, 1.0)
        return t * t * (3.0 - 2.0 * t)
    }

    /**
     * 预解算的环：角度换成 cos/sin、FWHM 换成 σ。
     *
     * 逐样本只做乘加与一次 `cos/sin`（方位角已经是弧度），不再做 `toRadians`。
     */
    private class ResolvedRing(feature: RingFeature) {
        val radiusKpc: Double = feature.radiusKpc
        val sigmaKpc: Double = max(0.03, feature.widthKpc) / 2.355
        val inverseAxisRatio: Double = 1.0 / feature.axisRatio
        val angleRadians: Double = Math.toRadians(feature.positionAngleDegrees)
        val harmonic: Int = feature.harmonic
        val strength: Double = feature.strength
        val youngStarShare: Double = feature.youngStarShare
    }

    /** 预解算的臂刺 / 羽毛：螺距的正切与余弦只算一次。 */
    private class ResolvedBranch(feature: ArmBranchFeature, armPhaseRadians: Double) {
        val count: Int = feature.count
        val phaseRadians: Double = armPhaseRadians + Math.toRadians(feature.phaseOffsetDegrees)
        val startKpc: Double = feature.startRadiusKpc
        val endKpc: Double = feature.endRadiusKpc
        val pitchTangent: Double = tan(Math.toRadians(feature.pitchDegrees))
        val pitchCosine: Double = cos(Math.toRadians(feature.pitchDegrees))
        val widthSigmaKpc: Double = max(0.04, feature.widthKpc) / 2.355
        val strength: Double = feature.strength
    }

    /** 预解算的潮汐尾：径向窗口与脊线参数。 */
    private class ResolvedTail(feature: TidalTailFeature) {
        val count: Int = feature.count
        val startKpc: Double = feature.startRadiusKpc
        val endKpc: Double = feature.startRadiusKpc + feature.lengthKpc
        val phaseRadians: Double = Math.toRadians(feature.phaseDegrees)
        val pitchTangent: Double = tan(Math.toRadians(feature.pitchDegrees))
        val pitchCosine: Double = cos(Math.toRadians(feature.pitchDegrees))
        val widthSigmaKpc: Double = max(0.05, feature.widthKpc) / 2.355
        val strength: Double = feature.strength
    }

    companion object {
        /** 把相位折到 `(-π, π]`，用于求"离臂脊最近的那条臂"的角残差。 */
        fun wrapToPi(angle: Double): Double {
            var wrapped = angle % (2.0 * PI)
            if (wrapped > PI) wrapped -= 2.0 * PI
            if (wrapped <= -PI) wrapped += 2.0 * PI
            return wrapped
        }

        /** 分量乘加；独立出来是为了在步进里避免任何临时对象。 */
        private fun addColor(out: DoubleArray, color: LinearColor, scale: Double) {
            if (scale == 0.0) return
            out[0] += color.r * scale
            out[1] += color.g * scale
            out[2] += color.b * scale
        }
    }
}

// 移植自：E:/pico/labs/pre_dev_sky_lab/src/main/kotlin/com/spacetraveler/predev/sky/galaxy/GalaxyModel.kt
// 原算法：自研（本仓库子项目 pre_dev_sky_lab），无第三方代码，见 docs/architecture/ADR-0020
// 移植日期：2026-11-15 · 改动：包名改为 com.spacetraveler.*；Vec3 → DoubleVec3（父项目已有的双精度类型）；无其它算法改动
package com.spacetraveler.galaxy

import com.spacetraveler.math.LinearColor
import com.spacetraveler.math.smoothstep
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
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
 * ## 分量怎么合成
 *
 * 盘、臂、环是**同一批盘星**的密度调制，不各加一份光。棒区会扣掉一份内盘，
 * 因为棒是盘星的重排，不是叠在完整指数盘上的第二块恒星。核球、晕、潮汐尾
 * 仍是各自的发光分量。尘埃不发光，只在渲染器里按步衰减它后面的光。
 *
 * ## 为什么把密度写成纯函数
 *
 * 光线步进、粒子采样、单元测试三处要用**同一套**分布，否则星点会飘到没有光的
 * 地方（或反过来）。这里所有函数都只依赖 [parameters] 与坐标，没有随机数、没有状态。
 *
 * @param parameters 配方
 */
class GalaxyModel(val parameters: GalaxyParameters) {

    private val logArmSpan = ln(parameters.diskRadiusKpc / parameters.armStartRadiusKpc).coerceAtLeast(0.25)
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

    /**
     * 1–2 条的短螺线段（猎户臂、3 kpc 臂）。
     *
     * 它们有自己的螺距和相位，不是从尘带上斜伸出去的短羽。
     */
    private val armSegments: List<ArmSegment> =
        parameters.features.filterIsInstance<ArmBranchFeature>()
            .filter { it.count <= 2 }
            .flatMap { feature ->
                val pitch = feature.pitchDegrees
                val phase = Math.toRadians(feature.phaseOffsetDegrees)
                (0 until feature.count).map { index ->
                    ArmSegment(
                        phaseOffsetRadians = phase + PI * index,
                        pitchDegrees = pitch,
                        startKpc = feature.startRadiusKpc,
                        endKpc = feature.endRadiusKpc,
                        widthKpc = feature.widthKpc,
                        strength = feature.strength,
                    )
                }
            }

    /**
     * 从主臂尘带长出的短羽。锚点和方向在构造时算好，步进里只做点到线段的距离。
     *
     * `count >= 3` 才走这条；再少的条目是 [armSegments]。
     */
    private val featherSpurs: List<FeatherSpur> = buildFeatherSpurs()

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
            // 伪环不是正圆上切一刀：亮弧顺着方位把半径拧开一点，亮的地方也更宽。
            val arcPhase = ring.harmonic * (azimuthRadians - ring.angleRadians)
            val arc = if (ring.harmonic <= 0) 1.0 else 0.5 + 0.5 * cos(arcPhase)
            val targetRadius = if (ring.harmonic <= 0) {
                ring.radiusKpc
            } else {
                ring.radiusKpc * (1.0 + 0.06 * sin(arcPhase))
            }
            val sigma = if (ring.harmonic <= 0) ring.sigmaKpc else ring.sigmaKpc * (0.72 + 0.50 * arc)
            val normalized = (ellipticalRadius - targetRadius) / sigma
            val radial = exp(-0.5 * normalized * normalized)
            if (radial < 1.0e-4) continue
            val azimuthal = if (ring.harmonic <= 0) {
                1.0
            } else {
                // 0.5 + 0.5cos 在 [0,1]；平方后暗段更暗、亮弧更集中，读起来才像"断开的环"。
                0.15 + 0.85 * arc * arc
            }
            total += radial * azimuthal * ring.strength
        }
        return total.coerceAtMost(1.5)
    }

    /**
     * 短螺线段与尘带短羽的平面权重。
     *
     * 短段是自己的对数螺线，只在给定半径窗里出现。短羽是初始化时钉在尘带上的线段，
     * 这里只算点到线段的距离。两者都不会绕中心排成一圈等分刻度。
     *
     * @return 0（不在分支上）到约 1.5（多条叠加）
     */
    fun branchProfile(radiusKpc: Double, azimuthRadians: Double): Double {
        if (armSegments.isEmpty() && featherSpurs.isEmpty()) return 0.0
        var total = 0.0
        for (segment in armSegments) {
            if (radiusKpc < segment.startKpc * 0.82 || radiusKpc > segment.endKpc * 1.05) continue
            val appear = smoothstep(segment.startKpc * 0.86, segment.startKpc, radiusKpc)
            val disappear = 1.0 - smoothstep(segment.endKpc * 0.90, segment.endKpc, radiusKpc)
            val window = appear * disappear
            if (window <= 0.0) continue
            val ridge = armWeight(
                radiusKpc, azimuthRadians,
                armCount = 1,
                phaseOffsetRadians = segment.phaseOffsetRadians,
                widthKpc = segment.widthKpc,
                pitchDegrees = segment.pitchDegrees,
                pitchDriftDegrees = 0.0,
                bendPhaseRadians = 0.0,
                trailingWidthRatio = parameters.armTrailingWidthRatio,
                includeBend = false,
            )
            total += ridge * window * segment.strength
        }
        if (featherSpurs.isNotEmpty()) {
            val x = radiusKpc * cos(azimuthRadians)
            val z = radiusKpc * sin(azimuthRadians)
            for (spur in featherSpurs) {
                val dx = x - spur.originX
                val dz = z - spur.originZ
                val along = dx * spur.dirX + dz * spur.dirZ
                if (along < -0.25 || along > spur.lengthKpc) continue
                val cross = dx * spur.dirZ - dz * spur.dirX
                val alongFade = smoothstep(-0.05, spur.lengthKpc * 0.18, along) *
                    (1.0 - smoothstep(spur.lengthKpc * 0.62, spur.lengthKpc, along))
                val normalized = cross / spur.sigmaKpc
                total += exp(-0.5 * normalized * normalized) * alongFade * spur.strength
            }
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
     * 巨 HII 链沿旋臂的成串权重：`1` = 正好在结上，`1 - concentration` = 结间。
     *
     * 结按「沿臂的半径 + 臂序号错位」排布，不同臂上的结不落在同一个半径，
     * 所以不会在盘上画出一圈等半径的珠子。接受率仍要再乘臂权重，结才会贴在臂上。
     * 只给 [GalaxySampler] 用，不参与弥散光。
     *
     * @param azimuthRadians 盘面方位角（弧度）；无旋臂时忽略
     */
    fun hiiChainWeight(radiusKpc: Double, azimuthRadians: Double = 0.0): Double {
        val chain = hiiChain ?: return 1.0
        if (radiusKpc < chain.startRadiusKpc || radiusKpc > chain.endRadiusKpc) return 0.5
        val spacing = (chain.endRadiusKpc - chain.startRadiusKpc) / chain.beadCount
        val armShift = if (parameters.armCount <= 0) {
            0.0
        } else {
            nearestArmIndex(radiusKpc, azimuthRadians) * spacing * 0.47
        }
        val along = radiusKpc - chain.startRadiusKpc + armShift
        val turns = along / spacing
        val wrapped = turns - floor(turns)
        val frac = if (wrapped < 0.0) wrapped + 1.0 else wrapped
        val dist = minOf(frac, 1.0 - frac)
        val sigma = 0.10 + 0.12 * (1.0 - chain.concentration)
        val knot = exp(-0.5 * (dist / sigma) * (dist / sigma))
        return (1.0 - chain.concentration) + chain.concentration * knot
    }

    /** 离该点最近的主臂序号。用于把 HII 结在不同臂上错开。 */
    private fun nearestArmIndex(radiusKpc: Double, azimuthRadians: Double): Int {
        val count = parameters.armCount
        if (count <= 1) return 0
        var best = 0
        var bestDistance = Double.POSITIVE_INFINITY
        for (index in 0 until count) {
            val delta = abs(wrapToPi(azimuthRadians - ridgeAzimuth(radiusKpc, index)))
            if (delta < bestDistance) {
                bestDistance = delta
                best = index
            }
        }
        return best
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

    /**
     * 尘埃层中面的高度（kpc）= 翘曲 + 波纹。
     *
     * 恒星盘只叠翘曲（[warpHeightKpc]）；尘埃层额外叠一层沿方位起伏的波纹
     * （[GalaxyParameters.dustCorrugationKpc]）。波纹只在 `R > 2 kpc` 长起来：
     * 内盘由棒前缘尘带主导，再叠一层反而会把核球糊成一块。
     *
     * @param radiusKpc 盘面内半径
     * @param azimuthRadians 盘面方位角（弧度）
     * @return 中面高度（kpc，正值朝盘面法线 +Y）
     */
    fun dustMidplaneHeightKpc(radiusKpc: Double, azimuthRadians: Double): Double {
        val warp = warpHeightKpc(radiusKpc, azimuthRadians)
        val amplitude = parameters.dustCorrugationKpc
        if (amplitude <= 0.0) return warp
        val onset = smoothstep(1.2, 3.0, radiusKpc)
        if (onset <= 0.0) return warp
        val xKpc = radiusKpc * cos(azimuthRadians)
        val zKpc = radiusKpc * sin(azimuthRadians)
        // 三组平面波而不是 `sin(k·θ)`：方位角的频率在盘心会无限快，
        // 用 θ 写会在 R < 1 kpc 抖出比纹素还细的丝；平面波在空间里处处光滑。
        // 三组方向互成约 60°，所以叠出来是斑块状的起伏，不是一组平行波纹。
        val ripple = (
            sin(CORRUGATION_WAVE_A_K * (xKpc * CORRUGATION_WAVE_A_X + zKpc * CORRUGATION_WAVE_A_Z)) +
                0.55 * sin(
                    CORRUGATION_WAVE_B_K * (xKpc * CORRUGATION_WAVE_B_X + zKpc * CORRUGATION_WAVE_B_Z) +
                        CORRUGATION_PHASE_MID,
                ) +
                0.30 * sin(
                    CORRUGATION_WAVE_C_K * (xKpc * CORRUGATION_WAVE_C_X + zKpc * CORRUGATION_WAVE_C_Z) +
                        CORRUGATION_PHASE_SHORT,
                )
            ) / 1.85
        return warp + amplitude * onset * ripple
    }

    // ------------------------------------------------------------------
    // 旋臂
    // ------------------------------------------------------------------

    /**
     * 一组等角对数螺线的高斯权重：`1` 在臂脊上，远离时指数衰减。
     *
     * 臂脊满足 `θ(R) = θ0 + 2πk/m − ∫ dlnR / tan(p(R))`。
     * 对数项也乘上条数，标称螺距才等于画出的螺距；只乘方位角会把多条臂撑成近径向的刻度。
     * `p(R)` 从臂根到外盘线性变化（[GalaxyParameters.armPitchDriftDegrees]），
     * 积分用两端 `1/tan` 的梯形近似。
     *
     * 横距的符号：正值在方位角更大的一侧，也就是离开尘埃、朝下游的拖尾。
     * 这一侧用 [GalaxyParameters.armTrailingWidthRatio] 加宽。
     *
     * @param includeBend 短螺线段自己不再叠主臂的弯折，避免和主臂锁成同一条波
     */
    private fun armWeight(
        radiusKpc: Double,
        azimuthRadians: Double,
        armCount: Int,
        phaseOffsetRadians: Double,
        widthKpc: Double,
        pitchDegrees: Double,
        pitchDriftDegrees: Double,
        bendPhaseRadians: Double,
        trailingWidthRatio: Double,
        includeBend: Boolean,
    ): Double {
        if (armCount <= 0) return 0.0
        val safeRadius = max(radiusKpc, 0.30)
        // 同一采样点的缠绕、弯曲和局部螺距共用半径对数。
        val logRadius = ln(safeRadius / parameters.armStartRadiusKpc)
        val localPitch = Math.toRadians((pitchDegrees + pitchDriftDegrees * (logRadius / logArmSpan)).coerceIn(7.0, 40.0))
        val basePitch = Math.toRadians(pitchDegrees.coerceIn(7.0, 40.0))
        val winding = 0.5 * (1.0 / tan(basePitch) + 1.0 / tan(localPitch)) * logRadius
        val bend = if (includeBend) bendAtLogRadius(logRadius, bendPhaseRadians) else 0.0
        val phase = armCount * (azimuthRadians - armPhaseRadians - phaseOffsetRadians + winding + bend)
        val residual = wrapToPi(phase) / armCount
        val crossDistanceKpc = safeRadius * residual * cos(localPitch)
        val baseSigma = max(0.08, widthKpc) / 2.355
        val sideSigma = if (residual > 0.0) baseSigma * trailingWidthRatio else baseSigma
        // 臂间距的大约 0.28：再宽，相邻臂会在外盘合成一个环。
        val sigmaCap = safeRadius * PI / armCount * 0.28
        val sigmaKpc = minOf(sideSigma, sigmaCap)
        val normalized = crossDistanceKpc / sigmaKpc
        return exp(-0.5 * normalized * normalized)
    }

    /**
     * 旋臂总权重：主臂 + 夹在臂间的短臂，两端平滑淡出。
     *
     * 短臂的相位是主臂间隙的中心（`π / 主臂条数`），螺距只差几度，径向窗口更短、更窄。
     *
     * @return `0`（臂间）到约 `1`（臂脊）
     */
    fun armProfile(radiusKpc: Double, azimuthRadians: Double): Double {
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

        val widthKpc = grownArmWidth(radiusKpc, 1.0)
        val primary = armWeight(
            radiusKpc, azimuthRadians,
            armCount = parameters.armCount,
            phaseOffsetRadians = 0.0,
            widthKpc = widthKpc,
            pitchDegrees = parameters.armPitchDegrees,
            pitchDriftDegrees = parameters.armPitchDriftDegrees,
            bendPhaseRadians = 0.0,
            trailingWidthRatio = parameters.armTrailingWidthRatio,
            includeBend = true,
        ) * majorOuterFade(radiusKpc)
        if (parameters.secondaryArmCount <= 0 || parameters.secondaryArmContrast <= 0.0) {
            return primary * startFade * endFade
        }
        val secondary = minorArmWeight(radiusKpc, azimuthRadians)
        return max(primary, secondary * parameters.secondaryArmContrast) * startFade * endFade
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
            pitchDegrees = parameters.armPitchDegrees,
            pitchDriftDegrees = parameters.armPitchDriftDegrees,
            bendPhaseRadians = 0.0,
            trailingWidthRatio = 1.0,
            includeBend = true,
        ) * majorOuterFade(radiusKpc)
        if (parameters.secondaryArmCount <= 0 || parameters.secondaryArmContrast <= 0.0) {
            return primary * endFade
        }
        val dustScale = (parameters.dustArmWidthKpc / max(parameters.armWidthKpc, 0.2)).coerceIn(0.12, 0.85)
        val secondary = minorArmWeight(
            radiusKpc,
            azimuthRadians + dustOffsetRadians,
            trailingWidthRatio = 1.0,
            widthScale = parameters.minorArmWidthScale * dustScale,
        )
        return max(primary, secondary * parameters.secondaryArmContrast) * endFade
    }

    /**
     * 夹在主臂间隙里的短臂。
     *
     * 相位取主臂间隙中心。螺距只比主臂开 [GalaxyParameters.minorArmPitchOffsetDegrees]，
     * 弯折相位差 π，所以它不会描着主臂走成一条平行复制。尘埃调用时拖尾比传 1，暗纹保持窄。
     */
    private fun minorArmWeight(
        radiusKpc: Double,
        azimuthRadians: Double,
        trailingWidthRatio: Double = parameters.armTrailingWidthRatio,
        widthScale: Double = parameters.minorArmWidthScale,
    ): Double {
        val window = minorRadialWindow(radiusKpc)
        if (window <= 0.0) return 0.0
        val weight = armWeight(
            radiusKpc, azimuthRadians,
            armCount = parameters.secondaryArmCount,
            phaseOffsetRadians = PI / parameters.armCount,
            widthKpc = grownArmWidth(radiusKpc, widthScale),
            pitchDegrees = parameters.armPitchDegrees + parameters.minorArmPitchOffsetDegrees,
            pitchDriftDegrees = -0.55 * parameters.armPitchDriftDegrees,
            bendPhaseRadians = PI,
            trailingWidthRatio = trailingWidthRatio,
            includeBend = true,
        )
        return weight * window
    }

    /** 主臂在 [GalaxyParameters.armOuterFraction] 之外淡出。1 表示一直到盘边，不再额外截。 */
    private fun majorOuterFade(radiusKpc: Double): Double {
        if (parameters.armOuterFraction >= 0.98) return 1.0
        val span = parameters.diskRadiusKpc - parameters.armStartRadiusKpc
        val outer = parameters.armStartRadiusKpc + span * parameters.armOuterFraction
        return 1.0 - smoothstep(outer * 0.86, outer, radiusKpc)
    }

    /** 短臂只活在自己的径向窗口里。 */
    private fun minorRadialWindow(radiusKpc: Double): Double {
        val span = parameters.diskRadiusKpc - parameters.armStartRadiusKpc
        val inner = parameters.armStartRadiusKpc + span * parameters.minorArmInnerFraction
        val outer = parameters.armStartRadiusKpc + span * parameters.minorArmOuterFraction
        val appear = smoothstep(inner * 0.82, inner, radiusKpc)
        val disappear = 1.0 - smoothstep(outer * 0.88, outer, radiusKpc)
        return appear * disappear
    }

    /** 臂宽随半径增长。`scale` 让短臂更细，增长比例与主臂相同。 */
    private fun grownArmWidth(radiusKpc: Double, scale: Double): Double {
        val grown = parameters.armWidthKpc +
            parameters.armWidthGrowth * max(0.0, radiusKpc - parameters.armStartRadiusKpc)
        return max(0.12, grown * scale)
    }

    /**
     * 从臂根积到 [radiusKpc] 的方位缠绕（弧度）。
     *
     * `dθ = −dlnR / tan(p)`。p 随 ln R 线性变时，用两端 1/tan 的平均做梯形积分。
     */
    private fun windingRadians(radiusKpc: Double, pitchDegrees: Double, pitchDriftDegrees: Double): Double {
        val logRadius = ln(max(radiusKpc, 0.30) / parameters.armStartRadiusKpc)
        val edge = logArmSpan
        val fraction = logRadius / edge
        val base = pitchDegrees.coerceIn(7.0, 40.0)
        val local = (pitchDegrees + pitchDriftDegrees * fraction).coerceIn(7.0, 40.0)
        return 0.5 * (1.0 / tan(Math.toRadians(base)) + 1.0 / tan(Math.toRadians(local))) * logRadius
    }

    /** 该半径上的螺距角（弧度），已夹在 7–40°。 */
    private fun localPitchRadians(radiusKpc: Double, pitchDegrees: Double, pitchDriftDegrees: Double): Double {
        val logRadius = ln(max(radiusKpc, 0.30) / parameters.armStartRadiusKpc)
        val edge = logArmSpan
        val local = pitchDegrees + pitchDriftDegrees * (logRadius / edge)
        return Math.toRadians(local.coerceIn(7.0, 40.0))
    }

    /**
     * 慢弯折 + 小尺度抖动，单位是方位角（弧度）。
     *
     * 弯折走 [GalaxyParameters.armBendCycles] 个周期；抖动保留原来的 2.6 / ln R，
     * 幅度压到 0.35，避免把螺距修正又晃回去。
     */
    private fun bendRadians(radiusKpc: Double, phaseShiftRadians: Double): Double =
        bendAtLogRadius(ln(max(radiusKpc, 0.30) / parameters.armStartRadiusKpc), phaseShiftRadians)

    private fun bendAtLogRadius(logRadius: Double, phaseShiftRadians: Double): Double {
        val edge = logArmSpan
        val fraction = logRadius / edge
        val bend = parameters.armBendRadians *
            sin(2.0 * PI * parameters.armBendCycles * fraction + phaseShiftRadians)
        val ripple = parameters.armFeathering * 0.35 * sin(2.6 * logRadius + 1.1 + phaseShiftRadians)
        return bend + ripple
    }

    /** 第 [armIndex] 条主臂在该半径上的脊线方位（弧度）。短羽从这条脊的尘带侧长出。 */
    private fun ridgeAzimuth(radiusKpc: Double, armIndex: Int): Double {
        val count = parameters.armCount.coerceAtLeast(1)
        val winding = windingRadians(radiusKpc, parameters.armPitchDegrees, parameters.armPitchDriftDegrees)
        val bend = bendRadians(radiusKpc, 0.0)
        return armPhaseRadians + (2.0 * PI * armIndex) / count - winding - bend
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
        val warpedHeight = yKpc - dustMidplaneHeightKpc(radiusKpc, azimuthRadians)
        val sheet = exp(-radiusKpc / parameters.dustScaleLengthKpc) *
            exp(-abs(warpedHeight) / parameters.dustScaleHeightKpc)
        val arm = dustArmProfile(radiusKpc, azimuthRadians)
        // 0.05：臂间也有稀薄尘埃（真实盘面到处是尘埃，不是只在臂里）。
        // 棒前缘尘带加在同一张薄片上，这样侧视时它和旋臂暗纹一样薄，不会变成一团黑雾。
        val barLane = barDustLaneWeight(xKpc, zKpc)
        return sheet * (0.05 + arm + BAR_DUST_LANE_GAIN * barLane) * parameters.dustGain
    }

    /**
     * 棒前缘尘埃带的平面权重。
     *
     * Athanassoula 1992（MNRAS 259）里，棒旋的直尘带贴在棒的前缘、绕中心转 180° 对称，
     * 而不是沿棒的长轴剖开。这里用正螺距的拖尾旋臂约定：方位角增加的方向是旋转方向，
     * 所以 +along 那一半的尘带放在 +across（见 [GalaxyCamera] 同一套盘面坐标的方位角定义）。
     *
     * @return 0（不在尘带上）到 1（尘带脊）
     */
    fun barDustLaneWeight(xKpc: Double, zKpc: Double): Double {
        if (parameters.barGain <= 0.0 || parameters.barHalfLengthKpc < 0.8) return 0.0
        val along = xKpc * barCosine + zKpc * barSine
        val across = -xKpc * barSine + zKpc * barCosine
        val halfLength = parameters.barHalfLengthKpc
        val absAlong = abs(along)
        if (absAlong > halfLength * 1.05) return 0.0
        val innerEdge = halfLength * 0.18
        val innerFade = smoothstep(innerEdge * 0.55, innerEdge, absAlong)
        val outerFade = 1.0 - smoothstep(halfLength * 0.78, halfLength * 1.02, absAlong)
        if (innerFade <= 0.0 || outerFade <= 0.0) return 0.0
        val side = if (along >= 0.0) 1.0 else -1.0
        // 外端略向外弯，接到旋臂尘带，而不是两根一直延伸的直尺。
        val bow = 1.0 + 0.48 * (absAlong / halfLength) * (absAlong / halfLength)
        val laneCenter = side * parameters.barHalfWidthKpc * BAR_DUST_LANE_OFFSET_FRACTION * bow
        val delta = across - laneCenter
        val sigma = max(0.12, parameters.barHalfWidthKpc * 0.16)
        val lane = exp(-0.5 * (delta / sigma) * (delta / sigma))
        return lane * innerFade * outerFade
    }

    /**
     * 某一星族在盘面上的权重。
     *
     * `phaseFraction = 0` 是老星臂脊。[YOUNG_PHASE_FRACTION] 与 [HII_PHASE_FRACTION]
     * 沿尘埃偏移的方向挪到臂的肩上：尘埃在凹侧，电离区和年轻星在尘埃与老星之间。
     * 这是密度波激波后的年龄序（Roberts 1969, ApJ 158），不是三条互相独立的螺线。
     *
     * @param phaseFraction 0 = 老星脊，1 = 与尘埃带重合
     * @return 0（臂间）到约 1.25（臂脊加臂刺）
     */
    fun populationWeight(radiusKpc: Double, azimuthRadians: Double, phaseFraction: Double): Double {
        val shifted = azimuthRadians + dustOffsetRadians * phaseFraction
        val arm = armProfile(radiusKpc, shifted)
        val branch = branchProfile(radiusKpc, shifted)
        return (arm + 0.55 * branch).coerceAtMost(1.25)
    }

    /**
     * 棒端亮结的权重。圆结、沿棒短线、棒端外弧三种轮廓，两端各一份。
     *
     * 线状沿棒拉长、横向收窄；弧状只留棒端外侧大约 ±55° 的一段，不绕成整圈。
     */
    private fun ansaeWeight(xKpc: Double, yKpc: Double, zKpc: Double): Double {
        val feature = ansae ?: return 0.0
        val along = xKpc * barCosine + zKpc * barSine
        val across = -xKpc * barSine + zKpc * barCosine
        val end = parameters.barHalfLengthKpc * 0.96
        val vertical = exp(-0.5 * (yKpc / (feature.widthKpc * 0.9)).let { it * it })
        val planar = when (feature.shape) {
            AnsaeShape.KNOT -> {
                if (abs(along) > end + feature.widthKpc * 3.2) return 0.0
                val fromEnd = abs(along) - end
                val distance = sqrt(fromEnd * fromEnd + across * across) / feature.widthKpc
                exp(-0.5 * distance * distance)
            }
            AnsaeShape.STREAK -> {
                if (abs(along) > end + feature.widthKpc * 3.4) return 0.0
                val fromEnd = (abs(along) - end) / (feature.widthKpc * 2.4)
                val side = across / (feature.widthKpc * 0.38)
                exp(-0.5 * fromEnd * fromEnd) * exp(-0.5 * side * side)
            }
            AnsaeShape.ARC -> {
                val radius = sqrt(along * along + across * across)
                val radial = (radius - end) / (feature.widthKpc * 0.85)
                if (abs(radial) > 3.2) return 0.0
                val opening = atan2(across, abs(along))
                if (abs(opening) > 1.15) return 0.0
                val angular = opening / 0.55
                exp(-0.5 * radial * radial) * exp(-0.5 * angular * angular)
            }
        }
        return planar * vertical * feature.strength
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
     * 潮汐尾或壳层的平面权重。
     *
     * 尾巴：`θ(R) = phase + ln(R/Rstart)/tan(pitch)`，沿程变宽，并有一团团的亮度起伏。
     * 壳层：固定半径上的弧，外缘比内缘更锐，相邻壳层差 180°。两者都只在盘缘外生效。
     */
    private fun tidalTailProfile(radiusKpc: Double, azimuthRadians: Double): Double {
        if (resolvedTails.isEmpty()) return 0.0
        var total = 0.0
        for (tail in resolvedTails) {
            total += if (tail.interleavedArc) {
                shellArcWeight(tail, radiusKpc, azimuthRadians)
            } else {
                tidalStreamWeight(tail, radiusKpc, azimuthRadians)
            }
        }
        return total.coerceAtMost(1.0)
    }

    /** 一条潮汐尾：螺距就是参数本身，拖尾越远越宽，亮度沿程成团。 */
    private fun tidalStreamWeight(tail: ResolvedTail, radiusKpc: Double, azimuthRadians: Double): Double {
        if (radiusKpc < tail.startKpc * 0.86 || radiusKpc > tail.endKpc * 1.06) return 0.0
        val window = smoothstep(tail.startKpc * 0.86, tail.startKpc * 1.04, radiusKpc) *
            (1.0 - smoothstep(tail.endKpc * 0.90, tail.endKpc, radiusKpc))
        if (window <= 0.0) return 0.0
        val logRadius = ln(max(radiusKpc, tail.startKpc * 0.55) / tail.startKpc)
        val traveled = ((radiusKpc - tail.startKpc) / max(tail.endKpc - tail.startKpc, 0.2)).coerceIn(0.0, 1.0)
        val sigma = tail.widthSigmaKpc * (1.0 + 1.1 * traveled)
        val clumps = 0.62 + 0.38 * sin(8.0 * traveled * PI + tail.phaseRadians).let { it * it }
        var total = 0.0
        for (index in 0 until tail.count) {
            val curve = tail.phaseRadians + PI * index + logRadius / tail.pitchTangent
            val residual = wrapToPi(azimuthRadians - curve)
            val crossDistanceKpc = radiusKpc * abs(residual) * tail.pitchCosine
            val normalized = crossDistanceKpc / sigma
            total += exp(-0.5 * normalized * normalized) * window * clumps * tail.strength
        }
        return total
    }

    /**
     * 一层壳层弧。
     *
     * 半径固定，不随方位缠绕。方位窗口约 ±75°。外缘 σ 是内缘的 0.45，所以外边界更利。
     * 第二条壳层放在跨度的另一端，相位差 180°。
     */
    private fun shellArcWeight(tail: ResolvedTail, radiusKpc: Double, azimuthRadians: Double): Double {
        var total = 0.0
        val span = max(tail.endKpc - tail.startKpc, 0.4)
        for (index in 0 until tail.count) {
            val shellRadius = tail.startKpc + span * (index + 0.5) / tail.count
            val delta = radiusKpc - shellRadius
            val sigma = if (delta > 0.0) tail.widthSigmaKpc * 0.45 else tail.widthSigmaKpc
            val radial = exp(-0.5 * (delta / sigma) * (delta / sigma))
            if (radial < 1.0e-4) continue
            val center = tail.phaseRadians + PI * index
            val opening = abs(wrapToPi(azimuthRadians - center))
            if (opening > 1.7) continue
            val angular = exp(-0.5 * (opening / 0.85) * (opening / 0.85))
            total += radial * angular * tail.strength
        }
        return total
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
        accumulateAt(xKpc, yKpc, zKpc, out, scale, radius, azimuthRadians(xKpc, zKpc))
    }

    /** 同一步的尘衰减与发光复用柱坐标，避免重复 atan2。 */
    internal fun accumulateAt(
        xKpc: Double, yKpc: Double, zKpc: Double, out: DoubleArray, scale: Double,
        radius: Double, azimuth: Double,
    ) {
        // 只在积分的包围范围内求盘面和核球。
        if (radius > parameters.diskRadiusKpc * 1.06 && abs(yKpc) > 4.0) return
        val arm = armProfile(radius, azimuth)
        // 臂刺 / 羽毛只加在发光上，不改 `armProfile` 本身：主臂结构测试仍只测主臂，
        // 而观感上短支会像"从亮带上甩出去的刻丝"。
        val branch = branchProfile(radius, azimuth)
        val armCombined = (arm + 0.55 * branch).coerceAtMost(1.25)

        val disk = diskDensityWithArm(xKpc, yKpc, zKpc, radius, azimuth, armCombined)
        // 环是盘密度的调制，不再另加一层盘。棒区扣掉一份指数盘，棒光在下面单独加。
        val ring = ringProfile(radius, azimuth)
        val barShape = if (parameters.barGain > 0.0 && parameters.barHalfLengthKpc >= 0.8) {
            barDensity(xKpc, yKpc, zKpc)
        } else {
            0.0
        }
        val barKept = 1.0 - BAR_DISK_REPLACED * (barShape / (barShape + 0.35))
        val diskLight = disk * barKept * (1.0 + RING_DENSITY_BOOST * ring)
        if (diskLight > 1e-6) {
            val youngCombined = populationWeight(radius, azimuth, YOUNG_PHASE_FRACTION)
            val armYoung = (parameters.diskYoungStarShare + parameters.armYoungStarBoost * youngCombined)
                .coerceAtMost(0.92)
            val youngShare = max(armYoung, ring * ringYoungStarShare).coerceAtMost(0.92)
            val oldShare = 1.0 - youngShare
            addColor(out, GalaxyPalette.oldDisk, diskLight * oldShare * parameters.diskGain * scale)
            addColor(out, GalaxyPalette.youngArm, diskLight * youngShare * parameters.youngDiskGain * scale)
        }

        val bar = if (barShape > 0.0) barShape else barDensity(xKpc, yKpc, zKpc)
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
            // 花生状核球已经是棒的垂直部分，经典核球只留 [PEANUT_CLASSICAL_BULGE_SCALE]。
            val classicalScale = if (boxyBulge != null && boxyBulge.peanutAmplitude >= 0.2) {
                PEANUT_CLASSICAL_BULGE_SCALE
            } else {
                1.0
            }
            val coreBoost = 1.0 + 0.4 * exp(-9.0 * (radius / parameters.bulgeEffectiveRadiusKpc).let { it * it })
            addColor(out, GalaxyPalette.bulge, bulge * parameters.bulgeGain * coreBoost * classicalScale * scale)
            addColor(out, GalaxyPalette.coreWhite, bulge * parameters.bulgeGain * 0.35 * classicalScale * scale)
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

    /*
     * `smoothstep` 已于 2026-12-05 迁到 `com.spacetraveler.math.Smoothstep`。
     */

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

    /** 一条短对数螺线段：自己的螺距和相位，限制在径向窗口内。 */
    private class ArmSegment(
        val phaseOffsetRadians: Double,
        val pitchDegrees: Double,
        val startKpc: Double,
        val endKpc: Double,
        val widthKpc: Double,
        val strength: Double,
    )

    /**
     * 一条钉在尘带上的短羽。
     *
     * 方向是单位向量，指向下游。长度约臂间距的四分之一到一半，不会绕盘走一圈。
     */
    private class FeatherSpur(
        val originX: Double,
        val originZ: Double,
        val dirX: Double,
        val dirZ: Double,
        val lengthKpc: Double,
        val sigmaKpc: Double,
        val strength: Double,
    )

    /**
     * 把 `count >= 3` 的分支铺成短羽。
     *
     * 每条羽的根在某条主臂的尘带上，方向是臂的外向切线再转向下游，转角就是特征里的螺距角。
     * 沿臂的位置用相位打散，所以不会在每个方位角上各放一根。
     */
    private fun buildFeatherSpurs(): List<FeatherSpur> {
        if (parameters.armCount <= 0) return emptyList()
        val features = parameters.features.filterIsInstance<ArmBranchFeature>().filter { it.count >= 3 }
        if (features.isEmpty()) return emptyList()
        val spurs = ArrayList<FeatherSpur>(features.sumOf { it.count })
        val majorCount = parameters.armCount
        for (feature in features) {
            val slots = (feature.count + majorCount - 1) / majorCount
            val phase = Math.toRadians(feature.phaseOffsetDegrees)
            for (index in 0 until feature.count) {
                val armIndex = index % majorCount
                val slot = index / majorCount
                var along = (slot + 0.5) / slots
                along += 0.16 * sin(phase + index * 1.7)
                along = along.coerceIn(0.08, 0.92)
                val anchorRadius = feature.startRadiusKpc +
                    (feature.endRadiusKpc - feature.startRadiusKpc) * along
                val anchorAzimuth = ridgeAzimuth(anchorRadius, armIndex) - dustOffsetRadians
                val direction = featherDirection(anchorRadius, anchorAzimuth, feature.pitchDegrees)
                val interarm = PI * anchorRadius / majorCount
                val lengthFraction = if (feature.pitchDegrees >= 28.0) 0.26 else 0.42
                val length = (interarm * lengthFraction).coerceIn(0.6, 2.8)
                spurs += FeatherSpur(
                    originX = anchorRadius * cos(anchorAzimuth),
                    originZ = anchorRadius * sin(anchorAzimuth),
                    dirX = direction.first,
                    dirZ = direction.second,
                    lengthKpc = length,
                    sigmaKpc = max(0.04, feature.widthKpc) / 2.355,
                    strength = feature.strength,
                )
            }
        }
        return spurs
    }

    /**
     * 短羽的单位方向：臂的外向切线，再朝方位角增加的方向转 [openingDegrees]。
     *
     * 方位角增加的一侧是尘埃的下游（见 [dustOffsetRadians] 的符号）。
     */
    private fun featherDirection(
        radiusKpc: Double,
        azimuthRadians: Double,
        openingDegrees: Double,
    ): Pair<Double, Double> {
        val localPitch = localPitchRadians(radiusKpc, parameters.armPitchDegrees, parameters.armPitchDriftDegrees)
        val pitchTangent = tan(localPitch).coerceAtLeast(0.12)
        val tangentX = cos(azimuthRadians) + sin(azimuthRadians) / pitchTangent
        val tangentZ = sin(azimuthRadians) - cos(azimuthRadians) / pitchTangent
        val tangentLength = sqrt(tangentX * tangentX + tangentZ * tangentZ).coerceAtLeast(1.0e-6)
        val unitX = tangentX / tangentLength
        val unitZ = tangentZ / tangentLength
        val downstreamX = -sin(azimuthRadians)
        val downstreamZ = cos(azimuthRadians)
        val cross = unitX * downstreamZ - unitZ * downstreamX
        val signed = if (cross >= 0.0) 1.0 else -1.0
        val angle = signed * Math.toRadians(openingDegrees.coerceIn(8.0, 60.0))
        val cosine = cos(angle)
        val sine = sin(angle)
        return Pair(unitX * cosine - unitZ * sine, unitX * sine + unitZ * cosine)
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
        val interleavedArc: Boolean = feature.interleavedArc
    }

    companion object {
        /**
         * 年轻星相对尘埃角偏移的比例。
         *
         * 0.35 让蓝边落在臂脊大约 1 个臂宽 σ 的肩上。再靠近 1 就会掉进尘埃带，蓝光被自己挡住。
         */
        const val YOUNG_PHASE_FRACTION: Double = 0.35

        /**
         * HII 相对尘埃角偏移的比例。
         *
         * 比年轻星更贴激波，仍留在臂肩上，不与尘埃脊重合。
         */
        const val HII_PHASE_FRACTION: Double = 0.58

        /**
         * 棒中心对指数盘的替换强度。
         *
         * `barShape = 1` 时大约留下 54% 的盘光，其余交给棒自己的发光。
         * 0.35 是分母里的软化，避免棒的边缘一刀切。
         */
        const val BAR_DISK_REPLACED: Double = 0.62

        /**
         * 尘埃波纹三组平面波的方向与波数。
         *
         * `K = 2π / 波长`：三条波长 6.7 / 4.1 / 2.6 kpc。沿一条穿过盘心、长约 16 kpc
         * 的视线，每条分量各走 2.4 / 3.9 / 6.2 个周期 —— 中面因此会多次穿过观察者高度，
         * 视线只能**断续**命中 75 pc 薄片。
         *
         * 方向互成约 60°（8°/68°/128°）而不是共线：共线三组叠起来仍是一组平行波纹，
         * 侧面看会露出规则的"百叶窗"；三个方向叠出来是斑块状起伏。
         * 相位与 [GalaxyParameters.warpPhaseDegrees] 无关：翘曲是 m=1 的大尺度抬升，
         * 波纹是更高阶起伏；具体取值只决定暗纹落在盘上哪一段，没有观测依据可对。
         */
        private const val CORRUGATION_PHASE_MID: Double = 1.7
        private const val CORRUGATION_PHASE_SHORT: Double = 3.1

        /** 波纹 A：波长 6.7 kpc，方向约 8°。 */
        private const val CORRUGATION_WAVE_A_K: Double = 0.938
        private const val CORRUGATION_WAVE_A_X: Double = 0.990
        private const val CORRUGATION_WAVE_A_Z: Double = 0.139

        /** 波纹 B：波长 4.1 kpc，方向约 68°。 */
        private const val CORRUGATION_WAVE_B_K: Double = 1.532
        private const val CORRUGATION_WAVE_B_X: Double = 0.375
        private const val CORRUGATION_WAVE_B_Z: Double = 0.927

        /** 波纹 C：波长 2.6 kpc，方向约 128°。 */
        private const val CORRUGATION_WAVE_C_K: Double = 2.417
        private const val CORRUGATION_WAVE_C_X: Double = -0.616
        private const val CORRUGATION_WAVE_C_Z: Double = 0.788

        /**
         * 环对当地盘密度的附加倍数。
         *
         * 环权重为 1 时盘光约为 1.9 倍，和原先「盘 + 另加 0.9 份环光」同一量级，
         * 但不再是第二层与盘垂直结构不一致的光。
         */
        const val RING_DENSITY_BOOST: Double = 0.90

        /**
         * 有明显花生状核球时，经典核球发光保留的比例。
         *
         * Wegg & Gerhard 2013：银河系核球主要是棒的 box/peanut，不是另加一个满增益椭球。
         * 0.72 仍让核比盘亮，只是不再和棒、盘叠成一块白斑。
         */
        const val PEANUT_CLASSICAL_BULGE_SCALE: Double = 0.72

        /**
         * 棒前缘尘带中心离棒长轴的距离，以棒半宽为单位。
         *
         * 0.42 让尘带贴在棒的侧面而不是剖开棒脊。再大就会漂到棒外，读成第三条旋臂。
         */
        const val BAR_DUST_LANE_OFFSET_FRACTION: Double = 0.42

        /**
         * 棒前缘尘带叠进尘埃片的增益。
         *
         * 与旋臂尘埃权重（0–1）同一量级，所以内盘的直尘带和臂上暗纹一样看得清，
         * 又不会因为内盘尘埃标长更短而黑成一条缝。
         */
        const val BAR_DUST_LANE_GAIN: Double = 1.05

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

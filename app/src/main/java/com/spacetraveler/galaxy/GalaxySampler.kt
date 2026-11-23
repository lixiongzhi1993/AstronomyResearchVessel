// 移植自：E:/pico/labs/pre_dev_sky_lab/src/main/kotlin/com/spacetraveler/predev/sky/galaxy/GalaxySampler.kt
// 原算法：自研（本仓库子项目 pre_dev_sky_lab），无第三方代码，见 docs/architecture/ADR-0020
// 移植日期：2026-11-15 · 改动：包名改为 com.spacetraveler.*；Vec3 → DoubleVec3（父项目已有的双精度类型）；无其它算法改动
package com.spacetraveler.galaxy

import com.spacetraveler.math.LinearColor
import com.spacetraveler.math.DeterministicRandom
import com.spacetraveler.math.DoubleVec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** 一个可绘制光点（星、HII 区、球状星团、背景星系……）。 */
fun interface GalaxySpriteSink {
    /**
     * @param xKpc 世界坐标（kpc）
     * @param yKpc 世界坐标（kpc，+Y 为盘面法线）
     * @param zKpc 世界坐标（kpc）
     * @param flux 光度（线性，任意单位；渲染器再乘全局增益）。
     *   **点光源**：总光度。
     *   **扩展天体**（[radiusKpc] / [radiusPixels] > 0）：约定为 `面亮度 × π·r²`，
     *   渲染器再除掉投影面积，于是峰值 = 面亮度，换分辨率不会变暗。
     * @param color 线性光颜色
     * @param radiusKpc 物理半径（kpc）；`0` = 用星点 PSF
     * @param radiusPixels 屏幕半径（像素）；`>0` 时优先于 [radiusKpc]（远处天体用）
     */
    fun emit(
        xKpc: Double,
        yKpc: Double,
        zKpc: Double,
        flux: Double,
        color: LinearColor,
        radiusKpc: Double,
        radiusPixels: Double,
    )
}

/** 一个尘埃团块：只影响透射率，不发光。 */
fun interface GalaxyDustSink {
    /**
     * @param xKpc 世界坐标（kpc）
     * @param yKpc 世界坐标（kpc）
     * @param zKpc 世界坐标（kpc）
     * @param opacity `[0,1)`：正对团块中心时挡掉多少光
     * @param radiusKpc 团块的物理半径（kpc）
     */
    fun emit(xKpc: Double, yKpc: Double, zKpc: Double, opacity: Double, radiusKpc: Double)
}

/**
 * 星系里的**离散天体**采样：星、HII 区、尘埃团块、球状星团、卫星星系、背景星。
 *
 * ## 为什么与连续模型分开
 *
 * [GalaxyModel] 给出"每一点的期望发光强度"，它是**平均值**；真实星系的可见细节
 * 恰恰来自平均值的涨落——一颗亮星、一团 HII、一条尘埃丝。这里按同一套密度做
 * 随机采样，再交给渲染器作为点光源 / 吸收体单独绘制。
 *
 * ## 确定性
 *
 * 随机量来自**两条互相独立的流**：[starRandom]（恒星 / HII / 星团 / 伴星系 / 背景）
 * 与 [dustRandom]（尘埃团块）。
 *
 * 拆成两条不是为了"更好看"，是为了**能做 A/B**：早先共用一条流时，
 * 关掉尘埃会让尘埃少消耗随机数，于是星场整体错位——两次渲染既差在尘埃、
 * 又差在星点位置，任何"尘埃到底压暗了多少"的测量都是无效的。
 *
 * 同 seed + 同参数 → 同一天体列表；开关尘埃不再改变恒星分布。
 *
 * @param model 连续密度模型（决定旋臂、棒、盘的位置）
 */
class GalaxySampler(private val model: GalaxyModel) {

    private val parameters: GalaxyParameters = model.parameters

    /** 恒星 / 电离氢区 / 星团 / 伴星系 / 背景星的随机流；顺序决定结果。 */
    private val starRandom = DeterministicRandom(parameters.seed xor 0x5DEECE66DL)

    /** 尘埃团块专用的随机流；与 [starRandom] 独立，开关尘埃不影响星场。 */
    private val dustRandom = DeterministicRandom(parameters.seed xor 0x2545F4914F6CDD1DL)

    // ------------------------------------------------------------------
    // 盘面恒星
    // ------------------------------------------------------------------

    /**
     * 采样盘面 / 旋臂里的恒星。
     *
     * 半径按指数盘的**面密度**分布（`p(R) ∝ R·e^{-R/Rd}`，即 Gamma(2)），
     * 方位角按旋臂权重做拒绝采样——所以星点会真的聚在旋臂上，而不是均匀撒一圈。
     *
     * @param count 目标颗数（拒绝采样会多试几次，实际输出严格等于 count）
     */
    fun emitDiskStars(count: Int, sink: GalaxySpriteSink) {
        var emitted = 0
        var attempts = 0
        val maxAttempts = count * 16
        while (emitted < count && attempts < maxAttempts) {
            attempts++
            val radius = -parameters.diskScaleLengthKpc * ln(max(starRandom.nextDouble() * starRandom.nextDouble(), 1e-9))
            if (radius >= parameters.diskRadiusKpc * 0.995) continue
            val azimuth = starRandom.nextBetween(0.0, 2.0 * PI)
            val arm = model.armProfile(radius, azimuth)
            // 环与臂刺里同样有年轻星：只按主臂接受采样会让"内环 / 臂刺"只剩弥散光，
            // 读起来像贴上去的亮弧，而不是恒星更密的地方。
            val structure = maxOf(
                arm,
                model.branchProfile(radius, azimuth) * 0.85,
                model.ringProfile(radius, azimuth) * 0.75,
            ).coerceAtMost(1.0)
            // 臂间仍留 10% 的星，否则臂外会是死黑；剩下的 90% 按臂权重分配，
            // 于是旋臂本身就是"星更密的地方"——亮带要靠星密度撑起来，不能只靠弥散光。
            if (starRandom.nextDouble() > 0.10 + 0.90 * structure) continue

            val warp = model.warpHeightKpc(radius, azimuth)
            val scaleHeight = if (structure > 0.45) 0.16 else 0.34
            val height = sampleExponential(scaleHeight)
            val flux = sampleStarFlux(0.022)
            val color = if (structure > 0.45 && starRandom.nextDouble() < 0.80) sampleYoungColor() else sampleOldColor()
            sink.emit(
                radius * cos(azimuth),
                warp + height,
                radius * sin(azimuth),
                flux,
                color,
                0.0,
                0.0,
            )
            emitted++
        }
    }

    // ------------------------------------------------------------------
    // 旋臂亮星（肉眼能数出来的"粒子"）
    // ------------------------------------------------------------------

    /**
     * 采样旋臂里的**高光度**亮星：蓝超巨星与少量红超巨星。
     *
     * ## 为什么单独要这一层
     *
     * 盘面恒星（[emitDiskStars]）动辄上百万颗，投影到画面后平均每像素好几颗，
     * 高斯核叠在一起会**退化成连续的亮雾**——这正是"只看到光辉、看不到星点"的成因。
     * 真正能在照片里被逐颗认出的，是极少数高光度星（`L` 比太阳高 4–6 个量级）。
     *
     * 所以这里用**少而亮**的采样：数量 ~2 万，单颗光度是盘面星的中位数的 30–200 倍，
     * 并且紧贴旋臂（`arm²` 拒绝采样）——臂上才会是颗粒，臂间仍是暗的。
     *
     * @param count 目标颗数
     */
    fun emitBrightArmStars(count: Int, sink: GalaxySpriteSink) {
        var emitted = 0
        var attempts = 0
        val maxAttempts = count * 30
        while (emitted < count && attempts < maxAttempts) {
            attempts++
            val radius = parameters.armStartRadiusKpc * 0.55 +
                (parameters.diskRadiusKpc * 0.94 - parameters.armStartRadiusKpc * 0.55) * starRandom.nextDouble().pow(0.85)
            if (radius >= parameters.diskRadiusKpc * 0.98) continue
            val azimuth = starRandom.nextBetween(0.0, 2.0 * PI)
            // 亮星跟年轻星相位走，落在尘埃带下游的臂肩上，而不是老星脊。
            val structure = maxOf(
                model.populationWeight(radius, azimuth, GalaxyModel.YOUNG_PHASE_FRACTION),
                model.ringProfile(radius, azimuth) * 0.80,
            ).coerceAtMost(1.0)
            // 平方：只留臂脊附近，亮星才会把旋臂"画"出来而不是糊满整个盘。
            if (starRandom.nextDouble() > structure * structure * 0.92) continue

            val warp = model.warpHeightKpc(radius, azimuth)
            val height = sampleExponential(0.13)
            // 幂律 + 上限：少数特别亮的星会明显撑出光晕，成为画面的"锚点"。
            val flux = min(14.0, 0.9 + 7.5 * starRandom.nextDouble().pow(2.2))
            val color = when {
                starRandom.nextDouble() < 0.14 -> GalaxyPalette.redSupergiant
                starRandom.nextDouble() < 0.55 -> GalaxyPalette.hotYoung
                else -> GalaxyPalette.youngArm
            }
            sink.emit(
                radius * cos(azimuth),
                warp + height,
                radius * sin(azimuth),
                flux,
                color,
                0.0,
                0.0,
            )
            emitted++
        }
    }

    // ------------------------------------------------------------------
    // 核球与棒
    // ------------------------------------------------------------------

    /**
     * 采样核球与棒里的老年恒星。
     *
     * 核球用截断高斯球（压扁 0.7），棒用"长轴均匀 + 横向高斯"。
     * 这些星大多叠成一团光，只有少量亮星会从光晕里"跳"出来。
     */
    fun emitBulgeAndBarStars(count: Int, sink: GalaxySpriteSink) {
        val bulgeShare = 0.55
        val bulgeCount = (count * bulgeShare).toInt()
        repeat(bulgeCount) {
            val radius = min(
                parameters.bulgeEffectiveRadiusKpc * 2.6 * sqrt(-2.0 * ln(max(starRandom.nextDouble(), 1e-9))),
                parameters.bulgeEffectiveRadiusKpc * 7.0,
            )
            val direction = sampleUnitVector()
            val flux = sampleStarFlux(0.018)
            val color = if (starRandom.nextDouble() < 0.82) GalaxyPalette.bulge else GalaxyPalette.coreWhite
            sink.emit(
                radius * direction.x,
                radius * direction.y * parameters.bulgeFlattening,
                radius * direction.z,
                flux,
                color,
                0.0,
                0.0,
            )
        }

        val barAngle = Math.toRadians(parameters.barAngleDegrees)
        val barCos = cos(barAngle)
        val barSin = sin(barAngle)
        repeat(count - bulgeCount) {
            val along = starRandom.nextBetween(-1.0, 1.0) * parameters.barHalfLengthKpc * 0.95
            val across = starRandom.nextGaussian() * parameters.barHalfWidthKpc * 0.55
            val height = starRandom.nextGaussian() * parameters.barHalfHeightKpc * 0.5
            val flux = sampleStarFlux(0.020)
            val color = if (starRandom.nextDouble() < 0.75) GalaxyPalette.bulge else GalaxyPalette.oldDisk
            sink.emit(
                along * barCos - across * barSin,
                height,
                along * barSin + across * barCos,
                flux,
                color,
                0.0,
                0.0,
            )
        }
    }

    // ------------------------------------------------------------------
    // HII 区（粉色电离氢云 + 周围的年轻星）
    // ------------------------------------------------------------------

    /**
     * 采样 HII 区：每个区是一团粉色发光云 + 附近几颗蓝白亮星。
     *
     * 位置在尘埃带下游、老星脊上游（[GalaxyModel.HII_PHASE_FRACTION]），
     * 因为电离区紧挨激波，不压在尘埃脊上，也不退回老星臂。
     */
    fun emitHiiRegions(count: Int, sink: GalaxySpriteSink) {
        var emitted = 0
        var attempts = 0
        while (emitted < count && attempts < count * 40) {
            attempts++
            val radius = parameters.armStartRadiusKpc +
                (parameters.diskRadiusKpc * 0.86 - parameters.armStartRadiusKpc) * starRandom.nextDouble().pow(0.75)
            val azimuth = starRandom.nextBetween(0.0, 2.0 * PI)
            val structure = maxOf(
                model.populationWeight(radius, azimuth, GalaxyModel.HII_PHASE_FRACTION),
                model.ringProfile(radius, azimuth) * 0.85,
            ).coerceAtMost(1.0)
            // 巨 HII 链：把 HII 区沿半径压成若干"结"，而不是均匀撒满整条臂。
            val bead = model.hiiChainWeight(radius, azimuth)
            if (starRandom.nextDouble() > structure * bead * 0.90 + 0.05) continue

            val warp = model.warpHeightKpc(radius, azimuth)
            val height = starRandom.nextGaussian() * parameters.diskScaleHeightKpc * 0.45
            val centerX = radius * cos(azimuth)
            val centerZ = radius * sin(azimuth)

            // 云团本身：半径 20–100 pc（大质量恒星形成区量级；30 Doradus 约 200 pc，
            // 这里刻意不给到那么大——1600 团 200 pc 的云会把整个盘面染成粉色）。
            val cloudRadius = 0.02 + 0.08 * starRandom.nextDouble().pow(2.0)
            val cloudSurfaceBrightness = 0.10 + 0.55 * starRandom.nextDouble().pow(2.0)
            val cloudFlux = cloudSurfaceBrightness * Math.PI * cloudRadius * cloudRadius
            sink.emit(centerX, warp + height, centerZ, cloudFlux, GalaxyPalette.hii, cloudRadius, 0.0)

            // 云团附近的年轻星：粉云里嵌着的 OB 星协。
            val companions = 5 + (starRandom.nextDouble() * 12.0).toInt()
            repeat(companions) {
                val offsetRadius = cloudRadius * 1.8 * sqrt(starRandom.nextDouble())
                val offsetAngle = starRandom.nextBetween(0.0, 2.0 * PI)
                val companionFlux = 0.14 + 1.4 * starRandom.nextDouble().pow(2.2)
                sink.emit(
                    centerX + offsetRadius * cos(offsetAngle),
                    warp + height + starRandom.nextGaussian() * 0.05,
                    centerZ + offsetRadius * sin(offsetAngle),
                    companionFlux,
                    if (starRandom.nextDouble() < 0.55) GalaxyPalette.hotYoung else GalaxyPalette.youngArm,
                    0.0,
                    0.0,
                )
            }
            emitted++
        }
    }

    // ------------------------------------------------------------------
    // 尘埃团块
    // ------------------------------------------------------------------

    /**
     * 采样尘埃团块（只吸收，不发光）。
     *
     * 每条"云"拆成 3 个子块沿旋臂切向排开，使暗带呈现**丝状**而不是一串圆点。
     *
     * ## 三条上限，都是为了让尘埃"看得见但不吃光"
     *
     * 1. 单块不透明度 ≤ 0.12：一块云最多压暗 12%，要很多块叠起来才明显；
     * 2. 渲染器把透射率钳在 0.30（`MINIMUM_TRANSMISSION`），所以叠加再多也仍保留
     *    三成星光——真实星系的暗纹本来就不是纯黑；
     * 3. 臂间接受率降到 6%：尘埃集中在旋臂凹侧的暗纹里，而不是铺满整个盘面。
     *    早先 20% 的臂间接受率 + 0.42 的单块不透明度，等于给盘面盖了一层黑纱，
     *    亮带被压暗 65%，旋臂读成了黑线。
     */
    fun emitDustClouds(count: Int, sink: GalaxyDustSink) {
        repeat(count) {
            val radius = 1.2 + (parameters.diskRadiusKpc * 0.94 - 1.2) * dustRandom.nextDouble().pow(0.7)
            val azimuth = dustRandom.nextBetween(0.0, 2.0 * PI)
            val dustArm = model.dustArmProfile(radius, azimuth)
            if (dustRandom.nextDouble() > 0.06 + 0.94 * dustArm) return@repeat

            val warp = model.warpHeightKpc(radius, azimuth)
            val height = dustRandom.nextGaussian() * parameters.dustScaleHeightKpc * 0.55
            val centerX = radius * cos(azimuth)
            val centerZ = radius * sin(azimuth)
            val tangentX = -sin(azimuth)
            val tangentZ = cos(azimuth)

            val baseOpacity = 0.02 + 0.10 * dustRandom.nextDouble().pow(1.7)
            val opacity = baseOpacity * (0.35 + 0.65 * dustArm)
            val cloudRadius = 0.030 + 0.070 * dustRandom.nextDouble()
            val subCount = 3
            for (sub in 0 until subCount) {
                val alongOffset = (sub - 1) * cloudRadius * 1.4 * dustRandom.nextBetween(0.6, 1.2)
                sink.emit(
                    centerX + tangentX * alongOffset,
                    warp + height + dustRandom.nextGaussian() * 0.02,
                    centerZ + tangentZ * alongOffset,
                    opacity * (1.0 - 0.18 * abs(sub - 1)),
                    cloudRadius * dustRandom.nextBetween(0.75, 1.15),
                )
            }
        }
    }

    // ------------------------------------------------------------------
    // 球状星团
    // ------------------------------------------------------------------

    /** 采样恒星晕里的球状星团：球状分布、半径 10–25 pc、偏黄白。 */
    fun emitGlobularClusters(count: Int, sink: GalaxySpriteSink) {
        repeat(count) {
            val radius = 3.0 + 24.0 * starRandom.nextDouble().pow(1.6)
            val direction = sampleUnitVector()
            val clusterRadiusKpc = 0.008 + 0.018 * starRandom.nextDouble()
            // 面亮度约定同 HII 云：flux = 面亮度 × πr²。球状星团是致密亮源，面亮度取 1.2–4.7。
            val surfaceBrightness = 1.2 + 3.5 * starRandom.nextDouble().pow(1.5)
            sink.emit(
                radius * direction.x,
                radius * direction.y * 0.85,
                radius * direction.z,
                surfaceBrightness * Math.PI * clusterRadiusKpc * clusterRadiusKpc,
                GalaxyPalette.globular,
                clusterRadiusKpc,
                0.0,
            )
        }
    }

    // ------------------------------------------------------------------
    // 卫星星系（大麦哲伦云 / 小麦哲伦云一类）
    // ------------------------------------------------------------------

    /**
     * 采样 2 个不规则卫星星系。
     *
     * 它们让画面有"银河系 + 伴星系"的可辨识结构，也给尺度和深度一个参照：
     * 主星系占满画面时，伴星系应当只有它的十分之一大。
     *
     * @param starCountPerSatellite 每个伴星系的恒星数
     */
    fun emitSatelliteGalaxies(starCountPerSatellite: Int, sink: GalaxySpriteSink) {
        val satellites = listOf(
            Satellite(
                center = DoubleVec3(-18.0, -9.5, 14.0),
                radiusKpc = 2.2,
                youngFraction = 0.35,
            ),
            Satellite(
                center = DoubleVec3(6.0, -14.0, 26.0),
                radiusKpc = 1.35,
                youngFraction = 0.22,
            ),
        )
        satellites.forEach { satellite ->
            repeat(starCountPerSatellite) {
                // 不规则星系：Plummer 球 + 一点长短轴差，避免像一堆圆点。
                val radius = satellite.radiusKpc * starRandom.nextDouble().pow(0.55)
                val direction = sampleUnitVector()
                val x = satellite.center.x + radius * direction.x * 1.25
                val y = satellite.center.y + radius * direction.y * 0.62
                val z = satellite.center.z + radius * direction.z * 0.95
                val isYoung = starRandom.nextDouble() < satellite.youngFraction
                val flux = sampleStarFlux(if (isYoung) 0.050 else 0.030)
                sink.emit(
                    x, y, z, flux,
                    if (isYoung) sampleYoungColor() else sampleOldColor(),
                    0.0,
                    0.0,
                )
            }
            // 伴星系里的 HII 区：几团粉红，位置随机但集中在中心附近。
            repeat(14) {
                val radius = satellite.radiusKpc * 0.8 * sqrt(starRandom.nextDouble())
                val direction = sampleUnitVector()
                val cloudRadius = 0.05 + 0.10 * starRandom.nextDouble()
                val surfaceBrightness = 0.15 + 0.80 * starRandom.nextDouble().pow(1.5)
                sink.emit(
                    satellite.center.x + radius * direction.x,
                    satellite.center.y + radius * direction.y * 0.7,
                    satellite.center.z + radius * direction.z,
                    surfaceBrightness * Math.PI * cloudRadius * cloudRadius,
                    GalaxyPalette.hii,
                    cloudRadius,
                    0.0,
                )
            }
        }
    }

    // ------------------------------------------------------------------
    // 背景
    // ------------------------------------------------------------------

    /** 采样远景恒星（放在 1e7 kpc 处，只当点光源；不参与星系内的尘埃吸收）。 */
    fun emitBackgroundStars(count: Int, sink: GalaxySpriteSink) {
        repeat(count) {
            val direction = sampleUnitVector()
            val distanceKpc = 1.0e7
            val flux = 0.04 + 0.9 * starRandom.nextDouble().pow(3.0)
            val color = if (starRandom.nextDouble() < 0.35) GalaxyPalette.youngArm else GalaxyPalette.oldDisk
            sink.emit(
                direction.x * distanceKpc,
                direction.y * distanceKpc,
                direction.z * distanceKpc,
                flux,
                color,
                0.0,
                0.0,
            )
        }
    }

    /**
     * 采样远景星系：几个 2–7 px 的淡椭圆。
     *
     * 尺寸用屏幕像素给出（物理半径在这个距离上没有意义），亮度压得很低，
     * 只作为"深空里还有别的东西"的暗示，不能抢主体。
     */
    fun emitDistantGalaxies(count: Int, sink: GalaxySpriteSink) {
        repeat(count) {
            val direction = sampleUnitVector()
            val distanceKpc = 8.0e6
            val radiusPixels = 1.6 + 5.0 * starRandom.nextDouble().pow(1.5)
            // 与 HII 云同样的约定：flux = 面亮度 × πσ²，这样峰值就是面亮度，
            // 远景星系才不会因为"半径大"变成看不见的暗斑。
            val surfaceBrightness = 0.02 + 0.10 * starRandom.nextDouble().pow(2.0)
            val color = if (starRandom.nextDouble() < 0.5) GalaxyPalette.oldDisk else GalaxyPalette.globular
            sink.emit(
                direction.x * distanceKpc,
                direction.y * distanceKpc,
                direction.z * distanceKpc,
                surfaceBrightness * Math.PI * radiusPixels * radiusPixels,
                color,
                0.0,
                radiusPixels,
            )
        }
    }

    // ------------------------------------------------------------------
    // 内部工具
    // ------------------------------------------------------------------

    /** 指数分布的绝对值：`|z|` 的分布为 `e^{-|z|/scale}`。 */
    private fun sampleExponential(scaleKpc: Double): Double {
        val magnitude = -scaleKpc * ln(max(starRandom.nextDouble(), 1e-9))
        return if (starRandom.nextDouble() < 0.5) magnitude else -magnitude
    }

    /**
     * 恒星光度：幂律 `L = base · u^-0.75`。
     *
     * 指数 0.75 对应"多数暗星、少数亮星"的观感；上限 40 防止单颗星吃掉整片亮度。
     */
    private fun sampleStarFlux(base: Double): Double {
        val u = max(starRandom.nextDouble(), 1e-4)
        return min(40.0, base * u.pow(-0.75))
    }

    /** 年轻星族颜色：多数蓝白，少量更热的 O 型星。 */
    private fun sampleYoungColor(): LinearColor {
        val roll = starRandom.nextDouble()
        return when {
            roll < 0.62 -> GalaxyPalette.youngArm
            roll < 0.86 -> GalaxyPalette.hotYoung
            else -> GalaxyPalette.oldDisk
        }
    }

    /** 老年星族颜色：暖白为主，少量偏橙。 */
    private fun sampleOldColor(): LinearColor {
        val roll = starRandom.nextDouble()
        return when {
            roll < 0.55 -> GalaxyPalette.oldDisk
            roll < 0.85 -> GalaxyPalette.bulge
            else -> GalaxyPalette.coreWhite
        }
    }

    /** 球面上均匀分布的单位向量。 */
    private fun sampleUnitVector(): DoubleVec3 {
        val cosTheta = starRandom.nextBetween(-1.0, 1.0)
        val phi = starRandom.nextBetween(0.0, 2.0 * PI)
        val sinTheta = sqrt(max(0.0, 1.0 - cosTheta * cosTheta))
        return DoubleVec3(sinTheta * cos(phi), cosTheta, sinTheta * sin(phi))
    }

    /** 伴星系的位置与形态（内部常量，不暴露给配方）。 */
    private data class Satellite(
        val center: DoubleVec3,
        val radiusKpc: Double,
        val youngFraction: Double,
    )
}

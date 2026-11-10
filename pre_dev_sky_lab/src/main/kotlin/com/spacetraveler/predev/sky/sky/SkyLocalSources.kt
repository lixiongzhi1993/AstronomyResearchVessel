package com.spacetraveler.predev.sky.sky

import com.spacetraveler.predev.sky.color.LinearColor
import com.spacetraveler.predev.sky.galaxy.GalaxyModel
import com.spacetraveler.predev.sky.galaxy.GalaxyPalette
import com.spacetraveler.predev.sky.math.DeterministicRandom
import com.spacetraveler.predev.sky.math.Vec3
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 太阳附近的**离散局部天体**：尘埃团、HII 区、球状星团。
 *
 * ## 为什么它们必须单独一层
 *
 * 视线积分只给出"沿视线的平均发光"，是光滑的。真实天空的颗粒感来自两类东西：
 *
 * 1. **星点**（[SkyStarLayer]）——已经解决；
 * 2. **局部的不均匀介质**——几百 pc 内的一块尘埃云、一个电离氢区、一颗球状星团。
 *    它们的角径从 0.2° 到十几度，比"整条带"小、比"单颗星"大，正好是肉眼一眼能认出的尺度。
 *
 * 少了这一层，银河带会像一条均匀的亮带（上一版的观感）；有了它，带里才有
 * 大暗隙（煤袋 / 天鹅座裂隙）与一串串粉红的 HII 区（猎户座 / 船底座那一类）。
 *
 * ## 归一化
 *
 * - 尘埃团：乘性（挡掉多少比例），不是加法；
 * - HII 区：**面亮度**给定，角径由"物理半径 / 距离"算出（近的大、远的小）；
 * - 球状星团：点光源（几十 pc 在几 kpc 外就是亚像素），按能量给。
 *
 * @param model 三维密度模型（尘埃与 HII 都从它抽位置，所以尘埃团必然在臂上的尘埃带里）
 * @param observerKpc 观察者在模型坐标里的位置
 */
class SkyLocalSources(
    private val parameters: SkyParameters,
    private val model: GalaxyModel,
    private val observerKpc: Vec3,
) {

    /**
     * 模型坐标 → 天球坐标的旋转。
     *
     * **必须**用它把"相对观察者的偏移方向"转成天球方向，否则整层局部天体
     * 会沿模型坐标的银道面摆放，而弥散带是按 `poleTilt/poleRoll` 摆的——
     * 两者会错开几十度（视觉上是"尘埃云飘在带外面"）。
     */
    private val frame: GalacticFrame = GalacticFrame(parameters.poleTiltDegrees, parameters.poleRollDegrees)

    /**
     * 画局部尘埃团：在太阳附近按尘埃密度抽位置，乘性压暗画布。
     *
     * @param transmissionMap 同步压暗的透射率图，供星点层使用（否则星点会穿过尘埃发亮）
     * @return 画出的尘埃团个数
     */
    fun drawDustClumps(
        image: SkyImage,
        projection: SkyProjection,
        transmissionMap: FloatArray,
    ): Int {
        val count = parameters.localDustCloudCount
        if (count <= 0) return 0
        val horizon = parameters.localDustHorizonKpc
        if (horizon <= 0.0) return 0
        val random = DeterministicRandom(parameters.seed xor 0x3C6EF372FE94F82BL)
        // 尘埃密度的上界：近太阳的盘面在臂脊处约 0.3–0.5（模型单位）。
        val maximumDensity = 0.55
        var drawn = 0
        var attempts = 0
        val attemptLimit = count * 24
        while (drawn < count && attempts < attemptLimit) {
            attempts++
            val x = observerKpc.x + random.nextBetween(-horizon, horizon)
            val y = observerKpc.y + random.nextBetween(-horizon, horizon) * 0.10
            val z = random.nextBetween(-horizon, horizon)
            val density = model.dustDensity(x, y, z)
            if (density <= 0.0) continue
            if (random.nextDouble() > density / maximumDensity) continue

            val relativeX = x - observerKpc.x
            val relativeY = y - observerKpc.y
            val relativeZ = z - observerKpc.z
            val distance = sqrt(relativeX * relativeX + relativeY * relativeY + relativeZ * relativeZ)
            if (distance < 0.05) continue
            val direction = frame.toSkyDirection(Vec3(relativeX, relativeY, relativeZ) * (1.0 / distance))
            val cloudRadiusKpc = 0.010 + 0.060 * random.nextDouble().pow(1.6)
            val angularRadius = atan(cloudRadiusKpc / distance).coerceAtMost(0.22)
            if (angularRadius < 1e-4) continue

            val pixel = projection.pixelFor(direction)
            if (pixel.first.isNaN()) continue
            val scale = projection.pixelsPerRadian(direction)
            val sigma = angularRadius * 0.75
            val sigmaX = sigma * scale.first
            val sigmaY = sigma * scale.second
            val opacity = 0.04 + 0.16 * random.nextDouble().pow(1.4)
            image.splatAttenuate(
                pixel.first,
                pixel.second,
                sigmaX,
                sigmaY,
                opacity,
                transmissionMap,
                parameters.minimumTransmission,
            )
            drawn++
        }
        return drawn
    }

    /**
     * 画 HII 电离区：按盘密度（含旋臂权重）抽位置，所以它们成串排在旋臂上。
     *
     * @return 画出的电离区个数
     */
    fun drawHiiRegions(image: SkyImage, projection: SkyProjection): Int {
        val count = parameters.hiiCount
        if (count <= 0) return 0
        val horizon = parameters.hiiHorizonKpc
        if (horizon <= 0.0) return 0
        val random = DeterministicRandom(parameters.seed xor 0x1F83D9ABFB41BD6BL)
        val maximumDensity = 0.45
        var drawn = 0
        var attempts = 0
        val attemptLimit = count * 24
        while (drawn < count && attempts < attemptLimit) {
            attempts++
            val x = observerKpc.x + random.nextBetween(-horizon, horizon)
            val y = observerKpc.y + random.nextBetween(-horizon, horizon) * 0.08
            val z = random.nextBetween(-horizon, horizon)
            val density = model.diskDensity(x, y, z)
            if (density <= 0.0) continue
            // 臂上的电离区更密：密度里已经含旋臂权重，这里再乘一次让对比更明显。
            if (random.nextDouble() > (density / maximumDensity).pow(1.4)) continue

            val relativeX = x - observerKpc.x
            val relativeY = y - observerKpc.y
            val relativeZ = z - observerKpc.z
            val distance = sqrt(relativeX * relativeX + relativeY * relativeY + relativeZ * relativeZ)
            if (distance < 0.10) continue
            val direction = frame.toSkyDirection(Vec3(relativeX, relativeY, relativeZ) * (1.0 / distance))
            val physicalRadiusKpc = 0.004 + 0.030 * random.nextDouble().pow(1.8)
            val angularRadius = atan(physicalRadiusKpc / distance).coerceAtMost(0.16)
            if (angularRadius < 5e-5) continue

            val pixel = projection.pixelFor(direction)
            if (pixel.first.isNaN()) continue
            val scale = projection.pixelsPerRadian(direction)
            val sigmaX = angularRadius * 0.8 * scale.first
            val sigmaY = angularRadius * 0.8 * scale.second
            // 面亮度：电离区比周围的盘面亮，但面积小；0.02–0.16 是"能认出粉红"的量级。
            val surfaceBrightness = (0.018 + 0.14 * random.nextDouble().pow(1.6)) * parameters.hiiGain
            val color = if (random.nextDouble() < 0.22) {
                // 少量反射星云：冷蓝，别让整片电离区都是粉红。
                GalaxyPalette.youngArm.mix(LinearColor.fromSrgb255(150, 190, 255), 0.5)
            } else {
                GalaxyPalette.hii
            }
            image.splatExtended(
                pixel.first,
                pixel.second,
                sigmaX,
                sigmaY,
                LinearColor(
                    color.r * surfaceBrightness,
                    color.g * surfaceBrightness,
                    color.b * surfaceBrightness,
                ),
            )
            drawn++
        }
        return drawn
    }

    /**
     * 画球状星团：绕银心的球形分布（r = 3–25 kpc），偏黄白的小亮点。
     *
     * 球状星团在天上**不集中在带里**——它们属于星系晕，这一点也是"这是银河系"的线索。
     *
     * @return 画出的星团个数
     */
    fun drawGlobularClusters(image: SkyImage, projection: SkyProjection): Int {
        val count = parameters.globularCount
        if (count <= 0) return 0
        val random = DeterministicRandom(parameters.seed xor 0x94D049BB133111EBuL.toLong())
        var drawn = 0
        repeat(count) {
            val radiusKpc = 3.0 + 22.0 * random.nextDouble().pow(1.6)
            val local = sampleUnitVector(random)
            val relativeX = radiusKpc * local.x - observerKpc.x
            val relativeY = radiusKpc * local.y - observerKpc.y
            val relativeZ = radiusKpc * local.z
            val distance = sqrt(relativeX * relativeX + relativeY * relativeY + relativeZ * relativeZ)
            if (distance < 1.0) return@repeat
            val direction = frame.toSkyDirection(Vec3(relativeX, relativeY, relativeZ) * (1.0 / distance))
            val pixel = projection.pixelFor(direction)
            if (pixel.first.isNaN() || pixel.second < 0.0 || pixel.second > image.height) return@repeat
            val scale = projection.pixelsPerRadian(direction)
            val psfSigmaPixels = SkyImage.STAR_PSF_SIGMA_PIXELS
            val sigmaX = psfSigmaPixels * scale.first / projection.basePixelsPerRadian
            val sigmaY = psfSigmaPixels * scale.second / projection.basePixelsPerRadian
            // 球状星团是"一颗很亮的糊星"：能量 0.6–4，偏黄白。
            val energy = (0.6 + 3.4 * random.nextDouble().pow(2.0)) * parameters.starFluxGain * 0.5
            image.splatAdditive(
                pixel.first,
                pixel.second,
                sigmaX,
                sigmaY,
                LinearColor(
                    GalaxyPalette.globular.r * energy,
                    GalaxyPalette.globular.g * energy,
                    GalaxyPalette.globular.b * energy,
                ),
            )
            drawn++
        }
        return drawn
    }

    /** 球面上均匀分布的单位向量。 */
    private fun sampleUnitVector(random: DeterministicRandom): Vec3 {
        val cosTheta = random.nextBetween(-1.0, 1.0)
        val phi = random.nextBetween(0.0, 2.0 * PI)
        val sinTheta = sqrt(max(0.0, 1.0 - cosTheta * cosTheta))
        return Vec3(sinTheta * cos(phi), cosTheta, sinTheta * sin(phi))
    }

    /** 供诊断：局部尘埃团的采样范围（kpc）。 */
    fun horizonKpc(): Double = min(parameters.localDustHorizonKpc, parameters.hiiHorizonKpc)
}

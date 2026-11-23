// 移植自：E:/pico/labs/pre_dev_sky_lab/src/main/kotlin/com/spacetraveler/predev/sky/galaxy/GalaxySceneRenderer.kt
// 原算法：自研（本仓库子项目 pre_dev_sky_lab），无第三方代码，见 docs/architecture/ADR-0020
// 移植日期：2026-11-15 · 改动：
//   1. 包名改为 com.spacetraveler.*；Vec3 → DoubleVec3；
//   2. 去掉 `IntStream.parallel()`（Android 上的并行流不保证线程池语义，且贴片只有几十像素，
//      顺序循环更快也更可测），改为逐行顺序；
//   3. 去掉 `SKY_PROBE` 环境变量调试打印（模拟器上不可见，改用 [GalaxyRenderResult] 的统计字段）；
//   4. 输出从 `ImageBuffer`（带 AWT/ImageIO）改为裸 HDR 数组 + 统计，转 8 位由 [GalaxyBake] 负责
package com.spacetraveler.galaxy

import com.spacetraveler.math.LinearColor
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 星系外部视角的**离屏渲染器**（纯 CPU、确定性、无平台依赖）。
 *
 * ## 三层，顺序不能换
 *
 * 1. **弥散光**（未分辨星光的积分）：沿视线做光线步进。解析尘埃按步衰减它**后面**的光
 *    （[OrderedExtinction]），近处的盘面不再被背面的尘埃整柱乘暗。
 * 2. **尘埃团块**（丝状细节）：仍是屏幕上的乘法。它没有逐星深度，只压这一像素里
 *    已经按解析尘埃衰减过的光；解析尘埃不进这一层。
 * 3. **离散天体**：恒星、HII 区、球状星团、卫星星系。它们给画面**颗粒感**。
 *
 * ## 为什么不用屏幕空间模糊做星云
 *
 * 屏幕空间模糊会让所有结构（包括星点与尘埃）一起糊掉。这里所有细节都在三维空间里，
 * 按物理位置投影，近处自然比远处大。
 *
 * @param model 连续密度模型
 * @param camera 相机
 * @param options 分辨率、粒子数、曝光等美术参数
 */
class GalaxySceneRenderer(
    private val model: GalaxyModel,
    private val camera: GalaxyCamera,
    private val options: GalaxySceneOptions,
) {

    /** 输出宽（像素）。 */
    private val width: Int = options.widthPixels

    /** 输出高（像素）。 */
    private val height: Int = options.heightPixels

    /** 像素总数。 */
    private val pixelCount: Int = width * height

    /** 线性光 HDR 缓冲：`[(y·width + x)·3 + channel]`。 */
    private val hdr = DoubleArray(pixelCount * 3)

    /**
     * 尘埃团块的屏幕透射率（1 = 完全透明）。
     *
     * 解析尘埃已经在步进里按步吃掉了它后面的光，不再写进这张图。
     * 团块没有深度，只作为这一像素上的额外乘子。
     */
    private val transmission = FloatArray(pixelCount) { 1.0f }

    /**
     * 渲染一帧。
     *
     * 纯 CPU、确定性：同 seed + 同参数 + 同分辨率得到**完全相同**的像素。
     *
     * @return 线性 HDR（已含泛光与曝光 / 暗角），由调用方做色调映射
     */
    fun render(): GalaxyRenderResult {
        val totalStart = System.nanoTime()

        val diffuseStart = System.nanoTime()
        marchDiffuseLight()
        val diffuseSeconds = (System.nanoTime() - diffuseStart) / 1e9

        val particleStart = System.nanoTime()
        val sampler = GalaxySampler(model)
        val dustCount = if (options.dustCloudsEnabled) options.dustCloudCount else 0
        scatterDustClouds(sampler, dustCount)
        applyTransmissionToDiffuse()
        val painter = SpritePainter()
        if (options.particlesEnabled) {
            sampler.emitDiskStars(options.diskStarCount, painter)
            sampler.emitBrightArmStars(options.brightArmStarCount, painter)
            sampler.emitBulgeAndBarStars(options.bulgeStarCount, painter)
            sampler.emitHiiRegions(options.hiiRegionCount, painter)
            sampler.emitGlobularClusters(options.globularClusterCount, painter)
        }
        sampler.emitSatelliteGalaxies(options.satelliteStarCount, painter)
        sampler.emitBackgroundStars(options.backgroundStarCount, painter)
        sampler.emitDistantGalaxies(options.distantGalaxyCount, painter)
        val particleSeconds = (System.nanoTime() - particleStart) / 1e9

        GalaxyBloom.apply(hdr, width, height, options.bloomStrength, options.bloomThreshold)
        applyExposureAndVignette()

        return GalaxyRenderResult(
            hdr = hdr,
            width = width,
            height = height,
            starCount = painter.starCount,
            spriteCount = painter.spriteCount,
            brightStarCount = painter.brightStarCount,
            dustCloudCount = dustCount,
            hiiCount = options.hiiRegionCount,
            meanSigmaPixels = if (painter.starCount == 0) 0.0 else painter.sigmaSum / painter.starCount,
            diffuseSeconds = diffuseSeconds,
            particleSeconds = particleSeconds,
            totalSeconds = (System.nanoTime() - totalStart) / 1e9,
        )
    }

    // ------------------------------------------------------------------
    // 第一层：弥散光
    // ------------------------------------------------------------------

    /**
     * 沿视线积分发光强度与尘埃光学深度。
     *
     * ## 为什么只在盘面薄层里步进
     *
     * 星系的光几乎全部来自 |y| < 3 kpc 的盘（相机在盘外，每条视线最多穿过这一层一次）。
     * 把步进限制在这层里，同样的步数可以全花在有光的地方，而不是浪费在 60 kpc 的真空里。
     *
     * ## 为什么用 sinh 变换采样
     *
     * 盘面标高只有 0.3 kpc，均匀采样要么步长太大（薄盘被跳过、出现条带），
     * 要么步数爆炸。`t = center + H·sinh(k·u)/sinh(k)` 把采样点向盘面中面集中，
     * 同时保持对整层的覆盖；雅可比 `dt/du` 一并乘进权重，积分仍然正确。
     */
    private fun marchDiffuseLight() {
        val originX = camera.positionKpc.x
        val originY = camera.positionKpc.y
        val originZ = camera.positionKpc.z
        val slabHalfHeightKpc = 3.0
        val steps = options.marchSteps
        val warpStrength = 2.2
        val sinhWarp = (exp(warpStrength) - exp(-warpStrength)) * 0.5
        val inverseSinhWarp = 1.0 / sinhWarp
        val jacobianScale = warpStrength * inverseSinhWarp
        val stepInU = 2.0 / steps

        val tauPerKpc = model.parameters.dustTauPerKpc
        for (y in 0 until height) {
            val localAccumulator = DoubleArray(3)
            val stepEmission = DoubleArray(3)
            for (x in 0 until width) {
                val jitterU = hashUnit(x, y)
                val direction = camera.rayDirection(x + hashUnit(x + 7_919, y), y + jitterU)
                if (abs(direction.y) < 1e-9) continue

                // 与盘面上下两个边界的交点（相机在盘外，通常一进一出）。
                val tUpper = (slabHalfHeightKpc - originY) / direction.y
                val tLower = (-slabHalfHeightKpc - originY) / direction.y
                val tEnter = max(min(tUpper, tLower), 0.0)
                val tExit = max(tUpper, tLower)
                if (tExit <= tEnter) continue

                // 视线离银心太远时整段都不会有光，省掉这次步进（画面角落大量命中）。
                val closestApproachT = -(originX * direction.x + originY * direction.y + originZ * direction.z)
                if (closestApproachT > 0.0) {
                    val closestX = originX + direction.x * closestApproachT
                    val closestY = originY + direction.y * closestApproachT
                    val closestZ = originZ + direction.z * closestApproachT
                    val closestDistanceSquared = closestX * closestX + closestY * closestY + closestZ * closestZ
                    if (closestDistanceSquared > 24.0 * 24.0) continue
                }

                val centerT = 0.5 * (tEnter + tExit)
                val halfChord = 0.5 * (tExit - tEnter)
                localAccumulator[0] = 0.0
                localAccumulator[1] = 0.0
                localAccumulator[2] = 0.0
                // 从近到远：u = −1 是进入薄层的近端。当前透射率只包含已经穿过的（更近的）尘埃。
                var grayTransmittance = 1.0
                var redTransmittance = 1.0
                var greenTransmittance = 1.0
                var blueTransmittance = 1.0

                for (step in 0 until steps) {
                    val u = -1.0 + (step + jitterU) * stepInU
                    val exponential = exp(warpStrength * u)
                    val sinhU = 0.5 * (exponential - 1.0 / exponential)
                    val coshU = 0.5 * (exponential + 1.0 / exponential)
                    val distance = centerT + halfChord * sinhU * inverseSinhWarp
                    val deltaDistance = halfChord * jacobianScale * coshU * stepInU

                    val sampleX = originX + direction.x * distance
                    val sampleY = originY + direction.y * distance
                    val sampleZ = originZ + direction.z * distance
                    stepEmission[0] = 0.0
                    stepEmission[1] = 0.0
                    stepEmission[2] = 0.0
                    model.accumulateEmissivity(sampleX, sampleY, sampleZ, stepEmission, deltaDistance)

                    var proposedDepth = 0.0
                    if (tauPerKpc > 0.0) {
                        val radius = model.radiusKpc(sampleX, sampleZ)
                        if (radius < model.parameters.diskRadiusKpc * 1.02) {
                            val azimuth = model.azimuthRadians(sampleX, sampleZ)
                            val dust = model.dustDensityAt(sampleX, sampleY, sampleZ, radius, azimuth)
                            if (dust > 0.0) proposedDepth = dust * deltaDistance * tauPerKpc
                        }
                    }
                    val opticalDepth = OrderedExtinction.acceptedOpticalDepth(grayTransmittance, proposedDepth)
                    localAccumulator[0] += stepEmission[0] * OrderedExtinction.midpointWeight(
                        redTransmittance, opticalDepth, OrderedExtinction.RED_TAU_SCALE,
                    )
                    localAccumulator[1] += stepEmission[1] * OrderedExtinction.midpointWeight(
                        greenTransmittance, opticalDepth, OrderedExtinction.GREEN_TAU_SCALE,
                    )
                    localAccumulator[2] += stepEmission[2] * OrderedExtinction.midpointWeight(
                        blueTransmittance, opticalDepth, OrderedExtinction.BLUE_TAU_SCALE,
                    )
                    redTransmittance = OrderedExtinction.decay(
                        redTransmittance, opticalDepth, OrderedExtinction.RED_TAU_SCALE,
                    )
                    greenTransmittance = OrderedExtinction.decay(
                        greenTransmittance, opticalDepth, OrderedExtinction.GREEN_TAU_SCALE,
                    )
                    blueTransmittance = OrderedExtinction.decay(
                        blueTransmittance, opticalDepth, OrderedExtinction.BLUE_TAU_SCALE,
                    )
                    grayTransmittance = OrderedExtinction.decay(grayTransmittance, opticalDepth, 1.0)
                }

                val pixelIndex = (y * width + x) * 3
                hdr[pixelIndex] = localAccumulator[0]
                hdr[pixelIndex + 1] = localAccumulator[1]
                hdr[pixelIndex + 2] = localAccumulator[2]
            }
        }
    }

    // ------------------------------------------------------------------
    // 第二层：尘埃团块
    // ------------------------------------------------------------------

    /** 把尘埃团块乘进透射率缓冲；团块之间是乘法，顺序无关，所以不需要按深度排序。 */
    private fun scatterDustClouds(sampler: GalaxySampler, count: Int) {
        if (count <= 0) return
        sampler.emitDustClouds(count) { xKpc, yKpc, zKpc, opacity, radiusKpc ->
            val screen = camera.project(xKpc, yKpc, zKpc)
            if (screen != null && screen.xPixels > -64.0 && screen.xPixels < width + 64.0 &&
                screen.yPixels > -64.0 && screen.yPixels < height + 64.0
            ) {
                val sigmaPixels = radiusKpc * camera.pixelsPerKpc(screen.depthKpc)
                if (sigmaPixels > 0.05) {
                    splatDust(screen.xPixels, screen.yPixels, sigmaPixels, opacity)
                }
            }
        }
    }

    /**
     * 尘埃团块再压一层已经按解析尘埃衰减过的弥散光，并沿用原来的红化斜率。
     *
     * 团块没有深度：这一步分不清云在星前面还是后面。解析尘埃的前后关系在步进里已经处理。
     */
    private fun applyTransmissionToDiffuse() {
        for (pixelIndex in 0 until pixelCount) {
            val currentTransmission = transmission[pixelIndex].toDouble()
            if (currentTransmission >= 0.999) continue
            val reddening = 1.0 - currentTransmission
            val redScale = currentTransmission * (1.0 - 0.02 * reddening)
            val greenScale = currentTransmission * (1.0 - 0.10 * reddening)
            val blueScale = currentTransmission * (1.0 - 0.22 * reddening)
            val index = pixelIndex * 3
            hdr[index] *= redScale
            hdr[index + 1] *= greenScale
            hdr[index + 2] *= blueScale
        }
    }

    // ------------------------------------------------------------------
    // 第三层：离散天体
    // ------------------------------------------------------------------

    /**
     * 把 [GalaxySpriteSink] 的光点画到 HDR 缓冲。
     *
     * 星点用"局部 PSF"：σ 固定（同一台"望远镜"里所有星点一样粗），
     * 峰值与光度成正比。有物理半径的天体（HII 区、球状星团）用投影后的像素半径，
     * 因此近处的大、远处的小。
     */
    private inner class SpritePainter : GalaxySpriteSink {
        /** 画出的星点数（不含 HII / 星团 / 远景星系）。 */
        var starCount = 0

        /** 所有光点总数。 */
        var spriteCount = 0

        /** 峰值亮度 > 0.45 的星点数，用来判断"有没有真的星点，而不是一片糊光"。 */
        var brightStarCount = 0

        /** 星点 PSF 的 σ 累加（只对点光源），用于统计平均 σ。 */
        var sigmaSum = 0.0

        /** 相机到这颗星的解析尘埃透射率（红、绿、蓝）。画家是单线程的，数组复用。 */
        private val starDustScale = DoubleArray(3)

        override fun emit(
            xKpc: Double,
            yKpc: Double,
            zKpc: Double,
            flux: Double,
            color: LinearColor,
            radiusKpc: Double,
            radiusPixels: Double,
        ) {
            val screen = camera.project(xKpc, yKpc, zKpc) ?: return
            if (screen.xPixels < -128.0 || screen.xPixels > width + 128.0 ||
                screen.yPixels < -128.0 || screen.yPixels > height + 128.0
            ) {
                return
            }
            if (flux <= 0.0) return

            // `starFluxGain` 是**星点**的增益：扩展天体（HII 云 / 星团 / 远景星系）的面亮度
            // 由采样时给定的物理量决定，不该被"把星星调亮"顺手一起调亮。
            val isExtended = radiusKpc > 0.0 || radiusPixels > 0.0
            val brightness = if (isExtended) flux else flux * options.starFluxGain
            val sigma: Double
            if (radiusPixels > 0.0) {
                sigma = radiusPixels.coerceIn(0.5, 80.0)
            } else if (radiusKpc > 0.0) {
                sigma = (radiusKpc * camera.pixelsPerKpc(screen.depthKpc)).coerceIn(0.5, 80.0)
            } else {
                // 光学 PSF：同一台"望远镜"里所有星点大小相同，**不随光度变粗**。
                // 按 sqrt(flux) 放大会把亮星摊成 2–3 px 的糊团——能量守恒但峰值掉光，
                // 正是"只有光辉、没有星点"的直接原因。亮度差交给峰值（>1 的部分由泛光成晕）。
                sigma = STAR_PSF_SIGMA_PIXELS
                starCount++
                sigmaSum += sigma
                if (brightness > 0.45) brightStarCount++
            }
            // 两种归一化，不能混用：
            // - 点光源（恒星）：总能量 = brightness，所以 peak = brightness/(2πσ²)；
            // - 扩展天体（HII 云 / 星团 / 远景星系）：采样时把 flux 写成"面亮度 × πr²"，
            //   这里除回去，峰值就等于面亮度。除数必须用**同一个 r**。
            val peak = when {
                radiusKpc > 0.0 -> brightness / (PI * radiusKpc * radiusKpc)
                radiusPixels > 0.0 -> brightness / (PI * radiusPixels * radiusPixels)
                else -> brightness / (TWO_PI * sigma * sigma)
            }
            spriteCount++

            val cloudTransmission = transmissionAt(screen.xPixels, screen.yPixels)
            val cloudReddening = 1.0 - cloudTransmission
            dustThroughputTo(xKpc, yKpc, zKpc, starDustScale)
            val redScale = cloudTransmission * (1.0 - 0.02 * cloudReddening) * starDustScale[0]
            val greenScale = cloudTransmission * (1.0 - 0.10 * cloudReddening) * starDustScale[1]
            val blueScale = cloudTransmission * (1.0 - 0.22 * cloudReddening) * starDustScale[2]
            splatAdditive(
                screen.xPixels,
                screen.yPixels,
                sigma,
                color.r * redScale * peak,
                color.g * greenScale * peak,
                color.b * blueScale * peak,
            )
        }
    }

    /**
     * 相机到这颗星之间的解析尘埃透射率，写入 `out` 的红、绿、蓝。
     *
     * 步长大约 0.22 kpc：棒前缘尘带的 σ 约 0.16 kpc，再粗就会从缝里漏过去。
     * 步数封顶 36，避免晕里的远星把每颗星的采样拉到几百步。
     *
     * @param out 长度至少 3；调用方复用，避免每颗星分配数组
     */
    private fun dustThroughputTo(xKpc: Double, yKpc: Double, zKpc: Double, out: DoubleArray) {
        val originX = camera.positionKpc.x
        val originY = camera.positionKpc.y
        val originZ = camera.positionKpc.z
        val dx = xKpc - originX
        val dy = yKpc - originY
        val dz = zKpc - originZ
        val distance = sqrt(dx * dx + dy * dy + dz * dz)
        val tauPerKpc = model.parameters.dustTauPerKpc
        if (distance < 1e-4 || tauPerKpc <= 0.0) {
            out[0] = 1.0
            out[1] = 1.0
            out[2] = 1.0
            return
        }
        val inverseDistance = 1.0 / distance
        val directionX = dx * inverseDistance
        val directionY = dy * inverseDistance
        val directionZ = dz * inverseDistance
        val steps = (distance / STAR_DUST_STEP_KPC).toInt().coerceIn(6, 36)
        val stepLength = distance / steps
        var grayTransmittance = 1.0
        var redTransmittance = 1.0
        var greenTransmittance = 1.0
        var blueTransmittance = 1.0
        val diskLimit = model.parameters.diskRadiusKpc * 1.02
        for (step in 0 until steps) {
            val travel = (step + 0.5) * stepLength
            val sampleX = originX + directionX * travel
            val sampleY = originY + directionY * travel
            val sampleZ = originZ + directionZ * travel
            val radius = model.radiusKpc(sampleX, sampleZ)
            if (radius >= diskLimit) continue
            val azimuth = model.azimuthRadians(sampleX, sampleZ)
            val dust = model.dustDensityAt(sampleX, sampleY, sampleZ, radius, azimuth)
            if (dust <= 0.0) continue
            val opticalDepth = OrderedExtinction.acceptedOpticalDepth(
                grayTransmittance,
                dust * stepLength * tauPerKpc,
            )
            redTransmittance = OrderedExtinction.decay(
                redTransmittance, opticalDepth, OrderedExtinction.RED_TAU_SCALE,
            )
            greenTransmittance = OrderedExtinction.decay(
                greenTransmittance, opticalDepth, OrderedExtinction.GREEN_TAU_SCALE,
            )
            blueTransmittance = OrderedExtinction.decay(
                blueTransmittance, opticalDepth, OrderedExtinction.BLUE_TAU_SCALE,
            )
            grayTransmittance = OrderedExtinction.decay(grayTransmittance, opticalDepth, 1.0)
        }
        out[0] = redTransmittance
        out[1] = greenTransmittance
        out[2] = blueTransmittance
    }

    /** 取某像素的尘埃团块透射率；越界按 1（完全透明）处理。 */
    private fun transmissionAt(xPixels: Double, yPixels: Double): Double {
        val x = xPixels.toInt()
        val y = yPixels.toInt()
        if (x !in 0 until width || y !in 0 until height) return 1.0
        return transmission[y * width + x].toDouble()
    }

    /** 加法高斯 splat；`sigmaPixels` 至少 0.46，保证单颗星也占得到中心像素。 */
    private fun splatAdditive(
        xPixels: Double,
        yPixels: Double,
        sigmaPixels: Double,
        red: Double,
        green: Double,
        blue: Double,
    ) {
        if (red <= 0.0 && green <= 0.0 && blue <= 0.0) return
        val sigma = max(0.46, sigmaPixels)
        val radius = ceil(3.0 * sigma).toInt()
        val minX = max(0, floor(xPixels).toInt() - radius)
        val maxX = min(width - 1, floor(xPixels).toInt() + radius)
        val minY = max(0, floor(yPixels).toInt() - radius)
        val maxY = min(height - 1, floor(yPixels).toInt() + radius)
        val inverseTwoSigmaSquared = 1.0 / (2.0 * sigma * sigma)
        for (y in minY..maxY) {
            val deltaY = y + 0.5 - yPixels
            val rowOffset = y * width
            for (x in minX..maxX) {
                val deltaX = x + 0.5 - xPixels
                val weight = exp(-(deltaX * deltaX + deltaY * deltaY) * inverseTwoSigmaSquared)
                if (weight < 1e-4) continue
                val index = (rowOffset + x) * 3
                hdr[index] += red * weight
                hdr[index + 1] += green * weight
                hdr[index + 2] += blue * weight
            }
        }
    }

    /** 乘法高斯 splat：把透射率压暗，形成尘埃丝。 */
    private fun splatDust(xPixels: Double, yPixels: Double, sigmaPixels: Double, opacity: Double) {
        val sigma = max(0.6, sigmaPixels)
        val radius = ceil(2.6 * sigma).toInt()
        val minX = max(0, floor(xPixels).toInt() - radius)
        val maxX = min(width - 1, floor(xPixels).toInt() + radius)
        val minY = max(0, floor(yPixels).toInt() - radius)
        val maxY = min(height - 1, floor(yPixels).toInt() + radius)
        val inverseTwoSigmaSquared = 1.0 / (2.0 * sigma * sigma)
        for (y in minY..maxY) {
            val deltaY = y + 0.5 - yPixels
            val rowOffset = y * width
            for (x in minX..maxX) {
                val deltaX = x + 0.5 - xPixels
                val weight = exp(-(deltaX * deltaX + deltaY * deltaY) * inverseTwoSigmaSquared)
                if (weight < 1e-3) continue
                val index = rowOffset + x
                val factor = 1.0 - opacity * weight
                transmission[index] = (transmission[index] * factor).toFloat()
                    .coerceAtLeast(MINIMUM_TRANSMISSION)
            }
        }
    }

    // ------------------------------------------------------------------
    // 输出整形
    // ------------------------------------------------------------------

    /** 曝光 + 轻微暗角；暗角只压边缘，不改变中心的对比。 */
    private fun applyExposureAndVignette() {
        val exposure = options.exposure * model.parameters.exposure
        val vignette = options.vignetteStrength
        val halfWidth = width * 0.5
        val halfHeight = height * 0.5
        val inverseDiagonalSquared = 1.0 / (halfWidth * halfWidth + halfHeight * halfHeight)
        for (y in 0 until height) {
            val deltaY = (y + 0.5) - halfHeight
            for (x in 0 until width) {
                val deltaX = (x + 0.5) - halfWidth
                val radiusSquared = (deltaX * deltaX + deltaY * deltaY) * inverseDiagonalSquared
                val falloff = if (vignette > 0.0) 1.0 - vignette * radiusSquared else 1.0
                val index = (y * width + x) * 3
                hdr[index] *= exposure * falloff
                hdr[index + 1] *= exposure * falloff
                hdr[index + 2] *= exposure * falloff
            }
        }
    }

    /** 稳定的二维哈希 → `[0,1)`；用于步进抖动，避免薄盘出现规则条带。 */
    private fun hashUnit(x: Int, y: Int): Double {
        var hash = x * 374761393 + y * 668265263
        hash = (hash xor (hash shr 13)) * 1274126177
        hash = hash xor (hash shr 16)
        return (hash and 0x7FFFFFFF) / 2147483648.0
    }

    private companion object {
        /** 2π：高斯归一化系数。 */
        const val TWO_PI = 6.283185307179586

        /**
         * 星点 PSF 的 σ（像素）。
         *
         * 0.62 ≈ 一个半像素宽：既保证单颗星至少"点亮"一个像素（σ < 0.5 时会出现
         * 亮度随亚像素位置闪烁的走样），又不会把相邻两颗星糊成一片。
         * 这个值是**像素单位**，所以分辨率翻倍时星点相对变细——符合"看得更清"的直觉。
         */
        const val STAR_PSF_SIGMA_PIXELS = 0.62

        /**
         * 星点前方解析尘埃的采样步长（kpc）。
         *
         * 0.22 小于棒前缘尘带的高斯宽度（σ ≈ 0.16 kpc 时半宽约 0.4 kpc），
         * 大多数穿过尘带的视线至少能采到一次。
         */
        const val STAR_DUST_STEP_KPC = 0.22

        /**
         * 透射率下限：尘埃最多挡掉 70% 的星光。
         *
         * 真实星系里没有"纯黑"的暗纹——再厚的尘埃云也只是衰减。早先的下限 0.02
         * 让几十块尘埃云叠成绝对黑，视觉上是一条条黑线，把旋臂的"亮带"读成了"黑带"。
         * 这条下限是纯观感判据，不是物理量。
         */
        const val MINIMUM_TRANSMISSION = 0.30f
    }
}

/**
 * 星系场景的可调参数。
 *
 * 默认值是**美术优先**下的 2560×1440 静帧配方（渲染一次几十秒），
 * 不是运行时预算。贴片 / 图集（[GalaxyBake]）会显式传小得多的值。
 */
data class GalaxySceneOptions(
    val widthPixels: Int = 2560,
    val heightPixels: Int = 1440,
    /**
     * 盘面 / 旋臂恒星数。
     *
     * 只放"能被分辨出来"的星：未分辨的盘面星光已经由弥散光层积分过了，
     * 这一层如果再撒一百万颗，会把臂间填成一层均匀的雾——那是"糊"的主因之一。
     */
    val diskStarCount: Int = 320_000,
    /** 核球 + 棒的恒星数。 */
    val bulgeStarCount: Int = 90_000,
    /**
     * 旋臂高光度亮星数（蓝 / 红超巨星）。
     *
     * 这一层是"肉眼能数出来"的星点来源：数量少、单颗光度高。
     */
    val brightArmStarCount: Int = 26_000,
    /** HII 区个数（每个还会带 5–16 颗伴星）。 */
    val hiiRegionCount: Int = 1_600,
    /** 尘埃团块个数（每个拆成 3 个子块）。 */
    val dustCloudCount: Int = 85_000,
    /** 球状星团个数。 */
    val globularClusterCount: Int = 160,
    /** 每个卫星星系的恒星数。 */
    val satelliteStarCount: Int = 32_000,
    /** 背景恒星数。 */
    val backgroundStarCount: Int = 900,
    /** 远景星系个数。 */
    val distantGalaxyCount: Int = 12,
    /** 弥散光步进次数。 */
    val marchSteps: Int = 128,
    /** 星点总增益（乘在每颗星的光度上）。 */
    val starFluxGain: Double = 2.5,
    /** 泛光强度；0 = 关闭。 */
    val bloomStrength: Double = 0.30,
    /** 泛光阈值（线性亮度）。 */
    val bloomThreshold: Double = 0.55,
    /** 暗角强度；0 = 关闭。 */
    val vignetteStrength: Double = 0.10,
    /** 额外曝光。0.55 让盘面落在色调曲线的中段（保留臂间对比），核球仍然过曝成白。 */
    val exposure: Double = 0.55,
    /** 是否绘制恒星 / HII / 球状星团；关掉可单独看弥散光与尘埃。 */
    val particlesEnabled: Boolean = true,
    /** 是否绘制尘埃团块；关掉可单独看解析暗带。 */
    val dustCloudsEnabled: Boolean = true,
) {
    init {
        // 下限 32：天球里的远景星系是"贴片"，用 32–512 px 的小画布渲染，
        // 不需要主视觉那种 2560 宽的画幅。
        require(widthPixels >= 32 && heightPixels >= 32) { "分辨率太小：${widthPixels}x$heightPixels" }
        require(diskStarCount >= 0 && bulgeStarCount >= 0) { "恒星数不能为负" }
        require(brightArmStarCount >= 0) { "亮星数不能为负" }
        require(marchSteps in 24..512) { "marchSteps 必须在 24–512" }
        require(starFluxGain >= 0.0) { "starFluxGain 不能为负" }
    }
}

/**
 * 一帧的渲染结果：线性 HDR + 统计。
 *
 * `hdr` 已经过泛光与曝光 / 暗角，但**没有**做色调映射 ——
 * 色调映射是 [GalaxyBake] 的事（它还要在放大 / 缩小时按线性光重采样）。
 */
class GalaxyRenderResult(
    /** 线性 HDR 三通道交错缓冲，`[(y·width + x)·3 + channel]`。 */
    val hdr: DoubleArray,
    /** 宽（像素）。 */
    val width: Int,
    /** 高（像素）。 */
    val height: Int,
    /** 画出的星点总数（不含 HII / 星团 / 远景星系）。 */
    val starCount: Int,
    /** 所有光点总数。 */
    val spriteCount: Int,
    /** 峰值亮度 > 0.45 的星点数。 */
    val brightStarCount: Int,
    /** 尘埃团块数。 */
    val dustCloudCount: Int,
    /** HII 区个数。 */
    val hiiCount: Int,
    /** 星点 PSF 的平均 σ（像素）；过大会显得糊。 */
    val meanSigmaPixels: Double,
    /** 弥散光步进耗时（秒）。 */
    val diffuseSeconds: Double,
    /** 离散天体耗时（秒）。 */
    val particleSeconds: Double,
    /** 总耗时（秒）。 */
    val totalSeconds: Double,
) {
    /** 一行摘要，写进日志（`GALAXY-BAKE:`）。 */
    fun summary(): String =
        "星点=$starCount 光点=$spriteCount 亮星=$brightStarCount 尘埃=$dustCloudCount " +
            "HII=$hiiCount σ=%.2f 步进=%.0fms 粒子=%.0fms 合计=%.0fms".format(
                meanSigmaPixels,
                diffuseSeconds * 1000.0,
                particleSeconds * 1000.0,
                totalSeconds * 1000.0,
            )
}

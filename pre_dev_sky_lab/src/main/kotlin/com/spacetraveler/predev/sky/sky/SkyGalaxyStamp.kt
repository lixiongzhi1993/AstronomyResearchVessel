package com.spacetraveler.predev.sky.sky

import com.spacetraveler.predev.sky.color.LinearColor
import com.spacetraveler.predev.sky.galaxy.GalaxyCameraSettings
import com.spacetraveler.predev.sky.galaxy.GalaxyModel
import com.spacetraveler.predev.sky.galaxy.GalaxyParameters
import com.spacetraveler.predev.sky.galaxy.GalaxySceneOptions
import com.spacetraveler.predev.sky.galaxy.GalaxySceneRenderer
import com.spacetraveler.predev.sky.math.Vec3
import com.spacetraveler.predev.sky.render.ImageBuffer
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tan

/**
 * 天球上的一个星系（贴片）。
 *
 * @param id 标识（已知星系用星表名，随机星系用 `faint-000`）
 * @param direction 中心方向（单位向量，天球坐标）
 * @param majorAxisDegrees 长轴角径（度）
 * @param axisRatio 短轴 / 长轴（0.2 = 很扁的侧视盘，1 = 正对盘面）
 * @param positionAngleDegrees 位置角（度）：长轴相对**屏幕横轴**的夹角
 * @param brightness 面亮度权重（相对值，不是真实星等）
 * @param parameters 这个星系自己的三维配方（盘 / 棒 / 核球 / 旋臂条数）
 * @param armSummary 旋臂布局摘要，写进指标与日志
 */
data class SkyGalaxy(
    val id: String,
    val direction: Vec3,
    val majorAxisDegrees: Double,
    val axisRatio: Double,
    val positionAngleDegrees: Double,
    val brightness: Double,
    val parameters: GalaxyParameters,
    val armSummary: String,
) {
    /**
     * 整体色调：早型（椭圆 / 透镜，无旋臂）偏黄红，晚型（有旋臂）偏蓝白。
     *
     * 用途只有一个：当这个星系在天球上只有一两个像素时，"画一个点"比
     * "离屏渲染一张 32×32 的星系"便宜一千倍，而颜色必须仍然对得上——
     * 团心的黄红与外围的蓝白是"这是星系团"的判据之一。
     */
    val tint: LinearColor
        get() = if (parameters.armCount == 0) EARLY_TYPE_TINT else LATE_TYPE_TINT

    private companion object {
        /** 早型星系的合成色：老星族，偏黄红。 */
        val EARLY_TYPE_TINT = LinearColor(1.00, 0.86, 0.70)

        /** 晚型星系的合成色：年轻星族，偏蓝白。 */
        val LATE_TYPE_TINT = LinearColor(0.86, 0.92, 1.00)
    }
}

/**
 * 把一颗星系渲染成小贴片，再按天球投影合成上去。
 *
 * ## 为什么不用"椭圆贴片"
 *
 * 上一版的天球成员是解析椭圆（`exp(-r)` 轮廓 + 余弦旋臂），看起来像贴纸：
 * 没有尘埃、没有核球、没有棒，所有成员长得一样。现在每个成员都是一个真正的
 * [GalaxyParameters] → [GalaxySceneRenderer]：同一个三层结构（弥散光 / 尘埃 / 星点），
 * 只是画布很小。
 *
 * ## 贴片为什么要超采样
 *
 * M31 在 2048 宽的母图上只有 18 px。如果按 18 px 直接渲染，旋臂与尘埃都会被
 * 硬采样成噪点；这里按 2 倍像素足迹渲染（36 px），合成时做 2×2 平均，
 * 等效于 4 倍超采样。星系越小越需要这一步——它的结构本来就在一两个像素里。
 */
object SkyGalaxyStamp {

    /** 贴片相对盘半径的余量：盘外还有一点晕与翘曲，别把边缘切掉。 */
    private const val PATCH_MARGIN = 1.15

    /**
     * 低于这个角径（像素）就只画一个光点，不做离屏渲染。
     *
     * ## 为什么必须分开处理
     *
     * 一颗离屏渲染的最小贴片是 32×32，要跑一遍 96 步的视线积分 + 几千个星点精灵；
     * 而 2 px 的星系在画面上**不可能看到任何结构**。团模式有 220 个成员、
     * 每个 1–3 px，全做离屏渲染会让一次烘焙从几秒变成一分钟以上（实测 53 s / 128 面）。
     *
     * 3.0 是"能看出是椭圆还是细长条"的下限：低于它，颜色比形状更重要。
     */
    private const val MIN_PATCH_DIAMETER_PIXELS = 3.0

    /**
     * 贴片边长达到这个值才画星点精灵层。
     *
     * 32 px 的贴片上，一颗星摊到 0.1 px，精灵层看不到却要付固定的构造成本；
     * 48 px 以上才开始有"颗粒感"可言。
     */
    private const val DETAILED_PATCH_SIZE = 48

    /**
     * 一个星系最终走了哪条绘制路径。
     *
     * 用途是让调用方能统计"这次渲染偷偷做了多少次离屏渲染"——
     * 立方体贴图烘焙时贴片过多是最容易忽略的性能坑。
     */
    enum class DrawMode {
        /** 离屏渲染一颗三维星系，再重投影合成。 */
        PATCH,

        /** 角径太小：只画一个带颜色的高斯光点。 */
        POINT,

        /** 角径过小 / 视场非法：完全跳过。 */
        SKIPPED,
    }

    /**
     * 画一颗星系到天球画布上（加法）。
     *
     * @param gain 亮度增益（含 `SkyParameters.galaxyBrightnessGain`）
     * @return 实际走了哪条路径
     */
    fun draw(
        image: SkyImage,
        projection: SkyProjection,
        galaxy: SkyGalaxy,
        gain: Double,
    ): DrawMode {
        if (galaxy.majorAxisDegrees <= 0.0 || gain <= 0.0) return DrawMode.SKIPPED
        // 不在本投影内（立方体面的背面 / 面外）：什么都不画。
        // 这一条同时挡住了"背后的星系被算成几十万像素贴片"的性能坑。
        val center = projection.pixelFor(galaxy.direction)
        if (center.first.isNaN() || center.second.isNaN()) return DrawMode.SKIPPED
        val majorRadians = Math.toRadians(galaxy.majorAxisDegrees)
        val pixelsPerRadian = projection.pixelsPerRadian(galaxy.direction)
        val widestScale = max(pixelsPerRadian.first, pixelsPerRadian.second)

        // 贴片在天球上占的直径（像素）：长轴角径 × 1.15 的余量。
        val onSkyDiameterPixels = majorRadians * PATCH_MARGIN * widestScale
        if (onSkyDiameterPixels < 0.6) return DrawMode.SKIPPED
        if (onSkyDiameterPixels < MIN_PATCH_DIAMETER_PIXELS) {
            drawAsPoint(image, projection, galaxy, onSkyDiameterPixels, widestScale, gain)
            return DrawMode.POINT
        }

        // 2 倍超采样 + 合成时 2×2 平均。
        val patchSize = ceil(onSkyDiameterPixels * 2.0).toInt().coerceIn(32, 768)

        val diskRadiusKpc = galaxy.parameters.diskRadiusKpc
        val halfAngle = majorRadians * 0.5
        if (halfAngle <= 1e-4) return DrawMode.SKIPPED
        // 相机距离：让盘半径正好张成长轴的一半。
        val distanceKpc = diskRadiusKpc / tan(halfAngle)
        if (distanceKpc < diskRadiusKpc * 1.2) return DrawMode.SKIPPED
        // 贴片视场 = 1.15 × 盘半径对应的角（与距离无关，只看角径）。
        val fovDegrees = Math.toDegrees(2.0 * atan(PATCH_MARGIN * tan(halfAngle)))
        if (fovDegrees !in 1.0..150.0) return DrawMode.SKIPPED

        val inclination = Math.toDegrees(
            kotlin.math.acos(galaxy.axisRatio.coerceIn(0.02, 1.0)),
        )
        val camera = GalaxyCameraSettings(
            distanceKpc = distanceKpc,
            inclinationDegrees = inclination.coerceIn(-89.0, 89.0),
            azimuthDegrees = 60.0,
            verticalFovDegrees = fovDegrees,
            rollDegrees = galaxy.positionAngleDegrees,
        ).buildCamera(patchSize, patchSize)

        val patchStart = System.nanoTime()
        val patch = renderPatch(galaxy.parameters, camera, patchSize)
        if (patch == null) return DrawMode.SKIPPED
        if (System.getenv("SKY_PROBE") != null) {
            println(
                "  patch ${galaxy.id} 角径=%.3f° 天球直径=%.1fpx 边长=%dpx 步进=%d 耗时=%d ms".format(
                    galaxy.majorAxisDegrees,
                    onSkyDiameterPixels,
                    patchSize,
                    patchSize / 2,
                    (System.nanoTime() - patchStart) / 1_000_000,
                ),
            )
        }

        composite(image, projection, galaxy.direction, camera, patch, patchSize, gain)
        return DrawMode.PATCH
    }

    /**
     * 亚像素 / 几像素的星系：按**扩展天体**画一个各向异性高斯。
     *
     * σ 取 `直径 / 2.6`（高斯半宽≈半轴），所以一个 2 px 的星系正好摊在 2 px 上，
     * 不会因为"至少 0.34 px"的下限被撑成一颗假星。长轴方向按 `axisRatio` 压扁，
     * 位置角继续用 `positionAngleDegrees`，于是"侧视的盘"在 3 px 上也能看出来。
     */
    private fun drawAsPoint(
        image: SkyImage,
        projection: SkyProjection,
        galaxy: SkyGalaxy,
        onSkyDiameterPixels: Double,
        widestScale: Double,
        gain: Double,
    ) {
        val center = projection.pixelFor(galaxy.direction)
        if (center.first.isNaN() || center.second.isNaN()) return
        val sigmaMajor = onSkyDiameterPixels / 2.6
        val sigmaMinor = sigmaMajor * galaxy.axisRatio.coerceIn(0.15, 1.0)
        // 等距圆柱两极的横轴拉伸补偿：用"该方向 1 弧度 × 该星系直径"的比例。
        val scale = projection.pixelsPerRadian(galaxy.direction)
        val stretchX = (scale.first / widestScale).coerceIn(0.25, 4.0)
        val stretchY = (scale.second / widestScale).coerceIn(0.25, 4.0)

        // 位置角：长轴相对投影横轴。旋转后投影到 x/y 的 σ（椭圆按角度分解）。
        val angle = Math.toRadians(galaxy.positionAngleDegrees)
        val cosAngle = kotlin.math.cos(angle)
        val sinAngle = kotlin.math.sin(angle)
        val sigmaX = kotlin.math.sqrt(
            (sigmaMajor * cosAngle).let { it * it } + (sigmaMinor * sinAngle).let { it * it },
        ) * stretchX
        val sigmaY = kotlin.math.sqrt(
            (sigmaMajor * sinAngle).let { it * it } + (sigmaMinor * cosAngle).let { it * it },
        ) * stretchY

        val peak = galaxy.brightness * gain
        image.splatExtended(
            center.first,
            center.second,
            sigmaX,
            sigmaY,
            LinearColor(
                galaxy.tint.r * peak,
                galaxy.tint.g * peak,
                galaxy.tint.b * peak,
            ),
        )
    }

    /**
     * 用星系外部视角渲染器画一张小画布；关掉泛光与暗角，只留线性光。
     *
     * ## 为什么贴片小的时候把星点精灵全关掉
     *
     * 一颗离屏贴片最小只有 32×32。此时：
     *
     * - 每颗"星"摊到 0.1 px，叠一百颗也只是一层薄雾，结构全来自弥散光与尘埃；
     * - 但精灵层有固定的构造成本（排序 / 卷积核），实测占掉**每个贴片 0.2 s**——
     *   团模式 220 个成员就是 30 s 以上，而画面上只是几百个点。
     *
     * 所以只有贴片大到"能看见颗粒"（[DETAILED_PATCH_SIZE]）时才开精灵层。
     */
    private fun renderPatch(
        parameters: GalaxyParameters,
        camera: com.spacetraveler.predev.sky.galaxy.GalaxyCamera,
        patchSize: Int,
    ): ImageBuffer? {
        val pixels = patchSize * patchSize
        // 星点精灵的密度：小贴片按 0（见上面的说明），大贴片按每像素几颗。
        val spriteDensity = if (patchSize >= DETAILED_PATCH_SIZE) 1.0 else 0.0
        val marchSteps = (patchSize / 2).coerceIn(24, 96)
        val options = GalaxySceneOptions(
            widthPixels = patchSize,
            heightPixels = patchSize,
            // 贴片只有几十像素，星点按"每像素几颗"给即可；再多也叠不出结构。
            diskStarCount = (pixels * 0.05 * spriteDensity).toInt(),
            bulgeStarCount = (pixels * 0.02 * spriteDensity).toInt(),
            brightArmStarCount = (pixels * 0.010 * spriteDensity).toInt(),
            hiiRegionCount = (pixels * 0.0008 * spriteDensity).toInt(),
            dustCloudCount = (pixels * 0.06 * spriteDensity).toInt(),
            globularClusterCount = 0,
            satelliteStarCount = 0,
            backgroundStarCount = 0,
            distantGalaxyCount = 0,
            // 步进次数随贴片大小走：32 px 的贴片用 24 步已经看不出分层（云本身是光滑的）。
            marchSteps = marchSteps,
            starFluxGain = 2.5,
            bloomStrength = 0.0,
            vignetteStrength = 0.0,
            // 与主视觉同一个曝光：贴片的面亮度要能直接和天球里的其他层比较。
            exposure = 0.55,
        )
        return GalaxySceneRenderer(GalaxyModel(parameters), camera, options).render().buffer
    }

    /** 把贴片按天球方向重投影合成到画布。 */
    private fun composite(
        image: SkyImage,
        projection: SkyProjection,
        center: Vec3,
        camera: com.spacetraveler.predev.sky.galaxy.GalaxyCamera,
        patch: ImageBuffer,
        patchSize: Int,
        gain: Double,
    ) {
        val centerPixel = projection.pixelFor(center)
        if (centerPixel.first.isNaN() || centerPixel.second.isNaN()) return

        val pixelsPerRadian = projection.pixelsPerRadian(center)
        // 贴片半径（像素）：用较大的尺度，保证两极处横向也被覆盖。
        val halfAngle = atan(camera.tanHalfVerticalFov)
        val radiusPixels = max(pixelsPerRadian.first, pixelsPerRadian.second) * halfAngle * 1.05
        if (radiusPixels < 0.5) return
        if (radiusPixels > 4000.0) return

        val centerX = centerPixel.first
        val centerY = centerPixel.second
        val originX = floor(centerX).toInt()
        val originY = floor(centerY).toInt()
        val radius = ceil(radiusPixels).toInt()
        val patchCenter = patchSize * 0.5
        val tangentScale = 1.0 / (camera.tanHalfVerticalFov * camera.aspectRatio)

        for (offsetY in -radius..radius) {
            val y = originY + offsetY
            if (y !in 0 until image.height) continue
            for (offsetX in -radius..radius) {
                val x = originX + offsetX
                val direction = projection.directionFor(x + 0.5, y + 0.5)
                val depth = direction.dot(camera.forward)
                if (depth <= 1e-6) continue
                val tangentX = direction.dot(camera.right) / depth * tangentScale
                val tangentY = direction.dot(camera.up) / depth / camera.tanHalfVerticalFov
                if (tangentX !in -1.0..1.0 || tangentY !in -1.0..1.0) continue
                val patchX = patchCenter + tangentX * patchCenter
                val patchY = patchCenter - tangentY * patchCenter
                if (patchX < 0.0 || patchY < 0.0 || patchX >= patchSize || patchY >= patchSize) continue

                // 2×2 平均：等效于再降一次采样，避免小星系的旋臂被硬采样成噪点。
                var red = 0.0
                var green = 0.0
                var blue = 0.0
                for (subY in 0..1) {
                    for (subX in 0..1) {
                        val color = sampleBilinear(
                            patch,
                            patchX + (subX - 0.5) * 0.5,
                            patchY + (subY - 0.5) * 0.5,
                        )
                        red += color.r
                        green += color.g
                        blue += color.b
                    }
                }
                image.add(x, y, red * 0.25 * gain, green * 0.25 * gain, blue * 0.25 * gain)
            }
        }
    }

    /** 双线性采样；越界返回黑色（贴片外就是黑的）。 */
    private fun sampleBilinear(buffer: ImageBuffer, xPixels: Double, yPixels: Double): LinearColor {
        if (xPixels < 0.0 || yPixels < 0.0 || xPixels >= buffer.width || yPixels >= buffer.height) {
            return LinearColor.BLACK
        }
        val x0 = floor(xPixels).toInt().coerceIn(0, buffer.width - 1)
        val y0 = floor(yPixels).toInt().coerceIn(0, buffer.height - 1)
        val x1 = min(x0 + 1, buffer.width - 1)
        val y1 = min(y0 + 1, buffer.height - 1)
        val fx = xPixels - x0
        val fy = yPixels - y0
        val c00 = buffer.get(x0, y0)
        val c10 = buffer.get(x1, y0)
        val c01 = buffer.get(x0, y1)
        val c11 = buffer.get(x1, y1)
        fun channel(a: Double, b: Double, c: Double, d: Double): Double {
            val top = a + (b - a) * fx
            val bottom = c + (d - c) * fx
            return top + (bottom - top) * fy
        }
        return LinearColor(
            channel(c00.r, c10.r, c01.r, c11.r),
            channel(c00.g, c10.g, c01.g, c11.g),
            channel(c00.b, c10.b, c01.b, c11.b),
        )
    }
}

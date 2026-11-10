package com.spacetraveler.predev.sky.flight

import com.spacetraveler.predev.sky.color.LinearColor
import com.spacetraveler.predev.sky.galaxy.GalaxyCameraSettings
import com.spacetraveler.predev.sky.galaxy.GalaxyModel
import com.spacetraveler.predev.sky.galaxy.GalaxyParameters
import com.spacetraveler.predev.sky.galaxy.GalaxySceneOptions
import com.spacetraveler.predev.sky.galaxy.GalaxySceneRenderer
import com.spacetraveler.predev.sky.math.Vec3
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.tan

/**
 * 一颗星系的**预渲染贴片**（impostor）。
 *
 * ## 为什么要预渲染，而不是每帧真算
 *
 * 世界坐标里的星系要在飞行画面里"由小变大"。真算一颗 400 px 的星系每帧要
 * 走一遍 96 步视线积分 + 几万颗星点精灵，纯 CPU 一帧几百毫秒，交互窗口直接卡死。
 * 星系的外观在飞越过程中变化很慢（飞 5 秒才转过几十度），所以**烘一次、每帧重投影**。
 *
 * ## 贴片怎么摆正
 *
 * 烘焙时盘面长轴在贴片里有一个固定角度（[majorAxisDegrees]）；运行时把贴片旋转到
 * "当前视线下盘面长轴"的屏幕角度，再沿短轴按 `张开度` 压扁。于是：
 *
 * - 转头 / 滚转时星系跟着世界转（不是贴在屏幕上的一张图）；
 * - 从盘面上方飞过时贴片自动变"圆"，从盘面边缘飞过时自动变"扁"。
 *
 * ## 已知简化（写进 findings）
 *
 * 短轴压扁是**几何近似**：真实倾斜盘的近端比远端大 1.3 倍（透视），
 * 贴片是一次平行投影。飞越速度下看不出来，静止近景评审能看出来。
 *
 * @param size 贴片边长（像素，正方形）
 * @param pixels 线性光 RGB，`(y*size+x)*3`
 * @param majorAxisDegrees 盘面长轴在贴片里相对屏幕横轴的角度（度）
 * @param openness 烘焙视角的张开度 = `sin(仰角)`：1 = 正对盘面（圆），0 = 完全侧视（一条线）
 * @param meanLuminance 贴片平均亮度（线性）；只有一两个像素时折算成光点能量用
 */
class GalaxyImpostor(
    val size: Int,
    private val pixels: FloatArray,
    val majorAxisDegrees: Double,
    val openness: Double,
    val meanLuminance: Double,
) {

    init {
        require(size >= 16) { "贴片太小：$size" }
        require(pixels.size == size * size * 3) { "像素数组长度与尺寸不符" }
    }

    /**
     * 归一化坐标 `s, t ∈ [0,1]` 的双线性采样（`t = 0` 是贴片顶行）。
     *
     * @return 越界返回黑色（贴片外就是黑的）
     */
    fun sample(s: Double, t: Double): LinearColor {
        if (s < 0.0 || t < 0.0 || s >= 1.0 || t >= 1.0) return LinearColor.BLACK
        val x = s * (size - 1)
        val y = t * (size - 1)
        val x0 = floor(x).toInt().coerceIn(0, size - 1)
        val y0 = floor(y).toInt().coerceIn(0, size - 1)
        val x1 = (x0 + 1).coerceAtMost(size - 1)
        val y1 = (y0 + 1).coerceAtMost(size - 1)
        val fx = x - x0
        val fy = y - y0

        fun channel(index: Int): Double {
            val c00 = pixels[(y0 * size + x0) * 3 + index].toDouble()
            val c10 = pixels[(y0 * size + x1) * 3 + index].toDouble()
            val c01 = pixels[(y1 * size + x0) * 3 + index].toDouble()
            val c11 = pixels[(y1 * size + x1) * 3 + index].toDouble()
            val top = c00 + (c10 - c00) * fx
            val bottom = c01 + (c11 - c01) * fx
            return top + (bottom - top) * fy
        }

        return LinearColor(channel(0), channel(1), channel(2))
    }

    companion object {
        /** 默认贴片边长。飞越时贴片最大铺满 450 px 高的画面，384 已够（放大会略软）。 */
        const val DEFAULT_SIZE: Int = 384

        /** 盘半径在贴片里占的半角（度）。14° 对应相机在 4 倍盘半径处，透视不过分夸张。 */
        private const val DISK_HALF_ANGLE_DEGREES: Double = 14.0

        /** 贴片相对盘半径的余量：盘外还有一点晕，别把边缘切掉。 */
        private const val PATCH_MARGIN: Double = 1.18

        /** 贴片边长达到这个值才画星点精灵层（见 `SkyGalaxyStamp` 的同名说明）。 */
        private const val DETAILED_SIZE: Int = 64

        /**
         * 弱光增益上限：面亮度趋近 0 时把外盘抬到 `1 + FAINT_LIFT` 倍。
         *
         * 为什么需要它：外盘的面亮度比核球低 2–3 个量级，按能量守恒原样合成时，
         * 中等距离（十几到几十像素）的星系只剩"一颗亮点 + 一层几乎看不见的灰"，
         * 也就是用户说的"很暗的星斑"。这里对**弱光区**额外增益，强光区不动，
         * 于是旋臂与尘埃带重新"看得见"，而核球不会进一步过曝。
         */
        private const val FAINT_LIFT: Double = 0.9

        /**
         * 弱光增益的软膝（线性面亮度）。
         *
         * 低于它才被明显抬亮；到 `3 ×` 该值时增益已回落到 1.1 倍以内。
         * 取 0.05 是按"银河盘外盘 ≈ 0.01–0.05、核球 > 0.3"量出来的：
         * 膝再低就只有最外缘被抬，再高会把核球一起推爆。
         */
        private const val FAINT_KNEE: Double = 0.05

        /** 弱光增益曲线：`c → c × (1 + LIFT / (1 + (c/KNEE)²))`，连续且单调。 */
        private fun faintLift(channel: Double): Double {
            val normalized = channel / FAINT_KNEE
            return channel * (1.0 + FAINT_LIFT / (1.0 + normalized * normalized))
        }

        /**
         * 烘一颗星系的贴片。
         *
         * @param parameters 星系配方（kpc 尺度；只用于形状，不影响贴片在屏幕上的大小）
         * @param size 贴片边长
         * @param inclinationDegrees 烘焙仰角：0 = 侧视，90 = 正对盘面
         * @param exposure 曝光；与天球贴片同一取值，面亮度才可比较
         */
        fun bake(
            parameters: GalaxyParameters,
            size: Int = DEFAULT_SIZE,
            inclinationDegrees: Double,
            exposure: Double = 0.55,
        ): GalaxyImpostor {
            val halfAngle = Math.toRadians(DISK_HALF_ANGLE_DEGREES)
            val distanceKpc = parameters.diskRadiusKpc / tan(halfAngle)
            val fovDegrees = Math.toDegrees(2.0 * atan(PATCH_MARGIN * tan(halfAngle)))
            val camera = GalaxyCameraSettings(
                distanceKpc = distanceKpc,
                inclinationDegrees = inclinationDegrees.coerceIn(-89.0, 89.0),
                // 方位角固定：贴片的"长轴角度"会在下面算出来，运行时按它校正。
                azimuthDegrees = 60.0,
                verticalFovDegrees = fovDegrees,
                rollDegrees = 0.0,
            ).buildCamera(size, size)

            val pixelCount = size * size
            val spriteDensity = if (size >= DETAILED_SIZE) 1.0 else 0.0
            val options = GalaxySceneOptions(
                widthPixels = size,
                heightPixels = size,
                diskStarCount = (pixelCount * 0.05 * spriteDensity).toInt(),
                bulgeStarCount = (pixelCount * 0.02 * spriteDensity).toInt(),
                brightArmStarCount = (pixelCount * 0.010 * spriteDensity).toInt(),
                hiiRegionCount = (pixelCount * 0.0008 * spriteDensity).toInt(),
                dustCloudCount = (pixelCount * 0.06 * spriteDensity).toInt(),
                globularClusterCount = 0,
                satelliteStarCount = 0,
                backgroundStarCount = 0,
                distantGalaxyCount = 0,
                marchSteps = (size / 2).coerceIn(32, 160),
                starFluxGain = 2.5,
                bloomStrength = 0.0,
                vignetteStrength = 0.0,
                exposure = exposure,
            )
            val buffer = GalaxySceneRenderer(GalaxyModel(parameters), camera, options).render().buffer

            val pixels = FloatArray(pixelCount * 3)
            var luminanceSum = 0.0
            for (y in 0 until size) {
                for (x in 0 until size) {
                    val color = buffer.get(x, y)
                    val index = (y * size + x) * 3
                    val lifted = LinearColor(
                        faintLift(color.r),
                        faintLift(color.g),
                        faintLift(color.b),
                    )
                    pixels[index] = lifted.r.toFloat()
                    pixels[index + 1] = lifted.g.toFloat()
                    pixels[index + 2] = lifted.b.toFloat()
                    luminanceSum += lifted.luminance()
                }
            }

            // 盘面长轴 = 视线与盘面法线的叉积（"交点线"）。在贴片相机里量出它的屏幕角度。
            val lineOfNodes = Vec3(0.0, 1.0, 0.0).cross(camera.forward).normalized()
            val scale = parameters.diskRadiusKpc
            val centerScreen = camera.project(0.0, 0.0, 0.0)
                ?: error("贴片相机看不到星系中心")
            val axisScreen = camera.project(
                lineOfNodes.x * scale,
                lineOfNodes.y * scale,
                lineOfNodes.z * scale,
            )
            val majorAxisDegrees = if (axisScreen == null || lineOfNodes.length() < 1e-9) {
                0.0
            } else {
                Math.toDegrees(
                    atan2(
                        axisScreen.yPixels - centerScreen.yPixels,
                        axisScreen.xPixels - centerScreen.xPixels,
                    ),
                )
            }

            return GalaxyImpostor(
                size = size,
                pixels = pixels,
                majorAxisDegrees = majorAxisDegrees,
                openness = sin(Math.toRadians(inclinationDegrees)).coerceIn(0.02, 1.0),
                meanLuminance = luminanceSum / pixelCount,
            )
        }
    }
}

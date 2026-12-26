package com.spacetraveler.galaxy

import com.spacetraveler.math.CoordinateHash
import com.spacetraveler.math.DoubleVec3
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * **从星系内部**对同一个三维密度模型做视线积分。
 *
 * ## 与"外部视角"（[GalaxySceneRenderer] / [GalaxyBake]）的关系
 *
 * 同一个 [GalaxyModel]，只是相机从远处挪进盘里（太阳的位置）。于是：
 *
 * - 中心方向穿过整个内盘与核球 → 一串亮团；
 * - 沿盘面"切着"看 → 视线在盘里走十几 kpc，穿过好几条旋臂；
 * - 朝极轴看 → 只穿过薄盘 → 几乎全黑。
 *
 * 这三件事**不是画出来的**，是积分出来的。所以带的宽度、亮度梯度、暗纹位置都与
 * 外部视角自洽：同一颗星系，从里看和从外看必须是同一个东西。
 *
 * ## 关键数值
 *
 * - 观察者：`R` 由 [InteriorSkyParameters.observerRadiusKpc] 给（默认 8.15 kpc），
 *   高度取 [InteriorSkyParameters.observerHeightKpc]；
 * - 只走 `|y| ≤ 4 kpc` 的薄层（星系的光几乎全在这里），朝极轴的视线因此不会把
 *   上百步浪费在真空里；
 * - 步长 `tMax / marchSteps`，配合逐像素抖动，避免出现同心圆条带。
 *
 * ## 单位
 *
 * 位置 kpc、方向无量纲；输出 [out] 是三条线性光通道（不是 sRGB，也没做显示映射）。
 *
 * ## 来源
 *
 * 移植自子项目 `pre_dev_sky_lab`：`sky/InteriorGalaxySky.kt`（自研）。
 * 移植日期 2026-11-15；`Vec3` → [DoubleVec3]，参数来自 [InteriorSkyParameters]
 * 与 [GalaxyParameters] 两份（子项目里是同一份 `SkyParameters` 的两个字段）。
 *
 * @param parameters 观察点与积分参数
 * @param model 这颗星系的三维模型（与贴片 / 模型共用的同一份）
 */
class InteriorGalaxySky(
    private val parameters: InteriorSkyParameters,
    private val model: GalaxyModel,
) {

    /** 观察者在模型坐标里的位置（kpc）：柱坐标展开，`+X` 轴为方位角 0。 */
    val observerKpc: DoubleVec3 = run {
        val azimuth = Math.toRadians(parameters.observerAzimuthDegrees)
        DoubleVec3(
            parameters.observerRadiusKpc * cos(azimuth),
            parameters.observerHeightKpc,
            parameters.observerRadiusKpc * sin(azimuth),
        )
    }

    /** 包围球半径（kpc）：盘半径再留一点余量。 */
    private val boundingRadiusKpc: Double = model.parameters.diskRadiusKpc * 1.10

    /** 步进层的半高（kpc）：盘 + 核球都在里面。 */
    private val slabHalfHeightKpc: Double = SLAB_HALF_HEIGHT_KPC

    /**
     * 积分一条视线（**模型坐标**下的方向）。
     *
     * @param modelDirection 单位方向（模型坐标：中心在原点、盘面 XZ）
     * @param out 长度 ≥ 3 的输出数组，写入线性光（不发光的方向写 0）
     * @return 尘埃透射率（1 = 完全透明），已按
     *   [InteriorSkyParameters.minimumTransmission] 截断
     */
    fun integrate(modelDirection: DoubleVec3, out: DoubleArray): Double {
        out[0] = 0.0
        out[1] = 0.0
        out[2] = 0.0

        val ox = observerKpc.x
        val oy = observerKpc.y
        val oz = observerKpc.z
        val dx = modelDirection.x
        val dy = modelDirection.y
        val dz = modelDirection.z
        if (abs(dx) + abs(dy) + abs(dz) < 1e-9) return 1.0

        // 与包围球的交点：观察者在球内，所以只有一个正根。
        // z 必须参与：方位角不为 0 时观察者在 +Z 上，漏掉它会把切向视线积到错误的距离。
        val along = ox * dx + oy * dy + oz * dz
        val offset = ox * ox + oy * oy + oz * oz - boundingRadiusKpc * boundingRadiusKpc
        val discriminant = along * along - offset
        if (discriminant <= 0.0) return 1.0
        val exitSphere = -along + sqrt(discriminant)
        if (exitSphere <= 0.0) return 1.0

        // 只在薄层里步进：朝极轴的视线 4 kpc 就到头了。
        var exitSlab = exitSphere
        if (dy > 1e-9) {
            exitSlab = (slabHalfHeightKpc - oy) / dy
        } else if (dy < -1e-9) {
            exitSlab = (-slabHalfHeightKpc - oy) / dy
        }
        val tMax = min(exitSphere, max(0.0, exitSlab))
        if (tMax <= 1e-6) return 1.0

        val steps = parameters.marchSteps
        val stepLength = tMax / steps
        // 抖动只依赖方向（同一像素永远同一步起点，见 [CoordinateHash]）。
        // 只抖步长的一小部分：整步白噪声会让相邻纹素一会儿扎进薄盘、一会儿扎空，
        // 烘焙放大后就是一层同色网格；留一点零头是为了打散步长与壳层对齐时的同心环。
        val jitter = CoordinateHash.unit(
            (dx * 1_000_003.0).toInt(),
            (dy * 1_000_003.0).toInt() xor (dz * 1_000_003.0).toInt(),
        ) * stepLength * MARCH_JITTER_FRACTION

        val tauPerKpc = model.parameters.dustTauPerKpc
        var opticalDepth = 0.0
        var distance = jitter
        val stepColor = DoubleArray(3)
        val diskRadiusKpc = model.parameters.diskRadiusKpc
        while (distance < tMax) {
            val sampleX = ox + dx * distance
            val sampleY = oy + dy * distance
            val sampleZ = oz + dz * distance

            stepColor[0] = 0.0
            stepColor[1] = 0.0
            stepColor[2] = 0.0
            val radius = model.radiusKpc(sampleX, sampleZ)
            val azimuth = model.azimuthRadians(sampleX, sampleZ)
            model.accumulateAt(sampleX, sampleY, sampleZ, stepColor, stepLength, radius, azimuth)
            // 从前向后积分：这一步发出的光要先穿过**它前方**的尘埃才算数。
            // 不能"先积全部、再整体乘一个透射率"——那样会把观察者身边的前景臂也算进
            // 背后的暗纹里，整片天一起变暗，失去"近处亮、远处被挡"的层次。
            val visible = exp(-opticalDepth)
            out[0] += stepColor[0] * visible
            out[1] += stepColor[1] * visible
            out[2] += stepColor[2] * visible

            if (radius < diskRadiusKpc * 1.02) {
                val dust = model.dustDensityAt(sampleX, sampleY, sampleZ, radius, azimuth)
                if (dust > 0.0) opticalDepth += dust * stepLength * tauPerKpc * parameters.dustOpacityScale
            }
            distance += stepLength
        }

        val gain = parameters.diffuseGain
        out[0] *= gain
        out[1] *= gain
        out[2] *= gain

        // 对比曲线：压暗翅膀、保留亮脊（见 [InteriorSkyParameters.bandContrastGamma]）。
        // 按亮度等比缩放 RGB 而不是逐通道取幂，色相才不会从暖黄偏到灰绿。
        // 亮度先夹到 ≤1 再取幂：>1 的是核球那种本来就该过曝的部分，对它们继续乘 >1
        // 会把内部视角烧成一堵白墙（子项目实测平均亮度 0.28 → 0.56）。
        val gamma = parameters.bandContrastGamma
        if (gamma != 1.0) {
            val luminance = 0.2126 * out[0] + 0.7152 * out[1] + 0.0722 * out[2]
            if (luminance > 1e-9) {
                val scale = luminance.coerceAtMost(1.0).pow(gamma - 1.0)
                out[0] *= scale
                out[1] *= scale
                out[2] *= scale
            }
        }

        return exp(-opticalDepth).coerceAtLeast(parameters.minimumTransmission)
    }

    companion object {
        /**
         * 步进层半高（kpc）。
         *
         * 4 kpc 覆盖薄盘 + 核球；再高也只是晕（亮度低 3 个数量级），
         * 朝极轴的视线只积这几 kpc，才不会把上百步浪费在真空里。
         */
        private const val SLAB_HALF_HEIGHT_KPC: Double = 4.0

        /**
         * 步进起点抖动占步长的比例。
         *
         * 1.0 会让薄盘上相邻纹素随机命中或落空，放大后变成规则色斑；
         * 0.28 仍能打散"步长恰好等于壳层"时的同心环，又不会把暗尾烘成网格。
         */
        private const val MARCH_JITTER_FRACTION: Double = 0.28
    }
}

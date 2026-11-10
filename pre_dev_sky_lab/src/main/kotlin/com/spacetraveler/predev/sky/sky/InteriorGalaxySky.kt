package com.spacetraveler.predev.sky.sky

import com.spacetraveler.predev.sky.galaxy.GalaxyModel
import com.spacetraveler.predev.sky.math.CoordinateHash
import com.spacetraveler.predev.sky.math.Vec3
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * **从星系内部**对同一个三维密度模型做视线积分。
 *
 * ## 与"外部视角"（[com.spacetraveler.predev.sky.galaxy.GalaxySceneRenderer]）的关系
 *
 * 同一个 [GalaxyModel]，只是相机从 45 kpc 外挪到了盘面里（太阳的位置）。
 * 于是：
 *
 * - 银心方向穿过整个内盘与核球 → 人马座方向的亮团；
 * - 沿银道面"切着"看 → 视线在盘里走 30 kpc 以上，穿过好几条旋臂；
 * - 朝银极看 → 只穿过 0.3–0.6 kpc 的薄盘 → 几乎全黑。
 *
 * 这三件事**不是画出来的**，是积分出来的。所以带的宽度、亮度梯度、
 * 暗纹位置都与外部视角自洽：同一颗星系，从里看和从外看必须是同一个东西。
 *
 * ## 关键数值
 *
 * - 观察者：`R = 8.15 kpc`（太阳到银心的距离），`y = 0`（盘面内）；
 * - 步进只走 `|y| ≤ 4 kpc` 的薄层（星系的光几乎全在这里），
 *   朝银极的视线因此只积 4 kpc，不会把 200 步浪费在真空里；
 * - 步长 `tMax / marchSteps`，配合逐像素抖动，避免出现同心圆条带。
 */
class InteriorGalaxySky(
    private val parameters: SkyParameters,
    private val model: GalaxyModel,
) {

    /** 观察者在模型坐标里的位置（kpc）：盘面内，`+X` 轴上。 */
    val observerKpc: Vec3 = Vec3(parameters.observerRadiusKpc, parameters.observerHeightKpc, 0.0)

    /** 包围球半径（kpc）：盘半径再留一点余量。 */
    private val boundingRadiusKpc: Double = model.parameters.diskRadiusKpc * 1.10

    /** 步进层的半高（kpc）：盘 + 核球都在里面。 */
    private val slabHalfHeightKpc: Double = 4.0

    /**
     * 积分一条视线（**模型坐标**下的方向）。
     *
     * @param modelDirection 单位方向（模型坐标：银心在原点、盘面 XZ）
     * @param out 长度 3 的输出数组，写入线性光（不发光的视线写 0）
     * @return 尘埃透射率（1 = 完全透明），已按 [SkyParameters.minimumTransmission] 下限截断
     */
    fun integrate(modelDirection: Vec3, out: DoubleArray): Double {
        out[0] = 0.0
        out[1] = 0.0
        out[2] = 0.0

        val ox = observerKpc.x
        val oy = observerKpc.y
        val dx = modelDirection.x
        val dy = modelDirection.y
        val dz = modelDirection.z
        if (abs(dx) + abs(dy) + abs(dz) < 1e-9) return 1.0

        // 与包围球的交点：观察者在球内，所以只有一个正根。
        val along = ox * dx + oy * dy
        val offset = ox * ox + oy * oy - boundingRadiusKpc * boundingRadiusKpc
        val discriminant = along * along - offset
        if (discriminant <= 0.0) return 1.0
        val exitSphere = -along + sqrt(discriminant)
        if (exitSphere <= 0.0) return 1.0

        // 只在薄层里步进：朝银极的视线 4 kpc 就到头了。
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
        // 抖动只依赖方向（由调用方的像素哈希决定），这里用方向的低 20 位当盐。
        val jitter = CoordinateHash.unit(
            (dx * 1_000_003.0).toInt(),
            (dy * 1_000_003.0).toInt() xor (dz * 1_000_003.0).toInt(),
        ) * stepLength

        val tauPerKpc = model.parameters.dustTauPerKpc
        var opticalDepth = 0.0
        var distance = jitter
        val stepColor = DoubleArray(3)
        while (distance < tMax) {
            val sampleX = ox + dx * distance
            val sampleY = oy + dy * distance
            val sampleZ = dz * distance

            stepColor[0] = 0.0
            stepColor[1] = 0.0
            stepColor[2] = 0.0
            model.accumulateEmissivity(sampleX, sampleY, sampleZ, stepColor, stepLength)
            // 从前向后积分：这一步发出的光要先穿过**它前方**的尘埃才算数。
            // 不能"先积全部、再整体乘一个透射率"——那样会把观察者身边的前景臂
            // 也算进背后的暗纹里，整片天会一起变暗，失去"近处亮、远处被挡"的层次。
            val visible = exp(-opticalDepth)
            out[0] += stepColor[0] * visible
            out[1] += stepColor[1] * visible
            out[2] += stepColor[2] * visible

            val radius = model.radiusKpc(sampleX, sampleZ)
            if (radius < model.parameters.diskRadiusKpc * 1.02) {
                val azimuth = model.azimuthRadians(sampleX, sampleZ)
                val dust = model.dustDensityAt(sampleX, sampleY, sampleZ, radius, azimuth)
                if (dust > 0.0) opticalDepth += dust * stepLength * tauPerKpc
            }
            distance += stepLength
        }

        val gain = parameters.diffuseGain
        out[0] *= gain
        out[1] *= gain
        out[2] *= gain

        return exp(-opticalDepth).coerceAtLeast(parameters.minimumTransmission)
    }
}

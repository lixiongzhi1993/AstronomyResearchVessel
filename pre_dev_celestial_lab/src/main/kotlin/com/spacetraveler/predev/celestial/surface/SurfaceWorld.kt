package com.spacetraveler.predev.celestial.surface

import com.spacetraveler.predev.celestial.color.LinearColor
import com.spacetraveler.predev.celestial.math.Vec3
import com.spacetraveler.predev.celestial.noise.ValueNoise3
import com.spacetraveler.predev.celestial.render.ImageBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/**
 * 地表世界的配色。写成 `元组` 而不是按名字查表，是为了让"哪一段对应哪个高程"
 * 在渲染代码里一眼可见。
 */
data class SurfacePalette(
    val oceanDeep: LinearColor,
    val oceanShallow: LinearColor,
    val beach: LinearColor,
    val grass: LinearColor,
    val forest: LinearColor,
    val rock: LinearColor,
    val snow: LinearColor,
    val skyZenith: LinearColor,
    val skyHorizon: LinearColor,
) {
    companion object {
        /** 默认的"类地球"配色（用 8 位 sRGB 写，便于人工调整）。 */
        fun earthlike(): SurfacePalette = SurfacePalette(
            oceanDeep = LinearColor.fromSrgb255(8, 32, 62),
            oceanShallow = LinearColor.fromSrgb255(28, 96, 128),
            beach = LinearColor.fromSrgb255(198, 180, 132),
            grass = LinearColor.fromSrgb255(86, 122, 62),
            forest = LinearColor.fromSrgb255(38, 74, 44),
            rock = LinearColor.fromSrgb255(112, 104, 92),
            snow = LinearColor.fromSrgb255(232, 238, 244),
            skyZenith = LinearColor.fromSrgb255(46, 96, 168),
            skyHorizon = LinearColor.fromSrgb255(186, 206, 224),
        )
    }
}

/**
 * 地表生成参数。
 *
 * ## 单位
 *
 * - 高度场用**归一化高程** `[0,1]`；渲染时乘 [MAX_RELIEF_METERS] 换成米。
 * - 地图范围固定 [WORLD_SIZE_METERS] 见方（约 4 km），与父项目"按真实米"的尺度一致；
 *   集成到行星级地表时要换成球面参数化，但**配色与噪声比例可以沿用**。
 *
 * @property fogDensityPerMeter 雾的消光系数（1/m）。0.0005 ≈ 2 km 处衰减到 ~37%。
 * @property sunAzimuthDegrees 太阳方位角（度，从 +Z 起顺时针）。
 * @property sunElevationDegrees 太阳高度角（度）。
 */
data class SurfaceParameters(
    val seed: Long,
    val seaLevelNormalized: Double = 0.48,
    val reliefScale: Double = 1.0,
    val ridgeStrength: Double = 0.55,
    val coastWarp: Double = 0.75,
    val moistureScale: Double = 1.6,
    val fogDensityPerMeter: Double = 0.00055,
    val sunAzimuthDegrees: Double = 42.0,
    val sunElevationDegrees: Double = 16.0,
    val palette: SurfacePalette = SurfacePalette.earthlike(),
) {
    init {
        require(seaLevelNormalized in 0.0..1.0) { "海平面必须在 0–1（现在是 $seaLevelNormalized）" }
        require(fogDensityPerMeter >= 0.0) { "雾密度不能为负" }
    }

    /** 太阳方向（单位向量，Y 向上）。 */
    fun sunDirection(): Vec3 {
        val azimuth = Math.toRadians(sunAzimuthDegrees)
        val elevation = Math.toRadians(sunElevationDegrees)
        return Vec3(
            sin(azimuth) * cos(elevation),
            sin(elevation),
            cos(azimuth) * cos(elevation),
        ).normalized()
    }

    companion object {
        /** 地图覆盖的世界边长（米）。用于把 uv 转成米、把坡度算成真实量纲。 */
        const val WORLD_SIZE_METERS = 4_000.0

        /** 最高山相对海平面的高度（米）。低于真实行星起伏，但 4 km 地图里观感合适。 */
        const val MAX_RELIEF_METERS = 620.0

        /** 人眼高度（米）：近地面视图的相机基准。 */
        const val EYE_HEIGHT_METERS = 1.7
    }
}

/**
 * 地表高程 / 湿度场。
 *
 * ## 为什么要预烘成网格
 *
 * 近地面视图每条光线要采样上百次；如果每次都跑 6 层 fBm，1024² 图要几十亿次噪声采样。
 * 先按 [gridResolution] 预烘，再用双线性插值，成本降到"一次预烘 + 查表"，
 * 而且**不影响确定性**（预烘本身也是确定性的）。
 *
 * @param gridResolution 预烘网格边长；越大越清晰、越慢。768 在 1024 图上已够用。
 */
class SurfaceHeightField(
    val parameters: SurfaceParameters,
    gridResolution: Int = 768,
) {
    private val gridSize: Int = gridResolution.coerceAtLeast(32)
    private val heights: DoubleArray = DoubleArray(gridSize * gridSize)
    private val moistures: DoubleArray = DoubleArray(gridSize * gridSize)
    private val baseNoise = ValueNoise3(parameters.seed)
    private val moistureNoise = ValueNoise3(parameters.seed xor 0x5DEECE66DL)

    init {
        for (gy in 0 until gridSize) {
            for (gx in 0 until gridSize) {
                val u = (gx + 0.5) / gridSize
                val v = (gy + 0.5) / gridSize
                val index = gy * gridSize + gx
                heights[index] = rawHeight(u, v)
                moistures[index] = rawMoisture(u, v)
            }
        }
    }

    /** 归一化高程，`u/v ∈ [0,1]`；越界按边缘钳制。 */
    fun heightAt(u: Double, v: Double): Double = sampleBilinear(heights, u, v)

    /** 归一化湿度，`u/v ∈ [0,1]`。 */
    fun moistureAt(u: Double, v: Double): Double = sampleBilinear(moistures, u, v)

    /**
     * 高程换算成米。
     *
     * 注意：这里把归一化高程**线性**映射到 `[0, MAX_RELIEF_METERS]`，
     * 所以"海平面"是 `seaLevelNormalized * MAX_RELIEF_METERS` 米。
     */
    fun heightMetersAt(u: Double, v: Double): Double =
        heightAt(u, v) * SurfaceParameters.MAX_RELIEF_METERS

    /**
     * 地表法线（世界空间，Y 向上）。
     *
     * @param stepMeters 差分步长（米）；太小会被预烘网格的插值误差放大，建议 ≥ 2 m。
     */
    fun normalAt(u: Double, v: Double, stepMeters: Double = 3.0): Vec3 {
        val stepUv = (stepMeters / SurfaceParameters.WORLD_SIZE_METERS).coerceAtLeast(1e-5)
        val left = heightAt(u - stepUv, v) * SurfaceParameters.MAX_RELIEF_METERS
        val right = heightAt(u + stepUv, v) * SurfaceParameters.MAX_RELIEF_METERS
        val down = heightAt(u, v - stepUv) * SurfaceParameters.MAX_RELIEF_METERS
        val up = heightAt(u, v + stepUv) * SurfaceParameters.MAX_RELIEF_METERS
        val dHeightDx = (right - left) / (2.0 * stepMeters)
        val dHeightDz = (up - down) / (2.0 * stepMeters)
        return Vec3(-dHeightDx, 1.0, -dHeightDz).normalized()
    }

    /** 陆地占比（`0–1`）：用来在评审里核对"大陆 / 海洋比例"。 */
    fun landFraction(): Double {
        var land = 0
        for (height in heights) {
            if (height >= parameters.seaLevelNormalized) land++
        }
        return land.toDouble() / heights.size
    }

    /**
     * 全图平均高程（归一化）。
     *
     * 用来核对"海平面是否设得合理"：平均值附近应当是海岸线密集区；
     * 平均值远低于海平面 ⇒ 几乎全是海，远高于 ⇒ 几乎全是陆。
     */
    fun meanHeight(): Double = heights.average()

    /** 原始高程（未插值），只在预烘时调用。 */
    private fun rawHeight(u: Double, v: Double): Double {
        val scale = 2.6 * parameters.reliefScale
        val point = Vec3(u * scale, 0.0, v * scale)
        val warped = baseNoise.warp(point, parameters.coastWarp, 0.8)
        val continent = baseNoise.fbm(warped.x * 0.75, 1.7, warped.z * 0.75, octaves = 6)
        val ridge = baseNoise.ridged(warped.x * 2.1, 4.3, warped.z * 2.1, octaves = 5)
        val detail = baseNoise.fbm(point.x * 5.0, 9.1, point.z * 5.0, octaves = 4)

        var height = continent * 0.62 + ridge * 0.26 * parameters.ridgeStrength + detail * 0.12
        // 轻微的对比拉伸：让海岸线更明确，同时不把整张图推到 0/1。
        height = (height - 0.5) * 1.12 + 0.5
        return height.coerceIn(0.0, 1.0)
    }

    /** 原始湿度：与高程不同频率，避免"山地一定湿 / 盆地一定干"。 */
    private fun rawMoisture(u: Double, v: Double): Double {
        val scale = 2.0 * parameters.moistureScale
        return moistureNoise.fbm(u * scale + 7.7, 3.3, v * scale + 19.1, octaves = 5)
    }

    /** 双线性采样；越界按边缘钳制（避免地图外出现黑边）。 */
    private fun sampleBilinear(values: DoubleArray, u: Double, v: Double): Double {
        val clampedU = u.coerceIn(0.0, 1.0)
        val clampedV = v.coerceIn(0.0, 1.0)
        val gx = clampedU * (gridSize - 1)
        val gy = clampedV * (gridSize - 1)
        val x0 = gx.toInt().coerceIn(0, gridSize - 1)
        val y0 = gy.toInt().coerceIn(0, gridSize - 1)
        val x1 = (x0 + 1).coerceAtMost(gridSize - 1)
        val y1 = (y0 + 1).coerceAtMost(gridSize - 1)
        val tx = gx - x0
        val ty = gy - y0
        val top = values[y0 * gridSize + x0] + (values[y0 * gridSize + x1] - values[y0 * gridSize + x0]) * tx
        val bottom = values[y1 * gridSize + x0] + (values[y1 * gridSize + x1] - values[y1 * gridSize + x0]) * tx
        return top + (bottom - top) * ty
    }
}

/**
 * 地表世界的两种离屏视图。
 *
 * - [renderMap]：俯视地形图，用于看大结构（大陆、山脉走向、生物群系）。
 * - [renderHorizon]：站在地面上看的近景，用于看体量、天空、雾。
 *
 * 两个视图共享同一个 [SurfaceHeightField]，所以"地图上看到的结构"与"地面上看到的"
 * 一定一致 —— 这是本渲染器相对"分别画两张图"的关键点。
 */
object SurfaceWorldRenderer {

    /** 近地面视图的最大步进距离（米）：4 km 地图的对角线约 5.6 km。 */
    private const val MAX_MARCH_METERS = 3_500.0

    /** 步进数：太少会让山脊被"穿过去"，太多只是变慢（本阶段不设性能上限）。 */
    private const val MARCH_STEPS = 220

    /** 人类可读的水面颜色偏移：水越深越暗、越蓝。 */
    private val WATER_TINT = LinearColor.fromSrgb255(24, 74, 104)

    /** 天空在地平线附近的暖色（与太阳方位无关的底色）。 */
    private val SUN_GLOW_COLOR = LinearColor.fromSrgb255(255, 214, 168)

    /**
     * 俯视地形图。
     *
     * @param size 输出边长（像素）。
     * @param supersample 每轴超采样数（`2` = 4 采样）。
     */
    fun renderMap(field: SurfaceHeightField, size: Int, supersample: Int = 2): ImageBuffer {
        require(size >= 16) { "size 太小：$size" }
        val parameters = field.parameters
        val sun = parameters.sunDirection()
        val buffer = ImageBuffer(size, size)
        for (y in 0 until size) {
            for (x in 0 until size) {
                for (sampleY in 0 until supersample) {
                    for (sampleX in 0 until supersample) {
                        val u = (x + (sampleX + 0.5) / supersample) / size
                        val v = (y + (sampleY + 0.5) / supersample) / size
                        val height = field.heightAt(u, v)
                        val moisture = field.moistureAt(u, v)
                        val normal = field.normalAt(u, v)
                        buffer.addSample(x, y, shadeTerrain(parameters, height, moisture, normal, sun, distanceMeters = 0.0))
                    }
                }
            }
        }
        return buffer
    }

    /**
     * 近地面视图。
     *
     * 相机固定在 (0.5, 0.5) 的地图中心，朝向 `+Z`，水平看向地平线。
     * 相机高度 = 地面高程 + [SurfaceParameters.EYE_HEIGHT_METERS]。
     */
    fun renderHorizon(field: SurfaceHeightField, size: Int, supersample: Int = 1): ImageBuffer {
        require(size >= 16) { "size 太小：$size" }
        val parameters = field.parameters
        val sun = parameters.sunDirection()
        val buffer = ImageBuffer(size, size)

        // 相机不能固定在地图正中：那个点可能在水下（不同 seed 的海陆分布不同）。
        // 用确定性规则挑一个"离开海面、又靠近中心"的陆地视点。
        val viewpoint = chooseLandViewpoint(field)
        val cameraU = viewpoint.u
        val cameraV = viewpoint.v
        val cameraY = viewpoint.groundMeters + SurfaceParameters.EYE_HEIGHT_METERS
        val tanHalfFov = kotlin.math.tan(Math.toRadians(HORIZON_FIELD_OF_VIEW_DEGREES) / 2.0)

        for (y in 0 until size) {
            for (x in 0 until size) {
                for (sampleY in 0 until supersample) {
                    for (sampleX in 0 until supersample) {
                        val ndcX = ((x + (sampleX + 0.5) / supersample) / size) * 2.0 - 1.0
                        val ndcY = 1.0 - ((y + (sampleY + 0.5) / supersample) / size) * 2.0
                        val direction = Vec3(ndcX * tanHalfFov, ndcY * tanHalfFov, 1.0).normalized()
                        buffer.addSample(x, y, traceHorizonRay(field, parameters, sun, cameraU, cameraV, cameraY, direction))
                    }
                }
            }
        }
        return buffer
    }

    /** 垂直视场角（度）。接近人眼的"自然视野"，但没有到广角的畸变程度。 */
    private const val HORIZON_FIELD_OF_VIEW_DEGREES = 58.0

    /** 视点需要高出海平面多少（归一化高程）才算"站在陆地上"。 */
    private const val VIEWPOINT_MIN_MARGIN = 0.05

    /** 视点搜索的最大半径（以地图边长为 1 计）：太靠边会在建图时看到地图外。 */
    private const val VIEWPOINT_MAX_RADIUS = 0.42

    /** 一个近地面视点。 */
    data class LandViewpoint(
        /** 地图横坐标 `[0,1]`。 */
        val u: Double,
        /** 地图纵坐标 `[0,1]`。 */
        val v: Double,
        /** 地面高程（米，未加人眼高度）。 */
        val groundMeters: Double,
    )

    /**
     * 确定性地挑一个陆地视点。
     *
     * 规则：从地图中心向外按环搜索，取**第一个**高出海平面 [VIEWPOINT_MIN_MARGIN] 的点。
     * "由内向外 + 固定角度序列"保证同 seed 同视点，且尽量靠近地图中部（四周地形更完整）。
     * 找不到时退回中心（此时画面可能在水下，属于应当被记录的异常而不是静默修正）。
     */
    fun chooseLandViewpoint(field: SurfaceHeightField): LandViewpoint {
        val sea = field.parameters.seaLevelNormalized
        val rings = 40
        for (ring in 0..rings) {
            val radius = ring / rings.toDouble() * VIEWPOINT_MAX_RADIUS
            val samples = kotlin.math.max(1, ring * 8)
            for (sample in 0 until samples) {
                val angle = 2.0 * PI * sample / samples
                val u = 0.5 + cos(angle) * radius
                val v = 0.5 + sin(angle) * radius
                if (u !in 0.02..0.98 || v !in 0.02..0.98) continue
                val height = field.heightAt(u, v)
                if (height - sea >= VIEWPOINT_MIN_MARGIN) {
                    return LandViewpoint(u = u, v = v, groundMeters = height * SurfaceParameters.MAX_RELIEF_METERS)
                }
            }
        }
        return LandViewpoint(u = 0.5, v = 0.5, groundMeters = field.heightMetersAt(0.5, 0.5))
    }

    /** 一条近地面光线：步进找地形交点，未命中则画天空。 */
    private fun traceHorizonRay(
        field: SurfaceHeightField,
        parameters: SurfaceParameters,
        sun: Vec3,
        cameraU: Double,
        cameraV: Double,
        cameraY: Double,
        direction: Vec3,
    ): LinearColor {
        var previousDistance = 0.0
        var step = 1
        while (step <= MARCH_STEPS) {
            // 二次分布：近处细、远处粗，兼顾脚下细节与远山轮廓。
            val normalized = step.toDouble() / MARCH_STEPS
            val distance = 4.0 + normalized * normalized * MAX_MARCH_METERS
            val worldX = (cameraU - 0.5) * SurfaceParameters.WORLD_SIZE_METERS + direction.x * distance
            val worldZ = (cameraV - 0.5) * SurfaceParameters.WORLD_SIZE_METERS + direction.z * distance
            val u = worldX / SurfaceParameters.WORLD_SIZE_METERS + 0.5
            val v = worldZ / SurfaceParameters.WORLD_SIZE_METERS + 0.5
            val rayHeight = cameraY + direction.y * distance
            val terrainHeight = field.heightMetersAt(u, v)

            if (rayHeight <= terrainHeight) {
                // 在本段内二分细化，避免山脊出现台阶。
                val refined = refineHit(field, cameraU, cameraV, cameraY, direction, previousDistance, distance)
                val hitU = (cameraU - 0.5) * SurfaceParameters.WORLD_SIZE_METERS + direction.x * refined
                val hitV = (cameraV - 0.5) * SurfaceParameters.WORLD_SIZE_METERS + direction.z * refined
                val hitHeight = field.heightAt(hitU / SurfaceParameters.WORLD_SIZE_METERS + 0.5, hitV / SurfaceParameters.WORLD_SIZE_METERS + 0.5)
                val normal = field.normalAt(
                    hitU / SurfaceParameters.WORLD_SIZE_METERS + 0.5,
                    hitV / SurfaceParameters.WORLD_SIZE_METERS + 0.5,
                    stepMeters = max(1.5, refined * 0.004),
                )
                val moisture = field.moistureAt(
                    hitU / SurfaceParameters.WORLD_SIZE_METERS + 0.5,
                    hitV / SurfaceParameters.WORLD_SIZE_METERS + 0.5,
                )
                val surface = shadeTerrain(parameters, hitHeight, moisture, normal, sun, distanceMeters = refined)
                val sky = skyColor(parameters, sun, direction)
                // 指数雾：越远越接近"地平线天色"。
                val fog = 1.0 - exp(-parameters.fogDensityPerMeter * refined)
                return surface.mix(sky, fog.coerceIn(0.0, 0.92))
            }

            previousDistance = distance
            step++
        }
        // 完全没命中：可能是地图外的低地，也可能只是天空。
        return skyColor(parameters, sun, direction)
    }

    /** 在 `[near, far]` 之间二分找地表交点；二分阶段不再采样噪声（只查表）。 */
    private fun refineHit(
        field: SurfaceHeightField,
        cameraU: Double,
        cameraV: Double,
        cameraY: Double,
        direction: Vec3,
        near: Double,
        far: Double,
    ): Double {
        var low = near
        var high = far
        repeat(7) {
            val middle = (low + high) / 2.0
            val u = (cameraU - 0.5) * SurfaceParameters.WORLD_SIZE_METERS + direction.x * middle
            val v = (cameraV - 0.5) * SurfaceParameters.WORLD_SIZE_METERS + direction.z * middle
            val rayHeight = cameraY + direction.y * middle
            val terrainHeight = field.heightMetersAt(
                u / SurfaceParameters.WORLD_SIZE_METERS + 0.5,
                v / SurfaceParameters.WORLD_SIZE_METERS + 0.5,
            )
            if (rayHeight <= terrainHeight) high = middle else low = middle
        }
        return (low + high) / 2.0
    }

    /**
     * 地表着色（俯视图与近地面共用）。
     *
     * @param distanceMeters 俯视图传 0（不做雾）；近地面传实际距离。
     */
    private fun shadeTerrain(
        parameters: SurfaceParameters,
        heightNormalized: Double,
        moisture: Double,
        normal: Vec3,
        sun: Vec3,
        distanceMeters: Double,
    ): LinearColor {
        val palette = parameters.palette
        val sea = parameters.seaLevelNormalized
        val base = if (heightNormalized < sea) {
            val depth = ((sea - heightNormalized) / max(1e-6, sea)).coerceIn(0.0, 1.0)
            palette.oceanShallow.mix(palette.oceanDeep, depth).mix(WATER_TINT, 0.25)
        } else {
            val elevation = ((heightNormalized - sea) / max(1e-6, 1.0 - sea)).coerceIn(0.0, 1.0)
            when {
                elevation < 0.035 -> palette.beach
                elevation < 0.30 -> if (moisture > 0.55) palette.forest else palette.grass
                elevation < 0.62 -> palette.grass.mix(palette.forest, moisture * 0.7)
                elevation < 0.86 -> palette.rock
                else -> palette.snow
            }
        }

        // 漫反射 + 天空环境光；水面压平漫反射，靠一点高光提亮。
        val ndl = max(0.0, normal.dot(sun))
        val isWater = heightNormalized < sea
        val diffuse = if (isWater) 0.55 + 0.25 * ndl else 0.34 + 0.66 * ndl
        var color = base * diffuse

        if (isWater) {
            // 水的高光：视线固定从相机方向看，这里用"天顶反射"近似，避免依赖具体相机朝向。
            val highlight = (normal.y.coerceIn(0.0, 1.0)).pow(6.0) * 0.10
            color += LinearColor(1.0, 0.98, 0.92) * highlight
        } else {
            // 环境光带一点天空色，避免阴影发死黑。
            val skyAmbient = palette.skyHorizon * (0.10 * (1.0 - ndl))
            color += base.modulate(skyAmbient)
        }

        if (distanceMeters <= 0.0) return color

        // 空气透视：远处稍微压低对比、抬亮，接近真实大气的观感。
        val atmosphere = (1.0 - exp(-parameters.fogDensityPerMeter * distanceMeters * 0.55)).coerceIn(0.0, 1.0)
        return color.mix(palette.skyHorizon, atmosphere * 0.35)
    }

    /** 天空：地平线暖白 → 天顶蓝，加一个太阳盘与光晕。 */
    private fun skyColor(parameters: SurfaceParameters, sun: Vec3, direction: Vec3): LinearColor {
        val up = direction.y.coerceIn(0.0, 1.0)
        val gradient = up.pow(0.55)
        var color = parameters.palette.skyHorizon.mix(parameters.palette.skyZenith, gradient)

        val sunDot = max(0.0, direction.dot(sun))
        // 光晕：宽而淡；太阳盘：窄而亮。
        color += SUN_GLOW_COLOR * (sunDot.pow(8.0) * 0.22)
        color += SUN_GLOW_COLOR * (sunDot.pow(1_400.0) * 6.0)
        return color
    }
}

/** 便于调试时快速判断"这个高度是不是水"。 */
fun SurfaceHeightField.isWaterAt(u: Double, v: Double): Boolean =
    heightAt(u, v) < parameters.seaLevelNormalized

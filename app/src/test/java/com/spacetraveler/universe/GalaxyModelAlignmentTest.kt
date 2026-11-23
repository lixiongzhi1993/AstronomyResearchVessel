package com.spacetraveler.universe

import com.spacetraveler.galaxy.GalaxyBake
import com.spacetraveler.galaxy.GalaxyCloudBuilder
import com.spacetraveler.galaxy.GalaxyModelAtlas
import com.spacetraveler.galaxy.GalaxyParameters
import com.spacetraveler.galaxy.GalaxyPlate
import com.spacetraveler.universe.adapter.DEFAULT_PLATE_MARGIN_RATIO
import com.spacetraveler.universe.adapter.createGalaxyModelMeshModel
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.asin
import kotlin.math.cos

/**
 * 点云投影与底盘烘焙的**对准锁**。
 *
 * ## 为什么需要这条测试（而不是只看一眼截图）
 *
 * 底盘贴片由 `GalaxyBake.cameraFor` 按 `axisRatio` 把倾角**烘进像素**；
 * 星点由 [createGalaxyModelMeshModel] 用一套**独立的三角推导**投到模型空间。
 * 两条路径只要差一个符号（`Y = +sinθ·x` 还是 `−sinθ·x`），近看就是"星点浮在盘外"，
 * 而远看（光点阶段）完全看不出来 —— 这正是 P3 逼近到贴脸那一刻才暴露的错。
 *
 * 判据不靠人眼：把每颗星按生产公式投到模型空间，再换回底盘贴片的像素坐标去取亮度。
 * **公式对**时星点必然落在盘面亮区（星就是从同一个星系模型采出来的），
 * 平均亮度显著高于全图平均；**符号错**时星点会落到盘的镜像位置，亮度掉回平均值附近。
 *
 * 所以这条测试同时验两件事：① 投影公式与烘焙相机一致；② 符号取法不是"碰巧对"。
 */
class GalaxyModelAlignmentTest {

    /** 与探针 / 产品同一个配方规模：太小的话星点稀疏，亮度均值噪声压过信号。 */
    private val recipe = GalaxyParameters.milkyWay(SEED)

    /** 点云采样数：4000 颗足够让亮度均值稳定（再多只是让测试变慢）。 */
    private val starCount = 4000

    @Test
    fun `星点落在底盘亮带上`() {
        val plate = bakePlate(axisRatio = TILT_AXIS_RATIO)
        val cloud = GalaxyCloudBuilder.build(recipe, starCount)
        val atlas = GalaxyModelAtlas.compose(plate)
        val model = createGalaxyModelMeshModel(
            cloud = cloud,
            atlas = atlas,
            diskRadiusM = DISK_RADIUS_M,
            axisRatio = TILT_AXIS_RATIO,
        )

        val onStars = meanLuminanceAtStarCenters(model, plate)
        val wholePlate = plate.meanChannelLevel()
        assertTrue(
            "星点必须落在亮带上：星点处平均亮度 ${"%.1f".format(onStars)}，" +
                "整图平均 ${"%.1f".format(wholePlate)}（至少要高 50%）",
            onStars > wholePlate * MINIMUM_CONTRAST,
        )
    }

    @Test
    fun `点云密度与底盘亮度显著相关`() {
        val plate = bakePlate(axisRatio = TILT_AXIS_RATIO)
        // 这条测试要的是**密度**而不是流星：星太少时每格 0–1 颗，泊松噪声会盖过结构
        val cloud = GalaxyCloudBuilder.build(recipe, DENSITY_STAR_COUNT)

        val correct = pearsonAgainstPlate(projectStarCenters(cloud, signOfTiltX = -1), plate)
        // 把 x 的符号反过来 = 盘面沿屏幕 Y 镜像：近侧 / 远侧的尘埃与核球位置全错
        val mirrored = pearsonAgainstPlate(projectStarCenters(cloud, signOfTiltX = +1), plate)

        val correctText = "%.3f".format(correct)
        val mirroredText = "%.3f".format(mirrored)
        assertTrue(
            "生产公式的星点密度必须与底盘亮度高度相关：r=$correctText（镜像取法 r=$mirroredText）；" +
                "这条锁靠的就是两者有差距",
            correct >= MINIMUM_PEARSON,
        )
        assertTrue(
            "生产公式必须优于镜像取法：r=$correctText vs $mirroredText",
            correct - mirrored >= MIRRORED_PEARSON_GAP,
        )
    }

    /**
     * 烘一张底盘贴片。
     *
     * 边长取 96：`GalaxyBake.impostor` 在 JVM 上这个尺寸约 0.2 s，够快；
     * 盘面结构（旋臂、核球）在这个分辨率上已经清楚，不会被重采样糊掉。
     *
     * @param axisRatio 短轴 / 长轴，必须与被检查的网格用同一个值
     */
    private fun bakePlate(axisRatio: Double): GalaxyPlate =
        GalaxyBake.impostor(
            parameters = recipe,
            sizePixels = PLATE_SIZE_PX,
            supersample = 1,
            axisRatio = axisRatio,
        ).plate

    /**
     * 星点密度图与底盘亮度的皮尔逊相关系数。
     *
     * ## 为什么用相关性而不是"平均亮度"
     *
     * 亮带上的平均亮度只有 ~1.6× 全图均值：把一个几乎轴对称的盘镜像过去，
     * 大部分像素仍然落在盘里，信号被稀释到 10%。而星点密度是**逐格**比对的：
     * 旋臂、核球、盘缘各自的星数不同，镜像会把它们整体错位，
     * 相关系数掉得比均值明显（实测值见测试输出）。
     *
     * @param centers 每颗星在模型空间的 (X, Y)（米）
     * @param plate 底盘贴片
     * @return −1–1 的相关系数；样本不足时返回 0
     */
    private fun pearsonAgainstPlate(centers: List<Pair<Float, Float>>, plate: GalaxyPlate): Double {
        val halfSize = (DISK_RADIUS_M * DEFAULT_PLATE_MARGIN_RATIO).toFloat()
        val bins = IntArray(CORRELATION_BINS_PER_SIDE * CORRELATION_BINS_PER_SIDE)
        for ((modelX, modelY) in centers) {
            val u = 0.5f + modelX / (2f * halfSize)
            val v = 0.5f - modelY / (2f * halfSize)
            if (u !in 0f..1f || v !in 0f..1f) continue
            val binColumn = (u * CORRELATION_BINS_PER_SIDE).toInt().coerceIn(0, CORRELATION_BINS_PER_SIDE - 1)
            val binRow = (v * CORRELATION_BINS_PER_SIDE).toInt().coerceIn(0, CORRELATION_BINS_PER_SIDE - 1)
            bins[binRow * CORRELATION_BINS_PER_SIDE + binColumn]++
        }
        // 亮度也用同一套格子：把贴片按格子取平均，两边才是同一个空间尺度
        val luminance = DoubleArray(bins.size)
        for (binRow in 0 until CORRELATION_BINS_PER_SIDE) {
            for (binColumn in 0 until CORRELATION_BINS_PER_SIDE) {
                val columnStart = binColumn * plate.widthPx / CORRELATION_BINS_PER_SIDE
                val columnEnd = ((binColumn + 1) * plate.widthPx / CORRELATION_BINS_PER_SIDE).coerceAtLeast(columnStart + 1)
                val rowStart = binRow * plate.heightPx / CORRELATION_BINS_PER_SIDE
                val rowEnd = ((binRow + 1) * plate.heightPx / CORRELATION_BINS_PER_SIDE).coerceAtLeast(rowStart + 1)
                var sum = 0.0
                var count = 0
                for (row in rowStart until rowEnd) {
                    for (column in columnStart until columnEnd) {
                        val pixel = plate.argbAt(column, row)
                        sum += (((pixel shr 16) and 0xFF) + ((pixel shr 8) and 0xFF) + (pixel and 0xFF)) / 3.0
                        count++
                    }
                }
                luminance[binRow * CORRELATION_BINS_PER_SIDE + binColumn] = if (count == 0) 0.0 else sum / count
            }
        }
        // 只统计"有星或有光"的格：空白格同时是 0 和 0，会把相关系数虚高
        val xs = ArrayList<Double>()
        val ys = ArrayList<Double>()
        for (index in bins.indices) {
            if (bins[index] == 0 && luminance[index] < LUMINANCE_IGNORE_THRESHOLD) continue
            xs += bins[index].toDouble()
            ys += luminance[index]
        }
        if (xs.size < MINIMUM_SAMPLES_FOR_CORRELATION) return 0.0
        val meanX = xs.average()
        val meanY = ys.average()
        var covariance = 0.0
        var varianceX = 0.0
        var varianceY = 0.0
        for (index in xs.indices) {
            val dx = xs[index] - meanX
            val dy = ys[index] - meanY
            covariance += dx * dy
            varianceX += dx * dx
            varianceY += dy * dy
        }
        if (varianceX <= 0.0 || varianceY <= 0.0) return 0.0
        return covariance / kotlin.math.sqrt(varianceX * varianceY)
    }

    /**
     * 按生产公式把每颗星投到模型空间的 (X, Y)（米）。
     *
     * 与 [createGalaxyModelMeshModel] 里的三行完全一致 —— 这段刻意**抄一遍**而不是
     * 调生产代码：调生产代码就变成"自己验自己"，符号写错时两边一起错、测试照样绿。
     *
     * @param cloud 点云
     * @param signOfTiltX x 分量的符号：`-1` 是生产取法，`+1` 是镜像取法（对照组）
     * @return 每颗星的模型 X / Y（米）
     */
    private fun projectStarCenters(cloud: com.spacetraveler.galaxy.GalaxyCloud, signOfTiltX: Int): List<Pair<Float, Float>> {
        val sinTilt = TILT_AXIS_RATIO.coerceIn(0.02, 0.9998)
        val cosTilt = cos(asin(sinTilt))
        val metersPerKpc = DISK_RADIUS_M / cloud.diskRadiusKpc
        return cloud.stars.map { star ->
            val modelX = -star.zKpc
            val modelY = signOfTiltX * sinTilt * star.xKpc + cosTilt * star.yKpc
            ((modelX * metersPerKpc)).toFloat() to ((modelY * metersPerKpc)).toFloat()
        }
    }

    /**
     * 按生产公式投出的星点中心（从网格里取四边形中心，顺手验了网格顶点顺序）。
     *
     * 顶点是角落不是中心，所以取四边形的平均。
     */
    private fun meanLuminanceAtStarCenters(
        model: com.pico.spatial.core.ecs.resource.MeshModel,
        plate: GalaxyPlate,
    ): Double {
        val centers = ArrayList<Pair<Float, Float>>()
        // 前 4 个顶点是底盘，之后每颗星 4 个顶点
        val starCount = (model.positions.size - 4) / 4
        for (index in 0 until starCount) {
            val base = 4 + index * 4
            var x = 0f
            var y = 0f
            for (offset in 0 until 4) {
                x += model.positions[base + offset].x
                y += model.positions[base + offset].y
            }
            centers += (x / 4f) to (y / 4f)
        }
        return meanLuminanceAt(centers, plate)
    }

    /**
     * 一组模型空间 (X, Y) 上的平均亮度。
     *
     * 换算：`u = 0.5 + X / (2·halfSize)`、行 = `0.5 − Y / (2·halfSize)`。
     * 行号取 `−Y` 是因为 UV 的 v 轴向上、图片行号向下（见 `GalaxyModelAtlas.uvRectOf`）。
     */
    private fun meanLuminanceAt(
        centers: List<Pair<Float, Float>>,
        plate: GalaxyPlate,
        halfSize: Float = (DISK_RADIUS_M * DEFAULT_PLATE_MARGIN_RATIO).toFloat(),
    ): Double {        if (centers.isEmpty()) return 0.0
        var sum = 0.0
        var counted = 0
        for ((modelX, modelY) in centers) {
            val column = ((0.5f + modelX / (2f * halfSize)) * plate.widthPx).toInt()
            val row = ((0.5f - modelY / (2f * halfSize)) * plate.heightPx).toInt()
            if (column !in 0 until plate.widthPx || row !in 0 until plate.heightPx) continue
            val pixel = plate.argbAt(column, row)
            val red = (pixel shr 16) and 0xFF
            val green = (pixel shr 8) and 0xFF
            val blue = pixel and 0xFF
            sum += (red + green + blue) / 3.0
            counted++
        }
        return if (counted == 0) 0.0 else sum / counted
    }

    private companion object {
        /** 固定种子：换种子会让亮度均值上下浮动，测试阈值就得跟着改。 */
        const val SEED = 20261115L

        /** 底盘边长（像素）：JVM 上 96² 约 0.2 s。 */
        const val PLATE_SIZE_PX = 96

        /** 盘半径渲染尺寸（米）；只影响缩放，不影响投影方向。 */
        const val DISK_RADIUS_M = 3.0f

        /** 倾角：与探针、产品同一个值（约 63° 斜视）。 */
        const val TILT_AXIS_RATIO = 0.45

        /** 星点处平均亮度相对整图的最低倍数（实测见测试输出，留足噪声余量）。 */
        const val MINIMUM_CONTRAST = 1.5

        /**
         * 星点密度与底盘亮度的最低相关系数。
         *
         * 实测（2026-11-15，种子 20261115）：生产取法 **0.830**、
         * x 符号镜像 **0.737**。取 0.80 是为了**卡住镜像**，不是卡住噪声 ——
         * 阈值放到 0.7 时镜像取法也能通过，这条锁就白写了。
         */
        const val MINIMUM_PEARSON = 0.80

        /** 生产公式与镜像取法的相关系数最低差距（实测 0.093，留一半余量）。 */
        const val MIRRORED_PEARSON_GAP = 0.04

        /** 亮度低于它且没有星的格不参与相关统计（排除黑背景把 r 抬高）。 */
        const val LUMINANCE_IGNORE_THRESHOLD = 4.0

        /** 相关系数的最小样本格数：少于它时数字不可信。 */
        const val MINIMUM_SAMPLES_FOR_CORRELATION = 200

        /** 相关性比对用的格子边长数（32×32 = 1024 格，每边一格约 190 pc）。 */
        const val CORRELATION_BINS_PER_SIDE = 32

        /**
         * 相关性测试用的星数。
         *
         * 20 000 颗是让"每格十几颗"的量级：4000 颗时每格 0–1 颗，泊松噪声会把
         * 相关系数压到 0.5 附近，判据就抓不住符号错（第一次就是这么写的）。
         */
        const val DENSITY_STAR_COUNT = 20_000
    }
}

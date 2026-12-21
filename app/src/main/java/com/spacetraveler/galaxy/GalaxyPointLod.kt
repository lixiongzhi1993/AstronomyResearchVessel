package com.spacetraveler.galaxy

import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.hypot

/**
 * 星系点云的**分层与边缘合并**（跃迁原地放大的"不断填充新光点 + 边缘模糊"）。
 *
 * ## 为什么需要它
 *
 * 2026-12-11 需求：星系 / 星系团不再靠"靠近"做贴脸，而是在远处**原地放大**；
 * 放大过程中要**不断填充新的光点**，而边缘光点会随放大被甩到很远处，
 * 允许把它们**模糊化**以换性能。
 *
 * 两条都要在**建件之前**决定（建件后改网格 = `replaceWithMeshModel`，24 k 顶点 ≈ 276 ms）：
 *
 * | 需求 | 这里的做法 |
 * | --- | --- |
 * | 放大时填充新光点 | [splitIntoShells] 按光度把点云切成 2–3 层，适配层按放大倍率逐层放出 |
 * | 边缘光点模糊 + 降开销 | [mergeRim] 把盘缘外的点按"角向 × 径向"分格合并成少量大而软的团块 |
 *
 * ## 为什么按光度分层
 *
 * [GalaxyCloudBuilder] 已把星点按 `flux` 降序排好。第一层留下的一定是最亮的
 * （核球 / 亮臂 / HII），单看它就已经"是一颗星系"；后两层是暗星，放大时才放出。
 * 所以"先一个光点，再长出一颗星系"不是另一套数据，而是同一份点云的不同截断。
 *
 * ## 单位
 *
 * 全部是**星系盘坐标、kpc**（见 [GalaxyCloudStar]）；换算成米是适配层的事。
 * 本文件不 `import com.pico.spatial.*`，JVM 可测。
 */
object GalaxyPointLod {

    /** 默认层数：最亮一层 + 两层暗星。再多一层就要多一次 `createWithMeshModel`。 */
    const val DEFAULT_SHELL_COUNT: Int = 3

    /**
     * 原地放大倍率的**上限**（星点侧与着色器底盘侧共用同一个数）。
     *
     * 150° 全角需要约 11.45 倍。单位换算在限幅之后执行。
     *
     * **两处上限必须同值**（`GalaxyModelRig` 的星点层与 `GalaxyDiskShader` 的着色器盘）——
     * 不一致时星点云会浮在盘面之外（ADR-0022 的同一条纪律）。
     */
    const val MAX_IN_PLACE_SCALE: Float = 12f

    /**
     * 边缘合并的默认起点（相对盘半径）。
     *
     * 0.72：盘缘 28% 之外的点在放大后角距最大、也最不承担结构（结构由底盘贴片与内圈点云给），
     * 合并成团块后看不出"点变少了"。
     */
    const val DEFAULT_RIM_START_FRACTION: Double = 0.72

    /** 边缘合并的角向格数：96 格 × 8 环，单团块约 `0.04 R`，放大后是"一团软光"。 */
    const val DEFAULT_RIM_ANGULAR_BINS: Int = 96

    /** 边缘合并的径向格数（从 [DEFAULT_RIM_START_FRACTION] 到 1.0 等分）。 */
    const val DEFAULT_RIM_RADIAL_BINS: Int = 8

    /** 三层的截断权重（最亮 → 最暗，和为 1）。 */
    private val DEFAULT_SHELL_WEIGHTS = doubleArrayOf(0.45, 0.30, 0.25)

    /** 放大后舷窗只看得到盘心。加密同配方采样，按半径保留内部细节，外围仍走软团块。 */
    fun approachCloud(parameters: GalaxyParameters): GalaxyCloud {
        // 150° 时中心窗口只占盘面很小一块。提高内圈采样率，外围仅留 2/5 控制总数。
        val dense = GalaxyCloudBuilder.build(parameters, starCount = GalaxyCloudBuilder.DEFAULT_STAR_COUNT * 5 / 2)
        val radius = dense.diskRadiusKpc
        val stars = dense.stars.filterIndexed { index, star ->
            index % 5 < 2 || star.diskRadiusKpc() <= radius * 0.32
        }
        return dense.copy(stars = stars)
    }

    /**
     * 把一份点云按光度切成若干层（每层都是一份完整的 [GalaxyCloud]）。
     *
     * 截断按**排序后的名次**而不是阈值：同种子得到的点云逐位相同，
     * 名次切分因此可复现，不会因为浮点比较在边界上抖动。
     *
     * @param cloud 完整点云（星点必须已按 `flux` 降序，`GalaxyCloudBuilder` 的产物）
     * @param shellCount 层数（`<= 1` 时原样返回一层）
     * @return 从亮到暗的层；尘埃只放在**第一层**（它只服务底盘附近的低频形态）
     */
    fun splitIntoShells(
        cloud: GalaxyCloud,
        shellCount: Int = DEFAULT_SHELL_COUNT,
    ): List<GalaxyCloud> {
        if (shellCount <= 1 || cloud.stars.isEmpty()) return listOf(cloud)
        val weights = weightsFor(shellCount)
        val total = cloud.stars.size
        val shells = ArrayList<GalaxyCloud>(shellCount)
        var cursor = 0
        for (index in 0 until shellCount) {
            val take = if (index == shellCount - 1) {
                total - cursor
            } else {
                (total * weights[index]).toInt().coerceAtLeast(0)
            }
            val end = (cursor + take).coerceAtMost(total)
            val stars = if (end > cursor) cloud.stars.subList(cursor, end).toList() else emptyList()
            shells +=
                GalaxyCloud(
                    parameters = cloud.parameters,
                    stars = stars,
                    dust = if (index == 0) cloud.dust else emptyList(),
                )
            cursor = end
            if (cursor >= total) break
        }
        // 空层没有意义（建一件零顶点网格只会白掉一帧），直接丢掉
        return shells.filter { it.stars.isNotEmpty() }.ifEmpty { listOf(cloud) }
    }

    /**
     * 把盘缘外的星点合并成少量模糊团块。
     *
     * ## 合并规则
     *
     * - 盘半径以内（`< rimStartFraction × R`）的点**原样保留** —— 那里是结构与视差的主体；
     * - 盘缘外的点按 `(角向, 径向)` 分格：同一格内的点合成一颗「团块星」，
     *   `flux` 求和（总光通量守恒）、颜色按光度加权、位置取光度加权均值；
     * - 团块的 `radiusKpc` 取该格子的**解析半宽**（角向弧长与径向宽度），
     *   适配层据此把四边形放大成一片软光，而不是画成一颗粒子。
     *
     * ## 为什么用解析半宽而不是遍历成员
     *
     * 每格都要再遍历一遍成员才能求真实包围半径，代价与不合并差不多；
     * 格子的半宽由 `(2π/N × r, Δr)` 直接算出，偏差在一个格子之内，肉眼不可辨。
     *
     * @param cloud 点云（星点已按 `flux` 降序）
     * @param rimStartFraction 盘缘起点（相对盘半径，`0..1`）
     * @param angularBins 角向格数（必须 > 0）
     * @param radialBins 径向格数（必须 > 0）
     * @return 合并后的点云；参数退化时原样返回
     */
    fun mergeRim(
        cloud: GalaxyCloud,
        rimStartFraction: Double = DEFAULT_RIM_START_FRACTION,
        angularBins: Int = DEFAULT_RIM_ANGULAR_BINS,
        radialBins: Int = DEFAULT_RIM_RADIAL_BINS,
    ): GalaxyCloud {
        val diskRadiusKpc = cloud.diskRadiusKpc
        if (diskRadiusKpc <= 0.0 || cloud.stars.isEmpty()) return cloud
        if (angularBins <= 0 || radialBins <= 0) return cloud
        val start = rimStartFraction.coerceIn(0.0, 0.95)

        val core = ArrayList<GalaxyCloudStar>(cloud.stars.size)
        val cells = HashMap<Int, Cell>(angularBins * radialBins)
        for (star in cloud.stars) {
            val radial = star.diskRadiusKpc() / diskRadiusKpc
            // 没有光度的点并入团块会白白消失（它本来就看不见），原样留在核心里。
            if (radial < start || !(star.flux > 0.0)) {
                core += star
                continue
            }
            val key = cellKey(star, diskRadiusKpc, start, angularBins, radialBins)
            cells.getOrPut(key) { Cell() }.add(star)
        }
        if (cells.isEmpty()) return cloud

        val merged = ArrayList<GalaxyCloudStar>(cells.size)
        for ((_, cell) in cells) {
            merged += cell.toBlob(angularBins, radialBins, diskRadiusKpc, start)
        }
        val stars = (core + merged).sortedByDescending { it.flux }
        return GalaxyCloud(parameters = cloud.parameters, stars = stars, dust = cloud.dust)
    }

    /**
     * 一次合并里省下多少颗点（只给日志与测试用）。
     *
     * @return `合并前 - 合并后` 的星点数（不会为负）
     */
    fun mergedAwayCount(before: GalaxyCloud, after: GalaxyCloud): Int =
        (before.stars.size - after.stars.size).coerceAtLeast(0)

    /**
     * 第 [layerIndex] 层在填充进度 [fraction] 下的亮度系数（`0..1`）。
     *
     * ## 为什么要逐层淡入而不是"到阈值就整层亮起"
     *
     * 整层弹出在放大过程中是一眼可见的"点群闪一下"（尤其暗层有几千颗）。
     * 淡入让新光点像"逐渐被分辨出来"，正是需求里"不断填充新的光点"要的观感。
     *
     * ## 窗口怎么分
     *
     * 第 0 层恒定 1（它是最亮的结构，一直都在）。其余 `n-1` 层把 `(0, 1]` 等分，
     * 第 `i` 层在自己那一段 `[(i-1)/(n-1), i/(n-1)]` 里从 0 平滑升到 1，
     * 之后保持 1。**所有层的窗口都不重叠**：层数越多，填充越连续。
     *
     * @param fraction 填充进度（`0..1`；越界夹紧）
     * @param layerIndex 层号（`0` = 最亮那层）
     * @param layerCount 总层数（`<= 1` 时恒为 1）
     * @return 亮度系数（`0..1`）
     */
    fun layerRamp(fraction: Float, layerIndex: Int, layerCount: Int): Float {
        if (layerIndex <= 0 || layerCount <= 1) return 1f
        if (layerIndex >= layerCount) return 1f
        val fillLayers = layerCount - 1
        val slot = layerIndex - 1
        val progress = fraction.coerceIn(0f, 1f) * fillLayers - slot
        return smoothStep(progress.coerceIn(0f, 1f))
    }

    /** 近层从角径约 36° 开始接替整盘，星点始终沿同一径向向外运动。 */
    internal fun nearWeight(scale: Float): Float {
        // 整盘在约三倍时已铺满舷窗，细节应在这一刻接过一半亮度。
        val t = ((scale - 1f) / 6f).coerceIn(0f, 1f)
        return smoothStep(2f * t / (1f + t))
    }

    internal fun expansion(scale: Float, index: Int, detailIndex: Int): Float {
        val travel = ((scale - 1f) / 10.45f).coerceIn(0f, 1f)
        return when (index) {
            1 -> 1f + 0.025f * travel
            2 -> 1f + 0.055f * travel
            3 -> 1f + 0.10f * travel
            detailIndex -> 1f // 近层与全盘采样同一坐标，不能相对滑动。
            else -> 1f
        }
    }

    internal fun approachLight(scale: Float, index: Int, ramp: Float): Float {
        val near = nearWeight(scale)
        return ramp * when (index) {
            0 -> 1f - near
            1 -> 1f - 0.76f * near
            2 -> 1f - 0.22f * near
            else -> 1.12f
        }
    }

    private fun smoothStep(t: Float): Float = t * t * (3f - 2f * t)

    /** 层数 → 截断权重；层数不等于默认值时按等比分配。 */
    private fun weightsFor(shellCount: Int): DoubleArray {
        if (shellCount == DEFAULT_SHELL_WEIGHTS.size) return DEFAULT_SHELL_WEIGHTS
        val each = 1.0 / shellCount
        return DoubleArray(shellCount) { each }
    }

    /** 星点落在哪一个边缘格子（角向 × 径向）。 */
    private fun cellKey(
        star: GalaxyCloudStar,
        diskRadiusKpc: Double,
        start: Double,
        angularBins: Int,
        radialBins: Int,
    ): Int {
        val angle = atan2(star.zKpc, star.xKpc)
        val normalizedAngle = ((angle / (Math.PI * 2.0)) + 1.0) % 1.0
        val angularBin = (normalizedAngle * angularBins).toInt().coerceIn(0, angularBins - 1)
        val normalizedRadial = ((star.diskRadiusKpc() / diskRadiusKpc - start) / (1.0 - start))
            .coerceIn(0.0, 0.999999)
        val radialBin = (normalizedRadial * radialBins).toInt().coerceIn(0, radialBins - 1)
        return angularBin * radialBins + radialBin
    }

    /** 一个边缘格子的累加器（光度加权，保证合成后的颜色不被暗星带偏）。 */
    private class Cell {
        var fluxSum: Double = 0.0
        var red: Double = 0.0
        var green: Double = 0.0
        var blue: Double = 0.0
        var x: Double = 0.0
        var y: Double = 0.0
        var z: Double = 0.0
        var maxRadiusKpc: Double = 0.0

        /** 累加一颗星；调用方保证 `star.flux > 0`（无光度的点留在核心里）。 */
        fun add(star: GalaxyCloudStar) {
            fluxSum += star.flux
            x += star.xKpc * star.flux
            y += star.yKpc * star.flux
            z += star.zKpc * star.flux
            red += star.red * star.flux
            green += star.green * star.flux
            blue += star.blue * star.flux
            if (star.radiusKpc > maxRadiusKpc) maxRadiusKpc = star.radiusKpc
        }

        fun toBlob(
            angularBins: Int,
            radialBins: Int,
            diskRadiusKpc: Double,
            start: Double,
        ): GalaxyCloudStar {
            val weight = fluxSum
            val meanX = x / weight
            val meanY = y / weight
            val meanZ = z / weight
            val meanRadius = hypot(meanX, meanZ).coerceAtLeast(diskRadiusKpc * start)
            val angularHalfWidthKpc = Math.PI * meanRadius / angularBins
            val radialHalfWidthKpc =
                (1.0 - start) * diskRadiusKpc / radialBins * 0.5
            val analyticRadius = hypot(angularHalfWidthKpc, radialHalfWidthKpc)
            return GalaxyCloudStar(
                xKpc = meanX,
                yKpc = meanY,
                zKpc = meanZ,
                flux = fluxSum,
                red = red,
                green = green,
                blue = blue,
                radiusKpc = maxOf(maxRadiusKpc, analyticRadius),
            )
        }
    }
}

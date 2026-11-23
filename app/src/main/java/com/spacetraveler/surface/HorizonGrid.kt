package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3

/**
 * 烘焙地平线图之前的**纯计算**部分：什么时候该重烘、以及把一块圆形地表采成高程栅格。
 *
 * ## 为什么要单独拆出来
 *
 * `BakedHorizonShadowSource` 要造 `Bitmap` / `TextureResource`（平台 SDK，JVM 跑不了），
 * 但它真正容易错的两件事——**重烘判据**与**栅格的行列 → 世界方向映射**——都是纯函数。
 * 拆到这里之后，这两条能进 `:app:testDebugUnitTest`：
 *
 * | 错误形态 | 不拆出去会怎样 |
 * | --- | --- |
 * | 位移判据写反（小于阈值就重烘） | 主线程每帧烘一张 512²，帧率塌方，但它"看起来在工作" |
 * | 东/北轴用错一个 | 阴影整体镜像，画面"有理有据地错"，没有报错 |
 * | 行/列搞反 | 阴影旋转 90°，同样不报错 |
 *
 * ## 坐标与单位（踩错一次要查一天）
 *
 * - 输入方向是**天体坐标系单位向量**（天心为原点），不是 Stage 坐标。
 * - `eastBody` / `northBody` 是切平面里的两条正交单位轴，来自 [HorizonMapFrame]。
 * - 栅格下标 `index = y × resolution + x`：`x` 朝东、`y` 朝北，与 [HorizonMap] 的
 *   `texelIndex` 同一套约定（`u = east / SPAN + 0.5`）。
 */
object HorizonGrid {

    /**
     * 判断这一帧要不要重新烘焙。
     *
     * 三个触发条件（设计文档 §3）：换天体、首次、水平位移超过阈值。
     * **太阳位置变化不触发** —— 这正是 horizon map 存在的意义。
     *
     * @param lastCenterBodyM 上一次烘焙时的观察者位置（天体坐标系，米）；`null` = 还没烘过
     * @param lastBodySeed 上一次烘焙所对应的天体种子；`null` = 还没烘过
     * @param observerBodyM 这一帧的观察者位置（天体坐标系，米）
     * @param bodySeed 这一帧的天体种子
     * @param thresholdM 位移阈值（米），默认全跨的 1/8
     * @return `true` = 应该起一次烘焙
     */
    fun shouldRebake(
        lastCenterBodyM: DoubleVec3?,
        lastBodySeed: Long?,
        observerBodyM: DoubleVec3,
        bodySeed: Long,
        thresholdM: Double = HorizonMap.REGRID_DISPLACEMENT_M,
    ): Boolean {
        require(thresholdM > 0.0) { "位移阈值必须为正，收到 $thresholdM" }
        val lastCenter = lastCenterBodyM ?: return true
        if (lastBodySeed != bodySeed) return true
        // 用**弦长**而不是弧长：512 m 的位移在 3.4e6 m 半径上两者差 1e-5 m，不值得多一次三角
        return observerBodyM.distanceTo(lastCenter) >= thresholdM
    }

    /**
     * 把以 [centerDirection] 为中心的一块地表采成高程栅格。
     *
     * ## 映射
     *
     * 纹素 `(x, y)` 的**中心**相对图中心偏移：
     * `eastM = (x + 0.5 − resolution/2) × cellM`、`northM` 同理。
     *
     * 为什么用纹素中心而不是角点：着色器查图时 `u = east / SPAN + 0.5`，`u` 处对应
     * 纹素下标 `u × resolution − 0.5`（硬件双线性），所以纹素中心对应
     * `u = (i + 0.5) / resolution`。用角点会让整张图错半个纹素（4 m），
     * 表现为"阴影贴着山脚偏移一条"。
     *
     * 切平面偏移 → 方向用**心射投影**：`dir = normalize(up + east·(eastM/R) + north·(northM/R))`。
     * 2048 m 半跨在 3400 km 半径上的角度是 3.4e-4 rad，与球面弧长差 < 1 mm，
     * 不需要迭代反解。
     *
     * @param resolution 栅格边长（纹素数），必须与后续 [HorizonMap.bake] 的入参一致
     * @param cellM 纹素边长（米），必须等于 `SPAN_M / resolution`
     * @param bodyRadiusM 天体半径（米），把切平面偏移换算成方向
     * @param centerDirection 图中心方向（天体坐标系，**会被归一化**）
     * @param eastBody 图"东"轴（单位向量，天体坐标系）
     * @param northBody 图"北"轴（单位向量，天体坐标系）
     * @param heightAt 取某个方向的高程（米，相对海平面）。产品传 `TerrainHeightField::heightM`
     * @return 行优先高程栅格，长度 `resolution × resolution`
     */
    fun sampleHeightsM(
        resolution: Int,
        cellM: Double,
        bodyRadiusM: Double,
        centerDirection: DoubleVec3,
        eastBody: DoubleVec3,
        northBody: DoubleVec3,
        heightAt: (DoubleVec3) -> Double,
    ): FloatArray {
        val heights = FloatArray(requireResolution(resolution) * resolution)
        sampleRowsInto(
            heights = heights,
            resolution = resolution,
            rowStart = 0,
            rowEnd = resolution,
            cellM = cellM,
            bodyRadiusM = bodyRadiusM,
            centerDirection = centerDirection,
            eastBody = eastBody,
            northBody = northBody,
            heightAt = heightAt,
        )
        return heights
    }

    /**
     * 只采**行区间** `[rowStart, rowEnd)`，写进调用方给的 [heights]（行优先）。
     *
     * 存在的唯一理由是**并行**：`heightM` 在模拟器上一次约 60 µs，单线程 512² 要 17 s
     * （2026-11-19 实测 `HORIZON: 烘焙 … 用时=17277.4ms`），跨过 512 m 阈值时永远追不上。
     * 行与行之间互不依赖，按行切带交给多个线程即可，结果与单线程逐位相同。
     *
     * 调用方负责：`heights.size == resolution × resolution`、行区间不重叠、区间合法。
     * 这里仍做参数校验（便宜），但**不**做区间重叠检查（那是调用方的分工）。
     *
     * @param heights 写出目标（`index = y × resolution + x`），只写本区间覆盖的行
     * @param rowStart 起始行（含）
     * @param rowEnd 结束行（不含）
     * @return 本区间写入的行数，仅用于日志/断言
     */
    fun sampleRowsInto(
        heights: FloatArray,
        resolution: Int,
        rowStart: Int,
        rowEnd: Int,
        cellM: Double,
        bodyRadiusM: Double,
        centerDirection: DoubleVec3,
        eastBody: DoubleVec3,
        northBody: DoubleVec3,
        heightAt: (DoubleVec3) -> Double,
    ): Int {
        requireResolution(resolution)
        require(heights.size == resolution * resolution) {
            "高程栅格长度 ${heights.size} ≠ $resolution × $resolution"
        }
        require(rowStart in 0..resolution) { "起始行越界：$rowStart ∉ [0, $resolution]" }
        require(rowEnd in rowStart..resolution) { "结束行越界：$rowEnd ∉ [$rowStart, $resolution]" }
        require(cellM > 0.0 && cellM.isFinite()) { "纹素边长必须为正的有限值，收到 $cellM" }
        require(bodyRadiusM > 0.0 && bodyRadiusM.isFinite()) { "天体半径必须为正，收到 $bodyRadiusM" }
        val up = centerDirection.normalized()
        val half = resolution * 0.5
        val inverseRadius = 1.0 / bodyRadiusM
        for (y in rowStart until rowEnd) {
            val northScaled = (y + 0.5 - half) * cellM * inverseRadius
            for (x in 0 until resolution) {
                val eastScaled = (x + 0.5 - half) * cellM * inverseRadius
                val direction =
                    (up + eastBody * eastScaled + northBody * northScaled).normalized()
                heights[y * resolution + x] = heightAt(direction).toFloat()
            }
        }
        return rowEnd - rowStart
    }

    /** 栅格边长下限：1×1 无法算斜率，2 是 `bake` 的硬要求。 */
    private fun requireResolution(resolution: Int): Int {
        require(resolution >= 2) { "分辨率至少 2，收到 $resolution" }
        return resolution
    }
}

package com.spacetraveler.telescope

import com.spacetraveler.universe.ProceduralUniverse
import kotlin.math.PI
import kotlin.math.sqrt

/**
 * 星系内部的**行星系标记数**与"能不能逐个点选"的像素判据。
 *
 * ## 为什么是 64
 *
 * 判据不是"越多越像"，而是"在最小的那一档视场里还能不能分开点选"：
 * 像面 512 px / 30° ⇒ 17.07 px/deg；星系成员盘角半径固定 0.06°
 * （`ProceduralUniverse.GALAXY_MEMBER_ANGULAR_RADIUS_DEG`，改它 = 整个星系换脸）。
 *
 * | `F` | 盘直径 | 盘面积 | `n = 64` 平均间距 |
 * | --- | --- | --- | --- |
 * | 30° | 2.0 px | 3 px² | — |
 * | 3° | 20.5 px | 329 px² | — |
 * | 1° | 61.4 px | 2 965 px² | **6.81 px** |
 * | 0.3° | 204.8 px | 32 942 px² | — |
 *
 * `n = 128` 只剩 4.81 px（勉强），`n = 256` 3.40 px（糊）。所以取 **64**：
 * 1° 档（L3）刚好能逐个点选，且 `F` 变小让 64 个点自然散开，不跟着视场变。
 *
 * ## 追加式扩容
 *
 * `markersOf` **只取前 N 项**：`systemsOf(galaxy, count)` 前 5 项与默认值逐字段相同，
 * 所以把上限从 5 提到 64 不会让已有的 5 个行星系换位置、换名字
 * （`plans/2026-11-30-telescope-development-plan.md` §5.6.1 / S2）。
 */
object TelescopeSystemMarkers {

    /** 星系内展开的行星系标记数（**不是画质档**，是"可点选"的判据）。 */
    const val MARKER_LIMIT: Int = 64

    /** 像面圆盘边长（像素）：与 `TelescopeObservation.IMAGE_DISK_PIXELS` 同源。 */
    const val IMAGE_DISK_PIXELS: Int = TelescopeObservation.IMAGE_DISK_PIXELS

    /** 基准视场（度）：与 `TelescopeObservation.BASE_FIELD_DEGREES` 同源。 */
    const val BASE_FIELD_DEGREES: Double = TelescopeObservation.BASE_FIELD_DEGREES

    /**
     * 可点选的最小平均间距（像素）。
     *
     * 6 px 是"圆点直径 + 一指宽"的经验下限：再密就点不准（方案 §5.6.1）。
     */
    const val MIN_SELECTABLE_SEPARATION_PX: Double = 6.0

    /**
     * 只读角半径常量（度）。**不调用** `ProceduralUniverse` 的任何生成函数：
     * 望远镜不许自己造宇宙（方案 §5.6），这里只取一个与星系摆位同源的常数。
     */
    val GALAXY_MEMBER_ANGULAR_RADIUS_DEGREES: Double = ProceduralUniverse.GALAXY_MEMBER_ANGULAR_RADIUS_DEG.toDouble()

    /**
     * 取前 [limit] 个标记（追加式扩容的唯一入口）。
     *
     * @param systems 该星系**已经建好**的行星系目标（调用方从 `WarpTargeting.childrenOf` 拿）
     * @param limit 标记上限（默认 [MARKER_LIMIT]；测试可传 5 验证"前 5 项不变"）
     */
    fun <T> markersOf(systems: List<T>, limit: Int = MARKER_LIMIT): List<T> {
        if (limit <= 0) return emptyList()
        return if (systems.size <= limit) systems else systems.subList(0, limit).toList()
    }

    /**
     * 成员盘在像面上的直径（像素）。
     *
     * `盘直径 = 2 · 角半径 · (30 / F) · (512 / 30)`，化简为 `2 · 角半径 · 512 / F`。
     *
     * @param fieldDegrees 视场全角（度，`0.01..30`）
     */
    fun discDiameterPx(fieldDegrees: Double): Double {
        require(fieldDegrees.isFinite() && fieldDegrees > 0.0) { "视场必须为正，收到 $fieldDegrees" }
        return 2.0 * GALAXY_MEMBER_ANGULAR_RADIUS_DEGREES * IMAGE_DISK_PIXELS / fieldDegrees
    }

    /**
     * 在盘内均匀放 [count] 个点时的**平均间距**（像素）。
     *
     * 盘面积 / 点数再开方。这是"能不能点选"的量化判据，不是布局算法
     * （实际摆位由 `SystemSkyLayout` 决定，本函数不参与）。
     *
     * @param fieldDegrees 视场全角（度）
     * @param count 标记数（默认 [MARKER_LIMIT]）
     */
    fun markerSeparationPx(fieldDegrees: Double, count: Int = MARKER_LIMIT): Double {
        require(count > 0) { "标记数必须为正，收到 $count" }
        val radiusPx = discDiameterPx(fieldDegrees) * 0.5
        val areaPx = PI * radiusPx * radiusPx
        return sqrt(areaPx / count)
    }

    /**
     * 这一档视场下 64 个标记是否还能逐个点选。
     *
     * @param fieldDegrees 视场全角（度）
     * @param count 标记数（默认 [MARKER_LIMIT]）
     */
    fun isSelectable(fieldDegrees: Double, count: Int = MARKER_LIMIT): Boolean =
        markerSeparationPx(fieldDegrees, count) >= MIN_SELECTABLE_SEPARATION_PX
}

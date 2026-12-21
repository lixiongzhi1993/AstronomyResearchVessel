package com.spacetraveler.window.shape

import kotlin.math.abs
import kotlin.math.hypot

/**
 * 平面上的点（也可当二维向量用），单位**米**。
 *
 * ## 坐标系
 *
 * 这里是**舷窗所在墙面的局部二维坐标**：`x` 沿墙面水平向右，`y` 沿墙面竖直向上。
 * **不是 Stage 坐标**（Stage 的原点在玩家脚下、Y 向上、−Z 向前）。
 * 两者之间只由 `PlaneFrame` 换算一次，二维几何里绝不出现世界坐标 ——
 * 这样并集、偏移、重心这些算法可以完全脱离 SDK 单测。
 */
data class Point2(val x: Float, val y: Float) {
    /** 向量加法。 */
    operator fun plus(other: Point2): Point2 = Point2(x + other.x, y + other.y)

    /** 向量减法（`this - other`）。 */
    operator fun minus(other: Point2): Point2 = Point2(x - other.x, y - other.y)

    /** 按标量缩放。 */
    operator fun times(scale: Float): Point2 = Point2(x * scale, y * scale)

    /** 到另一点的距离（米）。 */
    fun distanceTo(other: Point2): Float = hypot(x - other.x, y - other.y)

    /** 向量长度（米）。 */
    fun length(): Float = hypot(x, y)

    /**
     * 单位化。
     *
     * 零向量（长度 ≤ [GEOMETRY_EPSILON_M]）返回 `(0, 0)` 而不是抛异常：
     * 调用方在"两点重合"这种退化情况下应当自己判断，而不是让几何计算崩掉。
     */
    fun normalized(): Point2 {
        val length = length()
        return if (length <= GEOMETRY_EPSILON_M) Point2(0f, 0f) else Point2(x / length, y / length)
    }

    /** 逆时针旋转 90°（用于由边方向求法线）。 */
    fun rotatedLeft(): Point2 = Point2(-y, x)
}

/**
 * 几何容差（米）。
 *
 * 0.1 mm：远小于边框宽度（最小 40 mm）和栅格精度，又大于 float 在 1 m 量级的
 * 累积误差（约 1e-7 m），用来判断"两点是否重合""点是否落在边上"。
 */
const val GEOMETRY_EPSILON_M: Float = 1e-4f

/**
 * 二维叉积的 z 分量：`a × b = a.x·b.y − a.y·b.x`。
 *
 * > 0 表示 `b` 在 `a` 的逆时针侧；用于判断转向、平行，以及三角形有向面积的两倍。
 */
fun cross(a: Point2, b: Point2): Float = a.x * b.y - a.y * b.x

/** 以 [origin] 为起点，指向 [to] 与 [other] 的两条向量的叉积。 */
fun crossOf(origin: Point2, to: Point2, other: Point2): Float =
    cross(to - origin, other - origin)

/** 二维点积。 */
fun dot(a: Point2, b: Point2): Float = a.x * b.x + a.y * b.y

/**
 * 多边形的**有向**面积（米²）。
 *
 * 逆时针为正、顺时针为负。并集算法用它区分外轮廓（正）与孔洞（负）。
 */
fun signedArea(polygon: List<Point2>): Float {
    if (polygon.size < 3) return 0f
    var doubledArea = 0f
    for (index in polygon.indices) {
        val current = polygon[index]
        val next = polygon[(index + 1) % polygon.size]
        doubledArea += current.x * next.y - next.x * current.y
    }
    return doubledArea * 0.5f
}

/** 多边形的面积（米²，恒为非负）。 */
fun polygonArea(polygon: List<Point2>): Float = abs(signedArea(polygon))

/** 多边形周长（米）。 */
fun polygonPerimeter(polygon: List<Point2>): Float {
    if (polygon.size < 2) return 0f
    var total = 0f
    for (index in polygon.indices) {
        total += polygon[index].distanceTo(polygon[(index + 1) % polygon.size])
    }
    return total
}

/**
 * 多边形的**面积重心**（米，平面局部坐标）。
 *
 * 这是舷窗的吸附点，也是"重心是否还在墙面上"的判定点（ADR-0006 D10/D11）。
 * 退化多边形（面积≈0）时退化为顶点平均，避免除零。
 */
fun polygonCentroid(polygon: List<Point2>): Point2 {
    if (polygon.isEmpty()) return Point2(0f, 0f)
    if (polygon.size < 3) return averageOf(polygon)

    var doubledArea = 0f
    var weightedX = 0f
    var weightedY = 0f
    for (index in polygon.indices) {
        val current = polygon[index]
        val next = polygon[(index + 1) % polygon.size]
        val product = current.x * next.y - next.x * current.y
        doubledArea += product
        weightedX += (current.x + next.x) * product
        weightedY += (current.y + next.y) * product
    }
    if (abs(doubledArea) <= DEGENERATE_DOUBLED_AREA_M2) return averageOf(polygon)
    // 标准公式：C = 1/(6A) · Σ((xi+xi+1)·cross, (yi+yi+1)·cross)，而 A = doubledArea/2
    val divisor = 3f * doubledArea
    return Point2(weightedX / divisor, weightedY / divisor)
}

/** 顶点算术平均：退化多边形求重心时的兜底。 */
private fun averageOf(polygon: List<Point2>): Point2 {
    var sumX = 0f
    var sumY = 0f
    for (point in polygon) {
        sumX += point.x
        sumY += point.y
    }
    return Point2(sumX / polygon.size, sumY / polygon.size)
}

/**
 * 保证顶点顺序为逆时针。
 *
 * 本项目所有几何算法的输入都要求逆时针（外法线、三角形朝向都依赖它），
 * 调用方（玩家点选、图元生成）不保证顺序，所以在入口统一一次。
 */
fun ensureCounterClockwise(polygon: List<Point2>): List<Point2> =
    if (signedArea(polygon) < 0f) polygon.reversed() else polygon

/**
 * 去掉重合点与共线点。
 *
 * 为什么要做：并集与偏移会把边切成很多短段，共线点会累积到几百个，
 * 既拖慢三角形的耳切，也让边框带产生退化的零面积三角形。
 *
 * @param epsilonM 判断重合/共线的容差（米）
 */
fun simplifyPolygon(
    polygon: List<Point2>,
    epsilonM: Float = GEOMETRY_EPSILON_M,
): List<Point2> {
    if (polygon.size < 3) return polygon

    val deduped = ArrayList<Point2>(polygon.size)
    for (point in polygon) {
        if (deduped.isEmpty() || deduped.last().distanceTo(point) > epsilonM) deduped += point
    }
    // 首尾重合时去掉尾部，避免最后一条边长度为零
    while (deduped.size > 2 && deduped.first().distanceTo(deduped.last()) <= epsilonM) {
        deduped.removeAt(deduped.size - 1)
    }
    if (deduped.size < 3) return deduped

    val withoutCollinear = ArrayList<Point2>(deduped.size)
    for (index in deduped.indices) {
        val previous = deduped[(index - 1 + deduped.size) % deduped.size]
        val current = deduped[index]
        val next = deduped[(index + 1) % deduped.size]
        // 共线判据：两条相邻边方向的叉积接近 0。乘上边长归一化，避免短边被误删
        val previousLength = current.distanceTo(previous)
        val nextLength = next.distanceTo(current)
        val sine = if (previousLength > epsilonM && nextLength > epsilonM) {
            cross(current - previous, next - current) / (previousLength * nextLength)
        } else {
            0f
        }
        if (abs(sine) <= COLLINEAR_SINE_EPSILON) continue
        withoutCollinear += current
    }
    return if (withoutCollinear.size >= 3) withoutCollinear else deduped
}

/** 共线判定用的正弦阈值：0.5° 以内的顶点视为共线，可以删。 */
private const val COLLINEAR_SINE_EPSILON = 0.0087f

/**
 * 重心公式的退化判据（米²，注意比的是"双倍面积"）。
 *
 * 1e-9：正常舷窗的最小面积约 0.03 m²（双倍 0.06），相差 7 个数量级；
 * 只有真正退化（所有顶点共线、重合）才会命中，此时退回顶点平均。
 */
private const val DEGENERATE_DOUBLED_AREA_M2 = 1e-9f

/**
 * 点到线段的最短距离（米）。
 *
 * @param point 待判断的点
 * @param start 线段起点
 * @param end 线段终点
 */
fun distancePointToSegment(point: Point2, start: Point2, end: Point2): Float {
    val direction = end - start
    val lengthSquared = dot(direction, direction)
    if (lengthSquared <= GEOMETRY_EPSILON_M * GEOMETRY_EPSILON_M) return point.distanceTo(start)
    val projection = (dot(point - start, direction) / lengthSquared).coerceIn(0f, 1f)
    return point.distanceTo(start + direction * projection)
}

/**
 * 点是否落在多边形**内部或边界上**。
 *
 * 并集的"这条边是否在别的图形里面"用的是这个判定。**边界算内部**是刻意的：
 * 两个图形共用一段边时，那段边属于并集内部，应当丢掉，否则并集轮廓会出现内部裂缝。
 *
 * @param epsilonM 边界的判定容差（米）
 */
fun pointInPolygonOrOnBoundary(
    point: Point2,
    polygon: List<Point2>,
    epsilonM: Float = GEOMETRY_EPSILON_M,
): Boolean {
    if (polygon.size < 3) return false
    var inside = false
    var previousIndex = polygon.size - 1
    for (index in polygon.indices) {
        val start = polygon[previousIndex]
        val end = polygon[index]
        if (distancePointToSegment(point, start, end) <= epsilonM) return true
        // 射线法：从点向右发一条水平射线，统计与边的交点数
        val crossesHorizontally = (start.y > point.y) != (end.y > point.y)
        if (crossesHorizontally) {
            val intersectionX = start.x + (point.y - start.y) * (end.x - start.x) / (end.y - start.y)
            if (point.x < intersectionX) inside = !inside
        }
        previousIndex = index
    }
    return inside
}

/**
 * 点是否落在多边形**内部**（边界**不算**内部）。
 *
 * 与 [pointInPolygonOrOnBoundary] 相对：后者把边界算作"在内部"，用来判断"这条边被别的
 * 图形盖住"；本函数用来判断"这个采样点确实陷在图形里"，共边、共顶点这类浮点敏感的情形
 * 一律不算内部 —— 并集靠这个区分"被盖住"与"只是贴着"。
 *
 * @param point 待判断的点（米）
 * @param polygon 多边形（米，简单多边形）
 * @param epsilonM 边界判定容差（米）：点到任一条边的距离 ≤ 它就算"在边界上"
 * @return 严格在内部时 true
 */
fun pointStrictlyInsidePolygon(
    point: Point2,
    polygon: List<Point2>,
    epsilonM: Float = GEOMETRY_EPSILON_M,
): Boolean {
    if (polygon.size < 3) return false
    var inside = false
    var previousIndex = polygon.size - 1
    for (index in polygon.indices) {
        val start = polygon[previousIndex]
        val end = polygon[index]
        if (distancePointToSegment(point, start, end) <= epsilonM) return false
        val crossesHorizontally = (start.y > point.y) != (end.y > point.y)
        if (crossesHorizontally) {
            val intersectionX = start.x + (point.y - start.y) * (end.x - start.x) / (end.y - start.y)
            if (point.x < intersectionX) inside = !inside
        }
        previousIndex = index
    }
    return inside
}

/** 把 [value] 夹进 `[lowerBound, upperBound]`；区间写反时返回下界（防御性）。 */
fun clampFloat(value: Float, lowerBound: Float, upperBound: Float): Float =
    if (lowerBound > upperBound) lowerBound else value.coerceIn(lowerBound, upperBound)

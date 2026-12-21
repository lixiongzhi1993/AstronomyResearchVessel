package com.spacetraveler.window.shape

import kotlin.math.abs

/**
 * 点集的**严格凸包**（逆时针，不含共线点），单位米，平面局部坐标。
 *
 * ## 为什么是凸包（ADR-0006 D3）
 *
 * 负责人定的规则是「任意点数取最外层的点连线，被围在图形内的点自动消失」。
 * 严格凸包正好是这句话的数学形式：内部点被丢弃，共线点（在边的中间）也被丢弃。
 *
 * ## 为什么这对整个系统是好事
 *
 * 三类图元（正多边形、圆/椭圆、凸包）因此**全部是凸的**：
 * - 不存在自交轮廓，不需要处理"凹多边形三角化失败"；
 * - 并集的边分类（中点是否落在别的图形内）不会遇到轮廓自身交叉的退化情况；
 * - 边框等宽偏移只需要处理"凸顶点加圆弧"，凹顶点由相邻边的外扩矩形自然覆盖。
 *
 * @param points 原始点集（任意顺序、可重复、可共线）
 * @param epsilonM 判断重合与共线的容差（米）
 * @return 逆时针凸包；有效点少于 3 个时返回空列表（调用方据此拒绝成型）
 */
fun convexHull(points: List<Point2>, epsilonM: Float = GEOMETRY_EPSILON_M): List<Point2> {
    // 先按坐标排序并去重：Andrew 单调链要求有序，重复点会让叉积判据退化
    val sorted = ArrayList<Point2>(points.size)
    for (point in points.sortedWith(compareBy({ it.x }, { it.y }))) {
        if (sorted.isEmpty() || sorted.last().distanceTo(point) > epsilonM) sorted += point
    }
    if (sorted.size < 3) return emptyList()

    val lower = ArrayList<Point2>()
    for (point in sorted) {
        // 非左转（含共线）就弹出：保证凸包顶点严格外凸
        while (lower.size >= 2 && crossOf(lower[lower.size - 2], lower.last(), point) <= COLLINEAR_CROSS_EPSILON) {
            lower.removeAt(lower.size - 1)
        }
        lower += point
    }

    val upper = ArrayList<Point2>()
    for (index in sorted.indices.reversed()) {
        val point = sorted[index]
        while (upper.size >= 2 && crossOf(upper[upper.size - 2], upper.last(), point) <= COLLINEAR_CROSS_EPSILON) {
            upper.removeAt(upper.size - 1)
        }
        upper += point
    }

    // 两条链的首尾各重复一个点，去掉后再拼成闭合环
    val hull = ArrayList<Point2>(lower.size + upper.size - 2)
    hull += lower.dropLast(1)
    hull += upper.dropLast(1)
    if (hull.size < 3) return emptyList()
    if (abs(signedArea(hull)) <= epsilonM) return emptyList()
    return ensureCounterClockwise(hull)
}

/**
 * 凸包判据用的叉积阈值（米²）。
 *
 * 取 1e-6：对 1 m 边长的两条边，相当于允许 1 微米的偏移，
 * 足以吸收 float 误差，又不会把"几乎共线但确实是顶点"的点误删。
 */
private const val COLLINEAR_CROSS_EPSILON = 1e-6f

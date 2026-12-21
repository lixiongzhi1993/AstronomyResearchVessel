package com.spacetraveler.window.shape

/**
 * 用**耳切法**把简单多边形拆成三角形（平面局部坐标，米）。
 *
 * ## 用途
 *
 * 舷窗窗面（Portal 的 mesh）需要一块"这个形状的薄片"，而平台只接受三角形网格
 * （`MeshModel(triangleIndices)`）。窗面区域 = 并集轮廓，本身就是简单多边形
 * （可能凹、但没有孔洞——孔洞已按填实处理），所以耳切够了。
 *
 * ## 前提
 *
 * - 输入是简单多边形（不自交）；顺时针或逆时针都可以，内部会统一成逆时针；
 * - 有相邻重合点或共线点时结果仍然可用，但会产生退化三角形，建议先 [simplifyPolygon]。
 *
 * ## 失败行为
 *
 * 遇到自交或数值退化导致找不到耳朵时**提前返回已得到的三角形**，不抛异常：
 * 少几块三角形表现为窗面上一个小缺口，比整个舷窗消失或崩掉好排查。
 *
 * @return 三角形列表（顶点是平面坐标，不是索引；调用方自行合并重复顶点）
 */
fun triangulateSimplePolygon(polygon: List<Point2>): List<PlaneTriangle> {
    val ring = ensureCounterClockwise(simplifyPolygon(polygon))
    if (ring.size < 3) return emptyList()
    if (ring.size == 3) return listOf(PlaneTriangle(ring[0], ring[1], ring[2]))

    val remaining = ring.indices.toMutableList()
    val triangles = ArrayList<PlaneTriangle>(ring.size - 2)
    var guard = 0
    // 每轮至少消掉一个顶点，理论上最多 ring.size - 3 轮；guard 只防数值退化导致的死循环
    while (remaining.size > 3 && guard++ <= ring.size * 2) {
        var earFound = false
        for (position in remaining.indices) {
            val previousIndex = remaining[(position - 1 + remaining.size) % remaining.size]
            val currentIndex = remaining[position]
            val nextIndex = remaining[(position + 1) % remaining.size]
            val previousPoint = ring[previousIndex]
            val currentPoint = ring[currentIndex]
            val nextPoint = ring[nextIndex]

            // 凹顶点不能当耳尖：叉积 <= 0 说明它在内部，切下来会产生负面积三角形
            if (cross(currentPoint - previousPoint, nextPoint - currentPoint) <= 0f) continue
            if (containsOtherVertex(ring, remaining, previousPoint, currentPoint, nextPoint, previousIndex, currentIndex, nextIndex)) continue

            triangles += PlaneTriangle(previousPoint, currentPoint, nextPoint)
            remaining.removeAt(position)
            earFound = true
            break
        }
        if (!earFound) break
    }
    if (remaining.size == 3) {
        triangles += PlaneTriangle(ring[remaining[0]], ring[remaining[1]], ring[remaining[2]])
    }
    return triangles
}

/**
 * 三角形（[first]→[second]→[third]）内部或边上是否还有别的顶点。
 *
 * 有的话这个"耳朵"会切到别的顶点，不能切。
 */
private fun containsOtherVertex(
    ring: List<Point2>,
    remaining: List<Int>,
    first: Point2,
    second: Point2,
    third: Point2,
    firstIndex: Int,
    secondIndex: Int,
    thirdIndex: Int,
): Boolean {
    for (vertexIndex in remaining) {
        if (vertexIndex == firstIndex || vertexIndex == secondIndex || vertexIndex == thirdIndex) continue
        if (pointInTriangle(ring[vertexIndex], first, second, third)) return true
    }
    return false
}

/**
 * 点是否落在三角形内部或边上（含边界，保守判定）。
 *
 * 含边界是刻意的：宁可认为"切不了"多找一轮，也不要切出一个压在顶点上的退化三角形。
 */
private fun pointInTriangle(point: Point2, first: Point2, second: Point2, third: Point2): Boolean {
    val firstCross = cross(second - first, point - first)
    val secondCross = cross(third - second, point - second)
    val thirdCross = cross(first - third, point - third)
    val allNonNegative = firstCross >= -TRIANGLE_EPSILON && secondCross >= -TRIANGLE_EPSILON && thirdCross >= -TRIANGLE_EPSILON
    val allNonPositive = firstCross <= TRIANGLE_EPSILON && secondCross <= TRIANGLE_EPSILON && thirdCross <= TRIANGLE_EPSILON
    return allNonNegative || allNonPositive
}

/**
 * 三角形顶点判定容差（米²）。
 *
 * 1e-8：比耳切过程中可能出现的 float 噪声（约 1e-7 m² 量级）小一个数量级，
 * 既不会把真正的内部点漏掉，也不会把边界上的点误判成内部点导致找不到耳朵。
 */
private const val TRIANGLE_EPSILON = 1e-8f

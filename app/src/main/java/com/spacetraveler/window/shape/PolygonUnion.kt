package com.spacetraveler.window.shape

import kotlin.math.abs
import kotlin.math.atan2

/*
 * 算法来源与许可（algorithm-provenance.mdc 第 3 节留痕要求）
 *
 * - 算法名称：多边形并集（边分类 + 打断 + 焊接 + 最右转拼接），本项目自研实现
 * - 来源档位：档 0「自研」。思路为公开的平面布尔运算常规做法（见下方 unionPolygons 的
 *   KDoc 五步说明），**没有**移植任何第三方库代码，也没有参考任何商业软件的实现
 * - 许可证：随本项目代码
 * - 落地日期：2026-10-31
 * - 参数表：容差 GEOMETRY_EPSILON_M（见文件末尾），所有阈值集中在那里，可调可复现
 */

/**
 * 一组多边形做完并集后的结果。
 *
 * ## 环的符号约定
 *
 * 每个环自身是简单多边形，用**有向面积**区分性质：
 * - 正面积 = 并集的**外轮廓**（可以有多条，代表并集有多个互不相连的部分）；
 * - 负面积 = **孔洞**（被外轮廓完全围住、但不属于并集的区域）。
 *
 * 本项目对孔洞的处理是**填实**（只取外轮廓，丢弃孔洞），原因见 ADR-0006 §3.4：
 * 孔洞需要内边框，而当前边框生成只做外环等宽带；填实是可见且可解释的降级。
 */
data class UnionResult(
    /** 全部闭合环，顺序与拼接顺序一致。 */
    val loops: List<List<Point2>>,
) {
    /** 外轮廓（有向面积为正）。 */
    val outerLoops: List<List<Point2>>
        get() = loops.filter { signedArea(it) > AREA_EPSILON_M2 }

    /** 孔洞（有向面积为负）。 */
    val holeLoops: List<List<Point2>>
        get() = loops.filter { signedArea(it) < -AREA_EPSILON_M2 }

    /** 并集是否连通（只有一个外轮廓）。多个外轮廓时舷窗会被要求先拼成连通的一片。 */
    fun isSingleConnectedRegion(): Boolean = outerLoops.size == 1

    /** 并集总面积（米²）。孔洞已按"填实"处理，不扣减。 */
    fun totalAreaM2(): Float = outerLoops.fold(0f) { sum, loop -> sum + signedArea(loop) }

    /** 面积最大的外轮廓；并集为空时返回 null。 */
    fun largestOuterLoop(): List<Point2>? = outerLoops.maxByOrNull { signedArea(it) }
}

/**
 * 两个区域是否有**正面积**的公共部分（"重叠"，不含只贴边）。
 *
 * 判据用"面积和 > 并集面积"：并集已经有现成实现与单测，不必再写一套边相交代码。
 * 面积差小于 [AREA_EPSILON_M2] 视为只是相切（并集面积等于面积和）。
 *
 * @param first 第一个区域的外轮廓（逆时针或顺时针皆可，米）
 * @param second 第二个区域的外轮廓
 */
fun regionsOverlap(
    first: List<Point2>,
    second: List<Point2>,
    epsilonM: Float = GEOMETRY_EPSILON_M,
): Boolean {
    val firstArea = polygonArea(first)
    val secondArea = polygonArea(second)
    if (firstArea <= AREA_EPSILON_M2 || secondArea <= AREA_EPSILON_M2) return false
    val unionArea = unionPolygons(listOf(first, second), epsilonM).outerLoops
        .fold(0f) { sum, loop -> sum + signedArea(loop) }
    return firstArea + secondArea - unionArea > AREA_EPSILON_M2
}

/**
 * 求多个多边形的并集（平面局部坐标，单位米）。
 *
 * ## 算法（边分类 + 拼接）
 *
 * 1. 两两求边交点，在交点处把边打断成子段；
 * 2. 把子段端点按容差焊接成同一份坐标（否则拼接阶段会在"同一顶点、浮点不同"处断链）；
 * 3. 丢掉**中点严格落在某个环内部**的子段 —— 那说明它被别的图形盖住了，不是并集边界。
 *    贴边、共顶点一律不算内部，所以近相切的构型不会误判；
 * 4. 反向重复的两条子段一起丢：两个图形共用一段边时，两边的副本方向相反，
 *    那段边属于并集内部。方向相同的重复副本只保留一份；
 * 5. 从任一未使用的子段出发，在每个端点取**最右转**继续，直到回到起点，得到闭合环。
 *
 * ## 复杂度
 *
 * O(n²)，n 是总边数。本项目量级为几百（一个椭圆 96 段 + 若干多边形），
 * 每次编辑重算一次完全够用，不需要引入通用布尔运算库。
 *
 * ## 输入要求
 *
 * - 每个环是**简单多边形**（不自交），顺时针或逆时针都可以（内部会统一成逆时针）；
 * - 允许环与环重叠、相切、包含、共边；允许结果不连通。
 *
 * @param polygons 参与并集的环（米）
 * @param epsilonM 几何容差（米）
 * @return 并集的全部闭合环；输入不足两个有效环时原样返回
 */
fun unionPolygons(
    polygons: List<List<Point2>>,
    epsilonM: Float = GEOMETRY_EPSILON_M,
): UnionResult {
    val rings = polygons
        .map { ensureCounterClockwise(simplifyPolygon(it, epsilonM)) }
        .filter { it.size >= 3 && abs(signedArea(it)) > AREA_EPSILON_M2 }
    if (rings.isEmpty()) return UnionResult(emptyList())
    if (rings.size == 1) return UnionResult(listOf(rings[0]))

    // ── 1. 收集所有边，并在交点处打断 ──
    val sourceSegments = ArrayList<DirectedSegment>()
    rings.forEachIndexed { ringIndex, ring ->
        for (index in ring.indices) {
            sourceSegments += DirectedSegment(ringIndex, ring[index], ring[(index + 1) % ring.size])
        }
    }
    val splitParameters = Array(sourceSegments.size) { ArrayList<Pair<Float, Point2>>() }
    for (firstIndex in sourceSegments.indices) {
        for (secondIndex in firstIndex + 1 until sourceSegments.size) {
            val first = sourceSegments[firstIndex]
            val second = sourceSegments[secondIndex]
            if (first.ringIndex == second.ringIndex) continue
            when (val intersection = intersectSegments(first, second, epsilonM)) {
                is SegmentIntersection.AtPoint -> {
                    splitParameters[firstIndex] += intersection.parameterOnFirst to intersection.point
                    splitParameters[secondIndex] += intersection.parameterOnSecond to intersection.point
                }
                SegmentIntersection.Collinear -> {
                    collinearSplitParameters(first, second, epsilonM).forEach { (parameter, point) ->
                        splitParameters[firstIndex] += parameter to point
                    }
                    collinearSplitParameters(second, first, epsilonM).forEach { (parameter, point) ->
                        splitParameters[secondIndex] += parameter to point
                    }
                }
                null -> Unit
            }
        }
    }

    val subsegments = ArrayList<DirectedSegment>()
    for (segmentIndex in sourceSegments.indices) {
        val segment = sourceSegments[segmentIndex]
        val pieces = ArrayList<Point2>()
        pieces += segment.start
        for ((_, point) in splitParameters[segmentIndex].sortedBy { it.first }) {
            if (pieces.last().distanceTo(point) > epsilonM) pieces += point
        }
        if (pieces.last().distanceTo(segment.end) > epsilonM) pieces += segment.end
        for (index in 0 until pieces.size - 1) {
            if (pieces[index].distanceTo(pieces[index + 1]) <= epsilonM) continue
            subsegments += DirectedSegment(segment.ringIndex, pieces[index], pieces[index + 1])
        }
    }

    // ── 2. 端点焊接：同一点被不同边各算一次时，浮点结果会差几个微米 ──
    // 不焊接的话，拼接阶段会在这些"看起来同一点、量化后不同格"的端点上断链，
    // 表现是并集偶尔返回空轮廓（实测：六边形 + 八边形错位 16 mm 时必现）。
    val weldedSegments = weldSegmentEndpoints(subsegments, epsilonM)

    // ── 3. 丢掉被别的图形盖住的子段 ──
    // 判据只看"中点是否严格落在某个环内部"：共边、共顶点这类浮点敏感的情形一律不算内部，
    // 所以不会像"向右侧偏移固定距离采样"那样，在两条边几乎贴住时把真正的并集边界误判成内部。
    val candidateSegments = weldedSegments.filterNot { isCoveredByRings(it, rings, epsilonM) }

    // ── 4. 反向重复 = 并集内部：两个图形共用一段边时，两边的副本方向相反，两条都丢 ──
    val endpointPairs = candidateSegments.mapTo(HashSet()) { it.start to it.end }
    val uniqueSegments = LinkedHashMap<Pair<Point2, Point2>, DirectedSegment>()
    for (segment in candidateSegments.sortedBy { it.ringIndex }) {
        if ((segment.end to segment.start) in endpointPairs) continue
        uniqueSegments.putIfAbsent(segment.start to segment.end, segment)
    }

    // ── 5. 拼接成闭合环 ──
    return UnionResult(stitchLoops(uniqueSegments.values.toList(), epsilonM))
}

/**
 * 生成**边框带**的平面三角形（二维版本，不含厚度）。
 *
 * ## 做法（ADR-0006 §3.3）
 *
 * 与实体窗框共用同一份轮廓构造 [`buildBandOutline`]：逐条边出矩形，逐顶点补"角上的扇面"——
 * 凸顶点是半径 `bandWidthM` 的圆弧，凹顶点是两条偏移线的斜接点（超长时切角）。
 *
 * ## 绕向（2026-10-31 修）
 *
 * 早期的实现里矩形是**顺时针**、圆弧扇形是**逆时针**，而网格法线统一写成 `+z`。
 * 双面材质会把一部分三角形当背面并把法线翻过来，于是圆弧处的光照与直边不同 ——
 * 截图上的表现就是"边框在弧形转弯的地方出现断裂痕迹"。
 * 现在所有三角形都由 [`addPlanarTriangle`] 统一成逆时针，绕向与 `+z` 法线一致。
 *
 * ## 何时用
 *
 * 只用于**二维**用途：虚拟舷窗的轮廓细线、几何测试。真正的窗框走
 * [`buildPortholeSolid`]（有厚度、逐面法线）。
 *
 * @param outline 并集外轮廓（逆时针，米）
 * @param bandWidthM 边框宽度（米）
 * @return 平面三角形列表；轮廓无效时返回空列表
 */
fun buildFrameBandTriangles(
    outline: List<Point2>,
    bandWidthM: Float,
): List<PlaneTriangle> {
    val ring = ensureCounterClockwise(simplifyPolygon(outline))
    if (ring.size < 3 || bandWidthM <= 0f) return emptyList()
    return buildBandOutline(ring, bandWidthM).capTriangles
}

/**
 * 平面内的三角形（米，平面局部坐标）。
 *
 * **顶点顺序统一为逆时针**（法线 `+z`）：从 `buildFrameBandTriangles` 到实体窗框的环面，
 * 所有平面三角形都经过同一处绕向整理，双面材质不会把其中一部分当背面翻法线。
 */
data class PlaneTriangle(val first: Point2, val second: Point2, val third: Point2) {
    /** 三角形面积（米²，恒非负）。 */
    fun areaM2(): Float = abs(signedArea(listOf(first, second, third)))
}

// ─────────────────────────── 内部实现 ───────────────────────────

/**
 * 一条有向边。
 *
 * @param ringIndex 来源环的序号，用于"不要和自己所在的环求交"以及共边去重时优先保留小编号
 * @param start 起点（米）
 * @param end 终点（米）
 */
private class DirectedSegment(val ringIndex: Int, val start: Point2, val end: Point2)

/**
 * 把子段端点焊接成"同一点只有一份坐标"。
 *
 * ## 为什么必须焊
 *
 * 一个交点会被两条边各算一次：算在 A 边上的点严格落在 A 上，算在 B 边上的点严格落在 B 上，
 * 两者相差可达容差量级（实测：交于顶点附近时约 4e-5 m）。拼接阶段按坐标判断"是不是同一个
 * 顶点"，这种微小差异会让环在端点处断链 —— 表现为并集偶尔返回空轮廓（实测：六边形半径
 * 0.22 m 与八边形半径 0.16 m 错位 16 mm 时必现，也就是控制点拖到某一段时舷窗会整个消失）。
 *
 * 做法是最简单的网格哈希聚类：端点按 [epsilonM] 分桶，查 3×3 邻域找已存在的代表点，
 * 找到就复用代表点的坐标，找不到就自己当代表。总偏差不超过 [epsilonM]（0.1 mm），
 * 对 40 mm 起的舷窗边框完全不可见。
 *
 * @param segments 打断后的有向子段
 * @param epsilonM 焊接容差（米）
 * @return 端点已共用坐标的子段；焊完退化成零长度的子段被丢弃
 */
private fun weldSegmentEndpoints(
    segments: List<DirectedSegment>,
    epsilonM: Float,
): List<DirectedSegment> {
    val cellSize = epsilonM
    val buckets = HashMap<Pair<Int, Int>, MutableList<Point2>>()

    fun representativeOf(point: Point2): Point2 {
        val cellX = kotlin.math.floor(point.x / cellSize).toInt()
        val cellY = kotlin.math.floor(point.y / cellSize).toInt()
        for (offsetX in -1..1) {
            for (offsetY in -1..1) {
                val bucket = buckets[cellX + offsetX to cellY + offsetY] ?: continue
                for (candidate in bucket) {
                    if (candidate.distanceTo(point) <= epsilonM) return candidate
                }
            }
        }
        buckets.getOrPut(cellX to cellY) { ArrayList() } += point
        return point
    }

    val welded = ArrayList<DirectedSegment>(segments.size)
    for (segment in segments) {
        val start = representativeOf(segment.start)
        val end = representativeOf(segment.end)
        if (start.distanceTo(end) <= epsilonM) continue
        welded += DirectedSegment(segment.ringIndex, start, end)
    }
    return welded
}

/**
 * 面积判据（米²）。
 *
 * 1e-6 m² = 1 mm²：小于它的环视为退化（浮点噪声、共线残留），不参与并集结果。
 * 最小的合法舷窗（外接 0.2 m 的圆）面积约 0.03 m²，远大于这个阈值。
 */
private const val AREA_EPSILON_M2 = 1e-6f

/** 判断两条边是否平行用的正弦阈值：1e-6 弧度级，只排除数值上真正平行的情形。 */
private const val PARALLEL_SINE_EPSILON = 1e-6f

/** 交点参数允许的越界量：允许略微超出 [0,1]，再夹回来，避免端点处漏判。 */
private const val PARAMETER_TOLERANCE = 1e-5f

/** 共线判定的容差（米）：0.5 mm。 */
private const val COLLINEAR_TOLERANCE_M = 5e-4f

/** 两段边的交点结果。 */
private sealed interface SegmentIntersection {
    /** 交于一点（含端点相交）。 */
    data class AtPoint(
        val parameterOnFirst: Float,
        val parameterOnSecond: Float,
        val point: Point2,
    ) : SegmentIntersection

    /** 共线且重叠，需要按对方的端点切分。 */
    data object Collinear : SegmentIntersection
}

/** 求两段边的交点；平行不共线或不相交时返回 null。 */
private fun intersectSegments(
    first: DirectedSegment,
    second: DirectedSegment,
    epsilonM: Float,
): SegmentIntersection? {
    val firstDirection = first.end - first.start
    val secondDirection = second.end - second.start
    val firstLength = firstDirection.length()
    val secondLength = secondDirection.length()
    if (firstLength <= epsilonM || secondLength <= epsilonM) return null

    val denominator = cross(firstDirection, secondDirection)
    val sine = denominator / (firstLength * secondLength)
    val offset = second.start - first.start

    if (abs(sine) > PARALLEL_SINE_EPSILON) {
        val parameterOnFirst = cross(offset, secondDirection) / denominator
        val parameterOnSecond = cross(offset, firstDirection) / denominator
        if (parameterOnFirst < -PARAMETER_TOLERANCE || parameterOnFirst > 1f + PARAMETER_TOLERANCE) return null
        if (parameterOnSecond < -PARAMETER_TOLERANCE || parameterOnSecond > 1f + PARAMETER_TOLERANCE) return null
        val clampedFirst = parameterOnFirst.coerceIn(0f, 1f)
        val clampedSecond = parameterOnSecond.coerceIn(0f, 1f)
        return SegmentIntersection.AtPoint(
            parameterOnFirst = clampedFirst,
            parameterOnSecond = clampedSecond,
            point = first.start + firstDirection * clampedFirst,
        )
    }

    // 平行：只有共线才算重叠；点到直线的垂距超过容差就当作不相交
    val distanceToLine = abs(cross(offset, firstDirection)) / firstLength
    return if (distanceToLine <= COLLINEAR_TOLERANCE_M) SegmentIntersection.Collinear else null
}

/**
 * 共线重叠时，[other] 的端点落在 [base] 内部的位置参数。
 *
 * @return `(参数 t ∈ (0,1), base 上对应的点)` 列表
 */
private fun collinearSplitParameters(
    base: DirectedSegment,
    other: DirectedSegment,
    epsilonM: Float,
): List<Pair<Float, Point2>> {
    val direction = base.end - base.start
    val lengthSquared = dot(direction, direction)
    if (lengthSquared <= epsilonM * epsilonM) return emptyList()

    val result = ArrayList<Pair<Float, Point2>>(2)
    for (point in listOf(other.start, other.end)) {
        val parameter = dot(point - base.start, direction) / lengthSquared
        if (parameter <= PARAMETER_TOLERANCE || parameter >= 1f - PARAMETER_TOLERANCE) continue
        val onBase = base.start + direction * parameter
        if (onBase.distanceTo(point) <= COLLINEAR_TOLERANCE_M) result += parameter to point
    }
    return result
}

/**
 * 子段是否被某个环**盖住**（即属于并集内部）。
 *
 * 判据：子段中点**严格落在**某个环内部。[pointStrictlyInsidePolygon] 把"贴边、共顶点"
 * 一律算作**不在**内部，正是这个判定的关键：
 *
 * - 两个图形共边时，那段边的中点落在对方边界上 → 不算内部 → 保留，交给反向重复去消解；
 * - 两条边几乎贴住（近似相切）时，差距可以是几微米 → 仍然不算内部 → 保留。
 *
 * 早期的实现是"向右侧偏移 0.2 mm 采样，采样点落在任一环内就丢弃"。它在近相切构型下会
 * 误判：偏移量大于两条边的实际间隙，真正的并集边界被当成内部丢掉，轮廓因此断链、并集
 * 返回空（实测：六边形 r=0.22 与八边形 r=0.16 圆心距 0.196 m 时必现，也就是控制点
 * 拖到那一小段时舷窗整个消失）。改成中点严格内部判定后不再依赖任何偏移量。
 */
private fun isCoveredByRings(
    segment: DirectedSegment,
    rings: List<List<Point2>>,
    epsilonM: Float,
): Boolean {
    val middle = (segment.start + segment.end) * 0.5f
    return rings.any { ring -> pointStrictlyInsidePolygon(middle, ring, epsilonM) }
}

/**
 * 把有向子段拼接成闭合环。
 *
 * 在每个端点取**最右转**（转角最小的那个候选）继续走：
 * 这与"内侧恒在左"的方向约定一起，保证外轮廓逆时针、孔洞顺时针。
 */
private fun stitchLoops(
    segments: List<DirectedSegment>,
    epsilonM: Float,
): List<List<Point2>> {
    if (segments.isEmpty()) return emptyList()

    val outgoing = HashMap<Point2, MutableList<Int>>()
    segments.forEachIndexed { index, segment ->
        outgoing.getOrPut(segment.start) { ArrayList() } += index
    }

    val used = BooleanArray(segments.size)
    val loops = ArrayList<List<Point2>>()
    for (startIndex in segments.indices) {
        if (used[startIndex]) continue
        used[startIndex] = true

        val first = segments[startIndex]
        val startPoint = first.start
        val loop = ArrayList<Point2>()
        loop += startPoint

        var previousPoint = first.start
        var currentPoint = first.end
        var closed = false
        var guard = 0
        while (guard++ <= segments.size + 1) {
            if (currentPoint == startPoint) {
                closed = true
                break
            }
            loop += currentPoint
            val candidates = outgoing[currentPoint]?.filter { !used[it] } ?: emptyList()
            if (candidates.isEmpty()) break
            val chosen = chooseMostClockwise(previousPoint, currentPoint, candidates, segments)
            used[chosen] = true
            previousPoint = currentPoint
            currentPoint = segments[chosen].end
        }
        if (!closed) continue

        val cleaned = simplifyPolygon(loop, epsilonM)
        if (cleaned.size >= 3 && abs(signedArea(cleaned)) > AREA_EPSILON_M2) loops += cleaned
    }
    return loops
}

/** 在若干候选边里选出相对来向**最右转**的一条；转角相同时取下标最小的，保证结果可复现。 */
private fun chooseMostClockwise(
    previousPoint: Point2,
    currentPoint: Point2,
    candidates: List<Int>,
    segments: List<DirectedSegment>,
): Int {
    val incoming = currentPoint - previousPoint
    var bestIndex = candidates.first()
    var bestAngle = Float.MAX_VALUE
    for (candidate in candidates) {
        val outgoingDirection = segments[candidate].end - currentPoint
        val angle = atan2(cross(incoming, outgoingDirection), dot(incoming, outgoingDirection))
        if (angle < bestAngle) {
            bestAngle = angle
            bestIndex = candidate
        }
    }
    return bestIndex
}

/**
 * 从 [start] 指向 [end] 的边，其**向外**法线（逆时针环的内侧在左，所以外法线是方向右转 90°）。
 *
 * 供边框带与实体窗框共用：两边必须用同一份法线，否则环面与外壁会错位。
 *
 * @param start 边起点（米）
 * @param end 边终点（米）
 */
internal fun outwardNormal(start: Point2, end: Point2): Point2 {
    val direction = (end - start).normalized()
    return Point2(direction.y, -direction.x)
}

/**
 * 凸顶点处的圆弧采样：从 [fromNormal] 转到 [toNormal]（逆时针），半径 [radiusM]。
 *
 * 凸顶点处两条边的外法线夹角就是外角，圆弧把它们连起来，形成真实的等宽外沿。
 *
 * @return 含首尾的圆弧点串（世界/平面坐标，米）
 */
internal fun outwardArc(
    center: Point2,
    fromNormal: Point2,
    toNormal: Point2,
    radiusM: Float,
): List<Point2> {
    val startAngle = atan2(fromNormal.y, fromNormal.x)
    val endAngle = atan2(toNormal.y, toNormal.x)
    var sweep = endAngle - startAngle
    while (sweep < 0f) sweep += TWO_PI
    val stepCount = maxOf(2, kotlin.math.ceil(sweep / ARC_STEP_RAD).toInt())
    return List(stepCount + 1) { index ->
        val angle = startAngle + sweep * index / stepCount
        Point2(center.x + radiusM * kotlin.math.cos(angle), center.y + radiusM * kotlin.math.sin(angle))
    }
}

/** 圆弧每段的圆心角上限（弧度）：15°，与边框宽度 40–110 mm 下的视觉误差匹配。 */
private const val ARC_STEP_RAD = 0.2618f

/** 2π。 */
private const val TWO_PI = 6.2831855f

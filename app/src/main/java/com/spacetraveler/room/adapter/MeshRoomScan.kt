package com.spacetraveler.room.adapter

import android.util.Log
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.sense.mesh.MeshAnchor
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.toVec3
import com.spacetraveler.room.HorizontalKind
import com.spacetraveler.room.HorizontalSurface
import com.spacetraveler.room.RoomScan
import com.spacetraveler.room.WallPatch
import com.spacetraveler.room.WallPlane
import com.spacetraveler.room.admittedHorizontals
import com.spacetraveler.room.describe
import com.spacetraveler.room.floorReferenceYOf
import com.spacetraveler.room.merged
import com.spacetraveler.room.rejection
import com.spacetraveler.room.sampleTriangle
import com.spacetraveler.room.withWallFragments
import kotlin.math.abs

/**
 * 从 `sense` 的**空间网格**（[MeshAnchor]）里提取墙面，产出 [RoomScan]。
 *
 * ## 为什么用网格而不是平面
 *
 * 平面检测（`PlaneTrackingManager`）只给出"它认为是的平面"的语义块：
 * 模拟器的客厅场景给 57~97 块，混着 `BED` / `CHAIR` / `CURTAIN`，最大一块墙只有 2.13 × 1.69 m
 * 且被家具打断 —— 用它吸窗，窗位取决于模拟器的家具摆法，不可复现。
 *
 * 空间网格是**环境本身的三角面**：`MeshAnchor.vertices` + `indices` 就是那间屋子的几何。
 * 实测模拟器给 69 个锚点 / 68941 顶点 / 78388 三角形。
 *
 * ## 算法（四趟）
 *
 * 1. **锚点定性**：看**主导语义**挑出墙 / 门 / 窗，地板单独留作"这一间屋"的范围；
 *    柜子、灯、窗帘的竖直面在几何上和墙一样大，不靠语义分不出来。
 * 2. **顶点进 Stage 坐标**：`p = position + q.rotate(v × scale)`。
 *    `MeshAnchor` 的顶点是 anchor 局部坐标，直接用会整体偏移（场景还带约 160° 的 Y 旋转）。
 * 3. **按面法线聚类**：只留"竖着"的三角形（`|n.y| < [VERTICAL_NORMAL_MAX_Y]`），
 *    法线方向一致且平面偏移接近的归为一组。法线先做**规范化定向**
 *    （主轴分量为正），否则同一个平面的两片三角形因为绕序相反会被当成两组。
 * 4. **每组投影成矩形**：在 `(right = UP × n, up = UP)` 上取包围盒，
 *    面积 / 高度 / 宽度达标的才保留，最后交给 [RoomScan.merged] 合并相邻碎片。
 *
 * 用包围盒而不是多边形并集：舷窗只需判断"1.2 × 0.8 m 放不放得下"，
 * 包围盒会略微高估可用面积，但不会因为凹多边形算出奇怪的窗位（与 `fromSense` 同一取舍）。
 * 窗心位置另用**面积加权重心**，保证落在真有网格的地方（不会落进门洞空档）。
 *
 * ## 阈值是"够用"，不是"精确"
 *
 * 墙面判断只要区分"竖直的大面"和"家具侧面 / 天花 / 地面"，不需要毫米级精度。
 * 阈值全部提炼成下面带注释的常量，调的时候改常量，不要在多处写魔法数。
 */
fun RoomScan.Companion.fromMesh(
    anchors: List<MeshAnchor>, viewer: Vec3 = Vec3.ZERO, verbose: Boolean = true,
): RoomScan {
    val clusters = mutableListOf<WallCluster>()
    val floorRects = mutableListOf<FloorRect>()
    val horizontalCandidates = mutableListOf<HorizontalSurface>()
    var anchorCount = 0
    var skippedAnchors = 0
    var triangleCount = 0
    var verticalTriangleCount = 0

    for (anchor in anchors) {
        val transform = anchor.transform ?: continue
        val position = transform.position ?: continue
        val quaternion = transform.quaternion ?: continue
        val scale = transform.scale ?: Vector3.ONE
        val vertices = anchor.vertices ?: continue
        val indices = anchor.indices ?: continue

        anchorCount++
        // 顶点只转一次：一个 anchor 的三角形共享顶点，写在循环里会重复算 O(indices) 次。
        // 这里也是 SDK → 本项目类型的边界：转换后全部算法走 Vec3（见 `platform/VectorBridge.kt`）
        val localToStage =
            Array(vertices.size) { i ->
                val local = vertices[i]
                val scaled = Vector3(local.x * scale.x, local.y * scale.y, local.z * scale.z)
                position.plus(quaternion.rotateVector(scaled)).toVec3()
            }

        val dominant = anchor.dominantSemantic()
        // 地板 / 天花板先记下来：
        // - 地板界定"玩家所在的这一间屋"（见下面的 FloorRect.containingOrigin）；
        // - 两者都是可以装舷窗的承载面（上下的舷窗靠它们定位）。
        if (dominant == SEMANTIC_FLOOR || dominant == SEMANTIC_CEILING) {
            val kind = if (dominant == SEMANTIC_FLOOR) HorizontalKind.FLOOR else HorizontalKind.CEILING
            HorizontalSurface.of(kind, localToStage, "$dominant(mesh)")?.let(horizontalCandidates::add)
            if (kind == HorizontalKind.FLOOR) FloorRect.of(localToStage)?.let(floorRects::add)
            continue
        }

        // 语义过滤：网格锚点是**按物体**切的，柜子 / 灯 / 窗帘各自一块。
        // 只看几何的话，柜子侧面照样是"竖直大面"，会被当成墙 —— 舷窗就装到柜子上了。
        if (dominant !in STRUCTURAL_SEMANTICS) {
            skippedAnchors++
            continue
        }

        var i = 0
        while (i + 2 < indices.size) {
            val a = localToStage.getOrNull(indices[i])
            val b = localToStage.getOrNull(indices[i + 1])
            val c = localToStage.getOrNull(indices[i + 2])
            i += 3
            if (a == null || b == null || c == null) continue

            triangleCount++
            val normal = triangleNormal(a, b, c) ?: continue
            val area = triangleArea(a, b, c)
            if (area < MIN_TRIANGLE_AREA_M2) continue
            // 只收竖直面：地板 / 天花板 / 桌面的 |n.y| ≈ 1，会被这一步刷掉
            if (abs(normal.y) > VERTICAL_NORMAL_MAX_Y) continue
            verticalTriangleCount++

            val unitNormal = canonicalizeNormal(normal)
            val planeOffset = Vec3.dot(unitNormal, a)
            val cluster = clusters.firstOrNull { it.accepts(unitNormal, planeOffset, dominant) }
                ?: WallCluster(unitNormal, planeOffset).also { clusters += it }
            cluster.absorb(a, b, c, area, planeOffset, dominant)
        }
    }

    // 收敛到玩家所在的这一间屋：网格锚点覆盖整套房，不收敛会挑到隔壁房间的墙。
    val room = floorRects.firstOrNull { it.contains(viewer.x to viewer.z) }
    val walls = mutableListOf<WallPlane>()
    val fragments = mutableListOf<WallPlane>()
    for (cluster in clusters) {
        val main = cluster.isUsableWall()
        if (!main && !cluster.isWallFragment()) continue
        if (room != null && !room.contains(cluster.centerXZ())) continue
        (if (main) walls else fragments).add(cluster.toWallPlane(viewer))
    }
    walls.sortByDescending { it.halfWidth * it.halfHeight }

    // 地板 / 天花板各挑一块：优先包住玩家脚下原点的那块（同一间屋），否则取最大的。
    // 先过**准入**（缺口 #32）：桌面 / 床面被误标成 FLOOR 时比最低地板高出一截，
    // 会被 `HostSurfaceRules` 筛掉；没有被筛掉的就按原规则挑。
    val floorReferenceY = floorReferenceYOf(horizontalCandidates)
    if (verbose) horizontalCandidates.forEach { surface ->
        surface.rejection(floorReferenceY)?.let { rejection ->
            Log.i(TAG_MESH_SCAN, "MESH-SCAN: 不承载 ${surface.describe()} 原因=${rejection.describe()}")
        }
    }
    val admitted = admittedHorizontals(horizontalCandidates)
    val horizontalSurfaces =
        listOfNotNull(
            pickHorizontal(admitted, HorizontalKind.FLOOR, viewer),
            pickHorizontal(admitted, HorizontalKind.CEILING, viewer),
        )

    if (verbose) Log.i(
        TAG_MESH_SCAN,
        "MESH-SCAN: anchors=$anchorCount structural=${anchorCount - skippedAnchors} " +
            "triangles=$triangleCount vertical=$verticalTriangleCount " +
            "clusters=${clusters.size} walls=${walls.size} fragments=${fragments.size} " +
            "horizontal=${horizontalSurfaces.size} room=${room?.describe() ?: "unknown"}",
    )
    if (verbose) walls.forEach { Log.i(TAG_MESH_SCAN, "MESH-SCAN: ${it.describe()}") }
    if (verbose) horizontalSurfaces.forEach { Log.i(TAG_MESH_SCAN, "MESH-SCAN: ${it.describe()}") }

    return RoomScan(
            source = "sense://mesh-tracking",
            walls = walls,
            horizontalSurfaces = horizontalSurfaces,
        )
        .merged()
        .withWallFragments(fragments)
}

/**
 * 每个种类挑一块承载面。
 *
 * 判据是"包住玩家脚下那一点"：整套房可能有 2 块地板锚点（实测 `FLOOR=2`），
 * 只有玩家站着的那块才是本房间的地面；没有包住原点的就退回面积最大的一块。
 *
 * @param candidates 扫描期间收集到的全部水平面（同一面可能被切成多块）
 * @param kind 要挑的种类
 * @return 没有这一类承载面时返回 null（房间扫不到天花板是正常情况）
 */
private fun pickHorizontal(
    candidates: List<HorizontalSurface>,
    kind: HorizontalKind,
    viewer: Vec3,
): HorizontalSurface? {
    val ofKind = candidates.filter { it.kind == kind }
    if (ofKind.isEmpty()) return null
    return ofKind.firstOrNull { it.containsWorldXZ(viewer.x, viewer.z) }
        ?: ofKind.maxByOrNull { it.halfWidth * it.halfHeight }
}

/**
 * 一个共面三角形簇的累积器。
 *
 * ## 为什么用**固定参考平面**判定同簇
 *
 * 第一版拿"已有成员的平均偏移"作为判据，长墙上会**漂移**：每片三角形只要离均值 10 cm 内就被收进来，
 * 均值随之被拖动，于是一串本该属于不同平面的三角形能一路串下去。实测结果是算出一面
 * "平面几乎穿过玩家站立位置"的假墙 —— 窗被吸到玩家脸前 12 cm。
 *
 * 现在每条簇记住**第一个三角形的平面**（[referenceOffset]）作为锚，之后所有成员都必须离这个锚
 * 在 [PLANE_DISTANCE_TOLERANCE_M] 内，漂移上界就是这一个容差。
 *
 * ## 为什么记录连续区间而不是 min/max
 *
 * 一面 11 m 长的墙上可能隔着门洞、走廊。只记 min/max 会让窗心落到"包围盒里有、实际没网格"
 * 的空档。默认布局仍取最长连续墙段，手动吸附读取全部实测支撑点。
 *
 * ## 坐标
 *
 * `(normal, right, surfaceUp)` 构成正交基，`p = normal·d + right·u + surfaceUp·v`。
 * 三个轴与 `WallPlane` 的 `right` / `surfaceUp` 完全一致，所以算出的 u/v 可以直接复用。
 */
private class WallCluster(
    /** 规范化定向后的单位法线（主轴分量为正）。 */
    val normal: Vec3,
    /** 参考平面偏移：`n · p = referenceOffset`。**固定不变**，作为同簇锚点。 */
    private val referenceOffset: Float,
) {
    /** 水平方向，作为投影后的 u 轴。 */
    private val right: Vec3 = Vec3.cross(Vec3.UP, normal).normalized()

    /** 墙面内的向上方向，作为投影后的 v 轴（竖直面时等于 `UP`）。 */
    private val surfaceUp: Vec3 = Vec3.cross(normal, right).normalized()

    private var offsetSum: Float = referenceOffset
    private var triangleCount: Int = 1
    private var areaSum: Float = 0f
    private var vMin: Float = Float.MAX_VALUE
    private var vMax: Float = -Float.MAX_VALUE

    /**
     * 每个语义标签吃了多少个三角形（缺口 #32）。
     *
     * 门窗与可用墙皮分簇。同一可用簇内按多数票区分 WALL 和无标签网格。
     */
    private val semanticTriangleCounts = mutableMapOf<String, Int>()

    /** 每个三角形的 u/v 矩形（米）：`[uMin, uMax, vMin, vMax]`。用于合并连续段 + 覆盖率校验。 */
    private val triangleRects = mutableListOf<FloatArray>()
    private val points = linkedSetOf<Vec3>()

    /**
     * 同簇判据：法线夹角约 14° 内 + 离**参考平面**不超过 [PLANE_DISTANCE_TOLERANCE_M]。
     *
     * 与参考平面比而不是与均值比，所以误差不会累积。
     */
    fun accepts(otherNormal: Vec3, otherOffset: Float, semantic: String): Boolean =
        (semantic in EXCLUDED_SURFACES) == semanticTriangleCounts.keys.any { it in EXCLUDED_SURFACES } &&
            Vec3.dot(normal, otherNormal) > NORMAL_DOT_EPSILON &&
            abs(referenceOffset - otherOffset) < PLANE_DISTANCE_TOLERANCE_M

    /**
     * 把一个三角形的三个顶点并入竖直范围、u/v 矩形、面积与面积加权重心。
     *
     * @param semantics 这个三角形所属锚点的主导语义（`WALL` / `DOOR` / `UNKNOWN`…），
     *   用来算这面墙最终算什么语义（见 [semanticTriangleCounts]）
     */
    fun absorb(a: Vec3, b: Vec3, c: Vec3, area: Float, offset: Float, semantics: String) {
        offsetSum += offset
        triangleCount++
        areaSum += area
        if (semantics !in EXCLUDED_SURFACES) points.sampleTriangle(a, b, c)
        semanticTriangleCounts[semantics] = (semanticTriangleCounts[semantics] ?: 0) + 1

        val ua = Vec3.dot(right, a)
        val ub = Vec3.dot(right, b)
        val uc = Vec3.dot(right, c)
        val va = Vec3.dot(surfaceUp, a)
        val vb = Vec3.dot(surfaceUp, b)
        val vc = Vec3.dot(surfaceUp, c)

        triangleRects +=
            floatArrayOf(
                minOf(ua, ub, uc),
                maxOf(ua, ub, uc),
                minOf(va, vb, vc),
                maxOf(va, vb, vc),
            )

        vMin = minOf(vMin, va, vb, vc)
        vMax = maxOf(vMax, va, vb, vc)
    }

    private fun meanOffset(): Float = offsetSum / triangleCount

    /** 最长的一段连续墙面（米，`uMin to uMax`）；合并时允许 [U_INTERVAL_GAP_M] 的缝。 */
    private fun coveredSpan(): Pair<Float, Float>? {
        if (triangleRects.isEmpty()) return null
        val sorted = triangleRects.sortedBy { it[0] }
        var spanStart = sorted.first()[0]
        var spanEnd = sorted.first()[1]
        var bestStart = spanStart
        var bestEnd = spanEnd

        for (i in 1 until sorted.size) {
            val start = sorted[i][0]
            val end = sorted[i][1]
            if (start <= spanEnd + U_INTERVAL_GAP_M) {
                // 与当前段相接（或只隔一道窄缝）：并进来
                spanEnd = maxOf(spanEnd, end)
            } else {
                if (spanEnd - spanStart > bestEnd - bestStart) {
                    bestStart = spanStart
                    bestEnd = spanEnd
                }
                spanStart = start
                spanEnd = end
            }
        }
        if (spanEnd - spanStart > bestEnd - bestStart) {
            bestStart = spanStart
            bestEnd = spanEnd
        }
        return bestStart to bestEnd
    }

    /** 三角形 u/v 矩形，坐标相对给定中心，供 [WallPlane.patches] 使用。 */
    private fun patchesRelativeTo(centerU: Float, centerV: Float): List<WallPatch> =
        triangleRects.map { rect ->
            WallPatch(
                minU = rect[0] - centerU,
                maxU = rect[1] - centerU,
                minV = rect[2] - centerV,
                maxV = rect[3] - centerV,
            )
        }

    /** 优先沿用大墙坐标系，避免微小边条改变已有窗的平面标识。 */
    fun isWallFragment(): Boolean {
        if (points.size < 3) return false
        if (dominantSemantic() == "WALL") return true
        // 无标签大墙即使被缺口打断也保留，避免把小件家具单独当墙。
        return areaSum >= MIN_WALL_AREA_M2 && vMax - vMin >= MIN_WALL_HEIGHT_M &&
            triangleRects.maxOf { it[1] } - triangleRects.minOf { it[0] } >= MIN_WALL_WIDTH_M
    }

    fun isUsableWall(): Boolean {
        val span = coveredSpan() ?: return false
        return areaSum >= MIN_WALL_AREA_M2 &&
            (span.second - span.first) >= MIN_WALL_WIDTH_M &&
            (vMax - vMin) >= MIN_WALL_HEIGHT_M
    }

    /** 簇的中心点（米，Stage 坐标）：连续段的中点 + 竖直范围中点。 */
    private fun centerPoint(): Vec3 {
        val (spanStart, spanEnd) = coveredSpan() ?: (0f to 0f)
        val u = (spanStart + spanEnd) / 2f
        val v = (vMin + vMax) / 2f
        return normal.times(meanOffset()).plus(right.times(u)).plus(surfaceUp.times(v))
    }

    /** 这面墙占多数的语义标签（缺口 #32）；没有记录时回退 `WALL`。 */
    private fun dominantSemantic(): String =
        semanticTriangleCounts.maxByOrNull { it.value }?.key ?: "WALL"

    /**
     * 转成 [WallPlane]。
     *
     * 宽度取**连续段**，所以 `halfWidth` 不再包含包围盒里那些空档 ——
     * 窗心夹进 `±halfWidth` 时不会落到"墙皮不存在"的位置。
     *
     * 语义写的是**这面墙占多数的语义**（`WALL(mesh)` / `DOOR(mesh)` / `UNKNOWN(mesh)`…）：
     * `HostSurfaceRules` 靠它拒绝"门扇上装窗"，靠 `UNKNOWN` 承认模拟器那些无标签的承重面。
     */
    fun toWallPlane(viewer: Vec3): WallPlane {
        val (spanStart, spanEnd) = coveredSpan() ?: (0f to 0f)
        val baseCenter = centerPoint()
        val halfWidth = (spanEnd - spanStart) / 2f
        val halfHeight = (vMax - vMin) / 2f

        // 法线必须朝房间内侧：原点在玩家脚下，玩家一定在内侧（与 fromSense 同一判据）
        val toPlayer = viewer - baseCenter
        val flipped = Vec3.dot(normal, toPlayer) < 0f
        val inwardNormal = if (flipped) normal.times(-1f) else normal

        // 法线翻转时 WallPlane 的 right 也跟着翻转（cross(UP, -n) = -right），
        // 所以相对墙心的 u 要取反；surfaceUp = cross(n, right) 不受影响，v 不变。
        return WallPlane(
            center = baseCenter,
            normal = inwardNormal,
            halfWidth = halfWidth,
            halfHeight = halfHeight,
            semantics = "${dominantSemantic()}(mesh)",
            supportPoints = points.toList(),
            // 补丁坐标相对墙心：center 由 (meanOffset, uCenter, vCenter) 构成，
            // 所以 `dot(right, center)` / `dot(surfaceUp, center)` 就是这两个参数
            patches =
                patchesRelativeTo(
                    centerU = Vec3.dot(right, baseCenter),
                    centerV = Vec3.dot(surfaceUp, baseCenter),
                ).map { patch ->
                    if (!flipped) {
                        patch
                    } else {
                        WallPatch(
                            minU = -patch.maxU,
                            maxU = -patch.minU,
                            minV = patch.minV,
                            maxV = patch.maxV,
                        )
                    }
                },
        )
    }

    /** 墙面簇在水平面上的中心点，只用来判断"墙面在不在这一间屋"。 */
    fun centerXZ(): Pair<Float, Float> = centerPoint().let { it.x to it.z }
}

/**
 * 一块地板在水平面上的投影矩形。
 *
 * 用途是**界定"一间屋"**：网格锚点按物体切分，整套房的墙都在一个 `WALL` 锚点里，
 * 不收敛就会把隔壁房间的墙也算进本房间（实测会得到 13 m 长、14.8 × 12 m 的"房间"）。
 * 玩家脚下那块地板正好定义了当前这间屋的范围。
 */
private class FloorRect(
    private val minX: Float,
    private val maxX: Float,
    private val minZ: Float,
    private val maxZ: Float,
) {
    fun contains(xz: Pair<Float, Float>): Boolean {
        val (x, z) = xz
        return x >= minX - FOOTPRINT_MARGIN_M &&
            x <= maxX + FOOTPRINT_MARGIN_M &&
            z >= minZ - FOOTPRINT_MARGIN_M &&
            z <= maxZ + FOOTPRINT_MARGIN_M
    }

    fun describe(): String =
        "floor=${String.format("%.2f", maxX - minX)}x${String.format("%.2f", maxZ - minZ)}m"

    companion object {
        /** 由地板锚点的世界顶点求水平包围盒。顶点少于 3 个的不算地板。 */
        fun of(points: Array<Vec3>): FloorRect? {
            if (points.isEmpty()) return null
            var minX = Float.MAX_VALUE
            var maxX = -Float.MAX_VALUE
            var minZ = Float.MAX_VALUE
            var maxZ = -Float.MAX_VALUE
            points.forEach { p ->
                minX = minOf(minX, p.x)
                maxX = maxOf(maxX, p.x)
                minZ = minOf(minZ, p.z)
                maxZ = maxOf(maxZ, p.z)
            }
            if (minX >= maxX || minZ >= maxZ) return null
            return FloorRect(minX, maxX, minZ, maxZ)
        }

    }
}

/**
 * 这个网格锚点的**主导语义**：出现次数最多的标签。
 *
 * `MeshAnchor.semantics` 是**按顶点**给的：一个 320 顶点的柜子锚点会给出 320 个 `CABINET`。
 * 所以不能"锚点里出现 WALL 就当墙"，必须看主导标签。
 */
internal fun MeshAnchor.dominantSemantic(): String {
    val labels = semantics ?: return SEMANTIC_NONE
    if (labels.isEmpty()) return SEMANTIC_NONE
    return labels.groupingBy { it.name }.eachCount().maxByOrNull { it.value }?.key ?: SEMANTIC_NONE
}

/** 三角形单位法线；退化三角形（面积为 0）返回 null，避免 `normalize()` 出 NaN。 */
private fun triangleNormal(a: Vec3, b: Vec3, c: Vec3): Vec3? {
    val cross = Vec3.cross(b.minus(a), c.minus(a))
    return if (cross.length() < DEGENERATE_LENGTH_EPSILON) null else cross.normalized()
}

/** 三角形面积（叉积模长的一半）。 */
private fun triangleArea(a: Vec3, b: Vec3, c: Vec3): Float =
    Vec3.cross(b.minus(a), c.minus(a)).length() / 2f

/**
 * 把法线定向成"主轴分量为正"。
 *
 * 同一个平面的两片三角形可能绕序相反（法线一正一反），不统一方向就会被聚成两组、
 * 各自只有半面墙宽。这里不关心"真正朝哪边"—— 朝房间内侧的方向在 [WallPlane] 里再翻。
 */
private fun canonicalizeNormal(normal: Vec3): Vec3 {
    val dominantIsX = abs(normal.x) >= abs(normal.z)
    val shouldFlip = if (dominantIsX) normal.x < 0f else normal.z < 0f
    return if (shouldFlip) normal.times(-1f) else normal
}

/**
 * 允许参与墙面计算的语义：墙、门（门洞两侧仍是墙）、窗。
 *
 * 另外**必须**收 `UNKNOWN` / `NONE`：模拟器的网格把整套房的承重面几乎都放进了无标签锚点
 * （实测 69 个锚点里只有 1 个标 `WALL`，36 个是 `UNKNOWN`）。不收就等于只看得到半间屋，
 * 玩家正前方那面墙往往正好是漏掉的那面。
 *
 * 收进来的风险是"家具侧面也被当墙"，靠三层过滤兜住：
 * 语义明确的家具（`CABINET` / `SOFA` / `TABLE`…）直接排除；竖直面判据；面积/宽高阈值。
 */
private val STRUCTURAL_SEMANTICS = setOf("WALL", "DOOR", "WINDOW", "UNKNOWN", "NONE")
private val EXCLUDED_SURFACES = setOf("DOOR", "WINDOW")

/** 地板的语义名，用于界定"玩家所在的这一间屋"与水平承载面。 */
private const val SEMANTIC_FLOOR = "FLOOR"

/** 天花板的语义名；有它才能把舷窗装到"头顶"那一面。 */
private const val SEMANTIC_CEILING = "CEILING"

/** 语义缺失时的占位名。 */
private const val SEMANTIC_NONE = "NONE"

/** 判定"墙面中心在屋里"时给地板矩形加的外扩量（米）：墙心正好压在边界上。 */
private const val FOOTPRINT_MARGIN_M = 0.35f

/** 三角形最小面积：小于它多半是网格噪声，参与聚类只会把平面偏移拉歪。 */
private const val MIN_TRIANGLE_AREA_M2 = 0.002f

/** 竖直面判据：`|n.y|` 上限。0.30 ≈ 与竖直方向夹角 17.5° 以内；地板/桌面 |n.y|≈1 被排除。 */
private const val VERTICAL_NORMAL_MAX_Y = 0.30f

/** 同簇法线阈值：0.97 ≈ 14°。墙面有轻微噪声，取太严会把一面墙拆成多块。 */
private const val NORMAL_DOT_EPSILON = 0.97f

/** 同簇平面偏移容差（米）：与**参考平面**比，误差不累积；6 cm 覆盖网格量化误差。 */
private const val PLANE_DISTANCE_TOLERANCE_M = 0.06f

/**
 * 合并 u 区间时允许的缝（米）。
 *
 * 同一面墙被家具、踢脚线打断时，相邻碎片之间通常只差几厘米；20 cm 足以连上，
 * 又不会把隔着门洞的两段墙连成一段。
 */
private const val U_INTERVAL_GAP_M = 0.20f

/** 成墙最小面积（平方米）：一排家具侧面也可能竖直，但没有这么大的连续面。 */
private const val MIN_WALL_AREA_M2 = 0.8f

/** 成墙最小宽度（米）：舷窗宽 1.2 m，太窄的墙装上会超出墙角。 */
private const val MIN_WALL_WIDTH_M = 0.6f

/** 成墙最小高度（米）：舷窗从窗台 0.95 m 到顶 1.75 m，墙面至少要覆盖这段。 */
private const val MIN_WALL_HEIGHT_M = 1.0f

/** 叉积模长小于它就当退化三角形。1e-6 对应面积 5e-7 m²，远小于任何有效面片。 */
private const val DEGENERATE_LENGTH_EPSILON = 1e-6f

private const val TAG_MESH_SCAN = "SpaceTraveler"

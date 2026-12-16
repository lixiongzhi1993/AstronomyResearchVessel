package com.spacetraveler.window.shape

import com.spacetraveler.window.model.FrameProfile

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 承载面局部坐标系里的**三维点**（米）。
 *
 * ## 坐标约定
 *
 * - `x` / `y`：沿承载面的两个轴，与 [Point2] 完全一致（`x` 向右、`y` 向上）；
 * - `z`：沿承载面**外法线**，`+z` 指向房间内侧、`0` 是墙面本身。
 *
 * 所以"窗框厚度"就是 `z` 方向的一段区间：`z ∈ [0, depthM]`。
 * 不要把它当 Stage 坐标（Stage 原点在玩家脚下、Y 向上、−Z 向前）。
 */
data class Point3(val x: Float, val y: Float, val z: Float)

/**
 * 一个**朝向明确**的三维三角形（米）。
 *
 * ## 为什么不用 `PlaneTriangle`
 *
 * 平面三角形只有 `x/y`，法线恒为 `+z`。舷窗窗框挤出成实体后有了外壁与内壁，
 * 那些面的法线是水平方向的；如果继续给它们 `+z` 法线，光照会把侧壁当成正面，
 * 边框看起来像一张贴纸而不是有厚度的框。
 *
 * ## 绕向约定
 *
 * 顶点顺序按**右手定则**：`normal = (second − first) × (third − first)` 指向材质**外侧**。
 * 这条约定必须严格遵守 —— 见 `frameBandWindingIsConsistent` 的测试注释：
 * 绕向不统一时，双面材质里一半三角形被当成背面，光照会在交界处突变，
 * 表现就是"边框在弧形转弯处出现断裂痕迹"。
 */
data class MeshTriangle3(val first: Point3, val second: Point3, val third: Point3) {

    /**
     * 单位法线（右手定则），指向材质外侧。
     *
     * 退化三角形（三点共线）没有法线，返回 `+z` 兜底：调用方本来就应该把这种三角形丢掉，
     * 这里只是不让它抛异常。
     */
    val normal: Point3
        get() {
            val crossProduct = crossProductOf(first, second, third)
            val length = sqrt(crossProduct.x * crossProduct.x + crossProduct.y * crossProduct.y + crossProduct.z * crossProduct.z)
            if (length <= NORMAL_LENGTH_EPSILON) return Point3(0f, 0f, 1f)
            return Point3(crossProduct.x / length, crossProduct.y / length, crossProduct.z / length)
        }

    /** 三角形面积（米²，恒非负）。 */
    fun areaM2(): Float {
        val crossProduct = crossProductOf(first, second, third)
        val length =
            sqrt(
                crossProduct.x * crossProduct.x +
                    crossProduct.y * crossProduct.y +
                    crossProduct.z * crossProduct.z,
            )
        return length / 2f
    }
}

/**
 * 一扇舷窗的**实体几何**：有厚度的窗框 + 玻璃安装深度。
 *
 * 窗框是一个闭合实体（前环面 + 后环面 + 外壁 + 内壁），不是一张平面薄片。
 * 这样从侧面看能看出框的厚度，玻璃凹在框里，观感才是"镶嵌在墙上的舷窗"。
 *
 * @param frame 窗框的三角形（朝向已统一为外侧）
 * @param glassZ 玻璃面所在的 `z`（米）：从窗框正面往里凹 [glassInsetM]
 */
data class PortholeSolid(
    val frame: List<MeshTriangle3>,
    val glassZ: Float,
)

/**
 * 由二维轮廓造出**有厚度的窗框实体**。
 *
 * ## 结构
 *
 * ```
 * 前环面 z = depthM ─────────┐   ← 房间里看到的那圈框面
 *   ↑ 外壁（沿外沿）        │
 *   │ 内壁（沿窗洞）        │   ← 窗洞就是玻璃嵌进去的孔
 * 后环面 z = 0 ─────────────┘   ← 贴墙那一面
 * ```
 *
 * 外沿的构型按顶点类型分三种（与"边框带 = 轮廓向外等距 w"这个定义严格对应）：
 *
 * | 顶点 | 外沿 | 为什么 |
 * | --- | --- | --- |
 * | 凸顶点 | 半径 `w` 的圆弧（与二维边框带用同一份采样） | 等距外沿的真实形状 |
 * | 凹顶点 | 两条偏移线的斜接点 | 相邻两条边带的交线，正好落在等距外沿上 |
 * | 几乎共线 | 不加点（两条偏移端点直接相连） | 斜接点会跑到几十米外，形成尖刺 |
 *
 * 斜接长度超过 `MITER_LIMIT_RATIO × w` 时也退化成"直接连两端"（切角），
 * 这与几何库的 miter limit 是同一个理由：宁可切掉一小角，也不要一根长刺。
 *
 * ## 为什么绕向要逐面判一次
 *
 * 直接从二维三角形"抬"到三维时，前后面、内外壁的朝向各不相同。
 * 这里统一走 [addOrientedTriangle]：算法给出期望的外法线，顶点顺序按它自动翻转。
 * 于是所有三角形的绕向都与外法线一致，光照不会在相邻三角形之间突变。
 *
 * @param outline 窗洞轮廓（平面坐标，米；顺/逆时针都可以，内部统一成逆时针）
 * @param bandWidthM 边框宽度（米）：从轮廓向外量
 * @param depthM 窗框厚度（米）：沿 `+z` 从墙面往房间里挤出
 * @param glassInsetM 玻璃从窗框正面往里凹的深度（米）；超过厚度时夹到"贴着后环面"
 * @return 实体几何；轮廓或参数无效时返回空几何（`frame` 为空、`glassZ = 0`）
 */
fun buildPortholeSolid(
    outline: List<Point2>,
    bandWidthM: Float,
    depthM: Float,
    glassInsetM: Float,
    profile: FrameProfile = FrameProfile.RECTANGLE,
): PortholeSolid {
    val ring = ensureCounterClockwise(simplifyPolygon(outline))
    if (ring.size < 3 || bandWidthM <= 0f || depthM <= 0f) return PortholeSolid(emptyList(), 0f)

    val band = buildBandOutline(ring, bandWidthM)
    if (profile != FrameProfile.RECTANGLE) {
        val seat = depthM * .08f
        return PortholeSolid(sweepProfile(band, profile, bandWidthM, depthM, seat), seat * .5f)
    }
    val frontZ = depthM
    val backZ = 0f
    val triangles = ArrayList<MeshTriangle3>(band.capTriangles.size * 2 + (band.outer.size + ring.size) * 2)

    // ── 前后环面：同一份二维三角形，分别抬到窗框正面与背面 ──
    for (triangle in band.capTriangles) {
        addOrientedTriangle(
            triangles,
            Point3(triangle.first.x, triangle.first.y, frontZ),
            Point3(triangle.second.x, triangle.second.y, frontZ),
            Point3(triangle.third.x, triangle.third.y, frontZ),
            FRONT_NORMAL,
        )
    }
    for (triangle in band.capTriangles) {
        addOrientedTriangle(
            triangles,
            Point3(triangle.first.x, triangle.first.y, backZ),
            Point3(triangle.second.x, triangle.second.y, backZ),
            Point3(triangle.third.x, triangle.third.y, backZ),
            BACK_NORMAL,
        )
    }

    // ── 外壁：沿外沿（圆弧 / 斜接 / 切角都在里面），法线朝外 ──
    for (index in band.outer.indices) {
        val start = band.outer[index]
        val end = band.outer[(index + 1) % band.outer.size]
        addWallQuad(triangles, start, end, backZ, frontZ, outwardNormal(start, end))
    }

    // ── 内壁：沿窗洞轮廓，法线朝窗洞里面（材质在窗洞外侧） ──
    for (index in ring.indices) {
        val start = ring[index]
        val end = ring[(index + 1) % ring.size]
        val outer = outwardNormal(start, end)
        addWallQuad(triangles, start, end, backZ, frontZ, Point2(-outer.x, -outer.y))
    }

    val glassZ = (depthM - glassInsetM).coerceIn(MIN_GLASS_DEPTH_M, depthM)
    return PortholeSolid(triangles, glassZ)
}

/**
 * 边框带的内外轮廓与环面三角形（平面坐标，米）。
 *
 * [outer] 与 [capTriangles] 是**同一份外沿**：环面的外边界就是 [outer] 的首尾相连。
 * 挤出实体时外壁也沿 [outer] 走，所以"环面外沿"与"外壁顶边"严格重合，不会出现缝隙。
 *
 * @param inner 窗洞轮廓（逆时针，米）
 * @param outer 外沿点串（逆时针、闭合、首尾不重复，米）
 * @param capTriangles 内外之间的平面三角形（全部逆时针，即法线 `+z`）
 */
internal class BandOutline(
    val inner: List<Point2>,
    val outer: List<Point2>,
    val origins: List<Point2>,
    val capTriangles: List<PlaneTriangle>,
)

/**
 * 造边框带的内外轮廓与环面三角形。
 *
 * 逐条边出一个矩形，逐顶点补一块"角上的扇面"：
 *
 * - 凸顶点补半径 `w` 的圆弧扇面（外沿与二维边框带的圆弧完全同源）；
 * - 凹顶点补斜接点（超过 miter limit 时退化为两端点直连）；
 * - 几乎共线的顶点不加点。
 *
 * 所有三角形都经过 [addPlanarTriangle] 统一成逆时针 —— 这是"不出现断裂痕迹"的前提。
 *
 * @param ring 已逆时针化的窗洞轮廓（米）
 * @param bandWidthM 边框宽度（米）
 */
internal fun buildBandOutline(ring: List<Point2>, bandWidthM: Float): BandOutline {
    val edgeCount = ring.size
    val normals = Array(edgeCount) { index -> outwardNormal(ring[index], ring[(index + 1) % edgeCount]) }
    val outer = ArrayList<Point2>(edgeCount * 4)
    val origins = ArrayList<Point2>()
    val outerStartIndex = IntArray(edgeCount)
    val cornerPointsAfterEdge = ArrayList<List<Point2>>(edgeCount)

    for (index in 0 until edgeCount) {
        val start = ring[index]
        val end = ring[(index + 1) % edgeCount]
        val normal = normals[index]
        outerStartIndex[index] = outer.size
        outer += start + normal * bandWidthM
        outer += end + normal * bandWidthM
        // 角上的点必须**紧接在这条边之后**进 `outer`：
        // 环面的外边界就是这条点串，挤出实体时外壁沿它走。
        // 早期版本把角点只放进了环面扇形、没放进 `outer`，外壁于是走"割角"直线，
        // 与环面的圆弧对不上 —— 这正是"边框在弧形转弯处断裂"的最后一处成因
        // （单测 `frame mesh is watertight ...` 会直接报出只被一个三角形使用的边）。
        val cornerPoints =
            cornerPointsAt(
                previousVertex = start,
                // 角点是这条边的**终点**，所以"下一条边的终点"要再往前一格：
                // 写成 `ring[index + 1]` 会等于 `end` 自己，转向正弦恒为 0，
                // 于是所有凸角都不补圆弧，只留一条直弦（实测带面积少了约 1.14·w²）。
                cornerVertex = end,
                nextVertex = ring[(index + 2) % edgeCount],
                fromNormal = normal,
                toNormal = normals[(index + 1) % edgeCount],
                radiusM = bandWidthM,
            )
        outer += cornerPoints
        origins += start
        repeat(1 + cornerPoints.size) { origins += end }
        cornerPointsAfterEdge += cornerPoints
    }

    // 环面三角形的外沿点串必须与 [outer] 完全一致：`outerStartIndex[i]` 是边 i 的起点偏移，
    // 之后依次是边 i 的终点偏移、本角的圆弧/斜接点、再下一条边的起点偏移。
    val outerEndIndex = IntArray(edgeCount) { index -> outerStartIndex[index] + 1 }

    val capTriangles = ArrayList<PlaneTriangle>(edgeCount * 4)
    for (index in 0 until edgeCount) {
        val start = ring[index]
        val end = ring[(index + 1) % edgeCount]
        val outerStart = outer[outerStartIndex[index]]
        val outerEnd = outer[outerEndIndex[index]]
        addPlanarTriangle(capTriangles, start, end, outerEnd)
        addPlanarTriangle(capTriangles, start, outerEnd, outerStart)
        // 角上的扇面：从本边外沿终点，经过角点，到下一侧边外沿起点
        var previous = outerEnd
        for (point in cornerPointsAfterEdge[index]) {
            addPlanarTriangle(capTriangles, end, previous, point)
            previous = point
        }
        addPlanarTriangle(capTriangles, end, previous, outer[outerStartIndex[(index + 1) % edgeCount]])
    }

    return BandOutline(inner = ring, outer = outer, origins = origins, capTriangles = capTriangles)
}

/**
 * 一个顶点处、相邻两条偏移线之间要补的外沿点（不含两端已有的偏移端点）。
 *
 * @param previousVertex 上一条边的起点（用来判转向）
 * @param cornerVertex 当前顶点
 * @param nextVertex 下一条边的终点（用来判转向）
 * @param fromNormal 上一条边的外法线（单位向量）
 * @param toNormal 下一条边的外法线（单位向量）
 * @param radiusM 边框宽度（米）
 * @return 凸顶点为圆弧中间点；凹顶点为斜接点（或空 = 切角）；几乎共线时为空
 */
private fun cornerPointsAt(
    previousVertex: Point2,
    cornerVertex: Point2,
    nextVertex: Point2,
    fromNormal: Point2,
    toNormal: Point2,
    radiusM: Float,
): List<Point2> {
    val incoming = cornerVertex - previousVertex
    val outgoing = nextVertex - cornerVertex
    val incomingLength = incoming.length()
    val outgoingLength = outgoing.length()
    if (incomingLength <= GEOMETRY_EPSILON_M || outgoingLength <= GEOMETRY_EPSILON_M) return emptyList()

    val sineOfTurn = cross(incoming, outgoing) / (incomingLength * outgoingLength)
    if (sineOfTurn > STRAIGHT_SINE_EPSILON) {
        // 凸顶点：补圆弧，去掉首尾两个点（它们已经在 outer 里了）
        val arc = outwardArc(cornerVertex, fromNormal, toNormal, radiusM)
        return if (arc.size <= 2) emptyList() else arc.subList(1, arc.size - 1)
    }
    if (sineOfTurn > -STRAIGHT_SINE_EPSILON) return emptyList()

    // 凹顶点：两条偏移线的交点
    val miter = miterPoint(cornerVertex, fromNormal, toNormal, radiusM) ?: return emptyList()
    val miterLength = miter.distanceTo(cornerVertex)
    return if (miterLength <= radiusM * MITER_LIMIT_RATIO) listOf(miter) else emptyList()
}

/**
 * 凹顶点处两条偏移线的交点（斜接点）。
 *
 * 两条偏移线分别过 `cornerVertex + fromNormal·w`、方向为各自边的方向。
 * 平行（转向几乎为零）时返回 null，由调用方退化为"两端点直连"。
 *
 * @return 斜接点（米）；两条偏移线平行时 null
 */
private fun miterPoint(
    cornerVertex: Point2,
    fromNormal: Point2,
    toNormal: Point2,
    radiusM: Float,
): Point2? {
    // 边方向 = 外法线左转 90°（CCW 环上外法线在边的右侧）
    val incomingDirection = Point2(-fromNormal.y, fromNormal.x)
    val outgoingDirection = Point2(-toNormal.y, toNormal.x)
    val denominator = cross(incomingDirection, outgoingDirection)
    if (abs(denominator) <= MITER_PARALLEL_EPSILON) return null
    val fromPoint = cornerVertex + fromNormal * radiusM
    val toPoint = cornerVertex + toNormal * radiusM
    val parameter = cross(toPoint - fromPoint, outgoingDirection) / denominator
    return fromPoint + incomingDirection * parameter
}

/**
 * 把两个环面顶点之间的竖直四边形拆成两个朝向 [outward] 的三角形（外壁 / 内壁共用）。
 *
 * 顶点顺序固定为"后左 → 后右 → 前右 → 前左"，再由 [addOrientedTriangle] 按外法线纠正绕向。
 *
 * @param start 线段起点（平面坐标，米）
 * @param end 线段终点（平面坐标，米）
 * @param backZ 贴墙一侧的 `z`（米）
 * @param frontZ 房间一侧的 `z`（米）
 * @param outward 这一面朝向材质外侧的水平法线（单位向量，米）
 */
private fun addWallQuad(
    target: MutableList<MeshTriangle3>,
    start: Point2,
    end: Point2,
    backZ: Float,
    frontZ: Float,
    outward: Point2,
) {
    val backStart = Point3(start.x, start.y, backZ)
    val backEnd = Point3(end.x, end.y, backZ)
    val frontEnd = Point3(end.x, end.y, frontZ)
    val frontStart = Point3(start.x, start.y, frontZ)
    val outward3 = Point3(outward.x, outward.y, 0f)
    addOrientedTriangle(target, backStart, backEnd, frontEnd, outward3)
    addOrientedTriangle(target, backStart, frontEnd, frontStart, outward3)
}

/**
 * 加入一个三角形，并保证它的绕向与 [outward] 同侧。
 *
 * 退化三角形（面积 ≈ 0）直接丢掉：圆/椭圆的密集采样、切角、几乎共线的顶点
 * 都会产生零面积三角形，留着只会给光栅化添噪声。
 */
private fun addOrientedTriangle(
    target: MutableList<MeshTriangle3>,
    first: Point3,
    second: Point3,
    third: Point3,
    outward: Point3,
) {
    val crossProduct = crossProductOf(first, second, third)
    val lengthSquared =
        crossProduct.x * crossProduct.x +
            crossProduct.y * crossProduct.y +
            crossProduct.z * crossProduct.z
    if (lengthSquared <= DEGENERATE_TRIANGLE_EPSILON) return
    val alignment = crossProduct.x * outward.x + crossProduct.y * outward.y + crossProduct.z * outward.z
    if (alignment >= 0f) target += MeshTriangle3(first, second, third) else target += MeshTriangle3(first, third, second)
}

/**
 * 加入一个平面三角形，并统一成逆时针（法线 `+z`）。
 *
 * 逆时针是"正面"的约定：所有环面三角形绕向一致，双面渲染时不会被当成背面翻法线。
 */
internal fun addPlanarTriangle(target: MutableList<PlaneTriangle>, first: Point2, second: Point2, third: Point2) {
    val doubledArea = cross(second - first, third - first)
    if (abs(doubledArea) <= DEGENERATE_TRIANGLE_EPSILON) return
    if (doubledArea > 0f) target += PlaneTriangle(first, second, third) else target += PlaneTriangle(first, third, second)
}

/** 两条偏移线（外沿）方向向量的叉积下限：低于它视为平行，不做斜接。 */
private const val MITER_PARALLEL_EPSILON = 1e-6f

/**
 * 斜接长度上限（相对边框宽度）。
 *
 * 4 是几何库里常用的 miter limit：转角小于约 29° 的凹顶点会斜接出 4 倍宽度以外的尖刺，
 * 那时改用"两端点直连"（切角）。实测这条在"圆 + 多边形并集"的浅角度凹角上必需，
 * 否则会拉出一根几十厘米长的细刺。
 */
private const val MITER_LIMIT_RATIO = 4f

/** 转向正弦的"几乎共线"阈值：0.006° 以内只做数值保护，不参与视觉判断。 */
private const val STRAIGHT_SINE_EPSILON = 1e-4f

/** 三角形退化判据（叉积长度平方，米⁴）：约 1e-12 m⁴ → 面积 1e-6 m² 以下不算面。 */
private const val DEGENERATE_TRIANGLE_EPSILON = 1e-12f

/** 求法线时判定"叉积长度为零"的阈值（米²）。 */
private const val NORMAL_LENGTH_EPSILON = 1e-12f

// Each outer sample retains its inner corner, including every sample on a rounded turn.
// Sweep from the inner glass seat over the crown and back along the mounting face.
private fun sweepProfile(
    band: BandOutline, profile: FrameProfile, width: Float, depth: Float, seat: Float,
): List<MeshTriangle3> {
    val left = Point2(0f, seat)
    val right = Point2(width, seat)
    val inset = if (profile == FrameProfile.TRAPEZOID) width * .24f else 0f
    val crown = if (profile == FrameProfile.TRIANGLE) listOf(Point2(width * .5f, depth))
        else listOf(Point2(inset, depth), Point2(width - inset, depth))
    val corners = listOf(left) + crown + right
    val section = mutableListOf(Point2(0f, 0f), left)
    // Quadratic fillets, limited to a quarter edge so adjacent curves cannot cross.
    for (i in 1..crown.size) {
        val tip = corners[i]
        fun tangent(other: Point2) = tip + (other - tip) *
            minOf(.25f, minOf(.008f, width * .18f) / tip.distanceTo(other))
        val a = tangent(corners[i - 1])
        val b = tangent(corners[i + 1])
        for (step in 0..4) {
            val t = step / 4f
            val u = 1f - t
            section += a * (u * u) + tip * (2f * u * t) + b * (t * t)
        }
    }
    section += right
    section += Point2(width, 0f)
    val heightScale = depth / section.maxOf { it.y }
    fun layer(p: Point2) = band.outer.mapIndexed { i, outside ->
        val inside = band.origins[i]
        val xy = inside + (outside - inside) * (p.x / width)
        Point3(xy.x, xy.y, p.y * heightScale)
    }
    val mesh = ArrayList<MeshTriangle3>()
    fun add(a: Point3, b: Point3, c: Point3) {
        if (a != b && b != c && a != c) mesh += MeshTriangle3(a, b, c)
    }
    var lower = layer(section.last())
    for (p in section) {
        val upper = layer(p)
        for (i in lower.indices) {
            val j = (i + 1) % lower.size
            add(lower[i], upper[i], upper[j])
            add(lower[i], upper[j], lower[j])
        }
        lower = upper
    }
    return mesh
}

/** 玻璃面允许的最小 `z`（米）：贴着后环面再往内就没有意义了。 */
private const val MIN_GLASS_DEPTH_M = 0.001f

/** 前环面法线：指向房间内侧。 */
private val FRONT_NORMAL = Point3(0f, 0f, 1f)

/** 后环面法线：指向墙。 */
private val BACK_NORMAL = Point3(0f, 0f, -1f)

/** 三维叉积 `(second − first) × (third − first)`。 */
private fun crossProductOf(first: Point3, second: Point3, third: Point3): Point3 {
    val firstX = second.x - first.x
    val firstY = second.y - first.y
    val firstZ = second.z - first.z
    val secondX = third.x - first.x
    val secondY = third.y - first.y
    val secondZ = third.z - first.z
    return Point3(
        firstY * secondZ - firstZ * secondY,
        firstZ * secondX - firstX * secondZ,
        firstX * secondY - firstY * secondX,
    )
}
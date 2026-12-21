package com.spacetraveler.room.occlusion

import com.spacetraveler.math.Vec3
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 一扇**吸附在墙上**的舷窗的「防墙壁遮挡区间」：以窗的**边框轮廓为截面**、沿墙面法线
 * 两侧各 [halfThicknessM]（默认 0.5 m，合计 1 m）拉出来的**柱体**（米，Stage 坐标）。
 *
 * ## 解决什么问题
 *
 * 房间网格的逐像素遮挡体（[com.spacetraveler.room.adapter.RoomMeshOccluder]）会把墙面
 * 也当深度写进管线。舷窗的玻璃、窗框、以及**凸在墙外的那一段球冠**都可能落在墙面的
 * 远侧，于是被墙面按深度整块挡住（一个像素都不出，BUG-0255）。
 *
 * 现实里那里本来就是一个洞：窗嵌在墙里，墙在窗的位置不存在。所以正确的做法不是把玻璃
 * 提前画，而是**把这个柱体范围内的墙面三角形从遮挡体里挖掉**，让窗洞在深度缓冲里也是空的。
 *
 * ## 口径（2026-12-03 用户第四版）
 *
 * - **截面 = 舷窗边框轮廓**，不是外接圆。用外接圆会在细长窗的两端挖出多余的墙洞
 *   （外接圆半径 = 对角线量级），也会在矩形窗的四个角多挖。
 *   实现上把轮廓当成多边形，再按 [marginM] 向外做"圆角膨胀"（Minkowski 和）：
 *   三角形只要**与轮廓相交**、或**平面内离轮廓 ≤ [marginM]**，就算落在区间内。
 * - [marginM] = 窗框带宽 + [clearanceM]。窗框是画在轮廓**外**的一圈，必须一起挖；
 *   [clearanceM] 吸收扫描网格的三角形尺寸（挖孔边缘通常多出一个三角形宽）。
 * - **厚度 = 1 m，窗面居中**：沿墙壁法线的偏移必须在 `[−halfThicknessM, +halfThicknessM]`。
 *   两侧都要覆盖：球冠玻璃鼓在墙外（−侧），而窗洞侧壁 / 贴墙床头板常常在 +侧。
 * - 只有**墙面朝向**（面法线与墙法线夹角 ≤ 45°）的三角形参与，避免把地面、家具侧面、
 *   窗框本身当成墙体挖掉。
 *
 * ## 生效前提
 *
 * **只有吸附在墙上的舷窗才有这条区间**（`window/render/PortholeApertures.kt` 跳过
 * `host == null` 的窗）。离墙的窗按普通虚拟物体处理：被所有物体与房间网格按空间位置关系遮挡。
 *
 * ## 不变量（可断言）
 *
 * 挖孔后，柱体覆盖的墙面三角形不再写深度；柱体之外（离开轮廓 ≥ 一个三角形）的墙面三角形
 * 保持原样。判据见 `PortholeApertureTest`。
 *
 * @param rimPolygonM 窗缘边框轮廓（米，Stage 坐标，闭合多边形，≥ 3 个点，按顶点顺序排列）
 * @param intoRoomNormal 墙面法线，指向房间内侧（单位向量）
 * @param bezelWidthM 窗框径向宽度（米，≥ 0）：窗框外缘再盖住的一圈墙
 * @param clearanceM 额外安全余量（米）：吸收扫描三角形尺寸与扫描误差
 * @param halfThicknessM 柱体沿法线的单侧半厚（米，默认 0.5 ⇒ 合计 1 m）
 */
data class PortholeAperture(
    val rimPolygonM: List<Vec3>,
    val intoRoomNormal: Vec3,
    val bezelWidthM: Float = 0f,
    val clearanceM: Float = DEFAULT_CLEARANCE_M,
    val halfThicknessM: Float = DEFAULT_HALF_THICKNESS_M,
) {

    /** 轮廓的面积重心（米，Stage 坐标）：诊断读数与"离窗心多远"的快速判据都用它。 */
    val centerM: Vec3 = areaCentroidOf(rimPolygonM, intoRoomNormal.normalized())

    /** 轮廓向外膨胀的余量（米）：窗框带宽 + 安全余量。 */
    val marginM: Float
        get() = (bezelWidthM + clearanceM).coerceAtLeast(0f)

    /**
     * 柱体的**外接圆柱半径**（米）：轮廓最远顶点到重心的距离 + [marginM]。
     *
     * 只用于"一眼就知道够不着"的快速排除，不参与最终判定 —— 最终判定看轮廓本身，
     * 所以细长窗的四个角不会被这个半径连带挖掉。
     */
    val carveRadiusM: Float = run {
        if (rimPolygonM.size < 3) {
            0f
        } else {
            val center = centerM
            val farthest = rimPolygonM.maxOf { point -> (point - center).length() }
            (farthest + marginM).coerceAtLeast(0f)
        }
    }

    /** 形状够不够算一次挖孔判定（点不足 3 个 / 法线为零都不成立）。 */
    val hasUsableShape: Boolean
        get() = rimPolygonM.size >= 3 && carveRadiusM > 0f && intoRoomNormal.normalized() != Vec3.ZERO

    /**
     * 一个轴对齐包围盒是否**可能**与柱体相交（只用于快速排除，不做最终判定）。
     *
     * 判据用球形外包：柱体里任意一点到 [centerM] 的距离 ≤ `carveRadiusM + halfThicknessM`
     * （平面内距离 ≤ 外接圆半径，沿法线偏移 ≤ 半厚，三角不等式后再放宽一次），
     * 所以"包围盒到窗心的最近距离大于这个半径"就是**确定不碰**。
     *
     * 为什么需要它：2026-12-10 实测 48 个锚点每次重算全量扫三角形要 1.9–2.2 s，
     * 而真正被 3 扇窗切到的只有 9 个。这里返回 `false` 的锚点与原实现里
     * `carved == 0` 的结果完全一致（都不重建），因此不改变画面语义。
     *
     * @param min 包围盒最小角（米，与 [centerM] 同一坐标系）
     * @param max 包围盒最大角（米）
     */
    fun mayTouchBox(min: Vec3, max: Vec3): Boolean {
        if (!hasUsableShape) return false
        val center = centerM
        // 盒上离窗心最近的点：逐轴夹取。
        val nearestX = center.x.coerceIn(min.x, max.x)
        val nearestY = center.y.coerceIn(min.y, max.y)
        val nearestZ = center.z.coerceIn(min.z, max.z)
        val dx = nearestX - center.x
        val dy = nearestY - center.y
        val dz = nearestZ - center.z
        val distance = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
        return distance <= carveRadiusM + halfThicknessM
    }

    /**
     * 这块三角形是不是落在柱体里、该从遮挡体中挖掉。
     *
     * 四步依次判（任一步不过就保留）：
     * 1. 面朝向：面法线与墙法线的 |cos| ≥ [WALL_FACE_MIN_ALIGNMENT]；
     * 2. 厚度：三个顶点都必须在 `±halfThicknessM` 之内；
     * 3. 快速排除：三角形平面内离窗心最近的距离 > [carveRadiusM]；
     * 4. 截面：三角形与"轮廓膨胀 [marginM]"相交（顶点在内 / 轮廓点在内 / 边相交 / 距离够近）。
     *
     * @param a 三角形第一个顶点（米，Stage 坐标）
     * @param b 第二个顶点
     * @param c 第三个顶点
     * @return `true` = 挖掉（该三角形不再写深度）
     */
    fun shouldCarveTriangle(a: Vec3, b: Vec3, c: Vec3): Boolean {
        if (!hasUsableShape) return false
        val normal = intoRoomNormal.normalized()

        // 1. 只处理"墙面朝向"的三角形：地面 / 天花板 / 家具侧面不参与，否则会在墙脚挖出缺口。
        val faceNormal = Vec3.cross(b - a, c - a)
        if (faceNormal.lengthSquared() <= DEGENERATE_AREA_EPSILON) return false
        if (abs(Vec3.dot(faceNormal.normalized(), normal)) < WALL_FACE_MIN_ALIGNMENT) return false

        // 2. 厚度：柱体只有 1 m 厚，三角形必须整块落在里面（任何一角在外都保留）。
        if (!isInsidePrism(a, normal)) return false
        if (!isInsidePrism(b, normal)) return false
        if (!isInsidePrism(c, normal)) return false

        // 3. 快速排除：离窗心比外接半径还远，不可能与轮廓相交。
        if (inPlaneDistanceToCenterM(a, b, c) > carveRadiusM) return false

        // 4. 截面：与轮廓（向外膨胀 marginM）相交。
        return triangleTouchesOutline(a, b, c, normal)
    }

    /** 一行读数（建立日志 / `cockpit status` 用）。 */
    fun describe(): String =
        "窗心=${centerM.describe()} 法线=${intoRoomNormal.normalized().describe()} " +
            "轮廓=${rimPolygonM.size}点 外接半径=${"%.3f".format(carveRadiusM)}m" +
            "（窗框=${"%.3f".format(bezelWidthM)} 余量=${"%.3f".format(clearanceM)}）" +
            " 柱体=${"%.2f".format(halfThicknessM * 2f)}m（两侧各 ${"%.2f".format(halfThicknessM)}m）"

    /**
     * 诊断读数：一块**没有被挖掉**的三角形离"该被挖"还差什么。
     *
     * 三个量依次判：
     * 1. `对齐` = 面法线与墙法线的 |cos|（要 ≥ [WALL_FACE_MIN_ALIGNMENT]）；
     * 2. `离面` = 三个顶点离窗面的偏移范围（要落在 `±halfThicknessM` 内）；
     * 3. `平面距离` = 投影到窗面后，三角形到窗心的最短距离（要 ≤ [carveRadiusM]）。
     *
     * 用法：挖孔数为 0 时，把离窗心最近的几块墙面三角形的这一行打进日志，
     * 一眼看出是朝向不对、厚度不够，还是轮廓没盖住 —— 不要靠猜扫描数据。
     *
     * @return 一行读数；三角形本身就该被挖（调 [shouldCarveTriangle] 会返回 `true`）时返回 `null`
     */
    fun diagnoseTriangle(a: Vec3, b: Vec3, c: Vec3): String? {
        if (shouldCarveTriangle(a, b, c)) return null
        val normal = intoRoomNormal.normalized()
        val faceNormal = Vec3.cross(b - a, c - a)
        val alignment =
            if (faceNormal.lengthSquared() <= DEGENERATE_AREA_EPSILON) {
                0f
            } else {
                abs(Vec3.dot(faceNormal.normalized(), normal))
            }
        val offsets = listOf(
            Vec3.dot(a - centerM, normal),
            Vec3.dot(b - centerM, normal),
            Vec3.dot(c - centerM, normal),
        )
        return "对齐=${"%.2f".format(alignment)} " +
            "离面=[${"%.2f".format(offsets.min())},${"%.2f".format(offsets.max())}]m " +
            "平面距离=${"%.3f".format(inPlaneDistanceToCenterM(a, b, c))}m " +
            "外接半径=${"%.3f".format(carveRadiusM)}m " +
            "柱体=[${"%.2f".format(-halfThicknessM)},${"%.2f".format(halfThicknessM)}]m"
    }

    /**
     * 三角形的平面投影是否把窗心包在里面（**诊断用**，不看朝向、厚度与轮廓）。
     *
     * 用途：舷窗中心还被人挡住时，找出"到底哪块面横在窗心正前方"。
     */
    fun projectionContainsCenter(a: Vec3, b: Vec3, c: Vec3): Boolean {
        val normal = intoRoomNormal.normalized()
        if (normal == Vec3.ZERO) return false
        val basis = planeBasis(normal) ?: return false
        val pa = toPlanePoint(a, normal, basis)
        val pb = toPlanePoint(b, normal, basis)
        val pc = toPlanePoint(c, normal, basis)
        return pointInTriangle(PlanePoint(0f, 0f), pa, pb, pc)
    }

    /**
     * 三角形沿窗面法线的平均偏移（米，正 = 房间内侧；**诊断用**）。
     *
     * 三个顶点的偏移取平均，只是给日志一个"这块面横在窗前多远"的量。
     */
    fun meanPlaneOffsetM(a: Vec3, b: Vec3, c: Vec3): Float {
        val normal = intoRoomNormal.normalized()
        return (Vec3.dot(a - centerM, normal) + Vec3.dot(b - centerM, normal) + Vec3.dot(c - centerM, normal)) / 3f
    }

    /**
     * 三角形到窗心的**平面内**最短距离（米）：顶点或三条边里离圆心最近的那个。
     *
     * 诊断 / 快速排除用（最终挖孔判定请用 [shouldCarveTriangle]）。
     */
    fun inPlaneDistanceToCenterM(a: Vec3, b: Vec3, c: Vec3): Float {
        val normal = intoRoomNormal.normalized()
        if (normal == Vec3.ZERO) return Float.MAX_VALUE
        val basis = planeBasis(normal) ?: return Float.MAX_VALUE
        val origin = PlanePoint(0f, 0f)
        val pa = toPlanePoint(a, normal, basis)
        val pb = toPlanePoint(b, normal, basis)
        val pc = toPlanePoint(c, normal, basis)
        return minOf(
            pa.length(),
            pb.length(),
            pc.length(),
            distancePointToSegment(origin, pa, pb),
            distancePointToSegment(origin, pb, pc),
            distancePointToSegment(origin, pc, pa),
        )
    }

    /**
     * 点是否落在柱体的厚度范围内（沿法线的偏移 `±halfThicknessM`）。
     *
     * 为什么两侧都要留：球冠玻璃鼓在墙外（−侧），而扫描网格里的窗洞侧壁 / 床头板
     * 又常常比窗心平面更靠房间内侧（+侧）；只留一侧就会漏掉真正挡住玻璃的那块面。
     */
    private fun isInsidePrism(point: Vec3, normal: Vec3): Boolean =
        abs(Vec3.dot(point - centerM, normal)) <= halfThicknessM

    /**
     * 三角形与"边框轮廓向外膨胀 [marginM]"是否相交（在墙面平面内判断）。
     *
     * 判定顺序：相交（真交 / 包含）→ 不相交时看最小间距是否 ≤ [marginM]。
     * 膨胀用"距离 ≤ 余量"表达，等价于给多边形每个角加一个圆角 —— 不必真的做多边形偏移，
     * 因此在凹多边形（融合出来的轮廓可能是凹的）上也不会算出反向外扩。
     */
    private fun triangleTouchesOutline(a: Vec3, b: Vec3, c: Vec3, normal: Vec3): Boolean {
        val basis = planeBasis(normal) ?: return false
        val triangle =
            listOf(
                toPlanePoint(a, normal, basis),
                toPlanePoint(b, normal, basis),
                toPlanePoint(c, normal, basis),
            )
        val outline = rimPolygonM.map { point -> toPlanePoint(point, normal, basis) }
        if (polygonIntersectsTriangle(outline, triangle)) return true
        val margin = marginM
        if (margin <= 0f) return false
        return polygonDistance(outline, triangle) <= margin
    }

    /** 三维点 → 以窗心为原点、基为 [basis] 的平面内坐标（先减窗心再投影）。 */
    private fun toPlanePoint(point: Vec3, normal: Vec3, basis: Pair<Vec3, Vec3>): PlanePoint {
        val offset = point - centerM
        val along = Vec3.dot(offset, normal)
        val planar = offset - normal * along
        return PlanePoint(Vec3.dot(planar, basis.first), Vec3.dot(planar, basis.second))
    }

    companion object {

        /**
         * 圆形窗缘的等价构造（望远镜那扇凸面球冠窗用）。
         *
         * 球冠窗的窗缘在墙面上就是一个圆，没有玩家绘制的多边形；这里用 [segments] 边形
         * 采样出轮廓，再走与普通窗完全相同的判定。24 边形与真圆的径向误差
         * 约 0.9%（半径 0.84 m 时 < 1 cm），远小于 [DEFAULT_CLEARANCE_M]。
         *
         * @param centerM 窗缘圆心（米，Stage 坐标）
         * @param intoRoomNormal 墙面法线（指向房间内侧）
         * @param radiusM 窗缘半径（米，> 0）
         * @param bezelWidthM 窗框径向宽度（米，≥ 0）
         * @param clearanceM 安全余量（米）
         * @param segments 采样段数（≥ 3）
         */
        fun circle(
            centerM: Vec3,
            intoRoomNormal: Vec3,
            radiusM: Float,
            bezelWidthM: Float = 0f,
            clearanceM: Float = DEFAULT_CLEARANCE_M,
            segments: Int = CIRCLE_SEGMENTS,
        ): PortholeAperture {
            val normal = intoRoomNormal.normalized()
            val basis = planeBasis(normal)
            val polygon =
                if (basis == null || radiusM <= 0f || segments < 3) {
                    emptyList()
                } else {
                    val (u, v) = basis
                    (0 until segments).map { index ->
                        val angle = index * (2.0 * Math.PI / segments)
                        centerM + u * (radiusM * cos(angle).toFloat()) + v * (radiusM * sin(angle).toFloat())
                    }
                }
            return PortholeAperture(
                rimPolygonM = polygon,
                intoRoomNormal = intoRoomNormal,
                bezelWidthM = bezelWidthM,
                clearanceM = clearanceM,
            )
        }

        /**
         * 墙面朝向判据：面法线与墙法线夹角 ≤ 45°（`cos ≥ √2/2 ≈ 0.707`）。
         *
         * 取 0.70 而不是 0.90：扫描出的墙面三角形有起伏与法线噪声，0.90 会漏掉一批
         * 真正朝房间的墙块，窗洞边缘就留下"墙还在挡"的毛刺。
         */
        private const val WALL_FACE_MIN_ALIGNMENT: Float = 0.70f

        /** 退化三角形判据（叉积模长平方，m⁴）：小于它就没有面朝向可言。 */
        private const val DEGENERATE_AREA_EPSILON: Float = 1e-12f

        /** 点到线段 / 点在多边形内的边界容差（米）：1e-5 远小于任何扫描三角形。 */
        private const val TRIANGLE_EPSILON: Float = 1e-5f

        /** 默认安全余量（米）：大于扫描网格的常见三角形边长，保证窗洞边缘不留墙块。 */
        const val DEFAULT_CLEARANCE_M: Float = 0.05f

        /**
         * 柱体单侧半厚（米）：`0.5`，两侧合计 1 m。
         *
         * 用户 2026-12-03 的口径：窗被夹在 1 m 厚的柱体中间层。旧的"内 +0.55 / 外 −0.45"
         * 是为了分别迁就球冠（外 0.40 m）与床头板（内 0.30 m）量出来的两段不对称值；
         * 两段都在 0.5 m 以内，对称口径把它们一起覆盖。
         */
        const val DEFAULT_HALF_THICKNESS_M: Float = 0.5f

        /** 圆形窗缘的采样段数：24 边形与真圆的径向误差约 0.9%（半径 0.84 m 时 < 1 cm）。 */
        private const val CIRCLE_SEGMENTS: Int = 24

        /**
         * 多边形面积重心（米，Stage 坐标）。
         *
         * 先在平面内算（用第一个顶点当局部原点，避免绝对坐标太大丢精度），再换回三维。
         * 退化多边形（面积≈0）退回顶点平均值，保证诊断读数永远有值。
         */
        private fun areaCentroidOf(polygon: List<Vec3>, normal: Vec3): Vec3 {
            if (polygon.isEmpty()) return Vec3.ZERO
            if (polygon.size < 3) return averageOf(polygon)
            val basis = planeBasis(normal) ?: return averageOf(polygon)
            val (u, v) = basis
            val localOrigin = polygon.first()
            val local =
                polygon.map { point ->
                    val delta = point - localOrigin
                    PlanePoint(Vec3.dot(delta, u), Vec3.dot(delta, v))
                }
            var doubledArea = 0f
            var weightedU = 0f
            var weightedV = 0f
            for (index in local.indices) {
                val current = local[index]
                val next = local[(index + 1) % local.size]
                val cross = current.u * next.v - next.u * current.v
                doubledArea += cross
                weightedU += (current.u + next.u) * cross
                weightedV += (current.v + next.v) * cross
            }
            if (abs(doubledArea) <= DEGENERATE_AREA_EPSILON) return averageOf(polygon)
            val divisor = 3f * doubledArea
            return localOrigin + u * (weightedU / divisor) + v * (weightedV / divisor)
        }

        /** 顶点平均值（退化多边形的兜底重心）。 */
        private fun averageOf(polygon: List<Vec3>): Vec3 {
            var sum = Vec3.ZERO
            for (point in polygon) sum += point
            return sum / polygon.size.toFloat()
        }

        /**
         * 墙面平面内的正交基（单位向量）。
         *
         * 取"竖直方向在墙面内的投影"当 `v`、`normal × v` 当 `u`；法线几乎竖直时（地板 / 天花板）
         * 改用 `RIGHT`，否则叉积为零向量。
         */
        private fun planeBasis(normal: Vec3): Pair<Vec3, Vec3>? {
            if (normal.lengthSquared() <= DEGENERATE_AREA_EPSILON) return null
            val planeUp = if (abs(normal.y) < 0.99f) Vec3.UP else Vec3.RIGHT
            val u = Vec3.cross(normal, planeUp).normalized()
            if (u == Vec3.ZERO) return null
            val v = Vec3.cross(u, normal).normalized()
            if (v == Vec3.ZERO) return null
            return u to v
        }

        /** 二维点是否在多边形内（射线法；凹多边形同样正确）。 */
        private fun pointInPolygon(point: PlanePoint, polygon: List<PlanePoint>): Boolean {
            if (polygon.size < 3) return false
            var inside = false
            var previous = polygon.last()
            for (current in polygon) {
                val crosses = (current.v > point.v) != (previous.v > point.v)
                if (crosses) {
                    val crossU =
                        (previous.u - current.u) * (point.v - current.v) / (previous.v - current.v) + current.u
                    if (point.u < crossU) inside = !inside
                }
                previous = current
            }
            return inside
        }

        /** 二维点是否在三角形内（含边界；顶点顺序任意）。 */
        private fun pointInTriangle(p: PlanePoint, a: PlanePoint, b: PlanePoint, c: PlanePoint): Boolean {
            val ab = orient(a, b, p)
            val bc = orient(b, c, p)
            val ca = orient(c, a, p)
            val allPositive = ab >= -TRIANGLE_EPSILON && bc >= -TRIANGLE_EPSILON && ca >= -TRIANGLE_EPSILON
            val allNegative = ab <= TRIANGLE_EPSILON && bc <= TRIANGLE_EPSILON && ca <= TRIANGLE_EPSILON
            return allPositive || allNegative
        }

        /** 二维有向面积的两倍（`(b−a) × (c−a)`），用来判点落在边的哪一侧。 */
        private fun orient(a: PlanePoint, b: PlanePoint, c: PlanePoint): Float =
            (b.u - a.u) * (c.v - a.v) - (b.v - a.v) * (c.u - a.u)

        /** 两条线段是否相交（含端点接触与共线重叠）。 */
        private fun segmentsIntersect(
            a1: PlanePoint,
            a2: PlanePoint,
            b1: PlanePoint,
            b2: PlanePoint,
        ): Boolean {
            val d1 = orient(b1, b2, a1)
            val d2 = orient(b1, b2, a2)
            val d3 = orient(a1, a2, b1)
            val d4 = orient(a1, a2, b2)
            val straddleA =
                (d1 > TRIANGLE_EPSILON && d2 < -TRIANGLE_EPSILON) || (d1 < -TRIANGLE_EPSILON && d2 > TRIANGLE_EPSILON)
            val straddleB =
                (d3 > TRIANGLE_EPSILON && d4 < -TRIANGLE_EPSILON) || (d3 < -TRIANGLE_EPSILON && d4 > TRIANGLE_EPSILON)
            if (straddleA && straddleB) return true
            // 端点落在另一条线段上（含共线重叠）：退化成"点到线段距离 ≈ 0"。
            return distancePointToSegment(a1, b1, b2) <= TRIANGLE_EPSILON ||
                distancePointToSegment(a2, b1, b2) <= TRIANGLE_EPSILON ||
                distancePointToSegment(b1, a1, a2) <= TRIANGLE_EPSILON ||
                distancePointToSegment(b2, a1, a2) <= TRIANGLE_EPSILON
        }

        /** 二维点到线段的距离（米）。 */
        private fun distancePointToSegment(p: PlanePoint, a: PlanePoint, b: PlanePoint): Float {
            val abu = b.u - a.u
            val abv = b.v - a.v
            val lengthSquared = abu * abu + abv * abv
            if (lengthSquared <= DEGENERATE_AREA_EPSILON) {
                val du = p.u - a.u
                val dv = p.v - a.v
                return sqrt(du * du + dv * dv)
            }
            val t = ((p.u - a.u) * abu + (p.v - a.v) * abv) / lengthSquared
            val clamped = t.coerceIn(0f, 1f)
            val du = a.u + abu * clamped - p.u
            val dv = a.v + abv * clamped - p.v
            return sqrt(du * du + dv * dv)
        }

        /** 轮廓多边形与三角形是否真的相交（包含 / 边相交）。 */
        private fun polygonIntersectsTriangle(polygon: List<PlanePoint>, triangle: List<PlanePoint>): Boolean {
            if (polygon.size < 3 || triangle.size < 3) return false
            for (vertex in triangle) {
                if (pointInPolygon(vertex, polygon)) return true
            }
            for (vertex in polygon) {
                if (pointInTriangle(vertex, triangle[0], triangle[1], triangle[2])) return true
            }
            for (index in polygon.indices) {
                val a1 = polygon[index]
                val a2 = polygon[(index + 1) % polygon.size]
                for (edge in triangle.indices) {
                    val b1 = triangle[edge]
                    val b2 = triangle[(edge + 1) % triangle.size]
                    if (segmentsIntersect(a1, a2, b1, b2)) return true
                }
            }
            return false
        }

        /**
         * 两个**不相交**多边形之间的最小距离（米）。
         *
         * 不相交时最小距离一定出现在"某个顶点到另一条边"上（两条边之间的最近点必在端点处
         * 或互相垂直的投影上，后者已被顶点—边枚举覆盖），所以枚举两个方向的顶点—边对即可。
         */
        private fun polygonDistance(polygon: List<PlanePoint>, triangle: List<PlanePoint>): Float {
            var minimum = Float.MAX_VALUE
            for (vertex in triangle) {
                for (index in polygon.indices) {
                    val distance = distancePointToSegment(vertex, polygon[index], polygon[(index + 1) % polygon.size])
                    if (distance < minimum) minimum = distance
                }
            }
            for (vertex in polygon) {
                for (edge in triangle.indices) {
                    val distance = distancePointToSegment(vertex, triangle[edge], triangle[(edge + 1) % triangle.size])
                    if (distance < minimum) minimum = distance
                }
            }
            return minimum
        }
    }
}

/** 墙面平面内的二维点（米）：用于轮廓与三角形求交。 */
private data class PlanePoint(val u: Float, val v: Float) {

    /** 到平面原点的距离（诊断用：窗心就是原点）。 */
    fun length(): Float = sqrt(u * u + v * v)
}

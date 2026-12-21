package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 沉浸星图的**纯几何**：立方体碰撞、球面经纬度、立方体外 HUD 的贴面位置。
 *
 * ## 坐标系
 *
 * 全部是**立方体本地坐标**（米）：原点在立方体中心，+X 右、+Y 上、−Z 面向玩家。
 * 与 Stage 坐标只差一个平移（立方体中心在 Stage 的哪个点），适配层负责。
 *
 * ## 为什么这些必须是纯函数
 *
 * "拖到边缘会卡住""HUD 出现在离面 5 cm 的水平中线""飞船标志贴到经纬度"
 * 都是可以被单测钉死的判据；写进渲染循环就只能靠肉眼。
 */
object ImmersiveGeometry {

    /** 浮点比较余量（米）：1e-6 远小于本项目任何有意义的尺寸。 */
    private const val EPSILON_M: Float = 1e-6f

    /**
     * 把一个半径 [radiusM] 的球的球心夹进立方体，使球体不越界。
     *
     * 逐轴独立夹取：`|c_axis| ≤ half − radius`。半径大于半边长时（参数非法才会出现）
     * 该轴夹到 0，至少不会把中心推到反方向去（[ImmersiveChartParams.sanitized]
     * 保证正常情况下半径 ≤ 半边长）。
     *
     * @param centerM 球心（立方体本地坐标，米）
     * @param radiusM 球半径（米）
     * @param cubeEdgeM 立方体边长（米）
     * @return 夹取后的球心
     */
    fun clampCenterToCube(centerM: Vec3, radiusM: Double, cubeEdgeM: Double): Vec3 {
        val limit = (cubeEdgeM * 0.5 - radiusM).coerceAtLeast(0.0).toFloat()
        return Vec3(
            centerM.x.coerceIn(-limit, limit),
            centerM.y.coerceIn(-limit, limit),
            centerM.z.coerceIn(-limit, limit),
        )
    }

    /** 眼位至六面均有 9 cm 余量才算头显进入。再深入 6 cm 平滑渐暗，原路退出无残留。 */
    fun exteriorOpacity(eye: Vec3, cubeEdgeM: Double): Float {
        val clearance = (cubeEdgeM * 0.5).toFloat() - maxOf(abs(eye.x), abs(eye.y), abs(eye.z))
        if (!clearance.isFinite()) return 0f
        val t = ((clearance - 0.09f) / 0.06f).coerceIn(0f, 1f)
        return 0.966f * t * t * (3f - 2f * t)
    }

    /**
     * 点是否严格落在立方体内（边界上算"在里面"，与旧星图的 `insideModel` 同口径）。
     *
     * @param pointM 点（立方体本地坐标，米）
     * @param cubeEdgeM 立方体边长（米）
     */
    fun isInsideCube(pointM: Vec3, cubeEdgeM: Double): Boolean {
        val half = (cubeEdgeM * 0.5).toFloat() + EPSILON_M
        return abs(pointM.x) <= half && abs(pointM.y) <= half && abs(pointM.z) <= half
    }

    /**
     * 把点逐轴夹到立方体表面上（"超出立方体区域的星图不显示"的纯函数版）。
     *
     * 只用于单点裁剪；线段 / 网格的裁剪由渲染层按同一组六个平面做。
     *
     * @param pointM 点（立方体本地坐标，米）
     * @param cubeEdgeM 立方体边长（米）
     */
    /** 参数区间裁剪。两端都在外面时也保留穿过立方体的部分。 */
    fun clipSegment(a: Vec3, b: Vec3, edge: Double): Pair<Vec3, Vec3>? {
        val delta = b - a
        val h = edge.toFloat() * 0.5f
        var lo = 0f
        var hi = 1f
        fun slab(p: Float, d: Float): Boolean {
            if (kotlin.math.abs(d) < 1e-7f) return p in -h..h
            val left = (-h - p) / d
            val right = (h - p) / d
            lo = maxOf(lo, minOf(left, right))
            hi = minOf(hi, maxOf(left, right))
            return hi > lo
        }
        if (!slab(a.x, delta.x) || !slab(a.y, delta.y) || !slab(a.z, delta.z)) return null
        return (a + delta * lo) to (a + delta * hi)
    }

    fun clipPointToCube(pointM: Vec3, cubeEdgeM: Double): Vec3 {
        val half = (cubeEdgeM * 0.5).toFloat()
        return Vec3(
            pointM.x.coerceIn(-half, half),
            pointM.y.coerceIn(-half, half),
            pointM.z.coerceIn(-half, half),
        )
    }

    /**
     * 球面经纬度 → 点。
     *
     * 约定：纬度 0 = 赤道、+π/2 = 北极（+Y）；经度 0 = +Z、+π/2 = +X。
     * 这个约定与飞行域的"北纬为正、东经零到三百六十"可以直接换算（东经 = 经度，
     * 但飞行域是 0–360°，这里是 −π..π，适配层做一次折叠）。
     *
     * @param centerM 球心（立方体本地坐标，米）
     * @param radiusM 球半径（米）
     * @param latitudeRad 纬度（弧度，−π/2..π/2）
     * @param longitudeRad 经度（弧度）
     */
    fun surfacePoint(
        centerM: Vec3,
        radiusM: Double,
        latitudeRad: Double,
        longitudeRad: Double,
    ): Vec3 {
        val cosLat = cos(latitudeRad)
        val sinLat = sin(latitudeRad)
        val radius = radiusM.toFloat()
        return Vec3(
            centerM.x + (radius * cosLat * sin(longitudeRad)).toFloat(),
            centerM.y + (radius * sinLat).toFloat(),
            centerM.z + (radius * cosLat * cos(longitudeRad)).toFloat(),
        )
    }

    /**
     * 点 → 球面经纬度。
     *
     * 点与球心重合时返回 `null`（方向未定义）。角度按 [surfacePoint] 的同一约定。
     *
     * @param pointM 点（立方体本地坐标，米）
     * @param centerM 球心（立方体本地坐标，米）
     */
    fun latitudeLongitudeOf(pointM: Vec3, centerM: Vec3): ImmersiveSphereCoordinate? {
        val dx = (pointM.x - centerM.x).toDouble()
        val dy = (pointM.y - centerM.y).toDouble()
        val dz = (pointM.z - centerM.z).toDouble()
        val horizontal = sqrt(dx * dx + dz * dz)
        if (horizontal < RADIAL_EPSILON_M && abs(dy) < RADIAL_EPSILON_M) return null
        val latitude = atan2(dy, horizontal)
        val longitude = atan2(dx, dz)
        return ImmersiveSphereCoordinate(latitudeRad = latitude, longitudeRad = longitude)
    }

    /**
     * 把任意点投影到球面上（球心到该点的方向 × 半径）。
     *
     * 方向退化（点与球心重合）时用 +Z（经度 0、纬度 0），保证不产生 NaN。
     *
     * @param pointM 点（立方体本地坐标，米）
     * @param centerM 球心（立方体本地坐标，米）
     * @param radiusM 球半径（米）
     */
    fun projectOntoSphere(pointM: Vec3, centerM: Vec3, radiusM: Double): Vec3 {
        val direction = (pointM - centerM).normalized()
        val unit = if (direction.lengthSquared() < EPSILON_M) Vec3(0f, 0f, 1f) else direction
        return centerM + unit * radiusM.toFloat()
    }

    /**
     * 点到球面的距离（米，绝对值）：`| |p − c| − r |`。
     *
     * 航点吸附用：靠近天体表面到一定距离内就投影上去（需求第 6 条）。
     */
    fun distanceToSphereSurface(pointM: Vec3, centerM: Vec3, radiusM: Double): Double =
        abs((pointM - centerM).length().toDouble() - radiusM)

    /**
     * 从玩家位置找"正对着的立方体竖直面"。
     *
     * 判据（全部成立才算）：
     * 1. 玩家在该面**外侧**（到面的有符号距离为正）；
     * 2. 距离不超过 [ImmersiveHud.MAX_TRIGGER_DISTANCE_M]；
     * 3. 玩家投影落在该面的横向 / 纵向范围内（留 [ImmersiveHud.FACE_EDGE_MARGIN_M] 余量，
     *    站在面边缘外一点也算"在面正前方"）。
     *
     * 同时满足两个面时取**距离最近**的那个（站在立方体角上时不会左右跳）。
     *
     * @param playerPositionM 玩家位置（Stage 或立方体本地坐标，与 [cubeCenterM] 同一套）
     * @param cubeCenterM 立方体中心（同一套坐标）
     * @param params 几何参数
     * @return 最近的面；不在任何面的触发区返回 `null`
     */
    fun faceTowardPlayer(
        playerPositionM: Vec3,
        cubeCenterM: Vec3,
        params: ImmersiveChartParams,
    ): ImmersiveCubeFace? {
        val relative = playerPositionM - cubeCenterM
        var bestFace: ImmersiveCubeFace? = null
        var bestDistance = Double.POSITIVE_INFINITY
        for (face in ImmersiveCubeFace.entries) {
            val distance = faceDistance(relative, face, params.cubeEdgeM)
            if (distance <= 0.0) continue
            if (distance > ImmersiveHud.MAX_TRIGGER_DISTANCE_M) continue
            // 贴到面上时面板会顶到眼睛（面外 5 cm 的面板 + 单人 15 cm 站位），
            // 这一段让面板让开，玩家退后一步再出现
            if (distance < ImmersiveHud.MIN_TRIGGER_DISTANCE_M) continue
            val lateral = Vec3.dot(relative, face.rightAxis)
            val vertical = Vec3.dot(relative, face.upAxis)
            val limit = params.cubeHalfEdgeM + ImmersiveHud.FACE_EDGE_MARGIN_M
            if (abs(lateral) > limit || abs(vertical) > limit) continue
            if (distance < bestDistance) {
                bestDistance = distance
                bestFace = face
            }
        }
        return bestFace
    }

    /**
     * 立方体某一面外侧的 HUD 位置（需求第 9 条；2026-12-04 第二次修订）。
     *
     * ## 位姿怎么来的
     *
     * 1. **先水平朝向**：面板正面初始水平朝向面外（法线 = 该面的外法线，面板竖直）。
     * 2. **顶部往立方体外平面倒、底部朝玩家**：绕该面的右轴固定转 [ImmersiveHud.TILT_DEGREES]，
     *    法线 = `faceNormal·cosθ + faceUp·sinθ`。这样面板的顶边离立方体面更近、
     *    底边离玩家更近（2026-12-04 负责人原话："页面顶部靠近立方体外平面，底部靠近玩家"）。
     * 3. **中心高度跟眼睛**：面板中心对齐玩家眼高（夹在面内），否则眼睛低时面板会
     *    从眼睛下方掠过去 —— 这正是 BUG-0261 在模拟器里"塌成 78 px 的缝"的原因。
     *
     * ## 为什么中心要比 5 cm 更远
     *
     * 倾斜后顶边 / 底边沿面法线的跨度为 `半高 × sinθ`。若中心还摆在离面 5 cm 处，
     * 靠近立方体的半个面板会插进立方体里（被雾和光点盖住）。所以取
     * `中心离面 = FACE_GAP + 半高 × sinθ`，让**最近的那条边**正好离面 5 cm。
     *
     * @param face 目标面
     * @param playerPositionM 玩家位置（与 [cubeCenterM] 同一套坐标）
     * @param cubeCenterM 立方体中心
     * @param params 几何参数
     * @param panelWidthM 面板宽度（米），用于横向夹取
     * @param panelHeightM 面板高度（米），用于纵向夹取与倾斜余量
     */
    fun hudPoseOnFace(
        face: ImmersiveCubeFace,
        playerPositionM: Vec3,
        cubeCenterM: Vec3,
        params: ImmersiveChartParams,
        panelWidthM: Double = ImmersiveHud.PANEL_WIDTH_M,
        panelHeightM: Double = ImmersiveHud.PANEL_HEIGHT_M,
    ): ImmersiveHudPose {
        val relative = playerPositionM - cubeCenterM
        val half = params.cubeHalfEdgeM
        val faceCenter = face.normalAxis * half.toFloat()
        val lateral = Vec3.dot(relative, face.rightAxis).toDouble()
        val panelHalf = panelWidthM * 0.5
        val lateralLimit = (half - panelHalf).coerceAtLeast(0.0)
        val aligned = lateral.coerceIn(-lateralLimit, lateralLimit).toFloat()

        // 中心高度跟眼睛（需求第 9 条）：面板整体落在面内
        val panelHalfHeight = panelHeightM * 0.5
        val verticalLimit = (half - panelHalfHeight).coerceAtLeast(0.0)
        val alignedVertical = relative.y.toDouble().coerceIn(-verticalLimit, verticalLimit).toFloat()

        val tiltRadians = Math.toRadians(ImmersiveHud.TILT_DEGREES)
        val cosTilt = cos(tiltRadians).toFloat()
        val sinTilt = sin(tiltRadians).toFloat()
        // 固定"顶边靠近立方体外平面、底边靠近玩家"：法线 = 面外法线 × cos + 面向上 × sin
        val normal = (face.normalAxis * cosTilt + face.upAxis * sinTilt).normalized()
        val right = face.rightAxis
        // 上方向由 normal × right 决定：保证 right × up = normal（右手系），
        // 且 up.y > 0 —— 从外面看文字是正的
        val up = Vec3.cross(normal, right).normalized()
        // 最近的一条边（顶边）离面 FACE_GAP_M：倾斜后每半边沿面法线缩短 半高 × sinθ
        val centerOffsetM = ImmersiveHud.FACE_GAP_M +
            panelHeightM * 0.5 * sinTilt
        val center = faceCenter +
            face.normalAxis * centerOffsetM.toFloat() +
            right * aligned +
            face.upAxis * alignedVertical
        val distance = faceDistance(relative, face, params.cubeEdgeM)
        return ImmersiveHudPose(
            face = face,
            centerM = center,
            normal = normal,
            right = right,
            up = up,
            distanceToPlayerM = distance,
        )
    }

    /**
     * 玩家靠近某一面时返回该面的 HUD 位置；否则 `null`（面板隐藏）。
     *
     * @param playerPositionM 玩家位置（与 [cubeCenterM] 同一套坐标）
     * @param cubeCenterM 立方体中心
     * @param params 几何参数
     */
    fun hudPose(
        playerPositionM: Vec3,
        cubeCenterM: Vec3,
        params: ImmersiveChartParams,
    ): ImmersiveHudPose? {
        val face = faceTowardPlayer(playerPositionM, cubeCenterM, params) ?: return null
        return hudPoseOnFace(face, playerPositionM, cubeCenterM, params)
    }

    /**
     * 玩家到某一面中心的**有符号距离**（米，沿该面外法线）。
     *
     * 正值 = 在面外侧；负值 = 在立方体内部（或该面背后）。
     *
     * @param relativeToCubeCenter 玩家相对于立方体中心的位置（米）
     * @param face 面
     * @param cubeEdgeM 立方体边长（米）
     */
    private fun faceDistance(
        relativeToCubeCenter: Vec3,
        face: ImmersiveCubeFace,
        cubeEdgeM: Double,
    ): Double = Vec3.dot(relativeToCubeCenter, face.normalAxis).toDouble() - cubeEdgeM * 0.5

    /**
     * 让一个平面**正对玩家**的朝向（需求第 2 条：黄色边界圈始终正面对着玩家）。
     *
     * 约定：
     * - [ImmersiveBillboardFrame.normal] 从圈心指向玩家（平面正面朝向观察者）；
     * - [ImmersiveBillboardFrame.right] 是玩家看这个平面时的右手方向；
     * - [ImmersiveBillboardFrame.up] 是玩家的上方向；
     * - `right × up = normal`（右手系，与面板贴图同一套约定）。
     *
     * 玩家与圈心重合时方向未定义，用 +Z（朝前）兜底，保证不产生 NaN。
     *
     * @param centerM 圈心（立方体本地坐标，米）
     * @param viewerM 玩家眼睛位置（同一套坐标，米）
     */
    fun billboardFacing(centerM: Vec3, viewerM: Vec3): ImmersiveBillboardFrame {
        val toViewer = viewerM - centerM
        val normal = if (toViewer.length() < RADIAL_EPSILON_M.toFloat()) {
            Vec3(0f, 0f, 1f)
        } else {
            toViewer.normalized()
        }
        val right = Vec3.cross(Vec3.UP, normal).normalized().let {
            // 玩家在正上方 / 正下方：up × normal 退化，用世界 +X 兜底
            if (it.lengthSquared() < EPSILON_M) Vec3(1f, 0f, 0f) else it
        }
        val up = Vec3.cross(normal, right).normalized()
        return ImmersiveBillboardFrame(normal = normal, right = right, up = up)
    }

    /** 方向比较的半径阈值（米）：小于它视为"没有方向"。 */
    private const val RADIAL_EPSILON_M: Double = 1e-5
}

/**
 * 一个正对玩家的平面朝向（黄圈 / 文字 / 菜单贴片共用）。
 *
 * @param normal 平面法线：从圈心指向玩家
 * @param right 玩家看该平面时的右方向（单位向量）
 * @param up 玩家看该平面时的上方向（单位向量）
 */
data class ImmersiveBillboardFrame(
    val normal: Vec3,
    val right: Vec3,
    val up: Vec3,
)

/**
 * 球面经纬度（弧度）。
 *
 * @param latitudeRad 纬度：0 = 赤道，+π/2 = 北极（+Y）
 * @param longitudeRad 经度：0 = +Z，+π/2 = +X
 */
data class ImmersiveSphereCoordinate(
    val latitudeRad: Double,
    val longitudeRad: Double,
)

/**
 * 立方体的四个**竖直面**（上下两面没有"水平中线"，不挂 HUD）。
 *
 * 轴方向是立方体本地坐标：
 * - [FRONT] 是玩家站在 −Z 方向时正对的那一面，外法线 = −Z；
 * - [RIGHT] 外法线 = +X；
 * - [BACK] 外法线 = +Z；
 * - [LEFT] 外法线 = −X。
 *
 * [rightAxis] 是"玩家面对这个面时的右手方向"，面板排版用它；三者满足
 * `right × up = normal`（右手系，normal 指向观察者）。
 *
 * @param normalAxis 面的外法线（单位向量）
 * @param rightAxis 玩家面对该面时的右方向（单位向量）
 * @param upAxis 面板的上方向（恒为 +Y）
 */
enum class ImmersiveCubeFace(
    val normalAxis: Vec3,
    val rightAxis: Vec3,
    val upAxis: Vec3,
) {

    /** 前立面：外法线 −Z（Stage 的"正前方"）。 */
    FRONT(Vec3(0f, 0f, -1f), Vec3(-1f, 0f, 0f), Vec3(0f, 1f, 0f)),

    /** 后立面：外法线 +Z。 */
    BACK(Vec3(0f, 0f, 1f), Vec3(1f, 0f, 0f), Vec3(0f, 1f, 0f)),

    /** 右立面：外法线 +X。 */
    RIGHT(Vec3(1f, 0f, 0f), Vec3(0f, 0f, -1f), Vec3(0f, 1f, 0f)),

    /** 左立面：外法线 −X。 */
    LEFT(Vec3(-1f, 0f, 0f), Vec3(0f, 0f, 1f), Vec3(0f, 1f, 0f)),
}

/**
 * 立方体某一面外侧的 HUD 面板位姿。
 *
 * @param face 所在面
 * @param centerM 面板中心（立方体本地坐标，米）
 * @param normal 面板正面法线（指向玩家）
 * @param right 面板右方向（单位向量）
 * @param up 面板上方向（单位向量）
 * @param distanceToPlayerM 玩家到该面平面的有符号距离（米，正值 = 在面外侧）
 */
data class ImmersiveHudPose(
    val face: ImmersiveCubeFace,
    val centerM: Vec3,
    val normal: Vec3,
    val right: Vec3,
    val up: Vec3,
    val distanceToPlayerM: Double,
)

package com.spacetraveler.telescope.adapter

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3
import com.spacetraveler.telescope.TelescopeApertureGeometry
import com.spacetraveler.telescope.TelescopeInstallation
import com.spacetraveler.telescope.TelescopeInstallPlacement
import com.spacetraveler.telescope.TelescopeMountScale
import com.spacetraveler.window.render.HostSurface
import com.spacetraveler.window.render.SurfaceKind
import com.spacetraveler.window.shape.Point2
import kotlin.math.abs

/**
 * 松手后的一次**重解**：换到哪面墙、锚点在哪、以及重解出来的整套安装。
 *
 * @param surface 选中的墙面（承载面）
 * @param installation 重解后的安装结果（球冠窗与装配档不变，位置 / 朝向按新墙重算）
 * @param anchorX 锚点在墙面平面坐标里的横向位置（米）：读数与日志用
 * @param distanceM 松手时窗心到该墙平面的垂直距离（米）
 */
data class TelescopeRelocation(
    val surface: HostSurface,
    val installation: TelescopeInstallation,
    val anchorX: Float,
    val distanceM: Float,
)

/**
 * 望远镜支架松手时的**落墙判定**（用户 2026-12-07 R5.3「松手重解球冠窗 + 重建挖孔」）。
 *
 * ## 输入是什么
 *
 * 拖动预览把整机与球冠窗一起平移了 [portholeCenterM] 这个量，所以"松手时窗心在哪"就够了：
 * 墙、锚点、朝向全部由它重新解出来。**不取手腕姿态** —— 望远镜是落地仪器，
 * 朝向只能是"正对某面墙"，让玩家用手腕把它拧斜会得到一台对着墙角、窗却还贴在墙上的机器。
 *
 * ## 四条判据（全部来自既有的安装口径，不另立标准）
 *
 * 1. 只考虑**竖直墙**（前后左右）：球冠窗与落地式支架都只在竖直墙面上成立；
 * 2. 窗心到墙平面的垂直距离 ≤ [TELESCOPE_RELOCATE_MAX_DISTANCE_M]；
 * 3. 锚点按"窗缘 + 窗框 + 安全余量"夹进墙面，并避开该墙上的真实舷窗
 *    （`TelescopeInstallPlacement.chooseWallAnchorX`，与首次安装同一条规则）；
 * 4. 重解出来的球冠必须 `accepted`（窗缘不超上限），否则这面墙装不下。
 *
 * 多条候选按"离墙更近 → 方位顺序"取第一条：拖到两张墙的夹角时，离得近的那张才是玩家的意图。
 *
 * ## 高度为什么不跟手
 *
 * 望远镜是落地式：装配根在**地面**上、窗心高由装配档 `s` 决定。拖动预览允许举起来（看得见反馈），
 * 但落墙时高度一律取**原安装的装配根高度** —— 否则松手会把一台望远镜挂到半空，
 * 下一次球冠窗与墙面挖孔也会跟着错位（挖孔区是按窗心算的）。
 */
object TelescopeRelocationResolver {

    /**
     * 松手时窗心离墙多远仍算"放得上去"（米）。
     *
     * 0.60 m ≈ 球冠窗缘半径（默认档 0.84 m）的七成：玩家把整机推到墙边、手停在前臂范围内
     * 就落在带内；再远说明他只是把望远镜搬到房间中间，不该被吸到任意一面墙上。
     * 这个数**没有真机实测**，调它只影响"多近才吸"。
     */
    const val TELESCOPE_RELOCATE_MAX_DISTANCE_M: Float = 0.60f

    /** 只允许这四种竖直墙（地板 / 天花板面装不了落地式望远镜）。 */
    private val VERTICAL_WALLS =
        setOf(SurfaceKind.FRONT, SurfaceKind.BACK, SurfaceKind.LEFT, SurfaceKind.RIGHT)

    /**
     * 由"松手时的窗心"重解一次安装。
     *
     * @param portholeCenterM 松手时球冠窗心的位置（米，Stage 坐标；已含拖动位移）
     * @param surfaces 本次房间扫描得到的全部承载面
     * @param mountScale 原安装的装配档（机器尺寸不变，只换位置 / 朝向）
     * @param assemblyHeightM 原安装的装配根高度（米，地面基准）：落墙后仍用这个高度
     * @param avoidPolygons 各墙真实舷窗的轮廓（墙面平面坐标；与首次安装同一份输入）
     * @param maxDistanceM 允许的离墙距离（米，默认 [TELESCOPE_RELOCATE_MAX_DISTANCE_M]）
     * @return 重解结果；没有任何一面墙放得下时返回 `null`（调用方应把整机写回原位）
     */
    fun resolve(
        portholeCenterM: Vec3,
        surfaces: List<HostSurface>,
        mountScale: TelescopeMountScale,
        assemblyHeightM: Double,
        avoidPolygons: List<List<Point2>> = emptyList(),
        maxDistanceM: Float = TELESCOPE_RELOCATE_MAX_DISTANCE_M,
    ): TelescopeRelocation? {
        val margin = wallMarginM(mountScale)
        val occupiedSpans = occupiedSpansX(avoidPolygons, margin)
        val candidates =
            surfaces
                .filter { it.kind in VERTICAL_WALLS }
                .map { surface -> surface to wallDistanceM(surface, portholeCenterM) }
                .filter { (_, distance) -> distance <= maxDistanceM }
                .sortedWith(compareBy({ it.second }, { it.first.kind.ordinal }))
        for ((surface, distance) in candidates) {
            val frame = surface.frame
            val planePoint = frame.toPlane(portholeCenterM)
            val anchorX =
                TelescopeInstallPlacement.chooseWallAnchorX(
                    desiredX = planePoint.x,
                    wallHalfWidthM = frame.halfWidthM,
                    marginM = margin,
                    occupiedSpansX = occupiedSpans,
                ) ?: continue
            val anchorOnWall = frame.toWorld(Point2(anchorX, 0f))
            val normal = frame.normalAxis
            val installation =
                runCatching {
                        TelescopeInstallPlacement.solve(
                            // y 取原装配根高度：落地式望远镜不许被挂到半空（见类注释）
                            wallAnchorM =
                                DoubleVec3(
                                    anchorOnWall.x.toDouble(),
                                    assemblyHeightM,
                                    anchorOnWall.z.toDouble(),
                                ),
                            wallNormalIntoRoom =
                                DoubleVec3(normal.x.toDouble(), 0.0, normal.z.toDouble()),
                            mountScale = mountScale,
                        )
                    }
                    .getOrNull() ?: continue
            if (!installation.aperture.accepted) continue
            return TelescopeRelocation(
                surface = surface,
                installation = installation,
                anchorX = anchorX,
                distanceM = distance,
            )
        }
        return null
    }

    /** 窗心到墙平面的垂直距离（米）：墙面法线是单位向量，点积即可。 */
    private fun wallDistanceM(surface: HostSurface, portholeCenterM: Vec3): Float =
        abs(Vec3.dot(portholeCenterM.minus(surface.frame.originM), surface.frame.normalAxis))

    /**
     * 墙面留边（米）= 这一档真正解出的窗缘半径 + 窗框宽 + 安全余量。
     *
     * 与首次安装（`TelescopeInstallationRig.wallMarginM`）同一条口径：
     * 用**实际窗缘**而不是上限，否则 2 m 宽的墙会把锚点无条件夹到墙心。
     */
    private fun wallMarginM(mountScale: TelescopeMountScale): Float {
        val rimRadiusM =
            runCatching {
                    TelescopeApertureGeometry.solve(
                        distanceM = mountScale.apertureDistanceM,
                        objectiveRadiusM = mountScale.apertureRadiusM,
                        thetaDegrees = TelescopeInstallPlacement.POINTING_HALF_ANGLE_DEGREES,
                        maxRimRadiusM = TelescopeApertureGeometry.TELESCOPE_RIM_RADIUS_LIMIT_M,
                    ).rimRadiusM
                }
                .getOrDefault(TelescopeApertureGeometry.TELESCOPE_RIM_RADIUS_LIMIT_M)
        return (rimRadiusM + TelescopeInstallationRig.BEZEL_WIDTH_M).toFloat() +
            TelescopeInstallationRig.WALL_MARGIN_M
    }

    /** 已占区间：真实舷窗轮廓的 x 范围，向外扩"窗缘 + 窗框 + 安全余量"（与首次安装一致）。 */
    private fun occupiedSpansX(
        avoidPolygons: List<List<Point2>>,
        marginM: Float,
    ): List<ClosedFloatingPointRange<Float>> =
        avoidPolygons.mapNotNull { polygon ->
            if (polygon.size < 3) {
                null
            } else {
                val minX = polygon.minOf { it.x } - marginM
                val maxX = polygon.maxOf { it.x } + marginM
                minX..maxX
            }
        }
}

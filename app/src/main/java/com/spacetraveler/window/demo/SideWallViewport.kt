package com.spacetraveler.window.demo

import android.util.Log
import com.spacetraveler.math.Vec3
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.model.PortholeStyle
import com.spacetraveler.window.render.HostSurface
import com.spacetraveler.window.render.SurfaceKind
import com.spacetraveler.window.session.PortholeRegistry
import com.spacetraveler.window.shape.EllipseShape
import com.spacetraveler.window.shape.Point2
import com.spacetraveler.window.shape.polygonCentroid

/**
 * 「侧舷窗」：默认布置里给**左墙 / 右墙**各开一扇圆形观察窗。
 *
 * ## 为什么是左右，而不是后墙（用户 2026-12-10 改口）
 *
 * 当天的前一条要求是「增加前后舷窗」，后舷窗按 `SurfaceKind.BACK` 落地；随后开发人员
 * 改为 **「增加前方，左右方位的舷窗，不要后舷窗」** ⇒ 后墙不装，左右各一扇。
 * 前方仍是那扇整墙风挡（`installMarkedWallViewport` / `installFlightViewport`），
 * 本函数只负责两侧。
 *
 * 舷窗只是视野，**不定义船头**：窗开在哪面墙上都不改变锚点模型姿态 `Δ` 与天空姿态 `A`，
 * 星尘流向也不随窗口增加而改变（`docs/design/flight-controls.md` §4）。
 *
 * ## 形状为什么是圆
 *
 * 「舷窗」的本义就是船侧的圆窗；同舱的前墙风挡是切角矩形 / 标点凸包，两侧再用矩形
 * 会与"整面墙开洞"混在一起，看不出这是两扇独立观察窗。圆也是采样段数最稳定的形状
 * （`EllipseShape.circle`，96 段采样已验证在边框带上不出缺口）。
 *
 * ## 尺寸：按墙取，但有上限
 *
 * | 常量 | 值 | 依据 |
 * | --- | --- | --- |
 * | [SIDE_WINDOW_RADIUS_RATIO] | 0.55 | 半径占「墙短边可用半尺寸」的 55% ⇒ 窗径约等于墙短边的 55%，小墙上仍留得下墙皮 |
 * | [SIDE_WINDOW_MAX_RADIUS_M] | 0.45 m | 直径 0.9 m（加 7 cm 边框约 1.04 m）。两扇侧窗的星空面积之和约为整墙窗的 1/6，Portal 开销可接受 |
 * | [SIDE_WINDOW_MIN_RADIUS_M] | 0.16 m | 直径 0.32 m；再小就不是观察窗而是窥视孔，宁可不装 |
 *
 * 窗心落在「玩家眼睛投到这面墙上」的位置（与五向观察窗同一口径），再夹进墙内，
 * 所以侧窗天然在视平线附近，转头就能看到。
 *
 * @param registry 舷窗注册表（唯一写者）
 * @param surface 承载面；`kind` 不是 [SurfaceKind.LEFT] / [SurfaceKind.RIGHT] 时拒绝
 * @param style 边框样式（带宽参与内缩计算）
 * @return 新建记录的 id；墙面太窄 / 退化时返回 `null`
 */
fun installSideWallViewport(
    registry: PortholeRegistry,
    surface: HostSurface,
    style: PortholeStyle = PortholeStyle(),
): Long? {
    if (!isSideWall(surface.kind)) {
        Log.w(TAG_SIDE_VIEWPORT, "SIDE-VIEWPORT: 承载面方位=${surface.kind.name} 不是左右墙，不开侧舷窗")
        return null
    }
    val frame = surface.frame
    val insetM = SURFACE_EDGE_MARGIN_M + style.thickness.bandWidthM
    val availableM = minOf(frame.halfWidthM, frame.halfHeightM) - insetM
    if (availableM <= 0f) {
        Log.w(TAG_SIDE_VIEWPORT, "SIDE-VIEWPORT: 墙 ${surface.describe()} 比边框还薄，不开侧舷窗")
        return null
    }
    val radiusM = minOf(availableM * SIDE_WINDOW_RADIUS_RATIO, SIDE_WINDOW_MAX_RADIUS_M)
    if (radiusM < SIDE_WINDOW_MIN_RADIUS_M) {
        Log.w(
            TAG_SIDE_VIEWPORT,
            "SIDE-VIEWPORT: 墙 ${surface.describe()} 太窄（可用半尺寸=${availableM.round2()} m，" +
                "半径只能是 ${radiusM.round2()} m < 下限 ${SIDE_WINDOW_MIN_RADIUS_M} m），不开侧舷窗",
        )
        return null
    }
    // 窗心 = 玩家眼睛在墙面上的投影，再夹进"窗 + 边框 + 留白"都放得下的范围。
    val projected = frame.toPlane(Vec3(0f, PLAYER_EYE_HEIGHT_M, 0f))
    val limitX = (frame.halfWidthM - radiusM - insetM).coerceAtLeast(0f)
    val limitY = (frame.halfHeightM - radiusM - insetM).coerceAtLeast(0f)
    val center = Point2(projected.x.coerceIn(-limitX, limitX), projected.y.coerceIn(-limitY, limitY))
    val outline = EllipseShape.circle(center, radiusM).outlinePolygon()
    val id = registry.allocateId()
    registry.add(
        PortholeRecord(
            id = id,
            state = PortholeState.REAL,
            // 程序铺的窗没有图元：凸包 / 圆的采样结果直接就是最终轮廓
            shapes = emptyList(),
            outline = outline,
            style = style,
            // 程序自动铺的窗：房间缩小后允许"放不进当前墙就按当前墙重铺"（与整墙窗同一口径）
            autoInstalled = true,
            host = surface.hostPlane,
            anchor = polygonCentroid(outline).takeIf { it.x.isFinite() && it.y.isFinite() } ?: center,
        ),
    )
    Log.i(
        TAG_SIDE_VIEWPORT,
        "SIDE-VIEWPORT: 侧舷窗已装上 id=$id 面=${surface.describe()} 半径=${radiusM.round2()} m " +
            "窗心=(${center.x.round2()}, ${center.y.round2()}) m 顶点=${outline.size}（默认布置，非船头）",
    )
    return id
}

/** 左右侧墙判定：只有 LEFT / RIGHT 算侧墙（前 / 后 / 顶 / 底都不走侧舷窗）。 */
internal fun isSideWall(kind: SurfaceKind): Boolean =
    kind == SurfaceKind.LEFT || kind == SurfaceKind.RIGHT

/** 半径占「墙短边可用半尺寸」的比例。见类型注释「尺寸」小节。 */
private const val SIDE_WINDOW_RADIUS_RATIO = 0.55f

/** 侧舷窗半径上限（米）。见类型注释「尺寸」小节。 */
private const val SIDE_WINDOW_MAX_RADIUS_M = 0.45f

/** 侧舷窗半径下限（米）。见类型注释「尺寸」小节。 */
private const val SIDE_WINDOW_MIN_RADIUS_M = 0.16f

/** 与舷窗其它模块同一个标签，方便一次筛出整条链路。 */
private const val TAG_SIDE_VIEWPORT = "SpaceTraveler"

/** 日志保留两位小数（米）。 */
private fun Float.round2(): String = String.format(java.util.Locale.US, "%.2f", this)

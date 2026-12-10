package com.spacetraveler.window.demo

import android.util.Log
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.model.PortholeStyle
import com.spacetraveler.window.render.HostSurface
import com.spacetraveler.window.session.PortholeRegistry
import com.spacetraveler.window.shape.Point2
import com.spacetraveler.window.shape.polygonCentroid

/**
 * 「整墙观察窗」：把**前墙几乎整面**开成一扇舷窗，作为飞船的船头。
 *
 * ## 为什么需要它
 *
 * 飞行的观感全靠"窗外星空随姿态转"。如果只开一扇 0.6 m 的小窗，
 * 转头 20° 就有大半视野落在墙上，看不出"飞船在动"，只能靠 HUD 读数。
 * 整墙窗让视野接近"驾驶舱前风挡"：转到哪里都能看到星。
 *
 * ## 形状为什么是**切角矩形**而不是正多边形
 *
 * - 正多边形（圆内接）在 2:1 的长墙上会上下留出大片墙皮，做不到"占据整面墙"；
 * - 纯矩形四角是 90°，与舱内其他几何形状没有区分度；
 * - 切角矩形（八边形，但横纵方向各自拉伸）既铺满墙，又保留"舷窗是几何形"的观感。
 *
 * 切角半径取**短边**的 [CORNER_CUT_RATIO]，保证在长墙上角部比例不失控。
 *
 * ## 与墙面留多少边
 *
 * 四周留 [WALL_EDGE_MARGIN_M]：窗边贴着墙边时，边框带（band）会有一半伸到墙外，
 * 在斜视角下能看到"边框切进墙里"。5 cm 与吸附规则里的边距一致。
 *
 * @param registry 舷窗注册表（唯一写者）
 * @param surface 承载面（这里用前墙）
 * @param style 边框样式
 * @return 新建记录的 id；墙面太小（放不下）时返回 null
 */
fun installFlightViewport(
    registry: PortholeRegistry,
    surface: HostSurface,
    style: PortholeStyle = PortholeStyle(),
): Long? {
    val frame = surface.frame
    val halfWidthM = frame.halfWidthM - WALL_EDGE_MARGIN_M - style.thickness.bandWidthM
    val halfHeightM = frame.halfHeightM - WALL_EDGE_MARGIN_M - style.thickness.bandWidthM

    if (halfWidthM < MIN_HALF_EXTENT_M || halfHeightM < MIN_HALF_EXTENT_M) {
        Log.w(
            TAG_FLIGHT_VIEWPORT,
            "FLIGHT-VIEWPORT: 墙面太小（${(frame.halfWidthM * 2f)}x${(frame.halfHeightM * 2f)} m），不开整墙窗",
        )
        return null
    }

    val cornerCutM = minOf(halfWidthM, halfHeightM) * CORNER_CUT_RATIO
    val outline = chamferedRectangle(halfWidthM, halfHeightM, cornerCutM)
    val id = registry.allocateId()
    registry.add(
        PortholeRecord(
            id = id,
            state = PortholeState.REAL,
            // 玩家没有编辑过形状，所以 `shapes` 为空，只有最终轮廓
            shapes = emptyList(),
            outline = outline,
            style = style,
            // 程序自动铺的整墙窗（同 `installMarkedWallViewport`），允许房间缩小后重铺
            autoInstalled = true,
            // 贴上墙：`PortholeScene` 会为它建一套星空
            host = surface.hostPlane,
            anchor = polygonCentroid(outline),
        ),
    )
    Log.i(
        TAG_FLIGHT_VIEWPORT,
        "FLIGHT-VIEWPORT: 整墙舷窗 id=$id 半宽=${halfWidthM.round2()} 半高=${halfHeightM.round2()} " +
            "切角=${cornerCutM.round2()} 面=${surface.describe()}",
    )
    return id
}

/**
 * 以原点为中心的切角矩形轮廓（逆时针）。
 *
 * 顶点顺序必须是一个**简单多边形**（不自交）：`PortholeSolid` 的三角化按这个顺序走。
 *
 * @param halfWidthM 半宽（米）
 * @param halfHeightM 半高（米）
 * @param cornerCutM 每个角切掉的长度（米）
 * @return 8 个顶点的轮廓
 */
internal fun chamferedRectangle(halfWidthM: Float, halfHeightM: Float, cornerCutM: Float): List<Point2> {
    val cut = cornerCutM.coerceAtMost(minOf(halfWidthM, halfHeightM) * 0.5f)
    return listOf(
        Point2(-halfWidthM + cut, -halfHeightM),
        Point2(halfWidthM - cut, -halfHeightM),
        Point2(halfWidthM, -halfHeightM + cut),
        Point2(halfWidthM, halfHeightM - cut),
        Point2(halfWidthM - cut, halfHeightM),
        Point2(-halfWidthM + cut, halfHeightM),
        Point2(-halfWidthM, halfHeightM - cut),
        Point2(-halfWidthM, -halfHeightM + cut),
    )
}

private const val TAG_FLIGHT_VIEWPORT = "SpaceTraveler"

/** 切角长度占短边的比例：0.18 让角部看起来像"倒角"而不是"圆角"。 */
private const val CORNER_CUT_RATIO = 0.18f

/** 窗边与墙边的最小离距（米）：5 cm，与吸附规则的边距一致。 */
private const val WALL_EDGE_MARGIN_M = 0.05f

/**
 * 墙面能开口的最小半尺寸（米）。
 *
 * 0.25 m：再小就不是"观察窗"了，退化成一扇小舷窗；此时宁可不建，
 * 让玩家自己在舷窗应用里画（也避免把墙撑爆）。
 */
private const val MIN_HALF_EXTENT_M = 0.25f

/** 日志保留两位小数（米）。 */
private fun Float.round2(): String = String.format(java.util.Locale.US, "%.2f", this)

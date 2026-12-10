package com.spacetraveler.window.demo

import android.util.Log
import com.spacetraveler.room.WallPatch
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.model.PortholeStyle
import com.spacetraveler.window.render.HostSurface
import com.spacetraveler.window.session.PortholeRegistry
import com.spacetraveler.window.shape.HullShape
import com.spacetraveler.window.shape.Point2

/**
 * 「整墙标点几何窗」：把一面墙的**实际可用范围**撒成一圈标点，取凸包当作舷窗轮廓。
 *
 * ## 与 [installFlightViewport] 的区别
 *
 * | | 切角矩形（旧） | 标点几何（本函数） |
 * | --- | --- | --- |
 * | 形状来源 | 写死的八边形，四角一律切掉 | 墙面上"有墙皮"的采样点凸包 |
 * | 铺满程度 | 四角露出墙皮 | 满铺；缺角处随墙面缺口斜切 |
 * | 依赖数据 | 只需要矩形框 | 有网格补丁时贴合，没有时退化成矩形 |
 *
 * 现在默认用这一个：需求是"覆盖一整面墙壁"，切角矩形的四个角恰好是不覆盖的地方。
 *
 * ## 与玩家的关系
 *
 * 用的就是玩家画窗那套规则（打点 → 凸包，ADR-0006 D3），只是点由程序撒。
 * 所以它在语义上仍然是"标点几何舷窗"，而不是另一套形状系统。
 *
 * @param registry 舷窗注册表（唯一写者）
 * @param surface 承载面（必须是墙；地板/天花板不走这条路径）
 * @param patches 这面墙的真实网格补丁（`WallPlane.patches`）；空 = 整面都算有墙皮
 * @param style 边框样式（带宽参与内缩计算）
 * @return 新建记录的 id；墙面太小 / 采样点不足时返回 `null`（调用方回退到切角矩形）
 */
fun installMarkedWallViewport(
    registry: PortholeRegistry,
    surface: HostSurface,
    patches: List<WallPatch> = emptyList(),
    style: PortholeStyle = PortholeStyle(),
): Long? {
    val insetM = WALL_EDGE_MARGIN_M + style.thickness.bandWidthM
    val samplePoints =
        markedWallSamplePoints(
            halfWidthM = surface.frame.halfWidthM,
            halfHeightM = surface.frame.halfHeightM,
            edgeInsetM = insetM,
            patches = patches,
        )
    val hull = HullShape.fromPoints(samplePoints)
    if (hull == null) {
        Log.w(
            TAG_MARKED_VIEWPORT,
            "MARKED-VIEWPORT: 墙面放不下（半尺寸 ${surface.frame.halfWidthM}x" +
                "${surface.frame.halfHeightM} m，内缩 $insetM m，采样点 ${samplePoints.size} 个），" +
                "不开整墙窗",
        )
        return null
    }

    val id = registry.allocateId()
    registry.add(
        PortholeRecord(
            id = id,
            state = PortholeState.REAL,
            // 玩家没有逐点标过，`shapes` 为空；凸包结果直接是最终轮廓
            shapes = emptyList(),
            outline = hull.outlinePolygon(),
            style = style,
            // 程序自动铺的整墙窗：房间缩小后允许"放不进当前墙就按当前墙重铺"（2026-12-10）
            autoInstalled = true,
            host = surface.hostPlane,
            anchor = hull.centroid,
        ),
    )
    val outline = hull.outlinePolygon()
    Log.i(
        TAG_MARKED_VIEWPORT,
        "MARKED-VIEWPORT: 整墙标点窗 id=$id 顶点=${outline.size} " +
            "采样点=${samplePoints.size} " +
            "窗范围 x∈[${outline.minOf { it.x }.round2()}, ${outline.maxOf { it.x }.round2()}] " +
            "y∈[${outline.minOf { it.y }.round2()}, ${outline.maxOf { it.y }.round2()}] m " +
            "墙半尺寸=${surface.frame.halfWidthM.round2()}x${surface.frame.halfHeightM.round2()} m " +
            "内缩=${insetM.round2()} m 面=${surface.describe()}",
    )
    return id
}

/** 墙边到窗边的最小留白（米）：5 cm，与吸附规则的边距一致。 */
private const val WALL_EDGE_MARGIN_M = 0.05f

private const val TAG_MARKED_VIEWPORT = "SpaceTraveler"

/** 日志保留两位小数（米）。 */
private fun Float.round2(): String = String.format(java.util.Locale.US, "%.2f", this)

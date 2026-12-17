package com.spacetraveler.window.session

import com.spacetraveler.math.Vec3
import com.spacetraveler.room.WallPatch
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.render.HostSurface
import com.spacetraveler.window.shape.Point2
import kotlin.math.sqrt

/**
 * 长按 Home 回正（系统重置视野）时，把所有舷窗重新吸附到最近的墙面上。
 *
 * ## 规则
 *
 * 1. 有承载面的真实 / 虚拟舷窗按当前世界位置找**最近的有效墙面**（距离含墙面边界与
 *    真实网格补丁，门洞 / 没有墙皮的区域不会被误选）；
 * 2. 重心夹进目标墙的边界并保留 [WALL_RESET_MARGIN_M] 留白；墙有网格补丁时夹进最近的
 *    补丁，不允许落在门洞里；
 * 3. 吸附完成后交给 [separateRealWindows]：编号靠后的真实窗若压住已有窗，按设计 §6.2
 *    沿墙面法线朝玩家方向每步挤出 `10 cm`，转为悬浮窗。
 *
 * @param records 当前全部舷窗
 * @param surfaces 当前房间承载面（地板 / 天花板会被忽略，只吸到墙上）
 * @param eye 玩家眼睛位置（米，内容空间），决定重叠挤出的朝向
 * @return 吸附并处理过重叠后的记录；墙面列表为空时原样返回
 */
internal fun resnapRealWindowsToWalls(
    records: List<PortholeRecord>,
    surfaces: List<HostSurface>,
    eye: Vec3,
    marginM: Float = WALL_RESET_MARGIN_M,
): List<PortholeRecord> {
    val walls = surfaces.filter { it.isWall }
    if (walls.isEmpty() || records.isEmpty()) return records
    val snapped = records.map { record ->
        if (record.host == null) record else snapWindowToNearestWall(record, walls, surfaces, marginM)
    }
    return separateRealWindows(snapped, surfaces, eye)
}

/**
 * 舷窗重心距墙边的最小留白（米）。
 *
 * 5 cm：与换墙 / 叠加图元 / 存档恢复同一档，避免刚吸上的窗立刻被 D10 判成"重心出墙"，
 * 也大于房间扫描的厘米级抖动。
 */
internal const val WALL_RESET_MARGIN_M = 0.05f

/**
 * 把一扇窗移动到距它当前世界位置最近的那面墙上。
 *
 * 距离按"世界中心到墙面候选落点的三维距离"算，因此墙边 / 拐角处选到的是真正最近的墙。
 * 原窗所在的临时空中平面（`spatialFrame`）也会被当作世界位置来源，但不会成为候选墙。
 */
private fun snapWindowToNearestWall(
    record: PortholeRecord,
    walls: List<HostSurface>,
    allSurfaces: List<HostSurface>,
    marginM: Float,
): PortholeRecord {
    val host = record.host ?: return record
    val sourceFrame = host.frameOn(allSurfaces) ?: return record
    val worldCenter = sourceFrame.toWorld(record.anchor)
    var bestSurface: HostSurface? = null
    var bestAnchor: Point2? = null
    var bestDistanceSquared = Float.POSITIVE_INFINITY
    for (wall in walls) {
        val projected = wall.frame.toPlane(worldCenter)
        val anchor = nearestPointOnWall(projected, wall, marginM) ?: continue
        val candidateWorld = wall.frame.toWorld(anchor)
        val distanceSquared = (candidateWorld - worldCenter).lengthSquared()
        if (distanceSquared < bestDistanceSquared) {
            bestDistanceSquared = distanceSquared
            bestSurface = wall
            bestAnchor = anchor
        }
    }
    val target = bestSurface ?: return record
    val targetAnchor = bestAnchor ?: return record
    // 已贴在同一面墙且落点没变：保持原记录逐位不变，避免投影往返的浮点抖动触发重复写盘。
    if (record.isAttachedToWall && host.planeId == target.planeId &&
        kotlin.math.abs(targetAnchor.x - record.anchor.x) < 0.0001f &&
        kotlin.math.abs(targetAnchor.y - record.anchor.y) < 0.0001f) {
        return record
    }
    return if (record.isVirtual) {
        val delta = targetAnchor - record.anchor
        record.copy(
            shapes = record.shapes.map { it.translated(delta) },
            host = target.hostPlane,
            anchor = targetAnchor,
        )
    } else {
        val right = sourceFrame.rightAxis
        val x = Vec3.dot(right, target.frame.rightAxis)
        val y = Vec3.dot(right, target.frame.upAxis)
        val length = sqrt(x * x + y * y)
        val outline =
            if (length < 0.001f) {
                record.outline.map { it + (targetAnchor - record.anchor) }
            } else {
                record.outline.map { point ->
                    val offset = point - record.anchor
                    targetAnchor + Point2(
                        (x * offset.x - y * offset.y) / length,
                        (y * offset.x + x * offset.y) / length,
                    )
                }
            }
        record.copy(outline = outline, host = target.hostPlane, anchor = targetAnchor)
    }
}

/**
 * 在墙面矩形（四边留 [marginM]）与真实网格补丁的交集里找距 [point] 最近的点。
 *
 * 墙面有补丁时只在补丁内取点（门洞 / 缺口不可吸附）；补丁太窄导致留白后无交集时，
 * 退回按原边界夹取，至少仍落在真实补丁上。
 *
 * @return 最近落点（墙平面坐标，米）；`null` = 这面墙没有可用网格
 */
private fun nearestPointOnWall(
    point: Point2,
    wall: HostSurface,
    marginM: Float,
): Point2? {
    val host = wall.hostPlane
    val limitX = (host.halfWidthM - marginM).coerceAtLeast(0f)
    val limitY = (host.halfHeightM - marginM).coerceAtLeast(0f)
    val regions = wallRectRegions(wall.patches, limitX, limitY)
    val fallback =
        if (regions.isEmpty() && wall.patches.isNotEmpty()) {
            wallRectRegions(wall.patches, host.halfWidthM.coerceAtLeast(0f), host.halfHeightM.coerceAtLeast(0f))
        } else {
            emptyList()
        }
    val usable = regions.ifEmpty { fallback }.ifEmpty {
        if (wall.patches.isEmpty()) {
            listOf(WallPatch(-limitX, limitX, -limitY, limitY))
        } else {
            emptyList()
        }
    }
    if (usable.isEmpty()) return null
    return usable
        .map { patch ->
            Point2(
                point.x.coerceIn(patch.minU, patch.maxU),
                point.y.coerceIn(patch.minV, patch.maxV),
            )
        }
        .minByOrNull { candidate ->
            val dx = candidate.x - point.x
            val dy = candidate.y - point.y
            dx * dx + dy * dy
        }
}

/** 把所有真实网格补丁夹进墙面边界外扩后的矩形，返回非空交集。 */
private fun wallRectRegions(
    patches: List<WallPatch>,
    limitX: Float,
    limitY: Float,
): List<WallPatch> =
    patches.mapNotNull { patch ->
        val minU = maxOf(patch.minU, -limitX)
        val maxU = minOf(patch.maxU, limitX)
        val minV = maxOf(patch.minV, -limitY)
        val maxV = minOf(patch.maxV, limitY)
        if (minU <= maxU && minV <= maxV) WallPatch(minU, maxU, minV, maxV) else null
    }

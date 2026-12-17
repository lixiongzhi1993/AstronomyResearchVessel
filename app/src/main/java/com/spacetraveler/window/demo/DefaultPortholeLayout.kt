package com.spacetraveler.window.demo

import com.spacetraveler.math.Vec3
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.model.PortholeStyle
import com.spacetraveler.window.render.RoomSurfaceSet
import com.spacetraveler.window.render.SurfaceKind
import com.spacetraveler.window.session.PortholeRegistry
import com.spacetraveler.window.shape.Point2

private const val GOLDEN_RATIO = 1.618034f
private const val DEFAULT_WIDTH_M = 2.2f

/**
 * 首次有可用墙时提交一扇普通实窗。返回内容空间的窗心（米），只用于首次瞄准。
 * nextId 随布置保存，玩家删空后的空表也有历史。没有墙时不消耗编号，等后续扫描。
 */
internal fun installDefaultPortholes(
    registry: PortholeRegistry,
    surfaces: RoomSurfaceSet,
    eyeM: Vec3,
    forward: Vec3,
): Vec3? {
    if (registry.peekNextId() != 1L || registry.snapshot().isNotEmpty()) return null
    val front = surfaces.first(SurfaceKind.FRONT) ?: return null
    val frame = front.frame
    val style = PortholeStyle()
    val availableX = frame.halfWidthM - style.thickness.bandWidthM
    val availableY = frame.halfHeightM - style.thickness.bandWidthM
    val x = minOf(DEFAULT_WIDTH_M / 2f, availableX, availableY * GOLDEN_RATIO)
    if (x < .15f) return null
    val y = x / GOLDEN_RATIO
    // 将水平视线投到墙面，给边框留出空间。窄墙等比缩小。
    val horizontal = Vec3(forward.x, 0f, forward.z).normalized()
    val incidence = Vec3.dot(horizontal, frame.normalAxis)
    val distance = Vec3.dot(frame.originM - eyeM, frame.normalAxis)
    val hit = if (kotlin.math.abs(incidence) > .001f && distance / incidence > 0f)
        eyeM + horizontal * (distance / incidence) else eyeM
    val aim = frame.toPlane(hit)
    val dx = availableX - x
    val dy = (availableY - y).coerceAtLeast(0f)
    val center = Point2(aim.x.coerceIn(-dx, dx), aim.y.coerceIn(-dy, dy))
    val corners = listOf(Point2(-x, -y), Point2(x, -y), Point2(x, y), Point2(-x, y))
    registry.add(PortholeRecord(
        id = registry.allocateId(), state = PortholeState.REAL, shapes = emptyList(),
        outline = corners.map { it + center }, style = style, host = front.hostPlane, anchor = center,
    ))
    return frame.toWorld(center)
}

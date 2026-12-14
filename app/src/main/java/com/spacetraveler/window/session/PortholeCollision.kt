package com.spacetraveler.window.session

import com.spacetraveler.math.Vec3
import com.spacetraveler.window.render.HostSurface
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.shape.Point2
import com.spacetraveler.window.shape.regionsOverlap

/**
 * 真实舷窗之间的**体积碰撞**（同一面墙上不能叠放两扇真实窗）。
 *
 * ## 为什么只判 REAL
 *
 * 虚拟窗的重叠是**融合**的前提（ADR-0006：同平面重叠 → 并成一扇真实窗）。
 * 把所有重叠都禁掉，玩家就再也拼不出多图元的窗。真实窗已经是融合结果，
 * 再叠一扇真实窗只可能是移动 / 换墙造成的，必须拒绝。
 *
 * ## 判据
 *
 * 用墙面平面坐标下的外轮廓求"正面积交"：[regionsOverlap] 已经把"只贴边"排除掉。
 * 两扇窗在**不同墙**上不算碰撞（`host` 的平面 id 不同）。
 */
object PortholeCollision {

    /**
     * 这扇窗如果放到 [outline] 的位置，会不会撞上别的真实窗。
     *
     * @param record 被移动 / 换墙的窗（用它的 id、host、state 判断）
     * @param outline 目标位置的外轮廓（墙面平面坐标，米）
     * @param records 当前全部舷窗
     * @return 是否与另一扇**真实窗**正面积重叠
     */
    fun overlapsAnotherRealWindow(
        record: PortholeRecord,
        outline: List<Point2>,
        records: List<PortholeRecord>,
        walls: List<HostSurface> = emptyList(),
    ): Boolean {
        if (record.state != PortholeState.REAL) return false
        val host = record.host ?: return false
        if (outline.size < 3) return false
        return records.any { other ->
            if (other.id == record.id || other.isVirtual) return@any false
            val target = other.host ?: return@any false
            val projected = if (host.planeId == target.planeId) regionOutline(other) else {
                // Distinct finished workspaces can occupy the same physical plane.
                val a = host.spatialFrame ?: walls.find { it.planeId == host.planeId }?.frame ?: return@any false
                val b = target.spatialFrame ?: walls.find { it.planeId == target.planeId }?.frame ?: return@any false
                if (kotlin.math.abs(Vec3.dot(a.normalAxis,b.normalAxis)) < .999f ||
                    kotlin.math.abs(Vec3.dot(a.normalAxis,b.originM - a.originM)) > .04f) return@any false
                other.outline.map { a.toPlane(b.toWorld(it)) }
            }
            runCatching { regionsOverlap(outline, projected) }.getOrDefault(false)
        }
    }
}

package com.spacetraveler.window.session

import com.spacetraveler.window.render.HostSurface
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.shape.Point2
import com.spacetraveler.window.shape.regionsOverlap

/** 真实窗以共面轮廓的正面积相交为准。编辑中的虚拟窗留到完成时做并集。 */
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
            val projected = other.projectTo(host, walls)?.outline ?: return@any false
            runCatching { regionsOverlap(outline, projected) }.getOrDefault(false)
        }
    }
}

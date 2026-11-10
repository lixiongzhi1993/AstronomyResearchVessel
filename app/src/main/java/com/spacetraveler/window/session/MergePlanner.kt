package com.spacetraveler.window.session

import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.model.PortholeStyle
import com.spacetraveler.window.shape.Point2
import com.spacetraveler.window.shape.polygonCentroid
import com.spacetraveler.window.shape.regionsOverlap
import com.spacetraveler.window.shape.unionPolygons

/**
 * 一次"融合保存"的完整计划。
 *
 * 计划是**纯数据**：可以只算不执行（给平板做"现在能不能融合"的预览），
 * 也可以交给 `PortholeRegistry.applyMerge` 一次性落地。
 *
 * @param consumedIds 会被这次融合吃掉的全部舷窗 id（虚拟的与真实的都算）
 * @param mergedRecord 融合产生的新真实舷窗（已带好 id）
 * @param centroidInsideWall 新轮廓的重心是否还在原墙面范围内。
 *   `false` 时 [mergedRecord] 的 `host` 已经是 `null`（脱离墙面），
 *   下一次融合会失败，必须重新吸附（ADR-0006 D10）
 */
data class MergePlan(
    val consumedIds: List<Long>,
    val mergedRecord: PortholeRecord,
    val centroidInsideWall: Boolean,
)

/**
 * 融合保存的规划器（ADR-0006 D7/D9/D10/D12）。
 *
 * 只做计算，不改任何状态 —— 这样"能不能融合""融合后长什么样"都能在单测里断言。
 *
 * ## 规则
 *
 * 1. 触发者必须是 `CONFIRMED` 的虚拟舷窗，且**已吸附在墙面上**（D9）；
 * 2. 参与融合的是"同一平面上、由重叠关系连成一片"的整组：
 *    - 真实舷窗（`REAL`）全部纳入；
 *    - 已确定的虚拟舷窗（`CONFIRMED`）纳入；
 *    - **编辑中（`EDITING`）的虚拟舷窗不纳入** —— 那是玩家还没确定的草稿，
 *      顺手吃掉它等于销毁正在编辑的工作；
 * 3. 组内至少要有 1 个真实舷窗，否则只是"多个虚拟叠着"，不产生真实舷窗；
 * 4. 并集后只剩一条外轮廓（组内连通）；不连通说明数据异常，拒绝融合；
 * 5. 样式取组内**真实舷窗中面积最大者**（面积相同取 id 小的）—— D12「真实为准」的落地细则；
 * 6. 融合后重心不在墙内 → 新舷窗 `host = null`（脱离墙面），D10。
 */
object MergePlanner {

    /**
     * 计算融合计划。
     *
     * @param records 当前全部舷窗（只读）
     * @param triggerId 玩家点了"融合保存"的那一扇（必须是 `CONFIRMED` 虚拟舷窗）
     * @param newId 新真实舷窗要用的 id（由 `PortholeRegistry` 分配，避免规划器持有可变状态）
     * @return 不能融合时返回 null（原因写在调用方日志里，这里不抛异常）
     */
    fun plan(records: List<PortholeRecord>, triggerId: Long, newId: Long): MergePlan? {
        val trigger = records.firstOrNull { it.id == triggerId } ?: return null
        if (trigger.state != PortholeState.CONFIRMED) return null
        val host = trigger.host ?: return null

        val candidates = records.filter { candidate ->
            candidate.id != triggerId &&
                candidate.host?.planeId == host.planeId &&
                (candidate.state == PortholeState.REAL || candidate.state == PortholeState.CONFIRMED)
        }

        val group = collectOverlapGroup(trigger, candidates)
        if (group.none { it.state == PortholeState.REAL }) return null

        val mergedPolygons = group.flatMap { regionPolygons(it) }
        val union = unionPolygons(mergedPolygons)
        if (union.outerLoops.size != 1) return null
        val outline: List<Point2> = union.largestOuterLoop() ?: return null

        val anchor = polygonCentroid(outline)
        val centroidInsideWall = host.contains(anchor)
        val style = pickStyleFromRealMembers(group)

        val mergedRecord = PortholeRecord(
            id = newId,
            state = PortholeState.REAL,
            shapes = emptyList(),
            outline = outline,
            style = style,
            // 重心出墙 → 脱离墙面：下一次融合直接失败，必须先重新吸附（D10）
            host = if (centroidInsideWall) host else null,
            anchor = anchor,
        )
        return MergePlan(
            consumedIds = group.map { it.id },
            mergedRecord = mergedRecord,
            centroidInsideWall = centroidInsideWall,
        )
    }

    /**
     * 从 [trigger] 出发，按"区域重叠"关系做连通扩张。
     *
     * 传递性很重要：A 与 B 重叠、B 与 C 重叠，即使 A 与 C 不重叠，
     * 融合后也是一个整体（否则会留下一条"缝"）。
     */
    private fun collectOverlapGroup(
        trigger: PortholeRecord,
        candidates: List<PortholeRecord>,
    ): List<PortholeRecord> {
        val group = ArrayList<PortholeRecord>()
        val visited = HashSet<Long>()
        val pending = ArrayDeque<PortholeRecord>()

        group += trigger
        visited += trigger.id
        pending += trigger

        while (pending.isNotEmpty()) {
            val current = pending.removeFirst()
            val currentPolygons = regionPolygons(current)
            for (candidate in candidates) {
                if (candidate.id in visited) continue
                val candidatePolygons = regionPolygons(candidate)
                val overlaps = currentPolygons.any { first ->
                    candidatePolygons.any { second -> regionsOverlap(first, second) }
                }
                if (!overlaps) continue
                visited += candidate.id
                group += candidate
                pending += candidate
            }
        }
        return group
    }

    /**
     * 取融合后的边框样式：真实舷窗中面积最大的那个；面积相同取 id 小的。
     *
     * 确定性很重要——同样的场景重复融合必须得到同样的样式，不能依赖列表顺序。
     */
    private fun pickStyleFromRealMembers(group: List<PortholeRecord>): PortholeStyle {
        val realMembers = group.filter { it.state == PortholeState.REAL }
        return realMembers
            .sortedWith(compareByDescending<PortholeRecord> { regionArea(it) }.thenBy { it.id })
            .first()
            .style
    }
}

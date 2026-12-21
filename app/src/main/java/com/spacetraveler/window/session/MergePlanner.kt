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
 * 计划一旦成立，新舷窗**一定是吸附在墙上的**：重心出墙的情况在 [MergePlanner.evaluate]
 * 里就被拒掉了（`MergeRefusal.CENTROID_OUT_OF_WALL`），不会产出 `host = null` 的悬空窗。
 *
 * @param consumedIds 会被这次融合吃掉的全部舷窗 id（虚拟的与真实的都算）
 * @param mergedRecord 融合产生的新真实舷窗（已带好 id，`host` 非空）
 */
data class MergePlan(
    val consumedIds: List<Long>,
    val mergedRecord: PortholeRecord,
)

/**
 * 融合被拒的原因。
 *
 * 逐条对应 [MergePlanner.evaluate] 的拒绝分支：界面拿到枚举再翻成一句人话，
 * 不在几何层拼中文（英文界面要能换一套措辞）。
 */
enum class MergeRefusal {
    /** 找不到触发的那扇窗（或当前根本没有编辑中的窗）。 */
    TRIGGER_MISSING,

    /** 触发者还没「图形确定」（`EDITING`）。 */
    TRIGGER_NOT_CONFIRMED,

    /** 触发者是真实舷窗 —— 真实窗只能复制、不能再融合。 */
    TRIGGER_IS_REAL,

    /** 触发者没有吸附在墙面上（悬浮窗没有平面可做二维布尔运算）。 */
    TRIGGER_FLOATING,

    /** 整组里一扇真实舷窗都没有：融合不会凭空造出真实窗。 */
    NO_REAL_MEMBER,

    /** 并集不是一条外轮廓（图形不连通 / 数据异常）。 */
    NOT_CONNECTED,

    /** 融合后新轮廓的**面积重心会出墙**：拒绝并提示，不产出脱离墙面的窗。 */
    CENTROID_OUT_OF_WALL,
}

/** 融合判定的结果：要么拿到计划，要么拿到拒绝原因。 */
sealed interface MergeOutcome {
    /** 可以融合，[plan] 可直接交给 `applyMerge`。 */
    data class Done(val plan: MergePlan) : MergeOutcome

    /** 不能融合，[reason] 就是为什么。 */
    data class Refused(val reason: MergeRefusal) : MergeOutcome
}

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
 * 6. 融合后重心不在墙内 → **拒绝这次融合**（D10 修订：2026-11-24 起不再产出 `host = null`
 *    的悬空窗，见 [MergeRefusal.CENTROID_OUT_OF_WALL]）。
 */
object MergePlanner {

    /**
     * 计算融合计划（只关心"能不能成"时用这个；要原因用 [refusal]）。
     *
     * @param records 当前全部舷窗（只读）
     * @param triggerId 玩家点了"融合保存"的那一扇（必须是 `CONFIRMED` 虚拟舷窗）
     * @param newId 新真实舷窗要用的 id（由 `PortholeRegistry` 分配，避免规划器持有可变状态）
     * @return 不能融合时返回 null（原因见 [refusal]）
     */
    fun plan(records: List<PortholeRecord>, triggerId: Long, newId: Long): MergePlan? =
        (evaluate(records, triggerId, newId) as? MergeOutcome.Done)?.plan

    /**
     * 现在融合会被拒的原因；可以融合时返回 null。
     *
     * 纯只读判定，不改任何状态，可以每帧调（平板用它决定按钮是否可点）。
     *
     * @param records 当前全部舷窗（只读）
     * @param triggerId 触发者 id；`null` 表示当前没有编辑中的窗
     */
    fun refusal(records: List<PortholeRecord>, triggerId: Long?): MergeRefusal? {
        if (triggerId == null) return MergeRefusal.TRIGGER_MISSING
        // 只需要原因，不需要真的分配 id：传 0 不会影响任何判定分支
        val outcome = evaluate(records, triggerId, newId = 0L)
        return (outcome as? MergeOutcome.Refused)?.reason
    }

    /**
     * 融合判定的唯一入口：计划或原因，二者必居其一。
     *
     * @param records 当前全部舷窗（只读）
     * @param triggerId 玩家点了"融合保存"的那一扇
     * @param newId 新真实舷窗要用的 id
     */
    fun evaluate(records: List<PortholeRecord>, triggerId: Long, newId: Long, allowStandalone: Boolean = false): MergeOutcome {
        val trigger = records.firstOrNull { it.id == triggerId }
            ?: return MergeOutcome.Refused(MergeRefusal.TRIGGER_MISSING)
        if (trigger.state == PortholeState.REAL) {
            return MergeOutcome.Refused(MergeRefusal.TRIGGER_IS_REAL)
        }
        if (trigger.state != PortholeState.CONFIRMED) {
            return MergeOutcome.Refused(MergeRefusal.TRIGGER_NOT_CONFIRMED)
        }
        val host = trigger.host ?: return MergeOutcome.Refused(MergeRefusal.TRIGGER_FLOATING)

        val candidates = records.filter { candidate ->
            candidate.id != triggerId &&
                candidate.host?.planeId == host.planeId &&
                (candidate.state == PortholeState.REAL || candidate.state == PortholeState.CONFIRMED)
        }

        val group = collectOverlapGroup(trigger, candidates)
        if (!allowStandalone && group.none { it.state == PortholeState.REAL }) {
            return MergeOutcome.Refused(MergeRefusal.NO_REAL_MEMBER)
        }

        val mergedPolygons = group.flatMap { regionPolygons(it) }
        val union = unionPolygons(mergedPolygons)
        if (union.outerLoops.size != 1) {
            return MergeOutcome.Refused(MergeRefusal.NOT_CONNECTED)
        }
        val outline: List<Point2> = union.largestOuterLoop()
            ?: return MergeOutcome.Refused(MergeRefusal.NOT_CONNECTED)

        val anchor = polygonCentroid(outline)
        // 重心出墙 = 新窗没法说"由这面墙承载"。旧实现把它写成 host=null 交给渲染，
        // 得到的是一扇位置越界、显示背面玻璃的悬空窗；现在直接拒绝，让玩家先把窗挪回墙内。
        if (host.spatialFrame == null && !host.contains(anchor)) {
            return MergeOutcome.Refused(MergeRefusal.CENTROID_OUT_OF_WALL)
        }
        val style = pickStyleFromRealMembers(group)

        val mergedRecord = PortholeRecord(
            id = newId,
            state = PortholeState.REAL,
            shapes = emptyList(),
            outline = outline,
            style = style,
            host = host,
            anchor = anchor,
        )
        return MergeOutcome.Done(
            MergePlan(consumedIds = group.map { it.id }, mergedRecord = mergedRecord),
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
        return realMembers.ifEmpty { group }
            .sortedWith(compareByDescending<PortholeRecord> { regionArea(it) }.thenBy { it.id })
            .first()
            .style
    }
}

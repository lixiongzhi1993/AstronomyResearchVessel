package com.spacetraveler.telescope

import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.warp.WarpDescent

/**
 * 望远镜在当前宇宙状态下"能不能继续往里看"的结论。
 *
 * @param kind 结构层级
 * @param id 结构 id
 * @param canDescend 是否还有可解析的下一级
 * @param reason 一句话依据（读数 / 日志直接打印）
 */
data class TelescopeReachVerdict(
    val kind: WarpTargetKind,
    val id: String,
    val canDescend: Boolean,
    val reason: String,
)

/**
 * **可达层级**：望远镜不能自己生成宇宙，只能问已经建好的目标表。
 *
 * ## 唯一判据
 *
 * `childrenOf` + `WarpDescent.isDockingTerminal`。**不许**直接调用
 * `ProceduralUniverse.galaxiesOf` / `systemsOf` —— 那两个函数**无条件生成**，
 * 关掉「开启虚拟天体」之后照样能钻进去，玩家会看到"星图说没有、望远镜说有"的两套宇宙
 * （方案 §5.6）。
 *
 * ## 哪些层级算"可进入"
 *
 * - 星系团 / 星系：有下一级成员 ⇒ 可以继续；
 * - 行星系：**终点**（系内不再跃迁，只有系内飞行）；
 * - 恒星 / 行星 / 黑洞等星体：不是可跃迁结构，`canDescend = false`
 *   （它们仍可被准星**锁定**，但"锁定"与"进入"是两件事）。
 */
object TelescopeReach {

    /**
     * 判定一个结构还能不能继续下潜。
     *
     * @param kind 结构层级
     * @param id 结构 id
     * @param childrenOf 子结构查询（组合根传 `WarpTargeting::childrenOf`；领域层不认识星图）
     */
    fun canDescend(
        kind: WarpTargetKind,
        id: String,
        childrenOf: (String) -> List<WarpTarget>,
    ): Boolean =
        when (kind) {
            WarpTargetKind.GALAXY_CLUSTER,
            WarpTargetKind.GALAXY,
            WarpTargetKind.PLANETARY_SYSTEM,
            -> !WarpDescent.isDockingTerminal(kind, id, childrenOf)
            else -> false
        }

    /**
     * 带原因的结论（读数直接用）。
     *
     * @param kind 结构层级
     * @param id 结构 id
     * @param childrenOf 子结构查询
     */
    fun evaluate(
        kind: WarpTargetKind,
        id: String,
        childrenOf: (String) -> List<WarpTarget>,
    ): TelescopeReachVerdict {
        val canDescend = canDescend(kind, id, childrenOf)
        val reason = when {
            kind == WarpTargetKind.PLANETARY_SYSTEM -> "行星系是终点（系内不再跃迁）"
            kind == WarpTargetKind.GALAXY_CLUSTER || kind == WarpTargetKind.GALAXY -> {
                if (canDescend) {
                    "有可解析的下一级成员"
                } else {
                    "没有可解析的成员（虚拟天体开关关闭，或该结构在星表抽样外）"
                }
            }
            else -> "「${kind.label}」不是可跃迁结构，不可进入"
        }
        return TelescopeReachVerdict(kind = kind, id = id, canDescend = canDescend, reason = reason)
    }
}

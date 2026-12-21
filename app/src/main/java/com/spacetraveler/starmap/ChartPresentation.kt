package com.spacetraveler.starmap

import com.spacetraveler.starmap.immersive.ImmersiveChartMode

/**
 * 星图"这一轮该显示哪一套 + 玩家看到的是不是已放出"的**唯一真相**（审查 R11，2026-12-05）。
 *
 * ## 它取代了什么
 *
 * 修前有三处**只写在注释里**的隐式契约，任一处漂移都会出现"hud-4 说已放出、画面是空的"
 * 或反过来的"图在但 HUD 没入口"：
 *
 * | 位置 | 契约 |
 * | --- | --- |
 * | `PortholeEditorHost.hudDeployedItems` 初始集合 | 必须与两套星图启动时的显隐一致（星图默认不在集合里） |
 * | `ImmersiveStarMapHost.visible` | 默认 `false`，与上一行必须一致 |
 * | `StarMapSandboxHost.playerVisible` | 默认 `false`，与上一行必须一致 |
 *
 * 现在这三处都从 [ChartPresentationPolicy.resolve] 派生：HUD 的"已放出"与两套星图的实体显隐
 * **不可能再各说各话**，因为它们是同一次计算的三个字段。
 *
 * ## 为什么要区分"装配了哪套"与"建起来了没有"
 *
 * 两套星图的实体层**在装配时二选一**（`PortholeEditorHost.attachContent`），运行中换不了
 * （BUG-0264：微波背景球与旧沙盘点云并存过一次）。所以：
 *
 * - 只有**装配过的那一套**能画 —— 没装配的宿主连场景容器都没有，调它写显隐没有意义；
 * - 装配了沉浸星图但实体层建失败（`ensureRig()` 只留一行 WARN）时，本会话**什么也画不出来**；
 *   这时必须明确"降级"，让 HUD 不要亮着、并写回设置让下一次进舱用桌面沙盘。
 *
 * ## 语义（三条，缺一不可）
 *
 * 1. **只有一套在画**：`immersiveVisible` 与 `tabletopVisible` 互斥；
 * 2. **已放出 ⇔ 有一套在画**：`deployed == (immersiveVisible || tabletopVisible)`；
 * 3. **降级要说出来**：装的是沉浸、但实体层没建起来时 `degraded = true`，新的放出请求**被拒**
 *    （不假装放出），[fallbackMode] 给出"下次进舱该用的模式"。
 *
 * @param immersiveVisible 沉浸星图实体层显隐（装配的不是它时恒 `false`）
 * @param tabletopVisible 桌面沙盘实体层显隐（装配的不是它时恒 `false`）
 * @param degraded 装的是沉浸、但实体层没建起来：本会话画不出星图
 */
data class ChartPresentation(
    val immersiveVisible: Boolean,
    val tabletopVisible: Boolean,
    val degraded: Boolean,
) {

    /** hud-4 该显示"已放出"吗（= 场上真有一套在画）。 */
    val deployed: Boolean
        get() = immersiveVisible || tabletopVisible

    /** 降级时要写回设置的"下次进舱生效"模式；没降级返回 `null`（不要无谓地写设置）。 */
    val fallbackMode: ImmersiveChartMode?
        get() = if (degraded) ImmersiveChartMode.TABLETOP else null

    /** 一行可读状态，供日志与调试回执使用。 */
    fun describe(): String =
        "显示=" + when {
            immersiveVisible -> "沉浸"
            tabletopVisible -> "桌面沙盘"
            else -> "无"
        } + if (degraded) " 降级=是" else ""
}

/**
 * [ChartPresentation] 的**纯派生**（无 SDK、无状态、无副作用）。
 *
 * 为什么不把这些判断留在组合根：它们全是三个布尔与一次"是否新请求"的组合，
 * 而组合根里这些状态分散在 2.5 万行的不同位置；抽成纯函数后全部组合可以一次测完。
 */
object ChartPresentationPolicy {

    /**
     * 解算本轮星图呈现。
     *
     * @param immersiveAssembled 本会话装配的是不是沉浸星图（`PortholeEditorHost.immersiveChartActive`）
     * @param immersiveRigReady 沉浸星图实体层是否已建起来（`ensureRig()` 成功过）；装配的不是它时可传 `true`
     * @param wantDeployed 本次调用之后玩家想要的状态（`true` = 放出）
     * @return 呈现结果；`wantDeployed = true` 但 [ChartPresentation.degraded] 时，结果仍然是"没在画"
     */
    fun resolve(
        immersiveAssembled: Boolean,
        immersiveRigReady: Boolean,
        wantDeployed: Boolean,
    ): ChartPresentation {
        // 装配了沉浸、但实体层没建起来 ⇒ 本会话没有任何一套能画。
        // 注意：这里与"是否本次新请求"无关 —— 只要画不出来，`deployed` 就必须为假，
        // 否则 HUD 会亮着而画面空着（正是修前那个假状态）。
        val degraded = immersiveAssembled && !immersiveRigReady
        val deployed = wantDeployed && !degraded
        return ChartPresentation(
            immersiveVisible = deployed && immersiveAssembled,
            tabletopVisible = deployed && !immersiveAssembled,
            degraded = degraded,
        )
    }
}

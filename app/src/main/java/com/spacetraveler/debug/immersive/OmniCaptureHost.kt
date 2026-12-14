package com.spacetraveler.debug.immersive

import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity

/**
 * `omni on|off` 全沉浸取证模式的**编排句柄**（与组合根同形态的 `val` 句柄）。
 *
 * ## 为什么单独一个类，而不是把状态写在组合根里
 *
 * 组合根 `tablet/PortholeEditorHost` 有结构规模棘轮（`HostBudgetRules` / `HostBudgetTest`）：
 * 每多一个 `var` / 函数都要显式上调预算。全沉浸取证只负责"建一个球形 Portal 穹顶 +
 * 收起房间环境"，穹顶实体与 Portal 挂载已经在 [ImmersiveCaptureRig] 里，这里剩下的只是
 * 「开 → 建 + 隐房间，关 → 拆 + 恢复房间」的编排 —— 是独立的调试取证能力，
 * 不该给组合根再背两个 `var` 与一个函数。所以抽成这个句柄，组合根只留一个 `val`。
 *
 * ## 房间环境怎么隐 / 恢复
 *
 * 穹顶要整片渲染宇宙世界，必须把**房间网格深度遮挡体**（否则房间写深度把穹顶挡掉）
 * 与 HUD / 默认面板 / 平板三件套、**导航球球面装饰层**一起收起（导航球线条是独立开关，
 * 不跟 HUD 面板联动，漏了会在取证截图里残留大片亮区污染画面）。这些开关都是组合根的
 * 私有状态（`roomOccluder` / `setHudPanelVisible` / `setHomePanelVisible` /
 * `setTabletVisible` / `setNavLinesVisible`），所以由组合根在构造时以
 * [onEnter] / [onExit] 两个回调注入 —— 本类不反向依赖 `tablet` 包。
 *
 * @param content 主场景内容容器提供者（穹顶必须挂进主场景，Portal 面才能与玩家同框）
 * @param universeWorldRoot 借来的宇宙世界根提供者（`PortholeSpace.sharedUniverseWorldRoot()`）
 * @param onEnter 进入全沉浸时收起房间环境（遮挡体 + 三件套 + 导航球线条）
 * @param onExit 退出全沉浸时恢复房间环境（遮挡体 + 三件套 + 导航球线条）
 */
class OmniCaptureHost(
    private val content: () -> SpatialViewContent?,
    private val universeWorldRoot: () -> Entity?,
    private val onEnter: () -> Unit,
    private val onExit: () -> Unit,
) {

    /** 穹顶是否已开（[rig] 非空即激活）。 */
    val active: Boolean get() = rig != null

    /** 当前球形 Portal 穹顶；`null` = 未开。借来的宇宙世界根不归本类拥有，[close] 时只摘不销毁。 */
    private var rig: ImmersiveCaptureRig? = null

    /**
     * 开 / 关全沉浸取证。
     *
     * @param enabled `true` = 建穹顶 + 隐房间；`false` = 拆穹顶 + 恢复房间
     * @return 一行结果；穹顶建不出 / 场景未就绪时说清原因
     */
    fun setEnabled(enabled: Boolean): String {
        if (enabled) {
            if (rig != null) return "omni：已经处于全沉浸取证"
            val hostContent = content() ?: return "失败：场景容器还没绑上（先 `stage open`）"
            val newRig = ImmersiveCaptureRig.create(hostContent, universeWorldRoot())
                ?: return "失败：球形 Portal 穹顶建不出来（宇宙世界缺失？先确保有真实舷窗）"
            rig = newRig
            onEnter()
            return "omni on：全沉浸取证已开（球形 Portal 穹顶渲染宇宙；房间环境已隐藏）"
        }
        if (rig == null) return "omni：当前不在全沉浸取证"
        rig?.close()
        rig = null
        onExit()
        return "omni off：已退出全沉浸取证，房间环境已恢复"
    }
}

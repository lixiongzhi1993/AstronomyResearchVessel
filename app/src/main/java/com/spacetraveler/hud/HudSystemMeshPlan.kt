package com.spacetraveler.hud

/**
 * 舱内 HUD-2 的行星系模型。只在空间线程修改，后台只拿一份只读的轨道快照。
 * 选中与锁定只影响独立的标记，不能让同一组行星重新排队。
 */
internal class HudSystemMeshPlan {
    /** 最近一次提交的布局，可能还在后台。 */
    private var desired: List<HudDiagramBody>? = null

    /** 只在完成实体换绑后才算可显示。 */
    private var active: List<HudDiagramBody>? = null

    /** 平面图仍在材质上时暂不叠第二份轨道和标记。 */
    private var diagramOnPanel = false

    /** 复制列表避免调用方替换同一列表中的元素。返回空值表示不用提交新任务。 */
    fun request(page: HudCelestialPage): HudCelestialPage? {
        require(page.mode == HudCelestialMode.SYSTEM)
        if (desired == page.bodies) return null
        val snapshot = page.bodies.toList()
        desired = snapshot
        if (active == snapshot) return null
        return page.copy(bodies = snapshot, selectedIndex = null, lockedIndex = null)
    }

    /** 在换绑前检查迟到的结果。 */
    fun accepts(sample: HudCelestialPage): Boolean =
        sample.mode == HudCelestialMode.SYSTEM && desired == sample.bodies && active != sample.bodies

    /** 后台准备好后由当前舞台完成换绑。 */
    fun published(sample: HudCelestialPage) {
        check(accepts(sample))
        active = sample.bodies
    }

    /** 网格就绪后才请求只含标题、读数和按钮的贴图。 */
    fun ready(page: HudCelestialPage): Boolean =
        page.mode == HudCelestialMode.SYSTEM && active == page.bodies

    /** 只接受材质实际换绑成功的通知，排队中和失败的纹理均不改变显示状态。 */
    fun textureBound(page: HudCelestialPage?) {
        diagramOnPanel = page?.mode == HudCelestialMode.SYSTEM && !page.use3dModel
    }

    /** 离开行星系后也要等原平面图被覆盖才能显示下一幅模型。 */
    fun mayShow(page: HudCelestialPage): Boolean =
        !diagramOnPanel && page.use3dModel && (page.mode != HudCelestialMode.SYSTEM || ready(page))

    /** 目标或舞台发生变化。已绑定的材质仍由面板的下一次成功换绑更新。 */
    fun clear(): Boolean {
        val changed = desired != null
        desired = null
        active = null
        return changed
    }
}

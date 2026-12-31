package com.spacetraveler.hud

/**
 * 每个 HUD 四边形各自记录最后一次成功写入。实体独占本地变换，父节点移动不改本地值。
 * 组件替换、暂时缺失或显隐切换后需要重写。跟随、碰撞与注视判定仍由宿主逐帧执行。
 */
internal class HudTransformWriter<T : Any> {
    private var component: T? = null
    private var pose: HudPanelPose? = null
    private var width = 0f
    private var height = 0f
    private var offset = 0f

    inline fun write(
        target: T?,
        next: HudPanelPose,
        widthM: Float,
        heightM: Float,
        offsetM: Float = 0f,
        update: (T) -> Unit,
    ) {
        if (target == null) {
            invalidate()
            return
        }
        if (target === component && pose == next && width == widthM && height == heightM && offset == offsetM) {
            return
        }
        // 三次平台写入可能只完成了一部分。失败后即使恢复到旧输入，也必须完整重写。
        invalidate()
        update(target)
        pose = next
        width = widthM
        height = heightM
        offset = offsetM
        component = target
    }

    fun invalidate() {
        component = null
        pose = null
    }
}

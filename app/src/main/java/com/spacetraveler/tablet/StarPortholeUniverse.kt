package com.spacetraveler.tablet

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.WindowViewport
import com.spacetraveler.porthole.PortholeSpace
import com.spacetraveler.window.render.RealPortholeUniverse

/**
 * `RealPortholeUniverse` 的实现：把 `porthole` 的星空能力接到渲染层。
 *
 * 放在组合根是为了守住依赖方向 —— `window/render` 只声明接口，`porthole` 不认识 `render`
 * （ADR-0025 之后的依赖方向：`porthole → universe / surface / navigation`，`window → porthole` 走接口）。
 *
 * @param space 窗外宇宙的工厂
 */
internal class StarPortholeUniverse(private val space: PortholeSpace) : RealPortholeUniverse {
    override val faceMaterial = space.portalMaterial

    override fun createWorldAt(
        windowId: Long,
        anchorWorldM: Vector3,
        viewport: WindowViewport?,
    ): Entity? = space.createUniverseWorld(windowId, anchorWorldM, viewport)

    /**
     * 窗被改形状 / 缩放 / 拖动：把新的窗面位姿交回 `PortholeSpace`。
     *
     * 不接这一步的后果是"窗变大、窗内还按旧边界画"：T2 地表铺到旧尺寸，
     * 星尘孔径预算（∝ 立体角）也永远停在建窗那一刻。
     */
    override fun updateWorldViewport(windowId: Long, viewport: WindowViewport?) {
        space.updateUniverseViewport(windowId, viewport)
    }

    /**
     * 窗被删 / 换墙重建：把 `PortholeSpace` 对这扇窗的全部引用一起摘掉。
     *
     * 不接这一步的后果是"注册路径有、注销路径没有"：`skyRigs` / `universeWorlds` /
     * `dustEntities` 会继续持有已删除的实体，每帧给死实体写变换（BUG-0027）。
     */
    override fun removeWorld(windowId: Long) {
        space.removeUniverseWorld(windowId)
    }
}

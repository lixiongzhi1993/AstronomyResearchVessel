package com.spacetraveler.tablet

import com.pico.spatial.core.ecs.Entity
import com.spacetraveler.navsphere.adapter.NavSpherePortalLayer
import com.spacetraveler.universe.adapter.UniverseWorldDecorator

/**
 * 窗外侧导航球的"宇宙世界附加层"：建世界时挂一份镜像，拆世界时把引用丢掉。
 *
 * ## 为什么两个方向都必须接（BUG-0027）
 *
 * `NavSpherePortalLayer.mirrors` 是按**世界根实体**索引的。只接 `decorate` 的话，
 * 删掉一扇窗之后那份引用永远留着：`worldCount()`（`nav status` 与建层日志都读它）会多报，
 * `render()` 每帧遍历已删除的世界，`debugReadout()` 取 `firstOrNull()` 还会指向一个
 * 已消失的世界。注册路径有、注销路径没有，是 `modular-decoupling` 里「扩展点要显式」的反例。
 *
 * 搬到独立文件只是因为它是**组合根的装配胶水**，不是宿主自己的能力：
 * 宿主每帧不该背一个匿名对象的 KDoc。
 *
 * @param layer 窗外侧镜像层（不拥有网格 / 材质，那些属于 `NavSphereRig`）
 */
internal fun navPortalDecorator(layer: NavSpherePortalLayer): UniverseWorldDecorator =
    object : UniverseWorldDecorator {
        override fun decorate(world: Entity) {
            layer.attach(world)
        }

        override fun undecorate(world: Entity) {
            layer.detach(world)
        }
    }

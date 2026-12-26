package com.spacetraveler.navsphere.adapter

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.spacetraveler.platform.SceneMeshSlot
import com.spacetraveler.platform.bindSceneMesh

/** 导航线的显示状态和已烘焙参数必须同时前进。下一次采样直接取当前姿态，跳过中间历史。 */
internal class NavGeometry<K : Any>(private val layer: String) {
    private class Sample<K>(val key: K, val bake: () -> MeshModel)
    private val slot = SceneMeshSlot<Sample<K>>("Nav$layer")

    fun update(
        active: MeshResource,
        entity: Entity,
        portal: NavSpherePortalLayer?,
        compatible: (K) -> Boolean,
        sample: () -> Pair<K, () -> MeshModel>,
        commit: (K, MeshResource) -> Unit,
    ) {
        if (!slot.busy) {
            val (key, bake) = sample()
            slot.offer(Sample(key, bake))
        }
        slot.pump(active, { input, back ->
            val model = input.bake()
            val bounds = unitSphereBoundingBox()
            if (back == null) MeshResource.createWithMeshModel(model, bounds, "NavBack$layer")
            else {
                check(back.replaceWithMeshModel(model, bounds))
                back
            }
        }, { compatible(it.key) }) { input, next ->
            val mirrors = portal?.entitiesFor(active).orEmpty()
            bindSceneMesh(mirrors + entity, active, next)
            portal?.published(active, next)
            commit(input.key, next)
        }
    }

    fun cancel() {
        if (slot.busy) slot.reset()
    }

    fun close() = slot.reset()
}

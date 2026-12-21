package com.spacetraveler.tablet

import com.pico.spatial.core.ecs.resource.MeshResource
import com.spacetraveler.window.render.PortholeScene
import com.spacetraveler.window.render.WindowMeshTransfer

/** 当前座舱实例的回舱状态。扇窗按新场景中的记录取回网格，离场时生成独立的交接表。 */
internal class CabinMediaReturn(private val scene: () -> PortholeScene?) {
    var restoring = false
    var meshes: WindowMeshTransfer<MeshResource>? = null

    fun transferMeshes(): WindowMeshTransfer<MeshResource> =
        WindowMeshTransfer<MeshResource> { runCatching { it.close() } }.also { scene()?.transferMeshes(it) }
}

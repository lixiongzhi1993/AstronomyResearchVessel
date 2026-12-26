package com.spacetraveler.window.render

import android.util.Log
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.platform.RenderReserve
import com.spacetraveler.platform.perfTrace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive

/** 未挂载的独占槽仅供冷启。释放也可能等渲染器，不阻塞场景或内存压力回调。 */
internal fun windowMeshReserve(): WindowMeshTransfer<MeshResource> {
    val cleanup = Dispatchers.IO.asExecutor()
    return WindowMeshTransfer<MeshResource> { mesh ->
        cleanup.execute { runCatching { mesh.close() } }
    }.also { it.watchPressure() }
}

/**
 * 冷启时串行申请首扇窗的面、框与望远镜的玻璃、边框。仅创建独立资源，
 * 不挂实体。平面只带法线，实体还带 UV。显示前必须重写整套几何和包围盒。
 */
internal suspend fun prepareWindowMeshes(destination: WindowMeshTransfer<MeshResource>) {
    val token = System.nanoTime()
    repeat(4) { index ->
        if (destination.stopped || !currentCoroutineContext().isActive || !RenderReserve.enabled) return
        val solid = index != 0
        val mesh = runCatching {
            val model = MeshModel(
                listOf(Vector3.ZERO, Vector3(1f, 0f, 0f), Vector3(0f, 1f, 0f)),
                listOf(0, 1, 2),
                List(3) { Vector3(0f, 0f, 1f) },
                uv0 = if (solid) listOf(Vector2(0f, 0f), Vector2(1f, 0f), Vector2(0f, 1f)) else null,
            )
            val bounds = BoundingBox(Vector3(.5f, .5f, 0f), Vector3(.5f, .5f, .001f))
            perfTrace("ST/windowReserve") {
                MeshResource.createWithMeshModel(model, bounds, "WarmWindow-${token}-$index")
            }
        }.onFailure { Log.w("SpaceTraveler", "WINDOW-PREP: 预留失败，保留按需创建", it) }
            .getOrNull() ?: return
        destination.offerUnused(solid, mesh)
    }
}

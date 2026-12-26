package com.spacetraveler.window.render

import com.pico.spatial.core.ecs.resource.MeshResource
import com.spacetraveler.platform.PendingResource
import com.spacetraveler.platform.perfTrace
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.session.regionOutline
import com.spacetraveler.window.shape.MeshTriangle3
import com.spacetraveler.window.shape.PlaneTriangle
import java.util.concurrent.Executor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor

/**
 * 首次装配一扇真实舷窗。SDK 建网格可能同步等待渲染器，不能在焦点回调所在的线程调用。
 * 只接收当前记录。还在排队时被换掉的请求不再执行，晚到的结果连同未领取的部分一起回收。
 */
internal class InitialWindowMeshes<T : Any>(
    worker: Executor,
    private val release: (T) -> Unit,
    private val face: (String, List<PlaneTriangle>) -> T,
    private val band: (String, List<MeshTriangle3>) -> T,
) {
    private val pending = PendingResource<PortholeRecord, WindowMeshTransfer<T>>(worker) { it.clear() }

    /** 每帧轮询，null 表示仍在准备。房间追踪更新不改变窗的局部几何。 */
    fun poll(record: PortholeRecord): Result<WindowMeshTransfer<T>>? {
        check(!record.isVirtual)
        val key = record.copy(host = null, shapes = emptyList(), autoInstalled = false)
        pending.request(key) { prepare(key) }
        return pending.take(key)
    }

    fun clear() = pending.clear()

    private fun prepare(record: PortholeRecord): WindowMeshTransfer<T> {
        val ready = WindowMeshTransfer(coldStart = true, release = release)
        try {
            val outline = regionOutline(record)
            if (outline.size < 3) return ready
            val glass = localWindowFace(outline, record.anchor)
            val frame = localWindowBand(windowSolid(outline, record.style), record.anchor)
            if (glass.isNotEmpty()) {
                val name = "PortholeFace_${record.id}"
                ready.put(name, glass, face(name, glass))
            }
            if (frame.isNotEmpty()) {
                val name = "PortholeBand_${record.id}"
                ready.put(name, frame, band(name, frame))
            }
            return ready
        } catch (error: Throwable) {
            ready.clear()
            throw error
        }
    }
}

/** 工作线程只创建独立资源。场景树、材质和可见性仍由 PortholeVisual 在主线程处理。 */
internal fun initialWindowMeshes(): InitialWindowMeshes<MeshResource> {
    val worker = Dispatchers.IO.asExecutor()
    return InitialWindowMeshes(
        worker,
        release = { mesh -> worker.execute { runCatching { mesh.close() } } },
        face = { name, triangles ->
            perfTrace("ST/prepare/windowFace") {
                MeshResource.createWithMeshModel(buildMeshModel(triangles), boundingBoxOf(triangles), name)
            }
        },
        band = { name, triangles ->
            perfTrace("ST/prepare/windowBand") {
                MeshResource.createWithMeshModel(buildSolidMeshModel(triangles), boundingBoxOfSolid(triangles), name)
            }
        },
    )
}

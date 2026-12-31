package com.spacetraveler.porthole

import android.util.Log
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.spacetraveler.platform.CurtainExchange
import com.spacetraveler.platform.perfTrace
import com.spacetraveler.warp.WarpRedshiftCurtain

internal class RedshiftCurtainSlot(
    val entity: Entity,
    mesh: MeshResource,
    val material: UnlitMaterial,
    var visible: Boolean = false,
) {
    var buffer = CurtainMesh(mesh)
    val stream get() = buffer.stream
    val mesh get() = buffer.mesh
}

internal class CurtainPairRenderer(private val slot: (Boolean) -> RedshiftCurtainSlot?) {
    private val curtainExchange = CurtainExchange(CurtainMeshes.worker, CurtainMeshes::release)
    private var curtainPublished = 0

    /** 首建后包括淡入、淡出都只写离屏缓冲。每一帧仍由当前船头决定朝向。 */
    fun poll(
        paired: Boolean,
        entering: Boolean,
        tuning: WarpRedshiftCurtain.Tuning,
        phase: Float,
        fade: Float,
    ): Boolean {
        if (!paired && !curtainExchange.warming) {
            curtainExchange.cancel()
            if (entering && com.spacetraveler.platform.RenderReserve.enabled) {
                curtainExchange.warm { CurtainMeshes.write(null, tuning, phase, fade) }
            }
            return false
        }
        if (curtainExchange.disabled) return false
        val f = slot(false)
        val r = slot(true)
        if (f == null || r == null || !f.visible || !r.visible) return false
        try {
            curtainExchange.poll { next ->
                perfTrace("ST/publish/Curtain") {
                    val before = CurtainMeshes(f.buffer, r.buffer)
                    val fm = checkNotNull(f.entity.components[ModelComponent::class.java])
                    val rm = checkNotNull(r.entity.components[ModelComponent::class.java])
                    before.front.pin()
                    before.rear.pin()
                    check(next.front.mesh.valid && next.rear.mesh.valid)
                    fm.mesh = next.front.mesh
                    try {
                        rm.mesh = next.rear.mesh
                    } catch (error: Throwable) {
                        try {
                            fm.mesh = before.front.mesh
                        } catch (rollback: Exception) {
                            next.retainBoundFront(f)
                            error.addSuppressed(rollback)
                        }
                        throw error
                    }
                    f.buffer = next.front
                    r.buffer = next.rear
                    if (++curtainPublished == 1 || curtainPublished % 120 == 0) {
                        Log.i(TAG_PORTHOLE_SPACE, "CURTAIN: paired=$curtainPublished dropped=${curtainExchange.dropped}")
                    }
                    before
                }
            }
        } catch (error: Exception) {
            Log.w(TAG_PORTHOLE_SPACE, "CURTAIN: 回退原路径", error)
            return false
        }
        return paired && !curtainExchange.disabled
    }

    fun takeRefresh() = curtainExchange.takeRefresh()

    fun request(tuning: WarpRedshiftCurtain.Tuning, phase: Float, fade: Float): Boolean =
        curtainExchange.start { CurtainMeshes.write(it, tuning, phase, fade) }

    fun hide() {
        close()
        Log.i(TAG_PORTHOLE_SPACE, "CURTAIN: hidden paired=$curtainPublished dropped=${curtainExchange.dropped}")
    }

    fun close() = curtainExchange.close()
}

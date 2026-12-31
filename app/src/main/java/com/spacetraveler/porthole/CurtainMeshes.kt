package com.spacetraveler.porthole

import android.os.Handler
import android.os.Looper
import android.os.Trace
import android.util.Log
import com.pico.spatial.core.ecs.resource.MeshResource
import com.spacetraveler.warp.WarpRedshiftCurtain
import java.util.concurrent.Executors

/** 一份颜色流的写入历史必须跟随网格，不能跟随实体。 */
internal class CurtainMesh(val mesh: MeshResource) {
    val stream = DynamicSkyMesh(mesh, "Redshift")
    private var pinned = false

    fun pin() {
        if (!pinned) {
            mesh.toGlobal()
            pinned = true
        }
        check(mesh.valid)
    }
}

internal class CurtainMeshes(front: CurtainMesh, val rear: CurtainMesh) {
    var front = front
        private set

    /** 若后片换绑和前片回滚都失败，已挂上的前片仍归实体，退下的旧前片随备用对回收。 */
    fun retainBoundFront(active: RedshiftCurtainSlot) {
        val old = active.buffer
        active.buffer = front
        front = old
    }

    fun release() {
        main.post {
            runCatching { front.mesh.close() }
            runCatching { rear.mesh.close() }
        }
    }

    companion object {
        val worker = Executors.newSingleThreadExecutor {
            Thread(it, "ST-Curtain").apply { isDaemon = true }
        }
        private val main = Handler(Looper.getMainLooper())

        private fun create(geometry: WarpRedshiftCurtain.Geometry): CurtainMesh {
            val mesh = RedshiftCurtainMesh.createMesh(RedshiftCurtainMesh.createModel(geometry))
            try {
                return CurtainMesh(mesh).also { it.pin() }
            } catch (error: Throwable) {
                main.post { runCatching { mesh.close() } }
                throw error
            }
        }

        /** 相位和淡入量属于同一张快照。两个半球共同发布，线程不读取姿态或实体。 */
        fun write(
            back: CurtainMeshes?,
            tuning: WarpRedshiftCurtain.Tuning,
            phase: Float,
            fade: Float,
        ): CurtainMeshes {
            Trace.beginSection("ST/prepare/Curtain")
            val start = System.nanoTime()
            try {
                val f = WarpRedshiftCurtain.buildHalfGeometry(tuning, phase, fade, false)
                val r = WarpRedshiftCurtain.buildHalfGeometry(tuning, phase, fade, true)
                val target = back ?: run {
                    val first = create(f)
                    try {
                        CurtainMeshes(first, create(r))
                    } catch (error: Throwable) {
                        main.post { runCatching { first.mesh.close() } }
                        throw error
                    }
                }
                try {
                    // 增量写失败时，完整网格也在离屏工作线程更新。禁止因一次写入超时改为逐帧同步上传。
                    check(target.front.stream.curtain(f))
                    check(target.rear.stream.curtain(r))
                    return target
                } catch (error: Throwable) {
                    if (back == null) target.release()
                    throw error
                }
            } finally {
                Trace.endSection()
                val elapsed = System.nanoTime() - start
                if (elapsed > 50_000_000L) Log.i(TAG_PORTHOLE_SPACE, "CURTAIN: prepareUs=${elapsed / 1000}")
            }
        }
    }
}

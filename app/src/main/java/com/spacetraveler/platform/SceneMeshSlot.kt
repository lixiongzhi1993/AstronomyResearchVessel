package com.spacetraveler.platform

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.resource.MeshResource
import com.spacetraveler.frame.SceneCommitBudget
import java.util.concurrent.Executors

/**
 * 一份已显示的网格、一份完全脱离实体的写入缓冲。输入快照在空间线程构造，
 * 后台只处理传入的值与备用句柄。移动时只保留最新的待办，空闲时追上最后一次更新。
 * 当前目标改变或场景销毁必须调用 reset。活跃网格的所有权始终在调用方。
 */
internal class SceneMeshSlot<S : Any>(private val label: String) {
    private data class Prepared<S>(val sample: S, val mesh: MeshResource, val ready: Long)

    private val pending = PendingResource<Unit, Prepared<S>>(worker) { release(it.mesh) }
    private var spare: MeshResource? = null
    private var inFlight: S? = null
    private val running get() = inFlight != null
    private var queued: S? = null
    private var retryAt = 0L
    private var merged = 0
    private var count = 0

    val busy get() = running || queued != null

    fun offer(sample: S) {
        if (queued != null) merged++
        queued = sample
    }

    fun reset() {
        SceneCommitBudget.cabin.cancel(this)
        queued = null
        inFlight = null
        pending.clear()
        spare?.let(::release)
        spare = null
        retryAt = 0
    }

    /**
     * 同一目标连续移动时允许提交一份较早的完整结果。停止后一定继续处理最新输入。
     * build 只写入传给它的备用网格，失败时由这里统一回收。
     */
    fun pump(
        active: MeshResource?,
        build: (S, MeshResource?) -> MeshResource,
        valid: (S) -> Boolean,
        publish: (S, MeshResource) -> Unit,
    ) {
        if (running && pending.ready(Unit)) {
            SceneCommitBudget.cabin.commit(this) {
                val next = checkNotNull(pending.take(Unit))
                val submitted = checkNotNull(inFlight)
                inFlight = null
                next.fold({ ready ->
                    if (!valid(ready.sample)) {
                        spare = ready.mesh
                    } else {
                        val start = System.nanoTime()
                        val applied = runCatching {
                            android.os.Trace.beginSection("ST/publish/$label")
                            try {
                                // ECS 在最后一个 ModelComponent 断开时可立即释放局部资源。
                                // 卸下前取得显式所有权，直到 reset 或场景所有者 close。
                                check(ready.mesh.valid)
                                if (active != null && active.valid) active.toGlobal()
                                publish(ready.sample, ready.mesh)
                            } finally {
                                android.os.Trace.endSection()
                            }
                        }
                        if (applied.isSuccess) {
                            spare = active?.takeIf { it.valid }
                            val end = System.nanoTime()
                            if (++count == 1 || count % 120 == 0 || end - start > 16_000_000L) {
                                Log.i(TAG, "SCENE-MESH: $label commit=$count merged=$merged " +
                                    "waitUs=${(start - ready.ready) / 1000} applyUs=${(end - start) / 1000}")
                            }
                        } else {
                            release(ready.mesh)
                            fail(ready.sample, checkNotNull(applied.exceptionOrNull()))
                        }
                    }
                }, { failure ->
                    fail(submitted, failure)
                })
            }
            // 刚退下来的网格至少隔一轮帧回调才重新交给后台。
            return
        }
        if (running || System.nanoTime() < retryAt) return
        val sample = queued ?: return
        queued = null
        if (!valid(sample)) return
        val back = spare?.takeIf { it.valid }
        spare = null
        inFlight = sample
        pending.requestOwned(Unit, { back?.let(::release) }) {
            val started = System.nanoTime()
            android.os.Trace.beginSection("ST/prepare/$label")
            try {
                val mesh = build(sample, back)
                if (mesh !== back) {
                    try {
                        mesh.toGlobal()
                    } catch (failure: Throwable) {
                        release(mesh)
                        throw failure
                    }
                }
                if (back != null && back !== mesh) release(back)
                val end = System.nanoTime()
                if (end - started > 100_000_000L) {
                    Log.i(TAG, "SCENE-MESH: $label prepareUs=${(end - started) / 1000}")
                }
                Prepared(sample, mesh, end)
            } catch (error: Throwable) {
                back?.let(::release)
                throw error
            } finally {
                android.os.Trace.endSection()
            }
        }
    }

    private fun fail(sample: S, error: Throwable) {
        if (queued == null) queued = sample
        retryAt = System.nanoTime() + 250_000_000L
        Log.w(TAG, "SCENE-MESH: $label update failed", error)
    }

    private companion object {
        const val TAG = "SpaceTraveler"
        val worker = Executors.newSingleThreadExecutor {
            Thread(it, "ST-SceneMesh").apply { isDaemon = true }
        }
        val main = Handler(Looper.getMainLooper())
        fun release(mesh: MeshResource) {
            main.post { runCatching { mesh.close() } }
        }
    }
}

/** 全部实体指向新网格后，原网格才可当备用。 */
internal fun bindSceneMesh(entities: List<Entity>, previous: MeshResource?, next: MeshResource) {
    val models = entities.map { checkNotNull(it.components[ModelComponent::class.java]) }
    var changed = 0
    try {
        for (model in models) {
            model.mesh = next
            changed++
        }
    } catch (failure: Exception) {
        if (previous != null) for (i in 0 until changed) {
            runCatching { models[i].mesh = previous }
        }
        throw failure
    }
}

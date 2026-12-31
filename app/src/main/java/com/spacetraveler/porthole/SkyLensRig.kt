package com.spacetraveler.porthole

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.MeshIndexSizeType
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.MeshVertexAttribute
import com.pico.spatial.core.ecs.resource.MeshVertexAttributeType
import com.pico.spatial.core.ecs.resource.RawMesh
import com.pico.spatial.core.ecs.resource.RawMeshDescriptorBuilder
import com.pico.spatial.core.ecs.resource.RawMeshStreamAttribute
import com.pico.spatial.core.ecs.resource.RawMeshStreamLayout
import com.spacetraveler.blackhole.GravitationalLens
import com.spacetraveler.blackhole.LensedStars
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.warp.WarpScenery
import com.spacetraveler.warp.WarpStretch
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.flight.FlightState
import com.spacetraveler.math.FlightQuat
import java.util.concurrent.Executor

/**
 * 只在黑洞近景或跃迁期间工作。整片天空共用一套偏折，恒定视角没有网格写入。
 * 主线程拍摄几何快照并切换实体绑定，后台只写脱离实体的网格，绝不写入显示层。
 */
internal class SkyLensRig(
    private val worker: Executor,
    private val bind: (source: MeshResource, previous: MeshResource, next: MeshResource) -> Unit,
) {
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val layers = LinkedHashMap<MeshResource, LensStream?>()
    private var busy = false
    private val tracking = SkyLensTracking()

    val stretch = WarpStretch()
    private var requested: WarpScenery? = null
    private var sweep: WarpScenery? = null

    fun advanceFlight(skyState: FlightState, inTransit: Boolean, tier: ThrottleTier, dt: Float) {
        stretch.advance(tier, inTransit, dt)
        requested = if (stretch.strength > 0f) WarpScenery.of(WarpScenery.axisOf(skyState), stretch.strength) else null
    }
    private var lastSweepMs = 0L
    private var generation = 0L
    private var committedBand: FlightQuat? = null
    private var committedStars: FlightQuat? = null
    private var refreshAll = false

    /** 新建的世界应直接挂上本轮偏折，不能在下一次转向前仍显示原始网格。 */
    fun displayed(mesh: MeshResource): MeshResource = layers[mesh]?.buffers?.visible ?: mesh

    fun forget(mesh: MeshResource) {
        layers.remove(mesh)?.buffers?.dispose()
        // 若当前任务还带着其它层，作废批次后也要重交其它层。
        refreshAll = refreshAll || busy
        generation++
    }

    fun clear() {
        generation++
        if (tracking.clear() || sweep != null) restoreLayers()
        sweep = null
    }

    private fun restoreLayers() {
        for (stream in layers.values.filterNotNull()) {
            runCatching { stream.buffers.restore { old, next -> bind(stream.mesh, old, next) } }
                .onFailure { Log.w(TAG_PORTHOLE_SPACE, "SKY-LENS: 还原失败", it) }
        }
        committedBand = null
        committedStars = null
    }

    fun dispose() {
        // 正在计算的结果回到主线程后只释放临时缓冲，不能再碰场景资源。
        generation++
        requested = null
        sweep = null
        tracking.clear()
        layers.values.forEach { it?.buffers?.dispose() }
        layers.clear()
    }

    fun update(
        body: SkyBody?,
        sphere: MeshResource?,
        points: MeshResource?,
        halos: MeshResource?,
        lightPoints: MeshResource?,
        procedural: MeshResource?,
        deepSky: MeshResource?,
        pose: GalaxyBandPose,
    ) {
        val requested = this.requested
        val now = nowMilliseconds()
        val moved: Boolean
        if (requested != null) {
            if (busy || (sweep != null && now - lastSweepMs < 80L)) return
            tracking.clear()
            moved = sweep?.similar(requested) != true
            if (moved) {
                sweep = requested
                lastSweepMs = now
            }
        } else {
            if (sweep != null) clear()
            val change = tracking.sample(body, now, busy)
            when (change) {
                SkyLensTracking.Change.NONE -> return
                SkyLensTracking.Change.RESTORE -> return restoreLayers()
                else -> Unit
            }
            moved = change == SkyLensTracking.Change.WARP
        }
        val flight = sweep
        val target = tracking.lens
        val ticket = generation
        val next = when {
            flight != null && deepSky != null && deepSky !in layers -> deepSky
            sphere != null && sphere !in layers -> sphere
            procedural != null && procedural !in layers -> procedural
            points != null && points !in layers -> points
            halos != null && halos !in layers -> halos
            lightPoints != null && lightPoints !in layers -> lightPoints
            else -> null
        }
        // 一批计算只读主线程捕获的四元数。盘内平移时通常只需重算弥散球。
        val band = pose.bandToSky
        val stars = pose.starsToSky
        val all = moved || refreshAll
        val bandMoved = sphere != null && band != committedBand
        val starsMoved = procedural != null && stars != committedStars
        if (!all && !bandMoved && !starsMoved && next == null) return
        layers.entries.removeAll { (source, layer) ->
            (!source.valid).also { removed -> if (removed) layer?.buffers?.dispose() }
        }
        val batch = layers.filterKeys { mesh ->
            (flight != null || mesh !== deepSky) &&
                (all || (bandMoved && mesh === sphere) || (starsMoved && mesh === procedural))
        }.values.filterNotNull()
        val start = nowMilliseconds()
        val first = next?.let {
            runCatching { LensStream(it, it === sphere, it === halos || it === deepSky) }.onFailure { error ->
                layers[it] = null
                Log.w(TAG_PORTHOLE_SPACE, "SKY-LENS: 无法读取天空网格 ${error.message}")
            }.getOrNull()
        }
        if (first == null && batch.isEmpty()) return
        val snapshotMs = nowMilliseconds() - start
        busy = true
        val jobs = (if (first == null) batch else batch + first).map(::LensWrite)
        // 一次只允许一个在途批次。SDK 的动态网格更新可能等待半秒，不可在主线程调用。
        worker.execute {
            val startNanos = System.nanoTime()
            val result = runCatching {
                com.spacetraveler.platform.perfTrace("ST/prepare/SkyLens") {
                    for (job in jobs) {
                        val localToSky = when {
                            job.stream.mesh === sphere -> band
                            job.stream.mesh === procedural -> stars
                            else -> FlightQuat.IDENTITY
                        }
                        job.stream.warp(target?.inLayer(localToSky), flight?.inLayer(localToSky))
                        job.prepare()
                    }
                }
            }
            val preparedMs = (System.nanoTime() - startNanos) / 1_000_000
            main.post {
                busy = false
                try {
                    if (generation != ticket || tracking.lens !== target || sweep !== flight) return@post
                    val commitStart = nowMilliseconds()
                    result.getOrThrow()
                    com.spacetraveler.platform.perfTrace("ST/publish/SkyLens") { publish(jobs) }
                    committedBand = band
                    committedStars = stars
                    refreshAll = false
                    if (first != null) {
                        layers[next] = first
                        Log.i(TAG_PORTHOLE_SPACE, "SKY-LENS: 跃迁=${flight?.strength} 半角=${body?.halfAngleDegrees} 顶点=${first.count} " +
                            "短弧=${first.arcCount} 快照=${snapshotMs}ms 后台=${preparedMs}ms 提交=${nowMilliseconds() - commitStart}ms")
                    }
                } catch (failure: Exception) {
                    refreshAll = true
                    if (next != null) layers[next] = null
                    Log.w(TAG_PORTHOLE_SPACE, "SKY-LENS: 保留原背景", failure)
                } finally {
                    jobs.forEach { it.discard() }
                }
            }
        }
    }

    /** 所有层都就绪才换绑。出错时撤销先前的换绑，当前可见层始终不进入后台。 */
    private fun publish(jobs: List<LensWrite>) {
        var bound = 0
        try {
            for (job in jobs) {
                val source = job.stream.mesh
                val previous = job.stream.buffers.visible
                check(source.valid && job.next.valid)
                if (previous === source) source.toGlobal()
                bind(source, previous, job.next)
                bound++
            }
        } catch (error: Exception) {
            for (i in bound - 1 downTo 0) {
                val job = jobs[i]
                runCatching { bind(job.stream.mesh, job.next, job.stream.buffers.visible) }
                    .onFailure { job.commit() }
            }
            throw error
        }
        jobs.forEach { it.commit() }
    }
}

private fun closeLensMesh(mesh: MeshResource) {
    runCatching { mesh.close() }.onFailure { Log.w(TAG_PORTHOLE_SPACE, "SKY-LENS: 网格释放失败", it) }
}

private class LensWrite(val stream: LensStream) {
    private var owned = stream.buffers.takeSpare()
    val next: MeshResource get() = checkNotNull(owned)

    fun prepare() {
        val spare = owned
        if (spare != null) {
            stream.updateDetached(spare)
        } else {
            val mesh = stream.buildRaw().use { MeshResource.createWithRawMesh(it, "SkyLens") }
            owned = mesh
            mesh.toGlobal()
        }
    }

    fun commit() {
        stream.buffers.committed(next)
        owned = null
    }

    fun discard() {
        owned?.let(::closeLensMesh)
        owned = null
    }
}

/** 原始坐标与 UV 快照只读。两份偏折缓冲轮换，永远从原始坐标开始计算。 */
private class LensStream(val mesh: MeshResource, skySphere: Boolean, halo: Boolean) {
    private val source = mesh.getPositions()
    private val stars = if (skySphere) null else LensedStars(source, requireNotNull(mesh.getColors()), halo)
    val arcCount: Int get() = stars?.arcCount ?: 0
    private val warped = if (skySphere) FloatArray(source.size) else FloatArray(0)
    val count = source.size / 3
    private val layout = SkyLayout(mesh, stars)
    val buffers = LensBuffers(mesh, ::closeLensMesh)

    init {
        require(count > 0 && mesh.valid) { "无顶点快照" }
    }

    fun warp(lens: GravitationalLens?, flight: WarpScenery?) {
        if (flight != null) {
            if (stars == null) flight.panorama(source, warped) else stars.sweep(flight)
        } else if (lens != null) {
            if (stars == null) lens.warpPositions(source, warped) else stars.warp(lens)
        }
    }
    fun buildRaw(): RawMesh = layout.build(warped)

    fun updateDetached(spare: MeshResource) {
        check(spare.valid)
        check(spare.updateRawMeshVertexBuffer(0) { buffer ->
            if (stars == null) buffer.asFloatBuffer().put(warped)
            else buffer.asIntBuffer().put(stars.warped)
            true
        })
    }
}

/** 天球保留 UV。星核同槽提交位置和颜色，弧段索引只在第一次换动态网格时生成。 */
private class SkyLayout(mesh: MeshResource, private val stars: LensedStars?) {
    private val bounds: BoundingBox = mesh.getBoundingBox()
    private val baseIndices = mesh.getTriangleIndices()
    private val uv = if (stars == null || stars.halo) mesh.getUv0() else null

    fun build(positions: FloatArray): RawMesh {
        val count = stars?.vertexCount ?: (positions.size / 3)
        val indices = stars?.indices(baseIndices) ?: baseIndices
        require(indices.isNotEmpty())
        if (stars == null || stars.halo) require(uv != null && uv.size == 2 * count)
        RawMeshDescriptorBuilder().use { builder ->
            builder.streamLayout(RawMeshStreamLayout(bufferSlot = 0, stride = if (stars == null) 12 else 16))
                .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.POSITION, MeshVertexAttributeType.FLOAT3))
            if (uv != null) {
                builder.streamLayout(RawMeshStreamLayout(bufferSlot = 1, stride = 8))
                    .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.UV0, MeshVertexAttributeType.FLOAT2, false, 0, 1))
            }
            if (stars == null) {
                builder.streamLayout(RawMeshStreamLayout(bufferSlot = 2, stride = 4))
                    .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.COLOR, MeshVertexAttributeType.UBYTE4, true, 0, 2))
            } else {
                builder.streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.COLOR, MeshVertexAttributeType.UBYTE4, true, 12, 0))
            }
            builder.vertexCount(count).indexCount(indices.size).indexType(MeshIndexSizeType.UNSIGNED_INT)
                .boundingBox(bounds).isDynamic(true)
                .addSubMesh(0, indices.size, 0, "SkyLens").build().use { descriptor ->
                    val raw = RawMesh.create(descriptor)
                    try {
                        check(raw.populateVertexBuffer(0) {
                            if (stars == null) it.asFloatBuffer().put(positions) else it.asIntBuffer().put(stars.warped)
                            true
                        })
                        if (uv != null) check(raw.populateVertexBuffer(1) { it.asFloatBuffer().put(uv); true })
                        if (stars == null) {
                            val white = ByteArray(4 * count) { -1 }
                            check(raw.populateVertexBuffer(2) { it.duplicate().put(white); true })
                        }
                        check(raw.populateIndicesBuffer { it.asIntBuffer().put(indices); true })
                        return raw
                    } catch (error: Throwable) {
                        raw.close()
                        throw error
                    }
                }
        }
    }
}

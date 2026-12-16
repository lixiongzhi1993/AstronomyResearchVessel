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
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.toDoubleVec3
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.SkyBodyKind
import java.util.concurrent.Executor

/**
 * 只在黑洞近景工作。整片天空共用一套偏折，恒定视角没有网格写入。
 * 首次分层取快照，后台做偏折和原始缓冲填充。只在主线程读写正在绘制的资源。
 */
internal class SkyLensRig(private val worker: Executor) {
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val layers = LinkedHashMap<MeshResource, LensStream?>()
    private var busy = false
    private var lastUpdateMs = 0L
    private var center = Vec3.ZERO
    private var angle = 0f
    private var lens: GravitationalLens? = null

    fun clear() {
        if (lens == null) return
        lens = null
        for (stream in layers.values) stream?.restore()
    }

    fun dispose() {
        // 正在计算的结果回到主线程后只释放临时缓冲，不能再碰场景资源。
        lens = null
        layers.clear()
    }

    fun update(
        body: SkyBody?,
        sphere: MeshResource?,
        points: MeshResource?,
        halos: MeshResource?,
        lightPoints: MeshResource?,
        procedural: MeshResource?,
    ) {
        if (body == null || body.kind != SkyBodyKind.BLACK_HOLE || !body.halfAngleDegrees.isFinite() ||
            body.halfAngleDegrees < (if (lens == null) 2f else 1.6f)
        ) {
            clear()
            return
        }
        val now = nowMilliseconds()
        if (busy || (lens != null && now - lastUpdateMs < 100L)) return
        lastUpdateMs = now
        val theta = body.halfAngleDegrees
        val moved = lens == null || Vec3.dot(center, body.direction) < 0.99999f ||
            kotlin.math.abs(theta - angle) > angle * 0.025f
        if (moved) {
            center = body.direction
            angle = theta
            lens = GravitationalLens.of(center.toDoubleVec3(), Math.toRadians(theta.toDouble()))
        }
        val target = lens ?: return
        val next = when {
            sphere != null && sphere !in layers -> sphere
            procedural != null && procedural !in layers -> procedural
            points != null && points !in layers -> points
            halos != null && halos !in layers -> halos
            lightPoints != null && lightPoints !in layers -> lightPoints
            else -> null
        }
        if (!moved && next == null) return
        layers.keys.removeAll { !it.valid }
        val batch = if (moved) layers.values.filterNotNull() else emptyList()
        val start = nowMilliseconds()
        val first = next?.let {
            runCatching { LensStream(it, it === sphere) }.onFailure { error ->
                layers[it] = null
                Log.w(TAG_PORTHOLE_SPACE, "SKY-LENS: 无法读取天空网格 ${error.message}")
            }.getOrNull()
        }
        if (first == null && batch.isEmpty()) return
        val snapshotMs = nowMilliseconds() - start
        busy = true
        // 至多一个在途批次。复用 T0 烘焙队列，无黑洞的航段不常驻额外线程。
        worker.execute {
            val result = runCatching {
                for (stream in batch) stream.warp(target)
                first?.warp(target)
                first?.buildRaw()
            }
            main.post {
                busy = false
                result.getOrNull().use { raw ->
                    if (lens !== target) return@post
                    val commitStart = nowMilliseconds()
                    runCatching {
                        result.getOrThrow()
                        for (stream in batch) stream.upload()
                        if (first != null && raw != null && next.valid) {
                            check(next.replaceWithRawMesh(raw))
                            first.releaseLayout()
                            layers[next] = first
                            Log.i(TAG_PORTHOLE_SPACE, "SKY-LENS: 半角=$angle 顶点=${first.count} " +
                                "快照=${snapshotMs}ms 提交=${nowMilliseconds() - commitStart}ms")
                        }
                    }.onFailure {
                        if (next != null) layers[next] = null
                        Log.w(TAG_PORTHOLE_SPACE, "SKY-LENS: 保留原背景 ${it.message}")
                    }
                }
            }
        }
    }
}

/** 首次上传后只保留未偏折坐标与复用的输出数组。退出写回原坐标，重新靠近不会叠加偏折。 */
private class LensStream(private val mesh: MeshResource, skySphere: Boolean) {
    private val source = mesh.getPositions()
    private val warped = FloatArray(source.size)
    val count = source.size / 3
    private var layout: SkyLayout? = SkyLayout(mesh, skySphere)

    init {
        require(count > 0 && mesh.valid) { "无顶点快照" }
    }

    fun warp(lens: GravitationalLens) = lens.warpPositions(source, warped)
    fun buildRaw(): RawMesh = checkNotNull(layout).build(warped)
    fun releaseLayout() { layout = null }
    fun restore() = upload(source)

    fun upload(data: FloatArray = warped) {
        if (!mesh.valid) return
        runCatching {
            check(mesh.updateRawMeshVertexBuffer(0) { buffer ->
                buffer.asFloatBuffer().put(data)
                true
            })
        }.onFailure { Log.w(TAG_PORTHOLE_SPACE, "SKY-LENS: 更新失败 ${it.message}") }
    }
}

/** 天空球和星点都是无光照材质，按现有顶点顺序保留 UV、颜色、索引和包围盒。 */
private class SkyLayout(mesh: MeshResource, private val skySphere: Boolean) {
    private val bounds: BoundingBox = mesh.getBoundingBox()
    private val indices = mesh.getTriangleIndices()
    private val uv = mesh.getUv0()?.takeIf { it.isNotEmpty() }
    // LATLON 球只用纹理着色，模拟器读回的空颜色通道包含未初始化字节。
    private val starColors = if (skySphere) null else mesh.getColors()

    fun build(positions: FloatArray): RawMesh {
        val count = positions.size / 3
        val color = if (skySphere) ByteArray(4 * count) { -1 } else requireNotNull(starColors)
        require(indices.isNotEmpty() && (uv == null || uv.size == 2 * count) && color.size == 4 * count)
        require(!skySphere || uv != null)
        RawMeshDescriptorBuilder().use { builder ->
            builder.streamLayout(RawMeshStreamLayout(bufferSlot = 0, stride = 12))
                .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.POSITION, MeshVertexAttributeType.FLOAT3))
            val colorSlot = if (uv == null) 1 else 2
            if (uv != null) {
                builder.streamLayout(RawMeshStreamLayout(bufferSlot = 1, stride = 8))
                    .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.UV0, MeshVertexAttributeType.FLOAT2, false, 0, 1))
            }
            builder.streamLayout(RawMeshStreamLayout(bufferSlot = colorSlot, stride = 4))
                .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.COLOR, MeshVertexAttributeType.UBYTE4, true, 0, colorSlot))
            builder.vertexCount(count).indexCount(indices.size).indexType(MeshIndexSizeType.UNSIGNED_INT)
                .boundingBox(bounds).isDynamic(true)
                .addSubMesh(0, indices.size, 0, "SkyLens").build().use { descriptor ->
                    val raw = RawMesh.create(descriptor)
                    try {
                        check(raw.populateVertexBuffer(0) { it.asFloatBuffer().put(positions); true })
                        if (uv != null) check(raw.populateVertexBuffer(1) { it.asFloatBuffer().put(uv); true })
                        check(raw.populateVertexBuffer(colorSlot) { it.duplicate().put(color); true })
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

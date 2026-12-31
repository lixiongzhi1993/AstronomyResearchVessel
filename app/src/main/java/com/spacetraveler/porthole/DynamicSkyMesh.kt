package com.spacetraveler.porthole

import android.util.Log
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.MeshIndexSizeType
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.MeshVertexAttribute
import com.pico.spatial.core.ecs.resource.MeshVertexAttributeType
import com.pico.spatial.core.ecs.resource.RawMesh
import com.pico.spatial.core.ecs.resource.RawMeshDescriptorBuilder
import com.pico.spatial.core.ecs.resource.RawMeshStreamAttribute
import com.pico.spatial.core.ecs.resource.RawMeshStreamLayout
import com.spacetraveler.universe.adapter.OrbitRingBuffer
import com.spacetraveler.warp.WarpRedshiftCurtain

/** 只绑定一份无光照网格。保留材质、索引顺序、UV 和透明度，生命周期由原槽位管理。 */
internal class DynamicSkyMesh(private val mesh: MeshResource, private val name: String) {
    private var disabled = false
    private var indices: List<Int>? = null
    private var orbitIndices: IntArray? = null
    private var orbitVertexCount = 0
    private var bounds: BoundingBox? = null
    private var vertices = FloatArray(0)
    private var lastColors = IntArray(0)
    private var nextColors = IntArray(0)
    private var writes = 0
    val ready: Boolean get() = !disabled && (indices != null || orbitIndices != null)

    /** 红移两个半球各自方向固定。位置和索引只装一次，随后只写 RGBA8。 */
    fun curtain(geometry: WarpRedshiftCurtain.Geometry): Boolean {
        val box = RedshiftCurtainMesh.boundingBox()
        return submit({ RedshiftCurtainMesh.createModel(geometry) }, box) {
            val count = geometry.colors.size
            if (nextColors.size != count) nextColors = IntArray(count)
            for (i in 0 until count) nextColors[i] = curtainRgba(geometry.colors[i])
            if (indices != geometry.indices || lastColors.size != count) {
                val model = RedshiftCurtainMesh.createModel(geometry)
                pack(model, positionOnly = true)
                com.spacetraveler.platform.perfTrace("ST/curtainInstall") {
                    install(model, box, curtain = true)
                }
                lastColors = IntArray(count)
            } else if (!lastColors.contentEquals(nextColors)) {
                com.spacetraveler.platform.perfTrace("ST/curtainColorBuffer") {
                    check(mesh.updateRawMeshVertexBuffer(1) { it.asIntBuffer().put(nextColors); true })
                }
                noteWrite()
            } else {
                return@submit
            }
            val old = lastColors
            lastColors = nextColors
            nextColors = old
        }
    }

    /** 轨道流只持有上次提交的索引快照，场景暂存区可在提交返回后复用。 */
    fun replaceOrbit(buffer: OrbitRingBuffer, box: BoundingBox, fallback: () -> MeshModel): Boolean {
        if (buffer.vertexCount == 0 || buffer.indexCount == 0) {
            orbitIndices = null
            return mesh.replaceWithMeshModel(fallback(), box)
        }
        return submit(fallback, box) {
            val size = buffer.vertexCount * OrbitRingBuffer.STRIDE
            if (orbitVertexCount != buffer.vertexCount || bounds != box || !buffer.sameIndices(orbitIndices)) {
                val snapshot = buffer.indices.copyOf(buffer.indexCount)
                installRaw(buffer.vertexCount, buffer.vertices, snapshot, box, curtain = false)
                orbitIndices = snapshot
                orbitVertexCount = buffer.vertexCount
                bounds = box
            } else {
                check(mesh.updateRawMeshVertexBuffer(0) { it.asFloatBuffer().put(buffer.vertices, 0, size); true })
                noteWrite()
            }
        }
    }

    /** 星尘的可见段数、顶点连接和包围盒都会变，不能只对比顶点数。 */
    fun replaceStarDust(model: MeshModel, box: BoundingBox): Boolean {
        if (model.positions.isEmpty() || model.triangleIndices.isEmpty()) {
            indices = null
            return mesh.replaceWithMeshModel(model, box)
        }
        return submit({ model }, box) {
            val uploadBox = starDustUploadBounds(box, bounds)
            val rebuild = vertices.size != model.positions.size * 9 ||
                bounds !== uploadBox || indices != model.triangleIndices
            pack(model, positionOnly = false)
            if (rebuild) {
                com.spacetraveler.platform.perfTrace("ST/starDustInstall") {
                    install(model, uploadBox, curtain = false)
                }
            } else {
                check(mesh.updateRawMeshVertexBuffer(0) { it.asFloatBuffer().put(vertices); true })
                noteWrite()
            }
        }
    }

    private inline fun submit(fallback: () -> MeshModel, box: BoundingBox, update: () -> Unit): Boolean {
        if (!disabled) {
            try {
                update()
                return true
            } catch (error: Exception) {
                disabled = true
                Log.w(TAG_PORTHOLE_SPACE, "SKY-STREAM: $name 回退完整网格", error)
            }
        }
        return mesh.replaceWithMeshModel(fallback(), box)
    }

    private fun noteWrite() {
        if (++writes == 1) Log.i(TAG_PORTHOLE_SPACE, "SKY-STREAM: $name 首次增量写入成功")
    }

    private fun pack(model: MeshModel, positionOnly: Boolean) {
        val size = model.positions.size * (if (positionOnly) 3 else 9)
        if (vertices.size != size) vertices = FloatArray(size)
        val colors = if (positionOnly) null else requireNotNull(model.colors)
        val uv = if (positionOnly) null else requireNotNull(model.uv0)
        var j = 0
        for (i in model.positions.indices) {
            val v = model.positions[i]
            vertices[j++] = v.x
            vertices[j++] = v.y
            vertices[j++] = v.z
            if (colors == null || uv == null) continue
            val c = colors[i]
            vertices[j++] = c.red
            vertices[j++] = c.green
            vertices[j++] = c.blue
            vertices[j++] = c.alpha
            vertices[j++] = uv[i].x
            vertices[j++] = uv[i].y
        }
    }

    private fun install(model: MeshModel, box: BoundingBox, curtain: Boolean) {
        val triangles = model.triangleIndices
        installRaw(model.positions.size, vertices, triangles.toIntArray(), box, curtain)
        indices = triangles
        bounds = box
    }

    private fun installRaw(count: Int, data: FloatArray, triangles: IntArray, box: BoundingBox, curtain: Boolean) {
        val size = count * (if (curtain) 3 else OrbitRingBuffer.STRIDE)
        RawMeshDescriptorBuilder().use { b ->
            b.streamLayout(RawMeshStreamLayout(bufferSlot = 0, stride = if (curtain) 12 else 36))
                .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.POSITION, MeshVertexAttributeType.FLOAT3))
            if (curtain) {
                b.streamLayout(RawMeshStreamLayout(bufferSlot = 1, stride = 4))
                    .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.COLOR, MeshVertexAttributeType.UBYTE4, true, 0, 1))
            } else {
                b.streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.COLOR, MeshVertexAttributeType.FLOAT4, false, 12, 0))
                    .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.UV0, MeshVertexAttributeType.FLOAT2, false, 28, 0))
            }
            b.vertexCount(count).indexCount(triangles.size).indexType(MeshIndexSizeType.UNSIGNED_INT)
                .boundingBox(box).isDynamic(true).addSubMesh(0, triangles.size, 0, name).build().use { desc ->
                    RawMesh.create(desc).use { raw ->
                        check(raw.populateVertexBuffer(0) { it.asFloatBuffer().put(data, 0, size); true })
                        if (curtain) check(raw.populateVertexBuffer(1) { it.asIntBuffer().put(nextColors); true })
                        check(raw.populateIndicesBuffer { it.asIntBuffer().put(triangles); true })
                        check(mesh.replaceWithRawMesh(raw))
                    }
                }
        }
    }
}

/** Android 小端 IntBuffer 中的字节顺序为 R G B A。 */
internal fun curtainRgba(rgb: Int): Int =
    (0xff shl 24) or ((rgb and 255) shl 16) or (rgb and 0xff00) or ((rgb ushr 16) and 255)

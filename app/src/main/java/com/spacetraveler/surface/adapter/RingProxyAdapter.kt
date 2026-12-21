package com.spacetraveler.surface.adapter

import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.surface.RingProxyMesh
import kotlin.math.abs
import kotlin.math.max

/**
 * `surface` 域的 **SDK 适配层**：把纯数据的星环网格交给平台（与 [SphereProxyAdapter] 同一条通路）。
 *
 * 材质用 **`BlendingMode.TRANSPARENT`**（不是球面代理的 OPAQUE）：环是半透明尘层，
 * 覆盖率烘在顶点 alpha 里，近侧环要能**部分遮住**身后的行星（alpha 混合），
 * 这跟「星尘 / 云穹顶用 ADD 只加光不遮光」是两种需求。
 */
fun createRingMeshModel(mesh: RingProxyMesh): MeshModel {
    val vertexCount = mesh.vertexCount
    val positions = ArrayList<Vector3>(vertexCount)
    val normals = ArrayList<Vector3>(vertexCount)
    val colors = ArrayList<Color4>(vertexCount)

    for (vertex in 0 until vertexCount) {
        val p = vertex * 3
        val c = vertex * 4
        positions += Vector3(mesh.positions[p], mesh.positions[p + 1], mesh.positions[p + 2])
        normals += Vector3(mesh.normals[p], mesh.normals[p + 1], mesh.normals[p + 2])
        colors += Color4(mesh.colors[c], mesh.colors[c + 1], mesh.colors[c + 2], mesh.colors[c + 3])
    }

    return MeshModel(
        positions = positions,
        triangleIndices = mesh.indices.toList(),
        normals = normals,
        colors = colors,
        uv0 = mesh.uv?.let { uv -> List(vertexCount) { com.pico.spatial.core.math.Vector2(uv[it*2], uv[it*2+1]) } },
    )
}

/**
 * 建星环代理的网格资源。与 [createSphereProxyResource] 同一条「一次建、整会话复用」的生命周期。
 *
 * @param mesh 环面几何（行星半径单位）
 * @param name 资源名，出现在平台日志里
 */
fun createRingResource(mesh: RingProxyMesh, name: String = "RingProxy"): MeshResource =
    MeshResource.createWithMeshModel(createRingMeshModel(mesh), ringBoundingBox(mesh), name)

/**
 * 环面包围盒：取各轴最大范围（环面可能不是水平朝向，用立方体兜住），再留 5% 余量。
 * 包围盒只参与视锥剔除、不影响绘制，偏大没有代价。
 */
private fun ringBoundingBox(mesh: RingProxyMesh): BoundingBox {
    var maxAbs = 0f
    for (i in 0 until mesh.vertexCount * 3) {
        maxAbs = max(maxAbs, abs(mesh.positions[i]))
    }
    val half = (maxAbs * 1.05f).coerceAtLeast(0.01f)
    return BoundingBox(Vector3.ZERO, Vector3(half, half, half))
}

/**
 * 星环代理的材质：透明混合，基色白、关色调映射（与球面代理同两条硬要求）。
 *
 * 覆盖率在**顶点 alpha**里；基色必须白，否则顶点色会被乘成近黑。
 */
fun createRingMaterial(texture: com.pico.spatial.core.ecs.resource.TextureResource? = null): UnlitMaterial =
    UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
        setBaseColor(Color4(1f, 1f, 1f, 1f))
        setApplyToneMapping(false)
        if (texture != null) {
            setCullingMode(com.pico.spatial.core.ecs.resource.MaterialCullingMode.NONE)
            setBaseColorTexture(texture)
        }
    }

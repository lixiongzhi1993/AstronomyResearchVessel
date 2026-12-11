package com.spacetraveler.surface.adapter

import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.surface.TerrainShellMesh

/**
 * **全球壳**（S 层）的 SDK 适配：纯数据网格 → 平台资源。
 *
 * 与 [createSphereProxyResource] 同一分工：`surface/` 根下的领域包只算数据，
 * SDK 类型只出现在本包（`modular-decoupling.mdc`）。
 *
 * 与代理的区别只有三处，都是**有意的**：
 *
 * | 项 | 代理 | 壳 |
 * | --- | --- | --- |
 * | 混合 | `TRANSPARENT`（要能淡入淡出） | `OPAQUE`（常驻背景，不需要淡出） |
 * | 深度写 | 关（透明层不写） | **开**（近层靠深度测试叠在壳上面） |
 * | 生命周期 | 换带时建 / 收 | 一颗天体一份，会话内不销毁 |
 *
 * 如果壳用透明混合，它会与近层按绘制顺序混合、且不写深度 —— 近层叠上来时就变成
 * "两层半透明互相透出"，地平线附近会看到壳的背面。所以它必须是**不透明背景**。
 *
 * @param mesh [com.spacetraveler.surface.TerrainShell.build] 的产物
 */
fun createTerrainShellMeshModel(mesh: TerrainShellMesh): MeshModel {
    val vertexCount = mesh.vertexCount
    val positions = ArrayList<Vector3>(vertexCount)
    val normals = ArrayList<Vector3>(vertexCount)
    val colors = ArrayList<Color4>(vertexCount)
    for (vertex in 0 until vertexCount) {
        val base = vertex * 3
        positions += Vector3(mesh.positions[base], mesh.positions[base + 1], mesh.positions[base + 2])
        normals += Vector3(mesh.normals[base], mesh.normals[base + 1], mesh.normals[base + 2])
        colors += Color4(mesh.colors[base], mesh.colors[base + 1], mesh.colors[base + 2], 1f)
    }
    return MeshModel(
        positions = positions,
        triangleIndices = mesh.indices.toList(),
        normals = normals,
        colors = colors,
    )
}

/**
 * 建壳的网格资源。
 *
 * `createWithMeshModel` 实测约 0.5 s/次（KB 06 §7.4 —— 含首次着色器 / 缓冲开销），
 * 所以**一颗天体只建一次**，由 [com.spacetraveler.surface.adapter.TerrainSurfaceRig]
 * 在渐进装配期（`preparing`）付这笔钱，之后只改变换、不改网格。
 *
 * @param name 资源名，出现在平台日志里，便于排查"哪个网格泄漏了"
 */
fun createTerrainShellResource(
    mesh: TerrainShellMesh,
    name: String = "TerrainShell",
): MeshResource =
    MeshResource.createWithMeshModel(createTerrainShellMeshModel(mesh), unitSphereBoundingBox(), name)

/**
 * 壳的材质：不透明、写深度、不着色映射、不做背面剔除。
 *
 * - 基色必须显式白色：顶点色就是最终颜色，基色不是白会被乘暗（KB C56）；
 * - 色调映射必须关：与星空 / 地形同一条口径，否则地平线处会跳亮度台阶；
 * - 剔除关掉：六个面的绕向已按外向校正过（单测锁住），但壳是**背景兜底层**，
 *   一旦某一面被误剔就是"天上一个大洞"，而多画一倍的片元只是 3 千个三角形。
 *   这条取舍与地形槽位（`TerrainMeshPool` 的共享材质）一致。
 */
fun createTerrainShellMaterial(): UnlitMaterial =
    UnlitMaterial.create(BlendingMode.OPAQUE).apply {
        setBaseColor(Color4.WHITE)
        setApplyToneMapping(false)
        setCullingMode(MaterialCullingMode.NONE)
        setDepthTest(true)
        setDepthWrite(true)
        setOpacity(1f)
    }

package com.spacetraveler.surface.adapter

import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.surface.SphereProxyMesh

/**
 * `surface` 域的 **SDK 适配层**：把纯数据的网格交给平台。
 *
 * ## 为什么单独一个包
 *
 * `modular-decoupling.mdc` 要求领域层（`surface/` 根下那些文件）不得 import `com.pico.spatial.*`。
 * 这条不是洁癖：SDK 类型一旦进领域层，模拟器与真机的差异就会散落各处，
 * 换一个 API 要改十个文件，而 `BodyScale` / `TerrainHeightField` 那些**纯函数**也就
 * 不能再在 JVM 单测里跑。所以"能算的"和"能画的"分开放，本包是唯一的交界。
 *
 * ## 材质只能是 `UnlitMaterial`
 *
 * 平台没有雾、没有后期，`ShaderGraphMaterial` 只能从 asset bundle 加载
 * （`design/universe-visuals.md` §1.1）。所以光照与大气全部烘在顶点色里
 * （`SurfaceColorizer`），材质只负责"把顶点色原样画出来"。
 */

/**
 * 单位球代理 → `MeshModel`。
 *
 * 顶点数 2,562（L4）或 10,242（L5），一次性转换，可以接受逐顶点装箱：
 * 这份模型每次进入 T1 带只建一次，不参与每帧路径。
 *
 * @param mesh [com.spacetraveler.surface.SphereProxy.build] 的产物
 * @return 可直接喂给 [MeshResource.createWithMeshModel] 的模型
 */
fun createSphereProxyMeshModel(mesh: SphereProxyMesh): MeshModel {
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
 * 建球面代理的网格资源。
 *
 * `createWithMeshModel` 实测约 0.5 s（KB 06 §7.4），所以**只在换带时调一次**，
 * 不要放进每帧路径；接近天体时改的是变换矩阵，不改网格。
 *
 * @param mesh 单位球几何
 * @param name 资源名，出现在平台日志里，便于排查"哪个网格泄漏了"
 */
fun createSphereProxyResource(mesh: SphereProxyMesh, name: String = "SurfaceSphereProxy"): MeshResource =
    MeshResource.createWithMeshModel(createSphereProxyMeshModel(mesh), unitSphereBoundingBox(), name)

/**
 * 单位球的包围盒。
 *
 * 用 `BoundingBox(center, halfExtent)` 这个构造：SDK 的第二个参数是**半尺寸**
 * （KB 06 已用 `javap` 核对 `getCenter` / `getHalfExtent`）。
 * 包围盒只参与视锥剔除、不影响绘制，所以取 1.05 倍留一点余量，偏大没有代价。
 */
fun unitSphereBoundingBox(): BoundingBox =
    BoundingBox(Vector3.ZERO, Vector3(BOUNDING_HALF_EXTENT, BOUNDING_HALF_EXTENT, BOUNDING_HALF_EXTENT))

/**
 * 球面代理的材质。
 *
 * **基色必须显式设成白色**：`UnlitMaterial` 的默认基色不保证是白，
 * 不是白的时候顶点色会被乘成接近黑（S0 探针踩过这条，见 `TerrainMeshBudgetProbe`）。
 *
 * **色调映射必须关**：平台默认 `true`，实测把 50% 灰压到 22%、纯白压到 80%（KB C56）。
 * 球面代理与它背后的星空画在同一扇窗里（星空层都关了映射），不关就会在地平线处跳亮度台阶。
 *
 * ## 为什么是透明混合（2026-11-18 改，跨带淡化）
 *
 * 原来是 `BlendingMode.OPAQUE`，于是球面代理**只能在某一帧整层出现 / 整层消失** ——
 * 这就是用户看到的「靠近时球体模型突变一次」。改成 `TRANSPARENT` 之后
 * [UnlitMaterial.setOpacity] 才有意义（不透明混合下 alpha 被忽略），
 * 组合根按 `CrossBandFade` 的斜坡把它从 0 淡到 1。
 *
 * 代价与取舍：透明混合不写深度（否则同一颗球的自遮挡会按绘制顺序出错），
 * 而球面代理本来就画在星空层**前面**、且是窗外唯一的大块实体，不写深度不会漏遮挡。
 */
fun createSphereProxyMaterial(): UnlitMaterial =
    UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
        setBaseColor(Color4(1f, 1f, 1f, 1f))
        // 顶点色就是最终颜色；淡入淡出走 setOpacity，不动基色（基色带 alpha 会与贴图相乘）
        setOpacity(1f)
        // **不显式设剔除**：默认的背面剔除是对的 —— 透明混合下把背面也画出来，
        // 会让"正在淡出的球"透出自己后半球的顶点色，观感像两层球重叠。
        setDepthWrite(false)
        setDepthTest(true)
        setApplyToneMapping(false)
    }

/** 包围盒相对单位球的余量。1.05 = 5%，只影响剔除，不影响绘制。 */
private const val BOUNDING_HALF_EXTENT = 1.05f

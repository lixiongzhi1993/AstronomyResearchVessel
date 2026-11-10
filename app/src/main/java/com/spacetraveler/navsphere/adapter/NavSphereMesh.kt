package com.spacetraveler.navsphere.adapter

import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.Vec3
import com.spacetraveler.navsphere.ColoredSphereRibbon
import com.spacetraveler.navsphere.SphereRibbon

/**
 * 导航球的**网格生成**（只算顶点 / 法线 / 索引，不碰材质与实体）。
 *
 * ## 两套坐标系，同一套角宽规律
 *
 * | 网格 | 顶点坐标 | 实体缩放 | 角宽 |
 * | --- | --- | --- | --- |
 * | 准星 / 逃逸圈 | **单位球**（半径 1） | = 球半径 | 建网格时按角宽换成弦长，缩放后角宽守恒 |
 *
 * 所以准星的网格建一次就够，改半径只改实体缩放（见 [NavSphereRig]），
 * 不需要重建顶点 —— 这条是"半径可调但线看起来一样粗"的实现方式。
 *
 * 锚点模型（飞船标定物）**不在这里**：它是一份 GLB（`assets/starship/shipfly.glb`），
 * 由 `ShipAnchorModel.kt` 异步加载成实体，本文件只管程序化生成的球面细带。
 */

/** 单位球网格的包围盒半尺寸：留 5% 余量，只影响视锥剔除。 */
private const val UNIT_SPHERE_BOUNDING_HALF_EXTENT = 1.06f

/**
 * 把 [SphereRibbon] 列表三角化成网格。
 *
 * 每条细带两个三角形（`0-1-2` + `0-2-3`），不共享顶点：共享会让整条细带
 * 变成一个法线的平面，加法混合下看不出差别，但以后换成受光材质就会糊。
 *
 * @param ribbons 细带（单位球坐标）
 * @return 网格模型；`ribbons` 为空时返回空网格（平台会画 0 个三角形，不报错）
 */
fun ribbonMeshModel(ribbons: List<SphereRibbon>): MeshModel {
    val positions = ArrayList<Vector3>(ribbons.size * 4)
    val normals = ArrayList<Vector3>(ribbons.size * 4)
    val indices = ArrayList<Int>(ribbons.size * 6)
    ribbons.forEach { ribbon ->
        val base = positions.size
        ribbon.corners.forEach { corner ->
            positions.add(corner.toVector3())
            // 法线取径向（朝球心）：这些条带是"贴在球面上的发光片"，
            // 加法混合下法线不参与着色，但换受光材质时它是对的。
            normals.add(Vector3(-corner.x, -corner.y, -corner.z).normalize())
        }
        indices.add(base)
        indices.add(base + 1)
        indices.add(base + 2)
        indices.add(base)
        indices.add(base + 2)
        indices.add(base + 3)
    }
    return MeshModel(positions = positions, triangleIndices = indices, normals = normals)
}

/**
 * 把**带顶点色**的球面细带三角化成网格（目标箭头 / 目标光点 / 可见范围预览圆用）。
 *
 * ## 与 [ribbonMeshModel] 的唯一区别
 *
 * 顶点色。亮度分 6 档之后，若用"每档一个材质"就得建 6 份材质、6 个实体；
 * 平台的 `MeshModel` 支持 `colors`，加法混合下顶点色就是亮度贡献，
 * 所以**一个网格 + 一份白色基色材质**就能画完全部箭头。
 *
 * ## 三角化
 *
 * 按 `0` 号顶点做扇形：`n` 个顶点给 `n−2` 个三角形（3 → 1 个，4 → 2 个）。
 * 这些细带都是凸的（三角形 / 圆周四边形），扇形永远正确；不共享顶点，
 * 保证以后换受光材质时每条带仍是平面。
 *
 * @param ribbons 细带（单位球坐标 + 顶点色）
 * @return 网格模型；空输入返回空网格
 */
fun coloredRibbonMeshModel(ribbons: List<ColoredSphereRibbon>): MeshModel {
    val positions = ArrayList<Vector3>(ribbons.size * 4)
    val normals = ArrayList<Vector3>(ribbons.size * 4)
    val colors = ArrayList<Color4>(ribbons.size * 4)
    val indices = ArrayList<Int>(ribbons.size * 6)
    ribbons.forEach { ribbon ->
        if (ribbon.corners.size < 3) return@forEach
        val base = positions.size
        ribbon.corners.forEach { corner ->
            positions.add(corner.toVector3())
            // 法线取"朝球心"：与 ribbonMeshModel 同一条规矩（加法混合下不参与着色）
            normals.add(Vector3(-corner.x, -corner.y, -corner.z).normalize())
            colors.add(Color4(ribbon.color.red, ribbon.color.green, ribbon.color.blue, 1f))
        }
        for (index in 1 until ribbon.corners.size - 1) {
            indices.add(base)
            indices.add(base + index)
            indices.add(base + index + 1)
        }
    }
    return MeshModel(
        positions = positions,
        triangleIndices = indices,
        normals = normals,
        colors = colors,
    )
}

/** 单位球网格的包围盒（本地坐标；实体缩放会一并放大）。 */
fun unitSphereBoundingBox(): BoundingBox =
    BoundingBox(
        Vector3.ZERO,
        Vector3(UNIT_SPHERE_BOUNDING_HALF_EXTENT, UNIT_SPHERE_BOUNDING_HALF_EXTENT, UNIT_SPHERE_BOUNDING_HALF_EXTENT),
    )

/** 本项目 `Vec3` → SDK `Vector3`（适配层内部用；与 `platform/VectorBridge` 同义）。 */
private fun Vec3.toVector3(): Vector3 = Vector3(x, y, z)

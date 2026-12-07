package com.spacetraveler.star

import com.spacetraveler.compact.CompactStructure

/**
 * 中子星**两极射流的脊柱**网格（纯数据，单位 = 星体半径）。
 *
 * ## 为什么是"管状网格"而不是子项目的体积积分
 *
 * 子项目用逐像素的发射-吸收积分画射流（`ShellBody.jetVolume`），在 4K 静帧上最真；
 * 本项目在 PICO Spatial SDK 里**没有逐像素着色器入口**（只有 `UnlitMaterial` 与
 * 已验过的无光照着色器图，见 `gpu-dual-path.mdc`），逐像素积分在 XR2 上也跑不动。
 * 所以这里把同一条**中心线 / 半径 / 衰减**变成一层加法混合的细管（脊柱）：
 * 半径 [CompactStructure.JET_SPINE_RADII]，沿长度几乎不变粗，末端羽化收口。
 *
 * 外面那层"散开、化掉的丝"是另一份网格（[buildJetPlumeMesh]），两者共用同一套
 * 中心线与相位，靠 `JetEntities` 的两个实体叠在一起。
 *
 * 代价写在文档里：侧看是一根发光的细线，不是真正的体积雾；飞船飞进射流内部时
 * 会看到网格内壁，所以 [CompactStructure.jetLevel] 在结构半角变大时把整层淡出。
 *
 * ## 单位
 *
 * 全部以**星体半径**为单位：轴向到 [CompactStructure.JET_OUTER_RADII]，截面半径由
 * [CompactStructure.spineRadiusRadii]（根部线性收口 + 末端羽化）给出。实体按光球
 * 渲染半径整体缩放，所以同一份网格能给任何半径的中子星用
 * （`TransformComponent.setScaleVector` 是唯一随距离变的东西）。
 *
 * 几何公式全部在 [CompactStructure]（`conePoint` / `coneSurfaceNormal`），不在这里另写一份：
 * 包络半径就是用同一组公式算出来的，两份公式一旦漂移，"包络包住网格"立刻不成立。
 *
 * @param phaseRadians 弯折相位（由天体种子派生），同一种子同一条射流
 * @param bodyRadiusRadii 脊柱半径（[CompactStructure.JET_SPINE_RADII]）
 * @param red 顶点色 R（线性，0–1）；沿长度按 [CompactStructure.emissionLevel] 调制
 *   （中段恒定 → 亮结 → 末端衰减 → 羽化收 0）
 * @param green 顶点色 G
 * @param blue 顶点色 B
 * @return 含两极的网格；入参非法时返回空网格（调用方降级为不画射流）
 */
fun buildJetMesh(
    phaseRadians: Double,
    bodyRadiusRadii: Double,
    red: Float,
    green: Float,
    blue: Float,
): StarMeshData {
    if (!phaseRadians.isFinite() || !(bodyRadiusRadii > 0.0) || !bodyRadiusRadii.isFinite()) {
        return StarMeshData(FloatArray(0), FloatArray(0), FloatArray(0), FloatArray(0), IntArray(0))
    }
    val stations = CompactStructure.JET_SPINE_STATIONS
    val segments = CompactStructure.JET_RING_SEGMENTS
    val vertexCount = 2 * stations * segments
    val positions = FloatArray(vertexCount * 3)
    val normals = FloatArray(vertexCount * 3)
    val colors = FloatArray(vertexCount * 3)
    val indices = IntArray(2 * (stations - 1) * segments * 6)
    var vertex = 0
    var index = 0
    for (pole in 0..1) {
        val sign = if (pole == 0) 1.0 else -1.0
        val ringStart = vertex
        for (station in 0 until stations) {
            val axial = CompactStructure.stationAxialRadii(station)
            // 顶点色带**面亮度**（中段恒定 → 亮结 → 末端衰减 → 羽化收 0）。
            // 羽的绝对亮度差由材质基色给（`JetEntities.SHEATH_COLOR_SHARE`），
            // 所以脊柱这一段只写"沿长度怎么变"。
            val level = CompactStructure.emissionLevel(axial).toFloat()
            for (segment in 0 until segments) {
                val point = CompactStructure.conePoint(phaseRadians, axial, bodyRadiusRadii, segment) * sign
                val normal = CompactStructure.coneSurfaceNormal(phaseRadians, axial, segment) * sign
                val base = vertex * 3
                positions[base] = point.x.toFloat()
                positions[base + 1] = point.y.toFloat()
                positions[base + 2] = point.z.toFloat()
                normals[base] = normal.x.toFloat()
                normals[base + 1] = normal.y.toFloat()
                normals[base + 2] = normal.z.toFloat()
                colors[base] = red * level
                colors[base + 1] = green * level
                colors[base + 2] = blue * level
                vertex++
            }
        }
        // 相邻两圈之间连三角面。绕向朝外（法线指向远离轴的方向），加法混合不写深度，
        // 绕向只影响剔除；`createGlowMaterial` 用 `CULLING_NONE`，这里仍按正向给。
        for (station in 0 until stations - 1) {
            for (segment in 0 until segments) {
                val next = (segment + 1) % segments
                val a = ringStart + station * segments + segment
                val b = ringStart + station * segments + next
                val c = ringStart + (station + 1) * segments + segment
                val d = ringStart + (station + 1) * segments + next
                indices[index++] = a
                indices[index++] = c
                indices[index++] = b
                indices[index++] = b
                indices[index++] = c
                indices[index++] = d
            }
        }
    }
    return StarMeshData(positions, normals, colors, FloatArray(0), indices)
}


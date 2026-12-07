package com.spacetraveler.star

import com.spacetraveler.compact.CompactStructure
import com.spacetraveler.math.DoubleVec3
import kotlin.math.cos
import kotlin.math.sin

/**
 * 中子星两极射流的**羽**：6 条绕轴的细丝，合并成一份网格（1 个实体）。
 *
 * ## 为什么是"几条细丝"而不是"一层锥面"
 *
 * 参照图（负责人 2026-12-06 提供的实拍 / 示意图）里，外扩部分不是一片连续的曲面，
 * 而是**互相穿插、末端化开的几条柔软的丝**。加法混合的锥面网格无论如何调半径，
 * 画出来都是一层"半透明漏斗"，边缘是硬的；要读出"柔软"，只能真的画成几根细管，
 * 让它们之间留出黑底、让它们交叉、让每条丝自己的末端逐渐消失。
 *
 * ## 为什么 6 条丝合成一份网格（一个实体）
 *
 * 平台每个 `ModelEntity` 都要一次 `addChild` + 一次材质绑定；6 条丝 × 2 极 = 12 个实体
 * 会带来 12 次绘制与 12 份材质，而它们共用同一个颜色与混合模式。
 * 合并成一份网格后是 **1 个实体、1 次绘制**（顶点约 2160，与原来的一层锥面同量级）。
 *
 * ## 单位与朝向
 *
 * 与脊柱完全相同：单位 = **星体半径**、沿 +Y 建、负极是正极取反（`p` 与 `n` 同时取反），
 * 所以两极严格镜像 —— 这是负责人「注意两极对称」的硬要求，不允许"两条各建一套参数"。
 *
 * @param phaseRadians 编织 / 扭角的起始相位（由天体种子派生，同种子同一条羽）
 * @param red 顶点色 R（线性，0–1）
 * @param green 顶点色 G
 * @param blue 顶点色 B
 * @return 含两极的网格；入参非法时返回空网格（调用方降级为"只有脊柱"）
 */
fun buildJetPlumeMesh(
    phaseRadians: Double,
    red: Float,
    green: Float,
    blue: Float,
): StarMeshData {
    if (!phaseRadians.isFinite()) {
        return StarMeshData(FloatArray(0), FloatArray(0), FloatArray(0), FloatArray(0), IntArray(0))
    }
    val strands = CompactStructure.JET_PLUME_STRAND_COUNT
    val stations = CompactStructure.JET_PLUME_STATIONS
    val segments = CompactStructure.JET_PLUME_TUBE_SEGMENTS
    val vertexCount = 2 * strands * stations * segments
    val positions = FloatArray(vertexCount * 3)
    val normals = FloatArray(vertexCount * 3)
    val colors = FloatArray(vertexCount * 3)
    val indices = IntArray(2 * strands * (stations - 1) * segments * 6)
    var vertex = 0
    var index = 0
    for (pole in 0..1) {
        // 负极 = 正极整体取反：位置与法向都乘 -1，两极因此严格镜像。
        val sign = if (pole == 0) 1.0 else -1.0
        for (strand in 0 until strands) {
            val ringStart = vertex
            for (station in 0 until stations) {
                val span = CompactStructure.plumeStationSpan(station)
                val center = CompactStructure.plumeStrandCenter(phaseRadians, span, strand)
                val tangent = CompactStructure.plumeStrandTangent(phaseRadians, span, strand)
                val (major, minor) = CompactStructure.coneFrame(tangent)
                val radius = CompactStructure.plumeStrandRadiusRadii(span, strand)
                // 顶点色带"沿长度怎么淡"：丝的起点淡入、末端化开（每条丝终点不同）。
                val level = CompactStructure.plumeStrandLevel(span, strand).toFloat()
                for (segment in 0 until segments) {
                    val angle = 2.0 * kotlin.math.PI * segment / segments
                    val cosAngle = cos(angle)
                    val sinAngle = sin(angle)
                    val point =
                        (center + major * (radius * cosAngle) + minor * (radius * sinAngle)) * sign
                    val normal: DoubleVec3 =
                        if (radius > 1e-9) {
                            (major * cosAngle + minor * sinAngle).normalized()
                        } else {
                            major
                        }
                    val base = vertex * 3
                    positions[base] = point.x.toFloat()
                    positions[base + 1] = point.y.toFloat()
                    positions[base + 2] = point.z.toFloat()
                    normals[base] = (normal * sign).x.toFloat()
                    normals[base + 1] = (normal * sign).y.toFloat()
                    normals[base + 2] = (normal * sign).z.toFloat()
                    colors[base] = red * level
                    colors[base + 1] = green * level
                    colors[base + 2] = blue * level
                    vertex++
                }
            }
            // 相邻两圈连三角面（每根丝各自成管，不跨丝连接）。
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
    }
    return StarMeshData(positions, normals, colors, FloatArray(0), indices)
}

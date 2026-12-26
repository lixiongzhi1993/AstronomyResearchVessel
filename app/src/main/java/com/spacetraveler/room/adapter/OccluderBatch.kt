package com.spacetraveler.room.adapter

import com.pico.spatial.core.math.Vector3
import com.spacetraveler.platform.toVector3
import com.spacetraveler.room.RoomPose
import java.util.UUID
import kotlin.math.floor

/**
 * 只在写深度的渲染层合并同材质几何。原锚点仍供稳定确认、定位、吸附和增量刷新使用。
 * 同一组被替换或移除一员时，重新用当前成员的原始几何建组，不拼接旧的挖孔结果。
 */
internal class OccluderBatch(val sources: List<RoomMesh>) {
    fun unchanged(wanted: Map<UUID, RoomMesh>): Boolean = sources.all { wanted[it.anchorUUID] === it }

    fun geometry(): RoomMesh {
        if (sources.size == 1) return sources.first()
        val points = ArrayList<Vector3>(sources.sumOf { it.vertices.size })
        val indices = ArrayList<Int>(sources.sumOf { it.indices.size })
        for (anchor in sources) {
            val offset = points.size
            anchor.vertices.mapTo(points) { anchor.point(it).toVector3() }
            anchor.indices.mapTo(indices) { offset + it }
        }
        // 顶点已在房间坐标系。根实体仍负责房间校准，不再对本组施加锚点局部变换。
        return RoomMesh(sources.first().anchorUUID, RoomPose.Identity, Vector3.ONE, points, indices, emptyList())
    }

    companion object {
        // 限制包围盒扩张和一个锚点更新时的重传量。单个大锚点原样提交。
        private const val CELL_M = 3f
        private const val MAX_VERTICES = 8192
        private const val MAX_INDICES = 49152

        fun partition(
            anchors: List<RoomMesh>,
            keepSeparate: (RoomMesh) -> Boolean = { false },
        ): List<OccluderBatch> {
            val result = mutableListOf<OccluderBatch>()
            val (separate, nearby) = anchors.partition(keepSeparate)
            separate.mapTo(result) { OccluderBatch(listOf(it)) }
            // 用首个顶点作空间分组键，只影响合批密度。剔除仍使用全部顶点的真实包围盒。
            val cells = nearby.groupBy { anchor ->
                val p = anchor.point(anchor.vertices.first())
                Pair(floor(p.x / CELL_M).toInt(), floor(p.z / CELL_M).toInt())
            }
            for (cell in cells.values) {
                var group = mutableListOf<RoomMesh>()
                var points = 0
                var indices = 0
                for (anchor in cell) {
                    if (group.isNotEmpty() && (points + anchor.vertices.size > MAX_VERTICES ||
                            indices + anchor.indices.size > MAX_INDICES)) {
                        result += OccluderBatch(group)
                        group = mutableListOf()
                        points = 0
                        indices = 0
                    }
                    group += anchor
                    points += anchor.vertices.size
                    indices += anchor.indices.size
                }
                result += OccluderBatch(group)
            }
            return result
        }
    }
}

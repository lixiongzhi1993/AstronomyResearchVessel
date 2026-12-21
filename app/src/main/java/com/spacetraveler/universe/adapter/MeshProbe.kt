package com.spacetraveler.universe.adapter

import android.util.Log
import com.pico.spatial.sense.mesh.MeshAnchor
import com.pico.spatial.sense.mesh.MeshTrackingManager
import kotlinx.coroutines.delay

/**
 * 空间网格探针：确认「模拟器到底给不给环境网格」，并把它归纳成几行可读的结论。
 *
 * ## 为什么需要它
 *
 * 舷窗要贴在墙上，墙面就必须来自环境本身。官方文档里
 * [MeshTrackingManager] 是公开能力，但**模拟器是否真的提供网格**必须实测：
 * 官方的 Spatial Mesh 示例标注「需要 PICO OS 6 真机」，
 * 而本项目的模拟器场景由 `com.pxr.scenarioprovider` 驱动，它加载场景时会导出 mesh。
 * 两者是否连得上，只能看日志。
 *
 * ## 输出什么
 *
 * 1. **锚点汇总**：数量、总顶点/三角形数、包围盒范围 —— 判断"有没有数据、有多大"
 * 2. **每个锚点的语义**：`SEMANTIC: [WALL, FLOOR]`
 * 3. **前若干条明细**：verts / indices / boundingBoxSize / transform —— 判断坐标系是否合理
 *
 * 只读不改状态；`start()` 之后轮询（环境按需加载场景，立刻取必然是 0）。
 */
suspend fun probeMeshAnchors() {
    try {
        MeshTrackingManager.start()

        var anchors: List<MeshAnchor> = emptyList()
        var waitedMs = 0L
        while (waitedMs < MESH_PROBE_TIMEOUT_MS) {
            delay(MESH_PROBE_INTERVAL_MS)
            waitedMs += MESH_PROBE_INTERVAL_MS
            anchors = MeshTrackingManager.loadAllAnchors().toList()
            if (anchors.isNotEmpty()) break
        }

        val totalVertices = anchors.sumOf { it.vertices?.size ?: 0 }
        val totalIndices = anchors.sumOf { it.indices?.size ?: 0 }
        val totalTriangles = totalIndices / 3

        Log.i(
            TAG_MESH_PROBE,
            "MESH-PROBE: state=${MeshTrackingManager.state} waited=${waitedMs}ms " +
                "anchors=${anchors.size} vertices=$totalVertices triangles=$totalTriangles",
        )

        anchors.take(MESH_PROBE_DETAIL_LIMIT).forEachIndexed { index, anchor ->
            val vertices = anchor.vertices
            val indices = anchor.indices
            val semantics = anchor.semantics
            val transform = anchor.transform
            Log.i(
                TAG_MESH_PROBE,
                "MESH-PROBE[$index] uuid=${anchor.anchorUUID} verts=${vertices?.size ?: -1} " +
                    "indices=${indices?.size ?: -1} bbox=${anchor.boundingBoxSize} " +
                    // 语义是按顶点给的（320 个顶点可能是 320 个 CABINET），去重后再打，否则一行几千字
                    "semantics=${semantics?.distinct()} pos=${transform?.position}",
            )
        }
        if (anchors.size > MESH_PROBE_DETAIL_LIMIT) {
            Log.i(TAG_MESH_PROBE, "MESH-PROBE: (${anchors.size - MESH_PROBE_DETAIL_LIMIT} more omitted)")
        }

        // 语义直方图：决定"能不能靠语义把墙从家具里挑出来"。
        // 每个锚点取出现次数最多的标签作为它的主导语义。
        val histogram =
            anchors
                .map { anchor -> dominantSemantic(anchor.semantics) }
                .groupingBy { it }
                .eachCount()
                .entries
                .sortedByDescending { it.value }
                .joinToString(separator = " ") { "${it.key}=${it.value}" }
        Log.i(TAG_MESH_PROBE, "MESH-PROBE: dominant semantics -> $histogram")
    } catch (t: Throwable) {
        Log.w(TAG_MESH_PROBE, "MESH-PROBE: FAILED -> ${t.javaClass.name}: ${t.message}", t)
    }
}

/** 一个锚点的主导语义：出现次数最多的标签。语义为空时返回 `NONE`。 */
private fun dominantSemantic(semantics: List<com.pico.spatial.sense.base.SemanticLabelType>?): String =
    semantics?.groupingBy { it.name }?.eachCount()?.maxByOrNull { it.value }?.key ?: "NONE"

/** 轮询间隔：与平面探针保持一致，都是 1 s。 */private const val MESH_PROBE_INTERVAL_MS = 1000L

/** 总超时：覆盖环境系统冷启动 + 生成 69 个 mesh 的时间。 */
private const val MESH_PROBE_TIMEOUT_MS = 15_000L

/** 明细只打前这么多条，避免几十个锚点把 logcat 刷满。 */
private const val MESH_PROBE_DETAIL_LIMIT = 8

private const val TAG_MESH_PROBE = "SpaceTraveler"

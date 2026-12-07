package com.spacetraveler.room.adapter

import android.util.Log
import com.pico.spatial.sense.mesh.MeshAnchor
import com.pico.spatial.sense.mesh.MeshTrackingManager
import com.spacetraveler.room.occlusion.SupportSlab

/**
 * 从空间网格锚点里提取**可承载面**（家具顶面）的俯视盒，供摆位使用。
 *
 * ## 为什么不用 `RoomScan.horizontalSurfaces`
 *
 * 那张表只有 `FLOOR` / `CEILING` 两种 kind（见 `HorizontalKind`），床面、桌面不在里面。
 * 而"仪表台看起来放在床上"要的正是**床面**高度，只能从家具锚点的世界包围盒顶面取。
 *
 * ## 语义白名单
 *
 * 只收"上面能放东西"的类别。床 / 桌 / 柜 / 沙发是承载面；绿植、窗帘、灯具、挂画
 * 顶面又高又小，收进来会把仪表台顶到半空（见过一次就明白为什么要白名单）。
 *
 * ## 精度边界
 *
 * 顶面取的是**轴对齐包围盒的最高点**，倾斜的床靠背会让整个盒顶抬高。所以调用方
 * 还有一条"顶面必须比眼睛低 0.55 m"的闸（`CockpitSupportSurface`）；
 * 真机上如果发现仪表台被顶得太高，先看这里的盒子是不是被靠背抬起来的。
 */
object RoomSupportSlabs {

    /** 可以"托住"物体的语义：家具类。与遮挡体的白名单不同（那边还收 UNKNOWN）。 */
    private val SUPPORT_SEMANTICS: Set<String> =
        setOf("BED", "TABLE", "DESK", "CABINET", "SHELF", "SOFA", "COUCH", "COUNTER", "SEAT")

    /** 日志标签：与项目其它模块同一串。 */
    private const val TAG = "SpaceTraveler"

    /**
     * 读当前房间的全部承载面（**必须异步**：`loadAllAnchors` 是挂起函数）。
     *
     * 失败一律降级成空表：没有承载面时摆位退回扫描地板，不影响装配。
     */
    suspend fun load(): List<SupportSlab> =
        runCatching { slabsOf(MeshTrackingManager.loadAllAnchors().toList()) }
            .onFailure { Log.w(TAG, "ROOM-SUPPORT: 读网格锚点失败 -> ${it.javaClass.simpleName}: ${it.message}") }
            .getOrDefault(emptyList())
            .also { slabs ->
                Log.i(
                    TAG,
                    "ROOM-SUPPORT: 承载面=${slabs.size} " +
                        slabs.joinToString(separator = "; ") { slab ->
                            "${slab.label ?: "?"}@y=%.2f [%.2f,%.2f]x[%.2f,%.2f]".format(
                                slab.topYM,
                                slab.minXM,
                                slab.maxXM,
                                slab.minZM,
                                slab.maxZM,
                            )
                        },
                )
            }

    /**
     * 锚点 → 承载面（纯计算，不碰 SDK 的异步接口）。
     *
     * 盒子的算法与 `RoomMeshOccluder` 的读数一致：顶点是锚点局部坐标，
     * 先按四元数转到世界系再平移；**不采信** `boundingBoxSize`（"以原点为角还是为中心"
     * 文档没写死，本机实测两种读法差一整个盒宽）。
     *
     * @param anchors 网格锚点
     * @return 承载面表（语义不合格 / 退化盒子被跳过）
     */
    fun slabsOf(anchors: List<MeshAnchor>): List<SupportSlab> = anchors.mapNotNull { anchor ->
        val semantic = anchor.dominantSemanticName().uppercase()
        if (semantic !in SUPPORT_SEMANTICS) return@mapNotNull null
        val transform = anchor.transform ?: return@mapNotNull null
        val position = transform.position ?: return@mapNotNull null
        val quaternion = transform.quaternion
        val vertices = anchor.vertices
        if (vertices.isEmpty()) return@mapNotNull null
        var minX = Float.MAX_VALUE
        var minZ = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxZ = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (vertex in vertices) {
            val world = quaternion?.rotateVector(vertex) ?: vertex
            val x = world.x + position.x
            val y = world.y + position.y
            val z = world.z + position.z
            if (x < minX) minX = x
            if (x > maxX) maxX = x
            if (z < minZ) minZ = z
            if (z > maxZ) maxZ = z
            if (y > maxY) maxY = y
        }
        val width = maxX - minX
        val depth = maxZ - minZ
        // 退化盒子（一条边不足 4 cm）不承载任何东西
        if (width < 0.04f || depth < 0.04f) return@mapNotNull null
        SupportSlab(
            minXM = minX,
            maxXM = maxX,
            minZM = minZ,
            maxZM = maxZ,
            topYM = maxY,
            label = semantic,
        )
    }

    /** 锚点的**主导语义名**（按顶点出现次数最多）。与 `RoomMeshOccluder` 同一口径。 */
    private fun MeshAnchor.dominantSemanticName(): String {
        val labels = semantics
        if (labels.isNullOrEmpty()) return "NONE"
        return labels.groupingBy { it.name }.eachCount().maxByOrNull { it.value }?.key ?: "NONE"
    }
}

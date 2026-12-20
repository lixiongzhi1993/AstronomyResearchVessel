package com.spacetraveler.room.adapter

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

    /** Compute bounds after scaling and rotating every vertex into the committed room frame. */
    internal fun slabsOf(anchors: List<RoomMesh>): List<SupportSlab> = anchors.mapNotNull { anchor ->
        val semantic = anchor.dominantSemantic().uppercase()
        if (semantic !in SUPPORT_SEMANTICS) return@mapNotNull null
        var minX = Float.MAX_VALUE
        var minZ = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxZ = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (vertex in anchor.vertices) {
            val (x, y, z) = anchor.point(vertex)
            if (x < minX) minX = x
            if (x > maxX) maxX = x
            if (z < minZ) minZ = z
            if (z > maxZ) maxZ = z
            if (y > maxY) maxY = y
        }
        val width = maxX - minX
        val depth = maxZ - minZ
        if (width < .04f || depth < .04f) return@mapNotNull null
        SupportSlab(minXM = minX, maxXM = maxX, minZM = minZ, maxZM = maxZ, topYM = maxY, label = semantic)
    }
}

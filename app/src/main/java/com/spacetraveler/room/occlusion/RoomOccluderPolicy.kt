package com.spacetraveler.room.occlusion

/**
 * **哪些空间网格锚点该当"深度遮挡体"**（纯函数，可在 JVM 上钉死）。
 *
 * ## 为什么默认剔掉承重面
 *
 * 深度遮挡体的做法是把房间网格用"只写深度、不写颜色"的材质重画一遍（见
 * `RoomMeshOccluder`）。它对**共面的虚拟物体**是危险的：舷窗窗面本来就贴在墙上，
 * 墙面写进深度之后窗面与墙是同一个深度，会出现斑块状闪烁（深度比较是 `LEQUAL`，
 * 同深度后画者胜，见 KB `06-api-surface.md` §4.0.6）。
 *
 * 墙面 / 天花板已经被 CPU 的件级判定覆盖（[RoomOcclusion]），而**家具**没有 ——
 * 那正是用户 2026-12-03 报的缺口（床挡住仪表台，现在整块画在床上面）。所以默认只收家具：
 *
 * - 位置在床 / 桌子 / 柜子后面的虚拟物体，逐像素被挡住；
 * - 舷窗与墙的共面问题不引入。
 *
 * `includeStructural = true` 时把承重面也收进来（调试 A/B 用，测"墙面也要逐像素"）。
 */
object RoomOccluderPolicy {

    /** 承重面语义：默认不参与深度遮挡（见类注释）。 */
    private val STRUCTURAL: Set<String> = setOf("WALL", "CEILING", "WINDOW", "DOOR", "OPENING")

    /**
     * 这个锚点要不要当遮挡体。
     *
     * @param dominantSemantic 锚点的**主导语义**（按顶点出现次数最多，见 `MeshRoomScan`）；
     *   `UNKNOWN` / `NONE` 一律当"非承重"，因为模拟器的网格把整套房的结构面大多放在无标签锚点里
     *   （实测 69 个锚点只有 1 个标 `WALL`，36 个 `UNKNOWN`）
     * @param includeStructural `true` = 连墙面 / 天花板也当遮挡体
     */
    fun shouldOcclude(dominantSemantic: String, includeStructural: Boolean): Boolean {
        val label = dominantSemantic.uppercase()
        if (label.isEmpty()) return true
        return includeStructural || label !in STRUCTURAL
    }
}

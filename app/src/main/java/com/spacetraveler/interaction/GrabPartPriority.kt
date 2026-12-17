package com.spacetraveler.interaction

/**
 * 同一帧里手球同时够到多个抓握部位时的**选择顺序**（纯函数，JVM 可测）。
 *
 * 重叠先按物体排。同一物体的杆身、玻璃等即时部位仍先于底座、外框。
 * 未指定的部件沿用所在模块原有顺序。这里只决定起抓，已经持有的目标不重选。
 */
object GrabPartPriority {
    const val RECORD = "musicbox.record"
    const val CHART_PAN = "chart.pan"

    private val owners = listOf(
        "tablet", "console", "throttle", "joystick", "nectar", "perch", "musicbox", RECORD, "porthole", "starmap", CHART_PAN,
    ).withIndex().associate { (index, owner) -> owner to index }

    /** 部位 id → 登记序（[GrabCatalog.all] 里没登记的排在最后）。 */
    private val catalogIndex: Map<String, Int> =
        GrabCatalog.all.withIndex().associate { (index, part) -> part.id to index }

    /**
     * 把候选部位按"该选谁"排序。
     *
     * @param candidates 本帧够得到（手球与壳相交）的部位；顺序不敏感
     * @return 新列表：第一项就是应该选中的部位；`candidates` 为空时返回空表
     */
    fun order(candidates: List<GrabPart>): List<GrabPart> =
        candidates.sortedWith(
            compareBy<GrabPart>(
                { owners[it.ownerId] ?: Int.MAX_VALUE },
                { if (it.mode == GrabMode.INSTANT) 0 else 1 },
                // 同语义内按登记序：同一件物体的"杆"排在"底座"之前
                { catalogIndex[it.id] ?: Int.MAX_VALUE },
            ),
        )

    /**
     * 本帧应该选中的部位。
     *
     * @param candidates 本帧够得到的部位
     * @return 优先级最高的部位；一个都没有时 `null`（调用方按"没贴到"处理）
     */
    fun pick(candidates: List<GrabPart>): GrabPart? = order(candidates).firstOrNull()
}

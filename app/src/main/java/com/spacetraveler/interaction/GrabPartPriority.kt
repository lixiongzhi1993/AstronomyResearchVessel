package com.spacetraveler.interaction

/**
 * 同一帧里手球同时够到多个抓握部位时的**选择顺序**（纯函数，JVM 可测）。
 *
 * ## 口径来源（`design/grab-interaction.md` §4.3，用户 2026-12-08 原话）
 *
 * > 「玩家的手如果刚好卡在两个判定区域中间抓握，横跨了两个判定区域时，
 * >   即时抓握生效，自锁定抓握失效」
 *
 * 典型：推杆的**杆**（即时）与**底座**（自锁定）物理相邻，手贴在杆身下半段时两者都在
 * 6.5 cm 判据里。旧实现按"离手最近"取，底座盒体永远更近 ⇒ 抓到的总是底座，
 * 玩家以为在推杆、握了 3 s 结果把整件推杆搬走（2026-12-09 真机实测：
 * `手贴到 throttle（底座）` 187 条 vs `手贴到 throttle.lever` 49 条）。
 *
 * ## 规则（顺序固定）
 *
 * 1. **即时部位全部排在自锁定部位之前**；
 * 2. 同语义内保持 [GrabCatalog.all] 的登记序（同一件物体的杆在底座之前，就是这个顺序）。
 *
 * 不要把这条规则写进各个 rig：每接一件新物体都会重新讨论一次。选部位只有一处
 * （`CockpitFixtureGrab.hitFixture` 等模块自己的命中函数），它们都调用这里。
 */
object GrabPartPriority {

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
                // 即时（0）优先于自锁定（1）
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

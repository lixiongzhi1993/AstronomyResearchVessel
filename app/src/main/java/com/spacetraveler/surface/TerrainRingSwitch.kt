package com.spacetraveler.surface

/**
 * 瓦片地形的**逐环换级**（ring switch）：粗块不许在细块上屏之前退场。
 *
 * ## 它解决的现象（BUG-0350 的"换级挖洞"形态）
 *
 * 降低高度时种子级别（`TiledTerrainPlanner.baseLevelFor`）会变细一级，于是整份计划的
 * 3×3 根块**换地址**：上一帧在画的 64 块下一帧全部"不在计划里"。
 * `TerrainStreamer` 的淘汰段按"不在计划里就归还"执行，结果是一帧拆掉一批、新块又要
 * 1–3 s 才能上屏 —— 屏幕上出现"球冠外围一圈空白"，越靠近越空，直到接管门等不到覆盖。
 *
 * ## 判据
 *
 * 一块**不在本帧计划里**的粗块，只要满足"它覆盖的区域里有更细的块被计划要"
 * 且"那些细块还没**全部**在画"，就必须留着 —— 它此时是那片地面的**兜底画面**
 * （粗一级，但已经画出来了，位置也对）。
 * 反之：
 *
 * | 条件 | 处置 | 理由 |
 * | --- | --- | --- |
 * | 覆盖区域里没有更细的块被要 | 可以按 LRU 归还 | 那片地要么在视界外，要么本来就不需要细看 |
 * | 有更细的块被要，但没全部在画 | **留着** | 兜底：细块还在生成，现在删了就露洞 |
 * | 有更细的块被要，且全部在画 | 可以按 LRU 归还 | 细块已经接住画面，粗块是重复绘制 |
 *
 * 这条判据只决定"能不能淘汰"，不决定"必须淘汰"：真的淘汰仍由调用方按 LRU 顺序、
 * 逐帧预算与槽位压力执行（见 `TerrainStreamer` 的淘汰段与兜底回收）。
 *
 * ## 为什么不看级别差
 *
 * 换级可能是 +1 也可能是 +3（传送 / 跃迁）。判据用的是**footprint 包含关系**而不是
 * 级别差，所以一次跨 5 级也一样成立：粗块覆盖着的地方有细块要，就留到细块到位。
 */
object TerrainRingSwitch {

    /**
     * [ancestor] 的覆盖范围内是否**严格更细**地包含 [key]。
     *
     * 判据：同天体种子、同立方球面、[key] 更深，且 [key] 上溯到 [ancestor] 的级别后地址相同。
     * 不同种子（换天体）或不同面一律不算包含 —— 那种情况下两者的画面根本不在同一片地。
     *
     * @param ancestor 粗块地址
     * @param key 待判定的块地址
     * @return `true` = [key] 落在 [ancestor] 的 footprint 内且更细
     */
    fun contains(ancestor: TerrainChunkKey, key: TerrainChunkKey): Boolean {
        if (ancestor.bodySeed != key.bodySeed) return false
        if (ancestor.face != key.face) return false
        val levelsDown = key.level - ancestor.level
        if (levelsDown <= 0) return false
        return key.x shr levelsDown == ancestor.x && key.y shr levelsDown == ancestor.y
    }

    /**
     * 这块粗块能不能按 LRU 淘汰。
     *
     * @param key 待淘汰的**在画**块（调用方已确认它不在本帧计划里）
     * @param wantedKeys 本帧计划要显示的块地址
     * @param residentKeys 当前已经在画的块地址（含 [key] 自己）
     * @return `true` = 可以淘汰；`false` = 必须留着当兜底画面
     */
    fun mayRetire(
        key: TerrainChunkKey,
        wantedKeys: Set<TerrainChunkKey>,
        residentKeys: Set<TerrainChunkKey>,
    ): Boolean {
        var finerWanted = 0
        var finerResident = 0
        for (wanted in wantedKeys) {
            if (!contains(key, wanted)) continue
            finerWanted++
            if (residentKeys.contains(wanted)) finerResident++
        }
        // 没有更细的块要这片地：可以走（视界外 / 不需要细看）。
        if (finerWanted == 0) return true
        // 有更细的块要，且已经全部在画：粗块成了重复绘制，可以走。
        return finerResident >= finerWanted
    }
}

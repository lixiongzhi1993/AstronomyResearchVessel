package com.spacetraveler.surface

/**
 * T3（地形带）**接管门控**：判定"地形块是不是已经真的上屏了"。
 *
 * ## 为什么要有这条门（2026-11-18 缺陷）
 *
 * 接管 T3 的动作不是"开始画地形"，而是**同时**做三件不可逆的事
 * （见 `PortholeEditorHost.advanceTerrainBand`）：
 *
 * 1. `setTerrainOwnedBody(label)` —— 让 T1 球面代理**停止绘制**；
 * 2. `hideSurfaceView()` —— 收起 T2 曲壳窗面；
 * 3. 打开地形块的可见性。
 *
 * 旧实现只要 `advanceTerrainBand` 判定"该进 T3"就立刻做这三件事，但那一刻
 * `TerrainSurfaceRig` 往往还在 `preparing`：36 个槽位要逐块
 * `createWithMeshModel`（实测约 0.5 s/槽，见 KB §7.4），`residentChunkCount == 0`。
 * 于是三条路径同时不可用，窗外只剩背景星点 —— 玩家读成"穿模进了黑色深空"
 * （用户 `v2-landing.mp4` 0:39 之后的现象）。
 *
 * ## 为什么门槛是"内环一圈"而不是 1 块
 *
 * 地形块按"注视方向（脚下）优先"上传，所以先到的是脚下那一块。只上屏 1 块时，
 * 窗外除脚下之外的**所有方向**仍然是空的。取 `3 × 3` 的内环（9 块）才能保证
 * 窗面扫过的范围里没有"世界尽头"。这是观感取舍：9 块在模拟器上约 4.5 s，
 * 比"黑屏一下"便宜，也比"只糊一块"合理。
 *
 * 槽位不足 9 的场景（小天体 / 环数更少的计划）按实际计划数放宽：
 * 计划多少就等多少，不要因为门槛高而永远接管不了。
 */
object TerrainTakeoverGate {

    /**
     * 接管要求的最小已上屏块数（内环 `3 × 3`）。
     *
     * 9 = 中心 1 + 相邻 8。改它必须同时改
     * `docs/bugs/BUG-0129-t3-takeover-black-window.md` 的「不变式」。
     */
    const val MIN_RESIDENT_CHUNKS = 9

    /**
     * 本次接管实际要求的已上屏块数。
     *
     * @param wantedChunkCount 地形计划要画的块数（`TerrainTick.wantedChunkCount`）
     * @return `min(计划数, 9)`；计划数 ≤ 0 时返回 0（调用方必须当成"不能接管"）
     */
    fun requiredResidentChunks(wantedChunkCount: Int): Int =
        wantedChunkCount.coerceAtLeast(0).coerceAtMost(MIN_RESIDENT_CHUNKS)

    /**
     * 地形是否已经足以接管 T3。
     *
     * @param residentChunkCount 已上屏（槽位里真的有网格）的块数
     * @param wantedChunkCount 计划要画的块数
     * @return true 表示可以收起 T1/T2 并让 T3 独占窗面
     */
    fun canTakeOver(residentChunkCount: Int, wantedChunkCount: Int): Boolean {
        val required = requiredResidentChunks(wantedChunkCount)
        return required > 0 && residentChunkCount >= required
    }
}

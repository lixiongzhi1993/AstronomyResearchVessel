package com.spacetraveler.surface

import kotlin.math.ceil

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
 * ## 为什么门槛是「整份计划基本就绪」而不是「内环一圈 9 块」（BUG-0359）
 *
 * 9 块只保证**脚下**那一片有几何。可接管前窗外由球面代理画的是**整个球冠**：
 * 2026-12-11 真机复现 —— 代理在 27.7° 保真上限处按斜坡淡出（0.45 s），
 * 而那时只有 9/36 块上屏，球冠其余 3/4 方向没有任何几何 ⇒ 玩家看到
 * "**天体先整颗消失，地形随后才一块块冒出来**"。
 *
 * 判据因此改成：**计划要画的块数几乎全部上屏**。
 * 计划集合本身"覆盖整个可见球冠"（[com.spacetraveler.surface.tiled.TiledTerrainPlan]
 * 的不变式），所以"块数就绪比例"就是"球冠覆盖率"的一个可数代理。
 *
 * 取 [REQUIRED_RESIDENT_RATIO] = 0.9：留 10% 的余量给"最外圈一两块正在换 LOD"，
 * 那几块在雾的饱和距离上（100 km 渲染距），缺一块看不出缝；而 63%/9 块就接管
 * 缺的是整片方向，遮不住。
 *
 * 停滞兜底不在这里做（本对象是纯函数，没有时钟）：`advanceTerrainBand` 等太久会
 * 用 `allowIncomplete` 放行并**打日志**，见 [TerrainTakeoverLatch.update]。
 */
object TerrainTakeoverGate {

    /**
     * 首次接管要求的上屏块数占计划块数的比例。
     *
     * 0.9 的代价是"接管最多晚几秒"（36 块 × 1 块/帧 ≈ 1.2 s + 生成），
     * 收益是"代理淡出时露出的地形**已经是完整的球冠**"。
     */
    const val REQUIRED_RESIDENT_RATIO: Double = 0.9

    /**
     * 首次接管要求的最小上屏块数（内环 `3 × 3`）。
     *
     * 9 = 中心 1 + 相邻 8。比例算出来的门槛**不低于**它（小计划时按计划数放宽），
     * 因为内环是"窗外不许露世界尽头"的最低内容质量线
     * （见 `docs/bugs/BUG-0129-t3-takeover-black-window.md` 的不变式）。
     */
    const val MIN_RESIDENT_CHUNKS = 9

    /**
     * 本次接管实际要求的已上屏块数。
     *
     * @param wantedChunkCount 地形计划要画的块数（`TerrainTick.wantedChunkCount`）
     * @return `max(min(计划数, 9), ceil(0.9 × 计划数))`；
     *   计划数 ≤ 0 时返回 0（调用方必须当成"不能接管"）
     */
    fun requiredResidentChunks(wantedChunkCount: Int): Int {
        if (wantedChunkCount <= 0) return 0
        val innerRing = minOf(wantedChunkCount, MIN_RESIDENT_CHUNKS)
        val ratioTarget =
            ceil(wantedChunkCount * REQUIRED_RESIDENT_RATIO).toInt().coerceAtMost(wantedChunkCount)
        return maxOf(innerRing, ratioTarget)
    }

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

package com.spacetraveler.surface

/**
 * T3（地形带）**所有权锁存**：一次接管成功之后，不再因为"这一帧块数短暂不够"退回 T2。
 *
 * ## 为什么需要它（BUG-0160 根因 D）
 *
 * 2026-11-21 模拟器实测，一次 150 m → 5 m 的自动停靠里日志出现 **6 次**所有权切换：
 *
 * ```
 * 10:52:21.416 T3 地形接管          （块数刚够 9）
 * 10:52:21.819 T3-GATE 退 已上屏=8/9（一块正在换 LOD ⇒ 立刻退回 T2）
 * 10:52:24.263 T3 地形接管          （块数又够 9）
 * 10:52:26.065 T3-GATE 退 已上屏=8/9
 * …（同样的来回又跑了两次）
 * ```
 *
 * 每次切换都是整层替换：T2 窗面收起 / 显示、36 块地形显隐、地面天空穹顶与太阳盘
 * 一起进出。玩家看到的是"画面连跳两次"（用户 2026-11-21 原话），实际跳了五次。
 *
 * ## 判据为什么分"进"和"守"两档
 *
 * - **进**（[TerrainTakeoverGate.canTakeOver]）：必须让**整份计划**基本就绪
 *   （≥ 90%，且不少于内环 9 块）。这是"窗外不许露世界尽头"的内容质量门，只在
 *   **第一次**接管时用。2026-12-11 由"内环 9 块"抬高：9/36 就接管会让代理淡出后
 *   露出大半天空（BUG-0359）。
 * - **守**：只要还有块在画（[KEEP_MIN_RESIDENT_CHUNKS]）就继续归 T3。下降时 LOD 会
 *   换档，槽位被逐块 replace，`residentChunkCount` 在 8↔9 之间抖 —— 那不是"地形没了"，
 *   是"有一块正在生成"，退回 T2 反而把整层换成另一种画法。
 *
 * 真正的"地形不可用"（视距不够 / 高度场为空 / 天体不是固体 / 离开 T3 带）由调用方
 * 直接 [reset] 或提前 return，不走这里 —— 那些场合确实该退回 T2。
 *
 * ## 它治不了什么（BUG-0160 根因 E，未修）
 *
 * `TerrainLodPolicy.finestLevel` 随眼高连续变化，眼高每跨过一档（地球 87→5 m 的下降里
 * 有 50.9 / 25.4 / 12.7 m 三处），整份 36 块的地址全变 ⇒ 旧块逐帧归还、新块逐帧生成，
 * `在画` 会**从 8 一路掉到 0**（实测 12 m 处 8→0，约 8 帧）。这时本类按
 * [KEEP_MIN_RESIDENT_CHUNKS] 也会放手，于是还剩**一次** T3→T2→T3 的整层切换。
 * 要消掉它得让换级"先备好内环再原子换"（双缓冲）或"降落全程冻结级别"，见缺陷记录 §9。
 *
 * ## 线程与所有权
 *
 * 只由组合根（渲染主线程）每帧调用；不持有 SDK 对象，可在 JVM 单测里逐帧喂读数。
 */
class TerrainTakeoverLatch {

    /** 当前是否**归 T3**（上屏的是真几何地形，而不是 T2 窗面）。外部只读。 */
    var ownsTerrain: Boolean = false
        private set

    /**
     * 推进一帧并返回本帧是否归 T3。
     *
     * @param residentChunkCount 已上屏（槽位里真的有网格）的块数
     * @param wantedChunkCount 本帧地形计划要画的块数（`0` = 地形没在跑，必须退回 T2）
     * @param allowIncomplete 停滞兜底：等"整份计划就绪"等太久时允许提前接管。
     *
     *   只有**至少一块**真的在画时才允许（否则退回 2026-11-18 的黑窗）。
     *   调用方负责计时并在放行时打日志 —— 本方法是纯逻辑，没有时钟。
     *   这条兜底是 BUG-0350（换级把计划打散、`在画` 长期回不到门槛）的逃生口：
     *   不设它，换级抖动时球面代理会一直挡在窗外，角径被壳深钳在 27.7° 不再增长。
     * @return `true` = 本帧用 T3；`false` = 调用方继续画 T2 / 球面代理
     */
    fun update(
        residentChunkCount: Int,
        wantedChunkCount: Int,
        allowIncomplete: Boolean = false,
    ): Boolean {
        if (wantedChunkCount <= 0) {
            ownsTerrain = false
            return false
        }
        // 已归 T3：只要还有块在画就守住。下限取 1 而不是 9 —— 抓的是"换 LOD 的瞬间"，
        // 那块缺口由雾与相邻块盖住，而整层换画法是肉眼可见的跳变。
        ownsTerrain =
            if (ownsTerrain) {
                residentChunkCount >= keepResidentChunks(wantedChunkCount)
            } else if (allowIncomplete) {
                residentChunkCount >= 1
            } else {
                TerrainTakeoverGate.canTakeOver(residentChunkCount, wantedChunkCount)
            }
        return ownsTerrain
    }

    /** 忘掉所有权（离开 T3 带 / 换天体 / 视距不够 / 跃迁档）。下一次接管仍需凑够内环。 */
    fun reset() {
        ownsTerrain = false
    }

    companion object {
        /**
         * 守住所有权要求的最小在画块数。
         *
         * 取 1：换一块 LOD 时 `在画` 只掉 1 块（36 个槽里逐块 replace），门槛 1 就能吞掉这类抖动；
         * 而**真的全块归还**时（换级后整份计划作废，见 [TerrainTakeoverLatch] KDoc 的根因 E）
         * 必须退回 T2 —— 留在 T3 只会让窗外只剩天空穹顶，比换一层画法更像"地面没了"。
         */
        const val KEEP_MIN_RESIDENT_CHUNKS: Int = 1

        /**
         * 本次 `wantedChunkCount` 下的守门块数。
         *
         * 计划数比 1 还少时（小天体 / 只计划 1 块）按计划数算，不要因为门槛高而永远守不住。
         *
         * @param wantedChunkCount 本帧计划块数（≤ 0 由调用方先挡掉）
         */
        fun keepResidentChunks(wantedChunkCount: Int): Int =
            minOf(KEEP_MIN_RESIDENT_CHUNKS, wantedChunkCount.coerceAtLeast(0))
    }
}

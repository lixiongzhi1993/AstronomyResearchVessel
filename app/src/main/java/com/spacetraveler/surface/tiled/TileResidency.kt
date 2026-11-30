package com.spacetraveler.surface.tiled

import com.spacetraveler.surface.TerrainChunkKey

/**
 * 一块瓦片的驻留阶段（`design/tiled-terrain-path.md` §6.2）。
 *
 * 与槽位账本一一对应：每个阶段占用且只占用一个槽位（`TileResidency` 的不变式）。
 * 阶段只能沿 `REQUESTED → BUILDING → UPLOADING → RESIDENT → EVICTING → (消失)` 前进，
 * 不允许倒退或跳级 —— 跳级会让"上传完成"回调落到一个已经被复用的槽位上，
 * 表现为"块的位置有槽、内容还是上一块的地形"。
 */
enum class TileLifecycle {
    /** 已排进计划、还没提交后台生成。 */
    REQUESTED,

    /** 后台正在算顶点。 */
    BUILDING,

    /** 顶点算好了，等着 `replaceWithMeshModel`。 */
    UPLOADING,

    /** 已在画面上。 */
    RESIDENT,

    /** 已决定归还，等着适配层把实体藏起来。 */
    EVICTING,
}

/**
 * 一帧的驻留决策（纯数据，供调度器执行）。
 *
 * @param keep 本帧必须保留的块：计划内叶子 + 父级兜底（不变式 I2）
 * @param evict 本帧可以归还的块（已超出 [maxEvictions]、或不在计划内）
 * @param admit 本帧可以开建的块（按计划顺序）
 * @param fallbackCount 其中因为"子块还没就绪"而被保留的祖先块数（日志判据）
 */
data class TileResidencyDecision(
    val keep: Set<TerrainChunkKey>,
    val evict: List<TerrainChunkKey>,
    val admit: List<TerrainChunkKey>,
    val fallbackCount: Int,
)

/**
 * 瓦片流的**驻留状态机**（纯逻辑，`design/tiled-terrain-path.md` §6.1 / §6.2）。
 *
 * ## 它守住的三条不变式
 *
 * | 编号 | 内容 | 违反后的画面 |
 * | --- | --- | --- |
 * | I1 | 任一可见方向的射线都必须命中一块叶子（**零空洞**） | 天空从地面裂缝里透出来 |
 * | I2 | 子块未全部 `RESIDENT` 之前，父块不许 `EVICTING` | 细化时地面闪一帧空白 |
 * | I3 | 每帧建 / 传 / 还都不超过 [TileBudget] 的额度 | 卡顿、ANR |
 *
 * ## 与 [com.spacetraveler.surface.TerrainStreamer] 的分工
 *
 * 产品运行时，槽位账本仍然由 `TerrainStreamer` 持有（它已经被 40+ 个单测锁住）。
 * 本类提供两样东西给它用：
 *
 * 1. [protectedAncestors]：**运行时唯一入口** —— 调度器每帧调一次，拿到"不许淘汰"的祖先集合；
 * 2. 本类的实例：给探针与单测逐帧驱动，作为 I1/I2/I3 的**参考实现**。
 *
 * 两份实现共享同一个判据函数（[protectedAncestors]），所以不会出现"参考实现守住了、
 * 产品路径没守住"的漂移。**不要**在调度器里另写一份父级兜底判据。
 */
class TileResidency(private val budget: TileBudget = TileBudget()) {

    /** 块 → 阶段。只记录**占着槽位**的块（`EVICTING` 仍占槽，直到适配层回报）。 */
    private val phaseOfChunk = LinkedHashMap<TerrainChunkKey, TileLifecycle>()

    /** 本帧的计划（叶子），按优先级。 */
    private var planLeaves: List<TerrainChunkKey> = emptyList()

    /** 当前处于各阶段的块数（日志与不变式断言用）。 */
    fun countOf(phase: TileLifecycle): Int = phaseOfChunk.count { it.value == phase }

    /** 某个块当前阶段；不在记账里为 `null`。 */
    fun phaseOf(key: TerrainChunkKey): TileLifecycle? = phaseOfChunk[key]

    /** 占着槽位的块数（任何阶段）。 */
    val occupiedCount: Int get() = phaseOfChunk.size

    /**
     * 推进一帧的驻留决策。
     *
     * @param leaves 本帧计划叶子（[TiledTerrainPlanner] 的输出，按优先级已排序）
     * @param deltaSeconds 距上一帧的秒数（令牌桶）
     * @param isActive `false` = 画面归属已交还（离开贴地带 / 跃迁）：只归还、不接收新叶子
     */
    fun update(
        leaves: List<TerrainChunkKey>,
        deltaSeconds: Double,
        isActive: Boolean = true,
    ): TileResidencyDecision {
        budget.beginTick(deltaSeconds)
        planLeaves = if (isActive) leaves else emptyList()
        val leafSet = planLeaves.toHashSet()

        // ---- 1. 父级兜底：祖先块在"子树叶子全部就绪"之前不许走（I2）----
        val fallback =
            protectedAncestors(
                leaves = planLeaves,
                occupiedKeys = phaseOfChunk.keys,
                isResident = { phaseOfChunk[it] == TileLifecycle.RESIDENT },
            )
        val fallbackSet = fallback.toHashSet()

        // ---- 2. 该走的：不在叶子集、也不是兜底祖先 ----
        val evictCandidates =
            phaseOfChunk.keys
                .filter { !leafSet.contains(it) && !fallbackSet.contains(it) }
                // 先走"最不重要的"：级别低（面积大）的祖先排在后面，先走叶子以外的中间态
                .sortedWith(compareBy({ it.level }, { it.face }, { it.x }, { it.y }))
        val evictions = ArrayList<TerrainChunkKey>()
        for (key in evictCandidates) {
            if (!budget.requestEviction()) break
            evictions += key
            phaseOfChunk.remove(key)
        }

        // ---- 3. 该建的：计划内、还没占槽的新叶子（按优先级、受令牌与槽位约束）----
        val admits = ArrayList<TerrainChunkKey>()
        for (key in planLeaves) {
            if (phaseOfChunk.containsKey(key)) continue
            // 注意：`occupiedCount` 就是 `phaseOfChunk.size`，会随本循环的插入一起涨。
            // 写成 `occupiedCount + admits.size` 会把刚收下的块数两遍，容量只剩一半。
            if (phaseOfChunk.size >= budget.slotCapacity) break
            if (!budget.canAdmitNewTile()) break
            if (!budget.admitNewTile()) break
            phaseOfChunk[key] = TileLifecycle.REQUESTED
            admits += key
        }

        val keep = HashSet<TerrainChunkKey>(leafSet.size + fallbackSet.size)
        keep += leafSet
        keep += fallbackSet.filter { phaseOfChunk.containsKey(it) }
        return TileResidencyDecision(
            keep = keep,
            evict = evictions,
            admit = admits,
            fallbackCount = fallbackSet.count { phaseOfChunk.containsKey(it) },
        )
    }

    /** 调度器把一块交给后台生成。 */
    fun onBuildStarted(key: TerrainChunkKey): Boolean {
        if (phaseOfChunk[key] != TileLifecycle.REQUESTED) return false
        phaseOfChunk[key] = TileLifecycle.BUILDING
        return true
    }

    /** 后台算完：转入待上传。 */
    fun onBuildFinished(key: TerrainChunkKey): Boolean {
        if (phaseOfChunk[key] != TileLifecycle.BUILDING) return false
        phaseOfChunk[key] = TileLifecycle.UPLOADING
        return true
    }

    /** 后台失败：直接出局（冷却由调度器负责，本类不记时间）。 */
    fun onBuildFailed(key: TerrainChunkKey): Boolean {
        if (phaseOfChunk[key] != TileLifecycle.BUILDING) return false
        phaseOfChunk.remove(key)
        budget.refundNewTile()
        return true
    }

    /** 上传成功：转入在画。 */
    fun onUploadFinished(key: TerrainChunkKey): Boolean {
        if (phaseOfChunk[key] != TileLifecycle.UPLOADING) return false
        phaseOfChunk[key] = TileLifecycle.RESIDENT
        return true
    }

    /** 上传失败：出局并退令牌（坏块不该永久吃掉预算）。 */
    fun onUploadFailed(key: TerrainChunkKey): Boolean {
        if (phaseOfChunk[key] != TileLifecycle.UPLOADING) return false
        phaseOfChunk.remove(key)
        budget.refundNewTile()
        return true
    }

    /** 复位（换天体 / 拆场景）。 */
    fun reset() {
        phaseOfChunk.clear()
        planLeaves = emptyList()
        budget.reset()
    }

    /** 一行读数（`T3-TILED` 日志用）。 */
    fun describe(): String =
        "驻留 在画=${countOf(TileLifecycle.RESIDENT)} 建=${countOf(TileLifecycle.BUILDING)} " +
            "传=${countOf(TileLifecycle.UPLOADING)} 待=${countOf(TileLifecycle.REQUESTED)} " +
            "槽=${occupiedCount}/${budget.slotCapacity} 叶=${planLeaves.size}"

    companion object {

        /**
         * 父级兜底集合：**子树里还有叶子没上屏**的祖先块。
         *
         * ## 判据（为什么不是"所有祖先都保留"）
         *
         * 一个祖先块只有在它覆盖的区域**还有叶子没上屏**时才需要留着挡洞。
         * 若它下面所有叶子都已 `RESIDENT`，父块继续留着就是白画一层（z-fighting + 多一份几何）。
         * 所以判据是"子树里存在**非** RESIDENT 的叶子"，不是"它是不是祖先"。
         * 写成"保护所有祖先"会让父块永远留着 —— 96 槽被祖先吃掉一半，是最常见的一种死法。
         *
         * ## 复杂度
         *
         * `叶子数 × 级别数` 次整数比较（96 × 23 ≈ 2.2k），每帧一次。**不做 BFS**：
         * 叶子集本身就是划分，逐叶子上溯是唯一不会漏的做法（父块可能同时是多个叶子的祖先）。
         *
         * @param leaves 本帧叶子（计划）
         * @param occupiedKeys 当前占着槽位的块（只有它们才可能"被保留"）
         * @param isResident 某块是否已经在画面上（`RESIDENT`）
         * @return 需要保留的祖先块（不含叶子自身）
         */
        fun protectedAncestors(
            leaves: List<TerrainChunkKey>,
            occupiedKeys: Collection<TerrainChunkKey>,
            isResident: (TerrainChunkKey) -> Boolean,
        ): Set<TerrainChunkKey> {
            if (leaves.isEmpty() || occupiedKeys.isEmpty()) return emptySet()
            val occupied = occupiedKeys.toHashSet()
            val leafSet = leaves.toHashSet()
            val protected = LinkedHashSet<TerrainChunkKey>()
            for (leaf in leaves) {
                // 已上屏的叶子不需要兜底：它的父亲可以走
                if (isResident(leaf)) continue
                var ancestor = leaf.parent()
                while (ancestor != null) {
                    if (!leafSet.contains(ancestor) && occupied.contains(ancestor)) {
                        // **只保护最近的一个**：一块在画的祖先就足以挡住这片区域的天空。
                        // 继续往上把每一层祖先都塞进保护集，会让一整列粗块长期占着槽位
                        // （64 槽里 8 块被祖先吃掉 = 覆盖半径直接掉一档），而画面没有任何区别。
                        protected += ancestor
                        break
                    }
                    ancestor = ancestor.parent()
                }
            }
            return protected
        }
    }
}

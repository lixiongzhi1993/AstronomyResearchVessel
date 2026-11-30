package com.spacetraveler.surface.tiled

import kotlin.math.min

/**
 * 瓦片流的**预算闸门**：每帧能新建 / 上传 / 归还几块、每秒能进入几块新瓦片。
 *
 * ## 为什么单独成类而不是散在调度器里
 *
 * 三个数字（建、传、还）与一个令牌桶决定了"瓦片流的观感"：
 * 建快了会把主线程淹掉（`replaceWithMeshModel` 实测 9.29 ms / 625 顶点），
 * 建慢了地面就"一块一块长出来"。它们必须**可独立标定、可被单测推到极限**，
 * 所以做成一个不含状态的调度器、也不 import 平台 SDK 的纯对象（`modular-decoupling.mdc` §4）。
 *
 * ## 与 `SURF-2`（环带）的关系
 *
 * 环带用的是 [com.spacetraveler.surface.TerrainStreamer] 内部同名的四组常量。瓦片流不复用它们：
 * 环带的块数上限是 36（4 环 × 9），瓦片流是 96；把两套预算揉进一个类会让
 * "调一个上限顺手改了另一条路径"（`design/tiled-terrain-path.md` §9 禁止项）。
 *
 * ## 线程
 *
 * 非线程安全，只在组合根的一个线程上调用（与 `TerrainStreamer` 同一条约定）。
 *
 * @param slotCapacity 槽位总数（同屏叶子上限）。默认 [SLOT_CAPACITY_TARGET]
 * @param maxBuildsPerTick 每帧最多提交几块去后台生成
 * @param maxUploadsPerTick 每帧最多上传几块（`replaceWithMeshModel` 是主线程成本）
 * @param maxEvictionsPerTick 每帧最多归还几块
 * @param newTilesPerSecond 每秒允许**新进入**的块数（令牌桶稳态值）
 * @param burstSeconds 令牌桶容量 = 每秒上限 × 本值（秒）
 */
class TileBudget(
    val slotCapacity: Int = SLOT_CAPACITY_TARGET,
    val maxBuildsPerTick: Int = DEFAULT_MAX_BUILDS_PER_TICK,
    val maxUploadsPerTick: Int = DEFAULT_MAX_UPLOADS_PER_TICK,
    val maxEvictionsPerTick: Int = DEFAULT_MAX_EVICTIONS_PER_TICK,
    val newTilesPerSecond: Double = DEFAULT_NEW_TILES_PER_SECOND,
    val burstSeconds: Double = DEFAULT_BURST_SECONDS,
) {
    init {
        require(slotCapacity > 0) { "槽位总数必须 > 0，收到 $slotCapacity" }
        require(maxBuildsPerTick > 0) { "每帧生成上限必须 > 0，收到 $maxBuildsPerTick" }
        require(maxUploadsPerTick > 0) { "每帧上传上限必须 > 0，收到 $maxUploadsPerTick" }
        require(maxEvictionsPerTick > 0) { "每帧归还上限必须 > 0，收到 $maxEvictionsPerTick" }
        require(newTilesPerSecond > 0.0) { "每秒新块上限必须 > 0，收到 $newTilesPerSecond" }
        require(burstSeconds > 0.0) { "burst 秒数必须 > 0，收到 $burstSeconds" }
    }

    /** 令牌桶当前余量（块）。初值给满 burst：预热窗口要能一次排满近带。 */
    var newTileTokens: Double = burstCapacity
        private set

    /** 本帧已排的生成数。 */
    var buildsThisTick: Int = 0
        private set

    /** 本帧已排的上传数。 */
    var uploadsThisTick: Int = 0
        private set

    /** 本帧已排的归还数。 */
    var evictionsThisTick: Int = 0
        private set

    /** 令牌桶容量（块）= 每秒上限 × [burstSeconds]。 */
    val burstCapacity: Double get() = newTilesPerSecond * burstSeconds

    /**
     * 开始新的一帧：清零三个计数，并按 [deltaSeconds] 累积令牌。
     *
     * `deltaSeconds` 非有限或为负时按 0 处理（一帧坏数不该把预算灌满）；
     * 累积后夹到 [burstCapacity]（卡顿 2 s 之后不该一口气排 16 块，那会让卡顿雪上加霜）。
     *
     * @param deltaSeconds 距上一帧的秒数
     */
    fun beginTick(deltaSeconds: Double) {
        buildsThisTick = 0
        uploadsThisTick = 0
        evictionsThisTick = 0
        val sanitized = if (deltaSeconds.isFinite()) deltaSeconds.coerceAtLeast(0.0) else 0.0
        newTileTokens = min(burstCapacity, newTileTokens + sanitized * newTilesPerSecond)
    }

    /** 现在能不能再进一块**新**瓦片（不看槽位，只看令牌）。 */
    fun canAdmitNewTile(): Boolean = newTileTokens >= 1.0

    /**
     * 占一个令牌（进入一块新瓦片）。
     *
     * @return `true` = 已占；`false` = 令牌不足（调用方应把这块留到下一帧）
     */
    fun admitNewTile(): Boolean {
        if (!canAdmitNewTile()) return false
        newTileTokens -= 1.0
        return true
    }

    /** 退还一个令牌（这块其实不需要了 / 建件失败且不该计入稳态）。 */
    fun refundNewTile() {
        newTileTokens = min(burstCapacity, newTileTokens + 1.0)
    }

    /** 申请一次生成名额；返回 `false` 表示本帧额度已满。 */
    fun requestBuild(): Boolean {
        if (buildsThisTick >= maxBuildsPerTick) return false
        buildsThisTick++
        return true
    }

    /** 申请一次上传名额；返回 `false` 表示本帧额度已满。 */
    fun requestUpload(): Boolean {
        if (uploadsThisTick >= maxUploadsPerTick) return false
        uploadsThisTick++
        return true
    }

    /** 申请一次归还名额；返回 `false` 表示本帧额度已满。 */
    fun requestEviction(): Boolean {
        if (evictionsThisTick >= maxEvictionsPerTick) return false
        evictionsThisTick++
        return true
    }

    /** 一行读数（`T3-TILED` 日志用）。 */
    fun describe(): String =
        "预算 槽=$slotCapacity 建=${buildsThisTick}/${maxBuildsPerTick} " +
            "传=${uploadsThisTick}/${maxUploadsPerTick} 还=${evictionsThisTick}/${maxEvictionsPerTick} " +
            "令牌=${"%.1f".format(newTileTokens)}/${"%.1f".format(burstCapacity)}"

    /** 复位（换天体 / 拆场景）：令牌回满、计数清零。 */
    fun reset() {
        newTileTokens = burstCapacity
        buildsThisTick = 0
        uploadsThisTick = 0
        evictionsThisTick = 0
    }

    companion object {
        /**
         * 槽位目标数：**64**（`design/tiled-terrain-path.md` §7.5.4）。
         *
         * 决策 ④ 写的是"64 → 目标 96（P3 门控）"：64 是先验值，96 要等 P3 在模拟器上
         * 标定过帧时再放开。取 64 而不是 96 的理由是装配成本线性：
         * 实测 24 槽 `合计=2167.6ms`、均 90 ms/槽 ⇒ 64 槽 ≈ 5.8 s（落在落地过渡里），
         * 96 槽 ≈ 8.6 s（贴地首帧可能越过 5 s 输入超时窗口，BUG-0049 第 19 次的形态）。
         *
         * ## P3 已标定（2026-11-28，模拟器，`T3-FRAME` 读数）
         *
         * 同机位（`land 5 2 23 10` + 出舱 + `sun phase 45`，眼高 1.6 m）两次构建，
         * 只改这一个常量：
         *
         * | 槽位 | 叶 | ε 近 | ε 远 | 失衡 | 地形 tick p50 / p95 | 帧间隔 p50 / p95 |
         * | --- | --- | --- | --- | --- | --- | --- |
         * | 64 | 63 | 24.4 px | 220.9 px | 46 | 2.0 / 10.6 ms | 33.3 / 50.0 ms |
         * | 96 | 96 | 19.1 px | 220.9 px | 45 | 4.8 / 16.3 ms | 33.3 / 50.0 ms |
         *
         * 判定：**96 不收**。代价是地形 tick p50 ×2.4、p95 越过 16 ms（整帧 33 ms 的一半），
         * 换来的只有最近一块 ε 24.4 → 19.1 px（−21%），**最粗块与失衡对数一点没变**
         * —— 说明瓶颈不是槽位数，而是 2:1 平衡在预算耗尽前解不完（失衡 45–46 对，
         * 靠裙边遮缝）。所以 64 是当前机位下的最优点，96 留给"平衡算法不再吃预算"之后。
         */
        const val SLOT_CAPACITY_TARGET: Int = 64

        /** P3 标定通过后才允许放开的槽位上界（96）：见 [SLOT_CAPACITY_TARGET]。 */
        const val SLOT_CAPACITY_P3_TARGET: Int = 96

        /** 每帧生成上限：2（与环带同值；生成在后台，瓶颈是高度场采样）。 */
        const val DEFAULT_MAX_BUILDS_PER_TICK: Int = 2

        /**
         * 每帧上传上限：1。
         *
         * 不是保守，是实测：625 顶点 `replaceWithMeshModel` 9.29 ms（S0）。一帧 33 ms 时
         * 两块就 18.6 ms，会直接掉帧。瓦片流的叶块比环带多，但**同一帧内**仍只传一块。
         */
        const val DEFAULT_MAX_UPLOADS_PER_TICK: Int = 1

        /** 每帧归还上限：1（归还也要碰 ECS）。 */
        const val DEFAULT_MAX_EVICTIONS_PER_TICK: Int = 1

        /**
         * 每秒新进入块数：**24**。
         *
         * 这个数不是手感值，是"上传预算能排掉多少"：每帧 1 块 × 30 fps = 30 块/秒，
         * 取 80% 留余量。旧值 12 在移动时会把准入卡在消耗速度之下 ——
         * 50 m/s 的计划每秒要换 24 块（`TiledStreamSimulationTest` 实测 0.8 块/帧），
         * 准入 12 ⇒ 在画数从 63 掉到 5、绝大多数帧都有洞（2026-11-29 仿真读数）。
         * 真机不过门时先降这个数，不要先降叶数（叶数直接决定覆盖率）。
         */
        const val DEFAULT_NEW_TILES_PER_SECOND: Double = 24.0

        /** 令牌桶容量 = 2 s 的量：够预热时排满近带，又不会在卡顿后一口气排一屏。 */
        const val DEFAULT_BURST_SECONDS: Double = 2.0
    }
}

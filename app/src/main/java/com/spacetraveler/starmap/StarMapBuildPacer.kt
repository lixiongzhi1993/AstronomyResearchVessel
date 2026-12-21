package com.spacetraveler.starmap

/**
 * 沙盘构件（网格）创建的**时间闸门**：两次创建之间必须隔开足够长的时间。
 *
 * ## 为什么需要它（BUG-0049 第 17 次复现的根因）
 *
 * `MeshResource.createWithMeshModel` / `createSphere` 实测 **0.5–2.2 s / 次**，只能主线程。
 * "一帧建一个"只保证**同一帧**不叠加，但模拟器上帧间隔本来就只有 12–20 fps，
 * 于是 5 个构件会在连续 5 帧里连建 —— 主线程被连续占住 5 s 以上，
 * WindowManager 的输入分发超时就必然触发（`Input dispatching timed out`）。
 *
 * 现场证据（2026-11-13 07:30:20–23 冷启动）：
 *
 * ```
 * 07:30:20.420 Entity set name: StarMapTable      ← 建桌
 * 07:30:20.793 Entity set name: StarMapRing       ← +373 ms 建圈
 * 07:30:22.253 Entity set name: StarMapDots       ← +1460 ms 建点云
 * 07:30:23.336 FRAME: 帧体=2505 ms 明细：2272ms@ST/starMap
 * ```
 *
 * 所以闸门是**时间**，不是帧数：两次创建的开始时刻至少隔 [CREATE_INTERVAL_NANOS]。
 * 中间那些帧是空的，输入事件有机会被派发 —— 单次最长等待从"整串 5 s"降到"一次创建"。
 *
 * ## 为什么是 2.5 s
 *
 * 单次创建最坏 2.2 s（实测）。间隔 2.5 s ⇒ 任一 5 s 窗口内最多 2 次创建（≈4.4 s 最坏），
 * 且两次之间必然留出可派发输入的帧。这条是**预算**，不是观感值：
 * 调小它等于把 ANR 重新请回来。
 */
object StarMapBuildPacer {

    /** 两次网格创建的最小间隔（纳秒）。2.5 s = 单次最坏 2.2 s + 一帧可派发输入的余量。 */
    const val CREATE_INTERVAL_NANOS: Long = 2_500_000_000L

    /**
     * 现在能不能开始建下一个构件。
     *
     * @param lastStartNanos 上一次创建的开始时刻（`System.nanoTime()`）；0 = 还没建过
     * @param nowNanos 现在的时刻（`System.nanoTime()`）
     * @param intervalNanos 最小间隔（纳秒），默认 [CREATE_INTERVAL_NANOS]
     * @return true = 可以开始
     */
    fun canStart(
        lastStartNanos: Long,
        nowNanos: Long,
        intervalNanos: Long = CREATE_INTERVAL_NANOS,
    ): Boolean {
        if (lastStartNanos <= 0L) return true
        val elapsed = nowNanos - lastStartNanos
        // 负值 = 时钟回拨 / 传参写反：当作"还没到期"，宁可晚一点建，也不要连建两次
        if (elapsed < 0L) return false
        return elapsed >= intervalNanos
    }
}

/**
 * 这一帧允许上传哪一张星图网格。
 *
 * 光点和体积雾都是 `replaceWithMeshModel`，和建件一样只能在主线程做，
 * 一次往往要几百毫秒。同一帧传两张，或隔几十毫秒再传，会把 5 秒的输入窗口吃掉
 * （BUG-0049 第 18 次：头一动就重传光点，缩放时雾又紧跟着传）。
 */
enum class StarMapMeshUpload {
    /** 队列里还有构件，或距离上次上传不到间隔。 */
    NONE,

    /** 先传光点。 */
    DOTS,

    /** 光点已经传完，这一档传体积雾。 */
    FOG,
}

/**
 * 决定这一帧上传光点、体积雾，还是什么都不传。
 *
 * 构件队列忙时让路。闸门没到时让路。两张都要传时先光点、下一档再雾，
 * 不会在同一次调用里返回两张。
 *
 * @param pieceQueueBusy 初始构件队列是否还有件没建
 * @param dotsPending 光点网格是否还没按当前取景传上去
 * @param fogPending 体积雾是否还没按当前取景传上去
 * @param lastStartNanos 上一次创建或上传的开始时刻；0 = 还没有
 * @param nowNanos 现在
 */
fun nextStarMapMeshUpload(
    pieceQueueBusy: Boolean,
    dotsPending: Boolean,
    fogPending: Boolean,
    lastStartNanos: Long,
    nowNanos: Long,
): StarMapMeshUpload {
    if (pieceQueueBusy) return StarMapMeshUpload.NONE
    if (!StarMapBuildPacer.canStart(lastStartNanos, nowNanos)) return StarMapMeshUpload.NONE
    if (dotsPending) return StarMapMeshUpload.DOTS
    if (fogPending) return StarMapMeshUpload.FOG
    return StarMapMeshUpload.NONE
}

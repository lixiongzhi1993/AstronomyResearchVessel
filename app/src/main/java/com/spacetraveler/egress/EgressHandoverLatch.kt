package com.spacetraveler.egress

/**
 * 舱内 → 地表 Stage 的**交接槽**（进程内、单写者、一拍有效）。
 *
 * ## 为什么需要一个进程级槽而不是 Compose 状态
 *
 * 出舱要 `closeStage()` 再 `openStage()`（ADR-0004 C2）。两个 Stage 是**两棵不同的组合树**：
 * 舱内的 `PortholeEditorHost` 在 `closeStage()` 时 `dispose()`，它持有的任何 `remember` 状态
 * 都随组合一起销毁（review S4）。所以唯一能跨过这次重建的东西是**进程内存**。
 *
 * ## 名字为什么带 `Egress`
 *
 * `com.spacetraveler.surface` 里已经有一个 `SurfaceHandoverLatch`，它是**T1 球面代理 →
 * T2 窗面贴图**的接管判定状态机（进带锁阈值），与这里毫无关系。两者同名会让
 * import 冲突、也会让读日志的人分不清是哪一条链路，所以本类带上"出舱"这个前缀。
 *
 * ## 为什么不是全局可变单例
 *
 * `modular-decoupling.mdc` §三禁止"谁都改的全局状态"。这里把可变面收缩到最小：
 * - **写**：只有舱内出舱受理（`publish`，每次出舱一次）；
 * - **读**：只有地表 Stage 首帧的 `consume`（读一次就清空）；
 * - [generation] 单调递增：二次消费拿到的 `null` 与"从没写过"可区分，日志据此判断是漏写还是重复读。
 *
 * 线程约束：`publish` / `consume` 都在主线程（Stage 生命周期回调），`@Volatile` 只是防
 * 平台在别的线程回调 Stage 创建；不追求多写者并发语义。
 */
object EgressHandoverLatch {

    /** 最近一次发布、尚未被消费的交接单；`null` = 空槽。 */
    @Volatile
    private var pending: SurfaceHandover? = null

    /**
     * 最近一次**被消费**的交接单（[consumeOrLast] 用）。
     *
     * 为什么留着：地表 Stage 的组合树如果在同一进程里被平台重建（窗口/尺寸变化等），
     * `remember` 会重跑，此时槽已空。没有这份留存，画面会从"真实地表"掉回三块探针几何，
     * 现象就是"出舱后地形突然变了"。留存只在**回舱时**清（[clearLastConsumed]）。
     */
    @Volatile
    private var lastConsumed: SurfaceHandover? = null

    /** 发布计数（单调递增）。只用于日志：区分"没写过"与"已经被读过一次"。 */
    @Volatile
    var generation: Long = 0L
        private set

    /**
     * 发布一份交接单（出舱受理后调一次）。
     *
     * 覆盖旧值：上一次没被消费的交接单已经过期（玩家又点了别的降落点 / 改了天体），
     * 留着只会让地表 Stage 用错参数，所以覆盖而不是拒绝。
     *
     * @return 新的 [generation]
     */
    fun publish(handover: SurfaceHandover): Long {
        pending = handover
        generation += 1
        return generation
    }

    /** 看一眼（不清空）。用于日志与"地表 Stage 是否该走真路径"的判断。 */
    fun peek(): SurfaceHandover? = pending

    /**
     * 取走并清空（地表 Stage 首帧调一次）。
     *
     * 清空是**必须**的：否则回舱后再进地表（换了一颗天体）会拿到上一次的旧交接单。
     */
    fun consume(): SurfaceHandover? {
        val value = pending
        pending = null
        if (value != null) lastConsumed = value
        return value
    }

    /**
     * 地表 Stage 入口用的取法：优先取本次发布的那份，槽空时退回上次消费的那份。
     *
     * 用途见 [lastConsumed]：同一进程内地表 Stage 的组合树被重建时，槽已空，
     * 但世界参数必须与上一帧完全一致（否则地形会突变）。
     *
     * @return `null` = 本进程从未交接过（走探针场景）
     */
    fun consumeOrLast(): SurfaceHandover? = consume() ?: lastConsumed

    /** 回舱时清掉留存：下一次出舱必须靠新的 [publish]，不能复用到上一颗天体。 */
    fun clearLastConsumed() {
        lastConsumed = null
    }

    /** 清空（出舱失败 / 测试收尾）。不清 [generation]：它记录"写过几次"，不是"有没有值"。 */
    fun clear() {
        pending = null
    }
}

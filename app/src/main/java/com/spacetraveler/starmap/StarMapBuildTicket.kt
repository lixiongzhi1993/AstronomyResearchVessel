package com.spacetraveler.starmap

/**
 * 一张「后台建网格」票据的簿记：谁在飞、回来的结果还算不算数。
 *
 * ## 为什么需要它
 *
 * 星图的点云 / 体积雾网格是**纯 CPU 生成**（[StarMapPointCloud] 一次要扫 38 053 个星系群），
 * 跨档重建实测占主线程 900 ms 级（BUG-0049 第 20 次）。生成搬进 `Dispatchers.Default` 之后，
 * 主线程只剩上传，于是多出一个新问题：**回来的结果可能对应已经过时的取景**。
 *
 * 这个类只回答三个问题，别的都不做：
 *
 * 1. 现在能不能再发一张？（同时只允许一张在飞 = **单飞**，避免 worker 池被同一条链路占满）
 * 2. 手里这张结果还是当前那张吗？（不是就丢弃，不覆盖新网格）
 * 3. 这张已经换上了吗？（记账用，用来判断"没有白算"）
 *
 * ## 为什么不用「取消上一次」
 *
 * 生成是纯循环，不协作检查取消点。取消只会让 worker 白跑到结束，还多一条控制流。
 * 用票据丢弃结果更简单：**允许算完，不允许写入**。
 *
 * ## 不可变
 *
 * 每次操作返回新实例，写者只有 `StarMapRig`（每帧在渲染线程上推进）。所以这个类
 * 不持锁、不加 `@Volatile`：跨线程传的只有 `runningSerial` 这个**值**（作为参数）。
 *
 * @param issuedSerial 累计发出过多少张票据（只增）
 * @param runningSerial 正在飞的那张；`0` = 当前没有在飞
 * @param lastAppliedSerial 最后一次真正换上网格的那张（只增；`abandon` 不推进它）
 */
data class StarMapBuildTicket(
    val issuedSerial: Long = 0L,
    val runningSerial: Long = 0L,
    val lastAppliedSerial: Long = 0L,
) {

    /** 是否有一张正在后台生成。主线程据此决定"这一帧不重复请求"。 */
    val isRunning: Boolean get() = runningSerial != 0L

    /**
     * 申请一张新票据。
     *
     * 已经有在飞的就原样返回（**单飞**）：重复申请会让同一档取景算两遍，
     * 白占一个 worker 核，而结果只能留下一张。
     *
     * @return 已发出 / 原样返回的票据状态
     */
    fun issue(): StarMapBuildTicket =
        if (isRunning) {
            this
        } else {
            val next = issuedSerial + 1
            copy(issuedSerial = next, runningSerial = next)
        }

    /**
     * 后台结果回来了，这张还算不算数。
     *
     * @param completedSerial 完成的那张票据号（发起时拿到的 [runningSerial]）
     * @return true = 仍然是当前在飞的那张，可以写入网格
     */
    fun isCurrent(completedSerial: Long): Boolean =
        isRunning && completedSerial == runningSerial && completedSerial > lastAppliedSerial

    /**
     * 结果已经换上网格（或确认无需上传）后结账。
     *
     * 过期票据（`completedSerial != runningSerial`）原样返回：**不能**用它清掉
     * 另一张正在飞的票据，否则那张的结果会被误判为过期而丢弃。
     *
     * @param completedSerial 完成的那张票据号
     * @return 结账后的状态（在飞置空、lastApplied 推进）
     */
    fun complete(completedSerial: Long): StarMapBuildTicket =
        if (completedSerial != runningSerial) {
            this
        } else {
            copy(runningSerial = 0L, lastAppliedSerial = maxOf(lastAppliedSerial, completedSerial))
        }

    /**
     * 放弃在飞的那张（例如 `dispose()`）。
     *
     * 只放行下一张，**不推进** [lastAppliedSerial]：没有任何网格被换上过，
     * 记账里不能出现"已应用"。
     *
     * @return 结账后的状态
     */
    fun abandon(): StarMapBuildTicket =
        if (isRunning) copy(runningSerial = 0L) else this
}

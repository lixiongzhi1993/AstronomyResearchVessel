package com.spacetraveler.tablet

import java.util.Locale

/**
 * 帧循环里的「这次装不上，等一会儿再试」闸门（BUG-0312）。
 *
 * ## 为什么必须有它
 *
 * `advance*` 系列（三件套 / 望远镜 / 门框 …）**每帧**都会被调用。失败分支如果只写
 * "下一帧重试"，同一份房间数据就会被重解 60–90 次/秒：
 * 2026-12-08 真机实测，望远镜装不上时 4 分钟刷出 22 795 行日志（≈90 行/秒；
 * 同一次会话 12 分钟累计 58 416 行，占整份日志的 91.5%），
 * logcat 与磁盘被自己吃掉，真正的日志被埋掉。
 *
 * 同一份输入（房间数据、眼高、资产是否就绪）下重解一次的**答案必然相同**，
 * 所以节流不是"少试几次"，而是"别做无用的重复工作"。
 *
 * ## 口径
 *
 * - [canRetry] 只读：现在是否允许再试一次；
 * - [postFailure] 在**失败那条路径**上调用：从这一刻起，[intervalNanos] 内 [canRetry] 都返回 false，
 *   并记下给玩家看的原因（[lastFailureReason]）；
 * - [reset] 在**成功**或**输入变了**（换了房间数据 / 拆场景重建）时调用：立刻允许再试，并清掉旧原因。
 *
 * 三个动作都只在**同一线程**（本项目的帧循环都在主线程）用，所以没有加锁。
 *
 * @param intervalNanos 失败后的冷却时长（纳秒）。取 3 s：一次 GLB 加载失败 / 一次墙面重解
 *   都在毫秒级，3 s 足够资源就绪，又不会让玩家觉得"它卡住了"。
 * @param clockNanos 时钟源，默认 [System.nanoTime]。测试注入固定值，帧循环不要替换。
 */
class InstallRetryGate(
    private val intervalNanos: Long,
    private val clockNanos: () -> Long = { System.nanoTime() },
) {
    /** 下一次允许再试的时刻（纳秒）；0 = 立即可试。 */
    private var nextAttemptNanos: Long = 0L

    /**
     * 上一次失败的原因文案（给玩家看的短句，例如"墙 2.06 m 已被舷窗占满"）。
     *
     * 放在闸门里而不是宿主字段里：组合根的可变字段数被 `HostBudgetRules` 棘轮锁死，
     * 而"为什么没装上"与"什么时候能再试"本来就是同一个状态的一份描述。
     * [reset] 会清掉它 —— 输入变了以后旧原因不再成立。
     */
    private var lastReason: String? = null

    /**
     * 现在是否允许再试一次。
     *
     * @return true = 可以试；false = 还在冷却期内（调用方应当直接 return，**不要**打日志）
     */
    fun canRetry(): Boolean = clockNanos() >= nextAttemptNanos

    /**
     * 记一次失败：接下来 [intervalNanos] 内 [canRetry] 返回 false。
     *
     * 必须**只在失败路径**上调用。成功路径调用它会把下一次正常重试也堵掉。
     *
     * @param reason 给玩家看的失败原因（短句）；空串表示"不打算解释"
     */
    fun postFailure(reason: String = "") {
        nextAttemptNanos = clockNanos() + intervalNanos
        lastReason = reason.takeIf { it.isNotBlank() }
    }

    /** 解除冷却：成功装上了，或者输入变了（换房间数据 / 重建宿主）。 */
    fun reset() {
        nextAttemptNanos = 0L
        lastReason = null
    }

    /**
     * 上一次失败的原因：`null` = 从没失败过 / 已经装上了。
     *
     * 消费方是 hud-4 的页脚提示：装上以后（`reset`）它自己就消失了，
     * 所以不需要另存一份"提示该不该显示"的状态。
     */
    fun lastFailureReason(): String? = lastReason

    /** 一行诊断读数：`可重试` / `冷却中 还剩 N.Ns`。 */
    fun describe(): String {
        val remainNanos = nextAttemptNanos - clockNanos()
        return if (remainNanos > 0) {
            String.format(Locale.US, "冷却中 还剩 %.1fs", remainNanos / 1e9)
        } else {
            "可重试"
        }
    }
}

package com.spacetraveler.debug.command

import com.spacetraveler.BuildConfig
import android.util.Log

/**
 * 调试指令端口的**单一所有者**（审查 R10，2026-12-05）。
 *
 * ## 原来的缺陷
 *
 * 舱内宿主（`PortholeEditorHost`）与地表 Stage（`SurfaceStage`）**各自** new 一个
 * [DebugCommandServer]，谁先绑上 8766 谁就是“调试通道”。Stage 交接时两个套接字会重叠：
 *
 * - 出舱：地表 Stage 先装配 → 首次绑定报 `EADDRINUSE`（实测 2026-11-24 05:21:48.105），
 *   靠“重试 8 次 × 200 ms”等到舱内那条 05:21:48.476 才关闭；
 * - 回舱：反过来，宿主每帧重试直到绑上（BUG-0187）；
 * - **重叠窗口里发来的指令会落到旧 Stage**：它还在监听、还没被 `release()`，于是
 *   `board` / `land` 打到即将销毁的那一侧，表现是“指令回了 ok 但画面没变”。
 *
 * ## 现在的约定
 *
 * 1. 套接字在**进程内只绑一次**（第一次 [claim] 时），之后不再随 Stage 关闭而释放；
 * 2. “谁消费指令”由 [DebugChannelOwnership] 决定：同一时刻**最多一个**活跃所有者，
 *    后来者排队，前一个 [release] 时自动晋升；
 * 3. 交接的空窗期（旧已 release、新还没 claim）请求回 **503 交接中**，
 *    而不是投给任何一侧 —— 宁可让脚本重试，也不许打到错的 Stage。
 *
 * @see DebugChannelOwnership 纯状态机，JVM 可测
 */
object DebugCommandChannel {

    /** 端口归属状态机；token 用各 Stage 自己的 `DebugCommandInbox` 实例（同一性比较）。 */
    private val ownership = DebugChannelOwnership<DebugCommandInbox>()

    /** 进程内唯一的监听器；`null` = 还没绑上（或本包不可调试，从未尝试）。 */
    private var server: DebugCommandServer? = null

    /**
     * 声明自己成为调试指令的消费者。
     *
     * **幂等且可每帧调用**：已经活跃时直接返回 `true`；Server 还没绑上就在这里绑（只绑一次）。
     *
     * @param inbox 本 Stage 的指令队列；成为活跃所有者后，网络线程投递的指令进这里
     * @param port 监听端口（默认 [DEBUG_COMMAND_PORT]，测试可覆盖）
     * @return `true` = 本 Stage **此刻**是活跃消费者；`false` = 排队中，或端口绑不上（调用方下一帧再试）
     */
    @Synchronized
    fun claim(
        inbox: DebugCommandInbox,
        port: Int = DEBUG_COMMAND_PORT,
    ): Boolean {
        // 即使新场景漏检生命周期或清单，也不能在交付包中登记消费者或打开通道。
        if (!BuildConfig.ENABLE_DIAGNOSTICS) return false
        val outcome = ownership.claim(inbox)
        if (server == null) {
            val created = DebugCommandServer(sink = { ownership.activeOwner() }, port = port)
            if (!created.start()) return false
            server = created
            Log.i(TAG, "DEBUG-CMD: 端口 $port 已由调试通道接管（进程内唯一监听）")
        }
        return outcome != ChannelClaim.QUEUED
    }

    /**
     * 交还消费者身份。**不关套接字** —— 下一个 claim 者直接接手，不会再有 `EADDRINUSE`。
     *
     * @param inbox 必须是当初 [claim] 用的同一个实例
     */
    @Synchronized
    fun release(inbox: DebugCommandInbox) {
        val promoted = ownership.release(inbox)
        if (promoted != null) {
            Log.i(TAG, "DEBUG-CMD: 交接完成，活跃消费者已切到下一个 Stage")
        }
    }

    /** 当前活跃消费者（仅用于日志 / 取证读数）。 */
    @Synchronized
    fun describe(): String = ownership.describe()

    private const val TAG = "SpaceTraveler"
}

/**
 * “同一时刻只有一个活跃所有者，其余排队”的纯状态机。
 *
 * 用**同一性**（`===`）比较所有者，所以 token 用对象实例而不是字符串 —— 两个 Stage 恰好
 * 用同样的名字也不会被误认成同一个。
 *
 * 不变式（由 `DebugChannelOwnershipTest` 锁定）：
 * - [activeOwner] 最多一个；
 * - [waitingOwners] 不含当前活跃者，也不含重复项；
 * - [release] 非活跃者只是退出排队，不影响活跃者。
 */
class DebugChannelOwnership<T : Any> {

    /** 当前活跃所有者；`null` = 空窗期。 */
    private var active: T? = null

    /** 排队等待的所有者（先来先得）。 */
    private val waiting = ArrayList<T>(2)

    /**
     * 请求成为活跃所有者。
     *
     * @return [ChannelClaim.ACTIVE] 本次抢到 / [ChannelClaim.ALREADY_ACTIVE] 本来就是它 /
     *   [ChannelClaim.QUEUED] 已排队（前一个释放时自动晋升）
     */
    @Synchronized
    fun claim(owner: T): ChannelClaim {
        val current = active
        if (current === owner) return ChannelClaim.ALREADY_ACTIVE
        if (current == null) {
            active = owner
            return ChannelClaim.ACTIVE
        }
        if (waiting.none { it === owner }) waiting.add(owner)
        return ChannelClaim.QUEUED
    }

    /**
     * 交还身份。
     *
     * @return 被晋升为活跃者的所有者；没有排队者时返回 `null`（进入空窗期）
     */
    @Synchronized
    fun release(owner: T): T? {
        if (active === owner) {
            active = waiting.removeFirstOrNull()
            return active
        }
        waiting.removeAll { it === owner }
        return null
    }

    /** 当前活跃所有者；空窗期为 `null`。 */
    @Synchronized
    fun activeOwner(): T? = active

    /** 排队中的所有者（按先来后到）。 */
    @Synchronized
    fun waitingOwners(): List<T> = waiting.toList()

    /** 一行可读状态，供日志与取证使用。 */
    @Synchronized
    fun describe(): String {
        val activeText = if (active == null) "空窗期" else "活跃"
        return "端口归属=$activeText 排队=${waiting.size}"
    }
}

/** [DebugChannelOwnership.claim] 的三种结果。 */
enum class ChannelClaim {
    /** 本次成为活跃所有者。 */
    ACTIVE,

    /** 本来就是活跃所有者（重复 claim）。 */
    ALREADY_ACTIVE,

    /** 已有别的活跃所有者，本次进入排队。 */
    QUEUED,
}

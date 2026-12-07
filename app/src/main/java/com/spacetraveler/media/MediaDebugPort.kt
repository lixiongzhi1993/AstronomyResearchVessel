package com.spacetraveler.media

/**
 * 多媒体播放控制的**调试端口**：把"调试指令"转成播放动作，投给正在跑的播放页。
 *
 * ## 为什么需要一条队列，而不是直接调方法
 *
 * 播放页是**另一个容器**（系统显示屏窗口）里的组合树，舱内宿主拿不到它的实例；
 * 而调试指令在宿主/地表 Stage 的帧循环里执行。两边不该互相持有引用
 * （见 `modular-decoupling` 的"单一所有者"与"跨模块默认消息"两条）。
 *
 * 于是：命令方 [post]，播放页每帧 [drain] 一次并执行。消息是**类型化的一对词**，
 * 不是 `Any` 事件总线。
 *
 * ## 唯一所有者
 *
 * 播放状态仍然只由 `MediaPlayerRig` 写；这里只是**投递口**，不持有播放器。
 *
 * ## 只在可调试包用
 *
 * 指令本身只有调试通道能发（`DebugCommandServer` 在非可调试包里不启动），
 * 产品路径不经过这里。`lastReadout` 只是给 `media status` 回一行字。
 */
object MediaDebugPort {

    /** 一条待执行的动作：动作词 + 参数（无参数为 `null`）。 */
    data class Action(val verb: String, val argument: String?)

    /** 待执行队列；网络/宿主线程写、播放页主线程读，所以用同步块保护。 */
    private val pending = ArrayDeque<Action>(4)

    /** 最近一次播放页写回的读数（`media status` 直接回它，不必等下一帧）。 */
    @Volatile
    private var lastReadout: String = "显示屏未打开"

    /**
     * 投递一条动作。
     *
     * @param verb 动作词，见 `DebugCommand.MediaControl`
     * @param argument 参数（`seek` 比例 / `volume` 百分比 / `projection` 形态）
     */
    @Synchronized
    fun post(verb: String, argument: String?) {
        if (pending.size >= MAX_PENDING) pending.removeFirst()
        pending.addLast(Action(verb, argument))
    }

    /** 播放页每帧调用：取走全部待执行动作（顺序保持）。 */
    @Synchronized
    fun drain(): List<Action> {
        if (pending.isEmpty()) return emptyList()
        val copy = pending.toList()
        pending.clear()
        return copy
    }

    /** 播放页每帧写回一行读数（给 `media status` 用）。 */
    fun publishReadout(text: String) {
        lastReadout = text
    }

    /** `media status` 的回复。 */
    fun describe(): String = lastReadout

    /** 队列上限：调试时手抖连发几十条也不会无限长，只保留最近几条。 */
    private const val MAX_PENDING = 16
}

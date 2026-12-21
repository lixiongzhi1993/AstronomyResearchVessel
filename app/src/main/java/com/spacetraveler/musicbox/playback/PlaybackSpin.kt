package com.spacetraveler.musicbox.playback

import kotlin.math.PI

/**
 * 天体唱片的自转角决策（纯函数）。
 *
 * ## 为什么单独抽出来
 *
 * 「唱片到底转不转」是本模块最容易被误判的一条：它同时取决于播放状态机、铃铛是否在手里、
 * 以及**音频是否真的在响**。写在适配层的一串 `if` 里时，2026-12-11 就出现过
 * "状态机在 PLAYING、而播放器建起来却没出声 ⇒ 位置恒为 0 ⇒ 天体贴死在 0°"的形态，
 * 玩家看到的是「天体唱片无自转」。
 *
 * 抽成纯函数之后，三种速度（设计 §8.5）可以逐行断言，不必上模拟器：
 *
 * | 状态 | 角速度 |
 * | --- | --- |
 * | 正在播放（音频真在响） | `360° / 曲目时长` = 音频进度 × 2π |
 * | 铃铛被拿起 / `ARMED` / `SWITCHING` | 0（停转） |
 * | 其余 | 空闲自转 `idleRadPerSecond` |
 */
object PlaybackSpin {
    fun atProgress(originRad: Float, progress: Float): Float =
        wrap(originRad + PlayheadMath.fillSweepRad(progress))


    /** 一周（弧度）。 */
    private const val TWO_PI: Float = (2.0 * PI).toFloat()

    /**
     * 算这一帧的自转角。
     *
     * @param spinRad 当前自转角（弧度）
     * @param state 播放状态机状态；`null` = 这张唱片没有会话（未被选中过）
     * @param bellGrabbed 铃铛是否被玩家拿在手里（挑带期间必须停转）
     * @param audioPlaying 平台真值：音频是否**真的在响**（`isPlaying()`）
     * @param audioFraction 音频进度 `0..1`；`null` = 读不到
     * @param idleRadPerSecond 空闲自转角速度（弧度/秒）
     * @param deltaSeconds 帧间隔（秒）；`<= 0` 时原样返回
     * @param frozenBySelection 是否因"被选中放大"而冻结自转（2026-12-11 需求：
     *   选中后暂停自转，方便设置音乐）。**调用方**负责把"播放中"排除在外 ——
     *   播放中的自转是音频进度的可视化，不能冻结。
     * @return 新的自转角（弧度，`[0, 2π)`）
     */
    fun nextSpinRad(
        spinRad: Float,
        state: BellState?,
        bellGrabbed: Boolean,
        audioPlaying: Boolean,
        audioFraction: Float?,
        idleRadPerSecond: Float,
        deltaSeconds: Float,
        frozenBySelection: Boolean = false,
        originRad: Float = 0f,
    ): Float {
        // 铃铛在手里 = 玩家正在挑带：自转必须停，否则带会在他手底下转走
        if (bellGrabbed) return wrap(spinRad)
        // 被选中放大 = 玩家正在对着它设置音乐：自转停住，铃铛与曲名带才不会转走
        if (frozenBySelection) return wrap(spinRad)
        when (state) {
            // 放上带后的 2 s 等待、切歌停 2 s：设计要求天体停转
            BellState.ARMED, BellState.SWITCHING -> return wrap(spinRad)
            BellState.PLAYING -> {
                // 只有"真的在响"才用音频坐标；播放器空转时位置恒为 0，
                // 拿它驱动自转会把天体贴死在 0°（2026-12-11「无自转」的真因形态）
                if (audioPlaying && audioFraction != null) {
                    return atProgress(originRad, audioFraction)
                }
            }
            else -> Unit
        }
        if (deltaSeconds <= 0f) return wrap(spinRad)
        return wrap(spinRad + idleRadPerSecond * deltaSeconds)
    }

    /** 把角度归一化到 `[0, 2π)`。 */
    private fun wrap(radians: Float): Float {
        val wrapped = radians % TWO_PI
        return if (wrapped < 0f) wrapped + TWO_PI else wrapped
    }
}

/**
 * 停转判据的**唯一出处**（两块：自转 [isFrozen]、公转 [freezesOrbit]）。
 *
 * ## 为什么单独一个对象
 *
 * 公转推进在适配层（`MusicBoxSystem.advance`），自转决策在 [PlaybackSpin]；
 * 两处各写一份 `if (id == focused && ...)` 必然漂移 ——
 * 一处忘了排除 `PLAYING`，播放中的天体就会停止自转（"唱片不转"的老形态）。
 *
 * ## 2026-12-12 需求 6 改了公转口径
 *
 * | 动作 | 自转 | 公转 |
 * | --- | --- | --- |
 * | 铃铛被拿起 | 停 | **停** |
 * | 自动切歌（`SWITCHING` → 等铃铛挪到新带） | 停 | **继续** |
 * | 选中放大但不在播放 | 停（2026-12-11 需求，保留） | 继续 |
 *
 * 所以公转不能再复用 [isFrozen]（那会把"选中即停公转"带回来），必须单独一条
 * [freezesOrbit]：**只看铃铛是否在手里**。
 */
object SelectionFreeze {

    /**
     * 这张唱片这一帧是否应冻结**自转**（[PlaybackSpin.nextSpinRad] 的 `frozenBySelection`）。
     *
     * @param recordId 这张唱片的 id
     * @param focusedRecordId 当前焦点唱片（被掐捏选中 / 放大）的 id；`null` = 没有焦点
     * @param state 这张唱片的播放状态；`null` = 还没建会话（刚选中那一帧的常态）
     * @return `true` = 冻结
     */
    fun isFrozen(recordId: String, focusedRecordId: String?, state: BellState?): Boolean =
        recordId == focusedRecordId && state != BellState.PLAYING

    /**
     * 这张唱片这一帧是否应冻结**公转**（需求 6：只在铃铛被拿起时）。
     *
     * 自动切歌时公转不停：铃铛要"沿轨道飞过去"才能看到新歌的带，停转反而挡住操作。
     *
     * @param recordId 这张唱片的 id
     * @param focusedRecordId 当前焦点唱片 id
     * @param bellGrabbed 铃铛是否在玩家手里
     * @return `true` = 冻结
     */
    fun freezesOrbit(recordId: String, focusedRecordId: String?, bellGrabbed: Boolean): Boolean =
        recordId == focusedRecordId && bellGrabbed
}

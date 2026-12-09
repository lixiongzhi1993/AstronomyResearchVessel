package com.spacetraveler.musicbox.playback

/**
 * 全局播放仲裁：**同一时间只有一张唱片在发声**（需求第 7、9 条）。
 *
 * ## 需求原文
 *
 * 「当已有唱片在播放时，用户选中新的天体并并且开始播放此唱片上的音乐时，原本在播放的唱片
 * 立刻停止，并且在10秒后自动退回1cm直径缩小模式」
 * ＋2026-12-08 修订：「当有唱片在播放，或已有选中唱片时，再选中新的唱片，
 * 则立即取消旧播放/旧选中，被取消播放/选中的天体立即退回1cm直径缩小尺度」。
 *
 * 修订后的口径是**更严格**的：旧唱片连 10 秒缓冲都不给，直接缩回。所以本类只负责
 * "谁在响、谁被选中"，"缩回"由 [PlaybackSession.cancelImmediately] 负责。
 *
 * ## 为什么仲裁要独立成一个类
 *
 * 焦点在三处会被争用：平板点选、唱片机点选、调试指令。如果每处各自判断
 * `if (playing != this)`，就会出现"两个都在播"的窗口帧。仲裁器只有一个写者
 * （`MusicBoxSystem`），任何新增入口都必须经过它。
 *
 * ## "选中"与"发声"是两件事
 *
 * 选中的唱片可能在 `SELECTED / ARMED` 还没发声。需求要求两者**都**全局唯一，
 * 所以两个字段都由本类持有；[claimFocus] 同时会清掉别的播放者。
 */
class PlaybackArbiter {

    /** 当前被选中 / 放大的唱片（`null` = 没有）。 */
    var focusedRecordId: String? = null
        private set

    /** 当前正在发声的唱片（`null` = 静音）。 */
    var playingRecordId: String? = null
        private set

    /** 当前在平板全息里显示的收藏体（`null` = 没有）。 */
    var hologramBodyFingerprint: String? = null
        private set

    /**
     * 被玩家从全息里**抓走**、已成为世界实体的收藏体（`null` = 没有）。
     *
     * 与 [hologramBodyFingerprint] 互斥：拿走的瞬间全息关掉、这里记上，
     * 于是眼睛图标回到"闭 / 禁用"，玩家把它放回平板后才重新可用（设计 §7.2）。
     */
    var takenBodyFingerprint: String? = null
        private set

    /**
     * 抢占焦点。
     *
     * @return 需要被**立即**取消的旧唱片 id（调用方对它执行 `cancelImmediately()`）；
     *   没有需处理的对象时返回 `null`
     */
    fun claimFocus(recordId: String): String? {
        val previousFocus = focusedRecordId
        val previousPlayingId = playingRecordId
        focusedRecordId = recordId
        // 顶替别人的播放：播放权也一并转移，旧播放者必须立即停
        if (previousPlayingId != null && previousPlayingId != recordId) {
            playingRecordId = null
            return previousPlayingId
        }
        return if (previousFocus != null && previousFocus != recordId) previousFocus else null
    }

    /**
     * 声明开始发声。
     *
     * @return 被顶替的旧播放者（调用方要停止它），没有则 `null`
     */
    fun claimPlayback(recordId: String): String? {
        val previous = playingRecordId
        playingRecordId = recordId
        focusedRecordId = recordId
        return if (previous != null && previous != recordId) previous else null
    }

    /** 唱片停止发声并释放焦点。 */
    fun releasePlayback(recordId: String) {
        if (playingRecordId == recordId) playingRecordId = null
        if (focusedRecordId == recordId) focusedRecordId = null
    }

    /** 只释放焦点（缩回 1 cm），不改变播放状态。 */
    fun releaseFocus(recordId: String) {
        if (focusedRecordId == recordId) focusedRecordId = null
    }

    /**
     * 打开全息（全局唯一）。
     *
     * @return 被关掉的旧全息收藏体（调用方要把它的眼睛图标切成闭眼），没有则 `null`
     */
    fun claimHologram(fingerprint: String): String? {
        val previous = hologramBodyFingerprint
        hologramBodyFingerprint = fingerprint
        return if (previous != null && previous != fingerprint) previous else null
    }

    /** 关闭全息（只关指定的那个，避免误关别人）。 */
    fun releaseHologram(fingerprint: String) {
        if (hologramBodyFingerprint == fingerprint) hologramBodyFingerprint = null
    }

    /**
     * 全息球被拿走：全息关掉，改记"已拾取"。
     *
     * @param fingerprint 被拿走的收藏体
     * @return 原先全息里显示的那一颗（正常情况下就是 [fingerprint]）；没有则 `null`
     */
    fun markTaken(fingerprint: String): String? {
        val previous = hologramBodyFingerprint
        hologramBodyFingerprint = null
        takenBodyFingerprint = fingerprint
        return previous
    }

    /** 放回平板：清掉"已拾取"（全息由调用方重新 claim）。 */
    fun clearTaken(fingerprint: String) {
        if (takenBodyFingerprint == fingerprint) takenBodyFingerprint = null
    }

    /** 清空全部状态（关闭唱片机 / 关掉功能）。 */
    fun clear() {
        focusedRecordId = null
        playingRecordId = null
        hologramBodyFingerprint = null
        takenBodyFingerprint = null
    }

    /** 是否在发声。 */
    fun isPlaying(recordId: String): Boolean = playingRecordId == recordId
}

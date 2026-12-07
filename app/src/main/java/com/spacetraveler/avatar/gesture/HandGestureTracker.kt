package com.spacetraveler.avatar.gesture

import com.spacetraveler.avatar.HandFrame

/**
 * 手势的**时序稳定器**（纯 Kotlin）。
 *
 * ## 为什么需要
 *
 * 26 关节数据有抖动，单帧分类会在"手枪 / 张掌 / 无手势"之间闪。产品动作（抓握、
 * 确认移动）不能被一帧噪声触发，也不能因为一帧丢失就中断。
 *
 * ## 规则
 *
 * - **进入**：新原始手势连续出现 [enterFrames] 帧才成为稳定手势；
 * - **退出**：稳定手势被别的原始手势取代时，同样要连续 [leaveFrames] 帧才换；
 * - 进入 / 退出的阈值分开，是因为"确认必须稳、取消要快"：
 *   手枪确认多抖一帧最多慢 14 ms，而离开落点提示晚一帧会让玩家以为没生效。
 *
 * 本类不读时钟，只数帧：帧率无关的判据放在调用方（需要秒数就用帧数 × dt）。
 *
 * @param enterFrames 进入稳定态需要的连续帧数（默认 3 ≈ 72 Hz 下 42 ms）
 * @param leaveFrames 离开稳定态需要的连续帧数（默认 2 ≈ 28 ms）
 */
class HandGestureTracker(
    private val enterFrames: Int = 3,
    private val leaveFrames: Int = 2,
) {

    /** 当前稳定手势（产品只读这个）。 */
    var gesture: HandGesture = HandGesture.NONE
        private set

    /** 最近一次分类证据（图像 / 日志读数用）。 */
    var evidence: HandGestureEvidence = HandGestureEvidence.NONE
        private set

    /** 原始手势（未去抖）；状态读数用。 */
    var rawGesture: HandGesture = HandGesture.NONE
        private set

    /** 本帧稳定手势是否**刚刚**变成新值（进入边沿用）。 */
    var changed: Boolean = false
        private set

    /** 候选手势与它已连续出现的帧数。 */
    private var candidate: HandGesture = HandGesture.NONE
    private var candidateFrames: Int = 0

    /** 稳定手势连续未被原始手势确认的帧数（退出用）。 */
    private var releaseFramesCount: Int = 0

    /**
     * 吃一帧手部数据。
     *
     * @param frame 当前帧的手；`null` = 这一帧没有手（按 [HandGesture.NONE] 处理）
     * @return 稳定手势（与 [gesture] 相同）
     */
    fun update(frame: HandFrame?): HandGesture {
        val classified = HandGestureClassifier.classify(frame)
        evidence = classified
        rawGesture = classified.gesture
        changed = false

        val raw = classified.gesture
        if (raw == gesture) {
            // 稳定手势被继续确认：清掉候选与退出计数
            candidate = raw
            candidateFrames = 0
            releaseFramesCount = 0
            return gesture
        }

        // 稳定手势暂时没被确认：先累计"离开"帧数，超过阈值才真的退出
        releaseFramesCount++
        if (raw != candidate) {
            candidate = raw
            candidateFrames = 1
        } else {
            candidateFrames++
        }
        val needed = if (gesture == HandGesture.NONE) enterFrames else leaveFrames
        if (candidateFrames >= needed && releaseFramesCount >= leaveFrames) {
            gesture = raw
            candidateFrames = 0
            releaseFramesCount = 0
            changed = true
        }
        return gesture
    }

    /** 清空（换手 / 拆场时调用）：下一次必须重新连续确认。 */
    fun reset() {
        gesture = HandGesture.NONE
        rawGesture = HandGesture.NONE
        evidence = HandGestureEvidence.NONE
        changed = false
        candidate = HandGesture.NONE
        candidateFrames = 0
        releaseFramesCount = 0
    }
}

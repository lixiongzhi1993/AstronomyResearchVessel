package com.spacetraveler.tablet

import com.spacetraveler.avatar.gesture.HandGesture
import com.spacetraveler.avatar.gesture.HandGestureEvidence
import com.spacetraveler.avatar.gesture.SwordFingerSwipeDetector
import com.spacetraveler.avatar.gesture.SwordSwipeFeedback
import android.util.Log

/**
 * 舱内**剑指竖直滑动**的采样状态（组合根只留一个字段）。
 *
 * 用户 2026-12-07 手势规范：剑指下滑召唤 HUD 切换按钮、上滑收起。
 * 判定本身全在 [SwordFingerSwipeDetector]（纯逻辑、时间可注入），
 * 本类只负责两件"必须由宿主承担"的事：
 *
 * 1. **时间轴**：判定器不读墙钟，时钟由帧循环按 `deltaSeconds` 累加（[advance]）；
 * 2. **与点击互斥**：剑指期间（含 0.12 s 宽限）不许再产生捏合点击 —— 见 [suppressesPointer]。
 *
 * 为什么单独一个类而不是三个字段塞进组合根：`HostBudgetRules` 锁着组合根的字段数，
 * 这三个量没有一个是"谁在装配世界层"的职责。
 */
class CabinSwordGesture {

    /** 剑指竖直滑动判定器（窗口 / 冷却 / 宽限都在它里面）。 */
    private val detector = SwordFingerSwipeDetector()

    /** 手部采样的单调时钟（秒）；只由 [advance] 累加。 */
    private var clockSeconds: Float = 0f

    /** 上一帧是否处于剑指（只在边沿打日志，不参与判定）。 */
    var isSword: Boolean = false
        private set

    /** 本帧是否禁止产生点击 / 抓取（"同一次手势只允许一个语义"）。 */
    var suppressesPointer: Boolean = false
        private set

    /**
     * 推进时钟（每帧调一次，与手部是否可用无关）。
     *
     * @param deltaSeconds 距上一帧的秒数；负值按 0 处理
     */
    fun advance(deltaSeconds: Float) {
        clockSeconds += deltaSeconds.coerceAtLeast(0f)
    }

    /**
     * 喂一帧手形与掌心位置。
     *
     * @param evidence 本帧手部证据（掌心位置取原始几何）
     * @param stable 去抖后的稳定手势（剑指判据用它，避免一两帧抖动打断轨迹）
     * @return 本帧判定结果；`event != null` 时调用方应执行一次召唤 / 收起
     */
    fun update(evidence: HandGestureEvidence, stable: HandGesture): SwordSwipeFeedback {
        val feedback =
            detector.update(
                nowSeconds = clockSeconds,
                palmM = evidence.palmM,
                isSword = stable == HandGesture.SWORD,
            )
        // 边沿打一行：验收要求真机日志里必须出现「→ Sword」与原始比值
        // （手势规范 §七：只有「分类失败」不算验证通过）。
        if (feedback.isSword != isSword) {
            Log.i(
                TAG_CABIN_SWORD,
                if (feedback.isSword) "CABIN-HAND: 手 → Sword（剑指） ${evidence.describe()}"
                else "CABIN-HAND: 手 ← Sword（退出剑指）",
            )
        }
        isSword = feedback.isSword
        suppressesPointer = feedback.suppressPointer
        return feedback
    }

    /** 手部追踪整段不可用 / 拆舞台：清空轨迹与互斥（**不清**累计触发次数）。 */
    fun reset() {
        detector.reset()
        suppressesPointer = false
        isSword = false
    }
}

/** 日志标签：与项目其它模块同一串（`adb logcat -s SpaceTraveler`）。 */
private const val TAG_CABIN_SWORD = "SpaceTraveler"

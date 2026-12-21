package com.spacetraveler.avatar.gesture

import com.spacetraveler.math.Vec3

/**
 * 项目自己的**手势语义**（纯 Kotlin，无 SDK）。
 *
 * 平台只给 26 个关节，不给"握拳 / 手枪"这种语义（`HandPose.kt` 的类注释）。
 * 这里把关节几何翻译成产品能用的离散手势，供抓握、指向、确认三条交互共用。
 *
 * | 手势 | 判定要点 | 当前用途 |
 * | --- | --- | --- |
 * | [FIST] | 五指屈曲、指尖收向掌心 | 抓握（替代手柄握持键） |
 * | [GUN_AIM] | 食指伸直、中指/无名指/小指蜷缩、拇指翘起 | 第三视角逐指指向落点 |
 * | [GUN_CONFIRM] | 手枪姿势但拇指压向食指根部 | 逐指移动的确认 |
 * | [PINCH] | 拇指指尖与食指指尖对捏 | 屏幕 / 面板点击（系统默认点击手势） |
 * | [OPEN_PALM] | 五指张开 | 松开 / 不选择 |
 * | [NONE] | 数据不足或姿势不成立 | 不消费任何交互 |
 *
 * 这里是**语义层**，不包含时序稳定（抖动过滤在 [HandGestureTracker]）。
 */
enum class HandGesture {
    /** 无手势：关节不够、姿势不成立、或手离开视野。 */
    NONE,

    /** 张开手掌：五指都伸直。 */
    OPEN_PALM,

    /** 握拳：食指 / 中指 / 无名指 / 小指全部蜷缩（拇指可以压在侧面）。 */
    FIST,

    /** 捏合：拇指指尖与食指指尖对捏（系统默认点击手势）。 */
    PINCH,

    /** 手枪指向：食指伸直指向前方，其余三指蜷缩，拇指翘起（图 1）。 */
    GUN_AIM,

    /** 手枪确认：保持手枪姿势，拇指并拢下压贴近食指根部（图 2）。 */
    GUN_CONFIRM,

    /**
     * 剑指：食指 + 中指伸直并拢，无名指 + 小指蜷起（或明显折向掌心）。
     *
     * **只用于「剑指竖直滑动」这一个模式切换**（召唤 / 收起 HUD 切换按钮），
     * 不得当作点击 / 抓取 / 指向的开关（用户 2026-12-07 手势规范 §二「分类优先级」）。
     *
     * 判据与 [HandGestureClassifier] 里其它手势不同：剑指必须用**相对掌宽**的比值
     * （掌宽 = 食指掌骨 ↔ 小指掌骨），不能用绝对米数，也不能只靠"指尖到手腕 < 1.55"
     * —— 真人握拳 / 蜷指实测比值 1.7–1.9，单一判据在真机上判不出剑指。
     */
    SWORD,
}

/**
 * 每一根手指的几何状态。
 *
 * 用三态而不是布尔：真实手在"半伸半屈"时既不是伸直也不是蜷缩，
 * 布尔会把它强行归到一边，导致握拳 / 手枪在过渡姿势里来回跳。
 */
enum class FingerPose {
    /** 明显伸直。 */
    EXTENDED,

    /** 明显蜷缩。 */
    CURLED,

    /** 介于两者之间（抓握过程、手指抖动）。 */
    NEUTRAL,
}

/**
 * 一次手势识别的**几何证据**（日志与调试读数用，不参与判定）。
 *
 * @param gesture 识别结果
 * @param indexPose 食指状态
 * @param middlePose 中指状态
 * @param ringPose 无名指状态
 * @param littlePose 小指状态
 * @param thumbPose 拇指状态
 * @param palmM 掌心位置（米，Stage 坐标）；`null` = 关节不足
 * @param scaleM 手的尺度（米）：掌心到中指近节的长度，用来把距离换算成"相对手掌"的比例
 * @param indexDirection 食指前向（单位向量，Stage 坐标）；`null` = 食指关节不足
 * @param indexTipM 食指尖位置（米，Stage 坐标）；`null` = 关节不足
 * @param thumbToIndexTipRatio 拇指尖到食指尖距离 / **掌宽**（捏合读数；BUG-0302 起改用掌宽，
 *   与剑指同一刻度。用"手尺度"时真机会被夹到下限，把阈值放大成 1.28 cm，捏合永远判不出来）
 * @param thumbToIndexBaseRatio 拇指尖到食指根部距离 / 手尺度
 * @param palmWidthM 掌宽（米）：食指掌骨 ↔ 小指掌骨；`0` = 关节不足
 * @param indexWristRatio 食指指尖到手腕距离 / 掌宽
 * @param middleWristRatio 中指指尖到手腕距离 / 掌宽
 * @param ringWristRatio 无名指指尖到手腕距离 / 掌宽
 * @param littleWristRatio 小指指尖到手腕距离 / 掌宽
 * @param ringFoldRatio 食指掌心距 − 无名指掌心距（单位 = 掌宽）：剑指"折指"判据
 * @param littleFoldRatio 食指掌心距 − 小指掌心距（单位 = 掌宽）
 * @param isSword 本帧几何是否满足剑指手形（与 [gesture] 的优先级无关，诊断用）
 */
data class HandGestureEvidence(
    val gesture: HandGesture,
    val indexPose: FingerPose,
    val middlePose: FingerPose,
    val ringPose: FingerPose,
    val littlePose: FingerPose,
    val thumbPose: FingerPose,
    val palmM: Vec3?,
    val scaleM: Float,
    val indexDirection: Vec3?,
    val indexTipM: Vec3?,
    val thumbToIndexTipRatio: Float,
    val thumbToIndexBaseRatio: Float,
    val palmWidthM: Float = 0f,
    val indexWristRatio: Float = 0f,
    val middleWristRatio: Float = 0f,
    val ringWristRatio: Float = 0f,
    val littleWristRatio: Float = 0f,
    val indexMiddleSeparationRatio: Float = 0f,
    val ringFoldRatio: Float = 0f,
    val littleFoldRatio: Float = 0f,
    val isSword: Boolean = false,
) {

    /** 一行可读读数（`avatar gesture status` / 日志用）。 */
    fun describe(): String =
        "手势=${gesture.name} 食指=${indexPose.name} 中指=${middlePose.name} " +
            "无名=${ringPose.name} 小指=${littlePose.name} 拇指=${thumbPose.name} " +
            "尺度=${"%.3f".format(scaleM)}m 捏合=${"%.2f".format(thumbToIndexTipRatio)} " +
            "拇指根=${"%.2f".format(thumbToIndexBaseRatio)} " +
            // 剑指诊断：原始比值全部打出来，不允许只打分类结果（手势规范 §五）
            "剑指=${if (isSword) "是" else "否"} 掌宽=${"%.3f".format(palmWidthM)}m " +
            "伸直=${"%.2f".format(indexWristRatio)}/${"%.2f".format(middleWristRatio)}/" +
            "${"%.2f".format(ringWristRatio)}/${"%.2f".format(littleWristRatio)} " +
            "并拢=${"%.2f".format(indexMiddleSeparationRatio)} " +
            "折指=${"%.2f".format(ringFoldRatio)}/${"%.2f".format(littleFoldRatio)}"

    companion object {

        /** 关节不足时返回的空证据（不参与任何手势）。 */
        val NONE: HandGestureEvidence =
            HandGestureEvidence(
                gesture = HandGesture.NONE,
                indexPose = FingerPose.NEUTRAL,
                middlePose = FingerPose.NEUTRAL,
                ringPose = FingerPose.NEUTRAL,
                littlePose = FingerPose.NEUTRAL,
                thumbPose = FingerPose.NEUTRAL,
                palmM = null,
                scaleM = 0f,
                indexDirection = null,
                indexTipM = null,
                thumbToIndexTipRatio = Float.POSITIVE_INFINITY,
                thumbToIndexBaseRatio = Float.POSITIVE_INFINITY,
            )
    }
}

package com.spacetraveler.avatar.gesture

import com.spacetraveler.avatar.HandFrame
import com.spacetraveler.avatar.HandJointKind
import com.spacetraveler.avatar.HandJointPose
import com.spacetraveler.avatar.HandSource
import com.spacetraveler.math.Vec3
import kotlin.math.acos
import kotlin.math.max
import kotlin.math.sqrt

/**
 * 26 关节 → 离散手势的**纯函数分类器**（无 SDK、JVM 可测）。
 *
 * ## 为什么放在领域层
 *
 * 平台不提供手势语义，只给关节位置。分类规则是产品逻辑（握拳抓握、手枪指向），
 * 必须能在没有头显的机器上用合成关节验证；所以这里只吃 [HandFrame]，
 * 不 import `com.pico.spatial.*`（`modular-decoupling.mdc`）。
 *
 * ## 判据是"相对手掌"的比例，不是绝对距离
 *
 * 手的大小差异很大（成人手掌 7–10 cm）。所有距离都除以手尺度
 * `scaleM = |掌心 − 中指近节|`，弯曲用相邻骨节夹角；这样同一套阈值对大小手都成立，
 * 也不会因为手离头显远近而改变。
 *
 * ## 三态 + 滞回
 *
 * 每根手指先判 [FingerPose]（伸直 / 蜷缩 / 中间），再由组合规则得到手势。
 * 中间态的意义：抓握过程中手指必然经过"半屈"，把它硬判成伸直或蜷缩会让
 * 握拳在过渡姿势里闪；交给 [HandGestureTracker] 做多帧确认。
 */
object HandGestureClassifier {

    /** 手指伸直的距离下限（相对手尺度）：指尖离掌心超过它才算伸开。 */
    const val EXTENDED_CURL_RATIO: Float = 1.10f

    /** 手指蜷缩的距离上限（相对手尺度）：指尖离掌心低于它就算收拢。 */
    const val CURLED_CURL_RATIO: Float = 0.92f

    /** 手指伸直的最大骨节夹角（度）：超过它说明指节在弯。 */
    const val EXTENDED_MAX_BEND_DEGREES: Float = 50f

    /** 手指蜷缩的最小骨节夹角（度）：超过它说明指节明显弯。 */
    const val CURLED_MIN_BEND_DEGREES: Float = 72f

    /**
     * 捏合判据：拇指尖到食指尖 / **掌宽**（不是手尺度）。
     *
     * ## 为什么换成掌宽（BUG-0302，2026-12-08 真机）
     *
     * 原判据 `拇指尖↔食指尖 / 手尺度 ≤ 0.32`，而"手尺度"= 掌心↔中指近节，
     * 真机上每帧都读到 `尺度=0.040m`（正好是 [MIN_SCALE_M] 下限，说明原始值被夹住），
     * 于是允许的捏合距离只剩 `0.32 × 0.040 = 1.28 cm` —— 拇指与食指真正接触时都不一定小于它。
     * 同一次真机里系统侧连续报 `pinch = 1`，我们一次 PINCH 都没判出来。
     *
     * 掌宽（食指掌骨↔小指掌骨）是**骨性标志之间的距离**，不随手指蜷伸变化，
     * 也不会掉到下限；真机实测稳定在 `0.041m`。0.45 × 0.041 ≈ 1.8 cm：
     * 真捏合（接触，< 1 cm）稳过，剑指 / 手枪（指尖相距 5–8 cm）稳不过。
     */
    const val PINCH_MAX_RATIO: Float = 0.45f

    /**
     * 捏合的**绝对**上限（米）：掌宽不可用时的兜底，也压住"掌宽异常大"的极端手型。
     *
     * 2.0 cm ≈ 拇指与食指"贴住"的量级；再大就是"比划一下"，不是捏。
     */
    const val PINCH_MAX_DISTANCE_M: Float = 0.020f

    /** 拇指伸开的判据：拇指尖到食指根部 / 手尺度。 */
    const val THUMB_EXTENDED_MIN_BASE_RATIO: Float = 0.65f

    /** 拇指并拢的判据：拇指尖到食指根部 / 手尺度。 */
    const val THUMB_FOLDED_MAX_BASE_RATIO: Float = 0.45f

    /** 拇指伸直的最大骨节夹角（度）。 */
    const val THUMB_EXTENDED_MAX_BEND_DEGREES: Float = 60f

    /** 手尺度的下限（米）：低于它说明关节数据不可信（例如只剩手腕）。 */
    const val MIN_SCALE_M: Float = 0.04f

    /** 手尺度的上限（米）：超过它说明关节错位（例如把两只手混在一起）。 */
    const val MAX_SCALE_M: Float = 0.18f

    // ---- 剑指（Sword Finger）：全部相对**掌宽**，禁止绝对米数 -------------------

    /**
     * 掌宽下限（米）：`|食指掌骨 − 小指掌骨|` 低于它说明关节退化（只剩骨架中心），
     * 此时任何比值都不可信，直接判不出剑指。
     */
    const val MIN_PALM_WIDTH_M: Float = 0.02f

    /**
     * 剑指伸直判据：`dist(指尖, 手腕) / 掌宽 > 2.60`。
     *
     * ## 2026-12-08 从 1.85 抬到 2.60（BUG-0305）
     *
     * 原来取 1.85，依据是"真人蜷指实测 1.7–1.9"。但这条读数**量错了对象**：
     * 握拳时指尖卷进掌心，离手腕并没有变近多少。真机 `掌宽=0.041m`、蜷握时
     * `dist(指尖,腕)≈0.090m` ⇒ 比值 **≈2.20**，直接越过 1.85，于是**握拳被判成剑指**，
     * 抓握键永远不成立（17 次握拳 0 次抓握）。
     *
     * 现在的取值来自两端实测：真机握拳 2.20、合成握拳 1.81、伸指 3.67–3.71。
     * 2.60 落在"握拳上限（≈2.45）"与"伸指下限（≈3.67）"之间，离握拳留 0.15 以上余量。
     *
     * 这一条现在只是**辅助闸**：剑指的主判据改用本帧的手指姿态
     * （食指与中指必须被判 [FingerPose.EXTENDED]，见 [swordOf] 的 `indexExtended`）。
     */
    const val SWORD_EXTENDED_MIN_WRIST_RATIO: Float = 2.60f

    /**
     * 剑指蜷起判据：`dist(指尖, 手腕) / 掌宽 < 1.55`。
     *
     * 与 [SWORD_EXTENDED_MIN_WRIST_RATIO] 之间留 0.30 的空档是故意的：
     * 真人蜷指实测 1.7–1.9，单靠这一条判不出剑指，必须与"折指"判据取「或」（见 [SWORD_FOLD_MIN_RATIO]）。
     */
    const val SWORD_CURLED_MAX_WRIST_RATIO: Float = 1.55f

    /** 剑指并拢判据：`dist(食指尖, 中指尖) / 掌宽 < 0.75`。 */
    const val SWORD_SEPARATION_MAX_RATIO: Float = 0.75f

    /** 剑指折指判据：`食指尖掌心距 − 该指尖掌心距`（单位掌宽）`> 0.35`。 */
    const val SWORD_FOLD_MIN_RATIO: Float = 0.35f

    /**
     * 识别一帧手势。
     *
     * @param frame 一只手的关节数据；`null` 或不是 26 关节手部追踪时返回 [HandGestureEvidence.NONE]
     * @return 识别结果 + 几何证据（证据里的 `gesture` 与返回值一致）
     */
    fun classify(frame: HandFrame?): HandGestureEvidence {
        if (frame == null) return HandGestureEvidence.NONE
        // 手柄只有腕位姿，没有手指关节；不要拿它猜手势
        if (frame.source != HandSource.HAND_TRACKING && frame.source != HandSource.INJECTED) {
            return HandGestureEvidence.NONE
        }
        val palm = palmOf(frame.joints) ?: return HandGestureEvidence.NONE
        val index = fingerOf(frame.joints, Finger.INDEX) ?: return HandGestureEvidence.NONE
        val middle = fingerOf(frame.joints, Finger.MIDDLE) ?: return HandGestureEvidence.NONE
        val ring = fingerOf(frame.joints, Finger.RING) ?: return HandGestureEvidence.NONE
        val little = fingerOf(frame.joints, Finger.LITTLE) ?: return HandGestureEvidence.NONE
        val thumb = thumbOf(frame.joints) ?: return HandGestureEvidence.NONE

        val scale = scaleOf(frame.joints, palm)
        val indexPose = poseOf(index, palm, scale)
        val middlePose = poseOf(middle, palm, scale)
        val ringPose = poseOf(ring, palm, scale)
        val littlePose = poseOf(little, palm, scale)

        val thumbToIndexTipRawM = (thumb.tip - index.tip).length()
        // 掌宽必须**先算**：捏合判据用它归一化（BUG-0302），剑指判据也用它，一处口径
        val palmWidth = palmWidthOf(frame.joints)
        val pinchRatio =
            pinchRatioOf(
                tipToTipM = thumbToIndexTipRawM,
                palmWidthM = palmWidth,
                handScaleM = scale,
            )
        val pinch = isPinch(tipToTipM = thumbToIndexTipRawM, palmWidthM = palmWidth, handScaleM = scale)
        val thumbToIndexBase = (thumb.tip - index.proximal).length() / scale
        val thumbBend = angleDegrees(thumb.proximal - thumb.metacarpal, thumb.tip - thumb.distal)
        val thumbPose =
            when {
                thumbToIndexBase <= THUMB_FOLDED_MAX_BASE_RATIO -> FingerPose.CURLED
                thumbToIndexBase >= THUMB_EXTENDED_MIN_BASE_RATIO &&
                    thumbBend <= THUMB_EXTENDED_MAX_BEND_DEGREES -> FingerPose.EXTENDED
                else -> FingerPose.NEUTRAL
            }

        // ---- 剑指：同样用掌宽归一化（与捏合同一个刻度来源） ----
        val wrist = frame.joints[HandJointKind.WRIST]?.positionM
        val sword =
            swordOf(
                index = index,
                middle = middle,
                ring = ring,
                little = little,
                wrist = wrist,
                palm = palm,
                palmWidthM = palmWidth,
                // 2026-12-08（BUG-0305）：伸直判据改用**本帧的手指姿态**。
                // 只靠"指尖到手腕的距离"分不出握拳与伸直 —— 握拳时指尖仍在掌骨延长线外侧。
                indexExtended = indexPose == FingerPose.EXTENDED,
                middleExtended = middlePose == FingerPose.EXTENDED,
            )

        val gesture =
            gestureOf(
                indexPose = indexPose,
                middlePose = middlePose,
                ringPose = ringPose,
                littlePose = littlePose,
                thumbPose = thumbPose,
                pinch = pinch,
                sword = sword.handShape,
            )

        // 指向方向用"食指尖 − 食指近节"：跨过中间节，单节抖动不会让射线抖
        val indexVector = index.tip - index.proximal
        val indexDirection = if (indexVector.lengthSquared() > 1e-8f) indexVector.normalized() else null

        return HandGestureEvidence(
            gesture = gesture,
            indexPose = indexPose,
            middlePose = middlePose,
            ringPose = ringPose,
            littlePose = littlePose,
            thumbPose = thumbPose,
            palmM = palm,
            scaleM = scale,
            indexDirection = indexDirection,
            indexTipM = index.tip,
            thumbToIndexTipRatio = pinchRatio,
            thumbToIndexBaseRatio = thumbToIndexBase,
            palmWidthM = palmWidth ?: 0f,
            indexWristRatio = sword.indexWristRatio,
            middleWristRatio = sword.middleWristRatio,
            ringWristRatio = sword.ringWristRatio,
            littleWristRatio = sword.littleWristRatio,
            indexMiddleSeparationRatio = sword.separationRatio,
            ringFoldRatio = sword.ringFoldRatio,
            littleFoldRatio = sword.littleFoldRatio,
            isSword = sword.handShape,
        )
    }

    /**
     * 剑指的几何分解（诊断读数 + 手形判据共用一个来源）。
     *
     * @param handShape 是否满足剑指手形（食指 + 中指伸直并拢、无名指 + 小指蜷起 / 折指）
     * @param indexWristRatio 食指指尖到手腕 / 掌宽（其余同）
     * @param separationRatio 食指指尖 ↔ 中指指尖 / 掌宽
     * @param ringFoldRatio 食指掌心距 − 无名指掌心距（单位掌宽）
     * @param littleFoldRatio 食指掌心距 − 小指掌心距（单位掌宽）
     */
    private data class SwordGeometry(
        val handShape: Boolean,
        val indexWristRatio: Float = 0f,
        val middleWristRatio: Float = 0f,
        val ringWristRatio: Float = 0f,
        val littleWristRatio: Float = 0f,
        val separationRatio: Float = 0f,
        val ringFoldRatio: Float = 0f,
        val littleFoldRatio: Float = 0f,
    )

    /**
     * 判定剑指手形（纯函数，见手势规范 §二）。
     *
     * 四条同时成立：
     * 1) 食指、中指在本帧被判 [FingerPose.EXTENDED]，**且** `dist(tip, wrist) / 掌宽 > 2.60`；
     * 2) 食指 ↔ 中指指尖 `dist / 掌宽 < 0.75`（并拢）；
     * 3) 无名指：`dist(tip, wrist) / 掌宽 < 1.55` **或** `食指尖掌心距 − 无名指尖掌心距 > 0.35 掌宽`；
     * 4) 小指同上。
     *
     * 第 3/4 条的「或」是必须的：真人蜷指实测 1.7–1.9，只判 `< 1.55` 在真机上永远不成立。
     *
     * ## 2026-12-08（BUG-0305）：第 1 条为什么必须带上"本帧姿态"
     *
     * 原来只有腕距比值。真机握拳时 `dist(指尖, 腕)/掌宽 ≈ 2.20 > 1.85` ⇒ 握拳满足剑指全部四条，
     * `gestureOf` 又先判剑指 ⇒ **所有握拳都被判成剑指**，抓握键从未成立。
     * 姿态判据（[poseOf]）用的是"指尖离掌心 / 手尺度 + 指节夹角"，握拳时必然是 CURLED，
     * 所以它才能真正区分两者；腕距比值降级为辅助闸，防止"半蜷但仍被判伸直"的帧混进来。
     *
     * @param wrist 手腕位置；缺失时无法归一化，直接判不成立
     * @param palm 掌心位置
     * @param palmWidthM 掌宽（米）；`null` / 过小 → 判不成立
     * @param indexExtended 本帧食指是否被判 [FingerPose.EXTENDED]
     * @param middleExtended 本帧中指是否被判 [FingerPose.EXTENDED]
     */
    private fun swordOf(
        index: FingerJoints,
        middle: FingerJoints,
        ring: FingerJoints,
        little: FingerJoints,
        wrist: Vec3?,
        palm: Vec3,
        palmWidthM: Float?,
        indexExtended: Boolean,
        middleExtended: Boolean,
    ): SwordGeometry {
        if (wrist == null || palmWidthM == null || palmWidthM < MIN_PALM_WIDTH_M) {
            return SwordGeometry(handShape = false)
        }
        val indexWrist = (index.tip - wrist).length() / palmWidthM
        val middleWrist = (middle.tip - wrist).length() / palmWidthM
        val ringWrist = (ring.tip - wrist).length() / palmWidthM
        val littleWrist = (little.tip - wrist).length() / palmWidthM
        val separation = (index.tip - middle.tip).length() / palmWidthM
        val indexPalm = (index.tip - palm).length() / palmWidthM
        val ringFold = indexPalm - (ring.tip - palm).length() / palmWidthM
        val littleFold = indexPalm - (little.tip - palm).length() / palmWidthM
        val fingersExtended =
            indexExtended && middleExtended &&
                indexWrist > SWORD_EXTENDED_MIN_WRIST_RATIO &&
                middleWrist > SWORD_EXTENDED_MIN_WRIST_RATIO
        val folded =
            separation < SWORD_SEPARATION_MAX_RATIO &&
                (ringWrist < SWORD_CURLED_MAX_WRIST_RATIO || ringFold > SWORD_FOLD_MIN_RATIO) &&
                (littleWrist < SWORD_CURLED_MAX_WRIST_RATIO || littleFold > SWORD_FOLD_MIN_RATIO)
        return SwordGeometry(
            handShape = fingersExtended && folded,
            indexWristRatio = indexWrist,
            middleWristRatio = middleWrist,
            ringWristRatio = ringWrist,
            littleWristRatio = littleWrist,
            separationRatio = separation,
            ringFoldRatio = ringFold,
            littleFoldRatio = littleFold,
        )
    }

    /**
     * 捏合的归一化距离：**拇指尖↔食指尖 / 掌宽**（纯读数，不判成立）。
     *
     * ## 为什么不用"手尺度"（BUG-0302）
     *
     * 手尺度 = 掌心↔中指近节。真机每帧读到 `0.040m`（正好压在 [MIN_SCALE_M] 上），
     * 用它作分母等于把阈值放大成绝对距离 `0.32 × 40mm = 1.28cm` —— 拇指与食指真接触时
     * 都不保证小于它。掌宽是三块掌骨之间的骨性距离，不随手指蜷伸变化，也不掉到下限。
     *
     * @param tipToTipM 拇指尖到食指尖的距离（米，同一坐标系）
     * @param palmWidthM 掌宽（米）；`null` / 退化时退回手尺度
     * @param handScaleM 手尺度（米），仅在掌宽不可用时作分母
     * @return 归一化比值；分母不可用时返回 [Float.MAX_VALUE]（判不出捏合）
     */
    fun pinchRatioOf(tipToTipM: Float, palmWidthM: Float?, handScaleM: Float): Float {
        val width = denominatorOf(palmWidthM, handScaleM) ?: return Float.MAX_VALUE
        return tipToTipM / width
    }

    /**
     * 这一帧算不算捏合：**两条同时成立**。
     *
     * 1. `拇指尖↔食指尖 / 掌宽 ≤ [PINCH_MAX_RATIO]`（相对：不同手大小同一口径）；
     * 2. `拇指尖↔食指尖 ≤ [PINCH_MAX_DISTANCE_M]`（绝对：压住掌宽异常大时比值虚低）。
     *
     * 把"是否捏合"与"比值读数"分成两个函数，是因为两者用途不同：
     * 判定要一条明确的口径，日志要看到真实比值（超限时也能读出"差多少"）。
     */
    fun isPinch(tipToTipM: Float, palmWidthM: Float?, handScaleM: Float): Boolean {
        val width = denominatorOf(palmWidthM, handScaleM) ?: return false
        if (tipToTipM > PINCH_MAX_DISTANCE_M) return false
        return tipToTipM / width <= PINCH_MAX_RATIO
    }

    /**
     * 归一化分母：掌宽优先，退化时退回手尺度。
     *
     * @return 可用的正分母；两者都不可信时 `null`（判不出，不要用 0 冒充）
     */
    private fun denominatorOf(palmWidthM: Float?, handScaleM: Float): Float? {
        val width = palmWidthM ?: handScaleM
        if (!width.isFinite() || width < MIN_PALM_WIDTH_M) return null
        return width
    }

    /**
     * 掌宽（米）：食指掌骨 ↔ 小指掌骨；缺关节或退化时返回 `null`。
     *
     * 这是**捏合与剑指共用的唯一尺度**（手势规范 §二），与 [scaleOf] 的"掌心→中指近节"
     * 是两套刻度：后者会掉到 [MIN_SCALE_M] 下限，不能当分母（BUG-0302）。
     */
    private fun palmWidthOf(joints: Map<HandJointKind, HandJointPose>): Float? {
        val indexMetacarpal = joints[HandJointKind.INDEX_METACARPAL]?.positionM ?: return null
        val littleMetacarpal = joints[HandJointKind.LITTLE_METACARPAL]?.positionM ?: return null
        val width = (indexMetacarpal - littleMetacarpal).length()
        return if (width >= MIN_PALM_WIDTH_M) width else null
    }

    /**
     * 由五根手指的状态组合出手势（顺序即优先级）。
     *
     * 优先级这样排的理由：
     * 0. **握拳最先判**（2026-12-08，BUG-0305）—— 四指全蜷时不可能同时是剑指 / 手枪，
     *    而真机上"握拳 + 拇指伸开"是**最常见**的握拳形态（17 次真机握拳里全部如此）。
     *    所以握拳既不能要求"拇指不伸开"，也不能排在剑指之后；
     * 1. 捏合其次 —— 它要求拇指尖与食指尖几乎重合，与"手枪确认"（拇指压食指根部）
     *    在几何上不会同时成立，先判避免手枪姿态把捏合吃掉；
     * 2. 剑指第三 —— 它要求食指 + 中指**在本帧被判伸直**（见 [swordOf]），
     *    与握拳天然互斥；
     * 3. 手枪确认 / 指向只差拇指一档；
     * 4. 张掌最后判。
     *
     * @param pinch 本帧是否满足捏合的几何判据（见 [isPinch]）。
     *   **不要**把比值传进来现算：阈值有相对 + 绝对两条，散在调用点就会各写一遍。
     * @param sword 本帧几何是否满足剑指手形（见 [swordOf]）；优先级见上
     * @return 识别到的手势；不成立时为 [HandGesture.NONE]
     */
    fun gestureOf(
        indexPose: FingerPose,
        middlePose: FingerPose,
        ringPose: FingerPose,
        littlePose: FingerPose,
        thumbPose: FingerPose,
        pinch: Boolean,
        sword: Boolean = false,
    ): HandGesture {
        val threeCurled = listOf(middlePose, ringPose, littlePose)
        val threeNotExtended = threeCurled.none { it == FingerPose.EXTENDED }
        val threeAllCurled = threeCurled.all { it == FingerPose.CURLED }
        val fourAllCurled =
            indexPose == FingerPose.CURLED && middlePose == FingerPose.CURLED &&
                ringPose == FingerPose.CURLED && littlePose == FingerPose.CURLED
        val fourNotExtended =
            listOf(indexPose, middlePose, ringPose, littlePose).none { it == FingerPose.EXTENDED }

        // 握拳：四指全蜷即可，**不再要求拇指状态**。
        //
        // 2026-12-08（BUG-0305）：原来要求 `thumbPose != EXTENDED`，而真机上握拳时拇指
        // 往往是伸开的（拇指尖离食指根部很远，被判 EXTENDED —— 见真机日志
        // `拇指=EXTENDED` 与四指 CURLED 同帧出现）。这条条件让"真握拳"永远不成立。
        // 排除张掌 / 剑指由四指姿态本身负责：它们至少有一指 EXTENDED。
        if (fourAllCurled) return HandGesture.FIST
        // 捏合：**只看指尖距离 + 食指没蜷进掌心**（BUG-0302）。
        //
        // 原实现多一条 `thumbPose != EXTENDED`，在真机上是致命误判：捏合时拇指尖贴在食指尖上，
        // 它到"食指根部"的距离必然很大（实测 `拇指根=1.20–1.55`），于是拇指被判成 EXTENDED，
        // 捏合被自己这道闸挡掉 —— 系统侧报 `pinch = 1`、我们一次都判不出来。
        //
        // 排除握拳改由 `indexPose != CURLED` 负责（握拳时食指必然蜷进掌心），这一条已经够：
        // 握拳的拇指尖↔食指尖也有 2–3 cm，本来就过不了 2 cm 的绝对门。
        if (pinch && indexPose != FingerPose.CURLED) return HandGesture.PINCH
        // 剑指：伸直判据已包含"食指与中指本帧 EXTENDED"，因此不会吃掉握拳。
        if (sword) return HandGesture.SWORD
        // 握拳的宽容档：四指都没有伸直，且其中三指明确蜷缩（半蜷的过渡姿势）
        if (fourNotExtended &&
            listOf(indexPose, middlePose, ringPose, littlePose).count { it == FingerPose.CURLED } >= 3
        ) {
            return HandGesture.FIST
        }
        if (indexPose == FingerPose.EXTENDED && threeNotExtended && threeAllCurled) {
            if (thumbPose == FingerPose.CURLED) return HandGesture.GUN_CONFIRM
            if (thumbPose == FingerPose.EXTENDED) return HandGesture.GUN_AIM
        }
        if (indexPose == FingerPose.EXTENDED && middlePose == FingerPose.EXTENDED &&
            ringPose == FingerPose.EXTENDED && littlePose == FingerPose.EXTENDED &&
            thumbPose == FingerPose.EXTENDED
        ) {
            return HandGesture.OPEN_PALM
        }
        return HandGesture.NONE
    }

    /** 一根手指的四个位置（近节 / 中间节 / 远节 / 指尖）。 */
    private data class FingerJoints(
        val proximal: Vec3,
        val intermediate: Vec3,
        val distal: Vec3,
        val tip: Vec3,
    )

    /** 拇指的三个位置（近节 / 远节 / 指尖；拇指没有中间节）。 */
    private data class ThumbJoints(
        val metacarpal: Vec3,
        val proximal: Vec3,
        val distal: Vec3,
        val tip: Vec3,
    )

    /** 手指枚举 → 关节名。 */
    private enum class Finger(
        val proximal: HandJointKind,
        val intermediate: HandJointKind,
        val distal: HandJointKind,
        val tip: HandJointKind,
    ) {
        INDEX(
            HandJointKind.INDEX_PROXIMAL,
            HandJointKind.INDEX_INTERMEDIATE,
            HandJointKind.INDEX_DISTAL,
            HandJointKind.INDEX_TIP,
        ),
        MIDDLE(
            HandJointKind.MIDDLE_PROXIMAL,
            HandJointKind.MIDDLE_INTERMEDIATE,
            HandJointKind.MIDDLE_DISTAL,
            HandJointKind.MIDDLE_TIP,
        ),
        RING(
            HandJointKind.RING_PROXIMAL,
            HandJointKind.RING_INTERMEDIATE,
            HandJointKind.RING_DISTAL,
            HandJointKind.RING_TIP,
        ),
        LITTLE(
            HandJointKind.LITTLE_PROXIMAL,
            HandJointKind.LITTLE_INTERMEDIATE,
            HandJointKind.LITTLE_DISTAL,
            HandJointKind.LITTLE_TIP,
        ),
    }

    /** 掌心：与抓握适配器共用同一份实现（BUG-0305：两处口径不同会让"握拳成立但手贴不到"）。 */
    private fun palmOf(joints: Map<HandJointKind, HandJointPose>): Vec3? =
        com.spacetraveler.avatar.palmPositionOf(joints)

    /** 读一指的四个关节；缺任意一个就返回 `null`（不拿猜测补）。 */
    private fun fingerOf(
        joints: Map<HandJointKind, HandJointPose>,
        finger: Finger,
    ): FingerJoints? {
        val proximal = joints[finger.proximal]?.positionM ?: return null
        val intermediate = joints[finger.intermediate]?.positionM ?: return null
        val distal = joints[finger.distal]?.positionM ?: return null
        val tip = joints[finger.tip]?.positionM ?: return null
        return FingerJoints(proximal, intermediate, distal, tip)
    }

    /** 读拇指；缺少任意一节就返回 `null`。 */
    private fun thumbOf(joints: Map<HandJointKind, HandJointPose>): ThumbJoints? {
        val metacarpal = joints[HandJointKind.THUMB_METACARPAL]?.positionM ?: return null
        val proximal = joints[HandJointKind.THUMB_PROXIMAL]?.positionM ?: return null
        val distal = joints[HandJointKind.THUMB_DISTAL]?.positionM ?: return null
        val tip = joints[HandJointKind.THUMB_TIP]?.positionM ?: return null
        return ThumbJoints(metacarpal, proximal, distal, tip)
    }

    /** 手尺度（米）：掌心到中指近节；关节缺失时退到腕到中指掌骨。 */
    private fun scaleOf(joints: Map<HandJointKind, HandJointPose>, palm: Vec3): Float {
        val middleProximal = joints[HandJointKind.MIDDLE_PROXIMAL]?.positionM
        val raw =
            if (middleProximal != null) {
                (middleProximal - palm).length()
            } else {
                val wrist = joints[HandJointKind.WRIST]?.positionM
                val middleMetacarpal = joints[HandJointKind.MIDDLE_METACARPAL]?.positionM
                if (wrist != null && middleMetacarpal != null) {
                    (middleMetacarpal - wrist).length()
                } else {
                    MIN_SCALE_M
                }
            }
        return raw.coerceIn(MIN_SCALE_M, MAX_SCALE_M)
    }

    /** 一指的伸直 / 蜷缩判据：指尖离掌心的比例 + 指节夹角。 */
    private fun poseOf(finger: FingerJoints, palm: Vec3, scale: Float): FingerPose {
        val curlRatio = (finger.tip - palm).length() / scale
        val bend = angleDegrees(finger.intermediate - finger.proximal, finger.tip - finger.intermediate)
        return when {
            curlRatio >= EXTENDED_CURL_RATIO && bend <= EXTENDED_MAX_BEND_DEGREES -> FingerPose.EXTENDED
            curlRatio <= CURLED_CURL_RATIO || bend >= CURLED_MIN_BEND_DEGREES -> FingerPose.CURLED
            else -> FingerPose.NEUTRAL
        }
    }

    /** 两个向量的夹角（度）；任一为零向量时返回 0。 */
    private fun angleDegrees(a: Vec3, b: Vec3): Float {
        val lengthA = a.length()
        val lengthB = b.length()
        if (lengthA < 1e-6f || lengthB < 1e-6f) return 0f
        val cosine = (Vec3.dot(a, b) / (lengthA * lengthB)).coerceIn(-1f, 1f)
        return Math.toDegrees(acos(cosine.toDouble())).toFloat()
    }

    /** 两个点距离（米）。保留给后续阈值调参用，当前分类走向量减法。 */
    @Suppress("unused")
    private fun distance(a: Vec3, b: Vec3): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        val dz = a.z - b.z
        return sqrt(max(0f, dx * dx + dy * dy + dz * dz))
    }
}

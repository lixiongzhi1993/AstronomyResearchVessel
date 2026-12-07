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

    /** 捏合判据：拇指尖到食指尖 / 手尺度。 */
    const val PINCH_MAX_RATIO: Float = 0.32f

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

        val thumbToIndexTip = (thumb.tip - index.tip).length() / scale
        val thumbToIndexBase = (thumb.tip - index.proximal).length() / scale
        val thumbBend = angleDegrees(thumb.proximal - thumb.metacarpal, thumb.tip - thumb.distal)
        val thumbPose =
            when {
                thumbToIndexBase <= THUMB_FOLDED_MAX_BASE_RATIO -> FingerPose.CURLED
                thumbToIndexBase >= THUMB_EXTENDED_MIN_BASE_RATIO &&
                    thumbBend <= THUMB_EXTENDED_MAX_BEND_DEGREES -> FingerPose.EXTENDED
                else -> FingerPose.NEUTRAL
            }

        val gesture =
            gestureOf(
                indexPose = indexPose,
                middlePose = middlePose,
                ringPose = ringPose,
                littlePose = littlePose,
                thumbPose = thumbPose,
                pinchRatio = thumbToIndexTip,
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
            thumbToIndexTipRatio = thumbToIndexTip,
            thumbToIndexBaseRatio = thumbToIndexBase,
        )
    }

    /**
     * 由五根手指的状态组合出手势（顺序即优先级）。
     *
     * 优先级这样排的理由：
     * 1. 捏合先判 —— 它要求拇指尖与食指尖几乎重合，与"手枪确认"（拇指压食指根部）
     *    在几何上不会同时成立，先判避免手枪姿态把捏合吃掉；
     * 2. 握拳要求四指都收拢，不会与食指伸直的手枪冲突；
     * 3. 手枪确认 / 指向只差拇指一档；
     * 4. 张掌最后判。
     *
     * @param pinchRatio 拇指尖到食指尖 / 手尺度
     * @return 识别到的手势；不成立时为 [HandGesture.NONE]
     */
    fun gestureOf(
        indexPose: FingerPose,
        middlePose: FingerPose,
        ringPose: FingerPose,
        littlePose: FingerPose,
        thumbPose: FingerPose,
        pinchRatio: Float,
    ): HandGesture {
        val threeCurled = listOf(middlePose, ringPose, littlePose)
        val threeNotExtended = threeCurled.none { it == FingerPose.EXTENDED }
        val threeAllCurled = threeCurled.all { it == FingerPose.CURLED }
        val fourAllCurled =
            indexPose == FingerPose.CURLED && middlePose == FingerPose.CURLED &&
                ringPose == FingerPose.CURLED && littlePose == FingerPose.CURLED
        val fourNotExtended =
            listOf(indexPose, middlePose, ringPose, littlePose).none { it == FingerPose.EXTENDED }

        if (pinchRatio <= PINCH_MAX_RATIO && indexPose != FingerPose.CURLED &&
            thumbPose != FingerPose.EXTENDED
        ) {
            return HandGesture.PINCH
        }
        if (fourAllCurled && thumbPose != FingerPose.EXTENDED) return HandGesture.FIST
        // 握拳的宽容档：四指都没有伸直，且其中三指明确蜷缩（拇指压在侧面时常见）
        if (fourNotExtended && thumbPose != FingerPose.EXTENDED &&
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

    /** 掌心：优先用平台给的 `PALM`，没有就用五个掌骨的平均。 */
    private fun palmOf(joints: Map<HandJointKind, HandJointPose>): Vec3? {
        joints[HandJointKind.PALM]?.let { return it.positionM }
        val metacarpals =
            listOf(
                HandJointKind.THUMB_METACARPAL,
                HandJointKind.INDEX_METACARPAL,
                HandJointKind.MIDDLE_METACARPAL,
                HandJointKind.RING_METACARPAL,
                HandJointKind.LITTLE_METACARPAL,
            ).mapNotNull { joints[it]?.positionM }
        if (metacarpals.size < 3) return null
        var sum = Vec3.ZERO
        for (point in metacarpals) sum += point
        return sum / metacarpals.size.toFloat()
    }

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

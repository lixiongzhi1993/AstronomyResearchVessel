package com.spacetraveler.companion

import com.spacetraveler.avatar.HandFrame
import com.spacetraveler.avatar.HandJointKind
import com.spacetraveler.avatar.HandSide
import com.spacetraveler.avatar.gesture.FingerPose
import com.spacetraveler.avatar.gesture.HandGesture
import com.spacetraveler.avatar.gesture.HandGestureClassifier
import com.spacetraveler.math.Vec3
import kotlin.math.cos
import kotlin.math.sin

/**
 * 蜂鸟认得的**玩家手势**（需求 2026-12-11「过来」那一条）。
 *
 * | 手势 | 蜂鸟做什么 |
 * | --- | --- |
 * | [PALM_UP] 或 [BACK_UP] 摊平手 | 落在朝上的一面，手移动它就跟着移动 |
 * | [INDEX_POINT] 握拳伸出食指 | 绕食指尖飞 |
 *
 * 只处理落手和绕指，不含时序：多帧确认 / 抖动过滤 / 20 s 上限都在
 * `adapter/CompanionSystem` 的时间线里（本文件是纯函数，JVM 全测）。
 */
enum class CompanionHandKind {
    /** 摊开手掌向上：五个手指伸直，掌心朝上。 */
    PALM_UP,
    BACK_UP,

    /** 握拳伸出食指：食指伸直、中指 / 无名指 / 小指蜷缩（拇指不管）。 */
    INDEX_POINT,
}

/**
 * 一帧可用的手势目标（米，**内容空间** —— 与蜂鸟实体同一个坐标系）。
 *
 * @param kind 哪种手势
 * @param pointM 落点：`PALM_UP` = 掌心；`INDEX_POINT` = 食指尖
 * @param normalM 掌心法线（单位向量，朝手掌外侧）；`INDEX_POINT` 时为 [Vec3.ZERO]
 * @param fingerDirM 食指尖方向（单位向量）；取不到时为 `null`
 */
data class CompanionHandTarget(
    val kind: CompanionHandKind,
    val pointM: Vec3,
    val normalM: Vec3,
    val fingerDirM: Vec3?,
)

/**
 * 26 关节 → 蜂鸟手势的**纯函数**（零 SDK、零时序）。
 *
 * ## 为什么复用 `HandGestureClassifier`
 *
 * 手指"伸直 / 蜷缩"的阈值是同一套产品口径（不同手大小都成立），舱内抓握 / 手枪指向
 * 已在用。这里再写一遍阈值，下一次调参就会两处不一致（BUG-0302 / BUG-0305 的教训）：
 * 所以食指指向直接读分类器的 [com.spacetraveler.avatar.gesture.HandGestureEvidence]，
 * 只有"掌心朝向"是蜂鸟独有的判据（`HandGesture` 里没有这一条）。
 *
 * ## 掌心法线怎么求（顺序别换）
 *
 * 1. `along` = 手腕 → 中指近节（手指朝前的方向）；
 * 2. `thumbSide` = 拇指掌骨相对手腕、**去掉 along 分量**后的方向（横穿掌心的方向）；
 * 3. `n = along × thumbSide`，再按**左右手镜像**取反：右手取 `n`、左手取 `-n`。
 *
 * 第 3 步的符号是几何推出来的，不是试出来的：右手掌心朝上、手指朝前时拇指指向身体左侧，
 * 于是 `along × thumbSide` 指向天花板；左手同姿势时拇指在另一侧，同一叉积翻向地面。
 * 换手必须翻号，否则"左手掌心向上"会被判成掌心向下。
 */
object CompanionHandGesture {

    /** 掌心朝上的判据：`dot(掌心法线, +Y) ≥ 0.55`（≈ 偏离竖直 56.6° 以内）。 */
    const val PALM_UP_MIN_DOT: Float = 0.55f

    /** 落点相对掌心上移多少（米）：鸟根在身体底面，0.01 m 让它"站在手掌上"而不是陷进去。 */
    const val PALM_LAND_UP_M: Float = 0.01f

    /** 绕指半径（米）：0.12 m 在 13 cm 的鸟与手指之间，既绕得开又不飞远。 */
    const val FINGER_ORBIT_RADIUS_M: Float = 0.12f

    /** 绕指高度（米，相对食指尖）：略高于指尖，鸟的喙朝下看手指。 */
    const val FINGER_ORBIT_HEIGHT_M: Float = 0.04f

    /** 绕指角速度（弧度/秒）：1.2 rad/s ≈ 5.2 s 一圈，看得清又不会晕。 */
    const val FINGER_ORBIT_RATE_RAD_PER_S: Float = 1.2f

    /** 求方向向量时可接受的最小长度（米）：低于它视为关节退化。 */
    private const val MIN_DIRECTION_M: Float = 1e-4f

    /**
     * 识别一帧手势。
     *
     * @param frame 一只手的关节数据（**内容空间**；判定只用相对几何，换空间不影响结果）
     * @return 可用的手势目标；没有手 / 追踪未建立 / 手形不成立时为 `null`
     */
    fun classify(frame: HandFrame?): CompanionHandTarget? {
        if (frame == null || !frame.isTracked) return null
        val evidence = HandGestureClassifier.classify(frame)
        val palmM = evidence.palmM ?: return null

        // 五指伸直且手掌近水平，手背和掌心都能承接蜂鸟。
        if (evidence.gesture == HandGesture.OPEN_PALM) {
            val normal = palmarNormalM(frame) ?: return null
            if (kotlin.math.abs(normal.y) >= PALM_UP_MIN_DOT) {
                return CompanionHandTarget(
                    kind = if (normal.y > 0f) CompanionHandKind.PALM_UP else CompanionHandKind.BACK_UP,
                    pointM = palmM,
                    normalM = normal,
                    fingerDirM = evidence.indexDirection,
                )
            }
            return null
        }

        // 握拳伸出食指：不要求拇指状态（真机握拳时拇指常伸开，见 BUG-0305）
        val indexExtended = evidence.indexPose == FingerPose.EXTENDED
        val othersCurled =
            evidence.middlePose == FingerPose.CURLED &&
                evidence.ringPose == FingerPose.CURLED &&
                evidence.littlePose == FingerPose.CURLED
        if (indexExtended && othersCurled) {
            val tip = evidence.indexTipM ?: return null
            return CompanionHandTarget(
                kind = CompanionHandKind.INDEX_POINT,
                pointM = tip,
                normalM = Vec3.ZERO,
                fingerDirM = evidence.indexDirection,
            )
        }
        return null
    }

    /**
     * 掌心法线（单位向量，朝手掌**外侧**；即"掌心朝上"时指向 +Y）。
     *
     * 求法见类注释；缺 `WRIST` / 中指近节 / 拇指掌骨，或三者退化共线时返回 `null`
     * （不拿猜测补：错的法线会让鸟落到手背上）。
     *
     * @param frame 一只手的关节数据
     * @return 单位法线；无法可信求得时为 `null`
     */
    fun palmarNormalM(frame: HandFrame): Vec3? {
        val wrist = frame.joints[HandJointKind.WRIST]?.positionM ?: return null
        val middle = frame.joints[HandJointKind.MIDDLE_PROXIMAL]?.positionM ?: return null
        val thumb = frame.joints[HandJointKind.THUMB_METACARPAL]?.positionM ?: return null
        val along = middle - wrist
        if (along.length() < MIN_DIRECTION_M) return null
        val forward = along.normalized()
        val lateral = thumb - wrist
        // 去掉沿手指方向的分量，只留"横穿掌心"的那一段
        val sideways = lateral - forward * Vec3.dot(lateral, forward)
        if (sideways.length() < MIN_DIRECTION_M) return null
        val raw = Vec3.cross(forward, sideways.normalized())
        if (raw.length() < MIN_DIRECTION_M) return null
        val outward = raw.normalized()
        return if (frame.side == HandSide.RIGHT) outward else outward * -1f
    }

    /**
     * 落在掌心上时的鸟身目标点（米）。
     *
     * @param palmM 掌心（内容空间）
     * @return 鸟根目标点 = 掌心 + 1 cm 上移
     */
    fun landPointM(palmM: Vec3): Vec3 = palmM + Vec3.UP * PALM_LAND_UP_M

    /**
     * 绕食指尖飞时的目标点（米）：以指尖为圆心、水平半径 [FINGER_ORBIT_RADIUS_M] 的圆。
     *
     * @param tipM 食指尖（内容空间）
     * @param angleRadians 当前相位（弧度，由调用方按 [FINGER_ORBIT_RATE_RAD_PER_S] 累加）
     * @return 这一帧的鸟身目标点
     */
    fun orbitPointM(tipM: Vec3, angleRadians: Float): Vec3 =
        Vec3(
            tipM.x + cos(angleRadians) * FINGER_ORBIT_RADIUS_M,
            tipM.y + FINGER_ORBIT_HEIGHT_M,
            tipM.z + sin(angleRadians) * FINGER_ORBIT_RADIUS_M,
        )
}

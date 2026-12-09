package com.spacetraveler.avatar.gesture

import com.spacetraveler.avatar.HandFrame
import com.spacetraveler.avatar.HandJointKind
import com.spacetraveler.avatar.HandJointPose
import com.spacetraveler.avatar.HandSide
import com.spacetraveler.avatar.HandSource
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import kotlin.math.cos
import kotlin.math.sin

/**
 * 由**手势语义反向合成 26 关节**（纯 Kotlin）。
 *
 * ## 为什么需要合成
 *
 * 模拟器没有手部追踪时（或权限没批时），产品的抓握 / 手枪指向在模拟器上**没有任何输入**。
 * 直接写"调试布尔量"能验状态机，却验不到分类器本身（阈值写错了照样显示成功）。
 * 这里生成一帧**形状正确**的关节，再喂给 [HandGestureClassifier]，
 * 于是"合成手势 → 分类 → 交互"整条链路与真手走同一份代码。
 *
 * ## 模型
 *
 * 局部坐标：掌心在原点、手指朝 `−Z`、`+Y` 向上、`+X` 指向右手拇指侧。
 * 手指蜷曲时绕局部 `+X` 向掌心方向弯（角度按屈曲程度插值）；拇指单独建模，
 * 分"伸开 / 并拢 / 捏合"三种落点。整只手再平移到调用方给的位置。
 *
 * 生成的是**几何**，不是动画：没有时间、没有速度，只保证分类器判据成立。
 */
object HandGestureSynthesis {

    /** 手指关节分段长度（米）：近节 / 中间节 / 远节 / 指尖段。 */
    private const val PROXIMAL_M = 0.045f
    private const val INTERMEDIATE_M = 0.030f
    private const val DISTAL_M = 0.024f
    private const val TIP_M = 0.014f

    /** 手指蜷曲时的总弯曲角（度）：近节到中间节的转角。 */
    private const val CURL_PROXIMAL_DEGREES = 100f

    /** 手指蜷曲时远节再弯的角度（度）：与近节转角相加得到远节方向。 */
    private const val CURL_DISTAL_DEGREES = 90f

    /**
     * 合成一只手。
     *
     * @param gesture 想表达的手势
     * @param palmM 掌心在 Stage 坐标里的位置（米）；默认放在脸前右侧
     * @param side 左手 / 右手（左手沿 X 镜像）
     * @param aimPitchDegrees 整只手绕掌心 X 轴向下俯的角度（度）。0 = 手指朝水平正前方；
     *   手枪指向取证时用 35°，让食指射线真的打到地面（水平射线与地面平行，永远求交不到）
     * @return 26 关节齐全的 [HandFrame]（来源 [HandSource.INJECTED]，分类器接受）
     */
    fun frame(
        gesture: HandGesture,
        palmM: Vec3 = DEFAULT_PALM_M,
        side: HandSide = HandSide.RIGHT,
        aimPitchDegrees: Float = 0f,
    ): HandFrame {
        val mirror = if (side == HandSide.LEFT) -1f else 1f
        val pitch = Math.toRadians(aimPitchDegrees.toDouble())
        val cosPitch = cos(pitch).toFloat()
        val sinPitch = sin(pitch).toFloat()
        val joints = LinkedHashMap<HandJointKind, HandJointPose>(26)
        fun put(kind: HandJointKind, x: Float, y: Float, z: Float) {
            // 绕掌心 +X 轴俯仰：手指朝 −Z 时，正角度让指尖落到掌心下方。
            val pitchedY = y * cosPitch + z * sinPitch
            val pitchedZ = -y * sinPitch + z * cosPitch
            joints[kind] =
                HandJointPose(
                    positionM = Vec3(palmM.x + x * mirror, palmM.y + pitchedY, palmM.z + pitchedZ),
                    rotation = FlightQuat.IDENTITY,
                )
        }

        put(HandJointKind.PALM, 0f, 0f, 0f)
        put(HandJointKind.WRIST, 0f, 0f, 0.040f)
        put(HandJointKind.THUMB_METACARPAL, 0.035f, 0f, -0.015f)
        put(HandJointKind.INDEX_METACARPAL, 0.028f, 0f, -0.050f)
        put(HandJointKind.MIDDLE_METACARPAL, 0.008f, 0f, -0.050f)
        put(HandJointKind.RING_METACARPAL, -0.012f, 0f, -0.050f)
        put(HandJointKind.LITTLE_METACARPAL, -0.030f, 0f, -0.050f)

        // 食指：握拳与"无手势"收拢；张掌 / 手枪 / 剑指 / 捏合都伸直（捏合时伸直才够得到拇指尖）
        val indexCurl = if (gesture == HandGesture.FIST || gesture == HandGesture.NONE) 1f else 0f
        // 中指：剑指必须与食指一起伸直并被判"并拢"；张掌 / 捏合同样伸直
        val middleCurl =
            if (gesture == HandGesture.OPEN_PALM || gesture == HandGesture.PINCH ||
                gesture == HandGesture.SWORD
            ) {
                0f
            } else {
                1f
            }
        // 无名指 / 小指：剑指要蜷起（或折向掌心），张掌 / 捏合才伸直
        val curlOfOther = if (gesture == HandGesture.OPEN_PALM || gesture == HandGesture.PINCH) 0f else 1f

        putFinger(::put, HandJointKind.INDEX_METACARPAL, 0.028f, indexCurl)
        putFinger(::put, HandJointKind.MIDDLE_METACARPAL, 0.008f, middleCurl)
        putFinger(::put, HandJointKind.RING_METACARPAL, -0.012f, curlOfOther)
        putFinger(::put, HandJointKind.LITTLE_METACARPAL, -0.030f, curlOfOther)

        when (gesture) {
            HandGesture.GUN_AIM, HandGesture.OPEN_PALM ->
                putThumb(::put, ThumbShape.EXTENDED)
            HandGesture.GUN_CONFIRM, HandGesture.FIST, HandGesture.SWORD ->
                putThumb(::put, ThumbShape.FOLDED)
            HandGesture.PINCH ->
                putThumb(::put, ThumbShape.PINCH)
            HandGesture.NONE ->
                putThumb(::put, ThumbShape.EXTENDED)
        }

        return HandFrame(
            side = side,
            joints = joints,
            source = HandSource.INJECTED,
            gripAmount = if (gesture == HandGesture.FIST) 1f else 0f,
        )
    }

    /**
     * 把一根手指的四节写进关节表。
     *
     * @param put 写关节的闭包（已带平移与左右镜像）
     * @param metacarpal 该指的掌骨关节（只有 x / z 用来定起点）
     * @param baseX 该指在掌心局部坐标里的横向位置（米）
     * @param curl 屈曲程度（0 = 伸直，1 = 握紧）
     */
    private fun putFinger(
        put: (HandJointKind, Float, Float, Float) -> Unit,
        metacarpal: HandJointKind,
        baseX: Float,
        curl: Float,
    ) {
        val baseZ = -0.060f
        val theta1 = Math.toRadians((CURL_PROXIMAL_DEGREES * curl).toDouble())
        val theta2 = Math.toRadians((CURL_DISTAL_DEGREES * curl).toDouble())
        val direction1 = Vec3(0f, sin(theta1).toFloat(), -cos(theta1).toFloat())
        val direction2 = Vec3(0f, sin(theta1 + theta2).toFloat(), -cos(theta1 + theta2).toFloat())
        val base = Vec3(baseX, 0f, baseZ)
        val proximal = base + Vec3(0f, 0f, -PROXIMAL_M)
        val intermediate = proximal + direction1 * INTERMEDIATE_M
        val distal = intermediate + direction2 * DISTAL_M
        val tip = distal + direction2 * TIP_M
        // 掌骨是起点后方 1 cm，沿用传入的关节名方便读
        put(metacarpal, baseX, 0f, baseZ + 0.010f)
        val prefix =
            when (metacarpal) {
                HandJointKind.INDEX_METACARPAL -> "INDEX"
                HandJointKind.MIDDLE_METACARPAL -> "MIDDLE"
                HandJointKind.RING_METACARPAL -> "RING"
                else -> "LITTLE"
            }
        put(joint(prefix, "PROXIMAL"), proximal.x, proximal.y, proximal.z)
        put(joint(prefix, "INTERMEDIATE"), intermediate.x, intermediate.y, intermediate.z)
        put(joint(prefix, "DISTAL"), distal.x, distal.y, distal.z)
        put(joint(prefix, "TIP"), tip.x, tip.y, tip.z)
    }

    /** 拇指的三种落点。 */
    private enum class ThumbShape {
        EXTENDED,
        FOLDED,
        PINCH,
    }

    /** 写拇指的三节（没有中间节）。 */
    private fun putThumb(
        put: (HandJointKind, Float, Float, Float) -> Unit,
        shape: ThumbShape,
    ) {
        val points =
            when (shape) {
                ThumbShape.EXTENDED ->
                    listOf(
                        Triple(0.052f, 0.010f, -0.030f),
                        Triple(0.065f, 0.030f, -0.040f),
                        Triple(0.070f, 0.052f, -0.045f),
                    )
                ThumbShape.FOLDED ->
                    listOf(
                        Triple(0.050f, 0.005f, -0.040f),
                        Triple(0.040f, 0.000f, -0.075f),
                        Triple(0.045f, 0.008f, -0.100f),
                    )
                ThumbShape.PINCH ->
                    listOf(
                        Triple(0.052f, 0.005f, -0.040f),
                        Triple(0.042f, 0.000f, -0.100f),
                        Triple(0.032f, 0.000f, -0.170f),
                    )
            }
        put(HandJointKind.THUMB_PROXIMAL, points[0].first, points[0].second, points[0].third)
        put(HandJointKind.THUMB_DISTAL, points[1].first, points[1].second, points[1].third)
        put(HandJointKind.THUMB_TIP, points[2].first, points[2].second, points[2].third)
    }

    /** 按前缀拼关节名（避免写四段重复的 when）。 */
    private fun joint(prefix: String, part: String): HandJointKind =
        when ("${prefix}_$part") {
            "INDEX_PROXIMAL" -> HandJointKind.INDEX_PROXIMAL
            "INDEX_INTERMEDIATE" -> HandJointKind.INDEX_INTERMEDIATE
            "INDEX_DISTAL" -> HandJointKind.INDEX_DISTAL
            "INDEX_TIP" -> HandJointKind.INDEX_TIP
            "MIDDLE_PROXIMAL" -> HandJointKind.MIDDLE_PROXIMAL
            "MIDDLE_INTERMEDIATE" -> HandJointKind.MIDDLE_INTERMEDIATE
            "MIDDLE_DISTAL" -> HandJointKind.MIDDLE_DISTAL
            "MIDDLE_TIP" -> HandJointKind.MIDDLE_TIP
            "RING_PROXIMAL" -> HandJointKind.RING_PROXIMAL
            "RING_INTERMEDIATE" -> HandJointKind.RING_INTERMEDIATE
            "RING_DISTAL" -> HandJointKind.RING_DISTAL
            "RING_TIP" -> HandJointKind.RING_TIP
            "LITTLE_PROXIMAL" -> HandJointKind.LITTLE_PROXIMAL
            "LITTLE_INTERMEDIATE" -> HandJointKind.LITTLE_INTERMEDIATE
            "LITTLE_DISTAL" -> HandJointKind.LITTLE_DISTAL
            "LITTLE_TIP" -> HandJointKind.LITTLE_TIP
            else -> error("未知手指关节 $prefix/$part")
        }

    /** 默认摆位：脸前右侧 0.35 m、略低于眼（米，Stage 坐标）。 */
    val DEFAULT_PALM_M: Vec3 = Vec3(0.22f, 1.25f, -0.38f)
}

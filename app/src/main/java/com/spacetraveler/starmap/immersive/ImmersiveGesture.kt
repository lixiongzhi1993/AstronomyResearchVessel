package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3
import kotlin.math.abs

/**
 * 沉浸星图的**手柄手势 → 平移 / 缩放**纯函数（需求第 1–3 条）。
 *
 * ## 与旧星图手势的关键差别
 *
 * | 项 | 旧星图（`StarMapGesture`） | 沉浸星图（本类） |
 * | --- | --- | --- |
 * | 旋转 | 单手握持转手腕 = 转星图 | **不支持**（需求第 1 条） |
 * | 平移 | 手的位移 → 焦点反向让位 | 手的位移 → **内容跟着手走** |
 * | 双手 | 间距倍率 → 视半径 | 间距倍率 → **结构 / 星图的显示半径** |
 * | 挤压 | 无 | 额外输出**双手间距变化量**，供"挤压进程"累加 |
 *
 * 手势只产出"位移 / 倍率 / 间距变化"，**不判断**它作用在选中结构还是整张星图上：
 * 那是适配层射线命中的结果（抓住结构 = 拖结构，抓空白 = 拖整图）。
 *
 * ## 为什么保留"抓取数变化那一帧不产生增量"
 *
 * 捏上 / 松开的那一帧，手的位置可能从桌面跳到胸前，位移是噪声而不是意图。
 * 旧星图已经踩过这个坑（第一版一捏上星图就瞬移一次），这里沿用同一道闸。
 *
 * @param gripHeld 握持键是否按住（只有按住才拖，与中央球抓取同一条语义）
 * @param positionM 手的位置（米，与星图同一套坐标）
 */
data class ImmersiveHand(
    val gripHeld: Boolean,
    val positionM: Vec3,
    /** 手柄可从立方体外指入，徒手只允许近场起握。 */
    val forward: Vec3? = null,
)

/**
 * 某一帧的双手输入。
 *
 * `null` 表示平台没给那只手（模拟器常常只有右手）。
 *
 * @param left 左手
 * @param right 右手
 */
data class ImmersiveGestureInput(
    val left: ImmersiveHand? = null,
    val right: ImmersiveHand? = null,
) {

    internal val mask: Int
        get() = (if (left?.gripHeld == true) 1 else 0) or (if (right?.gripHeld == true) 2 else 0)

    internal val spanM: Double
        get() = if (mask == 3) left!!.positionM.distanceTo(right!!.positionM).toDouble() else 0.0

    /** 按住握持键的手数（0 / 1 / 2）。 */
    val grippingHands: Int
        get() = (if (left?.gripHeld == true) 1 else 0) + (if (right?.gripHeld == true) 1 else 0)
}

/**
 * 一帧的手势增量。
 *
 * @param panM 内容位移（米，**已经取好符号**：物体跟着手走，直接加在结构 / 平移量上）
 * @param scaleFactor 半径倍率；`> 1` = 放大，`< 1` = 缩小
 * @param spanDeltaM 双手间距变化（米，负 = 向内挤）；单手柄恒为 0
 * @param source 来源（单手 / 双手）
 */
data class ImmersiveGestureDelta(
    val panM: Vec3,
    val scaleFactor: Double,
    val spanDeltaM: Double,
    val source: ImmersiveGestureSource,
) {

    /** 这一帧是否有实际动作。 */
    val isActive: Boolean
        get() = panM.lengthSquared() > 0f ||
            scaleFactor != 1.0 ||
            abs(spanDeltaM) > 0.0
}

/** 手势来源（日志 / 读数用）。 */
enum class ImmersiveGestureSource {

    /** 单手握持：只平移。 */
    SINGLE_HAND,

    /** 双手握持：中点平移 + 间距缩放 / 挤压。 */
    TWO_HANDS,
}

/**
 * 沉浸星图的手势解算器（零 SDK 依赖，可 JVM 测）。
 *
 * 接收内容空间下的握拳点或手柄握持点，模拟器可注入调试手。
 */
object ImmersiveGesture {

    /**
     * 平移死区（米）：0.5 mm。
     *
     * 手柄位姿本身有毫米级噪声；不设死区时星图静止也会慢慢漂走。
     * 0.5 mm 远小于"玩家故意拖 1 cm"的意图，不影响手感。
     */
    const val PAN_DEAD_ZONE_M: Float = 0.0005f

    /**
     * 双手间距的倍率死区（比例）。
     *
     * 1%：轻微的手抖不改半径；挤压进程要的是 10 cm 量级，不会被它吃掉。
     */
    const val SCALE_DEAD_ZONE_RATIO: Double = 0.01

    /**
     * 单帧倍率夹紧范围。
     *
     * 0.5–2.0：一只手刚松开、间距从 0.6 m 掉到 0.05 m 时倍率会爆掉，
     * 不夹紧就是"一帧从星系跳到行星系"。
     */
    const val MIN_SCALE_FACTOR_PER_FRAME: Double = 0.5

    /** 见 [MIN_SCALE_FACTOR_PER_FRAME]。 */
    const val MAX_SCALE_FACTOR_PER_FRAME: Double = 2.0

    /** 双手间距下限（米）：低于它缩放倍率没有意义（除零 / 噪声放大）。 */
    const val MIN_TWO_HAND_SPAN_M: Double = 0.08

    /**
     * 解算一帧的手势。
     *
     * @param previous 上一帧输入；`null` = 上一帧没抓住任何东西（本帧只建立基准）
     * @param current 本帧输入
     * @return 增量；没有可用增量时返回 `null`
     */
    fun resolve(
        previous: ImmersiveGestureInput?,
        current: ImmersiveGestureInput,
    ): ImmersiveGestureDelta? {
        if (previous == null) return null
        return resolve(previous, current, previous.spanM)
    }

    /** 平移和间距的死区独立，允许两条轴分别使用最后一次实际输出的基准。 */
    internal fun resolve(
        previous: ImmersiveGestureInput,
        current: ImmersiveGestureInput,
        beforeSpan: Double,
    ): ImmersiveGestureDelta? {
        if (current.mask == 0 || current.mask != previous.mask) return null
        return if (current.mask == 3) {
            twoHandDelta(previous, current, beforeSpan)
        } else {
            singleHandDelta(previous, current)
        }
    }

    private fun singleHandDelta(
        previous: ImmersiveGestureInput,
        current: ImmersiveGestureInput,
    ): ImmersiveGestureDelta? {
        val move = if (current.right?.gripHeld == true) {
            deadZoned(current.right.positionM - (previous.right ?: return null).positionM)
        } else {
            deadZoned((current.left ?: return null).positionM - (previous.left ?: return null).positionM)
        }
        if (move.lengthSquared() == 0f) return null
        return ImmersiveGestureDelta(
            panM = move,
            scaleFactor = 1.0,
            spanDeltaM = 0.0,
            source = ImmersiveGestureSource.SINGLE_HAND,
        )
    }

    private fun twoHandDelta(
        previous: ImmersiveGestureInput,
        current: ImmersiveGestureInput,
        beforeSpan: Double,
    ): ImmersiveGestureDelta? {
        val beforeLeft = previous.left ?: return null
        val beforeRight = previous.right ?: return null
        val nowLeft = current.left ?: return null
        val nowRight = current.right ?: return null

        val beforeMid = (beforeLeft.positionM + beforeRight.positionM) * 0.5f
        val nowMid = (nowLeft.positionM + nowRight.positionM) * 0.5f
        val move = deadZoned(nowMid - beforeMid)

        val nowSpan = (nowRight.positionM - nowLeft.positionM).length().toDouble()
        if (!nowSpan.isFinite() || !beforeSpan.isFinite()) return null
        val spanDelta = nowSpan - beforeSpan
        val scale = if (beforeSpan < MIN_TWO_HAND_SPAN_M || nowSpan < MIN_TWO_HAND_SPAN_M) {
            1.0
        } else {
            val ratio = nowSpan / beforeSpan
            if (abs(ratio - 1.0) < SCALE_DEAD_ZONE_RATIO) {
                1.0
            } else {
                ratio.coerceIn(MIN_SCALE_FACTOR_PER_FRAME, MAX_SCALE_FACTOR_PER_FRAME)
            }
        }
        if (move.lengthSquared() == 0f && scale == 1.0) return null
        return ImmersiveGestureDelta(
            panM = move,
            scaleFactor = scale,
            spanDeltaM = spanDelta,
            source = ImmersiveGestureSource.TWO_HANDS,
        )
    }

    /** 位移小于死区时返回零向量。 */
    private fun deadZoned(delta: Vec3): Vec3 =
        if (!delta.lengthSquared().isFinite() || delta.lengthSquared() < PAN_DEAD_ZONE_M * PAN_DEAD_ZONE_M) Vec3.ZERO else delta
}

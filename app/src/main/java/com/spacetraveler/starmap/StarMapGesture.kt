package com.spacetraveler.starmap

import com.spacetraveler.math.Vec3
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * 一只手的抓取姿态（**Stage 坐标**，米）。
 *
 * 刻意不直接用 SDK 的手柄类型：手势判定要在 JVM 上可测（`modular-decoupling.mdc` 的
 * "输入来源与命中判定拆开"）。真机由 `ControllerRaySource` 填，模拟器没有握持事件，
 * 由调试通道注入等效状态。
 *
 * @param gripHeld 握持键是否按住。**只有按住才拖**（与中央球抓取同一条语义，BUG-0022）
 * @param positionM 手的位置（Stage 米）
 * @param forward 手的前向（单位向量，Stage 坐标）
 * @param up 手的上方向（单位向量，Stage 坐标）。与 [forward] 正交，用来算手腕扭转
 */
data class StarMapHand(
    val gripHeld: Boolean,
    val positionM: Vec3,
    val forward: Vec3,
    val up: Vec3,
)

/**
 * 某一帧的双手输入 + 星图当前朝向。
 *
 * @param yawRadians 星图内容偏航（用来把 Stage 位移投影到画面右 / 上 / 前）
 * @param pitchRadians 星图内容俯仰
 * @param left 左手；`null` = 平台没给（模拟器恒为 `null`，KB C15）
 * @param right 右手；`null` = 平台没给
 */
data class StarMapGestureInput(
    val yawRadians: Double,
    val pitchRadians: Double,
    val left: StarMapHand? = null,
    val right: StarMapHand? = null,
) {

    /** 按住握持的手数（0 / 1 / 2）。 */
    val grippingHands: Int
        get() = (if (left?.gripHeld == true) 1 else 0) + (if (right?.gripHeld == true) 1 else 0)
}

/** 这一次手势的来源（日志 / 读数用）。 */
enum class StarMapGestureSource {

    /** 没有手势。 */
    NONE,

    /** 单手握持：拖拽平移（位置变化）+ 扭转旋转（朝向变化）。 */
    SINGLE_HAND,

    /** 双手握持：中点位移平移 + 双手间距缩放 + 平均朝向旋转。 */
    TWO_HANDS,
}

/**
 * 一帧的手势增量（已换算成 [StarMapControls] 认识的量）。
 *
 * @param rightM 画面右方向拖拽（米，正 = 内容往右走 ⇒ 焦点往左让）
 * @param upM 画面上方向拖拽（米）
 * @param forwardM 画面里方向拖拽（米，正 = 往里）
 * @param yawRadians 绕焦点的方位增量（弧度）
 * @param pitchRadians 俯仰增量（弧度）
 * @param zoomFactor 视半径倍率；`> 1` = 拉开放大（视半径 ÷ 它）
 * @param source 来源
 */
data class StarMapGestureDelta(
    val rightM: Double,
    val upM: Double,
    val forwardM: Double,
    val yawRadians: Double,
    val pitchRadians: Double,
    val zoomFactor: Double,
    val source: StarMapGestureSource,
) {

    /** 这一帧是否有任何实际动作（没有就不必打断程序驱动的动画）。 */
    val isActive: Boolean
        get() = rightM != 0.0 || upM != 0.0 || forwardM != 0.0 ||
            yawRadians != 0.0 || pitchRadians != 0.0 || zoomFactor != 1.0
}

/**
 * **手柄手势 → 星图操作**的纯函数（零 SDK 依赖，可 JVM 测）。
 *
 * ## 语义：星图是一个可以抓住的三维物体
 *
 * | 手势 | 动作 |
 * | --- | --- |
 * | 单手握持 + 移动手 | 拖拽平移（物体跟着手走） |
 * | 单手握持 + 转手腕 | 绕焦点旋转 |
 * | 双手握持 + 拉近 / 推开 | 缩放（拉开放大、内压缩小） |
 * | 双手握持 + 移动 | 按双手中点平移 |
 *
 * 这条语义与需求原文一致："整体上是星图模拟一个可以任意拖拽平移/旋转/缩放的3维物体的操作"。
 * 程序驱动的联动动画（[StarMapMotion]）走的是同一条通道 —— 只是"手"换成了时间曲线。
 *
 * ## 为什么位移要投影到画面轴
 *
 * 手的位移是 Stage 坐标，而 [StarMapControls.pan] 要的是"画面右 / 上 / 里"。
 * 星图内容被 `yawPitch(偏航, 俯仰)` 转过，所以 Stage 位移必须先投到这三个轴上，
 * 否则把星图转 90° 之后"往右拖"会变成"往里推"。
 *
 * ## 符号口径
 *
 * 物体跟着手走：手往右移 ⇒ 内容往右移 ⇒ 焦点往左让 ⇒ 传给 `pan` 的是**负值**。
 * 手腕向右拧 ⇒ 内容向右转。绕焦点的 `orbited` 是"相机绕焦点转"，
 * 内容看起来反向转，所以这里也取**负号**。这条在真机上没有实测（模拟器不给握持事件），
 * 方向反了只需改 [ROTATION_SIGN] 一处。
 */
object StarMapGesture {

    /**
     * 手腕扭转的最小角增量（弧度）。0.015 rad ≈ 0.86°。
     *
     * 低于它视为抖动：手柄位姿本身有毫米级噪声，不设死区会让星图静止时慢慢自转。
     */
    const val ROTATION_DEAD_ZONE_RADIANS: Double = 0.015

    /**
     * 单帧缩放倍率的夹紧范围。
     *
     * 0.5–2.0 倍/帧：一只手刚松开、间距从 0.6 m 掉到 0.05 m 时倍率会爆掉，
     * 不夹紧就是"一帧从星团跳到行星系"。
     */
    const val MIN_ZOOM_FACTOR_PER_FRAME: Double = 0.5

    /** 见 [MIN_ZOOM_FACTOR_PER_FRAME]。 */
    const val MAX_ZOOM_FACTOR_PER_FRAME: Double = 2.0

    /**
     * 双手间距的下限（米）。低于它缩放倍率没有意义（除零 / 噪声放大）。
     */
    const val MIN_TWO_HAND_SPAN_M: Double = 0.08

    /**
     * 旋转方向的符号（见类注释的"符号口径"）。
     *
     * 真机实测后如果"手往右拧、星图往左转"，把它改成 `+1.0` 即可，不必改调用方。
     */
    const val ROTATION_SIGN: Double = -1.0

    /**
     * 算一帧的手势增量。
     *
     * @param previous 上一帧的输入；`null` = 上一帧没抓住任何东西（本帧只记录起点，不产生增量）
     * @param current 本帧的输入
     * @return 增量；没有可用的手 / 没有动作 / 上一帧不在抓取状态时返回 `null`
     */
    fun resolve(
        previous: StarMapGestureInput?,
        current: StarMapGestureInput,
    ): StarMapGestureDelta? {
        if (previous == null) return null
        val previousGripping = previous.grippingHands
        val currentGripping = current.grippingHands
        // 抓取数变化的那一帧不做动作：这一帧的"位移"是刚好捏上 / 松开造成的位置跳变
        if (previousGripping == 0 || previousGripping != currentGripping) return null
        return if (currentGripping == 2) {
            twoHandDelta(previous, current)
        } else {
            singleHandDelta(previous, current)
        }
    }

    private fun singleHandDelta(
        previous: StarMapGestureInput,
        current: StarMapGestureInput,
    ): StarMapGestureDelta? {
        // 双手缺一只时，按"仍按住的那只"算（模拟器永远只有右手）
        val hand = when {
            current.right?.gripHeld == true && previous.right != null -> current.right to previous.right
            current.left?.gripHeld == true && previous.left != null -> current.left to previous.left
            else -> null
        } ?: return null
        val (nowHand, beforeHand) = hand
        val move = nowHand.positionM - beforeHand.positionM
        val axes = ScreenAxes.of(current.yawRadians, current.pitchRadians)
        val right = Vec3.dot(move, axes.right)
        val up = Vec3.dot(move, axes.up)
        val forward = -Vec3.dot(move, axes.forwardOut)
        val rawYaw = wristYaw(nowHand.forward, axes) - wristYaw(beforeHand.forward, axes)
        val rawPitch = wristPitch(nowHand.forward, axes) - wristPitch(beforeHand.forward, axes)
        // 死区各判各的：一个轴在抖不该把另一个轴的有效旋转一起丢掉
        val yaw = if (abs(rawYaw) < ROTATION_DEAD_ZONE_RADIANS) 0.0 else rawYaw
        val pitch = if (abs(rawPitch) < ROTATION_DEAD_ZONE_RADIANS) 0.0 else rawPitch
        return deltaOf(right, up, forward, yaw, pitch, 1.0, StarMapGestureSource.SINGLE_HAND)
    }

    private fun twoHandDelta(
        previous: StarMapGestureInput,
        current: StarMapGestureInput,
    ): StarMapGestureDelta? {
        val beforeLeft = previous.left ?: return null
        val beforeRight = previous.right ?: return null
        val nowLeft = current.left ?: return null
        val nowRight = current.right ?: return null
        val beforeMid = (beforeLeft.positionM + beforeRight.positionM) * 0.5f
        val nowMid = (nowLeft.positionM + nowRight.positionM) * 0.5f
        val move = nowMid - beforeMid
        val axes = ScreenAxes.of(current.yawRadians, current.pitchRadians)
        val right = Vec3.dot(move, axes.right)
        val up = Vec3.dot(move, axes.up)
        val forward = -Vec3.dot(move, axes.forwardOut)
        val beforeSpan = (beforeRight.positionM - beforeLeft.positionM).length()
        val nowSpan = (nowRight.positionM - nowLeft.positionM).length()
        val zoom = if (beforeSpan < MIN_TWO_HAND_SPAN_M || nowSpan < MIN_TWO_HAND_SPAN_M) {
            1.0
        } else {
            (nowSpan / beforeSpan).toDouble().coerceIn(
                MIN_ZOOM_FACTOR_PER_FRAME,
                MAX_ZOOM_FACTOR_PER_FRAME,
            )
        }
        val yaw =
            wristYaw(nowLeft.forward, axes) + wristYaw(nowRight.forward, axes) -
                wristYaw(beforeLeft.forward, axes) - wristYaw(beforeRight.forward, axes)
        val pitch =
            wristPitch(nowLeft.forward, axes) + wristPitch(nowRight.forward, axes) -
                wristPitch(beforeLeft.forward, axes) - wristPitch(beforeRight.forward, axes)
        val halfYaw = if (abs(yaw * 0.5) < ROTATION_DEAD_ZONE_RADIANS) 0.0 else yaw * 0.5
        val halfPitch = if (abs(pitch * 0.5) < ROTATION_DEAD_ZONE_RADIANS) 0.0 else pitch * 0.5
        return deltaOf(right, up, forward, halfYaw, halfPitch, zoom, StarMapGestureSource.TWO_HANDS)
    }

    private fun deltaOf(
        rightM: Float,
        upM: Float,
        forwardM: Float,
        yawRadians: Double,
        pitchRadians: Double,
        zoomFactor: Double,
        source: StarMapGestureSource,
    ): StarMapGestureDelta = StarMapGestureDelta(
        // 物体跟着手走 ⇒ 焦点反向让位（见类注释的"符号口径"）
        rightM = -rightM.toDouble(),
        upM = -upM.toDouble(),
        forwardM = -forwardM.toDouble(),
        yawRadians = ROTATION_SIGN * yawRadians,
        pitchRadians = ROTATION_SIGN * pitchRadians,
        zoomFactor = zoomFactor,
        source = source,
    )

    /** 手腕在水平面内的朝向角（弧度）：`atan2(右分量, 画面内分量)`。 */
    private fun wristYaw(forward: Vec3, axes: ScreenAxes): Double =
        atan2(Vec3.dot(forward, axes.right).toDouble(), -Vec3.dot(forward, axes.forwardOut).toDouble())

    /** 手腕的俯仰（弧度）：向上为正。 */
    private fun wristPitch(forward: Vec3, axes: ScreenAxes): Double =
        atan2(Vec3.dot(forward, axes.up).toDouble(), -Vec3.dot(forward, axes.forwardOut).toDouble())

    /**
     * 星图内容的三条画面轴（Stage 坐标）。
     *
     * 与沙盘的实体旋转同一套 `yawPitch(偏航, 俯仰)`：`right = R·X`、`up = R·Y`、
     * `forwardOut = R·Z`（朝观察者）。所以"画面里方向"是 `−forwardOut`。
     */
    private data class ScreenAxes(val right: Vec3, val up: Vec3, val forwardOut: Vec3) {

        companion object {

            fun of(yawRadians: Double, pitchRadians: Double): ScreenAxes {
                val yaw = yawRadians
                val pitch = pitchRadians
                // R·(1,0,0)：先绕 Y 转偏航、再绕 X 转俯仰
                val right = Vec3(
                    1f,
                    0f,
                    0f,
                )
                val upBefore = Vec3(0f, 1f, 0f)
                return ScreenAxes(
                    right = rotate(pitch, yaw, right),
                    up = rotate(pitch, yaw, upBefore),
                    forwardOut = rotate(pitch, yaw, Vec3(0f, 0f, 1f)),
                )
            }

            /** 把 [vector] 按 `Rx(pitch)·Ry(yaw)` 转过去（与 `ChartRotation.yawPitch` 同一顺序）。 */
            private fun rotate(pitch: Double, yaw: Double, vector: Vec3): Vec3 {
                val cosYaw = cos(yaw)
                val sinYaw = sin(yaw)
                // 绕 Y：x' = x·cos + z·sin，z' = −x·sin + z·cos
                val x1 = vector.x * cosYaw + vector.z * sinYaw
                val y1 = vector.y
                val z1 = -vector.x * sinYaw + vector.z * cosYaw
                // 绕 X：y'' = y·cos − z·sin，z'' = y·sin + z·cos
                val cosPitch = cos(pitch)
                val sinPitch = sin(pitch)
                val x2 = x1
                val y2 = y1 * cosPitch - z1 * sinPitch
                val z2 = y1 * sinPitch + z1 * cosPitch
                return Vec3(x2.toFloat(), y2.toFloat(), z2.toFloat())
            }
        }
    }
}

package com.spacetraveler.hud

import kotlin.math.abs
import kotlin.math.sign

/**
 * HUD 整组的**朝向模式**（用户 2026-12-03 需求第 3 条）。
 *
 * - [MANUAL]：沿用 2026-11-03 拍板的行为 —— 方位只由中央球拖动 / `hud azimuth` 决定；
 * - [AUTO]：视线偏出整组左右边界超过 1 s 后，整组绕玩家旋转去追随视线，
 *   中心追到正前方即停；中央球**隐藏**且不可抓取。
 *
 * 模式由平板设置页切换并持久化（`settings/HudOrientationSettings.kt`）。
 */
enum class HudOrientationMode {

    /** 手动朝向（中央球是把手）。 */
    MANUAL,

    /** 自动朝向（中心追随视线；中央球不可交互）。 */
    AUTO,
    ;

    /** 日志 / 调试回执用的中文短名。 */
    val label: String
        get() = if (this == MANUAL) "手动" else "自动"
}

/**
 * 整组面板的水平可视范围（度，相对 Stage 正前方）。
 *
 * 用户原话："玩家视线转向视角在 hud 左右边界线角度之内时（即收起和展开 hud 屏幕的
 * 左右各 2 条竖线之间的范围），hud 方位不变"。
 *
 * 所以边界取的是**外侧那条竖线**：槽位方位 ±[HudDeckSpec.AZIMUTH_DEGREES]，
 * 再各加半个面板张角 [HudDeckSpec.PANEL_WIDTH_DEGREES] / 2。
 *
 * @param centerDegrees 整组方位角（度，已折回 `(-180, 180]`）
 * @param halfSpanDegrees 边界到中心的角距（度，恒正）
 */
data class HudDeckSpan(
    val centerDegrees: Float,
    val halfSpanDegrees: Float,
) {

    /** 左边界（度，Stage 约定，负 = 左）。 */
    val leftEdgeDegrees: Float
        get() = wrapDegrees(centerDegrees - halfSpanDegrees)

    /** 右边界（度）。 */
    val rightEdgeDegrees: Float
        get() = wrapDegrees(centerDegrees + halfSpanDegrees)
}

/** 边界到整组中心的角距：槽位偏角 + 半个面板张角（度）。 */
val HUD_DECK_HALF_SPAN_DEGREES: Float
    get() = HudDeckSpec.AZIMUTH_DEGREES + HudDeckSpec.PANEL_WIDTH_DEGREES / 2f

/**
 * 整组在 [deckAzimuthDegrees] 下的左右边界。
 *
 * @param deckAzimuthDegrees 整组方位角（度）
 */
fun hudDeckSpanDegrees(deckAzimuthDegrees: Float): HudDeckSpan =
    HudDeckSpan(centerDegrees = wrapDegrees(deckAzimuthDegrees), halfSpanDegrees = HUD_DECK_HALF_SPAN_DEGREES)

/**
 * 视线方位是否落在整组左右边界之内。
 *
 * 判据用**折回后的角差**而不是 `left <= gaze <= right`：边界跨 ±180° 时区间会反过来，
 * 直接比较会在玩家转身时判错。
 *
 * @param gazeAzimuthDegrees 视线方位角（度，Stage 约定）
 * @param deckAzimuthDegrees 整组方位角（度）
 */
fun hudGazeInsideDeckSpan(gazeAzimuthDegrees: Float, deckAzimuthDegrees: Float): Boolean =
    abs(wrapDegrees(gazeAzimuthDegrees - deckAzimuthDegrees)) <= HUD_DECK_HALF_SPAN_DEGREES

/**
 * 「视线偏出边界 1 s 后整组追随视线」的状态机（纯逻辑，可 JVM 测）。
 *
 * ## 行为（用户 2026-12-03 原话）
 *
 * - 视线在左右边界之内 ⇒ **方位不变**，计时清零；
 * - 视线偏出边界**超过 [leaveSeconds]**（默认 1 s）⇒ 开始旋转，让整组中心追随视线；
 * - 追到中心落在正前方（角差 ≤ [stopToleranceDegrees]）⇒ 结束跟随；
 *   之后再偏出边界才会重新触发。
 *
 * ## 为什么跟随期间不再看"是否在边界内"
 *
 * 旋转本身会把视线"包"进边界：一进入边界就停，会在离中心还差 44° 时停住，
 * 永远追不到正前方。所以跟随一旦开始，**只有追平才结束**。
 *
 * ## 为什么用固定角速度而不是指数阻尼
 *
 * 用户描述的是"hud 开始旋转……直到追上"，是一个有始有终的动作。
 * 指数阻尼永远差一点，且"什么时候算追平"要靠阈值猜；固定角速度（默认 90°/s）
 * 追平时间 = 角差 / 速度，可解释、可单测，也能在日志里算出"该转几秒"。
 *
 * 线程：只在帧循环里调（与 [HudDeckPortal] 同一约定）。
 *
 * @param leaveSeconds 偏出边界多久才开始追随（秒）
 * @param rotateDegreesPerSecond 追随角速度（度/秒）
 * @param stopToleranceDegrees 追平判据（度）：中心与视线角差小于它就算到位
 */
class HudAutoOrient(
    private val leaveSeconds: Double = DEFAULT_AUTO_ORIENT_LEAVE_SECONDS,
    private val rotateDegreesPerSecond: Float = DEFAULT_AUTO_ORIENT_DEGREES_PER_SECOND,
    private val stopToleranceDegrees: Float = DEFAULT_AUTO_ORIENT_STOP_TOLERANCE_DEGREES,
) {

    /** 当前是否正在追随（日志判读用）。 */
    var following: Boolean = false
        private set

    /** 本段"持续偏出边界"的起始时刻（秒）；`null` = 目前没有在计时。 */
    private var outsideSinceSeconds: Double? = null

    /** 复位（切模式 / 换场景 / 手动拖动时调）。 */
    fun reset() {
        following = false
        outsideSinceSeconds = null
    }

    /**
     * 推进一次。
     *
     * @param gazeAzimuthDegrees 本帧视线方位角（度，Stage 约定）
     * @param deckAzimuthDegrees 本帧整组方位角（度）
     * @param enabled `false` = 手动模式（本方法不产生任何写值）
     * @param nowSeconds 单调时钟（秒）
     * @param deltaSeconds 距上一帧的秒数（旋转步长用；`<= 0` 时只更新计时）
     * @return 本帧应写入的新整组方位角（度，已折回）；`null` = 方位不变
     */
    fun update(
        gazeAzimuthDegrees: Float,
        deckAzimuthDegrees: Float,
        enabled: Boolean,
        nowSeconds: Double,
        deltaSeconds: Float,
    ): Float? {
        if (!enabled) {
            reset()
            return null
        }
        val deltaDegrees = wrapDegrees(gazeAzimuthDegrees - deckAzimuthDegrees)
        if (following) return stepTowards(deckAzimuthDegrees, deltaDegrees, deltaSeconds)
        // 不在追随：先看是否仍在边界内（在 ⇒ 清零计时，方位不变）
        if (abs(deltaDegrees) <= HUD_DECK_HALF_SPAN_DEGREES) {
            outsideSinceSeconds = null
            return null
        }
        val since = outsideSinceSeconds
        if (since == null) {
            outsideSinceSeconds = nowSeconds
            return null
        }
        if (nowSeconds - since < leaveSeconds) return null
        // 超时：本帧开始追随（本帧就转一步，不空等一帧）
        following = true
        return stepTowards(deckAzimuthDegrees, deltaDegrees, deltaSeconds)
    }

    /**
     * 朝视线方向转一步。
     *
     * @param deckAzimuthDegrees 当前整组方位（度）
     * @param deltaDegrees 视线 − 整组（度，已折回）
     * @param deltaSeconds 本帧时长（秒）
     * @return 新方位；已追平则返回 `null` 并结束跟随
     */
    private fun stepTowards(deckAzimuthDegrees: Float, deltaDegrees: Float, deltaSeconds: Float): Float? {
        if (abs(deltaDegrees) <= stopToleranceDegrees) {
            following = false
            outsideSinceSeconds = null
            return null
        }
        if (deltaSeconds <= 0f) return null
        val step = (rotateDegreesPerSecond * deltaSeconds).coerceAtMost(abs(deltaDegrees))
        return wrapDegrees(deckAzimuthDegrees + sign(deltaDegrees) * step)
    }
}

/** 偏出边界多久才开始自动追随（秒）。1 s 是用户原话给的闸门。 */
private const val DEFAULT_AUTO_ORIENT_LEAVE_SECONDS = 1.0

/**
 * 自动追随的角速度（度/秒）。
 *
 * 90°/s ≈ 转 90° 用 1 s：比头动慢（头动可达 300°/s），玩家能看清面板在转，
 * 又不至于"等它转完"太久。可调；不要在别处再写一个数。
 */
private const val DEFAULT_AUTO_ORIENT_DEGREES_PER_SECOND = 90f

/** 追平判据（度）：0.75° 在 1.15 m 处约 1.5 cm，肉眼已是"正前方"。 */
private const val DEFAULT_AUTO_ORIENT_STOP_TOLERANCE_DEGREES = 0.75f

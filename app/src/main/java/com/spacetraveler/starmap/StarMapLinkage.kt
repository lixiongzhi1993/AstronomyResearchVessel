package com.spacetraveler.starmap

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow

/**
 * 联动序列里的一段（词汇表口径：**联动序列** = 最多四段）。
 *
 * 段是有序的、可被跳过的：前置判断不需要缩小就跳过 [ZOOM_OUT]；
 * 目标已经对准就跳过 [PAN]；取景半径没变就跳过 [FRAME]；
 * [LOCK] 没有时长，它只是"圈该变绿了"这件事本身（由宿主在序列结束时执行）。
 */
enum class StarMapLinkageStage(val label: String) {

    /** 焦点不动，视半径扩大到公共父结构的取景半径。 */
    ZOOM_OUT("缩小"),

    /** 焦点移到下一个星图航点，视半径不动。 */
    PAN("平移"),

    /** 视半径调到"该结构刚好占满画面"（跨团时是"飞船标志贴边"）。 */
    FRAME("取景"),

    /** 瞄准圈由黄变绿、目标光点被圈替换。瞬时的状态变化，不是动画。 */
    LOCK("锁定"),
}

/**
 * 星图的一次**程序驱动**平移 / 放大的进行中状态（不可变，每帧换一个新值）。
 *
 * ## 为什么要有它（而不是直接改 `StarMapView`）
 *
 * 需求原文：联动时"星图放大不是瞬间完成，有一个以当前锁定的目标中心点为中心
 * 整个地图逐渐放大的渐变过程，持续几秒"。所以视角变化必须是**时间上的连续量**：
 * 每帧按缓动曲线推进，且推进速度可调 —— 这同时是"让星图有充足时间加载"的手段。
 *
 * 渐变本身模拟的就是玩家手柄操作（[com.spacetraveler.starmap.StarMapGesture]）：
 * 平移量、缩放倍数、旋转增量都可以由"手"给出，也可以由这里给出，
 * 区别只在于一个是实时跟随、一个是按时间曲线走完。
 *
 * ## 视半径为什么用对数插值
 *
 * 视半径跨 12 个数量级（17370 Mpc ↔ 1e-10 Mpc）。线性插值会让"从可观测宇宙到星系团"
 * 的前 99.99% 时间都停在开局那一档、最后几帧突然砸下去。按 `ln` 插值则每一帧的
 * **放大倍率**是常数，玩家看到的是均匀的"持续放大"。
 *
 * @param startView 起步视角（焦点 / 视半径 / 朝向）
 * @param focusToMpc 终点的焦点（Mpc）
 * @param radiusToMpc 终点的视半径（Mpc）
 * @param elapsedSeconds 已经走过的秒数
 * @param durationSeconds 本段总时长（秒）；`<= 0` 表示立即完成
 * @param label 一行中文说明（日志 / 调试读数）：`平移 → 星系群 PGC 1014`
 * @param stage 本段属于联动序列的哪一段（日志与 `starmap status` 用）
 */
data class StarMapMotion(
    val startView: StarMapView,
    val focusToMpc: ChartVector,
    val radiusToMpc: Double,
    val elapsedSeconds: Double,
    val durationSeconds: Double,
    val label: String,
    val stage: StarMapLinkageStage = StarMapLinkageStage.PAN,
) {

    /** 归一化进度（0–1，未缓动）。 */
    val progress: Double
        get() = if (durationSeconds <= 0.0) 1.0 else (elapsedSeconds / durationSeconds).coerceIn(0.0, 1.0)

    /** 是否已经走完（下一帧起由玩家接管）。 */
    val isFinished: Boolean get() = progress >= 1.0

    /** 缓动后的进度（smoothstep：两端速度为 0，中段最快）。 */
    fun eased(): Double = StarMapLinkage.ease(progress)

    /**
     * 本帧应当呈现的视角。
     *
     * 朝向（偏航 / 俯仰）**不动**：联动只平移与放大，不转星图 ——
     * 转视角是玩家的事，程序顺手改掉会让人失去方向感。
     * 所以朝向一律取 [current] 的（玩家可能在动画途中拧过手腕），
     * 只有焦点与视半径来自本段动画。
     *
     * @param current 当前视角（`controls.view`）。只借它的朝向 / 锚点
     */
    fun viewAt(current: StarMapView = startView): StarMapView {
        val t = eased()
        val focus = startView.focusMpc + (focusToMpc - startView.focusMpc) * t
        val radius = StarMapLinkage.interpolateRadius(startView.viewRadiusMpc, radiusToMpc, t)
        return current.copy(focusMpc = focus, viewRadiusMpc = radius)
    }

    /**
     * 终点视角（精确），走完那一帧用它落地。
     *
     * 不能用 [viewAt] 代替：走完时最后一次推进可能停在 97%，`viewAt` 就会把星图
     * 永久留在差一点点的位置（动画已经清掉，没有人再把它补完）。
     *
     * @param current 当前视角（只借它的朝向 / 锚点）
     */
    fun endView(current: StarMapView = startView): StarMapView =
        current.copy(focusMpc = focusToMpc, viewRadiusMpc = radiusToMpc)

    /**
     * 推进一帧。
     *
     * @param deltaSeconds 本帧秒数（调用方已经夹到合理范围，见 [StarMapLinkage.MAX_STEP_SECONDS]）
     * @return 推进后的新状态；`null` = 本帧走完了，调用方应当清掉程序驱动
     */
    fun advance(deltaSeconds: Double): StarMapMotion? {
        if (isFinished) return null
        val step = deltaSeconds.coerceIn(0.0, StarMapLinkage.MAX_STEP_SECONDS)
        val next = elapsedSeconds + step
        if (next >= durationSeconds) return null
        return copy(elapsedSeconds = next)
    }

    /** 一行读数（`starmap status` / 日志）：段名 + 进度 + 目标视半径 + 标签。 */
    fun describe(): String =
        "${stage.label} ${"%.0f".format(progress * 100.0)}% ${durationSeconds}s → " +
            "视半径 ${StarMapScale.formatRadius(radiusToMpc)} · $label"
}

/**
 * 联动的**时间曲线与时长**（纯函数）。
 *
 * 时长由"这段变化有多大"决定，而不是固定值：小幅微调不该拖 5 秒，
 * 跨十几个数量级的大跳跃则必须给足时间（星图要重传网格、玩家也要看清过程）。
 */
object StarMapLinkage {

    /**
     * 平移速度：每走过 1 个视半径用多少秒。
     *
     * 1.4 s/视半径：跳过 1 个视半径（= 半个画面宽）用 1.4 s，是"看得清但不等"的量级；
     * 跳过 2 个视半径（跨半个沙盘）用 2.8 s。
     */
    const val PAN_SECONDS_PER_RADIUS: Double = 1.4

    /** 平移时长下限（秒）：再小的挪动也给一点动画，避免"抖一下"。 */
    const val PAN_MIN_SECONDS: Double = 0.9

    /** 平移时长上限（秒）。 */
    const val PAN_MAX_SECONDS: Double = 3.6

    /**
     * 缩放速度：每跨 1 个数量级（×10 视半径）用多少秒。
     *
     * 0.85 s/decade：开局 → 星系团（3.6 decade）约 3.1 s，与需求"持续几秒"一致。
     */
    const val ZOOM_SECONDS_PER_DECADE: Double = 0.85

    /** 缩放时长下限（秒）。 */
    const val ZOOM_MIN_SECONDS: Double = 1.2

    /** 缩放时长上限（秒）：跨 5 个数量级以上不再更慢，否则玩家会以为卡住。 */
    const val ZOOM_MAX_SECONDS: Double = 4.5

    /** 单帧最大推进（秒）：与飞控的同名约束一致，掉帧不会让动画一次跳过头。 */
    const val MAX_STEP_SECONDS: Double = 0.1

    /**
     * 平滑缓动（smoothstep）：`3t² − 2t³`。
     *
     * 两端一阶导为 0 ⇒ 起步与收尾都是"缓缓加速 / 缓缓停住"，
     * 这正是需求里"平滑渐变、有表演效果"的数学表达。线性插值会让起飞与落地都是硬拐点。
     *
     * @param progress 归一化进度（0–1，会被夹紧）
     */
    fun ease(progress: Double): Double {
        val t = progress.coerceIn(0.0, 1.0)
        return t * t * (3.0 - 2.0 * t)
    }

    /**
     * 视半径的对数插值。
     *
     * `r(t) = r0 · (r1/r0)^t`：每帧的**倍率**相同，观感是匀速放大。
     * 任一端非正 / 非有限时退回线性，避免 `pow` 出 NaN。
     *
     * @param fromMpc 起始视半径（Mpc）
     * @param toMpc 终点视半径（Mpc）
     * @param t 缓动后的进度（0–1）
     */
    fun interpolateRadius(fromMpc: Double, toMpc: Double, t: Double): Double {
        val progress = t.coerceIn(0.0, 1.0)
        // 端点非法时退回**另一端**的常量，而不是做算术：`NaN + x` 还是 NaN，
        // NaN 一旦进了 `StarMapView`，整张星图的点云就被剔没了（画面上什么都没有）。
        if (!fromMpc.isFinite() || fromMpc <= 0.0) {
            return if (toMpc.isFinite() && toMpc > 0.0) toMpc else fromMpc
        }
        if (!toMpc.isFinite() || toMpc <= 0.0) return fromMpc
        val ratio = toMpc / fromMpc
        if (ratio <= 0.0) return toMpc
        return fromMpc * ratio.pow(progress)
    }

    /**
     * 只缩小：焦点不动，视半径扩大到 [toRadiusMpc]。
     *
     * 联动的第一段（`ZOOM_OUT`）：当前尺度比"飞船与下一站的公共父结构"更细时，
     * 先把视野张开，才能在平移过程中同时看到起点与目标（需求原文"先缩小"）。
     *
     * @param from 当前视角（焦点就是缩小段要保留的那个点）
     * @param toRadiusMpc 目标视半径（Mpc），必须 ≥ 当前视半径
     * @param label 日志用说明
     */
    fun zoomOutMotion(
        from: StarMapView,
        toRadiusMpc: Double,
        label: String,
    ): StarMapMotion {
        val decades = if (from.viewRadiusMpc > 0.0 && toRadiusMpc > 0.0) {
            abs(log10(toRadiusMpc / from.viewRadiusMpc))
        } else {
            0.0
        }
        val seconds =
            (decades * ZOOM_SECONDS_PER_DECADE).coerceIn(ZOOM_MIN_SECONDS, ZOOM_MAX_SECONDS)
        return StarMapMotion(
            startView = from,
            focusToMpc = from.focusMpc,
            radiusToMpc = toRadiusMpc,
            elapsedSeconds = 0.0,
            durationSeconds = seconds,
            label = label,
            stage = StarMapLinkageStage.ZOOM_OUT,
        )
    }

    /**
     * 只平移：锁定新目标时，让瞄准圈平滑地移到目标航点上。
     *
     * 视半径保持不变（锁定本身不改变"看多大范围"，放大是到站之后的事）。
     *
     * @param from 当前视角
     * @param toFocusMpc 要瞄准的世界点（Mpc）
     * @param label 日志用说明
     */
    fun panMotion(from: StarMapView, toFocusMpc: ChartVector, label: String): StarMapMotion {
        val radii = (toFocusMpc - from.focusMpc).length() / from.viewRadiusMpc.coerceAtLeast(1e-30)
        val seconds = (radii * PAN_SECONDS_PER_RADIUS).coerceIn(PAN_MIN_SECONDS, PAN_MAX_SECONDS)
        return StarMapMotion(
            startView = from,
            focusToMpc = toFocusMpc,
            radiusToMpc = from.viewRadiusMpc,
            elapsedSeconds = 0.0,
            durationSeconds = seconds,
            label = label,
            stage = StarMapLinkageStage.PAN,
        )
    }

    /**
     * 平移 + 放大：飞船抵达新层级时，把整颗结构放大到刚好占满星图。
     *
     * 时长取"平移"与"缩放"两者中较长的那个：两段同时进行，
     * 玩家看到的是"一边对准一边张开"，不是先平移完再放大。
     *
     * @param from 当前视角
     * @param toFocusMpc 新的瞄准点（Mpc）
     * @param toRadiusMpc 结构取景半径（Mpc）
     * @param label 日志用说明
     */
    fun frameMotion(
        from: StarMapView,
        toFocusMpc: ChartVector,
        toRadiusMpc: Double,
        label: String,
    ): StarMapMotion {
        val radii = (toFocusMpc - from.focusMpc).length() / from.viewRadiusMpc.coerceAtLeast(1e-30)
        val panSeconds = (radii * PAN_SECONDS_PER_RADIUS).coerceIn(PAN_MIN_SECONDS, PAN_MAX_SECONDS)
        val decades = if (from.viewRadiusMpc > 0.0 && toRadiusMpc > 0.0) {
            abs(log10(toRadiusMpc / from.viewRadiusMpc))
        } else {
            0.0
        }
        val zoomSeconds =
            (decades * ZOOM_SECONDS_PER_DECADE).coerceIn(ZOOM_MIN_SECONDS, ZOOM_MAX_SECONDS)
        return StarMapMotion(
            startView = from,
            focusToMpc = toFocusMpc,
            radiusToMpc = toRadiusMpc,
            elapsedSeconds = 0.0,
            durationSeconds = maxOf(panSeconds, zoomSeconds),
            label = label,
            stage = StarMapLinkageStage.FRAME,
        )
    }
}

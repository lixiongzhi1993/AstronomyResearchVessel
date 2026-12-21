package com.spacetraveler.pointer

import kotlin.math.tan

/**
 * **所有屏上"手柄指向点"的唯一视觉权威**（环 + 心点、琥珀色、0.7° 角直径）。
 *
 * ## 为什么要有这个文件
 *
 * 项目里已经有四处独立实现的落点光标（四屏 HUD、沉浸星图 HUD、望远镜支架屏、
 * 中央仪表台中间屏），它们原来的形状 / 比例 / 颜色各不相同：HUD 是 0.7° 的琥珀环 + 点、
 * 望远镜是青色环 + 方块心点、星图 HUD 是白色环 + 平涂点。玩家在同一场景里换一块屏，
 * 指向点就换一个长相，读起来像四套不同的 UI。
 *
 * 2026-12-04 用户拍板：**统一按模拟平板电脑上的交互指向点**（即 HUD 那套
 * `HudPointerCursor` 的样式）。于是把"比例 / 颜色 / 角直径"抽到这里，
 * 各屏只允许从这里取参数，不再各自写一套常量。
 *
 * ## 什么是"样式"、什么不是
 *
 * | 属于样式（必须一致） | 不属于样式（按视面单独决定） |
 * | --- | --- |
 * | 环半径 / 环宽 / 心点半径的**比例** | 贴图 vs 网格（渲染通道） |
 * | 琥珀色（`COLOR_*`） | 加法混合 vs 不透明 |
 * | **0.7° 角直径**（远看近看一样大） | 是否垫深色衬边（亮视面上才需要） |
 *
 * 衬边与不透明输出是**可见性层**，不是样式：望远镜支架屏会铺满亮行星，
 * 加法混合的细环在那里会直接消失（BUG-0248 的教训），所以那一处允许加粗环宽并垫
 * 近黑衬边；但环 / 心点的比例与颜色仍必须来自本文件。
 *
 * ## 角直径为什么是 0.7°
 *
 * 0.7° 在 1.15 m 处约 1.4 cm：比面板上一个字还小，但加法发光下边缘清楚；
 * 再小在星空底上找不到（玩家会以为手柄没连上），再大就会盖住要点的读数。
 * 用**角**而不是米，才能让"0.95 m 的 HUD"与"凑近看的望远镜屏"看起来一样大；
 * 所以每一处都按**本帧眼到落点**换算，不写固定的标称距离（2026-12-04 用户截图 #3：
 * 支架屏按 2.2 m 标称距离定尺寸，玩家凑近时它比中间屏大一倍）。
 *
 * 纯常量 + 纯函数，不碰 SDK / Android，可 JVM 测。
 */
object PointerCursorStyle {

    /**
     * 指向光标的**角直径**（度）。
     *
     * 与 `HudDeckSpec.CURSOR_ANGULAR_DIAMETER_DEGREES` 同一个值（那里现在只是转发到这里）。
     */
    const val ANGULAR_DIAMETER_DEGREES: Float = 0.7f

    /** 光标贴图的边长（像素）：64² 足够画一个抗锯齿的环与渐变心点。 */
    const val TEXTURE_SIDE_PX: Int = 64

    /**
     * 环半径 / 贴图边长。
     *
     * 0.40：环外沿在贴图边长的 80% 处，留 20% 给抗锯齿与"落空时还在"的余量。
     */
    const val RING_RADIUS_RATIO: Float = 0.40f

    /**
     * 环宽 / 贴图边长。
     *
     * 0.08：64 px 贴图上是 5.1 px，环宽 / 环半径 = 0.20 —— 与望远镜支架屏那条
     * **看得见**的环同宽（那里环宽 2.2 mm / 半径 10.8 mm）。0.045 时环宽只有
     * 0.54 px 落在最终屏上，被 mip 平均成一圈暗噪声，看起来像"一个空心的细环"，
     * 与支架屏那条实心环明显不是一套（2026-12-04 用户截图判读）。
     */
    const val RING_STROKE_RATIO: Float = 0.08f

    /** 心点半径 / 贴图边长。0.16 ⇒ 心点直径是环直径的 40%。 */
    const val DOT_RADIUS_RATIO: Float = 0.16f

    /**
     * 心点径向渐变的第一个色标（中心到「仍是满亮」的半径比例）。
     *
     * 与 [DOT_EDGE_BRIGHTNESS] 一起定义心点的亮度剖面：中心到 0.55r 满亮，
     * 到 1r 只降到 0.90 —— **不再渐到黑**。原因见 `PointerCursorBitmap.render`：
     * 渐到黑的那段在缩小采样时会把整个心点平均成一团暗色，光标看起来"只有环、没有点"。
     */
    const val DOT_CORE_STOP_RATIO: Float = 0.55f

    /** 心点渐变边缘保留的亮度比例（0.9 ⇒ 边缘不硬切，但仍是一块**实心**亮点）。 */
    const val DOT_EDGE_BRIGHTNESS: Float = 0.90f

    /** 环的亮度比例（0.85 ⇒ 环比心点暗一点，视线自然落在心上）。 */
    const val RING_BRIGHTNESS: Float = 0.85f

    /**
     * 光标主色（ARGB）：与 HUD 主文字同一个琥珀黄 `#FFD84A`。
     *
     * 贴在黑底（加法）上是亮黄；贴在不透明网格上是同色实心。**不要改成分屏配色** ——
     * 指向点是跨屏的同一件东西，颜色一变就又回到"四套 UI"。
     */
    const val COLOR_ARGB: Int = 0xFFFFD84A.toInt()

    /** 主色红分量（0..1，供网格型光标写顶点色）。 */
    const val COLOR_R: Float = 1.0f

    /** 主色绿分量（0..1）：216 / 255。 */
    const val COLOR_G: Float = 0.847f

    /** 主色蓝分量（0..1）：74 / 255。 */
    const val COLOR_B: Float = 0.290f

    /** 深色衬边红分量（0..1）。只用于亮视面上的可见性层。 */
    const val HALO_COLOR_R: Float = 0.02f

    /** 深色衬边绿分量（0..1）。 */
    const val HALO_COLOR_G: Float = 0.02f

    /** 深色衬边蓝分量（0..1）。 */
    const val HALO_COLOR_B: Float = 0.03f

    /**
     * 衬边宽度 / 环半径。
     *
     * 0.175 ≈ 望远镜屏上 1.4 mm 衬边配 8 mm 半径；按比例给，换环半径时衬边跟着走。
     */
    const val HALO_TO_RING_RADIUS: Float = 0.175f

    /**
     * 光标在距离 [distanceM] 处的**四边形边长**（米）：`2·d·tan(θ/2)`。
     *
     * 贴图型光标把它当四边形的宽高；网格型光标把它当"贴图边长"的等价尺度，
     * 再乘下面的比例换算成环半径 / 环宽 / 心点半径。
     *
     * @param distanceM 光标到**眼睛**的距离（米）；<= 0 按 0 处理
     */
    fun quadSideMeters(distanceM: Float): Float =
        2f * distanceM.coerceAtLeast(0f) *
            tan(Math.toRadians((ANGULAR_DIAMETER_DEGREES / 2f).toDouble())).toFloat()

    /** 环外半径（米），输入是 [quadSideMeters] 的结果。 */
    fun ringRadiusM(quadSideM: Float): Float = quadSideM * RING_RADIUS_RATIO

    /** 环宽（米），输入是 [quadSideMeters] 的结果。 */
    fun ringStrokeM(quadSideM: Float): Float = quadSideM * RING_STROKE_RATIO

    /** 心点半径（米），输入是 [quadSideMeters] 的结果。 */
    fun dotRadiusM(quadSideM: Float): Float = quadSideM * DOT_RADIUS_RATIO

    /** 衬边宽度（米）：按环半径的比例给，输入是 [quadSideMeters] 的结果。 */
    fun haloWidthM(quadSideM: Float): Float = ringRadiusM(quadSideM) * HALO_TO_RING_RADIUS
}

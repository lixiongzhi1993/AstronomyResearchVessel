package com.spacetraveler.hud

import kotlin.math.tan

/**
 * 四面板的**开合表现**：面板沿外侧竖线滑进去 / 从竖线里滑出来（纯逻辑，不碰 SDK）。
 *
 * ## 用户要的形态（2026-11-04）
 *
 * > "以竖线作为面板展开/收起的起点 …… 左面板向左平移没入竖线，右面板向右平移没入竖线；
 * > 面板没入竖线后，竖线颜色变灰不发光。视线移向虚拟面板区域时，竖线先亮起为当前黄色，
 * > 面板反向平移从竖线中被伸出，并且靠近竖线的区域跟随面板伸出会有半透明正方形光效
 * > 跟随面板平移，并且这些正方形光效随着平移距离增加快速变小消失"。
 *
 * 于是"收起"不再是一个布尔量，而是一条**时间轴**：
 *
 * ```
 * 展开(SHOWN) ──收起──> COLLAPSING ──(滑完 + 余辉)──> 收起(HIDDEN)
 *    └──伸出──> EXPANDING ──(竖线先亮 + 滑完)──> SHOWN
 * ```
 *
 * ## 为什么进度由"阶段开始时刻 + 当前时刻"算出来
 *
 * 逐帧累加（`progress += dt / duration`）会随帧率漂移、掉帧时跳、调试图停帧时卡在半路；
 * 由时间戳反算则同一个时刻永远得到同一个进度，`applyHudPlacement` 在一帧里被多调一次也不会加速。
 *
 * ## 为什么"滑进去"是裁剪而不是缩放
 *
 * 面板的可见宽度 = 面板宽 × [HudDeckPortal.revealFraction]，贴图窗口同步收窄
 * （见 [hudPanelCrop]）：内容是**平移出画**，不是被压扁。压扁会让字变窄，
 * 一眼就看出"这是缩放动画"，而不是"被那条线吞掉了"。
 *
 * 线程：只在帧循环里读写（与 `HudDeckAutoCollapse` 同一约定）。
 */
class HudDeckPortal(
    private val collapseSeconds: Float = HUD_PORTAL_COLLAPSE_SECONDS,
    private val expandSeconds: Float = HUD_PORTAL_EXPAND_SECONDS,
    private val lineLeadSeconds: Float = HUD_PORTAL_LINE_LEAD_SECONDS,
    private val lineAfterglowSeconds: Float = HUD_PORTAL_LINE_AFTERGLOW_SECONDS,
) {

    /** 当前阶段。 */
    var phase: HudPortalPhase = HudPortalPhase.SHOWN
        private set

    /** 当前阶段的开始时刻（秒，单调时钟）。进度全部由它反算。 */
    private var phaseStartSeconds: Double = 0.0

    /**
     * 进入当前阶段那一刻的露出比例（0..1）。
     *
     * ## 为什么必须是字段（BUG-0028）
     *
     * 进度原来是"从 0 或 1 起算"的绝对函数：`expand()` / `collapse()` 只改阶段与时间戳，
     * 于是**中途反向**会跳一下 —— 收起中露 0.6 时触发 `expand()`，下一帧的露出被算成 0
     * （面板先缩回竖线再滑出来）；展开中露 0.6 时触发 `collapse()`，下一帧被算成 1
     * （面板先撑满再滑进去）。触发很现实：自动收起有 3 s 延迟，玩家在这段时间看回来即可。
     *
     * 现在每段动画都从"反向那一刻的实际露出"出发，两端连续。
     */
    private var startReveal: Float = 1f

    /** 进入当前阶段那一刻的竖线亮度（0..1）；作用与 [startReveal] 相同，只是作用在竖线上。 */
    private var startLineBrightness: Float = 1f

    /**
     * 立刻变成"完全展开"（首帧 / `hud show` / 动画资源不可用时用）。
     *
     * @param nowSeconds 单调时钟（秒）
     */
    fun snapShown(nowSeconds: Double) {
        phase = HudPortalPhase.SHOWN
        phaseStartSeconds = nowSeconds
        startReveal = 1f
        startLineBrightness = 1f
    }

    /**
     * 立刻变成"完全收起"（整块隐藏 / 动画资源不可用时用）。
     *
     * @param nowSeconds 单调时钟（秒）
     */
    fun snapHidden(nowSeconds: Double) {
        phase = HudPortalPhase.HIDDEN
        phaseStartSeconds = nowSeconds
        startReveal = 0f
        startLineBrightness = HUD_PORTAL_LINE_IDLE_BRIGHTNESS
    }

    /**
     * 开始伸出。
     *
     * 已经在伸出或已展开时**忽略**：重复触发（自动展开 + 扣扳机 + 指令）不该把动画拽回起点，
     * 否则玩家每扣一次扳机面板就重头滑一遍。
     *
     * 从"收起中"反向时记下当前露出 / 亮度，动画从那里继续（不跳变）。
     *
     * @param nowSeconds 单调时钟（秒）
     */
    fun expand(nowSeconds: Double) {
        if (phase == HudPortalPhase.EXPANDING || phase == HudPortalPhase.SHOWN) return
        startReveal = revealFraction(nowSeconds)
        startLineBrightness = lineBrightness(nowSeconds)
        phase = HudPortalPhase.EXPANDING
        phaseStartSeconds = nowSeconds
    }

    /**
     * 开始收起。已经在收起或已收起时忽略（同 [expand] 的理由）。
     *
     * 从"伸出中"反向时同样从当前露出继续。
     *
     * @param nowSeconds 单调时钟（秒）
     */
    fun collapse(nowSeconds: Double) {
        if (phase == HudPortalPhase.COLLAPSING || phase == HudPortalPhase.HIDDEN) return
        startReveal = revealFraction(nowSeconds)
        startLineBrightness = lineBrightness(nowSeconds)
        phase = HudPortalPhase.COLLAPSING
        phaseStartSeconds = nowSeconds
    }

    /**
     * 推进阶段：动画走完就切到终态。
     *
     * 不切的话 `phase` 会永远停在 `COLLAPSING`，而"收起态图标 / 命中判定"这类
     * 按 `phase` 分支的逻辑就永远拿不到终态。
     *
     * @param nowSeconds 单调时钟（秒）
     */
    fun advance(nowSeconds: Double) {
        val elapsedSeconds = (nowSeconds - phaseStartSeconds).toFloat()
        when (phase) {
            HudPortalPhase.COLLAPSING ->
                if (elapsedSeconds >= collapseSeconds + lineAfterglowSeconds) snapHidden(nowSeconds)
            HudPortalPhase.EXPANDING ->
                if (elapsedSeconds >= lineLeadSeconds + expandSeconds) snapShown(nowSeconds)
            HudPortalPhase.SHOWN, HudPortalPhase.HIDDEN -> Unit
        }
    }

    /**
     * 面板露出多少（0 = 完全没入竖线，1 = 完全展开）。
     *
     * 展开时**先等竖线亮起**（[HUD_PORTAL_LINE_LEAD_SECONDS]）面板才开始动：
     * 两者同时开始会看不出"是竖线把它吐出来的"。
     *
     * @param nowSeconds 单调时钟（秒）
     */
    fun revealFraction(nowSeconds: Double): Float {
        val elapsedSeconds = (nowSeconds - phaseStartSeconds).toFloat()
        return when (phase) {
            HudPortalPhase.SHOWN -> 1f
            HudPortalPhase.HIDDEN -> 0f
            HudPortalPhase.EXPANDING -> {
                // 前导期内保持反向那一刻的露出（不再强制回 0），之后从 startReveal 滑到 1
                val slide = ((elapsedSeconds - lineLeadSeconds) / expandSeconds).coerceIn(0f, 1f)
                startReveal + (1f - startReveal) * smoothStep(slide)
            }
            HudPortalPhase.COLLAPSING -> {
                // 从反向那一刻的露出滑到 0；从 SHOWN 触发时 startReveal = 1，与旧行为一致
                startReveal * (1f - smoothStep((elapsedSeconds / collapseSeconds).coerceIn(0f, 1f)))
            }
        }
    }

    /**
     * 竖线亮度（0..1；[HUD_PORTAL_LINE_IDLE_BRIGHTNESS] 是"灰、不发光"的待机档）。
     *
     * | 阶段 | 亮度 |
     * | --- | --- |
     * | 展开 | 1（亮黄） |
     * | 收起中 | 面板还在滑 → 从反向那一刻的亮度升到 1；滑完之后的余辉里线性压到待机档 |
     * | 收起 | 待机档（灰） |
     * | 伸出中 | 前 [HUD_PORTAL_LINE_LEAD_SECONDS] 从反向那一刻的亮度升到 1，之后一直 1 |
     *
     * @param nowSeconds 单调时钟（秒）
     */
    fun lineBrightness(nowSeconds: Double): Float {
        val idle = HUD_PORTAL_LINE_IDLE_BRIGHTNESS
        val elapsedSeconds = (nowSeconds - phaseStartSeconds).toFloat()
        return when (phase) {
            HudPortalPhase.SHOWN -> 1f
            HudPortalPhase.HIDDEN -> idle
            HudPortalPhase.EXPANDING -> {
                if (lineLeadSeconds <= 0f) {
                    1f
                } else {
                    // 从反向那一刻的亮度升到满亮：从收起态反向时起点是待机档，从收起中反向时是 1
                    val lead = (elapsedSeconds / lineLeadSeconds).coerceIn(0f, 1f)
                    startLineBrightness + (1f - startLineBrightness) * lead
                }
            }
            HudPortalPhase.COLLAPSING -> {
                val afterSlideSeconds = elapsedSeconds - collapseSeconds
                if (afterSlideSeconds <= 0f) {
                    // 滑动期间升到满亮：从展开中反向时起点可能还没到 1，直接跳到 1 会闪
                    if (collapseSeconds <= 0f) {
                        1f
                    } else {
                        val rise = (elapsedSeconds / collapseSeconds).coerceIn(0f, 1f)
                        startLineBrightness + (1f - startLineBrightness) * rise
                    }
                } else if (lineAfterglowSeconds <= 0f) {
                    idle
                } else {
                    1f - (1f - idle) * (afterSlideSeconds / lineAfterglowSeconds).coerceIn(0f, 1f)
                }
            }
        }
    }

    /**
     * 本帧要画的方形光效（只有**伸出**时才有；收起时是空的）。
     *
     * "收起时没有光效"是用户明确要求的观感：设定上面板收进异空间，光效也在异空间里。
     * 实现上不靠"淡出到 0"，而是**根本不产生**这些四边形 —— 淡出会在最后一帧留下残影。
     *
     * @param nowSeconds 单调时钟（秒）
     * @param panelWidthM 面板宽度（米）
     * @param panelHeightM 面板高度（米）
     */
    fun glowSquares(
        nowSeconds: Double,
        panelWidthM: Float,
        panelHeightM: Float,
    ): List<HudPortalGlowSquare> {
        if (phase != HudPortalPhase.EXPANDING) return emptyList()
        return hudPortalGlowSquares(revealFraction(nowSeconds), panelWidthM, panelHeightM)
    }

    /** 当前是否在播动画（日志判读用）。 */
    fun isAnimating(): Boolean =
        phase == HudPortalPhase.COLLAPSING || phase == HudPortalPhase.EXPANDING
}

/** 面板开合的阶段。 */
enum class HudPortalPhase {

    /** 完全展开：面板满宽、竖线亮黄。 */
    SHOWN,

    /** 正在收起：面板沿竖线方向滑进去，竖线此时仍是亮的。 */
    COLLAPSING,

    /** 完全收起：面板不可见、竖线变灰。 */
    HIDDEN,

    /** 正在伸出：竖线先亮，面板随后从竖线里滑出来，伴随方形光效。 */
    EXPANDING,
}

/**
 * 一块面板"滑进竖线多少"对应的几何：画多宽、中心挪多少、贴图取哪一段。
 *
 * @param widthM 可见宽度（米）：完整宽度 × 露出比例
 * @param centerOffsetM 四边形中心相对**完整面板中心**的偏移（米，沿面板右方向；左槽位为负）
 * @param u0 贴图窗口左边界（0..1）
 * @param u1 贴图窗口右边界（0..1）
 */
data class HudPanelCrop(
    val widthM: Float,
    val centerOffsetM: Float,
    val u0: Float,
    val u1: Float,
)

/**
 * 露出比例 → 面板四边形的宽 / 中心 / 贴图窗口。
 *
 * ## 为什么左槽位取 `u ∈ [1−r, 1]`、右槽位取 `u ∈ [0, r]`
 *
 * 竖线在面板的**外侧**（左槽位在左边缘、右槽位在右边缘）。收起时面板朝外侧滑，
 * 于是"最先没入竖线"的是靠外侧的那一截内容：
 * - 左槽位：滑出去的是贴图左边 ⇒ 剩下的窗口右对齐 `[1−r, 1]`；
 * - 右槽位：镜像 ⇒ 剩下的窗口左对齐 `[0, r]`。
 *
 * 四边形本身贴着竖线摆放（外侧边缘不动），所以看起来是"内容被那条线吞进去"，
 * 而不是"面板原地变窄"。
 *
 * @param revealFraction 露出比例（0..1，超界被钳住）
 * @param side 槽位在左还是右
 * @param panelWidthM 完整面板宽度（米）
 * @return 几何；`panelWidthM <= 0` 时返回全隐藏的退化值
 */
fun hudPanelCrop(revealFraction: Float, side: HudDeckSide, panelWidthM: Float): HudPanelCrop {
    if (panelWidthM <= 0f) return HudPanelCrop(widthM = 0f, centerOffsetM = 0f, u0 = 0f, u1 = 0f)
    val reveal = revealFraction.coerceIn(0f, 1f)
    val hiddenFraction = 1f - reveal
    return HudPanelCrop(
        widthM = panelWidthM * reveal,
        centerOffsetM = side.azimuthSign * panelWidthM * hiddenFraction / 2f,
        u0 = if (side == HudDeckSide.LEFT) hiddenFraction else 0f,
        u1 = if (side == HudDeckSide.LEFT) 1f else reveal,
    )
}

/**
 * 一块面板外侧那条竖线的姿态（位置 = 面板外边缘，朝向与面板一致）。
 *
 * 竖线是"门框"：面板滑进滑出都以它为基准，所以它**不能**画进面板贴图
 * （画进去就会跟着面板一起滑，看起来像贴在面板上的一道杠）。
 *
 * @param panelPose 面板当前（阻尼后）姿态
 * @param side 槽位在左还是右
 * @param panelWidthM 完整面板宽度（米）
 * @return 竖线的姿态；实体尺寸另由 [edgeLineWidthMeters] / [edgeLineHeightMeters] 给
 */
fun hudDeckEdgeLinePose(panelPose: HudPanelPose, side: HudDeckSide, panelWidthM: Float): HudPanelPose =
    HudPanelPose(
        centerM = panelPose.centerM + panelPose.rightAxis() * (side.azimuthSign * panelWidthM / 2f),
        toEye = panelPose.toEye,
        upAxis = panelPose.upAxis,
    )

/**
 * 一块方形光效的四元数据（米 + 亮度），由 [hudPortalGlowSquares] 产出。
 *
 * @param alongLineM 沿竖线的竖直偏移（米，正 = 上）：几块方块上下错开，不叠成一条
 * @param travelM 从竖线往面板内侧走了多远（米）：跟着面板的伸出方向平移
 * @param sizeM 边长（米）：随平移距离迅速缩到 0
 * @param brightness 亮度（0..1）：与边长同步衰减
 */
data class HudPortalGlowSquare(
    val alongLineM: Float,
    val travelM: Float,
    val sizeM: Float,
    val brightness: Float,
)

/**
 * 露出比例 → 本帧的方形光效列表（每块面板一组）。
 *
 * ## 观感按用户原话反推
 *
 * - "跟随面板平移" ⇒ [HudPortalGlowSquare.travelM] 随露出比例线性增加；
 * - "随着平移距离增加快速变小消失" ⇒ 边长与亮度都按 `(1 − life)²` 量级衰减，
 *   且每块的寿命只占露出过程的 [GLOW_LIFE_SPAN]（不是整个 0.26 s），所以早早消失；
 * - 三块**错开出场**（[GLOW_STAGGER]）：同时冒出会看成"一个方块"，错开才像一串光点被拽出来。
 *
 * 已消失（life 走完）的方块**不返回**：返回一个 size = 0 的四边形会让渲染层每帧画 4 个空图元，
 * 还会让"收起时不画光效"这条判据变得要用 `size > 0` 再判一次。
 *
 * @param revealFraction 面板露出比例（0..1）
 * @param panelWidthM 面板宽度（米）
 * @param panelHeightM 面板高度（米）
 * @return 本帧的方块（可能为空）
 */
fun hudPortalGlowSquares(
    revealFraction: Float,
    panelWidthM: Float,
    panelHeightM: Float,
): List<HudPortalGlowSquare> {
    val reveal = revealFraction.coerceIn(0f, 1f)
    if (reveal <= 0f || panelWidthM <= 0f || panelHeightM <= 0f) return emptyList()
    val squares = ArrayList<HudPortalGlowSquare>(HUD_PORTAL_GLOW_COUNT)
    val middleIndex = (HUD_PORTAL_GLOW_COUNT - 1) / 2f
    for (index in 0 until HUD_PORTAL_GLOW_COUNT) {
        // 还没轮到自己出场（露出的进度没走到自己的错开点）：这一块根本不存在
        if (reveal + GLOW_BIRTH_EPSILON < index * GLOW_STAGGER) continue
        // life = 这一块自己的寿命进度：0 = 刚冒出来，1 = 已经消失
        val life = ((reveal - index * GLOW_STAGGER) / GLOW_LIFE_SPAN).coerceIn(0f, 1f)
        if (life >= 1f) continue
        val remaining = 1f - life
        squares.add(
            HudPortalGlowSquare(
                alongLineM = (index - middleIndex) * GLOW_SPREAD_RATIO * panelHeightM,
                travelM = panelWidthM * GLOW_TRAVEL_RATIO * life,
                sizeM = panelHeightM * GLOW_SIZE_RATIO * remaining * remaining,
                brightness = GLOW_BASE_BRIGHTNESS * remaining * remaining,
            ),
        )
    }
    return squares
}

/**
 * 竖线亮度 → 实际颜色。亮 = 主色黄，待机 = 中性灰（"变灰不发光"）。
 *
 * 用中性灰而不是"暗黄"：暗黄在深空背景上仍然是一个有色亮点，看起来像"还在发光，
 * 只是暗了"；用户要的是"不发光"，只有去掉色相才成立。
 *
 * @param brightness 0..1（[HudDeckPortal.lineBrightness] 的返回值）
 * @return 线性 RGB（0..1）
 */
fun hudEdgeLineRgb(brightness: Float): HudRgb {
    val idle = HUD_PORTAL_LINE_IDLE_BRIGHTNESS
    val lit = ((brightness.coerceIn(0f, 1f) - idle) / (1f - idle)).coerceIn(0f, 1f)
    return HudRgb(
        red = EDGE_LINE_IDLE_GRAY + (EDGE_LINE_LIT_RED - EDGE_LINE_IDLE_GRAY) * lit,
        green = EDGE_LINE_IDLE_GRAY + (EDGE_LINE_LIT_GREEN - EDGE_LINE_IDLE_GRAY) * lit,
        blue = EDGE_LINE_IDLE_GRAY + (EDGE_LINE_LIT_BLUE - EDGE_LINE_IDLE_GRAY) * lit,
    )
}

/**
 * 方形光效的亮度 → 实际颜色（主色黄 × 亮度）。
 *
 * @param brightness 0..1
 */
fun hudPortalGlowRgb(brightness: Float): HudRgb {
    val scale = brightness.coerceIn(0f, 1f)
    return HudRgb(
        red = EDGE_LINE_LIT_RED * scale,
        green = EDGE_LINE_LIT_GREEN * scale,
        blue = EDGE_LINE_LIT_BLUE * scale,
    )
}

/** 一个线性 RGB 颜色（0..1，不带 alpha）。领域层不持有 SDK 的 `Color4`。 */
data class HudRgb(val red: Float, val green: Float, val blue: Float)

/** 3t²−2t³：两端速度为 0，滑到位 / 滑到底的那一下不会"撞住"。 */
private fun smoothStep(t: Float): Float {
    val clamped = t.coerceIn(0f, 1f)
    return clamped * clamped * (3f - 2f * clamped)
}

/**
 * 面板外侧竖线的宽度（米）。
 *
 * **0.25°**（1.15 m 处约 5 mm）。演进：贴图里原来的竖条是 4 px（640 px ≈ 16° ⇒ 0.1°）→
 * 实体化时按"较粗"取 0.5° → 2026-11-04 用户实测"太粗"，改成 0.25°（= 当时的 1/2，仍是原贴图的 2.5 倍）。
 * 它现在要当"门框"用，再细就看不出面板是滑进去的；再粗会盖掉面板边缘的头几个字。
 */
fun edgeLineWidthMeters(): Float =
    2f * HudDeckSpec.DISTANCE_M * tan(Math.toRadians((HUD_PORTAL_EDGE_LINE_WIDTH_DEGREES / 2f).toDouble())).toFloat()

/**
 * 面板外侧竖线的高度（米）。
 *
 * 比面板高 [HUD_PORTAL_EDGE_LINE_HEIGHT_SCALE]：齐平会被看成"面板自己的边框"，
 * 高出一点才像一道"门框"，面板从里面滑出来这件事才说得通。
 */
fun edgeLineHeightMeters(): Float =
    HudDeckSpec.panelHeightMeters() * HUD_PORTAL_EDGE_LINE_HEIGHT_SCALE

/** 收起用时（秒）。0.22 s ≈ "一眼看得出在动，又不至于等着它"。 */
const val HUD_PORTAL_COLLAPSE_SECONDS = 0.22f

/** 伸出用时（秒）。比收起略长：伸出的过程要看得清那些方形光效。 */
const val HUD_PORTAL_EXPAND_SECONDS = 0.26f

/** 伸出的前导（秒）：竖线先亮这么久，面板才开始动（"竖线先亮起"）。 */
const val HUD_PORTAL_LINE_LEAD_SECONDS = 0.07f

/** 面板滑完之后的竖线余辉（秒）：此时面板已经不可见，竖线再慢慢变灰。 */
const val HUD_PORTAL_LINE_AFTERGLOW_SECONDS = 0.14f

/** 竖线待机亮度：颜色在这里由黄变灰（见 [hudEdgeLineRgb]），不是"暗黄"。 */
const val HUD_PORTAL_LINE_IDLE_BRIGHTNESS = 0.22f

/** 每块面板的方形光效块数。3 块足够看出"一串"，再多就要多挂实体。 */
const val HUD_PORTAL_GLOW_COUNT = 3

/** 露出比例低于它就算"完全收起"：浮点不会精确落在 0 上，留一个可见性死区。 */
const val HUD_PORTAL_MIN_VISIBLE_REVEAL = 0.002f

/** 竖线角宽度（度）。0.25° ≈ 1.15 m 处 5 mm；再细"门框"就不成形，再粗会压到面板边缘文字。 */
const val HUD_PORTAL_EDGE_LINE_WIDTH_DEGREES = 0.25f

/** 竖线比面板高出的比例：高出一点才像"门框"，齐平会被看成面板自己的边框。 */
const val HUD_PORTAL_EDGE_LINE_HEIGHT_SCALE = 1.06f

/** 待机（灰）竖线的灰度：加法混合下约等于"深空里一道暗灰杠"。 */
private const val EDGE_LINE_IDLE_GRAY = 0.26f

/** 亮态竖线的 R（`#FFD84A`）。 */
private const val EDGE_LINE_LIT_RED = 1f

/** 亮态竖线的 G（`#FFD84A`）。 */
private const val EDGE_LINE_LIT_GREEN = 0.847f

/** 亮态竖线的 B（`#FFD84A`）。 */
private const val EDGE_LINE_LIT_BLUE = 0.29f

/** 每块光效错开的露出进度：0.16 × 3 块错开半程多一点。 */
private const val GLOW_STAGGER = 0.16f

/** 判断"这一块已经出场了没有"时的容差：浮点乘法不会精确落在错开点上。 */
private const val GLOW_BIRTH_EPSILON = 1e-4f

/** 单块光效的寿命（露出比例的跨度）：0.55 ⇒ 面板还没完全伸出，光效已经消失。 */
private const val GLOW_LIFE_SPAN = 0.55f

/** 光效初始边长 / 面板高：0.34 × 7.2° ≈ 2.4°，比读数行高一点点。 */
private const val GLOW_SIZE_RATIO = 0.34f

/** 光效最大平移距离 / 面板宽：走完半块面板宽就消失，不追到面板中心。 */
private const val GLOW_TRAVEL_RATIO = 0.55f

/** 光效沿竖线的分布间隔 / 面板高。 */
private const val GLOW_SPREAD_RATIO = 0.52f

/** 光效初始亮度：半透明观感（加法混合下 0.55 的黄色像"薄薄一层光"）。 */
private const val GLOW_BASE_BRIGHTNESS = 0.55f

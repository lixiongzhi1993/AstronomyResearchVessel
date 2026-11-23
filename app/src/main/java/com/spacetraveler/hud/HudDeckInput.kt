package com.spacetraveler.hud

import com.spacetraveler.math.Vec3
import kotlin.math.acos

/**
 * 一条"指向"：从 [originM] 沿 [direction] 射出。
 *
 * ## 为什么要单独抽出来
 *
 * 四面板的命中判定**不能只认头朝向**：玩家还会用手柄射线去点（用户 2026-11-03 要求
 * "面板需要增加手柄点击交互"）。把"谁在指"和"指到了什么"拆开之后：
 *
 * | 来源 | 构造方式 | 能否在模拟器验 |
 * | --- | --- | --- |
 * | 头显注视 | `origin = 眼位`，`direction = 头朝向` | ✅（模拟器给头姿） |
 * | 手柄射线 | `origin = 手柄位姿`，`direction = 手柄前向` | ⚠️ 模拟器给**静态占位位姿**（KB C37）：能命中，但方向不随输入变化 |
 * | 调试注入 | 任意固定值 | ✅ 绕开输入层直接验命中逻辑 |
 *
 * 所以命中链路只认这个类型；**换输入源不需要改命中代码**（解耦规则的输入版）。
 *
 * @param originM 射线起点（米，Stage 坐标）
 * @param direction 射线方向（不必归一化，判定内部会归一化）
 */
data class HudPointer(
    val originM: Vec3,
    val direction: Vec3,
)

/** 一条指向落在**四面板系统**上的目标。 */
sealed interface HudDeckHit {

    /**
     * 落在某个面板上。
     *
     * @param slot 哪一块面板
     * @param point 面板内的归一化落点（[HudPanelPoint]），供切行 / 切滑块用
     */
    data class Panel(val slot: HudPanelSlot, val point: HudPanelPoint) : HudDeckHit

    /** 落在中央那颗球上（整组旋转的把手）。 */
    data object Hub : HudDeckHit

    /**
     * 落在**收起态的中央图标**上（面板收起后只剩它）。
     *
     * 图标与球共用同一个位置，但语义完全不同：球是"拖动整组"的把手（只在展开态出现），
     * 图标是"重新展开"的入口（只在收起态出现）。所以它们是两个命中值，
     * 点击 / 停留的判定不需要再额外传一个 `pointingAtIcon` 布尔量 ——
     * 那个布尔量曾经让"手柄射线指着图标"在收起态被整体忽略（BUG-0021）。
     */
    data object Icon : HudDeckHit

    /**
     * 落在**收起态**下"某块面板本该在的位置"上。
     *
     * 收起后面板整块没入外侧竖线，那块空处仍然是一个可用的入口：玩家把视线（或手柄）
     * 移回那里，竖线先亮、面板再滑出来（用户 2026-11-04 要求："视线移向虚拟面板区域时"）。
     * 所以它必须与 [Icon] 一样是**第一等命中值**，而不是再给点击判定传一个布尔参数 ——
     * BUG-0021 的根因就是"指没指着"被写了两份。
     *
     * @param slot 落在哪个槽位的空处（日志判读用；不参与点击语义）
     */
    data class CollapsedPanel(val slot: HudPanelSlot) : HudDeckHit
}

/**
 * 一帧里某块面板**实际画成什么样**（命中判定的唯一输入）。
 *
 * ## 为什么不能只用 `HudPanelPose`
 *
 * 画出来的四边形有两个量跟"名义姿态"不同：
 * 1. **展开动画期间宽度小于完整宽度**（`hudPanelCrop`），而命中若按完整宽度算，
 *    动画的 0.26 s 里就会出现"点到的是一行还没画出来的字"；
 * 2. **四边形沿右方向偏移**（贴着竖线滑出），中心不是 `pose.centerM`。
 *
 * 所以命中必须吃"画出来那一份"，而不是重新推一遍目标姿态 —— 后者是第二份真值源，
 * 只要它和渲染用的输入有一处不同（阻尼、露出比例、仰角偏移），就会"看得见点不中"。
 *
 * @param pose 面板姿态（**阻尼后**，与写进实体的那个相同）
 * @param widthM 实际可见宽度（米，含开合动画的收窄）
 * @param heightM 面板高度（米）
 * @param centerOffsetAlongRightM 沿 [HudPanelPose.rightAxis] 的额外偏移（米）
 */
data class HudDeckVisiblePanel(
    val pose: HudPanelPose,
    val widthM: Float,
    val heightM: Float,
    val centerOffsetAlongRightM: Float = 0f,
) {

    /** 四边形实际中心（米）：`pose.centerM + right × offset`。 */
    val visibleCenterM: Vec3
        get() = pose.centerM + pose.rightAxis() * centerOffsetAlongRightM

    /** 实际中心替换后的姿态（交给 [hudPanelGazePoint] 用）。 */
    val visiblePose: HudPanelPose
        get() = if (centerOffsetAlongRightM == 0f) pose else pose.copy(centerM = visibleCenterM)
}

/**
 * 一条指向落在哪块面板 / 有没有落在球上。
 *
 * 判定顺序：**先球、后面板**。球在面板下方 2.4°，几何上不重叠，但先判球可以保证
 * "球永远是把手"——将来微调仰角时不会因为面板做大而把球吞掉。
 *
 * 面板命中复用 [hudPanelGazePoint]（射线与面板平面求交 → 归一化 uv），
 * 所以四块面板的命中与旧单面板的行为完全一致，只是姿态不同。
 *
 * @param pointer 指向（注视 / 手柄 / 调试注入）
 * @param deckAzimuthDegrees 整组旋转角（度）
 * @param anchorM 整组面板围哪个点摆放（米，Stage 坐标）——**玩家头位**，不是射线起点。
 *   注视时它等于 `pointer.originM`（所以给了默认值）；手柄射线的起点在胸前 / 手上，
 *   若拿它当锚点，面板会被摆到手前方，玩家眼里的面板位置与命中算出的位置就差一截。
 * @param elevationOffsetDegrees 整组仰角偏移（度，默认 0）。**必须与摆位传同一个值**：
 *   只给摆位不给命中时，`hud elevation 21` 会把画面上抬 21°，命中框却留在原位 ——
 *   看着面板点不中（BUG-0020）。
 * @return 命中目标；都没打中返回 `null`（= 看着前方窗外）
 */
fun hudDeckPick(
    pointer: HudPointer,
    deckAzimuthDegrees: Float,
    anchorM: Vec3 = pointer.originM,
    elevationOffsetDegrees: Float = 0f,
): HudDeckHit? {
    // 只有"没有画面可参考"的调用方（单测 / 调试注入 / 收起态的空位判定）才走这条：
    // 它按**目标姿态**现算，等价于"面板已经飞到该在的位置"。产品链路必须走
    // [hudDeckPickVisible]，否则就是拿第二份真值源去判命中（见该函数的注释）。
    val panels =
        HudPanelSlot.entries.associateWith { slot ->
            HudDeckVisiblePanel(
                pose = hudDeckSlotPose(anchorM, slot, deckAzimuthDegrees, elevationOffsetDegrees),
                widthM = HudDeckSpec.panelWidthMeters(),
                heightM = HudDeckSpec.panelHeightMeters(),
            )
        }
    return hudDeckPickVisible(
        pointer = pointer,
        hubPose = hudDeckHubPose(anchorM, azimuthDegrees = deckAzimuthDegrees),
        panels = panels,
    )
}

/**
 * 用**本帧实际画出来的几何**做命中判定。
 *
 * ## 这是唯一一份命中真值
 *
 * 面板姿态、可见宽度、沿右方向的偏移都来自"刚写进实体"的那一份
 * （[HudDeckVisiblePanel]），所以：
 * - 阻尼跟随期间（0.2 s 时间常数）不会出现"命中框领先画面"；
 * - 展开 / 收起动画期间不会点到还没画出来的区域；
 * - 整组抓取旋转时不会因为目标姿态与阻尼姿态差一截而判错行。
 *
 * 实现上它**不做任何几何推导**，只做"射线 × 已知四边形"——少一份推导就少一处漂移。
 *
 * @param pointer 指向（注视 / 手柄 / 调试注入）
 * @param hubPose 中央球**阻尼后**姿态（抓球判定的把手）
 * @param panels 本帧实际可见的面板（缺项 = 这一帧不参与命中，例如宽度为 0）
 * @return 命中目标；都没打中返回 `null`
 */
fun hudDeckPickVisible(
    pointer: HudPointer,
    hubPose: HudPanelPose,
    panels: Map<HudPanelSlot, HudDeckVisiblePanel>,
): HudDeckHit? {
    val direction = pointer.direction.normalized()
    if (direction == Vec3.ZERO) return null
    val toHub = (hubPose.centerM - pointer.originM).normalized()
    if (toHub != Vec3.ZERO) {
        val cosine = Vec3.dot(toHub, direction).coerceIn(-1f, 1f)
        val degrees = Math.toDegrees(acos(cosine.toDouble())).toFloat()
        if (degrees <= HudDeckSpec.HUB_HIT_TOLERANCE_DEGREES) return HudDeckHit.Hub
    }
    val viewer = HudViewerPose(eyeM = pointer.originM, forward = direction)
    // 按枚举顺序而不是 Map 顺序：命中结果必须与面板枚举顺序一致（既有单测依赖它）
    for (slot in HudPanelSlot.entries) {
        val panel = panels[slot] ?: continue
        // 宽度 / 高度 ≤ 0 = 这一帧画不出东西（完全收起）：不能命中一块看不见的四边形
        if (!(panel.widthM > 0f) || !(panel.heightM > 0f)) continue
        val point =
            hudPanelGazePoint(panel.visiblePose, viewer, panel.widthM, panel.heightM) ?: continue
        return HudDeckHit.Panel(slot = slot, point = point)
    }
    return null
}

/**
 * 一条指向是否落在**收起态的中央图标**上。
 *
 * ## 为什么按角度判，不按四边形求交
 *
 * 图标只有 3°，而头动 / 手柄抖动的落点误差就有 1–2°：按四边形精确判定会让
 * "差一点就点不中"。所以判据是"指向方向与图标方向的夹角 ≤ 容差"，
 * 与图标贴图尺寸、四边形大小都无关（换贴图不会悄悄改手感）。
 *
 * ## 为什么输入是 [HudPointer] 而不是观察者位姿
 *
 * 收起态以前只认**注视**（`hudCollapsedIconGazeHit(pose, viewer)`），于是右手柄射线
 * 指着图标也打不开面板（BUG-0021）。图标是收起态**唯一**的入口，必须与展开态一样
 * 接受"任何一条指向"——注视与手柄共用这个函数。
 *
 * @param iconPose 图标姿态（图标贴在中央球的位置，见 `HudDeckSpec` 的 HUB_* 常量）
 * @param pointer 指向（注视 / 手柄 / 调试注入）
 * @param toleranceDegrees 允许的夹角（度）；默认 [HudPanelSpec.ICON_GAZE_TOLERANCE_DEGREES]
 * @return `true` = 这条指向正对着图标
 */
fun hudCollapsedIconHit(
    iconPose: HudPanelPose,
    pointer: HudPointer,
    toleranceDegrees: Float = HudPanelSpec.ICON_GAZE_TOLERANCE_DEGREES,
): Boolean {
    val direction = pointer.direction.normalized()
    val toIcon = (iconPose.centerM - pointer.originM).normalized()
    if (direction == Vec3.ZERO || toIcon == Vec3.ZERO) return false
    val cosine = Vec3.dot(toIcon, direction).coerceIn(-1f, 1f)
    val angleDegrees = Math.toDegrees(acos(cosine.toDouble())).toFloat()
    return angleDegrees <= toleranceDegrees
}

/**
 * 面板上的归一化落点 → 世界坐标（米，Stage 坐标）。
 *
 * 光标的摆位、以及"命中点在哪"的日志判读都要它。轴的定义与 [HudPanelPose] 一致：
 * `u = 0` 是左边缘、`v = 0` 是上边缘（图像第 0 行在顶部，世界 +Y 向上）。
 *
 * @param pose 面板当前（阻尼后）姿态
 * @param point 归一化落点（可超界：超界的点会被算到面板外，判命中前应先钳住）
 * @param widthM 面板物理宽度（米）
 * @param heightM 面板物理高度（米）
 * @return 落点的世界坐标
 */
fun hudPanelPointM(
    pose: HudPanelPose,
    point: HudPanelPoint,
    widthM: Float,
    heightM: Float,
): Vec3 {
    val offset =
        pose.rightAxis() * ((point.u - 0.5f) * widthM) + pose.upAxis * ((0.5f - point.v) * heightM)
    return pose.centerM + offset
}

/** 一条指向的水平方位角（度，0 = Stage 正前方，正 = 右）。零方向返回 0。 */
fun hudPointerAzimuthDegrees(pointer: HudPointer): Float {
    val direction = pointer.direction.normalized()
    if (direction == Vec3.ZERO) return 0f
    return Math.toDegrees(
        kotlin.math.atan2(
            Vec3.dot(direction, Vec3.RIGHT).toDouble(),
            Vec3.dot(direction, Vec3.FORWARD).toDouble(),
        ),
    ).toFloat()
}

/** 一条指向的仰角（度，正 = 上）。零方向返回 0。 */
fun hudPointerElevationDegrees(pointer: HudPointer): Float {
    val direction = pointer.direction.normalized()
    if (direction == Vec3.ZERO) return 0f
    return Math.toDegrees(kotlin.math.asin(direction.y.toDouble())).toFloat()
}

/**
 * 一次"点击"（扳机 / 触摸）该做什么（纯逻辑，可单测）。
 *
 * ## 为什么点击只做两件事
 *
 * 指向本身已经有停留语义（行星行 0.6 s 锁定、图标 0.4 s 展开、球 0.3 s 抓住），
 * 点击是**手柄用户的快捷方式**：他不想等 0.6 s，直接扣扳机就该锁上正在指着的那一行。
 * 所以点击**不新增业务**，只是把"停留触发"提前到当下。
 *
 * 球不参与点击：抓球是一次"拖动会话"（抓住 → 拖动 → 指着面板松手），
 * 用点击抓就得再点一次放，会和拖动语义打架 —— 球只保留停留抓取。
 */
sealed interface HudDeckClick {

    /** 收起态点到中央图标：展开整组。 */
    data object Expand : HudDeckClick

    /**
     * 立即锁定该 id 的目标（跳过 0.6 s 停留）。
     *
     * @param targetId 目标 id（来自面板行，与平板导航页同一个键）
     */
    data class LockTarget(val targetId: String) : HudDeckClick

    /** 点在没有动作的地方（窗外 / 不可锁定的读数行 / 球）。 */
    data object Nothing : HudDeckClick
}

/**
 * 判定一次点击的语义。
 *
 * @param expanded 整组当前是否展开
 * @param hit 本帧的指向命中
 * @param lockTargetId 本帧落点所在行的可锁定目标 id；`null` = 不是可锁定行
 * @return 该执行的点击动作
 */
fun hudDeckClickAction(
    expanded: Boolean,
    hit: HudDeckHit?,
    lockTargetId: String?,
): HudDeckClick {
    if (!expanded) {
        // 收起态的入口有两个命中值：中央图标、以及某块面板"本该在"的空处（那条竖线的位置）。
        // 不再接受额外的布尔参数：传参式写法必须由调用方自己算"有没有指着图标"，收起态
        // 一旦忘了读手柄射线就会变成"怎么点都打不开"（BUG-0021）。
        val expands = hit == HudDeckHit.Icon || hit is HudDeckHit.CollapsedPanel
        return if (expands) HudDeckClick.Expand else HudDeckClick.Nothing
    }
    if (hit is HudDeckHit.Panel && lockTargetId != null) {
        return HudDeckClick.LockTarget(lockTargetId)
    }
    return HudDeckClick.Nothing
}

/**
 * 指向来源的选择（`hud pointer` 调试指令用）。
 *
 * - [AUTO]：手柄有射线用手柄，没有就用注视（产品行为）。
 * - [GAZE]：强制忽略手柄射线。模拟器现在会给右手柄一个**静态占位位姿**
 *   （2026-11-04 实测，见 KB 05 C15 的更正），自动模式下手柄恒指向右下那块面板，
 *   注视链路就验不到了 —— 这个值就是为验注视而留的。
 * - [CONTROLLER]：强制只认手柄；拿不到射线时视为"没指向任何东西"。
 */
enum class HudPointerSource {
    AUTO,
    GAZE,
    CONTROLLER,
}

/**
 * 中央球"抓住 → 拖动 → 放开"的状态机（纯逻辑，可单测）。
 *
 * ## 语义（用户原话：握持时在隐形的圆形轨迹上移动带动整个面板旋转）
 *
 * | 阶段 | 指针位置 / 按键 | 行为 |
 * | --- | --- | --- |
 * | 待抓 | 指着球满 [grabSeconds] | 抓住，记下"当前整组方位 − 当前指针方位"作为锚点 |
 * | 待抓 | **按住握持**指着球 | **立刻**抓住（不必等停留），并记住"这次是握持会话" |
 * | 拖动 | 任意（不必指着球） | 整组方位 = 锚点 + 指针方位 ⇒ 面板绕玩家转 |
 * | 放开 | **扣扳机**（任何来源） | 松开：扳机是"把手放下"的显式动作 |
 * | 放开 | **松开握持**（[HeldByGrip] 会话） | 按住握持才拖、松开就放（用户 2026-11-04 直觉） |
 * | 放开 | 连续指着某个**面板** [releaseSeconds]（非握持会话） | 松开（玩家已经转过去看读数了） |
 * | 保持 | 指着别处（窗外 / 空处） | **不放开**：转完接着看窗外是常态 |
 *
 * ## 为什么"指着面板松手"必须保留但不能单独依赖（BUG-0022）
 *
 * 拖动律是"整组方位 = 锚点 + 指针方位"（1:1），于是"指针相对面板中心的方位"是一个
 * **常数**（抓球那刻的 `pointerAz − deckAz − slotAz`）。抓球又必然发生在指着球时
 * （球固定在世界方位 0°、不随整组转），所以那个常数 ≈ `∓36°`，而面板半宽只有 8° ——
 * **默认方位下这条松手判据永远不成立**，玩家会被永久锁在抓取态。
 * 所以松手必须有"不依赖几何"的输入：扳机（[update] 的 `releaseRequested`）与握持松手。
 *
 * ## 为什么锚点用"方位差"而不是"增量累加"
 *
 * 增量累加会随帧数漂移（每帧一点点浮点误差），而且指针短暂丢失时会跳。
 * 用"锚点 + 绝对方位"是幂等的：同一帧算多少次结果一样。
 *
 * ## 为什么"看着面板"才放开
 *
 * 注视输入没有"松手"这个动作。指着窗外的过程中如果放开，玩家转完一抬头就会
 * 重新进入"待抓"状态，球还会被再次抓住 —— 整组方位就会自己漂。
 * 指着面板 = 明确"我转完了，要看读数"，是唯一可靠的结束信号。
 *
 * 线程：只在帧循环里调（与 `HudDwellTimer` 同一约定）。
 *
 * @param grabSeconds 指着球多久算抓住（秒）
 * @param releaseSeconds 指着面板多久算放开（秒）；吸收"扫过面板"的误判
 */
class HudDeckHubGrab(
    private val grabSeconds: Double = DEFAULT_GRAB_SECONDS,
    private val releaseSeconds: Double = DEFAULT_RELEASE_SECONDS,
) {

    /** 是否已抓住球。 */
    var grabbed: Boolean = false
        private set

    /**
     * 这次抓取是否由**握持键按住**维持（`true` = 松开握持就放手）。
     *
     * 为什么要有它：握持是"按住才拖"的会话，会话期内指着面板不该被打断
     * （否则按住不放也会被"看着面板 0.2 s"判成放手）。
     * 而在**从没收到过握持事件**的输入源（模拟器，KB 05 C37）上它恒为 `false`，
     * 行为与改动前完全一致 —— 不会因为"握持是松开状态"就把每一次抓取立刻放掉。
     */
    var heldByGrip: Boolean = false
        private set

    /** 抓住时"整组方位 − 指针方位"的差（度）；只在 [grabbed] 期间有效。 */
    private var anchorDegrees: Float = 0f

    /** 本帧开始指着球的时刻；`null` = 当前没指着球。 */
    private var hoveringSinceSeconds: Double? = null

    /** 抓住期间开始指着**面板**的时刻；`null` = 当前没指着面板。 */
    private var panelSinceSeconds: Double? = null

    /**
     * 是否允许开始新的抓取（"松手后必须先离开球"）。
     *
     * ## 为什么需要这道门槛（BUG-0023）
     *
     * 松手后指针往往还停在球上（球固定在玩家正前方，收手时视线本来就在那儿）。
     * 没有门槛时，0.3 s 后状态机又把球抓回来 —— 松手等于没松，整组方位继续跟着指针跑，
     * 实测一路漂到 171°/106°（面板跑到摄像机侧后方）。
     *
     * 所以在 [release] 之后要**先看到指针离开球**（一帧即可）才重新武装；
     * [reset]（换场景 / 调试指令）不受此限。
     */
    private var armed: Boolean = true

    /**
     * 推进一次。
     *
     * @param hit 本帧的命中（[HudDeckHit.Hub] / [HudDeckHit.Panel] / `null`）
     * @param pointerAzimuthDegrees 本帧指针的水平方位角（度，见 [hudPointerAzimuthDegrees]）
     * @param currentDeckAzimuthDegrees 本帧整组方位角（度）—— 抓住那一刻用它算锚点
     * @param nowSeconds 单调时钟（秒）
     * @param gripHeld 本帧握持键是否按住（没有握持输入的输入源传 `false`）
     * @param releaseRequested 本帧是否有一次"松手"请求（扣扳机）
     * @return 抓住且本帧应更新时返回**新的整组方位角**（度，已折回 ±180°）；其余返回 `null`
     */
    fun update(
        hit: HudDeckHit?,
        pointerAzimuthDegrees: Float,
        currentDeckAzimuthDegrees: Float,
        nowSeconds: Double,
        gripHeld: Boolean = false,
        releaseRequested: Boolean = false,
    ): Float? {
        // 扳机 = 把手放下：与指针指向无关，任何抓取会话都能立刻结束（BUG-0022 的出口）
        if (grabbed && releaseRequested) {
            release()
            return null
        }
        if (grabbed) {
            // 会话期内按过握持 ⇒ 这次抓取转为"握持会话"，松开握持即放手
            if (gripHeld) heldByGrip = true
            if (heldByGrip && !gripHeld) {
                release()
                return null
            }
            // 握持会话里不认"指着面板"松手：按住不放是明确意图，不该被几何打断
            if (!heldByGrip && hit is HudDeckHit.Panel) {
                val panelSince = panelSinceSeconds
                if (panelSince == null) {
                    panelSinceSeconds = nowSeconds
                } else if (nowSeconds - panelSince >= releaseSeconds) {
                    release()
                    return null
                }
            } else {
                panelSinceSeconds = null
            }
            return wrapDegrees(anchorDegrees + pointerAzimuthDegrees)
        }
        val onHub = hit == HudDeckHit.Hub
        if (!onHub) {
            hoveringSinceSeconds = null
            // 离开过球：重新武装（松手后必须先离开，才允许再抓）
            armed = true
            return null
        }
        if (!armed) return null
        // 按住握持指着球：立刻抓住（握持本身就是"我要动它"的明确意图，不必再等停留）
        if (gripHeld) {
            grabbed = true
            heldByGrip = true
            hoveringSinceSeconds = null
            panelSinceSeconds = null
            anchorDegrees = wrapDegrees(currentDeckAzimuthDegrees - pointerAzimuthDegrees)
            return null
        }
        val hoveringSince = hoveringSinceSeconds
        if (hoveringSince == null) {
            hoveringSinceSeconds = nowSeconds
            return null
        }
        if (nowSeconds - hoveringSince < grabSeconds) return null
        grabbed = true
        heldByGrip = false
        hoveringSinceSeconds = null
        panelSinceSeconds = null
        anchorDegrees = wrapDegrees(currentDeckAzimuthDegrees - pointerAzimuthDegrees)
        // 抓住的这一帧不改方位：玩家只是"盯住了把手"，还没开始转
        return null
    }

    /** 复位（整组隐藏 / 换场景 / 调试指令直接设方位时调）。**不影响**"能否再抓"。 */
    fun reset() {
        clearSession()
        // 场景切换 / 调试指令不是"玩家松手"：不该要求他先把视线挪开才能再抓
        armed = true
    }

    /**
     * 玩家松手（扳机 / 松开握持 / 指着面板超时 / `hud release`）。
     *
     * 与 [reset] 的唯一差别：松手之后**必须先让指针离开球**才允许再抓。
     * 否则指针还停在球上，0.3 s 后又抓回来 —— 松手等于没松，整组方位继续跟着指针跑
     * （实测漂到 171°/106°，面板跑到摄像机侧后方，BUG-0023）。
     */
    fun release() {
        clearSession()
        armed = false
    }

    /** 清掉会话状态（抓取标记、锚点、两个计时）。 */
    private fun clearSession() {
        grabbed = false
        heldByGrip = false
        anchorDegrees = 0f
        hoveringSinceSeconds = null
        panelSinceSeconds = null
    }
}

/**
 * "视线离开面板 N 秒自动收起"的计时器（用户 2026-11-03 拍板：带回滞）。
 *
 * ## 回滞体现在哪
 *
 * 1. **不是一离开就收**：要连续不在任何面板上满 [leaveSeconds]（默认 3 s）才收 ——
 *    玩家低头看油门、抬眼扫一眼窗外都会回到面板，这类短暂离开不该引起闪动。
 * 2. **一旦收起就不再计时**：收起后该槽位退出计时表，不会反复触发回调；
 *    重新展开由"注视图标 0.4 s"负责（与旧单面板同一条链路）。
 *
 * ## 谁能免疫
 *
 * 正在被拖的球（[HudDeckHubGrab.grabbed]）与正在计时的行星行停留都不该被打断，
 * 所以调用方在抓住球时**不要**调 `update`（见组合根）。
 *
 * 线程：只在帧循环里调。
 *
 * @param leaveSeconds 连续不在面板上的时长（秒），超过即收起
 */
class HudDeckAutoCollapse(
    private val leaveSeconds: Double = DEFAULT_LEAVE_SECONDS,
) {

    /** 每个槽位"最后一次被指着"的时刻（秒）。表里没有 = 不在计时。 */
    private val lastSeenSeconds = HashMap<HudPanelSlot, Double>()

    /**
     * 推进一次。
     *
     * @param lookedAt 本帧被指着的槽位；`null` = 没指着任何面板
     * @param nowSeconds 单调时钟（秒）
     * @return 本帧应当收起的槽位（通常 0 或 1 个，最大 4 个）
     */
    fun update(lookedAt: HudPanelSlot?, nowSeconds: Double): List<HudPanelSlot> {
        if (lookedAt != null) lastSeenSeconds[lookedAt] = nowSeconds
        if (lastSeenSeconds.isEmpty()) return emptyList()
        var due: MutableList<HudPanelSlot>? = null
        for ((slot, seen) in lastSeenSeconds) {
            if (nowSeconds - seen >= leaveSeconds) {
                val list = due ?: mutableListOf<HudPanelSlot>().also { due = it }
                list.add(slot)
            }
        }
        val expired = due ?: return emptyList()
        for (slot in expired) lastSeenSeconds.remove(slot)
        return expired
    }

    /**
     * 开始计时：把**四个槽位全部**标成"刚被看过"。
     *
     * 必须在"面板变成展开态"的那一刻调一次（首次创建 / 展开 / `hud show`）。
     * 只 [markSeen] 单个槽位**不足以**启动自动收起：到期判据是"表里每一块都超时"，
     * 表里只有被指过的那几块时，"四块全超时"永远凑不齐 —— 自动收起再也不会发生。
     *
     * @param nowSeconds 单调时钟（秒）
     */
    fun begin(nowSeconds: Double) {
        for (slot in HudPanelSlot.entries) lastSeenSeconds[slot] = nowSeconds
    }

    /**
     * 把某个槽位标记为"刚看过"（展开的那一刻调一次）。
     *
     * 不调的话，刚展开的面板会因为"表里没有它"而在下一帧被判超时（或者压根不参与计时）。
     *
     * @param slot 槽位
     * @param nowSeconds 单调时钟（秒）
     */
    fun markSeen(slot: HudPanelSlot, nowSeconds: Double) {
        lastSeenSeconds[slot] = nowSeconds
    }

    /** 停止给某个槽位计时（收起 / 隐藏时调）。 */
    fun forget(slot: HudPanelSlot) {
        lastSeenSeconds.remove(slot)
    }

    /** 全部清空（换场景 / 整组隐藏时调）。 */
    fun reset() {
        lastSeenSeconds.clear()
    }

    /**
     * 某个槽位已经多久没被指着（秒）。
     *
     * @param slot 槽位
     * @param nowSeconds 当前时刻
     * @return 未在计时返回 `null`（日志判读用）
     */
    fun idleSecondsOf(slot: HudPanelSlot, nowSeconds: Double): Double? =
        lastSeenSeconds[slot]?.let { nowSeconds - it }
}

/**
 * 「指着同一个可锁定目标满 N 秒才锁定」的计时器（按**目标 id** 记，不按行号）。
 *
 * ## 为什么按 id 而不是按行号
 *
 * 换系统后行号会重排：玩家刚在第 2 行停留到一半，抵达新系统后第 2 行换成了别的行星，
 * 按行号记的计时会直接落在新目标上 —— 等于"什么都没看就锁了谁"。按 id 记则必然清零重计。
 *
 * ## 为什么触发一次就锁住
 *
 * 继续指着同一行不该每帧重复锁定（幂等，但日志会刷屏）。
 * 要求"离开这一行再回来"才可能再次触发，与 [HudDwellTimer] 同一约定。
 *
 * 线程：只在帧循环里调。
 *
 * @param requiredSeconds 触发所需的连续停留时长（秒）
 */
class HudLockDwell(private val requiredSeconds: Double = DEFAULT_LOCK_SECONDS) {

    /** 当前正在计时的目标 id；`null` = 没指着任何可锁定行。 */
    private var currentId: String? = null

    /** [currentId] 开始被指着的时刻（秒）。 */
    private var startedSeconds: Double = 0.0

    /** [currentId] 是否已经触发过。 */
    private var fired = false

    /**
     * 推进一次。
     *
     * @param targetId 本帧指着的可锁定目标 id；`null` = 没指着
     * @param nowSeconds 单调时钟（秒）
     * @return 本次**刚好**达到停留时长时返回该 id，其余返回 `null`
     */
    fun update(targetId: String?, nowSeconds: Double): String? {
        if (targetId == null) {
            currentId = null
            fired = false
            return null
        }
        if (targetId != currentId) {
            currentId = targetId
            startedSeconds = nowSeconds
            fired = false
            return null
        }
        if (fired) return null
        if (nowSeconds - startedSeconds >= requiredSeconds) {
            fired = true
            return targetId
        }
        return null
    }

    /** 复位（收起 / 换场景时调；不调的话旧计时会跨状态生效）。 */
    fun reset() {
        currentId = null
        fired = false
    }
}

/**
 * 「一直指着同一个固定目标满 N 秒才触发」的计时器（收起图标的"注视图标 0.4 s 展开"用它）。
 *
 * 只有一个目标，所以不需要 key：`holding = false` 就清零重计。
 *
 * 线程：只在帧循环里调。
 *
 * @param requiredSeconds 触发所需的连续时长（秒）
 */
class HudHoldDwell(private val requiredSeconds: Double = DEFAULT_HOLD_SECONDS) {

    /** 开始一直指着的时刻；`null` = 当前没指着。 */
    private var holdingSinceSeconds: Double? = null

    /** 本次"一直指着"是否已经触发过（避免每帧都返回 `true`）。 */
    private var fired = false

    /**
     * 推进一次。
     *
     * @param holding 本帧是否指着目标
     * @param nowSeconds 单调时钟（秒）
     * @return 本次**刚好**达到时长的那个瞬间返回 `true`
     */
    fun update(holding: Boolean, nowSeconds: Double): Boolean {
        if (!holding) {
            holdingSinceSeconds = null
            fired = false
            return false
        }
        val since = holdingSinceSeconds
        if (since == null) {
            holdingSinceSeconds = nowSeconds
            fired = false
            return false
        }
        if (fired) return false
        if (nowSeconds - since >= requiredSeconds) {
            fired = true
            return true
        }
        return false
    }

    /** 复位（展开 / 换场景时调）。 */
    fun reset() {
        holdingSinceSeconds = null
        fired = false
    }
}

/** 指着收起图标多久算"要展开"（秒）。0.4 s 足够区分"扫过"与"要看"。 */
private const val DEFAULT_HOLD_SECONDS = 0.4

/** 指着同一行多久算锁定（秒）。0.6 s 与旧单面板的行停留一致。 */
private const val DEFAULT_LOCK_SECONDS = 0.6

/** 指着球多久算抓住（秒）。0.30 s 与旧方位滑块的抓取时长一致。 */
private const val DEFAULT_GRAB_SECONDS = 0.30

/** 抓住后指着面板多久算放开（秒）。0.20 s 足够区分"扫过"与"停下来看"。 */
private const val DEFAULT_RELEASE_SECONDS = 0.20

/** 视线离开面板多久自动收起（秒）。3 s ≈ "低头看油门再抬头"的一次完整来回。 */
private const val DEFAULT_LEAVE_SECONDS = 3.0

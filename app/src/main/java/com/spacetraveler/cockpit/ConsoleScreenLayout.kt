package com.spacetraveler.cockpit

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3
import kotlin.math.cos
import kotlin.math.sin

/**
 * 中央仪表台**中间显示屏**上那块附着屏的**几何与命中区**（纯逻辑，可 JVM 测）。
 *
 * ## 坐标口径
 *
 * 这里的坐标一律是**仪表台装配根局部坐标**（`CockpitConsoleRoot` 的局部系）：
 * 单位米，`+Y` 向上，原点在仪表台根位置。装配根本身在世界里被绕 `+Y` 转了
 * `CockpitLayout.CONSOLE_YAW_RADIANS`（−90°），所以这里写的是**转之前**的分量。
 *
 * ⚠️ 下面四个"模型局部"常量是从 `console.glb` **原始网格**量的；`console.glb` 挂进装配根时
 * 先乘 `CockpitLayout.CONSOLE_SCALE`、再沿 +Y 抬 `CONSOLE_LIFT_M`（见 `CockpitAssemblyRig.attach`）。
 * 屏幕是挂在**装配根**（不是模型节点）下的，所以 [CENTER_LOCAL_M] / [screenTopWidthM] 这类
 * 对外函数都已经换算到装配根；只有 [RIGHT_LOCAL] / [UP_LOCAL] / [NORMAL_LOCAL] 是纯方向，
 * 不受均匀缩放影响。
 *
 * 屏幕玻璃是**上宽下窄的等腰梯形**：高 0.297 m、上底 0.398 m、下底 0.347 m
 * （模型局部，`console.glb` 网格实测，1 mm 扫描线）。
 *
 * ## 2026-12-04 起：屏面是平台面板（矩形载体 + 梯形底色）
 *
 * 用户拍板把这块屏改成与平板同一套**平台托管面板**（`AttachmentPanel` + Compose），
 * 换来真正的矢量文字、可滚动列表与平台自带的指向点 / 点击派发。
 *
 * 面板的**载体**只能是矩形，但面板里的底色可以是任意形状，所以取**梯形外接矩形**
 * （宽度 = 玻璃上底，见 [panelWidthM]），再把 Compose 底色裁成梯形
 * （[visibleWidthRatioAt] 给出每一行的可见宽度比）：
 * 屏的暗色区域正好铺满整块玻璃，不再是"矩形塞在梯形里、上缘两侧露出两个三角"。
 *
 * 2026-12-04 第二轮（用户："屏幕太小了，尽量占据更多梯形显示屏区域"）之前是
 * **内接矩形**（宽度 = 玻璃下底）：屏只占玻璃面积的 93.2%，上缘两侧各留一块
 * 2.8 cm 宽的暗色三角，读起来就是"屏没填满显示区"。现在底色是梯形 ⇒ **100% 覆盖**，
 * 四角透明处露出的就是玻璃 / 边框本身，没有假色块，也没有矩形压在仪表台实体上。
 *
 * 由此带来两条连带口径：
 * - **命中判定按行收窄**：[pointAtRay] 用 `v` 处的可见宽度换算 `u`，
 *   否则射线擦过玻璃上缘外侧也会"点到屏"；
 * - **内容区按最窄那一行取边距**：[CONTENT_RECT] 的左右边距比标签栏大，
 *   保证文字不会被梯形斜边切掉。
 *
 * 屏幕平面由 2026-12-04 对 `console.glb` 的实测给出（见 `docs/design/cockpit-console-screen.md`）：
 *
 * | 量 | 局部值 |
 * | --- | --- |
 * | 中心（梯形平面内中心，落在玻璃面上） | `(0.06426, 0.00103, 0.00061)` m |
 * | 右方向（屏幕从左到右） | `(0, 0, −1)` |
 * | 上方向（屏幕从下到上） | `(−0.904793, 0.425851, 0)` |
 * | 法线（指向玩家） | `(0.425851, 0.904793, 0)` |
 * | 上底（宽边）× 高 | `0.398 × 0.297` m |
 * | 下底（窄边） | `0.347` m |
 *
 * ## UV 口径
 *
 * `u` 从左到右、`v` **从上到下**（0 = 贴图第一行）。贴图是 `Bitmap` 直接画出来的，
 * 与 HUD 面板同一套光栅化约定，所以命中判定与画面不会上下颠倒。
 */
object ConsoleScreenLayout {

    /**
     * 屏幕上底（宽边）宽度（米，`console.glb` 模型局部实测）。
     *
     * 测量方法：把 33 个共面三角（法线对齐 `(0.426, 0.905, 0)`、平面偏移 ≈ 28 mm）投影到
     * 屏幕平面内，按 1 mm 扫描线取每一行的左右边界 —— 宽度从下到上单调变宽，
     * 斜率 0.173 m/m，两端按线性外推得 `0.347 → 0.398`。
     */
    const val SCREEN_TOP_WIDTH_M: Float = 0.398f

    /** 屏幕下底（窄边）宽度（米，模型局部实测；同样是线性外推，不是圆角处的实测值）。 */
    const val SCREEN_BOTTOM_WIDTH_M: Float = 0.347f

    /** 梯形高（米，模型局部实测）：上底到下底 0.297 m（扫描线共 297 行）。 */
    const val SCREEN_HEIGHT_M: Float = 0.297f

    /**
     * 下底 / 上底（无量纲）：`0.347 / 0.398 ≈ 0.872`。
     *
     * 屏底色的梯形斜边就是这个比值：上缘满宽、下缘 87.2%。
     * **只在这里算一次**，Compose 画路径与命中判定取宽度都用它。
     */
    val SCREEN_BOTTOM_TO_TOP_RATIO: Float get() = SCREEN_BOTTOM_WIDTH_M / SCREEN_TOP_WIDTH_M

    /**
     * 屏幕面在可视面内缩的比例。
     *
     * 0.98：实测边界是"暗色玻璃外沿"，直接铺满会压到 1–2 mm 的边框与圆角；
     * 内缩 2% 后仍完全落在梯形内（窄边 1 mm 级余量），又不会让屏幕明显变小。
     * 内容本身另有边距（标签栏从 u=0.03 起、内容区 0.065..0.935）。
     */
    const val SCREEN_FILL_RATIO: Float = 0.98f

    /**
     * 版式基准宽度（"版式像素"）。
     *
     * 原来它是贴图宽度；2026-12-04 屏面改成平台面板之后贴图没有了，
     * 但**版式常量与命中半径都还是按这块 512 宽的虚拟画布写的**，
     * 真实像素尺寸由 `ConsolePanelSpec`（930 × 796）负责。
     */
    const val TEXTURE_WIDTH_PX: Int = 512

    /**
     * 版式基准高度（"版式像素"）：**由面板宽高比派生**，不单独拍一个数。
     *
     * 面板载体是梯形外接矩形（宽 0.427 m、高 0.319 m，宽高比 1.34），按同一比例给出
     * 约 382；绘制与命中换算用同一个像素尺度，示意图里的圆才是圆。
     * 只写死 384 会让圆在横向上被压扁 —— 宽高比一变就必须重新派生。
     */
    val TEXTURE_HEIGHT_PX: Int =
        Math.round(TEXTURE_WIDTH_PX * (screenHeightM() / panelWidthM())).toInt()

    /** 屏幕中心（仪表台局部，米）：梯形平面中心，落在玻璃面上（不含 [SCREEN_LIFT_M]）。 */
    val CENTER_LOCAL_M: DoubleVec3 = DoubleVec3(0.06426, 0.00103, 0.00061)

    /** 屏幕右方向（仪表台局部，单位向量）。 */
    val RIGHT_LOCAL: DoubleVec3 = DoubleVec3(0.0, 0.0, -1.0)

    /** 屏幕上方向（仪表台局部，单位向量：指向仪表台后上方，即屏幕的宽边一侧）。 */
    val UP_LOCAL: DoubleVec3 = DoubleVec3(-0.904793, 0.425851, 0.0)

    /** 屏幕法线（仪表台局部，单位向量；指向玩家）。 */
    val NORMAL_LOCAL: DoubleVec3 = DoubleVec3(0.425851, 0.904793, 0.0)

    /**
     * 屏幕面沿法线抬起的高度（米）。
     *
     * 3 mm：实测玻璃面在法线方向的偏移跨 0.8 mm（0.0280..0.0288，微凹），
     * 共面会 z-fighting；3 mm 在 0.5 m 视距上约 0.34° 的视差，
     * 肉眼读成"贴在屏幕上的一层光"，不会读成悬浮。
     */
    const val SCREEN_LIFT_M: Float = 0.003f * CockpitLayout.CONSOLE_RATIO

    /**
     * 屏幕实际**上底**宽度（米，装配根口径）：模型实测 × 缩放 × [SCREEN_FILL_RATIO]。
     *
     * 这就是平台面板**载体**的宽度（梯形外接矩形）；屏底色的窄边由
     * [visibleWidthRatioAt] 在 Compose 里收窄，不需要另建网格。
     */
    fun screenTopWidthM(): Float = SCREEN_TOP_WIDTH_M * CockpitLayout.CONSOLE_SCALE * SCREEN_FILL_RATIO

    /**
     * 屏幕实际**下底**宽度（米，装配根口径）：模型实测 × 缩放 × [SCREEN_FILL_RATIO]。
     *
     * 它是**面板底色的窄边**：面板载体是梯形外接矩形（[panelWidthM]），
     * 屏底的暗色只铺到这条宽度（见 [visibleWidthRatioAt]）。
     */
    fun screenBottomWidthM(): Float = SCREEN_BOTTOM_WIDTH_M * CockpitLayout.CONSOLE_SCALE * SCREEN_FILL_RATIO

    /**
     * 平台面板载体的宽度（米，装配根口径）= 玻璃**上底**宽度（梯形外接矩形）。
     *
     * 载体是矩形、底色是梯形：[visibleWidthRatioAt] 给出每一行的可见宽度比，
     * 四角透明处露出的是玻璃 / 边框本身。面板内的 UV 横向 0..1 对应这整条宽度。
     */
    fun panelWidthM(): Float = screenTopWidthM()

    /** 平台面板载体的高度（米，装配根口径）= 玻璃高。 */
    fun panelHeightM(): Float = screenHeightM()

    /**
     * `v` 处可见宽度占面板宽度的比例（1 = 上缘满宽，[SCREEN_BOTTOM_TO_TOP_RATIO] = 下缘）。
     *
     * 三处共用：Compose 画梯形底色路径、命中判定按行收窄、内容区的边距上限。
     *
     * @param v 纵向 UV（0 = 上缘 / 宽边，1 = 下缘 / 窄边）；超界被钳住
     * @return 0.872..1
     */
    fun visibleWidthRatioAt(v: Float): Float {
        val ratio = SCREEN_BOTTOM_TO_TOP_RATIO
        return 1f - (1f - ratio) * v.coerceIn(0f, 1f)
    }

    /**
     * `v` 处可见区域在 UV 上的左边界（右边界对称：`1 − 本值`）。
     *
     * @param v 纵向 UV（0 = 上缘）
     */
    fun visibleU0At(v: Float): Float = 0.5f - visibleWidthRatioAt(v) * 0.5f

    /** 屏幕实际高度（米，装配根口径）：模型实测 × 缩放 × [SCREEN_FILL_RATIO]。 */
    fun screenHeightM(): Float = SCREEN_HEIGHT_M * CockpitLayout.CONSOLE_SCALE * SCREEN_FILL_RATIO

    /**
     * 屏幕中心（含模型缩放 / 落位抬升 / 沿法线的抬升，**装配根坐标**）。
     *
     * 两步换算与 `CockpitLayout.trayToAssembly` 同一顺序：先乘缩放、再加 `CONSOLE_LIFT_M`，
     * 最后沿法线抬 3 mm。顺序反了会跟着抬 `lift × (scale − 1)`，屏幕会离开玻璃几个毫米。
     */
    fun liftedCenterLocalM(): DoubleVec3 {
        val scale = CockpitLayout.CONSOLE_SCALE.toDouble()
        return DoubleVec3(
            x = CENTER_LOCAL_M.x * scale + NORMAL_LOCAL.x * SCREEN_LIFT_M,
            y = CENTER_LOCAL_M.y * scale + CockpitLayout.CONSOLE_LIFT_M + NORMAL_LOCAL.y * SCREEN_LIFT_M,
            z = CENTER_LOCAL_M.z * scale + NORMAL_LOCAL.z * SCREEN_LIFT_M,
        )
    }

    /** 屏幕面上的一个点（UV：`u` 左→右、`v` 上→下，均 0..1）。 */
    data class Point(val u: Float, val v: Float)

    /** 屏幕 UV 上的一个矩形（`u0 < u1`、`v0 < v1`）。 */
    data class Rect(val u0: Float, val v0: Float, val u1: Float, val v1: Float) {

        /** 点是否落在矩形内（含边界）。 */
        fun contains(point: Point): Boolean =
            point.u in u0..u1 && point.v in v0..v1
    }

    /** 一帧点击命中的东西（语义，不是坐标）。 */
    sealed interface Hit {

        /** 点在标签栏外 / 内容区空白处：什么也不做。 */
        data object None : Hit

        /** 切到这个标签页。 */
        data class Tab(val tab: ConsoleScreenTab) : Hit

        /** 「定位」页点中一颗星球。 */
        data class Planet(val bodyId: String) : Hit

        /** 「驾驶」页点「开始自动驾驶」。 */
        data object StartAutopilot : Hit

        /** 「驾驶」页点「停止自动驾驶」。 */
        data object StopAutopilot : Hit

        /** 「驾驶」页右下角点「起飞 / 降落」（天体世界里才有这一格）。 */
        data class SurfaceAction(val action: ConsoleSurfaceAction) : Hit
    }

    /** 顶部标签栏的三个标签矩形（顺序与 [ConsoleScreenTab.entries] 一致）。 */
    val TAB_RECTS: List<Pair<ConsoleScreenTab, Rect>> =
        ConsoleScreenTab.entries.mapIndexed { index, tab ->
            val width = (TAB_BAR_U1 - TAB_BAR_U0) / ConsoleScreenTab.entries.size
            val u0 = TAB_BAR_U0 + width * index
            tab to Rect(u0 + TAB_GAP_U * 0.5f, TAB_BAR_V0, u0 + width - TAB_GAP_U * 0.5f, TAB_BAR_V1)
        }

    /**
     * 内容区（标签栏以下）的 UV 范围。
     *
     * 左右边距取 6.5%：梯形最窄的一行（v = 0.96，可见宽度比 0.877）的边界在
     * u = 0.0615，再往里留 0.4% 余量 —— 文字不会被斜边切掉。
     * 比旧内接矩形版的 4% 略大，但面板整体宽了 14.7%，**净宽度反而增加约 8%**。
     */
    val CONTENT_RECT: Rect = Rect(0.065f, TAB_BAR_V1 + 0.02f, 0.935f, 0.96f)

    /**
     * 「驾驶」页底部**按钮行**的 UV 上下边界（用户 2026-12-05 版式调整）。
     *
     * 整行从 0.82..0.94 上移到 0.79..0.895：屏底要留给「当前状态」那一行文字。
     * 原来状态行写在 0.965（越过内容区下边界 0.96），Compose 会把它裁掉一半 ——
     * 截图里读到的就是这么一行"手动驾驶中"被切掉下半截。
     *
     * 0.79..0.895 在 319 mm 高的面板上约 33 mm，与旧按钮高度（35 mm）同量级。
     */
    private const val BUTTON_ROW_V0 = 0.79f

    /** 按钮行下边界（见 [BUTTON_ROW_V0]）。 */
    private const val BUTTON_ROW_V1 = 0.895f

    /** 「开始自动驾驶」按钮的 UV 矩形（左缘让开底部斜边：v = 0.895 处可见 u0 = 0.062）。 */
    val START_BUTTON_RECT: Rect = Rect(0.07f, BUTTON_ROW_V0, 0.31f, BUTTON_ROW_V1)

    /** 「停止自动驾驶」按钮的 UV 矩形。 */
    val STOP_BUTTON_RECT: Rect = Rect(0.35f, BUTTON_ROW_V0, 0.59f, BUTTON_ROW_V1)

    /**
     * 「起飞 / 降落」按钮的 UV 矩形（右下角；天体世界里才画、才可点）。
     *
     * 右缘取 0.93，与内容区右边界 0.935 留 0.5% 余量；左缘 0.63 与「停止」之间留 4%。
     * 比前两个按钮宽（0.30 vs 0.24）是有意的：它是**引导性**动作，也是玩家低头时
     * 第一眼要找的那一格。
     */
    val SURFACE_BUTTON_RECT: Rect = Rect(0.63f, BUTTON_ROW_V0, 0.93f, BUTTON_ROW_V1)

    /**
     * 「驾驶」页屏底**状态行**的 UV 上边界（贴着按钮行下方）。
     *
     * 0.905..0.96 ≈ 17.5 mm，够放一行 11 mm 的字（行高约 14 mm）。
     * 下边界取 [CONTENT_RECT] 的 0.96，那里可见宽度仍比 1 小 12.8%，左缘在 u = 0.0615，
     * 文字从 0.07 起不会被梯形斜边切到。
     */
    const val STATUS_V0: Float = 0.905f

    /**
     * 屏幕平面与一条射线的交点（**仪表台装配根坐标**）。
     *
     * 先求射线与无限平面的交点，再投影到屏幕的右 / 上方向换算成 UV。
     * 落在**梯形屏面**之外返回 `null`（载体矩形四角的透明区不算屏；否则射线擦过
     * 仪表台边缘也会"点到屏幕"）。
     *
     * ⚠️ 只接受**从玩家一侧（正面）射入**的射线：`NORMAL_LOCAL` 指向玩家，
     * 所以合法射线沿法线的分量必须是**负**的（射线朝玻璃里走）。判据写反过一次
     * （`denominator > 0`），结果手柄从玩家手里发出的每一条射线都被当成"背面"
     * 丢弃，实际点击永远点不中（见 `docs/bugs/BUG-0265-console-screen-ray-rejects-front-face.md`）。
     *
     * @param originLocalM 射线起点（装配根，米）
     * @param directionLocal 射线方向（装配根；不必归一化，但不能退化为 0）
     * @return 屏幕 UV；不相交 / 从背面打 / 相交在屏幕外 / 方向退化时返回 `null`
     */
    fun pointAtRay(originLocalM: Vec3, directionLocal: Vec3): Point? {
        val normal = Vec3(NORMAL_LOCAL.x.toFloat(), NORMAL_LOCAL.y.toFloat(), NORMAL_LOCAL.z.toFloat())
        val denominator = Vec3.dot(directionLocal, normal)
        // 背面 / 平行：-0.05 相当于与屏幕夹角小于约 3°，那个角度本来就点不准
        if (!denominator.isFinite() || denominator >= -0.05f) return null
        val center = liftedCenterLocalM()
        val toCenter =
            Vec3(
                center.x.toFloat() - originLocalM.x,
                center.y.toFloat() - originLocalM.y,
                center.z.toFloat() - originLocalM.z,
            )
        val distance = Vec3.dot(toCenter, normal) / denominator
        if (!distance.isFinite() || distance <= 0f) return null
        val hit = originLocalM + directionLocal * distance
        val offset =
            Vec3(
                hit.x - center.x.toFloat(),
                hit.y - center.y.toFloat(),
                hit.z - center.z.toFloat(),
            )
        val right = Vec3(RIGHT_LOCAL.x.toFloat(), RIGHT_LOCAL.y.toFloat(), RIGHT_LOCAL.z.toFloat())
        val up = Vec3(UP_LOCAL.x.toFloat(), UP_LOCAL.y.toFloat(), UP_LOCAL.z.toFloat())
        val height = screenHeightM()
        val alongRight = Vec3.dot(offset, right)
        val alongUp = Vec3.dot(offset, up)
        // v 从上往下量：屏幕上边缘（+up，宽边）对应 v = 0
        val v = 0.5f - alongUp / height
        if (v < 0f || v > 1f) return null
        // 底色是梯形：横向按这一行的可见宽度换算，矩形四角（透明）不算屏面
        val u = 0.5f + alongRight / (panelWidthM() * visibleWidthRatioAt(v))
        if (u < 0f || u > 1f) return null
        return Point(u, v)
    }

    /**
     * 命中判定（纯函数）。
     *
     * @param page 当前内容页（决定「定位」页的星球位置与「驾驶」页的按钮状态）
     * @param point 屏幕 UV
     * @return 语义命中；空白处 [Hit.None]
     */
    fun hitTest(page: ConsoleScreenPage, point: Point): Hit {
        // 梯形之外（载体矩形四角的透明区）不算屏面：那里露出的是玻璃 / 边框
        val edgeU = visibleU0At(point.v)
        if (point.u < edgeU || point.u > 1f - edgeU) return Hit.None
        TAB_RECTS.firstOrNull { (_, rect) -> rect.contains(point) }?.let { (tab, _) ->
            return Hit.Tab(tab)
        }
        return when (page.tab) {
            ConsoleScreenTab.INFO -> Hit.None
            ConsoleScreenTab.NAVIGATION -> {
                val body = planetAt(page.navigation, point) ?: return Hit.None
                Hit.Planet(body.id)
            }
            ConsoleScreenTab.AUTOPILOT -> {
                val surface = page.surfaceButton
                when {
                    page.autopilot.canStart && START_BUTTON_RECT.contains(point) -> Hit.StartAutopilot
                    page.autopilot.canStop && STOP_BUTTON_RECT.contains(point) -> Hit.StopAutopilot
                    // 起降按钮只有可点时才接命中（置灰 = 点了什么也不做，与其它按钮一致）
                    surface != null && surface.enabled && SURFACE_BUTTON_RECT.contains(point) ->
                        Hit.SurfaceAction(surface.action)
                    else -> Hit.None
                }
            }
        }
    }

    /** 示意图圆心（贴图像素）。 */
    fun navDiagramCenterPx(): Pair<Float, Float> =
        TEXTURE_WIDTH_PX * NAV_DIAGRAM_CENTER_U to TEXTURE_HEIGHT_PX * NAV_DIAGRAM_CENTER_V

    /** 示意图半径（贴图像素）：取宽高限制中较小者，保证是正圆。 */
    fun navDiagramRadiusPx(): Float =
        minOf(TEXTURE_WIDTH_PX * NAV_DIAGRAM_RADIUS_U, TEXTURE_HEIGHT_PX * NAV_DIAGRAM_RADIUS_V)

    /**
     * 一颗星球在贴图上的像素坐标（绘制与命中**共用**这一处）。
     *
     * @param body 星球
     * @return `(x, y)` 像素；调用方负责换算 UV 或直接画
     */
    fun navBodyRadiusPx(body: ConsoleNavBody): Float = minOf(
        0.0024f * CockpitLayout.CONSOLE_RATIO * TEXTURE_WIDTH_PX / panelWidthM(),
        navDiagramRadiusPx() * (1f - NAV_ORBIT_INNER) * body.bodyFraction,
    )

    fun planetPixelOf(body: ConsoleNavBody): Pair<Float, Float> {
        val parent = parentPixelOf(body)
        val moon = body.moon ?: return parent
        val bodyPx = navBodyRadiusPx(body)
        val radius = moon.distance(bodyPx)
        return parent.first + moon.x * radius to parent.second - moon.y * radius
    }

    /** 主星坐标系下的点。卫星用这个圆心绘制局部轨道。 */
    fun parentPixelOf(body: ConsoleNavBody): Pair<Float, Float> {
        val (centerX, centerY) = navDiagramCenterPx()
        if (body.isCenter) return centerX to centerY
        val radius = navDiagramRadiusPx() * (NAV_ORBIT_INNER + (1f - NAV_ORBIT_INNER) * body.orbitFraction)
        return centerX + radius * cos(body.angleRadians) to centerY + radius * sin(body.angleRadians)
    }

    /**
     * UV 点落在哪颗星球的命中圈里（像素距离，避免 UV 横竖比例把圆压成椭圆）。
     *
     * @param page 定位页
     * @param point 屏幕 UV
     * @return 命中的星球；没有返回 `null`
     */
    fun planetAt(page: ConsoleNavigationPage, point: Point): ConsoleNavBody? {
        val x = point.u * TEXTURE_WIDTH_PX
        val y = point.v * TEXTURE_HEIGHT_PX
        var best: ConsoleNavBody? = null
        var bestDistance = PLANET_HIT_RADIUS_PX
        page.bodies.forEach { body ->
            val (px, py) = planetPixelOf(body)
            val distance = kotlin.math.hypot((x - px).toDouble(), (y - py).toDouble()).toFloat()
            if (distance <= bestDistance) {
                best = body
                bestDistance = distance
            }
        }
        return best
    }

    /** 这个标签页在标签栏里是否处于选中态（供光栅化上色）。 */
    fun isActive(tab: ConsoleScreenTab, page: ConsoleScreenPage): Boolean = page.tab == tab

    /** 贴图 UV 上的两点距离（**像素口径**；命中圈必须用这个判，不能直接比 UV）。 */
    fun pixelDistance(point: Point, other: Point): Float =
        kotlin.math.hypot(
            ((point.u - other.u) * TEXTURE_WIDTH_PX).toDouble(),
            ((point.v - other.v) * TEXTURE_HEIGHT_PX).toDouble(),
        ).toFloat()

    // ---- 内部布局常量（UV / 像素口径） ------------------------------------

    /** 标签栏左边界（UV）。 */
    private const val TAB_BAR_U0 = 0.03f

    /** 标签栏右边界（UV）。 */
    private const val TAB_BAR_U1 = 0.97f

    /** 标签栏上边界（UV）。 */
    private const val TAB_BAR_V0 = 0.03f

    /** 标签栏下边界（UV）。 */
    private const val TAB_BAR_V1 = 0.14f

    /** 标签之间的缝（UV）。 */
    private const val TAB_GAP_U = 0.01f

    /** 示意图圆心横向位置（UV）。 */
    private const val NAV_DIAGRAM_CENTER_U = 0.36f

    /** 示意图圆心纵向位置（UV）。 */
    private const val NAV_DIAGRAM_CENTER_V = 0.55f

    /** 示意图半径横向上限（UV）。 */
    private const val NAV_DIAGRAM_RADIUS_U = 0.30f

    /** 示意图半径纵向上限（UV）。 */
    private const val NAV_DIAGRAM_RADIUS_V = 0.36f

    /**
     * 最内圈轨道的显示半径比例：0.18。
     *
     * 不取 0：比例 0 的星球（理论上轨道为 0）会与主星点重合，点不中。
     */
    private const val NAV_ORBIT_INNER = 0.18f

    /**
     * 星球命中半径（贴图像素）：14 px。
     *
     * 贴图 512 px 对应 0.41 m，14 px ≈ 11 mm；在 0.5 m 视距上约 1.3°，
     * 比圆点本身（半径 5 px）大一圈，手指 / 手柄射线都好点中。
     */
    private const val PLANET_HIT_RADIUS_PX = 14f
}

package com.spacetraveler.cockpit

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.Planet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 中央仪表台中间附着屏的**几何 / 命中**（用户 2026-12-04 三个标签页需求）。
 *
 * 只测纯函数：屏幕平面求交、标签矩形命中、星球命中、自动驾驶按钮命中、面板尺寸口径。
 * 画出来的像素由模拟器截图取证（2026-12-04 起屏面是平台 Compose 面板，没有可 JVM 渲染的位图）。
 */
class ConsoleScreenLayoutTest {

    private val normal = Vec3(
        ConsoleScreenLayout.NORMAL_LOCAL.x.toFloat(),
        ConsoleScreenLayout.NORMAL_LOCAL.y.toFloat(),
        ConsoleScreenLayout.NORMAL_LOCAL.z.toFloat(),
    )

    /** 屏幕右方向（仪表台局部，单位向量）。 */
    private val rightLocal = Vec3(
        ConsoleScreenLayout.RIGHT_LOCAL.x.toFloat(),
        ConsoleScreenLayout.RIGHT_LOCAL.y.toFloat(),
        ConsoleScreenLayout.RIGHT_LOCAL.z.toFloat(),
    )

    /** 屏幕上方向（仪表台局部，单位向量；指向屏幕宽边一侧）。 */
    private val upLocal = Vec3(
        ConsoleScreenLayout.UP_LOCAL.x.toFloat(),
        ConsoleScreenLayout.UP_LOCAL.y.toFloat(),
        ConsoleScreenLayout.UP_LOCAL.z.toFloat(),
    )

    private fun page(tab: ConsoleScreenTab = ConsoleScreenTab.INFO): ConsoleScreenPage {
        val info =
            ConsoleInfoPage(
                positionChain = "银河系 / 太阳系 / 地球",
                coordinates = "31.2°N 121.5°E",
                speedText = "12.3 km/s",
                structureTitle = "太阳系",
                structureLines = listOf("行星 8", "中心天体 G 型黄星"),
                driveStatus = ConsoleDriveStatus.MANUAL,
            )
        val navigation =
            ConsoleNavigationPage(
                structureName = "太阳系",
                tierLabel = "行星系",
                bodies = emptyList(),
                emptyHint = null,
                selectedName = null,
            )
        val autopilot =
            ConsoleAutopilotPage(
                stops = listOf("地球", "火星"),
                currentIndex = 0,
                running = false,
                notice = null,
                canStart = true,
                canStop = false,
            )
        return ConsoleScreenPage(tab = tab, info = info, navigation = navigation, autopilot = autopilot)
    }

    /**
     * 从玩家一侧（屏幕正前方 1 m）沿法线往里打，应落在屏幕中心。
     *
     * `NORMAL_LOCAL` 指向玩家，所以"往里打"的方向是 `−normal`。
     */
    @Test
    fun `ray from the player side hits the center`() {
        val center = ConsoleScreenLayout.liftedCenterLocalM()
        val origin = Vec3(
            (center.x + normal.x).toFloat(),
            (center.y + normal.y).toFloat(),
            (center.z + normal.z).toFloat(),
        )
        val direction = Vec3(-normal.x, -normal.y, -normal.z)
        val point = ConsoleScreenLayout.pointAtRay(origin, direction)
        assertNotNull(point)
        assertEquals(0.5f, point!!.u, 0.001f)
        assertEquals(0.5f, point.v, 0.001f)
    }

    /** 从背后打：背面不接收点击（否则玩家能从仪表台背后点到屏）。 */
    @Test
    fun `ray from behind misses the screen`() {
        val center = ConsoleScreenLayout.liftedCenterLocalM()
        val origin = Vec3(
            (center.x - normal.x).toFloat(),
            (center.y - normal.y).toFloat(),
            (center.z - normal.z).toFloat(),
        )
        assertNull(ConsoleScreenLayout.pointAtRay(origin, normal))
    }

    /**
     * 面板**载体**取梯形外接矩形：宽度 = 玻璃上底（宽边），高度 = 玻璃高。
     *
     * 屏的暗色区域由 Compose 侧裁成梯形（[ConsoleScreenLayout.visibleWidthRatioAt]），
     * 所以载体矩形比玻璃下底宽也不会让暗色压到仪表台实体上 —— 四角是透明的。
     */
    @Test
    fun `panel carrier covers the trapezoid bounding box`() {
        assertEquals(ConsoleScreenLayout.screenTopWidthM(), ConsoleScreenLayout.panelWidthM(), 1e-6f)
        assertEquals(ConsoleScreenLayout.screenHeightM(), ConsoleScreenLayout.panelHeightM(), 1e-6f)
        // 可见宽度：上缘与载体同宽，下缘收窄到玻璃下底
        assertEquals(1f, ConsoleScreenLayout.visibleWidthRatioAt(0f), 1e-6f)
        assertEquals(
            ConsoleScreenLayout.screenBottomWidthM() / ConsoleScreenLayout.screenTopWidthM(),
            ConsoleScreenLayout.visibleWidthRatioAt(1f),
            1e-6f,
        )
        assertTrue(
            "下缘必须比上缘窄",
            ConsoleScreenLayout.visibleWidthRatioAt(1f) < ConsoleScreenLayout.visibleWidthRatioAt(0f),
        )
    }

    /** 梯形之外（载体四角的透明区）不接收点击，且斜边逐行往内收。 */
    @Test
    fun `hit test ignores the transparent corners`() {
        val u0Bottom = ConsoleScreenLayout.visibleU0At(0.95f)
        assertTrue("下缘斜边必须往里收", u0Bottom > ConsoleScreenLayout.visibleU0At(0f))
        // 左下角（载体里有像素、但不属于屏面）
        assertEquals(
            ConsoleScreenLayout.Hit.None,
            ConsoleScreenLayout.hitTest(page(), ConsoleScreenLayout.Point(u0Bottom * 0.5f, 0.95f)),
        )
        // 斜边内侧同一高度是屏面（空白处，但不再是"看不见的角落"）
        assertEquals(
            ConsoleScreenLayout.Hit.None,
            ConsoleScreenLayout.hitTest(page(), ConsoleScreenLayout.Point(u0Bottom + 0.01f, 0.95f)),
        )
    }

    /**
     * 射线命中按行收窄：屏幕下缘两侧的射线打空，中心行同一横向位置打中。
     *
     * 载体是矩形，若命中仍用恒定宽度，射线擦过玻璃下缘外侧也会"点到屏"。
     */
    @Test
    fun `ray outside the trapezoid misses on both sides`() {
        val center = ConsoleScreenLayout.liftedCenterLocalM()
        val width = ConsoleScreenLayout.panelWidthM()
        val height = ConsoleScreenLayout.panelHeightM()
        val direction = Vec3(-normal.x, -normal.y, -normal.z)

        fun rayAt(alongRight: Float, alongUp: Float = 0f): ConsoleScreenLayout.Point? {
            val hit =
                Vec3(
                    (center.x + rightLocal.x * alongRight + upLocal.x * alongUp).toFloat(),
                    (center.y + rightLocal.y * alongRight + upLocal.y * alongUp).toFloat(),
                    (center.z + rightLocal.z * alongRight + upLocal.z * alongUp).toFloat(),
                )
            val origin =
                Vec3(
                    (hit.x + normal.x).toFloat(),
                    (hit.y + normal.y).toFloat(),
                    (hit.z + normal.z).toFloat(),
                )
            return ConsoleScreenLayout.pointAtRay(origin, direction)
        }

        // 中心行（v = 0.5，可见宽度比 0.936）：±43% 载体宽仍落在屏面内
        val inside = rayAt(width * 0.43f)
        assertNotNull(inside)
        assertTrue(inside!!.u > 0.9f && inside.u < 1f)
        assertNull(rayAt(width * 0.49f))
        assertNull(rayAt(-width * 0.49f))
        // 靠下缘（v = 0.95，可见宽度比 0.878）：同一个 ±43% 横向位置就打空了
        assertNull(rayAt(width * 0.47f, -height * 0.45f))
    }

    /**
     * 面板声明的是**2 倍超采样**：dp 数按 `0.4 mm/dp`（平台实测系数）反解，
     * 于是世界尺寸正好是玻璃梯形的外接矩形，而像素密度翻倍到 2.5 px/mm（旧贴图是 1.2 px/mm）。
     *
     * **实体缩放必须是 1.0**：平台面板的四边形只有 `dpToLength` 报的一半（0.4 vs 0.8 mm/dp），
     * 再乘 0.5 会把屏缩成玻璃的一半（`docs/bugs/BUG-0268-console-panel-half-size.md`）。
     */
    @Test
    fun `panel spec doubles the pixel density without changing world size`() {
        assertEquals(2, ConsolePanelSpec.SUPERSAMPLE)
        assertEquals(1f, ConsolePanelSpec.CARRIER_SCALE, 1e-6f)
        // 每个 dp 就是 0.4 mm：世界尺寸与像素密度由同一个系数决定，两个方向都不会漂
        assertEquals(0.4f, ConsolePanelSpec.PANEL_MM_PER_DP, 1e-6f)
        assertEquals(ConsolePanelSpec.PANEL_MM_PER_DP, ConsolePanelSpec.MM_PER_DP, 1e-6f)
        assertEquals(2.5f, ConsolePanelSpec.pixelsPerMillimeter(), 1e-3f)
        // 世界宽度与 ConsoleScreenLayout 的口径一致，只差"dp 取整"那半个 dp（0.2 mm）
        assertEquals(ConsoleScreenLayout.panelWidthM(), ConsolePanelSpec.widthM(), 5e-4f)
        assertEquals(ConsoleScreenLayout.panelHeightM(), ConsolePanelSpec.heightM(), 5e-4f)
        // 2 倍 dp 之后仍然是同一个宽高比，圆形不会被拉成椭圆
        assertEquals(
            ConsoleScreenLayout.panelWidthM() / ConsoleScreenLayout.panelHeightM(),
            ConsolePanelSpec.WIDTH_DP.toFloat() / ConsolePanelSpec.HEIGHT_DP,
            5e-3f,
        )
    }

    /** 三个标签页的矩形互不重叠，且点各自中心命中自己。 */
    @Test
    fun `tab rectangles map to their own tabs`() {
        val current = page()
        val tabs = ConsoleScreenLayout.TAB_RECTS
        assertEquals(3, tabs.size)
        tabs.forEach { (tab, rect) ->
            val point = ConsoleScreenLayout.Point((rect.u0 + rect.u1) * 0.5f, (rect.v0 + rect.v1) * 0.5f)
            assertEquals(ConsoleScreenLayout.Hit.Tab(tab), ConsoleScreenLayout.hitTest(current, point))
        }
    }

    /** 「定位」页：星球画在哪就点得中哪里（绘制与命中同一处圆心）。 */
    @Test
    fun `planet hit uses the same pixel center as drawing`() {
        val body =
            ConsoleNavBody(
                id = "地球",
                name = "地球",
                kindLabel = "岩石行星",
                orbitFraction = 0.5f,
                angleRadians = 0f,
                selected = false,
            )
        val navigation =
            ConsoleNavigationPage(
                structureName = "太阳系",
                tierLabel = "行星系",
                bodies = listOf(body, body.copy(id = "太阳", isCenter = true)),
                emptyHint = null,
                selectedName = null,
            )
        val current = page(tab = ConsoleScreenTab.NAVIGATION).copy(navigation = navigation)
        val (px, py) = ConsoleScreenLayout.planetPixelOf(body)
        val point = ConsoleScreenLayout.Point(
            px / ConsoleScreenLayout.TEXTURE_WIDTH_PX,
            py / ConsoleScreenLayout.TEXTURE_HEIGHT_PX,
        )
        assertEquals(ConsoleScreenLayout.Hit.Planet("地球"), ConsoleScreenLayout.hitTest(current, point))
        val (cx, cy) = ConsoleScreenLayout.navDiagramCenterPx()
        val center = ConsoleScreenLayout.Point(
            cx / ConsoleScreenLayout.TEXTURE_WIDTH_PX,
            cy / ConsoleScreenLayout.TEXTURE_HEIGHT_PX,
        )
        assertEquals(ConsoleScreenLayout.Hit.Planet("太阳"), ConsoleScreenLayout.hitTest(current, center))
    }

    /** 「自动驾驶」页：开始 / 停止按钮按状态分别可点。 */
    @Test
    fun `autopilot buttons follow canStart and canStop`() {
        val startPage = page(tab = ConsoleScreenTab.AUTOPILOT)
        val startPoint = centerOf(ConsoleScreenLayout.START_BUTTON_RECT)
        assertEquals(ConsoleScreenLayout.Hit.StartAutopilot, ConsoleScreenLayout.hitTest(startPage, startPoint))

        val runningPage =
            startPage.copy(
                autopilot = startPage.autopilot.copy(running = true, canStart = false, canStop = true),
            )
        val stopPoint = centerOf(ConsoleScreenLayout.STOP_BUTTON_RECT)
        assertEquals(ConsoleScreenLayout.Hit.StopAutopilot, ConsoleScreenLayout.hitTest(runningPage, stopPoint))
        // 已在跑时「开始」不可点，按下去什么也不做
        assertEquals(ConsoleScreenLayout.Hit.None, ConsoleScreenLayout.hitTest(runningPage, startPoint))
    }

    /** 轨道显示比例：单调、开方压缩、越界安全。 */
    @Test
    fun `orbit fraction is monotonic and defensive`() {
        val inner = consoleNavOrbitFraction(0.39, 30.0)
        val outer = consoleNavOrbitFraction(30.0, 30.0)
        assertTrue(inner in 0f..1f)
        assertTrue(outer in 0f..1f)
        assertTrue(inner < outer)
        assertEquals(1f, outer, 1e-6f)
        assertEquals(0f, consoleNavOrbitFraction(1.0, 0.0), 1e-6f)
    }

    // ---- 起降按钮 / 慢闪（用户 2026-12-05 需求）---------------------------------

    /**
     * 不在天体世界 ⇒ 没有这一格按钮（"飞船不在天体世界时，不显示起飞/降落按钮"）。
     */
    @Test
    fun `surface button is absent outside a celestial world`() {
        assertNull(consoleSurfaceButtonOf(inCelestialWorld = false, docked = false, takingOff = false, canLand = true, guideEnabled = true))
        assertNull(consoleSurfaceButtonOf(inCelestialWorld = false, docked = true, takingOff = false, canLand = false, guideEnabled = true))
    }

    /**
     * 在天体世界里飞行：只有「降落」，可点与否只看 `canLand`（高度 / 地形判定）。
     */
    @Test
    fun `landing button follows canLand`() {
        val ready = consoleSurfaceButtonOf(inCelestialWorld = true, docked = false, takingOff = false, canLand = true, guideEnabled = true)
        assertEquals(ConsoleSurfaceAction.LAND, ready?.action)
        assertTrue(ready!!.enabled)
        assertTrue("引导开启且可点 ⇒ 慢闪", ready.guide)

        val tooHigh = consoleSurfaceButtonOf(inCelestialWorld = true, docked = false, takingOff = false, canLand = false, guideEnabled = true)
        assertEquals(ConsoleSurfaceAction.LAND, tooHigh?.action)
        assertTrue("不满足条件 ⇒ 置灰", !tooHigh!!.enabled)
        assertTrue("置灰不慢闪", !tooHigh.guide)
    }

    /**
     * 停靠态换成「起飞」；起飞流程中置灰（防重复点击）；流程结束后又回到「降落」。
     */
    @Test
    fun `takeoff button is exclusive and disabled during the climb`() {
        val docked = consoleSurfaceButtonOf(inCelestialWorld = true, docked = true, takingOff = false, canLand = false, guideEnabled = true)
        assertEquals(ConsoleSurfaceAction.TAKEOFF, docked?.action)
        assertTrue("停靠时可点", docked!!.enabled)
        assertTrue("可点 ⇒ 慢闪提醒", docked.guide)

        val climbing = consoleSurfaceButtonOf(inCelestialWorld = true, docked = false, takingOff = true, canLand = false, guideEnabled = true)
        assertEquals(ConsoleSurfaceAction.TAKEOFF, climbing?.action)
        assertTrue("起飞流程中置灰", !climbing!!.enabled)
        assertTrue("流程中不闪", !climbing.guide)

        val finished = consoleSurfaceButtonOf(inCelestialWorld = true, docked = false, takingOff = false, canLand = false, guideEnabled = true)
        assertEquals("起飞完成后回到降落按钮", ConsoleSurfaceAction.LAND, finished?.action)
    }

    /** 关掉「开启操作引导」⇒ 慢闪取消，绿色 / 灰色判定不变。 */
    @Test
    fun `guide switch only disables the blinking`() {
        val noGuide = consoleSurfaceButtonOf(inCelestialWorld = true, docked = true, takingOff = false, canLand = false, guideEnabled = false)
        assertEquals(ConsoleSurfaceAction.TAKEOFF, noGuide?.action)
        assertTrue("仍然可点", noGuide!!.enabled)
        assertTrue("只是不闪", !noGuide.guide)
    }

    /**
     * 起飞完成后的静默期：0–5999 ms 内按钮仍绿色可点、但**不闪**；6000 ms 起恢复慢闪。
     *
     * 需求原话"起飞一完成就闪"会读成"刚起飞就催降落"，用户 2026-12-05 选 6 s 静默期。
     */
    @Test
    fun `takeoff completion quiets the guidance for six seconds`() {
        assertTrue("没有刚完成的起飞 ⇒ 不静默", !takeoffGuideQuiet(null))
        assertTrue("刚完成 ⇒ 静默", takeoffGuideQuiet(0))
        assertTrue("静默期最后一毫秒", takeoffGuideQuiet(TAKEOFF_GUIDE_QUIET_MS - 1))
        assertTrue("整 6 s ⇒ 恢复慢闪", !takeoffGuideQuiet(TAKEOFF_GUIDE_QUIET_MS))
        assertTrue("时钟回拨按不静默处理", !takeoffGuideQuiet(-1))
    }

    /** 静默期只压慢闪：按钮照样绿色、照样能按（设置项不许变成绕过判定的后门）。 */
    @Test
    fun `takeoff quiet keeps the button green and tappable`() {
        val quiet =
            consoleSurfaceButtonOf(
                inCelestialWorld = true,
                docked = false,
                takingOff = false,
                canLand = true,
                guideEnabled = true,
                takeoffQuiet = true,
            )
        assertEquals(ConsoleSurfaceAction.LAND, quiet?.action)
        assertTrue("静默期仍可点", quiet!!.enabled)
        assertTrue("静默期不闪", !quiet.guide)
    }

    /** 标签慢闪：不在自动驾驶页 + 条件满足 + 引导开启；在页内或条件不满足时不闪。 */
    @Test
    fun `autopilot tab blinks only when the player is on another page`() {
        val button = ConsoleSurfaceButton(ConsoleSurfaceAction.LAND, enabled = true, guide = true)
        val onOtherPage = page(tab = ConsoleScreenTab.INFO).copy(surfaceButton = button)
        assertTrue(onOtherPage.autopilotTabHint())
        assertTrue("在页内看按钮闪", onOtherPage.surfaceButtonHint())

        val onAutopilotPage = onOtherPage.copy(tab = ConsoleScreenTab.AUTOPILOT)
        assertTrue("已在该页 ⇒ 标签恢复正常", !onAutopilotPage.autopilotTabHint())
        assertTrue(onAutopilotPage.surfaceButtonHint())

        val quiet = page(tab = ConsoleScreenTab.INFO).copy(surfaceButton = button.copy(guide = false))
        assertTrue(!quiet.autopilotTabHint())
        assertTrue(!quiet.surfaceButtonHint())

        val noButton = page(tab = ConsoleScreenTab.INFO)
        assertTrue(!noButton.autopilotTabHint())
        assertTrue(!noButton.surfaceButtonHint())
    }

    /** 屏底状态行的优先级：起飞 > 自动降落 > 已降落 > 自动驾驶 > 手动。 */
    @Test
    fun `drive status prefers the most specific state`() {
        assertEquals(
            ConsoleDriveStatus.AUTOPILOT_TAKEOFF,
            consoleDriveStatusOf(autopilotRunning = true, approaching = true, docked = false, takingOff = true),
        )
        assertEquals(
            ConsoleDriveStatus.AUTOPILOT_LANDING,
            consoleDriveStatusOf(autopilotRunning = true, approaching = true, docked = false, takingOff = false),
        )
        assertEquals(
            ConsoleDriveStatus.LANDED,
            consoleDriveStatusOf(autopilotRunning = true, approaching = false, docked = true, takingOff = false),
        )
        assertEquals(
            ConsoleDriveStatus.AUTOPILOT,
            consoleDriveStatusOf(autopilotRunning = true, approaching = false, docked = false, takingOff = false),
        )
        assertEquals(
            ConsoleDriveStatus.MANUAL,
            consoleDriveStatusOf(autopilotRunning = false, approaching = false, docked = false, takingOff = false),
        )
    }

    /**
     * 起降按钮接命中：可点时点得中，置灰时点了什么也不做。
     *
     * 与「开始 / 停止」同一纪律 —— 置灰按钮不该产生任何语义命中。
     */
    @Test
    fun `surface button accepts taps only when enabled`() {
        val point = centerOf(ConsoleScreenLayout.SURFACE_BUTTON_RECT)
        val ready =
            page(tab = ConsoleScreenTab.AUTOPILOT)
                .copy(surfaceButton = ConsoleSurfaceButton(ConsoleSurfaceAction.LAND, enabled = true, guide = true))
        assertEquals(
            ConsoleScreenLayout.Hit.SurfaceAction(ConsoleSurfaceAction.LAND),
            ConsoleScreenLayout.hitTest(ready, point),
        )
        val gray =
            page(tab = ConsoleScreenTab.AUTOPILOT)
                .copy(surfaceButton = ConsoleSurfaceButton(ConsoleSurfaceAction.LAND, enabled = false, guide = false))
        assertEquals(ConsoleScreenLayout.Hit.None, ConsoleScreenLayout.hitTest(gray, point))
        // 不在天体世界（没有按钮）时同一位置也只是空白
        assertEquals(ConsoleScreenLayout.Hit.None, ConsoleScreenLayout.hitTest(page(tab = ConsoleScreenTab.AUTOPILOT), point))
    }

    /**
     * 版式：三个按钮不重叠、都在按钮行内，状态行在按钮行下方且落在内容区之内。
     *
     * 这条是 2026-12-05 的回归锁 —— 旧版状态行写在 v = 0.965，越过内容区下边界 0.96，
     * 截图里那行「手动驾驶中…」被裁掉下半截。
     */
    @Test
    fun `button row and status line do not overlap`() {
        val start = ConsoleScreenLayout.START_BUTTON_RECT
        val stop = ConsoleScreenLayout.STOP_BUTTON_RECT
        val surface = ConsoleScreenLayout.SURFACE_BUTTON_RECT
        assertTrue(start.u1 < stop.u0)
        assertTrue(stop.u1 < surface.u0)
        assertTrue(surface.u1 <= ConsoleScreenLayout.CONTENT_RECT.u1)
        listOf(start, stop, surface).forEach { rect ->
            assertEquals(start.v0, rect.v0, 1e-6f)
            assertEquals(start.v1, rect.v1, 1e-6f)
        }
        assertTrue("状态行必须整段落在内容区内", ConsoleScreenLayout.STATUS_V0 < ConsoleScreenLayout.CONTENT_RECT.v1)
        assertTrue("状态行必须在按钮行下方", ConsoleScreenLayout.STATUS_V0 > start.v1)
    }

    private fun centerOf(rect: ConsoleScreenLayout.Rect): ConsoleScreenLayout.Point =
        ConsoleScreenLayout.Point((rect.u0 + rect.u1) * 0.5f, (rect.v0 + rect.v1) * 0.5f)
}

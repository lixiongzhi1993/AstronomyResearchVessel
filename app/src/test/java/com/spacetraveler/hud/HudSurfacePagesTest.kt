package com.spacetraveler.hud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import com.spacetraveler.universe.PlanetKind
import com.spacetraveler.universe.WarpTargetKind

/**
 * 天体表面四屏内容的回归锁（`hudSurfacePagesOf`）。
 *
 * 锁的是**口径**而不是画法：
 *
 * 1. 层级链第 4 级恒为脚下天体（交接单带的可能是出舱前的行星系级，照抄会变成"站在行星系上"）；
 * 2. 缺级一律 `-`，不拿上一级顶替；
 * 3. 地表没有瞄准目标 ⇒ hud-1 目标四级 `-`、hud-3 距目标 `-`（不许拿脚下天体冒充目标）；
 * 4. hud-4 是**天体表面**清单（2026-12-07 起只剩多媒体浏览器），不是舱内那四件；
 *    地表没有平板（平板是舱内装置），浏览器由这一行直接开窗口；
 * 5. 速度单位是 `m/s`（舱内是 `km/s`，共用格式会差 1000 倍）。
 */
class HudSurfacePagesTest {

    private fun context(
        chain: String? = "-/Milky Way/Sol/金星",
        body: String = "金星",
        kind: WarpTargetKind = WarpTargetKind.PLANET,
        planetKind: PlanetKind? = PlanetKind.TERRESTRIAL,
        latitude: Double? = 12.3,
        longitude: Double? = 245.6,
        vehicle: String? = null,
        speed: Double = 0.0,
        deployed: Set<HudInventoryItem> = emptySet(),
    ) = HudSurfaceContext(
        bodyName = body,
        bodyKind = kind,
        planetKind = planetKind,
        hierarchyChainText = chain,
        latitudeDegrees = latitude,
        longitudeDegrees = longitude,
        vehicleLabel = vehicle,
        speedMetersPerSecond = speed,
        deployedItems = deployed,
    )

    private fun HudSurfaceContext.locationPage(): HudLocationPage =
        hudSurfacePagesOf(this)[HudPanelSlot.HUD_1]?.page as HudLocationPage

    private fun HudSurfaceContext.flightPage(): HudFlightPage =
        hudSurfacePagesOf(this)[HudPanelSlot.HUD_3]?.page as HudFlightPage

    private fun HudSurfaceContext.celestialPage(): HudCelestialPage =
        hudSurfacePagesOf(this)[HudPanelSlot.HUD_2]?.page as HudCelestialPage

    private fun HudSurfaceContext.inventoryPage(): HudInventoryPage =
        hudSurfacePagesOf(this)[HudPanelSlot.HUD_4]?.page as HudInventoryPage

    // ---- 层级链 ----

    @Test
    fun `交接单没带链时用天体名兜底第四级`() {
        assertEquals("-/-/-/地球", hudSurfaceChainText(null, "地球"))
    }

    @Test
    fun `缺级用短横不拿上一级顶替`() {
        assertEquals("-/-/Sol/金星", hudSurfaceChainText("-/-/Sol/-", "金星"))
        assertEquals("-/-/-/金星", hudSurfaceChainText("/  /  ", "金星"))
    }

    @Test
    fun `第四级恒为脚下天体而不是交接单里的船位`() {
        // 出舱前船停在行星系层级：照抄会显示成"站在 Sol 上"
        assertEquals("-/Milky Way/Sol/金星", hudSurfaceChainText("-/Milky Way/Sol/Sol", "金星"))
    }

    @Test
    fun `完整链原样保留`() {
        assertEquals(
            "-/Milky Way/Sol/金星",
            hudSurfaceChainText("-/Milky Way/Sol/金星", "金星"),
        )
    }

    // ---- hud-1 ----

    @Test
    fun `hud-1 写位置链与经纬度`() {
        val page = context().locationPage()
        assertEquals("-/Milky Way/Sol/金星", page.currentChain)
        assertEquals("纬度 +12.3°  经度 245.6°", page.currentCoordinates)
    }

    @Test
    fun `经纬度不可得时写短横`() {
        val page = context(latitude = null, longitude = null).locationPage()
        assertEquals(HUD_CHAIN_MISSING, page.currentCoordinates)
    }

    @Test
    fun `地表没有瞄准目标时目标四级与坐标都是短横`() {
        val page = context().locationPage()
        assertEquals("-/-/-/-", page.targetChain)
        assertEquals(HUD_CHAIN_MISSING, page.targetCoordinates)
        assertEquals("无目标", page.targetState)
        assertEquals(HudEmphasis.NORMAL, page.targetEmphasis)
    }

    @Test
    fun `地表没有航线时航线链为空`() {
        assertEquals(null, context().locationPage().route)
    }

    // ---- hud-2 ----

    @Test
    fun `hud-2 是已登陆天体页并带天体名`() {
        val page = context().celestialPage()
        assertEquals(HudCelestialMode.BODY, page.mode)
        assertEquals("金星", page.name)
        assertEquals(listOf("岩石行星"), page.lines)
        assertTrue("天体页不该有轨道图", page.bodies.isEmpty())
        assertTrue("天体页底色不能为空", page.visual.bodyTintArgb != null)
    }

    @Test
    fun `气巨按细分类型画条带`() {
        val page =
            context(body = "木星", kind = WarpTargetKind.PLANET, planetKind = PlanetKind.GAS_GIANT)
                .celestialPage()
        assertEquals(listOf("气态巨行星"), page.lines)
        assertTrue(page.visual.banded)
    }

    @Test
    fun `卫星不按行星类型写`() {
        val page = context(body = "月球", kind = WarpTargetKind.MOON, planetKind = null).celestialPage()
        assertEquals(listOf("卫星"), page.lines)
    }

    // ---- hud-3 ----

    @Test
    fun `没有载具时写步行`() {
        assertEquals(HUD_SURFACE_ON_FOOT_LABEL, context().flightPage().vehicleLabel)
    }

    @Test
    fun `有载具时写载具名`() {
        assertEquals("行星飞行器", context(vehicle = "行星飞行器").flightPage().vehicleLabel)
    }

    @Test
    fun `速度用米每秒且保留一位小数`() {
        assertEquals("3.4 m/s", hudSurfaceSpeedText(3.44))
        assertEquals("0.0 m/s", hudSurfaceSpeedText(0.0))
    }

    @Test
    fun `速度非有限值时写短横`() {
        assertEquals(HUD_CHAIN_MISSING, hudSurfaceSpeedText(Double.NaN))
        assertEquals(HUD_CHAIN_MISSING, hudSurfaceSpeedText(Double.POSITIVE_INFINITY))
    }

    @Test
    fun `hud-3 距目标恒为短横`() {
        assertEquals(HUD_CHAIN_MISSING, context().flightPage().distanceText)
    }

    // ---- hud-4 ----

    @Test
    fun `hud-4 是天体表面清单`() {
        val page = context().inventoryPage()
        assertEquals(HudSceneContext.BODY_SURFACE.label, page.contextLabel)
        // 2026-12-06：地表门随矩形传送门一起退出 hud-4（回舱改走飞船尾部光束 + 中央弹窗）。
        // 2026-12-07：地表没有平板——hud-4 第一行换成「多媒体浏览器」动作行，点按直接开系统窗口；
        // 同日需求第 1 条：地表隐藏「行星飞行器」，所以清单只剩这一行。
        assertEquals(
            listOf("多媒体浏览器"),
            page.entries.map { it.label },
        )
        // 2026-12-08（R10）：按钮上不再写任何状态文字，状态只用颜色表达。
        // 一次性动作（多媒体浏览器）也不是"已放出"实体，所以 deployed 必须是 false。
        assertEquals(listOf(false), page.entries.map { it.deployed })
    }

    @Test
    fun `hud-4 的已放出状态跟着集合走`() {
        // 动作行（多媒体浏览器）永远不是"已放出"：即使集合里误塞了它，也只能是 false。
        // 这是把"一次性动作 ≠ 可部署实体"写成不变式，防止以后有人拿 deployed 集合当复用位。
        val page = context(deployed = setOf(HudInventoryItem.MEDIA_BROWSER)).inventoryPage()
        assertEquals(listOf(false), page.entries.map { it.deployed })
    }

    // ---- 四屏齐全 ----

    @Test
    fun `四个槽位各有一页`() {
        val pages = hudSurfacePagesOf(context())
        assertEquals(HudPanelSlot.entries.toSet(), pages.keys)
        assertEquals(HudPanelSlot.HUD_1, pages.getValue(HudPanelSlot.HUD_1).slot)
        assertEquals(HudPanelSlot.HUD_4, pages.getValue(HudPanelSlot.HUD_4).slot)
    }
}


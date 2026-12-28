package com.spacetraveler.readout

import com.spacetraveler.autopilot.RouteAction
import com.spacetraveler.autopilot.RouteRowState
import com.spacetraveler.autopilot.RouteSkipReason
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.landing.LandingReadout
import com.spacetraveler.landing.LandingSite
import com.spacetraveler.universe.Moon
import com.spacetraveler.universe.PlanetKind
import com.spacetraveler.universe.StarClass
import com.spacetraveler.universe.SystemCenterKind
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.math.Vec3
import com.spacetraveler.warp.WarpPhase
import com.spacetraveler.warp.WarpStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 读数文案层的回归锁（2026-11-23 引入）。
 *
 * ## 两组断言各管什么
 *
 * 1. **中文逐字复刻**：HUD / 驾驶台的既有截图、日志、旧单测都按这些串判读，
 *    搬代码时改掉一个空格就会让排查对不上。所以这里按旧实现逐字钉住。
 * 2. **英文不残留中文**：这正是本轮重构要解决的问题 —— 切到 English 之后
 *    读数里不能再出现汉字。用码点区间判，不依赖人眼看。
 *
 * 为什么用"同一个类、两种语言相邻写"的写法（而不是两个 object）：
 * 改一处翻译时另一处就在旁边，漏改会在下面第 2 组直接失败。
 */
class ReadoutTextsTest {

    private val chinese = ReadoutTexts.Chinese
    private val english = ReadoutTexts.English

    @Test
    fun displayedTripUsesTheSameLengthInBothLanguages() {
        val meters = 5_200_000.0 * 9_460_730_472_580_800.0
        assertEquals("航程 5.2 百万 ly", chinese.odometer(meters))
        assertEquals("Dist 5.2 Mly", english.odometer(meters))
        assertEquals("航程 1.5 亿 km", chinese.odometer(149_597_870_700.0))
        assertEquals("Dist 150 Gm", english.odometer(149_597_870_700.0))
    }

    @Test
    fun smallDistancesDoNotChangeTheKindOfBodyOrRoundToZeroAu() {
        val near = TargetDistance.Observed(53.2 / 149_597_870.7)
        assertEquals("观测 53.2 km", chinese.targetDistance(near))
        assertEquals("Observed 53.2 km", english.targetDistance(near))
        assertEquals("观测 79 m", chinese.targetDistance(TargetDistance.Observed(79.0 / 149_597_870_700.0)))
        val planet = WarpTarget("p", "p", WarpTargetKind.PLANET, Vec3.FORWARD, 1.0, orbitalRadiusAu = 924_000.0 / 149_597_870.7)
        val moon = planet.copy(kind = WarpTargetKind.MOON)
        assertEquals("轨道 924 千 km", targetDistanceTextOf(planet))
        assertEquals("Orbit 924,000 km", english.targetDistance(targetDistanceOf(planet)))
        assertEquals("绕母行星 924 千 km", targetDistanceTextOf(moon))
        assertEquals("绕母行星 0.02 AU", targetDistanceTextOf(moon.copy(orbitalRadiusAu = 0.02)))
        assertEquals("Moon orbit 0.02 AU", english.targetDistance(targetDistanceOf(moon.copy(orbitalRadiusAu = 0.02))))
    }

    @Test
    fun landingHeightRoundsMetresWithoutMovingTheShip() {
        val dock = LandingReadout(LandingSite.Verdict.READY, 4.9999998, 0.0, 0.0, "火星", docked = true)
        assertTrue(chinese.landingStatus(dock).contains("离地 5 m"))
        assertTrue(chinese.landingStatus(dock.copy(altitudeM = 4.49)).contains("离地 4 m"))
        assertTrue(chinese.landingStatus(dock.copy(altitudeM = 99.999999)).contains("离地 100 m"))
        assertTrue(chinese.landingStatus(dock.copy(altitudeM = 1200.0)).contains("1.2 km"))
        assertTrue(chinese.landingStatus(dock.copy(altitudeM = Double.NaN)).contains("离地 —"))
        assertEquals(4.9999998, dock.altitudeM, 0.0)
    }

    /** 断言一段文本里没有 CJK 统一表意文字（英文界面不该出现中文）。 */
    private fun assertNoChinese(text: String) {
        val han = text.firstOrNull { it.code in 0x4E00..0x9FFF }
        assertFalse("英文读数里出现了汉字「$han」：$text", han != null)
    }

    // ─────────────────────────── 中文逐字复刻 ───────────────────────────

    @Test
    fun `中文读数与旧实现逐字一致`() {
        assertEquals("航程 120 万 km", chinese.odometer(1.2e9))
        assertEquals("油门 45%", chinese.throttle(45))
        assertEquals("已悬停", chinese.motion(isStationary = true))
        assertEquals("航行中", chinese.motion(isStationary = false))
        assertEquals("所在 A / B / - / -", chinese.locationChain("A / B / - / -"))
        assertEquals("升档按住 45%", chinese.overdriveHold(45))
        assertEquals("1.5 亿 ly", chinese.lightYearDistance(1.5e8))
    }

    @Test
    fun `中文目标距离四种层级各自的词`() {
        assertEquals("观测 0.12 AU", chinese.targetDistance(TargetDistance.Observed(0.12)))
        assertEquals("轨道 0.42 AU", chinese.targetDistance(TargetDistance.Orbit(0.42)))
        assertEquals("绕母行星 384 千 km", chinese.targetDistance(TargetDistance.MoonOrbit(384.0)))
        assertEquals("1.5 亿 ly", chinese.targetDistance(TargetDistance.LightYears(1.5e8)))
    }

    @Test
    fun `中文跃迁状态覆盖各相位与门`() {
        assertEquals("未锁定目标", chinese.warpStatus(WarpStatus(WarpPhase.IDLE)))
        assertEquals(
            "已锁定 S1 A（星体，不参与跃迁）",
            chinese.warpStatus(WarpStatus(WarpPhase.IDLE, targetName = "S1 A", targetIsCelestialBody = true)),
        )
        assertEquals(
            "已锁定 S1 b（推到底升档）",
            chinese.warpStatus(WarpStatus(WarpPhase.IDLE, targetName = "S1 b")),
        )
        assertEquals(
            "对齐充能 1.2 s / 3.0 s",
            chinese.warpStatus(WarpStatus(WarpPhase.CHARGING, elapsedSeconds = 1.2, totalSeconds = 3.0)),
        )
        assertEquals(
            "抵达窗口 6.4 s · 拉回油门即抵达",
            chinese.warpStatus(WarpStatus(WarpPhase.TRANSIT, targetName = "S1", secondsLeft = 6.4)),
        )
        assertEquals(
            "已越过 目标",
            chinese.warpStatus(WarpStatus(WarpPhase.MISSED)),
        )
    }

    // ─────────────────────────── 英文不残留中文 ───────────────────────────

    @Test
    fun `英文数量与距离读数不含汉字`() {
        val texts =
            listOf(
                english.odometer(1.2e9),
                english.odometer(12.0),
                english.throttle(45),
                english.motion(isStationary = true),
                english.motion(isStationary = false),
                english.locationChain("A / B / - / -"),
                english.overdriveHold(45),
                english.lightYearDistance(1.5e8),
                english.targetDistance(TargetDistance.Observed(0.12)),
                english.targetDistance(TargetDistance.Orbit(0.42)),
                english.targetDistance(TargetDistance.MoonOrbit(384.0)),
                english.targetDistance(TargetDistance.LightYears(1.5e8)),
            )
        texts.forEach(::assertNoChinese)
    }

    @Test
    fun `英文距离用 SI 前缀且量级正确`() {
        assertEquals("Dist 1.2 Gm", english.odometer(1.2e9))
        assertEquals("Dist 3.4 Mm", english.odometer(3.4e6))
        assertEquals("Dist 1.2 km", english.odometer(1_234.0))
        assertEquals("150 Mly", english.lightYearDistance(1.5e8))
        assertEquals("1.5 kly", english.lightYearDistance(1_500.0))
        assertEquals("Orbit 0.42 AU", english.targetDistance(TargetDistance.Orbit(0.42)))
    }

    @Test
    fun `英文跃迁状态覆盖各相位且不含汉字`() {
        val statuses =
            listOf(
                WarpStatus(WarpPhase.IDLE),
                WarpStatus(WarpPhase.IDLE, targetName = "S1 A", targetIsCelestialBody = true),
                WarpStatus(WarpPhase.IDLE, targetName = "S1 b"),
                WarpStatus(WarpPhase.ALIGNING, targetName = "S1", secondsLeft = 0.4),
                WarpStatus(WarpPhase.CHARGING, elapsedSeconds = 1.2, totalSeconds = 3.0),
                WarpStatus(WarpPhase.TRANSIT, targetName = "S1", overshot = true),
                WarpStatus(WarpPhase.TRANSIT, targetName = "S1", awaitingTargetLoad = true),
                WarpStatus(WarpPhase.TRANSIT, targetName = "S1", secondsLeft = 6.4),
                WarpStatus(WarpPhase.TRANSIT, targetName = "S1", awaitingDistanceMatch = true),
                WarpStatus(WarpPhase.TRANSIT, targetName = "S1"),
                WarpStatus(WarpPhase.ARRIVED, targetName = "S1"),
                WarpStatus(WarpPhase.MISSED),
            )
        statuses.forEach { assertNoChinese(english.warpStatus(it)) }
    }

    @Test
    fun `英文跃迁面板头部与按钮不含汉字`() {
        val texts =
            listOf(
                english.warpHeadline("S1 b", "planet", null, null),
                english.warpHeadline(null, null, "PGC 41220", "cluster"),
                english.warpHeadline(null, null, null, null),
                english.warpDetail("0.42 AU", 12f, behind = false, hasTarget = true, dockedDetail = null),
                english.warpDetail("0.42 AU", 75f, behind = true, hasTarget = true, dockedDetail = null),
                english.warpDetail(null, null, behind = false, hasTarget = false, dockedDetail = "Observed 1.6 Gly · docked"),
                english.headingCandidate(null, null, null),
                english.headingCandidate("S1 b", "planet", "0.42 AU"),
                english.lockButton(locked = false),
                english.lockButton(locked = true),
                english.hudNoTarget,
                english.hudTurnToTarget,
                english.hudNotInSystem,
                english.blockedNote,
            )
        texts.forEach(::assertNoChinese)
        assertTrue(english.warpHeadline(null, null, null, null).isNotEmpty())
    }

    @Test
    fun `HUD 航线次读数的英文单复数正确`() {
        assertEquals("Draft 1 waypoint · start from the nav page", english.hudRouteNoteDraft(1))
        assertEquals("Draft 2 waypoints · start from the nav page", english.hudRouteNoteDraft(2))
        assertEquals("All 1 waypoint skipped", english.hudRouteNoteAllSkipped(1))
        assertEquals("Completed 1 waypoint · skipped=0", english.hudRouteNoteCompleted(1, 0))
        assertEquals("1 waypoint", english.hudSkipValue(1))
    }

    @Test
    fun `HUD 离面高度三档单位与两种语言`() {
        assertEquals("离面 120 m", chinese.hudContactAltitude(120.0))
        assertEquals("离面 12.5 km", chinese.hudContactAltitude(12_500.0))
        assertEquals("离面 0.020 AU", chinese.hudContactAltitude(3.0e9))

        val texts =
            listOf(
                english.hudContactAltitude(120.0),
                english.hudContactAltitude(12_500.0),
                english.hudContactAltitude(3.0e9),
            )
        texts.forEach(::assertNoChinese)
        assertEquals("Alt 120 m", english.hudContactAltitude(120.0))
        assertEquals("Alt 12.5 km", english.hudContactAltitude(12_500.0))
        assertEquals("Alt 0.020 AU", english.hudContactAltitude(3.0e9))
    }

    @Test
    fun `中心天体类型标签两种语言都非空且英文无汉字`() {
        StarClass.entries.forEach { star ->
            assertTrue("中文恒星类型不能为空：$star", chinese.starClassLabel(star).isNotEmpty())
            assertNoChinese(english.starClassLabel(star))
        }
        SystemCenterKind.entries.forEach { kind ->
            assertTrue(chinese.centerKindLabel(kind).isNotEmpty())
            assertNoChinese(english.centerKindLabel(kind))
        }
        assertEquals("G 型黄星", chinese.starClassLabel(StarClass.G))
        assertEquals("G-type yellow star", english.starClassLabel(StarClass.G))
        assertEquals("黑洞", chinese.centerKindLabel(SystemCenterKind.BLACK_HOLE))
        assertEquals("Black hole", english.centerKindLabel(SystemCenterKind.BLACK_HOLE))
    }

    @Test
    fun `英文 HUD 标签与行星计数不含汉字`() {
        val texts =
            listOf(
                english.hudTitle,
                english.hudTargetLabel,
                english.hudDockedLabel,
                english.hudTierLabel,
                english.hudBodyLabel,
                english.hudInterferenceLabel,
                english.hudSystemLabel,
                english.hudNoContactBody,
                english.hudCanShiftUp,
                english.hudEscapeAligned,
                english.hudEscapeNotAligned,
                english.hudSystemCounts(4, 1, 1),
                english.hudNoPlanets,
                english.hudHalfAngle(21.35f),
            )
        texts.forEach(::assertNoChinese)
        assertEquals("4 planets + 1 dwarf + 1 moon", english.hudSystemCounts(4, 1, 1))
        assertEquals("1 planet", english.hudSystemCounts(1, 0, 0))
        assertEquals("4 行星 + 1 矮行星 + 1 卫星", chinese.hudSystemCounts(4, 1, 1))
    }

    @Test
    fun `层级与行星类型标签两种语言都非空`() {
        WarpTargetKind.entries.forEach { kind ->
            assertTrue("中文层级名不能为空：$kind", chinese.kindLabel(kind).isNotEmpty())
            assertTrue("英文层级名不能为空：$kind", english.kindLabel(kind).isNotEmpty())
            assertNoChinese(english.kindLabel(kind))
        }
        PlanetKind.entries.forEach { kind ->
            assertTrue(chinese.planetKindLabel(kind).isNotEmpty())
            assertNoChinese(english.planetKindLabel(kind))
        }
        ThrottleTier.entries.forEach { tier ->
            assertTrue(chinese.tierShort(tier).isNotEmpty())
            assertNoChinese(english.tierShort(tier))
        }
    }

    // ─────────────────────────── 航线区与星图列表（P3-C8b） ───────────────────────────

    @Test
    fun `中文航线读数逐字保留旧措辞`() {
        assertEquals("降落", chinese.routeAction(RouteAction.LAND))
        assertEquals("飞越", chinese.routeAction(RouteAction.FLYBY))
        assertEquals("当前", chinese.routeRowState(RouteRowState.CURRENT))
        assertEquals("已跳过", chinese.routeRowState(RouteRowState.SKIPPED))
        assertEquals("扫描超时", chinese.routeSkipReason(RouteSkipReason.SCAN_TIMEOUT))
        assertEquals("谷神星:扫描超时", chinese.skipRecord("谷神星", RouteSkipReason.SCAN_TIMEOUT))
        assertEquals(
            "上次跳过=谷神星:扫描超时",
            chinese.routeLastSkip("谷神星", RouteSkipReason.SCAN_TIMEOUT),
        )
        assertEquals("提前结束=起飞超时", chinese.routeAborted(RouteSkipReason.TAKEOFF_TIMEOUT))
        assertEquals(
            "运行中 · 阶段=SEEKING 航点=2/3 跳过=1",
            chinese.routeRunning("SEEKING", 2, 3, 1),
        )
        assertEquals("已结束 · 航点=2/2 跳过=0", chinese.routeFinished(2, 0))
        assertEquals(
            "未运行 · 草稿 2 个航点（不会自动起飞，点「开始航线」才出发）",
            chinese.routeDraftIdle(2),
        )
        assertTrue(chinese.routeEmptyDraft.startsWith("未运行 · 航线为空"))
    }

    @Test
    fun `英文航线读数不含汉字且覆盖所有跳过原因`() {
        RouteSkipReason.entries.forEach { assertNoChinese(english.routeSkipReason(it)) }
        RouteAction.entries.forEach { assertNoChinese(english.routeAction(it)) }
        RouteRowState.entries.forEach { assertNoChinese(english.routeRowState(it)) }

        val texts =
            listOf(
                english.skipRecord("Ceres", RouteSkipReason.SCAN_TIMEOUT),
                english.routeLastSkip("Ceres", RouteSkipReason.SCAN_TIMEOUT),
                english.routeAborted(RouteSkipReason.TAKEOFF_TIMEOUT),
                english.routeRunning("SEEKING", 2, 3, 1),
                english.routeFinished(2, 0),
                english.routeEmptyDraft,
                english.routeDraftIdle(2),
            )
        texts.forEach(::assertNoChinese)
        assertEquals("Last skip=Ceres:scan timed out", english.routeLastSkip("Ceres", RouteSkipReason.SCAN_TIMEOUT))
    }

    @Test
    fun `星图距离与 ETA 两种语言都不含对方语言的量级词`() {
        assertEquals("1.5 亿 ly · 约 2 min 10 s", chinese.starMapDetail(1.5e8, 130.0))
        assertEquals("—", chinese.starMapEta(null))

        val detail = english.starMapDetail(1.5e8, 130.0)
        assertNoChinese(detail)
        assertTrue("英文距离用 SI 前缀：$detail", detail.contains("Mly"))
        assertTrue("英文 ETA 用 ~ ：$detail", detail.contains("~ 2 min"))
        assertEquals("—", english.starMapEta(null))

        ThrottleTier.entries.forEach { tier ->
            assertNoChinese(english.tierTitle(tier))
        }
        assertEquals(ThrottleTier.JUMP_GALACTIC.titleZh, chinese.tierTitle(ThrottleTier.JUMP_GALACTIC))
    }

    // ─────────────────────────── 专名显示名（P3-C8d） ───────────────────────────

    /**
     * 太阳系真实天体：英文全名固定、中文界面原样、数据名前缀不被吃掉。
     *
     * 这里钉的是"数据名 → 显示名"的**单向**关系：`displayName("水星") == "Mercury"`，
     * 但反查不做（`Mercury` 不是 id）。中文界面必须逐字返回 —— 否则导出存档 /
     * 航线草稿里的 bodyLabel 会与显示对不上。
     */
    @Test
    fun `真实天体专名两种语言各走一套且英文无汉字`() {
        val realBodies =
            mapOf(
                "太阳" to "The Sun",
                "水星" to "Mercury",
                "金星" to "Venus",
                "地球" to "Earth",
                "火星" to "Mars",
                "木星" to "Jupiter",
                "土星" to "Saturn",
                "天王星" to "Uranus",
                "海王星" to "Neptune",
                "谷神星" to "Ceres",
                "冥王星" to "Pluto",
                "妊神星" to "Haumea",
                "鸟神星" to "Makemake",
                "阋神星" to "Eris",
                "月球" to "The Moon",
            )
        realBodies.forEach { (canonical, translated) ->
            assertEquals("中文界面必须原样返回数据名：$canonical", canonical, chinese.displayName(canonical))
            assertEquals(translated, english.displayName(canonical))
            assertNoChinese(english.displayName(canonical))
        }
    }

    /**
     * 生成天体 / 星表名的前缀词替换：结构保留，只有词被换掉。
     *
     * 断言里带着坐标段与序号段：这两段是**身份读数**，翻译时不能丢；
     * 只允许 `(虚拟)未知行星` 这种"词汇"变英文。
     */
    @Test
    fun `生成天体与星表名的前缀词两种语言`() {
        val virtualPlanet = "(虚拟)未知行星-IV-J183742+422911-A9F2K-b"
        val virtualSystem = "(虚拟)未知行星系-III-J121503-214022-7Q3MX"
        val catalogCluster = "星系群 PGC 1014"
        val catalogRow = "星系群 PGC 1014 · 行星系 #4"

        // 中文界面：全是数据名原样（日志 / 存档的判读口径）
        assertEquals(virtualPlanet, chinese.displayName(virtualPlanet))
        assertEquals(catalogCluster, chinese.displayName(catalogCluster))

        val planet = english.displayName(virtualPlanet)
        assertTrue("虚拟标记要译成 virtual：$planet", planet.startsWith("(virtual) unknown planet-"))
        assertTrue("坐标段不能丢：$planet", planet.contains("J183742+422911"))
        assertTrue("行星序号不能丢：$planet", planet.endsWith("-b"))
        assertNoChinese(planet)

        val system = english.displayName(virtualSystem)
        assertTrue("行星系不能被拆成 planet系：$system", system.contains("planetary system"))
        assertTrue("坐标段不能丢：$system", system.contains("J121503-214022"))
        assertNoChinese(system)

        assertEquals("cluster PGC 1014", english.displayName(catalogCluster))
        val row = english.displayName(catalogRow)
        assertTrue("行内第二段也要译：$row", row.contains("planetary system #4"))
        assertNoChinese(row)

        // 中心天体类型（StarClass / SystemCenterKind 走 VirtualDesignation 的类型词）
        listOf("恒星", "中子星", "黑洞", "白矮星", "星系团", "星系", "岩石行星", "超级地球", "气态巨行星", "冰巨星", "矮行星", "卫星").forEach { type ->
            assertNoChinese(english.displayName("(虚拟)未知$type-I-J000000+000000-7Q3MX"))
        }
    }

    /**
     * 表里没有、规则也匹配不上的名字必须原样返回。
     *
     * 这是**降级路径**的锁：宁可露出一个未翻译的专名，也不能把它替换成空串 /
     * `???`（那会让"锁定的是谁"彻底不可读），更不能误伤不含中文词的真实编号。
     */
    @Test
    fun `未收录的专名与纯编号原样返回`() {
        listOf("LHS 283", "M31", "PGC 1014", "Abell 1656", "Kepler-452 b").forEach { name ->
            assertEquals(name, english.displayName(name))
        }
        assertEquals("", english.displayName(""))
    }

    // ─────────────────── 星图沙盘面板（P3-C8e） ───────────────────

    @Test
    fun `星图面板的按钮与标题两种语言都非空`() {
        assertNoChinese(english.starMapPanelTitle)
        assertNoChinese(english.starMapLockState(locked = true))
        assertNoChinese(english.starMapLockState(locked = false))
        assertNoChinese(english.starMapLockAction(locked = true))
        assertNoChinese(english.starMapLockAction(locked = false))
        assertNoChinese(english.starMapLocate)
        assertNoChinese(english.starMapReset)
        assertNoChinese(english.starMapPadIdle)
        assertNoChinese(english.starMapPadBlocked)
        assertNoChinese(english.starMapOrbitHint)
        // 中文那一份逐字不变（面板截图与调试日志按这些串判读）
        assertEquals("全息宇宙星图", chinese.starMapPanelTitle)
        assertEquals("已锁定", chinese.starMapLockState(locked = true))
        assertEquals("未锁定", chinese.starMapLockState(locked = false))
        assertEquals("锁定", chinese.starMapLockAction(locked = false))
        assertEquals("解锁", chinese.starMapLockAction(locked = true))
        assertEquals("定位", chinese.starMapLocate)
        assertEquals("复位", chinese.starMapReset)
        assertEquals("移动", chinese.starMapPadIdle)
        assertEquals("已锁定", chinese.starMapPadBlocked)
        assertEquals("拖拽旋转星图", chinese.starMapOrbitHint)
    }

    /**
     * 状态 / 提示的**全枚举**：每个变体两种语言都要出句子，英文不许有汉字。
     *
     * 这是"以后新增一种提示却忘了翻译"的唯一自动闸门（`when` 已在编译期穷举，
     * 但两种语言都写同一句中文也编译得过）。
     */
    @Test
    fun `星图状态与提示全枚举两种语言都非空且英文无汉字`() {
        val messages =
            listOf(
                StarMapMessage.LoadingCatalog,
                StarMapMessage.CatalogUnavailable,
                StarMapMessage.AimRing("850 Mly", lockedName = null),
                StarMapMessage.AimRing("850 Mly", lockedName = "星系群 PGC 1014"),
                StarMapMessage.AimRing("850 Mly", lockedName = "cluster PGC 1014"),
                StarMapMessage.Focus("1.2", "-3.4", "5.6"),
                StarMapMessage.CabinRefusedUnlock,
                StarMapMessage.CabinRefusedLock("cluster PGC 1014"),
                StarMapMessage.MovedTo(0.5, 0.0, -0.25),
                StarMapMessage.Orbit(12.0, -3.5),
                StarMapMessage.ViewRadius("1.2 Gly"),
                StarMapMessage.ZoomBlocked("cluster PGC 1014"),
                StarMapMessage.PanBlocked("cluster PGC 1014"),
                StarMapMessage.LocateBlocked("cluster PGC 1014"),
                StarMapMessage.ResetBlocked("cluster PGC 1014"),
                StarMapMessage.ZoomAtNearest,
                StarMapMessage.ZoomAtFarthest,
                StarMapMessage.NothingToLock,
                StarMapMessage.NoWarpTargetHere,
                StarMapMessage.Locked("cluster PGC 1014"),
                StarMapMessage.Unlocked,
                StarMapMessage.MirrorUnlocked,
                StarMapMessage.ShipLocated,
                StarMapMessage.ShipUnknown,
                StarMapMessage.ResetDone,
            )
        messages.forEach { message ->
            val zh = chinese.starMapMessage(message)
            val en = english.starMapMessage(message)
            assertTrue("中文状态为空：$message", zh.isNotEmpty())
            assertTrue("英文状态为空：$message", en.isNotEmpty())
            assertNoChinese(en)
        }
    }

    /** 中文状态与改前的句子逐字一致（调试回执 / 日志靠这些串判读）。 */
    @Test
    fun `星图状态的中文读数逐字保留旧措辞`() {
        assertEquals("瞄准圈 850 Mly · 未锁定", chinese.starMapMessage(StarMapMessage.AimRing("850 Mly", null)))
        assertEquals(
            "瞄准圈 850 Mly · 已锁定 星系群 PGC 1014",
            chinese.starMapMessage(StarMapMessage.AimRing("850 Mly", "星系群 PGC 1014")),
        )
        assertEquals(
            "已锁定 星系群 PGC 1014，先解锁才能缩放",
            chinese.starMapMessage(StarMapMessage.ZoomBlocked("星系群 PGC 1014")),
        )
        assertEquals("已解锁（可缩放 / 复位）", chinese.starMapMessage(StarMapMessage.MirrorUnlocked))
        assertEquals(
            "座舱拒绝了锁定 星系群 PGC 1014（对齐 / 充能 / 跃迁中不能改目标）",
            chinese.starMapMessage(StarMapMessage.CabinRefusedLock("星系群 PGC 1014")),
        )
        assertEquals("沙盘搬到 (0.50, 0.00, -0.25)", chinese.starMapMessage(StarMapMessage.MovedTo(0.5, 0.0, -0.25)))
        assertEquals("朝向 偏航 12.0° 俯仰 -3.5°", chinese.starMapMessage(StarMapMessage.Orbit(12.0, -3.5)))
        assertEquals("正在载入星系群表…", chinese.starMapMessage(StarMapMessage.LoadingCatalog))
    }

    /** 锁定名缺失时不能出现 `已锁定 null`（外部锁定可能没带名字）。 */
    @Test
    fun `锁定名缺失时提示里不出现 null`() {
        val zh = chinese.starMapMessage(StarMapMessage.ResetBlocked(null))
        val en = english.starMapMessage(StarMapMessage.ResetBlocked(null))
        assertFalse(zh.contains("null"))
        assertFalse(en.contains("null"))
        assertNoChinese(en)
    }
}

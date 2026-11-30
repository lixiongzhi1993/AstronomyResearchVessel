package com.spacetraveler.debug.command

import com.spacetraveler.flight.FlightAxis
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.hud.HudPointerSource
import com.spacetraveler.window.activity.WindowActivityTier
import com.spacetraveler.window.pages.PortholePage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 调试指令解析的回归锁。
 *
 * 为什么值得单测：调试通道的失败模式几乎都是"发出去的指令没被认出来"，
 * 而现象在模拟器上表现为"什么都没发生"——与"执行失败"分不开。
 * 把解析逐条锁住之后，`error: ...` 就是唯一的失败信号，不用再猜。
 */
class DebugCommandParserTest {

    @Test
    fun `planet 只给半角时自动挑最外侧行星`() {
        val result = DebugCommandParser.parse("planet 80")
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.PlaceNearPlanet(halfAngleDegrees = 80.0, planetIndex = null),
            ),
            result,
        )
    }

    @Test
    fun `planet 可以指定行星下标`() {
        val result = DebugCommandParser.parse("planet 80 2")
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.PlaceNearPlanet(halfAngleDegrees = 80.0, planetIndex = 2),
            ),
            result,
        )
    }

    @Test
    fun `planet 半角越界被拒绝`() {
        listOf("planet", "planet 0", "planet 90", "planet 120", "planet 80 -1").forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    @Test
    fun `land 只给高度时自动挑最外侧行星`() {
        val result = DebugCommandParser.parse("land 9")
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.PlaceAtSurface(altitudeM = 9.0, planetIndex = null),
            ),
            result,
        )
    }

    @Test
    fun `land 可以指定行星下标`() {
        val result = DebugCommandParser.parse("land 9 2")
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.PlaceAtSurface(altitudeM = 9.0, planetIndex = 2),
            ),
            result,
        )
    }

    @Test
    fun `land 可以指定落点经纬度`() {
        val result = DebugCommandParser.parse("land 150 2 23 10")
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.PlaceAtSurface(
                    altitudeM = 150.0,
                    planetIndex = 2,
                    latitudeDeg = 23.0,
                    longitudeDeg = 10.0,
                ),
            ),
            result,
        )
    }

    @Test
    fun `land 落点经纬度必须成对且落在合法范围`() {
        // 只给纬度：拒绝（否则经度悄悄取默认值，验的完全是另一个点）
        listOf(
            "land 150 2 23",
            "land 150 2 23 10 7", // 多余参数
            "land 150 2 91 10", // 纬度越界
            "land 150 2 -91 10",
            "land 150 2 23 361", // 经度越界（−180…360）
            "land 150 2 23 -181",
            "land 150 2 23 abc",
            "land 150 2 abc 10",
            "land 150 2 NaN 10",
        ).forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
        // 边界值应被接受
        listOf("land 150 2 90 180", "land 150 2 -90 -180").forEach { text ->
            assertTrue("「$text」应被接受", DebugCommandParser.parse(text) is DebugCommandParseResult.Accepted)
        }
    }

    @Test
    fun `land 经度两种写法必须归一到同一点`() {
        // −140 与 220 是同一经线；不归一就会出现"读数报 220、指令写 −140 落在别处"（缺口 #33）
        val negative = DebugCommandParser.parse("land 150 2 23 -140")
        val positive = DebugCommandParser.parse("land 150 2 23 220")
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.PlaceAtSurface(150.0, 2, 23.0, 220.0),
            ),
            negative,
        )
        assertEquals("两种写法必须落同一点", negative, positive)

        // 360 与 0 同一经线；−180 归一后是 180
        val fullTurn = DebugCommandParser.parse("land 150 2 0 360")
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.PlaceAtSurface(150.0, 2, 0.0, 0.0),
            ),
            fullTurn,
        )
        val southWest = DebugCommandParser.parse("land 150 2 0 -180")
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.PlaceAtSurface(150.0, 2, 0.0, 180.0),
            ),
            southWest,
        )
    }

    @Test
    fun `land 高度非法被拒绝`() {
        listOf("land", "land 0", "land -1", "land abc", "land 9 -1", "land 9 abc", "land NaN").forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    @Test
    fun `sun phase 接受高度角与 auto`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetSunPhase(phaseDegrees = 45.0)),
            DebugCommandParser.parse("sun phase 45"),
        )
        // 晨昏线（0）与地平线下的负角都必须能下发，否则拿不到夜面 / 日面对照
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetSunPhase(phaseDegrees = 0.0)),
            DebugCommandParser.parse("SUN PHASE 0"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetSunPhase(phaseDegrees = -14.0)),
            DebugCommandParser.parse("sun phase -14"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetSunPhase(phaseDegrees = null)),
            DebugCommandParser.parse("sun phase auto"),
        )
    }

    @Test
    fun `relief 接受三条既有途径`() {
        // A/B 取证靠这条指令在运行时切途径：同机位只变一个变量（不重装包）
        listOf("procedural", "earth-dem", "blend:60:40", "blend:0.6:0.4").forEach { id ->
            assertEquals(
                "「relief $id」应被接受",
                DebugCommandParseResult.Accepted(DebugCommand.SetTerrainRelief(id)),
                DebugCommandParser.parse("relief $id"),
            )
        }
        // 大小写与别名：与其它指令同一口径
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetTerrainRelief("earth-dem")),
            DebugCommandParser.parse("RELIEF EARTH-DEM"),
        )
    }

    @Test
    fun `relief 拒绝写错的标识`() {
        // 这些值在 `terrainReliefOf` 里会**静默退回程序化** ⇒ 必须在入口拒掉，
        // 否则现场看到的是"改了没效果"，而不是"标识打错了"
        listOf(
            "relief",
            "relief earth_dem",
            "relief blend",
            "relief blend:60",
            "relief blend:60:40:20",
            "relief blend:-1:2",
            "relief blend:0:0",
            "relief procedural earth-dem",
        ).forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    @Test
    fun `sun phase 非法输入被拒绝`() {
        listOf(
            "sun",
            "sun phase",
            "sun phase 91",
            "sun phase -91",
            "sun phase abc",
            "sun phase 45 1",
            "sun az 45",
        ).forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    @Test
    fun `moon 只给半角时取第一颗卫星`() {
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.PlaceNearMoon(halfAngleDegrees = 80.0, moonIndex = null),
            ),
            DebugCommandParser.parse("moon 80"),
        )
    }

    @Test
    fun `moon 可以指定卫星下标`() {
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.PlaceNearMoon(halfAngleDegrees = 80.0, moonIndex = 0),
            ),
            DebugCommandParser.parse("moon 80 0"),
        )
    }

    @Test
    fun `moon 半角越界被拒绝`() {
        listOf("moon", "moon 0", "moon 90", "moon 120", "moon 80 -1", "moon 80 abc").forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    @Test
    fun `star 需要正的距离`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.PlaceNearCenterBody(0.0103)),
            DebugCommandParser.parse("star 0.0103"),
        )
        listOf("star", "star 0", "star -1", "star abc").forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    @Test
    fun `arrival 默认 30 度 可以覆盖`() {
        // 产品到站约定 = 60° 全角（半角 30°，负责人 2026-11-16）
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.PlaceAtArrival(30.0)),
            DebugCommandParser.parse("arrival"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.PlaceAtArrival(25.0)),
            DebugCommandParser.parse("arrival 25"),
        )
    }

    @Test
    fun `nearstar 不接受多余参数`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.PlaceAtCenterBodySurface()),
            DebugCommandParser.parse("nearstar"),
        )
        assertTrue(DebugCommandParser.parse("nearstar 80") is DebugCommandParseResult.Rejected)
    }

    @Test
    fun `bh 直达黑洞测试行星系且不接受参数`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ArriveBlackHoleTest),
            DebugCommandParser.parse("bh"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ArriveBlackHoleTest),
            DebugCommandParser.parse("blackhole"),
        )
        assertTrue(DebugCommandParser.parse("bh 80") is DebugCommandParseResult.Rejected)
        assertTrue(DebugCommandParser.parse("black hole") is DebugCommandParseResult.Rejected)
    }

    @Test
    fun `tier 支持全部十个档位`() {
        val expected =
            mapOf(
                "sublight" to ThrottleTier.SUBLIGHT,
                "super" to ThrottleTier.SUPERCRUISE,
                "jump_stellar" to ThrottleTier.JUMP_STELLAR,
                "jump_sector" to ThrottleTier.JUMP_SECTOR,
                "jump_galactic" to ThrottleTier.JUMP_GALACTIC,
                "jump_intergalactic" to ThrottleTier.JUMP_INTERGALACTIC,
                "jump_group" to ThrottleTier.JUMP_GROUP,
                "jump_cluster" to ThrottleTier.JUMP_CLUSTER,
                "jump_supercluster" to ThrottleTier.JUMP_SUPERCLUSTER,
                "jump_observable" to ThrottleTier.JUMP_OBSERVABLE,
            )
        expected.forEach { (text, tier) ->
            assertEquals(
                "「tier $text」应映射到 $tier",
                DebugCommandParseResult.Accepted(DebugCommand.SetTier(tier)),
                DebugCommandParser.parse("tier $text"),
            )
        }
        assertTrue(DebugCommandParser.parse("tier warp9") is DebugCommandParseResult.Rejected)
        // 旧档名（2026-11-15 之前叫 jump_system / jump_galaxy）：现在不再有这一档，
        // 不要为了兼容悄悄改写成一个"差不多"的档 —— 玩家会以为调到了跃迁档
        assertTrue(DebugCommandParser.parse("tier jump_system") is DebugCommandParseResult.Rejected)
        assertTrue(DebugCommandParser.parse("tier jump_galaxy") is DebugCommandParseResult.Rejected)
    }

    @Test
    fun `warp lock 直接锁定星图目标`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.WarpLock("galaxy:home")),
            DebugCommandParser.parse("warp lock galaxy:home"),
        )
        // 目标 id 大小写敏感：解析器不许替调用方 lowercase，否则查不到键只会更迷惑
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.WarpLock("Cluster:Virgo")),
            DebugCommandParser.parse("WARP LOCK Cluster:Virgo"),
        )
        listOf("warp", "warp unlock x", "warp lock", "warp lock a b").forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    @Test
    fun `warp lock 引号包住带空格的 id`() {
        // 母星系返航目标的 id 是 `galaxy:Milky Way`（名称本身带空格）。
        // 旧实现按空白硬切 ⇒ 这条指令在调试通道里根本发不出去，只能改走 `target lock 太阳`。
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.WarpLock("galaxy:Milky Way")),
            DebugCommandParser.parse("warp lock \"galaxy:Milky Way\""),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.WarpLock("galaxy:Milky Way")),
            DebugCommandParser.parse("warp lock 'galaxy:Milky Way'"),
        )
        // 不加引号仍是两个参数：必须继续拒绝，否则会悄悄锁一个错误目标
        assertTrue(
            DebugCommandParser.parse("warp lock galaxy:Milky Way") is DebugCommandParseResult.Rejected,
        )
    }

    @Test
    fun `sky follow status 只认这一种写法`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ShowSkyFollowStatus),
            DebugCommandParser.parse("sky follow status"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ApplyProceduralSkyProbe),
            DebugCommandParser.parse("sky procedural"),
        )
        listOf("sky", "sky follow", "sky follow x", "sky follow status extra", "sky status", "sky procedural x")
            .forEach { text ->
                assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
            }
    }

    /**
     * `sky fail [星系id]`：注入"天图烘不出来"，验改黑底这条支路。
     *
     * 锁它的理由：这条指令是失败分支**唯一**能在模拟器上跑到的入口
     * （真实生成失败要 OOM）；参数拼错就退回"什么都没发生"，与"删掉的旧天还在"分不开。
     */
    @Test
    fun `sky fail 可带一个星系 id 且不多收参数`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SkyBakeFail(null)),
            DebugCommandParser.parse("sky fail"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SkyBakeFail("chart:group/1014")),
            DebugCommandParser.parse("sky fail chart:group/1014"),
        )
        listOf("sky fail a b", "sky fails").forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    /**
     * `shear curtain`：只有 normal / flip 两个字面值。
     *
     * 锁它的理由：现场验"船尾红幕"时如果拼错（`shear flip` / `shear curtain 180`），
     * 现象会是"窗口里没变化"，与"红幕根本没画出来"分不开；解析层拒绝才是唯一可靠的失败信号。
     */
    @Test
    fun `shear curtain 只认 normal 与 flip`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetShearCurtainFlip(flipped = true)),
            DebugCommandParser.parse("shear curtain flip"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetShearCurtainFlip(flipped = false)),
            DebugCommandParser.parse("shear curtain normal"),
        )
        listOf(
            "shear",
            "shear curtain",
            "shear curtain 180",
            "shear curtain flip extra",
            "shear flip",
            "shear curtain maybe",
        ).forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    /**
     * `shear tier`：只覆盖画水幕用的档位，`auto` 恢复真实档位。
     *
     * 为什么这条要单锁：它的用途是"同一姿态下逐档 A/B"，写错档位名时现象是
     * "画面没变化"，与"破碎幅度本来就看不出来"分不开。
     */
    @Test
    fun `shear tier 认档位名与 auto`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetShearCurtainTier(ThrottleTier.JUMP_OBSERVABLE)),
            DebugCommandParser.parse("shear tier observable"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetShearCurtainTier(ThrottleTier.JUMP_SECTOR)),
            DebugCommandParser.parse("shear tier jump_sector"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetShearCurtainTier(null)),
            DebugCommandParser.parse("shear tier auto"),
        )
        listOf("shear tier", "shear tier nope", "shear tier sector extra").forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    @Test
    fun `lever 只接受 0 到 1`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetThrottleLever(0.5f)),
            DebugCommandParser.parse("lever 0.5"),
        )
        listOf("lever", "lever -0.1", "lever 1.5").forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    @Test
    fun `turn 需要两个角度 单轴不超过半圈`() {
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.Turn(yawDegrees = 30f, pitchDegrees = -10f, rollDegrees = 0f),
            ),
            DebugCommandParser.parse("turn 30 -10"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.Turn(yawDegrees = 0f, pitchDegrees = 0f, rollDegrees = 45f),
            ),
            DebugCommandParser.parse("turn 0 0 45"),
        )
        listOf("turn", "turn 10", "turn 200 0", "turn 0 181").forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    @Test
    fun `face 支持 star body escape 三种目标`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.Face(FaceTarget.CENTER_BODY)),
            DebugCommandParser.parse("face star"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.Face(FaceTarget.ESCAPE_AXIS)),
            DebugCommandParser.parse("face escape"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.Face(FaceTarget.BODY, null)),
            DebugCommandParser.parse("face body"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.Face(FaceTarget.BODY, 3)),
            DebugCommandParser.parse("face body 3"),
        )
        assertTrue(DebugCommandParser.parse("face galaxy") is DebugCommandParseResult.Rejected)
    }

    @Test
    fun `空指令与 help 都返回帮助`() {
        listOf("", "   ", "help", "?", "HELP").forEach { text ->
            assertEquals("「$text」应返回帮助", DebugCommandParseResult.Help, DebugCommandParser.parse(text))
        }
    }

    @Test
    fun `大小写与多余空白不影响解析`() {
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.PlaceNearPlanet(halfAngleDegrees = 80.0, planetIndex = null),
            ),
            DebugCommandParser.parse("  PLANET   80  "),
        )
    }

    @Test
    fun `未知指令被拒绝且提示发 help`() {
        val result = DebugCommandParser.parse("teleport 1 2 3")
        assertTrue(result is DebugCommandParseResult.Rejected)
        assertTrue((result as DebugCommandParseResult.Rejected).reason.contains("help"))
    }

    @Test
    fun `hologram 支持 status center default`() {
        // 无参数 = status（与 hud / tablet / nav 的约定一致）
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.LandingDiskStatus),
            DebugCommandParser.parse("hologram"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.LandingDiskStatus),
            DebugCommandParser.parse("holo status"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.CenterLandingDisk(centered = true)),
            DebugCommandParser.parse("hologram center"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.CenterLandingDisk(centered = false)),
            DebugCommandParser.parse("hologram default"),
        )
        // 多余参数与未知子指令都要拒，否则 `hologram center 1` 会被当成成功
        assertTrue(DebugCommandParser.parse("hologram center 1") is DebugCommandParseResult.Rejected)
        assertTrue(DebugCommandParser.parse("hologram upside-down") is DebugCommandParseResult.Rejected)
    }

    @Test
    fun `landing 支持 status start cancel`() {
        // 无参数 = status（与 hud / light / nav 的约定一致）
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.LandingModeStatus),
            DebugCommandParser.parse("landing"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.LandingModeStatus),
            DebugCommandParser.parse("landing status"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.StartLanding),
            DebugCommandParser.parse("landing start"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.CancelLanding),
            DebugCommandParser.parse("landing cancel"),
        )
        // 别名 `descend` 与动词同义：踩过 path 前缀不一致的坑，这里用同一条断言锁住
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.StartLanding),
            DebugCommandParser.parse("descend start"),
        )
        // 多余参数与未知子指令都要拒，否则 `landing start 5` 会被当成"沉到 5 m"的另一种写法
        assertTrue(DebugCommandParser.parse("landing start 5") is DebugCommandParseResult.Rejected)
        assertTrue(DebugCommandParser.parse("landing sideways") is DebugCommandParseResult.Rejected)
    }

    @Test
    fun `landing hover 取一个正数高度 其余一律拒`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.HoverSurface(86.0)),
            DebugCommandParser.parse("landing hover 86"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.HoverSurface(87.5)),
            DebugCommandParser.parse("landing hover 87.5"),
        )
        // 中文别名与其它降落子指令的约定一致
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.HoverSurface(88.0)),
            DebugCommandParser.parse("landing 悬停 88"),
        )
        // 缺高度 / 非数字 / 非正数 / 多余参数 / NaN 都要拒：
        // 静默取默认值会让"取证摆位"变成"摆到了不知道哪个高度"。
        listOf(
            "landing hover",
            "landing hover 底下",
            "landing hover 0",
            "landing hover -5",
            "landing hover NaN",
            "landing hover 86 88",
        ).forEach { text ->
            assertTrue(
                "「$text」应被拒绝，实际 ${DebugCommandParser.parse(text)}",
                DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected,
            )
        }
    }

    @Test
    fun `帮助里列出的每个动词都能被解析`() {
        // 帮助文本是给用户抄的，抄下来必须能用 —— 否则文档就是错的
        val verbs = listOf("status", "planet 80", "land 9", "star 0.01", "nearstar", "arrival", "tier super", "lever 0.5", "turn 10 0", "face escape", "warp lock galaxy:home")
        verbs.forEach { text ->
            assertTrue(
                "帮助里的「$text」解析失败：${DebugCommandParser.parse(text)}",
                DebugCommandParser.parse(text) is DebugCommandParseResult.Accepted,
            )
        }
    }

    @Test
    fun `panel 只接受 hide 与 show`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetHomePanelVisible(visible = false)),
            DebugCommandParser.parse("panel hide"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetHomePanelVisible(visible = true)),
            DebugCommandParser.parse("PANEL SHOW"),
        )
        listOf("panel", "panel toggle", "panel hide now").forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    @Test
    fun `tablet 无参数等于查状态 并支持应用图标`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.TabletStatus),
            DebugCommandParser.parse("tablet"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.TabletStatus),
            DebugCommandParser.parse("tablet status"),
        )
        val apps =
            mapOf(
                "tablet home" to TabletAppTarget.HOME,
                "tablet flight" to TabletAppTarget.FLIGHT,
                "tablet porthole" to TabletAppTarget.PORTHOLE,
                "tablet navigation" to TabletAppTarget.NAVIGATION,
                "tablet nav" to TabletAppTarget.NAVIGATION,
                "tablet settings" to TabletAppTarget.SETTINGS,
            )
        apps.forEach { (text, target) ->
            assertEquals(
                "「$text」应映射到 $target",
                DebugCommandParseResult.Accepted(DebugCommand.OpenTabletApp(target)),
                DebugCommandParser.parse(text),
            )
        }
    }

    @Test
    fun `tablet 的显隐 返回 全停`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetTabletVisible(visible = true)),
            DebugCommandParser.parse("tablet show"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetTabletVisible(visible = false)),
            DebugCommandParser.parse("tablet hide"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.TabletBack),
            DebugCommandParser.parse("tablet back"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.TabletStop),
            DebugCommandParser.parse("tablet stop"),
        )
        assertTrue(DebugCommandParser.parse("tablet show please") is DebugCommandParseResult.Rejected)
    }

    @Test
    fun `tablet page 支持六个舷窗页`() {
        val pages =
            mapOf(
                "overview" to PortholePage.OVERVIEW,
                "shape" to PortholePage.SHAPE,
                "frame" to PortholePage.FRAME,
                "save" to PortholePage.SAVE,
                "list" to PortholePage.LIST,
                "copy" to PortholePage.COPY,
            )
        pages.forEach { (text, page) ->
            assertEquals(
                "「tablet page $text」应映射到 $page",
                DebugCommandParseResult.Accepted(DebugCommand.ShowTabletPage(page)),
                DebugCommandParser.parse("tablet page $text"),
            )
        }
        listOf("tablet page", "tablet page nowhere").forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    @Test
    fun `tablet axis 只接受已知轴与 -1 到 1`() {
        val axes =
            mapOf(
                "yaw" to FlightAxis.YAW,
                "pitch" to FlightAxis.PITCH,
                "roll" to FlightAxis.ROLL,
                "strafe_h" to FlightAxis.STRAFE_HORIZONTAL,
                "strafe_v" to FlightAxis.STRAFE_VERTICAL,
            )
        axes.forEach { (text, axis) ->
            assertEquals(
                "「tablet axis $text 0.4」应映射到 $axis",
                DebugCommandParseResult.Accepted(DebugCommand.TabletAxis(axis, 0.4f)),
                DebugCommandParser.parse("tablet axis $text 0.4"),
            )
        }
        listOf(
            "tablet axis",
            "tablet axis yaw",
            "tablet axis yaw 2",
            "tablet axis spin 0.1",
        ).forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    @Test
    fun `hud 无参数等于查状态 并支持显隐与切换`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.HudStatus),
            DebugCommandParser.parse("hud"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.HudStatus),
            DebugCommandParser.parse("HUD STATUS"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetHudVisible(visible = true)),
            DebugCommandParser.parse("hud show"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetHudVisible(visible = false)),
            DebugCommandParser.parse("hud hide"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.HudToggle),
            DebugCommandParser.parse("hud toggle"),
        )
    }

    @Test
    fun `hud pointer 只认三个来源名`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetHudPointerSource(HudPointerSource.GAZE)),
            DebugCommandParser.parse("hud pointer gaze"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetHudPointerSource(HudPointerSource.CONTROLLER)),
            DebugCommandParser.parse("hud pointer ctrl"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetHudPointerSource(HudPointerSource.AUTO)),
            DebugCommandParser.parse("hud pointer auto"),
        )
        assertTrue(
            "不认识的来源必须拒绝，不能悄悄退回 auto",
            DebugCommandParser.parse("hud pointer nose") is DebugCommandParseResult.Rejected,
        )
    }

    @Test
    fun `hud ray 注入一条手指射线且 off 能关掉`() {
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.SetHudRay(azimuthDegrees = 0f, elevationDegrees = -20f),
            ),
            DebugCommandParser.parse("hud ray 0 -20"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.SetHudRay(azimuthDegrees = null, elevationDegrees = null),
            ),
            DebugCommandParser.parse("hud ray off"),
        )
        assertTrue(
            "只给一个角度无法确定方向，必须拒绝",
            DebugCommandParser.parse("hud ray 10") is DebugCommandParseResult.Rejected,
        )
        assertTrue(
            "角度必须是数字",
            DebugCommandParser.parse("hud ray left down") is DebugCommandParseResult.Rejected,
        )
    }

    @Test
    fun `hud release 松开中央球且不接受多余参数`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ReleaseHudGrab),
            DebugCommandParser.parse("hud release"),
        )
        // 别名（玩家 / 脚本口误的几种说法）
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ReleaseHudGrab),
            DebugCommandParser.parse("hud letgo"),
        )
        assertTrue(
            "松手没有参数可调，多余参数必须拒绝",
            DebugCommandParser.parse("hud release now") is DebugCommandParseResult.Rejected,
        )
    }

    @Test
    fun `render tier 读数与三档强制`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.RenderTierStatus),
            DebugCommandParser.parse("render tier"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ForceWindowActivityTier(WindowActivityTier.GAZE)),
            DebugCommandParser.parse("render tier force a"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ForceWindowActivityTier(WindowActivityTier.DORMANT)),
            DebugCommandParser.parse("render tier force c"),
        )
        assertEquals(
            "auto 必须映射成 null（恢复自动），不能是某个具体档",
            DebugCommandParseResult.Accepted(DebugCommand.ForceWindowActivityTier(null)),
            DebugCommandParser.parse("render tier force auto"),
        )
        assertTrue(
            "不认识的档位必须拒绝，不能悄悄退回自动",
            DebugCommandParser.parse("render tier force d") is DebugCommandParseResult.Rejected,
        )
        assertTrue(
            "render 只支持 tier 子指令",
            DebugCommandParser.parse("render all") is DebugCommandParseResult.Rejected,
        )
    }

    /**
     * `render gaze` 的三种形态：读数 / 开关 / 半角。
     *
     * 半角越界必须**拒绝**而不是悄悄钳制：钳制会让人以为"指令生效了但画面没变"
     * （平板上的滑块有同样的钳制，但那是界面行为，不是指令行为）。
     */
    @Test
    fun `render gaze 读数开关与半角`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.RenderGazeStatus),
            DebugCommandParser.parse("render gaze"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetGazePartition(true)),
            DebugCommandParser.parse("render gaze on"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetGazePartition(false)),
            DebugCommandParser.parse("render gaze OFF"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetGazeHalfAngle(8f)),
            DebugCommandParser.parse("render gaze 8"),
        )
        listOf("render gaze 0", "render gaze 31", "render gaze abc").forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    /**
     * `virtual` 的三种形态：读数 / 开 / 关，以及拼错要报错。
     *
     * 这条开关决定**停靠层级**（关掉才可能停在团 / 星系本身），
     * 是模拟器上唯一能走到 60° 停靠构图的入口（空间面板收不到注入事件，KB C13）。
     */
    @Test
    fun `virtual 只接受 on off status`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetVirtualBodies(enabled = null)),
            DebugCommandParser.parse("virtual"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetVirtualBodies(enabled = null)),
            DebugCommandParser.parse("virtual status"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetVirtualBodies(enabled = true)),
            DebugCommandParser.parse("virtual on"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetVirtualBodies(enabled = false)),
            DebugCommandParser.parse("virtual OFF"),
        )
        listOf("virtual maybe", "virtual on off").forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    @Test
    fun `render trust 只接受 drop 与 ok`() {
        // 单帧注入是 E3 防抖在模拟器上唯一能造出"眼位不可信"的手段：
        // 少一个词或拼错都必须报错，否则会以为"注入了但没生效"
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.DropEyeTrustSample),
            DebugCommandParser.parse("render trust drop"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ClearEyeTrustDrop),
            DebugCommandParser.parse("render trust OK"),
        )
        listOf("render trust", "render trust 1", "render trust drop now", "render trust forever")
            .forEach { text ->
                assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
            }
    }

    @Test
    fun `hud 不接受多余参数也不猜默认动作`() {
        // 拼错时宁可报错：把 `hud hide now` 默默当 hide，脚本就分不清"生效了"与"发错了"
        listOf("hud show please", "hud hide now", "hud status now", "hud toggle twice", "hud dim")
            .forEach { text ->
                assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
            }
    }

    /**
     * `light` 的三种形态：读数 / 强度覆盖 / 方向覆盖。
     *
     * 强度是引擎的**物理级光度**（官方示例用 2000f），所以 1.2 这种"相对亮度"量级
     * 也必须能发出去 —— 早期把它当 0–8 会把真正的标定值拒掉。
     */
    @Test
    fun `light 读数强度与方向`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.LightStatus),
            DebugCommandParser.parse("light"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.LightStatus),
            DebugCommandParser.parse("light status"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetSystemLightIntensity(2000f)),
            DebugCommandParser.parse("light intensity 2000"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetSystemLightIntensity(null)),
            DebugCommandParser.parse("light intensity AUTO"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetSystemLightDirection(90f, -15f)),
            DebugCommandParser.parse("light dir 90 -15"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetSystemLightDirection(null, null)),
            DebugCommandParser.parse("light dir auto"),
        )
        listOf(
            "light intensity",
            "light intensity abc",
            "light intensity -5",
            "light intensity 999999",
            "light dir",
            "light dir 90",
            "light dir up",
            "light nonsense",
        ).forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    /**
     * `res`：资源读数的查询与清零。
     *
     * 这里锁的是"只认 status / reset"这条约束：`res` 无参数必须**只读**，
     * 不能因为手误就清零峰值 —— 清零是不可逆的，而读数不是。
     */
    @Test
    fun `res 查询与清零`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ResourceStatus),
            DebugCommandParser.parse("res"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ResourceStatus),
            DebugCommandParser.parse("resource status"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ResourceStatus),
            DebugCommandParser.parse("perf"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ResetResourcePeaks),
            DebugCommandParser.parse("res reset"),
        )
        listOf(
            "res nonsense",
            "res reset extra",
            "res status extra",
        ).forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    /** `starmap view`：一步跳到指定视半径，给星系层取证用。 */
    @Test
    fun `starmap view 接受正的视半径`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetStarMapViewRadius(0.2)),
            DebugCommandParser.parse("starmap view 0.2"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetStarMapViewRadius(0.2)),
            DebugCommandParser.parse("STARMAP radius 0.20"),
        )
        listOf("starmap view", "starmap view -1", "starmap view 0", "starmap view abc", "starmap view 0.2 extra")
            .forEach { text ->
                assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
            }
    }

    /**
     * `starmap orbit`：一步把星图转到指定角度。
     *
     * 拖转是"光点圆面变扁"和"微波背景壳不跟转"两件事的唯一触发方式，
     * 而手指拖拽在 adb 上无法复现，所以这条调试入口必须能稳定解析。
     */
    @Test
    fun `starmap orbit 接受两个角度`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.OrbitStarMap(40.0, 20.0)),
            DebugCommandParser.parse("starmap orbit 40 20"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.OrbitStarMap(-15.5, 0.0)),
            DebugCommandParser.parse("STARMAP rotate -15.5 0"),
        )
        listOf(
            "starmap orbit",
            "starmap orbit 40",
            "starmap orbit 40 20 10",
            "starmap orbit abc 20",
            "starmap orbit 40 nan",
        ).forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    /**
     * `galaxy chart [on|off|<距离…>]`：P0 探针的入口。
     *
     * 距离表是这条指令的要害：**找远平面拐点全靠换表重测**（改代码重装一轮要两分钟），
     * 所以"一串数字"必须能解析、且非正数必须被挡住（负距离会让板翻到背后去，
     * 画面里"没出现"就成了假象）。
     */
    @Test
    fun `galaxy chart 接受状态 与 距离表`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ShowGalaxyDistanceChart(null)),
            DebugCommandParser.parse("galaxy chart"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ShowGalaxyDistanceChart(false)),
            DebugCommandParser.parse("galaxy chart off"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.ShowGalaxyDistanceChart(true, listOf(5f, 300f, 1000f, 3000f, 6000f)),
            ),
            DebugCommandParser.parse("GALAXY chart 5 300 1000 3000 6000"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.ShowGalaxyDistanceChart(true, listOf(1e12f)),
            ),
            DebugCommandParser.parse("galaxy chart 1e12"),
        )
        listOf(
            "galaxy chart on off",
            "galaxy chart 5 abc",
            "galaxy chart 0",
            "galaxy chart -5",
        ).forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    /**
     * `surface mm`：毫米档读数（设计见 `docs/design/millimeter-tier.md`）。
     *
     * 锁三件事：
     * 1. **三个输入都可以不给**（不给时按 30 m / 正对 / 1 mrad），否则现场得先背三个数才能看一眼；
     * 2. `angle` 的**单位是毫弧度**（人读的），进来必须除 1000 变成弧度 —— 漏了这一步会
     *    把 1 mrad 当成 1 rad，可见特征直接差三个数量级；
     * 3. 越界输入必须被拒：负距离/负角/`cos > 1` 都会让让位公式给出无意义的数，
     *    而"无意义的数"在回执里看起来仍然像正常读数。
     */
    @Test
    fun `surface mm 缺省时整段读数`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ShowMillimeterTier()),
            DebugCommandParser.parse("surface mm"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ShowMillimeterTier()),
            DebugCommandParser.parse("SURFACE millimeter status"),
        )
    }

    @Test
    fun `surface mm 距离 余弦 与 毫弧度角`() {
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.ShowMillimeterTier(distanceM = 10.0, incidenceCosine = 0.5, angularTexelRad = 2.0e-3),
            ),
            DebugCommandParser.parse("surface mm distance 10 cos 0.5 angle 2"),
        )
        // 裸数字按距离处理（与 `surface depth <米>` 一致），便于脚本里直接换距离重问
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ShowMillimeterTier(distanceM = 100.0)),
            DebugCommandParser.parse("surface mm 100"),
        )
    }

    @Test
    fun `surface mm gap 只回薄壳落位`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ShowMillimeterTier(distanceM = 30.0, placementOnly = true)),
            DebugCommandParser.parse("surface mm 30 gap"),
        )
    }

    /**
     * `used` 的数值是**毫米**（人写薄壳常量时就是这个单位），进来必须原样带上、由执行端除 1000。
     * 这条锁住单位：漏了换算会让 3.45 mm 被当成 3.45 m，审计永远报"合规"，等于没审。
     */
    @Test
    fun `surface mm used 带上实际让位供审计`() {
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.ShowMillimeterTier(
                    distanceM = 30.0,
                    incidenceCosine = 0.29,
                    usedNormalOffsetMm = 3.45,
                ),
            ),
            DebugCommandParser.parse("surface mm distance 30 cos 0.29 used 3.45"),
        )
        // 0 是合法输入：表示"这层薄壳完全没让位"，应当被判成让位不足
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ShowMillimeterTier(usedNormalOffsetMm = 0.0)),
            DebugCommandParser.parse("surface mm used 0"),
        )
        listOf("surface mm used", "surface mm used -1", "surface mm used 1 used 2").forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    @Test
    fun `surface mm 越界输入被拒绝`() {
        listOf(
            "surface mm distance",
            "surface mm distance 0",
            "surface mm distance -1",
            "surface mm cos 0",
            "surface mm cos 1.5",
            "surface mm angle -1",
            "surface mm 10 20",
            "surface mm distance 10 distance 20",
            "surface mm sep 1",
        ).forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    /**
     * `surface pin`：T3 流式调度探针（驱动见 `debug/probe/surface/TerrainStreamProbe`）。
     *
     * 锁两件事：
     * 1. **裸发 = 读回执，`run` = 起一次**。探针是异步的（装配槽位要几秒），
     *    如果裸发也去"起一次"，现场就没法把回执读出来；
     * 2. 四个参数都可省略（不给时 9 m / 305 m / 90 帧 / 9 槽位），且高度/帧数/槽位必须是正数 ——
     *    零或负的高度会让 `TerrainLodPolicy.finestLevel` 算出无意义的级别，
     *    而回执里看起来仍是一组正常数字。
     */
    @Test
    fun `surface pin 裸发读回执 run 起一次`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ShowTerrainPinning()),
            DebugCommandParser.parse("surface pin"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ShowTerrainPinning(run = true)),
            DebugCommandParser.parse("surface pin run"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ShowTerrainPinning(run = false)),
            DebugCommandParser.parse("surface pin status"),
        )
    }

    @Test
    fun `surface pin 接受位姿与预算参数`() {
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.ShowTerrainPinning(
                    run = true,
                    hoverAltitudeM = 9.0,
                    cruiseAltitudeM = 305.0,
                    framesPerPhase = 120,
                    slotCapacity = 12,
                ),
            ),
            DebugCommandParser.parse("surface pin run alt 9 cruise 305 frames 120 slots 12"),
        )
        listOf(
            "surface pin alt",
            "surface pin alt 0",
            "surface pin alt -1",
            "surface pin cruise 0",
            "surface pin frames 0",
            "surface pin slots -3",
            "surface pin alt 9 alt 10",
            "surface pin whatever 1",
        ).forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    /**
     * `surface` 的子指令名要认得出错的那个：把 `mm` 拼成 `mmm` 时应提示支持哪些子指令，
     * 而不是落进"不认识的工具"分支出更含糊的话。
     */
    @Test
    fun `surface 子指令拼错时给出可选项`() {
        val result = DebugCommandParser.parse("surface mmm")
        assertTrue(result is DebugCommandParseResult.Rejected)
        assertTrue((result as DebugCommandParseResult.Rejected).reason.contains("surface mm"))
    }

    /**
     * `landing hover` 的参数校验已由 `landing hover 取一个正数高度 其余一律拒` 锁住；
     * 这里再锁一条**边界语义**：钳制（5…800 m）不发生在解析层，解析层只认"正的有限米数"。
     *
     * 理由：越界高度是 `SurfaceApproach.hoverAt` 的契约（它同时负责改阶段），
     * 在解析层钳会让"指令接受的值"与"控制器实际用的值"出现两份来源。
     * `1.0` / `500.0` 必须原样进 [DebugCommand.HoverSurface]。
     */
    @Test
    fun `landing hover 不在解析层钳制高度`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.HoverSurface(altitudeM = 1.0)),
            DebugCommandParser.parse("landing hover 1"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.HoverSurface(altitudeM = 500.0)),
            DebugCommandParser.parse("landing hover 500"),
        )
    }
}

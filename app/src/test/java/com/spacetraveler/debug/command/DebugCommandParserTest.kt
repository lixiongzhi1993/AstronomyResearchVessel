package com.spacetraveler.debug.command

import com.spacetraveler.flight.FlightAxis
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.hud.HoverRaySource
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
    fun roomCalibrationIsIndependentOfRescanAndRecall() {
        assertEquals(DebugCommandParseResult.Accepted(DebugCommand.RoomCalibrate),
            DebugCommandParser.parse("room calibrate"))
        assertTrue(DebugCommandParser.parse("room calibrate extra") is DebugCommandParseResult.Rejected)
    }

    @Test
    fun `recenter 指令与中文别名都指向同一重置视野命令`() {
        listOf("recenter", "重置视野", "回正").forEach { text ->
            assertEquals(
                DebugCommandParseResult.Accepted(DebugCommand.ViewRecenter),
                DebugCommandParser.parse(text),
            )
        }
        assertTrue(DebugCommandParser.parse("recenter now") is DebugCommandParseResult.Rejected)
    }

    @Test
    fun `room carve 只接受 on 与 off`() {
        // 只关挖孔、不动其余遮挡：这是"墙有没有在窗上挖洞"的唯一干净变量（BUG-0255 教训）
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.RoomCarvingSwitch(enabled = true)),
            DebugCommandParser.parse("room carve on"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.RoomCarvingSwitch(enabled = false)),
            DebugCommandParser.parse("room carve off"),
        )
        listOf("room carve", "room carve maybe", "room carve on off").forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    @Test
    fun `cockpit occluder 只接受 on 与 off`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.CockpitOccluder(enabled = true)),
            DebugCommandParser.parse("cockpit occluder on"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.CockpitOccluder(enabled = false)),
            DebugCommandParser.parse("cockpit occluder off"),
        )
        listOf("cockpit occluder", "cockpit occluder maybe").forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    @Test
    fun `cockpit screen 裸发等价于 status`() {
        // 模拟器不派发扳机 ⇒ 屏上点击只能从 UV 注入；裸发读数是唯一不会误触发的形态
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.CockpitScreenStatus),
            DebugCommandParser.parse("cockpit screen"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.CockpitScreenPoints),
            DebugCommandParser.parse("cockpit screen points"),
        )
    }

    @Test
    fun `cockpit screen tap 需要 0 到 1 的两个 UV`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.CockpitScreenTap(0.5f, 0.085f)),
            DebugCommandParser.parse("cockpit screen tap 0.5 0.085"),
        )
        listOf(
            "cockpit screen tap",
            "cockpit screen tap 0.5",
            "cockpit screen tap -0.1 0.5",
            "cockpit screen tap 0.5 1.1",
            "cockpit screen tap 0.5 0.5 0.5",
        ).forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    @Test
    fun `cockpit screen visible 与 frame 只接受 on 或 off`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.CockpitScreenVisible(true)),
            DebugCommandParser.parse("cockpit screen visible on"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.CockpitScreenVisible(false)),
            DebugCommandParser.parse("cockpit screen visible off"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.CockpitScreenFrame(false)),
            DebugCommandParser.parse("cockpit screen frame off"),
        )
        // 校准贴面位置时靠这一圈外框量梯形四条边，不能默认为开（产品路径必须干净）
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.CockpitScreenFrame(true)),
            DebugCommandParser.parse("cockpit screen frame on"),
        )
        listOf(
            "cockpit screen visible",
            "cockpit screen visible maybe",
            "cockpit screen frame",
            "cockpit screen frame on off",
        ).forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    @Test
    fun `cockpit screen cursor 只接受 0 到 1 的 UV 或 off`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.CockpitScreenCursor(0.30f, 0.26f)),
            DebugCommandParser.parse("cockpit screen cursor 0.30 0.26"),
        )
        // off 是撤回钉住，不是"缺参数"：模拟器上手柄位姿是静态占位（KB C37），
        // 不钉住光标就永远验不到它的摆位
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.CockpitScreenCursorOff),
            DebugCommandParser.parse("cockpit screen cursor off"),
        )
        listOf(
            "cockpit screen cursor",
            "cockpit screen cursor 0.5",
            "cockpit screen cursor -0.1 0.5",
            "cockpit screen cursor 0.5 1.1",
            "cockpit screen cursor 0.5 0.5 0.5",
        ).forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    @Test
    fun `cockpit screen shift 需要三个有限米值且限幅`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.CockpitScreenShift(0f, -0.02f, 0.003f)),
            DebugCommandParser.parse("cockpit screen shift 0 -0.02 0.003"),
        )
        // reset 是归零，不是"缺参数"
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.CockpitScreenShift(0f, 0f, 0f)),
            DebugCommandParser.parse("cockpit screen shift reset"),
        )
        listOf(
            "cockpit screen shift",
            "cockpit screen shift 0 0",
            "cockpit screen shift 0 0 0 0",
            // ±0.5 m 已经比整个仪表台还大，超出就不是"校准贴面"而是把屏扔掉了
            "cockpit screen shift 0.9 0 0",
            "cockpit screen shift nan 0 0",
        ).forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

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
     * `door place / face / edit`：R8 / R7 / B1 取证的三个新子指令。
     *
     * 锁它的理由与前两条相同：现场取证时拼错只会得到"没反应"，
     * 与"功能没做"分不开；解析层拒绝是唯一可靠的失败信号。
     */
    @Test
    fun `door place 必须带两个数`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.DoorPlace(3.5f, -20f)),
            DebugCommandParser.parse("door place 3.5 -20"),
        )
        listOf(
            "door place",
            "door place 3.5",
            "door place 3.5 20 9",
            "door place far 0",
            "door place 3.5 left",
        ).forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    @Test
    fun `door face 只认 front 与 away`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.DoorFaceAway(away = true)),
            DebugCommandParser.parse("door face away"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.DoorFaceAway(away = false)),
            DebugCommandParser.parse("door face front"),
        )
        listOf("door face", "door face 180", "door face backwards").forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    @Test
    fun `door edit 只认 cabin`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.DoorEditCabin),
            DebugCommandParser.parse("door edit cabin"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.DoorEditCabin),
            DebugCommandParser.parse("door edit 舱内"),
        )
        listOf("door edit", "door edit outside").forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    /**
     * `shear tier`：只覆盖画水幕用的档位，`auto` 恢复真实档位。     *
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
            DebugCommandParseResult.Accepted(DebugCommand.SetHoverRaySource(HoverRaySource.GAZE)),
            DebugCommandParser.parse("hud pointer gaze"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetHoverRaySource(HoverRaySource.CONTROLLER)),
            DebugCommandParser.parse("hud pointer ctrl"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetHoverRaySource(HoverRaySource.PLATFORM_DEFAULT)),
            DebugCommandParser.parse("hud pointer auto"),
        )
        assertTrue(
            "不认识的来源必须拒绝，不能悄悄退回 auto",
            DebugCommandParser.parse("hud pointer nose") is DebugCommandParseResult.Rejected,
        )
    }

    @Test
    fun `hud orient 只认手动与自动两个模式`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetHudOrientationAuto(auto = true)),
            DebugCommandParser.parse("hud orient auto"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetHudOrientationAuto(auto = false)),
            DebugCommandParser.parse("hud orient manual"),
        )
        assertTrue(
            "不认识的模式必须拒绝，不能悄悄退回手动",
            DebugCommandParser.parse("hud orient sideways") is DebugCommandParseResult.Rejected,
        )
        assertTrue(
            "缺模式名要拒绝而不是默认自动",
            DebugCommandParser.parse("hud orient") is DebugCommandParseResult.Rejected,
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
    fun `hud click 注入一次扳机点击且不接受多余参数`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.HudClick),
            DebugCommandParser.parse("hud click"),
        )
        assertTrue(
            "注入点击不长参数，带参数说明玩家写错了",
            DebugCommandParser.parse("hud click twice") is DebugCommandParseResult.Rejected,
        )
    }

    @Test
    fun `hud item 按 id 切换一件物品且要求单个 id`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ToggleHudInventoryItem(itemId = "star_map")),
            DebugCommandParser.parse("hud item star_map"),
        )
        assertTrue(
            "缺少 id 必须拒绝（否则会静默不做事）",
            DebugCommandParser.parse("hud item") is DebugCommandParseResult.Rejected,
        )
        assertTrue(
            "多余参数必须拒绝",
            DebugCommandParser.parse("hud item star_map telescope") is DebugCommandParseResult.Rejected,
        )
    }

    @Test
    fun `hud release 松开中央球且不接受多余参数`() {        assertEquals(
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
        // `perf` 2026-12-07 起改指「逐组件切片统计」（`SectionMeter`），不再是 `res` 的别名：
        // 资源读数（CPU / 内存）与帧内耗时分解是两件事，混用同一个词会让两组测量互相对不上。
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.PerfSectionsReport),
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

    @Test
    fun `telescope 无参数等价于读数`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.TelescopeStatus),
            DebugCommandParser.parse("telescope"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.TelescopeStatus),
            DebugCommandParser.parse("telescope status"),
        )
    }

    @Test
    fun `telescope zoom 只接受 in 与 out`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.TelescopeZoom(1)),
            DebugCommandParser.parse("telescope zoom in"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.TelescopeZoom(-1)),
            DebugCommandParser.parse("telescope zoom out"),
        )
        listOf("telescope zoom", "telescope zoom sideways", "telescope zoom in extra").forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    @Test
    fun `telescope field 的档位下标必须在 0 到 6`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.TelescopeField(6)),
            DebugCommandParser.parse("telescope field 6"),
        )
        listOf("telescope field", "telescope field 7", "telescope field -1", "telescope field x").forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    @Test
    fun `telescope aim 需要两个有限角度`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.TelescopeAim(yawDegrees = -12.5, pitchDegrees = 30.0)),
            DebugCommandParser.parse("telescope aim -12.5 30"),
        )
        listOf("telescope aim", "telescope aim 10", "telescope aim a b", "telescope aim 1 2 3").forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    @Test
    fun `telescope grab 与 release 成对`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.TelescopeGrabScreen(0.30, 1.12, 0.22)),
            DebugCommandParser.parse("telescope grab 0.30 1.12 0.22"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.TelescopeReleaseScreen),
            DebugCommandParser.parse("telescope release"),
        )
        listOf("telescope grab", "telescope grab 1 2", "telescope grab a b c", "telescope grab 1 2 3 4").forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    @Test
    fun `telescope aim body 只接受非负下标`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.TelescopeAimBody(2)),
            DebugCommandParser.parse("telescope aim body 2"),
        )
        listOf("telescope aim body", "telescope aim body -1", "telescope aim body x", "telescope aim body 1 2")
            .forEach { text ->
                assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
            }
    }

    @Test
    fun `telescope crosshair 是点准星的产品动作`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.TelescopeCrosshairClick),
            DebugCommandParser.parse("telescope crosshair"),
        )
        // 与 `telescope lock`（准星锥检索）是两条不同的入口，不能互相顶替
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.TelescopeLockCrosshair),
            DebugCommandParser.parse("telescope lock"),
        )
        listOf("telescope crosshair now", "telescope reticle 1").forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
        // 别名：reticle / click 同一个动作
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.TelescopeCrosshairClick),
            DebugCommandParser.parse("telescope reticle"),
        )
    }

    @Test
    fun `telescope move 需要三个有限坐标且与 grab 分开`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.TelescopeMoveScreen(0.45, 1.30, 0.05)),
            DebugCommandParser.parse("telescope move 0.45 1.30 0.05"),
        )
        listOf("telescope move", "telescope move 1 2", "telescope move a b c", "telescope move 1 2 3 4").forEach { text ->
            assertTrue("「$text」应被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    @Test
    fun `telescope reset 不收多余参数`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.TelescopeResetScreen),
            DebugCommandParser.parse("telescope reset"),
        )
        assertTrue(
            DebugCommandParser.parse("telescope reset now") is DebugCommandParseResult.Rejected,
        )
    }

    @Test
    fun `telescope snap 与未知子命令`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.TelescopeSnapMount),
            DebugCommandParser.parse("telescope snap"),
        )
        assertTrue(
            "未知子命令必须被拒绝（否则现场'没反应'分不清是解析还是执行）",
            DebugCommandParser.parse("telescope focus") is DebugCommandParseResult.Rejected,
        )
    }

    @Test
    fun `telescope tube 的抓与松是一对，turn 要两个有限角`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.TelescopeTubeGrab),
            DebugCommandParser.parse("telescope tube grab"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.TelescopeTubeRelease),
            DebugCommandParser.parse("telescope tube release"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.TelescopeTubeTurn(yawDegrees = 12.0, pitchDegrees = -5.5)),
            DebugCommandParser.parse("telescope tube turn 12 -5.5"),
        )
        listOf(
                "telescope tube",
                "telescope tube turn",
                "telescope tube turn 1",
                "telescope tube turn a b",
                "telescope tube turn 1 2 3",
                "telescope tube sideways",
            )
            .forEach { text ->
                assertTrue("`$text` 必须被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
            }
    }

    @Test
    fun `telescope slide 的三条轴各吃一个有限增量`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.TelescopeSlidePitch(0.25)),
            DebugCommandParser.parse("telescope slide pitch 0.25"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.TelescopeSlideYaw(-0.5)),
            DebugCommandParser.parse("telescope slide yaw -0.5"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.TelescopeSlideZoom(1.0)),
            DebugCommandParser.parse("telescope slide zoom 1"),
        )
        listOf("telescope slide", "telescope slide pitch", "telescope slide pitch x", "telescope slide roll 1")
            .forEach { text ->
                assertTrue("`$text` 必须被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
            }
    }

    @Test
    fun `telescope eye 的 on off 与米数`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.TelescopeEyeForce(0.0)),
            DebugCommandParser.parse("telescope eye"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.TelescopeEyeForce(null)),
            DebugCommandParser.parse("telescope eye off"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.TelescopeEyeForce(0.28)),
            DebugCommandParser.parse("telescope eye 0.28"),
        )
        listOf("telescope eye -1", "telescope eye near 0.2", "telescope eye abc").forEach { text ->
            assertTrue("`$text` 必须被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
        // 负值 = 头伸进目镜筒（2026-12-03：验像面跟随到筒底要用它）
        listOf(-0.05, -0.15).forEach { distance ->
            assertEquals(
                DebugCommandParseResult.Accepted(DebugCommand.TelescopeEyeForce(distance)),
                DebugCommandParser.parse("telescope eye $distance"),
            )
        }
    }

    @Test
    fun `telescope gap 的 off 与毫米`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.TelescopeEyeGap(null)),
            DebugCommandParser.parse("telescope gap off"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.TelescopeEyeGap(5.0)),
            DebugCommandParser.parse("telescope gap 5"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.TelescopeEyeGap(100.0)),
            DebugCommandParser.parse("telescope gap 100"),
        )
        listOf("telescope gap 0.5", "telescope gap 120", "telescope gap abc", "telescope gap 5 extra").forEach { text ->
            assertTrue("`$text` 必须被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    @Test
    fun `telescope image 的 on off`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.TelescopeImageVisible(true)),
            DebugCommandParser.parse("telescope image"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.TelescopeImageVisible(true)),
            DebugCommandParser.parse("telescope image on"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.TelescopeImageVisible(false)),
            DebugCommandParser.parse("telescope image off"),
        )
        listOf("telescope image maybe", "telescope image on extra").forEach { text ->
            assertTrue("`$text` 必须被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    @Test
    fun `music 的入轨与轨道取证动词`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.MusicBox("orbits")),
            DebugCommandParser.parse("music orbits"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.MusicBox("rings", "debug")),
            DebugCommandParser.parse("music rings debug"),
        )
        // 取轨道读数不需要参数，但 rings 必须带参数（否则会把不透明度当 1.0 悄悄改掉）
        listOf("music rings", "music dance", "music orbits extra").forEach { text ->
            assertTrue("`$text` 必须被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    @Test
    fun `avatar gesture 的 status 与 reset 分开`() {
        // 计数表是累计值：`status` 只读，`reset` 清零后再读，两者绝不能互相顶替
        // （否则"这一轮做了 20 次捏合"会因为上一次测试的残留而算错）。
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.AvatarGestureStatus),
            DebugCommandParser.parse("avatar gesture status"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ResetAvatarGestureStats),
            DebugCommandParser.parse("avatar gesture reset"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ResetAvatarGestureStats),
            DebugCommandParser.parse("avatar gesture 清零"),
        )
        listOf("avatar gesture reset now", "avatar gesture status reset").forEach { text ->
            assertTrue("`$text` 必须被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    @Test
    fun `grab 的 status 与 reset 分开且不接受多余参数`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.GrabArbitrationStatus),
            DebugCommandParser.parse("grab status"),
        )
        // 无参数等价于 status（与 furniture / porthole 的读数习惯一致）
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.GrabArbitrationStatus),
            DebugCommandParser.parse("grab"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ResetGrabArbitration),
            DebugCommandParser.parse("grab reset"),
        )
        listOf("grab reset now", "grab status reset", "grab 打开").forEach { text ->
            assertTrue("`$text` 必须被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    @Test
    fun `grab volume 的 on off status 分开解析`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetGrabVolumeOverlay(true)),
            DebugCommandParser.parse("grab volume on"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetGrabVolumeOverlay(false)),
            DebugCommandParser.parse("grab volume off"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.GrabVolumeStatus),
            DebugCommandParser.parse("grab volume status"),
        )
        // 只写 `grab volume` 等价于读状态（与 grab / furniture 的读数习惯一致）
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.GrabVolumeStatus),
            DebugCommandParser.parse("grab volume"),
        )
        listOf("grab volume on now", "grab volume 打开", "grab volume flick").forEach { text ->
            assertTrue("`$text` 必须被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    @Test
    fun `sound ship 只接受已登记的音效键`() {
        // 无参数 = 只读状态行
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SoundShip(null)),
            DebugCommandParser.parse("sound ship"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SoundShip("takeoffLoop")),
            DebugCommandParser.parse("sound ship takeoffLoop"),
        )
        // 全小写也认：键是 camelCase，人打指令时不会记得大小写
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SoundShip("takeoffLoop")),
            DebugCommandParser.parse("sound ship takeoffloop"),
        )
        // 未登记的音效 / 多余参数 / 不认识的动作都必须被拒绝，不能静默吞掉
        listOf("sound ship boom", "sound ship takeoffLoop extra", "sound cabin", "sound").forEach { text ->
            assertTrue("`$text` 必须被拒绝", DebugCommandParser.parse(text) is DebugCommandParseResult.Rejected)
        }
    }

    @Test
    fun `sound star 裸发读状态 带 id 补请求`() {
        // 裸发 = 只读当前系的状态行
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SoundStar(null)),
            DebugCommandParser.parse("sound star"),
        )
        // 带 id = 请求该系的中央天体音乐（id 原样保留，大小写与连字符都要能过）
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SoundStar("BH-Test")),
            DebugCommandParser.parse("sound star BH-Test"),
        )
        // 多余参数必须拒绝：两个 id 会让"请求哪一个"变成猜测
        assertTrue(
            "`sound star a b` 必须被拒绝",
            DebugCommandParser.parse("sound star a b") is DebugCommandParseResult.Rejected,
        )
    }
}

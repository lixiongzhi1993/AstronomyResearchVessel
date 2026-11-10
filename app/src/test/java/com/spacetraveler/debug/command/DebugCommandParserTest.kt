package com.spacetraveler.debug.command

import com.spacetraveler.flight.FlightAxis
import com.spacetraveler.flight.ThrottleTier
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
    fun `arrival 默认 14 度 可以覆盖`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.PlaceAtArrival(14.0)),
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
            DebugCommandParseResult.Accepted(DebugCommand.PlaceAtCenterBodySurface),
            DebugCommandParser.parse("nearstar"),
        )
        assertTrue(DebugCommandParser.parse("nearstar 80") is DebugCommandParseResult.Rejected)
    }

    @Test
    fun `tier 支持全部五个档位`() {
        val expected =
            mapOf(
                "sublight" to ThrottleTier.SUBLIGHT,
                "super" to ThrottleTier.SUPERCRUISE,
                "jump_system" to ThrottleTier.JUMP_SYSTEM,
                "jump_galaxy" to ThrottleTier.JUMP_GALAXY,
                "jump_cluster" to ThrottleTier.JUMP_CLUSTER,
            )
        expected.forEach { (text, tier) ->
            assertEquals(
                "「tier $text」应映射到 $tier",
                DebugCommandParseResult.Accepted(DebugCommand.SetTier(tier)),
                DebugCommandParser.parse("tier $text"),
            )
        }
        assertTrue(DebugCommandParser.parse("tier warp9") is DebugCommandParseResult.Rejected)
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
    fun `帮助里列出的每个动词都能被解析`() {
        // 帮助文本是给用户抄的，抄下来必须能用 —— 否则文档就是错的
        val verbs = listOf("status", "planet 80", "star 0.01", "nearstar", "arrival", "tier super", "lever 0.5", "turn 10 0", "face escape")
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
}

package com.spacetraveler.starmap.immersive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `chart ...` 调试指令的解析（纯函数）。
 *
 * 为什么值得单测：模拟器上**唯一**能驱动沉浸星图交互的就是这条指令
 * （模拟器从不给手柄位姿，KB C13）。解析错了，等于所有交互验收都验不了。
 */
class ImmersiveChartCommandTest {

    @Test
    fun `空参数返回用法`() {
        val command = ImmersiveChartCommand.parse("")
        assertTrue(command is ImmersiveChartCommand.Rejected)
        assertTrue((command as ImmersiveChartCommand.Rejected).reason.contains("chart status"))
    }

    @Test
    fun `状态与列表`() {
        assertEquals(ImmersiveChartCommand.Status, ImmersiveChartCommand.parse("status"))
        assertEquals(ImmersiveChartCommand.ListDots, ImmersiveChartCommand.parse("list"))
        assertEquals(ImmersiveChartCommand.ListDots, ImmersiveChartCommand.parse("列表"))
    }

    @Test
    fun `按序号选中`() {
        assertEquals(ImmersiveChartCommand.SelectIndex(3), ImmersiveChartCommand.parse("select 3"))
        assertTrue(ImmersiveChartCommand.parse("select abc") is ImmersiveChartCommand.Rejected)
        assertTrue(ImmersiveChartCommand.parse("select") is ImmersiveChartCommand.Rejected)
    }

    @Test
    fun `按 id 选中`() {
        val command = ImmersiveChartCommand.parse("select id ic:cluster:42")
        assertEquals(ImmersiveChartCommand.SelectId("ic:cluster:42"), command)
    }

    @Test
    fun `相位动作`() {
        assertEquals(ImmersiveChartCommand.Expand, ImmersiveChartCommand.parse("expand"))
        assertEquals(ImmersiveChartCommand.Collapse, ImmersiveChartCommand.parse("collapse"))
        assertEquals(ImmersiveChartCommand.Cancel, ImmersiveChartCommand.parse("cancel"))
        assertEquals(ImmersiveChartCommand.Align, ImmersiveChartCommand.parse("align"))
        assertEquals(ImmersiveChartCommand.Reset, ImmersiveChartCommand.parse("reset"))
    }

    @Test
    fun `平移需要三个有限数`() {
        assertEquals(ImmersiveChartCommand.Pan(0.1f, -0.2f, 0.3f), ImmersiveChartCommand.parse("pan 0.1 -0.2 0.3"))
        assertTrue(ImmersiveChartCommand.parse("pan 0.1 -0.2") is ImmersiveChartCommand.Rejected)
        assertTrue(ImmersiveChartCommand.parse("pan a b c") is ImmersiveChartCommand.Rejected)
    }

    @Test
    fun `缩放与挤压拒绝非法值`() {
        assertEquals(ImmersiveChartCommand.Scale(2f), ImmersiveChartCommand.parse("scale 2"))
        assertTrue(ImmersiveChartCommand.parse("scale 0") is ImmersiveChartCommand.Rejected)
        assertTrue(ImmersiveChartCommand.parse("scale -1") is ImmersiveChartCommand.Rejected)
        assertEquals(ImmersiveChartCommand.Squeeze(0.1f), ImmersiveChartCommand.parse("squeeze 0.1"))
        assertTrue(ImmersiveChartCommand.parse("squeeze -0.1") is ImmersiveChartCommand.Rejected)
    }

    @Test
    fun `HUD 页与强制显隐`() {
        assertEquals(ImmersiveChartCommand.HudTab(ImmersiveHudTab.SETTINGS), ImmersiveChartCommand.parse("hud settings"))
        assertEquals(ImmersiveChartCommand.HudTab(ImmersiveHudTab.ROUTE), ImmersiveChartCommand.parse("hud route"))
        assertEquals(ImmersiveChartCommand.HudToggle(true), ImmersiveChartCommand.parse("hud on"))
        assertEquals(ImmersiveChartCommand.HudToggle(false), ImmersiveChartCommand.parse("hud off"))
        assertTrue(ImmersiveChartCommand.parse("hud 星图") is ImmersiveChartCommand.Rejected)
    }

    /**
     * BUG-0262 §5.1 的判据入口：`hud panel on|off` 只切面板本体。
     *
     * 必须与 `hud on|off` 区分开（后者连同光标 / 悬停一起收），否则 A/B 差异里
     * 混着琥珀色高光，没法回答"面板背景透没透"。
     */
    @Test
    fun `HUD 面板单独显隐`() {
        assertEquals(ImmersiveChartCommand.HudPanel(true), ImmersiveChartCommand.parse("hud panel on"))
        assertEquals(ImmersiveChartCommand.HudPanel(false), ImmersiveChartCommand.parse("hud panel off"))
        assertEquals(ImmersiveChartCommand.HudPanel(false), ImmersiveChartCommand.parse("hud 面板 关"))
        assertTrue(ImmersiveChartCommand.parse("hud panel") is ImmersiveChartCommand.Rejected)
        assertTrue(ImmersiveChartCommand.parse("hud panel maybe") is ImmersiveChartCommand.Rejected)
    }

    @Test
    fun `HUD 面板逐帧闪烁`() {
        assertEquals(ImmersiveChartCommand.HudBlink(true), ImmersiveChartCommand.parse("hud blink on"))
        assertEquals(ImmersiveChartCommand.HudBlink(false), ImmersiveChartCommand.parse("hud blink off"))
        assertEquals(ImmersiveChartCommand.HudBlink(true), ImmersiveChartCommand.parse("hud 闪烁 开"))
        assertTrue(ImmersiveChartCommand.parse("hud blink") is ImmersiveChartCommand.Rejected)
        assertTrue(ImmersiveChartCommand.parse("hud blink 2") is ImmersiveChartCommand.Rejected)
    }

    @Test
    fun `航点与航线`() {
        assertEquals(ImmersiveChartCommand.Waypoint, ImmersiveChartCommand.parse("wp"))
        assertEquals(ImmersiveChartCommand.ConfirmWaypoint, ImmersiveChartCommand.parse("wp confirm"))
        assertEquals(ImmersiveChartCommand.ClearRoute, ImmersiveChartCommand.parse("route clear"))
        assertEquals(ImmersiveChartCommand.DeleteWaypoint, ImmersiveChartCommand.parse("route delete"))
    }

    @Test
    fun `未知子命令给出用法`() {
        val command = ImmersiveChartCommand.parse("fly 1 2 3")
        assertTrue(command is ImmersiveChartCommand.Rejected)
        assertTrue((command as ImmersiveChartCommand.Rejected).reason.contains("用法"))
    }

    @Test
    fun `改参数支持逐项与复位`() {
        assertEquals(ImmersiveChartCommand.Params(), ImmersiveChartCommand.parse("params"))
        assertEquals(
            ImmersiveChartCommand.Params(cubeEdgeM = 2.4),
            ImmersiveChartCommand.parse("params cube 2.4"),
        )
        assertEquals(
            ImmersiveChartCommand.Params(boundaryRadiusM = 0.25, squeezeDistanceM = 0.08),
            ImmersiveChartCommand.parse("params boundary 0.25 squeeze 0.08"),
        )
        assertEquals(
            ImmersiveChartCommand.Params(cubeEdgeM = 3.0, reset = true),
            ImmersiveChartCommand.parse("params reset cube 3"),
        )
        assertTrue(ImmersiveChartCommand.parse("params cube") is ImmersiveChartCommand.Rejected)
        assertTrue(ImmersiveChartCommand.parse("params cube abc") is ImmersiveChartCommand.Rejected)
        assertTrue(ImmersiveChartCommand.parse("params height 2") is ImmersiveChartCommand.Rejected)
    }

    @Test
    fun `摆位需要三个有限偏移`() {
        assertEquals(
            ImmersiveChartCommand.Place(0f, 0f, -2.5f),
            ImmersiveChartCommand.parse("place 0 0 -2.5"),
        )
        assertTrue(ImmersiveChartCommand.parse("place 0 0") is ImmersiveChartCommand.Rejected)
        assertTrue(ImmersiveChartCommand.parse("place a b c") is ImmersiveChartCommand.Rejected)
    }
}

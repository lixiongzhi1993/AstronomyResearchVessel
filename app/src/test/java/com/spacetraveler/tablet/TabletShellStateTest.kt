package com.spacetraveler.tablet

import com.spacetraveler.window.pages.PortholePage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 平板导航状态机的测试（不需要模拟器：状态类里没有 Compose 界面、也没有 `android.util.Log`）。
 *
 * 覆盖三个最容易出错的点：
 * 1. 返回是**一级一级退**，不是一下跳回主屏；
 * 2. 主屏上不能切页（防止"没打开应用却把页面翻走了"）；
 * 3. 每次导航都留下 [TabletShellState.lastNavigation]，日志与测试都靠它判读。
 */
class TabletShellStateTest {
    @Test fun exitOnlyWhenLeavingWorkshop() {
        var exits = 0
        val shell = TabletShellState { exits++ }
        shell.openPorthole()
        shell.showPortholePage(com.spacetraveler.window.pages.PortholePage.FRAME)
        shell.back()
        assertEquals(0, exits)
        shell.back()
        assertEquals(1, exits)
        shell.openPorthole()
        shell.openSettings()
        assertEquals(2, exits)
    }


    @Test
    fun `初始在主屏且没有导航记录`() {
        val shell = TabletShellState()

        assertEquals(TabletRoute.Home, shell.route)
        assertEquals(PortholePage.OVERVIEW, shell.portholePage)
        assertEquals(null, shell.lastNavigation)
    }

    @Test
    fun `打开舷窗后进入应用概览`() {
        val shell = TabletShellState()

        shell.openPorthole()

        assertEquals(TabletRoute.PortholeApp, shell.route)
        assertEquals(PortholePage.OVERVIEW, shell.portholePage)
        assertTrue(shell.lastNavigation.orEmpty().contains("舷窗"))
    }

    @Test
    fun `应用内切页不改变层级`() {
        val shell = TabletShellState()
        shell.openPorthole()

        shell.showPortholePage(PortholePage.FRAME)

        assertEquals(TabletRoute.PortholeApp, shell.route)
        assertEquals(PortholePage.FRAME, shell.portholePage)
        assertEquals("舷窗页 -> 边框样式", shell.lastNavigation)
    }

    @Test
    fun `重复切到同一页不记录导航`() {
        val shell = TabletShellState()
        shell.openPorthole()
        shell.showPortholePage(PortholePage.SAVE)
        val before = shell.lastNavigation

        shell.showPortholePage(PortholePage.SAVE)

        assertEquals(before, shell.lastNavigation)
    }

    @Test
    fun `返回是逐级退而不是直接回主屏`() {
        val shell = TabletShellState()
        shell.openPorthole()
        shell.showPortholePage(PortholePage.LIST)

        assertTrue(shell.back())
        assertEquals(TabletRoute.PortholeApp, shell.route)
        assertEquals(PortholePage.OVERVIEW, shell.portholePage)

        assertTrue(shell.back())
        assertEquals(TabletRoute.Home, shell.route)
    }

    @Test
    fun `主屏上返回不会越界`() {
        val shell = TabletShellState()

        assertFalse(shell.back())
        assertEquals(TabletRoute.Home, shell.route)
    }

    @Test
    fun `主屏上切页被忽略`() {
        val shell = TabletShellState()

        shell.showPortholePage(PortholePage.COPY)

        assertEquals(PortholePage.OVERVIEW, shell.portholePage)
        assertTrue(shell.lastNavigation.orEmpty().startsWith("忽略"))
    }

    @Test
    fun `应用内可以直接回主屏`() {
        val shell = TabletShellState()
        shell.openPorthole()
        shell.showPortholePage(PortholePage.SHAPE)

        shell.goHome()

        assertEquals(TabletRoute.Home, shell.route)
        assertEquals("返回 主屏", shell.lastNavigation)
    }

    @Test
    fun `回到主屏后再打开舷窗会回到概览页`() {
        val shell = TabletShellState()
        shell.openPorthole()
        shell.showPortholePage(PortholePage.SAVE)
        shell.goHome()

        shell.openPorthole()

        assertEquals(PortholePage.OVERVIEW, shell.portholePage)
    }

    /** 主屏打开帮助后直接返回主屏。 */
    @Test
    fun `打开操作说明记录导航`() {
        val shell = TabletShellState()

        shell.openHelp()

        assertEquals(TabletRoute.HelpApp, shell.route)
        assertEquals("打开 操作说明", shell.lastNavigation)
        assertTrue(shell.back())
        assertEquals(TabletRoute.Home, shell.route)
    }

    /**
     * 操作说明返回**退到设置页**，不是主屏。
     *
     * 玩家是"在设置里点进来读一段"的；直接退回主屏会让人以为设置被关掉了。
     * 这一点只能靠状态机锁住 —— 界面上的返回按钮共用 `shell.back()`。
     */
    @Test
    fun `操作说明返回退到设置页`() {
        val shell = TabletShellState()
        shell.openSettings()
        shell.openHelp()
        shell.openHelp()

        assertTrue(shell.back())

        assertEquals(TabletRoute.SettingsApp, shell.route)
        assertTrue(shell.lastNavigation.orEmpty().contains("设置"))
    }

    /** 设置页再返回一次才回主屏（与其它只有一页的应用一致）。 */
    @Test
    fun `设置页返回主屏`() {
        val shell = TabletShellState()
        shell.openSettings()
        shell.openHelp()
        shell.back()

        assertTrue(shell.back())

        assertEquals(TabletRoute.Home, shell.route)
    }
}

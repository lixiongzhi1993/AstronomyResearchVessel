package com.spacetraveler.navsphere

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 球面线条总开关的锁（BUG-0162）。
 *
 * ## 为什么必须在 JVM 上锁死
 *
 * `hud hide` 原本是"画面干净"与"验得到准星 / 逃逸圈"共同的唯一开关：
 * 录像脚本为了不拍到 2D 面板必须 `hud hide`，代价是球面线条整层消失，
 * 录出来的视频里导航球只剩一颗空球（第 4 次复现）。
 *
 * 拆开之后有两份输入：录制 / 取证显式给的 `override`，与玩家的 `hud hide` 状态。
 * 这里断言三种组合，防止下一次有人把它合并回一个布尔。
 */
class NavSphereLinesVisibilityTest {

    @Test
    fun `强制开时不受 hud hide 影响`() {
        assertTrue(
            "录制必须能在不显示 2D 面板的前提下验到准星",
            navSphereLinesVisible(hudPanelHidden = true, override = true),
        )
        assertTrue(navSphereLinesVisible(hudPanelHidden = false, override = true))
    }

    @Test
    fun `强制关时即使 hud 可见也不画`() {
        assertFalse(navSphereLinesVisible(hudPanelHidden = false, override = false))
        assertFalse(navSphereLinesVisible(hudPanelHidden = true, override = false))
    }

    @Test
    fun `auto 回到跟随 HUD 的历史语义`() {
        assertFalse(
            "没有显式开关时必须与 `hud hide` 一起收，避免玩家看到多余的叠加层",
            navSphereLinesVisible(hudPanelHidden = true, override = null),
        )
        assertTrue(navSphereLinesVisible(hudPanelHidden = false, override = null))
    }

    @Test
    fun `读数文本与确认行同口径`() {
        // 2026-11-21 实测两处写成 `跟随HUD` / `跟随 HUD`，录像脚本按文本判断会漏匹配
        assertEquals("开（强制）", navLinesModeText(override = true, hudPanelHidden = true))
        assertEquals("关（强制）", navLinesModeText(override = false, hudPanelHidden = false))
        assertEquals("跟随 HUD（关）", navLinesModeText(override = null, hudPanelHidden = true))
        assertEquals("跟随 HUD（开）", navLinesModeText(override = null, hudPanelHidden = false))
    }
}

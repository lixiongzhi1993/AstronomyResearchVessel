package com.spacetraveler.starmap.immersive

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [ImmersiveChartMode] 的**迁移不变式**（2026-12-05）。
 *
 * ## 为什么需要这份锁
 *
 * 修前星图模式由编译期常量 `DEBUG_IMMERSIVE_STAR_MAP = true` 决定，设置页写的
 * `ImmersiveChartSettings.mode` 没人读。把常量删掉、改读设置之后，**默认行为必须不变**
 * （新装 / 没存过 的用户仍然得到沉浸式星图），否则这一改就是"把 A/B 对照的默认档换了"。
 *
 * 这四条断言锁的是：默认值、脏存档的兜底、名字往返、以及兜底模式是谁。
 */
class ImmersiveChartModeTest {

    @Test
    fun `默认模式是沉浸式`() {
        assertEquals(ImmersiveChartMode.IMMERSIVE, ImmersiveChartMode.DEFAULT)
    }

    @Test
    fun `没存过或认不出的模式名都回默认`() {
        assertEquals(ImmersiveChartMode.IMMERSIVE, ImmersiveChartMode.fromStoredName(null))
        assertEquals(ImmersiveChartMode.IMMERSIVE, ImmersiveChartMode.fromStoredName(""))
        assertEquals(ImmersiveChartMode.IMMERSIVE, ImmersiveChartMode.fromStoredName("NOT_A_MODE"))
    }

    @Test
    fun `每个模式的存档名往返一致`() {
        for (mode in ImmersiveChartMode.entries) {
            assertEquals(mode, ImmersiveChartMode.fromStoredName(mode.name))
        }
    }

    @Test
    fun `兜底模式是桌面沙盘`() {
        assertEquals(ImmersiveChartMode.TABLETOP, ImmersiveChartMode.IMMERSIVE.fallback)
        // 已经在兜底档时再兜底还是它自己（`fallBackToTabletop()` 幂等的前提）
        assertEquals(ImmersiveChartMode.TABLETOP, ImmersiveChartMode.TABLETOP.fallback)
    }
}

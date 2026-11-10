package com.spacetraveler.platform

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [wifiSignalLevelFromRssi] 的阈值表测试。
 *
 * 这些边界值不是随手挑的：它们决定状态条上点亮几条弧。
 * 改阈值等于改显示结果，所以用测试把「哪个 dBm 应该是几格」钉住。
 */
class WifiSignalLevelTest {

    @Test
    fun `最强的四档：-55 及以上都是满格`() {
        assertEquals(4, wifiSignalLevelFromRssi(-50))
        assertEquals(4, wifiSignalLevelFromRssi(-55))
    }

    @Test
    fun `每档的上下边界`() {
        // -56 落到第三档（差 1 dBm 就掉一格，说明边界是「含下界」）
        assertEquals(3, wifiSignalLevelFromRssi(-56))
        assertEquals(3, wifiSignalLevelFromRssi(-67))
        assertEquals(2, wifiSignalLevelFromRssi(-68))
        assertEquals(2, wifiSignalLevelFromRssi(-75))
        assertEquals(1, wifiSignalLevelFromRssi(-76))
        assertEquals(1, wifiSignalLevelFromRssi(-85))
        assertEquals(0, wifiSignalLevelFromRssi(-86))
    }

    @Test
    fun `非法值与极弱信号都按无信号处理`() {
        // 0 / 正数是驱动给的「未知」占位，不能当满格
        assertEquals(0, wifiSignalLevelFromRssi(0))
        assertEquals(0, wifiSignalLevelFromRssi(42))
        assertEquals(0, wifiSignalLevelFromRssi(-127))
        assertEquals(0, wifiSignalLevelFromRssi(Int.MIN_VALUE))
    }

    @Test
    fun `结果永远在 0 到 4 之间`() {
        for (rssi in -130..0) {
            val level = wifiSignalLevelFromRssi(rssi)
            assert(level in 0..WIFI_SIGNAL_LEVELS) { "rssi=$rssi 给出越界格数 $level" }
        }
    }
}

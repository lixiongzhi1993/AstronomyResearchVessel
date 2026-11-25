package com.spacetraveler.avatar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [AvatarLamp] 的回归锁：随身光的颜色、高度与强度夹取。
 *
 * ## 为什么必须有测试
 *
 * 强度要交给平台原生字段，NaN / 负数 / 超大值都可能让"灯"变成全白或直接失效；
 * 而这类错误在模拟器截图里只表现为"画面怪"，很难指回是哪一处。
 * 所以把"什么值算合法"固化成纯函数并断言。
 */
class AvatarLampTest {

    @Test
    fun `强度夹在零与上界之间`() {
        assertEquals(0f, AvatarLamp.clampIntensity(-5f), 0f)
        assertEquals(0f, AvatarLamp.clampIntensity(0f), 0f)
        assertEquals(25f, AvatarLamp.clampIntensity(25f), 0f)
        assertEquals(AvatarLamp.MAX_INTENSITY, AvatarLamp.clampIntensity(9_999f), 0f)
    }

    @Test
    fun `非有限强度按关灯处理`() {
        assertEquals(0f, AvatarLamp.clampIntensity(Float.NaN), 0f)
        assertEquals(0f, AvatarLamp.clampIntensity(Float.POSITIVE_INFINITY), 0f)
        assertEquals(0f, AvatarLamp.clampIntensity(Float.NEGATIVE_INFINITY), 0f)
    }

    @Test
    fun `默认值落在合法区间内`() {
        assertTrue(AvatarLamp.DEFAULT_INTENSITY > 0f)
        assertTrue(AvatarLamp.DEFAULT_INTENSITY <= AvatarLamp.MAX_INTENSITY)
        // 半径必须是正数（0 会让点光源照不到任何东西）
        assertTrue(AvatarLamp.ATTENUATION_RADIUS_M > 0f)
        // 灯在形象胸口高度：不能贴地（0 m），也不能高过交付身高 1.6 m
        assertTrue(AvatarLamp.HEIGHT_M > 0.3f)
        assertTrue(AvatarLamp.HEIGHT_M < 1.6f)
    }

    @Test
    fun `灯色是暖白`() {
        // 判据：红 ≥ 绿 ≥ 蓝且都不是 0（冷白会把船壳染蓝，纯色会失去"人造光"的感觉）
        assertTrue(AvatarLamp.COLOR.red >= AvatarLamp.COLOR.green)
        assertTrue(AvatarLamp.COLOR.green >= AvatarLamp.COLOR.blue)
        assertTrue(AvatarLamp.COLOR.blue > 0f)
    }
}

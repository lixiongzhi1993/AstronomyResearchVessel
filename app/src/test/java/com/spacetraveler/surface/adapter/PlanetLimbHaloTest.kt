package com.spacetraveler.surface.adapter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 临边光晕的**径向分布**（`limbHaloGlow`）—— 纯函数锁。
 *
 * 这一圈是"外部视角下这颗星有没有大气"的唯一判据，而它的形状只由三个数决定：
 * 外径比 1.16、贴边满强度、内侧羽化 1%。这些数一旦被谁顺手动一下，
 * 编译不会失败、日志不会报错，只会变成"一圈太空雾"或"一圈硬边"。
 *
 * 参考实现：`pre_dev_celestial_lab` 的 `PlanetRenderer.background`
 * （`t = (1.16 − closest) / 0.16`、`glow = t²(3 − 2t)`）。
 */
class PlanetLimbHaloTest {

    /**
     * 剪影**以内**不许发光。
     *
     * 圆形网格的边界就是行星剪影，光晕画在剪影以内等于给地表抹一层雾
     * （加法层没有上限，会把云顶与晨昏线一起推白）。
     */
    @Test
    fun `剪影以内不发光`() {
        listOf(0.0, 0.25, 0.5, 0.9, 0.98).forEach { radius ->
            assertEquals("r=$radius 应当在剪影内且不发光", 0.0, limbHaloGlow(radius), 1e-9)
        }
    }

    /** 剪影边缘（r = 1.0）是满强度：这是参考公式 `t = 1` 的那个点。 */
    @Test
    fun `剪影边缘是满强度`() {
        assertEquals("r=1.0 必须是 1（贴边最亮）", 1.0, limbHaloGlow(1.0), 1e-6)
    }

    /** 外径处与之外必须是 0：否则圆环外面会有一圈方形的贴图边界。 */
    @Test
    fun `外径处归零`() {
        assertEquals("r=1.16 应当是 0", 0.0, limbHaloGlow(PLANET_HALO_RADIUS_RATIO.toDouble()), 1e-6)
        assertEquals("r=1.3 应当是 0", 0.0, limbHaloGlow(1.3), 1e-9)
        assertEquals("r=10 应当是 0", 0.0, limbHaloGlow(10.0), 1e-9)
    }

    /** 从剪影到外径单调不增：中间出现一个"鼓包"就是两圈光。 */
    @Test
    fun `从剪影到外径单调不增`() {
        var previous = limbHaloGlow(1.0)
        var radius = 1.0
        while (radius <= PLANET_HALO_RADIUS_RATIO + 1e-6) {
            val current = limbHaloGlow(radius)
            assertTrue("r=$radius 处回升了（$previous -> $current）", current <= previous + 1e-9)
            previous = current
            radius += 0.005
        }
    }

    /**
     * 中点是 0.5：`t = (1.16 − 1.08) / 0.16 = 0.5`、`smoothstep(0.5) = 0.5`。
     *
     * 这一条是**与参考实现同构**的钉子：若把 `t²(3−2t)` 换成线性或高斯，
     * 中点会离开 0.5，观感从"柔和收边"变成"硬渐变"。
     */
    @Test
    fun `中点亮度等于参考公式的 0_5`() {
        val middle = (PLANET_HALO_RADIUS_RATIO + 1.0) / 2.0
        assertEquals("r=$middle 必须是 0.5", 0.5, limbHaloGlow(middle), 1e-6)
    }

    /** 内侧羽化：把 0 → 1 的阶跃摊在剪影内侧 1%，跨过 r=1 连续。 */
    @Test
    fun `剪影内侧羽化且跨过剪影连续`() {
        val feather = 0.01
        assertEquals("羽化起点仍是 0", 0.0, limbHaloGlow(1.0 - feather), 1e-9)
        val innerHalf = limbHaloGlow(1.0 - feather / 2.0)
        assertTrue("羽化中点应在 0.5 附近（读到 $innerHalf）", innerHalf in 0.4..0.6)
        // 连续性：按 0.0002 的步长扫过整个羽化带，单步不许超过 0.05
        // （阶跃若没摊开，一个像素的半径变化就能让亮度和 0 直接跳到 1，那就是一圈硬边）
        var previous = limbHaloGlow(1.0 - feather)
        var radius = 1.0 - feather
        while (radius <= 1.0 + 1e-9) {
            val current = limbHaloGlow(radius)
            assertTrue("r=$radius 处跳变（$previous -> $current）", current - previous <= 0.05)
            assertTrue("r=$radius 处回升（$previous -> $current）", current >= previous - 1e-9)
            previous = current
            radius += 0.0002
        }
    }

    /** 非有限值不许漏出 NaN（NaN 进顶点色会整块消失，而且不报错）。 */
    @Test
    fun `非有限半径返回零`() {
        assertEquals(0.0, limbHaloGlow(Double.NaN), 0.0)
        assertEquals(0.0, limbHaloGlow(Double.POSITIVE_INFINITY), 0.0)
    }
}

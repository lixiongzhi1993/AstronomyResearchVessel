package com.spacetraveler.star

import com.spacetraveler.universe.adapter.DISC_EDGE_RATIO
import kotlin.math.PI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「吸积盘贴图该长什么样」的回归锁。
 *
 * ## 为什么这一层要单测
 *
 * 贴图生成本身在适配层（要 `Bitmap`），但**形状**是纯函数 [AccretionRing.intensityAt]。
 * 黑洞最容易画错的两件事都能在这里钉住：
 *
 * | 错法 | 症状 | 对应断言 |
 * | --- | --- | --- |
 * | 阴影内部给了亮度 | 黑洞变成一个灰盘，读不出"什么都看不见" | 阴影内强度恒 0 |
 * | 环没压在阴影轮廓上 | 环与光球错位，像"套了个呼拉圈" | 环峰值半径 == `StarCorona.DISC_EDGE_RATIO` |
 * | 外缘没归零 | 贴图边界出现一条直边 | 边界处恒 0 |
 * | 盘面上下一样亮 | 看不出盘在转（真实盘有一侧明显更亮） | 多普勒不对称 > 0.2 |
 */
class AccretionRingTest {

    @Test
    fun `阴影内部不给亮度`() {
        // 阴影是"光子球以内的光逃不出来"，可见光里纯黑。给一点点亮度都会让黑洞看起来像灰盘。
        listOf(0f, 0.1f, 0.25f, AccretionRing.SHADOW_RADIUS - 0.001f).forEach { radius ->
            val level = AccretionRing.intensityAt(radius, angleRadians = 0.0, seed = 42L)
            assertEquals("阴影内（r=$radius）强度必须为 0", 0f, level, 0f)
        }
    }

    @Test
    fun `光子环落在光球轮廓上`() {
        // 纹理里的 0.45 = 光球轮廓（板半边长 = R / DISC_EDGE_RATIO）。
        // 两个常量必须相等，否则环会与阴影错位。
        assertEquals(
            "光子环半径必须等于日冕贴图的圆面归一化半径",
            StarCorona.DISC_EDGE_RATIO,
            AccretionRing.PHOTON_RING_RADIUS,
            1e-6f,
        )
        val peak = AccretionRing.intensityAt(AccretionRing.PHOTON_RING_RADIUS, 0.0, 42L)
        assertTrue("环峰值必须接近满亮度（> 0.6，实得 $peak）", peak > 0.6f)
    }

    @Test
    fun `贴图边界严格归零`() {
        // 不归零的话，四边形（板）的边缘会出现一条直边，加法混合下非常明显。
        listOf(0.95f, 0.99f, 1f, 1.2f).forEach { radius ->
            assertEquals(
                "边界（r=$radius）必须为 0",
                0f,
                AccretionRing.intensityAt(radius, angleRadians = 0.7, seed = 42L),
                0f,
            )
        }
    }

    @Test
    fun `盘面随半径单调变暗`() {
        // 避开光子环（0.45±0.1）再比：0.62 与 0.80 都在盘面上。
        val inner = AccretionRing.intensityAt(0.62f, 0.0, 42L)
        val outer = AccretionRing.intensityAt(0.80f, 0.0, 42L)
        assertTrue("盘面必须内亮外暗（内=$inner 外=$outer）", inner > outer)
        assertTrue("盘面外缘应该明显更暗（外 < 内 × 0.75）", outer < inner * 0.75f)
    }

    @Test
    fun `盘面有多普勒不对称`() {
        // 同一半径、相差 π 的两个极角：一侧朝观察者运动（更亮），另一侧远离（更暗）。
        val approaching = AccretionRing.intensityAt(0.70f, angleRadians = 0.0, seed = 42L)
        val receding = AccretionRing.intensityAt(0.70f, angleRadians = PI, seed = 42L)
        assertTrue(
            "朝向侧必须明显更亮（朝=$approaching 离=$receding）",
            approaching > receding * 1.2f,
        )
    }

    @Test
    fun `同一种子可复算、换种子换条纹`() {
        val level = AccretionRing.intensityAt(0.70f, 0.31, 0x5EA7L)
        assertEquals("同一种子必须给出同一条盘面", level, AccretionRing.intensityAt(0.70f, 0.31, 0x5EA7L), 0f)
        assertNotEquals(
            "换一个种子必须换一套条纹（否则所有黑洞共用一张盘）",
            level,
            AccretionRing.intensityAt(0.70f, 0.31, 0x5EA8L),
        )
    }

    @Test
    fun `全图强度都在 0 到 1 之间`() {
        // 加法层的强度直接进 RGB：超 1 会被钳制，但钳制本身会让环的中心变成一条平顶亮带。
        for (radiusStep in 0..40) {
            val radius = radiusStep / 40f
            for (angleStep in 0 until 16) {
                val level = AccretionRing.intensityAt(radius, angleStep * PI / 8.0, 42L)
                assertTrue("r=$radius 的强度越界：$level", level in 0f..1f)
            }
        }
    }
}

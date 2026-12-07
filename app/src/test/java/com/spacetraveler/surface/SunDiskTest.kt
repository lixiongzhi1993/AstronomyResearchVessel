package com.spacetraveler.surface

import com.spacetraveler.universe.PlanetModel
import com.spacetraveler.celestial.photometry.SunAngularSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 地面天空**太阳盘**（Phase 2.2）的纯函数锁。
 *
 * ## 锁的是什么
 *
 * 1. [SunDisk.brightness] 随太阳高度角的起落：地平线以下恒为 0、天顶附近满亮、
 *    中间单调上升 —— 错一点就是"夜里天上一团白斑"或"正午太阳看不见"；
 * 2. 太阳盘的半角是物理值（0.267°），不是显示下限 —— 它是 1 AU 处太阳本体的真实张角。
 */
class SunDiskTest {

    @Test
    fun `太阳在地平线以下时亮度恒为零`() {
        assertEquals(0f, SunDisk.brightness(-1.0), 1e-6f)
        assertEquals(0f, SunDisk.brightness(0.0), 1e-6f)
        assertEquals(0f, SunDisk.brightness(-0.001), 1e-6f)
    }

    @Test
    fun `太阳在淡入带上端及更高时满亮`() {
        assertEquals("过了淡入带（约 3° 仰角）就该是满亮", 1f, SunDisk.brightness(0.10), 1e-6f)
        assertEquals("天顶（仰角 90°）满亮", 1f, SunDisk.brightness(1.0), 1e-6f)
    }

    @Test
    fun `亮度随高度角单调上升且淡入带内平滑`() {
        val low = SunDisk.brightness(0.01)
        val mid = SunDisk.brightness(0.03)
        val high = SunDisk.brightness(0.05)
        assertTrue("淡入带内亮度必须单调上升", low < mid && mid < high)
        assertTrue("淡入带下端就该接近满亮（smoothstep 在 0.05 处斜率归零）", high > 0.99f)
        // 淡入带两端斜率平滑：0.05° 步长下不会出现跳变
        val justAboveHorizon = SunDisk.brightness(0.0001)
        assertTrue("刚过地平线应该是接近 0 的弱光，而不是啪地一下亮起来", justAboveHorizon < 0.01f)
    }

    @Test
    fun `半角是1AU处太阳的物理张角`() {
        // V7：不再抄一份 0.267°，直接复用 SunAngularSize 的 1 AU 常量（0.26644°）
        assertEquals(SunAngularSize.HALF_ANGLE_AT_ONE_AU_DEG, SunDisk.HALF_ANGLE_DEG, 0f)
        // 全角 0.533°：半径取项目自己的 PlanetModel.SUN_RADIUS_IN_AU（695 631 km），
        // 教科书值 696 340 km 会大 0.05% —— 本项目以生成侧的半径为唯一来源。
        val fullAngleDeg = 2.0 * SunDisk.HALF_ANGLE_DEG.toDouble()
        val expectedFullAngle = Math.toDegrees(2.0 * Math.asin(PlanetModel.SUN_RADIUS_IN_AU))
        assertEquals(expectedFullAngle, fullAngleDeg, 1e-3)
        assertTrue("全角必须落在 0.53° 附近（实际 $fullAngleDeg）", fullAngleDeg in 0.52..0.54)
    }
}

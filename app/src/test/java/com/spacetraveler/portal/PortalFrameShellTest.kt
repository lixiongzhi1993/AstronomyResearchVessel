package com.spacetraveler.portal

import com.spacetraveler.interaction.GRAB_HAND_RADIUS_M
import com.spacetraveler.interaction.GRAB_SHELL_SLACK_M
import com.spacetraveler.interaction.GrabShell
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 传送门门框凸体壳的纯函数锁（2026-12-08，`grab-interaction.md` §2.1）。
 *
 * 这一组锁的正是旧整盒的缺陷形态：**门洞里的空气能抓门**。
 * 门立在原点、偏航 0 时：
 * - 外框 `1.70 × 2.20 × 0.30 m`，开口 `1.19 × 1.911 m`（底边离地 0.124 m 门槛）；
 * - 立柱宽 0.255 m ⇒ 立柱中心在 `x = ±(1.19/2 + 0.255/2) = ±0.7225 m`；
 * - 横梁高 0.165 m ⇒ 横梁中心在 `y = 2.20 − 0.165/2 = 2.1175 m`，下沿 2.035 m。
 */
class PortalFrameShellTest {

    /** 抓握门槛（米）：手球 5.5 cm + 物体侧 1 cm。 */
    private val reachM = GRAB_HAND_RADIUS_M + GRAB_SHELL_SLACK_M

    /** 门立在原点、偏航 0（门宽沿 x、门正面朝 −Z）。 */
    private fun shell(): GrabShell =
        portalFrameShellOf(centerXM = 0f, centerZM = 0f, floorYM = 0f, yawRadians = 0f)

    @Test
    fun `门框由 2 立柱 + 1 横梁组成`() {
        val compound = shell()
        assertTrue(compound is GrabShell.Compound)
        assertEquals(3, (compound as GrabShell.Compound).shells.size)
    }

    @Test
    fun `站在门洞里摸门心不算贴住`() {
        val compound = shell()
        // 开口中心（离地 1 m）：与立柱同高 ⇒ 只差水平 0.595 m（到横梁还差 1.035 m）
        val inDoorway = Vec3(0f, 1.0f, 0f)
        val gap = compound.gapM(inDoorway)
        assertEquals(0.595f, gap, 1e-3f)
        assertFalse("门洞是空的：旧整盒会在这里判成贴住", compound.touches(inDoorway))
    }

    @Test
    fun `门后 0_5 米的空中不算贴住`() {
        val compound = shell()
        assertFalse(compound.touches(Vec3(0f, 1.0f, 0.5f)))
        assertFalse(compound.touches(Vec3(0f, 1.0f, -0.5f)))
    }

    @Test
    fun `手搭在立柱内沿上算贴住`() {
        val compound = shell()
        // 左立柱内沿 x = −0.595，高度 1.2 m
        assertEquals(0f, compound.gapM(Vec3(-0.595f, 1.2f, 0f)), 1e-4f)
        assertTrue(compound.touches(Vec3(-0.595f, 1.2f, 0f)))
        // 右立柱内沿
        assertTrue(compound.touches(Vec3(0.595f, 1.2f, 0f)))
    }

    @Test
    fun `手从立柱外侧贴上来也算贴住`() {
        val compound = shell()
        // 立柱外沿 x = −0.85，再往外 3 cm
        val outside = Vec3(-0.88f, 1.2f, 0f)
        assertEquals(0.03f, compound.gapM(outside), 1e-3f)
        assertTrue("侧着摸门框必须抓得到", compound.touches(outside))
    }

    @Test
    fun `手贴在横梁下沿或上沿都算贴住`() {
        val compound = shell()
        // 横梁下沿 y = 2.035，手在下沿下方 3 cm
        assertEquals(0.03f, compound.gapM(Vec3(0f, 2.005f, 0f)), 1e-3f)
        assertTrue(compound.touches(Vec3(0f, 2.005f, 0f)))
        // 横梁上沿 y = 2.20，手在上方 3 cm
        assertTrue(compound.touches(Vec3(0f, 2.23f, 0f)))
    }

    @Test
    fun `手在门外 1 米远处够不到`() {
        val compound = shell()
        val farInFront = Vec3(0f, 1.2f, -1.0f)
        assertTrue(compound.gapM(farInFront) > reachM)
        assertFalse(compound.touches(farInFront))
    }

    @Test
    fun `门前 6_5 cm 内仍算贴住（1 cm 外扩 + 手半径）`() {
        val compound = shell()
        // 门平面在 z ∈ [−0.15, 0.15]，正面外 6.5 cm ⇒ z = −0.215
        assertTrue(compound.touches(Vec3(-0.7225f, 1.2f, -0.215f)))
        // 再远 1.5 cm 就超出
        assertFalse(compound.touches(Vec3(-0.7225f, 1.2f, -0.23f)))
    }

    @Test
    fun `立柱与横梁的实体内部也算贴住_门洞仍然是空的`() {
        // 可抓握区 = 实体 ∪ 外扩 1 cm（2026-12-08 复核口径）：
        // 立柱 / 横梁长方体内部距离恒为 0；门洞是"物体本身没有材料"的空腔，仍然不命中。
        val compound = shell()
        val insideLeftPost = Vec3(-0.7225f, 1.10f, 0f)
        assertEquals("左立柱体内距离 0", 0f, compound.gapM(insideLeftPost), 1e-4f)
        assertTrue("左立柱体内算贴住", compound.touches(insideLeftPost))
        assertTrue("横梁体内算贴住", compound.touches(Vec3(0f, 2.1175f, 0f)))
        assertFalse("同一高度的门洞中心仍是空的", compound.touches(Vec3(0f, 1.10f, 0f)))
    }

    @Test
    fun `偏航 90 度后立柱换到 z 方向`() {
        val turned =
            portalFrameShellOf(
                centerXM = 0f,
                centerZM = 0f,
                floorYM = 0f,
                yawRadians = Math.toRadians(90.0).toFloat(),
            )
        // 转 90°：门宽沿 z ⇒ 立柱在 z = ±0.7225，x 方向已变薄
        assertTrue(turned.touches(Vec3(0f, 1.2f, 0.7225f)))
        assertFalse(turned.touches(Vec3(0.7225f, 1.2f, 0f)))
    }

    @Test
    fun `门抬到别的地板高度时壳跟着上移`() {
        val lifted =
            portalFrameShellOf(
                centerXM = 1.0f,
                centerZM = -2.0f,
                floorYM = 0.5f,
                yawRadians = 0f,
            )
        // 地板 0.5 m ⇒ 立柱中心高度 0.5 + 1.10
        assertTrue(lifted.touches(Vec3(1.0f - 0.7225f, 1.6f, -2.0f)))
        // 门洞中心仍然空
        assertFalse(lifted.touches(Vec3(1.0f, 1.2f, -2.0f)))
    }
}

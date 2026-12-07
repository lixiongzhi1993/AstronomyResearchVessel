package com.spacetraveler.portal

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [PairedPortalAvailability]：成对矩形传送门的**产品门控**。
 *
 * 这把锁要防的是一种回归：把门重新拴回某个调试开关（"产品里没有门"），
 * 或者把"舷窗世界还没建好"这类**建件前置**混进"该不该有门"（会让日志分不清
 * "门不该存在"与"门还没建出来"）。
 */
class PairedPortalAvailabilityTest {

    @Test
    fun `停靠后的舱内 Stage 才有舱内门`() {
        assertTrue(PairedPortalAvailability.cabinDoor(inCabinStage = true, docked = true))
    }

    @Test
    fun `未停靠时没有舱内门`() {
        assertFalse(
            "没落地就没有另一端的地表，摆一扇通向虚无的门是骗人的（R2）",
            PairedPortalAvailability.cabinDoor(inCabinStage = true, docked = false),
        )
    }

    @Test
    fun `地表 Stage 里舱内门不存在（R7）`() {
        assertFalse(
            "舱内门与舱外门是两个 Stage 里的不同实体，不是同一个对象换位置",
            PairedPortalAvailability.cabinDoor(inCabinStage = false, docked = true),
        )
    }

    @Test
    fun `停靠后的地表 Stage 才有舱外门`() {
        assertTrue(PairedPortalAvailability.exteriorDoor(inSurfaceStage = true, docked = true))
    }

    @Test
    fun `未停靠的地表 Stage 没有舱外门`() {
        assertFalse(
            PairedPortalAvailability.exteriorDoor(inSurfaceStage = true, docked = false),
        )
    }

    @Test
    fun `舱内 Stage 里舱外门不存在`() {
        assertFalse(
            PairedPortalAvailability.exteriorDoor(inSurfaceStage = false, docked = true),
        )
    }

    @Test
    fun `两扇门不会同时在同一个 Stage 里可用`() {
        val combos = listOf(true to true, true to false, false to true, false to false)
        for ((inCabin, docked) in combos) {
            val cabin = PairedPortalAvailability.cabinDoor(inCabin, docked)
            val exterior = PairedPortalAvailability.exteriorDoor(!inCabin, docked)
            assertFalse(
                "同一 Stage 里两扇门不该同时成立（inCabin=$inCabin docked=$docked）",
                cabin && exterior,
            )
        }
    }
}

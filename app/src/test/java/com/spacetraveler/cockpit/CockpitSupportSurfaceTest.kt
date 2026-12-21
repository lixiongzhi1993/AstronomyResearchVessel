package com.spacetraveler.cockpit

import com.spacetraveler.room.occlusion.SupportSlab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * 座舱三件套**摆位高度**的判据（纯函数）。
 *
 * 背景（BUG-0253）：三件套按 `y = 0` = 地板设计的，但平台 Stage 原点不一定在地板上，
 * 而且仪表台足迹可能整体落在床的矩形里 —— 只抬到地板会让它埋进床垫，
 * 一开逐像素遮挡就被床吞掉。用户 2026-12-03 的取舍是"像放在床上一样"。
 *
 * 这些用例锁住的是**判据本身**（哪些面算承载面、什么时候退回地板），
 * 不是某一台机器的数字。
 */
class CockpitSupportSurfaceTest {

    /** 本机模拟器实测的床：`y ∈ [0.39, 1.18]`，俯视 `x ∈ [−0.38, 3.09]`、`z ∈ [−3.10, 0.45]`。 */
    private val bed =
        SupportSlab(
            minXM = -0.38f,
            maxXM = 3.09f,
            minZM = -3.10f,
            maxZM = 0.45f,
            topYM = 1.18f,
            label = "BED",
        )

    private val floor = CockpitSupportSurface.footprintM()

    @Test
    fun `足迹压住床面时 站在床上而不是地板上`() {
        val y =
            CockpitSupportSurface.supportYM(
                footprint = floor,
                slabs = listOf(bed),
                floorYM = 0.39f,
                eyeYM = 2.0f,
            )
        assertEquals("床面 1.18 m + 4 mm 净空", 1.184f, y, 1e-4f)
    }

    @Test
    fun `没有承载面时退回扫描地板`() {
        val y =
            CockpitSupportSurface.supportYM(
                footprint = floor,
                slabs = emptyList(),
                floorYM = 0.39f,
                eyeYM = 2.0f,
            )
        assertEquals(0.394f, y, 1e-4f)
    }

    @Test
    fun `地板也没扫到时退回 Stage 零`() {
        val y =
            CockpitSupportSurface.supportYM(
                footprint = floor,
                slabs = emptyList(),
                floorYM = null,
                eyeYM = 2.0f,
            )
        assertEquals(CockpitSupportSurface.SURFACE_CLEARANCE_M, y, 1e-6f)
    }

    @Test
    fun `只蹭到边角的面不算承载面`() {
        // 床挪到足迹右侧：只在 x 上重叠 5 cm（远低于足迹面积的一半）
        val offside =
            SupportSlab(
                minXM = 0.73f,
                maxXM = 2.00f,
                minZM = -1.28f,
                maxZM = -0.54f,
                topYM = 1.18f,
                label = "BED",
            )
        val picked = CockpitSupportSurface.supportingSlab(floor, listOf(offside), eyeYM = 2.0f)
        assertNull("重叠不足一半时不该被选中", picked)
    }

    @Test
    fun `比眼睛还高的面不是承载面`() {
        // 顶面 1.90 m，眼睛 2.0 m：只差 0.10 m ⇒ 等于把仪表台摆到脸上
        val shelf = bed.copy(topYM = 1.90f, label = "SHELF")
        val picked = CockpitSupportSurface.supportingSlab(floor, listOf(shelf), eyeYM = 2.0f)
        assertNull(picked)
    }

    @Test
    fun `多块合格面时取最高的那块`() {
        val table = bed.copy(topYM = 0.90f, label = "TABLE")
        val y =
            CockpitSupportSurface.supportYM(
                footprint = floor,
                slabs = listOf(table, bed),
                floorYM = 0.39f,
                eyeYM = 2.0f,
            )
        assertEquals(1.184f, y, 1e-4f)
    }

    @Test
    fun `承载面低于地板时以地板为准`() {
        val sunken = bed.copy(topYM = 0.10f, label = "BED")
        val y =
            CockpitSupportSurface.supportYM(
                footprint = floor,
                slabs = listOf(sunken),
                floorYM = 0.39f,
                eyeYM = 2.0f,
            )
        assertEquals(0.394f, y, 1e-4f)
    }

    @Test
    fun `足迹面积与重叠判据自洽`() {
        val footprint = CockpitSupportSurface.footprintM()
        // 1.56 m × 0.88 m（2026-12-09 两杆后移 0.30 m：近边由 −0.54 扩到 −0.40）
        assertEquals(1.56f * 0.88f, footprint.areaM2, 1e-4f)
        // 与本机床的重叠：x 上 1.16 m、z 上 0.88 m（床把足迹整段盖住）
        val overlap = bed.overlapAreaM2(footprint.minXM, footprint.maxXM, footprint.minZM, footprint.maxZM)
        assertEquals(1.16f * 0.88f, overlap, 1e-4f)
        assertEquals(
            true,
            overlap >= footprint.areaM2 * CockpitSupportSurface.MIN_OVERLAP_FRACTION,
        )
    }

    @Test
    fun `足迹平移只挪位置，尺寸不变`() {
        val footprint = CockpitSupportSurface.footprintM()
        val moved = footprint.shiftedBy(dx = 0.5f, dz = -0.256f)
        assertEquals(footprint.minXM + 0.5f, moved.minXM, 1e-6f)
        assertEquals(footprint.maxXM + 0.5f, moved.maxXM, 1e-6f)
        assertEquals(footprint.minZM - 0.256f, moved.minZM, 1e-6f)
        assertEquals(footprint.maxZM - 0.256f, moved.maxZM, 1e-6f)
        assertEquals(footprint.areaM2, moved.areaM2, 1e-6f)
    }

    @Test
    fun `零平移返回同一份足迹`() {
        val footprint = CockpitSupportSurface.footprintM()
        assertSame(footprint, footprint.shiftedBy(dx = 0f, dz = 0f))
    }

    @Test
    fun `足迹平移后与同一张承载面的重叠跟着一起挪`() {
        // 房间几何换到内容空间后，承载面与足迹必须**同时**换：
        // 两边都挪 T 时重叠面积应当与换算前完全相同（判定不因换域而改变结论）。
        val footprint = CockpitSupportSurface.footprintM()
        val shiftDz = -0.256f
        val movedFootprint = footprint.shiftedBy(dx = 0f, dz = shiftDz)
        val movedBed = bed.copy(minZM = bed.minZM + shiftDz, maxZM = bed.maxZM + shiftDz)
        val before = bed.overlapAreaM2(footprint.minXM, footprint.maxXM, footprint.minZM, footprint.maxZM)
        val after =
            movedBed.overlapAreaM2(
                movedFootprint.minXM,
                movedFootprint.maxXM,
                movedFootprint.minZM,
                movedFootprint.maxZM,
            )
        assertEquals(before, after, 1e-4f)
    }
}

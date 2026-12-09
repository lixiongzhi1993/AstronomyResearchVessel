package com.spacetraveler.starmap

import com.spacetraveler.interaction.GRAB_HAND_RADIUS_M
import com.spacetraveler.interaction.GRAB_SHELL_SLACK_M
import com.spacetraveler.interaction.GrabShell
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 星图桌凸体壳的纯函数锁（2026-12-08，`grab-interaction.md` §2.1）。
 *
 * 默认摆位：地板 `y = 0`、沙盘锚点（全息球中心）`y = CENTER_HEIGHT_M ≈ 1.085 m`。
 * 由此反推：桌面高 `0.695 m`、圆盘中心 `0.645 m`、立柱从地面到 `0.595 m`。
 */
class StarMapTableShellTest {

    /** 抓握门槛（米）：手球 5.5 cm + 物体侧 1 cm。 */
    private val reachM = GRAB_HAND_RADIUS_M + GRAB_SHELL_SLACK_M

    /** 地板在 0：锚点 = (0.5, 1.085, −1.0)。 */
    private val anchor = Vec3(0.5f, StarMapSandbox.CENTER_HEIGHT_M, -1.0f)

    /** 桌面圆盘上表面高度（米）。 */
    private val tableTopY = StarMapSandbox.TABLE_HEIGHT_M

    private fun shell(): GrabShell = starMapTableShellOf(anchor)

    @Test
    fun `壳由桌面圆盘与中央立柱两段组成`() {
        val compound = shell()
        assertTrue(compound is GrabShell.Compound)
        assertEquals(2, (compound as GrabShell.Compound).shells.size)
    }

    @Test
    fun `手贴桌面边缘算贴住`() {
        val shell = shell()
        // 桌面半径 0.34：从桌心沿 +x 走到边缘再往外 3 cm
        val edge = Vec3(anchor.x + StarMapSandbox.TABLE_RADIUS_M + 0.03f, tableTopY - 0.05f, anchor.z)
        assertEquals(0.03f, shell.gapM(edge), 1e-3f)
        assertTrue(shell.touches(edge))
    }

    @Test
    fun `手悬在桌面上方 30 cm 抓不到`() {
        val shell = shell()
        val hovering = Vec3(anchor.x, tableTopY + 0.30f, anchor.z)
        assertTrue(shell.gapM(hovering) > reachM)
        assertFalse("旧球近似会在这里判成贴住", shell.touches(hovering))
    }

    @Test
    fun `手悬在全息球下半部也抓不到`() {
        val shell = shell()
        // 旧盒中心就挂在锚点高度上：手在球心下方 20 cm 能"抓空气"
        val insideHologram = Vec3(anchor.x, anchor.y - 0.20f, anchor.z)
        assertFalse(shell.touches(insideHologram))
    }

    @Test
    fun `手在桌面与立柱的实体内部也算贴住`() {
        // 可抓握区 = 实体 ∪ 外扩 1 cm（2026-12-08 复核口径）：圆柱内部距离恒为 0，
        // 不是"柱面外那一层壳"。桌面与立柱是两段独立圆柱，各验一个内部点。
        val shell = shell()
        val insideDisk = Vec3(anchor.x, tableTopY - STARMAP_TABLE_TOP_HALF_HEIGHT_M, anchor.z)
        val insideColumn = Vec3(anchor.x, 0.30f, anchor.z)
        assertEquals("圆盘内部距离 0", 0f, shell.gapM(insideDisk), 1e-4f)
        assertTrue("手可在桌面体内", shell.touches(insideDisk))
        assertEquals("立柱内部距离 0", 0f, shell.gapM(insideColumn), 1e-4f)
        assertTrue("手可在立柱体内", shell.touches(insideColumn))
    }

    @Test
    fun `手贴桌面下表面也算贴住`() {
        val shell = shell()
        val underEdge = Vec3(anchor.x + 0.20f, tableTopY - 0.10f - 0.03f, anchor.z)
        assertEquals(0.03f, shell.gapM(underEdge), 1e-3f)
        assertTrue(shell.touches(underEdge))
    }

    @Test
    fun `手捏住中央立柱也算贴住`() {
        val shell = shell()
        // 立柱半径 0.08：手在柱面外侧 2 cm、离地 0.3 m
        val column = Vec3(anchor.x + STARMAP_COLUMN_RADIUS_M + 0.02f, 0.30f, anchor.z)
        assertEquals(0.02f, shell.gapM(column), 1e-3f)
        assertTrue(shell.touches(column))
    }

    @Test
    fun `桌角外侧 50 cm 的空中抓不到`() {
        val shell = shell()
        // 桌面半径 0.34：对角方向是 0.34，不是盒近似的 0.48
        val corner = Vec3(anchor.x + 0.50f, tableTopY - 0.05f, anchor.z + 0.50f)
        assertTrue(shell.gapM(corner) > reachM)
        assertFalse(shell.touches(corner))
    }

    @Test
    fun `桌子抬高后整壳跟着上移`() {
        val lifted = anchor.copy(y = anchor.y + 0.30f)
        val shell = starMapTableShellOf(lifted)
        val newTop = tableTopY + 0.30f
        assertTrue(shell.touches(Vec3(lifted.x + 0.30f, newTop - 0.05f, lifted.z)))
        assertFalse("旧桌面高度已经不在壳里", shell.touches(Vec3(lifted.x + 0.30f, tableTopY - 0.05f, lifted.z)))
    }

    @Test
    fun `立柱长度由桌面厚度与桌高推出来`() {
        val compound = starMapTableShellOf(anchor) as GrabShell.Compound
        val column = compound.shells.last()
        assertTrue(column is GrabShell.Cylinder)
        val cylinder = column as GrabShell.Cylinder
        // 立柱从地面 0 到桌面下沿 0.695 − 0.10 = 0.595，中心 0.2975
        assertEquals(0.2975f, cylinder.halfHeightM, 1e-3f)
        assertEquals(0.2975f, cylinder.centerM.y, 1e-3f)
    }
}

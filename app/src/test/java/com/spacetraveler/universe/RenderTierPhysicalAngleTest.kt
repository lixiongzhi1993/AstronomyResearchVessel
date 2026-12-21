package com.spacetraveler.universe

import com.spacetraveler.universe.RenderTier
import com.spacetraveler.universe.RenderTiers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **评审 R1（致命项）的锁**：判层级必须用**物理**半角 `asin(R/d)`，不能用被截到 60° 的
 * 显示半角。
 *
 * 一稿就是这么写的：`SHELL = 60–85°` / `WORLD = ≥85°` 用显示半角判，而显示半角被
 * `SystemSkyLayout.displayHalfAngleDegrees` 截在 60° ⇒ 这两档**永远选不中**，
 * 整条"曲壳 → 真世界"的迁移形同不存在。
 */
class RenderTierPhysicalAngleTest {

    @Test
    fun `物理半角 70 度必须判 SHELL`() {
        assertEquals(RenderTier.SHELL, RenderTiers.tierFromAngle(70.0))
    }

    @Test
    fun `同一颗天体用显示半角判永远到不了 WORLD`() {
        // 显示半角被截在 60°：一颗 89° 的天体（真球心在脚下）会被判成 SHELL，
        // WORLD 这一档永远不会出现 —— 这正是 R1 要挡的错误结果
        val displayHalfAngleDegrees = 60.0
        assertEquals(RenderTier.SHELL, RenderTiers.tierFromAngle(displayHalfAngleDegrees))
        assertEquals(RenderTier.WORLD, RenderTiers.tierFromAngle(89.0))
        assertNotEquals(
            "两者必须不同，否则这条测试就没锁住任何东西",
            RenderTiers.tierFromAngle(89.0),
            RenderTiers.tierFromAngle(displayHalfAngleDegrees),
        )
    }

    @Test
    fun `物理半角 89 度必须判 WORLD`() {
        assertEquals(RenderTier.WORLD, RenderTiers.tierFromAngle(89.0))
    }

    @Test
    fun `物理半角是 60 度时贴地带成立`() {
        // 60° 正是 T1/T2 的语义边界：从这里开始"地面"必须画在正确的位置上
        assertTrue(RenderTiers.isSurfaceBand(60.0, Double.POSITIVE_INFINITY))
        assertFalse(RenderTiers.isSurfaceBand(59.999, 100_000.0))
    }
}

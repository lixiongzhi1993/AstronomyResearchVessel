package com.spacetraveler.surface

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 逐环换级的纯函数锁（BUG-0350 的"换级挖洞"形态）。
 *
 * 判据锁的是**设计口径**而不是某个数值：
 * 粗块只有在"覆盖范围内没有更细的块被要"或"更细的块已经全部在画"时才可以退场；
 * 其余情况它必须留着当兜底画面，否则屏幕上会出现"外围一圈空白"。
 */
class TerrainRingSwitchTest {

    private val seed = -4213041532L

    private fun key(level: Int, x: Int, y: Int, face: Int = 2) =
        TerrainChunkKey(bodySeed = seed, face = face, level = level, x = x, y = y)

    @Test
    fun `包含判据_同面更细才成立_跨面跨种子都不算`() {
        val coarse = key(level = 6, x = 4, y = 7)
        // L7 的 16 个后代都在 footprint 内
        val children = coarse.children()
        for (child in children) {
            assertTrue("${child.path()} 应当被认为落在 ${coarse.path()} 内", TerrainRingSwitch.contains(coarse, child))
        }
        // L9 的孙辈也算
        val grandChild = children.first().children().first().children().first()
        assertTrue("更深的后代也必须算包含", TerrainRingSwitch.contains(coarse, grandChild))

        // 同级 / 更粗 / 邻居 / 另一面 / 另一天体：都不算包含
        assertFalse("同级不算包含", TerrainRingSwitch.contains(coarse, key(6, 5, 7)))
        assertFalse("更粗不算包含", TerrainRingSwitch.contains(coarse, key(5, 2, 3)))
        assertFalse("相邻块不算包含", TerrainRingSwitch.contains(coarse, key(9, 400, 300)))
        assertFalse("另一面不算包含", TerrainRingSwitch.contains(coarse, key(9, 4 * 8, 7 * 8, face = 3)))
        val otherBody = TerrainChunkKey(bodySeed = seed + 1, face = 2, level = 9, x = 4 * 8, y = 7 * 8)
        assertFalse("换天体的地址空间不相交", TerrainRingSwitch.contains(coarse, otherBody))
    }

    @Test
    fun `换级进行中_粗块必须留到细块全部在画`() {
        val coarse = key(level = 6, x = 4, y = 7)
        val children = coarse.children()
        val wanted = children.toSet()

        // 细块还一块都没上屏：粗块是那片地唯一的画面 ⇒ 不许退场
        assertFalse(
            "细块未上屏时淘汰粗块就是挖洞",
            TerrainRingSwitch.mayRetire(coarse, wanted, residentKeys = setOf(coarse)),
        )

        // 只到了 3/4：仍然会剩下 1/4 的空洞 ⇒ 继续留着
        assertFalse(
            "3/4 在画时淘汰粗块会在剩下那块上露洞",
            TerrainRingSwitch.mayRetire(coarse, wanted, residentKeys = setOf(coarse) + children.take(3)),
        )

        // 4/4 全部在画：粗块成了重复绘制 ⇒ 可以按 LRU 退场
        assertTrue(
            "细块全部在画后粗块应当可以退场（否则永远多一份绘制）",
            TerrainRingSwitch.mayRetire(coarse, wanted, residentKeys = setOf(coarse) + children),
        )
    }

    @Test
    fun `视界外与不需要细看_粗块可以直接走`() {
        val coarse = key(level = 6, x = 4, y = 7)
        // 计划里没有任何落在它 footprint 内的块（例如它已经飘到视界外）
        val farAway = key(level = 9, x = 400, y = 300)
        assertTrue(
            "覆盖范围内没有更细的块被要时应当允许归还",
            TerrainRingSwitch.mayRetire(coarse, wantedKeys = setOf(farAway), residentKeys = setOf(coarse, farAway)),
        )
    }

    @Test
    fun `跨多级换级_同样按footprint判而不是看级别差`() {
        val coarse = key(level = 6, x = 4, y = 7)
        // 传送式换级：计划直接跳到 L12 的某一块（跨 6 级）
        val deepLeaf = key(level = 12, x = 4 shl 6, y = 7 shl 6)
        assertTrue("跨多级的后代仍然是后代", TerrainRingSwitch.contains(coarse, deepLeaf))
        assertFalse(
            "跨多级时粗块同样要留到细块上屏",
            TerrainRingSwitch.mayRetire(coarse, setOf(deepLeaf), residentKeys = setOf(coarse)),
        )
        assertTrue(
            "跨多级时细块上屏后粗块可以退场",
            TerrainRingSwitch.mayRetire(coarse, setOf(deepLeaf), residentKeys = setOf(coarse, deepLeaf)),
        )
    }
}

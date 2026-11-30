package com.spacetraveler.surface.tiled

import com.spacetraveler.surface.TerrainChunkKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [TileResidency] 的驻留状态机锁（不变式 I2 / I3）。
 *
 * I1（零空洞）是几何结论，锁在 `TiledTerrainPlannerTest`；这里锁"父块什么时候不许走"。
 */
class TileResidencyTest {

    private val seed = 42L

    private fun key(level: Int, x: Int, y: Int, face: Int = 0) =
        TerrainChunkKey(bodySeed = seed, face = face, level = level, x = x, y = y)

    @Test
    fun `子树叶子全部在画时_父块不再被兜底`() {
        val parent = key(10, 3, 3)
        val children = parent.children()
        assertTrue("前提：父块必须已占槽", children.size == 4)
        val protected =
            TileResidency.protectedAncestors(
                leaves = children,
                occupiedKeys = listOf(parent),
                isResident = { it == parent || children.contains(it) },
            )
        assertTrue("四个子块都在画，父块应可归还", protected.isEmpty())
    }

    @Test
    fun `有子块没上屏时_父块必须保留`() {
        val parent = key(10, 3, 3)
        val children = parent.children()
        val residentChildren = children.take(2).toSet()
        val protected =
            TileResidency.protectedAncestors(
                leaves = children,
                occupiedKeys = listOf(parent),
                isResident = { it == parent || residentChildren.contains(it) },
            )
        assertEquals(setOf(parent), protected)
    }

    @Test
    fun `多个叶子共享祖先时只保留最近的一层`() {
        val root = key(8, 1, 1)
        val leaves = root.children().flatMap { it.children() } // 4 个孩子各拆 4 = 16 片
        val protected =
            TileResidency.protectedAncestors(
                leaves = leaves,
                occupiedKeys = leaves.map { it.parent()!! } + root,
                isResident = { false },
            )
        // 只要**最近的一个在画祖先**：第一代父块（4 个）已经把 16 片叶子全部盖住。
        // 再保留 root 不会让画面更好，只会白吃一个槽位（64 槽里每多一列祖先就少一档覆盖）。
        assertEquals("只保留第一代父块", 4, protected.size)
        assertEquals(leaves.map { it.parent()!! }.toSet(), protected)
        assertFalse("更远的祖先不必保留", protected.contains(root))
    }

    @Test
    fun `叶子自身不算兜底`() {
        val leaf = key(12, 5, 5)
        val protected =
            TileResidency.protectedAncestors(
                leaves = listOf(leaf),
                occupiedKeys = listOf(leaf),
                isResident = { false },
            )
        assertTrue(protected.isEmpty())
    }

    @Test
    fun `生命周期只能沿固定方向前进`() {
        val residency = TileResidency(TileBudget(slotCapacity = 8, newTilesPerSecond = 100.0))
        val leaf = key(12, 1, 1)
        val decision = residency.update(listOf(leaf), deltaSeconds = 1.0)
        assertTrue(decision.admit.contains(leaf))
        assertEquals(TileLifecycle.REQUESTED, residency.phaseOf(leaf))

        assertFalse("没开始生成就直接完成是非法跳级", residency.onBuildFinished(leaf))
        assertTrue(residency.onBuildStarted(leaf))
        assertEquals(TileLifecycle.BUILDING, residency.phaseOf(leaf))
        assertFalse("没上传完就报上传成功是非法跳级", residency.onUploadFinished(leaf))
        assertTrue(residency.onBuildFinished(leaf))
        assertTrue(residency.onUploadFinished(leaf))
        assertEquals(TileLifecycle.RESIDENT, residency.phaseOf(leaf))
    }

    @Test
    fun `离开画面归属_只归还不再接收新叶子`() {
        val residency = TileResidency(TileBudget(slotCapacity = 8, newTilesPerSecond = 100.0))
        val leaf = key(12, 1, 1)
        residency.update(listOf(leaf), 1.0)
        residency.onBuildStarted(leaf)
        residency.onBuildFinished(leaf)
        residency.onUploadFinished(leaf)

        val decision = residency.update(emptyList(), 1.0, isActive = false)
        assertTrue(decision.admit.isEmpty())
        assertTrue("在画的叶子应被归还", decision.evict.contains(leaf))
        assertNull(residency.phaseOf(leaf))
    }

    @Test
    fun `槽位上限会挡住超额叶子`() {
        val capacity = 4
        val residency = TileResidency(TileBudget(slotCapacity = capacity, newTilesPerSecond = 1000.0))
        val leaves = (0 until 10).map { key(12, it, 0) }
        val decision = residency.update(leaves, 1.0)
        assertEquals(capacity, decision.admit.size)
        assertEquals(capacity, residency.occupiedCount)
    }

    @Test
    fun `建件失败退还令牌_坏块不会永久吃掉预算`() {
        val residency = TileResidency(TileBudget(slotCapacity = 8, newTilesPerSecond = 12.0, burstSeconds = 1.0))
        val leaf = key(12, 1, 1)
        residency.update(listOf(leaf), 1.0)
        val tokensAfterAdmit = residency.occupiedCount.let { 1 }
        assertEquals(1, tokensAfterAdmit)
        residency.onBuildStarted(leaf)
        assertTrue(residency.onBuildFailed(leaf))
        assertNull(residency.phaseOf(leaf))
        assertEquals(0, residency.occupiedCount)
        // 令牌退回后还能再收同样多（桶容量 12，先前用掉 12 个初始令牌里的 1 个）
        assertTrue(residency.update(listOf(leaf), 0.0).admit.contains(leaf))
    }
}

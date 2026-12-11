package com.spacetraveler.surface

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 锁住「换天体复用槽位」这条设计契约（设计 `landing-and-terrain.md` §6.5，BUG-0351）。
 *
 * 这些用例不是算术练习：它们回答的是"**换一颗行星要不要重付 36/64 份建件**"。
 * 一旦有人把策略改回"换天体重建"，`reuseOnBodyChange(36, 36)` 会先失败。
 */
class TerrainSlotLifetimeTest {

    @Test
    fun `建满的环带池换天体时复用`() {
        assertTrue(TerrainSlotLifetime.reuseOnBodyChange(builtSlotCount = 36, slotCapacity = 36))
    }

    @Test
    fun `建满的瓦片流池换天体时复用`() {
        assertTrue(TerrainSlotLifetime.reuseOnBodyChange(builtSlotCount = 64, slotCapacity = 64))
    }

    @Test
    fun `没建满必须重建`() {
        assertFalse(TerrainSlotLifetime.reuseOnBodyChange(builtSlotCount = 35, slotCapacity = 36))
        assertFalse(TerrainSlotLifetime.reuseOnBodyChange(builtSlotCount = 0, slotCapacity = 36))
    }

    @Test
    fun `容量无效时不复用`() {
        assertFalse(TerrainSlotLifetime.reuseOnBodyChange(builtSlotCount = 0, slotCapacity = 0))
        assertFalse(TerrainSlotLifetime.reuseOnBodyChange(builtSlotCount = 36, slotCapacity = 0))
    }
}

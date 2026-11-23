// 移植自：E:/pico/labs/pre_dev_sky_lab/src/test/kotlin/com/spacetraveler/predev/sky/galaxy/GalaxySeedsTest.kt
// 原测试：自研，无第三方代码，见 docs/architecture/ADR-0020
// 移植日期：2026-11-15 · 改动：包名改为 com.spacetraveler.galaxy
package com.spacetraveler.galaxy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 星系 seed 的唯一性与可复现性。
 *
 * 判据来自需求："每个星系都应该有唯一的生成 seed"。这里把"唯一"落成两条可执行检查：
 * 1. 一段连续 index 内不重复；
 * 2. 不同命名空间（近邻 / 团成员 / 走廊）不互相撞车。
 *
 * 已知星系另有一条：seed 由 id 决定，改名大小写不影响，换列表顺序也不影响。
 */
class GalaxySeedsTest {

    @Test
    fun `连续 index 的 seed 互不相同`() {
        val seeds = (0 until 8192).map { GalaxySeeds.forIndex(worldSeed = 7L, index = it) }
        assertEquals("8192 个连续 index 出现了重复 seed", seeds.size, seeds.toSet().size)
    }

    @Test
    fun `同一输入永远得到同一 seed`() {
        assertEquals(GalaxySeeds.forIndex(11L, 3), GalaxySeeds.forIndex(11L, 3))
        assertEquals(GalaxySeeds.forCatalogue(11L, "m51"), GalaxySeeds.forCatalogue(11L, "m51"))
    }

    @Test
    fun `不同世界 seed 与命名空间互不重叠`() {
        val nearby = (0 until 512).map {
            GalaxySeeds.forIndex(7L xor GalaxySeeds.DOMAIN_NEARBY, it)
        }
        val cluster = (0 until 512).map {
            GalaxySeeds.forIndex(7L xor GalaxySeeds.DOMAIN_CLUSTER, it)
        }
        val corridor = (0 until 512).map {
            GalaxySeeds.forIndex(7L xor GalaxySeeds.DOMAIN_CORRIDOR, it)
        }
        val all = nearby + cluster + corridor
        assertEquals("三个命名空间的 seed 出现重叠", all.size, all.toSet().size)

        val otherWorld = GalaxySeeds.forIndex(worldSeed = 8L, index = 0)
        assertNotEquals("换世界 seed 应该换一组星系", GalaxySeeds.forIndex(7L, 0), otherWorld)
    }

    @Test
    fun `已知星系的 seed 由 id 决定且大小写不敏感`() {
        assertEquals(
            GalaxySeeds.forCatalogue(7L, "m31"),
            GalaxySeeds.forCatalogue(7L, "M31"),
        )
        assertNotEquals(
            GalaxySeeds.forCatalogue(7L, "m31"),
            GalaxySeeds.forCatalogue(7L, "m33"),
        )
    }

    @Test
    fun `星表里的已知星系 seed 互不相同且不与随机序列重叠`() {
        val worldSeed = 7L xor GalaxySeeds.DOMAIN_NEARBY
        val catalogueIds = listOf(
            "milkyway", "m31", "m33", "lmc", "smc", "m51",
            "m101", "m81", "m104", "m87", "cenA", "m83",
        )
        val catalogueSeeds = catalogueIds.map { GalaxySeeds.forCatalogue(worldSeed, it) }
        assertEquals("已知星系 seed 出现重复", catalogueSeeds.size, catalogueSeeds.toSet().size)

        val randomSeeds = (0 until 1024).map { GalaxySeeds.forIndex(worldSeed, it) }
        assertTrue(
            "已知星系 seed 与同命名空间的随机序列撞车",
            catalogueSeeds.none { it in randomSeeds.toSet() },
        )
    }
}

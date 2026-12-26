package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import com.spacetraveler.math.fnv1a64
import com.spacetraveler.universe.PROCEDURAL_RECIPE_VERSION
import com.spacetraveler.universe.ProceduralUniverse
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 追加式扩容的单测（施工图 §7 S2 的三条判据）。
 *
 * ## 为什么这三条必须钉住
 *
 * 望远镜要把星系成员展开到 [com.spacetraveler.universe.TelescopeSystemMarkers.MARKER_LIMIT] 个，
 * 而跃迁目标表只用 [ProceduralUniverse.SYSTEMS_PER_GALAXY] 个。两者**共用同一套生成图**。
 * 一旦扩容时老成员换了脸，"望远镜里看到的那颗"与"锁得到的那颗"就会是两个目标，
 * 而这类错误不会崩、不会报错，只会让导航悄悄锁到错的东西上 —— 所以只能用断言拦。
 *
 * 第三条（`fnv1a64` 跨语言向量）是为了让"同种子同宇宙"这句话**可以被外部复算**：
 * 换语言、换实现之后，仍能拿标准向量对照，而不是"我们自己测得一致"。
 */
class ProceduralUniverseAppendTest {

    /** 造一个星系目标（望远镜展开的唯一入口）。 */
    private fun galaxy(id: String = "cluster:Abell 1656-G1"): WarpTarget =
        WarpTarget(
            id = id,
            name = "测试星系",
            kind = WarpTargetKind.GALAXY,
            direction = Vec3(0f, 0f, 1f),
            distanceLightYears = 3.2e8,
            parentId = "cluster:Abell 1656",
        )

    @Test
    fun `同一个 id 反复展开逐字段相同`() {
        val galaxy = galaxy()
        val first = ProceduralUniverse.systemsOf(galaxy, count = 64)
        val second = ProceduralUniverse.systemsOf(galaxy, count = 64)
        // WarpTarget 是 data class ⇒ 逐字段比较；"同 id 幂等"就落在这条上
        assertEquals("同一 id 必须展开出同一张表", first, second)
        assertEquals("id 不能重复", 64, first.map { it.id }.toSet().size)
    }

    @Test
    fun `扩容后前五项与默认规模逐字段相同`() {
        val galaxy = galaxy()
        val expanded = ProceduralUniverse.systemsOf(galaxy, count = 64)
        val default = ProceduralUniverse.systemsOf(galaxy)
        assertEquals("默认规模仍是五个", ProceduralUniverse.SYSTEMS_PER_GALAXY, default.size)
        // 这是"追加式"的全部含义：扩容只往后加，不重排、不均匀化、不改已有成员
        assertEquals("前五项必须逐字段相同", default, expanded.take(default.size))
    }

    @Test
    fun `扩容后的成员 id 沿同一条下标序列`() {
        val expanded = ProceduralUniverse.systemsOf(galaxy(), count = 64)
        assertEquals(
            "id 必须仍是 <星系 id>-S<下标 + 1>，第 64 个是 -S64",
            "cluster:Abell 1656-G1-S1",
            expanded.first().id,
        )
        assertEquals("cluster:Abell 1656-G1-S64", expanded.last().id)
        expanded.forEachIndexed { index, system ->
            assertEquals(WarpTargetKind.PLANETARY_SYSTEM, system.kind)
            assertEquals("parentId 必须指向这个星系", "cluster:Abell 1656-G1", system.parentId)
            assertEquals("下标必须连续", "cluster:Abell 1656-G1-S${index + 1}", system.id)
            assertTrue("距离必须为正", system.distanceLightYears > 0.0)
        }
    }

    @Test
    fun `上限非正时返回空表`() {
        val galaxy = galaxy()
        assertTrue(ProceduralUniverse.systemsOf(galaxy, count = 0).isEmpty())
        assertTrue(ProceduralUniverse.systemsOf(galaxy, count = -5).isEmpty())
    }

    @Test
    fun `非星系目标不展开`() {
        val cluster =
            WarpTarget(
                id = "cluster:Abell 1656",
                name = "阿贝尔 1656",
                kind = WarpTargetKind.GALAXY_CLUSTER,
                direction = Vec3(0f, 1f, 0f),
                distanceLightYears = 3.2e8,
            )
        assertTrue(ProceduralUniverse.systemsOf(cluster, count = 64).isEmpty())
    }

    @Test
    fun `fnv1a64 与标准向量一致`() {
        // 标准 FNV-1a 64 位向量（空串 / 单字符 / 常见词）：用来证明"同种子同宇宙"
        // 不是"我们自己的实现自己测"，换语言重写也能对上。
        assertEquals(0xcbf29ce484222325UL.toLong(), fnv1a64(""))
        assertEquals(0xaf63dc4c8601ec8cUL.toLong(), fnv1a64("a"))
        assertEquals(0xa430d84680aabd0bUL.toLong(), fnv1a64("hello"))
        // 望远镜真正用到的那条拼法（星系 id + 成员下标）
        assertEquals(0xd723b00c42fcf9e0UL.toLong(), fnv1a64("Abell 1656-G1/s0"))
    }

    @Test
    fun `配方版本是显式常量`() {
        // 版本号本身没有行为，但它是"同 id 换脸"的唯一可追溯依据：
        // 有人改了密度常数却忘了 +1 时，这里至少能提醒他看一遍判据注释。
        assertEquals("改配方必须同步 +1（判据见 ProceduralRecipe.kt）", 2, PROCEDURAL_RECIPE_VERSION)
    }
}

package com.spacetraveler.telescope

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [TelescopeReach]：可达层级的纯函数锁（方案 §5.6）。
 *
 * **不许**直接调 `ProceduralUniverse` 生成本身；这里注入 `childrenOf`，
 * 模拟"虚拟天体已关闭 / 星表抽样外 / 正常展开"三种宇宙状态。
 */
class TelescopeReachTest {

    private val noChildren: (String) -> List<WarpTarget> = { emptyList() }

    @Test
    fun `星系有行星系成员时可以继续下潜`() {
        val children: (String) -> List<WarpTarget> = { id ->
            if (id == "g1") listOf(target("g1-S1", WarpTargetKind.PLANETARY_SYSTEM)) else emptyList()
        }
        assertTrue(TelescopeReach.canDescend(WarpTargetKind.GALAXY, "g1", children))
    }

    @Test
    fun `星系没有成员时停在星系`() {
        assertFalse(TelescopeReach.canDescend(WarpTargetKind.GALAXY, "g2", noChildren))
        val verdict = TelescopeReach.evaluate(WarpTargetKind.GALAXY, "g2", noChildren)
        assertFalse(verdict.canDescend)
        assertTrue(verdict.reason.contains("没有可解析的成员"))
    }

    @Test
    fun `星系团只认星系成员`() {
        val onlySystems: (String) -> List<WarpTarget> = { listOf(target("x-S1", WarpTargetKind.PLANETARY_SYSTEM)) }
        val withGalaxy: (String) -> List<WarpTarget> = { listOf(target("x-G1", WarpTargetKind.GALAXY)) }
        assertFalse(TelescopeReach.canDescend(WarpTargetKind.GALAXY_CLUSTER, "c1", onlySystems))
        assertTrue(TelescopeReach.canDescend(WarpTargetKind.GALAXY_CLUSTER, "c2", withGalaxy))
    }

    @Test
    fun `行星系恒为终点`() {
        val withChildren: (String) -> List<WarpTarget> = { listOf(target("p1", WarpTargetKind.PLANET)) }
        assertFalse(TelescopeReach.canDescend(WarpTargetKind.PLANETARY_SYSTEM, "s1", withChildren))
        val verdict = TelescopeReach.evaluate(WarpTargetKind.PLANETARY_SYSTEM, "s1", withChildren)
        assertFalse(verdict.canDescend)
        assertTrue(verdict.reason.contains("终点"))
    }

    @Test
    fun `星体不是可进入结构`() {
        assertFalse(TelescopeReach.canDescend(WarpTargetKind.STAR, "st1", noChildren))
        assertFalse(TelescopeReach.canDescend(WarpTargetKind.PLANET, "p1", noChildren))
        val verdict = TelescopeReach.evaluate(WarpTargetKind.STAR, "st1", noChildren)
        assertFalse(verdict.canDescend)
        assertTrue(verdict.reason.contains("不是可跃迁结构"))
    }

    @Test
    fun `childrenOf 抛异常时按没有成员处理`() {
        val throwing: (String) -> List<WarpTarget> = { error("星图还没建好") }
        assertFalse(TelescopeReach.canDescend(WarpTargetKind.GALAXY, "g3", throwing))
    }

    private fun target(id: String, kind: WarpTargetKind): WarpTarget =
        WarpTarget(
            id = id,
            name = id,
            kind = kind,
            direction = Vec3(0f, 0f, -1f),
            distanceLightYears = 1.0,
        )
}

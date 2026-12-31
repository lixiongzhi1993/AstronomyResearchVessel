package com.spacetraveler.hud

import com.spacetraveler.math.Vec3
import com.spacetraveler.starmap.immersive.ChartFlightMap
import com.spacetraveler.universe.SolarSystem
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.universe.centerDesignationOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** T-TEST 对照原构图函数，验证示意图可复用的输入与必须失效的边界。 */
class HudSystemDiagramCacheTest {
    /** 使用实际太阳系及其导航表，涵盖主星、行星和卫星。 */
    private val system = SolarSystem.SYSTEM
    private val targets = ChartFlightMap.bodies(system.id, Vec3.FORWARD)
    private val cache = HudSystemDiagramCache()

    /** 固定船位复用整张图，船位移动替换导航几何时也不需要重算轨道。 */
    @Test fun motionDoesNotRebuildTheSchematic() {
        val first = cache.bodies(system, targets)
        assertEquals(47, first.size)
        assertEquals(hudSystemBodiesOf(system, targets), first)
        repeat(1000) { assertSame(first, cache.bodies(system, targets)) }
        val moved = targets.map { it.copy(direction = Vec3.RIGHT, distanceLightYears = it.distanceLightYears * 2) }
        assertEquals(hudSystemBodiesOf(system, moved), first)
        assertSame(first, cache.bodies(system, moved))
    }

    /** 同名系统亦可能有不同的轨道数据，恢复旧系统不能沿用新图。 */
    @Test fun sameIdWithDifferentOrbitsAndReturn() {
        val original = cache.bodies(system, targets)
        val changed = system.copy(moons = emptyList())
        val newDiagram = cache.bodies(changed, targets)
        assertEquals(hudSystemBodiesOf(changed, targets), newDiagram)
        assertEquals(original.size - system.moons.size, newDiagram.size)
        val restored = cache.bodies(system, targets)
        assertEquals(original, restored)
        assertNotSame(original, restored)
    }

    /** 同一个可变列表里替换了主星，不能沿用上次的名称、颜色和种类。 */
    @Test fun mutableListUpdatesNamesKindsAndTargetIds() {
        val rows = targets.toMutableList()
        val center = rows.indexOfFirst { it.id == centerDesignationOf(system.id) }
        val original = cache.bodies(system, rows)
        rows[center] = rows[center].copy(name = "重命名")
        val renamed = cache.bodies(system, rows)
        assertEquals("重命名", renamed.single { it.isCenter }.name)
        assertNotSame(original, renamed)
        rows[center] = rows[center].copy(kind = WarpTargetKind.BLACK_HOLE)
        val recolored = cache.bodies(system, rows)
        assertEquals(hudSystemBodiesOf(system, rows), recolored)
        assertNotSame(renamed, recolored)
        rows[center] = rows[center].copy(id = "another-center")
        assertNull(cache.bodies(system, rows).singleOrNull { it.isCenter })
    }

    /** 同名候选按输入顺序择首，不能只按标识集合判等。 */
    @Test fun orderIsSignificantForAmbiguousLabels() {
        val planet = system.planets.first()
        val body = targets.first { it.id == planet.name }
        val alias = body.copy(id = "alias", name = planet.name)
        val before = cache.bodies(system, listOf(alias, body))
        val after = cache.bodies(system, listOf(body, alias))
        assertEquals("alias", before.first().targetId)
        assertEquals(body.id, after.first().targetId)
    }

    /** 临时空表不能留下旧目标，离场后再次进入也重新构图。 */
    @Test fun missingTargetsAndTeardownReleaseTheLastEntry() {
        cache.bodies(system, targets)
        val empty = cache.bodies(system, emptyList())
        assertEquals(hudSystemBodiesOf(system), empty)
        empty.forEach { assertNull(it.targetId) }
        val restored = cache.bodies(system, targets)
        cache.clear()
        cache.clear()
        assertNotSame(restored, cache.bodies(system, targets))
    }
}

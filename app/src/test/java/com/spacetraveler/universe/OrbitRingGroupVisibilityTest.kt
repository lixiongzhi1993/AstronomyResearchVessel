package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.SkyTint
import com.spacetraveler.universe.adapter.ORBIT_RING_GROUP_COUNT
import com.spacetraveler.universe.adapter.OrbitRingPath
import com.spacetraveler.universe.adapter.orbitGroupShouldShow
import com.spacetraveler.universe.adapter.splitOrbitRingGroups
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `splitOrbitRingGroups` / `orbitGroupShouldShow` 的回归锁（BUG-0278）。
 *
 * ## 锁的是什么
 *
 * 轨道线网格按半长轴拆成 [ORBIT_RING_GROUP_COUNT] 组常驻，只做显隐。换行星系时
 * 行星数可能**变少**（例如开局太阳系 8 颗 → 跃迁到单行星系），分不到线的组必须
 * 显式收起；如果调用方对空组"跳过不动"，上一次行星系的网格会继续显示 ——
 * 表现是 HUD 写"行星 1"、窗外却有七八条同心轨道，且恒星不在环心。
 *
 * 真实缺陷发生在 `PortholeSpace`（绑平台对象，JVM 测不了），但"哪几组空 / 哪几组该显示"
 * 是纯函数，所以这里把**跨系的组数变化**钉死：只要有人把"空组也要显示"写回来，本类必失败。
 */
class OrbitRingGroupVisibilityTest {

    /** 造一条假的轨道线；[semiMajorAxisAu] 只用来保证各条线内容不同（不参与分组判定）。 */
    private fun path(semiMajorAxisAu: Double): OrbitRingPath {
        val direction = Vec3(1f, semiMajorAxisAu.toFloat(), 0f).normalized()
        return OrbitRingPath(
            directions = listOf(direction, direction),
            fades = listOf(1f, 1f),
            tint = SkyTint(0.45f, 0.32f, 0.027f),
        )
    }

    /** 造 [count] 条线（内→外）。 */
    private fun paths(count: Int): List<OrbitRingPath> = (0 until count).map { path(0.4 + it) }

    @Test
    fun `单行星系只显示第 0 组`() {
        val shouldShow = orbitGroupShouldShow(paths(1))
        assertEquals("组数固定为 ${ORBIT_RING_GROUP_COUNT}", ORBIT_RING_GROUP_COUNT, shouldShow.size)
        assertTrue("唯一那条轨道线落在内组", shouldShow[0])
        for (groupIndex in 1 until ORBIT_RING_GROUP_COUNT) {
            assertFalse(
                "第 $groupIndex 组在当前单行星系没有线，必须收起" +
                    "（否则会留着上一个行星系的网格：HUD 行星 1 / 窗外多条同心圆）",
                shouldShow[groupIndex],
            )
        }
    }

    @Test
    fun `从八颗行星换到一颗行星时有五组必须收起`() {
        val eightPlanets = orbitGroupShouldShow(paths(8))
        assertTrue("八条线应铺满全部组", eightPlanets.all { it })

        // 真正的缺陷路径：换到行星更少的系。旧实现只重建"分到线的那一组"，
        // 另外五组继续显示上一次行星系的几何。
        val onePlanet = orbitGroupShouldShow(paths(1))
        val hiddenCount = onePlanet.count { !it }
        assertEquals(
            "换到单行星系后必须收起 ${ORBIT_RING_GROUP_COUNT - 1} 组旧网格",
            ORBIT_RING_GROUP_COUNT - 1,
            hiddenCount,
        )
    }

    @Test
    fun `没有行星时所有组都收起`() {
        val shouldShow = orbitGroupShouldShow(emptyList())
        assertTrue("空系不能有任何一组还显示", shouldShow.none { it })
    }

    @Test
    fun `分组保持内到外的顺序`() {
        val input = paths(8)
        val groups = splitOrbitRingGroups(input)
        // 摊平后必须与输入同序：内组先出，玩家先看到离自己最近的轨道。
        assertEquals("分组不得打乱半长轴顺序", input, groups.flatten())
    }

    @Test
    fun `一条线也要落进第 0 组`() {
        val groups = splitOrbitRingGroups(paths(1))
        assertEquals("单条线必须落在内组，不能因为整除落到最后一组", 1, groups[0].size)
    }
}

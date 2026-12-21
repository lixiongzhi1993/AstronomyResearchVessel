package com.spacetraveler.autopilot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * `route start` 的航点校验：只认**当前行星系活星体表**给出的名字 / id。
 *
 * 回归对象是 BUG-0178：校验源写死成母星系星表后，跃迁到别的行星系就一条航线都起不来。
 */
class RouteWaypointCheckTest {

    /** 三个航点的轴：第一个命中名字、第二个命中 id、第三个谁都不命中。 */
    private val nameHit = RouteTarget(bodyLabel = "火星")
    private val idHit = RouteTarget(bodyLabel = "谷神星")
    private val miss = RouteTarget(bodyLabel = "(虚拟)未知岩石行星-b")

    @Test
    fun `空航线没有未知航点`() {
        assertNull(RouteWaypointCheck.firstUnknown(emptyList(), setOf("地球")))
    }

    @Test
    fun `按名字命中时放行`() {
        assertNull(RouteWaypointCheck.firstUnknown(listOf(nameHit), setOf("火星", "地球")))
    }

    @Test
    fun `按 id 命中时放行（nav lock 写的是 id）`() {
        // 调用方把名字与 id 并进同一个集合；这里模拟"只有 id 在这份表里"的情形。
        assertNull(RouteWaypointCheck.firstUnknown(listOf(idHit), setOf("谷神星")))
    }

    @Test
    fun `星体表为空时第一个航点就是未知（虚空里）`() {
        assertEquals(nameHit, RouteWaypointCheck.firstUnknown(listOf(nameHit), emptySet()))
    }

    @Test
    fun `返回第一个找不到的航点而不是最后一个`() {
        val unknown =
            RouteWaypointCheck.firstUnknown(
                waypoints = listOf(nameHit, miss, idHit),
                knownLabels = setOf("火星", "谷神星"),
            )
        assertEquals(miss, unknown)
    }

    @Test
    fun `别的行星系的天体在母星系表里找不到（BUG-0178 的判据）`() {
        // 模拟器实测名字：跃迁到 chart:group/1014/g0/s4 后，星体表里只有这三颗。
        val otherSystemBody = RouteTarget(bodyLabel = "(虚拟)未知岩石行星-IV-J054521-385740-30M1X-b")
        val solNames = setOf("水星", "金星", "地球", "火星", "谷神星", "木星")
        assertEquals(
            otherSystemBody,
            RouteWaypointCheck.firstUnknown(listOf(otherSystemBody), solNames),
        )
    }
}

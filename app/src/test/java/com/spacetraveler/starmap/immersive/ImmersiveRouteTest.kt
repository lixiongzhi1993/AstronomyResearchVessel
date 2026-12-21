package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 沉浸星图「航线编辑」页（需求第 7、9 条）的回归锁。
 *
 * 锁的是状态颜色、删除约束、弓形排版、跃迁段变红，以及"清除航线 = 停跃迁 + 清空"。
 * 航线本身不发起飞行，飞行由组合根订阅本模型。
 */
class ImmersiveRouteTest {

    private fun stop(id: String, tier: ImmersiveTier = ImmersiveTier.PLANETARY_SYSTEM): ImmersiveRouteStop =
        ImmersiveRouteStop(
            id = id,
            tier = tier,
            name = "航点-$id",
            coordinatesLabel = "坐标-$id",
            positionM = Vec3.ZERO,
        )

    private fun route(vararg ids: String): ImmersiveRoute =
        ImmersiveRoute.of(ids.map { stop(it) })

    @Test
    fun `空航线没有下一站也不在导航`() {
        val empty = ImmersiveRoute()
        assertTrue(empty.isEmpty)
        assertNull(empty.nextIndex)
        assertFalse(empty.isNavigating)
        assertNull(empty.stateOf(0))
    }

    @Test
    fun `起点把第一站当作下一站 其余都是待前往`() {
        val route = route("a", "b", "c")
        assertEquals(-1, route.currentIndex)
        assertEquals(0, route.nextIndex)
        assertEquals(ImmersiveRouteStopState.NEXT, route.stateOf(0))
        assertEquals(ImmersiveRouteStopState.PENDING, route.stateOf(1))
        assertEquals(ImmersiveRouteStopState.PENDING, route.stateOf(2))
        assertFalse(route.isTransitTarget(0))
    }

    @Test
    fun `抵达第一站后 它变成当前位置 第二站变绿色圆圈`() {
        val route = route("a", "b", "c").arrivedAt(0)
        assertEquals(0, route.currentIndex)
        assertEquals(1, route.nextIndex)
        assertEquals(ImmersiveRouteStopState.CURRENT, route.stateOf(0))
        assertEquals(ImmersiveRouteStopState.NEXT, route.stateOf(1))
        assertEquals(ImmersiveRouteStopState.PENDING, route.stateOf(2))
        assertFalse(route.isNavigating)
    }

    @Test
    fun `开始跃迁后目标站与段都变红`() {
        val route = route("a", "b", "c").arrivedAt(0).beginTransit()
        assertTrue(route.isNavigating)
        assertTrue(route.isTransitTarget(1))
        assertFalse(route.isTransitTarget(0))

        val diagram = ImmersiveRouteLayout.layout(route)
        assertTrue(diagram.segments[0].inTransit)
        assertFalse(diagram.segments[1].inTransit)
        assertTrue(diagram.nodes[1].transitTarget)
        assertTrue(diagram.nodes[0].transitTarget.not())
    }

    @Test
    fun `从起点起飞时 起点到首站那一段也是红色`() {
        val route = route("a", "b").beginTransit()
        val diagram = ImmersiveRouteLayout.layout(route)
        assertTrue(diagram.startSegmentInTransit)
        assertTrue(diagram.segments.none { it.inTransit })
        assertTrue(diagram.nodes[0].transitTarget)
    }

    @Test
    fun `正在跃迁的目标站不能删 其余站可以删`() {
        val route = route("a", "b", "c").arrivedAt(0).beginTransit()
        assertFalse(route.canDelete(1))
        assertTrue(route.canDelete(0))
        assertTrue(route.canDelete(2))
        assertEquals(route, route.delete(1))
    }

    @Test
    fun `退出跃迁后目标站才能删`() {
        val route = route("a", "b", "c").arrivedAt(0).beginTransit().endTransit()
        assertTrue(route.canDelete(1))
        val deleted = route.delete(1)
        assertEquals(listOf("a", "c"), deleted.stops.map { it.id })
        assertEquals(0, deleted.currentIndex)
        assertFalse(deleted.isNavigating)
    }

    @Test
    fun `删除前面的站会修正游标且不打断跃迁`() {
        val route = route("a", "b", "c", "d").arrivedAt(2).beginTransit()
        assertEquals(3, route.nextIndex)
        assertTrue(route.canDelete(0))
        val deleted = route.delete(0)
        assertEquals(listOf("b", "c", "d"), deleted.stops.map { it.id })
        assertEquals(1, deleted.currentIndex)
        assertEquals(2, deleted.nextIndex)
        assertTrue(deleted.isNavigating)
    }

    @Test
    fun `删除当前站会结束这一段跃迁`() {
        val route = route("a", "b", "c").arrivedAt(1).beginTransit()
        assertTrue(route.canDelete(1))
        val deleted = route.delete(1)
        assertEquals(listOf("a", "c"), deleted.stops.map { it.id })
        assertFalse(deleted.isNavigating)
    }

    @Test
    fun `删除最后一站会重新连前一段`() {
        val route = route("a", "b", "c")
        val deleted = route.delete(2)
        assertEquals(2, deleted.stops.size)
        assertEquals(listOf("a", "b"), deleted.stops.map { it.id })
    }

    @Test
    fun `清空航线会同时停止跃迁`() {
        val route = route("a", "b").arrivedAt(0).beginTransit()
        val cleared = route.cleared()
        assertTrue(cleared.isEmpty)
        assertFalse(cleared.isNavigating)
        assertEquals(ImmersiveRoute.START_INDEX, cleared.currentIndex)
    }

    @Test
    fun `追加航点保持已有顺序`() {
        val route = route("a").append(stop("b"))
        assertEquals(listOf("a", "b"), route.stops.map { it.id })
    }

    @Test
    fun `弓形排版左右交替 纵向向下推进`() {
        val diagram = ImmersiveRouteLayout.layout(route("a", "b", "c", "d"))
        assertEquals(-0.06, diagram.nodes[0].pointM.xM, 1e-9)
        assertEquals(0.06, diagram.nodes[1].pointM.xM, 1e-9)
        assertEquals(-0.06, diagram.nodes[2].pointM.xM, 1e-9)
        assertEquals(0.06, diagram.nodes[3].pointM.xM, 1e-9)
        assertEquals(0.0, diagram.nodes[0].pointM.yM, 1e-9)
        assertEquals(-0.045, diagram.nodes[1].pointM.yM, 1e-9)
        assertEquals(-0.090, diagram.nodes[2].pointM.yM, 1e-9)
        assertEquals(-0.135, diagram.nodes[3].pointM.yM, 1e-9)
        assertEquals(3, diagram.segments.size)
    }

    @Test
    fun `起点在首站上方 飞船未起飞时停在起点`() {
        val diagram = ImmersiveRouteLayout.layout(route("a", "b"))
        assertEquals(0.0, diagram.startPointM.xM, 1e-9)
        assertEquals(0.045, diagram.startPointM.yM, 1e-9)
        assertEquals(diagram.startPointM, diagram.shipPointM)
    }

    @Test
    fun `跃迁中飞船在两站之间按进度插值`() {
        val route = route("a", "b").arrivedAt(0).beginTransit()
        val diagram = ImmersiveRouteLayout.layout(route, transitFraction = 0.5)
        // 第 0 站在左、第 1 站在右，中点是 x = 0
        assertEquals(0.0, diagram.shipPointM.xM, 1e-9)
        assertEquals(-0.0225, diagram.shipPointM.yM, 1e-9)
    }

    @Test
    fun `删除航点按钮默认置灰 选中可删站才可用`() {
        val route = route("a", "b").arrivedAt(0).beginTransit()
        assertFalse(ImmersiveHud.canDeleteSelectedStop(null, route))
        assertFalse(ImmersiveHud.canDeleteSelectedStop("b", route))
        assertTrue(ImmersiveHud.canDeleteSelectedStop("a", route))
        assertFalse(ImmersiveHud.canDeleteSelectedStop("不存在", route))
    }

    @Test
    fun `航点信息显示层级与坐标`() {
        val info = ImmersiveHud.waypointInfo(
            ImmersiveRouteStop(
                id = "x",
                tier = ImmersiveTier.GALAXY_CLUSTER,
                name = "室女座星系团",
                coordinatesLabel = "赤经 12h 30m / 赤纬 +12°",
            ),
        )
        assertEquals("星系团", info.tierLine)
        assertEquals("赤经 12h 30m / 赤纬 +12°", info.coordinateLine)
    }

    @Test
    fun `航点信息没有坐标时给破折号`() {
        val info = ImmersiveHud.waypointInfo(stop("x").copy(coordinatesLabel = ""))
        assertEquals("—", info.coordinateLine)
    }

    @Test
    fun `航点可以转成航线站点`() {
        val waypoint = ImmersiveWaypoint(
            id = "w",
            tier = ImmersiveTier.PLANETARY_SYSTEM,
            name = "航点",
            coordinatesLabel = "坐标",
            positionM = Vec3(0.1f, 0.2f, 0.3f),
            attachment = ImmersiveWaypointAttachment.FREE,
        )
        val routeStop = waypoint.toRouteStop()
        assertEquals("w", routeStop.id)
        assertEquals(ImmersiveTier.PLANETARY_SYSTEM, routeStop.tier)
        assertEquals(Vec3(0.1f, 0.2f, 0.3f), routeStop.positionM)
        assertNotNull(routeStop.coordinatesLabel)
    }

    @Test
    fun `越界节点状态与站点返回空`() {
        val route = route("a")
        assertNull(route.stateOf(-1))
        assertNull(route.stateOf(99))
        assertNull(route.stopAt(99))
        assertFalse(route.canDelete(-1))
    }
}

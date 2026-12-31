package com.spacetraveler.interaction

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 空间点击路由的**单一认领**语义（规则见 `docs/design/interaction-standard.md` §4）。
 *
 * 三条硬判据：
 * 1. 先注册的先得（优先级 = 注册顺序，不写 `when` 分支）；
 * 2. 第一块面认领之后，后面的面**一次都收不到**；
 * 3. 面说"落点在我身上"但没处理时，路由**停在这里**，不许穿透。
 */
class SpatialClickRouterTest {

    /** 一块只回固定答案的面（不碰任何几何）。 */
    private class FakeSurface(
        override val surfaceId: String,
        private val contains: Boolean,
        private val handled: Boolean,
    ) : SpatialSurface {

        /** 本面被 `consume` 了几次（判"有没有被越过"用）。 */
        var consumeCalls: Int = 0
            private set

        override fun contains(pointM: Vec3): Boolean = contains

        override fun consume(pointM: Vec3): Boolean {
            consumeCalls += 1
            return handled
        }
    }

    private fun click(): SpatialClick =
        SpatialClick(pointM = Vec3(0f, 0f, -1f), kind = ClickKind.GAZE_PINCH, source = ClickSource.PLATFORM)

    @Test
    fun suspendedSceneSurfacesNeitherHoverNorConsumeClicksUntilRestored() {
        val router = SpatialClickRouter()
        val hidden = FakeSurface("hidden", true, true)
        router.register(hidden)
        router.register(FakeSurface("hud", true, true))
        router.exclusiveSurface = "hud"
        assertEquals("hud", router.hoveredSurface(click().pointM))
        assertEquals("hud", router.route(click()).ownerId)
        assertEquals(0, hidden.consumeCalls)
        router.exclusiveSurface = null
        assertEquals("hidden", router.route(click()).ownerId)
    }

    @Test
    fun `先注册的先得 后面的面一次都收不到`() {
        val router = SpatialClickRouter()
        val first = FakeSurface("a", contains = true, handled = true)
        val second = FakeSurface("b", contains = true, handled = true)
        router.register(first)
        router.register(second)

        val route = router.route(click())

        assertEquals("a", route.ownerId)
        assertTrue("第一个面要真的处理", route.handled)
        assertEquals(1, first.consumeCalls)
        assertEquals("第一个面认领之后，第二个面不许再收到这一次点击", 0, second.consumeCalls)
    }

    @Test
    fun `落点在面内但没处理时停止 不穿透到后面的面`() {
        val router = SpatialClickRouter()
        val gapOnly = FakeSurface("gap", contains = true, handled = false)
        val behind = FakeSurface("behind", contains = true, handled = true)
        router.register(gapOnly)
        router.register(behind)

        val route = router.route(click())

        assertEquals("落点归缝隙那块面", "gap", route.ownerId)
        assertFalse("但它没处理", route.handled)
        assertEquals("不能穿透到后面的画面", 0, behind.consumeCalls)
    }

    @Test
    fun `没有面认领时是点空白`() {
        val router = SpatialClickRouter()
        router.register(FakeSurface("elsewhere", contains = false, handled = true))

        val route = router.route(click())

        assertNull(route.ownerId)
        assertTrue("没人认领就是空白", route.isBlank)
        assertFalse(route.handled)
    }

    @Test
    fun `同一 id 重复注册是幂等的`() {
        val router = SpatialClickRouter()
        assertTrue(router.register(FakeSurface("a", contains = true, handled = true)))
        assertFalse("同 id 第二次注册应被忽略", router.register(FakeSurface("a", contains = false, handled = false)))
        assertEquals(listOf("a"), router.surfaceIds)
    }

    @Test
    fun `注销之后不再参与路由`() {
        val router = SpatialClickRouter()
        router.register(FakeSurface("a", contains = true, handled = true))
        router.unregister("a")

        assertNull(router.route(click()).ownerId)
        assertTrue(router.surfaceIds.isEmpty())
    }

    @Test
    fun `悬停只回答指着哪块面 不执行动作`() {
        val router = SpatialClickRouter()
        val surface = FakeSurface("a", contains = true, handled = true)
        router.register(surface)

        assertEquals("a", router.hoveredSurface(Vec3.ZERO))
        assertEquals("悬停不许执行动作（会误触）", 0, surface.consumeCalls)
        assertEquals(0, router.routedCount)
    }

    @Test
    fun `计数区分路由次数与认领次数`() {
        val router = SpatialClickRouter()
        router.register(FakeSurface("a", contains = false, handled = true))

        router.route(click())
        router.route(click())

        assertEquals(2, router.routedCount)
        assertEquals("两次都点空白", 0, router.ownedCount)
    }
}

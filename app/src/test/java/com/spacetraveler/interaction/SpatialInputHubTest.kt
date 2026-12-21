package com.spacetraveler.interaction

import com.spacetraveler.interaction.adapter.SpatialInputHub
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `SpatialInputHub` 的行为锁：注册 / 悬停分发 / 点击路由。
 *
 * 这三条是"一块面到底算不算接上了标准输入"的全部可验证部分 ——
 * 组件挂载（平台侧）只能真机验，但"注册了能不能被认领、悬停会不会喂错面"
 * 在 JVM 里必须钉死，否则真机上一出问题又要靠猜。
 */
class SpatialInputHubTest {

    /**
     * 一块测试面：中心在原点、朝向 +Z（观察者在 +Z 方向看它）、1×1 m。
     *
     * 几何判据复用产品代码的 `projectOnSurface`（不是另写一份），
     * 这样"测试里能命中"与"真机上能命中"是同一个判据。
     */
    private class TestSurface(
        override val surfaceId: String,
        private val handle: Boolean = true,
    ) : SpatialSurface {
        var consumed: Vec3? = null

        override fun contains(pointM: Vec3): Boolean =
            projectOnSurface(
                centerM = Vec3.ZERO,
                toEye = Vec3(0f, 0f, 1f),
                upAxis = Vec3.UP,
                widthM = 1f,
                heightM = 1f,
                pointM = pointM,
            ) != null

        override fun consume(pointM: Vec3): Boolean {
            consumed = pointM
            return handle
        }
    }

    private fun click(point: Vec3) = SpatialClick(pointM = point, kind = ClickKind.GAZE_PINCH, source = ClickSource.PLATFORM)

    @Test
    fun `点击落在面上时由该面认领`() {
        val hub = SpatialInputHub(logTag = "test")
        val surface = TestSurface("a")
        assertTrue(hub.register(surface))

        val route = hub.tapAt(click(Vec3(0f, 0f, 0f)))

        assertEquals("a", route.ownerId)
        assertTrue(route.handled)
        assertEquals(Vec3(0f, 0f, 0f), surface.consumed)
    }

    @Test
    fun `点在面外时不认领也不穿透给后面的面`() {
        val hub = SpatialInputHub(logTag = "test")
        hub.register(TestSurface("a"))

        val route = hub.tapAt(click(Vec3(5f, 0f, 0f)))

        assertNull("没落在任何面上就不该有 owner", route.ownerId)
        assertFalse(route.handled)
    }

    @Test
    fun `同 id 重复注册被拒绝 先注册的赢`() {
        val hub = SpatialInputHub(logTag = "test")
        val first = TestSurface("dup")
        val second = TestSurface("dup")
        assertTrue(hub.register(first))
        assertFalse("同 id 第二次注册必须失败（不静默覆盖）", hub.register(second))

        hub.tapAt(click(Vec3(0f, 0f, 0f)))
        assertEquals(Vec3(0f, 0f, 0f), first.consumed)
        assertNull(second.consumed)
    }

    @Test
    fun `悬停只喂给落点所在的那块面`() {
        val hub = SpatialInputHub(logTag = "test")
        var hoveredId: String? = null
        hub.register(TestSurface("left")) { _ -> hoveredId = "left" }
        hub.register(TestSurface("right")) { _ -> hoveredId = "right" }

        // 两块面的几何完全重合（同一个中心 / 尺寸），先注册的先认领 —— 与路由同一条优先级
        hub.hoverAt(Vec3(0f, 0f, 0f))
        assertEquals("先注册的先认领", "left", hoveredId)

        hub.hoverAt(Vec3(5f, 0f, 0f))
        assertEquals("落在面外不许喂给任何人", "left", hoveredId)
    }

    @Test
    fun `注销后既不再路由也不再悬停`() {
        val hub = SpatialInputHub(logTag = "test")
        var hoverCount = 0
        hub.register(TestSurface("a")) { _ -> hoverCount += 1 }
        hub.unregister("a")

        assertNull(hub.tapAt(click(Vec3(0f, 0f, 0f))).ownerId)
        hub.hoverAt(Vec3(0f, 0f, 0f))
        assertEquals(0, hoverCount)
        assertTrue(hub.surfaceIds.isEmpty())
    }

    @Test
    fun `clear 之后注册表为空 但可以重新注册`() {
        val hub = SpatialInputHub(logTag = "test")
        hub.register(TestSurface("a"))
        hub.clear()
        assertTrue(hub.surfaceIds.isEmpty())

        // Stage 重建会走同一条路：清空后重新注册必须能工作（不是"清空即报废"）
        assertTrue(hub.register(TestSurface("a")))
        assertEquals("a", hub.tapAt(click(Vec3(0f, 0f, 0f))).ownerId)
    }

    /**
     * 调试探针必须**走产品同一条路由**：它只注入落点，命中与动作仍由 `SpatialClickRouter` 判。
     *
     * 如果探针绕过路由直接调面，模拟器里"探针通过"就不能代表真机会通过 —— 这条锁的就是这一点。
     */
    @Test
    fun `调试探针 tap 走同一条路由并给出面 id`() {
        val hub = SpatialInputHub(logTag = "test")
        val surface = TestSurface("probe")
        hub.register(surface)

        val line = hub.debugProbe("tap", 0f, 0f, 0f)

        assertEquals("探针必须真的认领到面", Vec3(0f, 0f, 0f), surface.consumed)
        assertTrue("回显里要带面 id 才看得出有没有命中", line.contains("probe"))
        assertTrue(line.contains("处理=true"))
    }

    @Test
    fun `调试探针 tap 打在真空里必须报未命中 而不是假装成功`() {
        val hub = SpatialInputHub(logTag = "test")
        hub.register(TestSurface("probe"))

        val line = hub.debugProbe("tap", 9f, 0f, 0f)

        assertTrue("落点不在面上必须显式说未命中", line.contains("未命中"))
        assertTrue(line.contains("处理=false"))
    }

    @Test
    fun `调试探针 hover 只喂高亮 不触发点击动作`() {
        val hub = SpatialInputHub(logTag = "test")
        val surface = TestSurface("probe")
        var hoverCount = 0
        hub.register(surface) { _ -> hoverCount += 1 }

        val line = hub.debugProbe("hover", 0f, 0f, 0f)

        assertEquals(1, hoverCount)
        assertNull("悬停不许当成点击", surface.consumed)
        assertTrue(line.contains("probe"))
    }

    @Test
    fun `调试探针 status 只回读数 不动任何面`() {
        val hub = SpatialInputHub(logTag = "test")
        val surface = TestSurface("probe")
        hub.register(surface)

        val line = hub.debugProbe("status", 0f, 0f, 0f)

        assertNull(surface.consumed)
        assertTrue("status 也要能指出登记了哪些面", line.contains("probe"))
    }
}

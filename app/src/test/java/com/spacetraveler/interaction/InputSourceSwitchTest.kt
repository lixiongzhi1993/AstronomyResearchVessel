package com.spacetraveler.interaction

import com.spacetraveler.interaction.adapter.SpatialInputHub
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 交互源开关的行为锁（`docs/design/interaction-standard.md` §2.4）。
 *
 * 锁两件事：
 *
 * 1. **产品口径只开前三项** —— 眼手协同 / 直接捏合 / Poke。手柄射线与鼠标不许进判定，
 *    `Unknown` 永远不许（模拟器鼠标就是它）。
 * 2. **被拒绝的点击不能落到面上** —— 这是"手柄扳机顺手点掉 HUD"这类越权的唯一防线，
 *    而且读数上必须与"点空白"分得开（不然真机上没法归因）。
 */
class InputSourceSwitchTest {

    private class RecordingSurface(override val surfaceId: String = "s") : SpatialSurface {
        var consumed: Int = 0

        override fun contains(pointM: Vec3): Boolean = true

        override fun consume(pointM: Vec3): Boolean {
            consumed += 1
            return true
        }
    }

    @Test
    fun `产品默认只允许眼手协同 直接捏合 指尖戳`() {
        val switch = InputSourceSwitch.PRODUCT

        assertTrue(switch.allows(ClickKind.GAZE_PINCH))
        assertTrue(switch.allows(ClickKind.DIRECT_PINCH))
        assertTrue(switch.allows(ClickKind.POKE))
    }

    @Test
    fun `手柄射线 鼠标 与未识别默认全部拒绝`() {
        val switch = InputSourceSwitch.PRODUCT

        assertFalse("手柄射线不是产品路径", switch.allows(ClickKind.RAY_PINCH))
        assertFalse("鼠标不是产品路径", switch.allows(ClickKind.POINTER))
        assertFalse("Unknown 说不出是哪一种交互，必须拒绝", switch.allows(ClickKind.UNKNOWN))
    }

    @Test
    fun `拒绝原因要能说清是哪个源被关掉`() {
        val reason = InputSourceSwitch.PRODUCT.rejectReason(ClickKind.RAY_PINCH)

        val text = requireNotNull(reason)
        assertTrue("原因里要带源名，读数才能直接判读：$text", text.contains("RAY_BASED_PINCH"))
        assertTrue("原因里要带当前允许集：$text", text.contains("GAZE_PINCH"))
        assertNull("允许的源不该有拒绝原因", InputSourceSwitch.PRODUCT.rejectReason(ClickKind.GAZE_PINCH))
    }

    @Test
    fun `头朝向只做悬停 不允许参与点击`() {
        // HEAD_GAZE 是项目自建的头朝向，官方没有这个 InteractionKind。
        // 把它放进允许集也不该让任何平台点击被放行 —— 它压根没有对应的 ClickKind。
        val switched = InputSourceSwitch(InputSource.entries.toSet())

        assertFalse(
            "把 HEAD_GAZE 放进白名单也不能让 Unknown 通过",
            switched.allows(ClickKind.UNKNOWN),
        )
        assertTrue(switched.allows(ClickKind.RAY_PINCH))
        assertTrue(InputSource.HEAD_GAZE.hoverOnly)
    }

    @Test
    fun `被拒绝的点击不会落到任何面上`() {
        val hub = SpatialInputHub(logTag = "test")
        val surface = RecordingSurface()
        hub.register(surface)

        val route =
            hub.tapAt(
                SpatialClick(
                    pointM = Vec3(0f, 0f, 0f),
                    kind = ClickKind.RAY_PINCH,
                    source = ClickSource.PLATFORM,
                ),
            )

        assertEquals("手柄射线默认被关掉", 0, surface.consumed)
        assertNull(route.ownerId)
        assertTrue("拒绝必须能被读数区分出来", route.isRejected)
        assertFalse("被拒绝不等于点空白", route.isBlank)
        assertEquals(InputSource.RAY_BASED_PINCH, route.rejected)
    }

    @Test
    fun `允许的点击照常落到面上`() {
        val hub = SpatialInputHub(logTag = "test")
        val surface = RecordingSurface()
        hub.register(surface)

        val route =
            hub.tapAt(
                SpatialClick(
                    pointM = Vec3(0f, 0f, 0f),
                    kind = ClickKind.GAZE_PINCH,
                    source = ClickSource.PLATFORM,
                ),
            )

        assertEquals(1, surface.consumed)
        assertEquals("s", route.ownerId)
        assertTrue(route.handled)
        assertFalse(route.isRejected)
    }

    @Test
    fun `读数字段要带上允许源与拒绝次数`() {
        val hub = SpatialInputHub(logTag = "test")
        hub.register(RecordingSurface())
        hub.tapAt(
            SpatialClick(Vec3(0f, 0f, 0f), ClickKind.POINTER, ClickSource.PLATFORM),
        )

        val line = hub.statusLine()

        assertTrue("读数要能看出拒绝了多少次：$line", line.contains("源拒绝=1次"))
        assertTrue("读数要带上当前白名单：$line", line.contains("GAZE_PINCH"))
    }

    @Test
    fun `调试探针注入的仍然是允许的源`() {
        // 调试通道靠 GAZE_PINCH 注入落点；若这条也被关掉，模拟器上就没有任何
        // 可验"落点 → 面 → 动作"的路径了（交接 §5 的"假绿灯"问题会再次出现）。
        val hub = SpatialInputHub(logTag = "test")
        val surface = RecordingSurface()
        hub.register(surface)

        hub.debugProbe("tap", 0f, 0f, 0f)

        assertEquals(1, surface.consumed)
    }
}

package com.spacetraveler.interaction

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * `GrabPartPriority` 的口径锁：**即时抓握优先于自锁定抓握**（`design/grab-interaction.md` §4.3）。
 *
 * ## 为什么这条用例存在
 *
 * 2026-12-09 真机：玩家把手指贴在推杆杆身上，抓到的却是**底座**（3 s 自锁定），
 * 于是"想推杆、结果整件推杆被搬走"。原因是 `hitFixture` 按"离手最近"取，
 * 而底座盒顶与杆身胶囊相邻、盒体永远更近；日志里 `手贴到 throttle（底座）` 187 条
 * 对 `手贴到 throttle.lever` 49 条，就是这个吞并。
 *
 * 规则只有两条：即时全排在自锁定之前；同语义内保持 `GrabCatalog.all` 的登记序。
 */
class GrabPartPriorityTest {

    @Test
    fun `手横跨杆与底座时选杆`() {
        // 候选顺序故意把底座放前面：优先级不能依赖调用方的顺序
        val chosen = GrabPartPriority.pick(listOf(GrabCatalog.joystick, GrabCatalog.joystickLever))
        assertEquals(GrabCatalog.joystickLever, chosen)
    }

    @Test
    fun `手横跨推杆与底座时选推杆`() {
        val chosen = GrabPartPriority.pick(listOf(GrabCatalog.throttle, GrabCatalog.throttleLever))
        assertEquals(GrabCatalog.throttleLever, chosen)
    }

    @Test
    fun `只有仪表台够得到时选仪表台`() {
        val chosen = GrabPartPriority.pick(listOf(GrabCatalog.console))
        assertEquals(GrabCatalog.console, chosen)
    }

    @Test
    fun `两个操纵杆同时够得到时推杆优先`() {
        val chosen =
            GrabPartPriority.pick(listOf(GrabCatalog.throttleLever, GrabCatalog.joystickLever))
        assertEquals(GrabCatalog.throttleLever, chosen)
    }

    @Test fun objectOrderPrecedesActivationModeAndDistance() {
        fun transient(id: String) = GrabPart(id, id, id, GrabMode.INSTANT, id)
        val ordered = with(GrabCatalog) {
            listOf(tablet, console, throttleLever, throttle, joystickLever, joystick, perch, musicBox,
                transient(GrabPartPriority.RECORD), portholeGlass, porthole, starMap, transient(GrabPartPriority.CHART_PAN))
        }
        assertEquals(ordered, GrabPartPriority.order(ordered.reversed()))
        for (i in ordered.indices) for (j in i + 1 until ordered.size) {
            assertEquals(ordered[i], GrabPartPriority.pick(listOf(ordered[j], ordered[i])))
        }
    }

    @Test
    fun `一个候选都没有时不选`() {
        assertNull(GrabPartPriority.pick(emptyList()))
    }
}

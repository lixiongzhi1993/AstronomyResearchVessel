package com.spacetraveler.window.session

import com.spacetraveler.window.model.FrameColor
import com.spacetraveler.window.model.FrameThickness
import com.spacetraveler.window.model.HostPlane
import com.spacetraveler.window.model.PlaneId
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.model.PortholeStyle
import com.spacetraveler.window.shape.Point2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 注册表订阅的成对性（缺口 #34，`P4-D4`）。
 *
 * 判据来自一次真实缺陷形态：`PortholeScene` 随房间重扫重建，旧实例只 `attach` 不摘监听，
 * 结果同一份注册表上叠着多个场景 —— 窗画两遍、旧实体树与原生网格一直占着。
 *
 * 这一层能脱离模拟器验，因为订阅只是一条 lambda；**监听计数**就是那条判据。
 */
class PortholeRegistrySubscriptionTest {

    private val frontWall = HostPlane(PlaneId(1001L), halfWidthM = 2.4f, halfHeightM = 1.3f)

    /** 一扇最小的虚拟舷窗，只为触发一次注册表变更通知。 */
    private fun record(id: Long, anchorXM: Float = 0f): PortholeRecord =
        PortholeRecord(
            id = id,
            state = PortholeState.EDITING,
            shapes = emptyList(),
            outline = emptyList(),
            style = PortholeStyle(FrameThickness.THIN, FrameColor.WHITE),
            host = frontWall,
            anchor = Point2(anchorXM, 0f),
        )

    @Test
    fun `subscribe registers exactly one listener and delivers the current snapshot`() {
        val registry = PortholeRegistry()
        registry.add(record(1L))
        val received = ArrayList<List<PortholeRecord>>()

        val subscription = PortholeRegistrySubscription { snapshot -> received += snapshot }
        subscription.subscribe(registry)

        assertEquals(1, registry.listenerCount)
        assertTrue(subscription.isSubscribed)
        assertEquals(1, received.size)
        assertEquals(listOf(1L), received.last().map { it.id })
    }

    @Test
    fun `subscribing to the same registry twice does not stack listeners`() {
        val registry = PortholeRegistry()
        val subscription = PortholeRegistrySubscription { }

        subscription.subscribe(registry)
        subscription.subscribe(registry)

        assertEquals(1, registry.listenerCount)
    }

    @Test
    fun `switching registries moves the listener instead of leaving one behind`() {
        val first = PortholeRegistry()
        val second = PortholeRegistry()
        val subscription = PortholeRegistrySubscription { }

        subscription.subscribe(first)
        subscription.subscribe(second)

        assertEquals(0, first.listenerCount)
        assertEquals(1, second.listenerCount)
    }

    @Test
    fun `detach removes the listener and is idempotent`() {
        val registry = PortholeRegistry()
        val subscription = PortholeRegistrySubscription { }
        subscription.subscribe(registry)

        subscription.detach()
        subscription.detach()

        assertEquals(0, registry.listenerCount)
        assertFalse(subscription.isSubscribed)
    }

    @Test
    fun `a detached subscription receives no further snapshots`() {
        val registry = PortholeRegistry()
        var callbacks = 0
        val subscription = PortholeRegistrySubscription { callbacks++ }
        subscription.subscribe(registry)
        val afterAttach = callbacks

        registry.add(record(1L))
        subscription.detach()
        registry.add(record(2L))

        assertEquals(afterAttach + 1, callbacks)
    }

    @Test
    fun `repeated scene rebuilds keep the listener count at one`() {
        // 这条是缺陷原样复现：每次"重建场景"= 新建一个订阅者 + 销毁旧订阅者。
        // 早先只做前者，计数会随重建次数线性增长。
        val registry = PortholeRegistry()
        registry.add(record(1L))
        var current: PortholeRegistrySubscription? = null

        repeat(10) {
            current?.detach()
            current = PortholeRegistrySubscription { }
            current!!.subscribe(registry)
        }

        assertEquals(1, registry.listenerCount)
        current?.detach()
        assertEquals(0, registry.listenerCount)
    }
}

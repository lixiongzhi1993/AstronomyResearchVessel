package com.spacetraveler.tablet

import com.spacetraveler.interaction.FurnitureGrabPort
import com.spacetraveler.interaction.GrabCatalog
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

/**
 * 整件搬动家具的**自锁定抓握**纯函数锁（用户 2026-12-07 R5.6：星图白桌 / 传送门框）。
 *
 * 覆盖：3 s 计时与"手移开重新计时"、跟手位移、手腕偏航、手部丢帧保持、多件重叠取最近、
 * 不可抓的家具永不命中、松手提交 / 取消写回、调试后门跳过计时。
 *
 * 不覆盖：具体家具的 ECS 写入（星图沙盘根 / 门框实体），那属于适配层，JVM 里没有引擎。
 */
class CabinFurnitureGrabTest {

    /** 抓握点：玩家前方 1.0 m、离地 1.1 m（与星图桌心 / 门框中心同一量级）。 */
    private val anchor = Vec3(0f, 1.1f, -1f)

    /** 贴着抓握点的手（离球心 0.07 m，落在 0.34 m 抓握区内）。 */
    private val handOnAnchor = Vec3(0.07f, 1.1f, -1f)

    @Test
    fun `贴住握拳满 3 秒才抓起`() {
        val port = FakePort("starmap")
        val grab = CabinFurnitureGrab(listOf(port))

        val charging = grab.update(handOnAnchor, null, fistHeld = true, nowSeconds = 0.0)
        assertFalse("第一帧只是开始计时", charging.justGrabbed)
        assertEquals(handOnAnchor, grab.charge?.handM)
        assertEquals(3, grab.charge?.secondsLeft)
        assertFalse(port.begun)

        grab.update(handOnAnchor, null, fistHeld = true, nowSeconds = GrabCatalog.SELF_LOCK_SECONDS - 0.1)
        assertFalse("差 0.1 s 还不能抓起", port.begun)

        val grabbed = grab.update(handOnAnchor, null, fistHeld = true, nowSeconds = GrabCatalog.SELF_LOCK_SECONDS)
        assertTrue("满 3 s 当帧抓起", grabbed.justGrabbed)
        assertNull(grab.charge)
        assertTrue(port.begun)
        assertEquals("starmap", grabbed.grabbedPartId)
    }

    @Test
    fun `手移开就重新计时`() {
        val port = FakePort("starmap")
        val grab = CabinFurnitureGrab(listOf(port))
        grab.update(handOnAnchor, null, fistHeld = true, nowSeconds = 0.0)
        grab.update(handOnAnchor, null, fistHeld = true, nowSeconds = 2.0)
        // 手移到抓握区外：本帧不计时，进度清零
        val outside = Vec3(anchor.x + 2f, anchor.y, anchor.z)
        grab.update(outside, null, fistHeld = true, nowSeconds = 2.5)
        val restarted = grab.update(handOnAnchor, null, fistHeld = true, nowSeconds = 2.6)
        assertEquals("换回抓握区要从头计时", 0f, restarted.progress, 1e-3f)
        grab.update(handOnAnchor, null, fistHeld = true, nowSeconds = 4.0)
        assertFalse("攒不满连续的 3 s 就不该抓起", port.begun)
        grab.update(handOnAnchor, null, fistHeld = true, nowSeconds = 5.6)
        assertTrue("重新计时满 3 s 才抓起", port.begun)
    }

    @Test
    fun `拖动跟手_松手提交最后位移`() {
        val port = FakePort("starmap")
        val grab = CabinFurnitureGrab(listOf(port))
        grab.update(handOnAnchor, null, fistHeld = true, nowSeconds = 0.0)
        grab.update(handOnAnchor, null, fistHeld = true, nowSeconds = 3.0)

        val moved = Vec3(handOnAnchor.x + 0.2f, handOnAnchor.y, handOnAnchor.z - 0.3f)
        grab.update(moved, null, fistHeld = true, nowSeconds = 3.1)
        val lastPreview = port.previews.last()
        assertEquals(0.2f, lastPreview.first.x, 1e-4f)
        assertEquals(0f, lastPreview.first.y, 1e-4f)
        assertEquals(-0.3f, lastPreview.first.z, 1e-4f)

        val released = grab.update(moved, null, fistHeld = false, nowSeconds = 3.2)
        assertTrue(released.justReleased)
        assertTrue(released.committed)
        val committed = port.commits.single()
        assertEquals(0.2f, committed.first.x, 1e-4f)
        assertEquals(-0.3f, committed.first.z, 1e-4f)
        assertNull("提交后不再抓着", grab.update(moved, null, fistHeld = false, nowSeconds = 3.3).grabbedPartId)
    }

    @Test
    fun `手部丢帧时保持上一次位移`() {
        val port = FakePort("starmap")
        val grab = CabinFurnitureGrab(listOf(port))
        grab.update(handOnAnchor, null, fistHeld = true, nowSeconds = 0.0)
        grab.update(handOnAnchor, null, fistHeld = true, nowSeconds = 3.0)
        val moved = Vec3(handOnAnchor.x + 0.15f, handOnAnchor.y, handOnAnchor.z)
        grab.update(moved, null, fistHeld = true, nowSeconds = 3.1)

        // 丢帧：这次不给手，位移必须保持 0.15 m（否则家具会跳回起点）
        grab.update(null, null, fistHeld = true, nowSeconds = 3.2)
        assertEquals(0.15f, port.previews.last().first.x, 1e-4f)
        assertEquals("丢帧不该触发提交", 0, port.commits.size)
    }

    @Test
    fun `不可抓的家具永远不命中`() {
        val port = FakePort("portal", availableState = false)
        val grab = CabinFurnitureGrab(listOf(port))
        repeat(6) { index ->
            grab.update(handOnAnchor, null, fistHeld = true, nowSeconds = index * 1.0)
        }
        assertFalse("不可抓（没建 / 收起 / 正在移动）时不能抓起", port.begun)
    }

    @Test
    fun `两件重叠时取球心最近的`() {
        val near = FakePort("starmap", anchorM = anchor)
        val far = FakePort("portal", anchorM = Vec3(anchor.x + 0.30f, anchor.y, anchor.z), radiusM = 0.85f)
        val grab = CabinFurnitureGrab(listOf(far, near))
        repeat(4) { index ->
            grab.update(handOnAnchor, null, fistHeld = true, nowSeconds = index * 1.0)
        }
        assertTrue(near.begun)
        assertFalse("注册顺序不能盖过距离", far.begun)
    }

    @Test
    fun `两件重叠时即时部位优先`() {
        // 花（即时）与栖杆（自锁定）物理相邻：手卡在两者之间时按设计只能抓即时那件，
        // 否则玩家想挪花会等满 3 s 把鸟的栖杆搬走（design/grab-interaction.md §4.3）。
        val perch = FakePort("perch", anchorM = anchor)
        val nectar = FakePort("nectar", anchorM = Vec3(anchor.x + 0.10f, anchor.y, anchor.z))
        val grab = CabinFurnitureGrab(listOf(perch, nectar))

        val first = grab.update(handOnAnchor, null, fistHeld = true, nowSeconds = 0.0)
        assertTrue("即时部位当帧就抓住", first.justGrabbed)
        assertTrue("抓的是花", nectar.begun)
        assertFalse("栖杆这一帧不参与计时", perch.begun)
    }

    @Test
    fun `不接受偏航的件手腕怎么转都不传偏航`() {
        val port = FakePort("nectar", acceptsYaw = false)
        val grab = CabinFurnitureGrab(listOf(port))
        grab.update(handOnAnchor, FlightQuat.IDENTITY, fistHeld = true, nowSeconds = 0.0)
        val turned = FlightQuat.fromAxisAngle(Vec3.UP, (PI / 2).toFloat())
        grab.update(handOnAnchor, turned, fistHeld = true, nowSeconds = 0.1)
        assertEquals("花必须保持平放：偏航恒 0", 0f, port.previews.last().second, 1e-4f)
        assertTrue("读数要说明固定，而不是显示 90°", grab.statusReport().contains("偏航=固定"))
        assertTrue("调试转向要拒绝", grab.debugTurn(90f).contains("不跟手腕转"))
    }

    @Test
    fun `手腕转角差作为偏航`() {
        val port = FakePort("portal")
        val grab = CabinFurnitureGrab(listOf(port))
        grab.update(handOnAnchor, FlightQuat.IDENTITY, fistHeld = true, nowSeconds = 0.0)
        grab.update(handOnAnchor, FlightQuat.IDENTITY, fistHeld = true, nowSeconds = 3.0)
        val turned = FlightQuat.fromAxisAngle(Vec3.UP, (PI / 2).toFloat())
        grab.update(handOnAnchor, turned, fistHeld = true, nowSeconds = 3.1)
        assertEquals("转 90° 手腕 ⇒ 家具偏航 90°", (PI / 2).toFloat(), port.previews.last().second, 1e-2f)
    }

    @Test
    fun `手竖直朝上下时不做旋转`() {
        val port = FakePort("portal")
        val grab = CabinFurnitureGrab(listOf(port))
        // 手腕朝下 / 朝上：水平分量接近 0，偏航无意义，必须保持 0
        val pointingDown = FlightQuat.fromAxisAngle(Vec3(1f, 0f, 0f), (PI / 2).toFloat())
        grab.update(handOnAnchor, pointingDown, fistHeld = true, nowSeconds = 0.0)
        grab.update(handOnAnchor, pointingDown, fistHeld = true, nowSeconds = 3.0)
        val pointingUp = FlightQuat.fromAxisAngle(Vec3(1f, 0f, 0f), (-PI / 2).toFloat())
        grab.update(handOnAnchor, pointingUp, fistHeld = true, nowSeconds = 3.1)
        assertEquals("手腕翻到竖直时偏航保持 0", 0f, port.previews.last().second, 1e-4f)
    }

    @Test
    fun `调试抓起跳过计时_松手提交`() {
        val port = FakePort("starmap")
        val grab = CabinFurnitureGrab(listOf(port))
        // 没有手、没有握拳：产品路径永远抓不到，调试后门必须能抓
        val forced = grab.debugGrab("starmap")
        assertTrue(forced.contains("调试抓起"))
        assertTrue(port.begun)

        val moved = grab.debugMove(Vec3(0.25f, 0f, 0.1f))
        assertTrue(moved.contains("位移"))
        assertEquals(0.25f, port.previews.last().first.x, 1e-4f)

        val released = grab.debugGrab(null)
        assertTrue(released.contains("已提交"))
        assertEquals(1, port.commits.size)
        assertEquals(0.25f, port.commits.single().first.x, 1e-4f)
    }

    @Test
    fun `调试抓不可抓的家具要报错而不是假装抓住`() {
        val port = FakePort("portal", availableState = false)
        val grab = CabinFurnitureGrab(listOf(port))
        val result = grab.debugGrab("portal")
        assertTrue(result.contains("不可抓"))
        assertFalse(port.begun)
    }

    @Test
    fun `取消写回起始位姿且不提交`() {
        val port = FakePort("starmap")
        val grab = CabinFurnitureGrab(listOf(port))
        grab.update(handOnAnchor, null, fistHeld = true, nowSeconds = 0.0)
        grab.update(handOnAnchor, null, fistHeld = true, nowSeconds = 3.0)
        grab.update(
            Vec3(handOnAnchor.x + 0.4f, handOnAnchor.y, handOnAnchor.z),
            null,
            fistHeld = true,
            nowSeconds = 3.1,
        )
        grab.cancel()
        assertEquals(1, port.cleared)
        assertEquals("取消不是提交", 0, port.commits.size)
        assertFalse("取消后不再抓着", grab.isBusy())
    }

    /**
     * 记录调用的假家具。
     *
     * @param partId 部位 id（与 `GrabCatalog` 一致才有意义）
     * @param anchorM 抓握点（Stage 米）
     * @param radiusM 抓握区半径（米）
     * @param availableState 本帧是否可抓（用例里改它模拟"被收起 / 正在移动"）
     */
    private class FakePort(
        override val partId: String,
        override val anchorM: Vec3 = Vec3(0f, 1.1f, -1f),
        override val radiusM: Float = 0.34f,
        var availableState: Boolean = true,
        override val acceptsYaw: Boolean = true,
    ) : FurnitureGrabPort {

        override val available: Boolean get() = availableState

        var begun: Boolean = false
            private set

        val previews = mutableListOf<Pair<Vec3, Float>>()
        val commits = mutableListOf<Pair<Vec3, Float>>()
        var cleared: Int = 0
            private set

        override fun beginDrag(): Boolean {
            begun = true
            return true
        }

        override fun previewOffset(deltaM: Vec3, yawRadians: Float) {
            previews += deltaM to yawRadians
        }

        override fun clearPreview() {
            cleared += 1
        }

        override fun commit(deltaM: Vec3, yawRadians: Float): Boolean {
            commits += deltaM to yawRadians
            begun = false
            return true
        }
    }
}

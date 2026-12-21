package com.spacetraveler.tablet

import com.spacetraveler.frame.FrameContext
import com.spacetraveler.frame.FrameTask
import com.spacetraveler.warp.WarpLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [AdaptiveFrameHost]：组合根与调度器之间那四条判据的**回归锁**。
 *
 * 这里锁的是「什么时候重投影星图」这条节拍规则，它有两种错法：
 * - **抵达帧不刷**：跃迁已经结束，沙盘还停在上一层级（玩家看到"到了但星图没动"）；
 * - **抵达帧消耗节拍额度**：刷完那一帧之后连续几帧被自己的额度挡住，
 *   看起来像"抵达后星图卡了一下"。
 *
 * 两条都靠"数节拍被问了几次"来判，不需要起 Stage、不需要模拟器。
 */
class AdaptiveFrameHostTest {

    /** 只记录、不真发出去的上下文出口。 */
    private val published = ArrayList<FrameContext>()

    /** 节拍闸调用次数（用来判"抵达帧有没有白问一次"）。 */
    private var admitCalls = 0

    /** 节拍闸的固定答案（`true` = 放行）。 */
    private var admitAnswer = true

    private fun host(): AdaptiveFrameHost =
        AdaptiveFrameHost(
            publishContextSink = { published += it },
            admitCadence = { task ->
                admitCalls++
                assertEquals("只该问星图这一项", FrameTask.STAR_MAP_REFRESH, task)
                admitAnswer
            },
        )

    /** 三个层级键都不同的位置，模拟"跃迁抵达"这种换层级。 */
    private val galaxyA = WarpLocation(clusterId = "C1", galaxyId = "G1")
    private val galaxyB = WarpLocation(clusterId = "C1", galaxyId = "G2")

    @Test
    fun `高负载时水幕与常规星尘错帧但不可连续推迟`() {
        val frame = host()
        fun sample(upload: Boolean, pressure: Boolean): Boolean {
            frame.publishContext(1, false, true)
            if (upload) frame.noteCurtainUpload()
            return frame.allowRoutineDustBake(pressure)
        }
        assertTrue(sample(true, false))
        assertFalse(sample(true, true))
        assertTrue(sample(true, true))
        assertFalse(sample(true, true))
        assertTrue(sample(false, true))
        assertTrue(sample(false, true))
    }

    @Test
    fun `首帧必须刷新`() {
        assertTrue(host().starMapRefreshDue(galaxyA))
    }

    @Test
    fun `换层级必须刷新且不问节拍`() {
        val host = host()
        admitAnswer = false
        assertTrue(host.starMapRefreshDue(galaxyA))
        admitCalls = 0
        assertTrue("换层级是事件，必须刷", host.starMapRefreshDue(galaxyB))
        assertEquals("换层级不许消耗节拍额度", 0, admitCalls)
    }

    @Test
    fun `没换层级时听节拍闸的`() {
        val host = host()
        assertTrue(host.starMapRefreshDue(galaxyA))
        admitAnswer = false
        assertFalse("节拍没到就不刷", host.starMapRefreshDue(galaxyA))
        admitAnswer = true
        assertTrue("节拍到了就刷", host.starMapRefreshDue(galaxyA))
    }

    @Test
    fun `没有会话时按要刷处理`() {
        val host = host()
        assertTrue(host.starMapRefreshDue(null))
        assertEquals("没有位置就不该去问节拍", 0, admitCalls)
    }

    @Test
    fun `reset 之后下一次必须刷新`() {
        val host = host()
        assertTrue(host.starMapRefreshDue(galaxyA))
        admitAnswer = false
        assertFalse(host.starMapRefreshDue(galaxyA))
        host.reset()
        assertTrue("切场景 / 读档后必须重投影一次", host.starMapRefreshDue(galaxyA))
    }

    @Test
    fun `上下文按参数发布`() {
        val host = host()
        host.publishContext(gazeWindowCount = 2, telescopeFrozen = true, warpInTransit = true)
        assertEquals(1, published.size)
        val context = published[0]
        assertEquals(2, context.gazeWindowCount)
        assertTrue(context.telescopeFrozen)
        assertTrue(context.warpInTransit)
        // 浏览器是否占视野由窗口宿主自己答，本类不猜；这里只锁"注视窗外时必然全精度"
        assertTrue(context.backdropFullFidelity)
    }
}

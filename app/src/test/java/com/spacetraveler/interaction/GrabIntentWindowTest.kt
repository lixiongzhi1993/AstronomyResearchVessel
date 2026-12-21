package com.spacetraveler.interaction

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [GrabIntentWindow] 的行为锁。
 *
 * 这组用例覆盖四件事：抖动被抹平、明显更近者不被翻越、改主意能被跟上、重置后不复活。
 * 任何一条挂掉都表示"起抓会开始凭抖动选目标"或"手会粘在上一件上"，
 * 两种都是玩家直接能感觉到的缺陷。
 */
class GrabIntentWindowTest {

    private val partA = GrabCatalog.all[0].id
    private val partB = GrabCatalog.all[1].id

    @Test
    fun `没有候选时赢家为空`() {
        val window = GrabIntentWindow()
        window.observe(emptyList(), FRAME_SECONDS)
        assertNull(window.winner())
    }

    @Test
    fun `够不到的候选不参与累积`() {
        val window = GrabIntentWindow()
        repeat(10) {
            window.observe(listOf(offer(partA, gapM = 0.001f, insideReach = false)), FRAME_SECONDS)
        }
        assertNull(window.winner())
    }

    @Test
    fun `贴得更近的一件累积更快`() {
        val window = GrabIntentWindow()
        repeat(6) {
            window.observe(
                listOf(offer(partA, gapM = 0.002f), offer(partB, gapM = 0.020f)),
                FRAME_SECONDS,
            )
        }
        assertTrue(window.scoreOf(partA) > window.scoreOf(partB))
        assertEquals(partA, window.winner())
    }

    @Test
    fun `抖动在两件之间来回跳时赢家稳定`() {
        val window = GrabIntentWindow()
        // A 平均更近：A/B 交替出现，但 A 的间隙一直更小
        repeat(20) { frame ->
            val aGap = if (frame % 2 == 0) 0.004f else 0.006f
            val bGap = 0.011f
            window.observe(
                listOf(offer(partA, gapM = aGap), offer(partB, gapM = bGap)),
                FRAME_SECONDS,
            )
        }
        assertEquals(partA, window.winner())
    }

    @Test
    fun `改主意后旧倾向在约零点三秒内让位`() {
        val window = GrabIntentWindow()
        repeat(12) {
            window.observe(
                listOf(offer(partA, gapM = 0.001f), offer(partB, gapM = 0.030f)),
                FRAME_SECONDS,
            )
        }
        assertEquals(partA, window.winner())
        // 手移到 B 上持续 0.3 s（约 18 帧 @60Hz）
        repeat(18) {
            window.observe(
                listOf(offer(partA, gapM = 0.030f), offer(partB, gapM = 0.001f)),
                FRAME_SECONDS,
            )
        }
        assertEquals(partB, window.winner())
    }

    @Test
    fun `暂停帧只衰减不累积`() {
        val window = GrabIntentWindow()
        repeat(6) { window.observe(listOf(offer(partA, gapM = 0.001f)), FRAME_SECONDS) }
        val before = window.scoreOf(partA)
        window.observe(listOf(offer(partA, gapM = 0.001f)), deltaSeconds = 0f)
        assertTrue(window.scoreOf(partA) <= before)
    }

    @Test
    fun `重帧的单帧步长被截断`() {
        val slow = GrabIntentWindow()
        slow.observe(listOf(offer(partA, gapM = 0.001f)), deltaSeconds = 5f)
        val fast = GrabIntentWindow()
        fast.observe(listOf(offer(partA, gapM = 0.001f)), deltaSeconds = MAX_STEP_SECONDS)
        assertEquals(fast.scoreOf(partA), slow.scoreOf(partA), 1e-6f)
    }

    @Test
    fun `重置后不再记住上一件`() {
        val window = GrabIntentWindow()
        repeat(12) { window.observe(listOf(offer(partA, gapM = 0.001f)), FRAME_SECONDS) }
        assertEquals(partA, window.winner())
        window.reset()
        assertNull(window.winner())
        assertEquals(0f, window.scoreOf(partA), 1e-6f)
    }

    private fun offer(partId: String, gapM: Float, insideReach: Boolean = true): GrabOffer {
        val part = GrabCatalog.all.first { it.id == partId }
        return GrabOffer(
            partId = part.id,
            moduleId = part.ownerId,
            gapM = gapM,
            insideReach = insideReach,
        )
    }

    private companion object {
        /** 60 Hz 的帧步长（秒）：与真机主循环同阶。 */
        const val FRAME_SECONDS: Float = 1f / 60f

        /** 单帧最大步长（与 [GrabIntentWindow] 内部常量同值，用于验证截断）。 */
        const val MAX_STEP_SECONDS: Float = 0.25f
    }
}

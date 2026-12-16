package com.spacetraveler.universe

import com.spacetraveler.universe.COVER_FALL_SECONDS
import com.spacetraveler.universe.COVER_RISE_SECONDS
import com.spacetraveler.universe.SkyBackdropPhase
import com.spacetraveler.universe.SkyBackdropTick
import com.spacetraveler.universe.SkyBackdropTransition
import com.spacetraveler.universe.WAIT_ASSETS_TIMEOUT_SECONDS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「换天空背景」五态切换机的回归锁（Stage B）。
 *
 * ## 为什么这一层必须锁
 *
 * 换背景是"把一块不透明大图换成另一块"的动作，中间态（旧图 / 新图 / 黑屏）**骗不了眼睛**。
 * 而它的时序又全是时间量（0.12 s 抬盖、1.5 s 等资产、0.18 s 揭盖），
 * 在模拟器上"看起来对"完全不能证明对：帧时长一抖，盖满的瞬间可能就错开一帧。
 *
 * 所以这里钉住四类**可判定**的性质：
 *
 * | 性质 | 断言 | 防的事 |
 * | --- | --- | --- |
 * | 盖满之前不换 | `swapNow` 只在 `coverOpacity == 1` 的帧出现 | 露出天空突变的中间态 |
 * | 一次切换只换一次 | 全程 `swapNow` 出现次数 = 1 | 回调被重复执行（贴图换两次、旧图关两次） |
 * | 等资产有上限 | 1.5 s 内不就绪 → `abandoned`，且**不** `swapNow` | 玩家被永久关在闪光壳后 |
 * | 时长与设计一致 | 抬盖 0.12 s、揭盖 0.18 s | 有人"觉得太慢"随手改短，短到读成掉帧 |
 *
 * ## 与 `SkyEyeAnchorTest` / `SkyLayerDrawStyleTest` 的分工
 *
 * 那两份锁的是"天球在哪"和"每层怎么混合"，本文件锁的是"什么时候换内容"。
 */
class SkyBackdropTransitionTest {

    /** 60 Hz 的一帧（秒），用来模拟真实的帧循环。 */
    private val frameSeconds = 1f / 60f

    /**
     * 按固定帧长推进，累计到 [seconds] 秒，返回期间所有 tick。
     *
     * 用**固定帧长**而不是"直接给一个大 dt"：真实缺陷往往出现在"跨帧的边界"上
     * （抬盖刚好在某一帧中间走完），只有逐帧推进才能复现。
     *
     * @param transition 被测切换机
     * @param seconds 要推进的总时长（秒）
     * @param assetsReady 每一帧的"资产是否就绪"
     * @return 每一帧的结果，最后一个元素的 `phase` 可能还没到 Idle
     */
    private fun run(
        transition: SkyBackdropTransition,
        seconds: Float,
        assetsReady: Boolean = true,
    ): List<SkyBackdropTick> {
        val ticks = mutableListOf<SkyBackdropTick>()
        var elapsed = 0f
        while (elapsed < seconds) {
            ticks += transition.tick(frameSeconds, assetsReady)
            elapsed += frameSeconds
        }
        return ticks
    }

    /** 抬盖期间不换内容：只要还没盖满，`swapNow` 就不许出现。 */
    @Test
    fun `接续跃迁白闪不二次抬盖且只提交一次`() {
        val transition = SkyBackdropTransition()
        assertTrue(transition.request(initialCover = 1f))
        val swap = transition.tick(0.016f, assetsReady = true)
        assertTrue(swap.swapNow)
        assertEquals(1f, swap.coverOpacity, 1e-6f)
        val fade = transition.tick(0.016f, assetsReady = true)
        assertTrue(!fade.swapNow && fade.coverOpacity < 1f)
    }

    @Test
    fun `盖满之前不会换`() {
        val transition = SkyBackdropTransition()
        assertTrue(transition.request())
        // 0.1 s < 0.12 s 抬盖时长：这段时间里壳还没满
        val ticks = run(transition, COVER_RISE_SECONDS - frameSeconds)
        assertTrue("抬盖期间不应触发切换", ticks.none { it.swapNow })
        assertTrue("抬盖期间不应放弃", ticks.none { it.abandoned })
        assertEquals(SkyBackdropPhase.COVER_RISE, ticks.last().phase)
        assertTrue("抬盖半途的不透明度必须小于 1", ticks.last().coverOpacity < 1f)
    }

    /** 抬盖走完后资产已就绪：本帧就换，且壳正好在 1.0。 */
    @Test
    fun `盖满那一帧立刻换`() {
        val transition = SkyBackdropTransition()
        assertTrue(transition.request())
        val ticks = run(transition, COVER_RISE_SECONDS + frameSeconds)
        val swapTick = ticks.firstOrNull { it.swapNow }
        assertTrue("抬盖走完必须触发切换", swapTick != null)
        assertEquals("切换那一帧必须完全盖住", 1f, swapTick!!.coverOpacity, 0.001f)
        assertFalse("切换与放弃互斥", swapTick.abandoned)
    }

    /** 一次切换只换一次：次数不是 1 就说明回调被重复执行。 */
    @Test
    fun `一次切换只换一次`() {
        val transition = SkyBackdropTransition()
        assertTrue(transition.request())
        val ticks = run(transition, 2f)
        assertEquals(1, ticks.count { it.swapNow })
        assertEquals("走完应回到 Idle", SkyBackdropPhase.IDLE, transition.phase)
        assertEquals("回到 Idle 后壳必须归零", 0f, transition.coverOpacity, 0.001f)
    }

    /** 总时长 = 抬盖 + 揭盖（资产已就绪时不额外等待）。 */
    @Test
    fun `总时长与设计一致`() {
        val transition = SkyBackdropTransition()
        assertTrue(transition.request())
        var elapsed = 0f
        var finishedAt = -1f
        while (elapsed < 2f) {
            val tick = transition.tick(frameSeconds, assetsReady = true)
            elapsed += frameSeconds
            if (tick.phase == SkyBackdropPhase.IDLE && finishedAt < 0f) finishedAt = elapsed
        }
        val expected = COVER_RISE_SECONDS + COVER_FALL_SECONDS
        // 允许一帧的量化误差（逐帧累加，边界会落在两帧之间）
        assertEquals(expected, finishedAt, frameSeconds * 1.5f)
    }

    /** 等资产超时：放弃本次切换，**不**换内容，并且壳照样降下去。 */
    @Test
    fun `等资产超时会放弃且不换`() {
        val transition = SkyBackdropTransition()
        assertTrue(transition.request())
        val ticks = run(transition, COVER_RISE_SECONDS + WAIT_ASSETS_TIMEOUT_SECONDS + 1f, assetsReady = false)
        assertTrue("超时必须报放弃", ticks.any { it.abandoned })
        assertTrue("放弃时绝不能执行切换", ticks.none { it.swapNow })
        assertEquals("放弃后仍要回到 Idle", SkyBackdropPhase.IDLE, transition.phase)
        assertEquals(0f, transition.coverOpacity, 0.001f)
    }

    /** 等资产期间壳必须一直是满的（这一段就是"藏起来"的窗口）。 */
    @Test
    fun `等资产期间保持盖满`() {
        val transition = SkyBackdropTransition()
        assertTrue(transition.request())
        // 抬盖 + 一半的等待时长，此时仍在 WaitAssets
        val ticks = run(transition, COVER_RISE_SECONDS + WAIT_ASSETS_TIMEOUT_SECONDS * 0.5f, assetsReady = false)
        assertEquals(SkyBackdropPhase.WAIT_ASSETS, transition.phase)
        assertTrue("等待期间每一帧都必须盖满", ticks.filter { it.phase == SkyBackdropPhase.WAIT_ASSETS }.all { it.coverOpacity == 1f })
    }

    /** 迟到的资产在超时之前到达：仍然要换（这是正常路径，不是放弃）。 */
    @Test
    fun `资产迟到但未超时会换`() {
        val transition = SkyBackdropTransition()
        assertTrue(transition.request())
        // 先不给资产，走过抬盖 + 0.5 s 等待
        run(transition, COVER_RISE_SECONDS + 0.5f, assetsReady = false)
        assertEquals(SkyBackdropPhase.WAIT_ASSETS, transition.phase)
        val ticks = run(transition, 0.2f, assetsReady = true)
        assertEquals("资产就绪后必须执行切换", 1, ticks.count { it.swapNow })
        assertEquals("不应因超时放弃", 0, ticks.count { it.abandoned })
    }

    /** 忙时拒绝新请求（不排队）：连续两次换背景没有意义。 */
    @Test
    fun `切换中拒绝新请求`() {
        val transition = SkyBackdropTransition()
        assertTrue(transition.request())
        assertFalse("切换中必须拒绝第二次请求", transition.request())
        assertEquals(SkyBackdropPhase.COVER_RISE, transition.phase)
    }

    /** 空闲时可以直接请求；走完之后还能再请求一次。 */
    @Test
    fun `走完之后可以再次请求`() {
        val transition = SkyBackdropTransition()
        assertTrue(transition.request())
        run(transition, 1f)
        assertEquals(SkyBackdropPhase.IDLE, transition.phase)
        assertTrue("走完后必须能再次请求", transition.request())
    }

    /** 取消：立刻回 Idle、壳归零；空闲时取消是空操作。 */
    @Test
    fun `取消立刻归零`() {
        val transition = SkyBackdropTransition()
        assertFalse("空闲时取消应为空操作", transition.cancel())
        assertTrue(transition.request())
        run(transition, COVER_RISE_SECONDS, assetsReady = false)
        assertTrue(transition.cancel())
        assertEquals(SkyBackdropPhase.IDLE, transition.phase)
        assertEquals(0f, transition.coverOpacity, 0.001f)
        assertFalse("取消后不再算忙", transition.isBusy)
    }

    /** 非法帧长（NaN / 负值 / 0）不能让状态机卡住或乱跳。 */
    @Test
    fun `非法帧长按零处理`() {
        val transition = SkyBackdropTransition()
        assertTrue(transition.request())
        transition.tick(Float.NaN, assetsReady = false)
        transition.tick(-1f, assetsReady = false)
        assertEquals("非法帧长不应推进状态", SkyBackdropPhase.COVER_RISE, transition.phase)
        assertEquals(0f, transition.coverOpacity, 0.001f)
        transition.tick(0f, assetsReady = true)
        assertEquals(SkyBackdropPhase.COVER_RISE, transition.phase)
    }

    /** 不透明度全程都在 0–1 之间（写给材质之前不再夹一次也安全）。 */
    @Test
    fun `不透明度始终在合法区间`() {
        val transition = SkyBackdropTransition()
        assertTrue(transition.request())
        val ticks = run(transition, 2f)
        assertTrue(ticks.all { it.coverOpacity >= 0f && it.coverOpacity <= 1f })
    }
}

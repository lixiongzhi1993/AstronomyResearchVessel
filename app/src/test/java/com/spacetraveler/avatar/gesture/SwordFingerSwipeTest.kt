package com.spacetraveler.avatar.gesture

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 剑指竖直滑动的无头回归锁（用户 2026-12-07 手势规范 §七「验收 · 无头」）。
 *
 * 这些用例逐条对应验收条目，用**合成掌心轨迹**逐帧重放：
 * 下滑 0.105 m（比上滑灵敏 12.5%）触发；上滑 0.12 m 触发；0.10 m 不触发；横向挥手不触发；
 * 冷却期内不重复；剑指丢失 0.1 s 仍触发；触发后轨迹被清空；停顿 1.2 s 再下滑恰好触发一次。
 */
class SwordFingerSwipeTest {

    /** 测试用的掌心起点（米，Stage 坐标；y 是高度）。 */
    private val start = Vec3(0f, 1.30f, -0.40f)

    /**
     * 生成一段匀速竖直位移轨迹（60 Hz）。
     *
     * @param fromY 起点高度（米）
     * @param toY 终点高度（米）
     * @param durationSeconds 时长（秒）
     * @param startSeconds 起始时间（秒）
     * @param horizontalMeters 同时产生的水平位移（米，用于横向挥手用例）
     */
    private fun slide(
        fromY: Float,
        toY: Float,
        durationSeconds: Float,
        startSeconds: Float = 0f,
        horizontalMeters: Float = 0f,
        isSword: Boolean = true,
    ): List<SwordSwipeSample> {
        val stepSeconds = 1f / 60f
        val steps = maxOf(2, (durationSeconds / stepSeconds).toInt())
        return (0..steps).map { index ->
            val t = index.toFloat() / steps
            SwordSwipeSample(
                timeSeconds = startSeconds + durationSeconds * t,
                palmM =
                    Vec3(
                        start.x + horizontalMeters * t,
                        fromY + (toY - fromY) * t,
                        start.z,
                    ),
                isSword = isSword,
            )
        }
    }

    /** 剑指保持不动一段时间（每帧一个点）。 */
    private fun hold(
        yM: Float,
        durationSeconds: Float,
        startSeconds: Float = 0f,
    ): List<SwordSwipeSample> =
        slide(fromY = yM, toY = yM, durationSeconds = durationSeconds, startSeconds = startSeconds)

    private fun detector() = SwordFingerSwipeDetector()

    @Test
    fun `下滑 12 厘米 0_3 秒触发一次`() {
        val events = detector().replay(slide(fromY = 1.30f, toY = 1.18f, durationSeconds = 0.3f))
        assertEquals(1, events.size)
        assertTrue("应为下滑事件：${events.first()}", events.first() is SwordSwipeEvent.Down)
        val event = events.first()
        // 下滑阈值 0.105 m：0.12 m 的滑动会在更早的一帧（≈0.107 m）触发，不再是恰好 0.12
        assertTrue("下滑触发位移应落在 0.105–0.12：${event.distanceM}", event.distanceM in 0.104f..0.121f)
        assertTrue("时长应约 0.3：${event.elapsedSeconds}", abs(event.elapsedSeconds - 0.3f) < 0.05f)
        assertEquals(1, event.fires)
    }

    @Test
    fun `下滑 10 厘米不触发`() {
        val events = detector().replay(slide(fromY = 1.30f, toY = 1.20f, durationSeconds = 0.3f))
        assertTrue("0.10 m 属于日常手势，不能触发：$events", events.isEmpty())
    }

    @Test
    fun `下滑比上滑灵敏：11 厘米下滑触发而上滑不触发`() {
        // 用户 2026-12-07：下滑阈值 0.105 m（比上滑 0.12 m 灵敏 12.5%）
        val down = detector().replay(slide(fromY = 1.30f, toY = 1.19f, durationSeconds = 0.3f))
        assertEquals("0.11 m 下滑应触发：$down", 1, down.size)
        assertTrue("应为下滑：${down.first()}", down.first() is SwordSwipeEvent.Down)

        val up = detector().replay(slide(fromY = 1.19f, toY = 1.30f, durationSeconds = 0.3f))
        assertTrue("同样的 0.11 m 上滑应保持不触发：$up", up.isEmpty())
    }

    @Test
    fun `上滑到 12 厘米仍然触发`() {
        val events = detector().replay(slide(fromY = 1.18f, toY = 1.30f, durationSeconds = 0.3f))
        assertEquals("上滑基准阈值仍是 0.12 m：$events", 1, events.size)
        assertTrue(events.first() is SwordSwipeEvent.Up)
    }

    @Test
    fun `横向挥手不触发`() {
        val events =
            detector().replay(
                slide(
                    fromY = 1.30f,
                    toY = 1.18f,
                    durationSeconds = 0.3f,
                    horizontalMeters = 0.30f,
                ),
            )
        assertTrue("横向挥手不能触发：$events", events.isEmpty())
    }

    @Test
    fun `斜划 30 度仍可触发`() {
        // 30° < 35° 容差：水平分量 = tan30 × 0.12 ≈ 0.069 m
        val events =
            detector().replay(
                slide(
                    fromY = 1.30f,
                    toY = 1.18f,
                    durationSeconds = 0.3f,
                    horizontalMeters = 0.069f,
                ),
            )
        assertEquals(1, events.size)
    }

    @Test
    fun `上滑是收起事件`() {
        val events = detector().replay(slide(fromY = 1.18f, toY = 1.34f, durationSeconds = 0.3f))
        assertEquals(1, events.size)
        assertTrue("应为上滑事件：${events.first()}", events.first() is SwordSwipeEvent.Up)
    }

    @Test
    fun `冷却期内反向滑动不重复触发`() {
        val samples =
            ArrayList<SwordSwipeSample>().apply {
                // 0.3 s 下滑触发
                addAll(slide(fromY = 1.30f, toY = 1.18f, durationSeconds = 0.3f))
                // 紧接着 0.2 s 反向滑回（仍在 0.25 s 冷却里）
                addAll(slide(fromY = 1.18f, toY = 1.30f, durationSeconds = 0.2f, startSeconds = 0.31f))
            }
        val events = detector().replay(samples)
        assertEquals("冷却期只允许一次触发：$events", 1, events.size)
    }

    @Test
    fun `冷却结束后可以再次触发`() {
        val samples =
            ArrayList<SwordSwipeSample>().apply {
                // 第一次下滑（t 0..0.3，触发点在末帧）
                addAll(slide(fromY = 1.30f, toY = 1.18f, durationSeconds = 0.3f))
                // 冷却期内静止（t 0.31..0.39）
                addAll(hold(yM = 1.18f, durationSeconds = 0.08f, startSeconds = 0.31f))
                // 冷却结束后反向滑足够远（0.22 m，确保冷却期浪费的前半段不影响判据）
                addAll(slide(fromY = 1.18f, toY = 1.40f, durationSeconds = 0.4f, startSeconds = 0.40f))
            }
        val events = detector().replay(samples)
        assertEquals("第二次滑动应能触发：$events", 2, events.size)
        assertTrue("第二次是上滑", events[1] is SwordSwipeEvent.Up)
    }

    @Test
    fun `剑指丢失 0_1 秒仍能触发`() {
        val samples =
            ArrayList<SwordSwipeSample>().apply {
                // 前 0.15 s：剑指 + 下滑到 -0.06
                addAll(slide(fromY = 1.30f, toY = 1.24f, durationSeconds = 0.15f))
                // 中间 0.1 s：判不成剑指（< 0.12 s 宽限），位置不动
                addAll(
                    (0..11).map { index ->
                        SwordSwipeSample(
                            timeSeconds = 0.16f + index * (1f / 120f),
                            palmM = Vec3(start.x, 1.24f, start.z),
                            isSword = false,
                        )
                    },
                )
                // 恢复剑指后继续下滑到 -0.18（累计超过 0.12）
                addAll(slide(fromY = 1.24f, toY = 1.12f, durationSeconds = 0.15f, startSeconds = 0.27f))
            }
        val events = detector().replay(samples)
        assertEquals("宽限内应完成触发：$events", 1, events.size)
        assertTrue(events.first() is SwordSwipeEvent.Down)
    }

    @Test
    fun `剑指丢失超过宽限后轨迹作废`() {
        val detector = detector()
        // 手动逐帧（不能用 replay：replay 会先清状态，测不到"宽限后清空"）
        detector.update(SwordSwipeSample(timeSeconds = 0f, palmM = start, isSword = true))
        detector.update(
            SwordSwipeSample(
                timeSeconds = 0.15f,
                palmM = start + Vec3(0f, -0.06f, 0f),
                isSword = true,
            ),
        )
        assertTrue("丢剑指前应有轨迹", detector.trackPoints > 0)
        detector.update(SwordSwipeSample(timeSeconds = 0.20f, palmM = null, isSword = false))
        detector.update(SwordSwipeSample(timeSeconds = 0.50f, palmM = null, isSword = false))
        assertEquals("超时后轨迹应清空", 0, detector.trackPoints)
    }

    @Test
    fun `触发后轨迹被清空`() {
        val detector = detector()
        val feedback =
            detector.update(
                SwordSwipeSample(timeSeconds = 0f, palmM = start, isSword = true),
            )
        assertNull(feedback.event)
        detector.update(SwordSwipeSample(timeSeconds = 0.3f, palmM = start + Vec3(0f, -0.13f, 0f), isSword = true))
        assertEquals(0, detector.trackPoints)
    }

    @Test
    fun `摆好剑指停 1_2 秒再下滑 16 厘米恰好触发一次`() {
        // 规范 §五：从"剑指成形"开始计时必然超时；这里停顿 1.2 s 后起划仍要触发。
        val samples =
            ArrayList<SwordSwipeSample>().apply {
                addAll(hold(yM = 1.30f, durationSeconds = 1.2f))
                addAll(slide(fromY = 1.30f, toY = 1.14f, durationSeconds = 0.3f, startSeconds = 1.21f))
            }
        val events = detector().replay(samples)
        assertEquals("只允许一次：$events", 1, events.size)
        assertTrue(events.first() is SwordSwipeEvent.Down)
    }

    @Test
    fun `origin 是滑动起点而不是终点`() {
        val event =
            detector()
                .replay(slide(fromY = 1.30f, toY = 1.16f, durationSeconds = 0.3f))
                .single()
        assertTrue("起点 y 应贴近 1.30：${event.originM.y}", abs(event.originM.y - 1.30f) < 0.02f)
    }

    @Test
    fun `掌心缺失时不拿旧轨迹算假位移`() {
        val detector = detector()
        detector.update(SwordSwipeSample(timeSeconds = 0f, palmM = start, isSword = true))
        val feedback =
            detector.update(
                SwordSwipeSample(timeSeconds = 0.6f, palmM = null, isSword = true),
            )
        assertNull("掌心缺失不应触发：${feedback.event}", feedback.event)
    }

    @Test
    fun `剑指期间吞掉点击`() {
        val feedback =
            detector()
                .update(
                    SwordSwipeSample(timeSeconds = 0f, palmM = start, isSword = true),
                )
        assertTrue("剑指必须与点击互斥", feedback.suppressPointer)
        assertTrue(feedback.isSword)
    }

    @Test
    fun `触发日志含验收要求的四个量`() {
        val event =
            detector()
                .replay(slide(fromY = 1.30f, toY = 1.18f, durationSeconds = 0.3f))
                .single()
        val line = event.describe()
        for (key in listOf("swipe down", "from y=", "to y=", "distance=", "elapsed=", "fires=1")) {
            assertTrue("触发日志缺 $key：$line", line.contains(key))
        }
    }
}

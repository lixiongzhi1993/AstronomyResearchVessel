package com.spacetraveler.locomotion

import com.spacetraveler.math.HorizontalPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/**
 * [HeadMotionSampler]：无腿部追踪时的步速估计。
 *
 * 四条判据分别对应四种会出画的情况：
 * 站立时头部晃动不能触发迈步；真走路要给出接近真实的步速；停下要收得快；
 * 世界平移 / 调试摆位这类瞬移不能被当成"一步迈出去 5 米"。
 */
class HeadMotionSamplerTest {

    private val frame = 1.0 / 72.0

    @Test
    fun `首帧只记位置不给速度`() {
        val sampler = HeadMotionSampler()
        assertEquals(0.0, sampler.advance(HorizontalPoint(1.0, 2.0), frame), 1e-12)
    }

    @Test
    fun `站立时一厘米的头部晃动不算走路`() {
        val sampler = HeadMotionSampler()
        sampler.advance(HorizontalPoint.ORIGIN, frame)
        var maxSpeed = 0.0
        for (index in 1..72 * 2) {
            val t = index * frame
            // 1 Hz、1 cm 振幅的自然晃动：瞬时速度上限 ≈ 2π×0.01 ≈ 0.063 m/s
            val sway = HorizontalPoint(0.01 * sin(2.0 * PI * t), 0.0)
            maxSpeed = maxOf(maxSpeed, sampler.advance(sway, frame))
        }
        assertEquals(0.0, maxSpeed, 1e-9)
    }

    @Test
    fun `一秒每米的步速在一秒内收敛到该值`() {
        val sampler = HeadMotionSampler()
        sampler.advance(HorizontalPoint.ORIGIN, frame)
        var x = 0.0
        var last = 0.0
        for (index in 1..72) {
            x += 1.0 * frame
            last = sampler.advance(HorizontalPoint(x, 0.0), frame)
        }
        assertTrue("平滑后步速应接近 1 m/s，实际=$last", last in 0.9..1.05)
    }

    @Test
    fun `停下之后一秒内回到站立`() {
        val sampler = HeadMotionSampler()
        sampler.advance(HorizontalPoint.ORIGIN, frame)
        var x = 0.0
        repeat(72) {
            x += frame
            sampler.advance(HorizontalPoint(x, 0.0), frame)
        }
        // 站住不动 1 s：低通 + 死区必须把它压回 0
        var last = 1.0
        repeat(72) { last = sampler.advance(HorizontalPoint(x, 0.0), frame) }
        assertEquals(0.0, last, 1e-9)
    }

    @Test
    fun `瞬移不会被当成步速`() {
        val sampler = HeadMotionSampler()
        sampler.advance(HorizontalPoint.ORIGIN, frame)
        // 世界平移 / 调试摆位：一帧 5 m ⇒ 360 m/s，远超可信步速
        assertEquals(0.0, sampler.advance(HorizontalPoint(5.0, 0.0), frame), 1e-12)
        // 重新锚定之后再走 1 m/s 仍然正常
        var x = 5.0
        var last = 0.0
        repeat(72) {
            x += frame
            last = sampler.advance(HorizontalPoint(x, 0.0), frame)
        }
        assertTrue(last > 0.9)
    }

    @Test
    fun `非正时长不推进`() {
        val sampler = HeadMotionSampler()
        sampler.advance(HorizontalPoint.ORIGIN, frame)
        assertEquals(0.0, sampler.advance(HorizontalPoint(1.0, 0.0), 0.0), 1e-12)
        assertEquals(0.0, sampler.advance(HorizontalPoint(2.0, 0.0), Double.NaN), 1e-12)
    }

    @Test
    fun `摆位会清掉上一次位置`() {
        val sampler = HeadMotionSampler()
        sampler.advance(HorizontalPoint.ORIGIN, frame)
        sampler.reset()
        // 摆位之后的第一帧按"刚建好"处理：不给速度
        assertEquals(0.0, sampler.advance(HorizontalPoint(3.0, -1.0), frame), 1e-12)
    }
}

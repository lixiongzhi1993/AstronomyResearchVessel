package com.spacetraveler.gaze

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

/**
 * 眼追方向稳定器的**纯函数锁**（BUG-0307 R5）。
 *
 * 锁四件事：
 *
 * | 情形 | 期望 |
 * | --- | --- |
 * | 单帧离群值（一次尖峰） | 被中值窗口压掉，滤波方向不动 |
 * | 真扫视（连续两个样本同向） | 一个样本内跟上，方向立刻换过去 |
 * | 数据每帧交替跳 | 判退化，方向换回头朝向（并在日志里说清） |
 * | 恢复 | 连续稳定样本够了才回来，不在阈值附近来回切 |
 */
class GazeStabilityTest {

    /** 头朝向（= Stage 正前方）。 */
    private val headForward = Vec3.FORWARD

    /** 水平旋转 [degrees] 的方向（绕 +Y，正 = 向左）。 */
    private fun yawDegrees(degrees: Float): Vec3 {
        val radians = Math.toRadians(degrees.toDouble())
        return Vec3(sin(radians).toFloat(), 0f, -cos(radians).toFloat()).normalized()
    }

    /** 样本间隔 11 ms ≈ 90 Hz。 */
    private fun timestampOf(index: Int): Long = 1_000L + index * 11L

    @Test
    fun `单帧尖峰被中值窗口压掉`() {
        val stabilizer = GazeStabilizer()
        val forward = yawDegrees(0f)
        repeat(5) { index ->
            assertTrue(stabilizer.push(forward, headForward, timestampOf(index)) != null)
        }
        // 一帧 20° 的尖峰：先当离群值，不加入窗口
        val spike = stabilizer.push(yawDegrees(20f), headForward, timestampOf(5))
        assertTrue("这一帧必须被标成跳变", spike!!.jump)
        assertTrue(
            "尖峰不该把滤波方向拉走（当前=${spike.filteredDirection.describe()}）",
            gazeAngleDegrees(spike.filteredDirection, forward) < 1f,
        )
        // 回到原方向：滤波输出仍在原方向
        val back = stabilizer.push(forward, headForward, timestampOf(6))
        assertTrue(gazeAngleDegrees(back!!.filteredDirection, forward) < 1f)
        assertFalse("单次尖峰不该触发退化", back.degraded)
    }

    @Test
    fun `真扫视在一个样本内跟上`() {
        val stabilizer = GazeStabilizer()
        val forward = yawDegrees(0f)
        val target = yawDegrees(20f)
        repeat(5) { index -> stabilizer.push(forward, headForward, timestampOf(index)) }

        // 第一帧跳到新方向：先挂起（滤波仍指旧方向）
        val first = stabilizer.push(target, headForward, timestampOf(5))!!
        assertTrue(first.jump)
        // 第二帧仍是新方向 ⇒ 确认扫视，滤波立刻切过去
        val second = stabilizer.push(target, headForward, timestampOf(6))!!
        assertTrue(
            "连续两个同向样本之后必须跟上（当前=${second.filteredDirection.describe()}）",
            gazeAngleDegrees(second.filteredDirection, target) < 1f,
        )
        assertFalse(second.degraded)
    }

    @Test
    fun `每帧交替跳变判退化并换回头朝向`() {
        val stabilizer = GazeStabilizer()
        val a = yawDegrees(0f)
        val b = yawDegrees(20f)
        stabilizer.push(a, headForward, timestampOf(0))
        stabilizer.push(b, headForward, timestampOf(1))
        stabilizer.push(a, headForward, timestampOf(2))
        val third = stabilizer.push(b, headForward, timestampOf(3))!!
        assertTrue("连续 ${GAZE_DEGRADE_JUMP_STREAK} 次跳变必须判退化", third.degraded)
        assertEquals(
            "退化时方向必须等于头朝向",
            headForward.normalized().describe(),
            third.direction.describe(),
        )
        assertEquals(GAZE_DEGRADE_JUMP_STREAK, third.jumpStreak)
    }

    @Test
    fun `恢复需要连续稳定样本 不在阈值附近来回切`() {
        val stabilizer = GazeStabilizer()
        val a = yawDegrees(0f)
        val b = yawDegrees(20f)
        repeat(4) { index ->
            stabilizer.push(if (index % 2 == 0) a else b, headForward, timestampOf(index))
        }
        assertTrue(stabilizer.isDegraded)

        // 退化后的第一帧仍是"跳回 a"，它本身算跳变、不计入稳定数；之后才开始攒稳定样本
        stabilizer.push(a, headForward, timestampOf(4))
        repeat(GAZE_RECOVER_STABLE_STREAK - 1) { index ->
            stabilizer.push(a, headForward, timestampOf(10 + index))
        }
        assertTrue("稳定样本不够时不能恢复", stabilizer.isDegraded)

        val recovered = stabilizer.push(a, headForward, timestampOf(20))!!
        assertFalse("连续稳定样本够了才恢复", recovered.degraded)
    }

    @Test
    fun `样本率用平台时间戳的间隔算`() {
        val stabilizer = GazeStabilizer()
        val forward = yawDegrees(0f)
        repeat(5) { index -> stabilizer.push(forward, headForward, timestampOf(index)) }
        // 11 ms 间隔 ⇒ ≈ 90.9 Hz
        assertTrue(
            "样本率应接近 90 Hz（实际=${stabilizer.sampleRateHz}）",
            kotlin.math.abs(stabilizer.sampleRateHz - 90.9f) < 1f,
        )
    }

    @Test
    fun `零方向与非有限样本不更新状态`() {
        val stabilizer = GazeStabilizer()
        assertTrue(stabilizer.push(Vec3.ZERO, headForward, 1L) == null)
        assertTrue(stabilizer.push(Vec3(Float.NaN, 0f, -1f), headForward, 2L) == null)
        assertEquals(0, stabilizer.sampleCount)
    }

    @Test
    fun `起点同源时用真眼位 不同源时用 HUD 眼位`() {
        val headEye = Vec3(0f, 1.10f, 0f)

        val same = gazeOriginChoice(headEye, Vec3(0f, 1.10f, -0.01f))
        assertEquals(GazeOriginSource.EYE_POSE, same.source)
        assertEquals(0.01f, same.deltaM, 1e-4f)

        val far = gazeOriginChoice(headEye, Vec3(0f, 1.10f, -0.06f))
        assertEquals("差 6 cm 时以 HUD 眼位为准（与可见面板同源）", GazeOriginSource.HUD_EYE, far.source)
        assertEquals(headEye.describe(), far.originM.describe())
        assertEquals(0.06f, far.deltaM, 1e-4f)

        val missing = gazeOriginChoice(headEye, null)
        assertEquals(GazeOriginSource.HUD_EYE, missing.source)
        assertEquals(0f, missing.deltaM, 0f)
    }

    @Test fun duplicateTimestampsDoNotRecoverOrFreezeHeadFallback() {
        val s = GazeStabilizer()
        repeat(4) { s.push(if (it % 2 == 0) headForward else Vec3.RIGHT, headForward, timestampOf(it)) }
        repeat(6) {
            val same = s.push(Vec3.RIGHT, Vec3.UP, timestampOf(3))!!
            assertTrue(same.degraded)
            assertEquals(Vec3.UP, same.direction)
        }
        assertEquals(4, s.sampleCount)
        repeat(5) { s.push(Vec3.RIGHT, headForward, timestampOf(4 + it)) }
        assertFalse(s.isDegraded)
    }

    @Test fun staleSamplesExpireAndNewStreamStartsFresh() {
        assertFalse(expiredEyeSample(0, 5000))
        assertFalse(expiredEyeSample(1000, 1250))
        assertTrue(expiredEyeSample(1000, 1251))
        val s = GazeStabilizer()
        s.push(Vec3.FORWARD, headForward, 1000)
        assertEquals(Vec3.RIGHT, s.push(Vec3.RIGHT, headForward, 1500)!!.direction)
    }
}

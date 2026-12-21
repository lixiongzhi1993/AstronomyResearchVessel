package com.spacetraveler.star

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.tan

/**
 * 抵达逼近时间线的回归锁。
 *
 * 重点卡两条：**张角序列与旧放大动画逐帧一致**（这样"只改了视差"是可以被证明的），
 * 以及**远平面预算封顶时起点变大而不是让天体被裁掉**。
 */
class StarApproachTest {

    /** 到站半角（度）：与 `SystemSkyLayout` 的抵达约定一致。 */
    private val arrivalHalfAngleDegrees = 14.0

    /** 到站时眼睛到天体中心的距离（米）：窗心 9.8 m + 窗后 4.5 m 的典型值。 */
    private val arrivalDistanceM = 14.3

    /** 造一条不受远平面约束的时间线。 */
    private fun approach(maxStartDistanceM: Double = Double.MAX_VALUE): StarApproach =
        StarApproach.forArrival(
            arrivalHalfAngleDegrees = arrivalHalfAngleDegrees,
            arrivalDistanceM = arrivalDistanceM,
            maxStartDistanceM = maxStartDistanceM,
        )

    @Test
    fun `半径由到站半角与到站距离反算、到站半角能原样读回`() {
        val approach = approach()
        assertEquals(tan(Math.toRadians(arrivalHalfAngleDegrees)) * arrivalDistanceM, approach.radiusM, 1e-9)
        assertEquals(arrivalHalfAngleDegrees, approach.arrivalHalfAngleDegrees, 1e-9)
    }

    @Test
    fun `起点距离是到站距离的 20 倍、起点半角约 0_7 度`() {
        val approach = approach()
        assertEquals(arrivalDistanceM / StarApproach.DEFAULT_START_SCALE, approach.startDistanceM, 1e-9)
        assertEquals(20.0, approach.distanceRatio, 1e-9)
        // 14° × 0.05 的线性近似 ≈ 0.70°；按 atan 精确算是 0.714°（tan 复合，不是角度乘）
        assertEquals(0.714, approach.startHalfAngleDegrees, 0.001)
    }

    @Test
    fun `张角序列与旧的放大动画逐帧一致`() {
        // 旧实现：半径乘 scale、距离恒定；新实现：半径恒定、距离 = 到站距离 / scale。
        // 两者 tan(θ) = R·scale/d 完全相同，所以逐帧偏差应在浮点噪声量级。
        val approach = approach()
        val startScale = StarApproach.DEFAULT_START_SCALE
        var maxDiff = 0.0
        var maxDiffAt = 0.0
        for (frame in 0..100) {
            val progress = frame / 100.0
            val remaining = 1.0 - progress
            val eased = 1.0 - remaining * remaining * remaining
            val oldScale = startScale + (1.0 - startScale) * eased
            val oldAngleDegrees = Math.toDegrees(atan(approach.radiusM * oldScale / arrivalDistanceM))
            val newAngleDegrees = approach.halfAngleDegreesAt(approach.distanceAt(progress))
            val diff = abs(oldAngleDegrees - newAngleDegrees)
            if (diff > maxDiff) {
                maxDiff = diff
                maxDiffAt = progress
            }
        }
        assertTrue("进度 $maxDiffAt 处偏差 $maxDiff 度，超过了浮点噪声", maxDiff < 1e-9)
    }

    @Test
    fun `距离单调递减且两端精确`() {
        val approach = approach()
        assertEquals(approach.startDistanceM, approach.distanceAt(0.0), 1e-9)
        assertEquals(arrivalDistanceM, approach.distanceAt(1.0), 1e-9)
        var previous = approach.distanceAt(0.0)
        for (frame in 1..100) {
            val distance = approach.distanceAt(frame / 100.0)
            assertTrue("进度 ${frame / 100.0} 处距离回升：$previous -> $distance", distance <= previous + 1e-12)
            previous = distance
        }
    }

    @Test
    fun `进度越界或非有限时不会算出非法距离`() {
        val approach = approach()
        assertEquals(arrivalDistanceM, approach.distanceAt(2.0), 1e-9)
        assertEquals(approach.startDistanceM, approach.distanceAt(-1.0), 1e-9)
        assertEquals(arrivalDistanceM, approach.distanceAt(Double.NaN), 1e-9)
        assertEquals(arrivalDistanceM, approach.distanceAt(Double.POSITIVE_INFINITY), 1e-9)
    }

    @Test
    fun `距离非法时半角退回 90 度而不是 NaN`() {
        val approach = approach()
        assertEquals(90.0, approach.halfAngleDegreesAt(0.0), 1e-9)
        assertEquals(90.0, approach.halfAngleDegreesAt(-1.0), 1e-9)
        assertEquals(90.0, approach.halfAngleDegreesAt(Double.NaN), 1e-9)
    }

    @Test
    fun `远平面预算封顶时是起点变大而不是天体消失`() {
        // 真机远平面若小于起点距离，宁可"一开始就大一点"也不能让整层被裁掉
        val capped = approach(maxStartDistanceM = 100.0)
        assertEquals(100.0, capped.startDistanceM, 1e-9)
        assertEquals(100.0, capped.distanceAt(0.0), 1e-9)
        assertTrue(
            "封顶后的起点角径必须大于未封顶的 ${approach().startHalfAngleDegrees}",
            capped.startHalfAngleDegrees > approach().startHalfAngleDegrees,
        )
        // 到站端不受影响：封顶只动起点
        assertEquals(arrivalHalfAngleDegrees, capped.arrivalHalfAngleDegrees, 1e-9)
        assertEquals(arrivalDistanceM, capped.distanceAt(1.0), 1e-9)
    }

    @Test
    fun `到站半角非法时拒绝构造`() {
        assertThrows(IllegalArgumentException::class.java) {
            StarApproach.forArrival(0.0, arrivalDistanceM)
        }
        assertThrows(IllegalArgumentException::class.java) {
            StarApproach.forArrival(90.0, arrivalDistanceM)
        }
    }

    @Test
    fun `起点缩放非法时拒绝构造`() {
        assertThrows(IllegalArgumentException::class.java) {
            StarApproach.forArrival(arrivalHalfAngleDegrees, arrivalDistanceM, startScale = 0.0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            StarApproach.forArrival(arrivalHalfAngleDegrees, arrivalDistanceM, startScale = 1.5)
        }
    }

    @Test
    fun `预算小于到站距离时拒绝构造`() {
        assertThrows(IllegalArgumentException::class.java) {
            StarApproach.forArrival(
                arrivalHalfAngleDegrees = arrivalHalfAngleDegrees,
                arrivalDistanceM = arrivalDistanceM,
                maxStartDistanceM = 10.0,
            )
        }
    }

    @Test
    fun `直接构造时拒绝非正距离与非有限半径`() {
        assertThrows(IllegalArgumentException::class.java) {
            StarApproach(radiusM = 0.0, arrivalDistanceM = 14.0, startDistanceM = 280.0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            StarApproach(radiusM = Double.NaN, arrivalDistanceM = 14.0, startDistanceM = 280.0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            StarApproach(radiusM = 3.0, arrivalDistanceM = 14.0, startDistanceM = 10.0)
        }
    }
}

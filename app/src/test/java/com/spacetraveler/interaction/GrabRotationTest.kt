package com.spacetraveler.interaction

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * 抓握旋转跟随的纯函数锁（用户 2026-12-08：平板 / 座舱三件套 / 锚点模型跟手腕转，步进 1°）。
 *
 * 只测数学：增量方向、1° 量化、双重覆盖（`q` 与 `−q`）、缺失旋转数据时的退化。
 * 物体位姿的实体读写属于组合根，不在 JVM 里表达。
 */
class GrabRotationTest {

    /** 允许的角度误差（度）：量化后应与整数刻度完全一致，这里只容忍浮点误差。 */
    private val toleranceDegrees = 1e-3f

    /** 从四元数读出转角（度，0..360）；先统一到 `w >= 0`，与 [GrabRotation.quantize] 同一口径。 */
    private fun angleDegrees(quat: FlightQuat): Float {
        val aligned =
            if (quat.w < 0f) FlightQuat(-quat.x, -quat.y, -quat.z, -quat.w) else quat
        val xyz = sqrt(aligned.x * aligned.x + aligned.y * aligned.y + aligned.z * aligned.z)
        return Math.toDegrees((2f * atan2(xyz, aligned.w)).toDouble()).toFloat()
    }

    /** 绕 +Y 转 [degrees] 度（右手定则）。 */
    private fun yawQuarter(degrees: Float): FlightQuat =
        FlightQuat.fromAxisAngle(Vec3(0f, 1f, 0f), Math.toRadians(degrees.toDouble()).toFloat())

    @Test
    fun `手腕没动时增量是单位四元数`() {
        val start = yawQuarter(20f)
        val delta = GrabRotation.handDelta(start, start)
        assertNotNull("同一姿态必须能算出增量", delta)
        assertEquals(1f, delta!!.w, 1e-5f)
        assertEquals(0f, angleDegrees(delta), toleranceDegrees)
    }

    @Test
    fun `增量是相对起点的转角而不是绝对朝向`() {
        // 起点已经转了 20°，现在 55°：增量必须是 35°，与绝对朝向无关
        val delta = GrabRotation.handDelta(yawQuarter(20f), yawQuarter(55f))
        assertNotNull(delta)
        assertEquals(35f, angleDegrees(delta!!), toleranceDegrees)
        // 轴保持 +Y（没有被起点的 20° 带歪）
        val axis = delta.rotationAxis()
        assertEquals(0f, axis.x, 1e-5f)
        assertEquals(1f, axis.y, 1e-5f)
        assertEquals(0f, axis.z, 1e-5f)
    }

    @Test
    fun `量化按 1 度四舍五入`() {
        assertEquals(37f, angleDegrees(GrabRotation.quantize(yawQuarter(37.4f))), toleranceDegrees)
        assertEquals(38f, angleDegrees(GrabRotation.quantize(yawQuarter(37.6f))), toleranceDegrees)
        assertEquals(0f, angleDegrees(GrabRotation.quantize(yawQuarter(0.4f))), toleranceDegrees)
    }

    @Test
    fun `量化只圆整转角不改转轴`() {
        val axis = Vec3(1f, 2f, 3f).normalized()
        val raw =
            FlightQuat.fromAxisAngle(
                axis,
                Math.toRadians(42.3).toFloat(),
            )
        val stepped = GrabRotation.quantize(raw)
        assertEquals(42f, angleDegrees(stepped), toleranceDegrees)
        val stepAxis = stepped.rotationAxis()
        assertEquals(axis.x, stepAxis.x, 1e-4f)
        assertEquals(axis.y, stepAxis.y, 1e-4f)
        assertEquals(axis.z, stepAxis.z, 1e-4f)
    }

    @Test
    fun `超过半圈时按短弧方向量化`() {
        // 350° 与 −10° 是同一个旋转：量化后必须是 10°（方向相反），不能读成"反着转 350°"
        val stepped = GrabRotation.quantize(yawQuarter(350f))
        assertEquals(10f, angleDegrees(stepped), toleranceDegrees)
        // 轴取反 = 反向转 10°
        assertEquals(-1f, stepped.rotationAxis().y, 1e-4f)
    }

    @Test
    fun `跟手结果等于起点姿态叠加量化增量`() {
        val startRoot = yawQuarter(30f)
        val followed =
            GrabRotation.following(
                startRoot = startRoot,
                startHand = yawQuarter(0f),
                nowHand = yawQuarter(24.6f),
            )
        assertNotNull(followed)
        // 30 + 25 = 55°（起点姿态是绝对朝向，不是增量）
        assertEquals(55f, angleDegrees(followed!!), toleranceDegrees)
    }

    @Test
    fun `旋转数据缺失时返回 null 让调用方保持上一帧姿态`() {
        assertNull(GrabRotation.following(FlightQuat.IDENTITY, null, yawQuarter(10f)))
        assertNull(GrabRotation.following(FlightQuat.IDENTITY, yawQuarter(10f), null))
        assertNull(GrabRotation.following(FlightQuat.IDENTITY, null, null))
    }

    @Test
    fun `零四元数视为不可信数据`() {
        // 平台丢帧时关节旋转会给全 0（模长 0），直接算会得到 NaN
        val zero = FlightQuat(0f, 0f, 0f, 0f)
        assertNull(GrabRotation.handDelta(zero, yawQuarter(10f)))
        assertNull(GrabRotation.handDelta(yawQuarter(10f), zero))
        assertEquals(FlightQuat.IDENTITY, GrabRotation.quantize(zero))
        assertNull(GrabRotation.following(FlightQuat.IDENTITY, zero, yawQuarter(10f)))
    }

    @Test
    fun `步进为 0 时不做量化`() {
        val raw = yawQuarter(37.4f)
        val stepped = GrabRotation.quantize(raw, stepDegrees = 0f)
        assertEquals(37.4f, angleDegrees(stepped), 1e-2f)
    }

    @Test
    fun `偏航角量化按 1 度取整且保留符号`() {
        val step = Math.toRadians(1.0).toFloat()
        assertEquals(37f * step, GrabRotation.quantizeRadians(Math.toRadians(37.4).toFloat()), 1e-5f)
        assertEquals(-38f * step, GrabRotation.quantizeRadians(Math.toRadians(-37.6).toFloat()), 1e-5f)
        assertTrue("NaN 输入原样返回（调用方按不可信处理）", GrabRotation.quantizeRadians(Float.NaN).isNaN())
    }
}

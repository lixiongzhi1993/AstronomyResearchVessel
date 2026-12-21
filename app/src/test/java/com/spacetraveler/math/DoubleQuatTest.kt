package com.spacetraveler.math

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.sqrt

/**
 * [DoubleQuat]：双精度四元数的纯数学事实锁。
 *
 * 这些用例的价值不在"覆盖率高"，而在把望远镜握屏反解依赖的四条性质钉住：
 * 旋转保长、`fromUnitVectors` 真把 A 转到 B、反向退化不产生 NaN、夹角不改变旋转轴。
 */
class DoubleQuatTest {

    @Test
    fun `单位四元数不改变向量`() {
        val v = DoubleVec3(0.3, -1.2, 4.5)
        val rotated = DoubleQuat.IDENTITY.rotate(v)
        assertEquals(v.x, rotated.x, 1e-12)
        assertEquals(v.y, rotated.y, 1e-12)
        assertEquals(v.z, rotated.z, 1e-12)
    }

    @Test
    fun `绕 Y 轴正 90 度把正前方转到左舷`() {
        // 项目约定：正前 = −Z；绕 +Y 正角 = 左舷 ⇒ −Z → −X
        val q = DoubleQuat.fromAxisAngle(DoubleVec3(0.0, 1.0, 0.0), PI * 0.5)
        val rotated = q.rotate(DoubleVec3(0.0, 0.0, -1.0))
        assertEquals(-1.0, rotated.x, 1e-12)
        assertEquals(0.0, rotated.y, 1e-12)
        assertEquals(0.0, rotated.z, 1e-12)
    }

    @Test
    fun `旋转角的读数是绕轴转角且处理双重覆盖`() {
        val angle = 0.7
        val q = DoubleQuat.fromAxisAngle(DoubleVec3(0.2, -1.0, 0.3), angle)
        assertEquals(angle, q.angleRadians(), 1e-12)
        val flipped = DoubleQuat(-q.x, -q.y, -q.z, -q.w)
        assertEquals(angle, flipped.angleRadians(), 1e-12)
    }

    @Test
    fun `共轭是逆旋转`() {
        val q = DoubleQuat.fromAxisAngle(DoubleVec3(0.3, 0.4, 0.5), 1.1)
        val v = DoubleVec3(1.0, -2.0, 0.5)
        val roundTrip = q.conjugate().rotate(q.rotate(v))
        assertEquals(v.x, roundTrip.x, 1e-12)
        assertEquals(v.y, roundTrip.y, 1e-12)
        assertEquals(v.z, roundTrip.z, 1e-12)
    }

    @Test
    fun `fromUnitVectors 把起始方向转到目标方向并保持长度`() {
        val from = DoubleVec3(0.7063, 0.0482, 0.7063)
        val to = DoubleVec3(-0.3, 0.8, 0.51)
        val q = DoubleQuat.fromUnitVectors(from, to)
        val rotated = q.rotate(from.normalized())
        val expected = to.normalized()
        assertEquals(expected.x, rotated.x, 1e-9)
        assertEquals(expected.y, rotated.y, 1e-9)
        assertEquals(expected.z, rotated.z, 1e-9)
    }

    @Test
    fun `反向退化取垂直轴转一百八十度`() {
        val from = DoubleVec3(0.0, 0.0, -1.0)
        val to = DoubleVec3(0.0, 0.0, 1.0)
        val q = DoubleQuat.fromUnitVectors(from, to)
        val rotated = q.rotate(from)
        assertEquals(0.0, rotated.x, 1e-9)
        assertEquals(0.0, rotated.y, 1e-9)
        assertEquals(1.0, rotated.z, 1e-9)
        assertTrue(q.isFinite())
    }

    @Test
    fun `零向量与 NaN 输入退回单位阵`() {
        assertEquals(DoubleQuat.IDENTITY, DoubleQuat.fromUnitVectors(DoubleVec3.ZERO, DoubleVec3(1.0, 0.0, 0.0)))
        assertEquals(DoubleQuat.IDENTITY, DoubleQuat.fromAxisAngle(DoubleVec3.ZERO, 1.0))
        val nan = DoubleQuat.fromAxisAngle(DoubleVec3(Double.NaN, 0.0, 0.0), 1.0)
        assertTrue(nan.isFinite())
    }

    @Test
    fun `夹角把旋转缩到上限且保持轴`() {
        val axis = DoubleVec3(0.2, 0.9, -0.4).normalized()
        val q = DoubleQuat.fromAxisAngle(axis, Math.toRadians(50.0))
        val clamped = DoubleQuat.clampedToMaxAngle(q, Math.toRadians(30.0))
        assertEquals(Math.toRadians(30.0), clamped.angleRadians(), 1e-9)
        val axisError = acos((DoubleVec3.dot(axis, clamped.axis())).coerceIn(-1.0, 1.0))
        assertEquals(0.0, axisError, 1e-7)
    }

    @Test
    fun `夹角对未超限的旋转原样返回`() {
        val q = DoubleQuat.fromAxisAngle(DoubleVec3(1.0, 0.0, 0.0), 0.2)
        val clamped = DoubleQuat.clampedToMaxAngle(q, 0.5)
        assertEquals(q.angleRadians(), clamped.angleRadians(), 1e-12)
    }

    @Test
    fun `slerp 端点与中点都在单位球上`() {
        val from = DoubleQuat.fromAxisAngle(DoubleVec3(0.0, 1.0, 0.0), 0.2)
        val to = DoubleQuat.fromAxisAngle(DoubleVec3(1.0, 0.0, 0.0), 1.2)
        assertSameRotation(from, DoubleQuat.slerp(from, to, 0.0))
        assertSameRotation(to, DoubleQuat.slerp(from, to, 1.0))
        val mid = DoubleQuat.slerp(from, to, 0.5)
        assertEquals(1.0, mid.length(), 1e-12)
    }

    /** `q` 与 `−q` 表示同一姿态：四元数点积的绝对值应接近 1。 */
    private fun assertSameRotation(expected: DoubleQuat, actual: DoubleQuat) {
        val dot = expected.x * actual.x + expected.y * actual.y + expected.z * actual.z + expected.w * actual.w
        assertEquals(1.0, abs(dot), 1e-9)
    }

    @Test
    fun `旋转保长`() {
        val q = DoubleQuat.fromAxisAngle(DoubleVec3(1.0, 2.0, 3.0), 2.0)
        val v = DoubleVec3(0.25, -0.5, 1.75)
        assertEquals(sqrt(v.lengthSquared()), q.rotate(v).length(), 1e-9)
    }
}

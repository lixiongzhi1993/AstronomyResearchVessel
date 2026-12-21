package com.spacetraveler.math

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [Vec3] 的基础运算测试。
 *
 * 重点钉住两条**契约**（其他模块依赖它们）：
 *
 * 1. 零向量与极短向量的 `normalized()` **不抛异常**，返回 [Vec3.ZERO] ——
 *    几何管线里"法线算成零"只应该画错一帧，不应该让整条扫描链路崩掉；
 * 2. 所有运算都是不可变的，原实例分量不变。
 */
class Vec3Test {

    @Test
    fun `点积与叉积符合右手系定义`() {
        assertEquals(0f, Vec3.dot(Vec3(1f, 0f, 0f), Vec3(0f, 1f, 0f)), 1e-6f)
        assertEquals(1f, Vec3.dot(Vec3.UP, Vec3.UP), 1e-6f)

        // X × Y = Z（右手系）；Stage 坐标里 +Z 是玩家身后，与 UP × FORWARD 的结果一致
        val cross = Vec3.cross(Vec3(1f, 0f, 0f), Vec3(0f, 1f, 0f))
        assertEquals(Vec3(0f, 0f, 1f), cross)
    }

    @Test
    fun `normalized 对零向量返回零向量而不是抛异常`() {
        assertEquals(Vec3.ZERO, Vec3.ZERO.normalized())
        // 极短但非零：会被判成零，避免除法放大浮点噪声得到 Inf
        assertEquals(Vec3.ZERO, Vec3(1e-9f, 0f, 0f).normalized())
    }

    @Test
    fun `normalized 得到单位长度且方向不变`() {
        val direction = Vec3(3f, 0f, -4f).normalized()

        assertEquals(1f, direction.length(), 1e-6f)
        assertEquals(0.6f, direction.x, 1e-6f)
        assertEquals(-0.8f, direction.z, 1e-6f)
    }

    @Test
    fun `运算不修改原实例`() {
        val original = Vec3(1f, 2f, 3f)

        original.plus(Vec3(1f, 1f, 1f))
        original.times(-2f)
        original.normalized()

        assertEquals(Vec3(1f, 2f, 3f), original)
    }

    @Test
    fun `distanceTo 与 length 一致`() {
        assertEquals(5f, Vec3(3f, 4f, 0f).length(), 1e-6f)
        assertEquals(5f, Vec3(0f, 0f, 0f).distanceTo(Vec3(3f, 4f, 0f)), 1e-6f)
        assertTrue(Vec3(0f, 0f, 0f).distanceTo(Vec3(0f, 0f, 0f)) < 1e-6f)
    }
}

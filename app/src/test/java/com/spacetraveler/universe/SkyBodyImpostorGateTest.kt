package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.SkyBodyImpostorGate
import com.spacetraveler.universe.SkyBodyKind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `SkyBodyImpostorGate` 的回归锁（BUG-0065 §13）。
 *
 * 门控是"跳过重建"的**唯一依据**，写错只有两种表现，都不是编译期能发现的：
 *
 * | 写错的方向 | 画面表现 |
 * | --- | --- |
 * | 阈值太宽 / 漏比字段 | 天体停在旧方位、圆盘不跟着变大，直到某次大跳 |
 * | 永远不会跳过（例如恒返回 true） | 编译通过、测试也"正常"，只是帧率没变好 —— 性能回归没人管 |
 *
 * 所以每个用例都同时断言"该跳过的确实跳过"和"该重建的确实重建"。
 */
class SkyBodyImpostorGateTest {
    private fun body(
        label: String = "地球",
        direction: Vec3 = Vec3(0f, 0f, 1f),
        halfAngleDegrees: Float = 0.01f,
        red: Float = 0.5f,
        green: Float = 0.5f,
        blue: Float = 0.5f,
        kind: SkyBodyKind = SkyBodyKind.PLANET,
        sun: Vec3? = null,
    ) = SkyBody(
        direction = direction,
        halfAngleDegrees = halfAngleDegrees,
        red = red,
        green = green,
        blue = blue,
        kind = kind,
        label = label,
        sunDirectionStage = sun,
    )

    /** 在赤道面内把方向转 [degrees] 度（用于构造"刚好低于 / 高于阈值"的两组方向）。 */
    private fun rotated(degrees: Float): Vec3 {
        val radians = Math.toRadians(degrees.toDouble())
        return Vec3(Math.sin(radians).toFloat(), 0f, Math.cos(radians).toFloat())
    }

    @Test
    fun `首帧必须重建`() {
        val gate = SkyBodyImpostorGate()
        assertTrue(gate.shouldRebuild(listOf(body().toImpostorKey()), radiusM = 9.6f))
        // 首帧之后同样的输入就应该被挡住 —— 否则门控等于不存在
        assertFalse(gate.shouldRebuild(listOf(body().toImpostorKey()), radiusM = 9.6f))
    }

    @Test
    fun `方位变化低于阈值时跳过`() {
        val gate = SkyBodyImpostorGate()
        assertTrue(gate.shouldRebuild(listOf(body(direction = rotated(0f)).toImpostorKey()), 9.6f))
        // 0.03° < 0.05°：1080p 下不到 1.5 像素
        assertFalse(gate.shouldRebuild(listOf(body(direction = rotated(0.03f)).toImpostorKey()), 9.6f))
    }

    @Test
    fun `方位变化超过阈值时重建`() {
        val gate = SkyBodyImpostorGate()
        assertTrue(gate.shouldRebuild(listOf(body(direction = rotated(0f)).toImpostorKey()), 9.6f))
        assertTrue(gate.shouldRebuild(listOf(body(direction = rotated(0.3f)).toImpostorKey()), 9.6f))
    }

    @Test
    fun `半角变化超过百分之一时重建`() {
        val gate = SkyBodyImpostorGate()
        assertTrue(gate.shouldRebuild(listOf(body(halfAngleDegrees = 10f).toImpostorKey()), 9.6f))
        // 10° → 10.05°，相对变化 0.5%，看不出来
        assertFalse(gate.shouldRebuild(listOf(body(halfAngleDegrees = 10.05f).toImpostorKey()), 9.6f))
        // 10° → 10.5°，相对变化 5%：圆盘直径差 0.1° ≈ 4 像素
        assertTrue(gate.shouldRebuild(listOf(body(halfAngleDegrees = 10.5f).toImpostorKey()), 9.6f))
    }

    @Test
    fun `颜色微调跳过明显变化重建`() {
        val gate = SkyBodyImpostorGate()
        assertTrue(gate.shouldRebuild(listOf(body(red = 0.5f).toImpostorKey()), 9.6f))
        assertFalse(gate.shouldRebuild(listOf(body(red = 0.51f).toImpostorKey()), 9.6f))
        assertTrue(gate.shouldRebuild(listOf(body(red = 0.60f).toImpostorKey()), 9.6f))
    }

    @Test
    fun `天体数量变化必须重建`() {
        val gate = SkyBodyImpostorGate()
        assertTrue(
            gate.shouldRebuild(listOf(body(label = "太阳", kind = SkyBodyKind.STAR).toImpostorKey()), 9.6f),
        )
        assertTrue(
            gate.shouldRebuild(
                listOf(
                    body(label = "太阳", kind = SkyBodyKind.STAR).toImpostorKey(),
                    body(label = "地球").toImpostorKey(),
                ),
                9.6f,
            ),
        )
    }

    @Test
    fun `天球半径变化必须重建`() {
        val gate = SkyBodyImpostorGate()
        assertTrue(gate.shouldRebuild(listOf(body().toImpostorKey()), 9.6f))
        // 半径参与顶点位置，换了半径等于整份几何变了
        assertTrue(gate.shouldRebuild(listOf(body().toImpostorKey()), 8.8f))
    }

    @Test
    fun `相位太阳方向变化超过阈值时重建`() {
        val gate = SkyBodyImpostorGate()
        // 0.5° 的行星超过相位门限（0.15°），太阳方向会进顶点色
        val lit = body(halfAngleDegrees = 0.5f, sun = rotated(0f))
        assertTrue(gate.shouldRebuild(listOf(lit.toImpostorKey()), 9.6f))
        assertFalse(
            gate.shouldRebuild(listOf(body(halfAngleDegrees = 0.5f, sun = rotated(0.03f)).toImpostorKey()), 9.6f),
        )
        assertTrue(
            gate.shouldRebuild(listOf(body(halfAngleDegrees = 0.5f, sun = rotated(0.3f)).toImpostorKey()), 9.6f),
        )
    }

    @Test
    fun `小角径行星的太阳方向不进签名`() {
        // 0.01° < PHASE_MIN_HALF_ANGLE_DEG：网格走普通四边形，太阳方向不被消费
        assertNull(body(halfAngleDegrees = 0.01f, sun = rotated(0f)).toImpostorKey().sunDirection)
        // 恒星永远没有相位
        assertNull(
            body(halfAngleDegrees = 30f, kind = SkyBodyKind.STAR, sun = rotated(0f))
                .toImpostorKey()
                .sunDirection,
        )
    }

    @Test
    fun `reset 之后下一帧必须重建`() {
        val gate = SkyBodyImpostorGate()
        assertTrue(gate.shouldRebuild(listOf(body().toImpostorKey()), 9.6f))
        assertFalse(gate.shouldRebuild(listOf(body().toImpostorKey()), 9.6f))
        gate.reset()
        assertTrue(gate.shouldRebuild(listOf(body().toImpostorKey()), 9.6f))
    }

    @Test
    fun `跳过帧计数能证明门控真的生效`() {
        val gate = SkyBodyImpostorGate()
        gate.shouldRebuild(listOf(body().toImpostorKey()), 9.6f)
        repeat(5) { gate.shouldRebuild(listOf(body().toImpostorKey()), 9.6f) }
        assertTrue("连续 5 帧应被挡住，实际=${gate.skippedFrames}", gate.skippedFrames == 5)
        // 重建一次后计数归零，日志里可以直接读"连续挡了多少帧"
        gate.shouldRebuild(listOf(body(direction = rotated(0.5f)).toImpostorKey()), 9.6f)
        assertTrue("重建后应归零，实际=${gate.skippedFrames}", gate.skippedFrames == 0)
    }
}

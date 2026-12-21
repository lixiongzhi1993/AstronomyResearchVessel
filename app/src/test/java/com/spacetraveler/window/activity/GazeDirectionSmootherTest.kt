package com.spacetraveler.window.activity

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 注视方向平滑器（`GazeDirectionSmoother`）的锁。
 *
 * ## 为什么要锁
 *
 * 这个类的输出直接决定"哪扇窗算 A 档"。它有两个容易写错的地方：
 *
 * 1. **首帧必须吸附**：从 `null` 开始做插值的话，第一帧会停在某个中间方向，
 *    判出来的档位是随机的（实测：首帧角度与真实朝向差 30° 时，窗会被判成 B 档）；
 * 2. **大 `Δ` 必须收敛**：帧卡顿后 `Δ` 变成 1 s，若 α 不做指数衰减而写成固定 0.1，
 *    方向会拖很久才追上，表现为"转过头两秒后档位才变"。
 */
class GazeDirectionSmootherTest {

    /** 首帧直接吸附：没有历史时不做插值。 */
    @Test
    fun `首帧直接吸附`() {
        val smoother = GazeDirectionSmoother()
        assertEquals(0f, angleBetweenDegrees(Vec3.FORWARD, smoother.update(Vec3.FORWARD, 0.016f)), 1e-3f)
        // 换一个全新的平滑器：同一实例的第二次输入会走平滑（那是下面几条测试的事）
        val other = GazeDirectionSmoother()
        assertEquals(0f, angleBetweenDegrees(Vec3.RIGHT, other.update(Vec3.RIGHT, 0.016f)), 1e-3f)
    }

    /**
     * 200 ms 一阶低通：一跳 90° 后，200 ms 处应走完约 63%（`1 − e⁻¹`）。
     *
     * 容差 3°：这是离散帧累加与 `exp` 精度共同带来的误差上限，不是"随便取个数"。
     */
    @Test
    fun `200毫秒走完约六成`() {
        val smoother = GazeDirectionSmoother()
        smoother.update(Vec3.FORWARD, 0f)
        var last = Vec3.FORWARD
        // 20 帧 × 10 ms = 200 ms
        repeat(20) { last = smoother.update(Vec3.RIGHT, 0.01f) }
        val progress = angleBetweenDegrees(Vec3.FORWARD, last)
        val expected = 90f * (1f - Math.exp(-1.0)).toFloat()
        assertEquals("200 ms 应走到 ${"%.1f".format(expected)}°", expected, progress, 3f)
    }

    /**
     * `Δ` 很大（帧卡顿 1 s）时直接吸附，不拖尾。
     *
     * 判据：`α = 1 − e⁻⁵ = 0.993 ≥ SNAP_ALPHA` ⇒ 直接吸附，偏差应 ≈ 0。
     */
    @Test
    fun `帧卡顿后立刻吸附`() {
        val smoother = GazeDirectionSmoother()
        smoother.update(Vec3.FORWARD, 0f)
        val after = smoother.update(Vec3.RIGHT, 1f)
        assertTrue(
            "1 s 的 Δ 应几乎完全吸附，实际偏差 ${"%.2f".format(angleBetweenDegrees(Vec3.RIGHT, after))}°",
            angleBetweenDegrees(Vec3.RIGHT, after) < 0.1f,
        )
    }

    /** 连续同向输入保持不动（不能因为每帧归一化而漂移）。 */
    @Test
    fun `同向输入保持不动`() {
        val smoother = GazeDirectionSmoother()
        val target = Vec3(0.3f, 0.5f, -0.8f)
        var last = smoother.update(target, 0f)
        repeat(60) { last = smoother.update(target, 0.016f) }
        assertEquals(0f, angleBetweenDegrees(target, last), 1e-3f)
    }

    /**
     * 一个来回的抖动被压下去：目标在 ±2° 之间每帧翻，输出摆幅必须远小于 2°。
     *
     * 2° 是头姿抖动与"窗边缘落在阈值上"的量级；输出摆幅超过它就会让内容档跟着翻。
     */
    @Test
    fun `逐帧抖动被压低`() {
        val smoother = GazeDirectionSmoother()
        smoother.update(Vec3.FORWARD, 0f)
        val jitterA = Vec3(0f, 0.0349f, -1f) // ≈ +2°
        val jitterB = Vec3(0f, -0.0349f, -1f) // ≈ −2°
        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        repeat(120) { index ->
            val out = smoother.update(if (index % 2 == 0) jitterA else jitterB, 0.016f)
            minY = minOf(minY, out.y)
            maxY = maxOf(maxY, out.y)
        }
        val targetSwing = jitterA.y - jitterB.y
        val outputSwing = maxY - minY
        assertTrue(
            "输出摆幅（$outputSwing）必须明显小于目标摆幅（$targetSwing）",
            outputSwing < targetSwing * 0.2f,
        )
    }

    /** 退化输入不污染历史：零向量 / NaN 时继续用上一帧的方向。 */
    @Test
    fun `退化输入保留上一帧方向`() {
        val smoother = GazeDirectionSmoother()
        val first = smoother.update(Vec3.RIGHT, 0f)
        val afterZero = smoother.update(Vec3(0f, 0f, 0f), 0.016f)
        assertEquals(0f, angleBetweenDegrees(first, afterZero), 1e-4f)
        val afterNan = smoother.update(Vec3(Float.NaN, 0f, 0f), 0.016f)
        assertEquals(0f, angleBetweenDegrees(first, afterNan), 1e-4f)
    }

    /** 没有历史 + 退化输入：返回 FORWARD 兜底，且是单位向量（不能返回 NaN）。 */
    @Test
    fun `没有历史时退化输入退到FORWARD`() {
        val smoother = GazeDirectionSmoother()
        val out = smoother.update(Vec3(0f, 0f, 0f), 0.016f)
        assertEquals(0f, angleBetweenDegrees(Vec3.FORWARD, out), 1e-4f)
        assertEquals(1f, out.length(), 1e-4f)
    }

    /** 输出始终是单位向量（判档里按夹角算，长度错了角度就错）。 */
    @Test
    fun `输出始终是单位向量`() {
        val smoother = GazeDirectionSmoother()
        smoother.update(Vec3(0f, 0f, -7f), 0f)
        var out = smoother.update(Vec3(5f, 0f, 0f), 0.016f)
        assertEquals(1f, out.length(), 1e-4f)
        out = smoother.update(Vec3(0f, 0.001f, 0f), 1f)
        assertEquals(1f, out.length(), 1e-4f)
    }

    /** `reset()` 后下一次直接吸附（切开关 / 重新标定用）。 */
    @Test
    fun `reset 之后首帧吸附`() {
        val smoother = GazeDirectionSmoother()
        smoother.update(Vec3.FORWARD, 0f)
        // 第二帧同一实例会走平滑（**不**吸附），这是 reset 存在的理由
        val smoothing = smoother.update(Vec3.RIGHT, 0.016f)
        assertTrue(
            "16 ms 不该走完 90°，实际 ${"%.1f".format(angleBetweenDegrees(Vec3.FORWARD, smoothing))}°",
            angleBetweenDegrees(Vec3.FORWARD, smoothing) < 20f,
        )
        smoother.reset()
        assertNull("reset 后不应还有历史", smoother.current())
        val out = smoother.update(Vec3(0f, 1f, 0f), 0.016f)
        assertEquals(0f, angleBetweenDegrees(Vec3(0f, 1f, 0f), out), 1e-3f)
    }

    /** `current()` 在收到第一个有效输入之前为 null，之后返回最后输出。 */
    @Test
    fun `current 反映最后输出`() {
        val smoother = GazeDirectionSmoother()
        assertNull(smoother.current())
        val out = smoother.update(Vec3.FORWARD, 0f)
        assertNotNull(smoother.current())
        assertEquals(0f, angleBetweenDegrees(out, smoother.current()!!), 1e-4f)
    }

    /** 两个方向的夹角（度），只用于断言。 */
    private fun angleBetweenDegrees(a: Vec3, b: Vec3): Float {
        val unitA = a.normalized()
        val unitB = b.normalized()
        val cosine = (unitA.x * unitB.x + unitA.y * unitB.y + unitA.z * unitB.z).coerceIn(-1f, 1f)
        return Math.toDegrees(kotlin.math.acos(cosine.toDouble())).toFloat()
    }
}

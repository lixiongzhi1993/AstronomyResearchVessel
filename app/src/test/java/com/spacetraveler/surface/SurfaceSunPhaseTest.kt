package com.spacetraveler.surface

import com.spacetraveler.debug.probe.surface.SurfaceSunPhase
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.SkyBodyKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

/**
 * 锁住 `sun phase` 覆盖的三条不变式：**仰角可精确指定、方位角不动、`null` 完全不碰表**。
 *
 * 为什么值得单测：这条覆盖是"贴地取证能不能看见地形"的唯一开关（BUG-0123 §16.3：
 * 默认落点在夜面，直射项恒为 0，地面只剩一层平色）。它一旦算错，画面上看到的是
 * "细节做得不好"而不是"太阳高度算错了"—— 靠人眼分辨不出来，只能靠断言。
 *
 * 这里的天顶轴取 `(0,0,−1)`：与 `T3-DIAG` 的 `太阳·地法线` 同一约定（见
 * [SurfaceSunPhase] 的 `UP_AXIS` 注释；2026-11-17 实测反例：用 +Y 会读出 −0.17）。
 */
class SurfaceSunPhaseTest {

    /** 贴地帧的当地天顶（天体坐标）。 */
    private val upAxis = Vec3(0f, 0f, -1f)

    /** 一个最小可用的天体表项：只有 `sunDirectionStage` 参与本函数。 */
    private fun body(sun: Vec3?): SkyBody = SkyBody(
        direction = Vec3(0f, 0f, -1f),
        halfAngleDegrees = 1f,
        red = 1f,
        green = 1f,
        blue = 1f,
        kind = SkyBodyKind.PLANET,
        label = "测试行星",
        sunDirectionStage = sun,
        bodyId = "测试行星",
    )

    /** 读回太阳高度角的正弦（与 `AtmosphereSky.sunUp` 同一条公式）。 */
    private fun sinElevationOf(sun: Vec3): Float = Vec3.dot(sun.normalized(), upAxis)

    @Test
    fun `null 相位原样返回同一张表`() {
        val bodies = listOf(body(Vec3(0.6f, -0.24f, 0.7f)))
        assertSame(bodies, SurfaceSunPhase.overrideSunElevation(bodies, null))
    }

    @Test
    fun `相位等于太阳高度角的正弦`() {
        val source = Vec3(0.6f, -0.24f, 0.7f)
        listOf(45.0, 14.0, 0.0, -14.0, -90.0, 90.0).forEach { phase ->
            val replaced = SurfaceSunPhase.overrideSunElevation(listOf(body(source)), phase).first()
            val sun = requireNotNull(replaced.sunDirectionStage)
            assertEquals(
                "相位 $phase° 的正弦对不上",
                sin(Math.toRadians(phase)).toFloat(),
                sinElevationOf(sun),
                1e-4f,
            )
            // 输出必须是单位向量：`太阳·地法线` 直接把点积当 sine，模长错了就整体漂
            assertEquals(1f, sun.length(), 1e-4f)
        }
    }

    @Test
    fun `方位角保持不变`() {
        // 输入的水平方位 (0.6, −0.24) 归一化后仍是同一方向
        val source = Vec3(0.6f, -0.24f, 0.7f)
        val horizontal = Vec3(source.x, source.y, 0f).normalized()
        val replaced = SurfaceSunPhase.overrideSunElevation(listOf(body(source)), 30.0).first()
        val sun = requireNotNull(replaced.sunDirectionStage)
        val newHorizontal = Vec3(sun.x, sun.y, 0f).normalized()
        assertEquals(horizontal.x, newHorizontal.x, 1e-4f)
        assertEquals(horizontal.y, newHorizontal.y, 1e-4f)
    }

    @Test
    fun `太阳几乎在天顶时用兜底方位而不是零向量`() {
        val source = Vec3(0f, 0f, -1f)
        val replaced = SurfaceSunPhase.overrideSunElevation(listOf(body(source)), 10.0).first()
        val sun = requireNotNull(replaced.sunDirectionStage)
        assertEquals(1f, sun.length(), 1e-4f)
        assertEquals(sin(Math.toRadians(10.0)).toFloat(), sinElevationOf(sun), 1e-4f)
    }

    @Test
    fun `没有太阳方向的天体原样保留`() {
        val bodies = listOf(body(null), body(Vec3(0.6f, -0.24f, 0.7f)))
        val replaced = SurfaceSunPhase.overrideSunElevation(bodies, 45.0)
        assertTrue(replaced.first().sunDirectionStage == null)
        assertEquals(bodies.first(), replaced.first())
    }

    @Test
    fun `任意经纬度落点按自己的天顶算仰角`() {
        // 撒哈拉（23°N 10°E）的子点方向，与旧常量 (0,0,−1) 相差 24.9°。
        // 回归守护：2026-11-20 实测写死 (0,0,−1) 时 `sun phase 30` 读出 −0.31（夜面）。
        val zenith = Vec3(0.160f, 0.391f, 0.907f).normalized()
        // 原太阳方向故意与天顶无关：只验证"仰角相对传入的天顶"。
        val source = Vec3(-0.5f, 0.8f, 0.1f)
        listOf(30.0, 0.0, 75.0, -20.0).forEach { phase ->
            val replaced =
                SurfaceSunPhase.overrideSunElevation(listOf(body(source)), phase, zenith).first()
            val sun = requireNotNull(replaced.sunDirectionStage)
            assertEquals(
                "相位 $phase° 相对传入天顶的正弦对不上",
                sin(Math.toRadians(phase)).toFloat(),
                Vec3.dot(sun.normalized(), zenith),
                1e-4f,
            )
            assertEquals(1f, sun.length(), 1e-4f)
        }
    }

    @Test
    fun `换天顶后方位角绕新天顶保持不变`() {
        val zenith = Vec3(0.160f, 0.391f, 0.907f).normalized()
        val source = Vec3(-0.5f, 0.8f, 0.1f)
        // 原太阳方向在"垂直于新天顶"平面上的分量方向
        val sourceHorizontal = (source - zenith * Vec3.dot(source, zenith)).normalized()
        val replaced = SurfaceSunPhase.overrideSunElevation(listOf(body(source)), 30.0, zenith).first()
        val sun = requireNotNull(replaced.sunDirectionStage)
        val newHorizontal = (sun - zenith * Vec3.dot(sun, zenith)).normalized()
        assertEquals(sourceHorizontal.x, newHorizontal.x, 1e-4f)
        assertEquals(sourceHorizontal.y, newHorizontal.y, 1e-4f)
        assertEquals(sourceHorizontal.z, newHorizontal.z, 1e-4f)
    }

    @Test
    fun `天顶是零向量时退回旧落点而不是产出零太阳`() {
        val replaced =
            SurfaceSunPhase.overrideSunElevation(
                listOf(body(Vec3(0.6f, -0.24f, 0.7f))),
                30.0,
                Vec3(0f, 0f, 0f),
            ).first()
        val sun = requireNotNull(replaced.sunDirectionStage)
        assertEquals(1f, sun.length(), 1e-4f)
        assertEquals(sin(Math.toRadians(30.0)).toFloat(), sinElevationOf(sun), 1e-4f)
    }

    /**
     * 天顶的优先级：T3 锚点 > 调试摆位点。
     *
     * 回归守护（BUG-0150 第 2 次，2026-11-24）：冷启恢复停靠态时摆位路径没跑过，
     * `landingSunZenithBody` 还是初值 `(0,0,−1)` ⇒ `sun phase 45` 实测仰角 −48.9°。
     * 这条锁住"有 T3 锚点时它必须赢"，不依赖宿主状态。
     */
    @Test
    fun `有 T3 锚点时天顶用锚点而不是摆位点`() {
        val t3Anchor = DoubleVec3(0.160, 0.391, 0.907).normalized()
        val placement = DoubleVec3(0.0, 0.0, -1.0)
        assertEquals(t3Anchor, SurfaceSunPhase.zenithOf(t3Anchor, placement))
    }

    @Test
    fun `没有 T3 锚点时天顶退回摆位点`() {
        val placement = DoubleVec3(0.0, 0.0, -1.0)
        assertEquals(placement, SurfaceSunPhase.zenithOf(null, placement))
    }
}

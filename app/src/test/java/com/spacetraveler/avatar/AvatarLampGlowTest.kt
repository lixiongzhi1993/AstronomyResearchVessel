package com.spacetraveler.avatar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [AvatarLampGlow] 的回归锁：光池几何、亮度剖面与开关映射。
 *
 * ## 为什么必须有测试
 *
 * 光池是**画面上唯一能看见的"随身光照亮地面"**（地形不走点光源）。三个数一旦写错，
 * 表现分别是：顶点数对不上 ⇒ 运行时 `replaceWithMeshModel` 每帧失败（脚下没有光）；
 * 亮度剖面写错 ⇒ 地面出现一圈亮边；开关映射写错 ⇒ "关灯了地面还亮"。
 * 这些在截图里都只是"画面怪"，指不回是哪一处，所以全部固化成纯函数断言。
 */
class AvatarLampGlowTest {

    @Test
    fun `顶点数固定为中心加环乘段`() {
        assertEquals(1 + AvatarLampGlow.RINGS * AvatarLampGlow.SEGMENTS, AvatarLampGlow.samples().size)
    }

    @Test
    fun `中心顶点最亮且偏移为零`() {
        val center = AvatarLampGlow.samples().first()
        assertEquals(0f, center.offsetXM, 0f)
        assertEquals(0f, center.offsetZM, 0f)
        assertEquals(1f, center.brightness, 1e-6f)
    }

    @Test
    fun `外圈顶点全部落在半径上且亮度为零`() {
        val samples = AvatarLampGlow.samples()
        val outerStart = 1 + (AvatarLampGlow.RINGS - 1) * AvatarLampGlow.SEGMENTS
        for (index in outerStart until samples.size) {
            val sample = samples[index]
            val radius = kotlin.math.hypot(sample.offsetXM, sample.offsetZM)
            assertEquals(AvatarLampGlow.RADIUS_M, radius, 1e-3f)
            assertEquals(0f, sample.brightness, 1e-6f)
        }
    }

    @Test
    fun `亮度随半径单调不增`() {
        var previous = Float.MAX_VALUE
        for (sample in AvatarLampGlow.samples()) {
            val radius = kotlin.math.hypot(sample.offsetXM, sample.offsetZM)
            val brightness = AvatarLampGlow.brightnessAt(radius)
            assertTrue("半径 $radius 处亮度 $brightness 比更近处还亮", brightness <= previous + 1e-6f)
            previous = brightness
        }
    }

    @Test
    fun `半径之外亮度为零`() {
        assertEquals(0f, AvatarLampGlow.brightnessAt(AvatarLampGlow.RADIUS_M), 1e-6f)
        assertEquals(0f, AvatarLampGlow.brightnessAt(AvatarLampGlow.RADIUS_M * 2f), 1e-6f)
        assertEquals(0f, AvatarLampGlow.brightnessAt(Float.NaN), 0f)
    }

    @Test
    fun `索引全部落在顶点范围内且三角形数对得上`() {
        val vertexCount = 1 + AvatarLampGlow.RINGS * AvatarLampGlow.SEGMENTS
        val indices = AvatarLampGlow.indices()
        assertEquals((AvatarLampGlow.RINGS - 1) * AvatarLampGlow.SEGMENTS * 6 + AvatarLampGlow.SEGMENTS * 3, indices.size)
        assertTrue(indices.all { it in 0 until vertexCount })
    }

    @Test
    fun `关灯时增亮为零`() {
        assertEquals(0f, AvatarLampGlow.brightnessOf(enabled = false, intensity = 800f), 0f)
        assertEquals(0f, AvatarLampGlow.brightnessOf(enabled = true, intensity = 0f), 0f)
        assertEquals(0f, AvatarLampGlow.brightnessOf(enabled = true, intensity = -10f), 0f)
    }

    @Test
    fun `默认强度给出设计增益且封顶`() {
        assertEquals(
            AvatarLampGlow.GLOW_GAIN,
            AvatarLampGlow.brightnessOf(enabled = true, intensity = AvatarLamp.DEFAULT_INTENSITY),
            1e-6f,
        )
        // 上限由 AvatarLamp.MAX_INTENSITY 夹出来（2000 lm / 800 lm = 2.5 倍）
        val capped =
            AvatarLampGlow.brightnessOf(
                enabled = true,
                intensity = AvatarLamp.MAX_INTENSITY * 4f,
            )
        assertEquals(AvatarLampGlow.GLOW_GAIN * AvatarLampGlow.MAX_INTENSITY_MULTIPLE, capped, 1e-6f)
    }

    @Test
    fun `光池颜色与随身灯同族`() {
        assertEquals(AvatarLamp.COLOR.red, AvatarLampGlow.TINT.red, 0f)
        assertEquals(AvatarLamp.COLOR.green, AvatarLampGlow.TINT.green, 0f)
        assertEquals(AvatarLamp.COLOR.blue, AvatarLampGlow.TINT.blue, 0f)
    }
}

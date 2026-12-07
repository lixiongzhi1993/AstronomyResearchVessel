package com.spacetraveler.universe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * `SkyNebula`：窗外星云的**生成口径**（纯函数）。
 *
 * 锁四件事：
 * 1. 同种子同天空（天图会重烘，星云不许换位置）；
 * 2. 不同星系不同星云（撞种子会隔着几 kpc 看到同一条云）；
 * 3. 密度 / 颜色都在合法范围，低密度处不出颜色；
 * 4. 星云只覆盖天空的**一部分**（不是整片糊住），且在等距柱面接缝处连续。
 */
class SkyNebulaTest {

    @Test
    fun `同种子永远同一天空`() {
        val seed = SkyNebula.seedOf("galaxy-alpha")
        for (u in 0..10) {
            for (v in 0..5) {
                val first = SkyNebula.linearColorAtUv(u / 10f, v / 5f, seed)
                val second = SkyNebula.linearColorAtUv(u / 10f, v / 5f, seed)
                assertEquals("红分量必须复算一致", first[0], second[0], 0f)
                assertEquals("绿分量必须复算一致", first[1], second[1], 0f)
                assertEquals("蓝分量必须复算一致", first[2], second[2], 0f)
            }
        }
    }

    @Test
    fun `不同星系星云不同`() {
        val seedA = SkyNebula.seedOf("ngc-1234")
        val seedB = SkyNebula.seedOf("ngc-1235")
        assertNotEquals("相邻编号也必须是不同种子", seedA, seedB)
        var difference = 0f
        for (u in 0..8) {
            for (v in 0..4) {
                val a = SkyNebula.linearColorAtUv(u / 8f, v / 4f, seedA)
                val b = SkyNebula.linearColorAtUv(u / 8f, v / 4f, seedB)
                difference += abs(a[0] - b[0]) + abs(a[1] - b[1]) + abs(a[2] - b[2])
            }
        }
        assertTrue("两片天必须有可观察差别（累计差=$difference）", difference > 0.05f)
    }

    @Test
    fun `密度在合法范围且不是整片天`() {
        val seed = SkyNebula.seedOf("m31")
        var covered = 0
        var samples = 0
        for (longitudeIndex in 0 until 48) {
            for (latitudeIndex in 0 until 24) {
                val longitude = longitudeIndex / 48f * 2f * Math.PI.toFloat()
                val latitude = (latitudeIndex / 23f - 0.5f) * Math.PI.toFloat()
                val cosLatitude = cos(latitude)
                val density = SkyNebula.densityAt(cosLatitude * cos(longitude), cosLatitude * sin(longitude), sin(latitude), seed)
                assertTrue("密度必须在 0..1（实际=$density）", density in 0f..1f)
                if (density > SkyNebula.DENSITY_FLOOR) covered++
                samples++
            }
        }
        val fraction = covered.toFloat() / samples
        assertTrue("星云不能铺满整片天（覆盖率=$fraction）", fraction < 0.75f)
        assertTrue("星云也不能一颗都没有（覆盖率=$fraction）", fraction > 0.02f)
    }

    @Test
    fun `低于密度下限不出颜色`() {
        val color = SkyNebula.linearColorAt(0f, 0.1f, 0.2f, 0.3f, SkyNebula.seedOf("x"))
        assertEquals(0f, color[0], 0f)
        assertEquals(0f, color[1], 0f)
        assertEquals(0f, color[2], 0f)
    }

    @Test
    fun `致密核心比稀薄外层更亮`() {
        // 三层色带的色相由 `NebulaSpectrum` 决定，这里只锁"可确定的量"：
        // 亮度必须随密度单调上升（核心是一团发光的气体，不可能比外层暗）。
        val seed = SkyNebula.seedOf("nebula-core-test")
        val halo = SkyNebula.linearColorAt(0.15f, 0.2f, 0.5f, 0.8f, seed)
        val core = SkyNebula.linearColorAt(1f, 0.2f, 0.5f, 0.8f, seed)
        assertTrue(
            "核心的总亮度必须高于外层（外层=${halo.sum()} 核心=${core.sum()}）",
            core.sum() > halo.sum() * 2f,
        )
    }

    @Test
    fun `同一密度不同方位可以偏色`() {
        // 偏色噪声存在的意义：整片天不会只有一种星云色。
        val seed = SkyNebula.seedOf("hue-bias")
        val first = SkyNebula.linearColorAt(0.8f, 1f, 0f, 0f, seed)
        val second = SkyNebula.linearColorAt(0.8f, 0f, 1f, 0f, seed)
        val firstHue = first[0] / first.sum().coerceAtLeast(1e-6f)
        val secondHue = second[0] / second.sum().coerceAtLeast(1e-6f)
        assertTrue("两个方向的红占比必须有差别（$firstHue vs $secondHue）", abs(firstHue - secondHue) > 0.02f)
    }

    @Test
    fun `等距柱面左右接缝连续`() {
        val seed = SkyNebula.seedOf("seam")
        // u = 0 与 u = 1 是**同一个方向**（经度 −π 与 +π），必须给出同一个值
        for (v in 0..4) {
            val fraction = v / 4f
            val left = SkyNebula.linearColorAtUv(0f, fraction, seed)
            val right = SkyNebula.linearColorAtUv(1f, fraction, seed)
            for (channel in 0..2) {
                assertEquals(
                    "接缝两侧必须相等（v=$fraction 通道 $channel）",
                    left[channel],
                    right[channel],
                    1e-4f,
                )
            }
        }
    }

    @Test
    fun `颜色分量不为负`() {
        val seed = SkyNebula.seedOf("non-negative")
        for (u in 0..15) {
            for (v in 0..7) {
                val color = SkyNebula.linearColorAtUv(u / 15f, v / 7f, seed)
                for (channel in 0..2) {
                    assertTrue("通道 $channel 不能为负（实际=${color[channel]}）", color[channel] >= 0f)
                }
            }
        }
    }
}

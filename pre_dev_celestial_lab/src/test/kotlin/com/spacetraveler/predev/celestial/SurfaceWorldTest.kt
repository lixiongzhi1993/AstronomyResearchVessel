package com.spacetraveler.predev.celestial

import com.spacetraveler.predev.celestial.surface.SurfaceHeightField
import com.spacetraveler.predev.celestial.surface.SurfaceParameters
import com.spacetraveler.predev.celestial.surface.SurfaceWorldRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 地表高程场与两种视图的单测：确定性、量纲、可渲染性。 */
class SurfaceWorldTest {

    /** 网格取小值：只验证逻辑与确定性，不验证画面质量。 */
    private val grid = 160

    private fun parameters(seed: Long = 7L) = SurfaceParameters(seed = seed)

    @Test
    fun `同 seed 的高程场完全一致`() {
        val first = SurfaceHeightField(parameters(), grid)
        val second = SurfaceHeightField(parameters(), grid)
        var index = 0
        while (index < 200) {
            val u = index / 200.0
            val v = ((index * 37) % 200) / 200.0
            assertEquals(first.heightAt(u, v), second.heightAt(u, v), 0.0)
            index++
        }
    }

    @Test
    fun `换 seed 会改变地形`() {
        val first = SurfaceHeightField(parameters(7L), grid)
        val second = SurfaceHeightField(parameters(8L), grid)
        var differences = 0
        for (index in 0 until 200) {
            val u = index / 200.0
            if (first.heightAt(u, 0.5) != second.heightAt(u, 0.5)) differences++
        }
        assertTrue("地形应该随 seed 变化（实际 $differences/200）", differences > 100)
    }

    @Test
    fun `高程与陆地占比落在合理区间`() {
        val field = SurfaceHeightField(parameters(), grid)
        var minimum = 1.0
        var maximum = 0.0
        for (index in 0 until 500) {
            val height = field.heightAt(index / 500.0, ((index * 13) % 500) / 500.0)
            assertTrue("高程越界：$height", height in 0.0..1.0)
            minimum = kotlin.math.min(minimum, height)
            maximum = kotlin.math.max(maximum, height)
        }
        assertTrue("高程范围太窄：$minimum–$maximum", maximum - minimum > 0.25)
        // 陆地占比给出一个宽区间：预研阶段允许 15–95%，超出说明参数把地形推平了。
        val land = field.landFraction()
        assertTrue("陆地占比异常：$land", land in 0.15..0.95)
    }

    @Test
    fun `法线朝上且归一化`() {
        val field = SurfaceHeightField(parameters(), grid)
        val normal = field.normalAt(0.5, 0.5, stepMeters = 4.0)
        assertEquals(1.0, normal.length(), 1e-6)
        assertTrue("法线应以向上为主（y=${normal.y}）", normal.y > 0.5)
    }

    @Test
    fun `俯视图与地平线图都能渲染且确定`() {
        val field = SurfaceHeightField(parameters(), grid)
        val mapFirst = SurfaceWorldRenderer.renderMap(field, 64, supersample = 1)
        val mapSecond = SurfaceWorldRenderer.renderMap(field, 64, supersample = 1)
        assertEquals(mapFirst.fingerprint(), mapSecond.fingerprint())
        assertTrue(mapFirst.metrics().meanLuminance > 0.002)

        val horizonFirst = SurfaceWorldRenderer.renderHorizon(field, 48, supersample = 1)
        val horizonSecond = SurfaceWorldRenderer.renderHorizon(field, 48, supersample = 1)
        assertEquals(horizonFirst.fingerprint(), horizonSecond.fingerprint())
        assertTrue("地平线图应该有天空（亮度不能为 0）", horizonFirst.metrics().meanLuminance > 0.002)
    }

    @Test
    fun `海平面不同会改变陆地占比`() {
        val lowSea = SurfaceHeightField(parameters().copy(seaLevelNormalized = 0.30), grid)
        val highSea = SurfaceHeightField(parameters().copy(seaLevelNormalized = 0.60), grid)
        assertTrue(
            "海平面越高，陆地越少：low=${lowSea.landFraction()} high=${highSea.landFraction()}",
            lowSea.landFraction() > highSea.landFraction(),
        )
    }

    @Test
    fun `近地面视点始终落在陆地上且确定`() {
        listOf(7L, 11L, 23L, 31L).forEach { seed ->
            val field = SurfaceHeightField(parameters(seed), grid)
            val viewpoint = SurfaceWorldRenderer.chooseLandViewpoint(field)
            val repeated = SurfaceWorldRenderer.chooseLandViewpoint(field)
            assertEquals(viewpoint, repeated)
            assertTrue(
                "seed=$seed 的视点应在海平面以上：${viewpoint.groundMeters}",
                viewpoint.groundMeters >= parameters(seed).seaLevelNormalized * SurfaceParameters.MAX_RELIEF_METERS,
            )
        }
    }

    @Test
    fun `天空色在太阳方向更亮`() {
        val field = SurfaceHeightField(parameters(), grid)
        // 用同一场景渲染两次：一次太阳在地平线附近（默认），一次太阳在脚下（几乎全黑）。
        val withSun = SurfaceWorldRenderer.renderHorizon(field, 48, supersample = 1)
        val nightField = SurfaceHeightField(parameters().copy(sunElevationDegrees = -30.0), grid)
        val withoutSun = SurfaceWorldRenderer.renderHorizon(nightField, 48, supersample = 1)
        assertNotEquals(withSun.fingerprint(), withoutSun.fingerprint())
        assertTrue(
            "太阳落下后画面应更暗：${withoutSun.metrics().meanLuminance} vs ${withSun.metrics().meanLuminance}",
            withoutSun.metrics().meanLuminance < withSun.metrics().meanLuminance,
        )
    }
}

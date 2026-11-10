package com.spacetraveler.predev.sky.flight

import com.spacetraveler.predev.sky.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

/**
 * 世界空间星场的单测。
 *
 * 锁住的四条不变量（任何一条破了，观感就会退化成"贴图墙"或"星空跳变"）：
 * 1. 同 seed / 同 epoch / 同网格 → 同一颗星（回访不会变成另一片天）；
 * 2. 密度随离盘高度与银心距单调衰减（飞出银河时星自然变稀，不需要脚本淡出）；
 * 3. 星点都在视程内（不会凭空出现在相机身后几万光年处）；
 * 4. epoch +1 让整片星重新生成（闪光换天的对照能力）。
 */
class StarParticleFieldTest {

    /** 太阳附近的薄盘 + 厚盘总和应接近 1.1，而不是被夹到上限。 */
    @Test
    fun `太阳附近密度接近薄盘加厚盘`() {
        val field = StarParticleField(seed = 7L)
        val density = field.densityFactor(Vec3(StarParticleField.SOL_RADIUS_LIGHT_YEARS, 0.0, 0.0))
        assertTrue("太阳附近密度应略高于 1：$density", density > 1.0)
        assertTrue("太阳附近密度不应触顶：$density", density < 1.25)
    }

    /** 银心方向密度更高（核球 + 薄盘），但被上限夹住，避免每格星数爆炸。 */
    @Test
    fun `银心方向密度被上限夹住`() {
        val field = StarParticleField(seed = 7L)
        val center = field.densityFactor(Vec3.ZERO)
        assertEquals(StarParticleField.MAX_DENSITY_FACTOR, center, 1e-9)
    }

    /** 离盘越高越稀：从 z=0 抬到 z=6,000 ly，密度必须下降一个量级以上。 */
    @Test
    fun `离盘越高密度越低`() {
        val field = StarParticleField(seed = 7L)
        val radius = StarParticleField.SOL_RADIUS_LIGHT_YEARS
        val onPlane = field.densityFactor(Vec3(radius, 0.0, 0.0))
        val highAbove = field.densityFactor(Vec3(radius, 6_000.0, 0.0))
        assertTrue("盘面上应远高于高空：$onPlane vs $highAbove", onPlane > highAbove * 10.0)
    }

    /** 飞出银河后不是"啪一下全黑"，而是先降到很低的晕密度。 */
    @Test
    fun `银河外的密度很低但非负`() {
        val field = StarParticleField(seed = 7L)
        val outside = field.densityFactor(Vec3(120_000.0, 0.0, 0.0))
        assertTrue("银河外应明显变稀：$outside", outside < 0.05)
        assertTrue("密度不应为负：$outside", outside >= 0.0)
    }

    /** 同参数两次生成必须逐项一致：这是"同 seed 可复现"的底层保证。 */
    @Test
    fun `同 seed 同 epoch 生成同一片星`() {
        val camera = FlightCamera(Vec3(26_000.0, 0.0, 0.0), 0.0, 0.0, 0.0)
        val first = StarParticleField(seed = 7L).starsAround(camera, radiusLightYears = 200.0)
        val second = StarParticleField(seed = 7L).starsAround(camera, radiusLightYears = 200.0)
        assertTrue("视程内应该有星", first.isNotEmpty())
        assertEquals(first.size, second.size)
        first.indices.forEach { index ->
            assertEquals(first[index].worldPositionLightYears, second[index].worldPositionLightYears)
            assertEquals(first[index].luminosity, second[index].luminosity, 0.0)
            assertEquals(first[index].temperatureRoll, second[index].temperatureRoll, 0.0)
        }
    }

    /** 换 epoch 等价于换星表：位置应大面积不同（闪光换天的对照项）。 */
    @Test
    fun `换 epoch 后星点位置改变`() {
        val camera = FlightCamera(Vec3(26_000.0, 0.0, 0.0), 0.0, 0.0, 0.0)
        val first = StarParticleField(seed = 7L, epoch = 0).starsAround(camera, 200.0)
        val second = StarParticleField(seed = 7L, epoch = 1).starsAround(camera, 200.0)
        val firstPositions = first.take(64).map { it.worldPositionLightYears }
        val secondPositions = second.take(64).map { it.worldPositionLightYears }
        assertNotEquals(firstPositions, secondPositions)
    }

    /** 所有星点到相机的距离不超过视程 + 两个格子对角（星点在格内可以偏出格心）。 */
    @Test
    fun `星点不会超出视程太多`() {
        val camera = FlightCamera(Vec3(26_000.0, 0.0, 0.0), 0.0, 0.0, 0.0)
        val radius = 150.0
        val field = StarParticleField(seed = 7L)
        val limit = radius + 3.0 * field.cellSizeLightYears
        field.starsAround(camera, radius).forEach { star ->
            val offset = star.worldPositionLightYears - camera.positionLightYears
            assertTrue("星点超出视程：${sqrt(offset.dot(offset))} > $limit", sqrt(offset.dot(offset)) <= limit)
        }
    }

    /** 银河外的可见星数应远少于盘内：这是"天空自然变空"的直接证据。 */
    @Test
    fun `飞出银河后可见星数明显减少`() {
        val inside = StarParticleField(seed = 7L).starsAround(
            FlightCamera(Vec3(26_000.0, 0.0, 0.0), 0.0, 0.0, 0.0),
            radiusLightYears = 300.0,
        )
        val outside = StarParticleField(seed = 7L).starsAround(
            FlightCamera(Vec3(150_000.0, 0.0, 0.0), 0.0, 0.0, 0.0),
            radiusLightYears = 300.0,
        )
        assertTrue("盘内应有大量星：${inside.size}", inside.size > 1_000)
        assertTrue("银河外应明显变稀：${outside.size} vs ${inside.size}", outside.size < inside.size / 10)
    }

    /** 星点亮度分两类：少数亮星（>4）撑层次，多数暗星不把天空刷灰。 */
    @Test
    fun `亮星占比是少数`() {
        val camera = FlightCamera(Vec3(26_000.0, 0.0, 0.0), 0.0, 0.0, 0.0)
        val stars = StarParticleField(seed = 7L).starsAround(camera, 300.0)
        val brightCount = stars.count { it.luminosity > 4.0 }
        val ratio = brightCount.toDouble() / stars.size
        assertTrue("亮星应存在：$brightCount", brightCount > 0)
        assertTrue("亮星不应超过一成：$ratio", ratio < 0.10)
    }
}

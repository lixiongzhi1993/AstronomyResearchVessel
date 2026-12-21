package com.spacetraveler.galaxy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 点云契约的回归锁。
 *
 * 断言的都不是"好不好看"，而是**后续阶段依赖的性质**：
 * 同种子可复算（否则贴片与模型对不上）、点数受控（否则建网格超预算）、
 * 坐标量纲正确（否则在窗里会大一千倍或小一千倍）。
 */
class GalaxyCloudTest {

    /** 测试用的配方：银河系形态，固定种子。 */
    private fun parameters(seed: Long) = GalaxyParameters.milkyWay(seed)

    @Test
    fun `同种子同点云逐位相同`() {
        val first = GalaxyCloudBuilder.build(parameters(42L), starCount = 1200)
        val second = GalaxyCloudBuilder.build(parameters(42L), starCount = 1200)
        assertEquals("同种子的点云必须逐位一致", first.stars, second.stars)
        assertEquals("同种子的尘埃也必须一致", first.dust, second.dust)
    }

    @Test
    fun `换种子换点云`() {
        val first = GalaxyCloudBuilder.build(parameters(42L), starCount = 1200)
        val second = GalaxyCloudBuilder.build(parameters(43L), starCount = 1200)
        assertNotEquals(first.stars, second.stars)
    }

    @Test
    fun `点数等于请求值且按光度降序`() {
        val cloud = GalaxyCloudBuilder.build(parameters(7L), starCount = 2000)
        assertEquals(2000, cloud.stars.size)
        val fluxes = cloud.stars.map { it.flux }
        assertEquals("点云必须按光度降序，截断才留得下有结构的那些", fluxes.sortedDescending(), fluxes)
    }

    @Test
    fun `请求零点数得到空云`() {
        val cloud = GalaxyCloudBuilder.build(parameters(7L), starCount = 0)
        assertTrue(cloud.stars.isEmpty())
        assertTrue(cloud.dust.isEmpty())
    }

    @Test
    fun `坐标量纲是 kpc 且落在盘内`() {
        val cloud = GalaxyCloudBuilder.build(parameters(11L), starCount = 3000)
        val diskRadius = cloud.diskRadiusKpc
        // 银河系盘半径在 9–17.5 kpc 之间（GalaxyFactory 的随机区间），先锁量纲再锁分布。
        assertTrue("盘半径应在 kpc 量级：$diskRadius", diskRadius in 5.0..25.0)
        for (star in cloud.stars) {
            assertTrue(
                "星点应在盘半径 2 倍内（实际 %.2f / %.2f kpc）".format(star.diskRadiusKpc(), diskRadius),
                star.diskRadiusKpc() <= diskRadius * 2.0,
            )
            assertTrue(
                "盘面高度不应超过盘半径的一半（实际 %.3f kpc）".format(star.yKpc),
                abs(star.yKpc) <= diskRadius * 0.5,
            )
            assertTrue("光度必须为正（实际 ${star.flux}）", star.flux > 0.0)
            assertTrue(
                "颜色分量不得为 NaN/负（实际 ${star.red}, ${star.green}, ${star.blue}）",
                star.red >= 0.0 && star.green >= 0.0 && star.blue >= 0.0,
            )
        }
    }

    @Test
    fun `尘埃团块的不透明度在 0 到 1 之间`() {
        val cloud = GalaxyCloudBuilder.build(parameters(11L), starCount = 2000)
        assertTrue("默认配比下必须有尘埃", cloud.dust.isNotEmpty())
        for (block in cloud.dust) {
            assertTrue("不透明度须在 [0,1)：${block.opacity}", block.opacity in 0.0..1.0)
            assertTrue("尘埃半径必须为正：${block.radiusKpc}", block.radiusKpc > 0.0)
        }
    }
}

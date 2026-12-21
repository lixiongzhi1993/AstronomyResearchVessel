package com.spacetraveler.galaxy

import com.spacetraveler.universe.adapter.createGalaxyDiskQuadMeshModel
import com.spacetraveler.universe.adapter.createGalaxyModelMeshModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 星系底盘搬 GPU 这一步的**纯函数锁**（ADR-0022 §2.1）。
 *
 * 这里锁四件事，都是"设备上看不出来但一定会错"的：
 *
 * 1. 同一份配方必须给同一份着色器参数（否则同 id 两个星系长得不一样）；
 * 2. 坏配方（盘半径 0 / NaN）不许产出 NaN —— 着色器没有兜底分支，NaN 就是整屏黑；
 * 3. `psfOnly` 图集只有一块、UV 合法（底盘搬走之后星点只靠它）；
 * 4. `includeDiskPlate = false` 时**真的没有**底盘四边形，
 *    否则会多画一块采样 PSF 的方片盖在盘面上。
 */
class GalaxyDiskPropertiesTest {

    /** 测试用配方：银河系形态、固定种子（与其它星系测试同一个入口）。 */
    private fun parameters(seed: Long = 42L) = GalaxyParameters.milkyWay(seed)

    /** 盘面倾角：与 `GalaxyModelBake.AXIS_RATIO` 同一个值。 */
    private val axisRatio = 0.55

    @Test
    fun `同一份配方给同一份参数`() {
        val first = galaxyDiskPropertiesOf(parameters(7L), axisRatio)
        val second = galaxyDiskPropertiesOf(parameters(7L), axisRatio)
        assertEquals("同 id 必须给同一份着色器参数", first, second)
    }

    @Test
    fun `换种子只改相位与结构`() {
        val a = galaxyDiskPropertiesOf(parameters(7L), axisRatio)
        val b = galaxyDiskPropertiesOf(parameters(8L), axisRatio)
        assertNotEquals("相邻种子必须画出不同的盘", a.seedOffset, b.seedOffset)
        assertTrue("种子相位必须落在 [0,1)", a.seedOffset >= 0f && a.seedOffset < 1f)
    }

    @Test
    fun `所有参数都是有限值`() {
        val properties = galaxyDiskPropertiesOf(parameters(11L), axisRatio)
        val values = listOf(
            properties.axisRatio,
            properties.diskScaleNorm,
            properties.bulgeNorm,
            properties.barLengthNorm,
            properties.barWidthNorm,
            properties.barAngleDeg,
            properties.armCount,
            properties.armPitchDeg,
            properties.armStartNorm,
            properties.armWidthNorm,
            properties.armBoost,
            properties.dustStrength,
            properties.seedOffset,
        )
        values.forEach { value ->
            assertTrue("参数出现 NaN/Inf：$values", value.isFinite())
        }
    }

    @Test
    fun `盘半径为 0 不产生 NaN`() {
        // `GalaxyParameters` 自己会拒绝盘半径 0（构造期 require），所以这条防线只能
        // 直接测归一化函数 —— 它才是着色器读到的那个数。
        val ratio = normalizedLengthRatio(lengthKpc = 2.6, radiusKpc = 0.0, fallback = 0.16f)
        assertEquals("盘半径为 0 必须退回兜底值", 0.16f, ratio, 1e-6f)
        assertTrue(ratio.isFinite())
        val nanRatio = normalizedLengthRatio(lengthKpc = Double.NaN, radiusKpc = 16.0, fallback = 0.2f)
        assertEquals("NaN 长度必须退回兜底值", 0.2f, nanRatio, 1e-6f)
        assertEquals("超长必须夹到 1.5", 1.5f, normalizedLengthRatio(999.0, 16.0, 0.1f), 1e-6f)
    }

    @Test
    fun `轴比与旋臂参数被夹在可画范围`() {
        // 配方本身已经限制了取值范围（armCount ≤ 8 等），这里锁的是**第二道防线**：
        // 万一星表或以后的新结构给了边界外的数，着色器仍拿到可画的数。
        val properties = galaxyDiskPropertiesOf(
            parameters(5L).copy(armCount = 8, armPitchDegrees = 2.0, armBoost = 8.0, dustGain = 3.0),
            axisRatio = 0.0,
        )
        assertTrue("轴比下限 0.05", properties.axisRatio >= 0.05f)
        assertTrue("旋臂条数必须 ≤ 8", properties.armCount <= 8f)
        assertTrue("螺距角不能为 0（那是圆环）", properties.armPitchDeg >= 2f)
        assertTrue("臂对比度必须 ≤ 8", properties.armBoost <= 8f)
        assertTrue("尘埃强度必须 ≤ 3", properties.dustStrength <= 3f)
    }

    @Test
    fun `种子相位的散列把相邻种子分得很开`() {
        val offsets = (1L..8L).map { seedOffsetOf(it) }
        val distinct = offsets.map { (it * 1_000_000f).toInt() }.toSet()
        assertEquals("相邻种子的相位必须各不相同", offsets.size, distinct.size)
        assertTrue("相位必须在 [0,1)", offsets.all { it >= 0f && it < 1f })
        // 相邻种子的相位差不能是"转了 0.000006 圈"这种量级（那等于同一个盘）
        assertTrue("相邻种子相位差太小：$offsets", abs(offsets[1] - offsets[0]) > 0.01f)
    }

    @Test
    fun `只有星点的图集是单块且 UV 合法`() {
        val atlas = GalaxyModelAtlas.psfOnly(psfSizePixels = 8)
        assertEquals("psfOnly 图集必须是正方形单块", 8, atlas.widthPx)
        assertEquals(8, atlas.heightPx)
        assertEquals("像素数必须等于宽 × 高", 8 * 8, atlas.argb.size)
        assertTrue("星点 UV 必须落在 [0,1]", atlas.starUv.u0 > 0f && atlas.starUv.u1 < 1f)
        assertTrue("星点 UV 必须向内缩", atlas.starUv.u1 - atlas.starUv.u0 < 1f)
        assertEquals("底盘 UV 必须是零面积（不该被画）", 0f, atlas.diskUv.u1 - atlas.diskUv.u0, 1e-6f)
    }

    @Test
    fun `不画底盘时网格里只有星点`() {
        val cloud = GalaxyCloudBuilder.build(parameters(9L), starCount = 40)
        val model = createGalaxyModelMeshModel(
            cloud = cloud,
            atlas = GalaxyModelAtlas.psfOnly(psfSizePixels = 8),
            diskRadiusM = 3f,
            axisRatio = axisRatio,
            includeDiskPlate = false,
        )
        assertEquals("底盘搬走后顶点只能是星点", cloud.stars.size * 4, model.positions.size)
        assertEquals(cloud.stars.size * 6, model.triangleIndices.size)
    }

    @Test
    fun `着色器底盘的单位四边形在正负半边`() {
        val quad = createGalaxyDiskQuadMeshModel()
        assertEquals(4, quad.positions.size)
        assertEquals(6, quad.triangleIndices.size)
        quad.positions.forEach { corner ->
            assertTrue("单位四边形必须 ±0.5：$corner", abs(corner.x) <= 0.5f + 1e-6f)
            assertTrue(abs(corner.y) <= 0.5f + 1e-6f)
            assertEquals("盘面必须在 z = 0", 0f, corner.z, 1e-6f)
        }
        assertEquals("UV 数必须与顶点数一致", 4, quad.uv0?.size ?: -1)
    }
}

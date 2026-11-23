package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.math.MutableVec3
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * `TerrainHeightField` 的**标量重载**与向量重载必须给出同一个数 —— 事实锁。
 *
 * ## 为什么必须锁
 *
 * 曲线带（T2）的逐纹素取色走标量重载（`x, y, z` 三个 `Double`，热循环不建对象），
 * 球面代理（T1）与网格仍走 `DoubleVec3` 重载。两条路径算的是同一片地形：
 * 一旦标量版把某一步写错（极点换参考轴、差分方向、归一化阈值），
 * 换带的那一帧地表会**整片跳色或跳光照**，而且不会抛异常。
 *
 * 所以这里对同一批方向要求**逐位相同**（误差 0.0），不是"差不多"。
 */
class TerrainScalarOverloadTest {

    /** 与 [TerrainHeightField.normalAt] 相同的采样足迹（米）——它用的就是几何足迹。 */
    private val normalSampleTexelM = TerrainHeightField.GEOMETRY_FOOTPRINT_M

    /** 参照地球（半径、振幅都取真实的换算结果）。 */
    private val earth = BodyScale.fromRadiusEarth(1.0, 1.0, hasAtmosphere = true, seed = 991L)

    /** 高度场：与运行时同一条构造路径。 */
    private val field = TerrainHeightField.forBody(earth)

    /** 采样方向：普通点、赤道、极点附近（换参考轴的分支必须走到）。 */
    private val directions =
        listOf(
            DoubleVec3(0.31, -0.72, 0.62).normalized(),
            DoubleVec3(1.0, 0.0, 0.0),
            DoubleVec3(0.0, 0.9999, 0.0141).normalized(),
            DoubleVec3(-0.45, 0.88, -0.15).normalized(),
        )

    /** 全高度：标量版与向量版逐位相同。 */
    @Test
    fun `全高度标量与向量逐位相同`() {
        for (direction in directions) {
            assertEquals(
                "heightM($direction)",
                field.heightM(direction),
                field.heightM(direction.x, direction.y, direction.z),
                0.0,
            )
        }
    }

    /** 带限高度：标量版与向量版逐位相同（含"细节权重为 0"与"权重为 1"两端）。 */
    @Test
    fun `带限高度标量与向量逐位相同`() {
        for (direction in directions) {
            for (texelGroundM in listOf(0.5, 12.5, 1_250.0, 12_500.0)) {
                assertEquals(
                    "heightForTexelM($direction, texel=${texelGroundM}m)",
                    field.heightForTexelM(direction, texelGroundM),
                    field.heightForTexelM(direction.x, direction.y, direction.z, texelGroundM),
                    0.0,
                )
            }
        }
    }

    /** 法线：零分配版本的三个分量与向量版本逐位相同（极点分支也要走到）。 */
    @Test
    fun `法线零分配版本与向量版逐位相同`() {
        val out = MutableVec3()
        for (direction in directions) {
            val expected = field.normalAt(direction, earth.radiusM)
            field.normalAtInto(direction.x, direction.y, direction.z, earth.radiusM, out, normalSampleTexelM)
            assertEquals("normalAt.x($direction)", expected.x, out.x, 0.0)
            assertEquals("normalAt.y($direction)", expected.y, out.y, 0.0)
            assertEquals("normalAt.z($direction)", expected.z, out.z, 0.0)
        }
    }

    /** 零向量输入：两个版本都必须给出零向量而不是 NaN（极点 / 退化采样）。 */
    @Test
    fun `零向量输入不给 NaN`() {
        val out = MutableVec3()
        field.normalAtInto(0.0, 0.0, 0.0, earth.radiusM, out, normalSampleTexelM)
        assertEquals(0.0, out.x, 0.0)
        assertEquals(0.0, out.y, 0.0)
        assertEquals(0.0, out.z, 0.0)
    }
}




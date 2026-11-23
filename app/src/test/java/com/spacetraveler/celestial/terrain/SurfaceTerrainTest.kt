package com.spacetraveler.celestial.terrain

import com.spacetraveler.math.DoubleVec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * [SurfaceTerrain] 的行为锁（ADR-0021 阶段 E：地表几何公式迁入）。
 *
 * ## 这些用例守的是什么
 *
 * 子项目的 15 段频带表是按实测校准过的（海陆比 29%、亚米级坡度 ≤ 12°、LOD 淡出口径），
 * 迁入父项目时**公式与数值都不许改**。所以这里断言的是**分布性质**而不是具体数值：
 * 一旦有人"顺手调一下振幅"或改掉归一化，这些性质会立刻失败。
 */
class SurfaceTerrainTest {

    /** 采样点：Fibonacci 球面，确定性、近似等面积。 */
    private fun sphereDirections(count: Int): List<DoubleVec3> {
        val goldenAngle = Math.PI * (3.0 - sqrt(5.0))
        return (0 until count).map { index ->
            val y = 1.0 - 2.0 * (index + 0.5) / count
            val radius = sqrt((1.0 - y * y).coerceAtLeast(0.0))
            val theta = goldenAngle * index
            DoubleVec3(radius * Math.cos(theta), y, radius * Math.sin(theta))
        }
    }

    @Test
    fun `同一方向同一足迹两次调用完全相等`() {
        val terrain = SurfaceTerrain(seed = 77L)
        sphereDirections(64).forEach { direction ->
            assertEquals(
                terrain.heightMeters(direction, 30_000.0),
                terrain.heightMeters(direction, 30_000.0),
                0.0,
            )
            assertEquals(terrain.moisture(direction, 500.0), terrain.moisture(direction, 500.0), 0.0)
        }
    }

    @Test
    fun `不同种子给出不同地形`() {
        val first = SurfaceTerrain(seed = 1L)
        val second = SurfaceTerrain(seed = 2L)
        val differences = sphereDirections(64).count { direction ->
            abs(first.heightMeters(direction, 30_000.0) - second.heightMeters(direction, 30_000.0)) > 1e-9
        }
        assertTrue("两个种子的地形应当几乎处处不同，实际相同 $differences/64", differences > 60)
    }

    @Test
    fun `标量版与向量版逐点一致`() {
        val terrain = SurfaceTerrain(seed = 4242L)
        sphereDirections(32).forEach { direction ->
            assertEquals(
                terrain.heightMeters(direction, 2_000.0),
                terrain.heightMeters(direction.x, direction.y, direction.z, 2_000.0),
                0.0,
            )
            assertEquals(
                terrain.moisture(direction, 2_000.0),
                terrain.moisture(direction.x, direction.y, direction.z, 2_000.0),
                0.0,
            )
        }
    }

    @Test
    fun `高程有界`() {
        val terrain = SurfaceTerrain(seed = 9L)
        // 各频带独立、互不相关：总高程的极端值按 3σ 估计上界。
        val bound = 3.0 * SurfaceTerrain.reliefSigmaMeters + SurfaceTerrain.seaLevelMeters
        sphereDirections(512).forEach { direction ->
            val height = terrain.heightMeters(direction, 1.0)
            assertTrue("高程 $height m 超出 3σ 上界 $bound m", abs(height) <= bound)
        }
    }

    @Test
    fun `海陆比接近地球的 29 百分比`() {
        val terrain = SurfaceTerrain(seed = 2026L)
        // seaLevelMeters 是"零点下方 0.55σ"，高斯分布下陆地占比应约 29%。
        // 允许 ±10 个百分点：这是有限采样 + 单种子偏差的常识范围，不是精确校准。
        val land = terrain.landFraction()
        assertTrue("陆地占比 $land 偏离 0.29 太远", land in 0.19..0.39)
    }

    @Test
    fun `亚米级频带的典型坡度不超过 12 度`() {
        // BUG-0004（碎晶石坡）的结构性锁：0.035–1.8 m 四段的振幅是按 ≈12° 填的。
        val steepest = SurfaceTerrain.maxTypicalSlopeDegrees(2.0)
        assertTrue("亚米级典型坡度 $steepest° 超过 12°", steepest <= 12.5)
    }

    @Test
    fun `LOD 只淡出细节，不改变大尺度起伏`() {
        val terrain = SurfaceTerrain(seed = 555L)
        val directions = sphereDirections(128)

        fun spread(footprintMeters: Double): Double {
            val values = directions.map { terrain.heightMeters(it, footprintMeters) }
            val mean = values.average()
            return sqrt(values.sumOf { (it - mean) * (it - mean) } / values.size)
        }

        val coarse = spread(30_000.0)
        val fine = spread(3.0)
        // 大陆带（2,800 km / 1,600 m 振幅）在两个足迹下都保留，总起伏应同一量级。
        assertTrue("大尺度起伏量级异常：coarse=$coarse fine=$fine", coarse > 3_000.0 && abs(coarse - fine) < coarse * 0.1)
        // 3 m 足迹会补出 60 m / 20 m / 5.5 m 等细带，至少某些点必须与 30 km 足迹不同。
        val differing = directions.count { abs(terrain.heightMeters(it, 3.0) - terrain.heightMeters(it, 30_000.0)) > 1.0 }
        assertTrue("米级足迹应补出细节，实际只有 $differing/128 个点不同", differing > 100)
    }

    @Test
    fun `湿度落在 0 到 1 且随方向变化`() {
        val terrain = SurfaceTerrain(seed = 31337L)
        val values = sphereDirections(128).map { terrain.moisture(it, 500.0) }
        values.forEach { assertTrue("湿度 $it 越界", it in 0.0..1.0) }
        assertTrue("湿度应当有空间变化，实际跨度 ${values.max() - values.min()}", values.max() - values.min() > 0.15)
    }

    @Test
    fun `频带权重在波长远大于足迹时为 1 远小于足迹时为 0`() {
        assertEquals(1.0, SurfaceTerrain.bandWeightFor(1_000.0, 10.0), 0.0)
        assertEquals(0.0, SurfaceTerrain.bandWeightFor(1.0, 10_000.0), 0.0)
    }
}

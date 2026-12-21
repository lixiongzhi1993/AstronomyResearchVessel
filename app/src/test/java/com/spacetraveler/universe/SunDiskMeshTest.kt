package com.spacetraveler.universe

import com.spacetraveler.celestial.photometry.SunAngularSize
import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.adapter.BODY_HALO_SCALE
import com.spacetraveler.universe.adapter.SUN_DISK_DISC_RING_SHARES
import com.spacetraveler.universe.adapter.SUN_DISK_GLOW_RING_SHARES
import com.spacetraveler.universe.adapter.SUN_DISK_SECTOR_COUNT
import com.spacetraveler.universe.adapter.createSunDiskMeshModel
import kotlin.math.hypot
import kotlin.math.tan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 地面太阳盘网格（[createSunDiskMeshModel]）的形状自检。
 *
 * ## 为什么要有这组测试
 *
 * BUG-0216：T3 太阳盘"参数全对、实体可见、一个像素都没有"。根因是平台行为 ——
 * 绑了基色贴图的实体整批不画（同一现象在云团粒子层上有整张 A/B 表）。修法是把
 * 圆面 / 亮边 / 外发光改成**顶点色**，于是"这条曲线到底对不对"从"看截图"变成可断言：
 *
 * | 断言 | 防的是什么 |
 * | --- | --- |
 * | 圆面边界（`share = 1`）落在 `tan(半角) × 半径` 上 | 太阳的角径与 [SunAngularSize] 脱钩（BUG-0168 复发） |
 * | 四边形边界顶点强度 = 0 | 出现硬边方块（诊断版就是一块 34×20 px 的实心亮块） |
 * | 圆心强度 = 1、圆面边界 ≥ 0.25 | 太阳缩成"中心一点亮"的针尖 |
 * | 环半径单调递增、最大不超过 `BODY_HALO_SCALE` | 发光环越界 / 四边形被裁 |
 * | 所有法线 = −方向 | 与天体圆面 / 星点同一约定（材质关剔除，法线只作可用性） |
 */
class SunDiskMeshTest {

    /** 测试用方向：与 BUG-0216 取证机位同一个 ENU 方向（不是轴对齐，能暴露基选择错误）。 */
    private val direction = Vec3(-0.832f, 0.240f, 0.500f).normalized()

    private val halfAngleDeg = 0.266f
    private val radiusM = 9.75f

    private val model =
        createSunDiskMeshModel(
            direction = direction,
            halfAngleDeg = halfAngleDeg,
            radiusM = radiusM,
            red = 1f,
            green = 1f,
            blue = 1f,
        )

    private val ringCount = SUN_DISK_DISC_RING_SHARES.size + SUN_DISK_GLOW_RING_SHARES.size

    /** 非空视图：平台 `MeshModel` 的数组字段可空，测试里一路 `!!` 太吵。 */
    private val positions = requireNotNull(model.positions) { "太阳盘网格没有顶点" }
    private val normals = requireNotNull(model.normals) { "太阳盘网格没有法线" }
    private val colors = requireNotNull(model.colors) { "太阳盘网格没有顶点色" }
    private val indices = requireNotNull(model.triangleIndices) { "太阳盘网格没有索引" }

    /** 圆面半径（米）：物理角半径 = `tan(半角) × 球半径`。 */
    private val discRadiusM =
        (tan(Math.toRadians(halfAngleDeg.toDouble())) * radiusM).toFloat()

    @Test
    fun `顶点与索引数量符合环数`() {
        val expected = 1 + SUN_DISK_SECTOR_COUNT * ringCount
        assertEquals(expected, positions.size)
        assertEquals(expected, normals.size)
        assertEquals(expected, colors.size)
        // 圆心扇（24 个三角形）+ 每两条相邻环之间 24 格 × 2 三角形
        assertEquals(
            SUN_DISK_SECTOR_COUNT * (1 + 2 * (ringCount - 1)) * 3,
            indices.size,
        )
        assertTrue(
            "索引越界：${indices.max()} ≥ ${positions.size}",
            indices.all { it in 0 until positions.size },
        )
    }

    @Test
    fun `圆面边界落在物理角半径上`() {
        // 圆面最后一圈是 share = 1.0，距离应为 discRadiusM
        val lastDiscRing = SUN_DISK_DISC_RING_SHARES.last()
        assertEquals(1f, lastDiscRing, 0f)
        val center = positions.first()
        val ringStart = 1 + (SUN_DISK_DISC_RING_SHARES.size - 1) * SUN_DISK_SECTOR_COUNT
        val vertex = positions[ringStart]
        val distance = distance(center, vertex)
        assertEquals(discRadiusM, distance, discRadiusM * 1e-3f)
    }

    @Test
    fun `四边形边界强度归零`() {
        // 最后一个顶点属于最外环（share = BODY_HALO_SCALE ⇒ 归一化半径 1）
        val outermost = colors.last()
        assertEquals(0f, outermost.red, 1e-4f)
        assertEquals(0f, outermost.green, 1e-4f)
        assertEquals(0f, outermost.blue, 1e-4f)
    }

    @Test
    fun `圆心满亮且圆面边缘仍是实心亮度`() {
        assertEquals(1f, colors.first().red, 0.02f)
        // 圆面边界 = 归一化半径 1/2.6，与天体圆面同一点：≥ 0.25（不能是点状光斑）
        val discEdgeVertex = colors[1 + (SUN_DISK_DISC_RING_SHARES.size - 1) * SUN_DISK_SECTOR_COUNT]
        assertTrue(
            "圆面边界强度过低（太阳会缩成针尖）：${discEdgeVertex.red}",
            discEdgeVertex.red >= 0.25f,
        )
    }

    @Test
    fun `半径从圆心向外单调递增且不超过四边形边界`() {
        val center = positions.first()
        var previousM = 0f
        for (ring in 0 until ringCount) {
            val start = 1 + ring * SUN_DISK_SECTOR_COUNT
            val distance = distance(center, positions[start])
            assertTrue(
                "第 $ring 环半径没有变大：$previousM -> $distance",
                distance > previousM,
            )
            previousM = distance
        }
        assertEquals(discRadiusM * BODY_HALO_SCALE, previousM, discRadiusM * 2e-3f)
    }

    @Test
    fun `所有顶点都在同一切平面上且法线朝球心`() {
        val center = positions.first()
        val normal = normals.first()
        assertEquals(-direction.x, normal.x, 1e-4f)
        assertEquals(-direction.y, normal.y, 1e-4f)
        assertEquals(-direction.z, normal.z, 1e-4f)
        positions.forEach { position ->
            // 切平面：偏移量 · 方向 = 0
            val offset =
                (position.x - center.x) * direction.x +
                    (position.y - center.y) * direction.y +
                    (position.z - center.z) * direction.z
            assertEquals(0f, offset, radiusM * 1e-4f)
        }
        normals.forEach {
            assertEquals(normal.x, it.x, 0f)
            assertEquals(normal.y, it.y, 0f)
            assertEquals(normal.z, it.z, 0f)
        }
    }

    /** 两个 `Vector3` 的距离（SDK 类型没有距离函数，测试里自己算）。 */
    private fun distance(a: com.pico.spatial.core.math.Vector3, b: com.pico.spatial.core.math.Vector3): Float =
        hypot(hypot(a.x - b.x, a.y - b.y), a.z - b.z)
}

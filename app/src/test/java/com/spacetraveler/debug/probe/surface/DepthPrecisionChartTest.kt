package com.spacetraveler.debug.probe.surface

import com.spacetraveler.debug.probe.surface.DepthPrecisionModel.DepthChartCell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.tan

/**
 * 「深度精度图卡」的几何回归锁。
 *
 * ## 为什么这一层必须单测
 *
 * 探针的**结论**只能从截图上读（格心是蓝还是红），所以几何一旦错了，读出来的就已经是错结论。
 * 而且错误形态都很安静：
 *
 * | 错误 | 症状（看起来像什么） |
 * | --- | --- |
 * | 远块与近块的距离差不是 `separation` | 三格全红（看起来像"平台不支持深度"） |
 * | 顶点顺序变成先近后远 | 三格全蓝（看起来像"深度完全没问题"）——**反方向误判，最危险** |
 * | 近块没缩到 0.88 | 格心全蓝（近块盖满，远块永远看不见） |
 * | 三格列间距 < 格宽 | 相邻两格叠在一起，分不出是哪一格红的 |
 * | 包围盒按"某一块的距离"给 | 视锥把整件剔除，画面什么都没有（读成"没画出来"） |
 */
class DepthPrecisionChartTest {

    /** 测试用的距离（米）：取产品阶梯里的 1 km 档，数字好核。 */
    private val distanceM = 1_000.0

    /** 测试用的半角（度）：与探针基准值一致。 */
    private val halfAngleDeg = DepthPrecisionModel.CELL_HALF_ANGLE_DEG

    /** 近平面假设（米）：算"一个深度单位是多少米"用的，与 ADR-0003 的地面段口径一致。 */
    private val NEAR_PLANE_M = 0.1

    /** 远平面假设（米）：40 km 那一档的最坏情况。 */
    private val FAR_PLANE_M = 40_000.0

    private fun cells() = DepthPrecisionModel.chartCellsFor(distanceM, halfAngleDeg)

    private fun model(halfAngle: Double = halfAngleDeg) =
        createDepthChartMeshModel(cells(), halfAngle)

    @Test
    fun `每格两块四边形_顶点与索引数量正确`() {
        val model = model()
        val cells = cells()
        // 每格 2 块四边形 + 末尾 1 块抬头锚点（锚点不出像素，但必须存在，见 NEAR_ANCHOR_DISTANCE_M）
        val quads = cells.size * 2 + 1
        assertEquals("每格 2 块四边形 + 1 块锚点，每块 4 顶点", quads * 4, model.positions.size)
        assertEquals("每格 2 块四边形 + 1 块锚点，每块 6 索引", quads * 6, model.triangleIndices.size)
        assertEquals(model.positions.size, model.colors?.size)
        assertEquals(model.positions.size, model.normals?.size)
    }

    @Test
    fun `末尾带一块近处锚点`() {
        // 为什么必须锁住这一条：整件网格的顶点全在 ~10.24 km 之外时平台**整件不画**
        // （2026-11-17 实测），那会让 10.7 km / 40 km 两档读成"没画出来"。
        val model = model()
        val anchorBase = model.positions.size - 4
        for (vertex in 0 until 4) {
            assertEquals(
                "锚点顶点必须落在 −${DepthPrecisionModel.NEAR_ANCHOR_DISTANCE_M} m",
                -DepthPrecisionModel.NEAR_ANCHOR_DISTANCE_M,
                model.positions[anchorBase + vertex].z.toDouble(),
                1e-6,
            )
        }
        val colors = model.colors ?: error("模型没有顶点色")
        for (vertex in 0 until 4) {
            assertEquals("锚点必须是黑（不出像素）", COLOR_ANCHOR, colors[anchorBase + vertex])
        }
        // 锚点在最近的一格之前：反了就不是"近处证据"
        assertTrue(
            "锚点必须比所有格子都近",
            -model.positions[anchorBase].z.toDouble() < cells().minOf { it.distanceM },
        )
    }

    @Test
    fun `锚点比格子更远时拒绝建件`() {
        assertTrue(
            "锚点距离 ≥ 最近一格的 1 km 时必须被拒（它就不再是近处证据）",
            runCatching {
                createDepthChartMeshModel(cells(), halfAngleDeg, anchorDistanceM = 2_000.0)
            }.exceptionOrNull() is IllegalArgumentException,
        )
    }

    @Test
    fun `远块在距离平面上_近块在其前方一个间隔`() {
        val model = model()
        cells().forEachIndexed { index, cell ->
            val farBase = index * 8
            val nearBase = farBase + 4
            for (vertex in 0 until 4) {
                assertEquals(
                    "第 $index 格远块的 z 必须是 −距离",
                    -cell.distanceM,
                    model.positions[farBase + vertex].z.toDouble(),
                    1e-3,
                )
                assertEquals(
                    "第 $index 格近块的 z 必须是 −(距离 − 间隔)",
                    -(cell.distanceM - cell.separationM),
                    model.positions[nearBase + vertex].z.toDouble(),
                    1e-3,
                )
            }
        }
    }

    @Test
    fun `远块写在近块之前`() {
        // 判据的方向就靠这个顺序：深度相等时后写的近块被丢弃，格心才会变红。
        // 顺序反了就会出现"三格全蓝"这种反向误判，比没测更糟。
        val model = model()
        cells().forEachIndexed { index, cell ->
            val farZ = model.positions[index * 8].z
            val nearZ = model.positions[index * 8 + 4].z
            assertTrue(
                "第 $index 格的远块必须写在近块之前（远 z=$farZ，近 z=$nearZ）",
                farZ < nearZ,
            )
        }
    }

    @Test
    fun `远块纯红_近块纯蓝`() {
        val model = model()
        val colors = model.colors ?: error("模型没有顶点色")
        cells().forEachIndexed { index, _ ->
            for (vertex in 0 until 4) {
                assertEquals("第 $index 格远块必须是红", COLOR_FAR, colors[index * 8 + vertex])
                assertEquals("第 $index 格近块必须是蓝", COLOR_NEAR, colors[index * 8 + 4 + vertex])
            }
        }
    }

    @Test
    fun `近块缩到 0_88_露出一圈红边`() {
        val model = model()
        val nearScale = DepthPrecisionModel.NEAR_QUAD_SCALE
        cells().forEachIndexed { index, cell ->
            val farBase = index * 8
            val nearBase = farBase + 4
            val farHalf = (model.positions[farBase + 1].x - model.positions[farBase].x) * 0.5
            val nearHalf = (model.positions[nearBase + 1].x - model.positions[nearBase].x) * 0.5
            val farDistance = cell.distanceM
            val nearDistance = cell.distanceM - cell.separationM
            // 角大小之比必须是 0.88（尺寸按各自距离算，所以不能直接用世界尺寸比）
            val farAngle = farHalf / farDistance
            val nearAngle = nearHalf / nearDistance
            assertEquals(
                "第 $index 格近块的角大小必须是远块的 ${nearScale}（实测 ${nearAngle / farAngle}）",
                nearScale,
                (nearAngle / farAngle).toDouble(),
                1e-6,
            )
        }
    }

    @Test
    fun `三格的角大小完全相同`() {
        val model = model()
        val expected = tan(Math.toRadians(halfAngleDeg))
        cells().forEachIndexed { index, _ ->
            val farBase = index * 8
            val halfSize = (model.positions[farBase + 1].x - model.positions[farBase].x) * 0.5
            val z = -model.positions[farBase].z
            assertEquals(
                "第 $index 格的角大小必须等于 tan(半角)",
                expected,
                (halfSize / z).toDouble(),
                1e-6,
            )
        }
    }

    @Test
    fun `格心横向偏移落在各自的偏航角上`() {
        val model = model()
        cells().forEachIndexed { index, cell ->
            val farBase = index * 8
            val centerX =
                (0 until 4).map { model.positions[farBase + it].x.toDouble() }.average()
            val expected = cell.distanceM * tan(Math.toRadians(cell.yawDeg))
            assertEquals(
                "第 $index 格的横向中心必须在 ${cell.yawDeg}° 上",
                expected,
                centerX,
                abs(expected) * 1e-4 + 1e-3,
            )
        }
    }

    @Test
    fun `判据反向时蓝块退到红块后方一成距离`() {
        // 这是深度测试本身的对照：蓝块在后 ⇒ 深度测试真在跑时它必被红块挡掉（格心红）。
        // 仍是蓝就说明深度测试没生效 —— 那时正常摆法的蓝读数全部作废。
        //
        // 后退量必须是"任何深度编码都分得开"的量级（距离的 10%），**不能**用列间隔：
        // 40 km 档上 10 m 的后退量会被 24 位定点深度量化到同一个值，判据就失效了。
        val model = createDepthChartMeshModel(cells(), halfAngleDeg, nearBehind = true)
        cells().forEachIndexed { index, cell ->
            val farZ = model.positions[index * 8].z
            val behindZ = model.positions[index * 8 + 4].z
            val offset = cell.distanceM * DepthPrecisionModel.BEHIND_OFFSET_SHARE
            assertEquals("第 $index 格红块仍在 −距离", -cell.distanceM, farZ.toDouble(), 1e-3)
            assertEquals(
                "第 $index 格蓝块必须退到 −(距离 + 距离×一成)",
                -(cell.distanceM + offset),
                behindZ.toDouble(),
                1e-3,
            )
            assertTrue("蓝块必须在红块后面（远），实测 红 $farZ 蓝 $behindZ", behindZ < farZ)
            assertTrue(
                "后退量 ${offset}m 必须比 24 位定点在 ${cell.distanceM}m 的量化步长还大，否则判据量不出来",
                offset > DepthPrecisionModel.fixedPointDepthResolutionM(
                    cell.distanceM + offset,
                    NEAR_PLANE_M,
                    FAR_PLANE_M,
                ),
            )
        }
    }

    @Test
    fun `对照模式不要求列间隔小于距离`() {
        // 房间那层对照会用到很近的距离（几米），而列间隔最大是 10 m ——
        // 正常摆法下这个组合无意义（近块会跑到眼睛后面），但对照模式用的是距离的份额，
        // 列间隔根本不参与，所以不能被它挡住不建件。
        val near = DepthPrecisionModel.chartCellsFor(2.0, 1.6)
        val model = createDepthChartMeshModel(near, 1.6, nearBehind = true)
        assertEquals("三格 × 两块 × 4 顶点 + 1 个锚点", near.size * 8 + 4, model.positions.size)
    }

    @Test
    fun `包围盒覆盖全部顶点且伸到锚点所在处`() {
        val model = model()
        val box = depthChartBoundingBox(model)
        model.positions.forEach { position ->
            assertTrue("x 越界：${position.x}", position.x in box.min.x..box.max.x)
            assertTrue("y 越界：${position.y}", position.y in box.min.y..box.max.y)
            assertTrue("z 越界：${position.z}", position.z in box.min.z..box.max.z)
        }
        // 盒子的近端必须到锚点（1 m），远端必须到远块（−距离）：两端都不到就是"整件被剔掉"的形态
        assertTrue(
            "包围盒近端必须伸到锚点（要 ≥ −1 m，实测 ${box.max.z}）",
            box.max.z >= -DepthPrecisionModel.NEAR_ANCHOR_DISTANCE_M.toFloat() - 1e-3f,
        )
        assertTrue("包围盒远端必须到远块（要 ≤ −$distanceM，实测 ${box.min.z}）", box.min.z <= -distanceM.toFloat())
        // 横向必须覆盖最外那格：偏航偏移 + 半边长
        val outerHalf = (distanceM * tan(Math.toRadians(DepthPrecisionModel.COLUMN_STEP_DEG))).toFloat() +
            (distanceM * tan(Math.toRadians(halfAngleDeg))).toFloat()
        assertTrue("包围盒 x 半幅必须覆盖最外一格（要 ${outerHalf}，实测 ${box.halfExtent.x}）", box.halfExtent.x >= outerHalf)
    }

    @Test
    fun `四十公里档的包围盒也覆盖全部顶点`() {
        val far = DepthPrecisionModel.chartCellsFor(40_000.0, halfAngleDeg)
        val model = createDepthChartMeshModel(far, halfAngleDeg)
        val box = depthChartBoundingBox(model)
        model.positions.forEach { position ->
            assertTrue("x 越界：${position.x}", position.x in box.min.x..box.max.x)
            assertTrue("y 越界：${position.y}", position.y in box.min.y..box.max.y)
            assertTrue("z 越界：${position.z}", position.z in box.min.z..box.max.z)
        }
        assertTrue(
            "40 km 档的包围盒也必须伸到锚点（实测近端 ${box.max.z}）",
            box.max.z >= -DepthPrecisionModel.NEAR_ANCHOR_DISTANCE_M.toFloat() - 1e-3f,
        )
        // 40 km 档的横向偏移是百米量级：包围盒若按 1 km 档的尺寸给，视锥会把整件剔掉
        assertTrue("40 km 档的 x 半幅必须到百米量级（实测 ${box.halfExtent.x}）", box.halfExtent.x >= 1_000f)
    }

    @Test
    fun `同输入逐位相同`() {
        val first = model()
        val second = model()
        assertEquals(first.positions, second.positions)
        assertEquals(first.triangleIndices, second.triangleIndices)
        assertEquals(first.colors, second.colors)
    }

    @Test
    fun `间隔为 0 允许建立共面对照`() {
        // 0 不是"退化"而是**判据**：两块完全共面时，
        // `LESS` 会让后画的近块被丢弃（格心红），`LEQUAL` 会让后画的赢（格心蓝）。
        // 这是区分"深度精度高 + LESS"与"深度很粗 + LEQUAL"的唯一办法 ——
        // 两者都能解释"近块在前时格心是蓝的"，必须用共面这一档把它们分开。
        val base = DepthChartCell(0, 0, 1_000.0, 1.0, 0.0, 0.0)
        val model = createDepthChartMeshModel(listOf(base.copy(separationM = 0.0)), halfAngleDeg)
        val farZ = model.positions[0].z
        // 每块 4 个顶点：远块 0..3、近块 4..7、末尾锚点 8..11
        val nearZ = model.positions[4].z
        assertEquals("共面时两块必须同一个 z", farZ, nearZ, 0f)
    }

    @Test
    fun `间隔为负或超过距离时拒绝建件`() {
        val base = DepthChartCell(0, 0, 1_000.0, 1.0, 0.0, 0.0)
        assertTrue(
            "间隔为负必须抛 IllegalArgumentException",
            runCatching { createDepthChartMeshModel(listOf(base.copy(separationM = -1.0)), halfAngleDeg) }
                .exceptionOrNull() is IllegalArgumentException,
        )
        assertTrue(
            "间隔大于距离必须抛 IllegalArgumentException",
            runCatching { createDepthChartMeshModel(listOf(base.copy(separationM = 2_000.0)), halfAngleDeg) }
                .exceptionOrNull() is IllegalArgumentException,
        )
    }

    @Test
    fun `覆盖间隔时三格同值`() {
        val cells = DepthPrecisionModel.chartCellsFor(distanceM, halfAngleDeg, separationOverrideM = 0.05)
        assertEquals("三格都要用覆盖值", listOf(0.05, 0.05, 0.05), cells.map { it.separationM })
        assertTrue(
            "负的覆盖间隔必须被拒",
            runCatching { DepthPrecisionModel.chartCellsFor(distanceM, halfAngleDeg, separationOverrideM = -0.1) }
                .exceptionOrNull() is IllegalArgumentException,
        )
    }

    @Test
    fun `半角非正或空表时拒绝建件`() {
        assertTrue(
            "空表必须抛 IllegalArgumentException",
            runCatching { createDepthChartMeshModel(emptyList(), halfAngleDeg) }
                .exceptionOrNull() is IllegalArgumentException,
        )
        assertTrue(
            "半角为 0 必须抛 IllegalArgumentException",
            runCatching { createDepthChartMeshModel(cells(), 0.0) }
                .exceptionOrNull() is IllegalArgumentException,
        )
    }

    @Test
    fun `近块缩放越界时拒绝`() {
        assertFalse(
            "缩放 1.0 等于没有红边，必须被拒",
            runCatching { createDepthChartMeshModel(cells(), halfAngleDeg, nearScale = 1.0) }
                .exceptionOrNull() == null,
        )
        assertFalse(
            "缩放 0 等于近块消失，必须被拒",
            runCatching { createDepthChartMeshModel(cells(), halfAngleDeg, nearScale = 0.0) }
                .exceptionOrNull() == null,
        )
    }
}

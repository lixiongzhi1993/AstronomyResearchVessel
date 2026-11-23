package com.spacetraveler.debug.probe.surface

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V3 深度探针的算术锁。
 *
 * ## 为什么这些数字必须钉死
 *
 * 三种深度编码在 40 km 处的分辨率相差 **五个数量级**（954 m vs 2 mm）。
 * 如果公式写错一位，算出来的"预期"会与实测对不上，而实测只有"闪 / 不闪"这种弱信号 ——
 * 于是探针的结论就会变成"看起来还行"。所以先把公式算出来的数字锁住：
 * 实测与它们对得上，才知道平台用的是哪一种编码。
 */
class DepthPrecisionModelTest {

    private val nearM = 0.1

    /** 观察距离：地面段最坏的一档（40 km）。 */
    private val farM = 40_000.0

    /**
     * 相机远平面：60 km。
     *
     * 必须**严格大于**观察距离：① 产品里 40 km 是视距而不是远平面；
     * ② `reversedZFloatDepthResolutionM` 在 `distance == far` 时深度值为 0 会被拒绝。
     * 定点 / 普通 float 在 60 km 远平面下算出的数字与 40 km 远平面相差 0.3%，不影响判据。
     */
    private val farPlaneM = 60_000.0

    // ---------------- float32 顶点精度 ----------------

    @Test
    fun `float32 在 40 km 的步长是 3_9 mm`() {
        assertEquals(0.00390625, DepthPrecisionModel.float32UlpMeters(40_000.0), 1e-12)
        assertEquals(3.9, DepthPrecisionModel.float32UlpMeters(40_000.0) * 1000.0, 0.05)
    }

    @Test
    fun `float32 在 6_371 km 的步长是 0_5 m`() {
        assertEquals(0.5, DepthPrecisionModel.float32UlpMeters(6_371_000.0), 1e-9)
    }

    @Test
    fun `float32 在 4 km 的步长是亚毫米`() {
        val ulp = DepthPrecisionModel.float32UlpMeters(4_000.0)
        assertTrue("4 km 处应 < 1 mm，实际 $ulp m", ulp < 0.001)
    }

    @Test
    fun `零与非有限值不炸`() {
        assertEquals(0.0, DepthPrecisionModel.float32UlpMeters(0.0), 0.0)
        assertEquals(0.0, DepthPrecisionModel.float32UlpMeters(Double.NaN), 0.0)
    }

    // ---------------- 三种编码的分辨率 ----------------

    @Test
    fun `24 位定点在 40 km 处约 954 m`() {
        val resolution = DepthPrecisionModel.fixedPointDepthResolutionM(farM, nearM, farPlaneM, bits = 24)
        assertEquals(954.0, resolution, 5.0)
    }

    @Test
    fun `24 位定点在 1 km 处约 0_6 m`() {
        val resolution = DepthPrecisionModel.fixedPointDepthResolutionM(1_000.0, nearM, farPlaneM, bits = 24)
        assertEquals(0.596, resolution, 0.01)
    }

    @Test
    fun `定点分辨率随距离平方增长`() {
        val near = DepthPrecisionModel.fixedPointDepthResolutionM(10_000.0, nearM, farPlaneM)
        val far = DepthPrecisionModel.fixedPointDepthResolutionM(20_000.0, nearM, farPlaneM)
        assertEquals("距离翻倍分辨率应 ×4", 4.0, far / near, 1e-9)
    }

    @Test
    fun `普通 float32 Z 与 24 位定点同量级`() {
        val fixed = DepthPrecisionModel.fixedPointDepthResolutionM(farM, nearM, farPlaneM, bits = 24)
        val normal = DepthPrecisionModel.normalizedFloatDepthResolutionM(farM, nearM, farPlaneM)
        assertEquals(fixed, normal, 1e-6)
    }

    @Test
    fun `reversed Z 在 40 km 处是毫米级`() {
        val resolution = DepthPrecisionModel.reversedZFloatDepthResolutionM(farM, nearM, farPlaneM)
        assertTrue("reversed-Z 应 < 0_01 m，实际 $resolution m", resolution < 0.01)
        assertTrue("reversed-Z 应 > 0（不能算出负数）", resolution > 0.0)
    }

    @Test
    fun `reversed Z 比定点好五个数量级`() {
        val fixed = DepthPrecisionModel.fixedPointDepthResolutionM(farM, nearM, farPlaneM)
        val reversed = DepthPrecisionModel.reversedZFloatDepthResolutionM(farM, nearM, farPlaneM)
        val orders = kotlin.math.log10(fixed / reversed)
        // 40 km 视距 / 60 km 远平面下实测 6.02 个数量级（≈954 m vs 0.9 mm）；放宽到 5–7 只为容忍参数微调
        assertTrue("两者应差 5–7 个数量级，实际 $orders", orders in 5.0..7.0)
    }

    @Test
    fun `非法参数被拒绝`() {
        assertTrue(
            runCatching { DepthPrecisionModel.fixedPointDepthResolutionM(0.0, nearM, farPlaneM) }
                .exceptionOrNull() is IllegalArgumentException,
        )
        assertTrue(
            runCatching { DepthPrecisionModel.fixedPointDepthResolutionM(1.0, 0.5, 0.1) }
                .exceptionOrNull() is IllegalArgumentException,
        )
    }

    @Test
    fun `要多少位定点深度才够 40 km 分辨 1 m`() {
        val bits = DepthPrecisionModel.requiredFixedDepthBits(farM, 1.0, nearM, farPlaneM)
        // 24 位只到 954 m，要 1 m 需要再多约 10 位
        assertTrue("应需要 30 位以上，实际 $bits", bits >= 30)
        // 反查：用这个位数算出来的分辨率必须 < 1 m
        val resolution = DepthPrecisionModel.fixedPointDepthResolutionM(farM, nearM, farPlaneM, bits)
        assertTrue("按 $bits 位算应 < 1 m，实际 $resolution m", resolution < 1.0)
    }

    @Test
    fun `地面段深度比是 4e5`() {
        assertEquals(4.0e5, DepthPrecisionModel.depthRatio(nearM, farM), 1.0)
    }

    // ---------------- 图卡 ----------------

    @Test
    fun `图卡是 4 行 3 列共 12 格`() {
        assertEquals(12, DepthPrecisionModel.CHART_CELLS.size)
        assertEquals(4, DepthPrecisionModel.ROW_DISTANCE_M.size)
        assertEquals(3, DepthPrecisionModel.COLUMN_SEPARATION_M.size)
    }

    @Test
    fun `每格的远近档组合唯一`() {
        val combos = DepthPrecisionModel.CHART_CELLS.map { it.distanceM to it.separationM }
        assertEquals(combos.size, combos.toSet().size)
    }

    @Test
    fun `行距离递增_列间隔递增`() {
        val distances = DepthPrecisionModel.ROW_DISTANCE_M.toList()
        assertEquals(distances.sorted(), distances)
        val separations = DepthPrecisionModel.COLUMN_SEPARATION_M.toList()
        assertEquals(separations.sorted(), separations)
    }

    @Test
    fun `同一列的格子角向偏航相同_同一行的俯仰相同`() {
        for (cell in DepthPrecisionModel.CHART_CELLS) {
            assertEquals(
                "列 ${cell.columnIndex} 的偏航必须一致",
                DepthPrecisionModel.CHART_CELLS.first { it.columnIndex == cell.columnIndex }.yawDeg,
                cell.yawDeg,
                1e-12,
            )
            assertEquals(
                "行 ${cell.rowIndex} 的俯仰必须一致",
                DepthPrecisionModel.CHART_CELLS.first { it.rowIndex == cell.rowIndex }.pitchDeg,
                cell.pitchDeg,
                1e-12,
            )
        }
    }

    @Test
    fun `格子角大小相同_世界尺寸按距离等比`() {
        val nearCell = DepthPrecisionModel.CHART_CELLS.first { it.distanceM == 1_000.0 && it.separationM == 1.0 }
        val farCell = DepthPrecisionModel.CHART_CELLS.first { it.distanceM == 40_000.0 && it.separationM == 1.0 }
        assertEquals(40.0, DepthPrecisionModel.cellHalfSizeM(farCell) / DepthPrecisionModel.cellHalfSizeM(nearCell), 1e-9)
    }

    @Test
    fun `四十公里处 1 m 间隔在 reversed Z 下可分辨_在定点下不可分辨`() {
        val cell = DepthPrecisionModel.CHART_CELLS.first {
            it.distanceM == 40_000.0 && it.separationM == 1.0
        }
        val fixed = DepthPrecisionModel.fixedPointDepthResolutionM(farM, nearM, farPlaneM)
        val reversed = DepthPrecisionModel.reversedZFloatDepthResolutionM(farM, nearM, farPlaneM)
        assertFalse("定点下 40 km 不可能分辨 1 m", DepthPrecisionModel.canResolve(cell, fixed))
        assertTrue("reversed-Z 下 40 km 应能分辨 1 m", DepthPrecisionModel.canResolve(cell, reversed))
    }

    @Test
    fun `一公里处 10 cm 间隔在定点下不可分_10 m 可分`() {
        val cell = DepthPrecisionModel.CHART_CELLS.first {
            it.distanceM == 1_000.0 && it.separationM == 0.1
        }
        val fixedAt1km = DepthPrecisionModel.fixedPointDepthResolutionM(1_000.0, nearM, farPlaneM)
        // 24 位定点在 1 km 是 0.6 m；判据要 4 倍余量（0.025 m）⇒ 10 cm 不可分
        assertFalse("0.6 m 分辨率下 10 cm 不可分", DepthPrecisionModel.canResolve(cell, fixedAt1km))
        // 10 m 间隔的 4 倍余量是 2.5 m > 0.6 m ⇒ 可分
        assertTrue(
            "0.6 m 分辨率下 10 m 应可分",
            DepthPrecisionModel.canResolve(cell.copy(separationM = 10.0), fixedAt1km),
        )
    }

    @Test
    fun `日志表格覆盖四档距离`() {
        val table = DepthPrecisionModel.resolutionTable(nearM, farPlaneM)
        assertEquals(4, table.size)
        assertTrue("表格必须带 reversedZ 这一列", table.all { it.contains("reversedZ") })
    }

    // ---------------- 近距离细档（毫米级） ----------------

    @Test
    fun `一米量子出现在二十九米附近`() {
        // n = 0.05 m 是 V3 实测拟合出的有效近平面下限（KB 06 §4.0.6）
        val distance = DepthPrecisionModel.distanceForDepthResolutionM(1e-3, 0.05, farPlaneM)
        assertEquals("1 mm 量子对应 29.0 m（收到 $distance）", 28.96, distance, 0.2)
    }

    @Test
    fun `反解与正算互为逆运算`() {
        for (target in doubleArrayOf(28e-6, 1e-3, 1e-2, 1.0, 100.0)) {
            val distance = DepthPrecisionModel.distanceForDepthResolutionM(target, 0.05, farPlaneM)
            val back = DepthPrecisionModel.fixedPointDepthResolutionM(distance, 0.05, farPlaneM)
            assertEquals("量子 $target 反解后正算不一致", target, back, target * 1e-9)
        }
    }

    @Test
    fun `毫米级档必须落在三十到五十米之间`() {
        // n 取实测区间的两端：公式给出的"1 mm 距离"必须落在这个窗口里
        val withSmallNear = DepthPrecisionModel.distanceForDepthResolutionM(1e-3, 0.05, farPlaneM)
        val withLargeNear = DepthPrecisionModel.distanceForDepthResolutionM(1e-3, 0.14, farPlaneM)
        assertTrue("近平面 0.05 m 时应在 29 m（收到 $withSmallNear）", withSmallNear in 25.0..32.0)
        assertTrue("近平面 0.14 m 时应在 48 m（收到 $withLargeNear）", withLargeNear in 40.0..55.0)
    }

    @Test
    fun `十米档的量子比一毫米细一个量级`() {
        // 公式给 0.119 mm（8.4 倍余量），实测 28 µm（35 倍余量）—— 断言取两者都满足的下限
        val quantum = DepthPrecisionModel.fixedPointDepthResolutionM(10.0, 0.05, farPlaneM)
        assertTrue("10 m 档量子应至少比 1 mm 细 8 倍（收到 $quantum）", quantum * 8.0 < 1e-3)
    }

    @Test
    fun `图卡描述包含行列与角大小`() {
        val text = DepthPrecisionModel.describeChart()
        assertTrue(text.contains("12"))
        assertTrue("描述里必须带上基准半角（收到 $text）", text.contains("1.6"))
    }

    @Test
    fun `一屏三格按列间距分开_俯仰为零且互不重叠`() {
        val cells = DepthPrecisionModel.chartCellsFor(4_650.0)
        assertEquals("一屏必须正好三格", 3, cells.size)
        assertEquals("列顺序必须与间隔表一致", DepthPrecisionModel.COLUMN_SEPARATION_M.toList(), cells.map { it.separationM })
        assertTrue("同一屏的距离必须一致", cells.all { it.distanceM == 4_650.0 })
        assertTrue("同一屏必须同高（俯仰 0）", cells.all { it.pitchDeg == 0.0 })
        assertEquals("中间那格必须居中", 0.0, cells[1].yawDeg, 1e-12)
        assertEquals("左右两格必须对称", -cells[0].yawDeg, cells[2].yawDeg, 1e-12)
        val gapDeg = cells[2].yawDeg - cells[0].yawDeg - 2.0 * DepthPrecisionModel.CELL_HALF_ANGLE_DEG
        assertTrue("相邻两格之间必须留出正值间隙（实测 $gapDeg°）", gapDeg > 0.0)
    }

    @Test
    fun `一屏三格落在设计半幅内`() {
        val cells = DepthPrecisionModel.chartCellsFor(10_700.0)
        val reach = cells.maxOf { kotlin.math.abs(it.yawDeg) } + DepthPrecisionModel.CELL_HALF_ANGLE_DEG
        assertEquals(
            "最外一格的横向半幅必须正好等于设计半幅",
            DepthPrecisionModel.DESIGN_HALF_SPAN_DEG,
            reach,
            1e-12,
        )
        assertTrue("设计半幅必须小于窗孔半角 9°（否则格子会被窗框切掉）", reach < 9.0)
    }

    @Test
    fun `列间距不大于两倍半角时拒绝`() {
        val failure = runCatching {
            DepthPrecisionModel.chartCellsFor(1_000.0, halfAngleDeg = 2.0, columnStepDeg = 3.0)
        }.exceptionOrNull()
        assertTrue("列间距小于格宽必须抛 IllegalArgumentException", failure is IllegalArgumentException)
    }
}

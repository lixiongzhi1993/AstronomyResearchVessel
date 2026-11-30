package com.spacetraveler.surface.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/**
 * [CloudLayerSpec] / [CloudProfile] 的纯函数锁（`SURF-13` 判据 C0）。
 *
 * 这些数值不是"调参调出来的"：它们逐项对应 tellux 的参数表
 * （`design/tellux-visual-alignment.md` §1.1）。**改数值必须同时改这张表**，
 * 否则单测与设计文档会各说各话。
 */
class CloudProfileTest {

    // ---- 层参数 ----

    @Test
    fun `三层高度与厚度与 tellux 参数表一致`() {
        val layers = CloudLayerSpec.DEFAULT_LAYERS
        assertEquals(3, layers.size)
        assertEquals(1500.0, layers[0].bottomAltitudeM, 1e-9)
        assertEquals(900.0, layers[0].thicknessM, 1e-9)
        assertEquals(3200.0, layers[1].bottomAltitudeM, 1e-9)
        assertEquals(1600.0, layers[1].thicknessM, 1e-9)
        assertEquals(7500.0, layers[2].bottomAltitudeM, 1e-9)
        assertEquals(500.0, layers[2].thicknessM, 1e-9)
    }

    @Test
    fun `低云与中云的层带不得重叠`() {
        // 2026-11-29：旧值 LOW 750–1400、MID 1000–2200 重叠 400 m，两层被读成"一层糊"。
        // 判据用**含起伏余量**的区间：起伏按各层自己的厚度算（见 `CloudProfile.columnBounds`），
        // 最大顶 = 名义顶 + 厚度 × 顶起伏系数，最小底 = 名义底 − 厚度 × 底起伏系数。
        val lowTop =
            CloudLayerSpec.LOW.topAltitudeM + CloudLayerSpec.LOW.thicknessM * CloudProfile.TOP_WOBBLE_FRACTION
        val midBottom =
            CloudLayerSpec.MID.bottomAltitudeM - CloudLayerSpec.MID.thicknessM * CloudProfile.BASE_WOBBLE_FRACTION
        assertTrue("低云顶（含起伏 $lowTop m）必须低于中云底（含起伏 $midBottom m）", lowTop < midBottom)
        val midTop =
            CloudLayerSpec.MID.topAltitudeM + CloudLayerSpec.MID.thicknessM * CloudProfile.TOP_WOBBLE_FRACTION
        val highBottom =
            CloudLayerSpec.HIGH.bottomAltitudeM - CloudLayerSpec.HIGH.thicknessM * CloudProfile.BASE_WOBBLE_FRACTION
        assertTrue("中云顶（含起伏 $midTop m）必须低于高云底（含起伏 $highBottom m）", midTop < highBottom)
    }

    @Test
    fun `高云必须薄透且不投影`() {
        val high = CloudLayerSpec.HIGH
        // 0.003 → 0.006（2026-11-29）：0.003 配 500 m 厚的单层上限只有 11%，
        // 模型面积恒为 0（这一层从未画出来）。0.006 的上限 ~21%，仍是"透光的卷云"。
        assertEquals(0.006, high.densityScale, 1e-12)
        assertEquals(0.0, high.shapeDetailAmount, 1e-12)
        assertTrue("高云不参与云影步进", !high.castsShadow)
        assertEquals(8000.0, CloudLayerSpec.CLOUD_CEILING_M, 1e-9)
        assertEquals(8000.0, high.topAltitudeM, 1e-9)
    }

    @Test
    fun `层内高度份额夹在0到1`() {
        val low = CloudLayerSpec.LOW
        assertEquals(0.0, low.heightFraction(0.0), 1e-12)
        assertEquals(0.0, low.heightFraction(1500.0), 1e-12)
        assertEquals(0.5, low.heightFraction(1950.0), 1e-9)
        assertEquals(1.0, low.heightFraction(2400.0), 1e-12)
        assertEquals(1.0, low.heightFraction(9999.0), 1e-12)
    }

    // ---- 竖直剖面 ----

    @Test
    fun `半圆剖面两端为零_峰值在云底附近`() {
        assertEquals(0.0, CloudProfile.verticalProfile(0.0), 1e-12)
        assertEquals(0.0, CloudProfile.verticalProfile(1.0), 1e-12)
        // bias = 0.35 ⇒ 峰值在 h = 0.5^(1/0.35) ≈ 0.138（tellux 的 heightBias 原样）
        val peak = 0.5.pow(1.0 / CloudProfile.HEIGHT_BIAS)
        assertEquals(1.0, CloudProfile.verticalProfile(peak), 1e-9)
        assertEquals(0.6758, CloudProfile.verticalProfile(0.5), 1e-3)
    }

    @Test
    fun `半圆剖面在峰值前上升_峰值后下降`() {
        val peak = 0.5.pow(1.0 / CloudProfile.HEIGHT_BIAS)
        var previous = -1.0
        for (i in 0..100) {
            val h = i / 100.0
            val value = CloudProfile.verticalProfile(h)
            assertTrue("h=$h 值越界：$value", value >= -1e-12 && value <= 1.0 + 1e-12)
            if (h < peak - 0.02) assertTrue("上升到 h=$h 应单调不减", value >= previous - 1e-9)
            if (h > peak + 0.10) assertTrue("峰值后 h=$h 应单调不增", value <= previous + 1e-9)
            previous = value
        }
    }

    // ---- 天气值 ----

    @Test
    fun `天气值必须扩对比度再抬高位_否则云量不可调`() {
        // 原始值噪声 0.5 附近 ±0.06 是三倍频平均后的实际宽度：
        // 不扩对比度时 0.56 与 0.50 抬高位后只差 0.02，任何阈值都是二值的。
        val low = CloudProfile.weatherValue(0.44)
        val mid = CloudProfile.weatherValue(0.5)
        val high = CloudProfile.weatherValue(0.56)
        assertTrue("中值必须仍落在 0.5^(0.75) = 0.595 附近：$mid", kotlin.math.abs(mid - 0.5946) < 0.01)
        assertTrue("扩对比度后 ±0.06 的输入必须拉开足够间距（旧公式只有 0.02）：$low vs $high", high - low > 0.30)
        // 单调：输入越大天气值越大（反了会让"晴/云"互换）
        assertTrue("天气值必须单调：$low < $mid < $high", low < mid && mid < high)
        // 边界夹住，不产生 NaN / 越界
        assertEquals(0.0, CloudProfile.weatherValue(-1.0), 1e-12)
        assertEquals(1.0, CloudProfile.weatherValue(2.0), 1e-12)
    }

    @Test
    fun `覆盖度竖直调制_云底到云顶几乎不变`() {
        // 半圆剖面（旧）在云底 / 云顶都是 0 ⇒ 云只挂在一条窄带上。
        // 现在的调制必须两端都不为零，且云底比云顶只低一档。
        val bottom = CloudProfile.coverageShape(0.0)
        val top = CloudProfile.coverageShape(1.0)
        assertEquals(CloudProfile.COVERAGE_SHAPE_BASE, bottom, 1e-12)
        assertEquals(1.0, top, 1e-12)
        assertTrue("云底也必须能成云（> 0.6）：$bottom", bottom > 0.6)
        assertTrue("云底到云顶的抬升必须温和（< 0.5）：${top - bottom}", top - bottom < 0.5)
    }

    // ---- 覆盖度 ----

    @Test
    fun `覆盖度重映射_低于窗口为零_越过后能饱和`() {
        // 窗口 0.35 ⇒ 门槛 factor = 1 − 0.35 = 0.65；绝对软宽 0.20 ⇒ 0.85 起满密度
        assertEquals(0.0, CloudProfile.coverageDensity(0.0, 1.0, 0.35, 0.20), 1e-12)
        // 软边是**绝对**宽度（C-D）：不随门槛余量缩短，否则云底密度会被压成 0/1
        assertEquals(1.0, CloudProfile.coverageDensity(0.90, 1.0, 0.35, 0.20), 1e-12)
        assertEquals("软边中点的密度应约一半", 0.5, CloudProfile.coverageDensity(0.75, 1.0, 0.35, 0.20), 2e-3)
    }

    @Test
    fun `云量越大_同一片天气越容易成云`() {
        val sparse = CloudProfile.coverageDensity(0.7, 0.8, 0.1, 0.6)
        val dense = CloudProfile.coverageDensity(0.7, 0.8, 0.9, 0.6)
        assertTrue("云量 0.9 应比 0.1 更实：$sparse vs $dense", dense > sparse)
    }

    @Test
    fun `形状为零时窗口不动_覆盖度等于天气值的重映射`() {
        val value = CloudProfile.coverageDensity(0.5, 0.0, 0.5, 0.5)
        // factor = 1，余量 0 ⇒ 除数用下限 1e-4 ⇒ 任何 weather < 1 都被压成 0
        assertEquals(0.0, value, 1e-12)
    }

    @Test
    fun `覆盖度是软边不是整体变淡`() {
        // 同一云量下，天气值跨越窗口时应从 0 连续升到 1（而不是整体乘一个小系数）
        val samples = (0..10).map { CloudProfile.coverageDensity(it / 10.0, 1.0, 0.4, 0.25) }
        assertEquals(0.0, samples.first(), 1e-12)
        // 门槛 0.671（窗口 0.329）+ 绝对软宽 0.25 ⇒ 0.921 起满密度
        assertEquals("天气值 1 已越过软边上沿，必须到满密度", 1.0, samples.last(), 1e-12)
        assertTrue("中间必须有过渡段", samples.any { it > 0.05 && it < 0.6 })
    }

    // ---- 细节侵蚀 ----

    @Test
    fun `细节侵蚀顶部蓬松底部絮状`() {
        val detail = 0.5
        val top = CloudProfile.detailModifier(detail, 0.9)
        val bottom = CloudProfile.detailModifier(detail, 0.0)
        // pow(0.5,6) = 0.015625；1-0.5 = 0.5
        assertEquals(0.015625, top, 1e-9)
        assertEquals(0.5, bottom, 1e-9)
        assertTrue("顶部应比底部更『薄』（乘子更小）", top < bottom)
    }

    // ---- 相函数 ----

    @Test
    fun `前向散射峰在后向瓣之上`() {
        // cosTheta = 1 ⇒ 视线与光线同向（正对太阳看）⇒ 前向瓣最强
        val forward = CloudProfile.dualLobePhase(1.0)
        val backward = CloudProfile.dualLobePhase(-1.0)
        assertTrue("前向峰必须明显大于后向：$forward vs $backward", forward > backward * 5.0)
    }

    @Test
    fun `相函数恒为正且有限`() {
        for (i in -100..100) {
            val value = CloudProfile.dualLobePhase(i / 100.0)
            assertTrue("cos=${i / 100.0} 相函数应 > 0：$value", value > 0.0 && value.isFinite())
        }
    }

    @Test
    fun `单瓣相函数在g为零时退化为各向同性`() {
        val isotropic = CloudProfile.henyeyGreenstein(0.3, 0.0)
        assertEquals(1.0 / (4.0 * Math.PI), isotropic, 1e-12)
    }

    // ---- Powder / 多次散射 ----

    @Test
    fun `powder在零光学厚度处为零_极薄云被压暗_厚云不受影响`() {
        assertEquals(0.0, CloudProfile.powderFactor(0.0), 1e-12)
        // 强度 0.8 × 指数 150 ⇒ 过渡发生在 τ ≈ 4×10⁻³，极薄云几乎全暗
        assertTrue("τ=1e-4 应几乎全压暗", CloudProfile.powderFactor(1e-4) < 0.1)
        assertTrue("τ=0.01 应基本不受影响", CloudProfile.powderFactor(0.01) > 0.9)
        assertEquals(1.0, CloudProfile.powderFactor(1.0), 1e-6)
    }

    @Test
    fun `多次散射单调下降且三阶在厚云处有底`() {
        val thin = CloudProfile.multipleScatterOctaves(0.0)
        val thick = CloudProfile.multipleScatterOctaves(100.0)
        assertEquals("零厚度三阶和 = 1 + 0.62 + 0.3844", 1.0 + 0.62 + 0.62 * 0.62, thin, 1e-9)
        assertTrue("越厚越小：$thick", thick < thin)
        assertTrue("厚云也不该归零（多次散射的存在感）：$thick", thick > 0.0)
    }

    // ---- 合成密度 ----

    @Test
    fun `合成密度_层外为零`() {
        val zero =
            CloudProfile.densityAt(CloudLayerSpec.LOW, altitudeM = 6000.0, shapeNoise = 1.0, weatherNoise = 1.0, detailNoise = 1.0, coverage = 1.0)
        assertEquals(0.0, zero, 1e-12)
    }

    @Test
    fun `合成密度_满条件时等于密度尺度乘剖面`() {
        // 云中、形状/天气满 ⇒ 覆盖度饱和、腐蚀不动作。`detailNoise = 0` 在 h ≥ 0.4 取
        // `pow(detail,6)` 分支、正好是 0，所以细节侵蚀也不动作 —— 这一条只锁"尺度 × 剖面"。
        // （空隙门控在相对密度 1.0 处是恒等，见 [CloudProfile.GAP_GATE_LOW]。）
        val density =
            CloudProfile.densityAt(
                CloudLayerSpec.LOW,
                altitudeM = 1950.0, // 低云 h=0.5 ⇒ 剖面 0.75·0.5+0.25 = 0.625
                shapeNoise = 1.0,
                weatherNoise = 1.0,
                detailNoise = 0.0,
                coverage = 1.0,
            )
        assertEquals(0.2 * 0.625, density, 1e-4)
    }

    @Test
    fun `空隙门控在相对密度上压掉薄边`() {
        // 锁"门控压到 0、不是只变淡"：相对密度 0.5（实心云的中段剖面处）必须整段消失，
        // 否则掠射光程 3–5 km 下它仍然累到 α ≈ 0.5，整片天就是灰纱（2026-11-29 实测）。
        val veiled =
            CloudProfile.densityAt(
                CloudLayerSpec.LOW,
                altitudeM = 1950.0,
                shapeNoise = 1.0,
                weatherNoise = 1.0,
                detailNoise = 1.0, // ⇒ 相对密度 0.5，落在门控起点以下
                coverage = 1.0,
            )
        assertEquals(0.0, veiled, 1e-12)
    }

    @Test
    fun `形状腐蚀_形状为零时整块挖空`() {
        // tellux 的 `remap(density, (1 − shape)·shapeAmount, 1)`：
        // shape = 0 ⇒ 阈值 1 ⇒ 密度必为 0（这就是"云间空隙"）
        val carved =
            CloudProfile.densityAt(CloudLayerSpec.LOW, 1600.0, 0.0, 1.0, 1.0, 0.44)
        assertEquals(0.0, carved, 1e-12)
    }

    @Test
    fun `形状腐蚀是乘法_云核不会免疫`() {
        // 2026-11-28 晚的回归锁：旧写法 `(d − erosion)/(1 − erosion)` 在密度饱和到 1 时
        // 恒等于 1，shape 怎么变云内密度都不动（数值复核：shape 0.1–0.9 得到同一密度）。
        // 改成乘法后，shape 越小云越淡，shape = 0 整块挖空。
        //
        // `detailNoise = 0` 是为了让细节侵蚀在这两个高度上不动作（h ≥ 0.4 取 `pow(detail,6)`），
        // 否则它会把两者一起压 0.5，掩盖腐蚀本身的倍数关系。
        val full = CloudProfile.densityAt(CloudLayerSpec.LOW, 1950.0, 1.0, 1.0, 0.0, 0.44)
        val half = CloudProfile.densityAt(CloudLayerSpec.LOW, 1950.0, 0.85, 1.0, 0.0, 0.44)
        val none = CloudProfile.densityAt(CloudLayerSpec.LOW, 1950.0, 0.0, 1.0, 0.0, 0.44)
        assertEquals(0.0, none, 1e-12)
        assertTrue("shape 0.85 必须小于 shape 1.0：$half vs $full", half < full * 0.9)
        assertTrue("shape 0.85 也不该直接归零（云核边缘仍实）：$half", half > full * 0.3)
    }

    @Test
    fun `细节侵蚀在云底啃出缺口`() {
        // 云底（h < 0.2）用 `1 − detail` 那一支：detail = 0 ⇒ 满强度侵蚀 ⇒ 相对密度被压到
        // 门控线以下、整段消失（絮状缺口）；detail = 1 ⇒ 不动作，云底仍是实的。
        // 旧写法在云底取 `pow(detail,6)`，方向正好相反（2026-11-29 修）。
        val dense = CloudProfile.densityAt(CloudLayerSpec.LOW, 1700.0, 1.0, 1.0, 1.0, 0.6)
        val carved = CloudProfile.densityAt(CloudLayerSpec.LOW, 1700.0, 1.0, 1.0, 0.0, 0.6)
        assertTrue("detail = 1 的云底必须是实的：$dense", dense > 0.05)
        assertEquals("detail = 0 的云底被啃掉", 0.0, carved, 1e-12)
    }

    @Test
    fun `空隙门控_薄雾被压到零_实心云不受影响`() {
        // 阈值 0.38/0.70（2026-11-29 按相对密度重标，见 [CloudProfile.GAP_GATE_LOW]）。
        assertEquals(0.0, CloudProfile.gapGate(0.05), 1e-12)
        assertEquals(0.0, CloudProfile.gapGate(CloudProfile.GAP_GATE_LOW), 1e-12)
        assertEquals(CloudProfile.GAP_GATE_HIGH, CloudProfile.gapGate(CloudProfile.GAP_GATE_HIGH), 1e-9)
        assertEquals(1.0, CloudProfile.gapGate(1.0), 1e-9)
        // 中间段保持单调：门控不能把较实的云压得比薄云还淡
        val samples = (0..20).map { CloudProfile.gapGate(it / 20.0) }
        for (index in 1 until samples.size) {
            assertTrue("门控必须单调不减：$samples", samples[index] >= samples[index - 1] - 1e-12)
        }
    }

    @Test
    fun `云量窗口_行星云量映射到链路窗口`() {
        assertEquals(0.0, CloudProfile.coverageWindow(0.0), 1e-12)
        // 0.44^1.21 = 0.370：地球云量 ⇒ 窗口 0.370 ⇒ 贴地实测云面积约 44%、蓝天约 56%
        // （见 COVERAGE_GAMMA 注释与 `tools/debug/cloud-coverage-point.ps1`）
        assertEquals(0.370, CloudProfile.coverageWindow(0.44), 2e-3)
        assertEquals(1.0, CloudProfile.coverageWindow(1.0), 1e-12)
        assertTrue(CloudProfile.coverageWindow(Double.NaN).isFinite())
        // 单调不减：云量越大窗口越大（否则云量参数会失去意义）
        val windows = (0..10).map { CloudProfile.coverageWindow(it / 10.0) }
        for (index in 1 until windows.size) {
            assertTrue("窗口必须单调不减：$windows", windows[index] >= windows[index - 1] - 1e-12)
        }
    }

    @Test
    fun `合成密度_高云比低云薄一个量级`() {
        // 两层都用 `detailNoise = 0`（不触发细节侵蚀），比的是"尺度 × 剖面 × 门控"。
        val low =
            CloudProfile.densityAt(CloudLayerSpec.LOW, 1950.0, 1.0, 1.0, 0.0, 1.0)
        val high =
            CloudProfile.densityAt(CloudLayerSpec.HIGH, 7750.0, 1.0, 1.0, 0.0, 1.0)
        // 尺度差 0.2 / 0.006 ≈ 33 倍，但低云在 h=0.5 被门控压掉一半多，合成值只差 3 倍上下；
        // 所以判据分开写：合成密度落在"更薄"的一档，尺度比单独锁。
        assertTrue("高云必须明显更薄：$high vs $low", high < low * 0.5)
        assertTrue(
            "高云密度尺度应比低云小 20 倍以上：${CloudLayerSpec.HIGH.densityScale} vs ${CloudLayerSpec.LOW.densityScale}",
            CloudLayerSpec.HIGH.densityScale * 20.0 < CloudLayerSpec.LOW.densityScale,
        )
    }

    @Test
    fun `坏输入不产生NaN`() {
        val nan = Double.NaN
        assertTrue(CloudProfile.verticalProfile(nan).isFinite())
        assertTrue(CloudProfile.coverageDensity(nan, nan, nan, nan).isFinite())
        assertTrue(CloudProfile.detailModifier(nan, nan).isFinite())
        assertTrue(CloudProfile.dualLobePhase(nan).isFinite())
        assertTrue(CloudProfile.powderFactor(nan).isFinite())
        assertTrue(CloudProfile.multipleScatterOctaves(nan).isFinite())
        assertTrue(CloudProfile.remap(nan, 0.0, 1.0).isFinite())
    }
}

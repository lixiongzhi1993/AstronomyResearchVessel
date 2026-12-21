package com.spacetraveler.surface

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 毫米档的算术锁（`design/millimeter-tier.md` §4.1 的不变式 I-1…I-7）。
 *
 * ## 为什么这些数字必须钉死
 *
 * 毫米档的三条规则全都由阶梯表推出来：薄壳让位、常驻判据、可见性边界。
 * 任何一个锚点被"顺手调一下"，会让三处同时变，而画面上的症状只有"某处偶尔闪" ——
 * 那是最难复现的一类缺陷。所以先把阶梯与它的派生量锁在这里。
 *
 * 阶梯的来源是 V3 探针的实测（KB 06 §4.0.6 / §4.0.7），**不是公式**：
 * 公式 `q ≈ z²/(n·2^24)` 只用来反算与自查，近平面实际不可设、拟合值随距离漂（0.05–0.14 m）。
 */
class MillimeterTierTest {

    @Test
    fun `I1 三十米处的量子是零点五毫米且契约留两倍余量`() {
        val quantum = MillimeterTier.quantumM(MillimeterTier.RADIUS_M)
        assertEquals("30 m 处必须是实测的 0.5 mm", 5.0e-4, quantum, 1e-15)
        assertEquals("契约必须是量子的 2 倍", 2.0, MillimeterTier.CONTRACT_QUANTUM_M / quantum, 1e-9)
    }

    @Test
    fun `I2 每个锚点处等于表值_且严格单调递增`() {
        val ladder = MillimeterTier.MEASURED_LADDER
        for (anchor in ladder) {
            assertEquals(
                "${anchor.distanceM} m 处必须等于表值",
                anchor.quantumM,
                MillimeterTier.quantumM(anchor.distanceM),
                anchor.quantumM * 1e-12,
            )
        }
        for (index in 1 until ladder.size) {
            val near = ladder[index - 1]
            val far = ladder[index]
            assertTrue(
                "量子必须随距离递增：${near.distanceM} m → ${far.distanceM} m",
                MillimeterTier.quantumM(far.distanceM) > MillimeterTier.quantumM(near.distanceM),
            )
        }
    }

    @Test
    fun `I2 锚点之间也严格递增`() {
        var previous = 0.0
        var distanceM = 1.0
        while (distanceM <= 40_000.0) {
            val quantum = MillimeterTier.quantumM(distanceM)
            assertTrue("${distanceM} m 处量子没有递增（$quantum）", quantum > previous)
            previous = quantum
            distanceM *= 1.3
        }
    }

    @Test
    fun `首个锚点以下按平方律外推`() {
        // 1 m：q = (3e-5 / 100) × 1 = 3e-7 m = 0.3 µm，与 float32 在 1 m 的 ulp 同量级
        assertEquals(3.0e-7, MillimeterTier.quantumM(1.0), 1e-18)
        // 10 m 必须与表值接得上（不能在外推与插值之间留台阶）
        assertEquals(3.0e-5, MillimeterTier.quantumM(10.0), 3.0e-17)
    }

    @Test
    fun `末个锚点以上仍单调递增且可查询`() {
        val at40km = MillimeterTier.quantumM(40_000.0)
        val at60km = MillimeterTier.quantumM(60_000.0)
        assertTrue("40 km 以上必须继续单调（$at40km → $at60km）", at60km > at40km)
        assertEquals("平方外推：60/40 的平方 = 2.25", 2.25, at60km / at40km, 1e-9)
    }

    @Test
    fun `I3 反解零点五毫米给三十米`() {
        assertEquals(30.0, MillimeterTier.distanceForQuantumM(5.0e-4), 1e-9)
        assertEquals(50.0, MillimeterTier.distanceForQuantumM(1.0e-3), 1e-9)
        assertEquals(1_000.0, MillimeterTier.distanceForQuantumM(1.0), 1e-6)
    }

    @Test
    fun `I3 反解与正算互为逆运算`() {
        for (quantum in doubleArrayOf(3.0e-7, 2.8e-5, 5.0e-4, 4.5e-3, 1.0, 25.0, 2_500.0)) {
            val distance = MillimeterTier.distanceForQuantumM(quantum)
            val back = MillimeterTier.quantumM(distance)
            assertEquals("量子 $quantum 反解后正算不一致", quantum, back, quantum * 1e-9)
        }
        for (distance in doubleArrayOf(2.0, 12.0, 30.0, 77.0, 640.0, 4_650.0)) {
            val quantum = MillimeterTier.quantumM(distance)
            val back = MillimeterTier.distanceForQuantumM(quantum)
            assertEquals("距离 $distance 正算后反解不一致", distance, back, distance * 1e-9)
        }
    }

    @Test
    fun `I3 档内判据只按距离`() {
        assertTrue(MillimeterTier.isInTier(0.5))
        assertTrue(MillimeterTier.isInTier(MillimeterTier.RADIUS_M))
        assertTrue("刚好出界一毫米就不在档内", !MillimeterTier.isInTier(MillimeterTier.RADIUS_M + 1e-3))
        assertTrue("非正距离不是档内", !MillimeterTier.isInTier(0.0))
    }

    @Test
    fun `I4 档内薄壳让位恒为一毫米`() {
        for (distance in doubleArrayOf(0.2, 1.0, 5.0, 10.0, 20.0, 29.9, 30.0)) {
            assertEquals(
                "$distance m 处沿视线的让位必须正好是契约值",
                MillimeterTier.CONTRACT_QUANTUM_M,
                MillimeterTier.requiredDepthGapM(distance),
                1e-15,
            )
        }
    }

    @Test
    fun `I4 档外让位按两个量子涨`() {
        assertEquals(2.0e-3, MillimeterTier.requiredDepthGapM(50.0), 1e-12)
        assertEquals(9.0e-3, MillimeterTier.requiredDepthGapM(100.0), 1e-12)
        assertEquals(2.0, MillimeterTier.requiredDepthGapM(1_000.0), 1e-9)
    }

    @Test
    fun `I5 法线让位等于深度让位除以余弦_不夹上限`() {
        assertEquals(1e-3, MillimeterTier.requiredNormalOffsetM(30.0, 1.0), 1e-15)
        assertEquals(2e-3, MillimeterTier.requiredNormalOffsetM(30.0, 0.5), 1e-15)
        // 3.5 mm 是文档算例：眼高 9 m、前方 30 m（cos ≈ 0.29）
        assertEquals(3.45e-3, MillimeterTier.requiredNormalOffsetM(30.0, 0.29), 2e-5)
    }

    @Test
    fun `I5 掠射按十二倍封顶而不是发散`() {
        val atGrazing = MillimeterTier.requiredNormalOffsetM(30.0, 1e-9)
        assertEquals(
            "掠射必须正好是 12 倍，不能随 cos 继续爆",
            MillimeterTier.CONTRACT_QUANTUM_M * MillimeterTier.GRAZING_STRETCH_LIMIT,
            atGrazing,
            1e-15,
        )
    }

    @Test
    fun `I6 可见特征就是距离乘角宽`() {
        assertEquals(0.03, MillimeterTier.visibleFeatureM(30.0, 1e-3), 1e-12)
        assertEquals("毫米起伏在 1 m 处才够 1 px", 1.0, MillimeterTier.visibleFeatureM(1.0, 1e-3) * 1_000.0, 1e-9)
        assertEquals(0.6, MillimeterTier.visibleFeatureM(1.2, 5e-4) * 1_000.0, 1e-12)
    }

    @Test
    fun `I7 毫米档内可以画薄壳且让位合规`() {
        val placement = MillimeterTier.placementFor(30.0, 0.29)
        assertNotNull("30 m / cos 0.29 应该允许画薄壳", placement)
        assertEquals(1e-3, placement!!.depthGapM, 1e-15)
        assertEquals(3.45e-3, placement.normalOffsetM, 2e-5)
    }

    @Test
    fun `I7 超过一公里拒绝画薄壳`() {
        assertNull(MillimeterTier.placementFor(1_001.0, 1.0))
        assertNull("掠射下一百米就超过 50 mm", MillimeterTier.placementFor(100.0, 1.0 / 12.0))
        assertNotNull("正对着看时一百米仍在 50 mm 以内", MillimeterTier.placementFor(100.0, 1.0))
    }

    @Test
    fun `I7 上限是拒绝而不是夹住`() {
        val grazingAt100m = MillimeterTier.requiredNormalOffsetM(100.0, 1.0 / 12.0)
        assertTrue("算出来 ${grazingAt100m}m 必须超过上限", grazingAt100m > MillimeterTier.MAX_NORMAL_OFFSET_M)
        assertNull("超过上限就不许画，不许夹到 50 mm", MillimeterTier.placementFor(100.0, 1.0 / 12.0))
    }

    @Test
    fun `非法输入一律拒绝`() {
        val rejected = listOf<() -> Unit>(
            { MillimeterTier.quantumM(0.0) },
            { MillimeterTier.quantumM(-1.0) },
            { MillimeterTier.quantumM(Double.NaN) },
            { MillimeterTier.distanceForQuantumM(0.0) },
            { MillimeterTier.requiredNormalOffsetM(30.0, 0.0) },
            { MillimeterTier.requiredNormalOffsetM(30.0, -0.3) },
            { MillimeterTier.visibleFeatureM(30.0, 0.0) },
            { MillimeterTier.visibleFeatureM(0.0, 1e-3) },
        )
        for ((index, block) in rejected.withIndex()) {
            var threw = false
            try {
                block()
            } catch (expected: IllegalArgumentException) {
                threw = true
            }
            assertTrue("第 $index 个非法输入没有被拒绝", threw)
        }
    }

    /**
     * M3 的审计工具：对**实际用的数值**下判断（而不是只算应然值）。
     *
     * 为什么要专门锁这四态：薄壳让位不足的现象是**偶发闪烁**（视点一动才闪），
     * 单帧截图看不出来；一旦"不足"被误判成"合规"，这类缺陷就再没有别的信号了。
     */
    @Test
    fun `审计把它判成合规`() {
        val audit = MillimeterTier.auditShell(30.0, 1.0, 0.001)
        assertTrue("1 mm 在 30 m 正对时够用，收到 ${audit.describe()}", audit.isCompliant)
        assertFalse(audit.isForbidden)
        assertEquals(0.0, audit.shortfallM, 1e-12)
        assertTrue(audit.describe().contains("合规"))
    }

    @Test
    fun `审计把它判成让位不足并给出差额`() {
        // 30 m 掠射 cos=0.29 ⇒ 应然 3.45 mm；只给了 1 mm ⇒ 差 2.45 mm
        val audit = MillimeterTier.auditShell(30.0, 0.29, 0.001)
        assertFalse("不足不能报合规", audit.isCompliant)
        assertEquals(3.45e-3, audit.requiredNormalOffsetM!!, 1e-5)
        assertEquals(2.45e-3, audit.shortfallM, 1e-5)
        assertTrue(audit.describe().contains("让位不足"))
        assertTrue(audit.describe().contains("差=2.45mm"))
    }

    @Test
    fun `审计把它判成应拒绝`() {
        // 1 km 处：应然让位 2 m，远超 50 mm 上限 ⇒ placementFor 为 null ⇒ 本来就不该画
        val far = MillimeterTier.auditShell(1_000.0, 1.0, 0.05)
        assertTrue("1 km 处必须判成应拒绝", far.isForbidden)
        assertFalse(far.isCompliant)
        assertEquals(null, far.requiredNormalOffsetM)
        assertTrue(far.describe().contains("应拒绝"))
        // 掠射 12 倍上限：cos 再小也不超过 12 mm（否则薄壳会被抬成"浮空"）
        val atCap = MillimeterTier.auditShell(30.0, 1.0 / 12.0, 0.012)
        assertTrue("cos=1/12 ⇒ 应然 12 mm，给 12 mm 应合规", atCap.isCompliant)
        val beyondCap = MillimeterTier.auditShell(30.0, 1.0 / 24.0, 0.012)
        assertTrue("cos 更小也仍按 12 倍封顶 ⇒ 12 mm 够", beyondCap.isCompliant)
        assertEquals(0.012, beyondCap.requiredNormalOffsetM!!, 1e-9)
    }

    @Test
    fun `审计拒绝非法输入`() {
        listOf(-0.001, Double.NaN).forEach { used ->
            val threw =
                runCatching { MillimeterTier.auditShell(30.0, 1.0, used) }.isFailure
            assertTrue("used=$used 应被拒绝", threw)
        }
    }

    @Test
    fun `读数带出档半径契约量子与余量`() {
        val text = MillimeterTier.describeStatus(30.0, 1e-3, 0.29)
        assertTrue("读数里必须有档半径（收到 $text）", text.contains("半径=30.0m"))
        assertTrue("读数里必须有契约（收到 $text）", text.contains("契约=1.0mm"))
        assertTrue("读数里必须有 30 m 处的量子（收到 $text）", text.contains("0.50mm"))
        assertTrue("读数里必须有 2 倍余量（收到 $text）", text.contains("余量=2.0x"))
        assertTrue("读数里必须有档内判定（收到 $text）", text.contains("档内=是"))
        assertTrue("读数里必须有可见特征 30 mm（收到 $text）", text.contains("可见特征=30.0mm"))
    }
}

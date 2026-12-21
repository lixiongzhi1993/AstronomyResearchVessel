package com.spacetraveler.warp

import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 全局红移壳（2026-12-11 重做）的纯函数锁。
 *
 * 这一层是"顶点色 + 加法混合"的几何，不碰渲染就能断言五件事：
 *
 * 1. **覆盖**：前 / 后两个 90° 半球拼成整圈，赤道处两半顶点重合（无黑缝），
 *    侧向（`|z| ≈ 0`）必须有几何 —— 旧版锥形在这里是空的；
 * 2. **不遮挡**：顶点色里没有 alpha，亮度 0 = 不加光 = 完全透明，
 *    所以"遮罩挡住前景"这种形态在数据结构上就不存在（见 [WarpRedshiftCurtain] 类注释）；
 * 3. **没有水波**：径向包络是单调的余弦钟形，赤道留 0.72 亮度而不是降到 0；
 * 4. **噪声条纹**：值恒在 `0..1`、沿飞行轴被拉长、随相位从前向后滚动、
 *    且对相位**严格周期**（不存在"跳回起点"的那一帧）；
 * 5. **相位只改颜色不改几何**：滚动靠顶点色，不靠重排顶点（重建预算与旧版相同）。
 *
 * 顶点排列约定：一片壳内按 `圈号 × SECTORS_PER_RING + 扇区号` 排列，
 * 一共 `MAIN_RING_COUNT` 圈（`t = 0` 轴心 → `t = 1` 赤道）。
 */
class WarpRedshiftCurtainTest {

    private val shearTiers =
        listOf(
            ThrottleTier.JUMP_SECTOR,
            ThrottleTier.JUMP_GALACTIC,
            ThrottleTier.JUMP_INTERGALACTIC,
            ThrottleTier.JUMP_GROUP,
            ThrottleTier.JUMP_CLUSTER,
            ThrottleTier.JUMP_SUPERCLUSTER,
            ThrottleTier.JUMP_OBSERVABLE,
        )

    /** 一片壳的顶点数（前后两片共用同一个常量）。 */
    private val perHalfVertexCount: Int =
        WarpRedshiftCurtain.MAIN_RING_COUNT * WarpRedshiftCurtain.SECTORS_PER_RING

    /** 把某个档位的外观**去掉噪声**：用来看纯粹的径向包络。 */
    private fun noiselessTuning(tier: ThrottleTier): WarpRedshiftCurtain.Tuning =
        WarpRedshiftCurtain.tuningOf(tier).copy(noiseDepth = 0f)

    @Test
    fun `半球缓存与逐顶点取色逐字节一致且半径变化不会污染旧帧`() {
        for (rear in listOf(false, true)) {
            val dirs = WarpRedshiftCurtain.halfDirections(rear)
            for (tier in shearTiers) {
                val tuning = WarpRedshiftCurtain.tuningOf(tier)
                val first = WarpRedshiftCurtain.buildHalfGeometry(tuning, 0f, 1f, rear)
                val saved = first.positions.toList()
                for (phase in listOf(0f, 1.735f, 6.27f)) {
                    val output = WarpRedshiftCurtain.buildHalfGeometry(tuning, phase, .8f, rear)
                    assertTrue(first.positions === output.positions)
                    for ((index, d) in dirs.withIndex()) {
                        val t = (index / WarpRedshiftCurtain.SECTORS_PER_RING).toFloat() /
                            (WarpRedshiftCurtain.MAIN_RING_COUNT - 1)
                        val noise = WarpRedshiftCurtain.noiseAt(d, phase)
                        val mod = (1f + tuning.noiseDepth * (2f * noise - 1f)).coerceIn(0f, 2f)
                        val brightness = (tuning.peakStrength * .8f * (1f - .28f * t * t) * mod).coerceIn(0f, 1f)
                        val rgb = RelativisticDoppler.directionChromaticFast(tuning.beta, d.z)
                        fun channel(shift: Int) = (((rgb shr shift) and 255) * brightness).toInt() shl shift
                        assertEquals(channel(16) or channel(8) or channel(0), output.colors[index])
                    }
                }
                val changed = tuning.copy(lensRadiusM = tuning.lensRadiusM * .8f)
                val updated = WarpRedshiftCurtain.buildHalfGeometry(changed, 0f, 1f, rear)
                assertFalse(first.positions == updated.positions)
                assertEquals(saved, first.positions)
            }
        }
    }

    // ---- 形状与覆盖 ----

    @Test
    fun `顶点数等于前后两半球的预算`() {
        val geometry = WarpRedshiftCurtain.build(ThrottleTier.JUMP_GALACTIC, phaseSeconds = 1.7f, fade = 1f)
        assertEquals("前半球 + 后半球", WarpRedshiftCurtain.VERTEX_COUNT * 2, geometry.positions.size)
        assertEquals("每片 2 个三角形一段", WarpRedshiftCurtain.TRIANGLE_COUNT * 2 * 3, geometry.indices.size)
        assertEquals("颜色与顶点一一对应", geometry.positions.size, geometry.colors.size)
        assertEquals("常量必须与圈数一致", WarpRedshiftCurtain.VERTEX_COUNT, perHalfVertexCount)
    }

    @Test
    fun `淡出到零时没有几何`() {
        val geometry = WarpRedshiftCurtain.build(ThrottleTier.JUMP_SECTOR, phaseSeconds = 0f, fade = 0f)
        assertTrue("fade = 0 必须是空网格（不要留一份全黑的加法层）", geometry.isEmpty)
    }

    @Test
    fun `每片覆盖到赤道 也就是整圈 360 度`() {
        val geometry = WarpRedshiftCurtain.build(ThrottleTier.JUMP_OBSERVABLE, phaseSeconds = 0f, fade = 1f)
        val angles = geometry.positions.map { angleFromAxisDeg(it) }
        assertEquals("一片壳的极角上限必须是 90°（两个半球拼成整圈）", 90f, WarpRedshiftCurtain.HALF_COVERAGE_DEG, 0.01f)
        assertTrue(
            "顶点不许越过赤道（实际最大 ${"%.2f".format(angles.max())}°）",
            angles.max() <= WarpRedshiftCurtain.HALF_COVERAGE_DEG + 0.5f,
        )
        val equatorRing = ringAngles(geometry, ring = WarpRedshiftCurtain.MAIN_RING_COUNT - 1)
        assertEquals(
            "最后一圈必须正好落在赤道（实际 ${"%.2f".format(equatorRing.average())}°）",
            90.0,
            equatorRing.average(),
            0.5,
        )
    }

    @Test
    fun `侧向必须有几何 旧锥形在那里的缺口已补上`() {
        // 需求"覆盖飞船周围视角"的可观察形式：存在 `|z|` 很小的顶点，也就是正侧方被覆盖。
        val geometry = WarpRedshiftCurtain.build(ThrottleTier.JUMP_GROUP, phaseSeconds = 0f, fade = 1f)
        val nearestToEquator = geometry.positions.minOf { abs(it.z) }
        assertTrue(
            "必须有顶点落在 z≈0 的赤道圈上（实际最近 |z|=${"%.3f".format(nearestToEquator)} m）",
            nearestToEquator < 0.05f,
        )
    }

    @Test
    fun `两半球在赤道重合 拼接没有缝`() {
        val geometry = WarpRedshiftCurtain.build(ThrottleTier.JUMP_SUPERCLUSTER, phaseSeconds = 0.9f, fade = 1f)
        val front = geometry.positions.take(perHalfVertexCount)
        val rear = geometry.positions.drop(perHalfVertexCount)
        val sectors = WarpRedshiftCurtain.SECTORS_PER_RING
        val equatorStart = (WarpRedshiftCurtain.MAIN_RING_COUNT - 1) * sectors
        for (sector in 0 until sectors) {
            val a = front[equatorStart + sector]
            val b = rear[equatorStart + sector]
            val distance = (a - b).length()
            assertTrue(
                "赤道第 $sector 段两半必须重合（间距 ${"%.4f".format(distance)} m）",
                distance < 0.01f,
            )
        }
    }

    @Test
    fun `顶点全部贴在梭形外壁上`() {
        shearTiers.forEach { tier ->
            val radius = WarpLens.radiusM(tier)
            val geometry = WarpRedshiftCurtain.build(tier, phaseSeconds = 2.2f, fade = 1f)
            geometry.positions.forEach { position ->
                val normalized =
                    (position.x * position.x + position.y * position.y) / (radius * radius) +
                        position.z * position.z / (WarpLens.HALF_LENGTH_M * WarpLens.HALF_LENGTH_M)
                assertTrue(
                    "${tier.titleZh} 的红移壳顶点必须在梭内或壁上（u²=${"%.3f".format(normalized)}）",
                    normalized <= 1.02f,
                )
            }
        }
    }

    @Test
    fun `贴到梭壁的顶点不会钻进眼睛附近`() {
        val geometry = WarpRedshiftCurtain.build(ThrottleTier.JUMP_OBSERVABLE, phaseSeconds = 0f, fade = 1f)
        val nearest = geometry.positions.minOf { it.length() }
        assertTrue("最近顶点=${"%.2f".format(nearest)} m（顶档梭壁半径 1.44 m）", nearest > 1f)
    }

    // ---- 径向包络（去噪声后看） ----

    @Test
    fun `径向包络从轴心到赤道单调下降但赤道不归零`() {
        val tuning = noiselessTuning(ThrottleTier.JUMP_GROUP)
        val geometry = WarpRedshiftCurtain.build(tuning, phaseRadians = 0f, fade = 1f)
        val ringAverage = ringBrightness(geometry)

        val axis = ringAverage.first()
        val equator = ringAverage.last()
        for (ring in 1 until WarpRedshiftCurtain.MAIN_RING_COUNT) {
            assertTrue(
                "第 $ring 圈不许比上一圈亮（${ringAverage[ring - 1]} → ${ringAverage[ring]}）",
                ringAverage[ring] <= ringAverage[ring - 1] * 1.01f,
            )
        }
        assertTrue("轴心必须最亮（实际=${"%.1f".format(axis)}）", axis > 1f)
        assertTrue(
            "赤道必须留亮度，否则闭合壳上会出现一条黑缝（实际=${"%.1f".format(equator)}）",
            equator > axis * 0.5f,
        )
    }

    @Test
    fun `峰值亮度乘了透明度与球壳两个系数`() {
        // 旧表首档 0.55、顶档 0.95；"透明度 +30%" ⇒ ×0.7；"整圈覆盖再压一次" ⇒ ×0.30。
        assertEquals(
            "首档峰值必须是 0.55 × 0.7 × 0.30",
            0.55f * WarpRedshiftCurtain.OPACITY_SCALE * WarpRedshiftCurtain.SHELL_STRENGTH_SCALE,
            WarpRedshiftCurtain.peakStrength(ThrottleTier.JUMP_SECTOR),
            1e-4f,
        )
        assertEquals(
            "顶档峰值必须是 0.95 × 0.7 × 0.30",
            0.95f * WarpRedshiftCurtain.OPACITY_SCALE * WarpRedshiftCurtain.SHELL_STRENGTH_SCALE,
            WarpRedshiftCurtain.peakStrength(ThrottleTier.JUMP_OBSERVABLE),
            1e-4f,
        )
    }

    @Test
    fun `档位越高噪声越深滚得越快亮度越高`() {
        var previousDepth = -1f
        var previousSpeed = -1f
        var previousPeak = -1f
        shearTiers.forEach { tier ->
            val depth = WarpRedshiftCurtain.noiseDepthOf(tier)
            val speed = WarpRedshiftCurtain.scrollSpeedRadPerSecond(tier)
            val peak = WarpRedshiftCurtain.peakStrength(tier)
            assertTrue("${tier.titleZh} 的噪声必须更深", depth > previousDepth)
            assertTrue("${tier.titleZh} 的滚动必须更快", speed > previousSpeed)
            assertTrue("${tier.titleZh} 的亮度不能倒退", peak >= previousPeak)
            previousDepth = depth
            previousSpeed = speed
            previousPeak = peak
        }
    }

    // ---- 噪声（需求："一层从前向后循环滚动的噪声贴图"） ----

    @Test
    fun `噪声值恒落在零到一之间`() {
        val phases = listOf(0f, 0.37f, 1.9f, 4.4f, 11.1f)
        var minimum = 1f
        var maximum = 0f
        phases.forEach { phase ->
            for (polarStep in 0..18) {
                val polar = Math.PI * polarStep / 18.0
                for (azimuthStep in 0 until 20) {
                    val azimuth = 2.0 * Math.PI * azimuthStep / 20.0
                    val direction =
                        Vec3(
                            (sin(polar) * cos(azimuth)).toFloat(),
                            (sin(polar) * sin(azimuth)).toFloat(),
                            cos(polar).toFloat(),
                        )
                    val value = WarpRedshiftCurtain.noiseAt(direction, phase)
                    assertTrue("噪声必须是有限值（实际=$value）", value.isFinite())
                    minimum = minOf(minimum, value)
                    maximum = maxOf(maximum, value)
                }
            }
        }
        assertTrue("噪声下界（实际 ${"%.3f".format(minimum)}）", minimum >= 0f)
        assertTrue("噪声上界（实际 ${"%.3f".format(maximum)}）", maximum <= 1f)
        assertTrue(
            "五个分量必须真的让值跑满两端，否则就是「纯色」（范围 ${"%.2f".format(maximum - minimum)}）",
            maximum - minimum > 0.6f,
        )
    }

    @Test
    fun `噪声沿飞行轴被拉长 不是圆斑`() {
        // 沿 z 走一段的过零次数必须明显少于沿 x 走同样长度 —— 这就是"条纹被拉长"。
        val axialCrossings = zeroCrossings { t -> Vec3(0f, 0f, t) }
        val transverseCrossings = zeroCrossings { t -> Vec3(t, 0f, 0f) }
        assertTrue(
            "轴向过零必须少于横向（轴向=$axialCrossings 横向=$transverseCrossings）",
            axialCrossings * 2 < transverseCrossings,
        )
        assertTrue(
            "轴向 / 横向频率比应当是一个可读的数量级（实际 ×${"%.1f".format(WarpRedshiftCurtain.noiseStretchRatio())}）",
            WarpRedshiftCurtain.noiseStretchRatio() > 3f,
        )
    }

    @Test
    fun `噪声对相位严格周期 不存在跳回起点的一帧`() {
        val directions =
            listOf(
                Vec3(0f, 0f, 1f),
                Vec3(0.6f, 0.2f, 0.77f),
                Vec3(0f, 0f, -1f),
                Vec3(-0.4f, 0.8f, -0.45f),
            )
        directions.forEach { direction ->
            val start = WarpRedshiftCurtain.noiseAt(direction, 0f)
            val afterFullTurn = WarpRedshiftCurtain.noiseAt(direction, (Math.PI * 2.0).toFloat())
            assertEquals(
                "相位 +2π 必须回到同一图案（$direction）",
                start,
                afterFullTurn,
                1e-4f,
            )
        }
    }

    @Test
    fun `相位回卷不改变画面 且永远停在零到两π之间`() {
        val directions =
            listOf(
                Vec3(0f, 0f, 1f),
                Vec3(0.6f, 0.2f, -0.77f),
                Vec3(-0.31f, 0.93f, 0.2f),
                Vec3(0.15f, -0.4f, -0.9f),
            )
        val rawPhases = listOf(0f, 1.7f, -2.3f, 41.9f, 1_234.5f, -987.6f)
        for (raw in rawPhases) {
            val wrapped = WarpRedshiftCurtain.wrapPhase(raw)
            assertTrue("回卷结果必须落在 [0, 2π)（$raw → $wrapped）", wrapped >= 0f)
            assertTrue("回卷结果必须落在 [0, 2π)（$raw → $wrapped）", wrapped < WarpRedshiftCurtain.PHASE_PERIOD_RADIANS)
            for (direction in directions) {
                assertEquals(
                    "回卷是等价相位：噪声必须一模一样（$raw → $wrapped）",
                    WarpRedshiftCurtain.noiseAt(direction, raw),
                    WarpRedshiftCurtain.noiseAt(direction, wrapped),
                    1e-3f,
                )
            }
        }
        assertEquals("非有限相位退回 0", 0f, WarpRedshiftCurtain.wrapPhase(Float.NaN), 1e-6f)
    }

    @Test
    fun `噪声随相位推进而改变`() {
        // 单点可能刚好落在五个分量的抵消处，所以看**整片视野**的平均变化。
        var totalChange = 0f
        var samples = 0
        for (polarStep in 1..8) {
            val polar = Math.PI * polarStep / 10.0
            for (azimuthStep in 0 until 8) {
                val azimuth = Math.PI * 2.0 * azimuthStep / 8.0
                val direction =
                    Vec3(
                        (sin(polar) * cos(azimuth)).toFloat(),
                        (sin(polar) * sin(azimuth)).toFloat(),
                        cos(polar).toFloat(),
                    )
                val base = WarpRedshiftCurtain.noiseAt(direction, 0f)
                val shifted = WarpRedshiftCurtain.noiseAt(direction, 0.6f)
                totalChange += abs(shifted - base)
                samples++
            }
        }
        val meanChange = totalChange / samples
        assertTrue(
            "0.6 rad 之后整片视野必须明显变化（平均 ${"%.3f".format(meanChange)}）",
            meanChange > 0.05f,
        )
    }

    // ---- 相位只改颜色，不改几何 ----

    @Test
    fun `滚动靠顶点色 不重排几何`() {
        val tier = ThrottleTier.JUMP_SUPERCLUSTER
        val first = WarpRedshiftCurtain.build(tier, phaseSeconds = 0f, fade = 1f)
        val later = WarpRedshiftCurtain.build(tier, phaseSeconds = 0.7f, fade = 1f)
        assertEquals("几何必须完全一样（滚动不许动顶点）", first.positions, later.positions)

        var maxColorDelta = 0
        first.colors.indices.forEach { index ->
            maxColorDelta = maxOf(maxColorDelta, abs(first.colors[index] and 0xFF - (later.colors[index] and 0xFF)))
        }
        assertTrue(
            "颜色必须真的变（蓝色通道最大变化=$maxColorDelta 级）",
            maxColorDelta > 8,
        )
    }

    @Test
    fun `赤道圈上颜色不是纯色 有无变化感`() {
        // 需求："让红移效果不至于完全纯色，无变化感"。
        val geometry = WarpRedshiftCurtain.build(ThrottleTier.JUMP_OBSERVABLE, phaseSeconds = 2.1f, fade = 1f)
        val sectors = WarpRedshiftCurtain.SECTORS_PER_RING
        val equatorStart = (WarpRedshiftCurtain.MAIN_RING_COUNT - 1) * sectors
        val equator =
            (0 until sectors).map { sector ->
                brightness(geometry.colors[equatorStart + sector])
            }
        val mean = equator.average().toFloat()
        val deviation =
            sqrt(equator.sumOf { value -> ((value - mean) * (value - mean)).toDouble() } / equator.size)
                .toFloat()
        assertTrue(
            "赤道圈的明暗必须有起伏（均值=${"%.2f".format(mean)} 标准差=${"%.2f".format(deviation)}）",
            deviation > mean * 0.04f,
        )
    }

    @Test
    fun `船头偏蓝 船尾偏红`() {
        // 逐顶点取色用的就是视线方向的 `z`：轴心两端必须是"全局红移"的两个极端。
        val tier = ThrottleTier.JUMP_OBSERVABLE
        val geometry = WarpRedshiftCurtain.build(tier, phaseSeconds = 0f, fade = 1f)
        val sectors = WarpRedshiftCurtain.SECTORS_PER_RING
        val frontAxis = geometry.colors.first()
        val rearAxis = geometry.colors[perHalfVertexCount] // 后片第 0 圈 = 船尾轴心

        val frontBlue = frontAxis and 0xFF
        val frontRed = (frontAxis shr 16) and 0xFF
        val rearBlue = rearAxis and 0xFF
        val rearRed = (rearAxis shr 16) and 0xFF
        assertTrue(
            "船头必须偏蓝（R=$frontRed B=$frontBlue）",
            frontBlue > frontRed,
        )
        assertTrue(
            "船尾必须偏红（R=$rearRed B=$rearBlue）",
            rearRed > rearBlue,
        )
        assertEquals("前片仍是每圈 ${sectors} 个顶点", sectors, geometry.positions.size / 2 / WarpRedshiftCurtain.MAIN_RING_COUNT)
    }

    // ---- 淡入淡出 ----

    @Test
    fun `降档时红移按秒淡出而不是一帧消失`() {
        val afterOneFrame = WarpRedshiftCurtain.fadeStep(1f, 0f, 1f / 60f)
        assertTrue("一帧不能把红移抹掉（剩 ${"%.3f".format(afterOneFrame)}）", afterOneFrame > 0.9f)

        val half = WarpRedshiftCurtain.fadeStep(1f, 0f, WarpRedshiftCurtain.FADE_SECONDS * 0.5f)
        assertEquals("淡出必须是线性的", 0.5f, half, 0.02f)

        var fade = 1f
        var frames = 0
        while (fade > 0f && frames < 1000) {
            fade = WarpRedshiftCurtain.fadeStep(fade, 0f, 1f / 60f)
            frames++
        }
        assertTrue("必须在淡出时长内归零（帧数=$frames）", frames <= 40)
        assertEquals("归零之后不能再变负", 0f, fade, 1e-6f)

        val full = WarpRedshiftCurtain.build(ThrottleTier.JUMP_GALACTIC, phaseSeconds = 1f, fade = 1f)
        val dim = WarpRedshiftCurtain.build(ThrottleTier.JUMP_GALACTIC, phaseSeconds = 1f, fade = 0.3f)
        assertTrue("淡出中的红移必须更暗", totalBrightness(dim) < totalBrightness(full) * 0.6f)
    }

    // ---- 换档过渡 ----

    /**
     * 需求"换档 2 秒内渐变、不许突变"的锁。
     *
     * 三件事一起锁：
     * 1. **单帧不许跳完**（60 fps 一帧要远远到不了目标）；
     * 2. **2 秒必须到位**；
     * 3. **色相与亮度互不借道**（色相走三通道 + β 插值，峰值亮度是独立的量）。
     */
    @Test
    fun `换档后外观两秒内渐变而不是突变`() {
        val low = WarpRedshiftCurtain.tuningOf(ThrottleTier.JUMP_SECTOR)
        val high = WarpRedshiftCurtain.tuningOf(ThrottleTier.JUMP_OBSERVABLE)

        val oneFrame = WarpRedshiftCurtain.approachTuning(low, high, 1f / 60f)
        assertTrue(
            "一帧不许把噪声深度拉到目标（${"%.3f".format(oneFrame.noiseDepth)} → 目标 ${"%.3f".format(high.noiseDepth)}）",
            oneFrame.noiseDepth < low.noiseDepth + (high.noiseDepth - low.noiseDepth) * 0.05f,
        )
        // 色相由 β 经相对论多普勒算出，恒星级以上的前向色相已落在 sRGB 边界，
        // 所以"色相有没有跳"改看 β 有没有一帧走完。
        assertTrue(
            "一帧的 β 也不能跳完（${"%.4f".format(oneFrame.beta)} → 目标 ${"%.4f".format(high.beta)}）",
            oneFrame.beta < low.beta + (high.beta - low.beta) * 0.05f,
        )

        var tuning = low
        var frames = 0
        while (tuning != high && frames < 600) {
            tuning = WarpRedshiftCurtain.approachTuning(tuning, high, 1f / 60f)
            frames++
        }
        // 允许多出**一帧**：限速推进是逐帧累加的，浮点误差会让最后一帧刚好差一点点，
        // 语义上仍是"2 秒内"（2.017 s），不是设计的偏差。
        val elapsedSeconds = frames / 60f
        assertTrue(
            "必须在 ${WarpRedshiftCurtain.TRANSITION_SECONDS} 秒内到位（实际 ${"%.3f".format(elapsedSeconds)} s）",
            elapsedSeconds <= WarpRedshiftCurtain.TRANSITION_SECONDS + 1f / 60f,
        )
        assertEquals("到位后必须是目标值", high, tuning)
    }

    @Test
    fun `过渡只按时间走 不受色相影响`() {
        val low = WarpRedshiftCurtain.tuningOf(ThrottleTier.JUMP_SECTOR)
        val high = WarpRedshiftCurtain.tuningOf(ThrottleTier.JUMP_OBSERVABLE)
        val mid = WarpRedshiftCurtain.approachTuning(low, high, 0.1f)
        val expectedPeak =
            low.peakStrength +
                (high.peakStrength - low.peakStrength) * (0.1f / WarpRedshiftCurtain.TRANSITION_SECONDS)
        assertEquals("峰值亮度只按时间走", expectedPeak, mid.peakStrength, 1e-4f)
        val expectedSpeed =
            low.scrollSpeedRadPerSecond +
                (high.scrollSpeedRadPerSecond - low.scrollSpeedRadPerSecond) * (0.1f / WarpRedshiftCurtain.TRANSITION_SECONDS)
        assertEquals("滚动速度只按时间走（相位才不会抖）", expectedSpeed, mid.scrollSpeedRadPerSecond, 1e-3f)
    }

    // ---- 两片交替重建游标（2026-12-10 回归锁） ----

    /**
     * 交替方向必须**严格相反**：前 → 后 → 前 → 后。
     *
     * 锁的是 2026-12-10 的实际缺陷：组合根里写成 `rearSide = built && !frontLast`，
     * 后片永远轮不到，导致后片几何一直停在首帧（画面：半片不随航向变化），
     * 并且 `rearPending` 每帧为真、把间隔闸强制放行（实测重建覆盖 81% 的帧）。
     */
    @Test
    fun `交替游标按前片后片严格轮流`() {
        val turn = WarpRedshiftCurtain.HalfTurn()
        assertFalse("首建必须是前片", turn.next())
        turn.record(rearSide = false)
        assertTrue("前片之后必须轮到后片", turn.next())
        turn.record(rearSide = true)
        assertFalse("后片之后必须轮到前片", turn.next())
        turn.record(rearSide = false)
        assertTrue("前片之后必须轮到后片（第二循环）", turn.next())
        turn.record(rearSide = true)
        assertFalse("两个来回之后仍必须严格交替", turn.next())
    }

    @Test
    fun `后片没建过才强制补齐`() {
        val turn = WarpRedshiftCurtain.HalfTurn()
        val firstSide = turn.next()
        assertFalse("首建是前片", firstSide)
        assertTrue("后片未建时必须强制补齐", turn.rearPending(firstSide))
        turn.record(rearSide = firstSide)
        val secondSide = turn.next()
        assertTrue("第二帧必须轮到后片", secondSide)
        assertFalse("后片建过之后不许再强制放行", turn.rearPending(secondSide))
        turn.record(rearSide = secondSide)
        assertTrue("后片应已标记为建过", turn.rearBuilt)
    }

    @Test
    fun `退场复位后重新从前片开始`() {
        val turn = WarpRedshiftCurtain.HalfTurn()
        turn.record(rearSide = false)
        turn.record(rearSide = true)
        turn.reset()
        assertFalse("复位后首建必须回到前片", turn.next())
        assertFalse("复位后后片视为未建，下一帧要补齐", turn.rearBuilt)
        assertTrue("复位后必须重新强制补齐后片", turn.rearPending(currentRearSide = false))
    }

    // ---- 工具 ----

    /**
     * 沿一条射线数"噪声穿过 0.5"的次数。
     *
     * @param pointAt 参数 `t ∈ [0,1]` → 射线上的点（方向不必是单位向量，噪声只认分量）
     */
    private fun zeroCrossings(pointAt: (Float) -> Vec3): Int {
        val samples = 400
        var crossings = 0
        var previous = WarpRedshiftCurtain.noiseAt(pointAt(0f), 0f) - 0.5f
        for (index in 1..samples) {
            val current = WarpRedshiftCurtain.noiseAt(pointAt(index / samples.toFloat()), 0f) - 0.5f
            if ((previous >= 0f) != (current >= 0f)) crossings++
            previous = current
        }
        return crossings
    }

    /** 前方那一片的圈均亮度，下标 `0..MAIN_RING_COUNT-1`。 */
    private fun ringBrightness(geometry: WarpRedshiftCurtain.Geometry): FloatArray {
        val sectors = WarpRedshiftCurtain.SECTORS_PER_RING
        return FloatArray(WarpRedshiftCurtain.MAIN_RING_COUNT) { ring ->
            var sum = 0f
            for (sector in 0 until sectors) {
                sum += brightness(geometry.colors[ring * sectors + sector])
            }
            sum / sectors
        }
    }

    /** 某一圈所有顶点的极角（度）。 */
    private fun ringAngles(geometry: WarpRedshiftCurtain.Geometry, ring: Int): List<Double> {
        val sectors = WarpRedshiftCurtain.SECTORS_PER_RING
        val start = ring * sectors
        return (0 until sectors).map { sector -> angleFromAxisDeg(geometry.positions[start + sector]).toDouble() }
    }

    /** 顶点色里最大的通道（`0..255`）：加法混合下它就等于"这一点的亮度"。 */
    private fun brightness(rgb: Int): Float =
        maxOf((rgb shr 16) and 0xFF, (rgb shr 8) and 0xFF, rgb and 0xFF).toFloat()

    /** 整片壳的总亮度（判断淡出用）。 */
    private fun totalBrightness(geometry: WarpRedshiftCurtain.Geometry): Float =
        geometry.colors.sumOf { brightness(it).toDouble() }.toFloat()

    /** 位置与轴的夹角（度）：取绝对值，前 / 后两片都能用。 */
    private fun angleFromAxisDeg(position: Vec3): Float =
        Math.toDegrees(
            atan2(
                sqrt(position.x * position.x + position.y * position.y).toDouble(),
                abs(position.z).toDouble(),
            ),
        ).toFloat()
}

package com.spacetraveler.warp

import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * 红移 / 蓝移遮罩（需求 2 / 4、BUG-0105、2026-11-16 四条观感改动）的纯函数锁。
 *
 * 遮罩是"顶点色 + 加法混合"的几何，不碰渲染就能断言四件事：
 *
 * 1. **形状**：顶点贴在梭壁上，只覆盖前后两个锥，梭形中段是空的；
 * 2. **没有外圈**：只有主环、没有泼洒环 —— 边缘之外不许再出现更亮的几何；
 * 3. **亮度分布**：中心是"高原"而不是尖点、径向平滑降到边缘全黑（加法下的"透明"），
 *    中心只到峰值的一半左右（否则加法会把后面的星系模型洗白）；
 * 4. **档位与过渡**：档越高边缘拉得越开（25°→69°）、破碎越大、波浪越快，
 *    边缘是多频**不规则**波纹（没有可数的瓣）；换档后外观按 2 秒限速逼近，
 *    **单帧不许跳完**。
 *
 * 顶点排列约定：一片遮罩内按 `圈号 × SECTORS_PER_RING + 扇区号` 排列，
 * 一共 `MAIN_RING_COUNT` 圈（`t = 0` 轴心 → `t = 1` 边缘），**没有泼洒圈**。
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

    @Test
    fun `顶点数等于两片遮罩的预算`() {
        val geometry = WarpRedshiftCurtain.build(ThrottleTier.JUMP_GALACTIC, phaseSeconds = 1.7f, fade = 1f)
        assertEquals("前蓝 + 后红 = 两片", WarpRedshiftCurtain.VERTEX_COUNT * 2, geometry.positions.size)
        assertEquals("每片 2 个三角形一段", WarpRedshiftCurtain.TRIANGLE_COUNT * 2 * 3, geometry.indices.size)
        assertEquals("颜色与顶点一一对应", geometry.positions.size, geometry.colors.size)
    }

    @Test
    fun `淡出到零时没有几何`() {
        val geometry = WarpRedshiftCurtain.build(ThrottleTier.JUMP_SECTOR, phaseSeconds = 0f, fade = 0f)
        assertTrue("fade = 0 必须是空网格（不要留一份全黑的加法层）", geometry.isEmpty)
    }

    @Test
    fun `没有泼洒外圈 顶点只由主环构成`() {
        val geometry = WarpRedshiftCurtain.build(ThrottleTier.JUMP_OBSERVABLE, phaseSeconds = 3.3f, fade = 1f)
        val perHalf = WarpRedshiftCurtain.MAIN_RING_COUNT * WarpRedshiftCurtain.SECTORS_PER_RING
        assertEquals(
            "一片遮罩只许有主环顶点（多的就是被删掉的泼洒外圈）",
            perHalf * 2,
            geometry.positions.size,
        )
        assertEquals("常量也要与主环一致", WarpRedshiftCurtain.VERTEX_COUNT, perHalf)
    }

    @Test
    fun `边缘之外没有更亮的几何`() {
        // 需求"去掉外圈"的可观察形式：边缘那一圈之外，不许再有比它更亮的顶点。
        // 旧实现里泼洒第一圈亮度 0.37×peak，而边缘是 0 —— 那就是截图里那圈亮边框。
        val geometry = WarpRedshiftCurtain.build(ThrottleTier.JUMP_OBSERVABLE, phaseSeconds = 2.9f, fade = 1f)
        val sectors = WarpRedshiftCurtain.SECTORS_PER_RING
        val edgeStart = (WarpRedshiftCurtain.MAIN_RING_COUNT - 1) * sectors
        val edgeBrightness =
            (0 until sectors).map { brightness(geometry.colors[edgeStart + it]) }.average().toFloat()
        assertTrue("边缘本身必须近乎全黑（实际=${"%.1f".format(edgeBrightness)}）", edgeBrightness < 3f)
    }

    @Test
    fun `越靠轴心越亮且边缘全黑`() {
        val tier = ThrottleTier.JUMP_GALACTIC
        val geometry = WarpRedshiftCurtain.build(tier, phaseSeconds = 3.1f, fade = 1f)
        val ringAverage = ringBrightness(geometry)

        val axisRing = ringAverage.first()
        val middleRing = ringAverage[WarpRedshiftCurtain.MAIN_RING_COUNT / 2]
        val edgeRing = ringAverage[WarpRedshiftCurtain.MAIN_RING_COUNT - 1]
        assertTrue("轴心必须明显亮（实际=$axisRing）", axisRing > 40f)
        assertTrue("中间环要暗于轴心（轴心=$axisRing 中间=$middleRing）", middleRing < axisRing)
        assertTrue(
            "边缘必须淡到全黑（实际=$edgeRing）",
            edgeRing < axisRing * 0.05f,
        )
    }

    @Test
    fun `亮度随圈号单调下降`() {
        val tier = ThrottleTier.JUMP_GROUP
        val geometry = WarpRedshiftCurtain.build(tier, phaseSeconds = 2.4f, fade = 1f)
        val ringAverage = ringBrightness(geometry)
        for (ring in 1 until WarpRedshiftCurtain.MAIN_RING_COUNT) {
            assertTrue(
                "第 $ring 圈必须比上一圈暗（${ringAverage[ring - 1]} → ${ringAverage[ring]}）",
                ringAverage[ring] <= ringAverage[ring - 1] * 1.02f,
            )
        }
    }

    @Test
    fun `整体亮度比旧版低三成`() {
        // 旧表首档 0.55、顶档 0.95；需求"透明度增加 30%" ⇒ 乘 0.7。
        assertEquals(
            "首档峰值必须是 0.55 × 0.7",
            0.55f * WarpRedshiftCurtain.OPACITY_SCALE,
            WarpRedshiftCurtain.peakStrength(ThrottleTier.JUMP_SECTOR),
            1e-4f,
        )
        assertEquals(
            "顶档峰值必须是 0.95 × 0.7",
            0.95f * WarpRedshiftCurtain.OPACITY_SCALE,
            WarpRedshiftCurtain.peakStrength(ThrottleTier.JUMP_OBSERVABLE),
            1e-4f,
        )
    }

    @Test
    fun `边缘极角从二十五度拉到六十九度`() {
        assertEquals(
            "最低疾驰档边缘 25°",
            25f,
            WarpRedshiftCurtain.rimAngleDegOf(ThrottleTier.JUMP_SECTOR),
            0.01f,
        )
        assertEquals(
            "顶档边缘 69°",
            69f,
            WarpRedshiftCurtain.rimAngleDegOf(ThrottleTier.JUMP_OBSERVABLE),
            0.01f,
        )
        shearTiers.zipWithNext().forEach { (low, high) ->
            assertTrue(
                "${high.titleZh} 的边缘必须比 ${low.titleZh} 更开",
                WarpRedshiftCurtain.rimAngleDegOf(high) > WarpRedshiftCurtain.rimAngleDegOf(low),
            )
        }
    }

    @Test
    fun `边缘顶点夹角等于边缘极角乘破碎上限`() {
        val tier = ThrottleTier.JUMP_OBSERVABLE
        val geometry = WarpRedshiftCurtain.build(tier, phaseSeconds = 5.3f, fade = 1f)
        val breakup = WarpRedshiftCurtain.edgeBreakupOf(tier)
        val rimAngle = WarpRedshiftCurtain.rimAngleDegOf(tier)
        val limitDeg = rimAngle * (1f + breakup) + 0.5f
        val perHalf = WarpRedshiftCurtain.MAIN_RING_COUNT * WarpRedshiftCurtain.SECTORS_PER_RING
        val frontHalf = geometry.positions.take(perHalf)
        frontHalf.forEach { position ->
            val angle = angleFromAxisDeg(position)
            assertTrue("顶点必须在 边缘×(1+破碎) 以内（实际=${"%.2f".format(angle)}° > ${"%.2f".format(limitDeg)}°）", angle <= limitDeg)
        }
        // 边缘那一圈的平均角必须接近 rimAngle（不是旧版的固定 15°）
        val sectors = WarpRedshiftCurtain.SECTORS_PER_RING
        val edgeStart = (WarpRedshiftCurtain.MAIN_RING_COUNT - 1) * sectors
        val edgeMean = (0 until sectors).map { angleFromAxisDeg(frontHalf[edgeStart + it]) }.average()
        assertTrue(
            "边缘圈平均角必须接近边缘极角（实际=${"%.2f".format(edgeMean)}° 目标=${"%.2f".format(rimAngle)}°）",
            abs(edgeMean - rimAngle) < rimAngle * breakup * 0.6,
        )
    }

    @Test
    fun `梭形中段没有遮罩`() {
        val geometry = WarpRedshiftCurtain.build(ThrottleTier.JUMP_OBSERVABLE, phaseSeconds = 0f, fade = 1f)
        val nearest = geometry.positions.minOf { it.length() }
        assertTrue("眼睛附近（梭形中段、横向）必须是空的（最近顶点=${"%.2f".format(nearest)} m）", nearest > 1f)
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
                    "${tier.titleZh} 的遮罩顶点必须在梭内或壁上（u²=${"%.3f".format(normalized)}）",
                    normalized <= 1.02f,
                )
            }
        }
    }

    /**
     * 需求 4 的**几何级**锁：档越高，边缘起伏越大、边缘拉得越开。
     *
     * ## 为什么不能只锁参数表
     *
     * "参数单调"那条只证明表格是递增的，不证明这些参数**真的进了顶点**
     * （曾经出现过"参数改了、几何没读"的形态）。这条从顶点反算：
     *
     * - **破碎**：边缘那一圈顶点到轴的夹角，在 40 个扇区上的标准差。
     *   顶档破碎是 `0.36`、星区档是 `0.08`，标准差的比值必须同量级放大；
     * - **拉伸**：边缘圈离轴的夹角均值，顶档必须显著大于星区档。
     */
    @Test
    fun `档越高边缘起伏越大且边缘拉得更开`() {
        val low = WarpRedshiftCurtain.build(ThrottleTier.JUMP_SECTOR, phaseSeconds = 1.3f, fade = 1f)
        val high = WarpRedshiftCurtain.build(ThrottleTier.JUMP_OBSERVABLE, phaseSeconds = 1.3f, fade = 1f)

        val lowWobble = rimWobbleDegrees(low)
        val highWobble = rimWobbleDegrees(high)
        assertTrue(
            "顶档的边缘必须明显更破碎（星区=${"%.2f".format(lowWobble)}° 顶档=${"%.2f".format(highWobble)}°）",
            highWobble > lowWobble * 2.5f,
        )

        val lowMean = rimMeanAngleDeg(low)
        val highMean = rimMeanAngleDeg(high)
        assertTrue(
            "顶档的边缘必须显著更开（星区=${"%.1f".format(lowMean)}° 顶档=${"%.1f".format(highMean)}°）",
            highMean > lowMean * 2f,
        )
    }

    @Test
    fun `档位越高破碎越大波浪越快`() {
        var previousBreakup = -1f
        var previousSpeed = -1f
        var previousPeak = -1f
        shearTiers.forEach { tier ->
            val breakup = WarpRedshiftCurtain.edgeBreakupOf(tier)
            val speed = WarpRedshiftCurtain.waveSpeedRadPerSecond(tier)
            val peak = WarpRedshiftCurtain.peakStrength(tier)
            assertTrue("${tier.titleZh} 的边缘必须更破碎", breakup > previousBreakup)
            assertTrue("${tier.titleZh} 的波浪必须更快", speed > previousSpeed)
            assertTrue("${tier.titleZh} 的亮度不能倒退", peak >= previousPeak)
            previousBreakup = breakup
            previousSpeed = speed
            previousPeak = peak
        }
    }

    @Test
    fun `边缘是多频不规则波纹 没有可数的瓣`() {
        // 2026-11-16 晚需求：取消固定 6 瓣，"边缘依然拉长层次不齐"。
        // 判据三条：①最强角向分量不是 6；②没有任何单一瓣数占绝对主导（能量占比 < 62%）；
        // ③相邻扇区的起伏不相等（层次不齐 ⇒ 极角差的标准差明显大于 0）。
        val geometry = WarpRedshiftCurtain.build(ThrottleTier.JUMP_OBSERVABLE, phaseSeconds = 0f, fade = 1f)
        val sectors = WarpRedshiftCurtain.SECTORS_PER_RING
        val edgeStart = (WarpRedshiftCurtain.MAIN_RING_COUNT - 1) * sectors
        val angles =
            (0 until sectors).map { sector ->
                angleFromAxisDeg(geometry.positions[edgeStart + sector])
            }
        val mean = angles.average()
        val centered = angles.map { it - mean }
        fun energyOf(branches: Int): Double {
            val cosine = centered.indices.sumOf { index -> centered[index] * kotlin.math.cos(2.0 * Math.PI * branches * index / sectors) }
            val sine = centered.indices.sumOf { index -> centered[index] * kotlin.math.sin(2.0 * Math.PI * branches * index / sectors) }
            return cosine * cosine + sine * sine
        }
        val candidates = (2..18).toList()
        val strongest = candidates.maxBy { energyOf(it) }
        val total = candidates.sumOf { energyOf(it) }
        assertTrue(
            "取消 6 瓣之后最强分量不许还是 6（实际=$strongest）",
            strongest != 6,
        )
        assertTrue(
            "不许有单一瓣数占绝对主导（最强=$strongest 占比=${"%.2f".format(energyOf(strongest) / total)}）",
            energyOf(strongest) / total < 0.62,
        )
        val steps = angles.zipWithNext { a, b -> abs(b - a) }.toFloatArray()
        val stepMean = steps.average().toFloat()
        val stepDeviation =
            sqrt(steps.sumOf { step -> ((step - stepMean) * (step - stepMean)).toDouble() } / steps.size).toFloat()
        assertTrue(
            "相邻扇区的起伏必须不相等，才是层次不齐（极角差标准差=${"%.3f".format(stepDeviation)}°）",
            stepDeviation > stepMean * 0.35f,
        )
    }

    @Test
    fun `中心亮度有绝对上限 不会把星系洗白`() {
        // 加法混合不遮挡，但中心太亮会把后面的星系模型叠到饱和（用户："中心点透明度不足"）。
        // 判据：高档中心 = 绝对上限；低档本来就低于上限 ⇒ 不压（否则低档等于消失）。
        val sectors = WarpRedshiftCurtain.SECTORS_PER_RING
        fun centerBrightness(tier: ThrottleTier): Float {
            val geometry = WarpRedshiftCurtain.build(tier, phaseSeconds = 3.7f, fade = 1f)
            return (0 until sectors).map { brightness(geometry.colors[it]) }.average().toFloat()
        }
        val high = centerBrightness(ThrottleTier.JUMP_OBSERVABLE)
        assertEquals(
            "顶档中心必须正好落在绝对上限（实际=${"%.1f".format(high)}）",
            WarpRedshiftCurtain.CENTER_BRIGHTNESS_CEILING * 255f,
            high,
            2f,
        )
        val lowPeak = WarpRedshiftCurtain.peakStrength(ThrottleTier.JUMP_SECTOR)
        assertTrue(
            "首档峰值本来就低于上限，中心不该再压",
            WarpRedshiftCurtain.centerFractionOf(ThrottleTier.JUMP_SECTOR) > 0.99f,
        )
        val low = centerBrightness(ThrottleTier.JUMP_SECTOR)
        assertEquals(
            "首档中心必须等于它自己的峰值（实际=${"%.1f".format(low)} 峰值=${"%.1f".format(lowPeak * 255f)}）",
            lowPeak * 255f,
            low,
            2f,
        )
    }

    @Test
    fun `径向亮度从中心到边缘无级下降且没有台阶`() {
        // "类似高度场的渐变（无级渐变，不突变）"：圈均亮度单调不升，且相邻圈的落差没有突刺。
        val geometry = WarpRedshiftCurtain.build(ThrottleTier.JUMP_GROUP, phaseSeconds = 1.9f, fade = 1f)
        val ringAverage = ringBrightness(geometry)
        for (ring in 1 until WarpRedshiftCurtain.MAIN_RING_COUNT) {
            assertTrue(
                "第 $ring 圈不许比上一圈亮（${ringAverage[ring - 1]} → ${ringAverage[ring]}）",
                ringAverage[ring] <= ringAverage[ring - 1] * 1.02f,
            )
        }
        val drops = (1 until WarpRedshiftCurtain.MAIN_RING_COUNT).map { ring ->
            ringAverage[ring - 1] - ringAverage[ring]
        }
        val dropMean = drops.average().toFloat()
        assertTrue(
            "圈间落差必须有实质变化（无级 ⇒ 不是等距台阶），最大落差 ${"%.2f".format(drops.max())} 均值 ${"%.2f".format(dropMean)}",
            drops.max() > dropMean * 1.15f,
        )
    }

    @Test
    fun `降档时遮罩按秒淡出而不是一帧消失`() {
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
        assertTrue("淡出中的遮罩必须更暗", totalBrightness(dim) < totalBrightness(full) * 0.6f)
    }

    @Test
    fun `波浪相位推进会让边缘形状变化`() {
        val tier = ThrottleTier.JUMP_SUPERCLUSTER
        val first = WarpRedshiftCurtain.build(tier, phaseSeconds = 0f, fade = 1f)
        val later = WarpRedshiftCurtain.build(tier, phaseSeconds = 0.7f, fade = 1f)
        var maxDelta = 0f
        first.positions.indices.forEach { index ->
            val a = first.positions[index]
            val b = later.positions[index]
            maxDelta = maxOf(maxDelta, abs(a.x - b.x) + abs(a.y - b.y) + abs(a.z - b.z))
        }
        assertTrue("相位推进必须让遮罩形状真的变（最大位移=${"%.3f".format(maxDelta)} m）", maxDelta > 0.01f)
    }

    /**
     * 需求"换档 2 秒内渐变、不许突变"的锁。
     *
     * 三件事一起锁：
     * 1. **单帧不许跳完**（60 fps 一帧要远远到不了目标）；
     * 2. **2 秒必须到位**（满量程两档之间）；
     * 3. **色相与透明度互不借道**（色相走的是三通道插值，峰值亮度是独立的量）。
     */
    @Test
    fun `换档后外观两秒内渐变而不是突变`() {
        val low = WarpRedshiftCurtain.tuningOf(ThrottleTier.JUMP_SECTOR)
        val high = WarpRedshiftCurtain.tuningOf(ThrottleTier.JUMP_OBSERVABLE)

        val oneFrame = WarpRedshiftCurtain.approachTuning(low, high, 1f / 60f)
        assertTrue(
            "一帧不许把边缘拉到目标（${"%.2f".format(oneFrame.rimAngleDeg)}° → 目标 ${"%.1f".format(high.rimAngleDeg)}°）",
            oneFrame.rimAngleDeg < low.rimAngleDeg + (high.rimAngleDeg - low.rimAngleDeg) * 0.05f,
        )
        // 2026-12-06：色相改为由 β 经相对论多普勒算出（`RelativisticDoppler`），
        // 而恒星级以上的前向色相已经落在 sRGB 边界（同一个值）⇒ "色相有没有跳"
        // 改看 β 有没有一帧走完。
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
    fun `过渡只改色相不改峰值亮度的语义`() {
        // "色彩改变透明度不变"：色相走三通道插值，而 peakStrength 自己按同一条 2 s 规则走，
        // 不会出现"为了改颜色把亮度也拉走"的耦合。
        val low = WarpRedshiftCurtain.tuningOf(ThrottleTier.JUMP_SECTOR)
        val high = WarpRedshiftCurtain.tuningOf(ThrottleTier.JUMP_OBSERVABLE)
        val mid = WarpRedshiftCurtain.approachTuning(low, high, 0.1f)
        val expectedPeak =
            low.peakStrength +
                (high.peakStrength - low.peakStrength) * (0.1f / WarpRedshiftCurtain.TRANSITION_SECONDS)
        assertEquals("峰值亮度只按时间走，不受色相影响", expectedPeak, mid.peakStrength, 1e-4f)
    }

    /** 前方那一片的主环亮度（按圈取平均），下标 `0..MAIN_RING_COUNT-1`。 */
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

    /** 顶点色里最大的通道（`0..255`）：加法混合下它就等于"这一点的亮度"。 */
    private fun brightness(rgb: Int): Float =
        maxOf((rgb shr 16) and 0xFF, (rgb shr 8) and 0xFF, rgb and 0xFF).toFloat()

    /** 整片遮罩的总亮度（判断淡出用）。 */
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

    /** 前方边缘圈各顶点夹角（度）。 */
    private fun rimAngles(geometry: WarpRedshiftCurtain.Geometry): List<Float> {
        val sectors = WarpRedshiftCurtain.SECTORS_PER_RING
        val first = (WarpRedshiftCurtain.MAIN_RING_COUNT - 1) * sectors
        return (0 until sectors).map { sector -> angleFromAxisDeg(geometry.positions[first + sector]) }
    }

    /** 前方边缘圈夹角的**标准差**（度）：它是"边缘有多破碎"的几何度量。 */
    private fun rimWobbleDegrees(geometry: WarpRedshiftCurtain.Geometry): Float {
        if (geometry.isEmpty) return 0f
        val angles = rimAngles(geometry)
        val mean = angles.average().toFloat()
        val variance = angles.sumOf { angle -> ((angle - mean) * (angle - mean)).toDouble() } / angles.size
        return sqrt(variance).toFloat()
    }

    /** 前方边缘圈夹角的**均值**（度）：它是"边缘拉到多开"的几何度量。 */
    private fun rimMeanAngleDeg(geometry: WarpRedshiftCurtain.Geometry): Float {
        if (geometry.isEmpty) return 0f
        return rimAngles(geometry).average().toFloat()
    }

    // ---- 两片交替重建游标（2026-12-10 回归锁） ----

    /**
     * 交替方向必须**严格相反**：前 → 后 → 前 → 后。
     *
     * 锁的是 2026-12-10 的实际缺陷：组合根里写成 `rearSide = built && !frontLast`，
     * 后片永远轮不到，导致后片几何一直停在首帧（画面：红幕半片不随航向变化），
     * 并且 `rearPending` 每帧为真、把间隔闸强制放行（实测重建覆盖 81% 的帧）。
     */
    @Test
    fun `交替游标按前片后片严格轮流`() {
        val turn = WarpRedshiftCurtain.HalfTurn()
        // 首建走前片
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

    /** 后片补齐判据：只有"还没建过后片"才强制放行，建过之后不再强制。 */
    @Test
    fun `后片没建过才强制补齐`() {
        val turn = WarpRedshiftCurtain.HalfTurn()
        val firstSide = turn.next()
        assertFalse("首建是前片", firstSide)
        // 首帧建完前片：后片还没建 ⇒ 下一帧要强制补齐
        assertTrue("后片未建时必须强制补齐", turn.rearPending(firstSide))
        turn.record(rearSide = firstSide)
        // 第二帧建完后片：不再需要强制
        val secondSide = turn.next()
        assertTrue("第二帧必须轮到后片", secondSide)
        assertFalse("后片建过之后不许再强制放行", turn.rearPending(secondSide))
        turn.record(rearSide = secondSide)
        assertTrue("后片应已标记为建过", turn.rearBuilt)
    }

    /** 退场复位：下一次进入疾驰档必须重新从前片开始（前片承载蓝移主色）。 */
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
}

package com.spacetraveler.surface

import com.spacetraveler.celestial.appearance.CloudField
import com.spacetraveler.math.MutableLinearRgb
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 体积云的三条纯函数判据：**垂直剖面**、**体积密度**、**顶点色的面积平均**。
 *
 * ## 为什么这些必须单独测
 *
 * 云被四条路径画（T1 顶点色、T2 CPU 光栅、T2 GPU 窗面、T3 天空穹顶），
 * 它们读同一份 `CloudField`。一旦剖面或密度写错，四条路径会**一起**错，
 * 而模拟器截图只能看出"云不对"，分不清是剖面、消光还是步数的问题。
 *
 * 另一半是 [BUG-0156](../docs/bugs/BUG-0156-cloud-edge-polygon-cell-aliasing.md) 根因 B 的回归锁：
 * T1 球面代理的顶点间距 4.3°（≈478 km）比包络带一格（290 km）还大，
 * 逐顶点单点采样会把云系采成花斑，云的轮廓就是三角形边。
 * 这里用"顶点色线性插值 vs 真实面积平均"的偏差量化它 —— 也就是人眼看到的那条边。
 */
class CloudFieldVolumeTest {

    /** 地球半径（米）：剖面与消光的判据都以它为准。 */
    private val earthRadiusM = 6_371_000.0

    /** 云场种子（判据不依赖具体种子，但必须是固定的一个）。 */
    private val testSeed = 987_654L

    // ─── 垂直剖面 ─────────────────────────────────────────────────────────

    @Test
    fun `垂直剖面在云带外恒为零`() {
        assertEquals(0.0, CloudField.verticalProfile(0.0), 0.0)
        assertEquals(0.0, CloudField.verticalProfile(CloudField.VOLUME_BASE_ALTITUDE_M), 0.0)
        assertEquals(0.0, CloudField.verticalProfile(CloudField.VOLUME_TOP_ALTITUDE_M), 0.0)
        assertEquals(0.0, CloudField.verticalProfile(50_000.0), 0.0)
        assertEquals("NaN 必须当成 0 处理，不能污染下游", 0.0, CloudField.verticalProfile(Double.NaN), 0.0)
    }

    /**
     * 峰值必须落在**主积云层**（6 km，`SHELL_ALPHA_MAX[1] = 0.92`）。
     *
     * 这条锁的是"球壳那套常量没有白留"：剖面就是从四层壳的高与 alpha 推出来的，
     * 一旦有人把中心或峰值写错，云的厚度与浓淡会整体偏一个档。
     */
    @Test
    fun `垂直剖面峰值落在主积云层`() {
        val peakAltitudeM = 6_000.0
        assertEquals(
            "6 km 主层的剖面峰值必须等于该壳的 alpha 上限",
            CloudField.SHELL_ALPHA_MAX[1],
            CloudField.verticalProfile(peakAltitudeM),
            1e-9,
        )
        var maxValue = 0.0
        var maxAltitudeM = 0.0
        var altitudeM = CloudField.VOLUME_BASE_ALTITUDE_M
        while (altitudeM < CloudField.VOLUME_TOP_ALTITUDE_M) {
            val value = CloudField.verticalProfile(altitudeM)
            if (value > maxValue) {
                maxValue = value
                maxAltitudeM = altitudeM
            }
            altitudeM += 10.0
        }
        assertEquals("剖面最高处必须仍是 6 km 层", peakAltitudeM, maxAltitudeM, 10.0)
    }

    /**
     * 剖面沿高度必须连续（无台阶）：1 m 步长下的最大变化 < 0.005。
     *
     * 台阶会让云底 / 云顶出现一圈"横向的硬边" —— 这正是球壳版被换掉的原因。
     * 理论上限：主层高斯（幅 0.92、半宽 1.2 km）的最大斜率约 6.6e-4 /m，
     * 带边软起落（0.42 / 600 m）约 7e-4 /m，所以 0.005 有 7 倍余量。
     */
    @Test
    fun `垂直剖面沿高度连续`() {
        var previous = CloudField.verticalProfile(0.0)
        var maxStep = 0.0
        var altitudeM = 1.0
        while (altitudeM <= 20_000.0) {
            val value = CloudField.verticalProfile(altitudeM)
            maxStep = maxOf(maxStep, abs(value - previous))
            previous = value
            altitudeM += 1.0
        }
        assertTrue("垂直剖面在 1 m 步长上跳变 $maxStep，云的上下沿会出现台阶", maxStep < 0.005)
    }

    // ─── 体积密度 ─────────────────────────────────────────────────────────

    @Test
    fun `体积密度在云带外为零且云量为零时恒零`() {
        val sampler = CloudField.Sampler(testSeed)
        assertEquals(
            0.0,
            sampler.volumeDensity(0.0, 1.0, 0.0, 500.0, earthRadiusM, 300.0, 0.9),
            0.0,
        )
        assertEquals(
            0.0,
            sampler.volumeDensity(0.0, 1.0, 0.0, 30_000.0, earthRadiusM, 300.0, 0.9),
            0.0,
        )
        assertEquals(
            "云量 0 必须恒零（无大气天体不能出现隐形云）",
            0.0,
            sampler.volumeDensity(0.0, 1.0, 0.0, 6_000.0, earthRadiusM, 300.0, 0.0),
            0.0,
        )
    }

    /**
     * 体积密度必须**随高度变化**：这是"乘了 `(R + h) / R`"这一条的直接判据。
     *
     * 如果采样坐标只是单位方向（不按高度放大），三维噪声在垂直方向上是常量，
     * 整条云带会是一根"上下同密度的柱子" —— 云没有顶也没有底，与球壳版一样平。
     */
    @Test
    fun `体积密度沿高度有结构`() {
        val sampler = CloudField.Sampler(testSeed)
        var minValue = Double.MAX_VALUE
        var maxValue = 0.0
        var altitudeM = CloudField.VOLUME_BASE_ALTITUDE_M + 1.0
        while (altitudeM < CloudField.VOLUME_TOP_ALTITUDE_M) {
            val value = sampler.volumeDensity(0.3, 0.5, -0.81, altitudeM, earthRadiusM, 300.0, 0.9)
            minValue = minOf(minValue, value)
            maxValue = maxOf(maxValue, value)
            altitudeM += 50.0
        }
        assertTrue("云带内必须真的有密度（否则哪条路径都画不出云）", maxValue > 0.0)
        assertTrue(
            "体积密度沿高度几乎没有变化（max=$maxValue / min=$minValue）：" +
                "采样坐标没按 (R + h) / R 放大，云会是一根柱子",
            maxValue - minValue > 0.05,
        )
    }

    /**
     * 步数不同的三个版本（CPU 5 / 模拟器 8 / 真机 16）**浓淡必须对得上**。
     *
     * 差大于 0.12 就会出现"模拟器上调好的云、装到真机上变厚一层"，
     * 而两边的常量是完全一致的 —— 只有步数不同，所以只能靠这条锁。
     */
    @Test
    fun `三档步数的云不透明度对得上`() {
        val sampler = CloudField.Sampler(testSeed)
        val tiers =
            listOf(
                GpuCloudMarch.STEPS_CPU to GpuCloudMarch.LIGHT_STEPS_CPU,
                GpuCloudMarch.STEPS_LITE to GpuCloudMarch.LIGHT_STEPS_LITE,
                GpuCloudMarch.STEPS_FULL to GpuCloudMarch.LIGHT_STEPS_FULL,
            )
        var anyCloud = false
        var maxDifference = 0.0
        for (index in 0 until 25) {
            // 轨道上一小片区域里换几个方向：保证既扫到有云处也扫到晴空处。
            val x = (index % 5) * 40_000.0 - 80_000.0
            val z = (index / 5) * 40_000.0 - 80_000.0
            val eyeY = earthRadiusM + 120_000.0
            // 视线 = 天心 − 眼位（不是"背离天心"：符号写反时整片区域都是晴空）。
            val direction = normalize(-x, earthRadiusM - eyeY, -z)
            val alphas =
                tiers.map { (steps, lightSteps) ->
                    val out = MutableLinearRgb()
                    GpuCloudMarch.compositeVolumeInto(
                        sampler = sampler,
                        baseRed = 0f,
                        baseGreen = 0f,
                        baseBlue = 0f,
                        surfaceDirX = 0.0,
                        surfaceDirY = 1.0,
                        surfaceDirZ = 0.0,
                        camBodyX = x,
                        camBodyY = eyeY,
                        camBodyZ = z,
                        rayBodyX = direction[0],
                        rayBodyY = direction[1],
                        rayBodyZ = direction[2],
                        radiusM = earthRadiusM,
                        footprintM = 300.0,
                        coverage = 0.9,
                        sunDirX = 0.0,
                        sunDirY = 1.0,
                        sunDirZ = 0.0,
                        hazeRed = 0.5,
                        hazeGreen = 0.6,
                        hazeBlue = 0.8,
                        steps = steps,
                        lightSteps = lightSteps,
                        scratch = GpuCloudMarch.Scratch(),
                        out = out,
                    )
                }
            assertTrue("不透明度必须在 0–1：$alphas", alphas.all { it in 0.0..1.0 })
            if (alphas.max() > 0.0) anyCloud = true
            maxDifference = maxOf(maxDifference, alphas.max() - alphas.min())
        }
        assertTrue("这一小片区域里必须有云，否则判据不成立", anyCloud)
        assertTrue(
            "5 / 8 / 16 步的不透明度最大差 $maxDifference 超过 0.12 —— " +
                "换绘制路径时云的浓淡会跳（检查 MAX_STEP_ALPHA 与消光系数）",
            maxDifference < 0.12,
        )
    }

    // ─── 顶点色的面积平均（BUG-0156 根因 B） ──────────────────────────────

    /** 零足迹必须退化成单点采样：否则小网格会白白多付 4 次噪声。 */
    @Test
    fun `零足迹的代理密度等于包络密度`() {
        val sampler = CloudField.Sampler(testSeed)
        for (index in 0 until 100) {
            val azimuth = index * 0.0628
            val direction = normalize(cos(azimuth) * 0.8, 0.35, sin(azimuth) * 0.8)
            assertEquals(
                "足迹 0 必须退化成单点采样",
                sampler.envelopeDensity(direction[0], direction[1], direction[2], 0.7),
                sampler.proxyDensity(direction[0], direction[1], direction[2], 0.0, 0.7),
                // 1e-12：`proxyDensity` 内部会再归一次一化，除法顺序不同会差几个 ULP。
                1e-12,
            )
        }
    }

    /** 足迹越大必须越平滑：相邻采样点的跳变随足迹单调下降。 */
    @Test
    fun `代理密度随足迹变大而更平滑`() {
        val sampler = CloudField.Sampler(testSeed)
        // 云量 0.5（标称）：2026-11-26 起云量按纬度分区（`CloudLatitudeBands`），
        // 赤道的增益 1.14 ⇒ 标称 0.8 会被抬到 0.91（阈值 0.09），整条赤道饱和成
        // 一片云、任何足迹的相邻跳变都是 0.0，这条单调性判据就退化成 0 < 0。
        // 0.5 落在"有云也有晴空"的对比区间，才测得到面积平均的平滑效果。
        val coverage = 0.5
        val footprints =
            doubleArrayOf(
                0.0,
                Math.toRadians(1.0),
                SphereProxy.edgeAngleRad(SphereProxy.COARSE_SUBDIVISION),
            )
        val maximumSteps = footprints.map { footprintRad ->
            var previous = Double.NaN
            var maxStep = 0.0
            var angle = 0.0
            while (angle < 0.5) {
                val x = cos(angle)
                val z = sin(angle)
                val value = sampler.proxyDensity(x, 0.0, z, footprintRad, coverage)
                if (!previous.isNaN()) maxStep = maxOf(maxStep, abs(value - previous))
                previous = value
                angle += 1e-4
            }
            maxStep
        }
        for (index in 1 until maximumSteps.size) {
            assertTrue(
                "足迹 ${footprints[index]} 的相邻跳变 ${maximumSteps[index]} " +
                    "没有比足迹 ${footprints[index - 1]} 的 ${maximumSteps[index - 1]} 更平滑",
                maximumSteps[index] < maximumSteps[index - 1],
            )
        }
    }

    /**
     * **人眼看到的那条边**：两个相邻顶点之间按三角形线性插值出来的值，
     * 与真实面积平均值的偏差必须很小。
     *
     * 旧实现（顶点上直接采包络）在这里的偏差就是"三角形内部一片浓、相邻三角形一片淡"，
     * 屏幕上表现为被三角形边裁出来的直线段（BUG-0156 根因 B）。
     *
     * ## 判据口径
     *
     * 只在**一条**弧上取 p95 会踩到"这一段恰好整片都是云 / 都是晴"的假绿
     * （实测 30°N 那条弧上新旧都是 0.03）。所以按纬度 −60°…+60° 汇成一组再取 **p99**：
     * 真正难看的正是落在云边上的那一小撮三角形，p99 才是它们。
     *
     * 实测（2026-11-21，种子 987654，云量 0.8，780 段）：新 p99 ≈ 0.10 / 旧 p99 ≈ 0.49。
     *
     * 2026-11-26 起云量按纬度分区（`CloudLatitudeBands`）：标称 0.8 会被赤道（增益 1.14）
     * 与 ±60°（1.26）抬到饱和（有效云量 ≥0.91 ⇒ 阈值 ≤0.09），那两条纬线上的密度恒为 1、
     * 偏差恒为 0，混算会把 p99 摊平、让比值判据失效。所以只取 ±20° / ±40° 这四条
     * **有云也有晴空**的纬线，逐纬线比较。
     */
    @Test
    fun `顶点色线性插值能表达面积平均后的云`() {
        val sampler = CloudField.Sampler(testSeed)
        val footprintRad = SphereProxy.edgeAngleRad(SphereProxy.COARSE_SUBDIVISION)
        val coverage = 0.8
        val vertexCount = 60
        val arcRad = 0.60

        var measurableLatitudes = 0
        for (latitudeDeg in listOf(-40, -20, 20, 40)) {
            val newDeviations = ArrayList<Double>()
            val oldDeviations = ArrayList<Double>()
            val latitude = Math.toRadians(latitudeDeg.toDouble())
            val cosLatitude = cos(latitude)
            val sinLatitude = sin(latitude)
            for (index in 0 until vertexCount) {
                val startAngle = index * arcRad / vertexCount
                val endAngle = (index + 1) * arcRad / vertexCount
                val middleAngle = (startAngle + endAngle) * 0.5
                val start = direction(startAngle, cosLatitude, sinLatitude)
                val end = direction(endAngle, cosLatitude, sinLatitude)
                val middle = direction(middleAngle, cosLatitude, sinLatitude)

                // 新路径：顶点上是面积平均，三角形内部按线性插值 ⇒ 与中点真实平均值的偏差。
                val newStart = sampler.proxyDensity(start[0], start[1], start[2], footprintRad, coverage)
                val newEnd = sampler.proxyDensity(end[0], end[1], end[2], footprintRad, coverage)
                val newMiddle = sampler.proxyDensity(middle[0], middle[1], middle[2], footprintRad, coverage)
                newDeviations += abs(0.5 * (newStart + newEnd) - newMiddle)

                // 旧路径：顶点上单点采样 ⇒ 同一条几何下的偏差。
                val oldStart = sampler.envelopeDensity(start[0], start[1], start[2], coverage)
                val oldEnd = sampler.envelopeDensity(end[0], end[1], end[2], coverage)
                val oldMiddle = sampler.envelopeDensity(middle[0], middle[1], middle[2], coverage)
                oldDeviations += abs(0.5 * (oldStart + oldEnd) - oldMiddle)
            }

            val newP99 = percentile(newDeviations, 0.99)
            val oldP99 = percentile(oldDeviations, 0.99)
            assertTrue(
                "纬度 $latitudeDeg° 面积平均后的插值偏差 p99=$newP99 太大 —— 云边上的三角形仍会看出直线段",
                newP99 < 0.20,
            )
            // 只有旧路径真的踩到云边（p99 明显非零）的纬线才比较"改善倍数"：
            // 整条纬线都饱和时旧 p99 也是 0，比值没有意义。
            if (oldP99 > 0.05) {
                measurableLatitudes++
                assertTrue(
                    "纬度 $latitudeDeg° 面积平均没有改善插值偏差（新 p99=$newP99 / 旧 p99=$oldP99）：" +
                        "proxyDensity 的面积平均半径或采样点数不对（BUG-0156 根因 B）",
                    newP99 < oldP99 * 0.5,
                )
            }
        }
        assertTrue(
            "四条测试纬线里没有任何一条处在云边上（旧 p99 都 ≤ 0.05）—— 判据失效，" +
                "检查 `CloudLatitudeBands` 的增益是否把 ±20°/±40° 也抬成了饱和",
            measurableLatitudes >= 1,
        )
    }

    /** 球面上某一纬度、某一经向角处的单位方向（测试用）。 */
    private fun direction(angleRad: Double, cosLatitude: Double, sinLatitude: Double): DoubleArray =
        doubleArrayOf(cos(angleRad) * cosLatitude, sinLatitude, sin(angleRad) * cosLatitude)

    /** 面积平均不能改变**整体云量**：否则 T1 与 T2 的云覆盖率会对不上（换带时云变多 / 变少）。 */
    @Test
    fun `面积平均不改变整体云量`() {
        val sampler = CloudField.Sampler(testSeed)
        val footprintRad = SphereProxy.edgeAngleRad(SphereProxy.COARSE_SUBDIVISION)
        val coverage = 0.7
        val count = 2_000
        var rawSum = 0.0
        var proxySum = 0.0
        for (index in 0 until count) {
            val y = 1.0 - 2.0 * (index + 0.5) / count
            val ringRadius = sqrt(1.0 - y * y)
            val theta = index * 2.39996322972865332
            val x = cos(theta) * ringRadius
            val z = sin(theta) * ringRadius
            rawSum += sampler.envelopeDensity(x, y, z, coverage)
            proxySum += sampler.proxyDensity(x, y, z, footprintRad, coverage)
        }
        val rawMean = rawSum / count
        val proxyMean = proxySum / count
        assertEquals(
            "面积平均把整体云量从 $rawMean 改成了 $proxyMean —— 会表现为换带时云变多 / 变少",
            rawMean,
            proxyMean,
            0.03,
        )
    }

    /** 第 [fraction] 分位（0–1）；`list` 会被就地排序。 */
    private fun percentile(list: MutableList<Double>, fraction: Double): Double {
        list.sort()
        val index = (list.size * fraction).toInt().coerceIn(0, list.size - 1)
        return list[index]
    }

    /** 归一化一个方向（测试里构造视线用）。 */
    private fun normalize(x: Double, y: Double, z: Double): DoubleArray {
        val length = sqrt(x * x + y * y + z * z)
        if (length <= 0.0) return doubleArrayOf(0.0, 1.0, 0.0)
        return doubleArrayOf(x / length, y / length, z / length)
    }
}

package com.spacetraveler.surface

import com.spacetraveler.celestial.appearance.CloudField
import com.spacetraveler.math.DoubleVec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

/**
 * 贴地云穹顶顶点色的**纯函数锁**（[CloudDomeShading]，BUG-0167 §11.4）。
 *
 * 锁四件事：
 *
 * 1. **两个量都不越界**：不透明度 ∈ [0,1]、亮度 ∈ [SHADED, 1]；
 * 2. **云底真的比云顶暗**：至少存在一条视线，其亮度明显低于朝天顶的亮度
 *    （这是"加法混合做不到"的那条判据，云穹顶改成透明混合就是为了它）；
 * 3. **地平线以下 / 无云量时完全不写**（否则 vertex alpha = 0 但 RGB 会被插值拖灰边）；
 * 4. **ENU 换基正确**：天顶方向必须等于站点法线，方位 0 / 90° 分别落在北 / 东，
 *    否则贴地那一瞬天上会换一片云（"穿进大气云换了形状"）。
 */
class CloudDomeShadingTest {

    /** 地球半径（米）：与生产路径同量级，斜距 / 足迹才有正确的角度。 */
    private val earthRadiusM = 6_371_000.0

    /** 一个真实量级的落点系：任意非极区方向，ENU 由 `SurfaceGeo.enuOf` 生成。 */
    private val frame =
        SurfaceFrame(
            anchorDirection = DoubleVec3(0.3, 0.4, -0.8660254037844386).normalized(),
            bodyRadiusM = earthRadiusM,
            anchorAltitudeM = 5.0,
        )

    private val sampler = CloudField.Sampler(bodySeed = 42L)

    /** 云量取接近满云：让"这条视线有云"的判据不依赖挑种子。 */
    private val denseCoverage = 0.95

    private fun sample(elevationDeg: Double, azimuthDeg: Double, coverage: Double = denseCoverage): CloudDomeShading.Scratch {
        val scratch = CloudDomeShading.Scratch()
        CloudDomeShading.sample(
            sampler = sampler,
            frame = frame,
            elevationRad = Math.toRadians(elevationDeg),
            azimuthRad = Math.toRadians(azimuthDeg),
            coverage = coverage,
            scratch = scratch,
        )
        return scratch
    }

    @Test
    fun `不透明度与亮度都不越界`() {
        var cloudy = 0
        for (elevationDeg in 2..88 step 3) {
            for (azimuthDeg in 0 until 360 step 15) {
                val scratch = sample(elevationDeg.toDouble(), azimuthDeg.toDouble())
                assertTrue("不透明度必须在 0–1：${scratch.opacity}", scratch.opacity in 0.0..1.0)
                assertTrue("亮度必须在云底份额–1：${scratch.brightness}",
                    scratch.brightness >= CloudDomeShading.SHADED_BRIGHTNESS_SHARE - 1e-9 &&
                        scratch.brightness <= 1.0 + 1e-9,
                )
                if (scratch.opacity > 0.0) cloudy++
            }
        }
        assertTrue("满云量下必须有一片云（否则穹顶是空的）", cloudy > 0)
    }

    @Test
    fun `云底比云顶暗`() {
        // 自阴影的判据：同一片云里，被上层云压住的那部分必须比朝天顶的亮部更暗。
        // 用"最亮 − 最暗"的跨度而不是固定某一个方向：云场是程序化的，具体哪条视线最暗不该被写死。
        var darkest = 1.0
        var brightest = 0.0
        for (elevationDeg in 10..85 step 5) {
            for (azimuthDeg in 0 until 360 step 15) {
                val scratch = sample(elevationDeg.toDouble(), azimuthDeg.toDouble())
                if (scratch.opacity < 0.5) continue
                darkest = min(darkest, scratch.brightness)
                brightest = max(brightest, scratch.brightness)
            }
        }
        assertTrue("必须有足够不透明的云参与判据", darkest < 1.0 || brightest > 0.0)
        assertTrue(
            "云必须有明暗层次（最暗 $darkest / 最亮 $brightest）：平板意味着自阴影没生效",
            brightest - darkest > 0.08,
        )
        assertTrue("暗部仍必须亮于深蓝天顶", darkest >= CloudDomeShading.SHADED_BRIGHTNESS_SHARE - 1e-9)
    }

    @Test
    fun `地平线以下不写颜色`() {
        // 远云带的下沿是 1.2°（P1）：1.0° 及以下必须完全不画，2.0° 已经允许有云。
        for (elevationDeg in listOf(-30.0, -1.0, 0.0, 1.0)) {
            val scratch = sample(elevationDeg, 30.0)
            assertEquals("地平线及以下（$elevationDeg°）必须是不透明度 0", 0.0, scratch.opacity, 0.0)
            assertEquals("晴空方向亮度退回 1（不参与混合）", 1.0, scratch.brightness, 0.0)
            assertFalse(
                CloudDomeShading.sample(
                    sampler = sampler,
                    frame = frame,
                    elevationRad = Math.toRadians(elevationDeg),
                    azimuthRad = Math.toRadians(30.0),
                    coverage = denseCoverage,
                    scratch = CloudDomeShading.Scratch(),
                ),
            )
        }
    }

    @Test
    fun `无云量时不写颜色`() {
        val scratch = sample(45.0, 0.0, coverage = 0.0)
        assertEquals(0.0, scratch.opacity, 0.0)
    }

    @Test
    fun `天顶方向就是站点法线`() {
        val zenith = frame.directionOf(Math.PI / 2.0, 0.0)
        assertEquals("天顶方向必须等于站点法线（x）", frame.up.x, zenith.x, 1e-9)
        assertEquals("天顶方向必须等于站点法线（y）", frame.up.y, zenith.y, 1e-9)
        assertEquals("天顶方向必须等于站点法线（z）", frame.up.z, zenith.z, 1e-9)
    }

    @Test
    fun `方位零度朝北九十度朝东`() {
        val north = frame.directionOf(0.0, 0.0)
        assertEquals(frame.north.x, north.x, 1e-9)
        assertEquals(frame.north.y, north.y, 1e-9)
        assertEquals(frame.north.z, north.z, 1e-9)
        val east = frame.directionOf(0.0, Math.PI / 2.0)
        assertEquals(frame.east.x, east.x, 1e-9)
        assertEquals(frame.east.y, east.y, 1e-9)
        assertEquals(frame.east.z, east.z, 1e-9)
    }

    @Test
    fun `顶点足迹随仰角变大且被夹住`() {
        val zenith = CloudDomeShading.vertexFootprintM(Math.toRadians(80.0))
        val mid = CloudDomeShading.vertexFootprintM(Math.toRadians(30.0))
        val horizon = CloudDomeShading.vertexFootprintM(Math.toRadians(9.0))
        assertTrue("仰角越低足迹越大（斜距变长）", zenith < mid && mid < horizon)
        assertTrue("足迹下限 150 m：$zenith", zenith >= 150.0)
        assertTrue("足迹上限 6 km：$horizon", horizon <= 6_000.0)
    }

    // ---- P1：远云带（alpha 上限 + 门下探到 1.2°）的纯函数锁 ----

    @Test
    fun `远云带上限随仰角单调上升且地平线不饱和`() {
        // 上限曲线是"不产生白墙"的唯一保证：它必须（1）单调不减、
        // （2）地平线处明显小于 1、（3）到 24° 完全放开（不影响中高天的既有观感）。
        var previous = 0.0
        for (elevationDeg in 3..24) {
            val cap = CloudDomeShading.farBandOpacityCap(Math.toRadians(elevationDeg.toDouble()))
            assertTrue("上限必须单调不减：${elevationDeg}° → $cap", cap >= previous - 1e-12)
            assertTrue("上限不得越界：$elevationDeg° → $cap", cap in 0.0..1.0)
            previous = cap
        }
        val horizonCap = CloudDomeShading.farBandOpacityCap(Math.toRadians(3.0))
        assertEquals("地平线上限必须是 floor", CloudDomeShading.FAR_OPACITY_CAP_FLOOR, horizonCap, 1e-9)
        assertTrue("地平线上限必须远小于 1（否则就是白墙）：$horizonCap", horizonCap <= 0.5)
        val released = CloudDomeShading.farBandOpacityCap(CloudDomeShading.FAR_OPACITY_CAP_FULL_RAD)
        assertEquals("24° 起必须完全放开（不封顶）", 1.0, released, 1e-9)
        val above = CloudDomeShading.farBandOpacityCap(Math.toRadians(60.0))
        assertEquals("24° 以上恒为 1", 1.0, above, 1e-9)
    }

    @Test
    fun `远云带在地平线附近真的有云且被封顶`() {
        // 判据（调研 §9 P1）：0–8° 竖直条带的 alpha p50 落在 [0.15, 0.55]，
        // 且任何方向的 alpha 都不得超过该仰角的上限 —— 这两条同时成立才算
        // "远云存在"且"没有变成白墙"。
        val samples = ArrayList<Double>()
        var saturated = 0
        for (elevationDeg in 3..8) {
            for (azimuthDeg in 0 until 360 step 5) {
                val theta = Math.toRadians(elevationDeg.toDouble())
                val scratch = CloudDomeShading.Scratch()
                val hasCloud =
                    CloudDomeShading.sample(
                        sampler = sampler,
                        frame = frame,
                        elevationRad = theta,
                        azimuthRad = Math.toRadians(azimuthDeg.toDouble()),
                        coverage = denseCoverage,
                        scratch = scratch,
                        band = CloudDomeShading.ElevationBand.FAR_BAND,
                    )
                val cap = CloudDomeShading.farBandOpacityCap(theta)
                assertTrue(
                    "alpha 必须被仰角上限封住：${elevationDeg}° → ${scratch.opacity} > $cap",
                    scratch.opacity <= cap + 1e-9,
                )
                if (hasCloud && scratch.opacity > 0.0) samples += scratch.opacity
                if (scratch.opacity >= 0.98) saturated++
            }
        }
        assertTrue("满云量下远云带必须有云（否则门下探白做了）：${samples.size}", samples.size >= 100)
        samples.sort()
        val median = samples[samples.size / 2]
        assertTrue("远云带 alpha p50 必须落在 [0.15, 0.55]：$median", median in 0.15..0.55)
        assertEquals("远云带不允许出现饱和像素", 0, saturated)
    }

    @Test
    fun `穹顶份额在地平线回到满值`() {
        // 远云带没有粒子层，底图必须按 1.0 画；中高天退到 nearShare（粒子承担细节）。
        val nearShare = 0.2
        assertEquals("地平线份额必须是 1.0", 1.0,
            CloudDomeShading.domeAlphaShare(Math.toRadians(2.0), nearShare), 1e-9)
        assertEquals("6° 仍是 1.0", 1.0,
            CloudDomeShading.domeAlphaShare(CloudDomeShading.NEAR_SKY_FADE_LOW_RAD, nearShare), 1e-9)
        assertEquals("12° 退回 nearShare", nearShare,
            CloudDomeShading.domeAlphaShare(CloudDomeShading.NEAR_SKY_FADE_HIGH_RAD, nearShare), 1e-9)
        assertEquals("天顶恒为 nearShare", nearShare,
            CloudDomeShading.domeAlphaShare(Math.toRadians(90.0), nearShare), 1e-9)
        var previous = 1.0
        for (elevationDeg in 0..90) {
            val share = CloudDomeShading.domeAlphaShare(Math.toRadians(elevationDeg.toDouble()), nearShare)
            assertTrue("份额必须随仰角单调下降：${elevationDeg}° → $share", share <= previous + 1e-12)
            assertTrue("份额不得越界：$share", share in nearShare - 1e-9..1.0 + 1e-9)
            previous = share
        }
    }

    @Test
    fun `粒子层仍不看3到8度`() {
        // 近 / 中云带的门槛不能跟着远云带一起降：粒子在这一带会出现"近处大团"，
        // 且底图已经在画同一片云，两层叠加会把远云带压成实心白。
        for (elevationDeg in listOf(3.0, 5.0, 7.0)) {
            val scratch = CloudDomeShading.Scratch()
            val hasCloud =
                CloudDomeShading.sample(
                    sampler = sampler,
                    frame = frame,
                    elevationRad = Math.toRadians(elevationDeg),
                    azimuthRad = Math.toRadians(30.0),
                    coverage = denseCoverage,
                    scratch = scratch,
                    band = CloudDomeShading.ElevationBand.NEAR_BAND,
                )
            assertEquals("${elevationDeg}° 不在近云带里，alpha 必须是 0", 0.0, scratch.opacity, 0.0)
            assertFalse("${elevationDeg}° 不在近云带里，不该判成有云", hasCloud)
        }
    }

    @Test
    fun `远云带边缘不再有顶点级二值台阶`() {
        // 用户 2026-11-28 截图的方块台阶（2.8° × 0.45°）：远云带的 alpha 曾由**二值**判据
        // （`proxyDensity > CLEAR_SKY_GATE`）决定，相邻顶点在 0 与封顶之间直接跳变。
        // 现在改成"顶点格内的覆盖度面积平均 + smoothstep 淡入"，判据三条：
        // ① 相邻顶点的不透明度跳动不超过半格过渡的尺度；② 必须存在介于 0 与封顶之间的
        // 中间值（没有中间值就说明还在二值化）。
        // 云量取 0.80：0.6 以下整条带都是晴空、0.9 以上整条带都是实心，
        // 只有临界带附近才量得到"云影边缘"（诊断扫描：0.8 处 clear / soft / solid 三者并存）。
        val coverage = 0.80
        val rowStepRad = Math.toRadians(0.45)
        val azimuthStepRad = CloudLayer.DOME_VERTEX_FOOTPRINT_RAD
        var maxDelta = 0.0
        var softSamples = 0
        var opaqueSamples = 0
        var clearSamples = 0
        for (row in 0..8) {
            val elevationRad = Math.toRadians(2.0) + row * rowStepRad
            val cap = CloudDomeShading.farBandOpacityCap(elevationRad)
            var previous = Double.NaN
            var azimuth = 0.0
            while (azimuth < 2.0 * Math.PI) {
                val scratch = CloudDomeShading.Scratch()
                CloudDomeShading.sample(
                    sampler = sampler,
                    frame = frame,
                    elevationRad = elevationRad,
                    azimuthRad = azimuth,
                    coverage = coverage,
                    scratch = scratch,
                    band = CloudDomeShading.ElevationBand.FAR_BAND,
                    elevationStepRad = rowStepRad,
                )
                val opacity = scratch.opacity
                when {
                    opacity <= 0.01 -> clearSamples++
                    opacity >= cap - 0.02 -> opaqueSamples++
                    else -> softSamples++
                }
                if (!previous.isNaN()) maxDelta = max(maxDelta, Math.abs(opacity - previous))
                previous = opacity
                azimuth += azimuthStepRad
            }
        }
        println(
            "远云带（云量 $coverage）：晴空=$clearSamples 中间值=$softSamples 实心=$opaqueSamples " +
                "相邻最大跳变=$maxDelta",
        )
        // 二值判据下，跨过一条云影边缘就是 0 → cap 的一步跳（这一带 cap = 0.36–0.41）；
        // 覆盖度面积平均后实测最大 0.303（云量 0.8、2°–5.6°、128 方位段），阈值取 0.33。
        assertTrue("相邻顶点跳动过大，仍是台阶：$maxDelta", maxDelta <= 0.33)
        assertTrue("没有出现中间值，仍是二值判据：$softSamples", softSamples >= 20)
    }
}

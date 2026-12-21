package com.spacetraveler.surface

import com.spacetraveler.celestial.appearance.CloudField
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.math.MutableLinearRgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max

/**
 * 体积云：2D 覆盖度只在中高仰角出现、依赖种子且确定；云基色随昼夜起落；
 * 真机视线步进只进云带、覆盖度封顶、太阳高度只动亮度不动覆盖度；着色器未绑定时退回模拟器版。
 */
class CloudLayerTest {

    // —— 两版开关 ——

    @Test
    fun `真机路径在着色器未绑定时退回模拟器版`() {
        assertEquals(
            CloudPath.EMULATOR,
            CloudLayer.resolvedPath(CloudPath.DEVICE_GPU, shaderBound = false),
        )
        assertEquals(
            CloudPath.DEVICE_GPU,
            CloudLayer.resolvedPath(CloudPath.DEVICE_GPU, shaderBound = true),
        )
        assertEquals(
            CloudPath.EMULATOR,
            CloudLayer.resolvedPath(CloudPath.EMULATOR, shaderBound = true),
        )
    }

    @Test
    fun `默认走模拟器版`() {
        assertEquals(CloudPath.EMULATOR, CloudLayer.ACTIVE_PATH)
    }

    // —— 2D 覆盖度（穹顶 / 球面代理共用的"顶点足迹面积平均"契约，见 CloudLayer.coverage2D） ——

    /** 覆盖度判据统一用的采样器（云场的种子 = 天体种子）。 */
    private val coverageSampler = CloudField.Sampler(bodySeed = 1L)

    @Test
    fun `覆盖度地平线及以下恒为零`() {
        assertEquals(0f, CloudLayer.coverage2D(coverageSampler, -0.1, 0.0))
        assertEquals(0f, CloudLayer.coverage2D(coverageSampler, 0.0, 0.0))
    }

    @Test
    fun `覆盖度同一采样器同方向确定`() {
        val a = CloudLayer.coverage2D(coverageSampler, 0.6, 1.2)
        val b = CloudLayer.coverage2D(coverageSampler, 0.6, 1.2)
        assertEquals(a, b)
    }

    @Test
    fun `覆盖度换种子换一套云`() {
        // 在足够多的采样点上，不同种子的覆盖度序列不应逐点相同
        val otherSampler = CloudField.Sampler(bodySeed = 12L)
        var diff = false
        for (i in 0 until 400) {
            val azimuth = i * (2.0 * Math.PI / 400.0)
            val elevation = 0.1 + (i % 50) * 0.01
            if (CloudLayer.coverage2D(coverageSampler, elevation, azimuth) !=
                CloudLayer.coverage2D(otherSampler, elevation, azimuth)
            ) {
                diff = true
                break
            }
        }
        assertTrue(diff)
    }

    @Test
    fun `覆盖度中高仰角有成片云且值域在零到一`() {
        val elevation = Math.toRadians(40.0)
        var maxCoverage = 0f
        for (i in 0 until 400) {
            val azimuth = i * (2.0 * Math.PI / 400.0)
            val coverage = CloudLayer.coverage2D(coverageSampler, elevation, azimuth)
            assertTrue(coverage in 0f..1f)
            maxCoverage = max(maxCoverage, coverage)
        }
        assertTrue(maxCoverage > 0f)
    }

    @Test
    fun `覆盖度低仰角比高仰角稀`() {
        // 云带从 8° 起才铺开：同一种子下，20° 以上应比 2° 处有更多云
        fun sampleCount(elevationDeg: Double): Int {
            var hits = 0
            for (i in 0 until 400) {
                val azimuth = i * (2.0 * Math.PI / 400.0)
                if (CloudLayer.coverage2D(coverageSampler, Math.toRadians(elevationDeg), azimuth) > 0f) hits++
            }
            return hits
        }
        assertTrue(sampleCount(40.0) > sampleCount(2.0))
    }

    // —— 云基色 ——

    @Test
    fun `云基色无大气恒黑`() {
        assertEquals(LinearRgb(0f, 0f, 0f), CloudLayer.cloudBaseColor(hasAtmosphere = false, sunUp = 1.0))
    }

    @Test
    fun `云基色夜面黑`() {
        val night = CloudLayer.cloudBaseColor(hasAtmosphere = true, sunUp = -1.0)
        assertEquals(0f, night.red)
        assertEquals(0f, night.green)
        assertEquals(0f, night.blue)
    }

    @Test
    fun `云基色白昼偏暖白`() {
        val day = CloudLayer.cloudBaseColor(hasAtmosphere = true, sunUp = 1.0)
        assertTrue(day.red > 0.8f && day.red <= 1f)
        assertTrue(day.green > 0.8f && day.green <= 1f)
        assertTrue(day.blue > 0.8f && day.blue <= 1f)
    }

    // —— 体积步进（`GpuCloudMarch`：CPU 光栅 / 模拟器 GPU / 真机 GPU 共用同一个积分器） ——

    /** 地球半径（米）：云带高度是"相对平均半径"的，这里统一用同一个半径算高度。 */
    private val earthRadiusM = 6_371_000.0

    /** 接近满云：让"某条视线一定有云"的断言不依赖挑种子，判据只测积分器本身。 */
    private val denseCoverage = 0.95

    /** 云场采样器的默认种子（与生产路径一样：每个天体一个）。 */
    private val marchSampler = CloudField.Sampler(bodySeed = 42L)

    /**
     * 测试用的像素足迹（米）：300 m ≈ 60 km 高度舷窗的视距。
     *
     * 这一档下 85 档（中层）与 850 档（云团）都参与、85 000 档不参与 ——
     * 正是"云的体积形态最明显"的距离段，拿它当默认判据不容易被频带开关干扰。
     */
    private val testFootprintM = 300.0

    /**
     * 跑一次体积积分，返回不透明度（0–1）。
     *
     * 底色一律传黑：这样"画出来的颜色"就是纯云色，亮度判据不需要先减底色。
     * 默认地表法线 = +Y（当地天顶）、太阳也在 +Y（正午），于是云带正上方有云影、
     * 云体被照亮 —— 这是最容易被误判成"没有云"的对照条件，各用例再逐项改。
     */
    @Suppress("LongParameterList")
    private fun march(
        camBodyX: Double,
        camBodyY: Double,
        camBodyZ: Double,
        rayBodyX: Double,
        rayBodyY: Double,
        rayBodyZ: Double,
        surfaceDirX: Double = 0.0,
        surfaceDirY: Double = 1.0,
        surfaceDirZ: Double = 0.0,
        sunDirX: Double = 0.0,
        sunDirY: Double = 1.0,
        sunDirZ: Double = 0.0,
        coverage: Double = denseCoverage,
        steps: Int = GpuCloudMarch.STEPS_LITE,
        lightSteps: Int = GpuCloudMarch.LIGHT_STEPS_LITE,
        out: MutableLinearRgb = MutableLinearRgb(),
    ): Double =
        GpuCloudMarch.compositeVolumeInto(
            sampler = marchSampler,
            baseRed = 0f,
            baseGreen = 0f,
            baseBlue = 0f,
            surfaceDirX = surfaceDirX,
            surfaceDirY = surfaceDirY,
            surfaceDirZ = surfaceDirZ,
            camBodyX = camBodyX,
            camBodyY = camBodyY,
            camBodyZ = camBodyZ,
            rayBodyX = rayBodyX,
            rayBodyY = rayBodyY,
            rayBodyZ = rayBodyZ,
            radiusM = earthRadiusM,
            footprintM = testFootprintM,
            coverage = coverage,
            sunDirX = sunDirX,
            sunDirY = sunDirY,
            sunDirZ = sunDirZ,
            hazeRed = 0.5,
            hazeGreen = 0.6,
            hazeBlue = 0.8,
            steps = steps,
            lightSteps = lightSteps,
            scratch = GpuCloudMarch.Scratch(),
            out = out,
        )

    @Test
    fun `从轨道垂直穿过云带给出不透明度`() {
        val out = MutableLinearRgb()
        val alpha = march(
            camBodyX = 0.0,
            camBodyY = earthRadiusM + 200_000.0,
            camBodyZ = 0.0,
            rayBodyX = 0.0,
            rayBodyY = -1.0,
            rayBodyZ = 0.0,
            out = out,
        )
        assertTrue("从 200 km 垂直往下看覆盖度 0.95 的云场必须有云，实得 $alpha", alpha > 0.0)
        assertTrue(alpha in 0.0..GpuCloudMarch.MAX_OPACITY.toDouble())
        assertTrue("云色不能是黑的（正午阳光 + 满云）", out.red > 0f)
    }

    @Test
    fun `背离行星的视线不进云带`() {
        val out = MutableLinearRgb()
        val alpha = march(
            camBodyX = 0.0,
            camBodyY = earthRadiusM + 200_000.0,
            camBodyZ = 0.0,
            rayBodyX = 0.0,
            rayBodyY = 1.0,
            rayBodyZ = 0.0,
            out = out,
        )
        assertEquals("背向行星的视线里不该有云", 0.0, alpha, 0.0)
        assertEquals("没有云体就不该有云色", 0f, out.red, 0f)
    }

    /**
     * 贴地是最容易被球壳求交算错的位置：眼在云带**下方**，只有仰视能进云。
     *
     * 旧实现（只取近根）在这一种位置上返回 −1 ⇒ 贴地看天整层云消失。
     */
    @Test
    fun `贴地仰视有云而俯视无云`() {
        val groundY = earthRadiusM + 100.0
        val up = march(
            camBodyX = 0.0,
            camBodyY = groundY,
            camBodyZ = 0.0,
            rayBodyX = 0.0,
            rayBodyY = 1.0,
            rayBodyZ = 0.0,
        )
        assertTrue("贴地仰视必须有云（眼在云带下方），实得 $up", up > 0.0)
        val down = march(
            camBodyX = 0.0,
            camBodyY = groundY,
            camBodyZ = 0.0,
            rayBodyX = 0.0,
            rayBodyY = -1.0,
            rayBodyZ = 0.0,
        )
        assertEquals("云在天上，脚下没有云", 0.0, down, 0.0)
    }

    /** 夜面：没有光可散，云只剩遮挡（压暗底色），不该发光。与云穹顶的昼夜响应同一条曲线。 */
    @Test
    fun `夜面云不发光`() {
        val out = MutableLinearRgb(red = 0.4f, green = 0.4f, blue = 0.4f)
        val alpha = GpuCloudMarch.compositeVolumeInto(
            sampler = marchSampler,
            baseRed = 0.4f,
            baseGreen = 0.4f,
            baseBlue = 0.4f,
            surfaceDirX = 0.0,
            surfaceDirY = 1.0,
            surfaceDirZ = 0.0,
            camBodyX = 0.0,
            camBodyY = earthRadiusM + 200_000.0,
            camBodyZ = 0.0,
            rayBodyX = 0.0,
            rayBodyY = -1.0,
            rayBodyZ = 0.0,
            radiusM = earthRadiusM,
            footprintM = testFootprintM,
            coverage = denseCoverage,
            sunDirX = 0.0,
            sunDirY = -1.0,
            sunDirZ = 0.0,
            hazeRed = 0.5,
            hazeGreen = 0.6,
            hazeBlue = 0.8,
            steps = GpuCloudMarch.STEPS_LITE,
            lightSteps = GpuCloudMarch.LIGHT_STEPS_LITE,
            scratch = GpuCloudMarch.Scratch(),
            out = out,
        )
        assertEquals("夜面不该积分出云体", 0.0, alpha, 0.0)
        assertTrue(
            "夜面底色不能被云体提亮（云影可以压暗它）：实得 ${out.red}",
            out.red <= 0.4f + 1e-6f,
        )
    }

    @Test
    fun `体积步进同输入逐位确定`() {
        val first = MutableLinearRgb()
        val second = MutableLinearRgb()
        val alphaFirst = march(
            camBodyX = 0.0,
            camBodyY = earthRadiusM + 150_000.0,
            camBodyZ = 0.0,
            rayBodyX = 0.0,
            rayBodyY = -1.0,
            rayBodyZ = 0.0,
            out = first,
        )
        val alphaSecond = march(
            camBodyX = 0.0,
            camBodyY = earthRadiusM + 150_000.0,
            camBodyZ = 0.0,
            rayBodyX = 0.0,
            rayBodyY = -1.0,
            rayBodyZ = 0.0,
            out = second,
        )
        assertEquals("同输入必须逐位相同", alphaFirst, alphaSecond, 0.0)
        assertEquals(first.red, second.red, 0f)
        assertEquals(first.green, second.green, 0f)
        assertEquals(first.blue, second.blue, 0f)
    }

    /** 太阳高度只改亮度，不改"有没有云"：不透明度必须与太阳方向无关。 */
    @Test
    fun `太阳高度只动亮度不动不透明度`() {
        val day = MutableLinearRgb()
        val evening = MutableLinearRgb()
        val alphaDay = march(
            camBodyX = 0.0,
            camBodyY = earthRadiusM + 200_000.0,
            camBodyZ = 0.0,
            rayBodyX = 0.0,
            rayBodyY = -1.0,
            rayBodyZ = 0.0,
            sunDirX = 0.0,
            sunDirY = 1.0,
            sunDirZ = 0.0,
            out = day,
        )
        val alphaEvening = march(
            camBodyX = 0.0,
            camBodyY = earthRadiusM + 200_000.0,
            camBodyZ = 0.0,
            rayBodyX = 0.0,
            rayBodyY = -1.0,
            rayBodyZ = 0.0,
            sunDirX = 0.9,
            sunDirY = 0.3,
            sunDirZ = 0.0,
            out = evening,
        )
        assertTrue("对照条件本身必须真的有云", alphaDay > 0.0)
        assertEquals("不透明度只由密度决定", alphaDay, alphaEvening, 1e-9)
        assertTrue("太阳低时云必须更暗", evening.red < day.red)
    }

    /** 云量 0 = 无云：连积分都不该进（否则无大气天体会出现"隐形云"压暗地表）。 */
    @Test
    fun `云量零时体积步进不改底色`() {
        val out = MutableLinearRgb(red = 0.3f, green = 0.3f, blue = 0.3f)
        val alpha = GpuCloudMarch.compositeVolumeInto(
            sampler = marchSampler,
            baseRed = 0.3f,
            baseGreen = 0.3f,
            baseBlue = 0.3f,
            surfaceDirX = 0.0,
            surfaceDirY = 1.0,
            surfaceDirZ = 0.0,
            camBodyX = 0.0,
            camBodyY = earthRadiusM + 200_000.0,
            camBodyZ = 0.0,
            rayBodyX = 0.0,
            rayBodyY = -1.0,
            rayBodyZ = 0.0,
            radiusM = earthRadiusM,
            footprintM = testFootprintM,
            coverage = 0.0,
            sunDirX = 0.0,
            sunDirY = 1.0,
            sunDirZ = 0.0,
            hazeRed = 0.5,
            hazeGreen = 0.6,
            hazeBlue = 0.8,
            steps = GpuCloudMarch.STEPS_LITE,
            lightSteps = GpuCloudMarch.LIGHT_STEPS_LITE,
            scratch = GpuCloudMarch.Scratch(),
            out = out,
        )
        assertEquals(0.0, alpha, 0.0)
        assertEquals(0.3f, out.red, 0f)
        assertEquals(0.3f, out.green, 0f)
        assertEquals(0.3f, out.blue, 0f)
    }

    /**
     * 云影透过率的边界（2026-11-28 起云影走太阳方向光程，见 [CloudField.Sampler.sunTransmittance]）：
     * 晴空（云量 0）与"不走步"必须是 1（完全照到），否则地表会无故变暗。
     */
    @Test
    fun `云影透过率_晴空与零步都是1`() {
        val sampler = CloudField.Sampler(bodySeed = 7L)
        val clear =
            sampler.sunTransmittance(
                0.0, 1.0, 0.0,
                0.0, 1.0, 0.0,
                earthRadiusM, testFootprintM, coverage = 0.0,
                steps = CloudField.SHADOW_STEPS_CPU,
            )
        assertEquals(1.0, clear, 1e-12)
        val zeroSteps =
            sampler.sunTransmittance(
                0.0, 1.0, 0.0,
                0.0, 1.0, 0.0,
                earthRadiusM, testFootprintM, coverage = 0.44,
                steps = 0,
            )
        assertEquals(1.0, zeroSteps, 1e-12)
    }

    /**
     * 云影透过率必须落在 (0, 1] 且**随云量单调不增**：
     * 云越多，同一段太阳方向光程越暗。云影强度就是 `SHADOW_STRENGTH × (1 − T)`。
     */
    @Test
    fun `云影透过率_随云量单调不增_且不越界`() {
        val sampler = CloudField.Sampler(bodySeed = 7L)
        var previous = 1.0
        for (coverage in listOf(0.2, 0.4, 0.6, 0.8)) {
            val t =
                sampler.sunTransmittance(
                    0.0, 1.0, 0.0,
                    0.5, 0.8660254037844386, 0.0, // 太阳仰角 60°，方位 +X
                    earthRadiusM, testFootprintM, coverage,
                    CloudField.SHADOW_STEPS_CPU,
                )
            assertTrue("透过率必须落在 (0, 1]：$t", t > 0.0 && t <= 1.0)
            assertTrue("云量增大时透过率不该变亮：$previous → $t", t <= previous + 1e-9)
            previous = t
        }
    }
}



package com.spacetraveler.surface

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
        for (elevationDeg in 9..88 step 3) {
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
        for (elevationDeg in listOf(-30.0, -1.0, 0.0, 2.0)) {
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
}

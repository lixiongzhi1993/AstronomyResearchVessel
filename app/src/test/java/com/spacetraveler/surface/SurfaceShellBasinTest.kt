package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.WindowViewport
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.planet.PlanetSurfaceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T2 曲壳带在**盆地 / 海沟**里的求交球面（BUG-0205）。
 *
 * ## 锁的是什么
 *
 * 盆地里"离地 838 m"的船离**平均球面**是 **−1491 m**。光栅器
 * （`SurfaceViewRasterizer.SliceJob`）把 `eyeDistanceM <= radiusM` 判成"眼在天体内部"，
 * 整幅跳过 ⇒ 窗面覆盖 0%、纹素地距 0 m、GPU 足迹判据也归零，窗外只剩旧贴图或球面代理。
 *
 * 不变式：**T2 求交球面的半径 = 平均球面 + 脚下接触面高度**，于是
 * `eyeDistanceM − radiusM` 恒等于玩家看到的"离地"。
 */
class SurfaceShellBasinTest {

    /** 火星量级的天体（0.532 R⊕），有大气，程序化地形。 */
    private val marsLike: BodyScale =
        BodyScale.fromRadiusEarth(0.532, 0.38, hasAtmosphere = true, seed = 20_261_126L)

    /** 火星平均半径（米，与 `surface where` 的读数同一量级）。 */
    private val meanRadiusM: Double = 3_389_372.0

    /** 落点地形高（米，相对平均球面）：火星 −2336 m 的盆地。 */
    private val contactHeightM: Double = -2_335.6

    /** 玩家看到的离地高度（米）。 */
    private val groundAltitudeM: Double = 838.4

    /** 眼到球心（米）：平均球面 + 接触面高 + 离地。 */
    private val eyeDistanceM: Double = meanRadiusM + contactHeightM + groundAltitudeM

    /**
     * 求交球面抬到接触面之后，"地距"读数必须等于真实的离地高度。
     *
     * 改前这里是 `−1491.0 m`（负值），改后是 `838.4 m`。
     */
    @Test
    fun `盆地里的地距读数必须等于离地高度`() {
        val painter =
            PlanetSurfaceView.painter(
                kind = PlanetSurfaceKind.ROCKY,
                body = marsLike,
                centerDirectionUnit = DoubleVec3(1.0, 0.0, 0.0),
                eyeDistanceM = eyeDistanceM,
                sphereRadiusM = meanRadiusM + contactHeightM,
            )
        assertEquals(groundAltitudeM, painter.eyeDistanceM - painter.radiusM, 1e-6)
        assertTrue(
            "求交球面必须落在眼下方：眼距=${painter.eyeDistanceM} 球面=${painter.radiusM}",
            painter.eyeDistanceM > painter.radiusM,
        )
    }

    /**
     * 盆地摆位下光栅器必须真的画出地面，而不是"眼在天体内"整幅跳过。
     *
     * 同一摆位用平均球面（改前的写法）时命中像素恒为 0 —— 这条同时把缺陷形态锁住，
     * 以后谁再把 `sphereRadiusM` 拨回平均球面，这个用例会失败。
     */
    @Test
    fun `盆地摆位必须画出地面而不是整幅空白`() {
        val viewport =
            WindowViewport(
                centerM = DoubleVec3(4.0, 0.0, 0.0),
                rightAxis = DoubleVec3(0.0, 1.0, 0.0),
                upAxis = DoubleVec3(0.0, 0.0, 1.0),
                normalAxis = DoubleVec3(-1.0, 0.0, 0.0),
                halfWidthM = 1.2,
                halfHeightM = 0.7,
            )
        val painted = rasterCoverage(viewport, sphereRadiusM = meanRadiusM + contactHeightM)
        val meanSphere = rasterCoverage(viewport, sphereRadiusM = meanRadiusM)
        assertEquals("平均球面摆位是缺陷形态：应当整幅跳过", 0, meanSphere)
        assertTrue(
            "接触面球面必须命中整窗：命中=$painted/512",
            painted >= 512 * 9 / 10,
        )
    }

    /** 用给定求交球面渲染一小扇窗，返回命中像素数。 */
    private fun rasterCoverage(viewport: WindowViewport, sphereRadiusM: Double): Int {
        val painter =
            PlanetSurfaceView.painter(
                kind = PlanetSurfaceKind.ROCKY,
                body = marsLike,
                centerDirectionUnit = DoubleVec3(1.0, 0.0, 0.0),
                eyeDistanceM = eyeDistanceM,
                sphereRadiusM = sphereRadiusM,
            )
        val job =
            SurfaceViewRasterizer.SliceJob(
                eyeM = DoubleVec3(0.0, 0.0, 0.0),
                viewport = viewport,
                painter = painter,
                widthPx = 32,
                heightPx = 16,
            )
        while (!job.isComplete) job.renderNextSlice()
        return job.finish().hitPixelCount
    }
}

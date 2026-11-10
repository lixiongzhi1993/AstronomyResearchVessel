package com.spacetraveler.predev.sky.flight

import com.spacetraveler.predev.sky.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 飞行相机投影与姿态的单测。
 *
 * 这些断言锁住三件最容易在重构里被破坏的事：
 * 1. `yaw=0` 朝 +Z、右 +X、上 +Y（与父项目 Stage 的 −Z 前向约定不同，必须显式钉住）；
 * 2. 正前方的点落在画面中心，背后的点返回 `null`（否则会画到画面里形成鬼影）；
 * 3. 透视按深度反比缩放（近处横移快、远处横移慢，这是"星辰倒退"的几何基础）。
 */
class FlightCameraTest {

    /** 默认姿态：视线 +Z、右 +X、上 +Y。 */
    @Test
    fun `默认姿态朝向正 Z 且右 X 上 Y`() {
        val camera = FlightCamera(Vec3.ZERO, 0.0, 0.0, 0.0)
        assertEquals(1.0, camera.forward.z, 1e-9)
        assertEquals(0.0, camera.forward.x, 1e-9)
        assertEquals(1.0, camera.right.x, 1e-9)
        assertEquals(1.0, camera.up.y, 1e-9)
    }

    /** 三个基向量两两正交且为单位向量：投影公式里把方向拆成点积，靠的就是这个。 */
    @Test
    fun `相机基向量正交且归一`() {
        val camera = FlightCamera(Vec3(1.0, 2.0, 3.0), 37.0, -21.0, 13.0)
        assertEquals(1.0, camera.forward.length(), 1e-9)
        assertEquals(1.0, camera.right.length(), 1e-9)
        assertEquals(1.0, camera.up.length(), 1e-9)
        assertEquals(0.0, camera.forward.dot(camera.right), 1e-9)
        assertEquals(0.0, camera.forward.dot(camera.up), 1e-9)
        assertEquals(0.0, camera.right.dot(camera.up), 1e-9)
    }

    /** 正前方 1 光年的点落在画面正中心。 */
    @Test
    fun `正前方点投影到画面中心`() {
        val camera = FlightCamera(Vec3(100.0, 0.0, 0.0), 0.0, 0.0, 0.0)
        val point = camera.project(
            worldPointLightYears = Vec3(100.0, 0.0, 1.0),
            widthPixels = 800,
            heightPixels = 600,
            verticalFovDegrees = 60.0,
        )
        assertNotNull(point)
        assertEquals(400.0, point!!.xPixels, 1e-9)
        assertEquals(300.0, point.yPixels, 1e-9)
        assertEquals(1.0, point.depthLightYears, 1e-9)
    }

    /** 相机背后的点必须被剔除：否则会被透视公式折到前方，形成"星星穿到前面"。 */
    @Test
    fun `背后的点返回 null`() {
        val camera = FlightCamera(Vec3.ZERO, 0.0, 0.0, 0.0)
        assertNull(camera.project(Vec3(0.0, 0.0, -1.0), 800, 600, 60.0))
    }

    /** 同一横向偏移下，近点的屏幕偏移量是远点的两倍（等距投影只在这个前提下成立）。 */
    @Test
    fun `横向偏移随深度反比缩放`() {
        val camera = FlightCamera(Vec3.ZERO, 0.0, 0.0, 0.0)
        val near = camera.project(Vec3(0.1, 0.0, 1.0), 800, 600, 60.0)!!
        val far = camera.project(Vec3(0.1, 0.0, 2.0), 800, 600, 60.0)!!
        val nearOffset = near.xPixels - 400.0
        val farOffset = far.xPixels - 400.0
        // 偏移量与深度成反比：offset ∝ 1 / depth。
        assertEquals(nearOffset / farOffset, far.depthLightYears / near.depthLightYears, 1e-9)
        assertTrue("近点必须偏移更大", nearOffset > farOffset)
    }

    /** `facing` 是"看向某方向"的逆运算；demo 的自动巡航与单测都用它构造姿态。 */
    @Test
    fun `facing 构造的姿态视线与目标方向一致`() {
        val directions = listOf(
            Vec3(0.0, 0.0, 1.0),
            Vec3(1.0, 0.0, 0.0),
            Vec3(0.3, 0.8, -0.52),
            Vec3(-0.6, -0.2, 0.77),
        )
        directions.forEach { direction ->
            val camera = FlightCamera.facing(Vec3(5.0, -3.0, 2.0), direction)
            val unit = direction.normalized()
            assertEquals(unit.x, camera.forward.x, 1e-9)
            assertEquals(unit.y, camera.forward.y, 1e-9)
            assertEquals(unit.z, camera.forward.z, 1e-9)
        }
    }

    /** 视线贴近 ±Y 时参考轴切换，不能退化成零向量（否则 right / up 全是 NaN）。 */
    @Test
    fun `垂直看向天顶时基向量仍然有限`() {
        val camera = FlightCamera(Vec3.ZERO, 0.0, 90.0, 0.0)
        assertEquals(1.0, camera.up.length(), 1e-9)
        assertEquals(1.0, camera.right.length(), 1e-9)
        assertTrue(camera.forward.y > 0.999)
    }

    /** 焦距公式：垂直视场 90° 时，焦距 = 半高（tan 45° = 1）。 */
    @Test
    fun `垂直视场九十度时焦距等于半高`() {
        assertEquals(300.0, FlightCamera.focalLengthPixels(600, 90.0), 1e-9)
    }
}

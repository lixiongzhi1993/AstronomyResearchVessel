package com.spacetraveler.galaxy

import com.spacetraveler.math.DoubleVec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * `GalaxyCamera` 的验收：坐标约定（盘面 XZ、+Y 法线）与投影必须自洽。
 *
 * 依据是 `GalaxyCamera` 文件头的坐标约定与 `GalaxyModel` 的盘面定义。
 */
class GalaxyCameraTest {

    @Test
    fun `相机基向量是正交右手系`() {
        val camera = camera(faceOn = false)
        assertTrue(
            "forward / right / up 必须正交归一",
            DoubleVec3.isOrthonormalRightHanded(camera.right, camera.up, -camera.forward),
        )
    }

    @Test
    fun `画面中心的视线指向目标点`() {
        val camera = camera(faceOn = false)
        val centerRay = camera.rayDirection(camera.widthPixels * 0.5, camera.heightPixels * 0.5)
        val toTarget = (camera.targetKpc - camera.positionKpc).normalized()
        assertEquals("中心像素必须正对银心", 1.0, DoubleVec3.dot(centerRay, toTarget), 1e-9)
    }

    @Test
    fun `银心投影在画面正中`() {
        val camera = camera(faceOn = true)
        val projected = camera.project(0.0, 0.0, 0.0)!!
        assertEquals(camera.widthPixels * 0.5, projected.xPixels, 1e-6)
        assertEquals(camera.heightPixels * 0.5, projected.yPixels, 1e-6)
        assertEquals(camera.positionKpc.length(), projected.depthKpc, 1e-9)
    }

    @Test
    fun `相机后方的点不投影`() {
        val camera = camera(faceOn = true)
        // 相机在 +Y 上方，银心对面（+2Y 更远）在相机背后？
        // 更直接的判据：把点放到相机位置再往前一点点，深度接近 0 → null 或极小
        val behind = camera.positionKpc + (camera.targetKpc - camera.positionKpc).normalized() * -5.0
        assertEquals("相机背后的点必须返回 null", null, camera.project(behind.x, behind.y, behind.z))
    }

    @Test
    fun `每 kpc 像素数与投影一致`() {
        val camera = camera(faceOn = true)
        val depth = camera.positionKpc.length()
        val pixelsPerKpc = camera.pixelsPerKpc(depth)
        assertTrue("像素尺度必须为正", pixelsPerKpc > 0.0)
        // 盘面上离中心 1 kpc 的点：真实偏移必须等于 pixelsPerKpc × 1。
        // 俯视时 world +X 落在屏幕**纵轴**上（`right = +Z`、`up = +X`），所以量 y。
        val point = camera.project(1.0, 0.0, 0.0)!!
        val offset = kotlin.math.abs(point.yPixels - camera.heightPixels * 0.5)
        // 严格透视下两者差一个 cos（视线与横行夹角），小角度内误差 < 2%
        assertEquals(pixelsPerKpc, offset, pixelsPerKpc * 0.02)
    }

    @Test
    fun `滚转只旋转画面不移动视轴`() {
        val plain = camera(faceOn = true, rollDegrees = 0.0)
        val rolled = camera(faceOn = true, rollDegrees = 35.0)
        assertEquals("滚转不该改视轴方向", 0.0, DoubleVec3.dot(plain.forward, rolled.forward) - 1.0, 1e-9)
    }

    /**
     * 造一个测试相机。
     *
     * @param faceOn `true` = 俯视盘面（仰角 89°），`false` = 侧视（仰角 20°）
     * @param rollDegrees 画面滚转（度）
     */
    private fun camera(faceOn: Boolean, rollDegrees: Double = 0.0): GalaxyCamera =
        GalaxyCameraSettings(
            distanceKpc = 45.0,
            inclinationDegrees = if (faceOn) 89.0 else 20.0,
            azimuthDegrees = 0.0,
            verticalFovDegrees = 32.0,
            rollDegrees = rollDegrees,
        ).buildCamera(128, 128)
}

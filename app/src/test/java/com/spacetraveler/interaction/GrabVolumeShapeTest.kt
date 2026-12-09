package com.spacetraveler.interaction

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 抓握壳 → 可视化图元的 JVM 锁。
 *
 * 锁的是**换算关系**：几何必须逐项对上（中心、半尺寸、半径、轴线），
 * 否则"看到的体积"与"判定的体积"就是两条实现，偏移会重新变成只能靠猜的问题。
 *
 * 档位：`模拟器已验证`（JVM）。真机观感（颜色 / 透明度）不在这里判。
 */
class GrabVolumeShapeTest {

    @Test
    fun `长方体壳原样搬成盒图元`() {
        val shell =
            GrabShell.Box(
                centerM = Vec3(1f, 1.5f, -0.75f),
                rightAxis = Vec3(1f, 0f, 0f),
                upAxis = Vec3(0f, 1f, 0f),
                forwardAxis = Vec3(0f, 0f, 1f),
                halfExtentsM = Vec3(0.312f, 0.216f, 0.006f),
            )
        val shapes = shell.volumeShapes()
        assertEquals("一个盒 → 一个图元", 1, shapes.size)
        val box = shapes.single() as GrabVolumeShape.Box
        assertEquals("盒心 = 壳心", shell.centerM, box.centerM)
        assertEquals("半尺寸 = 壳半尺寸", shell.halfExtentsM, box.halfExtentsM)
        assertEquals("朝向轴原样保留", shell.forwardAxis, box.forwardAxis)
    }

    @Test
    fun `球壳原样搬成球图元`() {
        val shell = GrabShell.Sphere(centerM = Vec3(0f, 1f, 0f), radiusM = 0.12f)
        val sphere = shell.volumeShapes().single() as GrabVolumeShape.Sphere
        assertEquals(shell.centerM, sphere.centerM)
        assertEquals("半径不加减手半径（口径由判定决定）", 0.12f, sphere.radiusM, EPSILON)
    }

    @Test
    fun `圆柱壳的轴会被归一化`() {
        val shell =
            GrabShell.Cylinder(
                centerM = Vec3(0f, 1f, 0f),
                axisM = Vec3(0f, 3f, 0f),
                halfHeightM = 0.40f,
                radiusM = 0.24f,
            )
        val cylinder = shell.volumeShapes().single() as GrabVolumeShape.Cylinder
        assertEquals("轴长归一", 1f, cylinder.axisM.length(), EPSILON)
        assertEquals("方向不变", 1f, cylinder.axisM.y, EPSILON)
        assertEquals("半高原样", 0.40f, cylinder.halfLengthM, EPSILON)
        assertEquals("半径原样", 0.24f, cylinder.radiusM, EPSILON)
    }

    @Test
    fun `胶囊展开成圆柱加两端球且并集正好是胶囊`() {
        val shell =
            GrabShell.Capsule(
                aM = Vec3(0f, 0.8f, 0f),
                bM = Vec3(0f, 1.2f, 0f),
                radiusM = 0.03f,
            )
        val shapes = shell.volumeShapes()
        assertEquals("1 柱 + 2 球", 3, shapes.size)
        val cylinder = shapes.filterIsInstance<GrabVolumeShape.Cylinder>().single()
        assertEquals("柱心在两端中点", Vec3(0f, 1.0f, 0f), cylinder.centerM)
        assertEquals("柱半长 = 线段半长 0.20", 0.20f, cylinder.halfLengthM, EPSILON)
        val spheres = shapes.filterIsInstance<GrabVolumeShape.Sphere>()
        assertEquals("两个端球", 2, spheres.size)
        assertTrue("端球在 a 端", spheres.any { it.centerM == shell.aM })
        assertTrue("端球在 b 端", spheres.any { it.centerM == shell.bM })
        assertTrue("端球半径 = 胶囊半径", spheres.all { it.radiusM == shell.radiusM })
    }

    @Test
    fun `两端重合的胶囊退化成一个球`() {
        val shell =
            GrabShell.Capsule(
                aM = Vec3(1f, 2f, 3f),
                bM = Vec3(1f, 2f, 3f),
                radiusM = 0.05f,
            )
        val sphere = shell.volumeShapes().single() as GrabVolumeShape.Sphere
        assertEquals(Vec3(1f, 2f, 3f), sphere.centerM)
        assertEquals(0.05f, sphere.radiusM, EPSILON)
    }

    @Test
    fun `复合壳把所有子壳展开`() {
        val shell =
            GrabShell.Compound(
                shells =
                    listOf(
                        GrabShell.Sphere(Vec3(0f, 0f, 0f), 0.10f),
                        GrabShell.Cylinder(Vec3(0f, 0.5f, 0f), Vec3(0f, 1f, 0f), 0.30f, 0.24f),
                        GrabShell.Box(
                            centerM = Vec3(0f, 0f, 0f),
                            rightAxis = Vec3(1f, 0f, 0f),
                            upAxis = Vec3(0f, 1f, 0f),
                            forwardAxis = Vec3(0f, 0f, 1f),
                            halfExtentsM = Vec3(0.1f, 0.1f, 0.1f),
                        ),
                    ),
            )
        assertEquals("三个子壳各贡献一个图元", 3, shell.volumeShapes().size)
    }

    @Test
    fun `退化壳不画图元`() {
        assertEquals("半径为 0 的球不画", 0, GrabShell.Sphere(Vec3.ZERO, 0f).volumeShapes().size)
        assertEquals("半径 NaN 的球不画", 0, GrabShell.Sphere(Vec3.ZERO, Float.NaN).volumeShapes().size)
        assertEquals(
            "半高为 0 的圆柱不画",
            0,
            GrabShell.Cylinder(Vec3.ZERO, Vec3.UP, 0f, 0.2f).volumeShapes().size,
        )
        assertEquals("空复合壳不画", 0, GrabShell.Compound(emptyList()).volumeShapes().size)
    }

    private companion object {
        /** 长度比较容差（米）：与 `GrabShellTest` 同一口径。 */
        const val EPSILON: Float = 1e-5f
    }
}

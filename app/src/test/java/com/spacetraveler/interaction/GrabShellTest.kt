package com.spacetraveler.interaction

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

/**
 * 抓握**凸体近似**的 JVM 锁（交接 §3.3，建议 1–3）。
 *
 * 锁的是几何判据：球 / 盒的表面距离、"贴住"的外扩余量、细长件不会被球近似放大。
 * 真机手感（手多近算抓到）不在这里判，档位写 `模拟器已验证`（JVM）。
 */
class GrabShellTest {

    private val handRadius = GRAB_HAND_RADIUS_M
    private val slack = GRAB_SHELL_SLACK_M

    @Test
    fun `球壳表面距离与内外判定`() {
        val shell = GrabShell.Sphere(centerM = Vec3(0f, 0f, 0f), radiusM = 0.30f)
        assertEquals("球心在内部：距离 0", 0f, shell.gapM(Vec3(0f, 0f, 0f)), EPSILON)
        assertEquals("表面外 0.10 m", 0.10f, shell.gapM(Vec3(0.40f, 0f, 0f)), EPSILON)
        assertEquals("穿进去同样是 0", 0f, shell.gapM(Vec3(0.10f, 0f, 0f)), EPSILON)
    }

    @Test
    fun `球壳贴住判据包含物体侧外扩并排除远处的手`() {
        val shell = GrabShell.Sphere(centerM = Vec3(0f, 1f, 0f), radiusM = 0.05f)
        // 表面 + 手半径 + 外扩 = 0.05 + 0.055 + 0.01
        val justReaches = Vec3(0f, 1f + 0.05f + handRadius + slack - 0.001f, 0f)
        val justMisses = Vec3(0f, 1f + 0.05f + handRadius + slack + 0.001f, 0f)
        assertTrue(shell.touches(justReaches, handRadius))
        assertFalse(shell.touches(justMisses, handRadius))
    }

    @Test
    fun `盒壳三轴各自扣半尺寸`() {
        val shell =
            GrabShell.Box(
                centerM = Vec3(0f, 1f, 0f),
                rightAxis = Vec3(1f, 0f, 0f),
                upAxis = Vec3.UP,
                forwardAxis = Vec3(0f, 0f, 1f),
                halfExtentsM = Vec3(0.85f, 1.10f, 0.15f),
            )
        // 正面外 0.10 m（沿 +Z）
        assertEquals(0.10f, shell.gapM(Vec3(0f, 1f, 0.15f + 0.10f)), EPSILON)
        // 内部（门洞里）= 0
        assertEquals(0f, shell.gapM(Vec3(0f, 1f, 0f)), EPSILON)
        // 侧面外沿：沿 +X 超出 0.05 m
        assertEquals(0.05f, shell.gapM(Vec3(0.90f, 1f, 0f)), EPSILON)
    }

    @Test
    fun `细长件的盒近似不会把门后空中判成贴住`() {
        val doorBox =
            GrabShell.Box(
                centerM = Vec3(0f, 1.1f, 0f),
                rightAxis = Vec3(1f, 0f, 0f),
                upAxis = Vec3.UP,
                forwardAxis = Vec3(0f, 0f, 1f),
                halfExtentsM = Vec3(0.85f, 1.10f, 0.15f),
            )
        val oldSphere = GrabShell.Sphere(centerM = Vec3(0f, 1.1f, 0f), radiusM = 0.85f)
        // 门洞正中偏后 0.5 m 的一只手：旧球判据会误判贴住，盒判据要求真的碰到 0.15 m 厚的框
        val handBehindM = Vec3(0f, 1.1f, 0.50f)
        assertTrue("旧球近似会把门后空中算成贴住（这就是要改的原因）", oldSphere.touches(handBehindM))
        assertFalse("盒近似要求离框面不超过手半径 + 外扩", doorBox.touches(handBehindM))
    }

    @Test
    fun `扁平桌不会把手悬在上方三十厘米判成贴住`() {
        val tableBox =
            GrabShell.Box(
                centerM = Vec3(0f, 0.71f, 0f),
                rightAxis = Vec3(1f, 0f, 0f),
                upAxis = Vec3.UP,
                forwardAxis = Vec3(0f, 0f, 1f),
                halfExtentsM = Vec3(0.34f, 0.05f, 0.34f),
            )
        val oldSphere = GrabShell.Sphere(centerM = Vec3(0f, 0.71f, 0f), radiusM = 0.34f)
        val handAboveM = Vec3(0f, 0.71f + 0.30f, 0f)
        assertTrue("旧球近似会把手悬空算成贴住", oldSphere.touches(handAboveM))
        assertFalse("桌面层太薄（5 cm 半高），30 cm 之上抓不到", tableBox.touches(handAboveM))
        assertTrue("手贴到桌面（差 3 cm）应该抓得到", tableBox.touches(Vec3(0f, 0.71f + 0.05f + 0.03f, 0f)))
    }

    @Test
    fun `盒沿任意偏航旋转后距离不变`() {
        val yaw = Math.toRadians(37.0).toFloat()
        val sinYaw = kotlin.math.sin(yaw)
        val cosYaw = kotlin.math.cos(yaw)
        val box =
            GrabShell.Box(
                centerM = Vec3(1f, 1f, -2f),
                rightAxis = Vec3(-cosYaw, 0f, sinYaw),
                upAxis = Vec3.UP,
                forwardAxis = Vec3(-sinYaw, 0f, -cosYaw),
                halfExtentsM = Vec3(0.85f, 1.10f, 0.15f),
            )
        // 在"正面"方向上外移 0.30 m：法向距离 = 0.30 − 0.15
        val forward = Vec3(-sinYaw, 0f, -cosYaw)
        val outside = Vec3(1f, 1f, -2f) + forward * 0.30f
        assertEquals(0.15f, box.gapM(outside), EPSILON)
        // 斜角处：两个方向各超出 0.10 m → 距离 = sqrt(0.10² + 0.10²)
        val right = Vec3(-cosYaw, 0f, sinYaw)
        val corner = Vec3(1f, 1f, -2f) + right * (0.85f + 0.10f) + forward * (0.15f + 0.10f)
        assertEquals(sqrt(0.10f * 0.10f + 0.10f * 0.10f), box.gapM(corner), EPSILON)
    }

    @Test
    fun `退化半径与退化轴一律判不进去`() {
        assertFalse(GrabShell.Sphere(Vec3.ZERO, radiusM = 0f).touches(Vec3.ZERO))
        assertFalse(GrabShell.Sphere(Vec3.ZERO, radiusM = Float.NaN).touches(Vec3.ZERO))
        val flatAxisBox =
            GrabShell.Box(
                centerM = Vec3.ZERO,
                rightAxis = Vec3.ZERO,
                upAxis = Vec3.UP,
                forwardAxis = Vec3(0f, 0f, 1f),
                halfExtentsM = Vec3(1f, 1f, 1f),
            )
        assertFalse("姿态没算出来时宁可抓不到", flatAxisBox.touches(Vec3.ZERO))
    }

    @Test
    fun `胶囊壳沿线段的距离与端点封口`() {
        val capsule =
            GrabShell.Capsule(
                aM = Vec3(0f, 0.10f, 0f),
                bM = Vec3(0f, 0.26f, 0f),
                radiusM = 0.03f,
            )
        assertEquals("线段中点正外侧 0.10 m", 0.10f, capsule.gapM(Vec3(0.13f, 0.18f, 0f)), EPSILON)
        assertEquals("顶端正上方 0.05 m", 0.05f, capsule.gapM(Vec3(0f, 0.26f + 0.03f + 0.05f, 0f)), EPSILON)
        assertEquals("线内 = 0", 0f, capsule.gapM(Vec3(0f, 0.18f, 0f)), EPSILON)
    }

    @Test
    fun `胶囊不会把杆身周围的空气算成贴住`() {
        val capsule =
            GrabShell.Capsule(
                aM = Vec3(0f, 0.10f, 0f),
                bM = Vec3(0f, 0.26f, 0f),
                radiusM = 0.03f,
            )
        val oldSphere = GrabShell.Sphere(centerM = Vec3(0f, 0.19f, 0f), radiusM = 0.06f)
        // 杆身旁边 10 cm 的空气：手根本没碰到杆，旧球判据（0.06 + 手 0.055）会抓
        val handInAirM = Vec3(0.10f, 0.18f, 0f)
        assertFalse("胶囊要求手真的贴到杆表面 6.5 cm 以内", capsule.touches(handInAirM))
        assertTrue("旧球把杆周围一圈空气都算成贴住，这就是要改的原因", oldSphere.touches(handInAirM))
        assertTrue("手贴到杆表面应该抓得到", capsule.touches(Vec3(0.03f + 0.04f, 0.18f, 0f)))
    }

    @Test
    fun `复合壳取最近的子壳`() {
        val compound =
            GrabShell.Compound(
                listOf(
                    GrabShell.Sphere(centerM = Vec3(0f, 0f, 0f), radiusM = 0.10f),
                    GrabShell.Box(
                        centerM = Vec3(1f, 0f, 0f),
                        rightAxis = Vec3(1f, 0f, 0f),
                        upAxis = Vec3.UP,
                        forwardAxis = Vec3(0f, 0f, 1f),
                        halfExtentsM = Vec3(0.20f, 0.20f, 0.20f),
                    ),
                ),
            )
        assertEquals("球壳一侧", 0.20f, compound.gapM(Vec3(0.30f, 0f, 0f)), EPSILON)
        assertEquals("盒壳一侧", 0.10f, compound.gapM(Vec3(1.30f, 0f, 0f)), EPSILON)
        assertEquals("两段之间取较近的那个", 0.30f, compound.gapM(Vec3(0.50f, 0f, 0f)), EPSILON)
        assertFalse("空复合壳判不进去", GrabShell.Compound(emptyList()).touches(Vec3.ZERO))
    }

    @Test
    fun `外接半径覆盖各壳最远点`() {
        val around = Vec3(0f, 0f, 0f)
        assertEquals(0.35f, GrabShell.Sphere(Vec3(0f, 0f, 0.10f), radiusM = 0.25f).boundingRadiusM(around), EPSILON)
        assertEquals(
            "盒的外接球 = 到中心距离 + 半尺寸模",
            0.10f + Vec3(0.20f, 0.10f, 0.20f).length(),
            GrabShell.Box(
                centerM = Vec3(0f, 0f, 0.10f),
                rightAxis = Vec3(1f, 0f, 0f),
                upAxis = Vec3.UP,
                forwardAxis = Vec3(0f, 0f, 1f),
                halfExtentsM = Vec3(0.20f, 0.10f, 0.20f),
            ).boundingRadiusM(around),
            EPSILON,
        )
        assertEquals(
            "胶囊 = 远端 + 半径",
            0.30f + 0.03f,
            GrabShell.Capsule(Vec3(0f, 0.10f, 0f), Vec3(0f, 0.30f, 0f), radiusM = 0.03f)
                .boundingRadiusM(around),
            EPSILON,
        )
        assertEquals(
            "复合 = 子壳最大值",
            0.35f,
            GrabShell.Compound(
                listOf(
                    GrabShell.Sphere(Vec3(0f, 0f, 0.10f), radiusM = 0.25f),
                    GrabShell.Sphere(Vec3(0f, 0f, 0f), radiusM = 0.10f),
                ),
            ).boundingRadiusM(around),
            EPSILON,
        )
    }

    @Test
    fun `壳跟着四元数旋转_球盒胶囊与复合都算`() {
        // 绕 +Y 转 +90°：世界 X → 世界 −Z（与 `FlightQuat.rotate` 同一约定）
        val quarterTurn = FlightQuat.fromAxisAngle(Vec3.UP, Math.toRadians(90.0).toFloat())

        val sphere = GrabShell.Sphere(centerM = Vec3(0.40f, 0f, 0f), radiusM = 0.10f).rotatedBy(quarterTurn)
        assertEquals("球心转到 −Z", -0.40f, (sphere as GrabShell.Sphere).centerM.z, 1e-4f)
        assertEquals("球心 x 归零", 0f, sphere.centerM.x, 1e-4f)
        assertEquals("球半径不变", 0.10f, sphere.radiusM, EPSILON)

        // 长边沿世界 X 的盒：转过 90° 后长边该沿世界 Z
        val box =
            GrabShell.Box(
                centerM = Vec3(0f, 0f, 0f),
                rightAxis = Vec3(1f, 0f, 0f),
                upAxis = Vec3.UP,
                forwardAxis = Vec3(0f, 0f, 1f),
                halfExtentsM = Vec3(0.50f, 0.10f, 0.10f),
            ).rotatedBy(quarterTurn) as GrabShell.Box
        assertFalse("转之前命中的世界 X 端点，转之后不该再命中", box.touches(Vec3(0.50f, 0f, 0f)))
        assertTrue("转之后长边在世界 Z 上", box.touches(Vec3(0f, 0f, -0.50f)))

        val capsule =
            (GrabShell.Capsule(aM = Vec3(0.10f, 0f, 0f), bM = Vec3(0.30f, 0f, 0f), radiusM = 0.02f)
                .rotatedBy(quarterTurn) as GrabShell.Capsule)
        assertEquals("胶囊两端一起转 z", -0.10f, capsule.aM.z, 1e-4f)
        assertEquals("胶囊两端一起转 z", -0.30f, capsule.bM.z, 1e-4f)
        assertEquals("胶囊侧面距离不变", 0.05f, capsule.gapM(Vec3(0.02f + 0.05f, 0f, -0.20f)), EPSILON)

        val compound = GrabShell.Compound(listOf(GrabShell.Sphere(Vec3(0.40f, 0f, 0f), radiusM = 0.10f))).rotatedBy(quarterTurn)
        assertFalse("复合里的子壳也要转", compound.touches(Vec3(0.40f, 0f, 0f)))
        assertTrue("复合里的子壳转到了 −Z", compound.touches(Vec3(0f, 0f, -0.40f)))
    }

    @Test
    fun `圆柱壳扣半径与端盖_桌面不会被球冠鼓出去`() {
        // 圆桌桌面：半径 0.34 m、厚 0.10 m（半高 0.05），柱心在桌面中心
        val table =
            GrabShell.Cylinder(
                centerM = Vec3(0f, 0.70f, 0f),
                axisM = Vec3.UP,
                halfHeightM = 0.05f,
                radiusM = 0.34f,
            )
        assertEquals("柱内 = 0", 0f, table.gapM(Vec3(0f, 0.70f, 0f)), EPSILON)
        assertEquals("侧面外 0.10 m", 0.10f, table.gapM(Vec3(0.44f, 0.70f, 0f)), EPSILON)
        assertEquals("顶面正上方 0.10 m", 0.10f, table.gapM(Vec3(0f, 0.85f, 0f)), EPSILON)
        // 顶面外 + 侧面外同时超：最近点是端盖圆边，距离 = sqrt(0.10² + 0.10²)
        assertEquals(
            "斜上方取到端盖圆边",
            sqrt(0.10f * 0.10f + 0.10f * 0.10f),
            table.gapM(Vec3(0.44f, 0.85f, 0f)),
            EPSILON,
        )
        // 用同半径的胶囊近似会鼓出半球：桌面上方 30 cm 的空气被判成贴住 —— 这正是要避免的
        val capsuleLookAlike =
            GrabShell.Capsule(aM = Vec3(0f, 0.65f, 0f), bM = Vec3(0f, 0.75f, 0f), radiusM = 0.34f)
        val handAboveM = Vec3(0f, 0.70f + 0.30f, 0f)
        assertTrue("胶囊近似会把桌面上方判成贴住（对照组）", capsuleLookAlike.touches(handAboveM))
        assertFalse("圆柱不会", table.touches(handAboveM))
        assertTrue("手贴到桌面（差 3 cm）应该抓得到", table.touches(Vec3(0f, 0.75f + 0.03f, 0f)))
    }

    @Test
    fun `圆柱沿竖轴的高度区间与轴线方向都生效`() {
        // 立柱：从 y=0 到 y=0.70 的细柱，贴在桌面下方（同为竖直轴）
        val column =
            GrabShell.Cylinder(
                centerM = Vec3(0f, 0.35f, 0f),
                axisM = Vec3.UP,
                halfHeightM = 0.35f,
                radiusM = 0.075f,
            )
        assertEquals("柱身侧面外 0.05 m", 0.05f, column.gapM(Vec3(0.125f, 0.30f, 0f)), EPSILON)
        assertEquals("柱底正下方 0.10 m", 0.10f, column.gapM(Vec3(0f, -0.10f, 0f)), EPSILON)
        // 轴线反转（朝下）不该改变距离：圆柱对轴向符号不敏感
        val flipped = column.copy(axisM = Vec3(0f, -1f, 0f))
        assertEquals(0.05f, flipped.gapM(Vec3(0.125f, 0.30f, 0f)), EPSILON)
        // 轴向非单位长度（未归一）也要算出同一结果
        val longerAxis = column.copy(axisM = Vec3(0f, 3f, 0f))
        assertEquals(0.05f, longerAxis.gapM(Vec3(0.125f, 0.30f, 0f)), EPSILON)
    }

    @Test
    fun `圆柱随四元数与平移一起走`() {
        // 一根沿世界 X 横放的圆柱，绕 +Y 转 90° 后轴线该落到世界 −Z
        val quarterTurn = FlightQuat.fromAxisAngle(Vec3.UP, Math.toRadians(90.0).toFloat())
        val lying =
            GrabShell.Cylinder(
                centerM = Vec3(0f, 1f, 0f),
                axisM = Vec3(1f, 0f, 0f),
                halfHeightM = 0.50f,
                radiusM = 0.05f,
            ).rotatedBy(quarterTurn).translatedBy(Vec3(2f, 0f, 0f))
                as GrabShell.Cylinder
        assertEquals("中心跟着转 + 平移", 2f, lying.centerM.x, 1e-4f)
        assertEquals("轴线转到 −Z", -1f, lying.axisM.z, 1e-4f)
        assertTrue("转之后沿世界 −Z 的端点命中", lying.touches(Vec3(2f, 1f, -0.50f)))
        assertFalse("原世界 X 端点不该再命中", lying.touches(Vec3(2.50f, 1f, 0f)))
        val expectedBoundingRadius = sqrt(0.50f * 0.50f + 0.05f * 0.05f)
        assertEquals(
            "外接半径 = 半高与半径的斜边",
            expectedBoundingRadius,
            lying.boundingRadiusM(lying.centerM),
            EPSILON,
        )
    }

    @Test
    fun `退化圆柱判不进去`() {
        assertFalse(
            GrabShell.Cylinder(Vec3.ZERO, Vec3.UP, halfHeightM = 0.10f, radiusM = 0f).touches(Vec3.ZERO),
        )
        assertFalse(
            GrabShell.Cylinder(Vec3.ZERO, Vec3.UP, halfHeightM = 0f, radiusM = 0.10f).touches(Vec3.ZERO),
        )
        assertFalse(
            "轴线没算出来",
            GrabShell.Cylinder(Vec3.ZERO, Vec3.ZERO, halfHeightM = 0.10f, radiusM = 0.10f).touches(Vec3.ZERO),
        )
    }

    @Test
    fun `实体内部任意深处都算命中_可抓握区不是表面外一层薄壳`() {
        // 用户 2026-12-08 复核口径：可抓握区 = 模型实体 ∪ 表面外扩 1 cm，**实体内部全部算命中**。
        // 若被实现成"表面外 1 cm 的薄壳"，深度超过 1 cm 的内部点会得到正距离读数而漏判；
        // 这一条就是那个形态的回归锁（不是测手感，是测判据的集合形状）。
        val deepInsideM = 0.20f

        val sphere = GrabShell.Sphere(centerM = Vec3(0f, 1f, 0f), radiusM = 0.50f)
        assertEquals("球心（最深点）距离 0", 0f, sphere.gapM(Vec3(0f, 1f, 0f)), EPSILON)
        assertTrue("球心算命中", sphere.touches(Vec3(0f, 1f, 0f)))

        val box =
            GrabShell.Box(
                centerM = Vec3(0f, 1f, 0f),
                rightAxis = Vec3(1f, 0f, 0f),
                upAxis = Vec3.UP,
                forwardAxis = Vec3(0f, 0f, 1f),
                halfExtentsM = Vec3(0.50f, 0.50f, 0.50f),
            )
        // 从 +X 面往盒内 20 cm（比 1 cm 外扩大 20 倍）：仍是 0，不是 0.20
        val insideBox = Vec3(0.50f - deepInsideM, 1f, 0f)
        assertEquals("盒内 20 cm 深处距离 0", 0f, box.gapM(insideBox), EPSILON)
        assertTrue("盒内 20 cm 深处算命中", box.touches(insideBox))

        val capsule =
            GrabShell.Capsule(aM = Vec3(0f, 0.5f, 0f), bM = Vec3(0f, 1.5f, 0f), radiusM = 0.20f)
        assertEquals("胶囊轴内距离 0", 0f, capsule.gapM(Vec3(0f, 1f, 0f)), EPSILON)
        assertTrue("胶囊轴内算命中", capsule.touches(Vec3(0f, 1f, 0f)))

        val cylinder =
            GrabShell.Cylinder(
                centerM = Vec3(0f, 1f, 0f),
                axisM = Vec3.UP,
                halfHeightM = 0.50f,
                radiusM = 0.30f,
            )
        assertEquals("圆柱轴内距离 0", 0f, cylinder.gapM(Vec3(0f, 1f, 0f)), EPSILON)
        assertTrue("圆柱轴内算命中", cylinder.touches(Vec3(0f, 1f, 0f)))

        val compound = GrabShell.Compound(listOf(sphere, box))
        assertTrue("复合壳的任一子壳内部也算命中", compound.touches(Vec3(0.30f, 1f, 0f)))
    }

    private companion object {
        /** 浮点比较容差（米）：1 µm，远小于任何真实手感差异。 */
        const val EPSILON = 1e-5f
    }
}

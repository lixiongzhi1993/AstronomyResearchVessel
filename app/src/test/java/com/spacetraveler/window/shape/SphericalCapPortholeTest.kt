package com.spacetraveler.window.shape

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * 球冠玻璃网格的几何判据（施工图 §5.1 的"三条判据"在网格层的落地）。
 *
 * ## 为什么要逐面断言法线方向
 *
 * Portal 窗面**只画正面**（KB §7.2.3：绕序/法线朝错时 `PASSTHROUGH` 变成纯黑）。
 * 一条"整体看起来对了"的截图判据发现不了"只有 3 个三角形绕反"，
 * 而那 3 个三角形正是玩家凑近时看到的那几个洞。
 */
class SphericalCapPortholeTest {

    /** 参考几何：`d ≈ 0.73` 的望远镜球冠（R ≈ 0.903、r ≈ 0.531，见表 B）。 */
    private val referenceCapRadius = 0.903
    private val referenceRimRadius = 0.531

    @Test
    fun `每个顶点都落在球面上`() {
        val mesh = buildSphericalCapPorthole(referenceCapRadius, referenceRimRadius)
        val radius = mesh.capRadiusM
        val centerZ = mesh.centerZ
        mesh.glass.forEach { triangle ->
            listOf(triangle.first, triangle.second, triangle.third).forEach { point ->
                // 顶点到球心 (0, 0, d) 的距离必须等于 R
                val distance = sqrt(point.x * point.x + point.y * point.y + (point.z - centerZ) * (point.z - centerZ))
                assertEquals("顶点偏离球面 ${abs(distance - radius)} m", radius, distance, 2e-5f)
            }
        }
    }

    @Test
    fun `窗缘落在墙面上且半径等于给定值`() {
        val mesh = buildSphericalCapPorthole(referenceCapRadius, referenceRimRadius)
        val rimPoints = mesh.glass.flatMap { listOf(it.first, it.second, it.third) }
            .filter { abs(it.z) < 1e-6f }
            .distinct()
        assertTrue("窗缘必须有一圈顶点落在 z = 0", rimPoints.size >= 8)
        rimPoints.forEach { point ->
            assertEquals("窗缘半径必须等于 ${mesh.rimRadiusM}", mesh.rimRadiusM, hypot(point.x, point.y), 2e-5f)
        }
    }

    @Test
    fun `顶点在墙外且矢高等于球面半径减球心距`() {
        val mesh = buildSphericalCapPorthole(referenceCapRadius, referenceRimRadius)
        assertTrue("顶点必须向房间外鼓（z < 0）", mesh.apexZ < 0f)
        assertEquals("apexZ 必须等于 −sag", -mesh.sagittaM, mesh.apexZ, 1e-6f)
        // 恒等式：R = hypot(d, r)
        assertEquals(mesh.capRadiusM, hypot(mesh.centerZ, mesh.rimRadiusM), 2e-5f)
    }

    @Test
    fun `玻璃上每一点都在墙面外侧或墙面上`() {
        // 这一条挡的是"鼓错方向"：若把 z = d − √(R²−ρ²) 写成 √(R²−ρ²) − d，
        // 玻璃会朝房间内鼓出来，玩家会看到一块顶到脸上的玻璃，而 Portal 仍是"正常出图"。
        val mesh = buildSphericalCapPorthole(referenceCapRadius, referenceRimRadius)
        mesh.glass.forEach { triangle ->
            listOf(triangle.first, triangle.second, triangle.third).forEach { point ->
                assertTrue("顶点 z=${point.z} 必须 ≤ 0（不进入房间）", point.z <= 1e-6f)
            }
        }
    }

    @Test
    fun `翻倍后的球冠法线仍在合理范围`() {
        // 窗缘半径 0.838 / R 1.082 ⇒ 边缘法线 z = cos(a) ≈ 0.633。
        // 旧参考几何是 0.81；这条锁的是"加大窗口后 Portal 窗面不会被扫成掠射"。
        val mesh = buildSphericalCapPorthole(capRadiusM = 1.082, rimRadiusM = 0.838, ringCount = 20, segmentCount = 96)
        var worstTilt = 1f
        mesh.glass.forEach { triangle ->
            val normal = triangle.normal
            assertTrue("大窗的法线 z=${normal.z} 必须为正（朝房间内侧）", normal.z > 0f)
            worstTilt = minOf(worstTilt, normal.z)
        }
        assertTrue("大窗最斜的法线 z 分量 $worstTilt 不该低到 0.6 以下", worstTilt > 0.6f)
        assertTrue("大窗必须比参考几何更斜", worstTilt < 0.81f)
    }

    @Test
    fun `所有三角形法线朝房间内侧`() {
        val mesh = buildSphericalCapPorthole(referenceCapRadius, referenceRimRadius)
        assertTrue("至少要有三角形", mesh.glass.isNotEmpty())
        var worstTilt = 1f
        mesh.glass.forEach { triangle ->
            val normal = triangle.normal
            assertTrue("法线 z=${normal.z} 必须为正（朝房间内侧）", normal.z > 0f)
            worstTilt = minOf(worstTilt, normal.z)
        }
        // 窗缘处的法线最斜：R=0.903、r=0.531 ⇒ cos a = d/R ≈ 0.81，即最小 z 分量约 0.81
        assertTrue("最斜的法线 z 分量 $worstTilt 不该低到 0.7 以下", worstTilt > 0.7f)
    }

    @Test
    fun `法线与球心方向一致`() {
        val mesh = buildSphericalCapPorthole(referenceCapRadius, referenceRimRadius)
        val centerZ = mesh.centerZ
        val radius = mesh.capRadiusM
        mesh.glass.forEach { triangle ->
            val normal = triangle.normal
            val centroidX = (triangle.first.x + triangle.second.x + triangle.third.x) / 3f
            val centroidY = (triangle.first.y + triangle.second.y + triangle.third.y) / 3f
            val centroidZ = (triangle.first.z + triangle.second.z + triangle.third.z) / 3f
            val expectedX = -centroidX / radius
            val expectedY = -centroidY / radius
            val expectedZ = (centerZ - centroidZ) / radius
            val deviation = abs(normal.x - expectedX) + abs(normal.y - expectedY) + abs(normal.z - expectedZ)
            assertTrue("法线与 (球心 − 重心) 方向偏差 $deviation 过大", deviation < 0.05f)
        }
    }

    @Test
    fun `分段数决定三角形数量`() {
        val mesh = buildSphericalCapPorthole(referenceCapRadius, referenceRimRadius, ringCount = 3, segmentCount = 12)
        // 顶点环 12 个 + 两圈 12 个 ⇒ 三角形 = 12（扇）+ 2 × 12 × 2（格）
        assertEquals(12 + 2 * 12 * 2, mesh.glass.size)
    }

    @Test
    fun `自适应分段保持原有折线密度`() {
        // 旧口径（r=0.42 / R=0.803 / 48 段 / 12 环）必须算出与默认常量相同的值：
        // 这条挡的是"改了判据顺手把既有窗也加粗/加密"。
        val old = sphericalCapTessellation(capRadiusM = 0.803, rimRadiusM = 0.418)
        assertEquals("旧口径的周向段数必须仍是 48", 48, old.segmentCount)
        assertEquals("旧口径的径向环数必须仍是 12", 12, old.ringCount)

        // 2026-12-02 的翻倍口径（r=0.838 / R=1.082，a≈50.7°）：
        // 弦长仍 ≈0.055 m ⇒ 段数翻倍；角步长仍 ≈2.61° ⇒ 环数按 50.7/2.61 向上取整。
        val doubled = sphericalCapTessellation(capRadiusM = 1.082, rimRadiusM = 0.838)
        assertEquals(96, doubled.segmentCount)
        assertEquals(20, doubled.ringCount)
        assertTrue("翻倍后必须加密", doubled.segmentCount > old.segmentCount)
    }

    @Test
    fun `自适应分段在极端参数下仍夹在预算内`() {
        // 极小窗：弦比被夹到 1 ⇒ 段数落到下限；角度极小 ⇒ 环数落到下限。
        val tiny = sphericalCapTessellation(capRadiusM = 1.0, rimRadiusM = 0.001)
        assertEquals(SPHERICAL_CAP_MIN_SEGMENT_COUNT, tiny.segmentCount)
        assertEquals(SPHERICAL_CAP_MIN_RING_COUNT, tiny.ringCount)

        // 极大窗：r=2.4 / R=2.5 需要 ≈274 段 ⇒ 夹到上限；环数按 a≈73.7° 算 ≈29。
        val huge = sphericalCapTessellation(capRadiusM = 2.5, rimRadiusM = 2.4)
        assertEquals(SPHERICAL_CAP_MAX_SEGMENT_COUNT, huge.segmentCount)
        assertTrue("环数 ${huge.ringCount} 必须在预算内", huge.ringCount in SPHERICAL_CAP_MIN_RING_COUNT..SPHERICAL_CAP_MAX_RING_COUNT)
        assertTrue("大角度窗必须比旧口径更密", huge.ringCount > SPHERICAL_CAP_MIN_RING_COUNT)
    }

    @Test
    fun `自适应分段的非法参数直接拒绝`() {
        val rejected = listOf<() -> Unit>(
            { sphericalCapTessellation(0.0, 0.5) },
            { sphericalCapTessellation(1.0, 0.0) },
            { sphericalCapTessellation(1.0, 1.0) },
            { sphericalCapTessellation(1.0, 1.2) },
        )
        rejected.forEach { block ->
            val threw = runCatching { block() }.exceptionOrNull() is IllegalArgumentException
            assertTrue("这组参数应当被拒绝", threw)
        }
    }

    @Test
    fun `非法参数直接拒绝`() {
        val rejected = listOf<() -> Unit>(
            { buildSphericalCapPorthole(0.0, 0.5) },
            { buildSphericalCapPorthole(-1.0, 0.5) },
            { buildSphericalCapPorthole(1.0, 0.0) },
            { buildSphericalCapPorthole(1.0, 1.0) },
            { buildSphericalCapPorthole(1.0, 1.5) },
            { buildSphericalCapPorthole(1.0, 0.5, ringCount = 0) },
            { buildSphericalCapPorthole(1.0, 0.5, segmentCount = 2) },
        )
        rejected.forEach { block ->
            val threw =
                runCatching { block() }.exceptionOrNull() is IllegalArgumentException
            assertTrue("这组参数应当被拒绝", threw)
        }
    }
}

/**
 * 窗框圈的四条面法线判据。
 *
 * 一个环有四个朝外的方向，任何一面绕反都会在某个视角变成一个"洞"：
 * 玩家凑到目镜前时，视线恰好会从窗缘旁边掠过去扫到内壁。
 */
class SphericalCapBezelTest {

    private val rimRadius = 0.531
    private val width = 0.03
    private val front = 0.02
    private val back = 0.05

    private fun bezel(): List<MeshTriangle3> =
        buildSphericalCapBezel(rimRadius, width, front, back, segmentCount = 16)

    @Test
    fun `四面数量正确`() {
        // 每个分段 8 个三角形（四面 × 2）
        assertEquals(16 * 8, bezel().size)
    }

    @Test
    fun `每个三角形都有面积`() {
        bezel().forEach { triangle ->
            assertTrue("退化三角形（面积 ${triangle.areaM2()}）", triangle.areaM2() > 1e-9f)
        }
    }

    @Test
    fun `前环面朝房间内侧、后环面朝外`() {
        var frontFaces = 0
        var backFaces = 0
        bezel().forEach { triangle ->
            val normal = triangle.normal
            val centroidZ = (triangle.first.z + triangle.second.z + triangle.third.z) / 3f
            when {
                centroidZ > 0f -> {
                    // 前环面：法线必须朝 +z，且不能是外壁/内壁（那两者 |z| 分量为 0）
                    if (kotlin.math.abs(normal.x) < 0.1f && kotlin.math.abs(normal.y) < 0.1f) {
                        assertTrue("前环面法线 z=${normal.z} 必须为正", normal.z > 0.9f)
                        frontFaces += 1
                    }
                }
                else -> {
                    if (kotlin.math.abs(normal.x) < 0.1f && kotlin.math.abs(normal.y) < 0.1f) {
                        assertTrue("后环面法线 z=${normal.z} 必须为负", normal.z < -0.9f)
                        backFaces += 1
                    }
                }
            }
        }
        // 前后各 16 × 2 个三角形
        assertEquals(32, frontFaces)
        assertEquals(32, backFaces)
    }

    @Test
    fun `外壁朝外、内壁朝孔心`() {
        var outerWalls = 0
        var innerWalls = 0
        bezel().forEach { triangle ->
            val normal = triangle.normal
            if (kotlin.math.abs(normal.z) > 0.1f) return@forEach
            val centroidX = (triangle.first.x + triangle.second.x + triangle.third.x) / 3f
            val centroidY = (triangle.first.y + triangle.second.y + triangle.third.y) / 3f
            val radialLength = kotlin.math.hypot(centroidX, centroidY)
            if (radialLength < 1e-6f) return@forEach
            val radialDot = (normal.x * centroidX + normal.y * centroidY) / radialLength
            if (radialDot > 0f) {
                assertTrue("外壁法线必须径向朝外（dot=$radialDot）", radialDot > 0.9f)
                outerWalls += 1
            } else {
                assertTrue("内壁法线必须朝向孔心（dot=$radialDot）", radialDot < -0.9f)
                innerWalls += 1
            }
        }
        assertEquals(32, outerWalls)
        assertEquals(32, innerWalls)
    }

    @Test
    fun `非法参数直接拒绝`() {
        val rejected = listOf<() -> Unit>(
            { buildSphericalCapBezel(0.0, 0.03, 0.02, 0.05) },
            { buildSphericalCapBezel(0.5, 0.0, 0.02, 0.05) },
            { buildSphericalCapBezel(0.5, 0.03, 0.0, 0.05) },
            { buildSphericalCapBezel(0.5, 0.03, 0.02, -0.05) },
            { buildSphericalCapBezel(0.5, 0.03, 0.02, 0.05, segmentCount = 2) },
        )
        rejected.forEach { block ->
            assertTrue("这组参数应当被拒绝", runCatching { block() }.exceptionOrNull() is IllegalArgumentException)
        }
    }
}

package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 手柄指向 → HUD 落点的纯几何回归锁（需求第 9 条 2026-12-04 补充）。
 *
 * 锁三件事：**落在面板的哪个 UV**、**命中哪个标签页 / 按钮**、**什么时候不算命中**
 * （平行、背后、面板外）。全部用注入的射线断言，不需要手柄、不需要模拟器。
 */
class ImmersiveHudPointerTest {

    private val params = ImmersiveChartParams.DEFAULT

    /** 玩家站在 FRONT 面外 0.6 m、略高于面板：能给出一条从眼睛打到面板的射线。 */
    private val eye = Vec3(0f, 0.30f, -1.60f)

    private fun poseFront(): ImmersiveHudPose = ImmersiveGeometry.hudPoseOnFace(
        face = ImmersiveCubeFace.FRONT,
        playerPositionM = eye,
        cubeCenterM = Vec3.ZERO,
        params = params,
    )

    /** 从眼睛打向面板上某个 UV 点的射线。 */
    private fun rayTo(pose: ImmersiveHudPose, u: Double, v: Double): ImmersivePickRay {
        val target = pose.centerM +
            pose.right * ((u - 0.5) * ImmersiveHud.PANEL_WIDTH_M).toFloat() +
            pose.up * ((v - 0.5) * ImmersiveHud.PANEL_HEIGHT_M).toFloat()
        return ImmersivePickRay(originM = eye, direction = (target - eye).normalized())
    }

    @Test
    fun searchControlsAndEveryVisibleResultShareThePinchAndPointerLayout() {
        val pose = poseFront()
        for (count in listOf(0, 1, 5, 6, 10)) {
            val context = ImmersiveHudLayout.Context(resultCount = count)
            val regions = ImmersiveHudLayout.searchRegions(count)
            assertEquals(3 + count, regions.size)
            assertEquals(ImmersiveHudLayout.Target.Search.entries, regions.take(3).map { it.target })
            for ((rect, target) in regions) {
                val ray = rayTo(pose, rect.centerU, rect.centerV)
                val hit = ImmersiveHudPointer.hit(pose, ray, ImmersiveHudTab.SEARCH, context)!!
                assertEquals(target, hit.target)
                assertEquals(target, ImmersiveHudPointer.atPoint(pose, hit.pointM, ImmersiveHudTab.SEARCH, context)?.target)
                assertEquals(rect, ImmersiveHudLayout.regionOf(target, context))
            }
        }
    }

    @Test
    fun `打在面板中心时 UV 是 0点5 且不命中任何按钮`() {
        val pose = poseFront()
        val hit = ImmersiveHudPointer.hit(pose, rayTo(pose, 0.5, 0.5), ImmersiveHudTab.SETTINGS)
        assertNotNull(hit)
        assertEquals(0.5, hit!!.u, 1e-4)
        assertEquals(0.5, hit.v, 1e-4)
        assertNull("面板中心是空白区，不应命中标签页或按钮", hit.target)
    }

    @Test
    fun `落点就在面板平面上`() {
        val pose = poseFront()
        val hit = ImmersiveHudPointer.hit(pose, rayTo(pose, 0.3, 0.2), ImmersiveHudTab.SETTINGS)
        assertNotNull(hit)
        val offset = hit!!.pointM - pose.centerM
        assertEquals(0.0, Vec3.dot(offset, pose.normal).toDouble(), 1e-4)
    }

    @Test
    fun `设置页左按钮命中星图对齐`() {
        val pose = poseFront()
        val hit = ImmersiveHudPointer.hit(pose, rayTo(pose, 0.25, 0.10), ImmersiveHudTab.SETTINGS)
        assertEquals(
            ImmersiveHudLayout.Target.Button(ImmersiveHudAction.ALIGN_CHART),
            hit?.target,
        )
    }

    @Test
    fun `设置页右按钮命中重置星图`() {
        val pose = poseFront()
        val hit = ImmersiveHudPointer.hit(pose, rayTo(pose, 0.75, 0.10), ImmersiveHudTab.SETTINGS)
        assertEquals(
            ImmersiveHudLayout.Target.Button(ImmersiveHudAction.RESET_CHART),
            hit?.target,
        )
    }

    @Test
    fun `航线页右按钮命中删除航点`() {
        val pose = poseFront()
        val hit = ImmersiveHudPointer.hit(pose, rayTo(pose, 0.75, 0.10), ImmersiveHudTab.ROUTE)
        assertEquals(
            ImmersiveHudLayout.Target.Button(ImmersiveHudAction.DELETE_WAYPOINT),
            hit?.target,
        )
    }

    @Test
    fun `同一位置在不同页命中不同按钮`() {
        val pose = poseFront()
        val settings = ImmersiveHudPointer.hit(pose, rayTo(pose, 0.75, 0.10), ImmersiveHudTab.SETTINGS)
        val route = ImmersiveHudPointer.hit(pose, rayTo(pose, 0.75, 0.10), ImmersiveHudTab.ROUTE)
        assertEquals(
            ImmersiveHudLayout.Target.Button(ImmersiveHudAction.RESET_CHART),
            settings?.target,
        )
        assertEquals(
            ImmersiveHudLayout.Target.Button(ImmersiveHudAction.DELETE_WAYPOINT),
            route?.target,
        )
    }

    @Test
    fun `标签页也能点 两页分别命中各自的页`() {
        val pose = poseFront()
        val first = ImmersiveHudPointer.hit(pose, rayTo(pose, 0.10, 0.93), ImmersiveHudTab.SETTINGS)
        val second = ImmersiveHudPointer.hit(pose, rayTo(pose, 0.30, 0.93), ImmersiveHudTab.SETTINGS)
        assertEquals(
            ImmersiveHudLayout.Target.Tab(ImmersiveHudTab.SETTINGS),
            first?.target,
        )
        assertEquals(
            ImmersiveHudLayout.Target.Tab(ImmersiveHudTab.ROUTE),
            second?.target,
        )
    }

    @Test
    fun `平行于面板的射线不命中`() {
        val pose = poseFront()
        // 沿"右"方向走：与法线垂直
        val ray = ImmersivePickRay(originM = pose.centerM, direction = pose.right)
        assertNull(ImmersiveHudPointer.hit(pose, ray, ImmersiveHudTab.SETTINGS))
    }

    @Test
    fun `背向面板的射线不命中`() {
        val pose = poseFront()
        val ray = ImmersivePickRay(originM = eye, direction = (eye - pose.centerM).normalized())
        assertNull(ImmersiveHudPointer.hit(pose, ray, ImmersiveHudTab.SETTINGS))
    }

    @Test
    fun `打在面板外的射线不命中`() {
        val pose = poseFront()
        // 面板半宽 0.21 m：瞄准平面上横向偏 0.35 m 的点 ⇒ u > 1
        val outside = pose.centerM + pose.right * 0.35f
        val ray = ImmersivePickRay(originM = eye, direction = (outside - eye).normalized())
        assertNull(ImmersiveHudPointer.hit(pose, ray, ImmersiveHudTab.SETTINGS))
    }

    @Test
    fun `方位角零度是正前方 九十度是右手边`() {
        val forward = ImmersivePickRay.fromAzimuthElevation(Vec3.ZERO, 0.0, 0.0)
        assertEquals(0f, forward.direction.x, 1e-6f)
        assertEquals(0f, forward.direction.y, 1e-6f)
        assertEquals(-1f, forward.direction.z, 1e-6f)
        val right = ImmersivePickRay.fromAzimuthElevation(Vec3.ZERO, 90.0, 0.0)
        assertEquals(1f, right.direction.x, 1e-6f)
        assertEquals(0f, right.direction.z, 1e-6f)
        val up = ImmersivePickRay.fromAzimuthElevation(Vec3.ZERO, 0.0, 90.0)
        assertEquals(1f, up.direction.y, 1e-6f)
    }

    @Test
    fun `注入射线从眼睛打向面板中心能命中`() {
        val pose = poseFront()
        // 面板中心在眼位下方偏前：方位 0°、俯角由几何决定（这里取负仰角）
        val offset = pose.centerM - eye
        val horizontal = kotlin.math.sqrt(
            (offset.x * offset.x + offset.z * offset.z).toDouble(),
        )
        val azimuth = Math.toDegrees(kotlin.math.atan2(offset.x.toDouble(), -offset.z.toDouble()))
        val elevation = Math.toDegrees(kotlin.math.atan2(offset.y.toDouble(), horizontal))
        val ray = ImmersivePickRay.fromAzimuthElevation(eye, azimuth, elevation)
        val hit = ImmersiveHudPointer.hit(pose, ray, ImmersiveHudTab.SETTINGS)
        assertNotNull("按方位/仰角构造的射线必须打中面板中心", hit)
        assertEquals(0.5, hit!!.u, 1e-3)
        assertEquals(0.5, hit.v, 1e-3)
        assertTrue(abs(hit.distanceM - (offset.length().toDouble())) < 1e-3)
    }
}

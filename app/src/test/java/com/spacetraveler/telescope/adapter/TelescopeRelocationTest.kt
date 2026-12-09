package com.spacetraveler.telescope.adapter

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3
import com.spacetraveler.telescope.TelescopeInstallPlacement
import com.spacetraveler.telescope.TelescopeMountScale
import com.spacetraveler.window.model.HostPlane
import com.spacetraveler.window.model.PlaneId
import com.spacetraveler.window.render.HostSurface
import com.spacetraveler.window.render.PlaneFrame
import com.spacetraveler.window.render.SurfaceKind
import com.spacetraveler.window.shape.Point2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 望远镜松手**落墙**判定的纯函数用例（用户 2026-12-07 R5.3）。
 *
 * 四个判据：
 * 1. 沿同一面墙挪动：仍落回这面墙，锚点跟手、高度不跟手（落地式）；
 * 2. 搬到另一面墙旁边：选离得近的那面墙，朝向由新墙重解（不用手腕姿态）；
 * 3. 离所有墙都太远：`null`（调用方把整机写回原位，不猜一个墙塞进去）；
 * 4. 落点压到真实舷窗：沿墙滑到最近的空位（与首次安装同一条规则）。
 */
class TelescopeRelocationTest {

    /** 装配档：默认眼高 1.6 m（`s≈0.936`），也就是首次安装会用的那一档。 */
    private val mountScale = TelescopeMountScale.forEyeHeight(1.6)

    /** 前墙：地面基准，法线 +Z（指向房间内侧），2 m 半宽。 */
    private val frontFrame =
        PlaneFrame(
            originM = Vec3(0f, 0f, -3f),
            rightAxis = Vec3(1f, 0f, 0f),
            upAxis = Vec3(0f, 1f, 0f),
            normalAxis = Vec3(0f, 0f, 1f),
            halfWidthM = 2f,
            halfHeightM = 1.5f,
        )

    /** 右墙：与前墙在 x = 2 m 相接，法线 −X。 */
    private val rightFrame =
        PlaneFrame(
            originM = Vec3(2f, 0f, 0f),
            rightAxis = Vec3(0f, 0f, -1f),
            upAxis = Vec3(0f, 1f, 0f),
            normalAxis = Vec3(-1f, 0f, 0f),
            halfWidthM = 2f,
            halfHeightM = 1.5f,
        )

    private val frontSurface = HostSurface(SurfaceKind.FRONT, frontFrame, HostPlane(PlaneId(1L), 2f, 1.5f))
    private val rightSurface = HostSurface(SurfaceKind.RIGHT, rightFrame, HostPlane(PlaneId(2L), 2f, 1.5f))

    /** 首次安装的窗心（前墙正中）。 */
    private val originalCenterM: Vec3 =
        Vec3(0f, mountScale.windowCenterHeightM.toFloat(), -3f)

    @Test
    fun `沿同一面墙挪动仍落回这面墙且锚点跟手`() {
        val moved = originalCenterM.plus(Vec3(0.5f, 0f, 0f))
        val result =
            TelescopeRelocationResolver.resolve(
                portholeCenterM = moved,
                surfaces = listOf(frontSurface, rightSurface),
                mountScale = mountScale,
                assemblyHeightM = 0.0,
            )
        assertNotNull("窗心仍贴在前墙上，应当能落墙", result)
        assertEquals(SurfaceKind.FRONT, result!!.surface.kind)
        assertEquals(0.5f, result.anchorX, 1e-3f)
        // 朝向由墙重解：法线 +Z
        val normal = result.installation.portholeRotation.rotate(DoubleVec3(0.0, 0.0, 1.0))
        assertTrue("窗面法线应指向房间内侧 +Z：$normal", normal.z > 0.99)
    }

    @Test
    fun `搬到右墙旁边选离得近的那面墙`() {
        // 离右墙 0.3 m、离前墙 3 m
        val moved = Vec3(1.7f, mountScale.windowCenterHeightM.toFloat(), 0f)
        val result =
            TelescopeRelocationResolver.resolve(
                portholeCenterM = moved,
                surfaces = listOf(frontSurface, rightSurface),
                mountScale = mountScale,
                assemblyHeightM = 0.0,
            )
        assertNotNull("0.3 m 在 0.60 m 吸附带内", result)
        assertEquals(SurfaceKind.RIGHT, result!!.surface.kind)
        // 朝向由右墙重解：法线 −X（不再用手腕姿态）
        val normal = result.installation.portholeRotation.rotate(DoubleVec3(0.0, 0.0, 1.0))
        assertTrue("窗面法线应指向房间内侧 −X：$normal", normal.x < -0.99)
        assertEquals(2.0, result.installation.portholePositionM.x, 1e-6)
    }

    @Test
    fun `离所有墙都太远时不落墙`() {
        val result =
            TelescopeRelocationResolver.resolve(
                portholeCenterM = Vec3(0f, mountScale.windowCenterHeightM.toFloat(), -0.5f),
                surfaces = listOf(frontSurface, rightSurface),
                mountScale = mountScale,
                assemblyHeightM = 0.0,
            )
        assertNull("房间中间（离前墙 2.5 m）不该吸到任意一面墙上", result)
    }

    @Test
    fun `落点压到真实舷窗时沿墙滑到最近的空位`() {
        // 用一面更宽的墙（3 m 半宽）：默认档的球冠窗缘半径接近 0.84 m，2 m 的墙没有第二个位置
        val wideFrame =
            PlaneFrame(
                originM = Vec3(0f, 0f, -3f),
                rightAxis = Vec3(1f, 0f, 0f),
                upAxis = Vec3(0f, 1f, 0f),
                normalAxis = Vec3(0f, 0f, 1f),
                halfWidthM = 3f,
                halfHeightM = 1.5f,
            )
        val wideSurface = HostSurface(SurfaceKind.FRONT, wideFrame, HostPlane(PlaneId(3L), 3f, 1.5f))
        // 前墙正中有一扇 ±0.35 m 的真实窗；留边由窗缘 + 窗框 + 余量给出（约 0.92 m）
        val occupied =
            listOf(
                listOf(
                    Point2(-0.35f, -0.35f),
                    Point2(0.35f, -0.35f),
                    Point2(0.35f, 0.35f),
                    Point2(-0.35f, 0.35f),
                ),
            )
        val result =
            TelescopeRelocationResolver.resolve(
                portholeCenterM = originalCenterM.plus(Vec3(0.2f, 0f, 0f)),
                surfaces = listOf(wideSurface),
                mountScale = mountScale,
                assemblyHeightM = 0.0,
                avoidPolygons = occupied,
            )
        assertNotNull("同一面墙上还有空位，应当能落墙", result)
        assertTrue(
            String.format(
                java.util.Locale.US,
                "锚点 %.3f 不应落在已占区（真实窗 ±0.35 m 再扩留边）内",
                result!!.anchorX,
            ),
            result.anchorX < -1.2f || result.anchorX > 1.2f,
        )
        assertTrue("锚点必须仍在墙内（±3 m − 留边）", kotlin.math.abs(result.anchorX) <= 3f)
    }

    @Test
    fun `落墙时高度取原装配根而不是跟手抬起`() {
        val result =
            TelescopeRelocationResolver.resolve(
                portholeCenterM = originalCenterM.plus(Vec3(0.4f, 0.5f, 0f)),
                surfaces = listOf(frontSurface),
                mountScale = mountScale,
                assemblyHeightM = 0.15,
            )
        assertNotNull(result)
        assertEquals("装配根高度取原值（落地式）", 0.15, result!!.installation.assemblyPositionM.y, 1e-9)
    }

    @Test
    fun `首次安装的窗心就是原围锚点`() {
        // 与 `install` 同一条求解路径：确认测试里的原窗心没有算歪
        val placement =
            TelescopeInstallPlacement.solve(
                wallAnchorM = DoubleVec3(0.0, 0.0, -3.0),
                wallNormalIntoRoom = DoubleVec3(0.0, 0.0, 1.0),
                mountScale = mountScale,
            )
        assertEquals(placement.portholePositionM.y, originalCenterM.y.toDouble(), 1e-5)
        assertEquals(-3.0, placement.portholePositionM.z, 1e-6)
    }
}

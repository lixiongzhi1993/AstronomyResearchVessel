package com.spacetraveler.telescope

import com.spacetraveler.math.DoubleVec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs

/**
 * 摆放求解的判据：**整机、舷窗、球冠几何三者的公共口径必须同时成立**。
 *
 * 这里不测"看起来对不对"，只测四条能反证的口径：
 * 1. 窗心高 = 俯仰轴高；
 * 2. 装配根到窗心的水平距离 = `d`（解球冠用的就是它）；
 * 3. 偏航角把整机的 `−Z` 转到 `−法线`（整机面朝墙）；
 * 4. 舷窗的 `+Z` 转到 `+法线`（玻璃朝房间）。
 */
class TelescopeInstallPlacementTest {

    /** 默认眼高 1.60 m：`s = (1.60 − 0.10) / 1.602 ≈ 0.9363`。 */
    private val mountScale = TelescopeMountScale.forEyeHeight(1.60)

    @Test
    fun `前墙摆放：整机在墙内侧 d 米、窗心抬到转轴高`() {
        val anchor = DoubleVec3(0.0, 0.0, -2.0)
        val placement = TelescopeInstallPlacement.solve(anchor, DoubleVec3(0.0, 0.0, 1.0), mountScale)

        assertEquals("装配根必须沿法线退 d", anchor.z + mountScale.apertureDistanceM, placement.assemblyPositionM.z, 1e-9)
        assertEquals("装配根的 y 取锚点 y（地面）", 0.0, placement.assemblyPositionM.y, 1e-9)
        assertEquals("窗心高度必须等于窗心高", mountScale.windowCenterHeightM, placement.portholePositionM.y, 1e-9)
        assertEquals("窗心必须还在墙上（z 不变）", anchor.z, placement.portholePositionM.z, 1e-9)
        assertEquals("前墙的偏航角必须是 0", 0.0, placement.facingYawRadians, 1e-9)
    }

    @Test
    fun `装配根到窗心的距离等于解球冠用的 d`() {
        // 这条挡的是"用了一处 d、算球冠用了另一处 d"：施工图 §5.2 的原子性在数值上的体现。
        val placement = TelescopeInstallPlacement.solve(
            DoubleVec3(0.4, 0.0, -1.8),
            DoubleVec3(0.0, 0.0, 1.0),
            mountScale,
        )
        assertEquals(mountScale.apertureDistanceM, placement.assemblyDistanceM(), 1e-9)
    }

    @Test
    fun `右墙摆放：偏航 90 度，整机面朝右墙`() {
        // 右墙法线朝左指向房间 ⇒ n = (−1, 0, 0)（玩家站在墙的左边）
        val placement = TelescopeInstallPlacement.solve(DoubleVec3(-2.0, 0.0, 0.0), DoubleVec3(1.0, 0.0, 0.0), mountScale)
        assertEquals("墙法线 +X ⇒ 偏航 +90°", PI / 2.0, placement.facingYawRadians, 1e-9)
        assertEquals(-2.0 + mountScale.apertureDistanceM, placement.assemblyPositionM.x, 1e-9)

        // 整机局部 −Z 旋到世界后必须 = −n
        val forward = placement.assemblyRotation.rotate(DoubleVec3(0.0, 0.0, -1.0))
        assertEquals(-1.0, forward.x, 1e-9)
        assertEquals(0.0, forward.y, 1e-9)
        assertEquals(0.0, forward.z, 1e-9)
    }

    @Test
    fun `后墙摆放：偏航 180 度`() {
        val placement = TelescopeInstallPlacement.solve(DoubleVec3(0.0, 0.0, 2.0), DoubleVec3(0.0, 0.0, -1.0), mountScale)
        assertEquals(PI, abs(placement.facingYawRadians), 1e-9)
        val forward = placement.assemblyRotation.rotate(DoubleVec3(0.0, 0.0, -1.0))
        assertEquals("整机朝向必须背离房间法线", 1.0, forward.z, 1e-9)
    }

    @Test
    fun `舷窗的加 Z 旋到房间法线`() {
        val placement = TelescopeInstallPlacement.solve(DoubleVec3(0.3, 0.0, -1.5), DoubleVec3(0.0, 0.0, 1.0), mountScale)
        val glassNormal = placement.portholeRotation.rotate(DoubleVec3.AXIS_Z)
        assertEquals(0.0, glassNormal.x, 1e-9)
        assertEquals(0.0, glassNormal.y, 1e-9)
        assertEquals("玻璃法线必须指向房间内侧", 1.0, glassNormal.z, 1e-9)
    }

    @Test
    fun `默认指向角下窗缘一定在望远镜专用上限内`() {
        // 眼高从 1.36 到 1.73 全档都要成立（窗口随 s 缩放）：
        // 2026-12-02 把 θ 从 25° 提到 46°、上限从 0.60 换成专用窗的 1.10 m 之后，
        // 窗缘落在 0.715…0.906 m —— 这条遍历断言把"最高眼高也不超上限"锁住。
        val heights = listOf(1.36, 1.45, 1.55, 1.60, 1.65, 1.73)
        heights.forEach { eyeHeight ->
            val scale = TelescopeMountScale.forEyeHeight(eyeHeight)
            val placement = TelescopeInstallPlacement.solve(
                DoubleVec3(0.0, 0.0, -2.0),
                DoubleVec3(0.0, 0.0, 1.0),
                scale,
            )
            assertTrue(
                "眼高 ${eyeHeight}m 时窗缘 ${placement.aperture.rimRadiusM}m 超出 1.10m 上限",
                placement.aperture.accepted,
            )
            assertTrue(
                "眼高 ${eyeHeight}m 时窗缘 ${placement.aperture.rimRadiusM}m 必须大于旧上限 0.60m（否则没放大）",
                placement.aperture.rimRadiusM > TelescopeApertureGeometry.MAX_RIM_RADIUS_M,
            )
            assertTrue("窗缘半径必须为正", placement.aperture.rimRadiusM > 0.0)
            assertTrue("矢高必须为正", placement.aperture.sagittaM > 0.0)
        }
    }

    @Test
    fun `默认眼高下窗缘翻倍到一六八米直径`() {
        val placement = TelescopeInstallPlacement.solve(
            DoubleVec3(0.0, 0.0, -2.0),
            DoubleVec3(0.0, 0.0, 1.0),
            TelescopeMountScale.forEyeHeight(1.60),
        )
        assertEquals("直径应约为 1.68 m", 1.68, placement.aperture.rimRadiusM * 2.0, 0.02)
        assertEquals("指向角必须是 46°", 46.0, placement.aperture.thetaDegrees, 1e-9)
    }

    @Test
    fun `墙面锚点：墙够宽时保留玩家正前方的投影`() {
        // 前墙半宽 3.0 m、留边 0.55 m ⇒ 合法区间 [−2.45, 2.45]
        assertEquals(0.42f, TelescopeInstallPlacement.clampWallAnchorX(0.42f, 3.0f, 0.55f), 1e-6f)
        assertEquals("右边界要保留到 limit 本身", 2.45f, TelescopeInstallPlacement.clampWallAnchorX(2.60f, 3.0f, 0.55f), 1e-6f)
        assertEquals("左边界对称", -2.45f, TelescopeInstallPlacement.clampWallAnchorX(-2.60f, 3.0f, 0.55f), 1e-6f)
    }

    @Test
    fun `墙面锚点：墙比两倍留边还窄时退到墙心`() {
        // 0.66 m 外那种床头板类小墙（半宽 0.33 m < 留边 0.55 m）：没有合法落点，只能居中。
        // 这条钉住的是"兜底选墙可能把小墙上的望远镜摆到墙心"这一已知后果，不要当成正确行为。
        assertEquals(0f, TelescopeInstallPlacement.clampWallAnchorX(0.30f, 0.33f, 0.55f), 1e-6f)
        assertEquals(0f, TelescopeInstallPlacement.clampWallAnchorX(-0.30f, 0.33f, 0.55f), 1e-6f)
    }

    @Test
    fun `墙面锚点：刚够宽时从墙心一路放到边界`() {
        // 半宽恰好等于留边：只有墙心一个合法点
        assertEquals(0f, TelescopeInstallPlacement.clampWallAnchorX(0.1f, 0.55f, 0.55f), 1e-6f)
        // 半宽略大：区间很窄但仍连续
        assertEquals(0.05f, TelescopeInstallPlacement.clampWallAnchorX(0.30f, 0.60f, 0.55f), 1e-6f)
    }

    @Test
    fun `地板和天花板不能装望远镜`() {
        val rejected = listOf(
            DoubleVec3(0.0, 1.0, 0.0),
            DoubleVec3(0.0, -1.0, 0.0),
        )
        rejected.forEach { normal ->
            val threw = runCatching {
                TelescopeInstallPlacement.solve(DoubleVec3.ZERO, normal, mountScale)
            }.exceptionOrNull() is IllegalArgumentException
            assertTrue("法线 $normal 应当被拒绝", threw)
        }
    }

    @Test
    fun `非单位或斜向的墙面法线被拒绝`() {
        val rejected = listOf(
            DoubleVec3(0.0, 0.0, 2.0), // 未单位化
            DoubleVec3(0.0, 0.0, 0.0), // 零向量
            DoubleVec3(0.0, 0.5, 0.866), // 竖直分量过大
        )
        rejected.forEach { normal ->
            val threw = runCatching {
                TelescopeInstallPlacement.solve(DoubleVec3.ZERO, normal, mountScale)
            }.exceptionOrNull() is IllegalArgumentException
            assertTrue("法线 $normal 应当被拒绝", threw)
        }
    }
}

package com.spacetraveler.window.demo

import com.spacetraveler.math.Vec3
import com.spacetraveler.window.model.HostPlane
import com.spacetraveler.window.model.PlaneId
import com.spacetraveler.window.model.PortholeStyle
import com.spacetraveler.window.render.HostSurface
import com.spacetraveler.window.render.PlaneFrame
import com.spacetraveler.window.render.SurfaceKind
import com.spacetraveler.window.session.PortholeRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

/**
 * 「侧舷窗」的纯函数契约（零 SDK）：只认左右墙、窗心在墙内、半径有上下限、记录可被恢复重铺。
 *
 * 背景（用户 2026-12-10）：「增加前方，左右方位的舷窗，不要后舷窗」。
 * 前方是既有整墙风挡（`MarkedWallViewport` / `FlightViewportLayout`），
 * 本测试只锁左右两侧那两扇圆窗的几何与标记。
 */
class SideWallViewportTest {

    /**
     * 一面朝向 `+X` 的墙（玩家左侧的墙是 `−X` 侧、其法线朝房间里 `+X`）。
     *
     * 尺寸可配：默认 3.0 × 2.6 m，与真机实测的侧墙（3.50 × 2.56 m / 2.94 × 1.96 m）同量级。
     */
    private fun wall(
        kind: SurfaceKind,
        halfWidthM: Float = 1.5f,
        halfHeightM: Float = 1.3f,
        planeId: Long = 4242L,
    ): HostSurface {
        val normal =
            when (kind) {
                SurfaceKind.LEFT -> Vec3(1f, 0f, 0f)
                SurfaceKind.RIGHT -> Vec3(-1f, 0f, 0f)
                SurfaceKind.BACK -> Vec3(0f, 0f, 1f)
                else -> Vec3(0f, 0f, -1f)
            }
        val frame =
            PlaneFrame(
                originM = Vec3(0f, 1.3f, 0f),
                rightAxis = Vec3(0f, 0f, 1f),
                upAxis = Vec3.UP,
                normalAxis = normal,
                halfWidthM = halfWidthM,
                halfHeightM = halfHeightM,
            )
        return HostSurface(
            kind = kind,
            frame = frame,
            hostPlane = HostPlane(PlaneId(planeId), halfWidthM = halfWidthM, halfHeightM = halfHeightM),
        )
    }

    @Test
    fun 左墙能装上一扇圆形侧舷窗且标记为自动铺的窗() {
        val registry = PortholeRegistry()
        val surface = wall(SurfaceKind.LEFT)
        val id = installSideWallViewport(registry, surface)
        assertNotNull("左墙应能装侧舷窗", id)
        val record = registry.find(id!!)
        assertNotNull(record)
        assertEquals("必须贴在左墙上", surface.hostPlane.planeId, record!!.host?.planeId)
        assertTrue("程序铺的窗必须带自动标记（房间缩小后才允许重铺）", record.autoInstalled)
        assertTrue("轮廓至少要能画出圆", record.outline.size >= 16)
    }

    @Test
    fun 右墙能装上前舷窗同样规格的侧舷窗() {
        val registry = PortholeRegistry()
        val surface = wall(SurfaceKind.RIGHT, planeId = 909L)
        val id = installSideWallViewport(registry, surface)
        assertNotNull("右墙应能装侧舷窗", id)
        assertEquals(PlaneId(909L), registry.find(id!!)?.host?.planeId)
    }

    @Test
    fun 前墙与天花板不装侧舷窗() {
        val registry = PortholeRegistry()
        assertNull(installSideWallViewport(registry, wall(SurfaceKind.FRONT)))
        assertNull(installSideWallViewport(registry, wall(SurfaceKind.CEILING)))
        assertNull(installSideWallViewport(registry, wall(SurfaceKind.FLOOR)))
        assertNull(installSideWallViewport(registry, wall(SurfaceKind.BACK)))
        assertTrue("拒绝时注册表必须保持为空", registry.snapshot().isEmpty())
    }

    @Test
    fun 太窄的墙不硬塞侧舷窗() {
        val registry = PortholeRegistry()
        // 半宽 0.20 m：扣掉边框与留白后可用半尺寸只有 8 cm，低于半径下限 0.16 m。
        assertNull(installSideWallViewport(registry, wall(SurfaceKind.LEFT, halfWidthM = 0.20f)))
        assertTrue(registry.snapshot().isEmpty())
    }

    @Test
    fun 大墙上的侧舷窗半径被上限截断() {
        val registry = PortholeRegistry()
        val surface = wall(SurfaceKind.LEFT, halfWidthM = 4f, halfHeightM = 2f)
        val id = installSideWallViewport(registry, surface)
        assertNotNull(id)
        val outline = registry.find(id!!)!!.outline
        val meanX = outline.map { it.x }.average().toFloat()
        val meanY = outline.map { it.y }.average().toFloat()
        val maxRadius = outline.maxOf { hypot(it.x - meanX, it.y - meanY) }
        assertTrue(
            "半径必须被上限 0.45 m 截断（实测 $maxRadius m）",
            maxRadius in 0.36f..0.46f,
        )
    }

    @Test
    fun 窗连同边框与留白都压在墙内() {
        val registry = PortholeRegistry()
        val surface = wall(SurfaceKind.LEFT, halfWidthM = 0.90f, halfHeightM = 1.30f)
        val id = installSideWallViewport(registry, surface)!!
        val outline = registry.find(id)!!.outline
        val band = PortholeStyle().thickness.bandWidthM
        val slack = 0.001f
        assertTrue(
            "窗沿 + 边框不得越过墙宽（半宽 0.90 m，band=$band）",
            outline.all { it.x + band <= 0.90f + slack && it.x - band >= -0.90f - slack },
        )
        assertTrue(
            "窗沿 + 边框不得越过墙高（半高 1.30 m）",
            outline.all { it.y + band <= 1.30f + slack && it.y - band >= -1.30f - slack },
        )
    }

    @Test
    fun 侧墙判定只认左右() {
        assertTrue(isSideWall(SurfaceKind.LEFT))
        assertTrue(isSideWall(SurfaceKind.RIGHT))
        assertTrue(!isSideWall(SurfaceKind.FRONT))
        assertTrue(!isSideWall(SurfaceKind.BACK))
        assertTrue(!isSideWall(SurfaceKind.CEILING))
        assertTrue(!isSideWall(SurfaceKind.FLOOR))
    }
}

package com.spacetraveler.hud

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 注视几何与两个停留状态机的单测。
 *
 * ## 为什么要单独测这一层
 *
 * 注视是"没有执行器"的输入：模拟器没有注视线（KB C13），真机上错了只会表现为
 * "看着它却怎么都不动"。所以把三件事做成可断言的纯函数：
 * 1. 视线 → 面板上的归一化点（含背面 / 太近 / 太远三种不命中）；
 * 2. 停留判定（同一个目标连续 [HudDwellTimer] 秒才触发一次）；
 * 3. 滑块抓取（先停住才抓、短暂离开有宽限、抓住后横向位置接管方位）。
 */
class HudPanelGazeTest {

    /** 观察者：站在原点、看向 Stage 正前方。 */
    private val viewer = HudViewerPose(eyeM = Vec3.ZERO, forward = Vec3.FORWARD, up = Vec3.UP)

    /** 面板姿态（默认方位）。注视几何的测试都相对它算。 */
    private val pose = hudPanelTargetPose(viewer)

    /** 把视线对准面板局部的一点（米偏移）。 */
    private fun lookAt(pose: HudPanelPose, viewer: HudViewerPose, dxM: Float = 0f, dyM: Float = 0f): HudViewerPose {
        val point = pose.centerM + pose.rightAxis() * dxM + pose.upAxis * dyM
        return viewer.copy(forward = (point - viewer.eyeM).normalized())
    }

    @Test
    fun `看面板正中命中中心`() {
        val point = hudPanelGazePoint(pose, lookAt(pose, viewer), HudPanelSpec.widthMeters(), HudPanelSpec.heightMeters())
        assertNotNull("对准面板中心必须命中", point)
        assertEquals(0.5f, point!!.u, 1e-3f)
        assertEquals(0.5f, point.v, 1e-3f)
    }

    @Test
    fun `看右侧命中更大的 u 看下方命中更大的 v`() {
        val width = HudPanelSpec.widthMeters()
        val height = HudPanelSpec.heightMeters()
        val right = hudPanelGazePoint(pose, lookAt(pose, viewer, dxM = width * 0.25f), width, height)
        assertNotNull(right)
        assertTrue("右移应让 u 变大（${right!!.u}）", right.u > 0.6f)

        // 面板的 up 轴朝上，图像 v 从上往下：看偏上 → v 变小
        val up = hudPanelGazePoint(pose, lookAt(pose, viewer, dyM = height * 0.25f), width, height)
        assertNotNull(up)
        assertTrue("看偏上应让 v 变小（${up!!.v}）", up.v < 0.4f)
    }

    @Test
    fun `看向面板外不命中`() {
        val width = HudPanelSpec.widthMeters()
        val height = HudPanelSpec.heightMeters()
        assertNull(
            "偏出一个面板宽度就该落空",
            hudPanelGazePoint(pose, lookAt(pose, viewer, dxM = width * 1.5f), width, height),
        )
        // 转头看左边 90°：完全在看别处
        val away = viewer.copy(forward = (Vec3.FORWARD * -1f).normalized())
        assertNull("背对面板不命中", hudPanelGazePoint(pose, away, width, height))
    }

    @Test
    fun `收起图标按方向夹角判定`() {
        assertTrue("正对面板中心就是在看图标", hudCollapsedIconGazeHit(pose, lookAt(pose, viewer)))
        // 偏 5°：超过 3° 容差即不命中
        val fiveDegreesRight = (Vec3.FORWARD * 0.996f + Vec3.RIGHT * 0.087f).normalized()
        assertFalse(
            "偏 5° 不该算看住图标（容差 ${HudPanelSpec.ICON_GAZE_TOLERANCE_DEGREES}°）",
            hudCollapsedIconGazeHit(pose, viewer.copy(forward = fiveDegreesRight)),
        )
    }

    @Test
    fun `停留计时到点才触发 且只触发一次`() {
        val dwell = HudDwellTimer(0.6)
        val hit = HudHit.PlanetRow(index = 1, targetId = "p2")
        assertNull("刚开始不计", dwell.update(hit, 0.0))
        assertNull("0.5 s 还不到 0.6 s", dwell.update(hit, 0.5))
        assertEquals("到点触发一次", hit, dwell.update(hit, 0.6))
        assertNull("继续注视不重复触发", dwell.update(hit, 1.5))
        assertNull("离开后不计", dwell.update(null, 1.6))
        assertNull("回到同一行要重新计时", dwell.update(hit, 1.7))
        // 2.31 而不是 2.3：2.3 − 1.7 在 double 里是 0.5999…，会把边界判成"还没到"
        assertEquals("重新计时满 0.6 s 才再触发", hit, dwell.update(hit, 2.31))
    }

    @Test
    fun `换目标会清零计时`() {
        val dwell = HudDwellTimer(0.6)
        val first = HudHit.PlanetRow(index = 0, targetId = "p1")
        val second = HudHit.PlanetRow(index = 1, targetId = "p2")
        assertNull(dwell.update(first, 0.0))
        assertNull(dwell.update(first, 0.5))
        assertNull("扫到另一行必须重新计时", dwell.update(second, 0.55))
        assertNull("旧计时不能借给新目标", dwell.update(second, 0.7))
        // 0.55 + 0.6 = 1.15；用 1.2 避开 double 的 0.5999…
        assertEquals(second, dwell.update(second, 1.2))
    }

    @Test
    fun `滑块要先停住才抓住`() {
        val grab = HudSliderGrab(grabSeconds = 0.30, releaseGraceSeconds = 0.12)
        val atHalf = HudHit.Slider(0.5f)
        assertNull("刚扫到不抓", grab.update(atHalf, 0.0))
        assertFalse(grab.grabbed)
        assertNull("停 0.2 s 还没到 0.3 s", grab.update(atHalf, 0.2))
        assertFalse(grab.grabbed)
        assertEquals("停满 0.3 s 后位置接管方位", 0.5f, grab.update(atHalf, 0.31)!!, 1e-6f)
        assertTrue(grab.grabbed)
    }

    @Test
    fun `抓住后短暂离开滑块仍保持`() {
        val grab = HudSliderGrab(grabSeconds = 0.30, releaseGraceSeconds = 0.12)
        grab.update(HudHit.Slider(0.5f), 0.0)
        grab.update(HudHit.Slider(0.5f), 0.31)
        assertTrue(grab.grabbed)
        assertNull("宽限期内不产出新方位", grab.update(HudHit.BaseRow(0), 0.40))
        assertTrue("0.09 s < 0.12 s 宽限，仍抓着", grab.grabbed)
        assertNull(grab.update(HudHit.BaseRow(0), 0.45))
        assertFalse("超过 0.12 s 宽限就放开", grab.grabbed)
    }

    @Test
    fun `没抓过滑块时扫过不会改方位`() {
        val grab = HudSliderGrab(grabSeconds = 0.30)
        assertNull(grab.update(HudHit.Slider(0.9f), 0.0))
        assertNull("只扫一眼不该改方位", grab.update(HudHit.BaseRow(2), 0.05))
        assertFalse(grab.grabbed)
    }
}

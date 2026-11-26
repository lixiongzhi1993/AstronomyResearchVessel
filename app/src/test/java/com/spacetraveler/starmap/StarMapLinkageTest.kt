package com.spacetraveler.starmap

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 星图联动的时间曲线（纯函数）。
 *
 * 这些断言锁的是"渐变本身"的性质：两端速度为 0、视半径按对数推进、
 * 时长随变化量增大而变长但不无限变长。
 * 画面好不好看要在模拟器上看，这里只管"它是不是一段连续、单调、可预期的动画"。
 */
class StarMapLinkageTest {

    private val homeView = StarMapView.HOME

    // ------------------------------------------------------------------ 缓动

    /** smoothstep 的两个端点必须精确落在 0 / 1，否则动画收尾会差一点、看上去"没走完"。 */
    @Test
    fun `缓动两端精确落在零和一`() {
        assertEquals(0.0, StarMapLinkage.ease(0.0), 0.0)
        assertEquals(1.0, StarMapLinkage.ease(1.0), 0.0)
        // 中点对称
        assertEquals(0.5, StarMapLinkage.ease(0.5), 1e-12)
        // 前段慢、后段慢：1/4 处小于 1/4，3/4 处大于 3/4
        assertTrue(StarMapLinkage.ease(0.25) < 0.25)
        assertTrue(StarMapLinkage.ease(0.75) > 0.75)
    }

    /** 进度越界要被夹住，不能把视半径推到画面之外。 */
    @Test
    fun `缓动夹紧越界进度`() {
        assertEquals(0.0, StarMapLinkage.ease(-3.0), 0.0)
        assertEquals(1.0, StarMapLinkage.ease(9.0), 0.0)
    }

    // -------------------------------------------------------------- 对数插值

    /**
     * 视半径按**几何中值**推进：跨 6 个数量级时，半程正好是 √(r0·r1)。
     *
     * 这条是"均匀放大感"的数学表达；换成线性插值，前 99% 的时间会停在开局那一档。
     */
    @Test
    fun `视半径按对数插值`() {
        val from = 1.0
        val to = 1.0e-6
        val mid = StarMapLinkage.interpolateRadius(from, to, 0.5)
        assertEquals(1.0e-3, mid, 1.0e-9)
        assertEquals(from, StarMapLinkage.interpolateRadius(from, to, 0.0), 0.0)
        assertEquals(to, StarMapLinkage.interpolateRadius(from, to, 1.0), 0.0)
    }

    /** 中途的每一帧都在两端之间（不会先冲过头再回来）。 */
    @Test
    fun `视半径插值单调落在两端之间`() {
        var previous = 1.0
        for (step in 1..20) {
            val radius = StarMapLinkage.interpolateRadius(1.0, 1.0e-6, step / 20.0)
            assertTrue("第 $step 帧应继续变小", radius < previous)
            assertTrue("第 $step 帧不应越过终点", radius >= 1.0e-6)
            previous = radius
        }
    }

    /** 退化输入（0 / NaN / 负数）退回线性，绝不能把 NaN 传进视角（会把整张星图变成空白）。 */
    @Test
    fun `视半径插值对非法输入退回线性`() {
        val linear = StarMapLinkage.interpolateRadius(0.0, 1.0, 0.5)
        assertTrue(linear.isFinite())
        // 起点非法 ⇒ 退回终点常量（不做算术：NaN + x 还是 NaN）
        assertEquals(1.0, linear, 0.0)
        assertTrue(StarMapLinkage.interpolateRadius(Double.NaN, 1.0, 0.5).isFinite())
        assertTrue(StarMapLinkage.interpolateRadius(1.0, Double.NaN, 0.5).isFinite())
        assertTrue(StarMapLinkage.interpolateRadius(1.0, -5.0, 0.5).isFinite())
    }

    // ---------------------------------------------------------------- 时长

    /** 平移时长随距离变长，但夹在两端之间：小幅微调不拖 5 秒，跨半个沙盘不瞬间跳。 */
    @Test
    fun `平移时长随距离增长并夹在上下限内`() {
        val near = StarMapLinkage.panMotion(homeView, ChartVector(0.01, 0.0, 0.0), "近")
        val far = StarMapLinkage.panMotion(
            homeView,
            ChartVector(StarMapView.HOME_VIEW_RADIUS_MPC * 10.0, 0.0, 0.0),
            "远",
        )
        assertEquals(StarMapLinkage.PAN_MIN_SECONDS, near.durationSeconds, 1e-9)
        assertEquals(StarMapLinkage.PAN_MAX_SECONDS, far.durationSeconds, 1e-9)
        assertTrue(far.durationSeconds >= near.durationSeconds)
    }

    /** 只平移不动视半径：锁定新目标时不该顺手改变"看多大范围"。 */
    @Test
    fun `平移不改变视半径`() {
        val motion = StarMapLinkage.panMotion(homeView, ChartVector(3.0, 0.0, 0.0), "平移")
        assertEquals(homeView.viewRadiusMpc, motion.radiusToMpc, 0.0)
    }

    /**
     * 取景时长取平移与缩放里**较长**的那个：两段同时进行，
     * 玩家看到的是"一边对准一边张开"，而不是先平移完再放大。
     */
    @Test
    fun `取景时长取平移与缩放的较长者`() {
        val target = ChartVector(2.0, 0.0, 0.0)
        val motion = StarMapLinkage.frameMotion(homeView, target, 2.0, "取景")
        val decades = abs(kotlin.math.log10(2.0 / homeView.viewRadiusMpc))
        val expectedZoom = (decades * StarMapLinkage.ZOOM_SECONDS_PER_DECADE)
            .coerceIn(StarMapLinkage.ZOOM_MIN_SECONDS, StarMapLinkage.ZOOM_MAX_SECONDS)
        assertEquals(expectedZoom, motion.durationSeconds, 1e-9)
        assertTrue(motion.durationSeconds <= StarMapLinkage.ZOOM_MAX_SECONDS)
    }

    /** 视半径跨 5 个数量级以上时不再更慢：否则玩家会以为星图卡住了。 */
    @Test
    fun `跨越多级缩放时长封顶`() {
        val motion = StarMapLinkage.frameMotion(homeView, ChartVector.ZERO, StarMapScale.MIN_VIEW_MPC, "砸到底")
        assertEquals(StarMapLinkage.ZOOM_MAX_SECONDS, motion.durationSeconds, 1e-9)
    }

    // ---------------------------------------------------------------- 推进

    /**
     * 走完时长后 `advance` 返回 null（调用方据此清掉程序驱动），
     * 并且终点必须用 [StarMapMotion.endView] **精确**落到目标 ——
     * 最后一次推进可能停在 97%，用 `viewAt` 会把星图永久留在差一点点的位置。
     */
    @Test
    fun `走完返回空并精确落到终点`() {
        val target = ChartVector(4.0, 0.0, 0.0)
        val motion = StarMapLinkage.frameMotion(homeView, target, 0.05, "取景")
        var current: StarMapMotion? = motion
        var frames = 0
        while (current != null && frames < 10_000) {
            current = current.advance(StarMapLinkage.MAX_STEP_SECONDS)
            frames++
        }
        assertNull(current)
        assertTrue("应在合理帧数内走完（实际 $frames 帧）", frames < 200)
        val end = motion.endView(homeView)
        assertEquals(target.x, end.focusMpc.x, 0.0)
        assertEquals(0.05, end.viewRadiusMpc, 0.0)
        // 没走完时不能提前落到终点
        assertTrue(motion.viewAt(homeView).focusMpc.x < target.x)
    }

    /** 单帧推进被夹到 [StarMapLinkage.MAX_STEP_SECONDS]：掉一帧不会让动画一次跳过头。 */
    @Test
    fun `单帧推进夹紧`() {
        val motion = StarMapLinkage.panMotion(homeView, ChartVector(1.0, 0.0, 0.0), "平移")
        val advanced = motion.advance(5.0)
        assertTrue(advanced != null)
        assertEquals(StarMapLinkage.MAX_STEP_SECONDS, advanced!!.elapsedSeconds, 1e-12)
    }

    /**
     * 动画途中玩家拧过手腕：本帧视角必须**保留玩家的朝向**。
     *
     * 这条锁的是一个真实会犯的错：`viewAt` 若返回 `startView` 的副本，
     * 每帧都会把玩家的旋转抹回去，表现为"转不动"。
     */
    @Test
    fun `动画保留当前朝向`() {
        val motion = StarMapLinkage.frameMotion(homeView, ChartVector(1.0, 0.0, 0.0), 0.1, "取景")
        val current = homeView.copy(yawRadians = homeView.yawRadians + 0.7, pitchRadians = -0.3)
        val view = motion.viewAt(current)
        assertEquals(current.yawRadians, view.yawRadians, 0.0)
        assertEquals(current.pitchRadians, view.pitchRadians, 0.0)
    }

    /** 进度读数在 0–1 之间，`describe` 不抛（日志每段都会打一行）。 */
    @Test
    fun `读数可用`() {
        val motion = StarMapLinkage.panMotion(homeView, ChartVector(0.5, 0.0, 0.0), "平移")
        assertEquals(0.0, motion.progress, 0.0)
        assertTrue(motion.describe().isNotEmpty())
        assertTrue(!motion.isFinished)
    }
}

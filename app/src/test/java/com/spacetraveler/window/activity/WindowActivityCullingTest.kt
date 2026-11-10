package com.spacetraveler.window.activity

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin
import kotlin.math.cos

/**
 * 活跃度判定的契约（纯函数 + 纯状态机，零 SDK）。
 *
 * ## 为什么这些必须钉死
 *
 * 三档分级直接决定"窗还画不画"。判错方向的两种代价都很大：
 * - 把看得见的窗判成 [WindowActivityTier.DORMANT] → 画面缺一块（用户会当成 bug 报）；
 * - 把看不见的窗判成活跃 → 白烧星尘重烘与 ECS 写入，等于分级没做。
 *
 * 这些函数不碰 SDK，所以能在 JVM 里直接锁；渲染层只负责按档位写 ECS。
 */
class WindowActivityCullingTest {

    /**
     * 正对窗心必须是 0°。
     *
     * 这是整条判定的基准：`followEye` 之后所有窗都大致在眼前，若这里算出几度，
     * 后面的阈值就全偏了。
     */
    @Test
    fun `正对窗心夹角为零`() {
        val angle =
            windowAngleFromForwardDeg(
                eyeM = Vec3(0f, 0f, 0f),
                forward = Vec3(0f, 0f, -1f),
                centerM = Vec3(0f, 0f, -2f),
                rightAxis = Vec3(1f, 0f, 0f),
                upAxis = Vec3(0f, 1f, 0f),
                halfWidthM = 0.3f,
                halfHeightM = 0.2f,
            )
        assertEquals(0f, angle, 1e-3f)
    }

    /**
     * 侧面窗按**最近点**算，不是按窗心。
     *
     * 窗心在 30°、半宽 0.3 m、距离 1 m：窗的靠里那条边离视线只有约 13°。
     * 按窗心判会让"半个身子已经进视野"的窗被晚一帧才唤醒 —— 那一帧在窗外就是黑块。
     */
    @Test
    fun `侧面窗按最近边算夹角`() {
        val azimuth = Math.toRadians(30.0).toFloat()
        val center = Vec3(sin(azimuth), 0f, -cos(azimuth))
        // 窗面局部 +X：与窗心方向垂直（绕 Y 转 90°）
        val right = Vec3(cos(azimuth), 0f, sin(azimuth))
        val angle =
            windowAngleFromForwardDeg(
                eyeM = Vec3.ZERO,
                forward = Vec3(0f, 0f, -1f),
                centerM = center,
                rightAxis = right,
                upAxis = Vec3(0f, 1f, 0f),
                halfWidthM = 0.3f,
                halfHeightM = 0.2f,
            )
        // 窗心 30°，靠里的边约 13°；必须明显小于窗心角
        assertTrue("最近边夹角应远小于窗心 30°，实际 $angle", angle < 20f)
        assertTrue("最近边夹角不应趋近 0°，实际 $angle", angle > 5f)
    }

    /**
     * 铺满视野的大窗：窗心偏出 50°+，但正前方射线落在窗面内 → 0°。
     *
     * 这正是"整墙风挡"的形态。按窗心判会把它判成 [WindowActivityTier.DORMANT]，
     * 玩家正前方整块星空直接消失 —— 分级里最不能犯的错。
     */
    @Test
    fun `铺满视野的大窗判为零度`() {
        val angle =
            windowAngleFromForwardDeg(
                eyeM = Vec3.ZERO,
                forward = Vec3(0f, 0f, -1f),
                centerM = Vec3(1.5f, 0f, -1f),
                rightAxis = Vec3(1f, 0f, 0f),
                upAxis = Vec3(0f, 1f, 0f),
                halfWidthM = 2f,
                halfHeightM = 2f,
            )
        assertEquals(0f, angle, 1e-3f)
    }

    /**
     * 背对着的窗夹角必须大于 90°：它连"活跃"都不该有争议。
     */
    @Test
    fun `背后的窗夹角大于九十度`() {
        val angle =
            windowAngleFromForwardDeg(
                eyeM = Vec3.ZERO,
                forward = Vec3(0f, 0f, -1f),
                centerM = Vec3(0f, 0f, 1f),
                rightAxis = Vec3(1f, 0f, 0f),
                upAxis = Vec3(0f, 1f, 0f),
                halfWidthM = 0.3f,
                halfHeightM = 0.2f,
            )
        assertTrue("背后窗的夹角应 > 90°，实际 $angle", angle > 90f)
    }

    /**
     * 姿态无效时返回 0（不剔除）。
     *
     * 头姿拿不到是"未知"，不是"看不见"。判成看不见会在丢追踪的一瞬间把整屋窗熄掉。
     */
    @Test
    fun `头朝向无效时不剔除`() {
        val angle =
            windowAngleFromForwardDeg(
                eyeM = Vec3.ZERO,
                forward = Vec3.ZERO,
                centerM = Vec3(0f, 0f, -1f),
                rightAxis = Vec3(1f, 0f, 0f),
                upAxis = Vec3(0f, 1f, 0f),
                halfWidthM = 0.3f,
                halfHeightM = 0.2f,
            )
        assertEquals(0f, angle, 1e-3f)
    }

    /**
     * 默认阈值 = 55°（猜的半 FOV）+ 10°（R）+ 4°（立体余量）= 69°。
     *
     * 这个数字会出现在日志与 `render tier status` 里，改了必须同步 ADR-0017 §3。
     */
    @Test
    fun `默认活跃上限为六十九度`() {
        assertEquals(69f, WindowActivityConfig().activeLimitDeg, 1e-3f)
    }

    /**
     * 迟滞：同一角度在"刚休眠"与"已活跃"两种历史下结论不同。
     *
     * 69° 是边界，70° 已经越界：
     * - 首次 70° → 休眠（不再给余量）；
     * - 从活跃到 70° → 仍活跃（69+3=72 以内）；
     * - 73° → 休眠；
     * - 休眠后回到 68° → 唤醒（唤醒不留余量，防止"越睡越晚"）。
     */
    @Test
    fun `阈值附近有迟滞`() {
        val tracker = WindowActivityTracker()
        assertEquals(WindowActivityTier.DORMANT, tracker.update(1L, 70f))
        assertEquals(WindowActivityTier.GAZE, tracker.update(1L, 68f))
        assertEquals(WindowActivityTier.GAZE, tracker.update(1L, 70f))
        assertEquals(WindowActivityTier.DORMANT, tracker.update(1L, 73f))
    }

    /**
     * 关闭注视分区（`gazeHalfAngleDeg = null`）时，视锥 + R 内一律 A 档。
     *
     * 这是 Phase 2 的默认口径：平板开关默认关，此时 B 档范围升为 A。
     */
    @Test
    fun `关闭注视分区时窗内一律为A档`() {
        val tracker = WindowActivityTracker(WindowActivityConfig(gazeHalfAngleDeg = null))
        assertEquals(WindowActivityTier.GAZE, tracker.update(7L, 40f))
    }

    /**
     * 打开注视分区（半角 12°）后按半角分 A / B / C。
     */
    @Test
    fun `打开注视分区后按半角分三档`() {
        val tracker = WindowActivityTracker(WindowActivityConfig(gazeHalfAngleDeg = 12f))
        assertEquals(WindowActivityTier.GAZE, tracker.update(1L, 10f))
        assertEquals(WindowActivityTier.PERIPHERAL, tracker.update(2L, 20f))
        assertEquals(WindowActivityTier.DORMANT, tracker.update(3L, 80f))
    }

    /**
     * 无效角度不能把窗判成休眠。
     */
    @Test
    fun `无效角度不会误关`() {
        val tracker = WindowActivityTracker()
        assertEquals(WindowActivityTier.GAZE, tracker.update(1L, Float.NaN))
        assertEquals(WindowActivityTier.GAZE, tracker.update(2L, Float.POSITIVE_INFINITY))
    }

    /**
     * 清空历史后迟滞归零：下一次判定按"首次看到"算。
     */
    @Test
    fun `清空历史后按首次判定`() {
        val tracker = WindowActivityTracker()
        assertEquals(WindowActivityTier.DORMANT, tracker.update(1L, 80f))
        tracker.clear()
        // 70° 在"首次"下是休眠；清空不能让它继承 72° 的余量
        assertEquals(WindowActivityTier.DORMANT, tracker.update(1L, 70f))
    }

    /**
     * 与阈值无关的边界：窗面退化（半宽高 0）时仍按窗心方向判，不能抛异常。
     */
    @Test
    fun `退化窗面按窗心方向判`() {
        val angle =
            windowAngleFromForwardDeg(
                eyeM = Vec3.ZERO,
                forward = Vec3(0f, 0f, -1f),
                centerM = Vec3(0f, 0f, -1f),
                rightAxis = Vec3(1f, 0f, 0f),
                upAxis = Vec3(0f, 1f, 0f),
                halfWidthM = 0f,
                halfHeightM = 0f,
            )
        assertEquals(0f, angle, 1e-3f)
    }

    /**
     * 注视区**出锥要等 0.4 s**：回到 B 档不是立刻发生的。
     *
     * 这是 ADR-0017 §3.3 / §3.5 的硬要求（复用 `GazeConeMembership` 的"进快出慢"）：
     * 扫视时窗会在一瞬间扫过阈值，若出锥立刻降档，外周窗的内容档会跟着扫视闪一下。
     *
     * 时序（半角 12°，回滞 ±2° ⇒ 进入 10°、退出 14°）：
     * - t=0.0 夹角 8° → 进锥，A 档；
     * - t=0.1 夹角 20° → 幅度早已超过退出阈值，但只停留了 0.1 s → **仍是 A 档**；
     * - t=0.39 → 仍 A 档（还没到 0.4 s）；
     * - t=0.50 → 出锥，降为 B 档。
     */
    @Test
    fun `注视区出锥要等最短停留`() {
        val tracker = WindowActivityTracker(WindowActivityConfig(gazeHalfAngleDeg = 12f))
        assertEquals(WindowActivityTier.GAZE, tracker.update(1L, 8f, nowSeconds = 0.0))
        assertEquals(WindowActivityTier.GAZE, tracker.update(1L, 20f, nowSeconds = 0.1))
        assertEquals(WindowActivityTier.GAZE, tracker.update(1L, 20f, nowSeconds = 0.39))
        assertEquals(WindowActivityTier.PERIPHERAL, tracker.update(1L, 20f, nowSeconds = 0.5))
    }

    /**
     * 注视区**进锥不等**：玩家转过来就要全效果。
     *
     * 进入阈值 = 半角 − 回滞 2°（12° 时是 10°）；一帧命中就升 A 档。
     */
    @Test
    fun `注视区进锥立刻升档`() {
        val tracker = WindowActivityTracker(WindowActivityConfig(gazeHalfAngleDeg = 12f))
        assertEquals(WindowActivityTier.PERIPHERAL, tracker.update(1L, 30f, nowSeconds = 0.0))
        assertEquals(WindowActivityTier.GAZE, tracker.update(1L, 10f, nowSeconds = 0.016))
    }

    /**
     * 休眠期间也要推进注视成员资格，否则"睡够了回来"会带着旧的锥内状态。
     *
     * 复现路径：窗在注视区内（A）→ 转过头到 80°（DORMANT）→ 回来时在 40°。
     * 40° 远在注视区之外，必须判 B 档；不推进成员资格的实现会直接判 A 档。
     */
    @Test
    fun `休眠唤醒后不会带着旧的注视状态`() {
        val tracker = WindowActivityTracker(WindowActivityConfig(gazeHalfAngleDeg = 12f))
        assertEquals(WindowActivityTier.GAZE, tracker.update(1L, 5f, nowSeconds = 0.0))
        assertEquals(WindowActivityTier.DORMANT, tracker.update(1L, 80f, nowSeconds = 1.0))
        assertEquals(WindowActivityTier.PERIPHERAL, tracker.update(1L, 40f, nowSeconds = 2.0))
    }

    /**
     * 换参数（平板开关 / 半角）立刻生效，不留旧阈值的历史。
     *
     * 判据：半角从 12° 改到 6° 后，同一个 10° 的窗要从 A 档变 B 档；
     * 若保留旧的「已进锥」状态，10° 仍会算在锥内（回滞到 8°），结果是错的。
     */
    @Test
    fun `换参数后立刻按新半角判`() {
        val tracker = WindowActivityTracker(WindowActivityConfig(gazeHalfAngleDeg = 12f))
        assertEquals(WindowActivityTier.GAZE, tracker.update(1L, 10f, nowSeconds = 0.0))
        assertTrue(tracker.updateConfig(WindowActivityConfig(gazeHalfAngleDeg = 6f)))
        assertEquals(WindowActivityTier.PERIPHERAL, tracker.update(1L, 10f, nowSeconds = 0.1))
    }

    /**
     * 关掉注视分区：原来在 B 档的窗回到 A 档，且不再有 B 档。
     *
     * 这是平板开关的"关"语义（ADR-0017 §3.4：B 档范围升为 A，C 档不变）。
     */
    @Test
    fun `关闭注视分区后外周窗回到A档`() {
        val tracker = WindowActivityTracker(WindowActivityConfig(gazeHalfAngleDeg = 12f))
        assertEquals(WindowActivityTier.PERIPHERAL, tracker.update(1L, 30f, nowSeconds = 0.0))
        assertTrue(tracker.updateConfig(WindowActivityConfig(gazeHalfAngleDeg = null)))
        assertEquals(WindowActivityTier.GAZE, tracker.update(1L, 30f, nowSeconds = 0.1))
    }
}

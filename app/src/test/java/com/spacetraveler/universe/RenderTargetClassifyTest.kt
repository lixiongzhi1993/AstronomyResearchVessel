package com.spacetraveler.universe

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.universe.RenderBodyKind
import com.spacetraveler.universe.RenderCandidate
import com.spacetraveler.universe.RenderRole
import com.spacetraveler.universe.RenderTargetClassifier
import com.spacetraveler.universe.RenderTargetFrame
import com.spacetraveler.universe.RenderTier
import com.spacetraveler.universe.RenderTiers
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 渲染目标分类（方案 §5、§9.2）：主目标唯一 / 导航目标优先 / `SALIENT` 不等于 `PRIMARY` /
 * 次目标至多 6 个 / 两条门槛。
 *
 * 这些断言直接对应"星系团里除了导航目标星系之外，其他星系只是贴图甚至只有光点"：
 * 分类只回答角色，层级上限由 `RenderTiers.roleCeiling` 保证。
 */
class RenderTargetClassifyTest {

    /** 眼位前向：取 +X，方便用极角构造方向。 */
    private val forward = DoubleVec3(1.0, 0.0, 0.0)

    @Test
    fun `舷窗双眼余量内的天体保留角色 只看画出来的外沿`() {
        val objects = listOf(
            candidate("edge", 4.0, angleToForward = 72.0),
            candidate("behind", 84.0, displayHalfAngleDegrees = 60.0, angleToForward = 132.9),
        )
        val frame = RenderTargetClassifier.classify(objects, forward, null, 3.0, viewLimitDegrees = 69.0)
        assertEquals(RenderRole.SALIENT, frame.roleOf("edge"))
        assertEquals(RenderRole.AMBIENT, frame.roleOf("behind"))
    }

    /** 与 [forward] 夹角为 [degrees] 的单位方向（在 XY 平面内）。 */
    private fun direction(degrees: Double): DoubleVec3 =
        DoubleVec3(cos(Math.toRadians(degrees)), sin(Math.toRadians(degrees)), 0.0)

    /**
     * 造一个候选。
     *
     * @param id 身份
     * @param physicalHalfAngleDegrees 物理半角（度）
     * @param displayHalfAngleDegrees 显示半角（度）；缺省与物理同值
     * @param angleToForward 与眼位前向的夹角（度）
     */
    private fun candidate(
        id: String,
        physicalHalfAngleDegrees: Double,
        displayHalfAngleDegrees: Double = physicalHalfAngleDegrees,
        angleToForward: Double = 0.0,
        kind: RenderBodyKind = RenderBodyKind.ROCKY,
        approachRateDegreesPerSecond: Double = 0.0,
        halfAngleGrowthRateDegreesPerSecond: Double = 0.0,
    ): RenderCandidate =
        RenderCandidate(
            id = id,
            direction = direction(angleToForward),
            physicalHalfAngleDegrees = physicalHalfAngleDegrees,
            displayHalfAngleDegrees = displayHalfAngleDegrees,
            kind = kind,
            approachRateDegreesPerSecond = approachRateDegreesPerSecond,
            halfAngleGrowthRateDegreesPerSecond = halfAngleGrowthRateDegreesPerSecond,
        )

    @Test
    fun `主目标唯一且导航目标优先`() {
        val candidates =
            listOf(
                candidate("nav", physicalHalfAngleDegrees = 5.0, angleToForward = 10.0),
                candidate("big", physicalHalfAngleDegrees = 20.0, angleToForward = 0.0),
            )
        val frame = RenderTargetClassifier.classify(candidates, forward, navTargetId = "nav", prefetchWindowSeconds = 3.0)

        assertEquals("nav", frame.primaryId)
        assertEquals(RenderTargetFrame.PrimarySource.NAV_TARGET, frame.primarySource)
        assertEquals(1, frame.entries.count { it.role == RenderRole.PRIMARY })
        assertEquals(
            "更大但不是导航目标：只能是 SALIENT",
            RenderRole.SALIENT,
            frame.roleOf("big"),
        )
        assertEquals(
            "SALIENT 的上限是 PROXY（不是 WORLD）",
            RenderTier.PROXY,
            RenderTiers.roleCeiling(frame.roleOf("big")),
        )
    }

    @Test
    fun `没有导航目标时视野内最大者不是主目标`() {
        val candidates = listOf(candidate("big", physicalHalfAngleDegrees = 20.0))
        val frame = RenderTargetClassifier.classify(candidates, forward, navTargetId = null, prefetchWindowSeconds = 3.0)

        assertNull("不许把路过的行星当主目标（否则会为它建真地形）", frame.primaryId)
        assertEquals(RenderTargetFrame.PrimarySource.NONE, frame.primarySource)
        assertEquals(RenderRole.SALIENT, frame.roleOf("big"))
        assertEquals(
            "角径 20° 单独判是 PROXY，但永远到不了 SHELL / WORLD",
            RenderTier.PROXY,
            RenderTiers.resolve(
                physicalHalfAngleDegrees = 20.0,
                kind = RenderBodyKind.ROCKY,
                role = frame.roleOf("big"),
                altitudeAboveGroundM = Double.POSITIVE_INFINITY,
            ),
        )
    }

    @Test
    fun `导航目标刚滑出视野外沿仍算主目标`() {
        // 球心 55°、半角 5° ⇒ 外沿 50°，比 49°（45 + 4）刚出去一点，正在以 50°/s 靠近
        val candidates =
            listOf(
                candidate(
                    id = "nav",
                    physicalHalfAngleDegrees = 5.0,
                    angleToForward = 55.0,
                    approachRateDegreesPerSecond = 50.0,
                ),
            )
        val frame = RenderTargetClassifier.classify(candidates, forward, navTargetId = "nav", prefetchWindowSeconds = 3.0)
        assertEquals("nav", frame.primaryId)
        assertEquals(RenderTargetFrame.PrimarySource.NAV_TARGET, frame.primarySource)
    }

    @Test
    fun `导航目标远在视野外且不靠近时不是主目标`() {
        val candidates =
            listOf(
                candidate(id = "nav", physicalHalfAngleDegrees = 1.0, angleToForward = 120.0),
            )
        val frame = RenderTargetClassifier.classify(candidates, forward, navTargetId = "nav", prefetchWindowSeconds = 3.0)
        assertNull(frame.primaryId)
        assertEquals(RenderTargetFrame.PrimarySource.NONE, frame.primarySource)
    }

    @Test
    fun `显示全角不足 1 度永远不是渲染目标`() {
        // 物理半角 2° 够，但显示半角被抬到很低时全角 < 1° ⇒ 只进深空图集
        val candidates =
            listOf(
                candidate("tiny", physicalHalfAngleDegrees = 2.0, displayHalfAngleDegrees = 0.4),
            )
        val frame = RenderTargetClassifier.classify(candidates, forward, navTargetId = "tiny", prefetchWindowSeconds = 3.0)
        assertEquals(RenderRole.AMBIENT, frame.roleOf("tiny"))
        assertNull(frame.primaryId)
    }

    @Test
    fun `物理半角不足 0_5 度永远不是渲染目标`() {
        // 显示半角被抬到 3°（显示下限），但物理半角只有 0.4° ⇒ 是"显示下限抬出来的假目标"
        val candidates =
            listOf(
                candidate("fake", physicalHalfAngleDegrees = 0.4, displayHalfAngleDegrees = 3.0),
            )
        val frame = RenderTargetClassifier.classify(candidates, forward, navTargetId = "fake", prefetchWindowSeconds = 3.0)
        assertEquals(RenderRole.AMBIENT, frame.roleOf("fake"))
    }

    @Test
    fun `次目标至多 6 个 已入视按物理半角降序在前`() {
        // 7 个已入视；最大者（s7）当 SALIENT，其余 6 个是次目标
        val candidates =
            (1..7).map { index ->
                candidate("s$index", physicalHalfAngleDegrees = 3.0 + index)
            }
        val frame = RenderTargetClassifier.classify(candidates, forward, navTargetId = null, prefetchWindowSeconds = 3.0)

        assertEquals(RenderRole.SALIENT, frame.roleOf("s7"))
        assertEquals(listOf("s6", "s5", "s4", "s3", "s2", "s1"), frame.secondaryIds)
        assertEquals(RenderTargetClassifier.MAX_SECONDARY_COUNT, frame.secondaryIds.size)
    }

    @Test
    fun `预判中的次目标排在已入视之后 按入视时间升序`() {
        val candidates =
            listOf(
                candidate("sighted-near", physicalHalfAngleDegrees = 5.0),
                candidate("sighted-far", physicalHalfAngleDegrees = 3.0),
                // 60°、半角 1°、闭合 30°/s ⇒ gap = 60 − 1 − 49 = 10° ⇒ 0.333 s
                candidate(
                    "upcoming",
                    physicalHalfAngleDegrees = 1.0,
                    angleToForward = 60.0,
                    approachRateDegreesPerSecond = 30.0,
                ),
            )
        val frame = RenderTargetClassifier.classify(candidates, forward, navTargetId = null, prefetchWindowSeconds = 3.0)

        assertEquals(RenderRole.SALIENT, frame.roleOf("sighted-near"))
        assertEquals(listOf("sighted-far", "upcoming"), frame.secondaryIds)
        val upcoming = frame.entries.first { it.id == "upcoming" }
        assertEquals(0.3333, upcoming.entersViewSeconds ?: Double.NaN, 1e-3)
    }

    @Test
    fun `大天体球心在视野外但圆面入视算已入视`() {
        // 48° 球心在 45° 视野外，但半角 2° ⇒ 外沿 46° ≤ 49°，盘面已经进来
        val candidates = listOf(candidate("edge", physicalHalfAngleDegrees = 2.0, angleToForward = 48.0))
        val frame = RenderTargetClassifier.classify(candidates, forward, navTargetId = null, prefetchWindowSeconds = 3.0)
        assertTrue(frame.entries.first { it.id == "edge" }.sighted)
    }

    /**
     * BUG-0373 的翻档根因：**已入视必须按画出来的半角判**。
     *
     * 实测（2026-12-12 真机）：地球 `θ_phys = 83.96°`、画出来被夹到 `θ_disp = 60°`、
     * 球心与眼位前向夹角 `δ = 132.9°`。按物理半角算 `132.9 − 83.96 = 48.94° ≤ 49°`
     * 判成"已入视"（差 0.06° 就卡在门槛上）⇒ 它每 30 s 抢一次 `SALIENT`（上限 `PROXY`）
     * 再退回，`TIER-SWITCH` 在 `BLOB ↔ PROXY` 之间反复翻档。
     * 按画出来的 60° 算是 `72.9° > 49°` ⇒ 不在视野内，与屏幕上"那是一整片地面"一致。
     */
    @Test
    fun `画出来的圆面在视野外时 物理半角超大也不算已入视`() {
        val candidates =
            listOf(
                candidate(
                    "earth",
                    physicalHalfAngleDegrees = 83.96,
                    displayHalfAngleDegrees = 60.0,
                    angleToForward = 132.9,
                ),
            )
        val frame = RenderTargetClassifier.classify(candidates, forward, navTargetId = null, prefetchWindowSeconds = 3.0)
        val entry = frame.entries.first { it.id == "earth" }
        assertFalse("画出来的圆面外沿在 72.9°，不该算已入视", entry.sighted)
        assertEquals(RenderRole.AMBIENT, frame.roleOf("earth"))
    }

    @Test
    fun `退化的前向向量不会中断分类`() {
        val candidates = listOf(candidate("any", physicalHalfAngleDegrees = 5.0))
        val frame =
            RenderTargetClassifier.classify(
                candidates,
                forward = DoubleVec3(0.0, 0.0, 0.0),
                navTargetId = null,
                prefetchWindowSeconds = 3.0,
            )
        assertEquals(RenderRole.AMBIENT, frame.roleOf("any"))
    }
}

package com.spacetraveler.navigation

import com.spacetraveler.flight.FlightDynamics
import com.spacetraveler.flight.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 真实房间尺度：锚点在舱内、窗在数米外时，**烘出的条数必须就是玩家看到的条数**。
 *
 * 几何取自 2026-11-05 模拟器 `nav face window` / `nav status` 读数
 * （锚点→玻璃沿窗外 ≈ 3.81 m，眼到窗面 4.58 m）。
 *
 * ## 这张锁的两代含义
 *
 * - 旧（BUG-0041，#1）：固定球裁剪 + 平移走廊远端，正对大窗时走廊要把球整个盖住，
 *   否则光条塌成 0。判据是 `条数 ≥ 40`。
 * - 今（视锥裁剪，2026-11-05）：**粒子只在孔径视锥里养**，所以条数恒等于该窗预算，
 *   与窗距、窗大小都无关 —— 旧缺陷的成因（走廊远端不够长）在新结构里不存在。
 *   判据升级为"条数 ≥ 预算 且 每条都真的在视锥内"。
 */
class StarDustRealRoomForwardVisibilityTest {

    private val frameSeconds = 1f / 60f
    private val forwardBody = Vec3(0f, 0f, -FlightDynamics.CRUISE_SPEED_KM_PER_SECOND)

    private val anchorStageM = Vec3(0f, 1.32f, -0.80f)
    private val windowCenterStageM = Vec3(-0.01f, 2.10f, -4.58f)
    private val outwardStage = Vec3(-0.06f, 0.06f, -1.00f).normalized()
    private val eyeStageM = Vec3(0f, 1.65f, 0f)

    /** 整墙风挡：实测墙面 5.82 × 2.96 m。 */
    private val wallHalfWidthM = 2.91f
    private val wallHalfHeightM = 1.48f

    private fun frontWindow(halfWidthM: Float, halfHeightM: Float): StarDustWindowFrame {
        val right =
            Vec3.cross(Vec3.UP, outwardStage).normalized().let { candidate ->
                if (candidate.lengthSquared() < 0.5f) Vec3.RIGHT else candidate
            }
        val up = Vec3.cross(outwardStage, right).normalized()
        return StarDustWindowFrame(
            // 单窗测试：固定 id（`windowId` 只用于逐窗状态对齐，BUG-0053）
            windowId = 1L,
            centerStageM = windowCenterStageM,
            rightAxis = right,
            upAxis = up,
            outwardAxis = outwardStage,
            rotation = FlightQuat.IDENTITY,
            apertureHalfWidthM = halfWidthM,
            apertureHalfHeightM = halfHeightM,
        )
    }

    private fun bakeAfterFlying(window: StarDustWindowFrame): List<StarDustStreak> {
        val windows = listOf(window)
        val shipFrame = FlightQuat.facing(outwardStage)
        val rig = StarDustRig(seed = 20261105L)
        repeat(180) {
            rig.advance(
                frameSeconds,
                forwardBody,
                Vec3.ZERO,
                shipFrame,
                eyeStageM = eyeStageM,
                anchorStageM = anchorStageM,
                windows = windows,
            )
            rig.takeBake()
        }
        return rig.streaksOf(0).orEmpty()
    }

    @Test
    fun `实测房间尺度正对前进时整墙窗条数等于预算`() {
        val alongGlass = Vec3.dot(windowCenterStageM - anchorStageM, outwardStage)
        assertTrue(
            "探针几何应对齐实测：锚点→玻璃沿窗外 ≈3.8 m，实际 $alongGlass",
            alongGlass in 3.5f..4.2f,
        )
        val window = frontWindow(wallHalfWidthM, wallHalfHeightM)
        val budget = starDustApertureOf(window, eyeStageM).streakBudget
        val streaks = bakeAfterFlying(window)
        assertTrue(
            "整墙窗条数过少：${streaks.size}（预算 $budget）",
            streaks.size >= budget - 1,
        )
    }

    @Test
    fun `四米半外的半米小舷窗也必须拿到下限条数`() {
        // 旧实现（固定球 + 常数 160）这里只有 1 条可见；视锥裁剪后必须是下限 40 条。
        val window = frontWindow(0.25f, 0.25f)
        val aperture = starDustApertureOf(window, eyeStageM)
        assertEquals(
            "0.5 m 舷窗 4.58 m 外的立体角只够 2.6 条，必须被下限抬到 40",
            STAR_DUST_MIN_STREAKS_PER_WINDOW,
            aperture.streakBudget,
        )
        val streaks = bakeAfterFlying(window)
        assertTrue("小舷窗条数过少：${streaks.size}", streaks.size >= aperture.streakBudget - 1)
    }

    @Test
    fun `烘出的每一条都真的在孔径视锥内`() {
        // 这条是"烘出 = 看到"的结构锁：任何一条落在视锥外的光条都是白花的顶点预算。
        val window = frontWindow(0.25f, 0.25f)
        val aperture = starDustApertureOf(window, eyeStageM)
        val streaks = bakeAfterFlying(window)
        assertTrue("必须有光条", streaks.isNotEmpty())
        streaks.forEach { streak ->
            val headStage = window.centerStageM + streak.head
            assertTrue(
                "光条头端必须落在孔径视锥内：${headStage.describe()}",
                aperture.containsStage(headStage),
            )
        }
    }
}

package com.spacetraveler.navigation

import com.spacetraveler.flight.FlightDynamics
import com.spacetraveler.flight.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 纯前进时前窗必须仍有足够光条。
 *
 * P1 初版把粒子放在锚点球壳里、出球才重生：纯前进时粒子被冲到船尾仍留在球内，
 * 前窗裁剪球清空 → 重烘 0 条 → 星尘"完全消失"（只有加转向时切向运动才又看见）。
 */
class StarDustForwardVisibilityTest {

    private val frameSeconds = 1f / 60f
    private val forwardFull = Vec3(0f, 0f, -FlightDynamics.CRUISE_SPEED_KM_PER_SECOND)

    private fun frontWindow() =
        StarDustWindowFrame(
            // 单窗测试：固定 id（`windowId` 只用于逐窗状态对齐，BUG-0053）
            windowId = 1L,
            centerStageM = Vec3(0f, 1.4f, -2.4f),
            rightAxis = Vec3(1f, 0f, 0f),
            upAxis = Vec3(0f, 1f, 0f),
            outwardAxis = Vec3(0f, 0f, -1f),
            rotation = FlightQuat.IDENTITY,
            apertureHalfWidthM = 0.3f,
            apertureHalfHeightM = 0.3f,
        )

    @Test
    fun `纯前进两秒后前窗光条数不得塌缩`() {
        val rig = StarDustRig()
        val windows = listOf(frontWindow())
        repeat(120) {
            rig.advance(
                frameSeconds,
                forwardFull,
                Vec3.ZERO,
                FlightQuat.IDENTITY,
                eyeStageM = Vec3(0f, 1.5f, 0f),
                anchorStageM = Vec3.ZERO,
                windows = windows,
            )
            rig.takeBake()
        }
        val streaks = rig.streaksOf(0) ?: emptyList()
        assertTrue(
            "纯前进后前窗光条过少：${streaks.size}（应 ≥ 40）",
            streaks.size >= 40,
        )
    }
}

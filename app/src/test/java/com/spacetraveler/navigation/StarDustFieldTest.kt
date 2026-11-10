package com.spacetraveler.navigation

import com.spacetraveler.flight.FlightDynamics
import com.spacetraveler.flight.ThrottleTier
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 星尘世界场（P1 / Stage）单测。
 *
 * 六向方向感见 [StarDustDirectionSenseTest]；跨窗裁剪见 [StarDustRigTest]。
 */
class StarDustFieldTest {

    private val frameSeconds = 1f / 60f
    private val forwardFull = Vec3(0f, 0f, -FlightDynamics.CRUISE_SPEED_KM_PER_SECOND)
    private val forwardSlow = Vec3(0f, 0f, -FlightDynamics.CRUISE_SPEED_KM_PER_SECOND * 0.2f)
    private val yawLeft = Vec3(0f, FlightDynamics.YAW_RATE_RAD_PER_SECOND, 0f)
    private val rollRight = Vec3(0f, 0f, FlightDynamics.ROLL_RATE_RAD_PER_SECOND)

    private fun StarDustField.stepFor(
        seconds: Float,
        velocity: Vec3,
        angular: Vec3 = Vec3.ZERO,
        tier: ThrottleTier = ThrottleTier.SUBLIGHT,
    ) {
        val frames = (seconds / frameSeconds).toInt().coerceAtLeast(1)
        val apertures = listOf(starDustApertureOf(forwardWindow(), Vec3.ZERO))
        repeat(frames) {
            advance(
                deltaSeconds = frameSeconds,
                velocityStageKmPerSecond = velocity,
                angularStageRadPerSecond = angular,
                eyeStageM = Vec3.ZERO,
                anchorStageM = Vec3.ZERO,
                apertures = apertures,
                tier = tier,
            )
        }
    }

    private fun forwardWindow() =
        StarDustWindowFrame(
            // 单窗测试：固定 id（`windowId` 只用于逐窗状态对齐，BUG-0053）
            windowId = 1L,
            centerStageM = Vec3(0f, 1.4f, -2.4f),
            rightAxis = Vec3(1f, 0f, 0f),
            upAxis = Vec3(0f, 1f, 0f),
            outwardAxis = Vec3(0f, 0f, -1f),
            rotation = com.spacetraveler.flight.FlightQuat.IDENTITY,
            apertureHalfWidthM = 0.3f,
            apertureHalfHeightM = 0.3f,
        )

    @Test
    fun `同一种子给出可复现的首烘`() {
        val window = forwardWindow()
        val a = StarDustField(seed = 42L).also { it.stepFor(0.2f, forwardFull) }
            .bakeForWindow(window, Vec3.ZERO)
        val b = StarDustField(seed = 42L).also { it.stepFor(0.2f, forwardFull) }
            .bakeForWindow(window, Vec3.ZERO)
        assertEquals(a.size, b.size)
        assertTrue("同一种子至少要有光条", a.isNotEmpty())
    }

    @Test
    fun `前进时流向为船速反向 Stage`() {
        val field = StarDustField()
        field.stepFor(0.3f, forwardFull)
        assertTrue(
            "船往 −Z，尘埃流向应为 +Z，实际 ${field.flowDirectionStage}",
            field.flowDirectionStage.z > 0.99f,
        )
    }

    @Test
    fun `后退时流向为船速反向 Stage`() {
        val field = StarDustField()
        field.stepFor(0.3f, -forwardFull)
        assertTrue(
            "船往 +Z，尘埃流向应为 −Z，实际 ${field.flowDirectionStage}",
            field.flowDirectionStage.z < -0.99f,
        )
    }

    @Test
    fun `速度越快亮度越高`() {
        val slow = StarDustField()
        slow.stepFor(0.5f, forwardSlow)
        val fast = StarDustField()
        fast.stepFor(0.5f, forwardFull)
        assertTrue(
            "满速亮度应高于两成速：${fast.intensity} vs ${slow.intensity}",
            fast.intensity > slow.intensity,
        )
    }

    @Test
    fun `档位越高拖尾越长`() {
        val window = forwardWindow()
        val sublight = StarDustField()
        sublight.stepFor(0.5f, forwardFull, tier = ThrottleTier.SUBLIGHT)
        val sublightMax =
            sublight.bakeForWindow(window, Vec3.ZERO).maxOfOrNull { (it.head - it.tail).length() }
                ?: 0f
        val jump = StarDustField()
        val clusterFull =
            Vec3(0f, 0f, -ThrottleTier.JUMP_CLUSTER.speedBandKmPerSecond().max.toFloat())
        jump.stepFor(0.5f, clusterFull, tier = ThrottleTier.JUMP_CLUSTER)
        val jumpMax =
            jump.bakeForWindow(window, Vec3.ZERO).maxOfOrNull { (it.head - it.tail).length() }
                ?: 0f
        assertTrue(
            "跃迁档最长（$jumpMax）应显著长于亚光速（$sublightMax）",
            jumpMax > sublightMax * 2.0f,
        )
    }

    @Test
    fun `静止时亮度为零`() {
        val field = StarDustField()
        field.stepFor(1f, Vec3.ZERO)
        assertEquals(0f, field.intensity, 0f)
        assertEquals(0f, field.activity, 0f)
    }

    @Test
    fun `原地转向必须有亮度`() {
        val field = StarDustField()
        field.stepFor(0.5f, Vec3.ZERO, yawLeft)
        assertTrue("原地转向必须看得见星尘，实际 ${field.intensity}", field.intensity > 0.1f)
    }

    @Test
    fun `前窗裁剪后前进拖尾朝观察者`() {
        // 前窗窗外 = Stage −Z；船往 −Z ⇒ 尘埃相对 +Z。
        // 烘在相对窗心的 Stage 坐标里，方向仍是 Stage +Z。
        val field = StarDustField()
        field.stepFor(0.5f, forwardFull)
        val streaks = field.bakeForWindow(forwardWindow(), Vec3.ZERO)
        assertTrue("前窗裁剪后应有光条", streaks.isNotEmpty())
        streaks.forEach { streak ->
            val direction = (streak.head - streak.tail).normalized()
            assertTrue("前进拖尾应沿 +Z：$direction", direction.z > 0.9f)
        }
    }

    @Test
    fun `单窗烘网格不超过上限`() {
        val field = StarDustField()
        field.stepFor(0.5f, forwardFull, rollRight)
        val streaks = field.bakeForWindow(forwardWindow(), Vec3.ZERO)
        assertTrue(
            "每窗最多 $MAX_STREAKS_PER_WINDOW 条，实际 ${streaks.size}",
            streaks.size <= MAX_STREAKS_PER_WINDOW,
        )
    }

    @Test
    fun `速度越快回收越多`() {
        val slow = StarDustField()
        slow.stepFor(2f, forwardSlow)
        val fast = StarDustField()
        fast.stepFor(2f, forwardFull)
        assertTrue(
            "满速回收（${fast.recycledParticleCount}）应多于两成速（${slow.recycledParticleCount}）",
            fast.recycledParticleCount > slow.recycledParticleCount,
        )
    }

    @Test
    fun `相对速度公式与叉积一致`() {
        val p = Vec3(1f, 0.5f, -2f)
        val motion = starDustRelativeVelocity(Vec3.ZERO, rollRight, p)
        val expected = Vec3.cross(rollRight, p) * -1f
        assertEquals(expected.x, motion.x, 1e-5f)
        assertEquals(expected.y, motion.y, 1e-5f)
        assertEquals(expected.z, motion.z, 1e-5f)
        assertTrue("纯滚转绕 Z 时 v_rel.z 必须为 0", abs(motion.z) < 1e-5f)
    }
}

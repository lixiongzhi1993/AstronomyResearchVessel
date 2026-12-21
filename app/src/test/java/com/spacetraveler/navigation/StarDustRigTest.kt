package com.spacetraveler.navigation

import com.spacetraveler.flight.FlightDynamics
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 多窗星尘（P1）跨窗正确性。
 *
 * 方向感符号见 [StarDustDirectionSenseTest]；这里锁裁剪、节流、流向投影。
 */
class StarDustRigTest {

    private val frameSeconds = 1f / 60f
    private val forwardFull = Vec3(0f, 0f, -FlightDynamics.CRUISE_SPEED_KM_PER_SECOND)
    private val rollRight = Vec3(0f, 0f, FlightDynamics.ROLL_RATE_RAD_PER_SECOND)

    /** 下一扇造的墙窗的 id（每个 @Test 实例从 1 起；`windowId` 是逐窗状态的键）。 */
    private var nextWindowId = 1L

    private fun wallWindow(center: Vec3, rightAxis: Vec3, upAxis: Vec3, normalAxis: Vec3) =
        StarDustWindowFrame(
            // 逐窗状态按 `windowId` 对齐（BUG-0053），所以每扇窗必须有稳定且互不相同的 id。
            // 计数器在每次测试实例里从 1 起：JUnit 每个 @Test 一个新实例 ⇒ 结果可复现。
            windowId = nextWindowId++,
            centerStageM = center,
            rightAxis = rightAxis,
            upAxis = upAxis,
            outwardAxis = normalAxis * -1f,
            rotation = FlightQuat.quatFromBasis(rightAxis, upAxis, normalAxis),
            apertureHalfWidthM = 0.3f,
            apertureHalfHeightM = 0.3f,
        )

    private fun roomWindows(): List<StarDustWindowFrame> =
        listOf(
            wallWindow(Vec3(0f, 1.4f, -2.4f), Vec3(1f, 0f, 0f), Vec3(0f, 1f, 0f), Vec3(0f, 0f, 1f)),
            wallWindow(Vec3(0f, 1.4f, 2.4f), Vec3(-1f, 0f, 0f), Vec3(0f, 1f, 0f), Vec3(0f, 0f, -1f)),
            wallWindow(Vec3(-2.4f, 1.4f, 0f), Vec3(0f, 0f, -1f), Vec3(0f, 1f, 0f), Vec3(1f, 0f, 0f)),
            wallWindow(Vec3(2.4f, 1.4f, 0f), Vec3(0f, 0f, 1f), Vec3(0f, 1f, 0f), Vec3(-1f, 0f, 0f)),
        )

    @Test
    fun `水幕占帧仍补首窗且推迟轮转不清时钟`() {
        val rig = StarDustRig()
        val windows = roomWindows().take(1)
        fun advance() = rig.advance(
            frameSeconds, forwardFull, Vec3.ZERO, FlightQuat.IDENTITY, Vec3.ZERO, Vec3.ZERO, windows,
        )
        advance()
        assertEquals(0, rig.takeBake(allowRoutine = false)?.first)
        repeat(6) { advance() }
        assertEquals(null, rig.takeBake(allowRoutine = false))
        assertEquals(0, rig.takeBake()?.first)
    }

    @Test
    fun `前进时各窗的窗外分量有确定符号`() {
        val rig = StarDustRig()
        val windows = roomWindows()
        repeat(12) {
            rig.advance(
                frameSeconds,
                forwardFull,
                Vec3.ZERO,
                FlightQuat.IDENTITY,
                Vec3.ZERO,
                Vec3.ZERO,
                windows,
            )
        }
        val outwardLocal = Vec3(0f, 0f, -1f)
        val localDots = windows.indices.map { index ->
            Vec3.dot(rig.flowDirectionOf(index), outwardLocal)
        }
        assertEquals("前窗：流向应朝房间内（与窗外反向）", -1f, localDots[0], 1e-3f)
        assertEquals("后窗：流向应朝窗外", 1f, localDots[1], 1e-3f)
        assertEquals("左窗：流向应落在窗面内", 0f, localDots[2], 1e-3f)
        assertEquals("右窗：流向应落在窗面内", 0f, localDots[3], 1e-3f)
    }

    @Test
    fun `烘完那一帧该窗残余必须为零`() {
        // BUG-0032 复现 #2 的锁：残余必须按"烘完之后"的时钟算。
        // 若先在 advance 里算残余、再 takeBake，烘完那一帧会多叠一次残余
        // （实测平移 0.9 m / 转动 5.7°，下一帧掉回 0.15 m / 0.7°），视觉上是整层跳一下。
        val rig = StarDustRig()
        val windows = roomWindows()
        var checked = 0
        repeat(40) {
            rig.advance(
                frameSeconds,
                forwardFull,
                rollRight,
                FlightQuat.IDENTITY,
                Vec3.ZERO,
                Vec3.ZERO,
                windows,
            )
            val baked = rig.takeBake() ?: return@repeat
            val frame = rig.framesNow()[baked.first]
            assertEquals(
                "窗#${baked.first} 烘完那一帧的残余平移必须为 0",
                0f,
                frame.residualTravelM.length(),
                1e-4f,
            )
            assertEquals(
                "窗#${baked.first} 烘完那一帧的残余转动必须为单位阵",
                1f,
                abs(frame.residualRotation.w),
                1e-4f,
            )
            checked++
        }
        assertTrue("必须有实际烘过的帧，实际 $checked", checked > 10)
    }

    @Test
    fun `前进时每窗条数必须恒等于预算`() {
        // BUG-0032 复现 #2 的锁（视锥裁剪后的版本）。
        // 旧实现只在走廊远端 15% 出生，全部粒子以同一轴向速度成薄片推进，
        // 薄片进出裁剪球时条数在 17 ↔ 160 之间摆（周期 ≈ 走廊深度 ÷ 流速）。
        // 现在粒子只在**各窗孔径视锥**里养、按预算分配，条数应恒等于预算。
        val rig = StarDustRig()
        val windows = roomWindows()
        val budget = starDustApertureOf(windows[0], Vec3.ZERO).streakBudget
        val counts = mutableListOf<Int>()
        repeat(400) {
            rig.advance(
                frameSeconds,
                forwardFull,
                Vec3.ZERO,
                FlightQuat.IDENTITY,
                Vec3.ZERO,
                Vec3.ZERO,
                windows,
            )
            rig.takeBake()?.let { (index, streaks) ->
                if (index == 0) counts.add(streaks.size)
            }
        }
        assertTrue("前窗必须有足够烘次，实际 ${counts.size}", counts.size > 20)
        assertEquals(
            "前窗条数必须恒等于预算（旧实现最差到 17）",
            budget,
            counts.min(),
        )
        assertEquals("前窗条数不得越过预算", budget, counts.max())
    }

    @Test
    fun `每帧最多重烘一扇窗`() {
        val rig = StarDustRig()
        val windows = roomWindows()
        var perFrameBakes = 0
        repeat(30) {
            rig.advance(
                frameSeconds,
                forwardFull,
                rollRight,
                FlightQuat.IDENTITY,
                Vec3.ZERO,
                Vec3.ZERO,
                windows,
            )
            if (rig.takeBake() != null) perFrameBakes++
        }
        assertTrue("30 帧里必须有重烘，实际 $perFrameBakes", perFrameBakes > 0)
        assertTrue("累计重烘不该超过帧数，实际 ${rig.bakeCount}", rig.bakeCount <= 30)
        assertTrue("每帧最多一扇 ⇒ 次数=帧内成功次数", perFrameBakes.toLong() == rig.bakeCount)
    }

    @Test
    fun `窗数变化时跟踪数对齐`() {
        val rig = StarDustRig()
        val windows = roomWindows()
        repeat(4) {
            rig.advance(
                frameSeconds,
                forwardFull,
                Vec3.ZERO,
                FlightQuat.IDENTITY,
                Vec3.ZERO,
                Vec3.ZERO,
                windows,
            )
        }
        assertEquals(4, rig.windowCount)
        rig.advance(
            frameSeconds,
            forwardFull,
            Vec3.ZERO,
            FlightQuat.IDENTITY,
            Vec3.ZERO,
            Vec3.ZERO,
            windows + windows[0],
        )
        assertEquals(5, rig.windowCount)
    }

    @Test
    fun `静止时所有窗亮度为零`() {
        val rig = StarDustRig()
        val windows = roomWindows()
        repeat(60) {
            rig.advance(
                frameSeconds,
                Vec3.ZERO,
                Vec3.ZERO,
                FlightQuat.IDENTITY,
                Vec3.ZERO,
                Vec3.ZERO,
                windows,
            )
        }
        assertEquals(0f, rig.peakIntensity(), 0f)
        assertEquals(0f, rig.peakActivity(), 0f)
    }

    @Test
    fun `六窗残转轴在 Stage 上彼此一致`() {
        // P1：共享 Stage 角速度 ⇒ 各窗残转轴相同（与窗旋无关）
        val windows =
            roomWindows() +
                wallWindow(Vec3(0f, 2.4f, 0f), Vec3(1f, 0f, 0f), Vec3(0f, 0f, 1f), Vec3(0f, -1f, 0f)) +
                wallWindow(Vec3(0f, 0.2f, 0f), Vec3(1f, 0f, 0f), Vec3(0f, 0f, -1f), Vec3(0f, 1f, 0f))
        val rig = StarDustRig()
        val yaw = Vec3(0f, FlightDynamics.YAW_RATE_RAD_PER_SECOND, 0f)
        repeat(5) {
            rig.advance(
                frameSeconds,
                Vec3.ZERO,
                yaw,
                FlightQuat.IDENTITY,
                Vec3.ZERO,
                Vec3.ZERO,
                windows,
            )
        }
        val axes = windows.indices.map { rig.residualRotationOf(it).rotationAxis() }
        val reference = axes.first()
        axes.forEachIndexed { index, axis ->
            assertTrue(
                "窗#$index 残转轴应与窗#0 同向：dot=${Vec3.dot(axis, reference)}",
                Vec3.dot(axis, reference) > 0.999f,
            )
        }
    }

    @Test
    fun `倾斜 Delta 后残转轴仍等于负 Delta omega`() {
        val windows = roomWindows()
        val shipFrame =
            (FlightQuat.fromAxisAngle(Vec3.UP, 0.4f) *
                FlightQuat.fromAxisAngle(Vec3.RIGHT, -0.2f))
                .normalized()
        val omegaBody = Vec3(0f, 0f, FlightDynamics.ROLL_RATE_RAD_PER_SECOND)
        val expected = (shipFrame.rotate(omegaBody.normalized()) * -1f).normalized()
        val rig = StarDustRig()
        repeat(5) {
            rig.advance(
                frameSeconds,
                Vec3.ZERO,
                omegaBody,
                shipFrame,
                Vec3.ZERO,
                Vec3.ZERO,
                windows,
            )
        }
        windows.indices.forEach { index ->
            val dot = Vec3.dot(rig.residualRotationOf(index).rotationAxis(), expected)
            assertEquals("窗#$index 倾斜 Δ 后点积", 1f, dot, 1e-3f)
        }
    }

    @Test
    fun `Delta 变化后即使静止也要把全部窗标脏`() {
        // 抓握改 Δ：飞船↔舷窗相对位姿变了，旧网格方向过期，必须排队重烘。
        val windows = roomWindows()
        val rig = StarDustRig()
        repeat(4) {
            rig.advance(
                frameSeconds,
                forwardFull,
                Vec3.ZERO,
                FlightQuat.IDENTITY,
                Vec3.ZERO,
                Vec3.ZERO,
                windows,
            )
            rig.takeBake()
        }
        // 停稳并耗尽脏标记
        repeat(30) {
            rig.advance(
                frameSeconds,
                Vec3.ZERO,
                Vec3.ZERO,
                FlightQuat.IDENTITY,
                Vec3.ZERO,
                Vec3.ZERO,
                windows,
            )
            rig.takeBake()
        }
        assertTrue("停稳后不应再有强制脏窗", !rig.hasForcedBakePending())

        val tilted =
            FlightQuat.fromAxisAngle(Vec3.UP, 0.5f).normalized()
        rig.advance(
            frameSeconds,
            Vec3.ZERO,
            Vec3.ZERO,
            tilted,
            Vec3.ZERO,
            Vec3.ZERO,
            windows,
        )
        assertTrue("Δ 一变必须标脏（静止也要）", rig.hasForcedBakePending())
        var forcedBakes = 0
        repeat(windows.size + 2) {
            if (rig.takeBake() != null) forcedBakes++
            rig.advance(
                frameSeconds,
                Vec3.ZERO,
                Vec3.ZERO,
                tilted,
                Vec3.ZERO,
                Vec3.ZERO,
                windows,
            )
        }
        assertTrue(
            "脏窗应在数帧内被轮转烘完，实际烘了 $forcedBakes",
            forcedBakes >= windows.size,
        )
    }

    @Test
    fun `侧窗纯翻滚拖尾应以上下为主而非前后`() {
        // 用户 2026-11-05：左右舷窗看滚筒式翻滚，轨迹应向上/下，不该成片往后。
        // 左窗：局部 +Y=上，局部 +X=船头（Stage −Z），船尾=局部 −X。
        // 纯滚转 ω∥船头 ⇒ Stage 的 v_rel 无 ±Z ⇒ 窗局部无船尾分量。
        val left = roomWindows()[2]
        val windows = listOf(left)
        val shipRoll = Vec3(0f, 0f, -FlightDynamics.ROLL_RATE_RAD_PER_SECOND)
        val rig = StarDustRig()
        repeat(20) {
            rig.advance(
                frameSeconds,
                Vec3.ZERO,
                shipRoll,
                FlightQuat.IDENTITY,
                Vec3.ZERO,
                Vec3.ZERO,
                windows,
            )
            rig.takeBake()
        }
        val streaks = rig.streaksOf(0) ?: error("左窗必须有光条")
        assertTrue("左窗裁剪后应有光条", streaks.isNotEmpty())
        var maxAft = 0f
        var maxVertical = 0f
        streaks.forEach { streak ->
            val stageDir = (streak.head - streak.tail).normalized()
            val local = left.rotation.conjugate().rotate(stageDir)
            // 船尾分量 = 局部 −X；上下 = 局部 Y
            maxAft = maxOf(maxAft, abs(local.x))
            maxVertical = maxOf(maxVertical, abs(local.y))
        }
        assertTrue(
            "上下分量应明显大于船尾分量（vertical=$maxVertical aft=$maxAft）",
            maxVertical > maxAft * 2f,
        )
        assertTrue("船尾分量应接近 0，实际 $maxAft", maxAft < 0.15f)
    }
}

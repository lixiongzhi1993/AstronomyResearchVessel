package com.spacetraveler.navigation

import com.spacetraveler.flight.FlightDynamics
import com.spacetraveler.flight.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.min

/**
 * BUG-0055 的锁：**掉帧时残余运动必须留在孔径以内**，且顶到孔径的窗要插队重烘。
 *
 * 现象：底部小舷窗（孔径 0.60 × 0.40 m）里"一条星尘都没有"。
 * 实测 `STAR-DUST 窗#5 残移=18.000m 光条数=40 亮度=0.66` ——
 * 粒子在、网格在、亮度够，但整块几何被补间平移出 0.3 m 的开口。
 *
 * 判据只有两条：
 * 1. 无论掉帧多久（这里锁 2 s），残余平移在窗面内的分量不得越过孔径预算；
 * 2. 位移顶到预算的窗，不等档位间隔就该被重烘（否则只能靠限幅兜底，视觉流速会变慢）。
 */
class StarDustApertureCoherenceTest {

    /** 一帧 60 Hz。 */
    private val frameSeconds = 1f / 60f

    /** 满速前进（船体，km/s）。视觉流速会被折成 ~9 m/s。 */
    private val forwardFull = Vec3(0f, 0f, -FlightDynamics.CRUISE_SPEED_KM_PER_SECOND)

    /**
     * 位移预算系数，与 `StarDustRig` 里的 `APERTURE_RESIDUAL_BUDGET_FACTOR` 同值。
     *
     * 生产代码里是 `private const`，测试只能写常量副本；数值变了这里必须跟着变 ——
     * 它也是"正常节奏不该限幅"这个前提的门槛，改了要一起想清楚。
     */
    private val budgetFactor = 4f

    /** 窗 id 计数器：逐窗状态按 id 对齐，每个 @Test 从 1 起可复现。 */
    private var nextWindowId = 1L

    /**
     * 地板窗：窗外朝下（`outwardAxis` = −Y），窗面内 `+X` 指向船右、`+Y` 指向船头。
     *
     * 满速前进时流速落在窗面内（不是轴向），所以残余位移会直接顶着孔径走
     * —— 这正是底部小舷窗的形态（实测 `流向(窗局部)=(0,-1,0)`、`残移=18 m`）。
     */
    private fun floorWindow(
        widthHalf: Float = 0.3f,
        heightHalf: Float = 0.2f,
    ): StarDustWindowFrame {
        val right = Vec3(1f, 0f, 0f)
        val up = Vec3(0f, 0f, -1f)
        val normal = Vec3(0f, 1f, 0f)
        return StarDustWindowFrame(
            windowId = nextWindowId++,
            centerStageM = Vec3(0.35f, 0.05f, -1.25f),
            rightAxis = right,
            upAxis = up,
            outwardAxis = normal * -1f,
            rotation = FlightQuat.quatFromBasis(right, up, normal),
            // 与底部小舷窗同量级：0.60 m × 0.40 m 开口 ⇒ 半尺寸 0.30 / 0.20 m
            apertureHalfWidthM = widthHalf,
            apertureHalfHeightM = heightHalf,
        )
    }

    /** 天花板窗：与地板窗镜像，用来验证"多扇同时顶到孔径时会轮流被烘"。 */
    private fun ceilingWindow(): StarDustWindowFrame {
        val right = Vec3(1f, 0f, 0f)
        val up = Vec3(0f, 0f, 1f)
        val normal = Vec3(0f, -1f, 0f)
        return StarDustWindowFrame(
            windowId = nextWindowId++,
            centerStageM = Vec3(-0.35f, 1.95f, -1.25f),
            rightAxis = right,
            upAxis = up,
            outwardAxis = normal * -1f,
            rotation = FlightQuat.quatFromBasis(right, up, normal),
            apertureHalfWidthM = 0.3f,
            apertureHalfHeightM = 0.2f,
        )
    }

    /**
     * 后窗：窗外朝 +Z（船尾方向）。
     *
     * 前进时残余方向与窗外轴平行（纯轴向），窗面内两个分量都是 0 ⇒
     * `apertureResidualPressure` 返回 0。用来锁"硬上限必须对所有方向生效"
     * （BUG-0055 复现 #2 的根因 G：旧实现在压力 ≤ 1 时早退，残移可以无限增长）。
     */
    private fun backWindow(): StarDustWindowFrame {
        val right = Vec3(-1f, 0f, 0f)
        val up = Vec3(0f, 1f, 0f)
        val normal = Vec3(0f, 0f, -1f)
        return StarDustWindowFrame(
            windowId = nextWindowId++,
            centerStageM = Vec3(0f, 1.6f, 2.5f),
            rightAxis = right,
            upAxis = up,
            outwardAxis = normal * -1f,
            rotation = FlightQuat.quatFromBasis(right, up, normal),
            apertureHalfWidthM = 0.14f,
            apertureHalfHeightM = 0.12f,
        )
    }

    /** 推进一帧（不烘）。 */
    private fun step(
        rig: StarDustRig,
        windows: List<StarDustWindowFrame>,
        velocity: Vec3 = forwardFull,
        angular: Vec3 = Vec3.ZERO,
        peripheral: List<Boolean> = emptyList(),
    ) {
        rig.advance(
            frameSeconds,
            velocity,
            angular,
            FlightQuat.IDENTITY,
            Vec3.ZERO,
            Vec3.ZERO,
            windows,
            peripheralWindowFlags = peripheral,
        )
    }

    @Test
    fun `掉帧两秒后残余平移必须留在孔径内`() {
        val rig = StarDustRig()
        val windows = listOf(floorWindow())
        // 一次都不烘：模拟 1 fps 那种"2 s 才轮到这一扇"
        repeat(120) { step(rig, windows) }

        val frame = rig.framesNow().first()
        val local = windows[0].rotation.conjugate().rotate(frame.residualTravelM)
        val budgetRight = windows[0].apertureHalfWidthM * budgetFactor
        val budgetUp = windows[0].apertureHalfHeightM * budgetFactor

        assertEquals(
            "沿孔径上下的残余位移必须被压到预算上（旧实现是 18 m）",
            budgetUp,
            abs(local.y),
            2e-3f,
        )
        assertTrue(
            "沿孔径左右的残余位移不得越过预算：${abs(local.x)}",
            abs(local.x) <= budgetRight + 2e-3f,
        )
        assertTrue(
            "残余总长不得再是米级：${frame.residualTravelM.length()}",
            frame.residualTravelM.length() <= 1.01f,
        )
    }

    @Test
    fun `掉帧时残余转动角度必须限幅`() {
        val rig = StarDustRig()
        val windows = listOf(floorWindow())
        val roll = Vec3(0f, 0f, FlightDynamics.ROLL_RATE_RAD_PER_SECOND)
        repeat(120) { step(rig, windows, velocity = Vec3.ZERO, angular = roll) }

        val quaternion = rig.framesNow().first().residualRotation
        val angle = 2f * acos(min(1f, abs(quaternion.w)))
        assertTrue("残余转动必须限幅在 0.2 rad（≈11.5°），实际 $angle", angle <= 0.21f)
        assertTrue("限幅不该把转动压成 0，实际 $angle", angle > 0.19f)
    }

    @Test
    fun `孔径预算顶掉的外周窗不必等间隔就重烘`() {
        val rig = StarDustRig()
        // 小口径外周窗：半尺寸 0.10 × 0.05 m ⇒ 预算 0.40 / 0.20 m，
        // 满速约 8.9 m/s 时 4 帧（0.067 s）就攒下 0.59 m 位移，而外周档间隔是 0.1 s。
        val small = floorWindow(widthHalf = 0.10f, heightHalf = 0.05f)
        val windows = listOf(small)
        val peripheral = listOf(true)
        repeat(2) {
            step(rig, windows, peripheral = peripheral)
            rig.takeBake()
        }
        repeat(4) { step(rig, windows, peripheral = peripheral) }
        assertNotNull(
            "0.067 s 已越过预算（0.59 m > 0.20 m），应在 0.1 s 间隔之前插队重烘",
            rig.takeBake(),
        )
    }

    @Test
    fun `两扇同时顶到孔径时轮流被烘而不是把另一扇饿死`() {
        val rig = StarDustRig()
        val windows = listOf(floorWindow(), ceilingWindow())
        // 先把"新建即脏"清掉，否则测到的是脏窗优先而不是位移插队
        repeat(8) {
            step(rig, windows)
            rig.takeBake()
        }
        // 一分多钟不烘：两扇都积了远超预算的位移
        repeat(120) { step(rig, windows) }
        val first = rig.takeBake()?.first
        val second = rig.takeBake()?.first
        assertNotNull("位移顶到预算时必须烘", first)
        assertNotNull("另一扇同样顶到预算，也必须烘", second)
        assertNotEquals("同一扇不得连庄，否则另一扇永远看不到星尘", first, second)
    }

    // ── 复现 #2（2026-11-09）新增的两条锁 ─────────────────────────────────

    @Test
    fun `掉帧超过步长上限时逐窗残余只按截断后的步长累计`() {
        val rig = StarDustRig()
        // 大孔径窗：压力只有 0.04，不会触发孔径限幅，量到的就是"时钟 × 视觉流速"
        val big = floorWindow(widthHalf = 3f, heightHalf = 1f)
        val windows = listOf(big)
        val slow = forwardFull * 0.1f // speedNormalized = 0.1 ⇒ 视觉流速 0.6 + 8.4 × 0.1 = 1.44 m/s
        // 先建窗并清掉"新建即脏"的初始时钟，否则测到的是 0.025 s 的播种值
        rig.advance(frameSeconds, slow, Vec3.ZERO, FlightQuat.IDENTITY, Vec3.ZERO, Vec3.ZERO, windows)
        assertNotNull("建窗后应立刻能烘（新建即脏）", rig.takeBake())

        // 一帧 5 s：粒子积分内部只走 FlightDynamics.MAX_STEP_SECONDS（0.1 s）
        rig.advance(5f, slow, Vec3.ZERO, FlightQuat.IDENTITY, Vec3.ZERO, Vec3.ZERO, windows)
        val residual = rig.framesNow().first().residualTravelM.length()

        // 旧实现按完整 5 s 累加 ⇒ 1.44 × 5 = 7.2 m，被硬上限钳成 1.0 m；
        // 修复后 = 1.44 × 0.1 = 0.144 m。两者差一个数量级，锁得住。
        assertEquals(
            "残余必须按粒子的实际步长算（旧实现按完整帧间隔算，会被硬上限钳成 1 m）",
            0.144f,
            residual,
            0.02f,
        )
    }

    @Test
    fun `纯轴向流的残余也必须被一米的硬上限钳住`() {
        val rig = StarDustRig()
        val windows = listOf(backWindow())
        // 2 s 不烘：9 m/s 会攒 18 m，而窗面内压力 = 0（纯轴向）⇒ 旧实现原样返回 18 m
        repeat(120) { step(rig, windows) }

        val length = rig.framesNow().first().residualTravelM.length()
        assertTrue(
            "轴向残余必须被硬上限钳住（旧实现是 18 m 量级），实际 $length",
            length <= 1.01f,
        )
        assertTrue(
            "也不能把残余直接压成 0（星尘会突然冻住），实际 $length",
            length > 0.9f,
        )
    }
}

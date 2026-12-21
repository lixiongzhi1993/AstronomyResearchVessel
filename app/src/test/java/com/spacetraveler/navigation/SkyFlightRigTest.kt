package com.spacetraveler.navigation

import com.spacetraveler.flight.FlightState
import com.spacetraveler.flight.ShakeModel
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.math.closeTo
import com.spacetraveler.navigation.adapter.initialModelAttitude
import com.spacetraveler.navigation.adapter.initialShipAttitude
import com.spacetraveler.navigation.adapter.skyRotation
import com.spacetraveler.universe.galacticToEquatorialDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 天球旋转方向的单测：**这一处写反了，整个飞行体验就是反的**。
 *
 * 参考系：`skyRotation` 的返回值把**天球方向**映射到 **Stage 世界方向**，
 * 而 Stage 里玩家面朝 −Z，所以 `+X` 在玩家右手边。
 *
 * 拆分之后（ADR-0015）天球朝向只剩一个来源：`FlightState.skyRotation`（`R`）。
 * 这些用例因此都改成"构造一个飞行状态 → 问它窗外长什么样"，
 * **不再**能靠传一个姿态或"舱室安装基准"把朝向做出来 —— 那正是旧设计的写错量。
 */
class SkyFlightRigTest {

    /** 正前方那颗星（天球方向 = 船头方向）。 */
    private val starAhead = Vec3.FORWARD

    @Test
    fun `不动时正前方的星还在正前方`() {
        val rotation = skyRotation(FlightState())
        val where = rotation.rotate(starAhead)
        assertEquals(0f, where.x, 1e-4f)
        assertEquals(0f, where.y, 1e-4f)
        assertEquals(-1f, where.z, 1e-4f)
    }

    @Test
    fun `右转会让星空向左移动`() {
        // 从局部 +Y 轴反转 = 右转（见 FlightDynamics.step 的符号注释）
        val turnedRight = FlightState().withShipAttitude(FlightQuat.fromLocalEuler(-0.5f, 0f, 0f))
        val where = skyRotation(turnedRight).rotate(starAhead)
        assertTrue("右转后星应移向 −X（玩家左侧），实际 $where", where.x < -0.1f)
        assertTrue("星不应往 +X（玩家右侧）跑", where.x < 0f)
    }

    @Test
    fun `抬头会让星空向下移动`() {
        // 绕局部 +X 正转 = 抬头
        val pitchedUp = FlightState().withShipAttitude(FlightQuat.fromLocalEuler(0f, 0.5f, 0f))
        val where = skyRotation(pitchedUp).rotate(starAhead)
        assertTrue("抬头后星应移向 −Y（视野下方），实际 $where", where.y < -0.1f)
    }

    @Test
    fun `开局模型姿态水平正放且船头朝房间 -Z`() {
        val modelAttitude = initialModelAttitude()
        assertEquals(0f, modelAttitude.x, 1e-6f)
        assertEquals(0f, modelAttitude.y, 1e-6f)
        assertEquals(0f, modelAttitude.z, 1e-6f)
        assertEquals(1f, modelAttitude.w, 1e-6f)

        // 模型在房间里（不是在天球里）的朝向 —— 这正是导航球准星 / 锚点模型读的那条
        val heading = FlightState().withModelAttitude(modelAttitude).headingInRoom()
        assertEquals(0f, heading.x, 1e-6f)
        assertEquals(0f, heading.y, 1e-6f)
        assertEquals(-1f, heading.z, 1e-6f)
    }

    @Test
    fun `开局天球旋转把银心送到窗外正中`() {
        val galacticCenter = com.spacetraveler.universe.galacticToEquatorialDirection(0f, -3f)
        // 组合根开局就是这两个值（`Δ₀ = I`、`A₀ = 银心姿态`），`R₀` 由 `A₀` 反算
        val opening =
            FlightState()
                .withModelAttitude(initialModelAttitude())
                .withShipAttitude(initialShipAttitude())
        val where = skyRotation(opening).rotate(galacticCenter)
        assertEquals(0f, where.x, 1e-4f)
        assertEquals(0f, where.y, 1e-4f)
        assertEquals(-1f, where.z, 1e-4f)
    }

    @Test
    fun `开局船头在天球里真的指向银心`() {
        // 这条是拆分要修的核心毛病：旧版开局 `A = I`，而窗外是银心，两者差约 150°，
        // 于是目标锁定 / 跃迁对准 / 逃逸锥全都与"玩家看到的正前方"不一致。
        val galacticCenter = com.spacetraveler.universe.galacticToEquatorialDirection(0f, -3f)
        val heading = initialShipAttitude().rotate(Vec3.FORWARD)
        assertEquals(galacticCenter.x, heading.x, 1e-4f)
        assertEquals(galacticCenter.y, heading.y, 1e-4f)
        assertEquals(galacticCenter.z, heading.z, 1e-4f)
    }

    @Test
    fun `无抖动时抖动不改变天球朝向`() {
        val state = FlightState().withShipAttitude(initialShipAttitude())
        val withoutShake = skyRotation(state)
        val withZeroShake = skyRotation(state, ShakeModel.Offset.NONE)
        assertTrue("零抖动必须等价于不传抖动", withoutShake.closeTo(withZeroShake, 1e-5f))
    }

    @Test
    fun `抖动把整片天球按角度摆开`() {
        val state = FlightState()
        // 只给偏航：天球应当绕船体 +Y 偏转约 1°
        val shake = ShakeModel.Offset(yawDegrees = 1f, pitchDegrees = 0f, rollDegrees = 0f)
        val where = skyRotation(state, shake).rotate(starAhead)
        val expected = kotlin.math.sin(Math.toRadians(1.0)).toFloat()
        assertEquals("正前方的星应偏到 −X 侧约 sin(1°)", -expected, where.x, 1e-4f)
        assertEquals("z 分量几乎不变", -1f, where.z, 1e-3f)
    }
}

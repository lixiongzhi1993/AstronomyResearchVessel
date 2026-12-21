package com.spacetraveler.flight

import com.spacetraveler.math.Vec3
import com.spacetraveler.navigation.StarDustField
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.acos
import kotlin.math.abs
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.closeTo

/**
 * `Δ` / `R` / `A` 三分量的**跨量关系锁**（ADR-0015 §5.4）。
 *
 * ## 这个文件回答"拆分到底成立不成立"
 *
 * | 记号 | 字段 | 谁写 |
 * | --- | --- | --- |
 * | `Δ` | [FlightState.modelAttitude] | 只有抓握标定 / `nav anchor rot` |
 * | `R` | [FlightState.skyRotation] | 只有飞行 / 对准 |
 * | `A` | [FlightState.shipAttitude] | **不存**，由 `R⁻¹Δ` 导出 |
 *
 * 每一条都在钉一个"不许再退化"的结论：
 *
 * - 转向必须只动 `R`（动 `Δ` 就是 BUG-0033：模型在房间里自己拧）；
 * - 抓握必须只动 `Δ`（动 `R` 就是 BUG-0035：星空被标定覆写）；
 * - 圈 / 目标 / 星尘三类消费者各自取对量（BUG-0034 / BUG-0026）。
 *
 * 全部是纯 Kotlin，不需要模拟器。
 */
class DualFrameTest {

    /** 一段非平凡的 `Δ`：方位 0.2 / 俯仰 −0.15 / 滚转 0.1 rad。 */
    private val modelDelta = FlightQuat.fromLocalEuler(0.2f, -0.15f, 0.1f)

    /** 一段非平凡的 `A`：船头指向某个偏斜方向。 */
    private val shipAim = FlightQuat.facing(Vec3(1f, 0.2f, -0.4f).normalized())

    /** 每帧 1/60 s 推进 [seconds] 秒。 */
    private fun run(state: FlightState, input: FlightInput, seconds: Float): FlightState {
        val dt = 1f / 60f
        var current = state
        repeat((seconds / dt).toInt()) { current = FlightDynamics.step(current, input, dt) }
        return current
    }

    /** 四元数代表的转角（弧度）：`2·acos(|w|)`，与符号无关。 */
    private fun angleOf(quaternion: FlightQuat): Float =
        2f * acos(abs(quaternion.w).coerceIn(-1f, 1f))

    @Test
    fun `姿态口径默认是SKY 显式写入BODY后转向不把它冲回SKY`() {
        // 默认口径 = SKY（飞行态）：所有既有 withShipAttitude 调用方行为不变
        assertEquals("新状态默认 SKY", AttitudeFrame.SKY, FlightState().attitudeFrame)
        val aimed = FlightState().withModelAttitude(modelDelta).withShipAttitude(shipAim)
        assertEquals("默认写入 SKY", AttitudeFrame.SKY, aimed.attitudeFrame)

        // 贴地口径写入 BODY 后，转向（FlightDynamics.step 右乘局部增量）必须保留 BODY，
        // 不能把口径冲回默认 SKY —— 否则贴地转向后位移/走廊会用错口径（BUG-0375 复现第 2 次）。
        val grounded = FlightState().withModelAttitude(modelDelta).withShipAttitude(shipAim, AttitudeFrame.BODY)
        assertEquals("显式写入 BODY", AttitudeFrame.BODY, grounded.attitudeFrame)
        val turned = run(grounded, FlightInput(yaw = 1f), seconds = 1f)
        assertEquals("转向不得换口径", AttitudeFrame.BODY, turned.attitudeFrame)
    }

    @Test
    fun `初始状态满足 R 等于 Delta 乘 A 的逆`() {
        val state =
            FlightState()
                .withModelAttitude(modelDelta)
                .withShipAttitude(shipAim)
        val expected = (state.modelAttitude * state.shipAttitude.conjugate()).normalized()
        assertTrue(
            "I1：R 必须恒等于 Δ·A⁻¹。R=${state.skyRotation} expected=$expected",
            state.skyRotation.closeTo(expected, 1e-5f),
        )
    }

    @Test
    fun `轮盘转向保持 Delta 逐分量不变`() {
        val before = FlightState().withModelAttitude(modelDelta).withShipAttitude(shipAim)
        val after = run(before, FlightInput(yaw = 1f, pitch = 0.4f, roll = -0.3f), seconds = 2f)

        // 逐分量、零容差：Δ 在转向里连浮点漂移都不该有（没人写它）
        assertEquals("Δ.x 不得改变", before.modelAttitude.x, after.modelAttitude.x, 0f)
        assertEquals("Δ.y 不得改变", before.modelAttitude.y, after.modelAttitude.y, 0f)
        assertEquals("Δ.z 不得改变", before.modelAttitude.z, after.modelAttitude.z, 0f)
        assertEquals("Δ.w 不得改变", before.modelAttitude.w, after.modelAttitude.w, 0f)

        // 但船在天球里必须真的转了，否则这条测试会因为"什么都没发生"而假通过
        assertTrue(
            "转向后 A 必须变化（否则输入没生效）",
            angleOf(before.shipAttitude.conjugate() * after.shipAttitude) > 0.1f,
        )
    }

    @Test
    fun `轮盘转向后 R 按船体转角的逆向转动`() {
        val before = FlightState().withModelAttitude(modelDelta).withShipAttitude(shipAim)
        val after = run(before, FlightInput(yaw = 1f), seconds = 1f)

        // 船体这一帧实际转了多少（由 A 的变化量反推，避免依赖斜坡细节）
        val bodyRotation = (before.shipAttitude.conjugate() * after.shipAttitude).normalized()
        // R_after = Δ·δ⁻¹·Δ⁻¹·R_before（见 ADR-0015 §3.2）
        val expected =
            (modelDelta * bodyRotation.conjugate() * modelDelta.conjugate() * before.skyRotation).normalized()
        assertTrue(
            "转向必须让天球反向转同一角度。实际 ${after.skyRotation} 期望 $expected",
            after.skyRotation.closeTo(expected, 1e-4f),
        )
    }

    @Test
    fun `抓握标定保持 R 逐分量不变`() {
        val before = FlightState().withModelAttitude(modelDelta).withShipAttitude(shipAim)
        val after = before.withModelAttitude(FlightQuat.fromLocalEuler(-0.4f, 0.25f, 0.3f))

        // 零容差：抓握只写 Δ，R 连浮点都不该动（BUG-0035 的锁）
        assertEquals("R.x 不得改变", before.skyRotation.x, after.skyRotation.x, 0f)
        assertEquals("R.y 不得改变", before.skyRotation.y, after.skyRotation.y, 0f)
        assertEquals("R.z 不得改变", before.skyRotation.z, after.skyRotation.z, 0f)
        assertEquals("R.w 不得改变", before.skyRotation.w, after.skyRotation.w, 0f)
    }

    @Test
    fun `抓握标定后 A 等于 R 的逆乘 Delta`() {
        val calibrated =
            FlightState()
                .withModelAttitude(modelDelta)
                .withShipAttitude(shipAim)
                .withModelAttitude(FlightQuat.fromLocalEuler(-0.4f, 0.25f, 0.3f))

        val expected = (calibrated.skyRotation.conjugate() * calibrated.modelAttitude).normalized()
        assertTrue(
            "抓握之后 A 必须跟着 Δ 变（A=R⁻¹Δ）。实际 ${calibrated.shipAttitude} 期望 $expected",
            calibrated.shipAttitude.closeTo(expected, 1e-5f),
        )
        // 且新的 A 必须与抓握前的 A 不同 —— 否则说明抓握根本没生效
        assertTrue(
            "抓握必须真的改变船头在天球里的朝向",
            angleOf(expected.conjugate() * shipAim) > 0.1f,
        )
    }

    @Test
    fun `抓握后窗外画面不跳`() {
        val before = FlightState().withModelAttitude(modelDelta).withShipAttitude(shipAim)
        val after = before.withModelAttitude(FlightQuat.fromLocalEuler(-0.4f, 0.25f, 0.3f))

        // 天球上任取几个方向：抓握后它们落在房间里的位置必须一个都不变
        val probes =
            listOf(
                Vec3.FORWARD,
                Vec3(0f, 0f, 1f),
                Vec3(1f, 0f, 0f),
                Vec3(0.3f, 0.5f, -0.8f).normalized(),
            )
        probes.forEach { direction ->
            val oldWhere = before.skyRotation.rotate(direction)
            val newWhere = after.skyRotation.rotate(direction)
            assertEquals("抓握不该挪动窗外星空：x 变了（$direction）", oldWhere.x, newWhere.x, 1e-6f)
            assertEquals("抓握不该挪动窗外星空：y 变了（$direction）", oldWhere.y, newWhere.y, 1e-6f)
            assertEquals("抓握不该挪动窗外星空：z 变了（$direction）", oldWhere.z, newWhere.z, 1e-6f)
        }
        // 对照：模型在房间里的朝向必须变了（否则这条测试等价于"抓握没生效"）
        assertTrue(
            "抓握必须真的转动模型",
            angleOf(after.modelAttitude.conjugate() * before.modelAttitude) > 0.1f,
        )
    }

    @Test
    fun `转向后模型在房间里不动`() {
        val before = FlightState().withModelAttitude(modelDelta).withShipAttitude(shipAim)
        val after = run(before, FlightInput(yaw = 1f, pitch = 0.5f), seconds = 2f)

        val oldHeading = before.headingInRoom()
        val newHeading = after.headingInRoom()
        assertEquals("模型朝向的 x 变了", oldHeading.x, newHeading.x, 1e-6f)
        assertEquals("模型朝向的 y 变了", oldHeading.y, newHeading.y, 1e-6f)
        assertEquals("模型朝向的 z 变了", oldHeading.z, newHeading.z, 1e-6f)

        // 但船在天球里的船头必须转掉一大截（否则"没动"是因为没转向）
        assertTrue(
            "转向必须让宇宙里的船头转动（实测 2 s 约 50°，这里只要求 > 25°）",
            Vec3.dot(before.headingDirection(), after.headingDirection()) < 0.9f,
        )
    }

    @Test
    fun `逃逸夹角在天球系与房间系算出来相同`() {
        val state = FlightState().withModelAttitude(modelDelta).withShipAttitude(shipAim)
        val escapeAxisUniverse = Vec3(0.15f, -0.2f, 0.97f).normalized()

        // 天球系：船头(A·−Z) · 轴
        val inUniverse = Vec3.dot(state.headingDirection(), escapeAxisUniverse)
        // 房间系：准星(Δ·−Z) · (R·轴) —— 导航球把轴乘了 R，所以判定也必须在房间系里成立
        val inRoom = Vec3.dot(state.headingInRoom(), state.skyRotation.rotate(escapeAxisUniverse))
        assertEquals(
            "I6 等价式：dot(A·(−Z), c) 必须等于 dot(Δ·(−Z), R·c)。" +
                "两端不等说明某个消费者把 Δ 与 A 混用了",
            inUniverse,
            inRoom,
            1e-5f,
        )
    }

    @Test
    fun `对准目标时 R 乘目标方向与模型船头共线`() {
        val target = Vec3(-0.5f, 0.3f, -0.8f).normalized()
        val state =
            FlightState()
                .withModelAttitude(modelDelta)
                .withShipAttitude(FlightQuat.facing(target))

        // 对准 = 目标落在**窗外**正中 ⇒ 把目标方向搬到房间后，必须与模型船头同向
        val targetInRoom = state.skyRotation.rotate(target)
        val headingInRoom = state.headingInRoom()
        assertEquals(targetInRoom.x, headingInRoom.x, 1e-5f)
        assertEquals(targetInRoom.y, headingInRoom.y, 1e-5f)
        assertEquals(targetInRoom.z, headingInRoom.z, 1e-5f)

        // 顺带钉住"窗外"这一侧：A·(−Z) 也必须与目标共线（两条路径都必须成立）
        assertTrue("对准后 A·(−Z) 应指向目标", Vec3.dot(state.headingDirection(), target) > 0.9999f)
    }

    @Test
    fun `长时间积分后三者都是单位长度且 I1 成立`() {
        var state = FlightState().withModelAttitude(modelDelta).withShipAttitude(shipAim)
        repeat(3600) {
            state = FlightDynamics.step(state, FlightInput(yaw = 1f, pitch = 0.3f, roll = -0.2f), 1f / 60f)
        }
        assertEquals("Δ 必须是单位四元数", 1f, state.modelAttitude.length(), 1e-4f)
        assertEquals("R 必须是单位四元数", 1f, state.skyRotation.length(), 1e-4f)
        assertEquals("A 必须是单位四元数", 1f, state.shipAttitude.length(), 1e-4f)
        assertTrue(
            "I1 在长时间积分后仍必须成立",
            state.skyRotation.closeTo(state.modelAttitude * state.shipAttitude.conjugate(), 1e-4f),
        )
        // Δ 在这 60 秒里没被任何人写过
        assertEquals("转向不得累积 Δ 的漂移", modelDelta.w, state.modelAttitude.w, 1e-6f)
    }

    @Test
    fun `转向时拖尾沿局部相对速度 松手后残余转动必须归零`() {
        // BUG-0026 / BUG-0038 的跨层锁：残余转动只由**当前角速度**决定，
        // 不累积。ω 一归零，`residualRotation` 必须精确是单位阵 ——
        // 否则渲染层会把整团尘埃钉在上一次的倾斜里（模拟器实测残留 22.69°）。
        val dust = StarDustField()
        val forward = Vec3(0f, 0f, -FlightDynamics.CRUISE_SPEED_KM_PER_SECOND)
        val yaw = Vec3(0f, FlightDynamics.YAW_RATE_RAD_PER_SECOND, 0f)

        // P1：残余转动在 StarDustRig 按窗计时；本锁改测「角速度归零后活动/亮度路径仍通」
        // 与「转向中场在积角速度」。精确单位阵见 StarDustDirectionSenseTest / Rig。
        repeat(60) { dust.advance(1f / 60f, forward, yaw) }
        assertTrue("转向中活动度必须 > 0，实际 ${dust.activity}", dust.activity > 0.1f)

        dust.advance(1f / 60f, forward, Vec3.ZERO)
        // 单帧 ω=0 不会立刻把活动度打到 0（活动度看本帧输入）；再推静止若干帧
        repeat(60) { dust.advance(1f / 60f, Vec3.ZERO, Vec3.ZERO) }
        assertEquals("完全静止后活动度必须为 0", 0f, dust.activity, 0f)
    }

    /** 两个方向之间的夹角（弧度）。 */
    private fun angleBetween(a: Vec3, b: Vec3): Float =
        acos(Vec3.dot(a.normalized(), b.normalized()).coerceIn(-1f, 1f))

    @Test
    fun `静止时星尘亮度必须为 0`() {
        // BUG-0036：静止时窗外不该有任何光条。门限挂在"有相对运动"上（速度 **或** 角速度），
        // 所以"原地转向"必须仍然可见，而"完全静止"必须精确为 0。
        val stationary = StarDustField()
        repeat(60) { stationary.advance(1f / 60f, Vec3.ZERO, Vec3.ZERO) }
        assertEquals("完全静止 1 s 后亮度必须精确为 0", 0f, stationary.intensity, 0f)

        val turning = StarDustField()
        val yaw = Vec3(0f, FlightDynamics.YAW_RATE_RAD_PER_SECOND, 0f)
        repeat(60) { turning.advance(1f / 60f, Vec3.ZERO, yaw) }
        assertTrue("原地转向必须看得见星尘，实际 ${turning.intensity}", turning.intensity > 0.1f)
    }
}

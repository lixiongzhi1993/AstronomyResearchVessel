package com.spacetraveler.predev.sky.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 脚本飞行轨迹的单测。
 *
 * 轨迹是"可复现对比"的基准：如果起点、峰值速度或总时长被改动，
 * 换天会落在另一个时刻，联系表上的帧号就全错位。所以把三个锚点钉住。
 */
class LeaveGalaxyScenarioTest {

    private val scenario = LeaveGalaxyScenario(seed = 7L, durationSeconds = 30.0)

    /** 起点固定在太阳附近（距银心约 30,000 ly），不随 seed 变。 */
    @Test
    fun `起点在太阳附近`() {
        val state = scenario.stateAt(0.0)
        assertEquals(30_003.0, state.distanceFromAnchorLightYears, 1.0)
        assertEquals(0.0, state.speedLightYearsPerSecond, 1e-9)
    }

    /** 两端速度为 0、峰值在正中：保证联系表首尾帧是静止参考。 */
    @Test
    fun `速度曲线两端为零中间为峰值`() {
        assertEquals(0.0, scenario.speedAt(0.0), 1e-9)
        assertEquals(scenario.peakSpeedLightYearsPerSecond, scenario.speedAt(15.0), 1e-6)
        assertEquals(0.0, scenario.speedAt(30.0), 1e-9)
    }

    /** 距离必须单调增加（脚本轨迹不允许倒退，否则换天会来回触发）。 */
    @Test
    fun `距银心单调增加`() {
        var previous = -1.0
        (0..300).forEach { step ->
            val distance = scenario.stateAt(step / 10.0).distanceFromAnchorLightYears
            assertTrue("距离应单调：$previous → $distance", distance >= previous)
            previous = distance
        }
    }

    /** 30 s、峰值 5,000 ly/s 时，第 125 帧（12.5 s）应该是越界后不久：demo 的关键时刻。 */
    @Test
    fun `十二点五秒时刚越过边界`() {
        val distance = scenario.stateAt(12.5).distanceFromAnchorLightYears
        assertTrue("12.5 s 应已越界：$distance", distance > scenario.boundaryDistanceLightYears)
        assertTrue("12.5 s 不应飞得太远：$distance", distance < scenario.boundaryDistanceLightYears + 2_000.0)
    }

    /** 末帧必须已经在星系外足够远，虚空天完全露出。 */
    @Test
    fun `结尾已完全离开银河`() {
        val distance = scenario.stateAt(30.0).distanceFromAnchorLightYears
        assertTrue("结尾应远离银河：$distance", distance > 100_000.0)
    }

    /** 上一帧相机用于拖影：相邻两帧的姿态必须不同（否则拖影长度为 0）。 */
    @Test
    fun `相邻帧相机姿态不同`() {
        val state = scenario.stateAt(10.0, 9.9)
        assertTrue("位置应变化", (state.camera.positionLightYears - state.previousCamera.positionLightYears).length() > 0.0)
        assertTrue("姿态应缓慢摆动", kotlin.math.abs(state.camera.yawDegrees - state.previousCamera.yawDegrees) > 0.0)
    }
}

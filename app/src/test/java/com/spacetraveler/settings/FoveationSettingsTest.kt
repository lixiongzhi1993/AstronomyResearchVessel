package com.spacetraveler.settings

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 注视区半角的吸附与钳制（纯函数，`FoveationSettings` 里唯一能脱离 Android 测的部分）。
 *
 * ## 为什么必须吸附
 *
 * 平板上是「− / +」步进按钮，每点一次走 [GAZE_HALF_ANGLE_STEP_DEG]。若不做吸附，
 * 连点十次会因浮点累积变成 `8.500001`，读数与判定阈值就对不上 —— 这种"读数与生效值
 * 差一点"的问题在排查"档位为什么不对"时最费时间（导航球半径踩过同一个坑）。
 */
class FoveationSettingsTest {

    /** 整数半角直接落到网格上，不被步长改变。 */
    @Test
    fun `整数值吸附后不变`() {
        assertEquals(15f, snapGazeHalfAngleDeg(15f), 1e-4f)
        assertEquals(12f, snapGazeHalfAngleDeg(12f), 1e-4f)
    }

    /** 非网格值吸附到最近的 0.5°。 */
    @Test
    fun `吸附到最近半度`() {
        assertEquals(8.5f, snapGazeHalfAngleDeg(8.4f), 1e-4f)
        assertEquals(8.5f, snapGazeHalfAngleDeg(8.6f), 1e-4f)
        assertEquals(9f, snapGazeHalfAngleDeg(8.8f), 1e-4f)
    }

    /** 越界钳制到 5–30°。 */
    @Test
    fun `越界钳制到上下限`() {
        assertEquals(GAZE_HALF_ANGLE_MIN_DEG, snapGazeHalfAngleDeg(-3f), 1e-4f)
        assertEquals(GAZE_HALF_ANGLE_MIN_DEG, snapGazeHalfAngleDeg(0f), 1e-4f)
        assertEquals(GAZE_HALF_ANGLE_MAX_DEG, snapGazeHalfAngleDeg(90f), 1e-4f)
    }

    /** 非有限值回到"无眼动默认半角"（不能把 NaN 写进判定阈值）。 */
    @Test
    fun `非有限值回到默认`() {
        val fallback = snapGazeHalfAngleDeg(Float.NaN)
        assertEquals(15f, fallback, 1e-4f)
        assertEquals(15f, snapGazeHalfAngleDeg(Float.POSITIVE_INFINITY), 1e-4f)
    }

    /** 步进：− / + 各一档后仍落在网格上（连点也不会漂）。 */
    @Test
    fun `连点十次不漂移`() {
        var value = 15f
        repeat(10) { value = snapGazeHalfAngleDeg(value - GAZE_HALF_ANGLE_STEP_DEG) }
        assertEquals(10f, value, 1e-4f)
        repeat(10) { value = snapGazeHalfAngleDeg(value + GAZE_HALF_ANGLE_STEP_DEG) }
        assertEquals(15f, value, 1e-4f)
    }
}

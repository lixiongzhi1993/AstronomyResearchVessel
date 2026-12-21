package com.spacetraveler.landing

import com.spacetraveler.readout.ReadoutTexts
import com.spacetraveler.readout.buttonLabel
import com.spacetraveler.readout.statusText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 降落 / 起飞按钮语义的回归锁。
 *
 * 同一个按钮位在停靠后必须变成「起飞」，而且这是**唯一**能点亮的动作 ——
 * 如果这里写错，玩家停在 5 m 会看到按钮仍然写着"降落"且点不动（BUG 形态：按钮凭空失灵）。
 *
 * 2026-11-23 起按钮文案与状态一行由 `readout.ReadoutTexts` 按界面语言渲染，
 * 所以这里同时钉住：**判定（哪个状态）+ 两种语言各自的措辞**。
 */
class LandingReadoutTest {

    /** 中文文案（默认界面语言）。 */
    private val chinese = ReadoutTexts.Chinese

    /** 英文文案（切语言后同一判定必须仍然成立）。 */
    private val english = ReadoutTexts.English

    private fun readout(
        verdict: LandingSite.Verdict = LandingSite.Verdict.READY,
        descending: Boolean = false,
        docked: Boolean = false,
        takingOff: Boolean = false,
    ) = LandingReadout(
        verdict = verdict,
        altitudeM = 5.0,
        slopeDegrees = 6.0,
        roughnessM = 0.4,
        bodyName = "地球",
        descending = descending,
        docked = docked,
        takingOff = takingOff,
    )

    @Test
    fun `可降落时按钮是降落且可点`() {
        val readout = readout()

        assertEquals("降落", readout.buttonLabel(chinese))
        assertEquals("Land", readout.buttonLabel(english))
        assertTrue(readout.canRequest)
        assertFalse(readout.canTakeoff)
    }

    @Test
    fun `降落流程中按钮是降落中且不可点`() {
        val readout = readout(descending = true)

        assertEquals("降落中…", readout.buttonLabel(chinese))
        assertEquals("Landing…", readout.buttonLabel(english))
        assertFalse(readout.canRequest)
        assertFalse(readout.canTakeoff)
    }

    @Test
    fun `停靠后按钮变成起飞且只有起飞可点`() {
        val readout = readout(descending = true, docked = true)

        assertEquals("起飞", readout.buttonLabel(chinese))
        assertEquals("Take off", readout.buttonLabel(english))
        assertTrue(readout.canTakeoff)
        assertFalse("停靠时不能再点降落", readout.canRequest)
        assertTrue(readout.statusText(chinese).contains("已停靠"))
        assertTrue(readout.statusText(english).contains("Docked"))
    }

    @Test
    fun `起飞爬升中按钮是起飞中且不可点`() {
        val readout = readout(descending = true, takingOff = true)

        assertEquals("起飞中…", readout.buttonLabel(chinese))
        assertEquals("Taking off…", readout.buttonLabel(english))
        assertFalse(readout.canTakeoff)
        assertFalse(readout.canRequest)
        assertTrue(readout.statusText(chinese).contains("起飞中"))
        assertTrue(readout.statusText(english).contains("Taking off"))
    }

    @Test
    fun `没有地形时两个按钮都不可点`() {
        val readout = readout(verdict = LandingSite.Verdict.NO_TERRAIN)

        assertFalse(readout.canRequest)
        assertFalse(readout.canTakeoff)
        assertFalse("没有地形不画盘", readout.showsDisk)
    }

    /**
     * 三句"为什么不能降"必须各自成立，且英文不残留中文。
     *
     * 这三条是玩家唯一能读到"按钮为什么灰"的地方；缺一条就会变成"按钮失灵"。
     */
    @Test
    fun `三种不可降原因中英文都给得出理由`() {
        val tooHigh = readout(verdict = LandingSite.Verdict.TOO_HIGH)
        assertTrue(tooHigh.statusText(chinese).contains("降到"))
        assertTrue(tooHigh.statusText(english).contains("descend below"))

        val tooSteep = readout(verdict = LandingSite.Verdict.TOO_STEEP)
        assertTrue(tooSteep.statusText(chinese).contains("地面倾角"))
        assertTrue(tooSteep.statusText(english).contains("slope"))

        val tooRough = readout(verdict = LandingSite.Verdict.TOO_ROUGH)
        assertTrue(tooRough.statusText(chinese).contains("地面起伏"))
        assertTrue(tooRough.statusText(english).contains("roughness"))
    }
}

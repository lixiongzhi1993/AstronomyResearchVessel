package com.spacetraveler.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 座舱抖动模型（分级 / 包络 / 波形 / 状态机）的单测。
 *
 * 这一层是**唯一**能在 JVM 里验证抖动的地方：模拟器 Stage 的帧循环在头姿静止时
 * 只有约 1 Hz（KB C31），2 s 的抖动只落到两帧上，肉眼与截图都看不出波形。
 * 所以"幅度不超过设定值""到点归零""越靠后的字母越大"这些性质只能在这里钉死。
 */
class ShakeModelTest {

    /** 采样步长（秒）：1 ms 足以覆盖最密的分级（F 档 13.4 Hz）。 */
    private val sampleStep = 0.001f

    /** 在一段配置的整个时长里采样偏移。 */
    private fun sampleOffsets(profile: ShakeModel.Profile): List<ShakeModel.Offset> {
        val samples = ArrayList<ShakeModel.Offset>()
        var elapsed = 0f
        while (elapsed < profile.durationSeconds) {
            samples += ShakeModel.offsetAt(profile, elapsed)
            elapsed += sampleStep
        }
        return samples
    }

    @Test
    fun `幅度分级越靠后越大`() {
        val amplitudes = ShakeModel.Step.entries.map { step ->
            ShakeModel.Profile(step, ShakeModel.Step.A, 1f, 0f, 0f).peakAmplitudeDegrees
        }
        amplitudes.zipWithNext { smaller, larger ->
            assertTrue("幅度必须单调递增：$amplitudes", larger > smaller)
        }
        assertTrue("A 档应当几乎察觉不到：${amplitudes.first()}", amplitudes.first() < 0.2f)
        assertTrue("F 档应当明显剧烈：${amplitudes.last()}", amplitudes.last() > 5f)
    }

    @Test
    fun `频率分级越靠后越大`() {
        val frequencies = ShakeModel.Step.entries.map { step ->
            ShakeModel.Profile(ShakeModel.Step.A, step, 1f, 0f, 0f).frequencyHz
        }
        frequencies.zipWithNext { lower, higher ->
            assertTrue("频率必须单调递增：$frequencies", higher > lower)
        }
        assertTrue("A 档应当是低频慢摇：${frequencies.first()}", frequencies.first() < 2f)
        assertTrue("F 档应当是高频震颤：${frequencies.last()}", frequencies.last() > 10f)
    }

    @Test
    fun `启停配方是大幅低频，换挡配方是小幅高频`() {
        val stop = ShakeModel.Presets.START_STOP
        val shift = ShakeModel.Presets.TIER_SHIFT

        assertEquals("需求：引擎启停 = CA", "CA", stop.code)
        assertEquals("需求：换挡 = BD", "BD", shift.code)
        assertTrue("启停幅度必须大于换挡幅度", stop.peakAmplitudeDegrees > shift.peakAmplitudeDegrees)
        assertTrue("启停频率必须低于换挡频率", stop.frequencyHz < shift.frequencyHz)
        assertTrue("启停时长约 2 s（需求 1）", stop.durationSeconds in 1.8f..2.2f)
        assertTrue("换挡时长约 1 s（需求 2）", shift.durationSeconds in 0.9f..1.1f)
    }

    @Test
    fun `降落配方与降落音频同窗口`() {
        val landing = ShakeModel.Presets.LANDING
        // 用户 2026-12-10 第 2 条：AA 幅频，时长 = sfx_landing.ogg 实测时长
        assertEquals("需求 2026-12-10：降落用 AA 幅频", "AA", landing.code)
        assertEquals("时长必须等于 landing 素材的 6.024 s", 6.024f, landing.durationSeconds, 1e-4f)
        assertTrue("收振必须在窗口内结束", landing.releaseSeconds < landing.durationSeconds)
    }

    @Test
    fun `起飞两段配方分别对齐循环音与最大幅度点`() {
        val loop = ShakeModel.Presets.TAKEOFF_LOOP
        assertEquals("需求 2026-12-10：起飞前半段用 AA", "AA", loop.code)
        // 保持型：没有总时长，由相位边沿松开
        assertTrue("起飞前半段必须是保持型（窗口由音频给出）", loop.releaseSeconds > 0f)

        val end = ShakeModel.Presets.TAKEOFF_END
        assertEquals("需求 2026-12-10：起飞完成用 CB", "CB", end.code)
        assertEquals("时长必须等于 takeoffEnd 的 RMS 峰值时刻 1.70 s", 1.70f, end.durationSeconds, 1e-4f)
    }

    @Test
    fun `抵达贴脸结束配方是 BC 三秒`() {
        val touchdown = ShakeModel.Presets.ARRIVAL_TOUCHDOWN
        assertEquals("需求 2026-12-10：贴脸结束用 BC", "BC", touchdown.code)
        // 抵达音效 8.0 s、扑面 5.0 s ⇒ 表演结束时音频还剩 3.0 s
        assertEquals("时长必须等于音频剩余窗口 3.0 s", 3.0f, touchdown.durationSeconds, 1e-4f)
    }

    @Test
    fun `抵达刹车配方是 CB 四秒`() {
        val brake = ShakeModel.Presets.ARRIVAL_BRAKE
        assertEquals("需求（2026-11-16）：白光之后用 CB 幅频刹车", "CB", brake.code)
        assertTrue("时长为负责人给的 4 s", brake.durationSeconds in 3.9f..4.1f)
        // 比换挡更沉（幅度大、频率低）；幅度与引擎启停同级（都是 C 档），但更短促的起振
        assertTrue("幅度要大于换挡", brake.peakAmplitudeDegrees > ShakeModel.Presets.TIER_SHIFT.peakAmplitudeDegrees)
        assertTrue("频率要低于换挡", brake.frequencyHz < ShakeModel.Presets.TIER_SHIFT.frequencyHz)
    }

    @Test
    fun `偏移峰值不超过设定幅度`() {
        listOf(
            ShakeModel.Presets.START_STOP,
            ShakeModel.Presets.TIER_SHIFT,
            ShakeModel.Presets.LANDING,
            ShakeModel.Presets.TAKEOFF_END,
            ShakeModel.Presets.ARRIVAL_TOUCHDOWN,
            ShakeModel.Presets.ARRIVAL_BRAKE,
        )
            .forEach { profile ->
                val peak = profile.peakAmplitudeDegrees
                sampleOffsets(profile).forEach { offset ->
                    assertTrue(
                        "偏摆不得超过峰值 $peak°：${offset.peakDegrees()}",
                        offset.peakDegrees() <= peak + 1e-4f,
                    )
                }
            }
    }

    @Test
    fun `波形真的在摆而不是恒为零`() {
        val profile = ShakeModel.Presets.TIER_SHIFT
        val peak = sampleOffsets(profile).maxOf { it.peakDegrees() }
        assertTrue("应当至少摆到峰值的一半，实际 $peak", peak > profile.peakAmplitudeDegrees * 0.5f)
    }

    @Test
    fun `时长之外精确归零`() {
        val profile = ShakeModel.Presets.START_STOP
        assertEquals(ShakeModel.Offset.NONE, ShakeModel.offsetAt(profile, 0f))
        assertEquals(ShakeModel.Offset.NONE, ShakeModel.offsetAt(profile, -0.5f))
        assertEquals(ShakeModel.Offset.NONE, ShakeModel.offsetAt(profile, profile.durationSeconds))
        assertEquals(ShakeModel.Offset.NONE, ShakeModel.offsetAt(profile, profile.durationSeconds + 1f))
    }

    @Test
    fun `包络两端为零中间为一`() {
        val profile = ShakeModel.Presets.START_STOP
        assertEquals(0f, ShakeModel.envelopeAt(profile, 0f), 1e-6f)
        // 起振结束、收振还没开始的中间段：包络为 1
        val middleStart = profile.attackSeconds + 0.01f
        val middleEnd = profile.durationSeconds - profile.releaseSeconds - 0.01f
        assertTrue(middleEnd > middleStart)
        assertEquals(1f, ShakeModel.envelopeAt(profile, middleStart), 1e-3f)
        assertEquals(1f, ShakeModel.envelopeAt(profile, middleEnd), 1e-3f)
        assertEquals(0f, ShakeModel.envelopeAt(profile, profile.durationSeconds), 1e-6f)
    }

    @Test
    fun `同一时刻的结果确定`() {
        val profile = ShakeModel.Presets.START_STOP
        assertEquals(ShakeModel.offsetAt(profile, 0.7f), ShakeModel.offsetAt(profile, 0.7f))
    }

    @Test
    fun `状态机触发后推进，结束时自动停止`() {
        val shake = CockpitShake()
        assertFalse(shake.isActive)
        assertEquals(ShakeModel.Offset.NONE, shake.advance(1f / 60f))

        shake.trigger(ShakeModel.Presets.TIER_SHIFT)
        assertTrue(shake.isActive)
        assertEquals(ShakeModel.Presets.TIER_SHIFT, shake.activeProfile())

        var elapsed = 0f
        while (elapsed < ShakeModel.Presets.TIER_SHIFT.durationSeconds + 0.2f) {
            shake.advance(1f / 60f)
            elapsed += 1f / 60f
        }
        assertFalse("时长走完必须自动停止", shake.isActive)
        assertNull(shake.activeProfile())
        assertEquals(ShakeModel.Offset.NONE, shake.offset)
    }

    @Test
    fun `后触发的抖动覆盖前一个`() {
        val shake = CockpitShake()
        shake.trigger(ShakeModel.Presets.START_STOP)
        shake.advance(0.5f)
        shake.trigger(ShakeModel.Presets.TIER_SHIFT)
        assertEquals(ShakeModel.Presets.TIER_SHIFT, shake.activeProfile())
        // 覆盖之后计时从 0 开始：第一帧几乎还在起振段
        assertEquals(0f, shake.offset.peakDegrees(), 1e-6f)
    }

    @Test
    fun `reset 立即停止`() {
        val shake = CockpitShake()
        shake.trigger(ShakeModel.Presets.START_STOP)
        shake.advance(0.6f)
        shake.reset()
        assertFalse(shake.isActive)
        assertEquals(ShakeModel.Offset.NONE, shake.offset)
    }

    @Test
    fun `保持型抖动松开后按收振段归零`() {
        val shake = CockpitShake()
        val sustain = ShakeModel.Presets.TAKEOFF_LOOP
        shake.sustain(sustain)
        assertTrue(shake.isSustaining)
        // 保持 1 s（已过起振段）：包络为满幅，偏移不为零
        repeat(60) { shake.advance(1f / 60f) }
        assertTrue("保持段应当一直在摆", shake.offset.peakDegrees() > 0f)
        assertTrue(shake.isSustaining)

        shake.releaseSustain()
        assertFalse("松开后不再算保持", shake.isSustaining)
        // 松开后必须继续响一会儿（收振段），不能瞬间归零
        shake.advance(0.01f)
        assertTrue("松开瞬间不能硬切", shake.offset.peakDegrees() > 0f)
        // 收振段走完自动停止
        repeat(60) { shake.advance(1f / 60f) }
        assertFalse("收振段走完必须停止", shake.isActive)
        assertEquals(ShakeModel.Offset.NONE, shake.offset)
    }

    @Test
    fun `保持型抖动会被定长抖动覆盖`() {
        val shake = CockpitShake()
        shake.sustain(ShakeModel.Presets.TAKEOFF_LOOP)
        shake.advance(0.5f)
        shake.trigger(ShakeModel.Presets.TAKEOFF_END)
        assertEquals(ShakeModel.Presets.TAKEOFF_END, shake.activeProfile())
        assertNull("保持型必须被清掉", shake.activeSustain())
    }

    @Test
    fun `启停判定只在跨越阈值那一帧成立`() {
        assertTrue("从静止起步要触发", isStartStopCrossing(0.0, 5.0))
        assertTrue("从运动停住要触发", isStartStopCrossing(5.0, 0.0))
        assertFalse("一直在动不触发", isStartStopCrossing(5.0, 6.0))
        assertFalse("一直静止不触发", isStartStopCrossing(0.0, 0.0))
        assertFalse("阈值以下的低速抖动不触发", isStartStopCrossing(0.2, 0.6))
        assertTrue("后退起步也算起步", isStartStopCrossing(0.0, -5.0))
    }

    @Test
    fun `抖动是相对天球的小角度，不会盖过姿态本身`() {
        // 最大已用幅度（C 档 0.75°）必须远小于"一个明显转向"（1°/s 也要 1 s 才 1°）的量级
        assertTrue(ShakeModel.Presets.START_STOP.peakAmplitudeDegrees < 2f)
        assertTrue(abs(ShakeModel.Presets.TIER_SHIFT.peakAmplitudeDegrees) < 1f)
        assertNotNull(ShakeModel.Presets.START_STOP)
    }
}

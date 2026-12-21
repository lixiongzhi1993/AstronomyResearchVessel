package com.spacetraveler.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 状态 → 片段映射的测试（纯 JVM）。
 *
 * 这里锁的是**产品口径**：栖停必须真的停稳才收翅膀、速度决定振翅频率、
 * 片段名与资产一致。片段名一旦与 GLB 里的名字不符，运行时只会在日志里警告，
 * 画面上停在上一帧 —— 没有断言的话，这种错误要靠人眼才发现。
 */
class CompanionClipsTest {

    @Test
    fun `栖停且停稳播收翅片段`() {
        val choice = CompanionClips.forMotion(CompanionMode.PERCH, speedMps = 0f, settled = true)
        assertEquals(CompanionClip.PERCHED, choice.clip)
        assertEquals(1f, choice.rate, 1e-6f)
    }

    @Test
    fun `栖停但还在飞不播收翅片段`() {
        // 收翅膀的片段 + 身体平移 = 翅膀定住跟着飘，比不播还糟
        val choice = CompanionClips.forMotion(CompanionMode.PERCH, speedMps = 1.2f, settled = false)
        assertEquals(CompanionClip.FLIGHT, choice.clip)
    }

    @Test
    fun `待机未停稳也按速度选片段`() {
        assertEquals(
            CompanionClip.HOVER,
            CompanionClips.forMotion(CompanionMode.OFF, speedMps = 0.05f, settled = false).clip,
        )
    }

    @Test
    fun `原地悬停播振翅片段`() {
        assertEquals(
            CompanionClip.HOVER,
            CompanionClips.forMotion(CompanionMode.HOVER, speedMps = 0.1f, settled = false).clip,
        )
    }

    @Test
    fun `位移中播前飞且速率随速度增长`() {
        val slow = CompanionClips.forMotion(CompanionMode.FOLLOW, speedMps = 0.4f, settled = false)
        val fast = CompanionClips.forMotion(CompanionMode.FOLLOW, speedMps = CompanionSpec.MAX_SPEED_MPS, settled = false)
        assertEquals(CompanionClip.FLIGHT, slow.clip)
        assertEquals(CompanionClip.FLIGHT, fast.clip)
        assertTrue("慢飞速率 ${slow.rate} 应 ≥ 1", slow.rate >= 1f)
        assertTrue("满速速率 ${fast.rate} 应 > 慢飞 ${slow.rate}", fast.rate > slow.rate)
        assertTrue("速率上限 1.6 倍", fast.rate <= 1.6f + 1e-4f)
    }

    @Test
    fun `速度是 NaN 时退回悬停`() {
        // 首帧还没有速度时不能崩，也不能选到"前飞 1.0 倍"这种随机结果
        val choice = CompanionClips.forMotion(CompanionMode.LEAD, speedMps = Float.NaN, settled = false)
        assertEquals(CompanionClip.HOVER, choice.clip)
    }

    @Test
    fun `映射表只引用资产里真实存在的片段名`() {
        // 名字逐字来自 animations[].name；改资产时必须同步这里（见 CompanionClip 的类注释）
        val expected =
            setOf(
                "01_Hover_Idle_Loop",
                "02_Forward_Flight_Loop",
                "03_Perched_Idle_Loop",
                "04_Takeoff",
                "05_Landing",
                "06_Flower_Feeding",
            )
        assertEquals(expected, CompanionClip.entries.map { it.clipName }.toSet())
        assertTrue(CompanionClip.entries.all { it.designName.isNotBlank() })
    }

    @Test
    fun `按名字反查片段`() {
        assertEquals(CompanionClip.FLIGHT, CompanionClip.ofClipName("02_Forward_Flight_Loop"))
        assertEquals(null, CompanionClip.ofClipName("Fly"))
    }
}

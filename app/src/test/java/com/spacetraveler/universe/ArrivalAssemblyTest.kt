package com.spacetraveler.universe

import com.spacetraveler.warp.LegPacingPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **装配窗口状态机**的行为锁（方案 `render-target-tiers-and-leg-pacing.md` §16.10）。
 *
 * 锁十件事：
 * 1. 不在抵达表演 ⇒ `CLOSED`、不改写计划、不落日志；
 * 2. 抵达第一帧开窗一次，且**不改写计划**（分类结果就是目标）；
 * 3. 已画 = 目标时没有"换件"事件；
 * 4. 窗口内分类目标下降 ⇒ 抑制降档（计划保持旧值，只打一行）；
 * 5. 冻结线 = `2 s + max(dt, 0.1 s)`；
 * 6. 冻结后即使目标升高也恒等于锁值；
 * 7. 建件失败 ⇒ 锁为已画层级、不再升、只打一行；
 * 8. 主目标变化 ⇒ 重开一次；再换只保持，不再开第三次；
 * 9. 离开抵达 ⇒ 恰好一行"结束"、换件计数正确；
 * 10. `FREEZE_SECONDS` 与 `LegPacingPlanner` 的装配预留同值。
 */
class ArrivalAssemblyTest {

    /** 构造一帧输入；缺省值就是"正在抵达、还剩 5 s、目标球面代理、已画贴片"。 */
    private fun input(
        primaryId: String? = "nav",
        arrivalSecondsLeft: Double? = 5.0,
        deltaSeconds: Double = 0.05,
        targetTier: RenderTier? = RenderTier.PROXY,
        lastDrawnTier: RenderTier? = RenderTier.PLATE,
        entryTier: RenderTier? = RenderTier.PLATE,
        primaryBuildFailed: Boolean = false,
    ) = AssemblyInput(
        primaryId = primaryId,
        arrivalSecondsLeft = arrivalSecondsLeft,
        deltaSeconds = deltaSeconds,
        targetTier = targetTier,
        lastDrawnTier = lastDrawnTier,
        entryTier = entryTier,
        primaryBuildFailed = primaryBuildFailed,
    )

    /** ① 不在抵达表演：不改写、不落日志、保持 `CLOSED`。 */
    @Test
    fun `不在抵达表演时不干预`() {
        val assembly = ArrivalAssembly()
        val output = assembly.advance(input(arrivalSecondsLeft = null))
        assertEquals(AssemblyPhase.CLOSED, output.phase)
        assertNull("不该改写计划", output.planTier)
        assertNull("不该指向任何目标", output.planId)
        assertTrue("不该落日志：${output.logLines}", output.logLines.isEmpty())
        assertTrue("不在抵达时必须允许建件", output.allowBuild)
    }

    /** ② 抵达第一帧开窗一次，且**不改写计划**（窗口不重新分类）。 */
    @Test
    fun `抵达第一帧开窗且不改写计划`() {
        val assembly = ArrivalAssembly()
        val output = assembly.advance(input())
        assertEquals(AssemblyPhase.OPEN, output.phase)
        assertNull("开窗帧不得改写计划", output.planTier)
        assertTrue("必须有一行开窗：${output.logLines}", output.logLines.size == 1)
        assertTrue(
            "行首必须是 ASSEMBLY: 开：${output.logLines}",
            output.logLines.first().startsWith("ASSEMBLY: 开 "),
        )
        // 下一帧不得再开一次
        val next = assembly.advance(input(arrivalSecondsLeft = 4.5))
        assertTrue("窗口只开一次：${next.logLines}", next.logLines.none { it.contains("开 ") })
    }

    /** ③ 已画 = 目标：没有换件事件。 */
    @Test
    fun `已画等于目标时没有换件`() {
        val assembly = ArrivalAssembly()
        assembly.advance(input(lastDrawnTier = RenderTier.PROXY))
        val output =
            assembly.advance(input(arrivalSecondsLeft = 4.5, lastDrawnTier = RenderTier.PROXY))
        assertTrue("不该有换件行：${output.logLines}", output.logLines.isEmpty())
        assertEquals("换件计数必须为 0", 0, assembly.swapCount)
    }

    /** ④ 窗口内分类目标下降 ⇒ 抑制降档（计划保持旧值，只打一行）。 */
    @Test
    fun `窗口内抑制降档`() {
        val assembly = ArrivalAssembly()
        assembly.advance(input(targetTier = RenderTier.PROXY))
        val output =
            assembly.advance(
                input(arrivalSecondsLeft = 4.5, targetTier = RenderTier.LOW),
            )
        assertEquals("必须把计划拉回窗口内见过的最高目标", RenderTier.PROXY, output.planTier)
        assertEquals("nav", output.planId)
        assertEquals("抑制必须只打一行：${output.logLines}", 1, output.logLines.size)
        assertTrue(
            "行首必须是 ASSEMBLY: 抑制降档：${output.logLines}",
            output.logLines.first().startsWith("ASSEMBLY: 抑制降档 "),
        )
        // 同一对再次出现不得重复打
        val again =
            assembly.advance(
                input(arrivalSecondsLeft = 4.4, targetTier = RenderTier.LOW),
            )
        assertTrue("同一对不许刷日志：${again.logLines}", again.logLines.isEmpty())
        assertEquals(RenderTier.PROXY, again.planTier)
    }

    /** ⑤ 冻结线 = `2 s + max(dt, 0.1 s)`：2.5 s 仍开、2.05 s 冻结。 */
    @Test
    fun `冻结线带一帧余量`() {
        val assembly = ArrivalAssembly()
        val open = assembly.advance(input(arrivalSecondsLeft = 2.5, deltaSeconds = 0.05))
        assertEquals("2.5 s 必须还在窗口内", AssemblyPhase.OPEN, open.phase)
        val frozen = assembly.advance(input(arrivalSecondsLeft = 2.05, deltaSeconds = 0.05))
        assertEquals("2.05 s（阈值 2.1）必须冻结", AssemblyPhase.FROZEN, frozen.phase)
        assertFalse("冻结后不得再建件", frozen.allowBuild)
        assertEquals("锁值必须是上一帧已画层级", RenderTier.PLATE, frozen.planTier)
        assertTrue(
            "必须打冻结行：${frozen.logLines}",
            frozen.logLines.any { it.startsWith("ASSEMBLY: 冻结 ") },
        )
    }

    /** ⑥ 冻结后即使目标升高也恒等于锁值。 */
    @Test
    fun `冻结后目标升高也不换件`() {
        val assembly = ArrivalAssembly()
        assembly.advance(input(arrivalSecondsLeft = 2.05))
        val output =
            assembly.advance(
                input(
                    arrivalSecondsLeft = 1.0,
                    targetTier = RenderTier.WORLD,
                    lastDrawnTier = RenderTier.PLATE,
                ),
            )
        assertEquals(AssemblyPhase.FROZEN, output.phase)
        assertEquals("锁值不许跟着目标走", RenderTier.PLATE, output.planTier)
        assertFalse(output.allowBuild)
        assertTrue("冻结行每段只有一行：${output.logLines}", output.logLines.isEmpty())
    }

    /** ⑦ 建件失败 ⇒ 锁为已画层级、不再升、只打一行。 */
    @Test
    fun `建件失败锁回已画层级`() {
        val assembly = ArrivalAssembly()
        assembly.advance(input())
        val failed =
            assembly.advance(
                input(arrivalSecondsLeft = 4.5, primaryBuildFailed = true),
            )
        assertEquals("失败必须锁到已画层级", RenderTier.PLATE, failed.planTier)
        assertFalse("失败后不得继续建件", failed.allowBuild)
        assertEquals("失败只打一行：${failed.logLines}", 1, failed.logLines.size)
        assertTrue(
            "行首必须是 ASSEMBLY: 换件失败：${failed.logLines}",
            failed.logLines.first().startsWith("ASSEMBLY: 换件失败 "),
        )
        // 后续帧即使分类又给出更高目标，也不许回到"升级"路径
        val after =
            assembly.advance(
                input(
                    arrivalSecondsLeft = 4.4,
                    targetTier = RenderTier.WORLD,
                    primaryBuildFailed = true,
                ),
            )
        assertEquals("失败锁必须持续", RenderTier.PLATE, after.planTier)
        assertTrue("失败后不再刷日志：${after.logLines}", after.logLines.isEmpty())
    }

    /** ⑧ 主目标变化 ⇒ 重开一次；再换只保持，不再开第三次。 */
    @Test
    fun `主目标变化最多重开一次`() {
        val assembly = ArrivalAssembly()
        assembly.advance(input(primaryId = "a"))
        val reopened = assembly.advance(input(primaryId = "b", arrivalSecondsLeft = 4.5))
        assertEquals(AssemblyPhase.OPEN, reopened.phase)
        assertTrue(
            "必须打重开行：${reopened.logLines}",
            reopened.logLines.any { it.startsWith("ASSEMBLY: 重开 ") },
        )
        val third = assembly.advance(input(primaryId = "c", arrivalSecondsLeft = 4.4))
        assertTrue(
            "第三次换目标不得再开窗：${third.logLines}",
            third.logLines.none { it.contains("开 ") || it.contains("重开 ") },
        )
    }

    /** ⑨ 离开抵达 ⇒ 恰好一行"结束"、换件计数正确。 */
    @Test
    fun `换件计数与结束行`() {
        val assembly = ArrivalAssembly()
        assembly.advance(input(lastDrawnTier = RenderTier.PLATE))
        val swapped =
            assembly.advance(
                input(arrivalSecondsLeft = 4.5, lastDrawnTier = RenderTier.PROXY),
            )
        assertTrue(
            "必须打换件行：${swapped.logLines}",
            swapped.logLines.any { it.startsWith("ASSEMBLY: 换件 ") },
        )
        assertEquals(1, assembly.swapCount)
        val closed = assembly.advance(input(arrivalSecondsLeft = null))
        assertEquals(AssemblyPhase.CLOSED, closed.phase)
        assertEquals("结束只打一行：${closed.logLines}", 1, closed.logLines.size)
        assertTrue(
            "结束行必须带换件计数与达成：${closed.logLines}",
            closed.logLines.first().startsWith("ASSEMBLY: 结束 ") &&
                closed.logLines.first().contains("换件=1") &&
                closed.logLines.first().contains("达成=是"),
        )
        val again = assembly.advance(input(arrivalSecondsLeft = null))
        assertTrue("关闭之后不得再落日志：${again.logLines}", again.logLines.isEmpty())
    }

    /** ⑩ 冻结线常量必须与 `LegPacingPlanner` 的装配预留同值（两处不许漂移）。 */
    @Test
    fun `冻结线常量与航段节奏同值`() {
        assertEquals(
            "装配窗口冻结线与 LegPacingPlanner 必须同值",
            LegPacingPlanner.ARRIVAL_ASSEMBLY_RESERVE_SECONDS,
            ArrivalAssembly.FREEZE_SECONDS,
            0.0,
        )
    }
}

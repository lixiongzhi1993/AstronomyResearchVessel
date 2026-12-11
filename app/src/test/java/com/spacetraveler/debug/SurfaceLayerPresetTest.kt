package com.spacetraveler.debug

import com.spacetraveler.debug.command.DebugCommand.SurfaceWorldLayer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「地表图层出舱预设」的 JVM 锁（`DebugSwitches.surfaceLayerPreset*`）。
 *
 * ## 为什么需要这把锁
 *
 * 这条预设是 [BUG-0344](../../../../../../../../docs/bugs/BUG-0344-egress-gpu-no-retire.md)
 * 逐层 A/B 的唯一可行入口：崩溃发生在地表 Stage **就绪之前**，出舱后再关层来不及。
 * 而它的语义完全靠缺省值撑住 —— 「没设过 = 可见」这条一旦被改成"没设过 = 隐藏"，
 * 产品出舱会少掉四个图层，且没有任何异常、没有日志，只看画面才看得出来。
 *
 * 所以这里锁三件事：
 * 1. 没设过的层读出来必须是 `true`（缺省可见）；
 * 2. 写进去的值必须原样读回；
 * 3. 读数只列**被改过**的层（回执要能直接看出这次 A/B 动了什么）。
 *
 * 测试结束会把动过的层复原，避免同一个 JVM 里其它用例拿到带预设的状态。
 */
class SurfaceLayerPresetTest {

    /** 本用例动过的层，`@After` 里按"恢复成默认"处理（重新写 true）。 */
    private val touched = mutableListOf<SurfaceWorldLayer>()

    @After
    fun restoreDefaults() {
        touched.forEach { DebugSwitches.setSurfaceLayerPreset(it, true) }
    }

    @Test
    fun `没设过的层默认可见`() {
        // CLOUD 是本轮 A/B 最常被关的一层，也是"云穹顶首次建件"那条嫌疑路径的入口。
        assertTrue(
            "缺省必须是可见：改成隐藏会让产品出舱少一层云，且没有任何异常可查",
            DebugSwitches.surfaceLayerPresetOf(SurfaceWorldLayer.CLOUD),
        )
    }

    @Test
    fun `写入的开关能原样读回`() {
        touched += SurfaceWorldLayer.SKY_DOME
        DebugSwitches.setSurfaceLayerPreset(SurfaceWorldLayer.SKY_DOME, false)
        assertFalse(
            "关掉天空穹顶后必须读回 false（BUG-0344 的 A/B 靠这一条）",
            DebugSwitches.surfaceLayerPresetOf(SurfaceWorldLayer.SKY_DOME),
        )
        DebugSwitches.setSurfaceLayerPreset(SurfaceWorldLayer.SKY_DOME, true)
        assertTrue(
            "重新打开后必须读回 true",
            DebugSwitches.surfaceLayerPresetOf(SurfaceWorldLayer.SKY_DOME),
        )
    }

    @Test
    fun `读数只列被改过的层`() {
        touched += SurfaceWorldLayer.SHIP
        DebugSwitches.setSurfaceLayerPreset(SurfaceWorldLayer.SHIP, false)
        val line = DebugSwitches.describeSurfaceLayerPreset()
        assertTrue("读数里必须出现 ship=off，实际：$line", line.contains("ship=off"))
        assertEquals(
            "读数不该顺带列出没改过的层（否则每次 A/B 都要读八个 =true）：$line",
            false,
            line.contains("terrain="),
        )
    }
}

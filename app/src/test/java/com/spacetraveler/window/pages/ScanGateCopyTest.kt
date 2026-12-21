package com.spacetraveler.window.pages

import com.spacetraveler.room.RoomScanPhase
import com.spacetraveler.room.RoomScanStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 房间扫描过渡页的文案与出口（缺口 #3 的第二条验收判据）：
 *
 * 失败态必须给出「重新扫描 + 使用演示房间」两个出口，扫描中与就绪不给出口。
 * 这些是纯数据，放 JVM 测而不是截图测，避免"画面看起来有按钮但点不动"。
 */
class ScanGateCopyTest {

    /** 构造一个只有相位与理由的扫描状态（过渡页只读这两个字段 + detail）。 */
    private fun status(phase: RoomScanPhase, detail: String = "") =
        RoomScanStatus(phase = phase, wallCount = 0, source = "test://", detail = detail)

    @Test
    fun `扫描中不给出口`() {
        val copy = scanGateCopy(status(RoomScanPhase.SCANNING))
        assertEquals("正在扫描房间…", copy.title)
        assertTrue("扫描态不该有按钮，扫描自带超时", copy.actions.isEmpty())
    }

    @Test
    fun `无墙态给重扫与演示房间两个出口`() {
        val copy = scanGateCopy(status(RoomScanPhase.NO_WALL, "扫描完成，但没有墙能装下舷窗"))
        assertEquals("没有找到可用的墙面", copy.title)
        assertEquals(
            listOf(ScanGateAction.RETRY_SCAN, ScanGateAction.USE_DEMO_ROOM),
            copy.actions,
        )
    }

    @Test
    fun `无权限态给重扫与演示房间两个出口`() {
        val copy = scanGateCopy(status(RoomScanPhase.NO_PERMISSION, "空间数据权限未授予"))
        assertEquals("缺少空间数据权限", copy.title)
        assertEquals(
            listOf(ScanGateAction.RETRY_SCAN, ScanGateAction.USE_DEMO_ROOM),
            copy.actions,
        )
    }

    @Test
    fun `失败态的子标题带上具体理由`() {
        val copy = scanGateCopy(status(RoomScanPhase.NO_WALL, "所有墙都低于 0.4 m"))
        assertTrue("理由要传给玩家，否则分不清是没扫到还是墙太小", copy.subtitle.contains("所有墙都低于 0.4 m"))
    }

    @Test
    fun `理由为空时子标题有兜底文案`() {
        val copy = scanGateCopy(status(RoomScanPhase.NO_PERMISSION))
        assertTrue(copy.subtitle.contains("权限"))
        assertTrue("没有理由也不能出现空白说明", copy.subtitle.isNotBlank())
    }

    @Test
    fun `就绪态不给出口`() {
        val copy = scanGateCopy(status(RoomScanPhase.READY))
        assertEquals("房间已就绪", copy.title)
        assertTrue("就绪时重扫会打断已建的编辑器", copy.actions.isEmpty())
    }

    @Test
    fun `出口顺序固定为重新扫描在前`() {
        listOf(RoomScanPhase.NO_WALL, RoomScanPhase.NO_PERMISSION).forEach { phase ->
            assertEquals(
                "重扫是首选动作，必须排在演示房间前面（$phase）",
                ScanGateAction.RETRY_SCAN,
                scanGateCopy(status(phase)).actions.first(),
            )
        }
    }
}

package com.spacetraveler.room

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 房间扫描四态的判定（缺口 #3）。
 *
 * 判据是"什么输入落到哪个态"，因为四态直接决定平板显示什么文案、给不给重试按钮：
 * 判错的后果是玩家看到一个**没有出口**的界面（旧实现就是永久「正在扫描房间…」）。
 *
 * 全部纯数据，不碰 SDK。
 */
class RoomScanStatusTest {
    @Test
    fun `只有等待原房间基准时才延后恢复存档窗`() {
        assertTrue(RoomScan("none://reference-unavailable", emptyList()).waitingForReference)
        assertFalse(RoomScan("none://unavailable", emptyList()).waitingForReference)
        assertFalse(RoomScan("none://timeout", emptyList()).waitingForReference)
        assertFalse(RoomScan("sense://mesh-tracking", emptyList()).waitingForReference)
    }


    /** 一面能装下 1.2 × 0.8 m 窗的墙（3 m 高、6 m 宽，玩家正前方 3 m）。 */
    private fun hostableWall(): WallPlane =
        WallPlane(
            center = Vec3(0f, 1.3f, -3f),
            normal = Vec3(0f, 0f, 1f),
            halfWidth = 3f,
            halfHeight = 1.3f,
        )

    @Test
    fun `scan with walls is ready and reports the wall count`() {
        val status = RoomScanStatus.of(RoomScan(source = "mesh://test", walls = listOf(hostableWall())))

        assertEquals(RoomScanPhase.READY, status.phase)
        assertTrue(status.isReady)
        assertEquals(1, status.wallCount)
        // 就绪态不需要恢复出口：问题已经解决，给按钮只会让人多点一次
        assertFalse(status.offersRecovery)
        assertEquals("", status.detail)
    }

    @Test
    fun `scan without walls ends in no-wall instead of staying in scanning`() {
        val status = RoomScanStatus.of(RoomScan(source = "none://no-wall", walls = emptyList()))

        assertEquals(RoomScanPhase.NO_WALL, status.phase)
        assertFalse(status.isReady)
        assertTrue(status.offersRecovery)
        assertEquals(0, status.wallCount)
        assertTrue("必须写清为什么没墙，实际「${status.detail}」", status.detail.isNotEmpty())
    }

    @Test
    fun `denied permission is its own phase and never looks like no-wall`() {
        val status = RoomScanStatus.denied("空间数据权限未授予")

        assertEquals(RoomScanPhase.NO_PERMISSION, status.phase)
        assertTrue(status.offersRecovery)
        // 与旧实现的来源字符串保持一致：日志里能接着按同一个词检索
        assertEquals(RoomScanStatus.DENIED_SOURCE, status.source)
        assertTrue(status.detail.contains("权限"))
    }

    @Test
    fun `scanning phase offers no recovery buttons`() {
        assertFalse(RoomScanStatus.SCANNING.isReady)
        assertFalse(RoomScanStatus.SCANNING.offersRecovery)
        assertEquals(0, RoomScanStatus.SCANNING.wallCount)
    }

    @Test
    fun `walls that cannot host a window are reported as no-wall with the size in the reason`() {
        // 半高 0.5 m：顶到 1.0 m，装不下"窗台 0.95 + 窗高 0.8"
        val lowWall =
            WallPlane(
                center = Vec3(0f, 0.5f, -2f),
                normal = Vec3(0f, 0f, 1f),
                halfWidth = 3f,
                halfHeight = 0.5f,
            )
        val scan = RoomScan(source = "mesh://test", walls = listOf(lowWall))

        val status = RoomScanStatus.noHostableWall(scan, windowWidthM = 1.2f, windowHeightM = 0.8f)

        assertEquals(RoomScanPhase.NO_WALL, status.phase)
        assertEquals(1, status.wallCount)
        // "有 1 面墙"和"一面墙都没有"的修法不同，理由里必须带上尺寸与墙数
        assertTrue(status.detail.contains("1.2"))
        assertTrue(status.detail.contains("0.8"))
        assertTrue(status.detail.contains("1 面墙"))
    }

    @Test
    fun `denied outcome carries no geometry`() {
        val outcome = RoomScanOutcome.denied("空间数据权限未授予")

        assertEquals(RoomScanPhase.NO_PERMISSION, outcome.status.phase)
        assertNull(outcome.scan)
    }

    @Test
    fun `no-wall outcome keeps the geometry for readouts but is not ready`() {
        val scan = RoomScan(source = "mesh://no-wall", walls = emptyList())
        val outcome = RoomScanOutcome.noWall(scan)

        assertEquals(RoomScanPhase.NO_WALL, outcome.status.phase)
        assertEquals(scan, outcome.scan)
        assertFalse(outcome.status.isReady)
    }

    @Test
    fun `readout prints phase wall count source and reason`() {
        val line = RoomScanStatus.noWall(RoomScan(source = "mesh://x", walls = emptyList()), "没有墙").readout()

        assertTrue(line.contains("相位=NO_WALL"))
        assertTrue(line.contains("墙=0"))
        assertTrue(line.contains("来源=mesh://x"))
        assertTrue(line.contains("理由=没有墙"))
    }
}

package com.spacetraveler.flight

import com.spacetraveler.drive.ThrottleLever
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.math.UniversalPosition
import com.spacetraveler.warp.WarpLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 团外深空的坐标状态（BUG-0198）。
 *
 * 锁的是"会话里有没有一份可读的全局位置"，以及它与层级 / 读档的关系：
 * - 越界带锚点 ⇒ 能给出坐标；不带锚点 ⇒ 维持旧行为（`null`，存档照旧跳过）；
 * - 层级回到星系内 ⇒ 让位给星图口径（`null`），不允许两份答案并存；
 * - 读档装回锚点 ⇒ 位移从 0 起算。
 */
class FlightSessionIntergalacticVoidTest {

    /** 越界前的星图位置（太阳系量级）。 */
    private val anchor = UniversalPosition(26_582.0, 0.0, 0.0)

    private fun sessionWith(galaxyId: String?) =
        FlightSession(
            // 不带 clusterId：越界后三级全空 = 团外深空（有 clusterId 的越界只会掉到团内虚空）
            initialLocation = WarpLocation(galaxyId = galaxyId),
        )

    @Test
    fun `越界清空航段与全停同帧时不残留跃迁档或损坏返航锚点`() {
        for (crossFirst in listOf(true, false)) {
            val session = sessionWith("galaxy:test")
            session.setTier(ThrottleTier.JUMP_STELLAR)
            if (crossFirst) assertTrue(session.crossGalaxyBoundary(anchor))
            session.press(FlightOperation.STOP)
            if (!crossFirst) assertTrue(session.crossGalaxyBoundary(anchor))
            repeat(4) { session.advanceBy(1f / 60f) }
            assertEquals(ThrottleTier.SUBLIGHT, session.tier())
            assertEquals(ThrottleLever.ZERO_SPEED_POSITION, session.throttleLever(), 0f)
            assertEquals(0.0, session.state.value.velocity.forwardKmPerSecond, 0.0)
            assertEquals(anchor, session.intergalacticPositionLy())
        }
    }

    @Test
    fun `越界带锚点时能给出全局坐标`() {
        val session = sessionWith("galaxy:test")
        assertTrue(session.crossGalaxyBoundary(anchor))
        assertTrue("层级为空且有锚点 = 团外深空", session.isInIntergalacticVoid)
        assertEquals("刚越界时位置就是锚点", anchor, session.intergalacticPositionLy())
    }

    @Test
    fun `越界不带锚点时维持旧行为`() {
        val session = sessionWith("galaxy:test")
        assertTrue(session.crossGalaxyBoundary(null))
        assertFalse("没有锚点就不算团外深空坐标态", session.isInIntergalacticVoid)
        assertNull("宁可返回 null 让存档跳过，也不许编一个原点", session.intergalacticPositionLy())
    }

    @Test
    fun `锚点落在原点时不装`() {
        // 母星系的星图坐标就是原点：组合根若没补盘外半径，候选锚点是 (0,0,0)。
        // 装进去 = 写一份读档必被判成坏数据的存档（|r| < 1 ly），重启回默认开局。
        val session = sessionWith("galaxy:test")
        assertTrue(session.crossGalaxyBoundary(UniversalPosition.ORIGIN))
        assertFalse("原点是银心，不是团外深空", session.isInIntergalacticVoid)
        assertNull("没有可用锚点就让存档跳过", session.intergalacticPositionLy())
    }

    @Test
    fun `锚点非有限时不装`() {
        val session = sessionWith("galaxy:test")
        session.crossGalaxyBoundary(UniversalPosition(Double.NaN, 0.0, 0.0))
        assertFalse("NaN 写进存档会让读档判坏数据", session.isInIntergalacticVoid)
    }

    @Test
    fun `团内虚空不是团外深空`() {
        // 团内虚空保留 clusterId：星图能解析，不该走越界锚点那条路
        val inCluster = FlightSession(
            initialLocation = WarpLocation(clusterId = "cluster:test", galaxyId = "galaxy:test"),
        )
        assertTrue("越界成功（掉的是星系这一级）", inCluster.crossGalaxyBoundary(anchor))
        assertEquals("cluster:test", inCluster.location.clusterId)
        assertFalse("还有 clusterId = 团内虚空", inCluster.isInIntergalacticVoid)
        assertNull(
            "团内虚空的位置由星图给出，不许并存一份锚点坐标",
            inCluster.intergalacticPositionLy(),
        )
    }

    @Test
    fun `回到星系内就让位给星图口径`() {
        val session = sessionWith("galaxy:test")
        session.crossGalaxyBoundary(anchor)
        assertNotNull(session.intergalacticPositionLy())
        session.forceLocationForDebug(
            WarpLocation(galaxyId = "galaxy:home", systemId = "Sol"),
        )
        assertNull(
            "星系内位置由 shipChartPositionOf 给出，两份答案并存会让'我在哪'分叉",
            session.intergalacticPositionLy(),
        )
    }

    @Test
    fun `读档装回锚点后立刻可读`() {
        val session = FlightSession(initialLocation = WarpLocation())
        val saved = UniversalPosition(-900_000.0, 12_000.0, 3_000.0)
        session.restoreIntergalacticAnchor(saved)
        assertTrue(session.isInIntergalacticVoid)
        assertEquals(saved, session.intergalacticPositionLy())
    }

    @Test
    fun `重复越界是幂等空操作`() {
        val session = sessionWith("galaxy:test")
        assertTrue(session.crossGalaxyBoundary(anchor))
        assertFalse("层级已经为空，再越一次无事可做", session.crossGalaxyBoundary(anchor))
        assertEquals("空操作不许把锚点改掉", anchor, session.intergalacticPositionLy())
    }
}

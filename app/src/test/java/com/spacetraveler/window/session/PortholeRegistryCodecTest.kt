package com.spacetraveler.window.session

import com.spacetraveler.window.model.FrameColor
import com.spacetraveler.window.model.FrameThickness
import com.spacetraveler.window.model.HostPlane
import com.spacetraveler.window.model.PlaneId
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.model.PortholeStyle
import com.spacetraveler.window.shape.EllipseShape
import com.spacetraveler.window.shape.HullShape
import com.spacetraveler.window.shape.Point2
import com.spacetraveler.window.shape.RegularPolygonShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 舷窗布置编解码（缺口 #1 的"失败回默认"那一半）。
 *
 * 这一层的每条用例都对应一种"真实会发生的坏输入"：版本升级、写一半被杀进程、
 * 手改出 NaN、id 撞号。判据统一是 **整份拒绝**（返回 `null`），而不是"尽量恢复"。
 */
class PortholeRegistryCodecTest {

    private val frontWall = HostPlane(PlaneId(1001L), halfWidthM = 2.4f, halfHeightM = 1.3f)
    private val backWall = HostPlane(PlaneId(2002L), halfWidthM = 2.0f, halfHeightM = 1.2f)

    @Test
    fun `a mixed layout round trips through encode and decode`() {
        val real =
            PortholeRecord(
                id = 1L,
                state = PortholeState.REAL,
                shapes = emptyList(),
                outline = squareOutline(0.6f),
                style = PortholeStyle(FrameThickness.THICK, FrameColor.WHITE, com.spacetraveler.window.model.FrameProfile.TRIANGLE),
                host = frontWall,
                anchor = Point2(0f, 0f),
            )
        val editing =
            PortholeRecord(
                id = 2L,
                state = PortholeState.EDITING,
                shapes =
                    listOf(
                        RegularPolygonShape(sideCount = 6, center = Point2(0.1f, -0.2f), circumradiusM = 0.26f),
                        EllipseShape.circle(Point2(0.3f, -0.2f), radiusM = 0.12f),
                    ),
                outline = emptyList(),
                style = PortholeStyle(FrameThickness.THIN, FrameColor.RED),
                host = null,
                anchor = Point2(0.2f, -0.2f),
            )
        val confirmed =
            PortholeRecord(
                id = 3L,
                state = PortholeState.CONFIRMED,
                shapes = listOf(HullShape(squareOutline(0.4f))),
                outline = emptyList(),
                style = PortholeStyle(FrameThickness.MEDIUM, FrameColor.BLUE),
                host = backWall,
                anchor = Point2(0f, 0f),
            )

        val text = PortholeRegistryCodec.encode(listOf(real, editing, confirmed), nextId = 9L)
        val decoded = PortholeRegistryCodec.decode(text)

        assertEquals(listOf(real, editing, confirmed), decoded?.records)
        assertEquals(9L, decoded?.nextId)
    }

    @Test
    fun `encode raises nextId above the largest stored id`() {
        val record = realRecord(id = 5L, host = frontWall)
        val text = PortholeRegistryCodec.encode(listOf(record), nextId = 2L)
        assertEquals(6L, PortholeRegistryCodec.decode(text)?.nextId)
    }

    @Test
    fun `an unknown future version is rejected instead of partially restored`() {
        val text = PortholeRegistryCodec.encode(listOf(realRecord(1L, frontWall)), 2L)
            .replaceFirst("v=${PortholeRegistryCodec.VERSION}", "v=${PortholeRegistryCodec.VERSION + 1}")
        assertNull(PortholeRegistryCodec.decode(text))
    }

    @Test
    fun `an auto installed window survives encode and decode`() {
        // v2 起记录里多一行 `auto=1`：它是"程序自动铺的窗"的唯一证据，
        // 恢复时"放不进当前墙就重铺"只允许作用在它上面（玩家画的窗不许被改写）。
        val auto = realRecord(1L, frontWall).copy(autoInstalled = true)
        val text = PortholeRegistryCodec.encode(listOf(auto), 2L)
        val decoded = PortholeRegistryCodec.decode(text)
        assertEquals(listOf(auto), decoded?.records)
        assertEquals(PortholeRegistryCodec.VERSION, decoded?.version)
    }

    @Test
    fun `a v1 snapshot still decodes and its windows count as player made`() {
        // 2026-12-10 之前落的盘没有 `auto=` 行：必须照常可读，且一律当作玩家画的窗，
        // 否则升级一次就会把玩家自己画的窗当默认窗删掉。
        val v1 =
            """
            v=1
            next=2
            w=1;REAL;MEDIUM;BLACK;0.0;0.0
            out=4;-0.5;-0.5;0.5;-0.5;0.5;0.5;-0.5;0.5
            end
            """.trimIndent() + "\n"
        val decoded = PortholeRegistryCodec.decode(v1)
        assertEquals(1, decoded?.records?.size)
        assertEquals("v1 记录必须读成玩家画的窗", false, decoded?.records?.single()?.autoInstalled)
        assertEquals("调用方靠它决定是否走 v1 的几何兜底", 1, decoded?.version)
    }

    @Test
    fun `an auto marker inside a v1 snapshot is rejected`() {
        // v1 里出现 `auto=` 说明文件被改坏（或新版本写进了旧版本头），整份拒绝
        val text =
            """
            v=1
            next=2
            w=1;REAL;MEDIUM;BLACK;0.0;0.0
            auto=1
            out=4;-0.5;-0.5;0.5;-0.5;0.5;0.5;-0.5;0.5
            end
            """.trimIndent() + "\n"
        assertNull(PortholeRegistryCodec.decode(text))
    }

    @Test
    fun `a snapshot truncated before end is rejected`() {
        val full = PortholeRegistryCodec.encode(listOf(realRecord(1L, frontWall)), 2L)
        val truncated = full.substringBeforeLast("end")
        assertNull(PortholeRegistryCodec.decode(truncated))
    }

    @Test
    fun `a non finite coordinate rejects the whole snapshot`() {
        val text = PortholeRegistryCodec.encode(listOf(realRecord(1L, frontWall)), 2L)
        // `anchor` 的第一个分量换成 NaN：NaN 会让之后的每次比较都变成 false
        val corrupted = text.lines().joinToString("\n") { line ->
            if (line.startsWith("w=1;")) line.replaceFirst(";0.0;", ";NaN;") else line
        }
        assertNull(PortholeRegistryCodec.decode(corrupted))
    }

    @Test
    fun `duplicate ids reject the whole snapshot`() {
        val one = PortholeRegistryCodec.encode(listOf(realRecord(1L, frontWall)), 2L)
        val recordBlock = one.substringAfter("next=2\n").trimEnd('\n')
        val text = "v=1\nnext=2\n$recordBlock\n$recordBlock\n"
        assertNull(PortholeRegistryCodec.decode(text))
    }

    @Test
    fun `nextId not greater than the largest id is rejected`() {
        val text = PortholeRegistryCodec.encode(listOf(realRecord(4L, frontWall)), 5L)
            .replace("next=5", "next=4")
        assertNull(PortholeRegistryCodec.decode(text))
    }

    @Test
    fun `an unknown key rejects rather than silently degrading`() {
        val text = PortholeRegistryCodec.encode(listOf(realRecord(1L, frontWall)), 2L)
            .replace("end\n", "hos=oops\nend\n")
        assertNull(PortholeRegistryCodec.decode(text))
    }

    @Test
    fun `a real window without outline is rejected`() {
        val text =
            PortholeRegistryCodec.encode(listOf(realRecord(1L, frontWall)), 2L)
                .lines()
                .filterNot { it.startsWith("out=") }
                .joinToString("\n")
        assertNull(PortholeRegistryCodec.decode(text))
    }

    @Test
    fun `restore keeps matching planes but refreshes their extents`() {
        val stored = realRecord(1L, frontWall)
        val rescanned = frontWall.copy(halfWidthM = 2.0f)

        val reconciled = PortholeRegistryCodec.reconcileHosts(listOf(stored), listOf(rescanned))

        assertEquals(rescanned, reconciled.single().host)
    }

    @Test
    fun `restore detaches a window whose plane no longer exists`() {
        val stored = realRecord(1L, frontWall)
        val reconciled = PortholeRegistryCodec.reconcileHosts(listOf(stored), listOf(backWall))
        assertNull(reconciled.single().host)
    }

    @Test
    fun `restore detaches a window whose centroid left the wall`() {
        val stored = realRecord(1L, frontWall).copy(anchor = Point2(5f, 0f))
        val reconciled = PortholeRegistryCodec.reconcileHosts(listOf(stored), listOf(frontWall))
        assertNull(reconciled.single().host)
    }

    @Test
    fun `restore tolerates a centroid just outside the wall by scan noise`() {
        // 房间扫描每次有几厘米抖动：重心在墙边外 2 cm 时不该被莫名判成脱离
        val stored = realRecord(1L, frontWall).copy(anchor = Point2(2.42f, 0f))
        val reconciled = PortholeRegistryCodec.reconcileHosts(listOf(stored), listOf(frontWall))
        assertEquals(frontWall, reconciled.single().host)
    }

    @Test
    fun `wall cycling wraps and starts from the first wall when detached`() {
        val walls =
            listOf(
                PortholeWallOption(frontWall, "前墙"),
                PortholeWallOption(backWall, "后墙"),
            )
        assertEquals("后墙", nextWallOption(walls, frontWall.planeId)?.label)
        assertEquals("前墙", nextWallOption(walls, backWall.planeId)?.label)
        assertEquals("前墙", nextWallOption(walls, currentPlane = null)?.label)
        assertNull(nextWallOption(emptyList(), frontWall.planeId))
    }

    @Test
    fun `clamping keeps the target anchor inside the wall with a margin`() {
        val clamped = clampIntoWall(Point2(9f, -9f), frontWall, marginM = 0.05f)
        assertEquals(2.35f, clamped.x, 1e-4f)
        assertEquals(-1.25f, clamped.y, 1e-4f)
        // 墙面比两倍边距还窄时夹到中心，而不是给出反区间
        val tiny = HostPlane(PlaneId(3L), halfWidthM = 0.02f, halfHeightM = 0.02f)
        assertEquals(Point2(0f, 0f), clampIntoWall(Point2(1f, 1f), tiny, marginM = 0.05f))
    }

    @Test
    fun `an empty snapshot still decodes`() {
        val decoded = PortholeRegistryCodec.decode(PortholeRegistryCodec.encode(emptyList(), 1L))
        assertEquals(emptyList<PortholeRecord>(), decoded?.records)
        assertEquals(1L, decoded?.nextId)
    }

    @Test
    fun `garbage text is rejected`() {
        assertNull(PortholeRegistryCodec.decode(""))
        assertNull(PortholeRegistryCodec.decode("not a snapshot"))
        assertNull(PortholeRegistryCodec.decode("v=1\nnext="))
        assertNull(PortholeRegistryCodec.decode("v=1\nnext=2\nfoo=bar\n"))
        // 合法的空布置仍然可读：它表示"玩家把窗删光了"，不是坏文件
        assertEquals(0, PortholeRegistryCodec.decode("v=1\nnext=2\n")?.records?.size)
    }

    /** 一扇真实窗：方轮廓 + 指定墙。 */
    private fun realRecord(id: Long, host: HostPlane?): PortholeRecord =
        PortholeRecord(
            id = id,
            state = PortholeState.REAL,
            shapes = emptyList(),
            outline = squareOutline(0.5f),
            style = PortholeStyle(),
            host = host,
            anchor = Point2(0f, 0f),
        )

    /** 逆时针方轮廓（边长 = 2 × [half]）。 */
    private fun squareOutline(half: Float): List<Point2> =
        listOf(
            Point2(-half, -half),
            Point2(half, -half),
            Point2(half, half),
            Point2(-half, half),
        )
}

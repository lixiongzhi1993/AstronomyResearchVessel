package com.spacetraveler.window.render

import com.spacetraveler.math.Vec3
import com.spacetraveler.window.model.HostPlane
import com.spacetraveler.window.model.PlaneId
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.model.PortholeStyle
import com.spacetraveler.window.shape.Point2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「恢复存档时，画在前墙上的离墙窗要重新吸附回前墙」的纯函数契约（零 SDK）。
 *
 * 背景（2026-12-05 用户）：大舷窗看不到窗外星空。查下来是 `host == null` 的悬浮窗：
 * `reconcileHosts` 只按 `planeId` 对齐，房间重扫后 id 变了就判悬浮，而**悬浮会被落盘**，
 * 之后每次启动都恢复成悬浮 ⇒ 渲染侧 `DETACHED_GLASS`（`Portal=未挂`），窗里只有玻璃。
 *
 * 口径：离墙窗本来就画在前墙上（`frameOfPorthole` 的默认面），所以只要轮廓确实落在
 * 这面前墙的矩形里，就把它吸附回去 —— 位置不变，只是恢复星空与挖孔。
 */
class PortholeRestoreAttachmentTest {

    /** 一面朝 `+Z` 的前墙：原点 `(0, 1.7, −3)`、宽 6 m、高 3 m（半尺寸 3 × 1.5）。 */
    private val frontFrame =
        PlaneFrame(
            originM = Vec3(0f, 1.7f, -3f),
            rightAxis = Vec3.RIGHT,
            upAxis = Vec3.UP,
            normalAxis = Vec3(0f, 0f, 1f),
            halfWidthM = 3f,
            halfHeightM = 1.5f,
        )

    private val frontPlaneId = PlaneId(777L)

    private val frontSurface =
        HostSurface(
            kind = SurfaceKind.FRONT,
            frame = frontFrame,
            hostPlane = HostPlane(planeId = frontPlaneId, halfWidthM = 3f, halfHeightM = 1.5f),
        )

    /** 铺满整面墙的整墙窗（与现场存档同形：4 点轮廓、重心略偏左）。 */
    private fun wallWidePorthole(
        id: Long = 1L,
        host: HostPlane? = null,
    ): PortholeRecord {
        val outline =
            listOf(
                Point2(-2.90f, -1.48f),
                Point2(0.96f, -1.48f),
                Point2(2.90f, 1.48f),
                Point2(-2.90f, 1.48f),
            )
        return PortholeRecord(
            id = id,
            state = PortholeState.REAL,
            shapes = emptyList(),
            outline = outline,
            style = PortholeStyle(),
            host = host,
            anchor = Point2(-0.452f, 0.099f),
        )
    }

    /** 真悬浮窗（存档里没有 `host` 行）的恢复：before 与 reconciled 是同一条记录。 */
    private fun repairFloating(
        record: PortholeRecord,
        surface: HostSurface = frontSurface,
    ): List<PortholeRecord> =
        attachFloatingToFrontWall(listOf(record), listOf(record), surface)

    @Test
    fun `轮廓落在前墙内的悬浮整墙窗被重新吸附`() {
        val floating = wallWidePorthole()
        val repaired = repairFloating(floating)

        assertEquals("必须吸附回前墙", frontPlaneId, repaired.single().host?.planeId)
        assertEquals(
            "吸附不能改变窗的位置（重心 / 轮廓原样保留）",
            floating.anchor,
            repaired.single().anchor,
        )
        assertEquals(floating.outline, repaired.single().outline)
    }

    @Test
    fun `吸附后渲染落面就是那面前墙 不再退回默认面`() {
        // 这条钉的是因果链：host 非空 ⇒ frameOfPorthole 走 framesByPlane ⇒ 挂 Portal（出现星空）。
        val repaired = repairFloating(wallWidePorthole()).single()
        val fallbackFrame = frontFrame
        val farFrame = frontFrame.copy(originM = Vec3(0f, 1.7f, -9f))
        val chosen =
            frameOfPorthole(
                record = repaired,
                framesByPlane = mapOf(frontPlaneId to farFrame),
                detachedFrames = emptyMap(),
                defaultFrame = fallbackFrame,
            )
        assertSame("有宿主的窗必须按宿主平面落面", farFrame, chosen)
    }

    @Test
    fun `轮廓出墙的窗保持悬浮`() {
        val outside = wallWidePorthole().copy(outline = listOf(Point2(3.9f, 0f), Point2(4.5f, 0f), Point2(4.5f, 1f)))
        val repaired = repairFloating(outside)
        assertNull("被推出墙外的窗不能吸回来（玩家布置不能自己跑）", repaired.single().host)
    }

    @Test
    fun `只有重心在墙内但轮廓出墙的窗也保持悬浮`() {
        val overhang =
            wallWidePorthole().copy(
                anchor = Point2(0f, 0f),
                outline = listOf(Point2(-1f, -1f), Point2(1f, -1f), Point2(1f, 2.2f), Point2(-1f, 2.2f)),
            )
        assertNull(repairFloating(overhang).single().host)
    }

    @Test
    fun `贴边 5 cm 内的整墙窗仍算落在墙里`() {
        // 房间重扫会让墙面尺寸有厘米级变化；整墙窗本来就是贴着墙边生成的。
        val flush = wallWidePorthole().copy(outline = listOf(Point2(-3.03f, -1.5f), Point2(3.03f, 1.5f)))
        assertEquals(
            frontPlaneId,
            repairFloating(flush).single().host?.planeId,
        )
    }

    @Test
    fun `前墙层高从 3_40 漂到 3_21 時 顶边超出 7_5 cm 的整墙窗仍吸附`() {
        // 第三次复现（2026-12-06，模拟器）：默认大舷窗是房间真实窗洞描出来的，
        // 轮廓顶边 1.680 m；本次扫描前墙只有 3.21 m 高（半高 1.605 m）⇒ 超出 7.5 cm。
        // 旧判据沿用 5 cm 尺寸容差，判成出墙 ⇒ 永久悬浮 ⇒ Portal 不挂（窗里只有玻璃）。
        val lowWall = frontSurface.copy(
            frame = frontFrame.copy(halfHeightM = 1.605f),
            hostPlane = frontSurface.hostPlane.copy(halfHeightM = 1.605f),
        )
        val realWindow = wallWidePorthole().copy(
            outline = listOf(
                Point2(-2.95f, -1.48f),
                Point2(2.95f, -1.48f),
                Point2(2.95f, 1.68f),
                Point2(-2.95f, 1.68f),
            ),
        )
        val repaired = repairFloating(realWindow, surface = lowWall)
        assertEquals("7.5 cm 的层高漂移必须被吸收（否则窗外永远是玻璃）", frontPlaneId, repaired.single().host?.planeId)
        assertEquals("吸附不移动窗：轮廓原样", realWindow.outline, repaired.single().outline)
    }

    @Test
    fun `真正被推出墙外 30 cm 的窗仍然保持悬浮`() {
        // 放宽到 20 cm 只吸收扫描漂移；玩家把窗推出墙外是数十厘米起，不能被吸回。
        val pushedOut =
            wallWidePorthole().copy(
                outline = listOf(Point2(-3.0f, -1.5f), Point2(3.0f, 1.5f), Point2(3.0f, 1.85f)),
            )
        assertNull(repairFloating(pushedOut).single().host)
    }

    @Test
    fun `已吸附的窗原样返回`() {
        val attached = wallWidePorthole(host = frontSurface.hostPlane)
        val records = listOf(attached)
        assertSame("没有离墙窗时不该重建列表", records, attachFloatingToFrontWall(records, records, frontSurface))
    }

    @Test
    fun `没有轮廓的残档只用重心判`() {
        val broken = wallWidePorthole().copy(outline = emptyList())
        assertEquals(frontPlaneId, repairFloating(broken).single().host?.planeId)

        val brokenOutside = broken.copy(anchor = Point2(9f, 9f))
        assertNull(repairFloating(brokenOutside).single().host)
    }

    @Test
    fun `多扇窗各自判定 互不影响`() {
        val fits = wallWidePorthole(id = 1L)
        val outside = wallWidePorthole(id = 2L).copy(anchor = Point2(0f, 5f))
        val repaired = attachFloatingToFrontWall(listOf(fits, outside), listOf(fits, outside), frontSurface)

        assertTrue(repaired[0].host != null)
        assertNull(repaired[1].host)
    }

    @Test
    fun `侧墙窗失配时不会被前墙兜底吸走`() {
        // 2026-12-05 模拟器实测：整墙窗挂左墙（轮廓 6.3 m 宽 > 左墙 4.54 m），重启后
        // 前墙兜底按"轮廓落在前墙内"把它吸到前墙 —— 坐标是左墙坐标，吸过去等于挪了窗。
        val leftHost = HostPlane(planeId = PlaneId(999L), halfWidthM = 2.27f, halfHeightM = 1.70f)
        val stored = wallWidePorthole(host = leftHost)
        val repaired =
            attachFloatingToFrontWall(
                beforeReconcile = listOf(stored),
                reconciled = listOf(stored.copy(host = null)),
                frontSurface = frontSurface,
            )

        assertNull("坐标属于左墙，不能被前墙兜底吸走", repaired.single().host)
    }

    @Test
    fun `前墙窗失配但宽度对得上时仍兜底吸回`() {
        // 同一面前墙重扫后 id 变了、高度也可能变（实测 3.21 → 3.40 m），但宽度稳定；
        // 高度不参与来源判定，否则真正的前墙窗会被判成"不是前墙"而永远只剩玻璃。
        val storedHost = HostPlane(planeId = PlaneId(998L), halfWidthM = 3.0f, halfHeightM = 1.2f)
        val stored = wallWidePorthole(host = storedHost)
        val repaired =
            attachFloatingToFrontWall(
                beforeReconcile = listOf(stored),
                reconciled = listOf(stored.copy(host = null)),
                frontSurface = frontSurface,
            )

        assertEquals(frontPlaneId, repaired.single().host?.planeId)
    }

    // ── 2026-12-10 真机第 4 次复现：窗比墙宽 ────────────────────────────────────

    /** 真机现场那面墙：1.14 × 2.23 m（半尺寸 0.57 × 1.115）。 */
    private val narrowWall =
        HostSurface(
            kind = SurfaceKind.FRONT,
            frame = frontFrame.copy(halfWidthM = 0.57f, halfHeightM = 1.115f),
            hostPlane = HostPlane(planeId = frontPlaneId, halfWidthM = 0.57f, halfHeightM = 1.115f),
        )

    /** 真机存档那扇窗：宽 1.72 m、高 1.65 m，比那次扫到的墙宽 58 cm。 */
    private fun widerThanWall(autoInstalled: Boolean): PortholeRecord =
        wallWidePorthole().copy(
            outline =
                listOf(
                    Point2(-0.93329465f, -0.5489232f),
                    Point2(-0.31109822f, -1.0978464f),
                    Point2(0.62219644f, -1.0978464f),
                    Point2(0.62219644f, 0.54892313f),
                    Point2(-5.96e-8f, 1.0978464f),
                    Point2(-0.93329465f, 1.0978464f),
                ).let { points ->
                    // 现场轮廓宽 1.72 m：把上面 ±0.62 m 的窄轮廓按宽度还原
                    val scale = 1.72f / 1.5565f
                    points.map { Point2(it.x * scale, it.y) }
                },
            anchor = Point2(-0.156f, 0f),
            autoInstalled = autoInstalled,
        )

    @Test
    fun `自动整墙窗比本次墙宽时按当前墙重铺`() {
        val stale = staleAutoWindows(listOf(widerThanWall(autoInstalled = true)), listOf(narrowWall), legacyUnmarked = false)
        assertEquals("1.72 m 的自动窗放不进 1.14 m 的墙 ⇒ 必须重铺", 1, stale.size)
        assertEquals(1L, stale.single().id)
        assertEquals(1.72f, stale.single().widthM, 0.01f)
    }

    @Test
    fun `玩家画的窗比墙宽时保持悬浮 不被程序改写`() {
        val player = widerThanWall(autoInstalled = false)
        val stale = staleAutoWindows(listOf(player), listOf(narrowWall), legacyUnmarked = false)
        assertEquals("玩家自己画的窗不许被丢弃重铺", 0, stale.size)
    }

    @Test
    fun `自动整墙窗放得下时不动它`() {
        val auto = wallWidePorthole().copy(autoInstalled = true)
        val stale = staleAutoWindows(listOf(auto), listOf(frontSurface), legacyUnmarked = false)
        assertEquals("吸附成功的窗不需要重铺", 0, stale.size)
    }

    @Test
    fun `v1 存档里唯一一扇放不进任何墙的窗按自动窗处理`() {
        // v1 没有 auto 标记：但"放不进任何一面墙"只可能来自另一间更大的房间，
        // 玩家画的窗在融合那一刻必然落在墙上 ⇒ 只有整份存档只剩这一扇时才敢重铺。
        val legacy = widerThanWall(autoInstalled = false)
        assertEquals(1, staleAutoWindows(listOf(legacy), listOf(narrowWall), legacyUnmarked = true).size)
        assertEquals(0, staleAutoWindows(listOf(legacy), listOf(narrowWall), legacyUnmarked = false).size)
    }

    @Test
    fun `v1 存档有多扇窗时不猜哪一扇该重铺`() {
        val first = widerThanWall(autoInstalled = false)
        val second = wallWidePorthole(id = 2L)
        val stale =
            staleAutoWindows(listOf(first, second), listOf(narrowWall), legacyUnmarked = true)
        assertEquals("v1 且不止一扇 ⇒ 宁可不重铺", 0, stale.size)
    }

    @Test
    fun `还在编辑中的窗不参与重铺判定`() {
        val editing =
            widerThanWall(autoInstalled = true).copy(
                state = PortholeState.EDITING,
                outline = emptyList(),
                shapes = listOf(com.spacetraveler.window.shape.RegularPolygonShape(6, Point2(0f, 0f), 0.3f)),
            )
        assertEquals(0, staleAutoWindows(listOf(editing), listOf(narrowWall), legacyUnmarked = false).size)
    }

    // ── 2026-12-10 真机：地板 / 天花板把自动窗"救"了下来 ────────────────────────
    //
    // 现场那次扫描只得到 1 面墙 + 2 块水平面（地板 0.79×1.41 m、天花板 2.31×2.33 m）。
    // 两扇自动窗（前墙 1.38×2.17 m 的矩形、侧墙 ⌀0.674 m 的圆）都放不进那面墙，
    // 但**都放得进天花板** ⇒ `staleAutoWindows` 认为"还有面放得下"、不重铺，
    // 而 `attachFloatingToFrontWall` 只看前墙 ⇒ 两扇永久悬浮，窗外只剩玻璃。
    // 判据：地板 / 天花板不是"窗外"，不能参与"放得下"的判定。

    /** 现场那块天花板：2.31 × 2.33 m（半尺寸 1.155 × 1.165）。 */
    private val ceilingSurface =
        HostSurface(
            kind = SurfaceKind.CEILING,
            frame = frontFrame.copy(halfWidthM = 1.155f, halfHeightM = 1.165f),
            hostPlane = HostPlane(planeId = PlaneId(4242L), halfWidthM = 1.155f, halfHeightM = 1.165f),
        )

    @Test
    fun `放不进任何墙但放得进天花板的自动窗仍要重铺`() {
        val auto = widerThanWall(autoInstalled = true)
        val stale =
            staleAutoWindows(
                listOf(auto),
                listOf(narrowWall, ceilingSurface),
                legacyUnmarked = false,
            )
        assertEquals("天花板不是窗外，不能让它免除重铺", 1, stale.size)
    }

    @Test
    fun `天花板与地板不进侧墙找回的候选表`() {
        val storedHost = HostPlane(planeId = PlaneId(31L), halfWidthM = 1.155f, halfHeightM = 1.165f)
        val floating = wallWidePorthole(host = storedHost)
        val result =
            attachFloatingToStoredWall(
                beforeReconcile = listOf(floating),
                reconciled = listOf(floating.copy(host = null)),
                surfaces = listOf(ceilingSurface),
            )
        assertNull("尺寸对上的是天花板，不能把窗挂上去", result.records.single().host)
        assertTrue(result.reattached.isEmpty())
    }

    // ── 2026-12-10 真机第 7 次复现：横向 20 cm 余量把"窗比墙宽"判成放得下 ──────────
    //
    // 现场：墙 1.14 m 宽，自动窗 1.38 m 宽。横向容差曾经也是 0.20 m
    // （半宽 0.57 + 0.20 = 0.77 > 窗半宽 0.69）⇒ 判"塞得进"⇒ 既不重铺、
    // 又因为"存档那面墙更宽"而吸不回前墙 ⇒ 两扇窗双双悬浮，窗外只剩玻璃。
    // 横向容差收紧到 5 cm 后必须判"放不下"。

    /** 1.38 m 宽的窗：半宽 0.69 m，比 1.14 m 的墙宽 24 cm，但落在 20 cm 余量之内。 */
    private fun justWiderThanWall(autoInstalled: Boolean): PortholeRecord {
        val outline =
            listOf(
                Point2(-0.69f, -1.09f),
                Point2(0.69f, -1.09f),
                Point2(0.69f, 1.09f),
                Point2(-0.69f, 1.09f),
            )
        return PortholeRecord(
            id = 1L,
            state = PortholeState.REAL,
            shapes = emptyList(),
            outline = outline,
            style = PortholeStyle(),
            host = null,
            anchor = Point2(0f, 0f),
            autoInstalled = autoInstalled,
        )
    }

    @Test
    fun `只宽出 24cm 的自动窗也必须判为放不下`() {
        val stale =
            staleAutoWindows(
                listOf(justWiderThanWall(autoInstalled = true)),
                listOf(narrowWall),
                legacyUnmarked = false,
            )
        assertEquals("横向余量 20 cm 不能把宽于墙的窗判成塞得进", 1, stale.size)
    }

    @Test
    fun `只宽出 24cm 的窗不会被前墙兜底吸回去`() {
        val stored = justWiderThanWall(autoInstalled = true)
            .copy(host = HostPlane(planeId = PlaneId(31L), halfWidthM = 0.86f, halfHeightM = 1.115f))
        val repaired =
            attachFloatingToFrontWall(
                beforeReconcile = listOf(stored),
                reconciled = listOf(stored.copy(host = null)),
                frontSurface = narrowWall,
            )
        assertNull("轮廓超出墙宽 24 cm，吸附回去就是窗框悬空", repaired.single().host)
    }
}

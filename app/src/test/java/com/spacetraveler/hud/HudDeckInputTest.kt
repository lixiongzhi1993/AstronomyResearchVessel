package com.spacetraveler.hud

import com.spacetraveler.math.Vec3
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 中央球抓取 + 视线离开自动收起的状态机锁。
 *
 * ## 为什么要单独测这两个状态机
 *
 * - 抓球的**锚点算法**（方位差而不是增量）一旦写错，表现为"抓住瞬间面板跳一下"或
 *   "转着转着越转越快"，在设备上很难描述、更难复现；
 * - 自动收起的**回滞**写错，表现是"看着读数它自己收起来了"，玩家第一反应是面板坏了。
 *
 * 两条都是纯状态机 + 单调时钟，可以在 JVM 上逐帧喂时间，不需要设备。
 */
class HudDeckInputTest {

    private val eye = Vec3(0f, 1.6f, 0f)

    // ---- 抓球 ------------------------------------------------------------------

    @Test
    fun `指着球满三百毫秒才抓住且抓住那一帧不改方位`() {
        val grab = HudDeckHubGrab()
        assertNull(grab.update(HudDeckHit.Hub, 0f, 12f, 0.0))
        assertFalse(grab.grabbed)
        assertNull(grab.update(HudDeckHit.Hub, 0f, 12f, 0.29))
        assertFalse("不到 0.3 s 不能抓住", grab.grabbed)
        assertNull(grab.update(HudDeckHit.Hub, 0f, 12f, 0.31))
        assertTrue(grab.grabbed)
        // 刚抓住：指针方位没变，算出来应当还是原来的 12°，不能跳成"指针方位 0°"
        assertEquals(12f, grab.update(HudDeckHit.Hub, 0f, 12f, 0.35)!!, 0.01f)
    }

    @Test
    fun `抓住之后指针转多少整组就转多少且不跳变`() {
        val grab = HudDeckHubGrab()
        grab.update(HudDeckHit.Hub, 0f, 12f, 0.0)
        grab.update(HudDeckHit.Hub, 0f, 12f, 0.31)
        assertTrue(grab.grabbed)
        // 锚点 = 12° − 0° = 12°；指针转到 30° ⇒ 整组 42°
        assertEquals(42f, grab.update(null, 30f, 12f, 0.4)!!, 0.01f)
        // 指针转到 −40° ⇒ 整组 −28°
        assertEquals(-28f, grab.update(null, -40f, 12f, 0.5)!!, 0.01f)
        // 幂等：同一帧算两次结果一样（增量写法会翻倍）
        assertEquals(-28f, grab.update(null, -40f, 12f, 0.5)!!, 0.01f)
    }

    @Test
    fun `抓住后指着窗外不会松手`() {
        val grab = HudDeckHubGrab()
        grab.update(HudDeckHit.Hub, 0f, 0f, 0.0)
        grab.update(HudDeckHit.Hub, 0f, 0f, 0.31)
        // 指着窗外 5 秒：仍在抓住（转完接着看窗外是常态）
        assertNotNull(grab.update(null, 20f, 0f, 5.0))
        assertTrue(grab.grabbed)
    }

    @Test
    fun `抓住后指着面板满两百毫秒算松手`() {
        val grab = HudDeckHubGrab()
        grab.update(HudDeckHit.Hub, 0f, 0f, 0.0)
        grab.update(HudDeckHit.Hub, 0f, 0f, 0.31)
        val panel = HudDeckHit.Panel(HudPanelSlot.NAVIGATION, HudPanelPoint(0.5f, 0.5f))
        grab.update(panel, 10f, 0f, 1.0)
        assertTrue("刚扫到面板不能立刻松手", grab.grabbed)
        grab.update(panel, 10f, 0f, 1.19)
        assertTrue(grab.grabbed)
        grab.update(panel, 10f, 0f, 1.21)
        assertFalse(grab.grabbed)
    }

    @Test
    fun `抓住后扣扳机能松手`() {
        val grab = HudDeckHubGrab()
        grab.update(HudDeckHit.Hub, 0f, 0f, 0.0)
        grab.update(HudDeckHit.Hub, 0f, 0f, 0.31)
        assertTrue(grab.grabbed)
        // 指着窗外（几何上永远碰不到面板）也必须能松手：扳机是唯一不依赖几何的出口
        grab.update(null, 40f, 0f, 1.0, releaseRequested = true)
        assertFalse("扣扳机必须能松手", grab.grabbed)
        assertFalse("松手后不该还挂着握持会话", grab.heldByGrip)
    }

    @Test
    fun `按住握持指着球立刻抓住且松开握持就松手`() {
        val grab = HudDeckHubGrab()
        // 不必等 0.3 s：握持本身就是"我要动它"的明确意图
        assertNull(grab.update(HudDeckHit.Hub, 0f, 0f, 0.0, gripHeld = true))
        assertTrue(grab.grabbed)
        assertTrue("这次抓取属于握持会话", grab.heldByGrip)
        // 松开握持 = 放手
        grab.update(null, 30f, 0f, 0.1, gripHeld = false)
        assertFalse("松开握持必须放手", grab.grabbed)
    }

    @Test
    fun `握持会话里指着面板不会被打断`() {
        val grab = HudDeckHubGrab()
        grab.update(HudDeckHit.Hub, 0f, 0f, 0.0, gripHeld = true)
        assertTrue(grab.grabbed)
        val panel = HudDeckHit.Panel(HudPanelSlot.NAVIGATION, HudPanelPoint(0.5f, 0.5f))
        // 按住握持期间一直指着面板 1 秒：仍在抓（"按住不放"是明确意图）
        for (index in 1..10) {
            grab.update(panel, 10f + index, 0f, index * 0.1, gripHeld = true)
        }
        assertTrue("握持会话不该被面板停留打断", grab.grabbed)
    }

    /**
     * 拖动律的后果锁：整组方位 = 锚点 + 指针方位（1:1），所以"指针相对面板的方位"是常数。
     * 整组方位为 0 时抓球（默认摆位），那个常数是 ∓36°，而面板半宽只有 8° ⇒
     * **"指着面板 0.2 s 松手"在真实命中链路上永远不成立**。
     *
     * 这条测试不是在锁一个"好行为"，而是把 BUG-0022 的几何前提钉住：
     * 一旦有人把松手判据改成只剩"指着面板"，这条会立刻提醒"存在无出口的抓取会话"。
     */
    @Test
    fun `整组方位为零时指着面板的松手判据不可达`() {
        val grab = HudDeckHubGrab()
        grab.update(HudDeckHit.Hub, 0f, 0f, 0.0)
        grab.update(HudDeckHit.Hub, 0f, 0f, 0.31)
        assertTrue(grab.grabbed)
        var deck = 0f
        var panelHits = 0
        var seconds = 1.0
        for (azimuth in -170..170 step 2) {
            seconds += 0.05
            val pointer = pointerAt(azimuth.toFloat(), 0f)
            val hit = hudDeckPick(pointer, deck, anchorM = eye)
            val rotated = grab.update(hit, azimuth.toFloat(), deck, seconds)
            if (rotated != null) deck = rotated
            if (hit is HudDeckHit.Panel) panelHits++
        }
        assertEquals("抓球期间指针永远落不到面板上（BUG-0022 的几何前提）", 0, panelHits)
        assertTrue("所以必须有扳机 / 握持这类不依赖几何的出口", grab.grabbed)
    }

    /** 从眼睛沿给定方位 / 仰角（度）射出的一条指向。 */
    private fun pointerAt(azimuthDegrees: Float, elevationDegrees: Float): HudPointer {
        val azimuth = Math.toRadians(azimuthDegrees.toDouble())
        val elevation = Math.toRadians(elevationDegrees.toDouble())
        val horizontal = Vec3(sin(azimuth).toFloat(), 0f, -cos(azimuth).toFloat())
        val direction = (horizontal * cos(elevation).toFloat() + Vec3.UP * sin(elevation).toFloat()).normalized()
        return HudPointer(originM = eye, direction = direction)
    }

    @Test
    fun `松手后必须离开球才允许再抓`() {
        val grab = HudDeckHubGrab()
        grab.update(HudDeckHit.Hub, 0f, 0f, 0.0)
        grab.update(HudDeckHit.Hub, 0f, 0f, 0.31)
        assertTrue(grab.grabbed)
        grab.update(null, 30f, 0f, 1.0, releaseRequested = true)
        assertFalse(grab.grabbed)
        // 松手后指针仍停在球上：再等 5 s 也不许抓回来（否则松手等于没松，整组继续跟指针跑）
        for (index in 1..50) {
            grab.update(HudDeckHit.Hub, 30f, 30f, 1.0 + index * 0.1)
        }
        assertFalse("指针没离开过球就不该再抓（BUG-0023）", grab.grabbed)
        // 离开一帧再回来：重新武装
        grab.update(null, 60f, 0f, 7.0)
        grab.update(HudDeckHit.Hub, 60f, 0f, 7.05)
        grab.update(HudDeckHit.Hub, 60f, 0f, 7.4)
        assertTrue("离开过球之后应能重新抓", grab.grabbed)
    }

    @Test
    fun `调试复位之后指着球仍能直接抓`() {
        val grab = HudDeckHubGrab()
        grab.update(HudDeckHit.Hub, 0f, 0f, 0.0)
        grab.update(HudDeckHit.Hub, 0f, 0f, 0.31)
        assertTrue(grab.grabbed)
        // `hud azimuth 0` / 换场景走 reset()：不是玩家松手，不该要求他先挪开视线
        grab.reset()
        grab.update(HudDeckHit.Hub, 0f, 0f, 0.4)
        grab.update(HudDeckHit.Hub, 0f, 0f, 0.75)
        assertTrue("reset 之后指着球应能在 0.3 s 后重新抓住", grab.grabbed)
    }

    @Test
    fun `复位后要重新停留才抓`() {        val grab = HudDeckHubGrab()
        grab.update(HudDeckHit.Hub, 0f, 0f, 0.0)
        grab.update(HudDeckHit.Hub, 0f, 0f, 0.31)
        assertTrue(grab.grabbed)
        grab.reset()
        assertFalse(grab.grabbed)
        assertNull(grab.update(HudDeckHit.Hub, 0f, 0f, 0.4))
    }

    // ---- 自动收起 --------------------------------------------------------------

    @Test
    fun `视线离开三秒自动收起且只触发一次`() {
        val collapse = HudDeckAutoCollapse()
        collapse.markSeen(HudPanelSlot.NAVIGATION, 0.0)
        assertTrue(collapse.update(null, 2.9).isEmpty())
        assertEquals(listOf(HudPanelSlot.NAVIGATION), collapse.update(null, 3.0))
        assertTrue("收起后不该反复触发", collapse.update(null, 4.0).isEmpty())
        assertNull(collapse.idleSecondsOf(HudPanelSlot.NAVIGATION, 4.0))
    }

    // ---- 点击语义 ---------------------------------------------------------------

    @Test
    fun `收起态点中图标才展开其余点击不做事`() {
        assertEquals(
            HudDeckClick.Expand,
            hudDeckClickAction(expanded = false, hit = HudDeckHit.Icon, lockTargetId = null),
        )
        assertEquals(
            "收起态点空地不产生动作",
            HudDeckClick.Nothing,
            hudDeckClickAction(expanded = false, hit = null, lockTargetId = null),
        )
        assertEquals(
            "收起态没有面板行，点中面板也不可能锁目标",
            HudDeckClick.Nothing,
            hudDeckClickAction(
                expanded = false,
                hit = HudDeckHit.Panel(HudPanelSlot.NAVIGATION, HudPanelPoint(0.5f, 0.3f)),
                lockTargetId = "planet-1",
            ),
        )
    }

    @Test
    fun `展开态点在可锁定行就立即锁定点读数行不做事`() {
        val hit = HudDeckHit.Panel(HudPanelSlot.NAVIGATION, HudPanelPoint(u = 0.5f, v = 0.3f))
        assertEquals(
            HudDeckClick.LockTarget("planet-1"),
            hudDeckClickAction(expanded = true, hit = hit, lockTargetId = "planet-1"),
        )
        assertEquals(
            "读数行没有 id，扣扳机不该锁任何东西",
            HudDeckClick.Nothing,
            hudDeckClickAction(expanded = true, hit = hit, lockTargetId = null),
        )
    }

    @Test
    fun `点球与点窗外都不产生动作`() {
        assertEquals(
            HudDeckClick.Nothing,
            hudDeckClickAction(expanded = true, hit = HudDeckHit.Hub, lockTargetId = "planet-1"),
        )
        assertEquals(
            HudDeckClick.Nothing,
            hudDeckClickAction(expanded = true, hit = null, lockTargetId = "planet-1"),
        )
        assertEquals(
            "展开态点中图标不是有效目标（图标只在收起态存在）",
            HudDeckClick.Nothing,
            hudDeckClickAction(expanded = true, hit = HudDeckHit.Icon, lockTargetId = "planet-1"),
        )
    }

    @Test
    fun `开始计时后四块全超时才一次性收起`() {
        // BUG-0019 的锁：只 markSeen 被指过的槽位时，"四块全超时"永远凑不齐 ⇒ 永不自动收起。
        // begin() 必须把四个槽位一起入表，否则这条断言只能收到 1 块。
        val collapse = HudDeckAutoCollapse()
        collapse.begin(0.0)
        assertTrue("刚开始计时不能立刻收起", collapse.update(null, 2.9).isEmpty())
        assertEquals(HudPanelSlot.entries.toSet(), collapse.update(null, 3.0).toSet())
        assertTrue("收起后不该反复触发", collapse.update(null, 5.0).isEmpty())
    }

    @Test
    fun `短暂离开不会收起`() {
        val collapse = HudDeckAutoCollapse()
        collapse.markSeen(HudPanelSlot.FLIGHT, 0.0)
        collapse.update(null, 1.5)
        // 回到面板：计时从头开始
        collapse.update(HudPanelSlot.FLIGHT, 2.0)
        assertTrue(collapse.update(null, 4.0).isEmpty())
        assertEquals(listOf(HudPanelSlot.FLIGHT), collapse.update(null, 5.0))
    }

    @Test
    fun `看着的那块面板不会过期`() {
        val collapse = HudDeckAutoCollapse()
        collapse.markSeen(HudPanelSlot.CELESTIAL, 0.0)
        var now = 0.0
        while (now < 10.0) {
            now += 0.1
            assertTrue(
                "一直看着的面板不能被收起",
                collapse.update(HudPanelSlot.CELESTIAL, now).isEmpty(),
            )
        }
    }

    @Test
    fun `收起后忘掉该槽位就不再计时`() {
        val collapse = HudDeckAutoCollapse()
        collapse.markSeen(HudPanelSlot.AUXILIARY, 0.0)
        collapse.forget(HudPanelSlot.AUXILIARY)
        assertTrue(collapse.update(null, 10.0).isEmpty())
    }

    // ---- 指向 → 命中 的输入侧换算 ------------------------------------------------

    @Test
    fun `仰角偏移必须同时移动命中框`() {
        // BUG-0020 的锁：只把偏移喂给摆位、不喂给命中时，画面上抬了、命中框留在原地。
        val elevation = Math.toRadians(7.0).toFloat()
        val forward = (Vec3.FORWARD * kotlin.math.cos(elevation) + Vec3.UP * kotlin.math.sin(elevation)).normalized()
        val pointer = HudPointer(originM = eye, direction = forward)
        assertNull(
            "偏移 0 时下排在 −14°，7° 的视线不该命中",
            hudDeckPick(pointer, deckAzimuthDegrees = 36f, anchorM = eye),
        )
        val hit = hudDeckPick(pointer, deckAzimuthDegrees = 36f, anchorM = eye, elevationOffsetDegrees = 21f)
        assertTrue("给了偏移命中框必须跟着抬：$hit", hit is HudDeckHit.Panel)
        assertEquals(HudPanelSlot.FLIGHT, (hit as HudDeckHit.Panel).slot)
    }

    @Test
    fun `指向的方位与仰角按项目约定换算`() {
        val right = HudPointer(originM = eye, direction = Vec3.RIGHT)
        assertEquals(90f, hudPointerAzimuthDegrees(right), 0.01f)
        assertEquals(0f, hudPointerElevationDegrees(right), 0.01f)
        val up = HudPointer(originM = eye, direction = Vec3.UP)
        assertEquals(90f, hudPointerElevationDegrees(up), 0.01f)
        val forward = HudPointer(originM = eye, direction = Vec3.FORWARD)
        assertEquals(0f, hudPointerAzimuthDegrees(forward), 0.01f)
        assertEquals(0f, hudPointerElevationDegrees(forward), 0.01f)
    }

    @Test
    fun `手柄射线与注视走同一条命中链路`() {
        // 手柄射线：起点不在眼睛（真机上大约在胸前 1.2 m），方向指向左上那块面板
        val handOrigin = eye + Vec3(0.2f, -0.25f, 0.15f)
        val pose = hudDeckSlotPose(eye, HudPanelSlot.NAVIGATION, 0f)
        val hit = hudDeckPick(
            pointer = HudPointer(originM = handOrigin, direction = pose.centerM - handOrigin),
            deckAzimuthDegrees = 0f,
            anchorM = eye,
        )
        assertTrue("手柄射线也要能命中面板", hit is HudDeckHit.Panel)
        assertEquals(HudPanelSlot.NAVIGATION, (hit as HudDeckHit.Panel).slot)
    }

    // ---- 收起态图标与指向光标（BUG-0021） ---------------------------------------

    @Test
    fun `收起态手柄射线指着图标也算命中`() {
        // BUG-0021 的锁：收起态曾经只认注视（hudCollapsedIconGazeHit(hubPose, viewer)），
        // 手柄射线指着图标时判定完全看不到那条射线 ⇒ 面板收起后"怎么点都打不开"。
        val iconPose = hudDeckHubPose(eye)
        val handOrigin = eye + Vec3(0.25f, -0.30f, 0.10f)
        val atIcon = HudPointer(originM = handOrigin, direction = iconPose.centerM - handOrigin)
        assertTrue("手柄指向图标必须算命中", hudCollapsedIconHit(iconPose, atIcon))

        // 同样从手上出发、方向偏到图标右侧 25 cm（≈14°）⇒ 超出 3° 容差
        val aside = HudPointer(
            originM = handOrigin,
            direction = (iconPose.centerM + Vec3(0.25f, 0f, 0f)) - handOrigin,
        )
        assertFalse("偏出容差不算指着图标", hudCollapsedIconHit(iconPose, aside))
    }

    @Test
    fun `注视与手柄共用同一个图标判定`() {
        val iconPose = hudDeckHubPose(eye)
        val looking = HudViewerPose(eyeM = eye, forward = iconPose.centerM - eye)
        assertTrue(hudCollapsedIconGazeHit(iconPose, looking))
        // 等价性：注视就是"从眼睛出发的一条指向"
        assertTrue(
            hudCollapsedIconHit(iconPose, HudPointer(originM = looking.eyeM, direction = looking.forward)),
        )
        assertFalse(hudCollapsedIconGazeHit(iconPose, looking.copy(forward = Vec3.FORWARD)))
    }

    @Test
    fun `光标贴在命中点上且角尺寸不随距离变`() {
        val iconPose = hudDeckHubPose(eye)
        val pointer = HudPointer(originM = eye, direction = iconPose.centerM - eye)
        val onTarget = hudCursorPlacement(pointer, eye, iconPose.centerM)!!
        assertTrue(onTarget.onTarget)
        assertEquals(iconPose.centerM.x, onTarget.pose.centerM.x, 1e-4f)
        assertEquals(iconPose.centerM.y, onTarget.pose.centerM.y, 1e-4f)
        assertEquals(iconPose.centerM.z, onTarget.pose.centerM.z, 1e-4f)
        // 尺寸由"到眼睛的距离 + 角直径"派生：换距离时物理大小变、看起来一样大
        val expected = HudDeckSpec.cursorSizeMeters((iconPose.centerM - eye).length())
        assertEquals(expected, onTarget.sizeM, 1e-4f)
        val toEye = (eye - iconPose.centerM).normalized()
        assertEquals("光标正面必须朝眼睛，否则侧看会窄成一条", 1f, Vec3.dot(onTarget.pose.toEye, toEye), 1e-3f)

        // 没命中也要画：停在固定深度，至少"指向还在"
        val missed = hudCursorPlacement(pointer, eye, null)!!
        assertFalse(missed.onTarget)
        assertEquals(
            HudDeckSpec.CURSOR_MISS_DISTANCE_M,
            (missed.pose.centerM - eye).length(),
            1e-3f,
        )
    }

    @Test
    fun `面板落点按归一化坐标换回世界点`() {
        val pose = hudDeckSlotPose(eye, HudPanelSlot.NAVIGATION, 0f)
        val widthM = HudDeckSpec.panelWidthMeters()
        val heightM = HudDeckSpec.panelHeightMeters()
        val center = hudPanelPointM(pose, HudPanelPoint(0.5f, 0.5f), widthM, heightM)
        assertEquals(pose.centerM.x, center.x, 1e-4f)
        assertEquals(pose.centerM.y, center.y, 1e-4f)
        assertEquals(pose.centerM.z, center.z, 1e-4f)

        // 右上角（u=1 / v=0）：沿面板右轴 +半宽、沿上轴 +半高
        val corner = hudPanelPointM(pose, HudPanelPoint(1f, 0f), widthM, heightM)
        val offset = corner - pose.centerM
        assertEquals(widthM / 2f, Vec3.dot(offset, pose.rightAxis()), 1e-3f)
        assertEquals(heightM / 2f, Vec3.dot(offset, pose.upAxis), 1e-3f)
    }

    // ---- 命中真值必须来自"本帧画出来的四边形"（BUG-0072） ----------------------

    private fun drawnPanels(deckAzimuthDegrees: Float): Map<HudPanelSlot, HudDeckVisiblePanel> {
        val widthM = HudDeckSpec.panelWidthMeters()
        val heightM = HudDeckSpec.panelHeightMeters()
        return HudPanelSlot.entries.associateWith { slot ->
            HudDeckVisiblePanel(
                pose = hudDeckSlotPose(eye, slot, deckAzimuthDegrees),
                widthM = widthM,
                heightM = heightM,
            )
        }
    }

    /** 指向"整组方位 0° 时 NAVIGATION 槽位的中心"。 */
    private fun atNavigationSlot(): HudPointer =
        HudPointer(
            originM = eye,
            direction = hudDeckSlotPose(eye, HudPanelSlot.NAVIGATION, 0f).centerM - eye,
        )

    @Test
    fun `命中按本帧画出来的姿态判定 目标姿态偏二十度就打不中`() {
        // BUG-0072 的锁：产品链路曾拿 hudDeckPick（按目标姿态现算）做命中，而画面是
        // 阻尼后（0.2 s 时间常数）的姿态 ⇒ 整组在转 / 刚展开时命中框领先画面。
        val pointer = atNavigationSlot()
        val hub = hudDeckHubPose(eye, azimuthDegrees = 180f)
        val drawn = drawnPanels(deckAzimuthDegrees = 20f)
        assertNull(
            "本帧面板已经转到 20°，同一个指向不能再命中目标姿态里的那块",
            hudDeckPickVisible(pointer, hub, drawn),
        )
        // 同一根指针，按"已经画在那里"的姿态就该命中 —— 证明判据本身没错，错的是数据源
        val hit = hudDeckPickVisible(pointer, hub, drawnPanels(deckAzimuthDegrees = 0f))
        assertTrue(hit is HudDeckHit.Panel)
        assertEquals(HudPanelSlot.NAVIGATION, (hit as HudDeckHit.Panel).slot)
    }

    @Test
    fun `可见宽度为零的面板不参与命中`() {
        // 展开动画把面板收窄时（hudPanelCrop 给出 0 宽），画面上什么都还没有，不能点到
        val pointer = atNavigationSlot()
        val hub = hudDeckHubPose(eye, azimuthDegrees = 180f)
        val pose = hudDeckSlotPose(eye, HudPanelSlot.NAVIGATION, 0f)
        val collapsed = mapOf(
            HudPanelSlot.NAVIGATION to HudDeckVisiblePanel(
                pose = pose,
                widthM = 0f,
                heightM = HudDeckSpec.panelHeightMeters(),
            ),
        )
        assertNull(hudDeckPickVisible(pointer, hub, collapsed))
    }
}

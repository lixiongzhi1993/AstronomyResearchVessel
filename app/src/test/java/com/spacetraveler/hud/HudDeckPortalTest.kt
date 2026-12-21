package com.spacetraveler.hud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "面板从门框竖线里滑进滑出"这条开合动画的锁。
 *
 * ## 为什么这块必须在 JVM 上锁死
 *
 * 这是**纯时间 + 纯几何**的表现，一旦写错，在设备上只表现为"面板滑到一半卡住"、
 * "右边的面板往左滑"、"竖线该亮的时候是灰的"这类只能靠反复盯屏幕才能发现的现象，
 * 而模拟器截图也拿不到空间层（KB C20）。所以判据必须落在可以断言的数上：
 *
 * - 露出比例随时间的走向（单调、两端到底）；
 * - 左右槽位的滑动方向必须**互为镜像**（这是用户 2026-11-04 提的第一条）；
 * - 贴图窗口必须与露出比例一致（不一致 = 字被拉伸）；
 * - 伸出时**先亮线、后面板**；收起时**没有**方形光效。
 */
class HudDeckPortalTest {

    /** 面板完整宽度（米），与产品参数同一套公式（16° / 1.15 m）。 */
    private val panelWidthM = HudDeckSpec.panelWidthMeters()

    /** 面板完整高度（米）。 */
    private val panelHeightM = HudDeckSpec.panelHeightMeters()

    // ---- 时间轴 ----------------------------------------------------------------

    @Test
    fun `收起动画从满露出单调收到零并按阶段结束进入收起态`() {
        val portal = HudDeckPortal()
        portal.collapse(0.0)
        assertTrue("刚触发时面板必须还是满的", portal.revealFraction(0.0) >= 0.999f)
        var previous = portal.revealFraction(0.0)
        var timeSeconds = 0.0
        while (timeSeconds < HUD_PORTAL_COLLAPSE_SECONDS) {
            timeSeconds += 0.016
            val reveal = portal.revealFraction(timeSeconds)
            assertTrue("露出比例必须单调递减：$timeSeconds s 处 $reveal > $previous", reveal <= previous + 1e-4f)
            previous = reveal
        }
        assertEquals("滑完必须正好是 0", 0f, portal.revealFraction(HUD_PORTAL_COLLAPSE_SECONDS.toDouble()), 1e-4f)
        assertEquals(HudPortalPhase.COLLAPSING, portal.phase)
        // 余辉走完才切终态：切早了竖线会"啪"地一下变灰
        portal.advance(HUD_PORTAL_COLLAPSE_SECONDS + HUD_PORTAL_LINE_AFTERGLOW_SECONDS + 0.01)
        assertEquals(HudPortalPhase.HIDDEN, portal.phase)
    }

    @Test
    fun `伸出时竖线先亮面板后动`() {
        val portal = HudDeckPortal()
        portal.snapHidden(0.0)
        portal.expand(0.0)
        val halfwayLead = HUD_PORTAL_LINE_LEAD_SECONDS / 2f
        assertTrue(
            "前导期内竖线必须已经亮起来",
            portal.lineBrightness(halfwayLead.toDouble()) > HUD_PORTAL_LINE_IDLE_BRIGHTNESS + 0.1f,
        )
        assertEquals("前导期内面板还不能动", 0f, portal.revealFraction(halfwayLead.toDouble()), 1e-4f)
        val justAfterLead = HUD_PORTAL_LINE_LEAD_SECONDS + 0.001f
        assertEquals("前导一结束竖线就是满亮", 1f, portal.lineBrightness(justAfterLead.toDouble()), 1e-3f)
        assertTrue("前导一结束面板开始伸出", portal.revealFraction(justAfterLead.toDouble()) > 0f)
    }

    @Test
    fun `收起时没有方形光效而伸出时才有`() {
        val portal = HudDeckPortal()
        portal.collapse(0.0)
        // 收起全程抽查：一块光效都不许出现（用户口径："收起时无这种光效"）
        var timeSeconds = 0.0
        while (timeSeconds < HUD_PORTAL_COLLAPSE_SECONDS) {
            assertTrue(
                "收起时不应当有光效方块（$timeSeconds s）",
                portal.glowSquares(timeSeconds, panelWidthM, panelHeightM).isEmpty(),
            )
            timeSeconds += 0.02
        }
        portal.snapHidden(1.0)
        portal.expand(1.0)
        val duringExpand = 1.0 + HUD_PORTAL_LINE_LEAD_SECONDS + HUD_PORTAL_EXPAND_SECONDS * 0.4
        assertTrue(
            "伸出过程中应当有光效方块",
            portal.glowSquares(duringExpand, panelWidthM, panelHeightM).isNotEmpty(),
        )
    }

    @Test
    fun `重复触发不会把动画拽回起点`() {
        val portal = HudDeckPortal()
        portal.collapse(0.0)
        val revealBefore = portal.revealFraction(0.15)
        portal.collapse(0.15)
        assertEquals("重复触发那一帧不能跳变", revealBefore, portal.revealFraction(0.15), 1e-4f)
        assertTrue(
            "重复触发不能把进度重置回满露出",
            portal.revealFraction(0.16) <= revealBefore,
        )
        assertEquals("阶段也不能被重置", HudPortalPhase.COLLAPSING, portal.phase)
    }

    @Test
    fun `收起途中反向伸出时露出连续`() {
        // BUG-0028：原实现把下一帧的露出算成 0（面板先缩回竖线再滑出来）
        val portal = HudDeckPortal()
        portal.collapse(0.0)
        val reverseAt = 0.12
        val before = portal.revealFraction(reverseAt)
        portal.expand(reverseAt)
        val after = portal.revealFraction(reverseAt)
        assertEquals("反向那一帧的露出必须不变", before, after, 1e-4f)
        assertTrue("反向时露出的应当是「半开」而不是 0 或 1", before > 0.05f && before < 0.95f)
        // 接下来应当单调变多（往展开方向走）
        assertTrue(
            "反向之后必须朝展开方向走",
            portal.revealFraction(reverseAt + 0.05) >= after - 1e-4f,
        )
        // 逐帧检查不出现跳变
        var previous = after
        var timeSeconds = reverseAt
        while (timeSeconds < reverseAt + HUD_PORTAL_LINE_LEAD_SECONDS + HUD_PORTAL_EXPAND_SECONDS) {
            timeSeconds += 0.016
            val reveal = portal.revealFraction(timeSeconds)
            assertTrue("露出不能跳变：$timeSeconds s 处 $reveal vs $previous", kotlin.math.abs(reveal - previous) < 0.35f)
            previous = reveal
        }
        assertEquals("伸完必须正好是 1", 1f, portal.revealFraction(timeSeconds + 0.1), 1e-3f)
    }

    @Test
    fun `伸出途中反向收起时露出连续`() {
        // 原实现把下一帧的露出算成 1（面板先撑满再滑进去）
        val portal = HudDeckPortal()
        portal.snapHidden(0.0)
        portal.expand(0.0)
        val reverseAt = HUD_PORTAL_LINE_LEAD_SECONDS + HUD_PORTAL_EXPAND_SECONDS * 0.5
        val before = portal.revealFraction(reverseAt)
        portal.collapse(reverseAt)
        assertEquals("反向那一帧的露出必须不变", before, portal.revealFraction(reverseAt), 1e-4f)
        assertTrue("反向时露出的应当是半开", before > 0.05f && before < 0.95f)
        var previous = before
        var timeSeconds = reverseAt
        while (timeSeconds < reverseAt + HUD_PORTAL_COLLAPSE_SECONDS) {
            timeSeconds += 0.016
            val reveal = portal.revealFraction(timeSeconds)
            assertTrue("收起方向必须单调不增", reveal <= previous + 1e-3f)
            assertTrue("露出不能跳变：$timeSeconds s 处 $reveal vs $previous", kotlin.math.abs(reveal - previous) < 0.35f)
            previous = reveal
        }
        assertEquals("收完必须正好是 0", 0f, portal.revealFraction(reverseAt + HUD_PORTAL_COLLAPSE_SECONDS), 1e-3f)
    }

    // ---- 几何：贴图窗口与滑动方向 ----------------------------------------------

    @Test
    fun `左槽位收向左、右槽位收向右且互为镜像`() {
        val reveal = 0.4f
        val left = hudPanelCrop(reveal, HudDeckSide.LEFT, panelWidthM)
        val right = hudPanelCrop(reveal, HudDeckSide.RIGHT, panelWidthM)
        assertTrue("左槽位往左（沿面板右方向为负）", left.centerOffsetM < 0f)
        assertTrue("右槽位往右（沿面板右方向为正）", right.centerOffsetM > 0f)
        assertEquals("两侧偏移量必须镜像", left.centerOffsetM, -right.centerOffsetM, 1e-5f)
        assertEquals("两侧可见宽度一致", left.widthM, right.widthM, 1e-5f)
    }

    @Test
    fun `面板边缘始终贴在竖线上`() {
        val lineOffsetM = panelWidthM / 2f
        for (reveal in listOf(0.05f, 0.35f, 0.7f, 1f)) {
            val crop = hudPanelCrop(reveal, HudDeckSide.LEFT, panelWidthM)
            // 左侧可见边缘 = 中心 + 偏移 − 半宽：滑进去的过程中它不能动
            val outerEdgeM = crop.centerOffsetM - crop.widthM / 2f
            assertEquals("露出 $reveal 时外边缘必须还在竖线上", -lineOffsetM, outerEdgeM, 1e-5f)
        }
    }

    @Test
    fun `贴图窗口与露出比例一致且不越界`() {
        for (reveal in listOf(0f, 0.1f, 0.5f, 0.9f, 1f)) {
            val left = hudPanelCrop(reveal, HudDeckSide.LEFT, panelWidthM)
            val right = hudPanelCrop(reveal, HudDeckSide.RIGHT, panelWidthM)
            assertEquals("左槽位窗口宽度 = 露出比例", reveal, left.u1 - left.u0, 1e-5f)
            assertEquals("右槽位窗口宽度 = 露出比例", reveal, right.u1 - right.u0, 1e-5f)
            assertEquals("左槽位窗口右对齐（贴图右端留在画面上）", 1f, left.u1, 1e-5f)
            assertEquals("右槽位窗口左对齐", 0f, right.u0, 1e-5f)
            assertTrue("窗口不能越界", left.u0 >= 0f && right.u1 <= 1f)
        }
    }

    @Test
    fun `竖线摆在面板外边缘且朝向与面板一致`() {
        val pose =
            HudPanelPose(
                centerM = com.spacetraveler.math.Vec3(0f, 1.6f, -1.15f),
                toEye = com.spacetraveler.math.Vec3.FORWARD * -1f,
                upAxis = com.spacetraveler.math.Vec3.UP,
            )
        val leftLine = hudDeckEdgeLinePose(pose, HudDeckSide.LEFT, panelWidthM)
        val rightLine = hudDeckEdgeLinePose(pose, HudDeckSide.RIGHT, panelWidthM)
        val leftDelta = leftLine.centerM - pose.centerM
        val rightDelta = rightLine.centerM - pose.centerM
        assertEquals("左侧竖线在面板左边缘", -panelWidthM / 2f, leftDelta.x, 1e-4f)
        assertEquals("右侧竖线在面板右边缘", panelWidthM / 2f, rightDelta.x, 1e-4f)
        assertEquals("竖线不能前后挪（否则会穿出面板平面）", 0f, leftDelta.z, 1e-5f)
        assertEquals("竖线朝向与面板一致", pose.toEye, leftLine.toEye)
    }

    // ---- 光效参数 --------------------------------------------------------------

    @Test
    fun `方形光效随平移距离变小变暗`() {
        val early = hudPortalGlowSquares(0.15f, panelWidthM, panelHeightM)
        val later = hudPortalGlowSquares(0.35f, panelWidthM, panelHeightM)
        assertTrue("两处都应当有方块", early.isNotEmpty() && later.isNotEmpty())
        val firstEarly = early.first()
        val firstLater = later.first()
        assertTrue("平移距离应当变大", firstLater.travelM > firstEarly.travelM)
        assertTrue("方块应当变小", firstLater.sizeM < firstEarly.sizeM)
        assertTrue("亮度应当变暗", firstLater.brightness < firstEarly.brightness)
        assertTrue("方块必须比面板矮", early.all { it.sizeM < panelHeightM })
        assertTrue("平移不能走完整块面板宽", early.all { it.travelM < panelWidthM })
    }

    @Test
    fun `面板完全伸出后不再剩下光效`() {
        assertTrue(
            "露出 100% 时应当一块都不剩（否则会留在画面上）",
            hudPortalGlowSquares(1f, panelWidthM, panelHeightM).isEmpty(),
        )
        assertTrue(hudPortalGlowSquares(0f, panelWidthM, panelHeightM).isEmpty())
    }

    // ---- 竖线颜色 --------------------------------------------------------------

    @Test
    fun `竖线在收起态是中性灰不是暗黄`() {
        val idle = hudEdgeLineRgb(HUD_PORTAL_LINE_IDLE_BRIGHTNESS)
        assertEquals("灰色三分量必须相等", idle.red, idle.green, 1e-5f)
        assertEquals("灰色三分量必须相等", idle.green, idle.blue, 1e-5f)
        val lit = hudEdgeLineRgb(1f)
        assertTrue("展开态必须是有色相的黄（红 > 绿 > 蓝）", lit.red > lit.green && lit.green > lit.blue)
        assertTrue("展开态必须比待机亮", lit.red > idle.red)
        // 中间档位必须是连续过渡：不能从灰跳到黄
        val middle = hudEdgeLineRgb((HUD_PORTAL_LINE_IDLE_BRIGHTNESS + 1f) / 2f)
        assertTrue(
            "中间档位的红分量必须落在灰与黄之间",
            middle.red > idle.red && middle.red < lit.red,
        )
        assertFalse("待机亮度不能等于满亮", idle.red >= lit.red)
    }
}

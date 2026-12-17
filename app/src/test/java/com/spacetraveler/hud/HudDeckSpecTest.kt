package com.spacetraveler.hud

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.tan

/**
 * 四面板布局的几何锁（用户 2026-11-03 拍板的新形态）。
 *
 * ## 锁的是什么
 *
 * | 判据 | 为什么必须锁 |
 * | --- | --- |
 * | 左右对称、上排仰起下排俯下 | 摆错一边在画面上很难一眼看出来，但会挡住前方视野 |
 * | 面板正面指向眼睛 | 不指向眼睛时，抬头看上排会看到被斜切拉长的字 |
 * | 中央留出净空 | 用户明确要求"中间空出来给玩家做前方视觉窗口" |
 * | 球在中下方、比面板低 | 球是把手，被面板盖住就抓不到 |
 * | 尺寸由贴图比例派生 | 写死高度配错贴图 ⇒ 字被拉伸（旧实现踩过） |
 */
class HudDeckSpecTest {

    private val eye = Vec3(0f, 1.6f, 0f)

    @Test
    fun `性能屏与四角使用同一方位仰角和位移阻尼`() {
        val front = hudDeckPanelPose(eye, 0f, 0f)
        assertEquals(eye + Vec3.FORWARD * HudDeckSpec.DISTANCE_M, front.centerM)
        val shifted = eye + Vec3.RIGHT
        val center = hudDeckPanelPose(eye, 80f, -5f)
        val corner = hudDeckSlotPose(eye, HudPanelSlot.HUD_1, 80f, -5f)
        val nextCenter = followHudPanelPose(center, hudDeckPanelPose(shifted, 80f, -5f), 0.1f)
        val nextCorner = followHudPanelPose(corner, hudDeckSlotPose(shifted, HudPanelSlot.HUD_1, 80f, -5f), 0.1f)
        assertEquals(corner.centerM.x - center.centerM.x, nextCorner.centerM.x - nextCenter.centerM.x, 1e-5f)
        assertTrue(nextCenter.centerM.x > center.centerM.x)
        assertTrue(nextCenter.centerM.x < center.centerM.x + 1f)
    }

    private fun slotDirection(slot: HudPanelSlot, deckAzimuthDegrees: Float = 0f): Vec3 {
        val azimuth = Math.toRadians(slot.absoluteAzimuthDegrees(deckAzimuthDegrees).toDouble())
        val elevation = Math.toRadians(slot.elevationOffsetDegrees.toDouble())
        val horizontal =
            (Vec3.FORWARD * kotlin.math.cos(azimuth).toFloat() + Vec3.RIGHT * kotlin.math.sin(azimuth).toFloat())
                .normalized()
        return (horizontal * kotlin.math.cos(elevation).toFloat() + Vec3.UP * kotlin.math.sin(elevation).toFloat())
            .normalized()
    }

    @Test
    fun `四个槽位左右对称上下分开`() {
        assertEquals(-HudDeckSpec.AZIMUTH_DEGREES, HudPanelSlot.HUD_1.absoluteAzimuthDegrees(0f), 0.01f)
        assertEquals(-HudDeckSpec.AZIMUTH_DEGREES, HudPanelSlot.HUD_2.absoluteAzimuthDegrees(0f), 0.01f)
        assertEquals(HudDeckSpec.AZIMUTH_DEGREES, HudPanelSlot.HUD_3.absoluteAzimuthDegrees(0f), 0.01f)
        assertEquals(HudDeckSpec.AZIMUTH_DEGREES, HudPanelSlot.HUD_4.absoluteAzimuthDegrees(0f), 0.01f)
        assertEquals(HudDeckSpec.ELEVATION_TOP_DEGREES, HudPanelSlot.HUD_1.elevationOffsetDegrees, 0.01f)
        assertEquals(HudDeckSpec.ELEVATION_TOP_DEGREES, HudPanelSlot.HUD_3.elevationOffsetDegrees, 0.01f)
        assertEquals(HudDeckSpec.ELEVATION_BOTTOM_DEGREES, HudPanelSlot.HUD_2.elevationOffsetDegrees, 0.01f)
        assertEquals(HudDeckSpec.ELEVATION_BOTTOM_DEGREES, HudPanelSlot.HUD_4.elevationOffsetDegrees, 0.01f)
    }

    @Test
    fun `整组外侧边缘必须落在中央 90 度全角之内`() {
        // 用户 2026-12-07：不用转头也要能用眼追瞄准，所以 2 ×(槽位 + 半张角) 必须 < 90°
        val outerFullAngle = 2f * (HudDeckSpec.AZIMUTH_DEGREES + HudDeckSpec.PANEL_WIDTH_DEGREES / 2f)
        assertTrue("整组全角 $outerFullAngle° 超出中央 90° 视野", outerFullAngle < 90f)
        assertEquals("整组全角应为 76°（±30° 槽位 + 8° 半张角）", 76f, outerFullAngle, 0.01f)
    }

    @Test
    fun `中央必须留出前方视野的净空`() {
        val halfWidth = HudDeckSpec.PANEL_WIDTH_DEGREES / 2f
        val halfHeight = HudDeckSpec.PANEL_HEIGHT_DEGREES / 2f
        for (slot in HudPanelSlot.entries) {
            val innerAzimuth = kotlin.math.abs(slot.azimuthOffsetDegrees) - halfWidth
            assertTrue(
                "槽位 ${slot.name} 的内侧边缘 $innerAzimuth° 会侵入中央",
                innerAzimuth >= 20f,
            )
            val innerElevation = kotlin.math.abs(slot.elevationOffsetDegrees) - halfHeight
            assertTrue(
                "槽位 ${slot.name} 的上下边缘 $innerElevation° 会侵入中央",
                innerElevation >= 8f,
            )
        }
    }

    @Test
    fun `面板正面指向眼睛`() {
        for (slot in HudPanelSlot.entries) {
            val pose = hudDeckSlotPose(eye, slot, 0f)
            val toCenter = (pose.centerM - eye).normalized()
            assertEquals(
                "槽位 ${slot.name} 的正面必须朝着眼睛",
                -1f,
                Vec3.dot(pose.toEye, toCenter),
                0.001f,
            )
            assertEquals(
                "槽位 ${slot.name} 的距离要等于常量",
                HudDeckSpec.DISTANCE_M,
                (pose.centerM - eye).length(),
                0.001f,
            )
        }
    }

    @Test
    fun `上排在上方下排在中下方`() {
        assertTrue(hudDeckSlotPose(eye, HudPanelSlot.HUD_1, 0f).centerM.y > eye.y)
        assertTrue(hudDeckSlotPose(eye, HudPanelSlot.HUD_3, 0f).centerM.y > eye.y)
        assertTrue(hudDeckSlotPose(eye, HudPanelSlot.HUD_2, 0f).centerM.y < eye.y)
        assertTrue(hudDeckSlotPose(eye, HudPanelSlot.HUD_4, 0f).centerM.y < eye.y)
    }

    @Test
    fun `上方向永远竖直且与正面正交`() {
        for (slot in HudPanelSlot.entries) {
            val pose = hudDeckSlotPose(eye, slot, 25f)
            assertEquals("上方向必须与正面正交", 0f, Vec3.dot(pose.upAxis, pose.toEye), 0.001f)
            assertTrue("上方向的 y 必须为正（不翻转）", pose.upAxis.y > 0f)
            assertEquals(1f, pose.upAxis.length(), 0.001f)
        }
    }

    @Test
    fun `整组旋转把四块面板一起转`() {
        val slot = HudPanelSlot.HUD_1
        // 槽位 −30° + 整组 30° = 0°；整组 210° ⇒ 180°
        assertEquals(0f, slot.absoluteAzimuthDegrees(30f), 0.01f)
        assertEquals(180f, slot.absoluteAzimuthDegrees(210f), 0.01f)
        // 四块的相对顺序在旋转后不变
        val azimuths = HudPanelSlot.entries.map { it.absoluteAzimuthDegrees(45f) }
        assertTrue(azimuths[0] < azimuths[1] + 0.01f)
        assertTrue(azimuths[2] > azimuths[0])
        assertTrue(azimuths[3] > azimuths[1])
    }

    @Test
    fun `球在整组中下方且比面板更低`() {
        val hub = hudDeckHubPose(eye)
        assertTrue("球必须在眼睛下方", hub.centerM.y < eye.y)
        assertEquals(HudDeckSpec.HUB_DISTANCE_M, (hub.centerM - eye).length(), 0.001f)
        assertEquals(
            "未抓取时球的方位必须等于整组方位（定位核心）",
            0f,
            hudPointerAzimuthDegrees(HudPointer(originM = eye, direction = hub.centerM - eye)),
            0.01f,
        )
        val bottomPanel = hudDeckSlotPose(eye, HudPanelSlot.HUD_2, 0f).centerM
        assertTrue(
            "球必须比下排面板更低，否则抓不到",
            hub.centerM.y < bottomPanel.y,
        )
    }

    @Test
    fun `整组转过之后球跟着转且命中跟着走`() {
        // 2026-11-04 用户拍板：球是整组定位核心，未抓取时方位 = 整组方位
        val hub = hudDeckHubPose(eye, azimuthDegrees = 40f)
        assertEquals(
            40f,
            hudPointerAzimuthDegrees(HudPointer(originM = eye, direction = hub.centerM - eye)),
            0.01f,
        )
        // 命中与摆位必须用同一个方位，否则"看得见抓不到"
        assertEquals(
            HudDeckHit.Hub,
            hudDeckPick(HudPointer(originM = eye, direction = hub.centerM - eye), deckAzimuthDegrees = 40f),
        )
        // 整组转过 40° 之后，指着**未旋转**
        // 的球方向不该再命中球（可能落在旋转后挡在那里的面板上，那不算错）
        val aimedAtUnrotatedHub =
            hudDeckPick(HudPointer(originM = eye, direction = hudDeckHubPose(eye).centerM - eye), 40f)
        assertTrue(
            "整组转过 40° 之后，未旋转的球方向不该命中球，实际=$aimedAtUnrotatedHub",
            aimedAtUnrotatedHub != HudDeckHit.Hub,
        )
    }

    @Test
    fun `拖动时球可以抬高松手后回到中下方`() {
        val raised = hudDeckHubPose(eye, azimuthDegrees = 0f, elevationDegrees = 30f)
        assertTrue("仰角 30° 的球必须在眼睛上方", raised.centerM.y > eye.y)
        assertEquals(HudDeckSpec.HUB_DISTANCE_M, (raised.centerM - eye).length(), 0.001f)
        assertTrue(
            "松手后的目标（默认仰角）必须比拖动时更低",
            hudDeckHubPose(eye).centerM.y < raised.centerM.y,
        )
    }

    @Test
    fun `抓取中球跟指针松手后回到整组中下方`() {
        val dragging =
            hudHubPlacementDegrees(
                grabbed = true,
                pointerAzimuthDegrees = 55f,
                pointerElevationDegrees = 25f,
                deckAzimuthDegrees = 40f,
            )
        assertEquals("抓取中方位跟指针", 55f, dragging.azimuthDegrees, 0.01f)
        assertEquals("抓取中仰角也跟指针", 25f, dragging.elevationDegrees, 0.01f)
        val released =
            hudHubPlacementDegrees(
                grabbed = false,
                pointerAzimuthDegrees = 55f,
                pointerElevationDegrees = 25f,
                deckAzimuthDegrees = 40f,
            )
        assertEquals("松手后方位回到整组方位", 40f, released.azimuthDegrees, 0.01f)
        assertEquals("松手后仰角回到中下方", HudDeckSpec.HUB_ELEVATION_DEGREES, released.elevationDegrees, 0.01f)
    }

    @Test
    fun `拖动时的仰角有上限避免姿态退化`() {
        val straightUp =
            hudHubPlacementDegrees(
                grabbed = true,
                pointerAzimuthDegrees = 0f,
                pointerElevationDegrees = 89f,
                deckAzimuthDegrees = 0f,
                elevationLimitDegrees = 70f,
            )
        assertEquals(70f, straightUp.elevationDegrees, 0.01f)
        // 70° 时朝向玩家的四边形姿态仍可算（不退化）
        val pose = hudDeckHubPose(eye, 0f, straightUp.elevationDegrees)
        assertTrue("姿态不能是 NaN", pose.upAxis.x.isFinite() && pose.toEye.y.isFinite())
        assertEquals(HudDeckSpec.HUB_DISTANCE_M, (pose.centerM - eye).length(), 0.001f)
    }

    @Test
    fun `仰角偏移把四块一起压下去且命中跟着走`() {
        // 调试通道 `hud elevation` 只转整组方向、不改远近；命中必须用同一个偏移，
        // 否则"看得见的那块"和"打中的那块"不是同一块（HudDeckInput 的注释已写明这条契约）。
        val offset = -40f
        for (slot in HudPanelSlot.entries) {
            val base = hudDeckSlotPose(eye, slot, 0f)
            val shifted = hudDeckSlotPose(eye, slot, 0f, offset)
            assertTrue("槽位 ${slot.name} 压下去后必须更低", shifted.centerM.y < base.centerM.y)
            assertEquals(
                "偏移只改方向，距离不变",
                HudDeckSpec.DISTANCE_M,
                (shifted.centerM - eye).length(),
                0.001f,
            )
            val pointer = HudPointer(originM = eye, direction = shifted.centerM - eye)
            val hit = hudDeckPick(pointer, deckAzimuthDegrees = 0f, elevationOffsetDegrees = offset)
            assertTrue("指着压下去的 ${slot.name} 必须命中面板，实际 $hit", hit is HudDeckHit.Panel)
            assertEquals(slot, (hit as HudDeckHit.Panel).slot)
        }
    }

    @Test
    fun `面板尺寸由贴图比例派生`() {
        assertEquals("8 行版面：50 + 8×57 = 506 ≤ 512", 12.8f, HudDeckSpec.PANEL_HEIGHT_DEGREES, 0.01f)
        val expected =
            2f * HudDeckSpec.DISTANCE_M * tan(Math.toRadians(HudDeckSpec.PANEL_HEIGHT_DEGREES / 2.0)).toFloat()
        assertEquals(expected, HudDeckSpec.panelHeightMeters(), 0.001f)
    }

    @Test
    fun `角度折回落在正负一百八十度之内`() {
        assertEquals(5f, wrapDegrees(725f), 0.01f)
        assertEquals(-170f, wrapDegrees(190f), 0.01f)
        assertEquals(180f, wrapDegrees(-180f), 0.01f)
        assertEquals(-36f, wrapDegrees(-36f), 0.01f)
        assertEquals(0f, wrapDegrees(Float.NaN), 0.01f)
    }

    @Test
    fun `指着某个槽位就命中那块面板`() {
        for (slot in HudPanelSlot.entries) {
            val pointer = HudPointer(originM = eye, direction = slotDirection(slot))
            val hit = hudDeckPick(pointer, deckAzimuthDegrees = 0f)
            assertTrue("指着 ${slot.name} 应命中面板，实际 $hit", hit is HudDeckHit.Panel)
            assertEquals(slot, (hit as HudDeckHit.Panel).slot)
            assertEquals("落点应该在面板中心附近", 0.5f, hit.point.u, 0.05f)
            assertEquals(0.5f, hit.point.v, 0.05f)
        }
    }

    @Test
    fun `指着球就命中把手`() {
        val hub = hudDeckHubPose(eye)
        val hit = hudDeckPick(HudPointer(originM = eye, direction = hub.centerM - eye), 0f)
        assertEquals(HudDeckHit.Hub, hit)
    }

    @Test
    fun `看着正前方与看着身后都不命中`() {
        assertNull("中央必须空出来给前方视野", hudDeckPick(HudPointer(originM = eye, direction = Vec3.FORWARD), 0f))
        assertNull(hudDeckPick(HudPointer(originM = eye, direction = Vec3(-0f, 0f, 1f)), 0f))
    }

    @Test
    fun `整组转过之后指着原方位不再命中但指新方位命中`() {
        val slot = HudPanelSlot.HUD_1
        val oldDirection = slotDirection(slot, deckAzimuthDegrees = 0f)
        val newDirection = slotDirection(slot, deckAzimuthDegrees = 30f)
        assertNull(
            "转到 30° 后原来的方位已经没有面板",
            hudDeckPick(HudPointer(originM = eye, direction = oldDirection), deckAzimuthDegrees = 30f),
        )
        val hit = hudDeckPick(HudPointer(originM = eye, direction = newDirection), deckAzimuthDegrees = 30f)
        assertTrue(hit is HudDeckHit.Panel && hit.slot == slot)
    }
}

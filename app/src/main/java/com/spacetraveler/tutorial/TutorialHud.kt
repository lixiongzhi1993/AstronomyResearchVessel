package com.spacetraveler.tutorial

import android.graphics.Canvas
import android.graphics.Paint
import com.pico.spatial.core.ecs.resource.TextureResource
import com.spacetraveler.hud.HudCelestialMode
import com.spacetraveler.hud.HudCelestialPage
import com.spacetraveler.hud.HudDeckRasterizer
import com.spacetraveler.hud.HudInventoryItem
import com.spacetraveler.hud.HudInventoryLayout
import com.spacetraveler.hud.HudInventoryPage
import com.spacetraveler.hud.HudPanelContent
import com.spacetraveler.hud.HudPanelSlot
import com.spacetraveler.hud.HudSceneContext
import com.spacetraveler.hud.hudChainText
import com.spacetraveler.hud.hudFlightPageOf
import com.spacetraveler.hud.hudInventoryPageOf
import com.spacetraveler.hud.hudLocationPageOf
import com.spacetraveler.hud.hudSystemBodiesOf
import com.spacetraveler.universe.SolarSystem

internal val Cue.inventoryChoice: HudInventoryItem?
    get() = when (this) {
        Cue.GETTABLET -> HudInventoryItem.TABLET
        Cue.GETCHART -> HudInventoryItem.STAR_MAP
        Cue.GEAR -> HudInventoryItem.COCKPIT_GEAR
        else -> null
    }

/** 复用四屏内容、格位与光栅器。进舱前不读取飞行状态，示例天区使用项目太阳系。 */
internal fun Cue.previewPage(): HudPanelContent? = when (this) {
    Cue.LOCATION -> HudPanelContent(HudPanelSlot.HUD_1, hudLocationPageOf(
        "hud-1 · 位置与航线  /  示例", hudChainText(listOf(null, "银河系", "太阳系", "地球")),
        "—", null, null, targetLocked = false, hasTarget = false))
    Cue.CELESTIAL -> HudPanelContent(HudPanelSlot.HUD_2, HudCelestialPage(
        "hud-2 · 天文结构  /  示例", HudCelestialMode.SYSTEM, "太阳系",
        bodies = hudSystemBodiesOf(SolarSystem.SYSTEM), use3dModel = false))
    Cue.FLIGHT -> HudPanelContent(HudPanelSlot.HUD_3,
        hudFlightPageOf("hud-3 · 载具状态  /  示例", "飞船", "—", null))
    Cue.INVENTORY, Cue.GETTABLET, Cue.GETCHART, Cue.GEAR -> HudPanelContent(HudPanelSlot.HUD_4,
        hudInventoryPageOf("hud-4 · 物品", HudSceneContext.SHIP_CABIN, emptySet(),
            inventoryChoice?.let { "点按「${it.shipLabel}」" }))
    else -> null
}

internal fun HudDeckRasterizer.previewTexture(page: HudPanelContent, choice: HudInventoryItem?): TextureResource {
    val bitmap = render(page)
    try {
        if (choice != null) {
            val index = (page.page as HudInventoryPage).entries.indexOfFirst { it.item == choice }
            if (index >= 0) {
                val rect = HudInventoryLayout.cellRect(index)
                val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFFFFD36A.toInt()
                    style = Paint.Style.STROKE
                    strokeWidth = 5f
                }
                Canvas(bitmap).drawRoundRect(rect.u0 * bitmap.width + 4f, rect.v0 * bitmap.height + 3f,
                    rect.u1 * bitmap.width - 4f, rect.v1 * bitmap.height - 3f, 12f, 12f, border)
            }
        }
        return TextureResource.create(bitmap)
    } finally {
        bitmap.recycle()
    }
}

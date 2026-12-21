package com.spacetraveler.tablet

import com.spacetraveler.hud.HudCelestialMode
import com.spacetraveler.hud.HudCelestialPage
import com.spacetraveler.hud.HudCelestialVisual
import com.spacetraveler.hud.HudGalaxyVisual
import com.spacetraveler.hud.hudBodyVisualOf
import com.spacetraveler.hud.hudSystemBodiesOf
import com.spacetraveler.math.AstronomicalUnit
import com.spacetraveler.navsphere.NavTargetReadout
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.PlanetarySystemSources
import com.spacetraveler.universe.SystemSkyLayout
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import java.util.Locale

/** 距离文本与模型共用身份。眼位与朝向不参与距离采样。 */
internal class TargetProjection {
    private var id: String? = null
    private var parent: String? = null
    private var sampledAt = 0L
    private var language: Any? = null
    var page: HudCelestialPage? = null
        private set
    var text: NavTargetReadout? = null
        private set

    fun update(
        target: WarpTarget?, system: PlanetarySystem?, language: Any, now: Long,
        shortName: (String) -> String, distance: (WarpTarget) -> String?,
    ) {
        if (target == null) {
            id = null
            text = null
            page = null
            return
        }
        val changed = target.id != id || parent != target.parentId || this.language != language
        if (!changed && now - sampledAt in 0 until HUD_TARGET_DISTANCE_REFRESH_NANOS) return
        if (changed) {
            id = target.id
            parent = target.parentId
            this.language = language
            page = modelOf(target, system)
        }
        val remaining = distance(target)
        text = NavTargetReadout(shortName(target.name), remaining ?: "—")
        // 刚进系等几何就绪，首个有效读数不必再等五秒。
        sampledAt = if (remaining == null) now - HUD_TARGET_DISTANCE_REFRESH_NANOS + 250_000_000L else now
    }

    private fun modelOf(target: WarpTarget, system: PlanetarySystem?): HudCelestialPage {
        val mode = when (target.kind) {
            WarpTargetKind.GALAXY_CLUSTER -> HudCelestialMode.CLUSTER
            WarpTargetKind.GALAXY -> HudCelestialMode.GALAXY
            WarpTargetKind.PLANETARY_SYSTEM -> HudCelestialMode.SYSTEM
            else -> HudCelestialMode.BODY
        }
        val visual = if (mode == HudCelestialMode.BODY) {
            val planet = system?.planets?.firstOrNull { it.name == target.id }
            val base = hudBodyVisualOf(target.kind, planet?.kind)
            if (planet == null) base else {
                val tint = SystemSkyLayout.tintOf(planet)
                fun channel(n: Float) = (255 * n).toInt().coerceIn(0, 255)
                base.copy(bodyTintArgb = (0xff shl 24) or (channel(tint.red) shl 16) or
                    (channel(tint.green) shl 8) or channel(tint.blue))
            }
        } else HudCelestialVisual(galaxy = HudGalaxyVisual.SPIRAL, seed = target.id.hashCode().toLong())
        val bodies = if (mode == HudCelestialMode.SYSTEM) {
            hudSystemBodiesOf(PlanetarySystemSources.systemOf(target.id))
        } else emptyList()
        return HudCelestialPage("驾驶", mode, target.name, visual = visual, bodies = bodies)
    }
}

internal fun remainingAuText(au: Double): String {
    val km = au.coerceAtLeast(0.0) * AstronomicalUnit.KM_PER_AU
    return when {
        km < 1 -> String.format(Locale.US, "%.0f m", km * 1000)
        km < 1_000_000 -> String.format(Locale.US, "%,.1f km", km)
        else -> String.format(Locale.US, "%.5f AU", au)
    }
}

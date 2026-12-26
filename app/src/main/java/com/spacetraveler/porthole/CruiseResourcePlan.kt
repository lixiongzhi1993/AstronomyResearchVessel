package com.spacetraveler.porthole

import android.util.Log
import com.spacetraveler.math.Vec3
import com.spacetraveler.navigation.LoadingPace
import com.spacetraveler.navigation.SystemCruiseState
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.platform.RenderReserve
import com.spacetraveler.platform.ResourceSubmissions
import com.spacetraveler.surface.TerrainHeightField
import com.spacetraveler.surface.TerrainRelief
import com.spacetraveler.surface.adapter.AppearanceAssets
import com.spacetraveler.surface.adapter.BodySkinAtlasTextures
import com.spacetraveler.surface.adapter.SkinLibrary

/** 一个活动驾驶场景，一个稳定目标。显示代号不是生成行星的身份。 */
internal class CruiseResourcePlan {
    private var system = ""
    private var label: String? = null
    private var since = 0L
    private var requested = false
    private var source: ProxyBodySource? = null
    private var catalog: List<ProxyBodySource>? = null

    fun reset() {
        label = null
        catalog = null
        source = null
        requested = false
        clear()
    }

    fun update(
        systemId: String, id: String?, waypoint: String?, sources: List<ProxyBodySource>, assets: AppearanceAssets?,
        relief: ((String, BodyScale) -> TerrainRelief)?, now: Long,
    ) {
        SkinLibrary.system = systemId
        if (system != systemId || label != id || catalog !== sources) {
            catalog = sources
            system = systemId
            label = id
            since = now
            requested = false
            source = id?.let { name -> sources.firstOrNull { it.label == name } }
            current = null
            BodySkinAtlasTextures.select(source?.body?.skinKey)
        }
        val item = source ?: return
        if (requested) {
            current?.takeIf { it.source === item }?.waypoint = waypoint
            return
        }
        if (now - since < 1_000_000_000L || assets == null ||
            !RenderReserve.enabled || !assets.catalogReady
        ) return
        val body = item.body
        val file = assets.globalFile(body)
        if (file == null) {
            val field = if (relief == null) TerrainHeightField.forBody(body)
                else TerrainHeightField.forBody(body, relief = relief(item.label, body))
            BodySkinAtlasTextures.anticipate(field, body, item.profile.displacementEnabled)
        } else if (!assets.preparing(file) && !assets.prefetch(body)) return
        requested = true
        val pending = if (file == null) {
            { BodySkinAtlasTextures.pending(body.skinKey) }
        } else {
            { assets.preparing(file) }
        }
        current = Ticket(system, item, waypoint, now, if (file == null) 36.0 else 22.0, pending)
        Log.i("SpaceTraveler", "SKIN-PLAN: system=$system target=$id path=${file ?: "procedural"} pending=${pending()}")
    }

    private class Ticket(
        val system: String, val source: ProxyBodySource, var waypoint: String?, val started: Long, val expected: Double,
        val pending: () -> Boolean,
    ) {
        var logged = false
        var forecastAt = 0.0
    }

    companion object {
        private var current: Ticket? = null

        fun clear() {
            current = null
            BodySkinAtlasTextures.select(null)
        }

        /** 仅在自动驾驶仍控制本站、飞船朝向目标、工作确实未完成时延长时间常数。 */
        fun pace(base: Double, system: String, waypoint: String?, ship: SystemCruiseState, forward: Vec3): Double {
            val job = current ?: return base
            if (waypoint == null || system != job.system || (waypoint != job.waypoint && waypoint != job.source.label)) return base
            val elapsed = (System.nanoTime() - job.started) / 1e9
            val pending = job.pending()
            if (elapsed >= 45 || !RenderReserve.enabled || !pending) {
                current = null
                Log.i("SpaceTraveler", "SKIN-PLAN: release target=$waypoint elapsed=$elapsed pending=$pending reserve=${RenderReserve.enabled}")
                return base
            }
            val center = job.source.centerAu
            val dx = center.x - ship.xAu
            val dy = center.y - ship.yAu
            val dz = center.z - ship.zAu
            val distance = kotlin.math.sqrt(dx*dx + dy*dy + dz*dz)
            val cosine = (dx * forward.x + dy * forward.y + dz * forward.z) / distance
            val expected = job.expected + if (ResourceSubmissions.busy()) 5.0 else 0.0
            if (elapsed >= job.forecastAt) {
                job.forecastAt = elapsed + 5.0
                val eta = LoadingPace.secondsToBoundary(base, distance, job.source.radiusAu, cosine)
                if (eta != null) {
                    val slack = eta - (expected - elapsed).coerceAtLeast(0.0)
                    Log.i("SpaceTraveler", "SKIN-ETA: target=$waypoint elapsed=$elapsed eta=$eta slack=$slack")
                }
            }
            val seconds = LoadingPace.seconds(base, distance, job.source.radiusAu, elapsed, expected, cosine, true)
            if (seconds > base && !job.logged) {
                job.logged = true
                Log.i("SpaceTraveler", "SKIN-PLAN: cap target=$waypoint T=$seconds base=$base elapsed=$elapsed")
            }
            return seconds
        }
    }
}

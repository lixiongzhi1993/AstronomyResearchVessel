package com.spacetraveler.porthole

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.pico.spatial.core.ecs.resource.MeshResource
import com.spacetraveler.platform.PendingResource
import com.spacetraveler.universe.DeepSkyCatalog
import com.spacetraveler.universe.SkyLayerRadii
import com.spacetraveler.universe.SkyNebula
import com.spacetraveler.universe.SkyStarPlacement
import com.spacetraveler.universe.SkyStarSpeckle
import com.spacetraveler.universe.StarCatalog
import com.spacetraveler.universe.adapter.PERIPHERAL_STAR_MAGNITUDE_LIMIT
import com.spacetraveler.universe.adapter.createDeepSkyMesh
import com.spacetraveler.universe.adapter.createProceduralStarPointMesh
import com.spacetraveler.universe.adapter.createStarHaloMesh
import com.spacetraveler.universe.adapter.createStarPointMesh
import java.util.concurrent.Executors

/**
 * 每个天空只有一个在途层。SDK 6.2.8 允许在后台 createWithMeshModel。
 * 工作线程只访问输入快照和自己新建的资源，已有网格、实体和共享缓存都归空间线程。
 */
internal class SkyLayerPreload(private val radiusM: Float) {
    private data class Key(val layer: SharedSkyLayer, val galaxy: String?, val brightness: Float)

    class Built(val mesh: MeshResource, val elapsedMs: Long)

    private val pending = PendingResource<Key, Built>(worker) { stale ->
        Handler(Looper.getMainLooper()).post { runCatching { stale.mesh.close() } }
    }
    private var current: Key? = null

    fun clear(layer: SharedSkyLayer? = null) {
        if (layer != null && current?.layer != layer) return
        current = null
        pending.clear()
    }

    /** null 只表示等待。后台错误交给原有的分层退避，不在帧线程重算。 */
    fun poll(
        layer: SharedSkyLayer,
        stars: StarCatalog?,
        objects: DeepSkyCatalog?,
        galaxy: String?,
        brightness: Float,
    ): Result<Built>? {
        val key = Key(
            layer,
            galaxy.takeIf { layer == SharedSkyLayer.PROCEDURAL_STARS },
            if (layer == SharedSkyLayer.DEEP_SKY) brightness else 1f,
        )
        if (current != key) {
            clear()
            current = key
            pending.request(key) {
                val start = SystemClock.elapsedRealtime()
                val radius = SkyLayerRadii.starPointRadiusM(radiusM)
                val mesh = when (layer) {
                    SharedSkyLayer.STAR_POINTS -> createStarPointMesh(checkNotNull(stars), radius)
                    SharedSkyLayer.STAR_HALOS -> createStarHaloMesh(checkNotNull(stars), SkyLayerRadii.haloRadiusM(radiusM))
                    SharedSkyLayer.STAR_POINTS_LIGHT -> createStarPointMesh(
                        catalog = checkNotNull(stars), radiusM = radius,
                        magnitudeLimit = PERIPHERAL_STAR_MAGNITUDE_LIMIT, name = "StarPointsLight",
                    )
                    SharedSkyLayer.DEEP_SKY -> createDeepSkyMesh(
                        checkNotNull(objects), SkyLayerRadii.deepSkyRadiusM(radiusM), key.brightness,
                    )
                    SharedSkyLayer.PROCEDURAL_STARS -> {
                        // 入队后若 LRU 已淘汰该星系，在工作线程重取，不能堵住后续层。
                        val id = checkNotNull(key.galaxy)
                        val specks = SkyStarSpeckle.specks(
                            seed = SkyNebula.seedOf(id), field = SkyStarPlacement.fieldOf(id),
                        )
                        createProceduralStarPointMesh(specks, radius)
                    }
                }
                val built = Built(checkNotNull(mesh), SystemClock.elapsedRealtime() - start)
                Log.i("SpaceTraveler", "SKY-PREPARE: ${layer.label} 星系=${key.galaxy} 后台=${built.elapsedMs}ms")
                built
            }
        }
        val result = pending.take(key) ?: return null
        current = null
        return result
    }

    private companion object {
        val worker = Executors.newSingleThreadExecutor { Thread(it, "SkyLayerPrepare").apply { isDaemon = true } }
    }
}

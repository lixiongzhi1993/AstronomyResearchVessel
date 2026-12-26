package com.spacetraveler.surface.adapter

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.Resource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.spacetraveler.platform.PendingResource
import com.spacetraveler.platform.ResourceSubmissions
import java.util.concurrent.Executors

internal fun createSkyDiscMesh(name: String): MeshResource =
    MeshResource.createWithMeshModel(createPlanetDiscMeshModel(), planetDiscBoundingBox(), name)

/** 同一主舱或独立舷窗世界内只读共享。位姿、光向、纹理端口和材质仍由每颗行星分别持有。 */
internal class SkyDiscGeometry(
    val disc: MeshResource,
    val halo: MeshResource,
    val ring: TextureResource,
) : AutoCloseable {
    val valid: Boolean get() = disc.valid && halo.valid && ring.valid

    override fun close() {
        runCatching { ring.close() }
        runCatching { halo.close() }
        runCatching { disc.close() }
    }
}

/**
 * 随主舱或独立舷窗世界预备一份固定的圆面和临边光晕。只有工作线程注册未绑定资源。
 * 没赶上首次展示或创建失败时，调用方沿用原来逐件创建的路径。
 */
internal class SkyDiscPreload : AutoCloseable {
    private val pending = PendingResource<Unit, SkyDiscGeometry>(worker) { stale -> main.post { stale.close() } }
    private var requested = false
    private var finished = false
    private var ready: SkyDiscGeometry? = null
    val geometry: SkyDiscGeometry?
        get() {
            // 开场装配可能先于第一次星空更新，接收已经完成的结果，无需等待。
            advance()
            return ready?.takeIf { it.valid }
        }

    fun advance() {
        if (finished) return
        if (!requested) {
            if (!PlanetSurfaceShaderSurface.isWarmReady()) return
            requested = true
            pending.request(Unit) { prepare() }
        }
        val result = pending.take(Unit) ?: return
        finished = true
        ready = result.onFailure {
            Log.w(TAG, "SURFACE-DISC: 公用网格预备失败，沿用逐件创建", it)
        }.getOrNull()
        if (ready != null) Log.i(TAG, "SURFACE-DISC: 圆面和定向光晕资源就绪")
    }

    override fun close() {
        finished = true
        pending.clear()
        ready?.close()
        ready = null
    }

    private companion object {
        const val TAG = "SpaceTraveler"
        val worker = Executors.newSingleThreadExecutor { Thread(it, "ST-DiscPrepare").apply { isDaemon = true } }
        val main = Handler(Looper.getMainLooper())

        fun prepare(): SkyDiscGeometry {
            val owned = ArrayList<Resource>(3)
            fun <T : Resource> keep(resource: T): T {
                owned.add(resource)
                resource.toGlobal()
                check(resource.valid)
                return resource
            }
            val bitmap = buildHaloRingBitmap(PLANET_HALO_TEXTURE_PX, directional = true)
            try {
                // 三件合在一起才可借用。拆成三次排队会在两个小网格之间等待整幅天图注册。
                return ResourceSubmissions.register("PlanetDisc") {
                    val disc = keep(createSkyDiscMesh("PlanetDisc"))
                    val halo = keep(createHaloMesh("PlanetHalo"))
                    val ring = keep(TextureResource.create(bitmap))
                    SkyDiscGeometry(disc, halo, ring)
                }
            } catch (failure: Throwable) {
                main.post { owned.forEach { resource -> runCatching { resource.close() } } }
                throw failure
            } finally {
                bitmap.recycle()
            }
        }
    }
}

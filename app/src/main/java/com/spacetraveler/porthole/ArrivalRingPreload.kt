package com.spacetraveler.porthole

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.pico.spatial.core.ecs.resource.TextureResource
import com.spacetraveler.blackhole.BlackHoleGlowPaths
import com.spacetraveler.platform.PendingResource
import com.spacetraveler.star.adapter.PLACEHOLDER_TEXTURE_SIZE_PX
import com.spacetraveler.star.adapter.createAccretionRingTexture
import com.spacetraveler.star.adapter.createStarSurfaceTexture
import com.spacetraveler.universe.ArrivalPreloadTimeout
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.SkyBodyKind
import com.spacetraveler.universe.centerBodySurfaceOf
import java.util.concurrent.Executor

/** 飞行期间预取黑洞的过渡吸积环和阴影盘。一次最多暂存下一颗，已绑定的由星体层持有。 */
internal class ArrivalRingPreload(worker: Executor) {
    private val discard: (TextureResource) -> Unit = { stale ->
        Handler(Looper.getMainLooper()).post { runCatching { stale.close() } }
    }
    private val pending = PendingResource<Long, TextureResource>(worker, discard)
    private val shadow = PendingResource<Long, TextureResource>(worker, discard)
    private var target: Long? = null
    private var startedMs = 0L

    /** 空间线程每帧轮询。首帧只派工，完成后才允许在后续帧挂载。 */
    fun ready(lead: SkyBody?): Boolean {
        if (lead == null || lead.kind != SkyBodyKind.BLACK_HOLE) {
            clear()
            return true
        }
        val seed = starSeedOf(lead.label)
        val now = SystemClock.elapsedRealtime()
        if (target != seed) {
            startedMs = now
            target = seed
            pending.request(seed) {
                createAccretionRingTexture(BlackHoleGlowPaths.BAKED_TEXTURE_SIZE_PX, seed)
            }
            // 黑洞的阴影盘外观只取决于中心种子，与上一行星系的恒星温度无关。
            shadow.request(seed) {
                val surface = checkNotNull(centerBodySurfaceOf(lead, seed))
                createStarSurfaceTexture(PLACEHOLDER_TEXTURE_SIZE_PX, surface.appearance)
            }
            return false
        }
        if (pending.ready(seed) && shadow.ready(seed)) return true
        if (!ArrivalPreloadTimeout.overdue(startedMs, now)) return false
        Log.w("SpaceTraveler", "ARRIVAL-PRELOAD: 黑洞预取超时，允许星体层降级")
        return true
    }

    /** 在吸积环前单独移交阴影盘。失败沿用普通摆位的占位路径。 */
    fun takeShadow(seed: Long): TextureResource? {
        if (target != seed) return null
        val texture = shadow.take(seed)?.getOrNull() ?: return null
        if (!texture.valid) {
            discard(texture)
            return null
        }
        Log.i("SpaceTraveler", "ARRIVAL-PRELOAD: 已接收阴影盘 seed=${java.lang.Long.toHexString(seed)}")
        return texture
    }

    /** 普通摆位没有预取，返回 null。预取异常交给现有星体层降级与退避，禁止帧内重算。 */
    fun take(seed: Long): TextureResource? {
        if (target != seed) return null
        val result = pending.take(seed)
        clear()
        val texture = checkNotNull(result) { "吸积环预取超时" }.getOrThrow()
        check(texture.valid) { "吸积环预取句柄已失效" }
        Log.i("SpaceTraveler", "ARRIVAL-PRELOAD: 已接收吸积环 seed=${java.lang.Long.toHexString(seed)}")
        return texture
    }

    fun clear() {
        if (target == null) return
        pending.clear()
        shadow.clear()
        target = null
    }
}

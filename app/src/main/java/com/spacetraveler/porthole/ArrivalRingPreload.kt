package com.spacetraveler.porthole

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.pico.spatial.core.ecs.resource.TextureResource
import com.spacetraveler.blackhole.BlackHoleGlowPaths
import com.spacetraveler.platform.PendingResource
import com.spacetraveler.star.adapter.createAccretionRingTexture
import com.spacetraveler.universe.ArrivalPreloadTimeout
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.SkyBodyKind
import java.util.concurrent.Executor

/** 飞行期间把黑洞的过渡吸积环也纳入预取。一次最多暂存下一颗，已绑定的由星体层持有。 */
internal class ArrivalRingPreload(worker: Executor) {
    private val pending = PendingResource<Long, TextureResource>(worker) { stale ->
        Handler(Looper.getMainLooper()).post { runCatching { stale.close() } }
    }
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
            return false
        }
        if (pending.ready(seed)) return true
        if (!ArrivalPreloadTimeout.overdue(startedMs, now)) return false
        Log.w("SpaceTraveler", "ARRIVAL-PRELOAD: 吸积环超时，允许星体层降级")
        return true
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
        target = null
    }
}

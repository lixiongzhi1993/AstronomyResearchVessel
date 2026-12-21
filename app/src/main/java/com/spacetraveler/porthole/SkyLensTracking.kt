package com.spacetraveler.porthole

import com.spacetraveler.blackhole.GravitationalLens
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.toDoubleVec3
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.SkyBodyKind

/** 只按天体身份与光学参数更新，透镜引用同时作为异步提交凭据。 */
internal class SkyLensTracking {
    private var lastUpdateMs = 0L
    private var center = Vec3.ZERO
    private var angle = 0f
    var lens: GravitationalLens? = null
        private set
    private var owner: String? = null

    fun clear(): Boolean {
        owner = null
        val active = lens != null
        lens = null
        return active
    }

    enum class Change { NONE, CHECK_LAYERS, WARP, RESTORE }

    fun sample(body: SkyBody?, now: Long, busy: Boolean = false): Change {
        val id = body?.let { it.bodyId ?: it.label }
        val continuing = lens != null && owner == id
        if (body == null || body.kind != SkyBodyKind.BLACK_HOLE ||
            !body.halfAngleDegrees.isFinite() || body.halfAngleDegrees < (if (continuing) 1.6f else 2f)
        ) return if (clear()) Change.RESTORE else Change.NONE

        // 换目标时立即作废旧回调，等在途批次释放后再计算。
        if (busy && !continuing && clear()) return Change.RESTORE
        if (busy || (continuing && now - lastUpdateMs < 100L)) return Change.NONE
        val lengthSquared = body.direction.lengthSquared()
        if (!lengthSquared.isFinite() || lengthSquared < 1e-8f) return Change.NONE
        lastUpdateMs = now
        val direction = body.direction.normalized()
        val theta = body.halfAngleDegrees
        if (continuing && Vec3.dot(center, direction) >= 0.99999f &&
            kotlin.math.abs(theta - angle) <= angle * 0.025f
        ) return Change.CHECK_LAYERS
        // 本体是朝眼的平面圆盘。传入半角由 asin(R / D) 求得，实际轮廓是 atan(R / D)。
        val apparent = kotlin.math.atan(kotlin.math.sin(Math.toRadians(theta.toDouble())))
        lens = GravitationalLens.of(direction.toDoubleVec3(), apparent)
            ?: return Change.NONE
        owner = id
        center = direction
        angle = theta
        return Change.WARP
    }
}

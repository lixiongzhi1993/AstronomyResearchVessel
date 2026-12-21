package com.spacetraveler.musicbox.orbit

import com.spacetraveler.math.Vec3
import kotlin.math.abs

/** 只保存玩家实际放置的轨道。位置相对乐器，召唤位置改变时仍适用。 */
internal object OrbitSnapshot {
    fun encode(plane: OrbitPlane, phase: Float): String = with(plane) {
        listOf(radiusM, directionSign, phase, normal.x, normal.y, normal.z,
            basisX.x, basisX.y, basisX.z).joinToString(",")
    }

    fun decode(text: String?): OrbitPlane? {
        val v = text?.split(',')?.map { it.toFloatOrNull() ?: return null } ?: return null
        if (v.size != 9 || !v.all { it.isFinite() }) return null
        val radius = v[0]
        if (radius != OrbitSlots.radiusOf(OrbitSlots.nearestSlot(radius)) || abs(v[1]) != 1f) return null
        val n = Vec3(v[3], v[4], v[5])
        val x = Vec3(v[6], v[7], v[8])
        if (abs(n.length() - 1f) > 0.001f || abs(x.length() - 1f) > 0.001f ||
            abs(Vec3.dot(n, x)) > 0.001f) return null
        return OrbitPlane(n, radius, v[2], v[1], x, Vec3.cross(n, x).normalized())
    }
}

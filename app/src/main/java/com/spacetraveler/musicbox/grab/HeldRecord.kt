package com.spacetraveler.musicbox.grab

import com.spacetraveler.math.Vec3
import com.spacetraveler.musicbox.hologram.HologramGeometry
import com.spacetraveler.musicbox.orbit.OrbitSlots

/** 保持手与球心的初始偏移。松手帧可能已经换了控制手，只使用握持期间的采样。 */
internal class HeldRecord(val id: String, palmM: Vec3, center: Vec3, nowMs: Long) {
    private val offsetM = center - palmM
    private var lastMs = nowMs
    private var lastMovementMs = nowMs
    var centerM = center
        private set
    var velocityMps = Vec3.ZERO
        private set

    fun drag(palmM: Vec3, nowMs: Long) {
        val next = palmM + offsetM
        val dt = (nowMs - lastMs) / 1000f
        // GripHold 松手去抖期间可能重复最后一个坐标，保留短时推动，停稳后归零。
        if (dt > 0f && next != centerM) {
            velocityMps = (next - centerM) / dt
            lastMovementMs = nowMs
        } else if (nowMs - lastMovementMs > 300L) {
            velocityMps = Vec3.ZERO
        }
        centerM = next
        lastMs = nowMs
    }

    enum class Destination { TABLET, PLAYER, NEITHER }

    /** 只在真实松手时调用。两个区域可以重叠，平板先于轨道。 */
    fun destination(tabletM: Vec3?, playerM: Vec3?): Destination = when {
        HologramGeometry.canPutBack(centerM, tabletM) -> Destination.TABLET
        playerM != null && OrbitSlots.isInsideBoundary(centerM - playerM) -> Destination.PLAYER
        else -> Destination.NEITHER
    }

    fun pickSlot(originM: Vec3, oldRadiusM: Float, occupied: Set<Int>): Int? =
        OrbitSlots.pickSlot(centerM.distanceTo(originM), occupied - OrbitSlots.nearestSlot(oldRadiusM))
}

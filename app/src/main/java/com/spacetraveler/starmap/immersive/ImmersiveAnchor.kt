package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3

/** 星图根实体的位姿。眼位、射线和双手都用这个逆变换进入立方体坐标。 */
data class ImmersiveAnchor(val centerM: Vec3, val rotation: FlightQuat = FlightQuat.IDENTITY) {
    constructor(centerM: Vec3, yawRadians: Float) : this(centerM, FlightQuat.fromAxisAngle(Vec3.UP, yawRadians))
    private val inverse = rotation.conjugate()

    fun localPoint(pointM: Vec3): Vec3 = inverse.rotate(pointM - centerM)

    fun localRay(ray: ImmersivePickRay) =
        ImmersivePickRay(localPoint(ray.originM), inverse.rotate(ray.direction))

    fun localHand(hand: ImmersiveHand) =
        hand.copy(positionM = localPoint(hand.positionM), forward = hand.forward?.let(inverse::rotate))
}

package com.spacetraveler.tutorial

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import kotlin.math.abs
import kotlin.math.sqrt

/** 只读指代查询，使用内容空间的米制稳定视线。不注入点击，也不改驾驶锁定。 */
internal class TutorialRay(val eye: Vec3, direction: Vec3) {
    val ray = direction.normalized()
    var id: String? = null
        private set
    var distanceM = Float.POSITIVE_INFINITY
        private set

    fun offer(answer: String, meters: Float) {
        if (meters > 0f && meters < distanceM) {
            distanceM = meters
            id = answer
        }
    }

    fun sphere(answer: String, center: Vec3, radius: Float) {
        if (radius <= 0f || ray.lengthSquared() < .5f) return
        val offset = center - eye
        val depth = Vec3.dot(ray, offset)
        val square = radius * radius - (offset.lengthSquared() - depth * depth)
        if (square < 0f || depth <= 0f) return
        val first = depth - sqrt(square)
        offer(answer, if (first > 0f) first else depth + sqrt(square))
    }

    /** 先逆旋到局部盒再求交，避免平板倾斜时挡住旁边的物体。人站在星图内时取离开面。 */
    fun box(answer: String, center: Vec3, half: Vec3, rotation: FlightQuat = FlightQuat.IDENTITY) {
        val inverse = rotation.conjugate()
        val o = inverse.rotate(eye - center)
        val d = inverse.rotate(ray)
        var near = Float.NEGATIVE_INFINITY
        var far = Float.POSITIVE_INFINITY
        fun clip(origin: Float, dir: Float, extent: Float): Boolean {
            if (abs(dir) < .00001f) return abs(origin) <= extent
            val first = (-extent - origin) / dir
            val last = (extent - origin) / dir
            near = maxOf(near, minOf(first, last))
            far = minOf(far, maxOf(first, last))
            return far > 0f && near <= far
        }
        if (clip(o.x, d.x, half.x) && clip(o.y, d.y, half.y) && clip(o.z, d.z, half.z))
            offer(answer, if (near > 0f) near else far)
    }
}

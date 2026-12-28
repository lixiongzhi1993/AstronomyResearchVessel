package com.spacetraveler.warp

import com.spacetraveler.flight.FlightState
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.drive.ThrottleTier
import kotlin.math.sqrt

/**
 * Exposure along the apparent rearward flow on the celestial sphere. The optical axis
 * is in sky coordinates, never in head space. Work from the unmodified buffer each time.
 */
internal class WarpScenery private constructor(val axis: Vec3, val strength: Float) {
    companion object {
        /** 星尘按船体速度流动。过站短暂停船时仍用船头作为光轴。传入天球系姿态。 */
        fun axisOf(skyState: FlightState): Vec3 {
            val velocity = skyState.velocityInBodyKmPerSecond()
            val speed = velocity.length()
            return if (speed.isFinite() && speed > 1e-6f) {
                skyState.shipAttitude.rotate(velocity / speed).normalized()
            } else {
                skyState.headingDirection()
            }
        }

        fun of(direction: Vec3, strength: Float): WarpScenery? {
            val n = direction.lengthSquared()
            if (!n.isFinite() || n < 1e-8f || !strength.isFinite() || strength <= 0f) return null
            return WarpScenery(direction.normalized(), strength.coerceAtMost(1f))
        }
    }

    /** 局部网格变形之后还会乘 layerToSky，因此先逆转轴。每批次每层只转一次。 */
    fun inLayer(layerToSky: FlightQuat): WarpScenery =
        if (layerToSky == FlightQuat.IDENTITY) this
        else WarpScenery(layerToSky.conjugate().rotate(axis).normalized(), strength)

    fun similar(other: WarpScenery) =
        Vec3.dot(axis, other.axis) > .99995f && (strength == other.strength ||
            (kotlin.math.abs(strength - other.strength) < .005f &&
                other.strength * ThrottleTier.jumpTiers.size % 1f != 0f))

    /** Bend panorama rays without changing their depth or moving either pole. */
    fun panorama(source: FloatArray, output: FloatArray) {
        for (i in source.indices step 3) {
            val x = source[i]
            val y = source[i + 1]
            val z = source[i + 2]
            val r2 = x*x + y*y + z*z
            val shift = sqrt(r2) * .13f * strength
            val dx = x - axis.x * shift
            val dy = y - axis.y * shift
            val dz = z - axis.z * shift
            val scale = sqrt(r2 / (dx*dx + dy*dy + dz*dz).coerceAtLeast(1e-15f))
            output[i] = dx * scale
            output[i+1] = dy * scale
            output[i+2] = dz * scale
        }
    }

    /** Retain UV orientation for galaxies and halos. Give small untextured stars a fading tip. */
    fun trails(source: FloatArray, original: IntArray, output: IntArray, textured: Boolean) {
        original.copyInto(output)
        for (i in source.indices step 12) {
            val x = (source[i] + source[i+3] + source[i+6] + source[i+9]) * .25f
            val y = (source[i+1] + source[i+4] + source[i+7] + source[i+10]) * .25f
            val z = (source[i+2] + source[i+5] + source[i+8] + source[i+11]) * .25f
            val r = sqrt(x*x + y*y + z*z)
            if (r < 1e-6f) continue
            val dot = (x*axis.x + y*axis.y + z*axis.z) / r
            // Negative projection of the forward vector onto the local tangent plane.
            val tx = x/r * dot - axis.x
            val ty = y/r * dot - axis.y
            val tz = z/r * dot - axis.z
            val sin2 = tx*tx + ty*ty + tz*tz
            if (sin2 < 1e-6f) continue
            val shift = r * .13f * strength
            val cx = x - axis.x * shift
            val cy = y - axis.y * shift
            val cz = z - axis.z * shift
            val scale = r / sqrt(cx*cx + cy*cy + cz*cz)
            // 法平面投影和顶点投影各引入一次 sin(θ)，原式在朝前的窗内只剩亚像素。
            // 实心星核改用 s(2−s)，前后极点仍无尾迹，正侧面保留原最大长度。
            val sine = sqrt(sin2).coerceAtMost(1f)
            val profile = if (textured) sin2 else sine * (2f - sine)
            val gain = strength * (if (textured) 3.5f else 12f) * (profile / sin2)
            var extent = 0f
            for (v in i until i+12 step 3) {
                val offset = (source[v]-x)*tx + (source[v+1]-y)*ty + (source[v+2]-z)*tz
                extent = maxOf(extent, kotlin.math.abs(offset))
            }
            // Limit the angular footprint of large diffuse galaxies.
            val stretch = minOf(gain, .045f * strength * r / extent.coerceAtLeast(1e-8f))
            for (v in i until i+12 step 3) {
                val dx = source[v]-x
                val dy = source[v+1]-y
                val dz = source[v+2]-z
                val offset = dx*tx + dy*ty + dz*tz
                val tail = (offset + extent) * stretch
                val k = v / 3 * 4
                output[k] = (cx*scale + dx + tx*tail).toRawBits()
                output[k+1] = (cy*scale + dy + ty*tail).toRawBits()
                output[k+2] = (cz*scale + dz + tz*tail).toRawBits()
                if (!textured && offset > 0f) {
                    val brightness = 1f - (offset / extent * profile * strength).coerceIn(0f, 1f)
                    val rgba = original[k+3]
                    var faded = 0
                    for (bit in 0..24 step 8) {
                        faded = faded or ((((rgba ushr bit) and 255) * brightness).toInt() shl bit)
                    }
                    output[k+3] = faded
                }
            }
        }
    }
}

package com.spacetraveler.musicbox.body

import com.spacetraveler.math.Vec3
import com.spacetraveler.star.StarSurfaceDisc
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.SkyBodyKind
import com.spacetraveler.universe.centerBodySurfaceOf
import com.spacetraveler.universe.kelvinToRgb
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** 复用舷窗的光谱和球面噪声。自发光表面不烘焙固定阴面，也不把亮度当作地形。 */
internal object StellarBake {
    fun pixels(descriptor: BodyDescriptor, width: Int): IntArray {
        val temperature = requireNotNull(descriptor.stellarTemperatureK)
        val (r, g, b) = kelvinToRgb(temperature.toFloat())
        val kind = SkyBodyKind.valueOf(descriptor.identity.bodyClass)
        val body = SkyBody(Vec3.FORWARD, 0f, r, g, b, kind, descriptor.identity.originBodyLabel)
        val star = requireNotNull(centerBodySurfaceOf(body, descriptor.appearance.seed, temperature)).appearance
        val rgb = FloatArray(3)
        fun channel(i: Int) = StarSurfaceDisc.channelByte(StarSurfaceDisc.encode(rgb[i], srgbEncoded = true))
        fun sample(x: Double, y: Double, z: Double): Int {
            StarSurfaceDisc.colorInto(x, y, z, star, rgb, mu = 1f)
            return (0xff shl 24) or (channel(0) shl 16) or (channel(1) shl 8) or channel(2)
        }

        val pixels = IntArray(width * width / 2)
        if (star.granulationAmplitude == 0f && star.spotCoverage == 0f) {
            pixels.fill(sample(0.0, 0.0, 1.0))
            return pixels
        }
        val step = 2 * PI / width
        val east = DoubleArray(width) { sin((it + 0.5) * step - PI) }
        val front = DoubleArray(width) { cos((it + 0.5) * step - PI) }
        for (row in 0 until width / 2) {
            val lat = PI / 2 - (row + 0.5) * step
            val y = sin(lat)
            val radius = cos(lat)
            for (col in 0 until width) {
                pixels[row * width + col] = sample(east[col] * radius, y, front[col] * radius)
            }
        }
        return pixels
    }
}

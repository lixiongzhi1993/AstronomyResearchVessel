package com.spacetraveler.musicbox.body

import com.spacetraveler.celestial.color.LinearColor
import com.spacetraveler.celestial.ring.RingBand
import com.spacetraveler.celestial.ring.RingSystemSpec
import com.spacetraveler.star.AccretionRing
import java.nio.ByteBuffer
import java.util.Base64
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.sin
import kotlin.math.sqrt

/** 256 个径向样点保留环缝，16 个周向样点保留弧段。固定长度，导入时无需解码外来图片。 */
data class BodyRing(val spec: RingSystemSpec, val argb: String) {
    init {
        require(validMap(argb))
        require(spec.innerRadius >= 0 && spec.outerRadius.isFinite())
    }

    fun pixels(): IntArray {
        val pixels = IntArray(WIDTH * HEIGHT)
        ByteBuffer.wrap(Base64.getDecoder().decode(argb)).asIntBuffer().get(pixels)
        return pixels
    }

    /** 让整圈落在封面内。后半圈被球遮挡，前半圈按原图透明度覆盖。 */
    fun frame(disc: IntArray, size: Int): IntArray {
        val image = pixels()
        val center = (size - 1) / 2.0
        val scale = spec.outerRadius * 1.04 / center
        val span = spec.outerRadius - spec.innerRadius
        return IntArray(size * size) { i ->
            val x = (i % size - center) * scale
            val y = (i / size - center) * scale
            val inside = x * x + y * y <= 1
            val body = if (inside) {
                val col = ((x + 1) * center + 0.5).toInt()
                val row = ((y + 1) * center + 0.5).toInt()
                disc[row * size + col]
            } else 0
            val z = y / sin(TILT)
            val u = (sqrt(x * x + z * z) - spec.innerRadius) / span
            if (u !in 0.0..1.0 || (inside && y < 0)) return@IntArray body
            val row = ((atan2(x, z) / (2 * PI) + 1) * HEIGHT).toInt() % HEIGHT
            val top = image[row * WIDTH + (u * (WIDTH - 1)).toInt()]
            if (!inside) return@IntArray top
            val alpha = top ushr 24
            fun blend(shift: Int) = (((top ushr shift and 255) * alpha +
                (body ushr shift and 255) * (255 - alpha)) / 255) shl shift
            (255 shl 24) or blend(16) or blend(8) or blend(0)
        }
    }

    companion object {
        const val WIDTH = 256
        const val HEIGHT = 16
        const val TILT = 24.0 * PI / 180
        private const val BYTES = WIDTH * HEIGHT * 4

        fun validMap(value: String): Boolean =
            value.length == (BYTES + 2) / 3 * 4 &&
                runCatching { Base64.getDecoder().decode(value).size == BYTES }.getOrDefault(false)

        fun capture(spec: RingSystemSpec, pixels: IntArray): BodyRing {
            require(pixels.size == WIDTH * HEIGHT)
            val buffer = ByteBuffer.allocate(BYTES)
            buffer.asIntBuffer().put(pixels)
            return BodyRing(spec, Base64.getEncoder().encodeToString(buffer.array()))
        }

        fun fromDescriptor(descriptor: BodyDescriptor): BodyRing? {
            val rings = descriptor.rings ?: return null
            descriptor.ringArgb?.let { return BodyRing(rings, it) }
            // 旧配方只含各环带的颜色与透明度。
            val pixels = IntArray(WIDTH * HEIGHT) { i ->
                val radius = rings.innerRadius + (i % WIDTH + 0.5) * (rings.outerRadius - rings.innerRadius) / WIDTH
                val angle = 360.0 * (i / WIDTH + 0.5) / HEIGHT
                val band = rings.bands.firstOrNull { band ->
                    radius in band.innerRadius..band.outerRadius && band.sectors.any {
                        it.isFullCircle || ((angle - it.startDegrees) % 360 + 360) % 360 <= it.spanDegrees
                    }
                } ?: return@IntArray 0
                val rgb = LinearColor.packDisplaySrgb(band.color.r, band.color.g, band.color.b)
                ((band.opacity * 255).toInt() shl 24) or (rgb and 0xffffff)
            }
            return capture(rings, pixels)
        }

        /** 黑洞仅在模型自身画吸积盘，舱内不对文字或其他天体施加引力透镜。 */
        fun accretion(seed: Long): BodyRing {
            val band = RingBand(1.01, 2.5, 0.01, LinearColor(1.0, 0.55, 0.2))
            return capture(RingSystemSpec(listOf(band), seed = seed), IntArray(WIDTH * HEIGHT) { i ->
                val r = 0.404f + 0.596f * (i % WIDTH + 0.5f) / WIDTH
                val a = 2 * PI * (i / WIDTH + 0.5) / HEIGHT
                val level = sqrt(AccretionRing.intensityAt(r, a, seed))
                ((255 * level).toInt() shl 24) or 0xff0000 or
                    ((120 + 110 * level).toInt() shl 8) or (55 + 125 * level).toInt()
            })
        }
    }
}

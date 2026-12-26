package com.spacetraveler.universe

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

/** 在本机 JVM 对比完整运行时像素，不把主机耗时当成头显帧时间。 */
class SkyBakeQualityTest {
    private val id = "chart:group/10009/g0"

    private fun bake(r: Double, h: Double, a: Double): IntArray {
        val order = GalaxySkyBakeOrder.following(id, r, h, a)
        return renderGalaxySkyPixels(
            InteriorSkyRadianceSource.of(id, order.parameters), 2048, 1024, 128, 64, SkyNebula.seedOf(id),
            report = { println("SKY-TEST $r $h $a $it") },
        )
    }

    @Test
    fun compareThinDiskStepsAndWarmPixels() {
        val start = bake(8.15, 0.0, 0.0)
        fun luminance(p: Int) = .2126 * (p shr 16 and 255) + .7152 * (p shr 8 and 255) + .0722 * (p and 255)
        fun difference(r: Double, h: Double, a: Double): Double {
            val next = bake(r, h, a)
            var sum = 0.0
            var area = 0.0
            for (row in 0 until 1024) {
                val weight = sin(PI * (row + .5) / 1024.0)
                for (x in 0 until 2048) {
                    val i = row * 2048 + x
                    sum += weight * abs(luminance(next[i]) - luminance(start[i]))
                }
                area += 2048 * weight
            }
            println("SKY-MAD r=$r h=$h a=$a diff=${sum / area} pixels=${next.contentHashCode()}")
            return sum / area
        }
        assertTrue(difference(8.15, .10, 0.0) < difference(8.15, .40, 0.0))
        assertTrue(difference(8.00, 0.0, 0.0) < difference(7.85, 0.0, 0.0))
        assertTrue(difference(8.15, 0.0, 5.0) > 0)
        assertArrayEquals(start, bake(8.15, 0.0, 0.0))
    }

    @Test
    fun busySlicesLeaveTimeForFramesAndStillMakeProgress() {
        assertEquals(0L, skyBakePauseNanos(1_999_999L))
        assertEquals(6_000_000L, skyBakePauseNanos(2_000_000L))
        assertEquals(9_000_000L, skyBakePauseNanos(3_000_000L))
        assertEquals(12_000_000L, skyBakePauseNanos(Long.MAX_VALUE))

        val order = GalaxySkyBakeOrder.following(id, 8.15, .2, 35.0)
        val source = InteriorSkyRadianceSource.of(id, order.parameters)
        var checks = 0
        val buffers = SkyBakeBuffers {
            checks += 1
            true
        }
        val expected = renderGalaxySkyPixels(source, 64, 32, 8, 4, 0L)
        assertArrayEquals(expected, renderGalaxySkyPixels(source, 64, 32, 8, 4, 0L, buffers = buffers))
        assertTrue(checks >= 8 * 4 + 32)
    }

    @Test
    fun packedUpscaleMatchesFloatReferenceAtSeamAndPoles() {
        val random = java.util.Random(17)
        for (w in listOf(1, 3, 128, 1024)) {
            val h = max(1, w / 2)
            val pixels = IntArray(w * h) { random.nextInt() }
            val reuse = IntArray(w * h * 4)
            assertSame(reuse, upscaleDouble(pixels, w, h, reuse))
            assertArrayEquals(upscaleBilinearArgb(pixels, w, h, 2 * w, 2 * h), reuse)
        }
    }

    @Test
    fun returningToThePreviousTextureTakesOwnershipWithoutReupload() {
        val closed = mutableListOf<Int>()
        val history = SkyTextureHistory<Int> { closed += it }
        history.remember("a", 1)
        history.remember("b", 2)
        assertEquals(1, history.take("a"))
        assertFalse("a" in history)
        history.remember("c", 3)
        history.remember("d", 4)
        assertEquals(listOf(2), closed)
        history.clear()
        history.clear()
        assertEquals(listOf(2, 3, 4), closed)
    }
}

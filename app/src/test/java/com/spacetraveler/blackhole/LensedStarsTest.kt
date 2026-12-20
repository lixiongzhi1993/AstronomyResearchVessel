package com.spacetraveler.blackhole

import com.spacetraveler.math.DoubleVec3
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

class LensedStarsTest {
    private val axis = DoubleVec3(0.0, 0.0, 1.0)
    private val lens = GravitationalLens.of(axis, Math.toRadians(10.0))!!

    private fun stars(beta: Double, count: Int = 1, halo: Boolean = false): LensedStars {
        val c = DoubleVec3(sin(beta), 0.0, cos(beta))
        val x = DoubleVec3(cos(beta), 0.0, -sin(beta)) * 0.001
        val y = DoubleVec3(0.0, 0.001, 0.0)
        val quad = listOf(c-x-y, c+x-y, c+x+y, c-x+y)
        val positions = FloatArray(12 * count) {
            val p = quad[it / 3 % 4]
            when (it % 3) { 0 -> p.x; 1 -> p.y; else -> p.z }.toFloat()
        }
        return LensedStars(positions, ByteArray(16 * count) { (0x11 * (it % 4 + 1)).toByte() }, halo)
    }

    private fun IntArray.point(i: Int) = DoubleVec3(
        Float.fromBits(this[4*i]).toDouble(),
        Float.fromBits(this[4*i+1]).toDouble(),
        Float.fromBits(this[4*i+2]).toDouble(),
    )

    @Test fun `主像沿等角距小圆延伸并收尖 厚度不放大 星心与天图同向`() {
        val beta = 0.072
        val stars = stars(beta)
        stars.warp(lens)
        assertEquals(1, stars.arcCount)
        val v = stars.warped
        for (i in 1..3) assertEquals(v.point(0), v.point(i))
        val center = v.point(0)
        assertEquals(cos(beta + lens.deflection(beta)), center.z, 1e-6)
        val tip = v.point(4)
        assertEquals(tip, v.point(5))
        assertEquals(0, v[4 * 4 + 3])
        assertEquals(stars.original[3], v[8 * 4 + 3])
        assertTrue(tip.x < center.x)
        assertEquals(center.z, tip.z, 1e-6)
        assertTrue(abs(tip.y) > 0.003)
        assertTrue(v.point(8).distanceTo(v.point(9)) < 0.002)
        assertTrue(v.point(12).y * tip.y < 0.0)
        val once = v.copyOf()
        repeat(100) { stars.warp(lens) }
        assertArrayEquals(once, stars.warped)
    }

    @Test fun `背面逐位不动 退场与重入无残影 轴心有限`() {
        val stars = stars(0.072)
        val initial = stars.original.copyOf()
        stars.warp(lens)
        stars.warp(GravitationalLens.of(-axis, 0.1)!!)
        assertArrayEquals(initial, stars.original)
        assertArrayEquals(initial, stars.warped)
        assertEquals(0, stars.arcCount)
        val pole = stars(0.0)
        pole.warp(lens)
        assertArrayEquals(pole.original, pole.warped)
    }

    @Test fun `强场大星表的顶点和索引有界 晕圈不扩容`() {
        val count = 17000
        val stars = stars(0.072, count)
        stars.warp(lens)
        assertEquals(1024, stars.arcCount)
        assertEquals(count * 4 + 10240, stars.vertexCount)
        val indices = stars.indices(IntArray(count * 6))
        assertTrue(indices.all { it in 0 until stars.vertexCount })
        val halo = stars(0.072, halo = true)
        halo.warp(lens)
        assertEquals(4, halo.vertexCount)
        assertEquals(0, halo.arcCount)
        assertTrue(halo.warped.point(0).distanceTo(halo.warped.point(1)) > 0.002)
    }

    @Test fun `强场短弧槽耗尽时原网格也沿切线弯曲 两端渐隐且亮心未丢失`() {
        val stars = stars(0.072, count = 2)
        stars.warp(lens)
        assertEquals(1, stars.arcCount)
        val v = stars.warped
        val center = (v.point(4) + v.point(6)) * 0.5
        assertTrue(center.distanceTo(v.point(0)) < 1e-6)
        assertTrue(v.point(4).distanceTo(v.point(6)) < 0.002)
        for (i in listOf(5, 7)) {
            assertTrue(v.point(i).x < center.x)
            assertEquals(center.z, v.point(i).z, 1e-6)
            assertTrue(abs(v.point(i).y) > 0.003)
            assertEquals(0, v[i * 4 + 3])
            assertEquals(stars.original[3], v[(i - 1) * 4 + 3])
        }
        assertEquals(-v.point(5).y, v.point(7).y, 1e-6)
    }

    @Test fun `光子环局部亚像素采样不覆盖整图也不侵入阴影中心`() {
        val size = 128
        val g = BlackHoleLensPixels.bakeGeometry(size)!!
        assertTrue(g.edges.size in 1 until size * size / 3)
        assertTrue(g.edges.any { e -> (0..9 step 3).count { e.samples[it] > 0 } in 1..3 })
        val pixels = BlackHoleLensPixels.shade(g, 42L)!!
        assertEquals(0, pixels[size / 2 * size + size / 2])
    }
}

package com.spacetraveler.porthole

import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.math.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class StarDustUploadBoundsTest {
    private fun box(x: Float = 0f, y: Float = 0f, z: Float = 0f, half: Float = 3f) =
        BoundingBox(Vector3(x, y, z), Vector3(half, half, half))

    @Test
    fun `相邻格来回切换只装一次且保持同一实例`() {
        val first = starDustUploadBounds(box(), null)
        assertEquals(3.5f, first.halfExtent.x, 0f)
        repeat(500) { frame ->
            val shift = if (frame % 2 == 0) 0.5f else -0.5f
            assertSame(first, starDustUploadBounds(box(shift, -shift, shift), first))
        }
    }

    @Test
    fun `任一面越界都要重装并且只从实际边界扩展`() {
        val first = starDustUploadBounds(box(), null)
        for (shift in listOf(-1f, 1f)) {
            for (required in listOf(box(shift), box(y = shift), box(z = shift), box(half = 4f))) {
                val next = starDustUploadBounds(required, first)
                assertNotSame(first, next)
                assertEquals(starDustUploadBounds(required, null), next)
            }
        }
    }

    @Test
    fun `整墙窗缩小后收紧剔除范围`() {
        val large = starDustUploadBounds(box(half = 8f), null)
        val small = starDustUploadBounds(box(half = 1f), large)
        assertNotSame(large, small)
        assertEquals(1.5f, small.halfExtent.z, 0f)
    }

    @Test
    fun `飞行和窗体移动时始终保守覆盖且任一面最多多包三格`() {
        val random = Random(127)
        var installed: BoundingBox? = null
        fun offset() = random.nextInt(-5, 6) * 0.5f
        fun half() = random.nextInt(1, 18) * 0.5f
        fun checkFace(diff: Float, spare: Float) {
            assertTrue(spare >= abs(diff))
            assertTrue(spare + abs(diff) <= 1.5f)
        }
        repeat(4096) {
            val center = Vector3(offset(), offset(), offset())
            val size = Vector3(half(), half(), half())
            val target = starDustUploadBounds(BoundingBox(center, size), installed)
            checkFace(target.center.x - center.x, target.halfExtent.x - size.x)
            checkFace(target.center.y - center.y, target.halfExtent.y - size.y)
            checkFace(target.center.z - center.z, target.halfExtent.z - size.z)
            installed = target
        }
    }
}

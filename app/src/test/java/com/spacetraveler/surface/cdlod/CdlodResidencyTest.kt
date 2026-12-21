package com.spacetraveler.surface.cdlod

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.surface.SurfaceFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.cos
import kotlin.math.sin

/** BUG-0387：缓存必须等价于从零选级，且不能将一次部分失败当成已经驻留。 */
class CdlodResidencyTest {
    /** 地球半径（米），与真机停靠场景同尺度。 */
    private val radiusM = 6_371_000.0

    /** 5 米停靠，天体固定系 +Z 轴。 */
    private val docked = DoubleVec3(0.0, 0.0, radiusM + 5.0)

    /** 非轴向落点：模拟 AU 反算导致的体固坐标尾差；解锁后同样的差值不能吞掉。 */
    @Test
    fun `given docked roundoff when taking off then immediately resume precise selection`() {
        val stream = CdlodInstanceStreamer(721619L, radiusM)
        val position = DoubleVec3(0.043, 0.048, 0.998).normalized() * (radiusM + 5.0)
        val drift = position.copy(z = position.z + 0.00001)
        assertTrue(stream.syncInstances(position, docked = true) { true })
        assertTrue(stream.syncInstances(drift, docked = true) { error("停靠尾差触发重选") })
        assertTrue(stream.syncInstances(drift) { it == stream.frameInstances(drift) })
        assertTrue(stream.syncInstances(position) { it == stream.frameInstances(position) })
        assertTrue(stream.syncInstances(position, docked = true) { true })
        assertTrue(stream.syncInstances(position.copy(z = position.z + 1.0), docked = true) { true })
        assertEquals(5L, stream.selectionCount)
        assertEquals(1L, stream.reuseCount)
    }

    @Test
    fun `given docked ship when frames repeat then select and upload once`() {
        val stream = CdlodInstanceStreamer(721619L, radiusM)
        val frame = SurfaceFrame(DoubleVec3.AXIS_Z, radiusM, 0.0)
        assertTrue(stream.syncInstances(docked) { it.isNotEmpty() })
        repeat(240) {
            assertTrue(stream.syncInstances(CdlodView(frame, 5.0).cameraBodyM) { error("静止重复提交") })
        }
        assertEquals(1L, stream.selectionCount)
        assertEquals(240L, stream.reuseCount)
    }

    @Test
    fun `given motion when crossing a seam or taking off then match fresh selection exactly`() {
        val stream = CdlodInstanceStreamer(721619L, radiusM)
        val positions = listOf(docked, docked.copy(x = 0.0001), docked.copy(z = radiusM + 100.0),
            DoubleVec3(1.0, 0.0, 1.0).normalized() * (radiusM + 5.0), docked)
        for (camera in positions) {
            val expected = stream.frameInstances(camera)
            assertTrue(stream.syncInstances(camera) { it == expected })
        }
        assertEquals(positions.size.toLong(), stream.selectionCount)
    }

    @Test
    fun `given partial upload failure when returning to previous camera then repair before reuse`() {
        val stream = CdlodInstanceStreamer(721619L, radiusM)
        assertTrue(stream.syncInstances(docked) { true })
        assertFalse(stream.syncInstances(docked.copy(x = 80.0)) { false })
        assertTrue(stream.syncInstances(docked) { true })
        stream.invalidateResidency()
        assertTrue(stream.syncInstances(docked) { true })
        assertEquals(4L, stream.selectionCount)
        assertEquals(0L, stream.reuseCount)
    }

    @Test
    fun `given headset jitter inside two degrees when docked then reuse the same selection`() {
        val stream = CdlodInstanceStreamer(721619L, radiusM)
        val ahead = DoubleVec3(1.0, 0.0, 0.0)
        val jitterRad = Math.toRadians(0.5)
        val jittered = DoubleVec3(cos(jitterRad), 0.0, sin(jitterRad))
        val turned = DoubleVec3(0.0, 1.0, 0.0)
        assertTrue(stream.syncInstances(docked, ahead, docked = true) { true })
        assertTrue(stream.syncInstances(docked, jittered, docked = true) { error("0.5° 抖动不应重选") })
        assertTrue(stream.syncInstances(docked, turned, docked = true) { it.isNotEmpty() })
        assertEquals(2L, stream.selectionCount)
        assertEquals(1L, stream.reuseCount)
    }

    /** 负的干地和过岸 morph 都必须保留邻点，不得只看细点是否在海平面下。 */
    @Test
    fun `given coastline when skipping underwater slopes then sample both geometric endpoints first`() {
        val shader = File("../editor-asset/src/main/res3d/probe/Sources/Assets/cdlodVertex.glsl")
            .readText().replace(Regex("""\s+"""), "")
        assertTrue(shader.contains("sampleCount==4&&passIndex>0?(passIndex==1?3:passIndex-1):passIndex"))
        assertTrue(shader.contains("if(sampleIndex==1&&hasWater>0.5){if(sampleCount==3)heights.w=heights.x;" +
            "if(mix(heights.x,heights.w,morphK)<0.0)break;"))
        assertTrue(shader.contains("vec3n=dir;if(!(hasWater>0.5&&h<0.0))"))
    }
}

package com.spacetraveler.surface

import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.surface.adapter.createPlanetSurfaceQuadMeshModel
import com.spacetraveler.surface.adapter.planetSurfaceQuadBoundingBox
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * GPU 窗面四边形包围盒的回归锁（BUG-0118 的第二层防线，KB C77 / BUG-0164）。
 *
 * ## 为什么这条盒子同时管两件事
 *
 * 1. **视锥剔除**：盒偏小会把整扇窗面判掉，症状是"舷窗里什么都没有"；
 * 2. **`inputs:space = "object"` 的原点**：着色器里的 `fragPos` 以**盒心**为原点，
 *    盒心一偏，`fragPos` 整体平移（BUG-0118：x 正常、y 整片饱和，盘面只剩一条边）。
 *
 * 所以盒心必须严格落在实体原点，且必须关于原点对称 —— 这两条任意一条不满足，
 * 画面都会错，而且**不报任何错**。
 */
class PlanetQuadBoundsTest {

    @Test
    fun `窗面四边形盒心必须在实体原点`() {
        val box = planetSurfaceQuadBoundingBox()
        assertTrue(
            "窗面四边形盒心必须在原点，实测 center=(${box.center.x}, ${box.center.y}, ${box.center.z})",
            abs(box.center.x) <= TOLERANCE &&
                abs(box.center.y) <= TOLERANCE &&
                abs(box.center.z) <= TOLERANCE,
        )
    }

    @Test
    fun `窗面四边形盒必须关于原点对称`() {
        // 对称 = 盒心在原点；这条单独写一遍，是为了在有人把盒心改回 min 角点时，
        // 失败信息直接指向"对称"这个设计约束，而不是让人去猜剔除为什么失效。
        val box = planetSurfaceQuadBoundingBox()
        assertTrue(
            "窗面四边形盒必须正负对称（中心在原点），实测中心 x=${box.center.x}",
            abs(box.center.x) <= TOLERANCE && abs(box.center.z) <= TOLERANCE,
        )
    }

    @Test
    fun `窗面四边形盒必须包住单位四边形的每个顶点`() {
        val model = createPlanetSurfaceQuadMeshModel()
        val box = planetSurfaceQuadBoundingBox()
        assertBoxContains(model.positions.toList(), box, "窗面四边形包围盒")
    }

    @Test
    fun `深度方向的半尺寸必须为正`() {
        // 零厚度的盒子在掠射角下会被判成不可见（整扇窗面消失，且与"材质没绑上"同症状）
        val box = planetSurfaceQuadBoundingBox()
        assertTrue("窗面四边形盒的 Z 半尺寸必须为正，实测 ${box.halfExtent.z}", box.halfExtent.z > 0f)
    }

    /** 断言 [positions] 里每个点都落在 [box] 内。 */
    private fun assertBoxContains(positions: List<Vector3>, box: BoundingBox, label: String) {
        positions.forEach { point ->
            assertTrue(
                "$label 漏了 X：点 x=${point.x} 中心 x=${box.center.x} 半尺寸 ${box.halfExtent.x}",
                abs(point.x - box.center.x) <= box.halfExtent.x + TOLERANCE,
            )
            assertTrue(
                "$label 漏了 Y：点 y=${point.y} 中心 y=${box.center.y} 半尺寸 ${box.halfExtent.y}",
                abs(point.y - box.center.y) <= box.halfExtent.y + TOLERANCE,
            )
            assertTrue(
                "$label 漏了 Z：点 z=${point.z} 中心 z=${box.center.z} 半尺寸 ${box.halfExtent.z}",
                abs(point.z - box.center.z) <= box.halfExtent.z + TOLERANCE,
            )
        }
    }

    private companion object {
        /** 容纳浮点误差（单位四边形是 ±0.5 量级，1e-4 足够）。 */
        const val TOLERANCE = 1e-4f
    }
}

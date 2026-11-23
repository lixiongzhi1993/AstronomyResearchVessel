package com.spacetraveler.porthole

import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.surface.adapter.atmosphereDomeMeshModel
import com.spacetraveler.surface.adapter.cloudDomeMeshModel
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 地面天空穹顶包围盒的回归锁（BUG-0164）。
 *
 * ## 为什么这个盒子值一条测试
 *
 * SDK 的 `BoundingBox` 构造参数是「**中心 + 半尺寸**」，不是「min + max」。
 * 曾有写法把 `(-r, -r, -r)` 当中心传进去，盒实际落到 `(-2r .. 0)³` ——
 * 球心（= 实体原点 = 窗内相机）只贴在盒的一个角上。实体不带旋转时这个错盒仍与视锥
 * 相交，画面看起来正常；一旦给穹顶写 `ENU → Stage` 的四元数（贴地域必备），
 * 平台把这颗错盒再转一次就整个落到视锥外，**整颗穹顶零像素**，
 * 表现是"贴地窗内天空不随昼夜变化"（见 `docs/bugs/BUG-0164-*.md`）。
 *
 * 现象本身只能在画面里取证，但**"盒心必须落在实体原点、盒必须包住全部顶点"**
 * 是纯函数可判的，所以锁在这里：下次谁再改成 min/max 语义，JVM 单测先失败，
 * 不用等模拟器截图。
 *
 * 锁的是"盒心 = 原点"而**不是**"盒包住原点"：旧错盒 `(-2r..0)³` 的边界恰好穿过原点，
 * 只断言"包含球心"会被它蒙过去（实测确认过这条歧义）。
 */
class AtmosphereDomeBoundsTest {

    @Test
    fun `天空穹顶包围盒的盒心必须是实体原点`() {
        val box = atmosphereDomeBoundingBox(atmosphereDomeMeshModel(DOME_RADIUS_M))
        assertCenteredOnOrigin(box.center, box.halfExtent, "天空穹顶包围盒")
    }

    @Test
    fun `天空穹顶包围盒必须包住每个顶点`() {
        val model = atmosphereDomeMeshModel(DOME_RADIUS_M)
        val box = atmosphereDomeBoundingBox(model)
        model.positions.forEach { vertex ->
            assertContains(
                Triple(vertex.x, vertex.y, vertex.z),
                box.center,
                box.halfExtent,
                "天空穹顶包围盒漏了顶点",
            )
        }
    }

    @Test
    fun `云穹顶共用同一个盒函数且盒心也必须在原点`() {
        // 云穹顶走的是同一条建件路径（`PortholeSpace.buildDome`），也就共用这一个盒函数。
        // 它顶点数是天空穹顶的四倍（128 × 96），所以单独跑一遍：万一将来两边拆开，
        // 这条会先失败，而不是等到"云层整层不见"。
        val model = cloudDomeMeshModel(radiusM = DOME_RADIUS_M, seed = 884843L)
        val box = atmosphereDomeBoundingBox(model)
        assertCenteredOnOrigin(box.center, box.halfExtent, "云穹顶包围盒")
        model.positions.forEach { vertex ->
            assertContains(
                Triple(vertex.x, vertex.y, vertex.z),
                box.center,
                box.halfExtent,
                "云穹顶包围盒漏了顶点",
            )
        }
    }

    @Test
    fun `空模型给非零退化盒且盒心仍在原点`() {
        val emptyModel =
            MeshModel(
                positions = emptyList(),
                triangleIndices = emptyList(),
                normals = emptyList(),
                colors = emptyList(),
                uv0 = emptyList(),
            )
        val box = atmosphereDomeBoundingBox(emptyModel)
        // 零尺寸盒会被平台当成"不在视锥内"整件剔掉，所以退化档也必须给正半尺寸
        assertTrue("退化盒半尺寸必须为正（实测 x=${box.halfExtent.x}）", box.halfExtent.x > 0f)
        assertCenteredOnOrigin(box.center, box.halfExtent, "退化包围盒")
    }

    /** 断言盒心落在实体原点（穹顶的球心 = 贴地时窗内相机的位置）。 */
    private fun assertCenteredOnOrigin(center: Vector3, halfExtent: Vector3, label: String) {
        assertTrue(
            "$label 的盒心必须在原点（球心 = 相机），实测 center=(${center.x}, ${center.y}, ${center.z})" +
                " 半尺寸=(${halfExtent.x}, ${halfExtent.y}, ${halfExtent.z})；" +
                "盒心偏开会让球心贴到盒角上（BUG-0164 根因）",
            abs(center.x) <= CONTAIN_TOLERANCE &&
                abs(center.y) <= CONTAIN_TOLERANCE &&
                abs(center.z) <= CONTAIN_TOLERANCE,
        )
    }

    /** 断言点 [point] 落在以 [center] 为中心、半尺寸 [halfExtent] 的轴对齐盒内。 */
    private fun assertContains(
        point: Triple<Float, Float, Float>,
        center: Vector3,
        halfExtent: Vector3,
        label: String,
    ) {
        assertTrue(
            "$label 的 X 方向漏了：点 x=${point.first} 中心 x=${center.x} 半尺寸 ${halfExtent.x}",
            abs(point.first - center.x) <= halfExtent.x + CONTAIN_TOLERANCE,
        )
        assertTrue(
            "$label 的 Y 方向漏了：点 y=${point.second} 中心 y=${center.y} 半尺寸 ${halfExtent.y}",
            abs(point.second - center.y) <= halfExtent.y + CONTAIN_TOLERANCE,
        )
        assertTrue(
            "$label 的 Z 方向漏了：点 z=${point.third} 中心 z=${center.z} 半尺寸 ${halfExtent.z}",
            abs(point.third - center.z) <= halfExtent.z + CONTAIN_TOLERANCE,
        )
    }

    private companion object {
        /** 取证用的穹顶半径（米）：与贴地时天球半径 1000 m × 0.98 同档，顶点数值量级真实。 */
        const val DOME_RADIUS_M = 980f

        /** 容纳浮点误差（米）：顶点由 `cos/sin` 乘半径算得，末位可能略超盒面。 */
        const val CONTAIN_TOLERANCE = 1e-3f
    }
}

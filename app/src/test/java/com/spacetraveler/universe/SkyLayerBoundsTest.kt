package com.spacetraveler.universe

import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.SkyTint
import com.spacetraveler.universe.adapter.OrbitRingPath
import com.spacetraveler.universe.adapter.bodyImpostorBoundingBox
import com.spacetraveler.universe.adapter.createGalaxyDiskQuadMeshModel
import com.spacetraveler.universe.adapter.createOrbitRingMeshModel
import com.spacetraveler.universe.adapter.deepSkyBoundingBox
import com.spacetraveler.universe.adapter.galaxyDiskQuadBoundingBox
import com.spacetraveler.universe.adapter.orbitRingBoundingBox
import com.spacetraveler.universe.adapter.starShellBoundingBox
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 天球各层包围盒的回归锁（BUG-0164 的第二批，KB C77）。
 *
 * ## 为什么这一批要一起锁
 *
 * `BoundingBox(中心, 半尺寸)` 的第一个参数是**中心**，不是 min 角点。项目里一度有
 * 十几处把它写成 `(-e, -e, -e)`，盒子实际落到 `(-2e .. 0)³`：盒心偏开一个边长，
 * 几何只压在盒角上。实测后果（贴地天空穹顶）是**带旋转时整颗零像素**；
 * 其余各层当时"看起来正常"，只是因为剔除恰好还没把它们判出界。
 *
 * 所以这里锁的是同一条不变式，逐层各来一遍：
 *
 * 1. **盒心 = 实体原点**（`BoundingBox` 的中心语义）；
 * 2. **盒包住每个顶点**（剔除只允许保守，不允许把可见几何判掉）。
 *
 * 只断"盒包住原点"是不够的：错盒 `(-2e..0)³` 的边界恰好穿过原点，能蒙过去
 * （这一点在 `AtmosphereDomeBoundsTest` 里已经踩过）。
 */
class SkyLayerBoundsTest {

    @Test
    fun `星点球壳的盒心必须在原点且两层共用同一个盒`() {
        val radiusM = 10f
        val box = starShellBoundingBox(radiusM)
        assertCenteredOnOrigin(box.center, box.halfExtent, "星点球壳包围盒")
        // 核心与晕圈共用同一个函数，半尺寸必须正好等于球半径（两层错位会让星点重影）
        assertTrue(
            "星点球壳半尺寸应等于半径 $radiusM，实测 (${box.halfExtent.x}, ${box.halfExtent.y}, ${box.halfExtent.z})",
            abs(box.halfExtent.x - radiusM) <= TOLERANCE &&
                abs(box.halfExtent.y - radiusM) <= TOLERANCE &&
                abs(box.halfExtent.z - radiusM) <= TOLERANCE,
        )
    }

    @Test
    fun `深空层盒心必须在原点且包住整层球壳`() {
        val radiusM = 10f
        val box = deepSkyBoundingBox(radiusM)
        assertCenteredOnOrigin(box.center, box.halfExtent, "深空层包围盒")
        // 深空四边形贴在半径 radiusM 的球壳上，最远顶点略超球面（tan 12° 的角宽），
        // 取整球时半尺寸必须 ≥ radiusM，否则球壳边缘会被剔除。
        assertTrue(
            "深空层盒半尺寸 ${box.halfExtent.x} 小于层半径 $radiusM",
            box.halfExtent.x >= radiusM - TOLERANCE &&
                box.halfExtent.y >= radiusM - TOLERANCE &&
                box.halfExtent.z >= radiusM - TOLERANCE,
        )
    }

    @Test
    fun `轨道环盒心必须在原点且包住每个顶点`() {
        val radiusM = 12f
        val path =
            OrbitRingPath(
                directions = sampleCircle(64),
                fades = List(64) { 1f },
                tint = SkyTint(0.4f, 0.7f, 1f),
                halfWidthDegrees = 0.06f,
            )
        val model = createOrbitRingMeshModel(listOf(path), radiusM)
        val box = orbitRingBoundingBox(radiusM)
        assertCenteredOnOrigin(box.center, box.halfExtent, "轨道环包围盒")
        model.positions.forEach { vertex ->
            assertContains(vertex, box.center, box.halfExtent, "轨道环包围盒漏了顶点")
        }
    }

    @Test
    fun `天体代理盒心必须在原点且半尺寸按球半径放大`() {
        val radiusM = 5f
        val box = bodyImpostorBoundingBox(radiusM)
        assertCenteredOnOrigin(box.center, box.halfExtent, "天体代理包围盒")
        // 四边形的最大顶点到球外（BODY_HALO_SCALE 放大过），所以半尺寸必须显著大于半径；
        // 这里只锁"比半径大"这个不变量，具体倍数由 BODY_BOUNDING_RADIUS_SCALE 决定。
        assertTrue(
            "天体代理盒半尺寸 ${box.halfExtent.x} 没有超过球半径 $radiusM",
            box.halfExtent.x > radiusM &&
                box.halfExtent.y > radiusM &&
                box.halfExtent.z > radiusM,
        )
    }

    @Test
    fun `星系盘四边形盒心必须在原点且包住四个顶点`() {
        val model = createGalaxyDiskQuadMeshModel()
        val box = galaxyDiskQuadBoundingBox()
        assertCenteredOnOrigin(box.center, box.halfExtent, "星系盘四边形包围盒")
        model.positions.forEach { vertex ->
            assertContains(vertex, box.center, box.halfExtent, "星系盘四边形包围盒漏了顶点")
        }
    }

    /** 断言盒心落在实体原点。 */
    private fun assertCenteredOnOrigin(center: Vector3, halfExtent: Vector3, label: String) {
        assertTrue(
            "$label 的盒心必须在原点，实测 center=(${center.x}, ${center.y}, ${center.z})" +
                " 半尺寸=(${halfExtent.x}, ${halfExtent.y}, ${halfExtent.z})；" +
                "盒心偏开会让几何贴到盒角上（KB C77 / BUG-0164）",
            abs(center.x) <= TOLERANCE &&
                abs(center.y) <= TOLERANCE &&
                abs(center.z) <= TOLERANCE,
        )
    }

    /** 断言点 [point] 落在以 [center] 为中心、半尺寸 [halfExtent] 的轴对齐盒内。 */
    private fun assertContains(
        point: Vector3,
        center: Vector3,
        halfExtent: Vector3,
        label: String,
    ) {
        assertTrue(
            "$label：点 x=${point.x} 中心 x=${center.x} 半尺寸 ${halfExtent.x}",
            abs(point.x - center.x) <= halfExtent.x + TOLERANCE,
        )
        assertTrue(
            "$label：点 y=${point.y} 中心 y=${center.y} 半尺寸 ${halfExtent.y}",
            abs(point.y - center.y) <= halfExtent.y + TOLERANCE,
        )
        assertTrue(
            "$label：点 z=${point.z} 中心 z=${center.z} 半尺寸 ${halfExtent.z}",
            abs(point.z - center.z) <= halfExtent.z + TOLERANCE,
        )
    }

    /** 赤道面上的 [count] 个等分方向（单位向量），用来造一条闭合环。 */
    private fun sampleCircle(count: Int): List<Vec3> =
        List(count) { index ->
            val angle = Math.PI * 2.0 * index / count
            Vec3(
                kotlin.math.cos(angle).toFloat(),
                0f,
                kotlin.math.sin(angle).toFloat(),
            )
        }

    private companion object {
        /** 容纳浮点误差（米）。 */
        const val TOLERANCE = 1e-3f
    }
}

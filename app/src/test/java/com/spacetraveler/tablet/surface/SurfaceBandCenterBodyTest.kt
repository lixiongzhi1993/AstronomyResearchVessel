package com.spacetraveler.tablet.surface

import com.spacetraveler.math.AstronomicalUnit
import com.spacetraveler.math.Vec3
import com.spacetraveler.navigation.SystemCruiseState
import com.spacetraveler.navigation.SystemSkyFromCruise
import com.spacetraveler.surface.ProceduralTerrainRelief
import com.spacetraveler.universe.BlackHoleTestSystem
import com.spacetraveler.universe.PlanetLanding
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.SkyBodyKind
import com.spacetraveler.universe.SolarSystem
import com.spacetraveler.universe.systemBodyTargetsOf
import kotlin.math.asin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **中心天体贴地时 T2 几何必须成立**（`BUG-0232`，2026-11-30 黑洞视界取证时发现）。
 *
 * ## 锁的是什么
 *
 * `SurfaceBandAssembly.geometryOf` 的中心天体分支曾有一条退化判据
 * `if (outward.lengthSquared() < 0.5) return null` —— 单位是 **AU**，
 * 0.5 AU² 等于把"距系心 0.71 AU 以内"全部判成"在原点"。
 * 于是恒星 / 中子星 / 白矮星 / 黑洞贴到表面时几何恒为 `null`，
 * `widestGeometryOf` 返回 `null`，T2 窗面**从未接管过任何中心天体**：
 * 日志表现为 `窗外·归属 ... 窗面=0扇 天体=无`。
 *
 * 修法是按**米**判退化（船位离系心 < 1 m 才算原点）。下面三条锁住：
 *
 * | 断言 | 破掉的后果 |
 * | --- | --- |
 * | 黑洞视界 5 m 处几何非空且半径 = `R_s` | 黑洞 T2 窗面永远不接管（回归 BUG-0232） |
 * | 恒星 5 m 处几何非空 | 光球贴地同样画不出来（P2-B7 的"光球窗面"是空头支票） |
 * | 真正的原点仍然返回 `null` | 外法线无方向，着色器会算出 NaN |
 */
class SurfaceBandCenterBodyTest {

    /** 只有一个"画家"依赖的装配器：本用例只调几何，不建 painter。 */
    private val bands =
        SurfaceBandAssembly(reliefOf = { _, body -> ProceduralTerrainRelief(body.seed) })

    /** 到系心距离（AU）→ 船位在 −Z 轴上的那个点（外法线 = −Z）。 */
    private fun shipAt(distanceAu: Double): SystemCruiseState =
        SystemCruiseState(xAu = 0.0, yAu = 0.0, zAu = -distanceAu)

    /** 与真实路径同源的天体：眼 → 中心方向 = +Z（船在 −Z）。 */
    private fun centerBody(kind: SkyBodyKind, label: String): SkyBody =
        SkyBody(
            direction = Vec3(0f, 0f, 1f),
            halfAngleDegrees = 89f,
            red = 0f,
            green = 0f,
            blue = 0f,
            kind = kind,
            label = label,
        )

    @Test
    fun `黑洞系伴星按各自的位置半径和稳定标识计算而不借主星的距离`() {
        val system = BlackHoleTestSystem.SYSTEM
        val ship = shipAt(5968.9 * 1000.0 / AstronomicalUnit.METERS_PER_AU)
        val bodies = SystemSkyFromCruise.bodiesOf(system, ship, Vec3.FORWARD)
        val targets = systemBodyTargetsOf(system, bodies, ship.distanceToStarAu())
        val centers = SystemSkyFromCruise.companionCentersLocalAuDouble(system)
        system.companions.forEachIndexed { index, companion ->
            val body = bodies.single { it.bodyId == companion.name }.copy(label = "伴星 #$index")
            val target = targets.single { it.id == companion.name }
            val duplicate = bodies.first().copy(bodyId = null, label = target.name)
            val geometry = requireNotNull(bands.targetGeometry(listOf(duplicate, body), target, system, ship))
            val distance = centers[index].distanceTo(ship.positionAuDouble())
            assertEquals(distance, geometry.distanceAu, 1e-13)
            val radius = requireNotNull(PlanetLanding.centerSurfaceRadiusAuOf(companion.kind, companion.massSolar))
            assertEquals(radius, geometry.radiusAu, 1e-16)
            assertEquals(-centers[index].x / distance, geometry.outwardDirectionUnit.x, 1e-12)
        }
        assertEquals("BH-Test A", bands.widestGeometryOf(bodies.reversed(), ship, system)?.body?.label)
    }

    @Test
    fun `白矮星光球五米处的主导表面和外法线都取自该伴星`() {
        val system = BlackHoleTestSystem.SYSTEM
        val star = system.companions.last()
        val center = SystemSkyFromCruise.companionCentersLocalAuDouble(system).last()
        val radius = requireNotNull(PlanetLanding.centerSurfaceRadiusAuOf(star.kind, star.massSolar))
        val ship = SystemCruiseState(center.x, center.y + radius + 5.0 / AstronomicalUnit.METERS_PER_AU, center.z)
        val bodies = SystemSkyFromCruise.bodiesOf(system, ship, Vec3.FORWARD)
        val geometry = requireNotNull(bands.widestGeometryOf(bodies, ship, system))
        assertEquals(star.name, geometry.body.bodyId)
        assertEquals(5.0, (geometry.distanceAu - geometry.radiusAu) * AstronomicalUnit.METERS_PER_AU, 0.001)
        assertEquals(1.0, geometry.outwardDirectionUnit.y, 1e-12)
    }

    @Test
    fun `伴星旧布局按名称识别而冲突的新标识不能借主星距离`() {
        val system = BlackHoleTestSystem.SYSTEM
        val ship = shipAt(0.00004)
        val legacy = centerBody(SkyBodyKind.NEUTRON_STAR, system.companions.first().name)
        val distance = requireNotNull(bands.geometryOf(legacy, ship, system)).distanceAu
        assertEquals(0.50000666, distance, 1e-7)
        assertNull(bands.geometryOf(legacy.copy(bodyId = "stale"), ship, system))
    }

    @Test
    fun `黑洞视界 5 m 处几何成立且半径是 R_s`() {
        val system = BlackHoleTestSystem.SYSTEM
        // 直接用 `PlanetLanding` 的接触面（与生产代码同一个数），避免测试自己造一份换算
        val contactAu = com.spacetraveler.universe.PlanetLanding
            .centerSurfaceRadiusAuOf(system.centerKind, system.centerMassSolar)!!
        val geometry =
            bands.geometryOf(
                body = centerBody(SkyBodyKind.BLACK_HOLE, "BH-Test A"),
                live = shipAt(contactAu + 5.0 / AstronomicalUnit.METERS_PER_AU),
                system = system,
            )
        assertNotNull("黑洞视界 5 m 处必须能算出 T2 几何（BUG-0232）", geometry)
        geometry!!
        assertEquals(contactAu, geometry.radiusAu, contactAu * 1e-12)
        val expectedHalfAngle = Math.toDegrees(asin((geometry.radiusAu / geometry.distanceAu).coerceIn(0.0, 1.0)))
        // `halfAngleDegrees` 是展示用的 Float（`SkyBody` 字段），误差按 1e-4 度判
        assertEquals(expectedHalfAngle, geometry.halfAngleDegrees, 1e-4)
        // R_s ≈ 8.86 km（3 M☉ 残骸）时 5 m 高度对应 asin(8860/8865) ≈ 88.08° —— 不是 90°
        assertTrue("5 m 处半角应接近 90°（实际 ${geometry.halfAngleDegrees}°）", geometry.halfAngleDegrees > 87.9)
        assertTrue("地平线方向必须朝 −Z", geometry.outwardDirectionUnit.z < -0.999)
        assertTrue("视界半径应是公里量级（< 150 km），不是 3 R_s 的发光区", contactAu * AstronomicalUnit.METERS_PER_AU < 1.5e5)
    }

    @Test
    fun `恒星光球 5 m 处几何成立`() {
        val system = SolarSystem.SYSTEM
        val contactAu = com.spacetraveler.universe.PlanetLanding
            .centerSurfaceRadiusAuOf(system.centerKind, system.centerMassSolar)!!
        val geometry =
            bands.geometryOf(
                body = centerBody(SkyBodyKind.STAR, "太阳"),
                live = shipAt(contactAu + 5.0 / AstronomicalUnit.METERS_PER_AU),
                system = system,
            )
        assertNotNull("光球贴地同样必须能画出 T2 窗面（P2-B7）", geometry)
        assertEquals(contactAu, geometry!!.radiusAu, contactAu * 1e-12)
    }

    @Test
    fun `船在系心原点时没有外法线`() {
        val system = SolarSystem.SYSTEM
        assertNull(
            "船位长度为 0 时外法线无方向，不能交出 NaN 几何",
            bands.geometryOf(
                body = centerBody(SkyBodyKind.STAR, "太阳"),
                live = SystemCruiseState(0.0, 0.0, 0.0),
                system = system,
            ),
        )
    }
}

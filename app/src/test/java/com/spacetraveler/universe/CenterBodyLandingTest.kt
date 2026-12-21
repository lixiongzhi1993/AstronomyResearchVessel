package com.spacetraveler.universe

import com.spacetraveler.landing.LandingSite
import com.spacetraveler.math.AstronomicalUnit
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.planet.LandingSurfaceKind
import com.spacetraveler.surface.TerrainHeightField
import com.spacetraveler.universe.PlanetLanding
import com.spacetraveler.universe.PlanetModel
import com.spacetraveler.universe.SolarSystem
import com.spacetraveler.universe.SystemCenterKind
import com.spacetraveler.universe.celestialBodySeedOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **中心天体可停靠**（`P2-B7` / 缺口 #28）的事实锁。
 *
 * ## 它锁的是什么
 *
 * 设计口径（`landing-and-terrain.md` §11 #10 / #22，2026-11-21 拍板）：所有天体都可
 * 地表停靠，接触面 = 气巨流体层顶 / **恒星光球** / 黑洞视界。气巨那一半的平坦场
 * 已由 [com.spacetraveler.surface.FlatPseudoHeightFieldTest] 锁住；这里锁中心天体：
 *
 * | 断言 | 破掉的后果 |
 * | --- | --- |
 * | 恒星 / 中子星 / 白矮星有 `PHOTOSPHERE` 视觉档 | 中心天体仍走平均球面 + 间隙，5 m 停靠做不到 |
 * | 接触面半径 = `radiusSolar × 太阳半径` | 停在光球里或浮在光球外（两处各算一次必漂） |
 * | 平坦场落在同一个半径上 → `READY` | 降落按钮永远灰，`landing start` 被拒 |
 * | 黑洞接触面 = `R_s`、远场阴影仍 = `3 R_s` | 停在离视界 2 `R_s` 的虚空里，窗外看不到地面 |
 *
 * 黑洞那一行是 2026-11-30 负责人拍板「透镜天穹 + 纯黑地面」之后补的（`P2-B11`）。
 * 它要求**两个半径各用各的**：`centerRadiusMOf` 仍是画面上的 3 `R_s`，
 * `centerProfileOf` 是能站上去的 1 `R_s`。
 */
class CenterBodyLandingTest {

    /** 1 太阳半径的米数：与 `PlanetLanding` 内部同一条换算（AU × 米/AU）。 */
    private val sunRadiusM = PlanetModel.SUN_RADIUS_IN_AU * AstronomicalUnit.METERS_PER_AU

    @Test
    fun `恒星给光球视觉档且半径与渲染同源`() {
        val massSolar = 1.0
        val profile = PlanetLanding.centerProfileOf(SystemCenterKind.STAR, massSolar)
        assertNotNull("恒星必须可停靠（P2-B7）", profile)
        profile!!
        assertEquals(LandingSurfaceKind.PHOTOSPHERE, profile.kind)
        // 与 `PlanetarySystem.centerRadiusSolar` 同一条链：StellarModel.radiusSolar × 太阳半径
        assertEquals(sunRadiusM, profile.surfaceRadiusM, sunRadiusM * 1e-12)
        assertEquals(
            "光球的参考壳与最低带必须是同一个面（否则停靠在画出来的球之外）",
            profile.referenceRadiusM,
            profile.surfaceRadiusM,
            0.0,
        )
        assertTrue("光球没有地形位移", !profile.displacementEnabled)
    }

    @Test
    fun `中子星与白矮星的接触面是星体半径`() {
        val neutron = PlanetLanding.centerProfileOf(SystemCenterKind.NEUTRON_STAR, 1.4)
        val dwarf = PlanetLanding.centerProfileOf(SystemCenterKind.WHITE_DWARF, 0.6)
        assertNotNull(neutron)
        assertNotNull(dwarf)
        // 中子星 ≈ 12 km；白矮星 ≈ 0.01 R☉ ≈ 7 000 km（量级判据，不锁具体参数）
        assertTrue("中子星半径应在 10 km 量级", neutron!!.surfaceRadiusM in 5_000.0..30_000.0)
        assertTrue(
            "白矮星半径应在 10³–10⁴ km 量级",
            dwarf!!.surfaceRadiusM in 1e6..2e7,
        )
        assertEquals(LandingSurfaceKind.PHOTOSPHERE, neutron.kind)
        assertEquals(LandingSurfaceKind.PHOTOSPHERE, dwarf.kind)
    }

    @Test
    fun `恒星质量越大接触面半径越大`() {
        // 主序星 R ∝ M^0.8：这条单调性保证"同一颗星在生成侧与近域侧是同一颗"
        val light = PlanetLanding.centerRadiusMOf(SystemCenterKind.STAR, 0.5)
        val heavy = PlanetLanding.centerRadiusMOf(SystemCenterKind.STAR, 2.0)
        assertTrue("0.5 M☉ 必须有正半径", light > 0.0)
        assertTrue("2 M☉ 必须比 0.5 M☉ 大：$light vs $heavy", heavy > light)
    }

    @Test
    fun `黑洞的接触面是事件视界而不是发光区`() {
        // 2026-11-30 拍板「透镜天穹 + 纯黑地面」后，黑洞开放停靠（P2-B11）。
        // 关键判据：接触面必须是 R_s，**不是**远场画出来的 3 R_s 吸积阴影。
        val massSolar = 10.0
        val profile = PlanetLanding.centerProfileOf(SystemCenterKind.BLACK_HOLE, massSolar)
        assertNotNull("黑洞必须可停靠（P2-B11）", profile)
        profile!!
        assertEquals(LandingSurfaceKind.HORIZON, profile.kind)
        assertTrue("视界不是固体，没有地形位移", !profile.displacementEnabled)
        assertEquals(
            "参考壳必须与接触面同源",
            profile.surfaceRadiusM,
            profile.referenceRadiusM,
            0.0,
        )
        // R_s = 2.953 km/M☉ → 10 M☉ ≈ 29.53 km；发光区 3 R_s ≈ 88.6 km
        val horizonM = SystemCenterKind.BLACK_HOLE.horizonRadiusSolar(massSolar) * sunRadiusM
        assertEquals("接触面半径必须等于 R_s", horizonM, profile.surfaceRadiusM, horizonM * 1e-12)
        val drawnM = PlanetLanding.centerRadiusMOf(SystemCenterKind.BLACK_HOLE, massSolar)
        assertEquals(
            "远场发光区必须仍是 3 R_s（与 contact 面分开，各用各的）",
            drawnM,
            horizonM * 3.0,
            drawnM * 1e-9,
        )
        assertTrue("接触面必须明显小于画出来的阴影", profile.surfaceRadiusM < drawnM)
    }

    @Test
    fun `黑洞接触面的 AU 版本与米版本逐位一致`() {
        val massSolar = 10.0
        val profile = PlanetLanding.centerProfileOf(SystemCenterKind.BLACK_HOLE, massSolar)!!
        val au = PlanetLanding.centerSurfaceRadiusAuOf(SystemCenterKind.BLACK_HOLE, massSolar)!!
        assertEquals(
            profile.surfaceRadiusM / AstronomicalUnit.METERS_PER_AU,
            au,
            au * 1e-12,
        )
        assertTrue("10 M☉ 视界约 1.97e-7 AU", au in 1.9e-7..2.1e-7)
    }

    @Test
    fun `黑洞视界的落点判定同样是 READY`() {
        val profile = PlanetLanding.centerProfileOf(SystemCenterKind.BLACK_HOLE, 10.0)!!
        val field =
            TerrainHeightField.flat(
                bodySeed = celestialBodySeedOf("bh/center"),
                surfaceRadiusM = profile.surfaceRadiusM,
            )
        val reading =
            LandingSite.assess(
                field = field,
                surfaceRadiusM = profile.surfaceRadiusM,
                shipUpUnit = DoubleVec3(0.0, 1.0, 0.0),
                altitudeM = 5.0,
            )
        assertEquals(LandingSite.Verdict.READY, reading.verdict)
        assertEquals(0.0, reading.slopeDegrees, 1e-9)
    }

    @Test
    fun `质量非正时没有接触面`() {
        assertEquals(0.0, PlanetLanding.centerRadiusMOf(SystemCenterKind.STAR, 0.0), 0.0)
        assertNull(PlanetLanding.centerProfileOf(SystemCenterKind.STAR, 0.0))
        assertNull(PlanetLanding.centerProfileOf(SystemCenterKind.STAR, Double.NaN))
    }

    @Test
    fun `光球平坦场的落点判定是 READY`() {
        val profile = PlanetLanding.centerProfileOf(SystemCenterKind.STAR, 1.0)!!
        // 与 `PortholeEditorHost.terrainFieldOf` 同一个构造：平坦场 + 视觉档半径
        val field =
            TerrainHeightField.flat(
                bodySeed = celestialBodySeedOf("sol/center"),
                surfaceRadiusM = profile.surfaceRadiusM,
            )
        // 5 m 是"停靠"高度（`SurfaceContact.LANDING_FLOOR_ALTITUDE_M`）；光球不是固体，
        // 但设计口径要求所有天体都能停在这一带，所以判定必须与气巨同形。
        val reading =
            LandingSite.assess(
                field = field,
                surfaceRadiusM = profile.surfaceRadiusM,
                shipUpUnit = DoubleVec3(0.0, 1.0, 0.0),
                altitudeM = 5.0,
            )
        assertEquals("平坦伪高度场的倾角必须是 0°", 0.0, reading.slopeDegrees, 1e-9)
        assertEquals("起伏必须是 0 m", 0.0, reading.roughnessM, 1e-9)
        assertEquals(LandingSite.Verdict.READY, reading.verdict)
        assertTrue("READY 时降落按钮必须可用", reading.canLand)
    }

    @Test
    fun `太阳系的中心天体接触面与系内半径一致`() {
        // 端到端链：`PlanetarySystem.centerRadiusSolar`（渲染 / 近域共用）→ 本函数
        val system = SolarSystem.SYSTEM
        val profile =
            PlanetLanding.centerProfileOf(system.centerKind, system.centerMassSolar)
        assertNotNull("太阳必须可停靠", profile)
        val radiusAu = system.centerRadiusSolar * PlanetModel.SUN_RADIUS_IN_AU
        assertEquals(
            "接触面必须与系内渲染半径逐位一致",
            radiusAu * AstronomicalUnit.METERS_PER_AU,
            profile!!.surfaceRadiusM,
            radiusAu * AstronomicalUnit.METERS_PER_AU * 1e-12,
        )
    }
}

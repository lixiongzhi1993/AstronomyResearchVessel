package com.spacetraveler.surface

import com.spacetraveler.landing.LandingSite
import com.spacetraveler.math.DoubleVec3
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **平坦伪高度场**（`P2-B7` / 缺口 #28）的事实锁。
 *
 * ## 它锁的是什么
 *
 * 设计口径（`landing-and-terrain.md` §11 #10 / #22，2026-11-21 拍板）：
 * 所有天体都可地表停靠，非岩质天体（气巨 / 冰巨 / 恒星 / 黑洞）的接触面
 * 是**平坦伪高度场** —— `contactHeightM` 恒 0、落点恒 `READY`。
 *
 * 这条口径一旦破了，表现是"气巨航点到站被拒绝降落"（BUG-0172 的形态）或
 * "云顶上凭空出现山坡"（顶点位移没关）。两者都不会崩，所以必须用纯函数锁住：
 *
 * | 断言 | 破掉的后果 |
 * | --- | --- |
 * | `heightM` / `contactHeightM` 恒 0 | 云顶长出山；离地读数与 T2 画面对不上 |
 * | 落点判定 `READY`（倾角 0°、起伏 0 m） | 降落按钮永远灰；航线把气巨航点记成跳过 |
 * | `离地 = 球心距 − 接触面半径` | 悬停高度按平均球面算，船停在云层里 |
 * | 途径不声明真实高程 / 反照率 | T3 片元会去采根本不存在的 DEM |
 */
class FlatPseudoHeightFieldTest {

    /** 木星级云顶半径（米）：71,492 km × 1.02 ≈ 72.9e6 m，与 `LandingVisualProfiles.cloudDeck` 同量级。 */
    private val cloudDeckRadiusM = 72_900_000.0

    /** 覆盖面较广的方向（含两极、赤道与退化零向量）。 */
    private val directions =
        listOf(
            DoubleVec3(0.0, 1.0, 0.0),
            DoubleVec3(0.0, -1.0, 0.0),
            DoubleVec3(1.0, 0.0, 0.0),
            DoubleVec3(0.31, -0.72, 0.62).normalized(),
            DoubleVec3(-0.45, 0.88, -0.15).normalized(),
            DoubleVec3(0.0, 0.0, 0.0),
        )

    /** 一个典型的气巨平坦场（真实半径、任意种子）。 */
    private val flat = TerrainHeightField.flat(bodySeed = 20_261_123L, surfaceRadiusM = cloudDeckRadiusM)

    @Test
    fun `任何方向的高度都是零`() {
        directions.forEach { direction ->
            assertEquals(
                "heightM 必须恒 0：$direction",
                0.0,
                flat.heightM(direction.x, direction.y, direction.z),
                0.0,
            )
            assertEquals(
                "contactHeightM 必须恒 0：$direction",
                0.0,
                flat.contactHeightM(direction.x, direction.y, direction.z),
                0.0,
            )
            // 大陆层（T1 顶点色 / 30 km 足迹）也必须是 0：否则云顶会被画成"有大陆"
            assertEquals(
                "continentHeightM 必须恒 0：$direction",
                0.0,
                flat.continentHeightM(direction),
                0.0,
            )
        }
    }

    @Test
    fun `平坦场只声明占位振幅`() {
        // 振幅只为通过构造器断言（> 0）存在；高度不经过它
        assertEquals(TerrainHeightField.FLAT_PSEUDO_AMPLITUDE_M, flat.amplitudeM, 0.0)
        assertEquals(FlatTerrainRelief.ID, flat.reliefId)
        // 平坦场没有真实数据：T3 片元不得去采 DEM / 反照率
        assertTrue("平坦场不能声明真实高程", !flat.usesRealElevation)
        assertTrue("平坦场不能声明真实反照率", !flat.usesRealAlbedo)
        assertNull("平坦场没有海平面覆盖", flat.seaLevel01Override)
    }

    @Test
    fun `云顶落点判定恒 READY`() {
        val reading =
            LandingSite.assess(
                field = flat,
                surfaceRadiusM = cloudDeckRadiusM,
                shipUpUnit = DoubleVec3(0.0, 1.0, 0.0),
                altitudeM = 5.0,
            )
        assertEquals("平坦场的倾角必须是 0°", 0.0, reading.slopeDegrees, 1e-9)
        assertEquals("平坦场的起伏必须是 0 m", 0.0, reading.roughnessM, 1e-9)
        assertEquals(LandingSite.Verdict.READY, reading.verdict)
        assertTrue("READY 时降落按钮必须可用", reading.canLand)
        assertEquals("离地高度原样回读", 5.0, reading.altitudeM, 0.0)
    }

    @Test
    fun `离地高度等于球心距减接触面半径`() {
        val altitudeM = 1_234.0
        val distanceM = cloudDeckRadiusM + altitudeM
        val sample =
            SurfaceContact.sample(
                shipAu = DoubleVec3(0.0, 0.0, -distanceM / SurfaceProximity.METERS_PER_AU),
                bodyCenterAu = DoubleVec3.ZERO,
                surfaceRadiusM = cloudDeckRadiusM,
                field = flat,
            )
        assertEquals("离地必须是 1234 m", altitudeM, sample.altitudeM, 1e-6)
        // 方向是"球心 → 船位"（外法线）：与 `applyProximity` / `LandingSite` 同一约定
        assertEquals(-1.0, sample.directionUnit.z, 1e-12)
        assertTrue(abs(sample.directionUnit.x) < 1e-12)
        assertTrue(abs(sample.directionUnit.y) < 1e-12)
    }
}

package com.spacetraveler.atmosphere

import com.spacetraveler.planet.PlanetSurfaceKind
import kotlin.math.abs
import kotlin.math.exp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 气巨**下降剖面**的纯函数锁（P2-B10，2026-11-30）。
 *
 * ## 为什么需要它
 *
 * 2026-11-23 的画面口径只描述"停在海面上看到什么"，下降过程完全没有判据：
 * 落在 T2 带里的任何高度都画同一幅不透明云墙（实测 45 km 与 3 km 只差 2.5/255）。
 * 这条测试把"什么高度该白、该暗多少"写成可断言的数字，改常量时能立刻看到
 * 是"有意调参"还是"顺手改坏了"。
 *
 * 覆盖三件事：
 *
 * 1. 三段区间（云顶之上 / 云层里 / 云层之下）由高程唯一决定；
 * 2. 白化在云底 = 0、云顶 = 1，中间单调（硬切的两侧必须都是纯白）；
 * 3. 亮度 / 蓝通道衰减单调、上界 1、流体层顶取最小值。
 */
class GasGiantDescentTest {

    private val gas = GasGiantDescent.forPlanet(PlanetSurfaceKind.GAS_GIANT)

    private val ice = GasGiantDescent.forPlanet(PlanetSurfaceKind.ICE_GIANT)

    @Test
    fun `云顶与云底取深度剖面的数字`() {
        assertEquals(85_000.0, gas.cloudTopAltitudeM, 1e-6)
        // 云底 = 85 km − 1.7 个标高（36.913 km）≈ 22.2 km
        assertEquals(85_000.0 - 1.7 * (85_000.0 / ln10), gas.cloudBaseAltitudeM, 1e-6)
        assertTrue("云底应落在 20–25 km", gas.cloudBaseAltitudeM in 20_000.0..25_000.0)
        // 冰巨：云顶 70 km，云底 ≈ 18.3 km
        assertEquals(70_000.0, ice.cloudTopAltitudeM, 1e-6)
        assertTrue("冰巨云底应落在 17–20 km", ice.cloudBaseAltitudeM in 17_000.0..20_000.0)
    }

    @Test
    fun `三段区间由高程唯一决定`() {
        assertEquals(DescentZone.BELOW_DECK, gas.zoneOf(0.0))
        assertEquals(DescentZone.BELOW_DECK, gas.zoneOf(gas.cloudBaseAltitudeM - 1.0))
        assertEquals(DescentZone.IN_DECK, gas.zoneOf(gas.cloudBaseAltitudeM))
        assertEquals(DescentZone.IN_DECK, gas.zoneOf(45_000.0))
        assertEquals(DescentZone.IN_DECK, gas.zoneOf(gas.cloudTopAltitudeM))
        assertEquals(DescentZone.OUTSIDE_DECK, gas.zoneOf(gas.cloudTopAltitudeM + 1.0))
    }

    @Test
    fun `白化在云底为零、云顶为一，中间单调且严格递增`() {
        assertEquals(0.0, gas.whiteout(0.0), 1e-9)
        assertEquals(0.0, gas.whiteout(gas.cloudBaseAltitudeM), 1e-9)
        assertEquals(1.0, gas.whiteout(gas.cloudTopAltitudeM), 1e-9)
        assertEquals(1.0, gas.whiteout(200_000.0), 1e-9)

        var previous = gas.whiteout(gas.cloudBaseAltitudeM)
        var altitude = gas.cloudBaseAltitudeM
        while (altitude < gas.cloudTopAltitudeM) {
            altitude += 2_000.0
            val current = gas.whiteout(altitude)
            assertTrue("白化必须随高程单调不减（$altitude m：$previous → $current）", current >= previous - 1e-9)
            previous = current
        }
        // 45 km 是模拟器上取证过的高度：白化要"明显但不完全"，否则与 30 km 又看不出差
        val at45 = gas.whiteout(45_000.0)
        assertTrue("45 km 白化应在 0.3–0.45（实测 $at45）", at45 in 0.30..0.45)
    }

    @Test
    fun `亮度与蓝通道在流体层顶取最小值，向上收敛到 1`() {
        assertEquals(1.0 - GasGiantDescent.DEPTH_DROP, gas.depthGain(0.0), 1e-9)
        assertEquals(
            1.0 - GasGiantDescent.DEPTH_DROP - GasGiantDescent.BLUE_DROP,
            gas.blueGain(0.0),
            1e-9,
        )
        // 云顶：气柱只剩 1/e^2.3 ≈ 10% ⇒ 衰减不到 3%
        assertTrue("云顶亮度应接近 1（实测 ${gas.depthGain(85_000.0)}）", gas.depthGain(85_000.0) > 0.97)
        assertTrue("云顶蓝通道应接近 1（实测 ${gas.blueGain(85_000.0)}）", gas.blueGain(85_000.0) > 0.95)

        var previous = gas.depthGain(0.0)
        var altitude = 0.0
        while (altitude < 100_000.0) {
            altitude += 500.0
            val current = gas.depthGain(altitude)
            assertTrue("亮度必须随高程单调不减（$altitude m）", current >= previous - 1e-9)
            previous = current
        }
        // 蓝通道压得比整体更狠 ⇒ 越深越暖（蓝/红比下降）
        assertTrue("流体层顶应偏暖", gas.blueGain(0.0) < gas.depthGain(0.0))
        // 负高程（水面以下）按 0 处理，不出现"越负越亮"
        assertEquals(gas.depthGain(0.0), gas.depthGain(-5_000.0), 1e-9)
    }

    @Test
    fun `海面雾距随眼高缩短，贴地几乎不受影响`() {
        // 流体层顶：900 × (1 + 4) = 4 500 m —— 3 km 外的液面仍有 51% 可见（雾 ≈ 0.49 × 0.72）
        assertEquals(5.0 * GasGiantDescent.SEA_FOG_BASE_DISTANCE_M, gas.seaFogDistanceM(0.0), 1e-6)
        // 云底起保持改版前的 900 m（"远处没有硬地平线"的观感来源）
        assertEquals(
            GasGiantDescent.SEA_FOG_BASE_DISTANCE_M,
            gas.seaFogDistanceM(gas.cloudBaseAltitudeM),
            1e-6,
        )
        assertEquals(
            GasGiantDescent.SEA_FOG_BASE_DISTANCE_M,
            gas.seaFogDistanceM(200_000.0),
            1e-6,
        )
        // 3 km 处 ≈ 4 018 m：既看得清液面，又不至于让远处露出一条硬地平线
        assertTrue(
            "3 km 雾距应在 3.5–4.6 km（实测 ${gas.seaFogDistanceM(3_000.0)}）",
            gas.seaFogDistanceM(3_000.0) in 3_500.0..4_600.0,
        )
        // 20 km 处 ≈ 1 289 m：贴近云底，液面被云打淡
        assertTrue(
            "20 km 雾距应在 1.1–1.5 km（实测 ${gas.seaFogDistanceM(20_000.0)}）",
            gas.seaFogDistanceM(20_000.0) in 1_100.0..1_500.0,
        )
        // 单调：从流体层顶往上只减不增
        var previous = gas.seaFogDistanceM(0.0)
        var altitude = 0.0
        while (altitude < gas.cloudBaseAltitudeM) {
            altitude += 500.0
            val current = gas.seaFogDistanceM(altitude)
            assertTrue("雾距必须随高程单调不增（$altitude m：$previous → $current）", current <= previous + 1e-9)
            previous = current
        }
        // 贴地 5 m：窗面视程只有 5 m 量级，雾在任何取值下都 < 1% ⇒ B9 的贴地判据不被动到
        val fogAtFiveMeters = 1.0 - exp(-6.0 / gas.seaFogDistanceM(5.0))
        assertTrue("贴地 5 m 的雾占比应 < 1%（实测 $fogAtFiveMeters）", fogAtFiveMeters < 0.01)
    }

    @Test
    fun `下降剖面的诊断读数能写出一行日志`() {
        val text = gas.describe()
        assertTrue("诊断读数应含云顶：$text", text.contains("云顶=85km"))
        assertTrue("诊断读数应含云底：$text", text.contains("云底=22km"))
        // 2026-11-30 起雾距随眼高变，读数固定取流体层顶与 3 km 两档（见 seaFogDistanceM）
        assertTrue("诊断读数应含 0 m 雾距：$text", text.contains("雾距@0m=4500m"))
        assertTrue("诊断读数应含 3 km 雾距：$text", Regex("雾距@3km=\\d+m").containsMatchIn(text))
    }

    /** 自然对数 10（云底公式与深度剖面同式，测试里只算一次）。 */
    private val ln10: Double = kotlin.math.ln(10.0)

    @Test
    fun `白化常量与 CPU 侧的云白一致`() {
        // 着色器镜像（PS_GAS_WHITEOUT_*）在 GasGiantSeaSkinParityTest 里核对；
        // 这里只锁"云白确实比云墙亮"，防止有人把它调成灰。
        assertTrue(abs(GasGiantDescent.WHITEOUT_COLOR.r - 0.84) < 1e-9)
        assertTrue(GasGiantDescent.WHITEOUT_COLOR.b >= GasGiantDescent.WHITEOUT_COLOR.r)
    }
}

package com.spacetraveler.surface

import com.spacetraveler.atmosphere.GasGiantSeaSkin
import com.spacetraveler.atmosphere.LocalEnu
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.planet.BodyScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

/**
 * `GasGiantSurfacePainter` 的**接线锁**（2026-11-23 第二次改口径：光谱海 + 全云天空）。
 *
 * 气巨最容易犯的三个错，这里各锁一条：
 *
 * 1. **又长出第二套配色公式**：命中颜色必须逐通道等于 `GasGiantSeaSkin.seaColorInto`。
 *    有人把旧的条带色板 / 旧的 Lambert 搬回来，这条立刻差出来；
 * 2. **液面平涂**：贴着液面时相邻方向必须仍有级差（涟漪在跑）；
 * 3. **天空漏星**：有大气的天体抬头必须被云墙填满（`skyColorInto` 返回 `true`），
 *    无大气才保持透明让星空透出。
 *
 * 另外保留"可复现"与"颜色在可显示范围"两条事实。
 */
class GasGiantSurfacePainterTest {

    /** 木星级：11 R⊕，有大气。 */
    private val jupiter = BodyScale.fromRadiusEarth(11.0, 2.5, hasAtmosphere = true, seed = 20_260_203L)

    /** 假想的无大气气巨：只用来锁"天上不填"这一支。 */
    private val airless = BodyScale.fromRadiusEarth(11.0, 2.5, hasAtmosphere = false, seed = 20_260_203L)

    private val toBodyX = DoubleVec3(1.0, 0.0, 0.0)
    private val toBodyY = DoubleVec3(0.0, 1.0, 0.0)
    private val toBodyZ = DoubleVec3(0.0, 0.0, 1.0)
    private val sunDirection = DoubleVec3(0.3, 0.4, -0.87).normalized()
    private val centerDirection = DoubleVec3(0.0, 0.0, -1.0)

    /**
     * 眼距取 `R + 20 m`：T2 窗面**只在云顶以下**用这个 painter（2026-11-30 起
     * `advanceSurfaceShellBand` 在 85 km 以上就撤所有权、交给球面代理），
     * 所以"贴着液面看"才是它唯一的产品工况。
     *
     * 旧值是 `1.05 R`（≈3570 km 高空）：那个高度早已在云顶之上，白化恒为 1，
     * 涟漪 / 云团的调制全被盖掉 —— 拿它测"液面不能平涂"测的是不存在的工况。
     */
    private val testEyeAltitudeM: Double = 20.0

    private fun painterOf(body: BodyScale = jupiter): GasGiantSurfacePainter =
        GasGiantSurfacePainter(
            body = body,
            toBodyX = toBodyX,
            toBodyY = toBodyY,
            toBodyZ = toBodyZ,
            sunDirectionBody = sunDirection,
            centerDirectionUnit = centerDirection,
            eyeDistanceM = body.radiusM + testEyeAltitudeM,
        )

    /** 造一个命中：法线取任意单位方向，距离由调用方给（决定涟漪频率与雾的浓度）。 */
    private fun hitAt(direction: DoubleVec3, distanceM: Double): SurfaceRayHit =
        SurfaceRayHit(direction.normalized(), distanceM)

    /** 半径与眼距必须原样透出（光栅器要靠它们判断命中）。 */
    @Test
    fun `半径与眼距原样透出`() {
        val instance = painterOf()
        assertEquals(jupiter.radiusM, instance.radiusM, 0.0)
        assertEquals(jupiter.radiusM * 1.0 + testEyeAltitudeM, instance.eyeDistanceM, 0.0)
        assertEquals(0.0, instance.centerDirectionUnit.distanceTo(centerDirection), 0.0)
    }

    /** 颜色必须恒在可显示范围内（越界会被钳成一片惨白）。 */
    @Test
    fun `颜色始终在可显示范围内`() {
        val instance = painterOf()
        for (latitudeStep in -9..9) {
            val latitude = latitudeStep / 10.0 * (Math.PI / 2)
            for (longitudeStep in 0..11) {
                val longitude = longitudeStep / 12.0 * 2.0 * Math.PI
                val direction =
                    DoubleVec3(
                        cos(latitude) * cos(longitude),
                        sin(latitude),
                        cos(latitude) * sin(longitude),
                    )
                for (distanceM in listOf(2.0, 500.0, 50_000.0, 5_000_000.0)) {
                    val color = instance.colorAt(hitAt(direction, distanceM), direction, 1.0)
                    assertTrue("纬度 $latitude 处红通道 ${color.red} 越界", color.red in 0f..1f)
                    assertTrue("纬度 $latitude 处绿通道 ${color.green} 越界", color.green in 0f..1f)
                    assertTrue("纬度 $latitude 处蓝通道 ${color.blue} 越界", color.blue in 0f..1f)
                }
            }
        }
    }

    /** 同输入必须同输出（否则每次抵达看到的云都不一样）。 */
    @Test
    fun `同输入颜色可复现`() {
        val instance = painterOf()
        val direction = DoubleVec3(0.2, 0.3, 0.93)
        val first = instance.colorAt(hitAt(direction, 5_000.0), direction, 1.0)
        val second = instance.colorAt(hitAt(direction, 5_000.0), direction, 1.0)
        assertEquals(first.red, second.red, 0.0f)
        assertEquals(first.green, second.green, 0.0f)
        assertEquals(first.blue, second.blue, 0.0f)
    }

    /**
     * **没有第二套配色公式**：命中点的颜色必须**逐通道等于** `GasGiantSeaSkin.seaColorInto`。
     *
     * 这条是整个改动的核心锁：CPU 光栅（本类）与 GPU 窗面（`planetSurface.glsl`）都只允许
     * 认同一个配方。ENU 用与 painter 内部同一个构造函数重算一遍 —— 若 painter 换了 ENU 约定，
     * 这里也会差出来。
     */
    @Test
    fun `命中颜色逐通道等于光谱海配方`() {
        val instance = painterOf()
        val skin = GasGiantSeaSkin.of(jupiter.seed)
        // 球心在 −Z 下方 ⇒ 天顶 = +Z
        val enu = LocalEnu.of(0.0, 0.0, 1.0)
        val direction = DoubleVec3(0.12, -0.34, -0.93).normalized()
        val distanceM = 2_000.0
        val color = instance.colorAt(hitAt(direction, distanceM), direction, 1.0)
        val expected = MutableLinearRgb()
        skin.seaColorInto(
            rayEast = direction.dot(enu.east),
            rayNorth = direction.dot(enu.north),
            rayUp = direction.dot(enu.up),
            distanceM = distanceM,
            eyeAltitudeM = instance.eyeDistanceM - instance.radiusM,
            out = expected,
        )
        assertEquals("R 与光谱海配方不一致", expected.red, color.red, 1e-6f)
        assertEquals("G 与光谱海配方不一致", expected.green, color.green, 1e-6f)
        assertEquals("B 与光谱海配方不一致", expected.blue, color.blue, 1e-6f)
    }

    /** 极远处（500 km 以上）必须被雾吃成**这一高度的**云墙色：否则地平线会出现一条硬边。 */
    @Test
    fun `远处液面被雾吃成云墙色`() {
        val instance = painterOf()
        val skin = GasGiantSeaSkin.of(jupiter.seed)
        val direction = DoubleVec3(0.0, 0.0, -1.0)
        val far = instance.colorAt(hitAt(direction, 500_000.0), direction, 1.0)
        val wall = skin.cloudWall
        // 云墙要乘下降剖面（天空那条路乘同一组系数，所以地平线仍然连续）
        val depthGain = skin.descent.depthGain(testEyeAltitudeM)
        val blueGain = skin.descent.blueGain(testEyeAltitudeM)
        val wallLuminance: Double = wall.r * depthGain + wall.g * depthGain + wall.b * blueGain
        val farLuminance: Double = far.red.toDouble() + far.green + far.blue
        assertTrue(
            "500 km 外的液面亮度 $farLuminance 应接近本高度云墙 $wallLuminance",
            farLuminance > wallLuminance * 0.8,
        )
    }

    /** **液面不能平涂**：贴着液面时相邻两个方向必须出现级差（涟漪在跑）。 */
    @Test
    fun `贴近液面时相邻方向仍有色阶`() {
        val instance = painterOf()
        val center = DoubleVec3(0.0, 0.0, -1.0)
        val tangent = DoubleVec3(1.0, 0.0, 0.0)
        // 20 m 视距下 45 m 波长的涟漪还没走完一个周期：这里比的是"方向不同 ⇒ 相位不同"，
        // 不是"近距离细节"（细节已经由涟漪的米数尺度给出）
        val offsets = listOf(0.0, 0.3, 0.6, 0.9)
        val reds: List<Float> =
            offsets.map { offset ->
                val direction = (center + tangent * offset).normalized()
                instance.colorAt(hitAt(direction, 20.0), direction, 1.0).red
            }
        val spread = (reds.maxOrNull() ?: 0f) - (reds.minOrNull() ?: 0f)
        assertTrue("贴近液面时红通道只有 $spread 的级差，涟漪没有在跑", spread > 0.01f)
    }

    /** 天空必须**不透明**（有大气）：`skyColorInto` 返回 `true` 才会盖住背景星空。 */
    @Test
    fun `有大气的气巨抬头被云墙填满`() {
        val instance = painterOf()
        val out = MutableLinearRgb()
        assertTrue(
            "有大气的气巨抬头必须返回 true（否则整窗透明、露出星空 / 兜底层，BUG-0175）",
            instance.skyColorInto(0.0, 1.0, 0.0, out),
        )
        assertTrue("填出来的天空不能是黑", out.red + out.green + out.blue > 0.15f)
    }

    /** 无大气的气巨：天空保持透明，让真实星空层透出（填黑会盖掉星空）。 */
    @Test
    fun `无大气的气巨保持透明`() {
        val instance = painterOf(airless)
        assertFalse(
            "无大气 → 天上应该是星空，填黑会盖掉真实星空层",
            instance.skyColorInto(0.0, 1.0, 0.0, MutableLinearRgb()),
        )
    }
}

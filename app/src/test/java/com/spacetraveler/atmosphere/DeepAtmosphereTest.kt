package com.spacetraveler.atmosphere

import com.spacetraveler.celestial.color.LinearColor
import com.spacetraveler.celestial.noise.ValueNoise3
import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.planet.PlanetSurfaceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * 气巨 / 冰巨的**两件东西**的纯函数锁（2026-11-23 第二次改口径）。
 *
 * | 类 | 锁什么 | 破了会长什么样 |
 * | --- | --- | --- |
 * | `DeepAtmosphereProfile` | 高程 ↔ 气压（10 bar 在流体层顶、1 bar 在 85 km） | 接触面跑到外层空间去（气压读数 ~1e-11 bar） |
 * | [`GasGiantSeaSkin`] | 光谱色 / 云墙 / 贴身云团 | 脚下没有液面、头顶透出星空、身边没有云 |
 *
 * 依据与出处见 [`docs/changes/2026-11-23-gas-giant-liquid-sea-and-clouds.md`]：
 * Galileo 下降 156 km / 22–24 bar、1 bar → 10 bar 约 80–90 km。
 * 「表面全是液态水面 / 天空被体积云完全遮盖 / 任何高度都有同色云团」这三条是
 * 用户 2026-11-23 的原话口径，不是文学描述 —— 每条都要有能失败的断言。
 */
class DeepAtmosphereTest {

    // ─── 深度轴 ────────────────────────────────────────────────────────────

    private val gas = DeepAtmosphereProfile.forPlanet(PlanetSurfaceKind.GAS_GIANT)
    private val ice = DeepAtmosphereProfile.forPlanet(PlanetSurfaceKind.ICE_GIANT)

    @Test
    fun `流体层顶是十巴而一巴在标称高程`() {
        listOf(gas, ice).forEach { profile ->
            assertEquals("流体层顶必须按 10 bar 定义", 10.0, profile.pressureBarAt(0.0), 1e-9)
            assertEquals(
                "标称高程处必须是 1 bar",
                1.0,
                profile.pressureBarAt(profile.oneBarAltitudeM),
                1e-9,
            )
            assertEquals(
                "再高一个标称高程就是 0.1 bar",
                0.1,
                profile.pressureBarAt(profile.oneBarAltitudeM * 2.0),
                1e-6,
            )
            assertTrue("气压必须随高程单调下降", profile.pressureBarAt(0.0) > profile.pressureBarAt(1_000.0))
        }
    }

    @Test
    fun `冰巨的一巴高程低于气巨`() {
        assertTrue(
            "冰巨云层更薄 / 更集中：1 bar 应更靠近流体层顶（气巨 ${gas.oneBarAltitudeM} 冰巨 ${ice.oneBarAltitudeM}）",
            ice.oneBarAltitudeM < gas.oneBarAltitudeM,
        )
        assertTrue("两者都必须在 Galileo 量级（70–95 km）", gas.oneBarAltitudeM in 70_000.0..95_000.0)
    }

    @Test
    fun `光学厚度倍数随高程指数衰减`() {
        assertEquals("流体层顶是 1 倍光学厚度", 1.0, gas.columnFactorAt(0.0), 1e-12)
        assertEquals(
            "一个标称高程之上正好是 1 bar / 10 bar = 0.1",
            0.1,
            gas.columnFactorAt(gas.oneBarAltitudeM),
            1e-9,
        )
        assertEquals("负高程按 0 处理（不能超过 1）", 1.0, gas.columnFactorAt(-50_000.0), 1e-12)
    }

    // ─── 光谱海配方 ────────────────────────────────────────────────────────

    /** 木星种子：与运行时同一个来源（`BodyScale.seed`）。 */
    private val jupiterSeed = 20_260_223L

    private val jupiterSkin = GasGiantSeaSkin.of(jupiterSeed)

    @Test
    fun `光谱色由种子决定且可复现`() {
        val again = GasGiantSeaSkin.of(jupiterSeed)
        assertEquals("同种子必须同光谱色", jupiterSkin.spectralColor.r, again.spectralColor.r, 0.0)
        assertEquals("同种子必须同光谱色", jupiterSkin.spectralColor.g, again.spectralColor.g, 0.0)
        assertEquals("同种子必须同光谱色", jupiterSkin.spectralColor.b, again.spectralColor.b, 0.0)
        assertEquals("色板必须固定 5 段（p0..p4 端口数）", 5, jupiterSkin.palette.size)
    }

    @Test
    fun `不同天体落在不同光谱色族`() {
        val hues =
            (0L until 64L).map { seed ->
                val color = GasGiantSeaSkin.of(seed).spectralColor
                Triple(round(color.r), round(color.g), round(color.b))
            }
        assertTrue(
            "64 个种子只落出 ${hues.toSet().size} 个色族：光谱色没有真正跟天体绑定",
            hues.toSet().size >= 4,
        )
    }

    @Test
    fun `光谱色是深色但不会糊成黑`() {
        (0L until 64L).forEach { seed ->
            val color = GasGiantSeaSkin.of(seed).spectralColor
            val luminance = color.r + color.g + color.b
            assertTrue("种子 $seed 的光谱色亮度 $luminance 太低（显示成黑）", luminance > 0.25)
            assertTrue(
                "种子 $seed 的光谱色亮度 $luminance 太高（不像深层流体，像云顶）",
                luminance < 0.60,
            )
        }
    }

    @Test
    fun `云比海亮且云墙比云暗`() {
        (0L until 64L).forEach { seed ->
            val skin = GasGiantSeaSkin.of(seed)
            val seaLum = luminanceOf(skin.spectralColor)
            val cloudLum = luminanceOf(skin.cloudLit)
            val wallLum = luminanceOf(skin.cloudWall)
            assertTrue("种子 $seed：云受光色必须比海面亮（$cloudLum vs $seaLum）", cloudLum > seaLum)
            assertTrue("种子 $seed：云暗部必须比云受光色暗", luminanceOf(skin.cloudShadow) < cloudLum)
            assertTrue("种子 $seed：云墙必须比云受光色暗（它是最远的散射层）", wallLum < cloudLum)
            assertTrue("种子 $seed：云墙不能是黑（天空会变成黑洞）", wallLum > 0.1)
        }
    }

    @Test
    fun `海面颜色由涟漪起伏`() {
        val skin = jupiterSkin
        val first = MutableLinearRgb()
        val second = MutableLinearRgb()
        // 20 m 视距：雾还很薄，涟漪占主导；两个方向差 1/4 波长（45 m / 4 ≈ 11 m）
        skin.seaColorInto(rayEast = 0.0, rayNorth = 0.0, rayUp = -1.0, distanceM = 20.0, eyeAltitudeM = 10.0, out = first)
        skin.seaColorInto(rayEast = 0.55, rayNorth = 0.0, rayUp = -0.835, distanceM = 20.0, eyeAltitudeM = 10.0, out = second)
        val difference =
            abs(first.red - second.red) + abs(first.green - second.green) + abs(first.blue - second.blue)
        assertTrue("两个方向的海面颜色只差 $difference：涟漪没有在跑，液面是平涂", difference > 0.02f)
    }

    @Test
    fun `远处海面渐变成云墙色`() {
        val skin = jupiterSkin
        val near = MutableLinearRgb()
        val far = MutableLinearRgb()
        skin.seaColorInto(0.0, 0.0, -1.0, distanceM = 5.0, eyeAltitudeM = 10.0, out = near)
        skin.seaColorInto(0.0, 0.0, -1.0, distanceM = 500_000.0, eyeAltitudeM = 10.0, out = far)
        // 远处必须落到**这一高度的云墙色**附近（雾最多混 0.94，剩下的 6% 仍是海面）。
        // 2026-11-30 起云墙要乘下降剖面（`GasGiantDescent`）：越深越暗越暖，
        // 天空那条路乘的是同一组系数（`skyColorInto`），所以地平线仍然没有硬边，
        // 变的是"云墙在这个深度看起来多亮"，不是"远景有没有融进雾里"。
        val wall = skin.cloudWall
        val depthGain = skin.descent.depthGain(10.0)
        val blueGain = skin.descent.blueGain(10.0)
        val farLuminance = luminanceOf(far.red, far.green, far.blue)
        val expectedWallLuminance =
            luminanceOf(
                (wall.r * depthGain).toFloat(),
                (wall.g * depthGain).toFloat(),
                (wall.b * blueGain).toFloat(),
            )
        assertTrue(
            "50 km 外的液面亮度 $farLuminance 应接近本高度云墙 $expectedWallLuminance",
            farLuminance > expectedWallLuminance * 0.85,
        )
        assertNotEquals(
            "近处与远处的液面必须是不同颜色（否则没有距离雾 / 硬地平线会回来）",
            luminanceOf(near.red, near.green, near.blue),
            farLuminance,
        )
    }

    @Test
    fun `天空是不透明的云墙且没有星空`() {
        val skin = jupiterSkin
        val noise = ValueNoise3(jupiterSeed)
        val out = MutableLinearRgb()
        // 天顶与贴近地平线各取一次：两个方向都必须有云墙的亮度（不透 ⇒ 星空被挡住）
        val directions =
            listOf(
                doubleArrayOf(0.0, 0.0, 1.0),
                doubleArrayOf(0.0, 0.1, 0.995),
                doubleArrayOf(0.6, 0.3, 0.74),
            )
        directions.forEach { direction ->
            skin.skyColorInto(
                directionBodyX = direction[0],
                directionBodyY = direction[1],
                directionBodyZ = direction[2],
                rayEast = direction[0],
                rayNorth = direction[1],
                rayUp = direction[2],
                eyeAltitudeM = 2_000.0,
                noise = noise,
                out = out,
            )
            val skyLuminance = luminanceOf(out.red, out.green, out.blue)
            assertTrue("方向 (${direction[0]}, ${direction[1]}, ${direction[2]}) 的天空亮度 $skyLuminance 太低", skyLuminance > 0.15f)
            assertTrue("天空必须比海面亮（云墙被照亮的散射层）", skyLuminance > luminanceOf(skin.spectralColor))
        }
    }

    @Test
    fun `任何高度身边都有云团`() {
        val skin = jupiterSkin
        // 在固定方向上扫一圈方位角 × 若干仰角，统计"能看见云团"的比例。
        // 只取一个方向会偶发失败（云团是离散的格子），所以要按比例判。
        val altitudes = listOf(0.0, 200.0, 1_500.0, 12_000.0)
        for (altitude in altitudes) {
            var covered = 0
            var samples = 0
            for (azimuthStep in 0 until 24) {
                val azimuth = azimuthStep / 24.0 * 2.0 * Math.PI
                for (elevationStep in -4..4) {
                    val elevation = elevationStep / 4.0 * (Math.PI / 2) * 0.95
                    val alpha =
                        skin.cloudAlpha(
                            rayEast = cos(elevation) * cos(azimuth),
                            rayNorth = cos(elevation) * sin(azimuth),
                            rayUp = sin(elevation),
                            eyeAltitudeM = altitude,
                        )
                    samples++
                    if (alpha > 0.1) covered++
                }
            }
            val share = covered.toDouble() / samples
            assertTrue(
                "高程 ${altitude}m 只有 ${(share * 100).toInt()}% 的方向看得见云团：'附近随处可见云'不成立",
                share > 0.15,
            )
        }
    }

    @Test
    fun `云团不随玩家升降（玩家穿过它们）`() {
        val skin = jupiterSkin
        // 同一组方向在两个高程上的不透明度不同 ⇒ 云团固定在绝对高程上，玩家在穿行。
        //
        // 2026-11-30 改成**扇形求和**：云团是离散格子（8 片/级），单条视线上"有没有云"
        // 是偶然事件（B9 把格子从 84 m 改到 18 m 之后，正下方恰好一条视线为空的比例
        // 高到会让这条测试随机失败）。这里判的是整体不透明度分布，不是某一个像素。
        fun fanAlpha(altitudeM: Double): Double {
            var sum = 0.0
            for (azimuthStep in 0 until 16) {
                val azimuth = azimuthStep / 16.0 * 2.0 * Math.PI
                for (elevationStep in -3..3) {
                    val elevation = elevationStep / 3.0 * (Math.PI / 2) * 0.95
                    sum +=
                        skin.cloudAlpha(
                            rayEast = cos(elevation) * cos(azimuth),
                            rayNorth = cos(elevation) * sin(azimuth),
                            rayUp = sin(elevation),
                            eyeAltitudeM = altitudeM,
                        )
                }
            }
            return sum
        }
        val low = fanAlpha(0.0)
        val high = fanAlpha(42.0)
        assertNotEquals("两个高程给出同一组云团不透明度：云团跟着眼走了（那是贴图不是体积云）", low, high, 1e-4)
    }

    @Test
    fun `平视也看得见云团`() {
        val skin = jupiterSkin
        var horizontal = 0.0
        for (azimuthStep in 0 until 36) {
            val azimuth = azimuthStep / 36.0 * 2.0 * Math.PI
            horizontal =
                maxOf(
                    horizontal,
                    skin.cloudAlpha(cos(azimuth), sin(azimuth), 0.0, eyeAltitudeM = 60.0),
                )
        }
        assertTrue("整圈地平线一个云团都没有（$horizontal）：'伴随在玩家视角附近'不成立", horizontal > 0.2)
    }

    /** 保留 3 位小数：色族比较不能因为双精度末位不同而判成不同色族。 */
    private fun round(value: Double): Int = (value * 1000.0).toInt()

    /** 线性光三通道之和（`LinearColor` 是双精度）。 */
    private fun luminanceOf(color: LinearColor): Double = color.r + color.g + color.b

    /** 线性光三通道之和（`MutableLinearRgb` 是单精度）。 */
    private fun luminanceOf(red: Float, green: Float, blue: Float): Double =
        red.toDouble() + green + blue
}

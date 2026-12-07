package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.PlanetPhase
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.SkyBodyKind
import com.spacetraveler.universe.adapter.BODY_HALO_SCALE
import com.spacetraveler.universe.adapter.createBodyImpostorMeshModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 行星昼夜相位（[PlanetPhase]）与"带相位的极坐标圆盘"的自检。
 *
 * ## 为什么这组断言重要
 *
 * "恒星是这个系统的光源"只能靠**昼夜线**读出来：行星 impostor 是一张朝眼睛的平面，
 * 没有相位时它永远是一块均匀的圆盘，看起来像自发光。这一组把"满相 / 半相 / 背光"
 * 三种几何变成可执行的条件，并且锁住"光晕不能比临边亮"（否则夜面外圈会有一道亮边，
 * 看起来像行星套了个环）。
 */
class PlanetPhaseTest {

    // ---- 纯函数：三种相位 ----

    /** 满相：恒星在眼睛背后（`L` 与 `V` 反向）⇒ 圆心最亮、圆面边缘按 `√(1−r²)` 变暗。 */
    @Test
    fun `满相时圆心最亮 圆面边缘按球面变暗`() {
        val center = PlanetPhase.brightnessAt(0f, 0f, 0f, 0f, -1f)
        assertEquals("满相圆心必须全亮", 1f, center, 1e-5f)
        val midDisc = PlanetPhase.brightnessAt(0.5f, 0f, 0f, 0f, -1f)
        // 半半径处法线与恒星夹角 30°：√(1−0.25)≈0.866，再按环境光比例铺开
        val expectedMid = PlanetPhase.NIGHT_AMBIENT + (1f - PlanetPhase.NIGHT_AMBIENT) * 0.866f
        assertEquals("半半径处应是 √(1−0.25)≈0.866", expectedMid, midDisc, 0.01f)
        val limb = PlanetPhase.brightnessAt(1f, 0f, 0f, 0f, -1f)
        assertEquals("圆面边缘法线与恒星方向垂直 ⇒ 只剩环境光", PlanetPhase.NIGHT_AMBIENT, limb, 1e-5f)
    }

    /** 背光（"新月"）：恒星在行星背后（`L` 与 `V` 同向）⇒ 整面都是环境光。 */
    @Test
    fun `背光时整面只剩环境光`() {
        val points = listOf(0f to 0f, 0.5f to 0f, 0f to 0.7f, -0.6f to 0.6f)
        points.forEach { (u, v) ->
            val brightness = PlanetPhase.brightnessAt(u, v, 0f, 0f, 1f)
            assertEquals("背光点 ($u,$v) 不该被照亮", PlanetPhase.NIGHT_AMBIENT, brightness, 1e-5f)
        }
    }

    /** 半相：恒星在切线方向（`L` 落在切平面上）⇒ 晨昏线穿过圆面中心。 */
    @Test
    fun `半相时晨昏线穿过圆心 两侧一亮一暗`() {
        val center = PlanetPhase.brightnessAt(0f, 0f, 1f, 0f, 0f)
        assertEquals("半相的圆心正好在晨昏线上", PlanetPhase.NIGHT_AMBIENT, center, 1e-5f)

        val litSide = PlanetPhase.brightnessAt(0.6f, 0f, 1f, 0f, 0f)
        val darkSide = PlanetPhase.brightnessAt(-0.6f, 0f, 1f, 0f, 0f)
        assertTrue("朝向恒星的一侧必须更亮（实际 $litSide vs $darkSide）", litSide > darkSide + 0.3f)
        assertEquals("背离恒星的一侧落到环境光", PlanetPhase.NIGHT_AMBIENT, darkSide, 1e-5f)

        // 沿明暗方向单调：这是"晨昏线是一条线而不是一片模糊"的判据
        var previous = -1f
        var offset = -1f
        while (offset <= 1f) {
            val brightness = PlanetPhase.brightnessAt(offset, 0f, 1f, 0f, 0f)
            assertTrue("沿明暗方向出现回落：$previous -> $brightness", brightness >= previous - 1e-5f)
            previous = brightness
            offset += 0.02f
        }
    }

    /** 光晕顶点取"临边"的亮度：圆面外的偏移必须压回圆面边缘再取值。 */
    @Test
    fun `圆面外的光晕与临边亮度连续`() {
        val atLimb = PlanetPhase.brightnessAt(1f, 0f, 1f, 0f, 0f)
        val inHalo = PlanetPhase.brightnessAt(1.35f, 0f, 1f, 0f, 0f)
        val farHalo = PlanetPhase.brightnessAt(2.6f, 0f, 1f, 0f, 0f)
        assertEquals("光晕必须用临边亮度（否则会随偏移线性变亮）", atLimb, inHalo, 1e-5f)
        assertEquals(atLimb, farHalo, 1e-5f)

        // 夜面外侧也不能有亮边：整圈光晕都不该超过临边亮度
        var angle = 0f
        while (angle < 6.28f) {
            val u = 2.6f * kotlin.math.cos(angle)
            val v = 2.6f * kotlin.math.sin(angle)
            val brightness = PlanetPhase.brightnessAt(u, v, 0f, 0f, 1f)
            assertEquals("夜面光晕出现了亮边", PlanetPhase.NIGHT_AMBIENT, brightness, 1e-5f)
            angle += 0.2f
        }
    }

    /** 照亮比例：满相 1、半相 0.5、背光 0。 */
    @Test
    fun `被照亮比例随相位角单调`() {
        assertEquals(1f, PlanetPhase.illuminatedFraction(-1f), 1e-6f)
        assertEquals(0.5f, PlanetPhase.illuminatedFraction(0f), 1e-6f)
        assertEquals(0f, PlanetPhase.illuminatedFraction(1f), 1e-6f)
        // 越靠近恒星（V·L 越小）被照亮的越多
        assertTrue(
            PlanetPhase.illuminatedFraction(-0.5f) > PlanetPhase.illuminatedFraction(0.5f),
        )
    }

    // ---- 网格：带相位的行星走极坐标圆盘 ----

    private fun planetBody(
        halfAngleDegrees: Float,
        sunDirection: Vec3?,
        kind: SkyBodyKind = SkyBodyKind.PLANET,
    ): SkyBody =
        SkyBody(
            direction = Vec3(0f, 0f, -1f),
            halfAngleDegrees = halfAngleDegrees,
            red = 0.8f,
            green = 0.8f,
            blue = 0.9f,
            kind = kind,
            label = "地球",
            sunDirectionStage = sunDirection,
        )

    /** 5+2 圈 × 24 扇区 + 1 个圆心 = 169 个顶点；索引 = 24×3 + 24×2×3×6 = 936。 */
    @Test
    fun `带相位的大行星是一张极坐标圆盘`() {
        val model = createBodyImpostorMeshModel(listOf(planetBody(5.9f, Vec3(1f, 0f, 0f))), 9.85f)
        assertEquals("顶点数：1 个圆心 + 7 圈 × 24 扇区", 169, model.positions.size)
        assertEquals("索引数：圆心扇形 + 6 层环带 × 24 格 × 2 三角形 × 3", 936, model.triangleIndices.size)
        assertTrue("索引不能越界", model.triangleIndices.all { it in 0 until model.positions.size })
    }

    /** 顶点色必须真的分出了明暗：最亮 ≈ 基色，最暗 ≈ 基色 × 环境光。 */
    @Test
    fun `带相位的行星顶点色分出昼夜`() {
        // 恒星在 +X、行星在 −Z：半相，晨昏线竖直，一半顶点亮、一半顶点暗
        val model = createBodyImpostorMeshModel(listOf(planetBody(5.9f, Vec3(1f, 0f, 0f))), 9.85f)
        val reds = model.colors.orEmpty().map { it.red }
        val brightest = reds.max()
        val darkest = reds.min()
        assertEquals("最亮点应是基色本身", 0.8f, brightest, 0.02f)
        assertEquals("最暗点应是基色 × 环境光", 0.8f * PlanetPhase.NIGHT_AMBIENT, darkest, 0.01f)
        assertNotEquals("不能是一张均匀的圆盘", brightest, darkest)
    }

    /** 小角径行星不值得付顶点：仍是一个四边形。 */
    @Test
    fun `角径过小的行星不画相位`() {
        val model = createBodyImpostorMeshModel(listOf(planetBody(0.05f, Vec3(1f, 0f, 0f))), 9.85f)
        assertEquals("0.05° 不到一个像素，不该铺网格", 4, model.positions.size)
    }

    /** 恒星自己发光：即使带着方向数据也不画相位。 */
    @Test
    fun `恒星不画相位`() {
        val model =
            createBodyImpostorMeshModel(
                listOf(planetBody(6f, Vec3(1f, 0f, 0f), kind = SkyBodyKind.STAR)),
                9.85f,
            )
        assertEquals(4, model.positions.size)
    }

    /** 光晕环必须铺到四边形边界：否则圆面外会露出"没有贴图"的透明缝。 */
    @Test
    fun `光晕环铺到四边形边界`() {
        val model = createBodyImpostorMeshModel(listOf(planetBody(5.9f, Vec3(1f, 0f, 0f))), 9.85f)
        val radiusM = 9.85f
        val expectedHalfSize =
            (kotlin.math.tan(Math.toRadians(5.9)) * radiusM * BODY_HALO_SCALE).toFloat()
        // 方向是 −Z，圆心在 (0, 0, −9.85)，切平面基落在 X/Y 上 ⇒ 用 XY 平面距离量半径
        val maxRadius = model.positions.maxOf { position -> kotlin.math.sqrt(position.x * position.x + position.y * position.y) }
        assertEquals(
            "最外环必须落在四边形半边长上（${expectedHalfSize}m）",
            expectedHalfSize,
            maxRadius,
            expectedHalfSize * 0.02f,
        )
    }
}

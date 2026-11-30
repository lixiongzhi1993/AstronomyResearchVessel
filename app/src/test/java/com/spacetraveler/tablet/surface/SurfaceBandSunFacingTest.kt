package com.spacetraveler.tablet.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.math.Vec3
import com.spacetraveler.surface.SurfaceSample
import com.spacetraveler.surface.SurfaceViewPainter
import com.spacetraveler.tablet.SurfaceBandGeometry
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.SkyBodyKind
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * `surface gpu status` 那行 `光向·视线=x.xx(日面/夜面)` 的**符号契约**锁。
 *
 * ## 为什么要有这条锁（2026-11-27 晚，V6）
 *
 * 待办 V6 的前提来自 [BUG-0167](../../../../../../docs/bugs/BUG-0167-t3-has-no-volumetric-clouds.md) §16.4：
 * "打印的 `-0.85(夜面)` 与几何反号，真实是日面 +0.85"。**该判定经实测不成立**：
 *
 * | `sun phase` | 该点的真实太阳高度正弦 | 读数 |
 * | --- | --- | --- |
 * | `90`（太阳在天顶） | `sin 90° = 1.00` | `1.00(日面)` |
 * | `45` | `sin 45° = 0.71` | `0.71(日面)` |
 * | `-60` | `sin(−60°) = −0.87` | `-0.87(夜面)` |
 * | `auto`（真实几何） | 该落点当时确实在夜面 | `-0.85(夜面)` |
 *
 * 也就是说读数一直是**对的**；`-0.85` 是"这个落点当时真的在夜面"，不是符号错。
 * 当时错的是取证结论（拿 GPU 帧与不吃 `sun phase` 的 CPU 光栅帧比亮度）。
 *
 * 这条锁防的是**反向事故**：后来的人照着那份错误的记录把公式改成 `+stage·centerDir`，
 * 于是白天读成夜面、夜里读成白天，下一轮调参又被带偏。
 *
 * ## 契约（符号推导）
 *
 * - `sunDirectionStage` = **天体中心 → 主星**（[SkyBody.sunDirectionStage]）；
 * - `centerDirectionUnit` = **眼 → 天体中心**（[SurfaceViewPainter.centerDirectionUnit]）；
 * - 眼所在那点的外法线 = `−centerDirectionUnit`；
 * - 太阳高度余弦 = `sunDirectionStage · (−centerDirectionUnit)` = `−sunDirectionStage · centerDirectionUnit`。
 *
 * 所以 `sunFacingText` 里那个负号是**必需的**：太阳在天顶时两向量正好相反，取负才是 `+1`。
 */
class SurfaceBandSunFacingTest {

    /** 被测对象。`reliefOf` 只在建 painter 时用，本用例只测读数，所以直接报错。 */
    private val bands = SurfaceBandAssembly(reliefOf = { _, _ -> error("本用例只测读数，不该建地貌") })

    /** 眼 → 天心方向（天球系）：取 `+Z`，太阳方向按它构造。 */
    private val eyeToCenter = DoubleVec3(0.0, 0.0, 1.0)

    /** 当地天顶（天球系）= 眼所在那点的外法线 = `−eyeToCenter`。 */
    private val zenith = DoubleVec3(0.0, 0.0, -1.0)

    /**
     * 造一个只有读数用得上的几何。
     *
     * @param sunDirectionStage 天体中心 → 主星（天球系单位向量）；`null` = 该天体没有相位
     */
    private fun geometryOf(sunDirectionStage: Vec3?): SurfaceBandGeometry =
        SurfaceBandGeometry(
            body =
                SkyBody(
                    direction = Vec3(0f, 0f, 1f),
                    halfAngleDegrees = 89f,
                    red = 1f,
                    green = 1f,
                    blue = 1f,
                    kind = SkyBodyKind.PLANET,
                    label = "测试行星",
                    sunDirectionStage = sunDirectionStage,
                    bodyId = "测试行星",
                ),
            planet = null,
            moon = null,
            radiusAu = 4.2587e-5,
            distanceAu = 4.2600e-5,
            centerDirection = eyeToCenter,
            outwardDirectionUnit = zenith,
        )

    /** 只提供读数需要的两个字段的 painter（光栅入口不参与读数）。 */
    private class ReadoutPainter(override val centerDirectionUnit: DoubleVec3) : SurfaceViewPainter {
        override val radiusM: Double = 6_371_000.0
        override val eyeDistanceM: Double = 6_371_100.0

        override fun colorInto(sample: SurfaceSample, out: MutableLinearRgb) = Unit
    }

    /** 把 [Vec3] 化的太阳方向交给读数。 */
    private fun textFor(sunDirectionStage: Vec3?): String =
        bands.sunFacingText(geometryOf(sunDirectionStage), ReadoutPainter(eyeToCenter))

    /**
     * 太阳在天顶：读数必须是 `+1.00(日面)`。
     *
     * 这是整条契约的核心一格 —— 若谁把公式里的负号去掉，这里立刻红。
     */
    @Test
    fun `太阳在正上方必须读成日面满分`() {
        assertEquals("1.00(日面)", textFor(zenith.toFloatVec3()))
    }

    /** 太阳在天底（正午对跖点）：读数必须是 `−1.00(夜面)`。 */
    @Test
    fun `太阳在正下方必须读成夜面满分`() {
        assertEquals("-1.00(夜面)", textFor(DoubleVec3(0.0, 0.0, 1.0).toFloatVec3()))
    }

    /**
     * 太阳正好在地平线（余弦 0）：数值是 `0.00`，分档按现有阈值落"夜面"。
     *
     * 分档阈值是 `> 0.05` 才算"晨昏线附近"，所以 0 落在夜面这一档；读数只回答
     * "太阳有多高"，接管门的夜面判据（`T2TakeoverGate.isNightSide`，`< −0.20`）是另一套。
     * 这里同时锁住**负零格式**：`-0.00` 会让人读成"负一点点"。
     */
    @Test
    fun `太阳在地平线上读数为正的零`() {
        assertEquals("0.00(夜面)", textFor(DoubleVec3(1.0, 0.0, 0.0).toFloatVec3()))
    }

    /** 缺数据：不猜昼夜，明确报"缺"。 */
    @Test
    fun `没有太阳方向时读数说明缺数据`() {
        assertEquals("缺(退回常量)", textFor(null))
    }

    /** `DoubleVec3` → `Vec3`：`sunDirectionStage` 的存储类型是单精度。 */
    private fun DoubleVec3.toFloatVec3(): Vec3 =
        Vec3(x.toFloat(), y.toFloat(), z.toFloat())
}

package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.WindowViewport
import com.spacetraveler.planet.BodyScale
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 地平线 / 天体临边的**抗锯齿**（`SurfaceViewRasterizer` 第二阶段 2×2 超采样）。
 *
 * ## 为什么这条要单独锁住
 *
 * 用户原话：「地平线（当前天体边缘弧线）的锯齿能否解决」。锯齿的成因很具体：
 * 贴图只有 128×62，而"地 / 天"的分界落在**像素内部**，单点采样只能二选一，
 * 于是一条连续曲线被量化成一串 1 纹素宽的台阶。
 *
 * 修法只改边界：先算骨架掩码，再对"4 邻域里有不同状态"的纹素做 2×2 超采样。
 * 所以这里锁三件事：
 *
 * 1. 临边出现**部分透明**像素（无大气天体 → alpha 表示覆盖率）；
 * 2. 羽化只发生在边界，**全命中 / 全空的窗口一个像素都不该被改**（否则会整体变糊）；
 * 3. 有大气天体本来就整窗不透明，羽化后仍然全部不透明（不能羽化出"透明的天空"）。
 */
class HorizonAntialiasTest {

    /** 有大气的地球（岩质，天空要填满）。 */
    private val earth = BodyScale.fromRadiusEarth(1.0, 1.0, hasAtmosphere = true, seed = 991L)

    /** 无大气的天体（天空保持透明，羽化体现为 alpha）。 */
    private val airless = BodyScale.fromRadiusEarth(0.5, 0.4, hasAtmosphere = false, seed = 991L)

    /**
     * 建一个着色器。
     *
     * @param body 天体尺度
     * @param centerDirectionUnit 眼睛 → 球心（默认正下方 = 贴地朝前看）
     * @param eyeDistanceM 眼睛到球心（米）
     */
    private fun painterOf(
        body: BodyScale,
        centerDirectionUnit: DoubleVec3 = DoubleVec3(0.0, -1.0, 0.0),
        eyeDistanceM: Double = body.radiusM + 5.0,
    ): TerrainSurfacePainter =
        TerrainSurfacePainter(
            body = body,
            field = TerrainHeightField.forBody(body),
            toBodyX = DoubleVec3(1.0, 0.0, 0.0),
            toBodyY = DoubleVec3(0.0, 1.0, 0.0),
            toBodyZ = DoubleVec3(0.0, 0.0, 1.0),
            sunDirectionBody = DoubleVec3(0.45, 0.35, 0.82).normalized(),
            centerDirectionUnit = centerDirectionUnit,
            eyeDistanceM = eyeDistanceM,
        )

    /** 水平朝前的窗（−Z），眼距 4.47 m：半角 7.65° × 5.11°。 */
    private val forwardViewport =
        WindowViewport(
            centerM = DoubleVec3(0.0, 0.0, -4.47),
            rightAxis = DoubleVec3(1.0, 0.0, 0.0),
            upAxis = DoubleVec3(0.0, 1.0, 0.0),
            normalAxis = DoubleVec3(0.0, 0.0, 1.0),
            halfWidthM = 0.6,
            halfHeightM = 0.4,
        )

    /** 朝下看的窗（−Y）：贴地时整窗都是地表。 */
    private val downwardViewport =
        WindowViewport(
            centerM = DoubleVec3(0.0, -4.47, 0.0),
            rightAxis = DoubleVec3(1.0, 0.0, 0.0),
            upAxis = DoubleVec3(0.0, 0.0, -1.0),
            normalAxis = DoubleVec3(0.0, 1.0, 0.0),
            halfWidthM = 0.6,
            halfHeightM = 0.4,
        )

    private fun alphaOf(pixel: Int): Int = (pixel ushr 24) and 0xFF

    @Test
    fun `无大气天体的临边出现部分透明像素`() {
        // 物理半角 3°：整圈临边都落在窗内（窗口半角 7.65° × 5.11°）。
        // 球心就在窗的正前方：临边是"圆环"，比水平地平线更能暴露台阶。
        val halfAngleRad = Math.toRadians(3.0)
        val painter =
            painterOf(
                airless,
                centerDirectionUnit = DoubleVec3(0.0, 0.0, -1.0),
                eyeDistanceM = airless.radiusM / sin(halfAngleRad),
            )
        val width = 48
        val height = 32
        val image =
            SurfaceViewRasterizer.render(DoubleVec3.ZERO, forwardViewport, painter, width, height)
        val partial = image.argb.count { alphaOf(it) in 1..254 }
        assertTrue("临边必须有部分透明像素（覆盖率），实际 $partial 个", partial > 8)
        // 羽化不该把整张图都变成半透明：边界像素只占很小一部分
        assertTrue("羽化范围过大：$partial / ${width * height}", partial < width * height / 4)
        assertTrue("圆面内部仍要有完全不透明的像素", image.argb.any { alphaOf(it) == 255 })
        assertTrue("圆面之外仍要有完全透明的像素", image.argb.any { alphaOf(it) == 0 })
    }

    @Test
    fun `全命中或全空的窗口不被羽化`() {
        // 贴地朝下：整窗都是地表，没有任何地 / 天分界 → 一个像素都不该被改
        val painter = painterOf(earth)
        val width = 24
        val height = 16
        val image =
            SurfaceViewRasterizer.render(DoubleVec3.ZERO, downwardViewport, painter, width, height)
        assertEquals("整窗命中地表", width * height, image.hitPixelCount)
        assertTrue(
            "没有边界时不该出现部分透明像素",
            image.argb.all { alphaOf(it) == 255 },
        )
    }

    @Test
    fun `有大气天体羽化后仍然整窗不透明`() {
        // 贴地朝前：下半命中地表、上半是大气天空 —— 一整条地平线横穿窗口
        val painter = painterOf(earth)
        val width = 32
        val height = 24
        val image =
            SurfaceViewRasterizer.render(DoubleVec3.ZERO, forwardViewport, painter, width, height)
        assertTrue("必须同时有地表与天空", image.hitPixelCount in 1 until width * height)
        assertTrue(
            "有大气的天体不能羽化出透明像素（背后是黑的）",
            image.argb.all { alphaOf(it) == 0xFF },
        )
    }

    @Test
    fun `水平朝向的地平线是渐变的而不是一档跳变`() {
        // 无大气 + 天空透明：地平线两侧就是"不透明 ↔ 透明"。
        // 未羽化时每一列都只有 0 / 255 两档；羽化后必须出现中间档。
        val painter = painterOf(airless)
        val width = 32
        val height = 24
        val image =
            SurfaceViewRasterizer.render(DoubleVec3.ZERO, forwardViewport, painter, width, height)
        val alphas = image.argb.map { alphaOf(it) }
        val partial = alphas.count { it in 1..254 }
        assertTrue("地平线两侧应出现中间 alpha，实际 $partial 个", partial > 0)
        // 同一列内不允许出现 0 紧邻 255 的直跳（那就是台阶）
        var hardSteps = 0
        for (column in 0 until width) {
            for (row in 0 until height - 1) {
                val upper = alphas[row * width + column]
                val lower = alphas[(row + 1) * width + column]
                if ((upper == 255 && lower == 0) || (upper == 0 && lower == 255)) hardSteps++
            }
        }
        assertEquals("不应再有 0 ↔ 255 的直跳", 0, hardSteps)
    }
}

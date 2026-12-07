package com.spacetraveler.universe

import com.spacetraveler.flight.FlightState
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.math.Vec3
import com.spacetraveler.math.WindowViewport
import com.spacetraveler.navigation.adapter.skyRotation
import com.spacetraveler.surface.SurfaceSample
import com.spacetraveler.surface.SurfaceViewPainter
import com.spacetraveler.surface.SurfaceViewRasterizer
import com.spacetraveler.universe.SkyFrameGeometry
import kotlin.math.acos
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「天球坐标 ↔ Stage 坐标」的**行为验收**（BDD 场景 + 回归锁）。
 *
 * ## 这个 bug 长什么样（2026-11-03 用户报告）
 *
 * > 飞船转向时，天体在视角方位位置不动，而是天体在自转。
 *
 * 恒星出现过同一条缺陷（见 `docs/changes/2026-11-02-star-anchor-and-arrival-window.md`），
 * 当时的修法是把「天球方向 × 姿态旋转」再摆到房间里。行星的两条路径漏了这一步：
 *
 * | 路径 | 漏掉的换算 | 症状 |
 * | --- | --- | --- |
 * | T1 球面代理（12°–60°） | 位置没乘 `R`（四元数乘了） | 球停在原方位，地表跟着姿态自转 |
 * | T2 窗面投影（≥ 60°） | 球心方向没换到 Stage | 整窗永远糊满地表，看不出自己在飞离 |
 *
 * ## 为什么这些断言是「可判定的」
 *
 * 画面在模拟器里截不到（KB C20），但**方向与张角**是纯数学：
 * 转向只许改变天体相对房间的**方向**，不许改变它的**距离 / 角径**；
 * 而「方向到底跟着谁转」用「与星点层同一个映射」钉死 ——
 * 星点层的方向已经由 `SkyFlightRigTest` 锁住了。
 */
class SkyFrameGeometryTest {

    /** 眼到窗面（米）。与真实舷窗同量级，决定「窗在视野里占多大」。 */
    private val windowDistanceM = 0.5

    /** 舷窗半宽（米）：0.30 m 宽的整墙窗，与 `SurfaceViewPreviewTest` 同一个尺寸。 */
    private val windowHalfWidthM = 0.15

    /** 舷窗半高（米）。宽高比 1.318，与运行时的 128×97 纹素一致。 */
    private val windowHalfHeightM = 0.1139

    /** 天球正前方（天球坐标）= 抵达时船头对准的方向。 */
    private val skyForward = Vec3.FORWARD

    /** 右转 30° 的船姿（与 `SkyFlightRigTest` 同一套符号：负偏航 = 右转）。 */
    private val turnedRight30 =
        FlightQuat.fromLocalEuler(yawRadians = (-Math.PI / 6.0).toFloat(), pitchRadians = 0f, rollRadians = 0f)

    /** 实际渲染用的天球旋转（天球 → Stage）。拆分后就是状态里的 `R`（ADR-0015 §2.2）。 */
    private fun rotationOf(attitude: FlightQuat): FlightQuat =
        skyRotation(FlightState().withShipAttitude(attitude))

    /** 眼在原点、正对 −Z 的舷窗（具体属于哪个坐标系由调用方决定）。 */
    private fun viewport(): WindowViewport =
        WindowViewport(
            centerM = DoubleVec3(0.0, 0.0, -windowDistanceM),
            rightAxis = DoubleVec3(1.0, 0.0, 0.0),
            upAxis = DoubleVec3(0.0, 1.0, 0.0),
            normalAxis = DoubleVec3(0.0, 0.0, 1.0),
            halfWidthM = windowHalfWidthM,
            halfHeightM = windowHalfHeightM,
        )

    /** 天球正前方的 [DoubleVec3] 形式（避免测试依赖 SDK 换算扩展）。 */
    private val skyForwardDouble =
        DoubleVec3(skyForward.x.toDouble(), skyForward.y.toDouble(), skyForward.z.toDouble())

    // ------------------------------------------------------------------
    // 场景一：船不动 —— 天体就摆在天球方向所指的地方
    // ------------------------------------------------------------------

    @Test
    fun `给定船不动_当天体在天球正前方_那么它落在窗外正中`() {
        val position = SkyFrameGeometry.localPositionM(skyForward, FlightQuat.IDENTITY, 100.0)
        assertEquals("正前方的天体应在 −Z 上 100 m", 0.0, position.x.toDouble(), 1e-5)
        assertEquals(0.0, position.y.toDouble(), 1e-5)
        assertEquals(-100.0, position.z.toDouble(), 1e-4)
    }

    // ------------------------------------------------------------------
    // 场景二：船右转 —— 天体必须「滑出舷窗」，而不是留在原方位自转
    // ------------------------------------------------------------------

    @Test
    fun `给定船右转30度_那么天体在房间里向左移动_而不是留在原方位`() {
        val position = SkyFrameGeometry.localPositionM(skyForward, rotationOf(turnedRight30), 100.0)
        // 右转 ⇒ 窗外的世界向左移（与星点同向，见 SkyFlightRigTest）
        assertTrue("右转后天体应移到玩家左侧（−X），实际 $position", position.x < -40f)
        assertTrue("天体不应朝 +X（玩家右侧）跑", position.x < 0f)
        // 距离不变 ⇒ 角径不变（「只移动、不缩放」）
        assertEquals(100.0, lengthOf(position), 1e-3)
        // 回归锁：旧实现把天球方向直接当房间方向，位置根本不随姿态变
        assertTrue(
            "修正后必须与「直接把天球方向当位置」差出可测的角度，实际 $position",
            angleDegreesOf(position, skyForward) > 20.0,
        )
    }

    @Test
    fun `给定任意姿态_那么天体的距离与角径都不随转向改变`() {
        val attitudes =
            listOf(
                FlightQuat.fromLocalEuler(0.0f, 0.0f, 0.0f),
                FlightQuat.fromLocalEuler(-0.5f, 0.0f, 0.0f),
                FlightQuat.fromLocalEuler(0.0f, 0.6f, 0.0f),
                FlightQuat.fromLocalEuler(1.2f, -0.4f, 0.3f),
                FlightQuat.fromLocalEuler(Math.PI.toFloat(), 0.0f, 0.0f),
            )
        for (attitude in attitudes) {
            val position = SkyFrameGeometry.localPositionM(skyForward, rotationOf(attitude), 250.0)
            assertEquals("姿态 $attitude 下距离必须恒为 250 m", 250.0, lengthOf(position), 1e-3)
            assertTrue(
                "姿态 $attitude 下位置必须有限",
                position.x.isFinite() && position.y.isFinite() && position.z.isFinite(),
            )
        }
    }

    @Test
    fun `回归锁_直接把天球方向当房间方向_会让天体钉在视野里`() {
        // 旧实现（T1 代理的位置）：local = 天球方向 × 距离，姿态旋转只写进了四元数。
        // 于是「转向」只让地表自转，天体在窗里的方位一动不动 —— 这就是用户报的现象。
        val rotation = rotationOf(turnedRight30)
        val old = Vec3(skyForward.x * 100f, skyForward.y * 100f, skyForward.z * 100f)
        val fixed = SkyFrameGeometry.localPositionM(skyForward, rotation, 100.0)
        assertTrue("旧实现必须原地不动（否则这条回归锁没有意义）", angleDegreesOf(old, skyForward) < 1e-3)
        assertTrue("新实现必须真的动了", angleDegreesOf(fixed, old) > 20.0)
    }

    @Test
    fun `给定转180度_那么正前方的天体跑到身后`() {
        val rotation = rotationOf(FlightQuat.fromLocalEuler(Math.PI.toFloat(), 0.0f, 0.0f))
        val position = SkyFrameGeometry.localPositionM(skyForward, rotation, 60.0)
        assertEquals("转身后天体应在 +Z（身后），实际 $position", 1.0, position.z / 60.0, 1e-3)
    }

    // ------------------------------------------------------------------
    // 场景三：T2 窗面投影必须与天体用同一套坐标系
    // ------------------------------------------------------------------

    @Test
    fun `给定右转30度_那么窗面射线在天球坐标里恰好是Stage射线的逆旋转`() {
        val rotation = rotationOf(turnedRight30)
        val stageViewport = viewport()
        val skyViewport =
            SkyFrameGeometry.skyFrameViewport(
                eyeM = DoubleVec3.ZERO,
                viewport = stageViewport,
                skyToStage = rotation,
            )
        val toSky = rotation.conjugate()
        val samples = listOf(0.0 to 0.0, 0.1 to 0.25, -0.5 to -0.5, 0.5 to 0.5, 0.9 to 0.1)
        for ((u, v) in samples) {
            val stageRay = (stageViewport.planePointAt(u, v) - DoubleVec3.ZERO).normalized()
            val skyRay = (skyViewport.planePointAt(u, v) - DoubleVec3.ZERO).normalized()
            val expected =
                toSky.rotate(
                    Vec3(stageRay.x.toFloat(), stageRay.y.toFloat(), stageRay.z.toFloat()),
                )
            assertEquals("($u,$v) 的 X 分量", expected.x.toDouble(), skyRay.x, 1e-6)
            assertEquals("($u,$v) 的 Y 分量", expected.y.toDouble(), skyRay.y, 1e-6)
            assertEquals("($u,$v) 的 Z 分量", expected.z.toDouble(), skyRay.z, 1e-6)
        }
    }

    @Test
    fun `场景_右转30度_那么行星从窗内滑出_而不是一直糊满整窗`() {
        // given：半角 20° 的行星在天球正前方，眼距 1,000 m；窗 0.30 × 0.2278 m 在 0.5 m 处
        val painter =
            FixedDirectionPainter(
                radiusM = sin(Math.toRadians(20.0)) * 1_000.0,
                eyeDistanceM = 1_000.0,
                centerDirectionUnit = skyForwardDouble,
            )
        val straight =
            SurfaceViewRasterizer.render(
                eyeM = DoubleVec3.ZERO,
                viewport = viewport(),
                painter = painter,
                widthPx = 24,
                heightPx = 18,
            )
        assertEquals("船不动时 20° 的行星必须铺满整窗", 1f, straight.coverage, 0f)

        // when：船右转 30°
        val skyViewport =
            SkyFrameGeometry.skyFrameViewport(
                eyeM = DoubleVec3.ZERO,
                viewport = viewport(),
                skyToStage = rotationOf(turnedRight30),
            )
        val afterTurn =
            SurfaceViewRasterizer.render(
                eyeM = DoubleVec3.ZERO,
                viewport = skyViewport,
                painter = painter,
                widthPx = 24,
                heightPx = 18,
            )

        // then：行星的圆面必须滑出舷窗（覆盖率下降）；留在原方位自转是缺陷
        assertTrue(
            "右转 30° 后行星应部分滑出舷窗，覆盖率实际 ${afterTurn.coverage}",
            afterTurn.coverage < 0.9f,
        )
        assertTrue("仍应看到一部分行星", afterTurn.coverage > 0f)
    }

    @Test
    fun `回归锁_窗面留在Stage坐标会让行星永远糊满整窗`() {
        // 旧实现（T2 路径）：眼与窗面都在 Stage，而 painter 的球心方向是天球坐标。
        // 两者从不一起转，所以覆盖率在任何姿态下都是 100% —— 看不出自己在飞离星球。
        val painter =
            FixedDirectionPainter(
                radiusM = sin(Math.toRadians(20.0)) * 1_000.0,
                eyeDistanceM = 1_000.0,
                centerDirectionUnit = skyForwardDouble,
            )
        val afterTurn =
            SurfaceViewRasterizer.render(
                eyeM = DoubleVec3.ZERO,
                viewport = viewport(), // 故意：Stage 窗面配天球方向
                painter = painter,
                widthPx = 24,
                heightPx = 18,
            )
        assertEquals(
            "旧实现的覆盖率与姿态无关，这正是「天体在视角方位位置不动」",
            1f,
            afterTurn.coverage,
            0f,
        )
    }

    /** 固定方向、纯色输出的测试用着色器（只看几何是否命中，不看颜色）。 */
    private class FixedDirectionPainter(
        override val radiusM: Double,
        override val eyeDistanceM: Double,
        override val centerDirectionUnit: DoubleVec3,
    ) : SurfaceViewPainter {
        override fun colorInto(sample: SurfaceSample, out: MutableLinearRgb) {
            out.set(0.5f, 0.5f, 0.5f)
        }
    }

    /** 向量长度（米）。 */
    private fun lengthOf(v: Vec3): Double = sqrt((v.x * v.x + v.y * v.y + v.z * v.z).toDouble())

    /** 两个方向之间的夹角（度）；任一为零向量时返回 NaN（断言会失败）。 */
    private fun angleDegreesOf(a: Vec3, b: Vec3): Double {
        val la = lengthOf(a)
        val lb = lengthOf(b)
        if (la <= 0.0 || lb <= 0.0) return Double.NaN
        val cosine = ((a.x * b.x + a.y * b.y + a.z * b.z) / (la * lb)).coerceIn(-1.0, 1.0)
        return Math.toDegrees(acos(cosine))
    }
}

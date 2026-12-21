package com.spacetraveler.surface

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.platform.toVec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

/**
 * 切片 H 的纯逻辑锁：表面角位移 `σ`、三层旋转复合、接管带插值、半球裁切下限。
 *
 * 全部只碰 [GroundSkyOrientation]，不依赖 SDK —— 天空朝向算错在模拟器上只会表现成
 * "星空慢慢歪"，人眼很难判，所以必须在这里锁死。
 */
class GroundSkyOrientationTest {

    private val earthRadiusM = 6_371_000.0

    @Test
    fun `走 100 米的地表星空应转过 弧长除半径`() {
        // 地球赤道上两点，间隔 100 m（用角度构造，避免自己算弧长时把误差带进来）
        val stepRad = 100.0 / earthRadiusM
        val a = DoubleVec3(0.0, 0.0, 1.0)
        val b = DoubleVec3(sin(stepRad), 0.0, kotlin.math.cos(stepRad))
        val sigma = GroundSkyOrientation.surfaceAngularDisplacementRad(a, b)
        assertEquals(stepRad, sigma, 1e-12)
    }

    @Test
    fun `角位移与向量长度无关_只认方向`() {
        val a = DoubleVec3(0.0, 0.0, 3.0)
        val b = DoubleVec3(0.0, 0.0, 7.0)
        assertEquals(0.0, GroundSkyOrientation.surfaceAngularDisplacementRad(a, b), 1e-12)
    }

    @Test
    fun `对跖点角位移是 pi`() {
        val sigma =
            GroundSkyOrientation.surfaceAngularDisplacementRad(
                DoubleVec3(0.0, 0.0, 1.0),
                DoubleVec3(0.0, 0.0, -1.0),
            )
        assertEquals(Math.PI, sigma, 1e-9)
    }

    @Test
    fun `零向量输入返回零而不是 NaN`() {
        val sigma =
            GroundSkyOrientation.surfaceAngularDisplacementRad(DoubleVec3.ZERO, DoubleVec3(0.0, 0.0, 1.0))
        assertEquals(0.0, sigma, 0.0)
    }

    @Test
    fun `ENU 基装进四元数后把天体轴向映射到当地基`() {
        // 锚向 +Z：east = +X、north = +Y、up = +Z（与 SurfaceFrame 的约定一致）
        val rotation =
            GroundSkyOrientation.enuFromBody(
                east = DoubleVec3(1.0, 0.0, 0.0),
                north = DoubleVec3(0.0, 1.0, 0.0),
                up = DoubleVec3(0.0, 0.0, 1.0),
            )
        val localUp = rotation.rotate(Vec3(0f, 0f, 1f))
        assertEquals(0f, localUp.x, 1e-6f)
        assertEquals(0f, localUp.y, 1e-6f)
        assertEquals(1f, localUp.z, 1e-6f)
    }

    @Test
    fun `非极点处 enuFromBody 必须把天体三个轴向送回 ENU 基`() {
        // BUG-0145 第 2 次复现的锁。上面那条测试的锚向是 +Z：此时"列向量基"的正向与逆向
        // 给出同一个结果，所以方向约定写反也全绿。
        // 契约（名字 / `rotation` 的复合顺序 / `groundSkyLook` 的共轭都按这个读）：
        //   天体 → ENU，即 `q.rotate(upBody) = (0,0,1)`、`q.rotate(eastBody) = (1,0,0)`。
        // 写成逆向时，23°N/10°E 实测 `q.rotate(upBody) ≈ (-0.17,-0.38,0.91)`（偏约 50°）。
        val frame =
            SurfaceFrame(
                anchorDirection = DoubleVec3(1.0, 1.0, 1.0).normalized(),
                bodyRadiusM = 6_371_000.0,
            )
        val rotation = GroundSkyOrientation.enuFromBody(frame.east, frame.north, frame.up)
        val upInEnu = rotation.rotate(frame.up.toVec3())
        assertEquals("天体天顶必须落在 ENU +Z", 0f, upInEnu.x, 1e-5f)
        assertEquals(0f, upInEnu.y, 1e-5f)
        assertEquals(1f, upInEnu.z, 1e-5f)
        val eastInEnu = rotation.rotate(frame.east.toVec3())
        assertEquals("当地东必须落在 ENU +X", 1f, eastInEnu.x, 1e-5f)
        assertEquals(0f, eastInEnu.y, 1e-5f)
        assertEquals(0f, eastInEnu.z, 1e-5f)
        val northInEnu = rotation.rotate(frame.north.toVec3())
        assertEquals(0f, northInEnu.x, 1e-5f)
        assertEquals("当地北必须落在 ENU +Y", 1f, northInEnu.y, 1e-5f)
        assertEquals(0f, northInEnu.z, 1e-5f)
    }

    @Test
    fun `三层复合在基准姿态为零时等于 StageFromENU`() {
        val stageFromEnu = FlightQuat.fromAxisAngle(Vec3(0f, 1f, 0f), 0.7f)
        val composed =
            GroundSkyOrientation.rotation(
                stageFromEnu = stageFromEnu,
                enuFromBody = FlightQuat.IDENTITY,
                bodyFromSky = FlightQuat.IDENTITY,
            )
        val expected = stageFromEnu.rotate(Vec3(0f, 0f, 1f))
        val actual = composed.rotate(Vec3(0f, 0f, 1f))
        assertEquals(expected.x, actual.x, 1e-6f)
        assertEquals(expected.y, actual.y, 1e-6f)
        assertEquals(expected.z, actual.z, 1e-6f)
    }

    @Test
    fun `接管带端点必须逐分量等于两端`() {
        val flight = FlightQuat.fromAxisAngle(Vec3(1f, 0f, 0f), 0.3f)
        val ground = FlightQuat.fromAxisAngle(Vec3(0f, 1f, 0f), 1.1f)
        assertEquals(flight, GroundSkyOrientation.blend(flight, ground, 0.0))
        assertEquals(ground, GroundSkyOrientation.blend(flight, ground, 1.0))
        // 越界的 t 也必须落在端点上（组合根的插值会给出 1.0000001）
        assertEquals(ground, GroundSkyOrientation.blend(flight, ground, 1.0000001))
        assertEquals(flight, GroundSkyOrientation.blend(flight, ground, -0.0000001))
    }

    @Test
    fun `接管带中点必须落在两个端点之间且连续`() {
        val flight = FlightQuat.fromAxisAngle(Vec3(0f, 1f, 0f), 0f)
        val ground = FlightQuat.fromAxisAngle(Vec3(0f, 1f, 0f), 1.0f)
        val mid = GroundSkyOrientation.blend(flight, ground, 0.5)
        val half = FlightQuat.fromAxisAngle(Vec3(0f, 1f, 0f), 0.5f)
        val a = mid.rotate(Vec3(1f, 0f, 0f))
        val b = half.rotate(Vec3(1f, 0f, 0f))
        assertEquals(a.x, b.x, 1e-4f)
        assertEquals(a.z, b.z, 1e-4f)
    }

    @Test
    fun `天体基准姿态对同一个种子确定_对不同种子不同`() {
        val first = GroundSkyOrientation.bodyBaseAttitude(1234L)
        val again = GroundSkyOrientation.bodyBaseAttitude(1234L)
        val other = GroundSkyOrientation.bodyBaseAttitude(1235L)
        assertEquals(first, again)
        assertTrue("相邻种子必须给出不同的姿态", first != other)
        // 单位四元数
        val length = kotlin.math.sqrt(first.x * first.x + first.y * first.y + first.z * first.z + first.w * first.w)
        assertEquals(1f, length, 1e-5f)
    }

    @Test
    fun `天体基准姿态的倾角不超过 35 度`() {
        val limit = sin(Math.toRadians(35.0 + 0.001)).toFloat()
        for (seed in 1L..64L) {
            val rotation = GroundSkyOrientation.bodyBaseAttitude(seed)
            val skyZenithInBody = rotation.rotate(Vec3(0f, 0f, 1f))
            assertTrue("种子 $seed 的倾角超出上限", kotlin.math.abs(skyZenithInBody.y) <= limit)
        }
    }

    @Test
    fun `半球第一天就落在地平线以下 1_5 度`() {
        val bottom = GroundSkyOrientation.hemisphereDirection(0, 0)
        val expectedZ = sin(Math.toRadians(-1.5))
        assertEquals(expectedZ, bottom.z, 1e-12)
        // 天顶方向
        val top = GroundSkyOrientation.hemisphereDirection(0, GroundSkyOrientation.HEMISPHERE_MERIDIAN_SEGMENTS)
        assertEquals(1.0, top.z, 1e-12)
        // 任何一个顶点的 z 都不得高于天顶、也不得低于裁切下限
        for (meridian in 0..GroundSkyOrientation.HEMISPHERE_MERIDIAN_SEGMENTS) {
            val direction = GroundSkyOrientation.hemisphereDirection(7, meridian)
            assertTrue(direction.z >= expectedZ - 1e-12)
            assertTrue(direction.z <= 1.0 + 1e-12)
            assertEquals(1.0, direction.length(), 1e-12)
        }
    }
}

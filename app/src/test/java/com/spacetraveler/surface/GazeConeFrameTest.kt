package com.spacetraveler.surface

import com.spacetraveler.flight.FlightQuat
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.toDoubleVec3
import com.spacetraveler.universe.SkyFrameGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 注视锥的**坐标系锁**（ADR-0012 的接线约定）：锥轴是"窗朝外的法线"，逐窗判定。
 *
 * ## 为什么必须是窗法线，而不是一个全局轴
 *
 * 飞船转向时天球整体在 Stage 里旋转（`SkyFrameGeometry.stageDirection` 乘
 * `skyRotation`），而**舱壁与窗是固定的**。玩家看到"行星从眼前移到侧面/窗外"，
 * 变的是"天体方向 ↔ 窗法线"的夹角。所以：
 *
 * 1. 同一颗行星随飞船转向，与某扇窗法线的夹角确实会从 0° 长到 40° 并出锥；
 * 2. 多扇窗的法线不同，同一个天体方向对它们算出的角不同 —— 一个全局轴
 *    （例如船头）无法同时代表所有窗的"玩家在看哪"，锥外的那扇窗必须单独降级。
 *
 * 这两条一旦被改坏（比如又换回单一全局轴），LOD 会静默失效：不报错，
 * 只是代理永远不降级 / 永远降级，与 `BUG-0001` 的"静默恒定"是同一类形态。
 */
class GazeConeFrameTest {

    /** 天球里的一颗行星方向（−Z，即"到站时正前方"）。 */
    private val bodySkyDirection = Vec3(0f, 0f, -1f)

    /** 正前方那扇窗朝外的法线（Stage）：房间不随飞船转向，所以它是常量。 */
    private val frontWindowOutward = DoubleVec3(0.0, 0.0, -1.0)

    /** 右侧那扇窗朝外的法线（Stage），用于验证"逐窗判定"。 */
    private val rightWindowOutward = DoubleVec3(1.0, 0.0, 0.0)

    /** 天球 → Stage 的旋转：绕 Y 轴转 [degrees] 度（这是 `skyRotation` 的直接构造，与 `Δ` 无关）。 */
    private fun skyToStageYawedBy(degrees: Double): FlightQuat =
        FlightQuat.fromAxisAngle(Vec3(0f, 1f, 0f), Math.toRadians(degrees).toFloat())

    /** 行星在 Stage 里的单位方向。 */
    private fun stageDirectionAfterYaw(degrees: Double): DoubleVec3 =
        SkyFrameGeometry.stageDirection(bodySkyDirection, skyToStageYawedBy(degrees)).toDoubleVec3()

    private fun angleDegrees(first: DoubleVec3, second: DoubleVec3): Double =
        Math.toDegrees(GazeConeLod.angleRadOf(first, second))

    @Test
    fun `正前方窗_转向后夹角从零长到偏航角并出锥`() {
        assertEquals(0.0, angleDegrees(frontWindowOutward, stageDirectionAfterYaw(0.0)), 1e-4)
        assertEquals(40.0, angleDegrees(frontWindowOutward, stageDirectionAfterYaw(40.0)), 1e-3)
        assertTrue(GazeConeLod.isInsideCone(frontWindowOutward, stageDirectionAfterYaw(40.0), Math.toRadians(60.0)))
        assertFalse(
            "偏航 40° 后必须出 30° 锥，否则代理永不降级",
            GazeConeLod.isInsideCone(frontWindowOutward, stageDirectionAfterYaw(40.0), Math.toRadians(30.0)),
        )
    }

    @Test
    fun `同一宇宙方向_两扇窗的法线夹角不同_必须逐窗判定`() {
        // 偏航 40° 后行星在 Stage 里位于约 (−0.64, 0, −0.77)
        val stageDirection = stageDirectionAfterYaw(40.0)
        val frontAngle = angleDegrees(frontWindowOutward, stageDirection)
        val rightAngle = angleDegrees(rightWindowOutward, stageDirection)
        assertEquals(40.0, frontAngle, 1e-3)
        assertEquals(130.0, rightAngle, 1e-3)
        // 同一帧、同一颗行星：正前窗要保留代理，右侧窗必须是锥外
        val halfAngle = Math.toRadians(45.0)
        assertTrue(GazeConeLod.isInsideCone(frontWindowOutward, stageDirection, halfAngle))
        assertFalse(GazeConeLod.isInsideCone(rightWindowOutward, stageDirection, halfAngle))
    }

    @Test
    fun `拿船头当锥轴会把偏航角放大一倍_跨坐标系比较`() {
        // 真实天球旋转 R 是状态字段（不再由 A 反算）；转向只改 R，Δ 不动。
        // 船头 = A·forward（虚拟天球朝向，不是 Stage 轴）；天体方向 = R·d。
        // 偏航 40° 时两者夹角是 80°，而真实"窗法线 → 天体"夹角是 40°。
        val attitude = FlightQuat.fromAxisAngle(Vec3(0f, 1f, 0f), Math.toRadians(40.0).toFloat())
        val shipHeading = attitude.rotate(Vec3.FORWARD).toDoubleVec3()
        val stageDirection =
            SkyFrameGeometry
                .stageDirection(bodySkyDirection, attitude.conjugate())
                .toDoubleVec3()
        assertEquals(80.0, angleDegrees(shipHeading, stageDirection), 1e-2)
        assertEquals(40.0, angleDegrees(frontWindowOutward, stageDirection), 1e-2)
        assertFalse(
            "跨坐标系相比：锥内判定跟着错一倍",
            GazeConeLod.isInsideCone(shipHeading, stageDirection, Math.toRadians(45.0)),
        )
    }
}

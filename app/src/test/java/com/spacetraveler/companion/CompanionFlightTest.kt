package com.spacetraveler.companion

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs

/**
 * 蜂鸟运动学与悬停几何的纯 JVM 测试。
 *
 * ## 断言的是"性质"，不是调参值
 *
 * `CompanionSpec` 里那些数（ω=6、ζ=1、1.8 m/s、8 m/s²）是按"悬停时会轻轻飘、
 * 跟随时半秒内追上"定的，**还会再调**。所以这里锁的是产品口径：
 * 起步不过冲、速度与加速度不超上限、头部禁区不穿、转向走最短弧、到位判据双侧成立。
 * 把每个数都写死在断言里，会让下一次微调变成"改测试"。
 */
class CompanionFlightTest {

    /** 一帧（60 Hz）。 */
    private val frame = 1f / 60f

    /**
     * 跑到停稳或超时，返回最后一帧与峰值速度 / 加速度。
     *
     * @param seconds 最多跑多久
     */
    private fun fly(
        start: CompanionMotion,
        target: Vec3,
        seconds: Float,
    ): Triple<CompanionMotion, Float, Float> {
        var motion = start
        var maxSpeed = 0f
        var maxAccel = 0f
        repeat((seconds / frame).toInt()) {
            val next = CompanionFlight.step(motion, target, frame)
            maxAccel = maxOf(maxAccel, (next.velocityMps - motion.velocityMps).length() / frame)
            maxSpeed = maxOf(maxSpeed, next.velocityMps.length())
            motion = next
        }
        return Triple(motion, maxSpeed, maxAccel)
    }

    @Test
    fun `起点即目标时不产生速度`() {
        val point = Vec3(0.5f, 1.4f, -0.6f)
        val next = CompanionFlight.step(CompanionMotion.at(point), point, frame)
        assertEquals(0f, next.velocityMps.length(), 1e-4f)
        assertEquals(point, next.positionM)
    }

    @Test
    fun `暂停帧不推进位置`() {
        val motion = CompanionMotion(Vec3(0f, 1.4f, 0f), Vec3(0.2f, 0f, 0f))
        val next = CompanionFlight.step(motion, Vec3(0f, 1.4f, -1f), 0f)
        assertEquals(motion, next)
    }

    @Test
    fun `0点15米外的目标 1点5秒内收敛到毫米级`() {
        // 设计 §6：0.15 m 的内偏是召唤后的常态位移，问的是"能不能判到位并停住"
        val target = Vec3(0f, 1.4f, -0.55f)
        val start = CompanionMotion.at(Vec3(target.x, target.y, target.z + 0.15f))
        val (motion, _, _) = fly(start, target, seconds = 1.5f)
        assertTrue(
            "1.5 s 后应已收敛，实际偏差 ${motion.positionM.distanceTo(target)}",
            motion.positionM.distanceTo(target) < 0.02f,
        )
        assertTrue("到位时速度应很小，实际 ${motion.velocityMps.length()}", motion.velocityMps.length() < 0.08f)
    }

    @Test
    fun `速度与加速度始终被限幅`() {
        // 3 m 的召唤跳变：最坏情况，测的是限幅不是调参
        val target = Vec3(2f, 2f, -2f)
        val (_, maxSpeed, maxAccel) = fly(CompanionMotion.at(Vec3.ZERO), target, seconds = 4f)
        assertTrue("峰值速度 $maxSpeed 超过 ${CompanionSpec.MAX_SPEED_MPS}", maxSpeed <= CompanionSpec.MAX_SPEED_MPS + 0.03f)
        assertTrue("峰值加速度 $maxAccel 超过 ${CompanionSpec.MAX_ACCEL_MPS2}", maxAccel <= CompanionSpec.MAX_ACCEL_MPS2 + 0.06f)
    }

    @Test
    fun `临界阻尼不越位`() {
        // ζ = 1：沿 +Z 飞向 1 m 外的点，位置沿路径单调推进，不应越过目标（允许 2 mm 数值毛刺）
        val target = Vec3(0f, 1.4f, 0f)
        var motion = CompanionMotion.at(Vec3(0f, 1.4f, 1f))
        repeat(240) {
            motion = CompanionFlight.step(motion, target, frame)
            assertTrue("越过了目标：z=${motion.positionM.z}", motion.positionM.z >= -0.002f)
        }
    }

    @Test
    fun `头部禁区把目标推到半径之外`() {
        val eye = Vec3(0f, 1.6f, 0f)
        val safe = CompanionFlight.keepOutOfHead(targetM = eye, eyeM = eye)
        assertEquals(CompanionSpec.HEAD_KEEPOUT_RADIUS_M, safe.distanceTo(eye), 0.01f)
    }

    @Test
    fun `头部禁区之外的目标原样返回`() {
        val eye = Vec3(0f, 1.6f, 0f)
        val outside = Vec3(0f, 1.5f, -0.55f)
        assertEquals(outside, CompanionFlight.keepOutOfHead(outside, eye))
    }

    @Test
    fun `悬停点在玩家侧前方`() {
        val eye = Vec3(0f, 1.6f, 0f)
        val hover = CompanionHover.hoverPoint(eye, Vec3.FORWARD, Vec3.UP)
        assertTrue("应在视线前方：z=${hover.z}", hover.z < -0.3f)
        assertTrue("应略高于眼位：y=${hover.y}", hover.y > 1.6f)
        assertTrue("应偏右：x=${hover.x}", hover.x > 0.05f)
    }

    @Test
    fun `待机位在右下方且可被看见`() {
        val park = CompanionHover.parkPoint(Vec3(0f, 1.6f, 0f), Vec3.FORWARD, Vec3.UP)
        assertTrue("待机位应在右下方：$park", park.x > 0.2f && park.y < 1.6f)
        assertTrue("待机位不能贴脸：$park", park.distanceTo(Vec3(0f, 1.6f, 0f)) > CompanionSpec.HEAD_KEEPOUT_RADIUS_M)
    }

    @Test
    fun `视角前向退化时悬停点仍可算`() {
        val eye = Vec3(0f, 1.6f, 0f)
        val hover = CompanionHover.hoverPoint(eye, Vec3.ZERO, Vec3.ZERO)
        assertTrue("退化前向不应产生 NaN", !hover.x.isNaN() && !hover.y.isNaN() && !hover.z.isNaN())
        assertTrue("应仍有距离", hover.distanceTo(eye) > 0.2f)
    }

    @Test
    fun `转向走最短弧`() {
        // 目标在 179°（向右一小步）而不是向左 359°
        val nearFlip = CompanionFlight.yawTowards(0f, PI.toFloat() - 0.02f, frame)
        assertTrue("应向右转一小步，实际 $nearFlip", nearFlip > 0f && nearFlip < 0.2f)
        val other = CompanionFlight.yawTowards(0f, -PI.toFloat() + 0.02f, frame)
        assertTrue("应向左转一小步，实际 $other", other < 0f && other > -0.2f)
    }

    @Test
    fun `单帧转角不超过角速度上限`() {
        val maxStep = Math.toRadians(CompanionSpec.YAW_RATE_DEG_PER_S.toDouble()).toFloat() * frame
        val next = CompanionFlight.yawTowards(0f, PI.toFloat() * 0.5f, frame)
        assertEquals(maxStep, abs(CompanionFlight.wrapRadians(next)), 1e-4f)
    }

    @Test
    fun `朝向目标在水平面内解算`() {
        val eye = Vec3(0f, 1.6f, 0f)
        // 正前方 (−Z) 是偏航 0
        assertEquals(0f, CompanionFlight.yawLookingAt(eye, Vec3(0f, 1.0f, -1f)), 1e-3f)
        // +X 在右手侧：绕 +Y 正角把 −Z 转向 −X（向右是负角），所以是 −90°
        assertEquals(-PI.toFloat() * 0.5f, CompanionFlight.yawLookingAt(eye, Vec3(1f, 1.6f, 0f)), 1e-3f)
        // 竖直看向头顶：水平距离为 0，退回 0 而不是 NaN
        assertEquals(0f, CompanionFlight.yawLookingAt(eye, Vec3(0f, 2.5f, 0f)), 1e-3f)
    }

    @Test
    fun `到位判据同时看距离与速度`() {
        val target = Vec3(0f, 1.4f, 0f)
        assertTrue(CompanionFlight.arrived(CompanionMotion.at(target), target))
        // 差 1 cm 且龟速：算到位
        assertTrue(
            CompanionFlight.arrived(
                CompanionMotion(target + Vec3(0.01f, 0f, 0f), Vec3(0f, 0f, 0.01f)),
                target,
            ),
        )
        // 差 5 mm 但还在飞：不算到位（否则会在目标点闪一下 Idle 再切回飞）
        assertTrue(
            !CompanionFlight.arrived(
                CompanionMotion(target + Vec3(0f, 0f, 0.005f), Vec3(0f, 0f, 0.2f)),
                target,
            ),
        )
        // 距离太远：不算
        assertTrue(!CompanionFlight.arrived(CompanionMotion.at(target + Vec3(0.2f, 0f, 0f)), target))
    }

    @Test
    fun `悬停微动有界且非零`() {
        var maxUp = 0f
        var maxRight = 0f
        var maxYaw = 0f
        var time = 0f
        while (time < 60f) {
            val offset = CompanionHover.bobOffset(time, Vec3.UP, Vec3.RIGHT)
            maxUp = maxOf(maxUp, abs(offset.y))
            maxRight = maxOf(maxRight, abs(offset.x))
            maxYaw = maxOf(maxYaw, abs(CompanionHover.bobYaw(time)))
            time += frame
        }
        assertTrue("上行抖动 $maxUp", maxUp <= CompanionSpec.BOB_UP_AMPLITUDE_M + 1e-3f)
        assertTrue("右向抖动 $maxRight", maxRight <= CompanionSpec.BOB_RIGHT_AMPLITUDE_M + 1e-3f)
        assertTrue("偏航抖动 $maxYaw", maxYaw <= CompanionSpec.BOB_YAW_AMPLITUDE_RAD + 1e-3f)
        assertTrue("抖动不能恒为 0（否则等于没实现）", maxUp > 0.005f && maxYaw > 0.01f)
    }

    @Test
    fun `悬停微动在时间上连续`() {
        // 相邻两帧的抖动差必须很小，否则画面上是"一顿一顿"
        val a = CompanionHover.bobOffset(12.345f, Vec3.UP, Vec3.RIGHT)
        val b = CompanionHover.bobOffset(12.345f + frame, Vec3.UP, Vec3.RIGHT)
        assertTrue("相邻帧抖动差 ${b.distanceTo(a)}", b.distanceTo(a) < 0.002f)
    }

    @Test
    fun `跟头平滑与帧率无关`() {
        // 同样 0.5 s：60 帧与 30 帧的结果应落在同一处（误差来自离散步长）
        val desired = Vec3(1f, 0f, 0f)
        fun converge(step: Float): Vec3 {
            var point = Vec3.ZERO
            val count = (0.5f / step).toInt()
            repeat(count) { point = CompanionHover.smooth(point, desired, step, 0.25f) }
            return point
        }
        val at60 = converge(frame)
        val at30 = converge(2f * frame)
        assertTrue("帧率相关：60fps=$at60 30fps=$at30", at60.distanceTo(at30) < 0.02f)
        assertTrue("应确实朝目标靠近", at60.x > 0.8f)
    }

    @Test
    fun `首帧平滑直接取目标`() {
        val desired = Vec3(0f, 1.4f, -0.55f)
        assertEquals(desired, CompanionHover.smooth(null, desired, frame, 0.25f))
    }

    @Test
    fun `右向量与前方正交且指向右手`() {
        val right = CompanionHover.rightOf(Vec3.FORWARD, Vec3.UP)
        assertEquals(0f, Vec3.dot(right, Vec3.FORWARD), 1e-6f)
        assertTrue("右手侧应为 +X，实际 $right", right.x > 0.9f)
    }
}

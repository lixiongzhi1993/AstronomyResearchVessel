package com.spacetraveler.locomotion

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [ThumbstickSteering] 的回归锁：摇杆方向如何解到世界里。
 *
 * ## 为什么必须锁
 *
 * 真机输入只有一处能被玩家直接感知："前推到底朝哪走"。符号或左右反一档，
 * 表现是"推前反而退""推右往左飘"—— 这类错误在模拟器上永远测不出来
 * （模拟器不派发摇杆轴，KB C15），只能靠这两条纯函数断言 + 真机一次目视。
 *
 * 锁住四件事：
 *
 * 1. 前推 = 头部朝向（朝 −Z 时为 yaw 0）；
 * 2. 右推 = 头的右手边（朝 −Z 时为 yaw −90°，即 −X）；
 * 3. 斜推归一（(1,1) 的推杆量是 1，不是 1.414）；
 * 4. 头姿退化（看天 / 没数据）时退回世界 −Z，不产生 NaN。
 */
class ThumbstickSteeringTest {

    private val facingForward = Vec3(0f, 0f, -1f)

    @Test
    fun `前推沿着头部朝向`() {
        val aim = ThumbstickSteering.resolve(facingForward, stickX = 0f, stickY = 1f)
        assertNotNull(aim)
        assertEquals(1f, aim!!.magnitude, 1e-6f)
        assertEquals(0f, aim.yawRadians, 1e-6f)
    }

    @Test
    fun `右推落在头的右手边`() {
        // 朝 −Z 时右手边是 +X，而 Holoport 的口径是"−X 为 +90°"，所以这里必须是 −90°
        val aim = ThumbstickSteering.resolve(facingForward, stickX = 1f, stickY = 0f)
        assertNotNull(aim)
        assertEquals(1f, aim!!.magnitude, 1e-6f)
        assertEquals(-Math.PI.toFloat() / 2f, aim.yawRadians, 1e-5f)
    }

    @Test
    fun `左推落在头的左手边`() {
        val aim = ThumbstickSteering.resolve(facingForward, stickX = -1f, stickY = 0f)
        assertNotNull(aim)
        assertEquals(Math.PI.toFloat() / 2f, aim!!.yawRadians, 1e-5f)
    }

    @Test
    fun `斜推归一到一个满推杆`() {
        val aim = ThumbstickSteering.resolve(facingForward, stickX = 1f, stickY = 1f)
        assertNotNull(aim)
        // 模长 1.414 必须夹到 1：否则斜着推比直推走得更远（产品上不可接受）
        assertEquals(1f, aim!!.magnitude, 1e-6f)
        // 斜推方位 = 正前方与右手的角平分线 = −45°
        assertEquals(-Math.PI.toFloat() / 4f, aim.yawRadians, 1e-5f)
    }

    @Test
    fun `摇杆在中心时推杆量为零且方位有定义`() {
        val aim = ThumbstickSteering.resolve(facingForward, stickX = 0f, stickY = 0f)
        assertNotNull(aim)
        assertEquals(0f, aim!!.magnitude, 0f)
        assertEquals(0f, aim.yawRadians, 1e-6f)
    }

    @Test
    fun `头姿退化时退回世界正前方`() {
        // 抬头看天（前向接近 +Y）：水平前向退化 ⇒ 用 −Z，不能产生 NaN
        val up = Vec3(0f, 1f, 0f)
        val aim = ThumbstickSteering.resolve(up, stickX = 0f, stickY = 1f)
        assertNotNull(aim)
        assertTrue(aim!!.yawRadians.isFinite())
        assertEquals(0f, aim.yawRadians, 1e-5f)
        // 没有任何头姿也一样
        val missing = ThumbstickSteering.resolve(null, stickX = 0f, stickY = 1f)
        assertNotNull(missing)
        assertEquals(0f, missing!!.yawRadians, 1e-5f)
    }

    @Test
    fun `非有限读数按没有推杆处理`() {
        assertNull(ThumbstickSteering.resolve(facingForward, Float.NaN, 1f))
        assertNull(ThumbstickSteering.resolve(facingForward, 0f, Float.POSITIVE_INFINITY))
    }

    @Test
    fun `超出单位的读数被夹住`() {
        val aim = ThumbstickSteering.resolve(facingForward, stickX = 0f, stickY = 4f)
        assertNotNull(aim)
        assertEquals(1f, aim!!.magnitude, 1e-6f)
    }

    @Test
    fun `转向后前推仍沿着新的头部朝向`() {
        // 头朝 −X（yaw = +90°）：前推必须得到 +90°，而不是固定 −Z
        val facingLeft = Vec3(-1f, 0f, 0f)
        val aim = ThumbstickSteering.resolve(facingLeft, stickX = 0f, stickY = 1f)
        assertNotNull(aim)
        assertEquals(Math.PI.toFloat() / 2f, aim!!.yawRadians, 1e-5f)
    }
}

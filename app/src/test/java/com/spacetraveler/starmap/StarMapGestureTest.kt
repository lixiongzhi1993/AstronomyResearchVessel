package com.spacetraveler.starmap

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 手柄握持手势 → 星图操作（纯函数）。
 *
 * 判据全部是"物体跟着手走"这一条语义的推论：手往右 ⇒ 内容往右 ⇒ 焦点往左让；
 * 双手拉开 ⇒ 内容放大 ⇒ 视半径变小。真机方向若反了，只需改
 * [StarMapGesture.ROTATION_SIGN] 一处（其它符号都在这里用 `assertEquals` 钉住）。
 */
class StarMapGestureTest {

    private val forwardZ = com.spacetraveler.math.Vec3(0f, 0f, 1f)
    private val upY = com.spacetraveler.math.Vec3(0f, 1f, 0f)

    private fun hand(
        x: Float,
        y: Float = 0f,
        z: Float = 0f,
        gripHeld: Boolean = true,
        forward: com.spacetraveler.math.Vec3 = forwardZ,
    ) = StarMapHand(
        gripHeld = gripHeld,
        positionM = com.spacetraveler.math.Vec3(x, y, z),
        forward = forward,
        up = upY,
    )

    private fun input(
        right: StarMapHand? = null,
        left: StarMapHand? = null,
        yawRadians: Double = 0.0,
        pitchRadians: Double = 0.0,
    ) = StarMapGestureInput(
        yawRadians = yawRadians,
        pitchRadians = pitchRadians,
        left = left,
        right = right,
    )

    // ------------------------------------------------------------------ 门槛

    /** 没有上一帧基准 ⇒ 不产生增量（第一次抓住东西时位置是绝对量，没有"变化"可言）。 */
    @Test
    fun `没有上一帧时不产生增量`() {
        assertNull(StarMapGesture.resolve(null, input(right = hand(0.1f))))
    }

    /** 没按握持键 ⇒ 不动（与中央球抓取同一条语义，BUG-0022）。 */
    @Test
    fun `没有握持时不产生增量`() {
        assertNull(
            StarMapGesture.resolve(
                input(right = hand(0f, gripHeld = false)),
                input(right = hand(0.1f, gripHeld = false)),
            ),
        )
    }

    /** 握持数变化的那一帧不做动作：这一帧的位移是"刚捏上 / 刚松开"造成的跳变。 */
    @Test
    fun `握持数变化的那一帧不动`() {
        val previous = input(right = hand(0f))
        val now = input(right = hand(0.2f), left = hand(-0.2f))
        assertNull(StarMapGesture.resolve(previous, now))
    }

    // ------------------------------------------------------------ 单手平移

    /** 手往右挪 10 cm ⇒ 内容往右挪 ⇒ 交给 `pan` 的是 −0.10 m（焦点让位）。 */
    @Test
    fun `右手右移时焦点反向让位`() {
        val delta = StarMapGesture.resolve(input(right = hand(0f)), input(right = hand(0.10f)))
        assertTrue(delta != null)
        assertEquals(-0.10, delta!!.rightM, 1e-6)
        assertEquals(0.0, delta.upM, 1e-6)
        assertEquals(0.0, delta.forwardM, 1e-6)
        assertEquals(StarMapGestureSource.SINGLE_HAND, delta.source)
        assertTrue(delta.isActive)
    }

    /** 手往上挪 ⇒ 内容往上 ⇒ 焦点往下让。 */
    @Test
    fun `右手上移时焦点反向让位`() {
        val delta = StarMapGesture.resolve(input(right = hand(0f)), input(right = hand(0f, y = 0.10f)))
        assertEquals(-0.10, delta!!.upM, 1e-6)
    }

    /** 手往远处推（−Z）⇒ 内容往深处走 ⇒ 焦点朝观察者让（forward 为负）。 */
    @Test
    fun `右手前推时焦点反向让位`() {
        val delta = StarMapGesture.resolve(input(right = hand(0f)), input(right = hand(0f, z = -0.10f)))
        assertEquals(-0.10, delta!!.forwardM, 1e-6)
    }

    /**
     * 星图被转过 90° 之后，"手往右挪"仍然对应画面的右方向，而不是世界的 +X。
     *
     * 这条锁的是"位移必须投影到画面轴"：不投影的话，转完星图再拖会变成往里推。
     */
    @Test
    fun `平移按画面轴投影`() {
        // 偏航 90°：画面右 = 世界 −Z
        val yaw = Math.PI / 2.0
        val delta = StarMapGesture.resolve(
            input(right = hand(0f), yawRadians = yaw),
            input(right = hand(0f, z = -0.10f), yawRadians = yaw),
        )
        assertEquals(-0.10, delta!!.rightM, 1e-6)
    }

    /** 只有一只右手（模拟器）时，左手缺席不能把整条链路卡死。 */
    @Test
    fun `只有右手时按单手处理`() {
        val delta = StarMapGesture.resolve(input(right = hand(0f)), input(right = hand(0.10f)))
        assertEquals(StarMapGestureSource.SINGLE_HAND, delta!!.source)
    }

    // ------------------------------------------------------------ 手腕旋转

    /** 手腕转 0.01 rad（0.57°）落在死区里：手柄噪声不该让星图自己慢慢转。 */
    @Test
    fun `小于死区的扭转被忽略`() {
        val angle = StarMapGesture.ROTATION_DEAD_ZONE_RADIANS * 0.6
        val turned = com.spacetraveler.math.Vec3(
            kotlin.math.sin(angle).toFloat(),
            0f,
            kotlin.math.cos(angle).toFloat(),
        )
        val delta = StarMapGesture.resolve(
            input(right = hand(0f)),
            input(right = hand(0f, forward = turned)),
        )
        assertTrue(delta == null || !delta.isActive)
    }

    /** 转过死区 ⇒ 产生方位增量，且符号由 [StarMapGesture.ROTATION_SIGN] 统一决定。 */
    @Test
    fun `超过死区的扭转产生方位增量`() {
        val angle = 0.20
        val turned = com.spacetraveler.math.Vec3(
            kotlin.math.sin(angle).toFloat(),
            0f,
            kotlin.math.cos(angle).toFloat(),
        )
        val delta = StarMapGesture.resolve(
            input(right = hand(0f)),
            input(right = hand(0f, forward = turned)),
        )
        assertTrue(delta != null)
        assertTrue(abs(delta!!.yawRadians) > 0.0)
        // 没有平移：三个位移分量都应该是 0
        assertEquals(0.0, delta.rightM, 1e-9)
        assertEquals(0.0, delta.upM, 1e-9)
        assertEquals(0.0, delta.forwardM, 1e-9)
    }

    // ------------------------------------------------------------ 双手捏合

    /** 双手拉开一倍 ⇒ 视半径倍率 2.0（内容放大一倍）。 */
    @Test
    fun `双手拉开放大`() {
        val previous = input(right = hand(0.30f), left = hand(-0.30f))
        val now = input(right = hand(0.60f), left = hand(-0.60f))
        val delta = StarMapGesture.resolve(previous, now)
        assertEquals(StarMapGestureSource.TWO_HANDS, delta!!.source)
        assertEquals(2.0, delta.zoomFactor, 1e-4)
        // 中点没动 ⇒ 不该产生平移
        assertEquals(0.0, delta.rightM, 1e-4)
    }

    /** 双手合拢一半 ⇒ 视半径倍率 0.5（内容缩小）。 */
    @Test
    fun `双手合拢缩小`() {
        val previous = input(right = hand(0.60f), left = hand(-0.60f))
        val now = input(right = hand(0.30f), left = hand(-0.30f))
        val delta = StarMapGesture.resolve(previous, now)
        assertEquals(0.5, delta!!.zoomFactor, 1e-4)
    }

    /** 间距过小（一只手刚松开）时不缩放：倍率会爆掉，等于"一帧从星团跳到行星系"。 */
    @Test
    fun `双手间距过小时不缩放`() {
        val previous = input(right = hand(0.30f), left = hand(-0.30f))
        val now = input(right = hand(0.01f), left = hand(-0.01f))
        val delta = StarMapGesture.resolve(previous, now)
        assertEquals(1.0, delta!!.zoomFactor, 1e-9)
    }

    /** 单帧倍率被夹住（0.5–2.0）：极端手势不会让画面一帧跳穿。 */
    @Test
    fun `单帧倍率被夹紧`() {
        val previous = input(right = hand(0.05f), left = hand(-0.05f))
        val now = input(right = hand(0.50f), left = hand(-0.50f))
        val delta = StarMapGesture.resolve(previous, now)
        assertEquals(StarMapGesture.MAX_ZOOM_FACTOR_PER_FRAME, delta!!.zoomFactor, 1e-6)
    }

    /** 上一帧缺左手（真机丢帧 / 模拟器）时退回 null，而不是按右手硬算出一个假的缩放。 */
    @Test
    fun `双手数据不全时不缩放`() {
        assertNull(
            StarMapGesture.resolve(
                input(right = hand(0.30f)),
                input(right = hand(0.60f), left = hand(-0.60f)),
            ),
        )
    }

    /** 双手平移按双手中点算：两只手一起往右挪 10 cm 等于单手右移 10 cm。 */
    @Test
    fun `双手一起移动按中点平移`() {
        val previous = input(right = hand(0.30f), left = hand(-0.30f))
        val now = input(right = hand(0.40f), left = hand(-0.20f))
        val delta = StarMapGesture.resolve(previous, now)
        assertEquals(-0.10, delta!!.rightM, 1e-4)
    }

    /** 什么都没动 ⇒ 不活跃（不该打断程序驱动的联动动画）。 */
    @Test
    fun `静止时不活跃`() {
        val delta = StarMapGesture.resolve(input(right = hand(0.2f)), input(right = hand(0.2f)))
        assertTrue(delta == null || !delta.isActive)
    }
}

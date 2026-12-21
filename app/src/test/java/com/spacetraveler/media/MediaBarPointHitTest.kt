package com.spacetraveler.media

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 沉浸控制条的**落点命中**（平台点击 / 调试注入走的那一条）。
 *
 * 与射线版共用同一组矩形与同一套投影，所以这里同时锁两件事：
 * 1. 每个按钮的矩形中心必须命中**它自己**（`interactive-affordance.mdc` §二：画多大就判多大）；
 * 2. 射线版与落点版对同一位置给出**同一个**动作（两条输入不许各有一份实现）。
 */
class MediaBarPointHitTest {

    private val eye = Vec3(0f, 0f, 0f)
    private val forward = Vec3(0f, 0f, -1f)
    private val pose = mediaBarPose(eye, forward)

    /** 条内归一化位置 → 世界落点。 */
    private fun pointAt(u: Float, v: Float): Vec3 = mediaBarPointAtUv(pose, u, v)

    @Test
    fun `每个按钮的矩形中心命中它自己`() {
        for ((action, rect) in MediaBarSpec.buttons) {
            val u = (rect.left + rect.right) / 2f
            val v = (rect.top + rect.bottom) / 2f
            val hit = mediaBarPointHit(pose, pointAt(u, v))
            assertEquals("按钮 $action 的中心必须命中自己", action, hit?.action)
        }
    }

    @Test
    fun `按钮缝隙判空白 但仍归控制条这块面`() {
        // PLAY_PAUSE 右界 0.095，SEEK_BACK 左界 0.105：0.100 落在缝隙里
        val gap = pointAt(0.100f, 0.5f)
        assertNull("缝隙不能算任何一个按钮", mediaBarPointHit(pose, gap))
        // 缝隙仍归控制条这张面（否则点击会穿透到画面 → 意外暂停 / 意外退出）
        assertTrue("缝隙仍归控制条这张面", mediaBarPointContains(pose, gap))
    }

    @Test
    fun `上下边距算面内空白 不算按钮`() {
        // ROW_TOP = 0.18：0.05 在按钮带之外、但仍在条内
        val margin = pointAt(0.5f, 0.05f)
        assertNull(mediaBarPointHit(pose, margin))
        assertTrue(mediaBarPointContains(pose, margin))
    }

    @Test
    fun `条外两米判不到`() {
        val far = pose.centerM + pose.rightAxis() * 2f
        assertNull(mediaBarPointHit(pose, far))
        assertFalse(mediaBarPointContains(pose, far))
    }

    @Test
    fun `条前后 3 厘米仍算命中 吸收手抖与面板厚度`() {
        val target = pointAt(0.055f, 0.5f) // PLAY_PAUSE 中心
        assertNotNull("正面 3 cm 要算命中", mediaBarPointHit(pose, target + pose.toEye * 0.03f))
        assertNotNull("背面 3 cm 也要算（面板有厚度）", mediaBarPointHit(pose, target - pose.toEye * 0.03f))
    }
    @Test
    fun `离面 20 厘米的点不算这条控制条`() {
        val target = pointAt(0.055f, 0.5f)
        val far = target + pose.toEye * 0.2f
        assertNull("远处的点不能被前面的控制条抢走", mediaBarPointHit(pose, far))
        assertFalse(mediaBarPointContains(pose, far))
    }

    @Test
    fun `进度条落点给出横向比例`() {
        val track = MediaBarSpec.trackRect
        val hit =
            mediaBarPointHit(pose, pointAt((track.left + track.right) / 2f, 0.5f))
                ?: throw AssertionError("进度条中点必然命中")
        assertEquals(MediaBarAction.SEEK_TRACK, hit.action)
        assertEquals("中点应给出约 50%", 0.5, hit.fraction.toDouble(), 0.02)
    }

    @Test
    fun `音量与投影按钮各自独立`() {
        val volume = MediaBarSpec.buttons.first { it.first == MediaBarAction.VOLUME }.second
        val projection = MediaBarSpec.buttons.first { it.first == MediaBarAction.PROJECTION }.second
        assertEquals(
            MediaBarAction.VOLUME,
            mediaBarPointHit(pose, pointAt((volume.left + volume.right) / 2f, 0.5f))?.action,
        )
        assertEquals(
            MediaBarAction.PROJECTION,
            mediaBarPointHit(pose, pointAt((projection.left + projection.right) / 2f, 0.5f))?.action,
        )
    }

    @Test
    fun `射线版与落点版在同一位置给出同一个动作`() {
        for ((action, rect) in MediaBarSpec.buttons) {
            val u = (rect.left + rect.right) / 2f
            val point = pointAt(u, 0.5f)
            val byPoint = mediaBarPointHit(pose, point)
            // 从眼睛朝这个点发射线（与平台"注视 + 捏合"的几何一致）
            val byRay = mediaBarHit(pose, eye, point - eye)
            assertEquals(action, byPoint?.action)
            assertEquals("射线与落点必须给出同一个动作（$action）", byPoint?.action, byRay?.action)
        }
    }

    @Test
    fun `每个按钮的横向区间内任意位置都命中它自己`() {
        for ((action, rect) in MediaBarSpec.buttons) {
            for (u in listOf(rect.left + 0.002f, (rect.left + rect.right) / 2f, rect.right - 0.002f)) {
                assertEquals("u=$u 应命中 $action", action, mediaBarPointHit(pose, pointAt(u, 0.5f))?.action)
            }
        }
        // 未被归一化的方向不许把落点推过面（历史 BUG：看着按钮却点不中）
        val stretched = (pointAt(0.055f, 0.5f) - eye) * 7f
        assertEquals(MediaBarAction.PLAY_PAUSE, mediaBarHit(pose, eye, stretched)?.action)
    }
}

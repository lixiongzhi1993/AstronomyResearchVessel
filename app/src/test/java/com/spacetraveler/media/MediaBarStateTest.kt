package com.spacetraveler.media

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 沉浸控制条的**显隐状态机**验收。
 *
 * 这些断言锁的是"什么时候该收起"这条最容易做错的规则：
 * 收早了玩家找不到控制，收晚了控制条一直挡画面。
 */
class MediaBarStateTest {
    @Test
    fun visibilityChangesNotifyWindowEvenAfterTheLastPlaybackFrame() {
        val changes = mutableListOf<Boolean>()
        val bar = MediaBarState(3f) { changes.add(it) }
        bar.summon()
        bar.summon()
        bar.tick(3.1f, pointerOnBar = false, draggingTrack = false, playing = true)
        bar.summon()
        bar.tick(60f, pointerOnBar = false, draggingTrack = false, playing = false)
        assertEquals(listOf(true, false, true), changes)
        bar.dismiss()
        bar.dismiss()
        assertEquals(listOf(true, false, true, false), changes)
    }


    @Test
    fun `播放中四秒无交互后自动收起`() {
        val state = MediaBarState(autoHideSeconds = 4f)
        state.summon()
        assertTrue("召唤后必须可见", state.visible)
        // 3.9 s：还在
        assertFalse("未到时限不该收起", state.tick(3.9f, pointerOnBar = false, draggingTrack = false, playing = true))
        assertTrue(state.visible)
        // 再 0.2 s：越过 4 s
        assertTrue("越过时限必须收起", state.tick(0.2f, pointerOnBar = false, draggingTrack = false, playing = true))
        assertFalse("收起后 visible 必须为 false", state.visible)
        assertEquals(1, state.autoHideCount)
    }

    @Test
    fun `指针停在控制条上时不收起`() {
        val state = MediaBarState(autoHideSeconds = 1f)
        state.summon()
        repeat(10) {
            state.tick(0.5f, pointerOnBar = true, draggingTrack = false, playing = true)
        }
        assertTrue("一直指着它就不能消失（visionOS 同口径）", state.visible)
        assertEquals(0, state.autoHideCount)
    }

    @Test
    fun `拖动进度条时不收起`() {
        val state = MediaBarState(autoHideSeconds = 1f)
        state.summon()
        repeat(10) {
            state.tick(0.5f, pointerOnBar = false, draggingTrack = true, playing = true)
        }
        assertTrue("拖动中收起 = 拖到一半条没了", state.visible)
    }

    @Test
    fun `暂停时不收起`() {
        val state = MediaBarState(autoHideSeconds = 0.1f)
        state.summon()
        repeat(10) {
            state.tick(1f, pointerOnBar = false, draggingTrack = false, playing = false)
        }
        assertTrue("暂停时收起就再也按不到播放", state.visible)
    }

    @Test
    fun `点按钮后倒计时归零而不是立刻收起`() {
        val state = MediaBarState(autoHideSeconds = 4f)
        state.summon()
        state.tick(3.5f, pointerOnBar = false, draggingTrack = false, playing = true)
        state.keepAlive()
        state.tick(3.5f, pointerOnBar = false, draggingTrack = false, playing = true)
        assertTrue("按完按钮应当重新计满 4 s", state.visible)
    }

    @Test
    fun `切换语义是同一下点击显示再收起重置`() {
        val state = MediaBarState(autoHideSeconds = 4f)
        assertFalse("初始收起（沉浸里由 showWelcome 决定先亮）", state.visible)
        assertTrue("第一下：显示", state.toggle())
        assertTrue(state.visible)
        assertFalse("第二下：收起", state.toggle())
        assertFalse(state.visible)
    }

    @Test
    fun `首次提示亮满两秒半就收，不额外再等四秒`() {
        val state = MediaBarState(autoHideSeconds = 4f)
        state.showWelcome()
        state.tick(2.4f, pointerOnBar = false, draggingTrack = false, playing = true)
        assertTrue("2.4 s 时还在", state.visible)
        state.tick(0.2f, pointerOnBar = false, draggingTrack = false, playing = true)
        assertFalse("2.5 s 的提示结束；提示本身已经是可见入口", state.visible)
    }

    @Test
    fun `位姿只跟水平朝向且正上方看时退回正前方`() {
        val eye = Vec3(0f, 1.6f, 0f)
        val forward = Vec3(0f, 0f, -1f)
        val pose = mediaBarPose(eye, forward)
        assertEquals("中心 x 不偏", 0f, pose.centerM.x, 1e-4f)
        assertEquals("中心下移 0.35 m", 1.6f - MediaBarSpec.DROP_M, pose.centerM.y, 1e-4f)
        assertEquals("中心在正前方 1.4 m", -MediaBarSpec.DISTANCE_M, pose.centerM.z, 1e-4f)

        // 抬头看天：水平分量为 0，不能把条放到身后
        val up = mediaBarPose(eye, Vec3(0f, 1f, 0f))
        assertEquals("退化时退回世界正前方", -MediaBarSpec.DISTANCE_M, up.centerM.z, 1e-4f)
    }

    @Test
    fun `射线命中与绘制共用同一组矩形`() {
        val pose = mediaBarPose(Vec3(0f, 1.6f, 0f), Vec3(0f, 0f, -1f))
        val eye = Vec3(0f, 1.6f, 0f)
        // 正对条中心：落在 SEEK_TRACK 的中间
        val hit = mediaBarHit(pose, eye, (pose.centerM - eye))
        assertEquals(MediaBarAction.SEEK_TRACK, hit?.action)
        assertTrue("中心落点应在 0.3..0.7 之间", (hit?.fraction ?: 0f) in 0.3f..0.7f)

        // 条外：朝上 30° 打不到
        assertNull(mediaBarHit(pose, eye, Vec3(0f, 1f, -1f)))
        assertNull("条外不算命中（也不能把点击吞掉）", mediaBarHit(pose, eye, Vec3(0f, 2f, -1f)))
    }

    @Test
    fun `未归一化的射线方向不会把落点推过去`() {
        val pose = mediaBarPose(Vec3(0f, 1.6f, 0f), Vec3(0f, 0f, -1f))
        val eye = Vec3(0f, 1.6f, 0f)
        val direction = pose.centerM - eye
        val hit = mediaBarHit(pose, eye, direction * 37f)
        assertEquals("方向乘 37 倍仍然命中同一点", MediaBarAction.SEEK_TRACK, hit?.action)
    }

    @Test
    fun `面板内空白处算面内但不产生动作`() {
        val pose = mediaBarPose(Vec3(0f, 1.6f, 0f), Vec3(0f, 0f, -1f))
        val eye = Vec3(0f, 1.6f, 0f)
        assertTrue("面内（滚动条左侧缝隙）」", mediaBarContains(pose, eye, pose.centerM - eye))
        // 按钮竖直范围之外仍是面板：按 18% 上边距
        val high = pose.centerM + Vec3(0f, pose.heightM * 0.45f, 0f)
        assertNull("上边距不是任何按钮", mediaBarHit(pose, eye, high - eye))
        assertTrue("但仍在面板内 → 点击归控制条", mediaBarContains(pose, eye, high - eye))
    }
}

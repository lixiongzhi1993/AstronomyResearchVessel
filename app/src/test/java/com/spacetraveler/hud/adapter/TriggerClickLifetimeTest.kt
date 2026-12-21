package com.spacetraveler.hud.adapter

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 点击寿命判定的**纯函数锁**（BUG-0326）。
 *
 * 这一组用例存在的理由：2026-12-09 真机上"捏合大多数无效、场景一重就完全失灵"，
 * 根因正是"帧首注入 / 帧末消费"的两类点击共用了墙钟 0.25 s 判据。
 * 这里把两条口径分别钉住，防止下一次有人"顺手统一"成一个年龄闸。
 */
class TriggerClickLifetimeTest {

    @Test
    fun `没有待消费点击时返回 NONE`() {
        val lifetime =
            triggerClickLifetime(
                hasClick = false,
                injectedFrame = 3L,
                currentFrame = 3L,
                ageSeconds = 0.0,
                maxAgeSeconds = 0.25,
            )
        assertEquals(TriggerClickLifetime.NONE, lifetime)
    }

    @Test
    fun `本帧注入的点击即使超过年龄上限也要接受_重帧不能把每一次捏合丢掉`() {
        val lifetime =
            triggerClickLifetime(
                hasClick = true,
                injectedFrame = 7L,
                currentFrame = 7L,
                ageSeconds = 2.0,
                maxAgeSeconds = 0.25,
            )
        assertEquals(TriggerClickLifetime.LATE_ACCEPT, lifetime)
    }

    @Test
    fun `本帧注入且年龄很小时正常接受`() {
        val lifetime =
            triggerClickLifetime(
                hasClick = true,
                injectedFrame = 7L,
                currentFrame = 7L,
                ageSeconds = 0.004,
                maxAgeSeconds = 0.25,
            )
        assertEquals(TriggerClickLifetime.ACCEPT, lifetime)
    }

    @Test
    fun `上一帧注入的点击必须作废_不许变成幽灵点击`() {
        val lifetime =
            triggerClickLifetime(
                hasClick = true,
                injectedFrame = 6L,
                currentFrame = 7L,
                ageSeconds = 0.01,
                maxAgeSeconds = 0.25,
            )
        assertEquals(TriggerClickLifetime.EXPIRE, lifetime)
    }

    @Test
    fun `真实扳机在年龄上限内接受_超过上限作废`() {
        val fresh =
            triggerClickLifetime(
                hasClick = true,
                injectedFrame = -1L,
                currentFrame = 7L,
                ageSeconds = 0.10,
                maxAgeSeconds = 0.25,
            )
        assertEquals(TriggerClickLifetime.ACCEPT, fresh)
        val stale =
            triggerClickLifetime(
                hasClick = true,
                injectedFrame = -1L,
                currentFrame = 7L,
                ageSeconds = 0.30,
                maxAgeSeconds = 0.25,
            )
        assertEquals(TriggerClickLifetime.EXPIRE, stale)
    }

    @Test
    fun `帧序号还没推进时自建注入退回真实扳机口径_独立模块保持旧行为`() {
        // 独立 new 一个 ControllerRaySource 的模块（播放器）不会调 `beginFrame`：
        // 那里 `injectClick` 写 -1，于是仍然按 0.25 s 判，行为与改动前一致。
        val lifetime =
            triggerClickLifetime(
                hasClick = true,
                injectedFrame = -1L,
                currentFrame = 0L,
                ageSeconds = 0.30,
                maxAgeSeconds = 0.25,
            )
        assertEquals(TriggerClickLifetime.EXPIRE, lifetime)
    }
}

package com.spacetraveler.avatar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 形象动作状态机的回归锁（`P4-D6f`）。
 *
 * ## 锁什么
 *
 * 状态机是"速度 → 片段 → 播放速率"的唯一裁决者，它的输出直接写进
 * `AnimationPlaybackController.setSpeed`。四条最容易被后续改动破坏的判据：
 *
 * 1. **档位由速度反推**（不是按键选档）：0 → 站、1.4 → 走、3.2 → 跑；
 * 2. **播放速率含资产补偿**：交付件走片段 2.37 s，目标 1.05 s，所以基准速率 ≈ 2.257；
 *    速度相对倍数夹在 0.6–1.6，最终速率再夹在 0.3–3.2；
 * 3. **跳跃只在上升沿触发**、按住不连跳、播完自动回到按速度判定的档；
 * 4. **缺片段降级到待机**（`degraded`），不崩、不静默播错的片段。
 *
 * 这些判据都能用纯函数表达，所以不留给模拟器人眼判据（`first-principles.mdc` §二）。
 */
class AvatarMotionTest {

    /** 资产齐全的常见输入（片段名与 [AvatarRig.CLIPS] 一致）。 */
    private val allClips: Set<String> = AvatarRig.CLIPS.map { it.clipName }.toSet()

    private fun input(
        speedMps: Double,
        deltaSeconds: Double = 0.016,
        jumpRequested: Boolean = false,
        clips: Set<String> = allClips,
    ) = AvatarMotionInput(
        deltaSeconds = deltaSeconds,
        speedMps = speedMps,
        jumpRequested = jumpRequested,
        availableClips = clips,
    )

    @Test
    fun `速度低于站立判据只播待机`() {
        val motion = AvatarMotion()
        val output = motion.advance(input(speedMps = 0.0))
        assertEquals(AvatarActivity.IDLE, output.activity)
        assertEquals("idle", output.clip.clipName)
        // 待机不跟速度：速率就是 1.0（拉快会变成"原地碎步"）
        assertEquals(1f, output.playbackRate, 1e-6f)
    }

    @Test
    fun `走与跑按速度分界切换`() {
        val motion = AvatarMotion()
        assertEquals(AvatarActivity.WALK, motion.advance(input(speedMps = 1.4)).activity)
        // 2.2 是分界值本身：`< WALK_TOP_SPEED_MPS` 才算走，所以 2.2 已经算跑
        assertEquals(AvatarActivity.RUN, motion.advance(input(speedMps = 2.2)).activity)
        // 中间速度不该在片段之间来回跳：2.19 仍是走
        assertEquals(AvatarActivity.WALK, motion.advance(input(speedMps = 2.19)).activity)
    }

    @Test
    fun `走片段在基准速度下按资产补偿倍数播放`() {
        val motion = AvatarMotion()
        val walk = motion.advance(input(speedMps = AvatarRig.WALK.baseSpeedMps))
        assertEquals("walk", walk.clip.clipName)
        // 2.37 s 交付件 → 1.05 s 目标循环 = 2.2571 倍
        assertEquals(AvatarRig.WALK.playbackRateAtBase, walk.playbackRate, 1e-5f)
    }

    @Test
    fun `速度相对倍数夹在 0_6 到 1_6`() {
        val motion = AvatarMotion()
        // 慢到 0.2 m/s 还在走档（> 0.15）：相对倍数 0.2/1.4 = 0.143 被夹到 0.6
        val slow = motion.advance(input(speedMps = 0.2))
        assertEquals(AvatarActivity.WALK, slow.activity)
        val slowRatio = slow.playbackRate / AvatarRig.WALK.playbackRateAtBase
        assertEquals(AvatarMotion.MIN_SPEED_RATIO, slowRatio, 1e-4f)

        // 快到 5 m/s：5/3.2 = 1.5625 仍在上限内，用不着夹
        val fast = motion.advance(input(speedMps = 5.0))
        assertEquals(AvatarActivity.RUN, fast.activity)
        assertTrue(fast.playbackRate <= AvatarMotion.MAX_PLAYBACK_RATE)
    }

    @Test
    fun `跳跃只在上升沿触发且播完回落到速度档`() {
        val motion = AvatarMotion()
        // 第一帧按住 → 起跳
        val start = motion.advance(input(speedMps = 0.0, jumpRequested = true))
        assertEquals(AvatarActivity.JUMP, start.activity)
        assertEquals("jump", start.clip.clipName)
        assertTrue(start.changed)

        // 按住不放：仍在跳，但不重置剩余时长（"按住不连跳"）
        var elapsed = 0.0
        var output = start
        while (elapsed < AvatarRig.JUMP.cycleSeconds + 0.5) {
            output = motion.advance(input(speedMps = 0.0, deltaSeconds = 0.1, jumpRequested = true))
            elapsed += 0.1
        }
        assertEquals(AvatarActivity.IDLE, output.activity)
        assertEquals("idle", output.clip.clipName)
    }

    @Test
    fun `空中再按跳跃键不会重播片段`() {
        val motion = AvatarMotion()
        motion.advance(input(speedMps = 0.0, deltaSeconds = 0.1, jumpRequested = true))
        // 松开一帧，再按住：这是新的上升沿，但人还在空中 ⇒ 不该重播
        motion.advance(input(speedMps = 0.0, deltaSeconds = 0.1, jumpRequested = false))
        val second = motion.advance(input(speedMps = 0.0, deltaSeconds = 0.1, jumpRequested = true))
        assertEquals(AvatarActivity.JUMP, second.activity)
        // 中途重播会让片段从第 0 帧重来（观感像抽帧），judged by "没换片段"
        assertFalse(second.changed)
    }

    @Test
    fun `缺片段降级到待机并标记 degraded`() {
        val motion = AvatarMotion()
        val output =
            motion.advance(
                input(speedMps = 1.4, clips = setOf("idle")),
            )
        assertEquals(AvatarActivity.WALK, output.activity)
        assertEquals("idle", output.clip.clipName)
        assertTrue(output.degraded)
        // 降级也要换片段（上一帧可能正在播 idle，但速率得按新的算）
        assertTrue(output.changed)
    }

    @Test
    fun `非有限速度按站立处理`() {
        val motion = AvatarMotion()
        assertEquals(AvatarActivity.IDLE, motion.advance(input(speedMps = Double.NaN)).activity)
        assertEquals(AvatarActivity.IDLE, motion.advance(input(speedMps = Double.POSITIVE_INFINITY)).activity)
    }

    @Test
    fun `reset 清掉跳跃剩余时长`() {
        val motion = AvatarMotion()
        motion.advance(input(speedMps = 0.0, deltaSeconds = 0.1, jumpRequested = true))
        motion.reset()
        // reset 后按键已松：如果跳跃剩余时长没清，这里还会是 JUMP
        val output = motion.advance(input(speedMps = 1.4, jumpRequested = false))
        assertEquals(AvatarActivity.WALK, output.activity)
        assertEquals("walk", output.clip.clipName)
    }

    @Test
    fun `换片段只在档位变化那一帧标记 changed`() {
        val motion = AvatarMotion()
        // 首帧档位没变（IDLE → IDLE）：`changed = false`；控制器为空由适配层判（`controller == null`）
        assertFalse(motion.advance(input(speedMps = 0.0)).changed)
        assertFalse(motion.advance(input(speedMps = 0.0)).changed)
        assertTrue(motion.advance(input(speedMps = 1.4)).changed)
        assertFalse(motion.advance(input(speedMps = 1.6)).changed)
    }
}

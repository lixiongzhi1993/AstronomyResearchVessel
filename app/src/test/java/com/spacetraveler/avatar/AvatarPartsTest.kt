package com.spacetraveler.avatar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [AvatarParts]：部件名与"形象出现时藏谁"的可见性表。
 *
 * 这张表是"形象到底藏了谁"的唯一口径。写错的三种表现都很隐蔽：
 * 藏了 `BodyCore` ⇒ 看不见自己的身体（像没装形象）；
 * 没藏 `BodyArms` ⇒ 蒙皮手臂与刚性链同时出画，看起来有四只手；
 * 把头写进这张表 ⇒ 头不再按距离显隐，玩家视线一离开头就看不见头（2026-12-05 用户报过）。
 *
 * 2026-12-10 起没有第三人称档：形象只在玩家与形象重合时出现，
 * 全息移动段由 `AvatarRigEntity.setVisible(false)` 整机不画（见
 * [`docs/changes/2026-12-10-remove-third-person-avatar.md`](../../../../../../docs/changes/2026-12-10-remove-third-person-avatar.md)）。
 */
class AvatarPartsTest {

    @Test
    fun `部件名互不重复`() {
        assertEquals(AvatarParts.ALL.size, AvatarParts.ALL.toSet().size)
    }

    @Test
    fun `形象出现时只藏蒙皮手臂`() {
        val hidden = AvatarParts.hiddenParts()
        // 刚性链接管双臂：蒙皮手臂必须关掉，否则同一只手会画两遍
        assertEquals(setOf(AvatarParts.ARMS), hidden)
        // 刚性链（上臂 / 前臂 / 手 / 关节球）必须全部可见
        for (name in AvatarParts.FIRST_PERSON_CHAIN) {
            assertFalse("形象出现时不该藏 $name", name in hidden)
        }
        // 躯干留着，否则"看不见自己的身体"
        assertFalse(AvatarParts.CORE in hidden)
        // 头不由这张表决定：它只在"眼睛离头中心超过阈值"时才显示（见 AvatarHeadVisibility）
        for (name in AvatarParts.HEAD_PARTS) {
            assertFalse("头不该写进部件表（$name）", name in hidden)
        }
    }

    @Test
    fun `刚性链是每侧三段加两个关节球`() {
        val expected =
            setOf(
                AvatarParts.UPPER_ARM_LEFT,
                AvatarParts.UPPER_ARM_RIGHT,
                AvatarParts.FOREARM_LEFT,
                AvatarParts.FOREARM_RIGHT,
                AvatarParts.HAND_LEFT,
                AvatarParts.HAND_RIGHT,
                AvatarParts.SHOULDER_BALL_LEFT,
                AvatarParts.SHOULDER_BALL_RIGHT,
                AvatarParts.ELBOW_BALL_LEFT,
                AvatarParts.ELBOW_BALL_RIGHT,
            )
        assertEquals(expected, AvatarParts.FIRST_PERSON_CHAIN.toSet())
    }
}

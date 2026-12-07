package com.spacetraveler.avatar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [AvatarParts]：部件名与两种观察方式的显隐表。
 *
 * 这张表是"第一人称到底藏了谁"的唯一口径。写错的三种表现都很隐蔽：
 * 藏了 `BodyCore` ⇒ 第一人称看不见自己的身体（像没装形象）；
 * 没藏 `BodyArms` ⇒ 蒙皮手臂与刚性链同时出画，看起来有四只手；
 * 把头写进这张表 ⇒ 头不再按距离显隐，玩家视线一离开头就看不见头（2026-12-05 用户报过）。
 */
class AvatarPartsTest {

    @Test
    fun `部件名互不重复`() {
        assertEquals(AvatarParts.ALL.size, AvatarParts.ALL.toSet().size)
    }

    @Test
    fun `第一人称只藏蒙皮手臂`() {
        val hidden = AvatarParts.hiddenParts(AvatarViewpoint.FIRST_PERSON)
        // 刚性链接管双臂：蒙皮手臂必须关掉，否则同一只手会画两遍
        assertEquals(setOf(AvatarParts.ARMS), hidden)
        // 刚性链（上臂 / 前臂 / 手 / 关节球）必须全部可见
        for (name in AvatarParts.FIRST_PERSON_CHAIN) {
            assertFalse("第一人称不该藏 $name", name in hidden)
        }
        // 躯干留着，否则"看不见自己的身体"
        assertFalse(AvatarParts.CORE in hidden)
        // 头不由观察方式决定：它只在"眼睛离头中心超过阈值"时才显示（见 AvatarHeadVisibility）
        for (name in AvatarParts.HEAD_PARTS) {
            assertFalse("头不该写进观察方式表（$name）", name in hidden)
        }
    }

    @Test
    fun `第三人称藏刚性链并保留蒙皮手臂`() {
        val hidden = AvatarParts.hiddenParts(AvatarViewpoint.THIRD_PERSON)
        assertEquals(AvatarParts.FIRST_PERSON_CHAIN.toSet(), hidden)
        assertFalse(AvatarParts.ARMS in hidden)
        assertFalse(AvatarParts.CORE in hidden)
        assertFalse(AvatarParts.HEAD in hidden)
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

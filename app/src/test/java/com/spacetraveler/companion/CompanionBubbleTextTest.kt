package com.spacetraveler.companion

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 文本气泡的排版与挂点（`CompanionBubbleText` / `CompanionBubblePlacement`）的 JVM 用例。
 *
 * 锁的是需求原文那三条可断言口径：
 * 1. 文本会折行且最多 3 行（超长补省略号）；
 * 2. 尖角尖端钉在**鸟头上方**（含间隙）；
 * 3. 显示面**始终朝向玩家**（正面法线 = 中心 → 眼睛，上方向保持竖直）。
 */
class CompanionBubbleTextTest {

    @Test
    fun `短句不折行`() {
        assertEquals(listOf("来啦"), CompanionBubbleText.wrap("来啦"))
    }

    @Test
    fun `长句折成多行且每行不超字数`() {
        val lines = CompanionBubbleText.wrap("啾啾今天心情特别不错想出去飞一飞", charsPerLine = 9)
        assertTrue(lines.size >= 2)
        assertTrue(lines.all { it.length <= 9 })
        assertEquals("啾啾今天心情特别不错想出去飞一飞", lines.joinToString(""))
    }

    @Test
    fun `超过三行时截断并补省略号`() {
        val lines =
            CompanionBubbleText.wrap(
                "一二三四五六七八九十一二三四五六七八九十一二三四五六七八九十一二三四五六七八九十",
                charsPerLine = 9,
                maxLines = 3,
            )
        assertEquals(3, lines.size)
        assertTrue(lines.last().endsWith(CompanionBubbleText.ELLIPSIS))
    }

    @Test
    fun `空白文本不画气泡`() {
        assertTrue(CompanionBubbleText.wrap("   ").isEmpty())
    }

    @Test
    fun `硬换行被保留`() {
        assertEquals(listOf("啾啾", "过来"), CompanionBubbleText.wrap("啾啾\n过来"))
    }

    @Test
    fun `尖角尖端在鸟头上方`() {
        val head = Vec3(0.4f, 1.2f, -0.8f)
        val eye = Vec3(0f, 1.6f, 0f)
        val pose = CompanionBubblePlacement.pose(head, eye)
        // 四边形底边中点 = 中心 − 上方向 × 半高 = 尖角尖端
        val tip = pose.centerM - pose.upAxis * (CompanionBubbleText.HEIGHT_M * 0.5f)
        assertEquals(head.x, tip.x, 1e-4f)
        assertEquals(head.z, tip.z, 1e-4f)
        assertEquals(head.y + CompanionBubbleText.HEAD_GAP_M, tip.y, 1e-4f)
    }

    @Test
    fun `显示面朝向玩家`() {
        val head = Vec3(0.4f, 1.2f, -0.8f)
        val eye = Vec3(0f, 1.6f, 0f)
        val pose = CompanionBubblePlacement.pose(head, eye)
        // 只转偏航：水平方向必须指向眼睛所在的水平位置
        val toEyeExpected = Vec3(eye.x - pose.centerM.x, 0f, eye.z - pose.centerM.z).normalized()
        assertEquals(1f, Vec3.dot(pose.toEye, toEyeExpected), 1e-4f)
    }

    @Test
    fun `上方向恒为世界垂直`() {
        val pose = CompanionBubblePlacement.pose(Vec3(0.3f, 1.2f, -0.6f), Vec3(0f, 1.6f, 0f))
        assertEquals(1f, Vec3.dot(pose.upAxis, Vec3.UP), 1e-6f)
        // 与朝向正交（竖直面）
        assertEquals(0f, Vec3.dot(pose.upAxis, pose.toEye), 1e-6f)
    }
}

package com.spacetraveler.interaction

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 抓握体积层**点亮 / 淡出**的 JVM 锁（用户 2026-12-09 的三条规则）。
 *
 * 锁的是三条可判定行为：
 * 1. 被判中的那一帧点亮，不透明度 1；
 * 2. 点亮 [GrabVolumeLifetime.DEBUG_VISIBLE_SECONDS] 后自动消失，**持续抓握也不续命**；
 * 3. 松手（不再判中）后立刻进入淡出，`fadeSeconds` 内消失。
 *
 * 档位：`模拟器已验证`（JVM）。真机上"20 s 够不够看"是手感，不在这里判。
 */
class GrabVolumeLifetimeTest {

    @Test
    fun `被判中的那一帧点亮到满不透明`() {
        val lifetime = GrabVolumeLifetime()
        val opacities = lifetime.update(setOf("tablet"), deltaSeconds = 0f)
        assertEquals("刚点亮 = 1", 1f, opacities.getValue("tablet"), EPSILON)
    }

    @Test
    fun `持续抓握不重置计时并且到点消失`() {
        val lifetime = GrabVolumeLifetime()
        // 持续 19 s：仍应点亮
        var elapsed = 0f
        while (elapsed < 19f) {
            lifetime.update(setOf("tablet"), deltaSeconds = 0.25f)
            elapsed += 0.25f
        }
        assertTrue("19 s 时仍在显示", lifetime.update(setOf("tablet"), 0f).containsKey("tablet"))
        // 再推进 1.5 s（总计 20.5 s）：到点消失，且**不因持续抓握而续命**
        elapsed = 19f
        while (elapsed < 20.5f) {
            lifetime.update(setOf("tablet"), deltaSeconds = 0.25f)
            elapsed += 0.25f
        }
        assertNull("20 s 后即使还抓着也不再显示", lifetime.update(setOf("tablet"), 0f)["tablet"])
    }

    @Test
    fun `松手后立刻进入淡出并在 fadeSeconds 内消失`() {
        val lifetime = GrabVolumeLifetime()
        lifetime.update(setOf("tablet"), deltaSeconds = 0f)
        // 松手第一帧：剩余时长被压到 fadeSeconds 再减本帧 ⇒ 约剩 0.05 s / 0.15 s
        val firstFrame = lifetime.update(emptySet(), deltaSeconds = 0.10f)
        assertEquals("松手 0.10 s 后已明显变淡", 1f / 3f, firstFrame.getValue("tablet"), 0.02f)
        // 再过一帧（累计 0.20 s > fadeSeconds）⇒ 完全消失
        val secondFrame = lifetime.update(emptySet(), deltaSeconds = 0.10f)
        assertNull("fadeSeconds 内消失", secondFrame["tablet"])
    }

    @Test
    fun `淡出中重新抓住会重新计满`() {
        val lifetime = GrabVolumeLifetime()
        lifetime.update(setOf("tablet"), deltaSeconds = 0f)
        lifetime.update(emptySet(), deltaSeconds = 0.10f)
        val regrabbed = lifetime.update(setOf("tablet"), deltaSeconds = 0.05f)
        assertEquals("重新抓住 = 从边沿重新计满", 1f, regrabbed.getValue("tablet"), EPSILON)
    }

    @Test
    fun `暂停帧只判边沿不递减`() {
        val lifetime = GrabVolumeLifetime()
        lifetime.update(setOf("tablet"), deltaSeconds = 0f)
        // 连续 30 个 0 秒帧（截图 / 暂停）：计时不该走掉
        repeat(30) { lifetime.update(setOf("tablet"), deltaSeconds = 0f) }
        assertEquals("0 秒帧不消耗点亮时长", 1f, lifetime.update(setOf("tablet"), 0f).getValue("tablet"), EPSILON)
    }

    @Test
    fun `reset 清空所有记忆`() {
        val lifetime = GrabVolumeLifetime()
        lifetime.update(setOf("tablet", "console"), deltaSeconds = 0f)
        lifetime.reset()
        assertTrue("清零后不再显示", lifetime.update(emptySet(), deltaSeconds = 0f).isEmpty())
        assertEquals(
            "清零后重新激活仍能点亮",
            1f,
            lifetime.update(setOf("tablet"), 0f).getValue("tablet"),
            EPSILON,
        )
    }

    @Test
    fun `多个部位各自独立计时`() {
        val lifetime = GrabVolumeLifetime()
        lifetime.update(setOf("tablet"), deltaSeconds = 0f)
        // 5 s 后再抓住仪表台
        repeat(20) { lifetime.update(setOf("tablet"), deltaSeconds = 0.25f) }
        lifetime.update(setOf("tablet", "console"), deltaSeconds = 0f)
        // 仪表台刚点亮，平板还剩约 15 s
        val opacities = lifetime.update(setOf("tablet", "console"), deltaSeconds = 0f)
        assertEquals("仪表台满亮", 1f, opacities.getValue("console"), EPSILON)
        assertEquals("平板仍亮（计时尚早）", 1f, opacities.getValue("tablet"), EPSILON)
    }

    private companion object {
        /** 不透明度比较容差。 */
        const val EPSILON: Float = 1e-4f
    }
}

package com.spacetraveler.starmap.immersive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 沉浸星图节拍拆分的 JVM 锁（BUG-0314 R15 / 交接 §3.5）。
 *
 * 锁的是**缓存取值规则**，不是渲染效果：
 * 节拍外的帧不许触发重投影、不许用空场景覆盖，首帧落在节拍外时这一帧什么都不写。
 */
class ImmersiveSceneCacheTest {

    @Test
    fun `首帧就落在节拍外时这一帧什么都不写`() {
        val cache = ImmersiveSceneCache<String, String>()
        var built = 0
        val frame =
            cache.frame(rebuild = false) {
                built += 1
                "scene" to "eye"
            }
        assertNull("从没装配过就没有可复用的场景", frame)
        assertEquals("节拍外不许触发重投影", 0, built)
    }

    @Test
    fun `节拍外复用上一份场景且不重投影`() {
        val cache = ImmersiveSceneCache<String, String>()
        val first = cache.frame(rebuild = true) { "s1" to "e1" }
        assertEquals("s1" to "e1", first)

        var built = 0
        val second =
            cache.frame(rebuild = false) {
                built += 1
                "s2" to "e2"
            }
        assertEquals("s1" to "e1", second)
        assertEquals("节拍外不许重投影", 0, built)
    }

    @Test
    fun `节拍到点必须真的重投影`() {
        val cache = ImmersiveSceneCache<String, String>()
        cache.frame(rebuild = true) { "s1" to "e1" }
        val next = cache.frame(rebuild = true) { "s2" to "e2" }
        assertEquals("重投影帧必须换掉旧场景", "s2" to "e2", next)
        assertEquals("s2", cache.cachedScene)
        assertEquals("e2", cache.cachedEye)
    }

    @Test
    fun `场景与眼位永远来自同一帧`() {
        val cache = ImmersiveSceneCache<String, String>()
        cache.frame(rebuild = true) { "s1" to "e1" }
        // 节拍外的新眼位不算数：重投影时用的眼位必须与场景同帧，否则面板/指向会错位
        cache.frame(rebuild = false) { "s2" to "e2" }
        assertEquals("s1", cache.cachedScene)
        assertEquals("e1", cache.cachedEye)
    }

    @Test
    fun `清空后必须重新装配`() {
        val cache = ImmersiveSceneCache<String, String>()
        cache.frame(rebuild = true) { "s1" to "e1" }
        cache.clear()
        assertNull("清空后不许复用上一场景的眼位", cache.frame(rebuild = false) { "s2" to "e2" })
        assertEquals("s2" to "e2", cache.frame(rebuild = true) { "s2" to "e2" })
    }
}

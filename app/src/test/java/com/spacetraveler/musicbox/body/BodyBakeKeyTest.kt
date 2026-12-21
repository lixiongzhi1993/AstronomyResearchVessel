package com.spacetraveler.musicbox.body

import com.spacetraveler.celestial.appearance.PlanetAppearance
import com.spacetraveler.celestial.appearance.PlanetPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 贴图缓存键：**同配方同键，换任意一项就必须换键**。
 *
 * 键碰撞的后果不是"慢"，而是"新天体显示上一颗的脸"——这类错误在画面上很难解释，
 * 所以在纯函数层面先钉死。同时锁住"确定性"：同一进程内两次调用必须逐字节一致，
 * 否则缓存永远命中不了。
 */
class BodyBakeKeyTest {

    private val earth = PlanetAppearance.of(PlanetPreset.EARTHLIKE, 5L)
    private val earthAgain = PlanetAppearance.of(PlanetPreset.EARTHLIKE, 5L)

    @Test
    fun `同配方同尺寸的键稳定且相同`() {
        val first = BodyBakeKey.albedo(earth, recipeVersion = 1, width = 1024, height = 512)
        val second = BodyBakeKey.albedo(earthAgain, recipeVersion = 1, width = 1024, height = 512)
        assertEquals("同配方必须同键", first, second)
    }

    @Test
    fun `键是 64 位小写十六进制`() {
        val key = BodyBakeKey.albedo(earth, recipeVersion = 1, width = 1024, height = 512)
        assertEquals(64, key.length)
        assertTrue("含非 hex 字符：$key", key.all { it in '0'..'9' || it in 'a'..'f' })
    }

    @Test
    fun `不同外观种子换键`() {
        val a = BodyBakeKey.albedo(earth, recipeVersion = 1, width = 1024, height = 512)
        val b = BodyBakeKey.albedo(
            PlanetAppearance.of(PlanetPreset.EARTHLIKE, 6L),
            recipeVersion = 1,
            width = 1024,
            height = 512,
        )
        assertNotEquals("换种子必须重烘", a, b)
    }

    @Test
    fun `配方版本换键`() {
        val a = BodyBakeKey.albedo(earth, recipeVersion = 1, width = 1024, height = 512)
        val b = BodyBakeKey.albedo(earth, recipeVersion = 2, width = 1024, height = 512)
        assertNotEquals("着色公式改了必须失效", a, b)
    }

    @Test
    fun `尺寸换键`() {
        val a = BodyBakeKey.albedo(earth, recipeVersion = 1, width = 1024, height = 512)
        val b = BodyBakeKey.albedo(earth, recipeVersion = 1, width = 512, height = 256)
        assertNotEquals(a, b)
    }

    @Test
    fun `反照率与封面即使宽高相同也不同键`() {
        val albedo = BodyBakeKey.albedo(earth, recipeVersion = 1, width = 512, height = 512)
        val icon = BodyBakeKey.icon(earth, recipeVersion = 1, size = 512)
        assertNotEquals("两种产物不能互相复用", albedo, icon)
    }

    @Test
    fun sameRecipeWithDifferentStoredMapsDoesNotReuseCover() {
        val first = BodyBakeKey.icon(earth, BodyBakeSpec.RECIPE_VERSION, 512, "a".repeat(64))
        val second = BodyBakeKey.icon(earth, BodyBakeSpec.RECIPE_VERSION, 512, "b".repeat(64))
        assertNotEquals(first, second)
    }
}

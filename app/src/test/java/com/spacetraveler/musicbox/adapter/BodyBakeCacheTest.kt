package com.spacetraveler.musicbox.adapter

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * 贴图缓存：命中不重烘、未命中落盘、坏缓存自愈、超限淘汰。
 *
 * 这些判据都是"生成唱片"链路的降级边界——缓存只是加速手段，
 * 任何一条走错都只能让生成变慢，不能让生成失败或拿错图。
 */
class BodyBakeCacheTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val png = byteArrayOf(1, 2, 3, 4)

    private fun cacheDir(): File = File(temporaryFolder.root, "musicbox/bake")

    @Test
    fun `未命中时烘焙并落盘，第二次直接命中`() {
        val cache = BodyBakeCache(cacheDir())
        var bakes = 0

        val first = cache.albedoPng("k1") {
            bakes += 1
            png
        }
        val second = cache.albedoPng("k1") {
            bakes += 1
            png
        }

        assertArrayEquals(png, first)
        assertArrayEquals(png, second)
        assertEquals("第二次必须命中，不能再烘", 1, bakes)
        assertTrue(File(cacheDir(), "albedo-k1.png").isFile)
    }

    @Test
    fun `封面与反照率分开存，不会互相顶掉`() {
        val cache = BodyBakeCache(cacheDir())
        val jpeg = byteArrayOf(9, 8, 7)

        cache.albedoPng("same") { png }
        cache.iconJpeg("same") { jpeg }

        assertArrayEquals(png, cache.albedoPng("same") { error("不应重烘反照率") })
        assertArrayEquals(jpeg, cache.iconJpeg("same") { error("不应重烘封面") })
    }

    @Test
    fun `烘焙失败返回 null 且不留下文件`() {
        val cache = BodyBakeCache(cacheDir())

        val result = cache.albedoPng("fail") { null }

        assertNull(result)
        assertTrue("失败不应留下缓存", cacheDir().listFiles().isNullOrEmpty())
    }

    @Test
    fun `空文件视为坏缓存并重新烘焙覆盖`() {
        val dir = cacheDir()
        assertTrue(dir.mkdirs())
        val broken = File(dir, "albedo-broken.png")
        broken.writeBytes(ByteArray(0))
        val cache = BodyBakeCache(dir)
        var bakes = 0

        val result = cache.albedoPng("broken") {
            bakes += 1
            png
        }

        assertArrayEquals(png, result)
        assertEquals(1, bakes)
        assertArrayEquals(png, broken.readBytes())
    }

    @Test
    fun `缓存目录不存在时自动创建`() {
        val dir = File(temporaryFolder.root, "nested/deeper/bake")
        val cache = BodyBakeCache(dir)

        cache.albedoPng("k2") { png }

        assertTrue(File(dir, "albedo-k2.png").isFile)
    }

    @Test
    fun `超过上限按最旧淘汰，文件数不超过 32`() {
        val cache = BodyBakeCache(cacheDir())
        val total = BodyBakeCache.MAX_CACHED_FILES + 5
        repeat(total) { index ->
            cache.albedoPng("key$index") { png }
            // 让修改时间可区分：Windows 的 lastModified 精度足够，但不依赖顺序，只判数量。
            File(cacheDir(), "albedo-key$index.png").setLastModified(1_000_000L + index * 1_000L)
        }

        val remaining = cacheDir().listFiles()?.count { it.isFile } ?: 0
        assertEquals(BodyBakeCache.MAX_CACHED_FILES, remaining)
    }
}

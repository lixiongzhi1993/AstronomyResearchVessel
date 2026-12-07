package com.spacetraveler.universe

import com.spacetraveler.universe.DeepSkyAtlasFile
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * `DeepSkyAtlasFile` 的格式契约：**写出去的文件运行时必须读得回来**。
 *
 * 这条锁的价值在于两端在不同环境：文件是 JVM 单测（`GalaxyAtlasBakeTest`）写的，
 * 读它的是设备上的 `DeepSkyAtlas.loadBakedDeepSkyAtlasTexture`。
 * 少了它，改格式时两端的错配只会在真机日志里以一行"回退解析图集"出现 ——
 * 而回退路径本身是好的，所以画面**看起来没坏**，只是白烘了一遍。
 */
class DeepSkyAtlasFileTest {

    @Test
    fun `编码后再解码像素与尺寸不变`() {
        val width = 6
        val height = 2
        val rgb = ByteArray(width * height * 3) { index -> (index * 7 % 251).toByte() }
        val decoded = DeepSkyAtlasFile.decode(DeepSkyAtlasFile.encode(rgb, width, height))
        assertNotNull("自己编码的文件必须能解码", decoded)
        requireNotNull(decoded)
        assertEquals(width, decoded.width)
        assertEquals(height, decoded.height)
        assertArrayEquals(rgb, decoded.rgb)
    }

    @Test
    fun `头部写的是声明的魔数与版本`() {
        val bytes = DeepSkyAtlasFile.encode(ByteArray(3 * 2 * 3), 3, 2)
        assertEquals(DeepSkyAtlasFile.HEADER_BYTES + 18, bytes.size)
        assertEquals("DSAT", String(bytes, 0, 4, Charsets.US_ASCII))
        assertEquals(DeepSkyAtlasFile.VERSION, bytes[4].toInt() and 0xFF)
        assertEquals(3, (bytes[6].toInt() and 0xFF) or ((bytes[7].toInt() and 0xFF) shl 8))
        assertEquals(2, (bytes[8].toInt() and 0xFF) or ((bytes[9].toInt() and 0xFF) shl 8))
    }

    @Test
    fun `魔数版本长度不对时返回空而不是抛异常`() {
        val good = DeepSkyAtlasFile.encode(ByteArray(4 * 4 * 3), 4, 4)

        val wrongMagic = good.copyOf().also { it[0] = 'X'.code.toByte() }
        assertNull("魔数不符", DeepSkyAtlasFile.decode(wrongMagic))

        val wrongVersion = good.copyOf().also { it[4] = (DeepSkyAtlasFile.VERSION + 1).toByte() }
        assertNull("版本不符", DeepSkyAtlasFile.decode(wrongVersion))

        assertNull("头部不全", DeepSkyAtlasFile.decode(good.copyOf(DeepSkyAtlasFile.HEADER_BYTES - 1)))
        assertNull("像素数据缺一个字节", DeepSkyAtlasFile.decode(good.copyOf(good.size - 1)))
        assertNull("像素数据多一个字节", DeepSkyAtlasFile.decode(good + byteArrayOf(0)))
    }

    @Test
    fun `越界取像素返回全零`() {
        val decoded = requireNotNull(DeepSkyAtlasFile.decode(DeepSkyAtlasFile.encode(ByteArray(9), 3, 1)))
        val (red, green, blue) = decoded.rgbAt(3, 0)
        assertEquals(0, red)
        assertEquals(0, green)
        assertEquals(0, blue)
    }
}

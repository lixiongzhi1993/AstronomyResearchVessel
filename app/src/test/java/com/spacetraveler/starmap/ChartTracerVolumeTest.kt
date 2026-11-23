package com.spacetraveler.starmap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File

/**
 * 示踪样本（`observable-tracers.bin`）解析锁。
 *
 * ## 这条测试防的是什么
 *
 * 25 MB 二进制里全是裸浮点，没有自描述字段。曾经踩过的两个坑都会让画面"空但全绿"：
 * ① 把坐标当成归一化值再乘一遍 `halfExtent` → 整片宇宙被放大 14600 倍、飞出模型边界；
 * ② 把大端读成小端 → 75 万个点全是 `NaN` 或 1e38 量级。
 * 所以这里用一份**手写的极小样本**锁字节序与单位，再读一次仓库里的真文件锁量级。
 */
class ChartTracerVolumeTest {

    /**
     * 合成一份 2 个类星体 + 2³ 密度场的样本（大端，坐标为 Mpc）。
     *
     * 坐标取 100 / −50 这类"乘不乘 14600 一眼能看出"的数。
     */
    private fun syntheticSample(
        halfExtent: Float = 14_600f,
        resolution: Int = 2,
        quasarMpc: List<Triple<Float, Float, Float>> = listOf(
            Triple(100f, 0f, -50f),
            Triple(-200f, 300f, 0f),
        ),
        fogValues: FloatArray = floatArrayOf(1f, 2f, 3f, 4f, 5f, 6f, 7f, 8f),
    ): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.write("UW3D".toByteArray(Charsets.US_ASCII))
            out.writeInt(1)
            out.writeInt(quasarMpc.size)
            out.writeInt(resolution)
            out.writeFloat(halfExtent)
            quasarMpc.forEach { (x, y, z) ->
                out.writeFloat(x)
                out.writeFloat(y)
                out.writeFloat(z)
            }
            fogValues.forEach { out.writeFloat(it) }
        }
        return bytes.toByteArray()
    }

    /** 坐标就是 Mpc，**不许**再乘 halfExtent；轴序也不许换（换轴会让宇宙整体转 90°）。 */
    @Test
    fun `坐标按 Mpc 原样读出`() {
        val volume = ChartTracerVolume.parse(syntheticSample(), includeFog = false)
        assertEquals(2, volume.quasarCount)
        assertEquals(14_600.0, volume.halfExtentMpc, 1e-6)
        assertEquals(100.0, volume.quasarAt(0).x, 1e-4)
        assertEquals(0.0, volume.quasarAt(0).y, 1e-4)
        assertEquals(-50.0, volume.quasarAt(0).z, 1e-4)
        assertEquals(-200.0, volume.quasarAt(1).x, 1e-4)
        assertEquals(300.0, volume.quasarAt(1).y, 1e-4)
        assertEquals(0.0, volume.quasarAt(1).z, 1e-4)
    }

    /** 大端读取：0x42C80000 才是 100.0，小端会读成 1.4e-43。 */
    @Test
    fun `按大端读浮点`() {
        val volume = ChartTracerVolume.parse(syntheticSample(), includeFog = false)
        assertEquals(100.0, volume.quasarAt(0).x, 0.0)
        assertEquals(14_600.0, volume.halfExtentMpc, 0.0)
    }

    /** `includeFog = false` 时不分配 16 MB 密度场，`hasFog` 必须说真话。 */
    @Test
    fun `不带密度场时不分配也不谎报`() {
        val withoutFog = ChartTracerVolume.parse(syntheticSample(), includeFog = false)
        assertEquals(0, withoutFog.fog.size)
        assertFalse("没读密度场却说有", withoutFog.hasFog)

        val withFog = ChartTracerVolume.parse(syntheticSample(), includeFog = true)
        assertEquals(8, withFog.fog.size)
        assertTrue("读了密度场却说没有", withFog.hasFog)
        assertEquals(1f, withFog.fog[0], 0f)
        assertEquals(8f, withFog.fog[7], 0f)
    }

    /** 魔数 / 版本 / 截断三种坏输入都必须直接失败，不能"读出半个宇宙"。 */
    @Test
    fun `坏输入直接失败`() {
        val good = syntheticSample()
        assertTrue("魔数错必须失败", runCatching {
            ChartTracerVolume.parse(good.copyOf().also { it[0] = 'X'.code.toByte() }, true)
        }.isFailure)
        assertTrue("版本错必须失败", runCatching {
            ChartTracerVolume.parse(good.copyOf().also { it[7] = 2 }, true)
        }.isFailure)
        assertTrue("截断必须失败", runCatching {
            ChartTracerVolume.parse(good.copyOf(good.size - 4), true)
        }.isFailure)
    }

    /**
     * 真文件：字段与子项目写死的一致（75.6 万点、160³ 格子、半宽 14600 Mpc）。
     *
     * 这些数字是**跨工程契约**：改了子项目的导出格式而没改这里，沙盘会整片缩成一点。
     * 数据不在仓库时跳过（只 checkout 源码的场景）。
     */
    @Test
    fun `仓库里的真样本字段与子项目一致`() {
        val file = File("src/main/assets/starmap/observable-tracers.bin")
        assumeTrue("仓库里没有示踪样本，跳过真文件校验", file.isFile)
        val volume = ChartTracerVolume.parse(file.readBytes(), includeFog = false)
        assertEquals(755_850, volume.quasarCount)
        assertEquals(160, volume.resolution)
        assertEquals(14_600.0, volume.halfExtentMpc, 1e-3)

        // 坐标是 Mpc，必须全部落在立方体内。乘错 14600 倍会一眼看穿。
        var worst = 0.0
        for (index in 0 until volume.quasarCount) {
            val point = volume.quasarAt(index)
            worst = maxOf(worst, kotlin.math.abs(point.x), kotlin.math.abs(point.y), kotlin.math.abs(point.z))
        }
        assertTrue("样本点跑出立方体：$worst Mpc > 14600", worst <= 14_600.5)
        assertTrue("最远点只有 $worst Mpc，像是被归一化过", worst > 5_000.0)

        // 银河系附近必须有点（观测密度最高），否则大概率整块读偏了
        var nearHome = 0
        for (index in 0 until volume.quasarCount) {
            if (volume.quasarAt(index).length() < 1_000.0) nearHome++
        }
        assertTrue("1 Gpc 内只有 $nearHome 个点，样本读偏了", nearHome > 1_000)
    }
}

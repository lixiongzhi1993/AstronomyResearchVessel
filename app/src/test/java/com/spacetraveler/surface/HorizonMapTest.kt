package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.random.Random

/**
 * 地平线图的**纯函数锁**（`docs/design/terrain-horizon-shadow.md` §7 的 A1–A9）。
 *
 * 这东西一旦错了，画面表现是"山影方向反了""远处山顶该挡的地方不挡"，
 * 只有对着太阳转一圈才看得出来——所以必须在 JVM 里用解析解和暴力参考实现钉死，
 * 不能靠模拟器看。
 *
 * 测试里的方位表是**按设计文档独立写一遍**的，不复用产品里的私有表：
 * 产品表若被改成镜像/错位，这里会先红。
 */
class HorizonMapTest {

    /** 方位顺序（设计口径）：0=东，顺时针 45° 递增。`[0]` = x 分量，`[1]` = y 分量。 */
    private val compassOffsets: Array<IntArray> =
        arrayOf(
            intArrayOf(1, 0),
            intArrayOf(1, 1),
            intArrayOf(0, 1),
            intArrayOf(-1, 1),
            intArrayOf(-1, 0),
            intArrayOf(-1, -1),
            intArrayOf(0, -1),
            intArrayOf(1, -1),
        )

    private val sqrt2 = kotlin.math.sqrt(2.0)

    /** 一个量化步长（度）：`90 / 255`。A2 的容差就是 1 级。 */
    private val quantumDeg = HorizonMap.MAX_ELEVATION_DEG / 255.0

    // ---------------- A1 ----------------

    /**
     * **A1 平地 ⇒ 全 0**：均匀高度场不产生任何仰角。
     *
     * 抓的是"忘了减去自身高度"——那样每个纹素都会看见和它等高的邻点，
     * 浮点误差让 `Δh` 时而为正，平地上会冒出 1 级噪声，整片地表出现均匀的假阴影颗粒。
     */
    @Test
    fun `平地全零_不会因浮点误差冒出一级噪声`() {
        val resolution = 16
        val heights = FloatArray(resolution * resolution) { 137.5f }
        val baked = HorizonMap.bake(heights, resolution = resolution)
        for (i in baked.indices) {
            assertEquals("纹素 ${i % (resolution * resolution)} 的方位 ${i / (resolution * resolution)} 不是 0", 0, baked[i].toInt())
        }
    }

    // ---------------- A2 ----------------

    /**
     * **A2 单脊解析解**：一条正对东向的高斯脊，西侧点的东向仰角 = `atan(H / d)`。
     *
     * 背向（西）必须仍是 0：符号搞反会得到"脊背面有影、正面没影"，
     * 在模拟器上看起来像"太阳从反面照"，很容易被误判成法线错。
     */
    @Test
    fun `单脊正对方向等于解析仰角_背向为零`() {
        val resolution = 33
        val ridgeHeightM = 100.0
        val sigma = 4.0
        val ridgeX = 16
        val heights =
            FloatArray(resolution * resolution) { index ->
                val x = index % resolution
                (ridgeHeightM * exp(-((x - ridgeX) / sigma).let { it * it })).toFloat()
            }

        val baked = HorizonMap.bake(heights, resolution = resolution, cellM = 1.0)
        val stride = resolution * resolution
        val queryTexel = 0 // (x = 0, y = 0)
        val expectedDeg = Math.toDegrees(atan2(ridgeHeightM, (ridgeX - 0).toDouble()))

        val eastDeg = HorizonMap.decodeElevationDeg(baked[0 * stride + queryTexel].toInt())
        val westDeg = HorizonMap.decodeElevationDeg(baked[4 * stride + queryTexel].toInt())

        assertEquals("东向仰角应等于 atan(H/d)", expectedDeg, eastDeg.toDouble(), quantumDeg)
        assertEquals("西向背对山脊，必须是 0", 0.0, westDeg.toDouble(), 1e-6)
    }

    // ---------------- A3 ----------------

    /**
     * **A3 单调栈 == 暴力扫**：O(N) 上凸包与"逐纹素扫全部远端"逐字节相等。
     *
     * 这条最值钱：单调栈少弹一次就会整条线漏掉最远的山，而画面只会表现为
     * "某些方向的山影时有时无"。参考实现写在测试里，是被测代码的独立第二版。
     */
    @Test
    fun `上凸包与暴力扫逐字节相等`() {
        val resolution = 24
        val cellM = 3.0
        val random = Random(20261119)
        val heights = FloatArray(resolution * resolution) { random.nextFloat() * 200f }

        val monotonic = HorizonMap.bake(heights, resolution = resolution, cellM = cellM)
        val brute = bruteForceBake(heights, resolution, cellM, Float.NEGATIVE_INFINITY)

        for (azimuth in 0 until HorizonMap.AZIMUTH_COUNT) {
            for (texel in 0 until resolution * resolution) {
                val index = azimuth * resolution * resolution + texel
                assertEquals(
                    "方位 $azimuth 纹素 $texel 单调栈与暴力扫不一致",
                    brute[index].toInt(),
                    monotonic[index].toInt(),
                )
            }
        }
    }

    // ---------------- A4 ----------------

    /**
     * **A4 方位索引不镜像**：抬高正北方向的峰，只有"朝北"的方位仰角上升。
     *
     * 三个查询点分别验证 东 / 北 / 南，覆盖 `x` 与 `y` 两个轴的符号。
     */
    @Test
    fun `抬高某点只让指向它的方位仰角上升`() {
        val resolution = 33
        val stride = resolution * resolution
        val peakX = 16
        val peakY = 16
        fun heightsWithPeak(peakM: Float): FloatArray =
            FloatArray(stride) { index ->
                if (index % resolution == peakX && index / resolution == peakY) peakM else 0f
            }

        val low = HorizonMap.bake(heightsWithPeak(50f), resolution = resolution, cellM = 1.0)
        val high = HorizonMap.bake(heightsWithPeak(100f), resolution = resolution, cellM = 1.0)

        // (16, 8) 在峰的南侧 ⇒ 朝北（方位 2）看得见，(0=东)、(6=南) 看不见
        val south = (peakY - 8) * resolution + peakX
        // (8, 16) 在峰的西侧 ⇒ 朝东（方位 0）看得见，(2=北) 看不见
        val west = peakY * resolution + (peakX - 8)

        val southToNorth = HorizonMap.decodeElevationDeg(high[2 * stride + south].toInt())
        val southToSouth = HorizonMap.decodeElevationDeg(high[6 * stride + south].toInt())
        assertEquals("南侧点朝北应看到 8 m 外 100 m 高的峰", Math.toDegrees(atan2(100.0, 8.0)), southToNorth.toDouble(), quantumDeg)
        assertEquals("南侧点朝南背后没有东西", 0.0, southToSouth.toDouble(), 1e-6)

        val westToEast = HorizonMap.decodeElevationDeg(high[0 * stride + west].toInt())
        val westToNorth = HorizonMap.decodeElevationDeg(high[2 * stride + west].toInt())
        assertEquals("西侧点朝东应看到峰", Math.toDegrees(atan2(100.0, 8.0)), westToEast.toDouble(), quantumDeg)
        assertEquals("西侧点朝北是空的", 0.0, westToNorth.toDouble(), 1e-6)

        // 抬高不能让任何方位变低
        for (i in low.indices) {
            assertTrue("纹素 $i 抬高后仰角下降（不可单调）", (high[i].toInt() and 0xFF) >= (low[i].toInt() and 0xFF))
        }
    }

    // ---------------- A5 ----------------

    /**
     * **A5 方位环绕**：`350°` 必须在方位 7 与方位 0 之间插值，不能钳到方位 7。
     *
     * 写错时正北两侧各 10° 会有一个固定亮度台阶，看起来像"天上有条竖线"。
     */
    @Test
    fun `方位穿越三百六十度时用环绕插值`() {
        val resolution = 2
        val stride = resolution * resolution
        val channels = ByteArray(stride * HorizonMap.AZIMUTH_COUNT)
        // 只给方位 7 与方位 0 装值，其余保持 0
        val azimuth7Deg = 90f
        channels[7 * stride + 0] = HorizonMap.encodeElevationDeg(azimuth7Deg)

        // 350° = 7.777… 个方位步长 ⇒ 7 与 0 之间，权重 0.777… 偏向方位 0
        val at350 = HorizonMap.interpolateAzimuthDeg(channels, resolution, 0, 350f)
        val expected350 = azimuth7Deg * (1f - (350f / 45f - 7f))
        assertEquals("350° 的插值必须落到方位 7 与 0 之间", expected350, at350, quantumDeg.toFloat() + 1e-3f)

        // 0° 与 360° 必须同值
        val at0 = HorizonMap.interpolateAzimuthDeg(channels, resolution, 0, 0f)
        val at360 = HorizonMap.interpolateAzimuthDeg(channels, resolution, 0, 360f)
        val atNegative = HorizonMap.interpolateAzimuthDeg(channels, resolution, 0, -0.0f)
        assertEquals(at0, at360, 1e-4f)
        assertEquals(at0, atNegative, 1e-4f)

        // 45° 应精确落在方位 1（=0）上
        val at45 = HorizonMap.interpolateAzimuthDeg(channels, resolution, 0, 45f)
        assertEquals("45° 应等于方位 1 的原值 0", 0f, at45, 1e-4f)
    }

    // ---------------- A6 ----------------

    /**
     * **A6 `shadowTerm` 端点与单调**：`d ≥ +SOFT ⇒ 1`，`d ≤ −SOFT ⇒ 0`，`d = 0 ⇒ 0.5`。
     *
     * 端点是"软边"最常见的错：写成 `smoothstep(-soft, 0, d)` 会让太阳刚好在地平线上时偏亮，
     * 整片山影浅一档，看着像"阴影没生效"。
     */
    @Test
    fun `阴影项端点正确且单调`() {
        val soft = HorizonMap.SOFT_EDGE_DEG.toFloat()
        assertEquals("完全照到必须严格是 1", 1f, HorizonMap.shadowTerm(20f, 20f - soft), 1e-6f)
        assertEquals("再高一档仍必须是 1", 1f, HorizonMap.shadowTerm(60f, 10f), 1e-6f)
        assertEquals("完全挡住必须严格是 0", 0f, HorizonMap.shadowTerm(20f, 20f + soft), 1e-6f)
        assertEquals("深在影里仍是 0", 0f, HorizonMap.shadowTerm(5f, 60f), 1e-6f)
        assertEquals("正好擦边是 0.5", 0.5f, HorizonMap.shadowTerm(30f, 30f), 1e-6f)

        var previous = HorizonMap.shadowTerm(0f, 30f, soft)
        for (step in -30..30) {
            val current = HorizonMap.shadowTerm(30f + step, 30f, soft)
            assertTrue("d = $step 处不单调", current >= previous - 1e-6f)
            assertTrue("取值越界 $current", current in -1e-6f..1f + 1e-6f)
            previous = current
        }
    }

    // ---------------- A7 ----------------

    /**
     * **A7 海面钳制**：海平面以下的地形不产生任何 > 0 的仰角。
     *
     * 忘了钳制时，海面下的山脉会对一个更深的点产生"水下阴影"，
     * 画面表现为海面出现一块跟地形无关的暗斑。
     */
    @Test
    fun `海平面以下的峰不产生遮挡`() {
        val resolution = 16
        val stride = resolution * resolution
        // 点 (0,0) 在 −400 m，峰 (8,0) 在 −300 m：不钳制时东向应看见 +100 m
        val heights =
            FloatArray(stride) { index ->
                if (index == 8) -300f else -400f
            }

        val unclamped = HorizonMap.bake(heights, resolution = resolution, cellM = 1.0)
        val clamped = HorizonMap.bake(heights, resolution = resolution, cellM = 1.0, seaFloorM = 0f)

        val unclampedDeg = HorizonMap.decodeElevationDeg(unclamped[0 * stride + 0].toInt())
        val clampedDeg = HorizonMap.decodeElevationDeg(clamped[0 * stride + 0].toInt())

        assertTrue("不钳制时应看得见水下相对高度 100 m", unclampedDeg > 1f)
        assertEquals("钳到海平面后必须完全无遮挡", 0.0, clampedDeg.toDouble(), 1e-6)

        // 钳制前后必须一致：把高程手工 clamp 到 0 再烘，结果应与 seaFloorM = 0 逐字节相同
        val manual = FloatArray(stride) { index -> maxOf(heights[index], 0f) }
        val manualBaked = HorizonMap.bake(manual, resolution = resolution, cellM = 1.0)
        for (i in clamped.indices) {
            assertEquals("第 $i 字节：seaFloorM 与手工钳制不一致", manualBaked[i].toInt(), clamped[i].toInt())
        }
    }

    // ---------------- A8 ----------------

    /**
     * **A8 与环带常量同源**：地平线图必须覆盖地形的绘制半径，且纹素是整数米。
     *
     * 覆盖不足的后果是"远处山顶该挡的地方不挡"，而边缘会有一圈无故出现的阴影残留。
     * `4096 / 512 == 8.0` 必须精确：否则 CPU 的纹素映射与着色器的 `u = east/span` 会对不上。
     */
    @Test
    fun `地平线图覆盖半径不小于地形绘制半径且纹素为整数米`() {
        assertEquals("跨度必须是分辨率的整数倍", 0.0, HorizonMap.SPAN_M / HorizonMap.RESOLUTION % 1.0, 1e-12)
        assertEquals("纹素边长必须是 8 m", 8.0, HorizonMap.CELL_M, 1e-12)
        assertEquals("覆盖半径必须是全跨的一半", HorizonMap.SPAN_M / 2.0, HorizonMap.HALF_SPAN_M, 1e-12)

        // 贴地 5 m 时的地形绘制半径 = 最外环块边 × BAND_OUTER_RING_HALF_SPAN
        val plan =
            TerrainLodPolicy.plan(
                bodySeed = -4213041532L,
                bodyRadiusM = 6_371_000.0,
                subPointDirection = DoubleVec3(0.2, 0.3, 0.9),
                eyeAltitudeM = 5.0,
            )
        val drawnRadiusM = plan.last().chunkEdgeM * 1.5
        assertTrue(
            "地平线图半跨 ${HorizonMap.HALF_SPAN_M} m 小于地形绘制半径 ${"%.0f".format(drawnRadiusM)} m，" +
                "最外环会出现无阴影硬边",
            HorizonMap.HALF_SPAN_M >= drawnRadiusM,
        )
    }

    // ---------------- A9 ----------------

    /**
     * **A9 编码往返**：0–90° 的量化误差不超过半个步长，且 `0` 必须编码成 `0`。
     *
     * 最后一条是降级约定：`byte 0 = 无遮挡`，所以"贴图没绑上（全 0）"等于"没有这个功能"，
     * 而不是"全地面变黑"。有人把范围改成 0–1 归一化时，这条会先红。
     */
    @Test
    fun `仰角编码往返误差不超过半个量化步长`() {
        val halfQuantum = quantumDeg / 2.0
        var degrees = 0.0
        while (degrees <= HorizonMap.MAX_ELEVATION_DEG) {
            val decoded = HorizonMap.decodeElevationDeg(HorizonMap.encodeElevationDeg(degrees.toFloat()).toInt())
            assertEquals("$degrees° 往返误差过大", degrees, decoded.toDouble(), halfQuantum + 1e-4)
            degrees += 0.25
        }

        // Byte 是有符号的：255 存进去读出来是 −1，比较前必须遮到 0..255
        fun encodedByte(deg: Float): Int = HorizonMap.encodeElevationDeg(deg).toInt() and 0xFF

        assertEquals("0° 必须编码成 0（贴图取不到 = 无阴影的降级约定）", 0, encodedByte(0f))
        assertEquals("负仰角也编码成 0", 0, encodedByte(-12f))
        assertEquals("NaN 编码成 0，不能变成 255", 0, encodedByte(Float.NaN))
        assertEquals("90° 必须编码成 255", 255, encodedByte(90f))
        assertEquals("超过 90° 钳到 255", 255, encodedByte(180f))
    }

    // ---------------- 打包 ----------------

    /**
     * **贴图打包：alpha 恒不透明，方位按 3 个一组进 RGB**。
     *
     * `ARGB_8888` 位图内存是预乘的，把字节塞进 alpha 会被乘掉（alpha = 0 时 RGB 归零）。
     * 这条锁住"不往 alpha 里放数据"，改回 RGBA 装 4 个方位时它会立刻失败。
     */
    @Test
    fun `打包贴图时alpha不透明且方位按三个一组`() {
        val resolution = 4
        val stride = resolution * resolution
        val channels = ByteArray(stride * HorizonMap.AZIMUTH_COUNT)
        for (azimuth in 0 until HorizonMap.AZIMUTH_COUNT) {
            channels[azimuth * stride + 0] = (azimuth + 1).toByte()
        }

        for (textureIndex in 0 until HorizonMap.TEXTURE_COUNT) {
            val pixels = HorizonMap.packArgb(channels, resolution, textureIndex)
            assertEquals("alpha 必须恒为 255（否则预处理会毁掉数据）", 0xFF, (pixels[0] ushr 24) and 0xFF)
            for (channel in 0 until HorizonMap.AZIMUTHS_PER_TEXTURE) {
                val azimuth = textureIndex * HorizonMap.AZIMUTHS_PER_TEXTURE + channel
                val expected = if (azimuth < HorizonMap.AZIMUTH_COUNT) azimuth + 1 else 0
                val shift = 16 - channel * 8
                assertEquals(
                    "贴图 $textureIndex 通道 $channel 应对应方位 $azimuth",
                    expected,
                    (pixels[0] ushr shift) and 0xFF,
                )
            }
        }
        assertEquals("8 个方位应恰好用满 3 张（3+3+2）", 3, HorizonMap.TEXTURE_COUNT)
    }

    // ---------------- 参考实现 ----------------

    /**
     * 暴力参考实现：每个纹素朝每个方位**扫到边界**，取最大仰角。
     *
     * 故意写得笨：不复用任何产品代码里的扫描线或栈逻辑，只共享编码函数
     * （编码是单调的，不影响"取最大值"这个语义的对照）。
     */
    private fun bruteForceBake(
        heightsM: FloatArray,
        resolution: Int,
        cellM: Double,
        seaFloorM: Float,
    ): ByteArray {
        val stride = resolution * resolution
        val out = ByteArray(stride * HorizonMap.AZIMUTH_COUNT)
        for (azimuth in 0 until HorizonMap.AZIMUTH_COUNT) {
            val offset = compassOffsets[azimuth]
            val stepM = if (offset[0] != 0 && offset[1] != 0) cellM * sqrt2 else cellM
            for (y in 0 until resolution) {
                for (x in 0 until resolution) {
                    val texel = y * resolution + x
                    val baseHeight = maxOf(heightsM[texel], seaFloorM)
                    var bestDeg = 0.0
                    var step = 1
                    while (true) {
                        val nx = x + offset[0] * step
                        val ny = y + offset[1] * step
                        if (nx < 0 || nx >= resolution || ny < 0 || ny >= resolution) break
                        val height = maxOf(heightsM[ny * resolution + nx], seaFloorM)
                        val delta = (height - baseHeight).toDouble()
                        if (delta > 0.0) {
                            val deg = Math.toDegrees(atan2(delta, step * stepM))
                            if (deg > bestDeg) bestDeg = deg
                        }
                        step++
                    }
                    out[azimuth * stride + texel] = HorizonMap.encodeElevationDeg(bestDeg.toFloat())
                }
            }
        }
        return out
    }
}

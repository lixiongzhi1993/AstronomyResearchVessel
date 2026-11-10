package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.star.PhotosphereSurfacePainter
import com.spacetraveler.star.StarAppearance
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.util.zip.CRC32
import java.util.zip.Deflater
import kotlin.math.tan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T2 窗面投影的**离线预览**：把 [SurfaceViewRasterizer] 的真实输出写成 PNG，直接看。
 *
 * ## 为什么要有这个"测试"
 *
 * 模拟器截不到空间层（KB C20），而"靠近时地表在放大"这件事的**唯一**证据是图像本身。
 * 这里用与运行时**完全同一条**管线（同一个光栅器、同一个 `TerrainHeightField`、
 * 同一套 painter 与色板）烘出每个高度档的窗面图，于是：
 *
 * 1. 不用起模拟器就能看出"带限有没有生效、地平线有没有弯、细节有没有随下降出现"；
 * 2. 图像落在 `artifacts/t2/` 里，可以作为改动前后的 A/B 对比；
 * 3. 顺带把"地距随高度单调下降"钉成断言 —— 这是"放大"的可判定形式。
 *
 * 它**不**验证：贴图上传、实体摆位、Portal 裁剪、帧率。那些只能上模拟器/真机。
 *
 * 产物目录：`<仓库>/artifacts/t2/`（相对 `app/` 模块的工作目录向上一级）。
 */
class SurfaceViewPreviewTest {

    /**
     * 舷窗尺寸（米）：0.30 × 0.2278。
     *
     * 高度**不是** 0.225（那会让宽高比差 1.6%）：窗面是平面，均匀的角采样要求
     * `tan(halfWidth/d) : tan(halfHeight/d) = 宽 : 高`，而 `tan(3x) ≠ 3·tan(x)`。
     * 0.2278 就是按这个比例反算出来的（见 [窗面张角与像素宽高比一致]）。
     */
    private val windowHalfWidthM = 0.15
    private val windowHalfHeightM = 0.1139

    /** 眼到窗面（米）。与运行时舷窗量级一致。 */
    private val windowDistanceM = 0.5

    /** 图像分辨率。144×96 是"进帧预算"的那个数量级（13,824 个采样点）。 */
    private val widthPx = 144
    private val heightPx = 108

    /** 桶从 `-Z` 方向看出去（与 [SurfaceRaycastTest] 同一套约定）。 */
    private val toCenter = DoubleVec3(0.0, 0.0, -1.0)

    /** 窗面：正对外部世界，单位基与 Stage 轴一致。 */
    private val viewport =
        WindowViewport(
            centerM = DoubleVec3(0.0, 0.0, -windowDistanceM),
            rightAxis = DoubleVec3(1.0, 0.0, 0.0),
            upAxis = DoubleVec3(0.0, 1.0, 0.0),
            normalAxis = DoubleVec3(0.0, 0.0, 1.0),
            halfWidthM = windowHalfWidthM,
            halfHeightM = windowHalfHeightM,
        )

    /** 恒星方向：斜射，保证有明暗分界。 */
    private val sunDirection = DoubleVec3(0.45, 0.35, 0.82).normalized()

    /** 天体坐标系 = Stage（与 `SphereProxy` 当前的处理一致：还没有真实自转轴）。 */
    private val bodyX = DoubleVec3(1.0, 0.0, 0.0)
    private val bodyY = DoubleVec3(0.0, 1.0, 0.0)
    private val bodyZ = DoubleVec3(0.0, 0.0, 1.0)

    /** 参照地球。 */
    private val earth = BodyScale.fromRadiusEarth(1.0, 1.0, hasAtmosphere = true, seed = 991L)

    /** 木星级气巨。 */
    private val gasGiant = BodyScale.fromRadiusEarth(11.0, 2.5, hasAtmosphere = true, seed = 20_260_203L)

    /** 太阳。 */
    private val sun = BodyScale.fromRadiusEarth(109.2, 28.0, hasAtmosphere = false, seed = 7_301L)

    /** 类地行星：从 3,000 km 一路落到 3 km，每个高度一张。 */
    @Test
    fun `类地行星近域预览`() {
        val field = TerrainHeightField.forBody(earth)
        // 含贴地两档：验证 FastNoiseLite 近景与 AtmosphericSky 在窗内可见
        val altitudes = listOf(3_000_000.0, 300_000.0, 30_000.0, 3_000.0, 50.0, 5.0)
        val readings =
            altitudes.map { altitude ->
                val painter =
                    TerrainSurfacePainter(
                        body = earth,
                        field = field,
                        toBodyX = bodyX,
                        toBodyY = bodyY,
                        toBodyZ = bodyZ,
                        sunDirectionBody = sunDirection,
                        centerDirectionUnit = toCenter,
                        eyeDistanceM = earth.radiusM + altitude,
                    )
                val image =
                    SurfaceViewRasterizer.render(DoubleVec3.ZERO, viewport, painter, widthPx, heightPx)
                writePng(image, "terrestrial-${labelOf(altitude)}.png")
                altitude to image
            }
        assertTexelShrinksWithAltitude(readings, "类地行星")
    }

    /** 气巨：没有固体地表，但"沉入云层"一样要有细节放大。 */
    @Test
    fun `气巨近域预览`() {
        val altitudes = listOf(2_000_000.0, 200_000.0, 20_000.0)
        val readings =
            altitudes.map { altitude ->
                val painter =
                    GasGiantSurfacePainter(
                        body = gasGiant,
                        seed = gasGiant.seed,
                        toBodyX = bodyX,
                        toBodyY = bodyY,
                        toBodyZ = bodyZ,
                        sunDirectionBody = sunDirection,
                        centerDirectionUnit = toCenter,
                        eyeDistanceM = gasGiant.radiusM + altitude,
                    )
                val image =
                    SurfaceViewRasterizer.render(DoubleVec3.ZERO, viewport, painter, widthPx, heightPx)
                writePng(image, "gas-giant-${labelOf(altitude)}.png")
                altitude to image
            }
        assertTexelShrinksWithAltitude(readings, "气巨")
    }

    /** 恒星：光球米粒 + 逐纹素临边昏暗。 */
    @Test
    fun `恒星近域预览`() {
        val appearance = StarAppearance(baseColor = LinearRgb(1f, 0.86f, 0.62f), seed = 4242L)
        val altitudes = listOf(200_000_000.0, 20_000_000.0, 2_000_000.0)
        val readings =
            altitudes.map { altitude ->
                val painter =
                    PhotosphereSurfacePainter(
                        appearance = appearance,
                        radiusM = sun.radiusM,
                        toBodyX = bodyX,
                        toBodyY = bodyY,
                        toBodyZ = bodyZ,
                        centerDirectionUnit = toCenter,
                        eyeDistanceM = sun.radiusM + altitude,
                    )
                val image =
                    SurfaceViewRasterizer.render(DoubleVec3.ZERO, viewport, painter, widthPx, heightPx)
                writePng(image, "star-${labelOf(altitude)}.png")
                altitude to image
            }
        assertTexelShrinksWithAltitude(readings, "恒星")
    }

    /**
     * **核心断言的可判定形式**：高度越低，窗心纹素覆盖的地表米数越小；
     * 且最高与最低之间必须差出至少两个数量级（否则"靠近"在画面上看不出来）。
     */
    private fun assertTexelShrinksWithAltitude(readings: List<Pair<Double, SurfaceViewImage>>, bodyName: String) {
        var previous = Double.POSITIVE_INFINITY
        for ((altitude, image) in readings) {
            val texel = image.texelGroundSizeM
            assertTrue("$bodyName 在高度 $altitude m 处纹素地距 $texel 应为有限正值", texel.isFinite() && texel > 0.0)
            assertTrue("$bodyName 高度 $altitude m 的纹素地距 $texel 应小于更高处的 $previous", texel < previous)
            previous = texel
            assertTrue("$bodyName 在高度 $altitude m 处应看得见地表", image.hitPixelCount > 0)
        }
        val highest = readings.first().second.texelGroundSizeM
        val lowest = readings.last().second.texelGroundSizeM
        assertTrue(
            "$bodyName 最高与最低高度的纹素地距只差 ${highest / lowest} 倍，应 ≥ 100 倍",
            highest / lowest >= 100.0,
        )
    }

    /**
     * 给高度起一个文件名安全的标签。
     *
     * @param altitudeM 高度（米）
     */
    private fun labelOf(altitudeM: Double): String =
        when {
            altitudeM >= 1_000_000.0 -> "${(altitudeM / 1_000_000.0).toInt()}Mm".replace('.', '_')
            altitudeM >= 1_000.0 -> "${(altitudeM / 1_000.0).toInt()}km"
            else -> "${altitudeM.toInt()}m"
        }

    /**
     * 把窗面图像写成 PNG，并把读数打到测试输出里。
     *
     * 透明像素写成**不透明深蓝**：直接看 alpha=0 的 PNG 在很多看图器里是一片白，
     * 分不清"没命中"与"命中但很亮"。
     *
     * ## 为什么自己写 PNG 编码
     *
     * Android 单元测试的编译类路径里没有 `java.awt` / `javax.imageio`
     * （只有 `java.base` 与 mockable `android.jar`），所以只能用 `java.util.zip.Deflater`
     * 手写 8 位 RGBA 的 PNG。解码器那边（看图器 / 浏览器）对标准 PNG 一律认。
     */
    private fun writePng(image: SurfaceViewImage, fileName: String) {
        val pixels = IntArray(image.widthPx * image.heightPx) { index ->
            val argb = image.argb[index]
            if ((argb ushr 24) and 0xFF == 0) EMPTY_PIXEL_ARGB else argb or (0xFF shl 24)
        }
        val directory = File("../artifacts/t2")
        directory.mkdirs()
        val file = File(directory, fileName)
        file.writeBytes(encodePng(image.widthPx, image.heightPx, pixels))
        println("[T2-PREVIEW] ${file.absolutePath} ${image.describe()} ${channelStatsOf(image)}")
        assertTrue("预览图必须真的写出来：${file.absolutePath}", file.length() > 0)
    }

    /**
     * 逐通道的**取值范围**（命中像素上的最小值–最大值）。
     *
     * 为什么要打这个：PNG 字节数只能看出"有没有折线"，看不出"颜色范围有多窄"。
     * 一条 `0.62..0.66` 的读数就直接说明"细节没画出来"，
     * 而 `0.05..0.95` 说明对比度足够。
     */
    private fun channelStatsOf(image: SurfaceViewImage): String {
        var minR = 255
        var maxR = 0
        var minG = 255
        var maxG = 0
        var minB = 255
        var maxB = 0
        for (argb in image.argb) {
            if ((argb ushr 24) and 0xFF == 0) continue
            val r = (argb shr 16) and 0xFF
            val g = (argb shr 8) and 0xFF
            val b = argb and 0xFF
            minR = minOf(minR, r); maxR = maxOf(maxR, r)
            minG = minOf(minG, g); maxG = maxOf(maxG, g)
            minB = minOf(minB, b); maxB = maxOf(maxB, b)
        }
        if (maxR == 0) return "无命中像素"
        return "RGB范围 R=$minR..$maxR G=$minG..$maxG B=$minB..$maxB"
    }

    /**
     * 把 ARGB 像素编码成 8 位 RGBA 的 PNG 字节流。
     *
     * 结构：签名 + IHDR + IDAT + IEND。每行前加一个 filter 字节 0（None），
     * 整块用 zlib（[Deflater] 默认就是 zlib 包装）压缩 —— 这就是 PNG 规范要求的 IDAT 格式。
     *
     * @param width 宽（像素）
     * @param height 高（像素）
     * @param argb 逐像素 ARGB（alpha 已由调用方补齐为 255）
     */
    private fun encodePng(width: Int, height: Int, argb: IntArray): ByteArray {
        // 每行：1 个 filter 字节 + width × 4 字节 RGBA
        val raw = ByteArray(height * (1 + width * 4))
        var cursor = 0
        for (row in 0 until height) {
            raw[cursor++] = 0 // filter = None
            for (column in 0 until width) {
                val pixel = argb[row * width + column]
                raw[cursor++] = ((pixel shr 16) and 0xFF).toByte()
                raw[cursor++] = ((pixel shr 8) and 0xFF).toByte()
                raw[cursor++] = (pixel and 0xFF).toByte()
                raw[cursor++] = ((pixel ushr 24) and 0xFF).toByte()
            }
        }
        val deflater = Deflater(Deflater.BEST_SPEED)
        deflater.setInput(raw)
        deflater.finish()
        val compressed = ByteArrayOutputStream()
        val chunk = ByteArray(64 * 1024)
        while (!deflater.finished()) {
            val produced = deflater.deflate(chunk)
            compressed.write(chunk, 0, produced)
        }
        deflater.end()

        val output = ByteArrayOutputStream()
        val stream = DataOutputStream(output)
        stream.write(PNG_SIGNATURE)
        // IHDR：宽高各 4 字节大端、位深 8、颜色类型 6（RGBA）、其余三个 0
        val header = ByteArrayOutputStream()
        DataOutputStream(header).apply {
            writeInt(width)
            writeInt(height)
            writeByte(8)
            writeByte(6)
            writeByte(0)
            writeByte(0)
            writeByte(0)
            flush()
        }
        stream.writeChunk("IHDR", header.toByteArray())
        stream.writeChunk("IDAT", compressed.toByteArray())
        stream.writeChunk("IEND", ByteArray(0))
        stream.flush()
        return output.toByteArray()
    }

    /** 写一个 PNG 块：长度 + 类型 + 数据 + CRC32（CRC 覆盖"类型 + 数据"）。 */
    private fun DataOutputStream.writeChunk(type: String, data: ByteArray) {
        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        writeInt(data.size)
        write(typeBytes)
        write(data)
        val crc = CRC32()
        crc.update(typeBytes)
        crc.update(data)
        writeInt(crc.value.toInt())
    }

    /** 预览图的透明像素颜色（深蓝，接近深空底色）。 */
    private val EMPTY_PIXEL_ARGB = 0xFF10203A.toInt()

    /** PNG 文件签名（8 字节固定值）。 */
    private val PNG_SIGNATURE =
        byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    /**
     * 预览断言必须能自己失败：故意把高度差缩到 1%（纹素地距只差 1%），
     * 检查 [assertTexelShrinksWithAltitude] 的"≥ 100 倍"判据确实会拒绝。
     */
    @Test
    fun `单调性判据真的会拒绝几乎不变的情形`() {
        val field = TerrainHeightField.forBody(earth)
        val near = earth.radiusM + 3_000.0
        val far = earth.radiusM + 3_030.0
        val readings =
            listOf(far, near).map { eyeDistance ->
                val painter =
                    TerrainSurfacePainter(
                        body = earth,
                        field = field,
                        toBodyX = bodyX,
                        toBodyY = bodyY,
                        toBodyZ = bodyZ,
                        sunDirectionBody = sunDirection,
                        centerDirectionUnit = toCenter,
                        eyeDistanceM = eyeDistance,
                    )
                eyeDistance - earth.radiusM to
                    SurfaceViewRasterizer.render(DoubleVec3.ZERO, viewport, painter, 16, 12)
            }
        val failure =
            runCatching { assertTexelShrinksWithAltitude(readings, "反例") }.exceptionOrNull()
        assertTrue("判据必须拒绝'高度只差 1%'的情形，实际却没失败", failure is AssertionError)
    }

    /** 同一高度重复渲染必须逐像素相同（种子固定 ⇒ 画面可复现，才能做 A/B 对比）。 */
    @Test
    fun `预览可复现`() {
        val field = TerrainHeightField.forBody(earth)
        val painter =
            TerrainSurfacePainter(
                body = earth,
                field = field,
                toBodyX = bodyX,
                toBodyY = bodyY,
                toBodyZ = bodyZ,
                sunDirectionBody = sunDirection,
                centerDirectionUnit = toCenter,
                eyeDistanceM = earth.radiusM + 30_000.0,
            )
        val first = SurfaceViewRasterizer.render(DoubleVec3.ZERO, viewport, painter, 32, 24)
        val second = SurfaceViewRasterizer.render(DoubleVec3.ZERO, viewport, painter, 32, 24)
        assertTrue("两次渲染必须逐像素相同", first.argb.contentEquals(second.argb))
        assertEquals(first.texelGroundSizeM, second.texelGroundSizeM, 0.0)
    }

    /**
     * 一帧的 CPU 成本必须能在帧预算里跑：144×108 = 15,552 条射线。
     *
     * 判据取 **50 ms**（一体机单帧预算 13.9 ms 的多倍余量）：这里跑的是 JVM 服务端 JIT，
     * 真机会更慢，所以这个数是"算法本身没有爆炸"的粗筛，不是性能预算
     * （`research-before-decide.mdc`：模拟器/JVM 数字不能当真机预算）。
     */
    @Test
    fun `单帧光栅化成本在可接受量级`() {
        val field = TerrainHeightField.forBody(earth)
        val painter =
            TerrainSurfacePainter(
                body = earth,
                field = field,
                toBodyX = bodyX,
                toBodyY = bodyY,
                toBodyZ = bodyZ,
                sunDirectionBody = sunDirection,
                centerDirectionUnit = toCenter,
                eyeDistanceM = earth.radiusM + 30_000.0,
            )
        // 预热：JIT 与噪声表初始化都算在第一次里，不能算进成本
        repeat(2) { SurfaceViewRasterizer.render(DoubleVec3.ZERO, viewport, painter, widthPx, heightPx) }
        val startNanos = System.nanoTime()
        val rounds = 5
        repeat(rounds) { SurfaceViewRasterizer.render(DoubleVec3.ZERO, viewport, painter, widthPx, heightPx) }
        val perFrameMs = (System.nanoTime() - startNanos) / 1e6 / rounds
        println("[T2-PREVIEW] 单帧 ${widthPx}x$heightPx 光栅化 ${"%.2f".format(perFrameMs)} ms")
        assertTrue("单帧光栅化 ${perFrameMs} ms 超过 50 ms 粗筛上限", perFrameMs < 50.0)
    }

    /**
     * **贴地地平线的离线预览**（`artifacts/t2/horizon-*.png`）。
     *
     * ## 为什么单独一张
     *
     * 其它预览都是"整窗铺满地表"（覆盖 100%），看不到地 / 天分界，
     * 也就看不出抗锯齿有没有生效。这张把窗口摆成**水平朝前、球心正下方**：
     * 5 m 高处地平线在 0.07° 俯角，于是窗口下半是地表、上半是天空，
     * 分界线横穿画面 —— 台阶（若存在）一眼可见。
     *
     * 透明像素在写图时被填成深空蓝，所以"无大气"那张会显示成
     * **地表 → 深空背景**的过渡，抗锯齿表现为过渡带里的中间色。
     */
    @Test
    fun `贴地地平线预览`() {
        val forward =
            WindowViewport(
                centerM = DoubleVec3(0.0, 0.0, -windowDistanceM),
                rightAxis = DoubleVec3(1.0, 0.0, 0.0),
                upAxis = DoubleVec3(0.0, 1.0, 0.0),
                normalAxis = DoubleVec3(0.0, 0.0, 1.0),
                halfWidthM = windowHalfWidthM,
                halfHeightM = windowHalfHeightM,
            )
        val nadir = DoubleVec3(0.0, -1.0, 0.0)
        val earthPainter =
            TerrainSurfacePainter(
                body = earth,
                field = TerrainHeightField.forBody(earth),
                toBodyX = bodyX,
                toBodyY = bodyY,
                toBodyZ = bodyZ,
                sunDirectionBody = sunDirection,
                centerDirectionUnit = nadir,
                eyeDistanceM = earth.radiusM + 5.0,
            )
        val withAir =
            SurfaceViewRasterizer.render(DoubleVec3.ZERO, forward, earthPainter, widthPx, heightPx)
        writePng(withAir, "horizon-5m-earth.png")

        val airless = BodyScale.fromRadiusEarth(0.5, 0.4, hasAtmosphere = false, seed = 991L)
        val airlessPainter =
            TerrainSurfacePainter(
                body = airless,
                field = TerrainHeightField.forBody(airless),
                toBodyX = bodyX,
                toBodyY = bodyY,
                toBodyZ = bodyZ,
                sunDirectionBody = sunDirection,
                centerDirectionUnit = nadir,
                eyeDistanceM = airless.radiusM + 5.0,
            )
        val withoutAir =
            SurfaceViewRasterizer.render(DoubleVec3.ZERO, forward, airlessPainter, widthPx, heightPx)
        writePng(withoutAir, "horizon-5m-airless.png")

        // 地 / 天分界必须落在窗内（否则这张预览证明不了任何事）
        assertTrue("下半窗应有地表", withAir.hitPixelCount in 1 until widthPx * heightPx)
        assertTrue("上半窗应是天空（不命中地表）", withoutAir.hitPixelCount in 1 until widthPx * heightPx)
    }

    /** 窗口的横向张角必须与图像宽高比一致（否则画面会被横向拉伸）。 */    @Test
    fun `窗面张角与像素宽高比一致`() {
        val horizontal = tan(windowHalfWidthM / windowDistanceM)
        val vertical = tan(windowHalfHeightM / windowDistanceM)
        assertEquals(
            "窗面宽/高与像素宽/高必须同比例",
            widthPx.toDouble() / heightPx,
            horizontal / vertical,
            0.01,
        )
    }
}

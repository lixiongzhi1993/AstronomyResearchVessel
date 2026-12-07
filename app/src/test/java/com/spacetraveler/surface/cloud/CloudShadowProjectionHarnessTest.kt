package com.spacetraveler.surface.cloud

import com.spacetraveler.celestial.appearance.CloudField
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.util.zip.CRC32
import java.util.zip.Deflater
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 云影投影几何的**定量对照台**（2026-11-28，回答"云影太规则"这条反馈）。
 *
 * ## 这个类不是产品测试，是一个可复现的测量
 *
 * 它不读产品着色器，只读**同一个云场采样器**（[CloudField.Sampler.deckDensity]），
 * 对同一块地面按两种取样方式各画一张「受光率图」：
 *
 * | 版本 | 取样方向 | 对应产品里的 |
 * | --- | --- | --- |
 * | A0 现实现 | 地面点自己的径向（当地天顶） | `psCloudDensity(anchorDir)` |
 * | A1 太阳方向 | 沿太阳方向回溯到云层高度后的方向 | 候选方案（`docs/plans/2026-11-28-cloud-shadow-option-analysis.md` §2.1） |
 *
 * 图写在 `build/cloud-shadow-projection/`（灰度：0 = 最暗、255 = 全亮），供人眼比对；
 * 同时打印三条读数：
 *
 * 1. **均差**：A0 与 A1 逐像素受光率的平均绝对差（0 = 两版完全一样）；
 * 2. **同形度 IoU**：A0 的影子掩膜与云掩膜的交并比 ≈ 1 —— 影子就是云形的垂直投影；
 * 3. **偏移量**：`h / tan(太阳仰角)`，与像素宽度对照就知道"影子该挪多少"。
 *
 * 锁的是几何事实（低日角下偏移必然改变画面），不锁具体像素 —— 场随种子改动会变，
 * 但"影子必须跟着太阳走"与种子无关。
 */
class CloudShadowProjectionHarnessTest {

    /** 地球半径（米）：只用于把米换算成弧度。 */
    private val radiusM = 6_371_000.0

    /** 低云中高（米）：影子取样的代表高度（低云 750–1400 m）。 */
    private val deckHeightM = 1_075.0

    /**
     * 云量：地球档 0.44（2026-11-28 起云影与可见云用同一个 `coverage`，
     * 不再乘 0.80 的旧系数）。
     */
    private val shadowCoverage = 0.44

    /** 对照块边长（米）：120 km ≈ 16 个云团格（7.5 km），足以跨过云边缘。 */
    private val patchM = 120_000.0

    /** 每边像素：480 ⇒ 250 m/px。 */
    private val size = 480

    /** 采样器：固定种子只为可复现，不代表产品里的某颗天体。 */
    private val sampler = CloudField.Sampler(bodySeed = 20_261_128L)

    /** 对照块中心：由 [pickCloudyCenter] 在测试开始时选（保证落在有云的区域）。 */
    private var up = DoubleArray(3)

    /** 东向单位向量（与 [up] 正交）：太阳方位取正东，影子沿西向偏移。 */
    private var east = DoubleArray(3)

    /** 北向单位向量：把切平面网格铺开。 */
    private var north = DoubleArray(3)

    private fun normalize(v: DoubleArray) {
        val n = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
        v[0] /= n
        v[1] /= n
        v[2] /= n
    }

    /** 经纬度 → 天体坐标单位方向（+Y = 极轴）。 */
    private fun directionAt(latitudeDeg: Double, longitudeDeg: Double): DoubleArray {
        val lat = Math.toRadians(latitudeDeg)
        val lon = Math.toRadians(longitudeDeg)
        return doubleArrayOf(cos(lat) * cos(lon), sin(lat), cos(lat) * sin(lon))
    }

    /** 把中心点与切平面基向量一起设置好。 */
    private fun setCenter(center: DoubleArray) {
        up = center.copyOf()
        // east = normalize(cross(世界 +Y, up)) = normalize(up.z, 0, −up.x)
        val ex = up[2]
        val ez = -up[0]
        val n = sqrt(ex * ex + ez * ez)
        east = doubleArrayOf(ex / n, 0.0, ez / n)
        north = doubleArrayOf(
            east[1] * up[2] - east[2] * up[1],
            east[2] * up[0] - east[0] * up[2],
            east[0] * up[1] - east[1] * up[0],
        )
    }

    /** 切平面上 `(xM, yM)` 米处的地表单位方向。 */
    private fun groundDir(xM: Double, yM: Double): DoubleArray {
        val v = doubleArrayOf(
            up[0] * radiusM + east[0] * xM + north[0] * yM,
            up[1] * radiusM + east[1] * xM + north[1] * yM,
            up[2] * radiusM + east[2] * xM + north[2] * yM,
        )
        normalize(v)
        return v
    }

    /** 某方向上的云密度（0–1）。 */
    private fun density(dir: DoubleArray, footprintM: Double): Double =
        sampler.deckDensity(
            dirX = dir[0],
            dirY = dir[1],
            dirZ = dir[2],
            radiusM = radiusM,
            footprintM = footprintM,
            coverage = shadowCoverage,
        )

    /** 找一块"云边缘密集"的地面：粗扫经纬度，取密度标准差最大的位置（有明暗结构才看得出位移）。 */
    private fun pickCloudyCenter(): DoubleArray {
        var best = directionAt(23.0, 10.0)
        var bestScore = -1.0
        val coarse = 12
        val step = patchM / coarse
        var latitude = -60.0
        while (latitude <= 60.0) {
            var longitude = 0.0
            while (longitude < 360.0) {
                setCenter(directionAt(latitude, longitude))
                var sum = 0.0
                var sumSq = 0.0
                for (gy in 0 until coarse) {
                    for (gx in 0 until coarse) {
                        val xM = (gx - coarse / 2.0) * step
                        val yM = (gy - coarse / 2.0) * step
                        val value = density(groundDir(xM, yM), step)
                        sum += value
                        sumSq += value * value
                    }
                }
                val count = (coarse * coarse).toDouble()
                val mean = sum / count
                val variance = sumSq / count - mean * mean
                // 既要有云（均值不过低）又要有结构（方差大）。
                val score = if (mean > 0.08) variance else -1.0
                if (score > bestScore) {
                    bestScore = score
                    best = directionAt(latitude, longitude)
                }
                longitude += 15.0
            }
            latitude += 15.0
        }
        return best
    }

    /** 影子取样点上的云密度（0 = 晴空，1 = 云心）。 */
    private fun shadowDensity(xM: Double, yM: Double, offsetM: Double, footprintM: Double): Double {
        val ground = groundDir(xM, yM)
        val sampleDir = if (offsetM == 0.0) {
            ground
        } else {
            // 水平挪 offsetM 米（朝太阳一侧），再取该点自己的径向作为云层采样方向。
            val shifted = doubleArrayOf(
                ground[0] + east[0] * (offsetM / radiusM),
                ground[1] + east[1] * (offsetM / radiusM),
                ground[2] + east[2] * (offsetM / radiusM),
            )
            normalize(shifted)
            shifted
        }
        return density(sampleDir, footprintM)
    }

    /** 产品里的受光率：`1 − 0.34 × 密度`（用于定量读数，不做显示增益）。 */
    private fun lit(density: Double): Double = 1.0 - CloudField.SHADOW_STRENGTH * density

    /** 显示用：把密度拉到全动态范围，否则 34% 的压暗在灰度图上几乎看不出来。 */
    private fun visualize(density: Double, gain: Double = 2.0): Double =
        1.0 - (density * gain).coerceAtMost(1.0)

    @Test
    fun `云影沿太阳方向偏移后必然与垂直投影不同_低日角更明显`() {
        setCenter(pickCloudyCenter())
        val pixelM = patchM / size
        val cloud = DoubleArray(size * size)
        val current = DoubleArray(size * size)
        val currentLit = DoubleArray(size * size)
        for (gy in 0 until size) {
            for (gx in 0 until size) {
                val xM = (gx - size / 2.0) * pixelM
                val yM = (gy - size / 2.0) * pixelM
                val d0 = shadowDensity(xM, yM, offsetM = 0.0, footprintM = pixelM)
                cloud[gy * size + gx] = d0
                current[gy * size + gx] = visualize(d0)
                currentLit[gy * size + gx] = lit(d0)
            }
        }
        writeImage("cloud-density", cloud)
        writeImage("elev-none-current", current)

        // 现实现是同一场、同一方向：影子掩膜与云掩膜逐像素相同，IoU 恒为 1.000。
        // 下面量的是"偏移后"的影子与云掩膜的重合度 —— 低日角下它必须明显下降。
        var cloudPixels = 0
        for (value in cloud) if (value > 0.25) cloudPixels++
        println("CLOUD-SHADOW-HARNESS 现实现 影子↔云 同形IoU=1.000（同一场同一方向，恒为 1）")
        assertTrue("云掩膜为空，对照无效", cloudPixels > 0)

        for (elevation in listOf(60.0, 20.0, 10.0)) {
            val offsetM = deckHeightM / tan(Math.toRadians(elevation))
            val visualization = DoubleArray(size * size)
            var diff = 0.0
            var inter = 0
            var union = 0
            for (gy in 0 until size) {
                for (gx in 0 until size) {
                    val i = gy * size + gx
                    val xM = (gx - size / 2.0) * pixelM
                    val yM = (gy - size / 2.0) * pixelM
                    val d1 = shadowDensity(xM, yM, offsetM, pixelM)
                    visualization[i] = visualize(d1)
                    diff += abs(currentLit[i] - lit(d1))
                    val shadowMask = d1 > 0.25
                    val cloudMask = cloud[i] > 0.25
                    if (shadowMask && cloudMask) inter++
                    if (shadowMask || cloudMask) union++
                }
            }
            writeImage("elev%02d-offset".format(elevation.toInt()), visualization)

            val meanDiff = diff / current.size
            val iou = if (union == 0) 0.0 else inter.toDouble() / union
            // 红绿叠加图：R = 现实现、G = 太阳方向偏移，重合处呈黄色。
            // 增益取 4，是为了让 0.15 量级的密度也看得见位移。
            writeOverlay(
                "overlay-elev%02d".format(elevation.toInt()),
                DoubleArray(size * size) { visualize(cloud[it], 4.0) },
                DoubleArray(size * size) { visualize(shadowDensity(
                    ((it % size) - size / 2.0) * pixelM,
                    ((it / size) - size / 2.0) * pixelM,
                    offsetM,
                    pixelM,
                ), 4.0) },
            )
            println(
                "CLOUD-SHADOW-HARNESS 仰角=%2d° 偏移=%6.0fm(%.1fpx) 均差=%.5f 偏移后同形IoU=%.3f".format(
                    elevation.toInt(), offsetM, offsetM / pixelM, meanDiff, iou,
                ),
            )
            // 低日角：影子应当整体挪开云团的一小截，画面必然不同。
            if (elevation <= 20.0) {
                assertTrue(
                    "仰角 $elevation° 下云影偏移没有改变画面（均差 $meanDiff）—— 几何换算写错了",
                    meanDiff > 1e-4,
                )
                assertTrue(
                    "仰角 $elevation° 下影子仍与云完全同形（IoU $iou）—— 偏移没有生效",
                    iou < 0.95,
                )
            }
        }
    }

    /** 红绿叠加：R = 现实现，G = 偏移版，重合处呈黄色；B 恒为 0。 */
    private fun writeOverlay(name: String, red: DoubleArray, green: DoubleArray) {
        val dir = File("build/cloud-shadow-projection")
        dir.mkdirs()
        val rgb = ByteArray(size * size * 3)
        for (i in red.indices) {
            rgb[i * 3] = (red[i] * 255.0).toInt().coerceIn(0, 255).toByte()
            rgb[i * 3 + 1] = (green[i] * 255.0).toInt().coerceIn(0, 255).toByte()
            rgb[i * 3 + 2] = 0
        }
        writePng(File(dir, "$name.png"), size, size, rgb)
    }

    /** 写一张灰度 PNG：`0 = 最暗`，`255 = 最亮`。 */
    private fun writeImage(name: String, values: DoubleArray) {
        val dir = File("build/cloud-shadow-projection")
        dir.mkdirs()
        val rgb = ByteArray(size * size * 3)
        for (i in values.indices) {
            val value = (values[i] * 255.0).toInt().coerceIn(0, 255).toByte()
            rgb[i * 3] = value
            rgb[i * 3 + 1] = value
            rgb[i * 3 + 2] = value
        }
        writePng(File(dir, "$name.png"), size, size, rgb)
    }

    /**
     * 最小 PNG 写入器（8 位 RGB、每行 filter 0）。
     *
     * 为什么不用 `ImageIO` / `Bitmap`：Android 单测的 classpath 里没有 `java.awt`，
     * `android.graphics.Bitmap` 在 JVM 单测里是抛异常的桩。自己写几十行反而没有依赖。
     */
    private fun writePng(file: File, width: Int, height: Int, rgb: ByteArray) {
        val raw = ByteArrayOutputStream()
        val data = DataOutputStream(raw)
        for (y in 0 until height) {
            data.writeByte(0) // filter = None
            data.write(rgb, y * width * 3, width * 3)
        }
        data.flush()
        val deflater = Deflater(Deflater.BEST_SPEED)
        deflater.setInput(raw.toByteArray())
        deflater.finish()
        val compressed = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (!deflater.finished()) {
            val n = deflater.deflate(buffer)
            compressed.write(buffer, 0, n)
        }
        deflater.end()
        val out = ByteArrayOutputStream()
        val png = DataOutputStream(out)
        png.write(
            byteArrayOf(
                0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(),
                0x0D, 0x0A, 0x1A, 0x0A,
            ),
        )
        val header = ByteArrayOutputStream()
        val headerData = DataOutputStream(header)
        headerData.writeInt(width)
        headerData.writeInt(height)
        headerData.writeByte(8) // bit depth
        headerData.writeByte(2) // color type = truecolor
        headerData.writeByte(0)
        headerData.writeByte(0)
        headerData.writeByte(0)
        headerData.flush()
        writeChunk(png, "IHDR".toByteArray(Charsets.US_ASCII), header.toByteArray())
        writeChunk(png, "IDAT".toByteArray(Charsets.US_ASCII), compressed.toByteArray())
        writeChunk(png, "IEND".toByteArray(Charsets.US_ASCII), ByteArray(0))
        png.flush()
        file.writeBytes(out.toByteArray())
    }

    /** 写一个 PNG 块：长度 + 类型 + 数据 + CRC32(类型 + 数据)。 */
    private fun writeChunk(out: DataOutputStream, type: ByteArray, payload: ByteArray) {
        out.writeInt(payload.size)
        out.write(type)
        out.write(payload)
        val crc = CRC32()
        crc.update(type)
        crc.update(payload)
        out.writeInt(crc.value.toInt())
    }
}

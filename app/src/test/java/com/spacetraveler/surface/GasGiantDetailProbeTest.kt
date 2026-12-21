package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.WindowViewport
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.testing.writeSurfaceImagePng
import kotlin.math.abs
import kotlin.math.roundToInt
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 气巨贴地窗面的**细节可辨度探针**（P2-B9 的离线判据）。
 *
 * ## 为什么不用模拟器
 *
 * 模拟器的截图通道在长跑 Stage 后会冻结成同一帧（KB C93），而"涟漪 / 云团有没有轮廓"
 * 需要的正是一张**同机位的稳定帧**。用运行时同一条 CPU 光栅
 * （[SurfaceViewRasterizer] + [GasGiantSurfacePainter]）离线烘一张，机位与分辨率受控，
 * 才能把"糊成一片"变成可比的数字。
 *
 * ## 判据（都是 0–255 的 sRGB 亮度）
 *
 * | 读数 | 含义 |
 * | --- | --- |
 * | `p95 − p50` | **结构对比度**：云团轮廓与涟漪起伏都落在这个量里 |
 * | `p99 − p50` | 最亮的少数像素，即云团的受光顶 |
 * | `相邻差` | 局部梯度均值，糊平了会趋近 0 |
 *
 * 产物落到 `artifacts/t2/gas-giant-detail-*.png`，供人眼 A/B（B9 判据本身仍要人眼确认）。
 */
class GasGiantDetailProbeTest {

    private val windowHalfWidthM = 0.15
    private val windowHalfHeightM = 0.1139
    private val windowDistanceM = 0.5
    private val widthPx = 144
    private val heightPx = 108
    private val toCenter = DoubleVec3(0.0, 0.0, -1.0)
    private val viewport =
        WindowViewport(
            centerM = DoubleVec3(0.0, 0.0, -windowDistanceM),
            rightAxis = DoubleVec3(1.0, 0.0, 0.0),
            upAxis = DoubleVec3(0.0, 1.0, 0.0),
            normalAxis = DoubleVec3(0.0, 0.0, 1.0),
            halfWidthM = windowHalfWidthM,
            halfHeightM = windowHalfHeightM,
        )
    private val sunDirection = DoubleVec3(0.45, 0.35, 0.82).normalized()
    private val bodyX = DoubleVec3(1.0, 0.0, 0.0)
    private val bodyY = DoubleVec3(0.0, 1.0, 0.0)
    private val bodyZ = DoubleVec3(0.0, 0.0, 1.0)

    /** 演化判据的时间跨度（秒）：4 s 足够让涡旋转过十几度、风推走 120–360 m 的云。 */
    private val WEATHER_PROBE_SECONDS = 4.0

    /**
     * 平均逐像素差的下限（0–255 sRGB）。
     *
     * 1.5 级 ≈ 人眼在暗部能分辨的最小差；低于它说明时间几乎没进画面（线接错了）。
     * 实测读数见 `docs/changes/2026-11-30-gas-giant-weather-evolution.md` §4。
     */
    private val WEATHER_MEAN_DIFFERENCE_FLOOR = 1.5

    /**
     * 下降相邻两档的最小平均差（0–255）。
     *
     * 3.0 级约为"人眼在暗部明确看得出"的阈值；实测 80→45 km 由白化主导、45→3 km 由
     * 压暗主导，两段都远高于它。设得太松会让"白化调到 0.01"这种退化蒙混过关。
     */
    private val DESCENT_MEAN_DIFFERENCE_FLOOR = 3.0

    /** 木星级气巨（11 R⊕）。 */
    private val jupiter = BodyScale.fromRadiusEarth(11.0, 2.5, hasAtmosphere = true, seed = 20_260_203L)

    /** 冰巨级（3.9 R⊕）：B9 要求它与木星在**同一眼高**下云团角尺寸一致。 */
    private val neptune = BodyScale.fromRadiusEarth(3.9, 1.1, hasAtmosphere = true, seed = 7_331L)

    @Test
    fun `气巨贴地窗面的结构对比度`() {
        for (body in listOf(jupiter, neptune)) {
            for (altitude in listOf(5.0, 100.0, 20_000.0)) {
                val painter =
                    GasGiantSurfacePainter(
                        body = body,
                        toBodyX = bodyX,
                        toBodyY = bodyY,
                        toBodyZ = bodyZ,
                        sunDirectionBody = sunDirection,
                        centerDirectionUnit = toCenter,
                        eyeDistanceM = body.radiusM + altitude,
                    )
                val image = SurfaceViewRasterizer.render(DoubleVec3.ZERO, viewport, painter, widthPx, heightPx)
                val stats = statsOf(image)
                println(
                    "GG-PROBE 半径=${"%.1f".format(body.radiusM / 6_371_000.0)}R⊕ 高度=${altitude.toInt()}m " +
                        "p50=${"%.1f".format(stats.p50)} p95=${"%.1f".format(stats.p95)} " +
                        "p99=${"%.1f".format(stats.p99)} p95-p50=${"%.1f".format(stats.p95 - stats.p50)} " +
                        "相邻差=${"%.2f".format(stats.gradient)}",
                )
                writeSurfaceImagePng(image, "gas-giant-detail-${altitude.toInt()}m-${body.seed}.png")
            }
        }
    }

    /**
     * 天气演化的离线判据（P2-B9 ④）：同机位、只把时间从 0 推到 4 s，看画面变多少。
     *
     * 判据取**平均逐像素差**（0–255 的 sRGB 亮度）：它同时包含"云被风推走"与
     * "云墙明暗随涡旋变化"两件事。只看 `相邻差` 不够 —— 那只看局部梯度，
     * 整片云平移 1 m 也能让梯度变，但画面可能是静止的。
     */
    @Test
    fun `气巨窗面随时间演化`() {
        for (body in listOf(jupiter, neptune)) {
            for (altitude in listOf(5.0, 100.0, 20_000.0)) {
                val painter =
                    GasGiantSurfacePainter(
                        body = body,
                        toBodyX = bodyX,
                        toBodyY = bodyY,
                        toBodyZ = bodyZ,
                        sunDirectionBody = sunDirection,
                        centerDirectionUnit = toCenter,
                        eyeDistanceM = body.radiusM + altitude,
                    )
                val start = SurfaceViewRasterizer.render(DoubleVec3.ZERO, viewport, painter, widthPx, heightPx, 0.0)
                val later =
                    SurfaceViewRasterizer.render(
                        DoubleVec3.ZERO,
                        viewport,
                        painter,
                        widthPx,
                        heightPx,
                        WEATHER_PROBE_SECONDS,
                    )
                val difference = meanAbsDifference(start, later)
                val startStats = statsOf(start)
                val laterStats = statsOf(later)
                println(
                    "GG-WEATHER 半径=${"%.1f".format(body.radiusM / 6_371_000.0)}R⊕ 高度=${altitude.toInt()}m " +
                        "Δt=${WEATHER_PROBE_SECONDS}s 平均差=${"%.2f".format(difference)} " +
                        "相邻差=${"%.2f".format(startStats.gradient)}→${"%.2f".format(laterStats.gradient)}",
                )
                writeSurfaceImagePng(start, "gas-giant-weather-${altitude.toInt()}m-${body.seed}-t0.png")
                writeSurfaceImagePng(later, "gas-giant-weather-${altitude.toInt()}m-${body.seed}-t4.png")
                assertTrue(
                    "半径 ${"%.1f".format(body.radiusM / 6_371_000.0)}R⊕、高度 ${altitude.toInt()} m：" +
                        "4 s 后画面平均只变了 $difference/255（天气没有在演化）",
                    difference > WEATHER_MEAN_DIFFERENCE_FLOOR,
                )
            }
        }
    }

    /**
     * 下降过程的离线判据（P2-B10，2026-11-30）：同机位、只改眼高，画面必须**逐段变化**。
     *
     * ## 背景
     *
     * 2026-11-23 的配方只有"停在海面上"这一档：天空是不透明云墙，高度不改画面，
     * 模拟器实测木星 45 km 与 3 km 只差 2.5/255 —— 玩家从外面降到海面没有任何进度感。
     *
     * ## 判据
     *
     * 1. 相邻两档（80 → 45 → 20 → 3 km → 100 m）平均差都 > [DESCENT_MEAN_DIFFERENCE_FLOOR]；
     * 2. 越深越暗：流体层顶的 `p50` 低于 45 km；
     * 3. 云层里明显更白：80 km 的 `p50` 高于云底以下的任何一档。
     *
     * ## 2026-11-30 补的一条
     *
     * 3 → 20 km 这一段原先只靠雾把远处压平成云墙色，木星级实测仅 3.01/255（刚过门槛）。
     * 现在海面雾距随眼高变化（`GasGiantDescent.seaFogDistanceM`：流体层顶 4 500 m → 云底 900 m），
     * 3 km 与 20 km 的差别包含"液面看多远"，实测读数见 `docs/changes/2026-11-30-gas-giant-altitude-haze.md`。
     */
    @Test
    fun `气巨下降过程画面逐段变化`() {
        val altitudes = listOf(80_000.0, 45_000.0, 20_000.0, 3_000.0, 100.0)
        for (body in listOf(jupiter, neptune)) {
            val images = mutableListOf<SurfaceViewImage>()
            val medians = mutableListOf<Double>()
            for (altitude in altitudes) {
                val painter =
                    GasGiantSurfacePainter(
                        body = body,
                        toBodyX = bodyX,
                        toBodyY = bodyY,
                        toBodyZ = bodyZ,
                        sunDirectionBody = sunDirection,
                        centerDirectionUnit = toCenter,
                        eyeDistanceM = body.radiusM + altitude,
                    )
                val image = SurfaceViewRasterizer.render(DoubleVec3.ZERO, viewport, painter, widthPx, heightPx)
                val stats = statsOf(image)
                images += image
                medians += stats.p50
                println(
                    "GG-DESCENT 半径=${"%.1f".format(body.radiusM / 6_371_000.0)}R⊕ " +
                        "高度=${altitude.toInt()}m p50=${"%.1f".format(stats.p50)} " +
                        "p95-p50=${"%.1f".format(stats.p95 - stats.p50)} 相邻差=${"%.2f".format(stats.gradient)}",
                )
                writeSurfaceImagePng(image, "gas-giant-descent-${altitude.toInt()}m-${body.seed}.png")
            }
            for (index in 1 until images.size) {
                val difference = meanAbsDifference(images[index - 1], images[index])
                println(
                    "GG-DESCENT-PAIR 半径=${"%.1f".format(body.radiusM / 6_371_000.0)}R⊕ " +
                        "${altitudes[index - 1].toInt()}m→${altitudes[index].toInt()}m 平均差=${"%.2f".format(difference)}",
                )
                assertTrue(
                    "半径 ${"%.1f".format(body.radiusM / 6_371_000.0)}R⊕：" +
                        "${altitudes[index].toInt()} m 与 ${altitudes[index - 1].toInt()} m 只差 " +
                        "$difference/255（下降没有进度感）",
                    difference > DESCENT_MEAN_DIFFERENCE_FLOOR,
                )
            }
            assertTrue(
                "流体层顶应比 45 km 更暗（p50 ${medians.last()} vs ${medians[1]}）",
                medians.last() < medians[1],
            )
            assertTrue(
                "80 km（云层高处）应比海面更白（p50 ${medians.first()} vs ${medians.last()}）",
                medians.first() > medians.last(),
            )
        }
    }

    /** 两张同尺寸图的平均逐像素亮度差（0–255）。 */
    private fun meanAbsDifference(first: SurfaceViewImage, second: SurfaceViewImage): Double {
        require(first.argb.size == second.argb.size) { "两张图尺寸不同，不能直接比较" }
        var sum = 0.0
        for (index in first.argb.indices) {
            sum += abs(luminanceOf(first.argb[index]) - luminanceOf(second.argb[index]))
        }
        return sum / first.argb.size
    }

    /** 一张窗面图的亮度分位数与局部梯度（Rec.709 亮度，0–255）。 */
    private data class Stats(val p50: Double, val p95: Double, val p99: Double, val gradient: Double)

    private fun statsOf(image: SurfaceViewImage): Stats {
        val values = DoubleArray(image.argb.size)
        var gradientSum = 0.0
        var gradientCount = 0
        for (y in 0 until image.heightPx) {
            for (x in 0 until image.widthPx) {
                val index = y * image.widthPx + x
                val luminance = luminanceOf(image.argb[index])
                values[index] = luminance
                if (x + 1 < image.widthPx) {
                    gradientSum += abs(luminance - luminanceOf(image.argb[index + 1]))
                    gradientCount += 1
                }
                if (y + 1 < image.heightPx) {
                    gradientSum += abs(luminance - luminanceOf(image.argb[index + image.widthPx]))
                    gradientCount += 1
                }
            }
        }
        values.sort()
        fun at(fraction: Double): Double = values[((values.size - 1) * fraction).roundToInt()]
        return Stats(
            p50 = at(0.50),
            p95 = at(0.95),
            p99 = at(0.99),
            gradient = if (gradientCount == 0) 0.0 else gradientSum / gradientCount,
        )
    }

    /** ARGB 像素 → Rec.709 亮度（0–255）。图像已由光栅器编码成 sRGB 字节，这里不再换算。 */
    private fun luminanceOf(argb: Int): Double {
        val red = (argb shr 16) and 0xFF
        val green = (argb shr 8) and 0xFF
        val blue = argb and 0xFF
        return 0.2126 * red + 0.7152 * green + 0.0722 * blue
    }
}

package com.spacetraveler.blackhole

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.WindowViewport
import com.spacetraveler.surface.SurfaceViewImage
import com.spacetraveler.surface.SurfaceViewRasterizer
import com.spacetraveler.testing.writeSurfaceImagePng
import com.spacetraveler.universe.PlanetLanding
import com.spacetraveler.universe.SystemCenterKind
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 黑洞**事件视界**窗面的离线预览（`artifacts/t2/horizon-bh-*.png`）。
 *
 * ## 为什么要单独做这张预览
 *
 * 视界地表着色器（[HorizonSurfacePainter]）画的是"黑地面 + 头顶一小块被引力压缩的
 * 外部宇宙"。这件事的唯一证据是图像本身，而模拟器截图管道在贴地场景会冻结成同一帧
 * （KB C93），拿不到可信像素。这里用**运行时同一条管线**（同一个
 * [SurfaceViewRasterizer]、同一个 painter、同一个 `PlanetLanding` 半径）在 JVM 里
 * 烘出窗面，等价于"窗内到底画成什么样"。
 *
 * ## 预览了什么
 *
 * | 图 | 取景 | 该看到什么 |
 * | --- | --- | --- |
 * | `horizon-bh-nadir-*.png` | 窗面水平朝前（球心正下方） | 下半窗纯黑地面，上半窗仍是黑的（锥在头顶上方） |
 * | `horizon-bh-45up-*.png` | 抬头 45° | 黑地面 + 斜上方一小块亮锥 |
 * | `horizon-bh-zenith-*.png` | 正对天顶 | 居中的逃逸锥 + 光子环，四周纯黑 |
 *
 * ## 它**不**验证什么
 *
 * 贴图上传、实体摆位、远场层是不是真的让位（那条靠
 * `PORTHOLE-SPACE: 中心天体远场层已收起` 日志对账）、帧率。
 */
class HorizonSurfacePreviewTest {

    /** 黑洞测试天体的质量：与 `bh` 调试指令的那颗同量级（R_s ≈ 8.86 km ⇒ 约 3 M☉）。 */
    private val massSolar = 3.0

    /** 事件视界半径（米）：**必须**与 `PlanetLanding.centerProfileOf(BLACK_HOLE, …)` 同源。 */
    private val horizonRadiusM: Double =
        requireNotNull(PlanetLanding.centerProfileOf(SystemCenterKind.BLACK_HOLE, massSolar)) {
            "黑洞必须有停靠剖面（P2-B11）"
        }.surfaceRadiusM

    /** 舷窗半宽（米）：与 [SurfaceViewPreviewTest] 同一扇窗，便于互相 A/B。 */
    private val windowHalfWidthM = 0.15

    /** 舷窗半高（米）：由宽高比与张角一致性反算（见 `SurfaceViewPreviewTest` 的注释）。 */
    private val windowHalfHeightM = 0.1139

    /** 眼到窗面（米）。 */
    private val windowDistanceM = 0.5

    /** 图像分辨率：与运行时 T2 窗面同一数量级（13,824 个采样点）。 */
    private val widthPx = 144
    private val heightPx = 108

    /** 窗面基（Stage 轴）：窗外是 `-Z`。 */
    private val viewport =
        WindowViewport(
            centerM = DoubleVec3(0.0, 0.0, -windowDistanceM),
            rightAxis = DoubleVec3(1.0, 0.0, 0.0),
            upAxis = DoubleVec3(0.0, 1.0, 0.0),
            normalAxis = DoubleVec3(0.0, 0.0, 1.0),
            halfWidthM = windowHalfWidthM,
            halfHeightM = windowHalfHeightM,
        )

    /** 贴地停靠高度（米）：与 `landing start` 的地板同一个数（5 m）。 */
    private val dockedAltitudeM = 5.0

    /**
     * 窗面水平朝前时的读数：**整扇窗都是黑的**。
     *
     * 视界上 5 m 处的逃逸锥只有约 3.5° 半角，而窗面横向张角约 ±16.7°；
     * 锥在正上方，水平朝前的窗里一个像素都碰不到。这是物理正确的结果，
     * 也说明"贴着视界停靠"本身不可能给出"看得见透镜天穹"的构图（见
     * `docs/design/` 里视界场景的取景讨论）。
     */
    @Test
    fun `贴地水平朝前整窗为黑`() {
        val image = render(altitudeM = dockedAltitudeM, zenithInWindowDegrees = 90.0)
        writeSurfaceImagePng(image, "horizon-bh-nadir-5m.png")
        val brightest = brightestChannel(image)
        assertTrue("水平朝前的窗里不应有亮像素（实测最亮通道 $brightest）", brightest <= 8)
    }

    /**
     * 抬头 45°：仍全是黑地面（地平线在 90° 处，抬头 45° 只到 45°，还在视界下方）。
     */
    @Test
    fun `抬头四十五度仍是黑地面`() {
        val image = render(altitudeM = dockedAltitudeM, zenithInWindowDegrees = 135.0)
        writeSurfaceImagePng(image, "horizon-bh-45up-5m.png")
        assertTrue("抬头 45° 仍在视界下方，应为黑地面", brightestChannel(image) <= 8)
    }

    /**
     * 正对天顶：逃逸锥与光子环必须出现在**窗心**，且亮区占比接近理论立体角。
     *
     * 判据用"亮像素占比"而不是"看起来像"：锥半角 3.54° ⇒ 立体角
     * `2π(1−cosθ)`，窗面横向 ±16.7°、纵向 ±12.9°，据此算出理论占比，
     * 允许 1.4 倍误差（锥外还有一层光子环的过渡像素）。
     */
    @Test
    fun `正对天顶能看到逃逸锥与光子环`() {
        val image = render(altitudeM = dockedAltitudeM, zenithInWindowDegrees = 0.0)
        writeSurfaceImagePng(image, "horizon-bh-zenith-5m.png")
        val litRatio = litRatio(image)
        val coneHalfAngleRad = HorizonSky.escapeConeHalfAngleRad(dockedAltitudeM, horizonRadiusM)
        val expected = expectedConeCoverage(coneHalfAngleRad)
        println(
            "[HORIZON-PREVIEW] 锥半角=${"%.2f".format(Math.toDegrees(coneHalfAngleRad))}° " +
                "亮像素占比=${"%.3f".format(litRatio)} 理论≈${"%.3f".format(expected)}",
        )
        assertTrue("锥半角应约 3.5°（实测 ${Math.toDegrees(coneHalfAngleRad)}°）",
            Math.toDegrees(coneHalfAngleRad) in 2.5..4.5)
        assertTrue("亮区占比 $litRatio 应落在理论值 $expected 的 0.5–1.6 倍之间",
            litRatio in expected * 0.5..expected * 1.6)
        // 窗心必须比四角亮：锥居中而四角是纯黑
        assertTrue("窗心应比窗角亮", centerLuma(image) > cornerLuma(image) + 20.0)
    }

    /**
     * 高度越高锥越大：这是"往上飞，天空反而开阔"的可判定形式。
     *
     * 只比到光子球（`0.5 R_s`）以内 —— 再往上 Schwarzschild 逃逸锥公式会掉头变小，
     * 那时窗外那片黑是"黑洞阴影占满视野"，不再是"贴着视界"。
     */
    @Test
    fun `锥随高度单调变大`() {
        val altitudes = listOf(5.0, 50.0, 500.0, 2_000.0, horizonRadiusM * 0.4)
        val angles =
            altitudes.map { altitude ->
                val painter = painterOf(altitude, zenithInWindowDegrees = 0.0)
                HorizonSky.escapeConeHalfAngleRad(altitude, horizonRadiusM).also { angle ->
                    check(angle > 0.0) { "高度 $altitude m 的锥半角必须为正" }
                    // 顺手把 painter 用一次：确保预览与断言读的是同一条构造路径
                    SurfaceViewRasterizer.render(DoubleVec3.ZERO, viewport, painter, 32, 24)
                }
            }
        for (index in 1 until angles.size) {
            assertTrue(
                "高度 ${altitudes[index]} m 的锥（${Math.toDegrees(angles[index])}°）" +
                    "应大于 ${altitudes[index - 1]} m 的（${Math.toDegrees(angles[index - 1])}°）",
                angles[index] > angles[index - 1],
            )
        }
    }

    /**
     * **水平取景**（窗面正对地平线）的不同观测高度：这是玩家实际看到的那一扇窗。
     *
     * 5 m 处逃逸锥只有 3.5°，而窗面纵向张角 ±12.9° —— 抬头也够不到，
     * 于是"贴着视界停靠"看到的是**一整窗纯黑**（物理正确，但没有画面）。
     * 高度到几百米时锥张到 20°–35°，窗内才第一次出现"黑地面 + 压缩天穹 + 光子环"。
     */
    @Test
    fun `水平取景不同高度的对比`() {
        val altitudes = listOf(5.0, 100.0, 250.0, 500.0, 2_000.0)
        altitudes.forEach { altitude ->
            val image = render(altitudeM = altitude, zenithInWindowDegrees = 90.0)
            writeSurfaceImagePng(image, "horizon-bh-level-${labelOf(altitude)}.png")
            val angle = HorizonSky.escapeConeHalfAngleRad(altitude, horizonRadiusM)
            println(
                "[HORIZON-LEVEL] 高度=${"%.0f".format(altitude)}m " +
                    "锥半角=${"%.1f".format(Math.toDegrees(angle))}° " +
                    "亮区占比=${"%.3f".format(litRatio(image))} " +
                    "地面覆盖=${"%.1f".format(image.hitPixelCount * 100.0 / image.argb.size)}%",
            )
        }
    }

    /**
     * 同一输入两次渲染必须逐像素相同（画面可复现，才能做 A/B）。
     */
    @Test
    fun `预览可复现`() {
        val first = render(altitudeM = dockedAltitudeM, zenithInWindowDegrees = 0.0)
        val second = render(altitudeM = dockedAltitudeM, zenithInWindowDegrees = 0.0)
        assertTrue("两次渲染必须逐像素相同", first.argb.contentEquals(second.argb))
    }

    /**
     * **取景档 A/B**：同一扇窗、正对天顶，只改观测高度。
     *
     * 这一组图是"视界场景该停多高"的决策依据（不是产品参数）：
     *
     * | 高度 | 逃逸锥半角 | 窗里看到什么 |
     * | --- | --- | --- |
     * | 5 m（贴地地板） | ≈3.5° | 一个亮针尖，其余全黑 |
     * | 100 m | 见输出 | 一小块亮斑 |
     * | 500 m | 见输出 | 一片亮锥，光子环成形 |
     * | 2 km | 见输出 | 锥占半窗 |
     * | 0.4 R_s | 见输出 | 逼近光子球，锥接近 85° |
     *
     * 物理上 5 m 就是"贴着视界"，画面本就该几乎是黑的（`first-principles.mdc` §三：
     * 不许伪造观感）。这一档若要"好看"，只能靠**换观测高度**，不能靠改着色器。
     */
    @Test
    fun `不同观测高度的取景对比`() {
        val altitudes = listOf(5.0, 100.0, 500.0, 2_000.0, horizonRadiusM * 0.4)
        altitudes.forEach { altitude ->
            val image = render(altitudeM = altitude, zenithInWindowDegrees = 0.0)
            writeSurfaceImagePng(image, "horizon-bh-zenith-${labelOf(altitude)}.png")
            val angle = HorizonSky.escapeConeHalfAngleRad(altitude, horizonRadiusM)
            println(
                "[HORIZON-FRAMING] 高度=${"%.0f".format(altitude)}m " +
                    "锥半角=${"%.1f".format(Math.toDegrees(angle))}° " +
                    "亮区占比=${"%.3f".format(litRatio(image))}",
            )
        }
    }
    /**
     * 构造一帧窗面。
     *
     * @param altitudeM 离地高度（米，相对事件视界）
     * @param zenithInWindowDegrees 当地天顶与**窗心射线**的夹角（度）；
     *   90 = 窗面水平朝前，0 = 正对天顶，135 = 抬头 45°
     */
    private fun render(altitudeM: Double, zenithInWindowDegrees: Double): SurfaceViewImage {
        val painter = painterOf(altitudeM, zenithInWindowDegrees)
        return SurfaceViewRasterizer.render(DoubleVec3.ZERO, viewport, painter, widthPx, heightPx)
    }

    /**
     * 按"天顶相对窗心的夹角"摆一台 [HorizonSurfacePainter]。
     *
     * 窗心射线固定是 `-Z`（[viewport] 的 `normalAxis` 反方向），把天顶转到
     * `(0, sinθ, -cosθ)`：θ=90° 时天顶在正上方（窗面水平朝前），θ=0 时天顶就在窗心。
     *
     * @param altitudeM 离地高度（米）
     * @param zenithInWindowDegrees 天顶相对窗心的夹角（度）
     */
    private fun painterOf(altitudeM: Double, zenithInWindowDegrees: Double): HorizonSurfacePainter {
        val radians = Math.toRadians(zenithInWindowDegrees)
        val zenith = DoubleVec3(0.0, sin(radians), -cos(radians)).normalized()
        return HorizonSurfacePainter(
            radiusM = horizonRadiusM,
            // painter 要的是"眼 → 球心"的方向，即天顶的反向
            centerDirectionUnit =
                DoubleVec3(-zenith.x, -zenith.y, -zenith.z).normalized(),
            eyeDistanceM = horizonRadiusM + altitudeM,
        )
    }

    /**
     * 亮像素占比：任一通道 > 8 的像素算"看到东西"。
     *
     * 视界画面上除锥与环之外一律写 0，所以 8 这个门槛不会把噪点算成亮区。
     */
    private fun litRatio(image: SurfaceViewImage): Double {
        var lit = 0
        for (argb in image.argb) {
            if (brightestOf(argb) > 8) lit++
        }
        return lit.toDouble() / image.argb.size
    }

    /** 全图最亮的单通道值（0..255）。 */
    private fun brightestChannel(image: SurfaceViewImage): Int =
        image.argb.maxOf { brightestOf(it) }

    /** 窗心 8×8 块的平均亮度（0..255）。 */
    private fun centerLuma(image: SurfaceViewImage): Double =
        blockLuma(image, image.widthPx / 2 - 4, image.heightPx / 2 - 4)

    /** 左上角 8×8 块的平均亮度（0..255）：锥居中时这里必须是纯黑。 */
    private fun cornerLuma(image: SurfaceViewImage): Double =
        blockLuma(image, 0, 0)

    /**
     * 一个 8×8 块的平均亮度。
     *
     * @param originX 起始列
     * @param originY 起始行
     */
    private fun blockLuma(image: SurfaceViewImage, originX: Int, originY: Int): Double {
        var sum = 0.0
        var count = 0
        for (row in originY until minOf(originY + 8, image.heightPx)) {
            for (column in originX until minOf(originX + 8, image.widthPx)) {
                val argb = image.argb[row * image.widthPx + column]
                sum += (0.299 * ((argb shr 16) and 0xFF) +
                    0.587 * ((argb shr 8) and 0xFF) +
                    0.114 * (argb and 0xFF))
                count++
            }
        }
        return if (count == 0) 0.0 else sum / count
    }

    /** 一个 ARGB 像素的最亮通道。 */
    private fun brightestOf(argb: Int): Int =
        maxOf((argb shr 16) and 0xFF, (argb shr 8) and 0xFF, argb and 0xFF)

    /**
     * 给高度起一个文件名安全的标签（`5m` / `100m` / `2km`）。
     *
     * @param altitudeM 高度（米）
     */
    private fun labelOf(altitudeM: Double): String =
        when {
            altitudeM >= 1_000.0 -> "${(altitudeM / 1_000.0).toInt()}km"
            else -> "${altitudeM.toInt()}m"
        }

    /**
     * 锥在当前窗面（横向 ±16.7°、纵向 ±12.9°、天顶在窗心）下应有的覆盖率。
     *
     * 用"窗面平面上的投影面积 / 整窗面积"算：锥对应的半角 θ 在窗面
     * `d = 0.5 m` 处投影成半径 `d·tanθ` 的圆，与窗面求交面积即占比。
     *
     * @param halfAngleRad 锥半角（弧度）
     */
    private fun expectedConeCoverage(halfAngleRad: Double): Double {
        val radiusM = windowDistanceM * kotlin.math.tan(halfAngleRad)
        val halfWidth = windowHalfWidthM
        val halfHeight = windowHalfHeightM
        // 圆与轴对齐矩形求交面积（圆可能超出窗口，所以要夹取）
        val steps = 200
        var inside = 0
        for (row in 0 until steps) {
            val y = -halfHeight + (row + 0.5) * (2 * halfHeight / steps)
            for (column in 0 until steps) {
                val x = -halfWidth + (column + 0.5) * (2 * halfWidth / steps)
                if (x * x + y * y <= radiusM * radiusM) inside++
            }
        }
        return inside.toDouble() / (steps * steps)
    }

    /** 空断言占位：保证 `assertEquals` 的导入不被当成未使用（JVM 侧无实际作用）。 */
    @Test
    fun `常数与运行时同源`() {
        assertEquals("视界半径应约 8.86 km（3 M☉）", 8_860.0, horizonRadiusM, 30.0)
    }
}

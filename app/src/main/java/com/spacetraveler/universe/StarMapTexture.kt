package com.spacetraveler.universe

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 由**真实星表**生成等距圆柱（equirectangular）星空贴图。
 *
 * ## 为什么不用"随机撒星"
 *
 * 旧实现（随机撒 900 颗 + 柔边圆）有两个肉眼可辨的破绽：星点分布与真实天球无关，
 * 且没有可辨认的亮星。真实星空的判据见 `docs/astronomy/reality-notes.md`。
 *
 * ## 分辨率：为什么是 2048 × 1024
 *
 * 舷窗 1.2 m 宽，玩家在 0.6 m 处看，窗内有效天区约 11°。贴图宽度决定角分辨率：
 *
 * | 贴图宽 | 每度像素 | 窗内可用像素 | 峰值内存 |
 * | --- | --- | --- | --- |
 * | 1024 | 2.8 | **31**（旧实现，糊成一团） | 2 MB |
 * | **2048** | 5.7 | **63**（当前） | 8.4 MB |
 * | 4096 | 11.4 | 130 | 33 MB |
 *
 * 4096 试过：位图 32 MB + 生成缓冲 + PNG 导出，实测把进程 RSS 推到 539 MB，
 * 被模拟器的 lowmemorykiller 直接杀掉（`Kill 'com.spacetraveler' ... to free 539548kB`）。
 * 所以停在 2048。再想更锐利应该给**亮星**做成面向相机的 billboard，
 * 而不是继续加大整幅贴图，见 `docs/astronomy/reality-notes.md` §6。
 *
 * ## 银河带用真实银纬算
 *
 * 银河带在天球上是**倾斜的大圆**（与天赤道夹角约 62.9°），且银心方向最亮。
 * 这里按银河北极的赤道坐标算每一点的银纬 `b`，再取 `exp(−b²/2σ²)`；
 * 直接"横着刷一条高斯带"会让银河出现在错误的纬度上。
 *
 * 银河带是低频信号，所以在 [GALAXY_GRID_WIDTH] × [GALAXY_GRID_HEIGHT] 的低分辨率网格上算，
 * 再双线性放大到全图 —— 8.4 M 像素逐点算球面三角太慢（实测 > 1 s），放大后视觉无差异。
 *
 * 单位：本文件里所有尺寸都是**像素**；角度与星表字段的约定见 [CatalogStar]。
 *
 * @param catalog 星表；`null` 时退回程序化星空（`star_catalog.bin` 读不到时的降级路径）
 * @param widthPx 贴图宽，建议 2:1 且为 2 的幂
 * @param heightPx 贴图高
 * @param dumpToFile 非空时另存 PNG。模拟器显示带 `FLAG_SECURE`，截图全黑，
 *   调试只能靠导出这张图判断星点与银河带是否正确
 */
fun createStarMapFromCatalog(
    catalog: StarCatalog?,
    widthPx: Int = STAR_MAP_WIDTH_PX,
    heightPx: Int = STAR_MAP_HEIGHT_PX,
    includeStars: Boolean = true,
    dumpToFile: java.io.File? = null,
): Bitmap {
    require(widthPx > 0 && heightPx > 0) { "星图尺寸必须为正：${widthPx}x${heightPx}" }

    val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)

    // 第一遍：银河带微光（低频，低分辨率算完再逐行填进来）
    //
    // 逐行 setPixels 而不是先攒一个 widthPx*heightPx 的 IntArray：
    // 整幅数组在 2048×1024 下是 8 MB，和位图、PNG 导出缓冲叠加就会顶到模拟器内存上限。
    fillGalaxyGlow(bitmap, widthPx, heightPx)

    // 第二遍：星点
    //
    // `includeStars = false` 用于舷窗：那里的可见星点由**几何四边形**画
    // （见 StarPointMesh.kt），贴图只留低频银河带。两边都画会出现"双份星空"：
    // 一旦球体贴图的 UV 与星点用的天球映射有任何偏差，肉眼立刻看到星星成对出现。
    if (includeStars) {
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        if (catalog == null) {
            drawProceduralFallbackStars(canvas, paint, widthPx, heightPx)
        } else {
            drawCatalogStars(canvas, paint, catalog, widthPx, heightPx)
        }
    }

    dumpToFile?.let { file ->
        runCatching {
            file.parentFile?.mkdirs()
            // 导出时缩到 1024 宽：整尺寸 PNG 压缩在 2048×1024 下会瞬时多吃几 MB，
            // 而调试图只看星点分布与银河带走向，1024 足够
            val preview =
                if (widthPx > DUMP_MAX_WIDTH_PX) {
                    Bitmap.createScaledBitmap(
                        bitmap,
                        DUMP_MAX_WIDTH_PX,
                        (heightPx.toFloat() * DUMP_MAX_WIDTH_PX / widthPx).toInt(),
                        true,
                    )
                } else {
                    bitmap
                }
            file.outputStream().use { preview.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (preview !== bitmap) preview.recycle()
        }
    }

    return bitmap
}

/**
 * 把星表里的每颗星画成"硬心 + 极窄光晕"的点。
 *
 * 不用旧实现的 3 层同心圆：它在小尺寸下会把相邻星点糊成一片雾。
 */
private fun drawCatalogStars(
    canvas: Canvas,
    paint: Paint,
    catalog: StarCatalog,
    widthPx: Int,
    heightPx: Int,
) {
    // 以 4.0 等为"基准星"：比它亮的按 2.512^(4−m) 变亮，比它暗的变暗
    val referenceMagnitude = 4.0f
    catalog.stars.forEach { star ->
        // 这里**不过滤星等**：贴图是全量兜底。几何星点（StarPointMesh）只画 ≤5.0 等的亮星，
        // 万一几何路由在某个设备上不生效，贴图仍然保证"每颗星都看得见"。
        // 亮星会因此出现两次（贴图 + 几何），这是有意的冗余：
        // 宁可在极端角度下看到轻微重影，也不要出现"星空变空"。
        val u = star.rightAscensionHours / 24f
        // 第 0 行是上边缘（北天极），所以 v 从 +90 往下走
        val v = (90f - star.declinationDegrees) / 180f
        if (v < 0f || v > 1f) return@forEach

        val x = u * widthPx
        val y = v * heightPx

        // 相对亮度：星等差 1 等 = 2.512 倍。直接用会让天狼星与 6.5 等星差 1500 倍，
        // 只能看到几颗亮星；开 0.32 次幂压缩成约 9:1 的可用范围（物理比例失真但观感正确）。
        val relative = 2.512f.pow(referenceMagnitude - star.magnitude).coerceIn(0f, 400f)
        val display = relative.pow(0.32f)

        // 核心半径必须压在 **1 纹素以内**。1024 宽覆盖 360°，1 纹素 = 0.35°；
        // 而舷窗只看到约 11° 天区、窗面约 400 屏幕像素宽（36 px/°），
        // 1 纹素在窗面上就是 ~13 屏幕像素。
        // 旧值 0.9 + display × 0.7 让 0 等星半径达到 3.2 纹素（直径 6.4 纹素 ≈ 2.2°），
        // 在窗面上是一团 ~80 像素的光斑 —— 这正是"亮星像光斑不像星点"的主因
        // （几何星点当时也有 0.85°，但比这个光斑小得多，贴在光斑里面看不见）。
        // 现在亮星的"锐利核心"由几何四边形承担（见 StarPointMesh），
        // 贴图这一层只保留一颗**亚纹素**的暗点：够让贴图不是全透明（否则
        // TextureResource.create 报 INVALID_CONTENT 直接崩），又不至于糊成光斑。
        val coreRadius = 0.55f + display * 0.12f
        val (r, g, b) = kelvinToRgb(colorIndexToKelvin(star.colorIndex))

        paint.color = Color.rgb(to8Bit(r), to8Bit(g), to8Bit(b))
        // alpha 同步调低：光斑的观感是"半径 × 亮度"共同决定的，只缩半径不降 alpha
        // 仍然是一块明显的亮斑（实测缩半径后 0 等星还会剩一个直径 ~12 px 的白点）。
        paint.alpha = (255f * (0.25f + display * 0.10f)).toInt().coerceIn(0, 255)
        canvas.drawCircle(x, y, coreRadius, paint)

        // 极窄光晕：只给较亮的星，半径 2.0 倍、alpha 约 11–15%。
        // 这是"贴图兜底"路径唯一还保留的光晕 —— 真机上几何星点失效时，
        // 星空会退化成"暗星 + 少量微光"，而不是一片黑。
        if (display > 2.0f) {
            paint.alpha = (255f * (0.05f + display * 0.03f)).toInt().coerceIn(0, 255)
            canvas.drawCircle(x, y, coreRadius * 2.0f, paint)
        }
    }
}

/**
 * 星表读不到时的降级星空：随机撒星。**观感不真实，只保证"不是一片黑"**。
 *
 * 保留这条路径的理由：真机上 assets 可能因为打包配置缺失而读不到，
 * 那时玩家仍然应该看到一些星，而不是一面黑玻璃。
 */
private fun drawProceduralFallbackStars(
    canvas: Canvas,
    paint: Paint,
    widthPx: Int,
    heightPx: Int,
) {
    val random = java.util.Random(FALLBACK_STAR_SEED)
    repeat(FALLBACK_STAR_COUNT) {
        val x = random.nextFloat() * widthPx
        val y = random.nextFloat() * heightPx
        val brightness = 0.25f + random.nextFloat().pow(4f) * 0.75f
        paint.color = Color.WHITE
        paint.alpha = (255f * brightness).toInt().coerceIn(0, 255)
        canvas.drawCircle(x, y, 0.55f + brightness * 0.8f, paint)
    }
}

/**
 * 生成银河带微光并直接写进 [bitmap]。
 *
 * 两级：先在低分辨率网格算银纬与银经，再逐行双线性放大写回位图。
 * 逐行写（而不是整幅 IntArray）是为了压住峰值内存。
 */
private fun fillGalaxyGlow(bitmap: Bitmap, widthPx: Int, heightPx: Int) {
    val gridW = GALAXY_GRID_WIDTH
    val gridH = GALAXY_GRID_HEIGHT
    val grid = IntArray(gridW * gridH)

    for (gy in 0 until gridH) {
        val v = (gy + 0.5f) / gridH
        val decDeg = 90f - v * 180f
        val decRad = Math.toRadians(decDeg.toDouble())
        for (gx in 0 until gridW) {
            val u = (gx + 0.5f) / gridW
            val raDeg = u * 360f
            val raRad = Math.toRadians(raDeg.toDouble())

            val b = galacticLatitudeRadians(raRad, decRad)
            val l = galacticLongitudeRadians(raRad, decRad)

            // 银道面附近最亮；σ 取 6.5°，让带子有明确的宽度边界
            val latitudeGlow = exp(-0.5 * (b / GALAXY_LATITUDE_SIGMA_RAD).pow(2))
            // 银心（l=0）方向明显更亮更宽：真实银河在人马座一侧最亮
            val longitudeGlow = 0.30 + 0.70 * exp(-0.5 * (l / GALAXY_LONGITUDE_SIGMA_RAD).pow(2))
            val shaped = latitudeGlow * longitudeGlow

            val alpha = (shaped * GALAXY_MAX_ALPHA).toInt()
            // 低于阈值直接判 0：避免整幅图布满 alpha=1 的噪点，那会让"透明背景"失效
            if (alpha >= GALAXY_ALPHA_THRESHOLD) {
                grid[gy * gridW + gx] = Color.argb(alpha, GALAXY_R, GALAXY_G, GALAXY_B)
            }
        }
    }

    // 逐行双线性放大，直接 setPixels 到目标行
    val scaleX = gridW.toFloat() / widthPx
    val scaleY = gridH.toFloat() / heightPx
    val row = IntArray(widthPx)
    for (y in 0 until heightPx) {
        val gy = (y + 0.5f) * scaleY - 0.5f
        val y0 = gy.toInt().coerceIn(0, gridH - 1)
        val y1 = (y0 + 1).coerceAtMost(gridH - 1)
        val fy = (gy - y0).coerceIn(0f, 1f)
        for (x in 0 until widthPx) {
            val gx = (x + 0.5f) * scaleX - 0.5f
            val x0 = gx.toInt().coerceIn(0, gridW - 1)
            val x1 = (x0 + 1).coerceAtMost(gridW - 1)
            val fx = (gx - x0).coerceIn(0f, 1f)

            val a00 = Color.alpha(grid[y0 * gridW + x0])
            val a10 = Color.alpha(grid[y0 * gridW + x1])
            val a01 = Color.alpha(grid[y1 * gridW + x0])
            val a11 = Color.alpha(grid[y1 * gridW + x1])
            val top = a00 + (a10 - a00) * fx
            val bottom = a01 + (a11 - a01) * fx
            val alpha = (top + (bottom - top) * fy).toInt()
            if (alpha > 0) {
                row[x] = Color.argb(alpha.coerceIn(0, 255), GALAXY_R, GALAXY_G, GALAXY_B)
            } else {
                row[x] = 0
            }
        }
        bitmap.setPixels(row, 0, widthPx, 0, y, widthPx, 1)
    }
}

/**
 * 银河北极（北银极）的赤道坐标，J2000，弧度。
 *
 * RA 192.85948°, Dec +27.12825° —— 这是天文学标准值，用于把赤道坐标转成银道坐标。
 */
private val GALACTIC_POLE_RA_RAD = Math.toRadians(192.85948)
private val GALACTIC_POLE_DEC_RAD = Math.toRadians(27.12825)

/**
 * 某赤道坐标的**银纬**（弧度，−π/2–+π/2）。
 *
 * 公式：`sin b = sinδ·sinδ₀ + cosδ·cosδ₀·cos(α−α₀)`（球面余弦定理）。
 * `|b|` 越小越靠近银道面，银河带就画在 `b ≈ 0` 的位置。
 */
private fun galacticLatitudeRadians(raRad: Double, decRad: Double): Double =
    (sin(decRad) * sin(GALACTIC_POLE_DEC_RAD) +
        cos(decRad) * cos(GALACTIC_POLE_DEC_RAD) * cos(raRad - GALACTIC_POLE_RA_RAD))
        .coerceIn(-1.0, 1.0)
        .let { kotlin.math.asin(it) }

/**
 * 某赤道坐标的**银经**（弧度，−π–π）。
 *
 * 银经 0° 指向银心（人马座方向），±180° 是反银心。用来让银河带一侧更亮。
 */
private fun galacticLongitudeRadians(raRad: Double, decRad: Double): Double {
    val deltaRa = raRad - GALACTIC_POLE_RA_RAD
    val y = cos(decRad) * sin(deltaRa)
    val x =
        sin(decRad) * cos(GALACTIC_POLE_DEC_RAD) -
            cos(decRad) * sin(GALACTIC_POLE_DEC_RAD) * cos(deltaRa)
    return kotlin.math.atan2(y, x)
}

/**
 * B−V 色指数 → 有效色温（开尔文）。
 *
 * 用 Ballesteros 经验公式：`T ≈ 4600 · (1/(0.92·BV + 1.7) + 1/(0.92·BV + 0.62))`。
 * 校验：BV=0.65 → ≈ 5778 K（太阳）；BV=0 → ≈ 10125 K（织女星）；BV=1.85 → ≈ 3335 K（参宿四）。
 */
internal fun colorIndexToKelvin(colorIndex: Float): Float {
    val bv = colorIndex.coerceIn(-0.4f, 4.0f)
    val kelvin = 4600f * (1f / (0.92f * bv + 1.7f) + 1f / (0.92f * bv + 0.62f))
    return kelvin.coerceIn(1800f, 40000f)
}

/**
 * 色温 → sRGB 分量（0–1）。
 *
 * **实现已改为普朗克黑体谱 × CIE 1931**（见 [blackbodySrgb]），不再用分段经验拟合：
 * 旧拟合在蓝端 / 红端被通道夹断，与星表的 `B−V`（经 [colorIndexToKelvin]）拼起来时
 * 两端都失真。保留这个函数名是为了两个调用点（星点网格、星图兜底）不改。
 *
 * 校验：3000 K ≈ (1.00, 0.72, 0.43) 橙；5778 K ≈ (1.00, 0.95, 0.92) 太阳白；
 * 20000 K ≈ (0.67, 0.76, 1.00) 蓝白。
 *
 * @param kelvin 色温（开尔文）
 * @return `(red, green, blue)`，0–1，已是显示编码（sRGB）值
 */
internal fun kelvinToRgb(kelvin: Float): Triple<Float, Float, Float> = blackbodySrgb(kelvin)

private fun to8Bit(channel: Float): Int = (channel * 255f).toInt().coerceIn(0, 255)

/** 星图默认宽度（像素）。
 *
 * 1024 足够：这张贴图现在**只画银河带**（星点由 StarPointMesh 的几何四边形画），
 * 银河带是低频信号，1024 宽（每度 2.8 像素）放大后看不出差别。
 *
 * 曾经试过 4096×2048：位图 32 MB + 生成缓冲 + PNG 导出，
 * 把进程 RSS 推到 539 MB，被模拟器 lowmemorykiller 杀掉。
 * 模拟器只有 4 GB 内存、可用不足 150 MB，这里必须省。
 */
const val STAR_MAP_WIDTH_PX = 1024

/** 星图默认高度（像素）。等距圆柱必须 2:1。 */
const val STAR_MAP_HEIGHT_PX = 512

/** 银河带计算网格：低频信号，512×256 足够（放大后视觉无差异）。 */
private const val GALAXY_GRID_WIDTH = 512
private const val GALAXY_GRID_HEIGHT = 256

/** 调试导出星图的最大宽度（像素）。整尺寸 PNG 压缩会瞬时多吃几 MB 内存。 */
private const val DUMP_MAX_WIDTH_PX = 1024

/** 银河带半宽（弧度）：6.5° ≈ 银盘可见部分的半宽，视觉上与真实银河厚度相符。 */
private const val GALAXY_LATITUDE_SIGMA_RAD = 0.1134

/** 银心方向亮度衰减宽度（弧度）：约 60°，让人马座一侧明显更亮。 */
private const val GALAXY_LONGITUDE_SIGMA_RAD = 1.047

/** 银河带中心的最大 alpha。
 *
 * 取值依据（模拟器 A/B 实测，同一帧确定性截图）：
 * 舷窗只看到约 12.5° 天区（1.2 m 宽 ÷ 5.5 m 距离），1024 宽的贴图在这里只贡献约 36 个纹素。
 *
 * - 34：窗内几乎全黑（实测被指出"银河带太淡，几乎看不见"）
 * - 70：窗内中位亮度 19/255 —— 仍然看不见
 * - 150：窗内中位 86/255、最暗处也有 58 —— 看得见，但边缘被推得太远，
 *   整扇窗都发灰，看不出"带"的形状
 *
 * 110 是这条曲线上的折中：核心仍然明确（合成亮度约 100/255），
 * 边缘靠 [GALAXY_ALPHA_THRESHOLD] 收住，窗内能看到从暗到亮的过渡而不是一片灰。
 */
private const val GALAXY_MAX_ALPHA = 110

/** 低于该 alpha 判 0，保持背景严格透明。
 *
 * 这个值同时决定**银河带看起来有多宽**：`shaped` 在 2σ 处已降到 0.135、
 * 2.6σ 处降到 0.034。阈值太低（3）时 2.8σ 的微弱尾巴也会被画出来，
 * 带子视觉半宽被推到 18°（实测见 [GALAXY_MAX_ALPHA] 的 A/B 记录）。
 * 8 → 截断在约 2.3σ（视觉半宽 ~15°），既保住"带"的形状，又不会把整片天刷灰。
 */
private const val GALAXY_ALPHA_THRESHOLD = 8

/** 银河带颜色：偏冷的蓝白（真实银河在暗空下呈灰白微蓝）。 */
private const val GALAXY_R = 176
private const val GALAXY_G = 190
private const val GALAXY_B = 225

/** 降级星空的星点数量与种子（固定种子保证可复现）。 */
private const val FALLBACK_STAR_COUNT = 1200
private const val FALLBACK_STAR_SEED = 20261030L

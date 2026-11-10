package com.spacetraveler.predev.celestial

import com.spacetraveler.predev.celestial.planet.PlanetAppearance
import com.spacetraveler.predev.celestial.planet.PlanetPreset
import com.spacetraveler.predev.celestial.planet.PlanetRenderer
import com.spacetraveler.predev.celestial.render.ImageBuffer
import com.spacetraveler.predev.celestial.render.RenderMetrics
import com.spacetraveler.predev.celestial.render.warnings
import com.spacetraveler.predev.celestial.surface.SurfaceHeightField
import com.spacetraveler.predev.celestial.surface.SurfaceParameters
import com.spacetraveler.predev.celestial.surface.SurfaceWorldRenderer
import com.spacetraveler.predev.celestial.system.AU_KM
import com.spacetraveler.predev.celestial.system.SolarDisplayStyle
import com.spacetraveler.predev.celestial.system.SolarSystemCatalog
import com.spacetraveler.predev.celestial.system.SolarSystemScene
import com.spacetraveler.predev.celestial.system.SolarSystemSceneFactory
import com.spacetraveler.predev.celestial.system.SystemRenderer
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlin.math.abs
import kotlin.system.exitProcess

/**
 * 太阳系全景 demo 的默认时刻：距 J2000.0 10 000 日（约 2027-05）。
 *
 * 选这个值只是因为内行星与外行星在黄经上分散、取景好看；它**不是"今天"**，
 * 渲染器也从不读系统时钟。要真实日期就显式给 `--epoch-days`。
 */
private const val DEFAULT_SYSTEM_EPOCH_DAYS = 10_000.0

/**
 * 命令入口。
 *
 * 所有产物都写到本子项目的 `out/`（PNG + `metrics-*.md`），可直接重跑重建。
 */
fun main(args: Array<String>) {
    if (args.isEmpty()) {
        printUsage()
        return
    }
    val exitCode = runCatching { dispatch(args) }.getOrElse { error ->
        System.err.println("失败：${error.message}")
        if (System.getenv("PRE_DEV_DEBUG") == "1") error.printStackTrace()
        1
    }
    if (exitCode != 0) exitProcess(exitCode)
}

/** 分发子命令。 */
private fun dispatch(args: Array<String>): Int {
    return when (args.first().lowercase()) {
        "render" -> render(args.drop(1))
        "sweep" -> sweep(args.drop(1))
        "-h", "--help", "help" -> {
            printUsage()
            0
        }
        else -> {
            System.err.println("未知子命令：${args.first()}")
            printUsage()
            2
        }
    }
}

/** 打印用法。 */
private fun printUsage() {
    println(
        """
        用法（在父项目根执行）：
          .\gradlew.bat -p pre_dev_celestial_lab run --args="render planet  --size 1024 --seed 7 --preset earthlike"
          .\gradlew.bat -p pre_dev_celestial_lab run --args="render surface --size 1024 --seed 7 --view horizon"
          .\gradlew.bat -p pre_dev_celestial_lab run --args="render system  --size 1024 --seed 7 --view orrery"
          .\gradlew.bat -p pre_dev_celestial_lab run --args="render system  --size 1024 --seed 7 --view detail --body saturn"
          .\gradlew.bat -p pre_dev_celestial_lab run --args="sweep --count 8 --size 512 --preset earthlike"

        参数：
          --size N      输出边长，像素（默认 1024）
          --seed S      种子，Long（默认 7）
          --preset P    earthlike | desert | gas-giant | ice（默认 earthlike）
          --ss N        每轴超采样数（默认 2 = 4 采样；地平线默认 1）
          --view V      map | horizon（surface）· orrery | detail（system）
          --grid N      地表预烘网格边长（默认 768；调小更快）
          --count N     sweep 的种子个数（默认 8）
          --epoch-days D  距 J2000.0 的天数（system 用；默认 10000 ≈ 2027-05，不从系统时钟取）
          --body B      detail 视图的天体 id（默认 saturn）
          --azimuth A   全景相机方位角（度，默认 18）
          --elevation E 全景相机仰角（度，默认 26）
          --distance D  全景相机到太阳的显示距离（默认 90）
          --distance-radii R  detail 相机距离（天体半径倍数，默认 5.2）
          --fov F       垂直视场角（度；全景默认 40，detail 默认 34）
          --no-dwarf    不画冥王星
        """.trimIndent(),
    )
}

/** `render planet|surface|system`。 */
private fun render(arguments: List<String>): Int {
    val kind = arguments.firstOrNull()?.lowercase()
        ?: run {
            System.err.println("render 需要 planet、surface 或 system")
            return 2
        }
    val options = parseOptions(arguments.drop(1))
    val size = options.int("--size") ?: 1024
    val seed = options.long("--seed") ?: 7L
    val supersample = options.int("--ss") ?: if (kind == "surface" && options.string("--view") == "horizon") 1 else 2

    return when (kind) {
        "planet" -> {
            val preset = PlanetPreset.parse(options.string("--preset") ?: "earthlike")
            val appearance = PlanetAppearance.of(preset, seed)
            val buffer = PlanetRenderer.render(appearance, size, supersample)
            val baseName = "planet-${preset.commandName}-seed$seed-$size"
            writeImageAndMetrics(buffer, baseName, "render planet --preset ${preset.commandName} --seed $seed --size $size --ss $supersample")
            println("天体：preset=${preset.commandName} seed=$seed size=$size ss=$supersample")
            0
        }

        "surface" -> {
            val view = (options.string("--view") ?: "map").lowercase()
            val grid = options.int("--grid") ?: 768
            val seaLevel = options.string("--sea")?.toDoubleOrNull()
            val baseParameters = SurfaceParameters(seed = seed)
            val parameters =
                if (seaLevel == null) baseParameters else baseParameters.copy(seaLevelNormalized = requireNotNull(seaLevel))
            val field = SurfaceHeightField(parameters, grid)
            val buffer = when (view) {
                "map" -> SurfaceWorldRenderer.renderMap(field, size, supersample)
                "horizon" -> SurfaceWorldRenderer.renderHorizon(field, size, supersample)
                else -> {
                    System.err.println("未知 view：$view（可用 map | horizon）")
                    return 2
                }
            }
            val baseName = "surface-$view-seed$seed-$size"
            writeImageAndMetrics(
                buffer,
                baseName,
                "render surface --view $view --seed $seed --size $size --ss $supersample --grid $grid",
                extraLines = listOf(
                    "平均高程（归一化）：%.3f".format(field.meanHeight()),
                    "海平面（归一化）：%.3f".format(parameters.seaLevelNormalized),
                    "陆地占比：%.1f%%（目标 35–45%%）".format(field.landFraction() * 100.0),
                ),
            )
            println(
                "地表：view=$view seed=$seed size=$size ss=$supersample grid=$grid 平均高程=%.3f 陆地占比=%.1f%%".format(
                    field.meanHeight(),
                    field.landFraction() * 100.0,
                ),
            )
            if (view == "horizon") {
                val viewpoint = SurfaceWorldRenderer.chooseLandViewpoint(field)
                val seaMeters = parameters.seaLevelNormalized * SurfaceParameters.MAX_RELIEF_METERS
                println(
                    "  视点=(%.3f, %.3f) · 地面高程=%.1f m · 海平面=%.1f m · %s".format(
                        viewpoint.u,
                        viewpoint.v,
                        viewpoint.groundMeters,
                        seaMeters,
                        if (viewpoint.groundMeters < seaMeters) "视点在水下（未找到陆地视点，需调 seed / 海平面）" else "视点在陆地上",
                    ),
                )
            }
            0
        }

        "system" -> renderSystem(options, size, seed, supersample)

        else -> {
            System.err.println("未知 render 目标：$kind")
            2
        }
    }
}

/**
 * `render system`：太阳系全景 / 单颗行星近距特写。
 *
 * `--epoch-days` 是**显式场景参数**（距 J2000.0 的天数），不是系统时钟：
 * 同 seed + 同 epoch 必须给出同一张图，否则 A/B 对比不成立。
 */
private fun renderSystem(options: Options, size: Int, seed: Long, supersample: Int): Int {
    val view = (options.string("--view") ?: "orrery").lowercase()
    val epochDays = options.double("--epoch-days") ?: DEFAULT_SYSTEM_EPOCH_DAYS
    val includeDwarfPlanets = options.string("--no-dwarf") == null
    val bodyId = (options.string("--body") ?: "saturn").lowercase()
    val detailDistanceInRadii =
        options.double("--distance-radii") ?: SolarSystemSceneFactory.DETAIL_DISTANCE_IN_RADII
    val system = SolarSystemCatalog.of(seed, includeDwarfPlanets)
    val style = SolarDisplayStyle()
    val scene: SolarSystemScene =
        when (view) {
            "orrery" -> {
                val azimuth = options.double("--azimuth") ?: SolarSystemSceneFactory.DEFAULT_AZIMUTH_DEGREES
                val elevation = options.double("--elevation") ?: SolarSystemSceneFactory.DEFAULT_ELEVATION_DEGREES
                val distance = options.double("--distance") ?: SolarSystemSceneFactory.DEFAULT_DISTANCE
                val fov = options.double("--fov") ?: SolarSystemSceneFactory.DEFAULT_FOV_DEGREES
                SolarSystemSceneFactory.orrery(
                    system = system,
                    epochDays = epochDays,
                    seed = seed,
                    style = style,
                    azimuthDegrees = azimuth,
                    elevationDegrees = elevation,
                    distance = distance,
                    fovDegrees = fov,
                )
            }

            "detail" -> {
                val fov = options.double("--fov") ?: 34.0
                SolarSystemSceneFactory.detail(
                    system = system,
                    bodyId = bodyId,
                    epochDays = epochDays,
                    seed = seed,
                    distanceInRadii = detailDistanceInRadii,
                    fovDegrees = fov,
                )
            }

            else -> {
                System.err.println("未知 system view：$view（可用 orrery | detail）")
                return 2
            }
        }

    val buffer = SystemRenderer.render(scene, size, supersample)
    val baseName =
        if (view == "detail") {
            "system-detail-$bodyId-seed$seed-$size"
        } else {
            "system-orrery-seed$seed-$size"
        }
    val centuries = epochDays / 36_525.0
    val extraLines =
        buildList {
            add("视图：$view")
            add("时刻：距 J2000.0 %.2f 日（T = %.4f 儒略世纪）".format(epochDays, centuries))
            add("行星数：${scene.planets.size}")
            if (view == "detail") {
                val body = scene.planets.first()
                add(
                    "显示：真实半径 %.0f km；相机距 %.2f 个半径".format(
                        body.body.radiusKm,
                        scene.camera.position.length() / body.radius,
                    ),
                )
            } else {
                add(
                    "显示变换：径向 log 压缩（内尺度 %.2f AU / 参考 %.1f AU / 显示半径 %.1f）；行星半径指数 %.2f".format(
                        style.innerScaleAu,
                        style.referenceAu,
                        style.referenceDisplayRadius,
                        style.planetRadiusExponent,
                    ),
                )
            }
            add("小天体点：${scene.belts.sumOf { it.points.size }}")
            if (abs(centuries) > 2.5) {
                add("⚠ 超出 JPL Table 1 的 1800–2050 有效期，轨道位置仅供示意")
            }
        }
    val reproducedCommand =
        buildString {
            append("render system --view $view --epoch-days $epochDays --seed $seed --size $size --ss $supersample")
            if (view == "detail") {
                append(" --body $bodyId --distance-radii $detailDistanceInRadii")
                append(" --fov ${options.double("--fov") ?: 34.0}")
            }
            if (view == "orrery") {
                val azimuth = options.double("--azimuth") ?: SolarSystemSceneFactory.DEFAULT_AZIMUTH_DEGREES
                val elevation = options.double("--elevation") ?: SolarSystemSceneFactory.DEFAULT_ELEVATION_DEGREES
                val distance = options.double("--distance") ?: SolarSystemSceneFactory.DEFAULT_DISTANCE
                val fov = options.double("--fov") ?: SolarSystemSceneFactory.DEFAULT_FOV_DEGREES
                append(" --azimuth $azimuth --elevation $elevation --distance $distance --fov $fov")
            }
            if (!includeDwarfPlanets) append(" --no-dwarf")
        }
    writeImageAndMetrics(
        buffer,
        baseName,
        reproducedCommand,
        extraLines,
    )
    println("太阳系：view=$view seed=$seed size=$size ss=$supersample epochDays=$epochDays")
    scene.planets.forEach { planet ->
        val radiusAu = planet.heliocentricAu.length()
        val longitudeDeg = Math.toDegrees(kotlin.math.atan2(planet.heliocentricAu.y, planet.heliocentricAu.x))
            .let { if (it < 0.0) it + 360.0 else it }
        val radiusText =
            if (view == "detail") "%.0f km".format(planet.body.radiusKm) else "%.2f".format(planet.radius)
        println(
            "  %-4s 日心距 %.3f AU · 黄经 %.1f° · 显示半径 %s".format(
                planet.body.displayName,
                radiusAu,
                longitudeDeg,
                radiusText,
            ),
        )
    }
    if (view == "detail") {
        val body = scene.planets.first()
        println(
            "  特写：%s 半径 %.0f km（%.3f AU）· 相机距 %.2f 个半径".format(
                body.body.displayName,
                body.body.radiusKm,
                body.body.radiusKm / AU_KM,
                scene.camera.position.length() / body.radius,
            ),
        )
    }
    return 0
}

/** 多 seed 批量出图：检查"是否只在某一个 seed 上好看"。 */
private fun sweep(arguments: List<String>): Int {
    val options = parseOptions(arguments)
    val count = options.int("--count") ?: 8
    val size = options.int("--size") ?: 512
    val preset = PlanetPreset.parse(options.string("--preset") ?: "earthlike")
    require(count in 1..64) { "--count 必须在 1–64（现在是 $count）" }

    println("sweep：preset=${preset.commandName} count=$count size=$size")
    repeat(count) { index ->
        val seed = 100L + index
        val buffer = PlanetRenderer.render(PlanetAppearance.of(preset, seed), size, samplesPerAxis = 2)
        val baseName = "sweep-${preset.commandName}-seed$seed-$size"
        writeImageAndMetrics(buffer, baseName, "sweep --preset ${preset.commandName} --count $count --size $size（第 ${index + 1} 张，seed=$seed）")
    }
    println("完成：$count 张 → ${outDir()}")
    return 0
}

/**
 * 写 PNG + 同名指标文件。
 *
 * @param extraLines 额外指标（例如陆地占比），每行一条 Markdown。
 */
private fun writeImageAndMetrics(
    buffer: ImageBuffer,
    baseName: String,
    command: String,
    extraLines: List<String> = emptyList(),
): Path {
    val directory = outDir()
    val imagePath = directory.resolve("$baseName.png")
    buffer.writePng(imagePath)
    val metrics = buffer.metrics()
    val metricsPath = directory.resolve("metrics-$baseName.md")
    Files.writeString(metricsPath, metricsMarkdown(buffer, metrics, command, extraLines), Charsets.UTF_8)
    println("  图：$imagePath")
    println("  指标：${metrics.summary()}")
    metrics.warnings().forEach { println("  注意：$it") }
    return imagePath
}

/** 指标 Markdown 正文。 */
private fun metricsMarkdown(
    buffer: ImageBuffer,
    metrics: RenderMetrics,
    command: String,
    extraLines: List<String>,
): String = buildString {
    appendLine("# 渲染指标")
    appendLine()
    appendLine("- 命令：`$command`")
    appendLine("- 尺寸：${buffer.width}×${buffer.height}")
    appendLine("- 像素指纹：`${buffer.fingerprint()}L`（同参数应完全一致）")
    appendLine()
    appendLine("| 指标 | 值 |")
    appendLine("| --- | --- |")
    appendLine("| 平均亮度 | %.4f |".format(metrics.meanLuminance))
    appendLine("| 对比度（亮度标准差） | %.4f |".format(metrics.contrastStdDev))
    appendLine("| 饱和像素比 | %.4f |".format(metrics.saturatedPixelRatio))
    appendLine("| 色相桶覆盖 | ${metrics.hueBucketsCovered}/12 |")
    appendLine()
    if (extraLines.isNotEmpty()) {
        appendLine("## 额外指标")
        appendLine()
        extraLines.forEach { appendLine("- $it") }
        appendLine()
    }
    val warnings = metrics.warnings()
    appendLine("## 提示")
    appendLine()
    if (warnings.isEmpty()) appendLine("- 无明显异常（不代表「好看」，观感仍需人眼评审）")
    else warnings.forEach { appendLine("- $it") }
}

/** `out/` 目录：本子项目根下，随项目一起被 gitignore。 */
private fun outDir(): Path {
    val directory = Paths.get("").toAbsolutePath().normalize().resolve("out")
    Files.createDirectories(directory)
    return directory
}

/** 极简 `--key value` 解析；未知键直接忽略（便于加参数时向后兼容）。 */
private class Options(private val values: Map<String, String>) {
    fun string(key: String): String? = values[key]
    fun int(key: String): Int? = values[key]?.toIntOrNull()
    fun long(key: String): Long? = values[key]?.toLongOrNull()
    fun double(key: String): Double? = values[key]?.toDoubleOrNull()
}

/** 解析成对参数；落单的键（没有值）按 "true" 处理。 */
private fun parseOptions(arguments: List<String>): Options {
    val values = mutableMapOf<String, String>()
    var index = 0
    while (index < arguments.size) {
        val key = arguments[index]
        if (!key.startsWith("--")) {
            index++
            continue
        }
        val next = arguments.getOrNull(index + 1)
        if (next != null && !next.startsWith("--")) {
            values[key] = next
            index += 2
        } else {
            values[key] = "true"
            index++
        }
    }
    return Options(values)
}

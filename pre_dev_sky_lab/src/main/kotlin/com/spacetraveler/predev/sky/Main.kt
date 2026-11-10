package com.spacetraveler.predev.sky

import com.spacetraveler.predev.sky.flight.BakedCube
import com.spacetraveler.predev.sky.flight.CorridorScene
import com.spacetraveler.predev.sky.flight.FlightApproach
import com.spacetraveler.predev.sky.flight.FlightCamera
import com.spacetraveler.predev.sky.flight.FlightRenderOptions
import com.spacetraveler.predev.sky.flight.FlightRenderState
import com.spacetraveler.predev.sky.flight.FlightRenderer
import com.spacetraveler.predev.sky.flight.FlightSimulation
import com.spacetraveler.predev.sky.flight.GalaxyCorridor
import com.spacetraveler.predev.sky.flight.GalaxyDeckTick
import com.spacetraveler.predev.sky.flight.LeaveGalaxyScenario
import com.spacetraveler.predev.sky.flight.SkyEnvironmentBaker
import com.spacetraveler.predev.sky.flight.SkyEnvironmentKind
import com.spacetraveler.predev.sky.flight.SkyRangeTransition
import com.spacetraveler.predev.sky.flight.SkyTransitionMode
import com.spacetraveler.predev.sky.flight.SkyTransitionPhase
import com.spacetraveler.predev.sky.flight.SkyTransitionTick
import com.spacetraveler.predev.sky.galaxy.GalaxyArmCatalog
import com.spacetraveler.predev.sky.galaxy.GalaxyArmLayout
import com.spacetraveler.predev.sky.galaxy.GalaxyCameraSettings
import com.spacetraveler.predev.sky.galaxy.GalaxyFactory
import com.spacetraveler.predev.sky.galaxy.GalaxyFeatureKind
import com.spacetraveler.predev.sky.galaxy.GalaxyModel
import com.spacetraveler.predev.sky.galaxy.GalaxyParameters
import com.spacetraveler.predev.sky.galaxy.GalaxySceneOptions
import com.spacetraveler.predev.sky.galaxy.GalaxySceneRenderer
import com.spacetraveler.predev.sky.galaxy.GalaxyShape
import com.spacetraveler.predev.sky.galaxy.GalaxyStructureFactory
import com.spacetraveler.predev.sky.math.DeterministicRandom
import com.spacetraveler.predev.sky.render.ImageBuffer
import com.spacetraveler.predev.sky.render.RenderMetrics
import com.spacetraveler.predev.sky.render.skyWarnings
import com.spacetraveler.predev.sky.sky.EquirectProjection
import com.spacetraveler.predev.sky.sky.SkyImage
import com.spacetraveler.predev.sky.sky.SkyMode
import com.spacetraveler.predev.sky.sky.SkyModel
import com.spacetraveler.predev.sky.sky.SkyParameters
import com.spacetraveler.predev.sky.sky.SkyRenderOptions
import com.spacetraveler.predev.sky.sky.SkyRenderer
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.system.exitProcess

/**
 * 命令入口。
 *
 * 产物写到本子项目 `out/`：equirect PNG、立方体六面 PNG、同名指标 md。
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
private fun dispatch(args: Array<String>): Int = when (args.first().lowercase()) {
    "render" -> render(args.drop(1))
    "cubemap" -> cubemap(args.drop(1))
    "sweep" -> sweep(args.drop(1))
    "flight-frames" -> flightFrames(args.drop(1))
    "flight-demo" -> flightDemo(args.drop(1))
    "galaxy-scene" -> galaxyScene(args.drop(1))
    "galaxy-probe" -> galaxyProbe(args.drop(1))
    "sky-probe" -> skyProbe(args.drop(1))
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

/** 打印用法。 */
private fun printUsage() {
    println(
        """
        用法（在父项目根执行）：
          .\gradlew.bat -p pre_dev_sky_lab run --args="render galaxy --width 2048 --seed 7"
          .\gradlew.bat -p pre_dev_sky_lab run --args="render cluster --width 2048 --seed 7 --galaxies 240"
          .\gradlew.bat -p pre_dev_sky_lab run --args="cubemap --face 512 --seed 7 --mode galaxy"
          .\gradlew.bat -p pre_dev_sky_lab run --args="sweep --count 6 --width 1024 --mode galaxy"
          .\gradlew.bat -p pre_dev_sky_lab run --args="flight-frames --width 960 --height 540 --fps 12 --duration 30 --mode physical --seed 7"
          .\gradlew.bat -p pre_dev_sky_lab run --args="flight-demo --width 640 --height 360 --seed 7"
          .\gradlew.bat -p pre_dev_sky_lab run --args="galaxy-scene --width 2560 --height 1440 --seed 7"
          .\gradlew.bat -p pre_dev_sky_lab run --args="galaxy-scene --width 2560 --height 1440 --seed 7 --catalogue m51"
          .\gradlew.bat -p pre_dev_sky_lab run --args="galaxy-scene --width 2560 --height 1440 --seed 7 --shape barred_spiral"
          .\gradlew.bat -p pre_dev_sky_lab run --args="sky-probe --width 256 --seed 7 --mode galaxy"

天球采样诊断（sky-probe）：
          --seed S       种子（默认 7）
          --mode M       galaxy | cluster
          --width N      诊断图宽（默认 256；只算分位数，不写文件）
          --galaxies N   星系团成员数

        星系外部视角参数：
          --width / --height  输出尺寸（默认 2560×1440）
          --stars N           盘面 / 旋臂恒星数（默认 320,000；只放"能被分辨"的星）
          --bulge-stars N     核球 + 棒恒星数（默认 90,000）
          --bright-stars N    旋臂高光度亮星数（默认 30,000；这是"能逐颗看清"的粒子层）
          --hii N             HII 区个数（默认 1600）
          --dust N            尘埃团块个数（默认 85,000）
          --steps N           弥散光步进次数（默认 128）
          --gain D            星点增益（默认 2.5）
          --bloom D           泛光强度（默认 0.30；0 = 关闭）
          --distance D        相机到银心距离 kpc（默认 45）
          --inclination D     盘面仰角（度，默认 32；0 = 侧向，90 = 俯视）
          --azimuth D         相机方位角（度，默认 150）
          --fov D             垂直视场（度，默认 32）
          --exposure D        曝光（默认 0.55；盘面要落在色调曲线中段才不糊）
          --tag S             文件名后缀（试机位 / 对比时用，避免互相覆盖）
          --roll D            画面滚转（度，默认 -7）
          --no-particles      只画弥散光与尘埃（对照用）
          --no-dust           只画弥散光与星点（对照用）
          --dust-tau D        覆盖尘埃吸收系数（每 kpc，默认取配方值）
          --no-extinction     关掉解析尘埃吸收（A/B 对照，判断暗带是不是压住了旋臂）
          --arms N            只画 N 条主旋臂（0–8，关掉次臂；对照"臂数不统一"用）
          --catalogue ID      改看一颗有实测结构的星系（m31 / m51 / m101 / m104 / m87 …）
          --shape S           改看一颗按形态随机生成的星系（barred_spiral / multi_arm_spiral …）
          --no-features       关掉全部二级结构（A/B 对照：环 / 刺 / ansae 的净贡献）

        诊断参数（galaxy-probe）：
          --seed S            用哪个种子
          --radius R          检查哪个半径（kpc，默认 9）
          .\gradlew.bat -p pre_dev_sky_lab run --args="galaxy-probe --seed 7 --radius 9"

        飞行 demo 参数：
          --fps N        离线帧率（默认 12）
          --duration S   场景时长秒（默认 30）
          --mode M       physical | flash | cut（默认 physical）
          --face N       弥散天立方体单面边长（默认 384；交互 demo 默认 256）
          --fov D        垂直视场（度，默认 62）
          --range LY     星点视程（光年，默认 450）
          --sheet N      联系表取多少帧（默认 12；0 = 不生成）
          --start N      从第几帧开始（默认 0，便于分段渲染）
          --count N      最多渲染多少帧（默认全部）

        参数：
          --width N      equirect 图宽（高 = 宽/2，默认 2048）
          --face N       立方体单面边长（默认 512）
          --seed S       种子（默认 7）
          --mode M       galaxy | cluster（cubemap/sweep 用；默认 galaxy）
          --galaxies N   星系团成员数（默认 220）
          --ss N         每轴超采样数（默认 2）
          --count N      sweep 的种子个数（默认 6）
          --no-stars     不画可分辨星点（对照弥散带）
          --no-galaxies  不画星系贴片（对照银河带本身）
          --no-dust      不画局部尘埃团（只留解析暗带）
          --no-nebulae   不画 HII 区与球状星团
          --bloom D      泛光强度（默认 0.22；0 = 关闭）
          --bloom-threshold D  泛光阈值（默认 0.55）
          --exposure-mul D     额外曝光（乘在配方曝光上，默认 1.0）
        """.trimIndent(),
    )
}

/** `render galaxy|cluster`。 */
private fun render(arguments: List<String>): Int {
    val mode = SkyMode.parse(
        arguments.firstOrNull()?.takeIf { !it.startsWith("--") }
            ?: run {
                System.err.println("render 需要 galaxy 或 cluster")
                return 2
            },
    )
    val options = parseOptions(arguments)
    val width = options.int("--width") ?: 2048
    val seed = options.long("--seed") ?: 7L
    val supersample = options.int("--ss") ?: 2
    val galaxyCount = options.int("--galaxies")

    val parameters = parametersFor(mode, seed, galaxyCount)
    val model = SkyModel(parameters)
    val renderOptions = renderOptions(arguments, supersample)
    val result = SkyRenderer.renderSkyEquirect(model, width, renderOptions)
    val buffer = result.buffer
    val baseName = "sky-${mode.commandName}-seed$seed-${buffer.width}x${buffer.height}"
    writeImageAndMetrics(
        buffer,
        baseName,
        "render ${mode.commandName} --width $width --seed $seed --ss $supersample" +
            if (galaxyCount != null) " --galaxies $galaxyCount" else "",
        extraLines = listOf(
            "模式：${mode.commandName}",
            "成员星系：${result.galaxyCount}（离屏贴片 ${result.galaxyStats.patchCount}、" +
                "光点 ${result.galaxyStats.pointCount}，星系层 ${"%.1f".format(result.galaxyStats.seconds)} s）",
            "星点：${result.starCount}（σ = ${SkyImage.STAR_PSF_SIGMA_PIXELS} px）",
            "局部尘埃团：${result.dustClumpCount}；HII 区：${result.hiiCount}；球状星团：${result.globularCount}",
            "耗时：弥散 ${"%.1f".format(result.diffuseSeconds)} s + 细节 ${"%.1f".format(result.detailSeconds)} s" +
                " = ${"%.1f".format(result.totalSeconds)} s",
            "视场：${buffer.width} 宽 ≈ 每像素 ${"%.3f".format(360.0 / buffer.width)}°（供尺度感参考）",
        ),
    )
    println(
        "天球：mode=${mode.commandName} seed=$seed ${buffer.width}x${buffer.height} " +
            "星系=${result.galaxyCount}（贴片=${result.galaxyStats.patchCount} 光点=${result.galaxyStats.pointCount}）" +
            " 星点=${result.starCount} 耗时=${"%.1f".format(result.totalSeconds)}s",
    )
    return 0
}

/** 从命令行读渲染开关（`--no-stars` / `--no-galaxies` / `--no-dust` / `--bloom` / `--exposure`）。 */
private fun renderOptions(arguments: List<String>, supersample: Int): SkyRenderOptions {
    val options = parseOptions(arguments)
    return SkyRenderOptions(
        supersample = supersample,
        starsEnabled = !options.flag("--no-stars"),
        galaxiesEnabled = !options.flag("--no-galaxies"),
        nebulaeEnabled = !options.flag("--no-nebulae"),
        dustClumpsEnabled = !options.flag("--no-dust"),
        bloomStrength = options.double("--bloom") ?: 0.22,
        bloomThreshold = options.double("--bloom-threshold") ?: 0.55,
        exposure = options.double("--exposure-mul") ?: 1.0,
    )
}

/** `cubemap`：导出六面。 */
private fun cubemap(arguments: List<String>): Int {
    val options = parseOptions(arguments)
    val face = options.int("--face") ?: 512
    val seed = options.long("--seed") ?: 7L
    val supersample = options.int("--ss") ?: 2
    val galaxyCount = options.int("--galaxies")
    val mode = SkyMode.parse(options.string("--mode") ?: "galaxy")

    val model = SkyModel(parametersFor(mode, seed, galaxyCount))
    val renderOptions = renderOptions(arguments, supersample)
    val directory = outDir()
    val metricsLines = mutableListOf<String>()
    metricsLines += "模式：${mode.commandName}"
    metricsLines += "成员星系：${model.galaxyCount()}"

    SkyRenderer.CubeFace.entries.forEach { cubeFace ->
        val buffer = SkyRenderer.renderSkyCubeFace(model, cubeFace, face, renderOptions).buffer
        val baseName = "cubemap-${mode.commandName}-seed$seed-${cubeFace.fileSuffix}-$face"
        buffer.writePng(directory.resolve("$baseName.png"))
        val metrics = buffer.metrics()
        metricsLines += "- `${cubeFace.fileSuffix}`：${metrics.summary()}"
        println("  ${cubeFace.fileSuffix} → $baseName.png（${metrics.summary()}）")
    }

    val metricsPath = directory.resolve("metrics-cubemap-${mode.commandName}-seed$seed-$face.md")
    Files.writeString(
        metricsPath,
        buildString {
            appendLine("# 立方体贴图指标")
            appendLine()
            appendLine("- 命令：`cubemap --face $face --seed $seed --mode ${mode.commandName} --ss $supersample`")
            appendLine("- 面尺寸：$face×$face")
            appendLine()
            metricsLines.forEach { appendLine(it) }
        },
        Charsets.UTF_8,
    )
    println("六面完成 → $directory")
    return 0
}

/** 多 seed 稳定性检查（只看 equirect 母图）。 */
private fun sweep(arguments: List<String>): Int {
    val options = parseOptions(arguments)
    val count = options.int("--count") ?: 6
    val width = options.int("--width") ?: 1024
    val supersample = options.int("--ss") ?: 1
    val mode = SkyMode.parse(options.string("--mode") ?: "galaxy")
    require(count in 1..32) { "--count 必须在 1–32（现在是 $count）" }

    println("sweep：mode=${mode.commandName} count=$count width=$width")
    val renderOptions = renderOptions(arguments, supersample)
    repeat(count) { index ->
        val seed = 100L + index
        val model = SkyModel(parametersFor(mode, seed, null))
        val result = SkyRenderer.renderSkyEquirect(model, width, renderOptions)
        val buffer = result.buffer
        writeImageAndMetrics(
            buffer,
            "sweep-${mode.commandName}-seed$seed-${buffer.width}x${buffer.height}",
            "sweep --mode ${mode.commandName} --count $count --width $width（第 ${index + 1} 张，seed=$seed）",
            extraLines = listOf(
                "成员星系：${result.galaxyCount}",
                "星点：${result.starCount}",
                "耗时：${"%.1f".format(result.totalSeconds)} s",
            ),
        )
    }
    println("完成：$count 张 → ${outDir()}")
    return 0
}

/**
 * `sky-probe`：不写图，只报"天有多亮"。
 *
 * ## 为什么需要它
 *
 * 天球的曝光不能靠"看着差不多"调：一张 2048 宽的图要几十秒，
 * 而**平均亮度 / 分位数**能在一秒内告诉你"整片天是不是被当成白天在画"。
 * 判据来自 `RenderMetrics.skyWarnings`：深空图的平均亮度应在 `0.001–0.02`，
 * 只有极少数像素允许超过 0.2（带核、亮星）。
 *
 * 输出三段：
 * 1. 几条**指定视线**的亮度与尘埃透射率（银心 / 反银心 / 银极 / 带内）；
 * 2. 整图亮度分位数（p50 / p90 / p99 / p99.9 / max）；
 * 3. 超过 0.02 / 0.2 / 0.5 的像素比例（"亮结构占多少面积"）。
 */
private fun skyProbe(arguments: List<String>): Int {
    val options = parseOptions(arguments)
    val seed = options.long("--seed") ?: 7L
    val width = options.int("--width") ?: 256
    val mode = SkyMode.parse(options.string("--mode") ?: "galaxy")
    val parameters = parametersFor(mode, seed, options.int("--galaxies"))
    val model = SkyModel(parameters)

    println(
        "sky-probe：mode=${mode.commandName} seed=$seed width=$width " +
            "曝光=${parameters.exposure} 弥散增益=${parameters.diffuseGain}",
    )
    val sample = model.newSample()
    val namedDirections = listOf(
        "银心 l=0 b=0" to (0.0 to 0.0),
        "反银心 l=180 b=0" to (180.0 to 0.0),
        "l=90 b=0" to (90.0 to 0.0),
        "l=270 b=0" to (270.0 to 0.0),
        "银纬 b=30" to (0.0 to 30.0),
        "银极 b=90" to (0.0 to 90.0),
    )
    namedDirections.forEach { (label, coordinates) ->
        val (longitude, latitude) = coordinates
        model.sampleInto(model.directionForGalactic(longitude, latitude), sample)
        println(
            "  %-14s 亮度=%8.5f 透射=%.3f".format(label, sample.luminance(), sample.transmission),
        )
    }

    val withStars = SkyRenderer.renderSkyEquirect(model, width, SkyRenderOptions(supersample = 1))
    val withoutStars = SkyRenderer.renderSkyEquirect(
        model,
        width,
        SkyRenderOptions(supersample = 1, starsEnabled = false),
    )
    println("  分位数（线性亮度，不含星点 / 含星点）：")
    reportPercentiles(luminancePercentiles(withoutStars.buffer), "无星")
    reportPercentiles(luminancePercentiles(withStars.buffer), "含星")
    reportLatitudeProfile(model, withoutStars.buffer, width)
    return 0
}

/**
 * 按银纬统计平均亮度：验证"带在银道面上、极区空"。
 *
 * 判据（`sky-observable-truth` 的"有深空感"一条）：
 * `|b| < 10°` 的平均亮度应是 `|b| > 60°` 的 **8 倍以上**，
 * 但极区**不能是 0**（真实夜空里总有前场星光与散射）。
 */
private fun reportLatitudeProfile(model: SkyModel, buffer: ImageBuffer, width: Int) {
    val projection = EquirectProjection(buffer.width, buffer.height)
    val sum = DoubleArray(LATITUDE_BUCKETS.size)
    val count = IntArray(LATITUDE_BUCKETS.size)
    for (y in 0 until buffer.height) {
        for (x in 0 until buffer.width) {
            val direction = projection.directionFor(x + 0.5, y + 0.5)
            val (_, latitude) = model.galacticCoordinates(direction)
            val bucket = LATITUDE_BUCKETS.indexOfFirst { abs(latitude) <= it }
            if (bucket < 0) continue
            sum[bucket] += buffer.get(x, y).luminance()
            count[bucket]++
        }
    }
    println("  银纬剖面（平均线性亮度，width=$width）：")
    LATITUDE_BUCKETS.forEachIndexed { index, limit ->
        if (count[index] == 0) return@forEachIndexed
        println("    |b| ≤ %2.0f°  平均=%.5f  像素=%d".format(limit, sum[index] / count[index], count[index]))
    }

    // 带内动态范围：带心应该有"亮臂 + 暗纹"两层，而不是一条均匀的亮带。
    val bandValues = ArrayList<Double>()
    for (y in 0 until buffer.height) {
        for (x in 0 until buffer.width) {
            val direction = projection.directionFor(x + 0.5, y + 0.5)
            val (_, latitude) = model.galacticCoordinates(direction)
            if (abs(latitude) <= BAND_LATITUDE_LIMIT_DEGREES) bandValues += buffer.get(x, y).luminance()
        }
    }
    if (bandValues.size >= 100) {
        bandValues.sort()
        fun bandQuantile(fraction: Double): Double =
            bandValues[(fraction * (bandValues.size - 1)).toInt().coerceIn(0, bandValues.size - 1)]
        val p10 = bandQuantile(0.10)
        val p50 = bandQuantile(0.50)
        val p90 = bandQuantile(0.90)
        println(
            "  带内（|b| ≤ %.0f°）：p10=%.5f p50=%.5f p90=%.5f  动态范围( p90/p10 )=%.1f×".format(
                BAND_LATITUDE_LIMIT_DEGREES, p10, p50, p90, p90 / (p10 + 1e-9),
            ),
        )
    }
}

/** 统计"带内动态范围"时用的银纬上限（度）：±5° 基本就是银河带最亮的部分。 */
private const val BAND_LATITUDE_LIMIT_DEGREES = 5.0

/**
 * 银纬分桶上界（度）：10 = 带心，30 = 带缘，60 = 带外高纬，90 = 极区。
 * 用四档而不是连续曲线，是为了让"带够不够窄、极区够不够黑"一眼能判。
 */
private val LATITUDE_BUCKETS = doubleArrayOf(10.0, 30.0, 60.0, 90.0)

/** 收集全图线性亮度并升序排序，供分位数报告。 */private fun luminancePercentiles(buffer: ImageBuffer): DoubleArray {
    val values = DoubleArray(buffer.width * buffer.height)
    var index = 0
    for (y in 0 until buffer.height) {
        for (x in 0 until buffer.width) {
            values[index++] = buffer.get(x, y).luminance()
        }
    }
    values.sort()
    return values
}

/** 打印分位数与"亮结构面积占比"。 */
private fun reportPercentiles(sorted: DoubleArray, label: String) {
    fun quantile(fraction: Double): Double =
        if (sorted.isEmpty()) 0.0 else sorted[(fraction * (sorted.size - 1)).toInt().coerceIn(0, sorted.size - 1)]
    val mean = sorted.sum() / sorted.size.coerceAtLeast(1)
    val above = { threshold: Double -> sorted.count { it > threshold }.toDouble() / sorted.size }

    println(
        (
            "    %-3s 均值=%7.5f p50=%7.5f p90=%7.5f p99=%7.5f p99.9=%7.5f max=%8.4f " +
                "| >0.02 %.2f%% >0.2 %.3f%% >0.5 %.3f%%"
            ).format(
            label, mean,
            quantile(0.50), quantile(0.90), quantile(0.99), quantile(0.999), sorted.lastOrNull() ?: 0.0,
            above(0.02) * 100.0, above(0.2) * 100.0, above(0.5) * 100.0,
        ),
    )
}

/** 按模式与可选覆盖生成配方。 */
private fun parametersFor(mode: SkyMode, seed: Long, galaxyCount: Int?): SkyParameters {    val base = when (mode) {
        SkyMode.GALAXY -> SkyParameters.galaxy(seed)
        SkyMode.CLUSTER -> SkyParameters.cluster(seed)
    }
    return if (galaxyCount == null) base else base.copy(clusterGalaxyCount = galaxyCount)
}

/** 写 PNG + 指标 md。 */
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
    Files.writeString(
        directory.resolve("metrics-$baseName.md"),
        metricsMarkdown(buffer, metrics, command, extraLines),
        Charsets.UTF_8,
    )
    println("  图：$imagePath")
    println("  指标：${metrics.summary()}")
    metrics.skyWarnings().forEach { println("  注意：$it") }
    return imagePath
}

/** 指标 md。 */
private fun metricsMarkdown(
    buffer: ImageBuffer,
    metrics: RenderMetrics,
    command: String,
    extraLines: List<String>,
): String = buildString {
    appendLine("# 天球渲染指标")
    appendLine()
    appendLine("- 命令：`$command`")
    appendLine("- 尺寸：${buffer.width}×${buffer.height}")
    appendLine("- 像素指纹：`${buffer.fingerprint()}L`（同参数应完全一致）")
    appendLine()
    appendLine("| 指标 | 值 |")
    appendLine("| --- | --- |")
    appendLine("| 平均亮度 | %.5f |".format(metrics.meanLuminance))
    appendLine("| 对比度（亮度标准差） | %.5f |".format(metrics.contrastStdDev))
    appendLine("| 饱和像素比 | %.5f |".format(metrics.saturatedPixelRatio))
    appendLine("| 色相桶覆盖 | ${metrics.hueBucketsCovered}/12 |")
    appendLine()
    if (extraLines.isNotEmpty()) {
        appendLine("## 额外指标")
        appendLine()
        extraLines.forEach { appendLine("- $it") }
        appendLine()
    }
    val warnings = metrics.skyWarnings()
    appendLine("## 提示")
    appendLine()
    if (warnings.isEmpty()) appendLine("- 无明显异常。注意：天球图的「平均亮度 < 0.01」是正常的深空特征。")
    else warnings.forEach { appendLine("- $it") }
}

/** `out/` 目录。 */
private fun outDir(): Path {
    val directory = Paths.get("").toAbsolutePath().normalize().resolve("out")
    Files.createDirectories(directory)
    return directory
}

/** 参数容器。 */
private class Options(private val values: Map<String, String>) {
    fun string(key: String): String? = values[key]
    fun int(key: String): Int? = values[key]?.toIntOrNull()
    fun long(key: String): Long? = values[key]?.toLongOrNull()
    fun double(key: String): Double? = values[key]?.toDoubleOrNull()

    /** 开关型参数：出现即为 true（`--no-stars 5` 之类会被解析成值，所以这里也接受任意值）。 */
    fun flag(key: String): Boolean = values.containsKey(key)
}

/**
 * 命令行形态名 → 枚举。
 *
 * 接受 `barred_spiral` / `barred-spiral` / `BarredSpiral` 三种写法：
 * PowerShell 用户不会特意打大写，而 `--shape` 是给人用的诊断入口，不该卡在这上面。
 */
private fun galaxyShapeByName(text: String): GalaxyShape? {
    val normalized = text.replace('-', '_').lowercase()
    return GalaxyShape.entries.firstOrNull { it.name.lowercase() == normalized }
}

/** 解析 `--key value`。 */
private fun parseOptions(arguments: List<String>): Options {    val values = mutableMapOf<String, String>()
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

/**
 * `flight-frames`：按脚本轨迹渲染一段**可复现**的帧序列，并输出联系表与逐帧指标。
 *
 * 产物目录：`out/flight-<mode>-seed<seed>-<width>x<height>/`
 * - `frame-0000.png …`：按 `--fps` 的连续帧（可直接做 GIF / 视频）
 * - `metrics.md`：每隔若干帧的亮度、切换权重、星点数
 * - `out/flight-<mode>-seed<seed>-<width>x<height>-contact.png`：联系表
 */
private fun flightFrames(arguments: List<String>): Int {
    val options = parseOptions(arguments)
    val width = options.int("--width") ?: 960
    val height = options.int("--height") ?: 540
    val fps = (options.int("--fps") ?: 12).coerceIn(1, 120)
    val durationSeconds = options.double("--duration") ?: 30.0
    val seed = options.long("--seed") ?: 7L
    val mode = SkyTransitionMode.parse(options.string("--mode") ?: SkyTransitionMode.PHYSICAL.commandName)
    val faceSize = options.int("--face") ?: 384
    val supersample = options.int("--ss") ?: 1
    val fov = options.double("--fov") ?: 62.0
    val starRange = options.double("--range") ?: 450.0
    val sheetCount = (options.int("--sheet") ?: 12).coerceAtLeast(0)
    val startIndex = (options.int("--start") ?: 0).coerceAtLeast(0)
    val requestedCount = options.int("--count")
    val routeName = options.string("--route") ?: "leave"
    val galaxyGain = options.double("--galaxy-gain") ?: SkyEnvironmentBaker.DEFAULT_FLIGHT_GALAXY_GAIN
    val galaxyCount = (options.int("--galaxies") ?: 4).coerceIn(1, 24)
    val skyFaceSize = options.int("--sky-face") ?: 128
    val isCorridorRoute = routeName.equals("corridor", ignoreCase = true)
    val worldGalaxyGain = options.double("--world-gain") ?: 1.2
    val prefix = options.string("--prefix")
        ?: "flight-$routeName-${mode.commandName}-seed$seed-${width}x$height"

    require(width >= 64 && height >= 64) { "--width / --height 太小" }
    require(durationSeconds > 0.0) { "--duration 必须 > 0" }

    val totalFrames = ceil(durationSeconds * fps).toInt().coerceAtLeast(2)
    val endIndex = min(totalFrames, startIndex + (requestedCount ?: totalFrames))
    require(startIndex < endIndex) { "--start / --count 超出总帧数 $totalFrames" }

    val scenario = if (isCorridorRoute) null else LeaveGalaxyScenario(seed = seed, durationSeconds = durationSeconds)
    val transition = SkyRangeTransition(
        mode = mode,
        boundaryDistanceLightYears = scenario?.boundaryDistanceLightYears ?: Double.MAX_VALUE / 4.0,
        blendHalfWidthLightYears = 8_000.0,
    )
    val renderOptions = FlightRenderOptions(
        widthPixels = width,
        heightPixels = height,
        verticalFovDegrees = fov,
        starRangeLightYears = starRange,
        worldGalaxyGain = worldGalaxyGain,
    )

    println("flight-frames：route=$routeName mode=${mode.commandName} seed=$seed ${width}x${height} fps=$fps 总帧=$totalFrames")
    println("  烘焙弥散天：face=$faceSize ss=$supersample（虚空天 + 星系天）…")
    val bakeStartNanos = System.nanoTime()
    val voidSky: BakedCube = SkyEnvironmentBaker.bake(
        SkyEnvironmentKind.VOID, seed, faceSize, supersample, galaxyGain,
    )
    val corridorScene: CorridorScene? = if (isCorridorRoute) {
        println("  生成走廊：$galaxyCount 颗世界星系，并烘焙各自的内部天空（face=$skyFaceSize）…")
        val corridor = GalaxyCorridor.generate(
            seed = seed,
            count = galaxyCount,
            originLightYears = FlightSimulation.initialCamera().positionLightYears,
        )
        CorridorScene.bake(
            corridor = corridor,
            seed = seed,
            skyFaceSize = skyFaceSize,
            galaxyBrightnessGain = galaxyGain,
        )
    } else {
        null
    }
    val galaxySky: BakedCube = if (corridorScene == null) {
        SkyEnvironmentBaker.bake(SkyEnvironmentKind.GALAXY, seed, faceSize, supersample, galaxyGain)
    } else {
        // 走廊路线的默认天就是虚空：默认状态是"在星系之间"。
        voidSky
    }
    val approach = corridorScene?.let { FlightApproach.corridor(it) } ?: FlightApproach.leaveGalaxy()
    val bakeSeconds = (System.nanoTime() - bakeStartNanos) / 1e9
    println("  烘焙完成：%.2f s".format(bakeSeconds))

    val renderer = FlightRenderer(galaxySky, voidSky, seed, renderOptions, corridorScene)
    val directory = outDir().resolve(prefix)
    Files.createDirectories(directory)

    // 如果从中间帧开始，先把状态按同样的 1/fps 步长推进到起点，
    // 否则闪光 / 硬切 / 走廊换天会漏掉。
    val sampler = FlightFrameSampler(
        scenario = scenario,
        transition = transition,
        corridorSimulation = corridorScene?.let { scene ->
            FlightSimulation(
                seed = seed,
                initialMode = mode,
                // 走廊路线不用"到银心的边界"：给一个永不触发的值。
                boundaryDistanceLightYears = Double.MAX_VALUE / 4.0,
                corridor = scene.corridor,
                cruiseSpeedLightYearsPerSecond = approach.cruiseSpeedLightYearsPerSecond,
                startCamera = approach.startCamera,
            )
        },
    )
    sampler.skip(startIndex, fps)

    val metrics = StringBuilder()
    metrics.appendLine("# 飞行星场帧序列指标")
    metrics.appendLine()
    metrics.appendLine("- 命令：`flight-frames --route $routeName --width $width --height $height --fps $fps --duration $durationSeconds --mode ${mode.commandName} --seed $seed --face $faceSize --ss $supersample --fov $fov --range $starRange --galaxy-gain $galaxyGain`")
    metrics.appendLine("- 星场：世界网格（30 ly/格，视程 $starRange ly），星点亮度按距离衰减")
    if (scenario != null) {
        metrics.appendLine("- 切换：${mode.commandName}；边界 ${scenario.boundaryDistanceLightYears.toInt()} ly（到银心）")
    } else {
        metrics.appendLine("- 路线：走廊（星系之间的虚空 ↔ 每颗星系的内部天空，按距离连续混合）")
        metrics.appendLine("- 世界星系：${corridorScene!!.corridor.galaxies.joinToString("；") { "${it.id} r=${it.diskRadiusLightYears.toInt()} ly ${it.armSummary}" }}")
    }
    metrics.appendLine("- 烘焙耗时：%.2f s（face=$faceSize，ss=$supersample）".format(bakeSeconds))
    metrics.appendLine()
    metrics.appendLine("| 帧 | 时间 s | 速度 ly/s | 到锚点 ly | 天空 | 阶段 | dome | cover | 世界星系 | 星点 | 流星条 | 平均拖影 px | 平均亮度 | 对比度 | 饱和比 |")
    metrics.appendLine("| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |")

    val metricsEvery = max(1, (endIndex - startIndex) / 30)
    val sheetStride = if (sheetCount <= 1) Int.MAX_VALUE else max(1, (endIndex - startIndex) / sheetCount)
    val thumbnails = mutableListOf<Pair<BufferedImage, String>>()
    val renderStartNanos = System.nanoTime()
    var rendered = 0

    for (index in startIndex until endIndex) {
        val sample = sampler.sample(index, fps)
        val time = sample.timeSeconds
        val tick = sample.tick
        val result = renderer.render(
            FlightRenderState(
                camera = sample.camera,
                previousCamera = sample.previousCamera,
                tick = tick,
                speedLightYearsPerSecond = sample.speedLightYearsPerSecond,
                deck = sample.deck,
            ),
        )
        val image = result.buffer.toBufferedImage()
        val skyLabel = sample.deck?.let { deck ->
            if (deck.isVoid) "void" else "${deck.galaxyName} %.2f".format(deck.weight)
        } ?: (if (tick.outsideSkyRange) "void" else "galaxy")
        drawFlightHud(
            image,
            listOf(
                "t=%6.2fs  fps=%d  mode=%s  route=%s".format(time, fps, mode.commandName, routeName),
                "speed=%7.0f ly/s  d=%7.0f ly  sky=%s".format(
                    sample.speedLightYearsPerSecond,
                    sample.distanceFromAnchorLightYears,
                    skyLabel,
                ),
                "cover=%.2f  epoch=%d  world-galaxies=%d".format(
                    tick.coverOpacity,
                    tick.starEpoch,
                    result.worldGalaxyCount,
                ),
                "stars=%5d  streaks=%5d  trail=%6.1f px".format(
                    result.starCount,
                    result.streakCount,
                    result.meanStreakLengthPixels,
                ),
            ),
        )
        val fileName = "frame-%04d.png".format(index)
        ImageIO.write(image, "png", directory.resolve(fileName).toFile())

        // 换天前后的每一帧都必须进指标表：闪光只有 4 帧（10 fps），按固定步长采样会正好漏掉它。
        val isTransitionFrame = tick.phase != SkyTransitionPhase.IDLE || tick.coverOpacity > 0.0 || tick.swapNow
        if (index == startIndex || (index - startIndex) % metricsEvery == 0 || index == endIndex - 1 ||
            isTransitionFrame
        ) {
            val frameMetrics = result.buffer.metrics()
            metrics.appendLine(
                "| %d | %.2f | %.0f | %.0f | %s | %s | %.2f | %.2f | %d | %d | %d | %.1f | %.5f | %.5f | %.5f |".format(
                    index,
                    time,
                    sample.speedLightYearsPerSecond,
                    sample.distanceFromAnchorLightYears,
                    skyLabel,
                    tick.phase.name,
                    tick.domeBlend,
                    tick.coverOpacity,
                    result.worldGalaxyCount,
                    result.starCount,
                    result.streakCount,
                    result.meanStreakLengthPixels,
                    frameMetrics.meanLuminance,
                    frameMetrics.contrastStdDev,
                    frameMetrics.saturatedPixelRatio,
                ),
            )
        }

        if (sheetCount > 0 && (index - startIndex) % sheetStride == 0 && thumbnails.size < sheetCount) {
            thumbnails += makeThumbnail(image, 480) to
                "t=%.1fs sky=%s".format(time, skyLabel)
        }

        rendered++
        if (rendered % 20 == 0 || index == endIndex - 1) {
            val elapsed = (System.nanoTime() - renderStartNanos) / 1e9
            println("  已渲染 $rendered/${endIndex - startIndex} 帧（%.1f s）".format(elapsed))
        }
    }

    Files.writeString(directory.resolve("metrics.md"), metrics.toString(), Charsets.UTF_8)
    if (thumbnails.isNotEmpty()) {
        val sheetPath = outDir().resolve("$prefix-contact.png")
        writeContactSheet(thumbnails, columns = 4, path = sheetPath)
        println("  联系表：$sheetPath")
    }
    println("  帧目录：$directory（$rendered 帧）")
    return 0
}

/**
 * `galaxy-scene`：从外部看一个银河系一类的棒旋星系（粒子 + 弥散光 + 尘埃）。
 *
 * 输出：`out/galaxy-scene-seed<seed>-<w>x<h>.png` + 同名 `metrics-*.md`。
 * 与 `render galaxy` 的区别：那个是**站在这条银河里**抬头看的天球，这个是**飞出去回望**。
 */
private fun galaxyScene(arguments: List<String>): Int {
    val options = parseOptions(arguments)
    val width = options.int("--width") ?: 2560
    val height = options.int("--height") ?: 1440
    val seed = options.long("--seed") ?: 7L
    /*
     * 星点数按**像素数**缩放，默认值以 1600×900 为基准。
     *
     * 为什么：星点是"能被分辨出来的天体"，分辨率越高能分辨的越多。
     * 若在 2560×1440 仍用 1600×900 的颗数，每像素的星点密度会掉到 40%，
     * 同一 seed 的观感就会随尺寸变稀——这不是"更高清"，是"更空"。
     */
    val pixelScale = (width.toDouble() * height) / (1600.0 * 900.0)
    fun scaledCount(base: Int): Int = Math.round(base * pixelScale).toInt()
    val sceneOptions = GalaxySceneOptions(
        widthPixels = width,
        heightPixels = height,
        diskStarCount = options.int("--stars") ?: scaledCount(320_000),
        bulgeStarCount = options.int("--bulge-stars") ?: scaledCount(90_000),
        brightArmStarCount = options.int("--bright-stars") ?: scaledCount(30_000),
        hiiRegionCount = options.int("--hii") ?: 1_600,
        dustCloudCount = options.int("--dust") ?: 85_000,
        globularClusterCount = options.int("--globulars") ?: 160,
        satelliteStarCount = options.int("--satellite-stars") ?: 32_000,
        backgroundStarCount = options.int("--background-stars") ?: 900,
        distantGalaxyCount = options.int("--distant-galaxies") ?: 12,
        marchSteps = options.int("--steps") ?: 128,
        starFluxGain = options.double("--gain") ?: 2.5,
        bloomStrength = options.double("--bloom") ?: 0.30,
        bloomThreshold = options.double("--bloom-threshold") ?: 0.55,
        vignetteStrength = options.double("--vignette") ?: 0.10,
        exposure = options.double("--exposure") ?: 0.55,
        particlesEnabled = options.string("--no-particles") == null,
        dustCloudsEnabled = options.string("--no-dust") == null,
    )
    val catalogueId = options.string("--catalogue")
    val requestedShapeText = options.string("--shape")
    if (catalogueId != null && requestedShapeText != null) {
        error("--catalogue 与 --shape 只能选一个：前者按实测结构，后者按形态随机")
    }
    val requestedShape = requestedShapeText?.let { text ->
        galaxyShapeByName(text) ?: error(
            "未知形态：$text；可用：${GalaxyShape.entries.joinToString(" / ") { it.name.lowercase() }}",
        )
    }
    /*
     * 默认仍渲染银河系：`galaxy-scene` 的历史图与指标都基于它，不能因为新增
     * "看别的星系"把默认输出换掉。要看实测星系用 `--catalogue m51`，要看随机
     * 二级结构用 `--shape barred_spiral`。
     */
    val baseParameters = when {
        catalogueId != null -> {
            val known = GalaxyArmCatalog.known(catalogueId)
                ?: error(
                    "未知星系 id：$catalogueId；可用：" +
                        GalaxyArmCatalog.knownGalaxies.joinToString(" / ") { it.id },
                )
            GalaxyFactory.build(known, seed)
        }
        requestedShape != null -> {
            val random = DeterministicRandom(seed)
            val layout = GalaxyArmLayout.randomFor(requestedShape, random)
            GalaxyFactory.build(requestedShape, layout, seed, random)
        }
        else -> GalaxyParameters.milkyWay(seed)
    }.let { parameters ->
        // A/B 对照：同一 seed、同一机位，只关掉二级结构，判断"环 / 刺 / ansae"到底贡献了什么。
        if (options.flag("--no-features")) parameters.copy(features = emptyList()) else parameters
    }
    val defaultDistance = if (catalogueId != null || requestedShape != null) {
        baseParameters.diskRadiusKpc * 2.8
    } else {
        45.0
    }
    val cameraSettings = GalaxyCameraSettings(
        distanceKpc = options.double("--distance") ?: defaultDistance,
        inclinationDegrees = options.double("--inclination") ?: 32.0,
        azimuthDegrees = options.double("--azimuth") ?: 150.0,
        verticalFovDegrees = options.double("--fov") ?: 32.0,
        rollDegrees = options.double("--roll") ?: -7.0,
    )

    /*
     * 诊断参数：只保留 N 条主旋臂。
     *
     * 用途是给"天球上每颗星系的旋臂条数都不一样"出一张对照表（0/1/2/3/4/5 臂同一机位），
     * 否则只能靠读 `GalaxyArmLayout` 的代码相信它真的不统一。
     * 次臂一律关掉，否则 2 条主臂 + 2 条次臂会和 4 条主臂看起来差不多。
     */
    val forcedArmCount = options.int("--arms")
    val armOverridden = if (forcedArmCount == null) baseParameters else baseParameters.copy(
        armCount = forcedArmCount.coerceIn(0, 8),
        secondaryArmCount = 0,
        // armCount = 0 时 armBoost 必须为 0（GalaxyParameters 的不变式）：
        // 否则会画出一条"没有对应臂数"的亮弧。早型星系在配方里也是这么处理的。
        armBoost = if (forcedArmCount <= 0) 0.0 else baseParameters.armBoost,
        armYoungStarBoost = if (forcedArmCount <= 0) 0.0 else baseParameters.armYoungStarBoost,
        // 0 臂时也要去掉臂刺 / 羽毛：否则诊断图里会剩下一撮没有主臂的刻丝。
        features = if (forcedArmCount <= 0) {
            baseParameters.features.filterNot { it.kind == GalaxyFeatureKind.ARM_BRANCH }
        } else {
            baseParameters.features
        },
    )
    /*
     * 尘埃吸收系数：`--dust-tau` 直接改这个值，`--no-extinction` 把它设成 0。
     *
     * 为什么要能从命令行改：判断"旋臂为什么像黑线"必须做 A/B（有尘埃 / 无尘埃）对比，
     * 否则只能靠感觉调参，调完也不知道是尘埃压暗了旋臂，还是旋臂本身不够亮。
     */
    val dustTauOverride = options.double("--dust-tau")
    val extinction = when {
        options.string("--no-extinction") != null -> 0.0
        dustTauOverride != null -> dustTauOverride
        else -> baseParameters.dustTauPerKpc
    }
    val parameters = armOverridden.copy(dustTauPerKpc = extinction)
    val model = GalaxyModel(parameters)
    val camera = cameraSettings.buildCamera(width, height)
    val renderer = GalaxySceneRenderer(model, camera, sceneOptions)

    val subject = when {
        catalogueId != null -> catalogueId.lowercase()
        requestedShape != null -> requestedShape.name.lowercase()
        else -> "milkyway"
    }
    println(
        "galaxy-scene：$subject seed=$seed ${width}x$height 距离=${cameraSettings.distanceKpc} kpc " +
            "仰角=${cameraSettings.inclinationDegrees}° 方位=${cameraSettings.azimuthDegrees}° fov=${cameraSettings.verticalFovDegrees}°",
    )
    println(
        "  旋臂=${parameters.armCount} 主 + ${parameters.secondaryArmCount} 次" +
            (forcedArmCount?.let { "（--arms $it 覆盖）" } ?: ""),
    )
    println("  宏观结构：${GalaxyStructureFactory.summary(parameters.features)}")
    println(
        "  恒星=${sceneOptions.diskStarCount + sceneOptions.bulgeStarCount} " +
            "亮星=${sceneOptions.brightArmStarCount} 尘埃团块=${sceneOptions.dustCloudCount} 步进=${sceneOptions.marchSteps}",
    )
    val result = renderer.render()
    println(
        "  完成：星点=${result.starCount}（亮星=${result.brightStarCount}） 光点=${result.spriteCount} " +
            "平均σ=%.2f px".format(result.meanSigmaPixels),
    )
    println(
        "  耗时：弥散 %.1f s，粒子 %.1f s，合计 %.1f s".format(
            result.diffuseSeconds,
            result.particleSeconds,
            result.totalSeconds,
        ),
    )

    // 换了观看对象就换文件名前缀，否则会覆盖银河系的主视觉图。
    val subjectTag = if (catalogueId != null || requestedShape != null) "-$subject" else ""
    val baseName = "galaxy-scene$subjectTag-seed$seed-${width}x$height" +
        (options.string("--tag")?.let { "-$it" } ?: "")
    val directory = outDir()
    val imagePath = directory.resolve("$baseName.png")
    result.buffer.writePng(imagePath)
    val metrics = result.buffer.metrics()
    Files.writeString(
        directory.resolve("metrics-$baseName.md"),
        galaxySceneMetricsMarkdown(
            result = result,
            metrics = metrics,
            command = "galaxy-scene --width $width --height $height --seed $seed " +
                (catalogueId?.let { "--catalogue $it " } ?: "") +
                (requestedShape?.let { "--shape ${it.name.lowercase()} " } ?: "") +
                (if (options.flag("--no-features")) "--no-features " else "") +
                "--distance ${cameraSettings.distanceKpc} --inclination ${cameraSettings.inclinationDegrees} " +
                "--azimuth ${cameraSettings.azimuthDegrees} --fov ${cameraSettings.verticalFovDegrees} " +
                "--roll ${cameraSettings.rollDegrees} --steps ${sceneOptions.marchSteps}",
            parameters = parameters,
            sceneOptions = sceneOptions,
        ),
        Charsets.UTF_8,
    )
    println("  图：$imagePath")
    println("  指标：${metrics.summary()}")
    galaxySceneWarnings(result, metrics).forEach { println("  注意：$it") }
    return 0
}

/**
 * `galaxy-probe`：不渲染，只打印"旋臂 / 暗纹"的几何与光学量。
 *
 * 为什么需要它：判断"旋臂是亮带还是黑线"必须看两个数——
 * 臂脊处的透射率（暗纹有没有压上去）与臂脊 / 臂间的发光比（亮带够不够亮）。
 * 只靠看图很容易被星点与泛光误导。
 */
private fun galaxyProbe(arguments: List<String>): Int {
    val options = parseOptions(arguments)
    val seed = options.long("--seed") ?: 7L
    val radiusKpc = options.double("--radius") ?: 9.0
    val parameters = GalaxyParameters.milkyWay(seed)
    val model = GalaxyModel(parameters)

    var armAngle = 0.0
    var armWeight = 0.0
    var gapAngle = 0.0
    var gapWeight = 1.0
    var laneAngle = 0.0
    var laneWeight = 0.0
    for (index in 0 until 1440) {
        val angle = Math.toRadians(index * 0.25)
        val weight = model.armProfile(radiusKpc, angle)
        if (weight > armWeight) { armWeight = weight; armAngle = angle }
        if (weight < gapWeight) { gapWeight = weight; gapAngle = angle }
        val lane = model.dustArmProfile(radiusKpc, angle)
        if (lane > laneWeight) { laneWeight = lane; laneAngle = angle }
    }

    /** 垂直于盘面的视线：积分发光与尘埃光学深度。 */
    fun probe(angle: Double): String {
        val x = radiusKpc * kotlin.math.cos(angle)
        val z = radiusKpc * kotlin.math.sin(angle)
        val emissivity = DoubleArray(3)
        val steps = 900
        val halfHeight = 3.0
        val stepSize = 2.0 * halfHeight / steps
        var opticalDepth = 0.0
        for (step in 0 until steps) {
            val y = -halfHeight + (step + 0.5) * stepSize
            model.accumulateEmissivity(x, y, z, emissivity, stepSize)
            opticalDepth += model.dustDensity(x, y, z) * stepSize * parameters.dustTauPerKpc
        }
        val luminance = 0.2126 * emissivity[0] + 0.7152 * emissivity[1] + 0.0722 * emissivity[2]
        val transmission = kotlin.math.exp(-opticalDepth)
        val blueRatio = if (emissivity[0] > 0) emissivity[2] / emissivity[0] else 0.0
        return "透射率=%.3f 光学深度=%.2f 发光=%.5f 含尘埃发光=%.5f 蓝/红=%.2f".format(
            transmission, opticalDepth, luminance, luminance * transmission, blueRatio,
        )
    }

    println("galaxy-probe：seed=$seed R=%.1f kpc（螺距 %.1f°，暗纹偏移 %.1f°）".format(
        radiusKpc, parameters.armPitchDegrees, parameters.dustArmOffsetDegrees,
    ))
    println("  臂脊（θ=%.1f°）：权重=%.2f %s".format(Math.toDegrees(armAngle), armWeight, probe(armAngle)))
    println("  臂间（θ=%.1f°）：权重=%.2f %s".format(Math.toDegrees(gapAngle), gapWeight, probe(gapAngle)))
    println("  暗纹（θ=%.1f°）：权重=%.2f %s".format(Math.toDegrees(laneAngle), laneWeight, probe(laneAngle)))
    return 0
}

/**
 * 星系场景专用的异常提示。
 *
 * 不能套用天球的阈值：星系照片本来就该有亮核、暗背景、大面积尘埃，
 * 这里只检查四件事——有没有真的画出星点、会不会糊成一片、是否过曝、色相是否单一。
 */
private fun galaxySceneWarnings(
    result: com.spacetraveler.predev.sky.galaxy.GalaxySceneResult,
    metrics: RenderMetrics,
): List<String> = buildList {
    if (result.brightStarCount < 500) add("亮星 < 500：星点可能被叠成一片糊光，检查 --gain 与星点数")
    if (result.meanSigmaPixels > 1.8) add("星点平均 σ > 1.8 px：星点偏糊，检查 --gain（过亮会撑大 PSF）")
    if (metrics.saturatedPixelRatio > 0.030) add("饱和像素比 > 3%：核心过曝面积过大")
    if (metrics.meanLuminance < 0.004) add("平均亮度 < 0.004：整张图可能过暗，检查曝光")
    if (metrics.contrastStdDev < 0.030) add("对比度 < 0.030：盘面与星点之间缺少层次")
    if (metrics.hueBucketsCovered <= 3) add("色相覆盖 ≤ 3 桶：缺少蓝色年轻星 / 粉色 HII / 暖色核球的对比")
}

/** 星系场景的指标 md。 */
private fun galaxySceneMetricsMarkdown(
    result: com.spacetraveler.predev.sky.galaxy.GalaxySceneResult,
    metrics: RenderMetrics,
    command: String,
    parameters: GalaxyParameters,
    sceneOptions: GalaxySceneOptions,
): String = buildString {
    appendLine("# 星系外部视角渲染指标")
    appendLine()
    appendLine("- 命令：`$command`")
    appendLine("- 尺寸：${result.buffer.width}×${result.buffer.height}")
    appendLine("- 像素指纹：`${result.buffer.fingerprint()}L`（同参数应完全一致）")
    appendLine("- 参照：银河系一类**棒旋星系**（盘 + 棒 + 核球 + 对数螺旋臂 + 尘埃带），不是星表投影")
    appendLine()
    appendLine("## 结构参数")
    appendLine()
    appendLine("| 参数 | 值 |")
    appendLine("| --- | --- |")
    appendLine("| 盘标长 / 标高 | ${parameters.diskScaleLengthKpc} / ${parameters.diskScaleHeightKpc} kpc |")
    appendLine("| 盘半径 | ${parameters.diskRadiusKpc} kpc |")
    appendLine("| 棒半长 / 半宽 | ${parameters.barHalfLengthKpc} / ${parameters.barHalfWidthKpc} kpc，方位 ${parameters.barAngleDegrees}° |")
    appendLine("| 核球有效半径 | ${parameters.bulgeEffectiveRadiusKpc} kpc，压扁 ${parameters.bulgeFlattening} |")
    appendLine("| 旋臂 | ${parameters.armCount} 主 + ${parameters.secondaryArmCount} 次，螺距 ${parameters.armPitchDegrees}° |")
    appendLine("| 尘埃标高 / 吸收系数 | ${parameters.dustScaleHeightKpc} kpc / ${parameters.dustTauPerKpc} 每 kpc |")
    appendLine()
    appendLine("## 宏观结构（主旋臂之外）")
    appendLine()
    if (parameters.features.isEmpty()) {
        appendLine("- 无附加结构（只有盘 / 棒 / 核球 / 主次旋臂）")
    } else {
        appendLine("| 类别 | 科学构造 | 来源 | 依据 |")
        appendLine("| --- | --- | --- | --- |")
        parameters.features.forEach { feature ->
            appendLine(
                "| ${feature.kind.label} | ${feature.variant} | ${feature.source.label} | ${feature.reference} |",
            )
        }
    }
    appendLine()
    appendLine("## 天体数量")
    appendLine()
    appendLine("| 项 | 值 |")
    appendLine("| --- | --- |")
    appendLine("| 星点 | ${result.starCount} |")
    appendLine("| 其中峰亮度 > 0.45 的亮星 | ${result.brightStarCount} |")
    appendLine("| 全部光点（含 HII / 球状星团 / 卫星星系） | ${result.spriteCount} |")
    appendLine("| HII 区 | ${result.hiiCount} |")
    appendLine("| 尘埃团块 | ${result.dustCloudCount} |")
    appendLine("| 星点平均 PSF σ | %.2f px |".format(result.meanSigmaPixels))
    appendLine("| 弥散光步进 | ${sceneOptions.marchSteps} 次 / 像素 |")
    appendLine()
    appendLine("## 客观指标")
    appendLine()
    appendLine("| 指标 | 值 |")
    appendLine("| --- | --- |")
    appendLine("| 平均亮度 | %.5f |".format(metrics.meanLuminance))
    appendLine("| 对比度（亮度标准差） | %.5f |".format(metrics.contrastStdDev))
    appendLine("| 饱和像素比 | %.5f |".format(metrics.saturatedPixelRatio))
    appendLine("| 色相桶覆盖 | ${metrics.hueBucketsCovered}/12 |")
    appendLine()
    appendLine("## 耗时")
    appendLine()
    appendLine("| 阶段 | 秒 |")
    appendLine("| --- | --- |")
    appendLine("| 弥散光步进 | %.2f |".format(result.diffuseSeconds))
    appendLine("| 尘埃 + 粒子 | %.2f |".format(result.particleSeconds))
    appendLine("| 合计 | %.2f |".format(result.totalSeconds))
    appendLine()
    val warnings = galaxySceneWarnings(result, metrics)
    appendLine("## 提示")
    appendLine()
    if (warnings.isEmpty()) appendLine("- 无明显异常。注意：星点平均 σ 与亮星数是判断「有没有粒子感」的直接指标。")
    else warnings.forEach { appendLine("- $it") }
}

/**
 * `flight-demo`：打开交互窗口。
 *
 * 渲染是纯 CPU 软件渲染，和离线帧用同一套 [FlightRenderer] / [FlightSimulation]，
 * 所以窗口里看到的就是离线产物里的同一套规则。
 */
private fun flightDemo(arguments: List<String>): Int {
    val options = parseOptions(arguments)
    // 交互窗口默认 640×360：纯 CPU 软件渲染，再大就只能跑个位数帧率。
    // 要评审画质请用 flight-frames 出 800×450 的离线帧。
    val width = options.int("--width") ?: 640
    val height = options.int("--height") ?: 360
    val seed = options.long("--seed") ?: 7L
    val mode = SkyTransitionMode.parse(options.string("--mode") ?: SkyTransitionMode.PHYSICAL.commandName)
    val faceSize = options.int("--face") ?: 256
    val fov = options.double("--fov") ?: 62.0
    val starRange = options.double("--range") ?: 320.0
    val routeName = options.string("--route") ?: "corridor"
    val galaxyGain = options.double("--galaxy-gain") ?: SkyEnvironmentBaker.DEFAULT_FLIGHT_GALAXY_GAIN
    val galaxyCount = (options.int("--galaxies") ?: 5).coerceIn(1, 24)
    val skyFaceSize = options.int("--sky-face") ?: 128
    val worldGalaxyGain = options.double("--world-gain") ?: 1.2

    println("flight-demo：seed=$seed mode=${mode.commandName} route=$routeName ${width}x$height face=$faceSize range=$starRange galaxy-gain=$galaxyGain")
    println("  正在烘焙弥散天（立方体 6 面）…")
    val voidSky = SkyEnvironmentBaker.bake(SkyEnvironmentKind.VOID, seed, faceSize, 1, galaxyGain)
    val galaxySky: BakedCube
    val approach: FlightApproach
    if (routeName.equals("corridor", ignoreCase = true)) {
        println("  生成走廊：$galaxyCount 颗世界星系…")
        val corridor = GalaxyCorridor.generate(
            seed = seed,
            count = galaxyCount,
            originLightYears = FlightSimulation.initialCamera().positionLightYears,
        )
        println("  烘焙每颗星系的内部天空（face=$skyFaceSize）与贴片…")
        val scene = CorridorScene.bake(
            corridor = corridor,
            seed = seed,
            skyFaceSize = skyFaceSize,
            galaxyBrightnessGain = galaxyGain,
        )
        for (galaxy in corridor.galaxies) {
            println("    ${galaxy.id}  r=%,.0f ly  进入半径=%,.0f ly  ${galaxy.armSummary}".format(
                galaxy.diskRadiusLightYears, galaxy.skyEntryRadiusLightYears,
            ))
        }
        approach = FlightApproach.corridor(scene)
        // 走廊路线的"默认天"就是虚空：默认状态是星系之间，不是银河盘里。
        galaxySky = voidSky
    } else {
        galaxySky = SkyEnvironmentBaker.bake(SkyEnvironmentKind.GALAXY, seed, faceSize, 1, galaxyGain)
        approach = FlightApproach.leaveGalaxy()
    }
    println("  烘焙完成，打开窗口。")
    com.spacetraveler.predev.sky.flight.FlightDemoApp.launch(
        seed = seed,
        initialMode = mode,
        galaxySky = galaxySky,
        voidSky = voidSky,
        internalWidth = width,
        internalHeight = height,
        verticalFovDegrees = fov,
        starRangeLightYears = starRange,
        worldGalaxyGain = worldGalaxyGain,
        approach = approach,
    )
    return 0
}

/** 离线帧左上角的 HUD：让联系表上的每一帧都能独立读懂。 */
private fun drawFlightHud(image: BufferedImage, lines: List<String>) {
    val graphics = image.createGraphics()
    try {
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        val fontSize = max(11, image.height / 34)
        graphics.font = Font("Monospaced", Font.PLAIN, fontSize)
        val metrics = graphics.fontMetrics
        val padding = max(6, fontSize / 2)
        val boxWidth = lines.maxOf { metrics.stringWidth(it) } + padding * 2
        val boxHeight = metrics.height * lines.size + padding * 2
        graphics.color = Color(0, 0, 0, 150)
        graphics.fillRoundRect(8, 8, boxWidth, boxHeight, 10, 10)
        graphics.color = Color(226, 236, 255)
        lines.forEachIndexed { index, line ->
            graphics.drawString(line, 8 + padding, 8 + padding + metrics.ascent + index * metrics.height)
        }
    } finally {
        graphics.dispose()
    }
}

/** 等比缩略图。 */
private fun makeThumbnail(image: BufferedImage, targetWidth: Int): BufferedImage {
    val scale = targetWidth.toDouble() / image.width
    val targetHeight = max(1, (image.height * scale).toInt())
    val thumbnail = BufferedImage(targetWidth, targetHeight, BufferedImage.TYPE_INT_RGB)
    val graphics = thumbnail.createGraphics()
    try {
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        graphics.drawImage(image, 0, 0, targetWidth, targetHeight, null)
    } finally {
        graphics.dispose()
    }
    return thumbnail
}

/** 把若干缩略图排成联系表；每格上方一行标签，方便对比不同时间点。 */
private fun writeContactSheet(thumbnails: List<Pair<BufferedImage, String>>, columns: Int, path: Path) {
    if (thumbnails.isEmpty()) return
    val gap = 10
    val labelHeight = 20
    val cellWidth = thumbnails.first().first.width
    val cellHeight = thumbnails.first().first.height + labelHeight
    val rows = (thumbnails.size + columns - 1) / columns
    val sheetWidth = columns * cellWidth + (columns + 1) * gap
    val sheetHeight = rows * cellHeight + (rows + 1) * gap
    val sheet = BufferedImage(sheetWidth, sheetHeight, BufferedImage.TYPE_INT_RGB)
    val graphics = sheet.createGraphics()
    try {
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        graphics.color = Color(8, 10, 14)
        graphics.fillRect(0, 0, sheetWidth, sheetHeight)
        graphics.font = Font("Monospaced", Font.PLAIN, 12)
        val labelMetrics = graphics.fontMetrics
        thumbnails.forEachIndexed { index, (thumbnail, label) ->
            val column = index % columns
            val row = index / columns
            val x = gap + column * (cellWidth + gap)
            val y = gap + row * (cellHeight + gap)
            graphics.drawImage(thumbnail, x, y, null)
            graphics.color = Color(190, 210, 235)
            graphics.drawString(label, x, y + thumbnail.height + labelMetrics.ascent + 3)
        }
    } finally {
        graphics.dispose()
    }
    Files.createDirectories(path.parent)
    check(ImageIO.write(sheet, "png", path.toFile())) { "联系表编码失败：$path" }
}

/**
 * 一帧的输入快照。
 *
 * 两条路线（飞出银河 / 走廊）的"时间 → 相机"来源不同，但渲染器只认这一份结构，
 * 所以 HUD、指标表、目录命名都只写一遍。
 *
 * @param timeSeconds 场景时间（秒）
 * @param camera 当前相机
 * @param previousCamera 上一帧相机（流星条用）
 * @param tick 切换机结果（走廊路线下只用到 cover / epoch）
 * @param speedLightYearsPerSecond 当前速度
 * @param distanceFromAnchorLightYears 到"锚点"的距离：旧路线是银心，走廊路线是最近的星系
 * @param deck 走廊路线的天球混合结果；旧路线为 `null`
 */
private class FlightFrameSample(
    val timeSeconds: Double,
    val camera: FlightCamera,
    val previousCamera: FlightCamera,
    val tick: SkyTransitionTick,
    val speedLightYearsPerSecond: Double,
    val distanceFromAnchorLightYears: Double,
    val deck: GalaxyDeckTick?,
)

/**
 * `flight-frames` 的逐帧来源。
 *
 * 为什么把两条路线收在一个类里：走廊路线是**逐帧推进**的（速度会在星系附近自动变化，
 * 没有闭式解），旧路线是解析轨迹。两者都必须支持 `--start` 快进与固定步长，
 * 否则闪光 / 换天那一帧会被跳过。
 */
private class FlightFrameSampler(
    private val scenario: LeaveGalaxyScenario?,
    private val transition: SkyRangeTransition,
    private val corridorSimulation: FlightSimulation?,
) {

    /** 快进 [frames] 帧；必须与正式渲染同一步长。 */
    fun skip(frames: Int, fps: Int) {
        val simulation = corridorSimulation
        if (simulation != null) {
            repeat(frames) { simulation.advance(1.0 / fps) }
            return
        }
        val scripted = scenario ?: error("两条路线都没有：scenario 与 corridorSimulation 不能同时为空")
        for (index in 0 until frames) {
            val time = index.toDouble() / fps
            transition.update(scripted.stateAt(time).distanceFromAnchorLightYears, 1.0 / fps)
        }
    }

    /** 取第 [index] 帧；走廊路线会消耗一次推进，所以必须**按顺序**调用。 */
    fun sample(index: Int, fps: Int): FlightFrameSample {
        val time = index.toDouble() / fps
        val simulation = corridorSimulation
        if (simulation != null) {
            val previousCamera = simulation.camera
            simulation.advance(1.0 / fps)
            return FlightFrameSample(
                timeSeconds = time,
                camera = simulation.camera,
                previousCamera = previousCamera,
                tick = simulation.lastTick,
                speedLightYearsPerSecond = simulation.speedLightYearsPerSecond,
                distanceFromAnchorLightYears = simulation.deckTick.distanceLightYears
                    .takeIf { it.isFinite() && it < Double.MAX_VALUE }
                    ?: simulation.camera.positionLightYears.length(),
                deck = simulation.deckTick,
            )
        }
        val scripted = scenario ?: error("两条路线都没有：scenario 与 corridorSimulation 不能同时为空")
        val state = scripted.stateAt(time, time - 1.0 / fps)
        return FlightFrameSample(
            timeSeconds = time,
            camera = state.camera,
            previousCamera = state.previousCamera,
            tick = transition.update(state.distanceFromAnchorLightYears, 1.0 / fps),
            speedLightYearsPerSecond = state.speedLightYearsPerSecond,
            distanceFromAnchorLightYears = state.distanceFromAnchorLightYears,
            deck = null,
        )
    }
}

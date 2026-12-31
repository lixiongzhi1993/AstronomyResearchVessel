import java.security.MessageDigest
import java.util.Properties
import javax.imageio.ImageIO
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose.compiler)
}

// Android 允许应用省略图标，PICO 的分层元数据也可被静默移除。所有构建类型共用这组资源。
val verifyLauncherIcons by tasks.registering {
    group = "verification"
    description = "检查 SpaceTraveler 的 Android 启动图标和 PICO 分层图标"
    val main = layout.projectDirectory.dir("src/main")
    val manifest = main.file("AndroidManifest.xml").asFile
    val arrays = main.file("res/values/drawables_3d.xml").asFile
    val launcher = main.file("res/mipmap-xxxhdpi/ic_spatial_launcher.png").asFile
    // 前景在前，背景在后。每一层的 SDF 必须与对应的颜色图处于同一位置。
    val layers = listOf("icon_3d_layer_1", "icon_3d_layer_0")
    val distances = listOf("icon_3d_sdf_1", "icon_3d_sdf_0")
    val images = listOf(launcher) + (layers + distances).map { main.file("res/drawable/$it.png").asFile }
    inputs.files(manifest, arrays, images)

    doLast {
        val xml = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }.newDocumentBuilder()
        val androidNs = "http://schemas.android.com/apk/res/android"
        val app = xml.parse(manifest).getElementsByTagName("application").item(0) as Element
        for (attr in listOf("icon", "roundIcon")) {
            check(app.getAttributeNS(androidNs, attr) == "@mipmap/ic_spatial_launcher") {
                "AndroidManifest.xml 中 android:$attr 必须引用 @mipmap/ic_spatial_launcher"
            }
        }
        val resources = xml.parse(arrays).documentElement
        fun Element.entries(tag: String): List<Element> {
            val nodes = getElementsByTagName(tag)
            return List(nodes.length) { nodes.item(it) as Element }
        }
        fun checkLayers(key: String, name: String, expected: List<String>) {
            val meta = app.entries("meta-data").singleOrNull { it.getAttributeNS(androidNs, "name") == key }
            check(meta?.getAttributeNS(androidNs, "resource") == "@array/$name") {
                "AndroidManifest.xml 中 $key 必须引用 @array/$name"
            }
            val array = resources.entries("array").singleOrNull { it.getAttribute("name") == name }
            check(array?.entries("item")?.map { it.textContent.trim() } == expected.map { "@drawable/$it" }) {
                "drawables_3d.xml 中 $name 必须按前景、背景顺序引用 $expected"
            }
        }
        checkLayers("icon.3d.list", "icon_3d_list", layers)
        checkLayers("icon.sdf.list", "icon_sdf_list", distances)
        for (file in images) {
            check(file.isFile && file.length() > 0) { "应用图标文件 $file 缺失或为空" }
            val image = ImageIO.read(file)
            check(image != null && image.width == 1024 && image.height == 1024) {
                "应用图标 $file 必须为可读取的 1024 × 1024 图片"
            }
            if (file == launcher) {
                // 圆角图标四角透明，中心必须可见，防止用全透明占位图打包。
                val edges = listOf(0, image.width - 1)
                val clearCorners = edges.all { x -> edges.all { y -> image.getRGB(x, y) ushr 24 == 0 } }
                check(clearCorners && image.getRGB(512, 512) ushr 24 == 255) {
                    "启动图标 $file 必须保留透明四角和不透明的中心"
                }
            }
        }
    }
}

tasks.named("preBuild") { dependsOn(verifyLauncherIcons) }

// 用当前变体编译出的唱片编解码器制片。工具只在构建机运行，原始 MP3 不作为散文件进包。
abstract class GenerateEarthRecord : JavaExec() {
    @get:OutputDirectory
    abstract val assetDirectory: DirectoryProperty
}

val recordToolRuntime by configurations.creating
dependencies { recordToolRuntime(kotlin("stdlib")) }

// 开场音乐作为游戏资源随包发布，原版 MP3 直接复制，避免二次编码。
abstract class GenerateOpeningMusic : Sync() {
    @get:OutputDirectory
    abstract val assetDirectory: DirectoryProperty
}

androidComponents.onVariants { variant ->
    val suffix = variant.name.replaceFirstChar { it.uppercase() }
    val openingMusic = tasks.register<GenerateOpeningMusic>("generate${suffix}OpeningMusic") {
        val original = rootProject.file("docs/musics/earth/cc-by/Scott Buckley - Age of Wonder.mp3")
        inputs.file(original)
        from(original) {
            into("opening")
            rename { "age_of_wonder.mp3" }
        }
        val launchTracks = listOf(
            "Kevin MacLeod - Arcadia.mp3",
            "Scott Buckley - The Miracle of Flight.mp3",
            "Scott Buckley - Wayfarer.mp3",
        )
        for (name in launchTracks) {
            val track = rootProject.file("docs/musics/startsence/$name")
            inputs.file(track)
            from(track) { into("opening/launch") }
        }
        into(assetDirectory)
    }
    variant.sources.assets?.addGeneratedSourceDirectory(openingMusic, GenerateOpeningMusic::assetDirectory)
    val generated = tasks.register<GenerateEarthRecord>("generate${suffix}EarthRecord") {
        val tool = rootProject.file("tools/musicbox/BuildEarthRecord.java")
        val tracks = rootProject.file("docs/musics")
        val assets = file("src/main/assets")
        inputs.files(tool, rootProject.file("tools/musicbox/earth-tracks.tsv"))
        inputs.files(tracks.resolve("cc0"), tracks.resolve("cc-by"))
        inputs.files(assets.resolve("planet-v1/721619-global.jpg"), assets.resolve("earth/height_2048.png"))
        inputs.file(assets.resolve("musicbox/SOURCE.md"))
        classpath(tasks.named<KotlinCompile>("compile${suffix}Kotlin").flatMap { it.destinationDirectory }, recordToolRuntime)
        mainClass.set(tool.absolutePath)
        jvmArgs("-Dfile.encoding=UTF-8", "-Djava.awt.headless=true")
        args(rootProject.projectDir)
        doFirst { args(assetDirectory.get().asFile) }
    }
    variant.sources.assets?.addGeneratedSourceDirectory(generated, GenerateEarthRecord::assetDirectory)
    tasks.matching { it.name == "test${suffix}UnitTest" }.configureEach {
        inputs.dir(generated.flatMap { it.assetDirectory })
        (this as Test).systemProperty("musicbox.assets", generated.get().assetDirectory.get().asFile)
    }
}

android {
    namespace = "com.spacetraveler"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.spacetraveler"
        // 新增构建类型默认关闭诊断。只允许下面明确选择的开发变体开启。
        buildConfigField("boolean", "ENABLE_DIAGNOSTICS", "false")
        minSdk = 35
        targetSdk = 35
        versionCode = 17
        versionName = "1.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables { useSupportLibrary = true }
        ndk { abiFilters.add("arm64-v8a") }

        // PICO 开发者平台给本应用分配的 APP ID：PPS 语音识别初始化时交给 Matrix
        // `get_platform_configuration` 换 asr 配置（官方《语音转文字》的硬要求）。
        // 取值顺序：`-PpvrAppId=…` → `local.properties` 的 `pvr.app.id` → 空串。
        // 留空也照常构建与运行（真机上 Matrix 可能按包名下发配置，这一点由
        // `PpsSpeechInput` 的初始化结果回答；`bird mic status` 会显示 appId 读到了什么）。
        manifestPlaceholders["pvrAppId"] = (findProperty("pvrAppId") as String?)
            ?: (pvrAppIdFromLocalProperties() ?: "")
    }

    androidResources { noCompress += listOf("bundle") }

    // Only the separately requested local headset pilot carries the offline companion.
    providers.gradleProperty("arvHeadsetBundle").orNull?.let { location ->
        val root = file(location)
        val apk = root.resolve("assets/headset/GameNative.apk")
        val signer = root.resolve("cert.sha256").readText().trim().lowercase()
        require(signer.matches(Regex("[a-f0-9]{64}")) && apk.isFile)
        val digest = MessageDigest.getInstance("SHA-256")
        apk.inputStream().buffered().use { stream ->
            val block = ByteArray(128 * 1024)
            while (true) {
                val count = stream.read(block)
                if (count < 0) break
                digest.update(block, 0, count)
            }
        }
        val checksum = digest.digest().joinToString("") { "%02x".format(it) }
        require(checksum == root.resolve("apk.sha256").readText().trim().lowercase())
        androidResources.noCompress += "apk"
        sourceSets.getByName("release") {
            manifest.srcFile("src/headset/AndroidManifest.xml")
            assets.srcDir(root.resolve("assets"))
        }
        buildTypes.getByName("release") {
            manifestPlaceholders["arvHeadsetPins"] = "v1:$signer:$checksum"
        }
    }

    buildTypes {
        debug {
            buildConfigField("boolean", "ENABLE_DIAGNOSTICS", "true")
            // 模拟器是 x86_64（实测 `ro.product.cpu.abi = x86_64`），而真机是 arm64-v8a。
            // GeckoView 的 `omni` 包两种 ABI 都带，这里按构建类型裁：debug 两种都装，
            // release 只留 arm64-v8a（包体小一半以上）。
            ndk { abiFilters.add("x86_64") }
        }
        release {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        // 真机性能取证专用构建（2026-12-11）。
        //
        // 为什么必须有它：debug 构建是 `debuggable`，ART 对 debuggable 应用**拒绝做 AOT 优化**
        // —— 实测在设备上 `cmd package compile -m speed -f` 返回 Success，但 dexopt 状态仍是
        // `verify`（`reason=cmdline`），所有 Kotlin 热循环跑在解释器 / 低阶 JIT 里，
        // T2 光栅实测 78 µs/纹素（同一算法在宿主 JVM 只有 3.4 µs/纹素，差 23 倍）。
        // 这个构建非 debuggable、不混淆（日志与栈可读）、用 debug 签名以便 `adb install`，
        // 专门用来回答"发版后到底几帧"。
        create("perf") {
            initWith(getByName("release"))
            buildConfigField("boolean", "ENABLE_DIAGNOSTICS", "true")
            isMinifyEnabled = false
            isDebuggable = false
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
            ndk { abiFilters.add("arm64-v8a") }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    kotlinOptions { jvmTarget = "11" }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources {
        // `.glb` 不压缩：平台加载资产时走 mmap（`Entity.load(AssetFileDescriptor, …)` 用
        // `MappedByteBuffer`），被 zip 压缩后只能整块解压进 Java 堆，既慢又占内存。
        // 与 ADR-0014 §2.2 对 `.bundle` / `.usdz` / `.ktx` 的处理一致。
        noCompress += "glb"
        // `.mp4` 不压缩：多媒体样例片源走 `AssetManager.openFd(...)`（要 seek 到文件偏移量），
        // 被 zip 压缩后 `openFd` 直接抛 `FileNotFoundException: This file can not be opened as
        // a file descriptor; it is probably compressed`。片源本来就已压缩，再压也没收益。
        noCompress += "mp4"
        noCompress += "mp3"
        // 天体唱片用 JPEG 封面，尾部含可定位的清单与音轨。首次收藏只读几个小条目。
        noCompress += "jpg"
    }

    testOptions {
        unitTests {
            // 让 `android.util.Log` 这类平台桩在 JVM 单测里返回默认值（`Log.i` 返回 0）而不是抛
            // "not mocked"。星表解析器（`StarCatalog.parse` / `DeepSkyCatalog.parse`）只把
            // Log 当输出通道、逻辑不依赖它，所以可以在本机跑字节级解码断言，不必起模拟器。
            isReturnDefaultValues = true
        }
    }

    packaging {
        resources {
            // SMB 客户端（smbj）会带 bouncycastle 与 jspecify，两者的多版本 jar 里都塞了
            // `META-INF/versions/9/OSGI-INF/MANIFEST.MF`。这份文件对运行时无用（只是 OSGi 元数据），
            // 但重复会让 `mergeDebugJavaResource` 直接失败（2026-12-07 实测）。
            excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
            // 同类多版本残留：签名文件与模块描述符，AGP 也会报重复。
            excludes += "META-INF/versions/**/module-info.class"
            excludes += "META-INF/*.SF"
            excludes += "META-INF/*.DSA"
            excludes += "META-INF/*.RSA"
        }
    }
}

// 把 Gradle 的 `-Dspacetraveler.perf=true` 传给单测 JVM。
//
// 用途只有一处：`SurfaceViewPreviewTest > 单帧光栅化成本在可接受量级` 量的是墙钟成本，
// 只在独占机器上有效，默认跳过（BUG-0143）。不转发的话 `-D` 只到 Gradle 守护进程，
// 测试里读到的永远是 null，"打开性能粗筛"这条命令会静默失效。
tasks.withType<Test>().configureEach {
    System.getProperty("spacetraveler.perf")?.let { systemProperty("spacetraveler.perf", it) }
    // 同理转发黑洞贴图预览的三个开关（`BlackHoleVisualPreviewTest`）。
    // 不用环境变量：Gradle 守护进程是在设置变量之前起的，测试 JVM 读到的是旧环境，
    // 预览会静默跳过，看起来像"跑过了但没图"。
    listOf(
        "blackhole.preview.dir",
        "blackhole.preview.size",
        "blackhole.preview.inclinations",
    ).forEach { key -> System.getProperty(key)?.let { systemProperty(key, it) } }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(platform(libs.spatial.bom))
    implementation(libs.spatial.core)
    // 预编译的 editor-asset.bundle 随 main 发布，ladder-asset.bundle 仅打入 debug。
    implementation(libs.spatial.ui.platform)
    implementation(libs.spatial.ui.foundation)
    implementation(libs.spatial.ui.design)
    implementation(libs.spatial.sense)
    implementation(libs.spatial.tracking)
    // 网页引擎（MPL-2.0，可商用）。唯一用途：把网页渲染进我们自己的 Surface。
    // 不引 `GeckoView` 控件路径 —— 本项目 UI 是 PICO Spatial UI，没有 androidx viewinterop，
    // 控件塞不进来；走 `GeckoDisplay.surfaceChanged(SurfaceInfo)` 这条官方"无控件"入口。
    implementation(libs.geckoview)

    // 显式启用的播放器对照实验，不进入常规 Perf、Debug 或 Release。
    if (providers.gradleProperty("mediaLab").orNull == "true") {
        add("perfImplementation", "androidx.media3:media3-exoplayer:1.5.1")
        add("perfImplementation", "androidx.startup:startup-runtime:1.1.1")
        android.sourceSets.getByName("perf").apply {
            java.srcDir("src/mediaLab/java")
            manifest.srcFile("src/mediaLab/AndroidManifest.xml")
        }
    }
    // 网络磁盘（SMB2/3）：播放 NAS / Windows 共享上的视频。见 `libs.versions.toml` 的许可证说明。
    implementation(libs.smbj)
    // 平台语音识别（PPS Speech Pack）：宠物蜂鸟「啾啾」的 STT 主路径。
    // **只能真机用**（引擎在系统 Matrix 应用里）；模拟器上初始化失败会自动退回系统通道，
    // 所以它可以无条件进包 —— 它不会让模拟器起不来。见 `companion/adapter/PpsSpeechInput`。
    implementation(libs.pps.speech)
    implementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.annotation)
    implementation(libs.androidx.appcompat)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}

// 平台自带 Compose，需排除 AOSP Compose 的同名模块，避免类重复
configurations.all {
    resolutionStrategy {
        exclude("androidx.compose.ui", "ui")
        exclude("androidx.compose.ui", "ui-graphics")
        exclude("androidx.compose.ui", "ui-text")
        exclude("androidx.compose.foundation", "foundation")
    }
}

/**
 * 从 `local.properties` 读 `pvr.app.id`（PICO 开发者平台分配给本应用的 APP ID）。
 *
 * 为什么放 `local.properties` 而不是 `gradle.properties`：这份 ID 与开发者账号绑定，
 * 提交进仓库会让别人的构建带上我们的 ID（而它只影响语音识别的初始化）。
 * 该文件已在 `.gitignore` 里；值形如 `pvr.app.id=1234567890`。
 *
 * @return APP ID；文件不存在 / 没配 / 空串时返回 `null`
 */
fun pvrAppIdFromLocalProperties(): String? {
    val file = rootProject.file("local.properties")
    if (!file.exists()) return null
    val properties = Properties()
    file.inputStream().use { properties.load(it) }
    return properties.getProperty("pvr.app.id")?.trim()?.takeIf { value -> value.isNotEmpty() }
}

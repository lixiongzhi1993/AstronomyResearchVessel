import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose.compiler)
}

// Spatial Tools 6.2.2 may leave packageDebugAssets/out empty after an incremental
// pack. Stage only the two named outputs, never cache files or probe bundles.
val stageSpatialDebug by tasks.registering(Sync::class) {
    dependsOn(":editor-asset:spatial_pack_task", ":ladder-asset:spatial_pack_task")
    from(project(":editor-asset").layout.buildDirectory.file("spatial/bundle/editor-asset.bundle"))
    from(project(":ladder-asset").layout.buildDirectory.file("spatial/bundle/ladder-asset.bundle"))
    into(layout.buildDirectory.dir("generated/spatialDebug"))
    doLast {
        for (file in listOf("editor-asset.bundle", "ladder-asset.bundle")) {
            check(destinationDir.resolve(file).length() > 0) { "Missing spatial asset $file" }
        }
    }
}

tasks.matching { it.name == "mergeDebugAssets" }.configureEach { dependsOn(stageSpatialDebug) }

android {
    // Optional, ignored output of tools/astronomy/stage_local.py.
    sourceSets.getByName("main").assets.srcDir(rootProject.file("artifacts/local-assets"))
    sourceSets.getByName("debug").assets.srcDir(layout.buildDirectory.dir("generated/spatialDebug"))
    namespace = "com.spacetraveler"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.spacetraveler"
        minSdk = 35
        targetSdk = 35
        versionCode = 1
        // 与 SDK BOM 同号，便于在设备上核对运行时版本
        versionName = libs.versions.spatialBom.get()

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

    androidResources { noCompress += listOf(".bundle") }

    buildTypes {
        debug {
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

    buildFeatures { compose = true }

    androidResources {
        // `.glb` 不压缩：平台加载资产时走 mmap（`Entity.load(AssetFileDescriptor, …)` 用
        // `MappedByteBuffer`），被 zip 压缩后只能整块解压进 Java 堆，既慢又占内存。
        // 与 ADR-0014 §2.2 对 `.bundle` / `.usdz` / `.ktx` 的处理一致。
        noCompress += "glb"
        // `.mp4` 不压缩：多媒体样例片源走 `AssetManager.openFd(...)`（要 seek 到文件偏移量），
        // 被 zip 压缩后 `openFd` 直接抛 `FileNotFoundException: This file can not be opened as
        // a file descriptor; it is probably compressed`。片源本来就已压缩，再压也没收益。
        noCompress += "mp4"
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
    // 空间资产模块：把 `editor-asset/src/main/res3d` 打成 `editor-asset.bundle`（见 KB 06 §4.0.3）。
    //
    // **必须用 `implementation`（两种构建类型都带）**：这份 bundle 从 2026-11-24 起承载**产品材质**
    // —— 行星表面（`PlanetSurfaceShaderSurface`）、穹顶（`ShaderDomeGpu`）、地形块
    // （`TerrainMeshPool`）、星系盘（`GalaxyDiskShader`）、房间遮挡（`RoomMeshOccluder`）
    // 全部从 `asset://editor-asset.bundle` 取材质。只在 debug 里给会让 release 包零材质，
    // 五条通路一起退化成 CPU / 顶点色（BUG-0352，2026-12-10 解包 release 包发现）。
    implementation(project(":editor-asset"))
    // 编译阶梯素材（14 份 20 万行 GLSL，约 5 MB）：纯调试素材，**只进 debug**。
    // 拆出去之后 release 的资产从 6.6 MB 降到约 1.5 MB，`spatialbundle pack` 也不必每次重编阶梯。
    // 用它的是 `debug/probe/surface/ShaderCompileLadder.kt`（`asset://ladder-asset.bundle`）。
    debugImplementation(project(":ladder-asset"))
    implementation(libs.spatial.ui.platform)
    implementation(libs.spatial.ui.foundation)
    implementation(libs.spatial.ui.design)
    implementation(libs.spatial.sense)
    implementation(libs.spatial.tracking)
    // 网页引擎（MPL-2.0，可商用）。唯一用途：把网页渲染进我们自己的 Surface。
    // 不引 `GeckoView` 控件路径 —— 本项目 UI 是 PICO Spatial UI，没有 androidx viewinterop，
    // 控件塞不进来；走 `GeckoDisplay.surfaceChanged(SurfaceInfo)` 这条官方"无控件"入口。
    implementation(libs.geckoview)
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

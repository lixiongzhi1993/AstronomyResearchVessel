plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose.compiler)
}

android {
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
    }

    androidResources { noCompress += listOf(".bundle") }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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
    }

    testOptions {
        unitTests {
            // 让 `android.util.Log` 这类平台桩在 JVM 单测里返回默认值（`Log.i` 返回 0）而不是抛
            // "not mocked"。星表解析器（`StarCatalog.parse` / `DeepSkyCatalog.parse`）只把
            // Log 当输出通道、逻辑不依赖它，所以可以在本机跑字节级解码断言，不必起模拟器。
            isReturnDefaultValues = true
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
    // **只在 debug 构建里生效**：这份 bundle 是验证 `ShaderGraphMaterial` 通道用的开图场景
    // （38 KB），不是产品资产；用 `implementation` 会让每个 release 包都常驻一条
    // `AssetBundle.load("asset://editor-asset.bundle")` 的可用路径 + 一份永远不用的资产。
    // 因此 `universe/adapter/MaterialProbe.kt` 的探针只能跑 debug 包：release 里没有这个 bundle。
    debugImplementation(project(":editor-asset"))
    implementation(libs.spatial.ui.platform)
    implementation(libs.spatial.ui.foundation)
    implementation(libs.spatial.ui.design)
    implementation(libs.spatial.sense)
    implementation(libs.spatial.tracking)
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

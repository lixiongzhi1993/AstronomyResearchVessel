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

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(platform(libs.spatial.bom))
    implementation(libs.spatial.core)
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

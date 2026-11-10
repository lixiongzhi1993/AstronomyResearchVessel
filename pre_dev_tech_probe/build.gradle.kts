// 技术调研子项目：只读地分析父项目源码 / 索引 / 运行日志。
//
// 与父项目对齐的部分：Kotlin 2.0.0（`gradle/libs.versions.toml` 的 `kotlin`）、JUnit 4。
// 不对齐的部分（刻意）：JVM 目标 21（桌面 JBR），不引入 Android / PICO Spatial SDK ——
// 本子项目的全部产出是**文本报告**，不需要设备、不需要模拟器。
plugins {
    kotlin("jvm") version "2.0.0"
    application
}

repositories {
    mavenCentral()
}

kotlin {
    // 桌面验证环境：Android Studio 自带 JBR 21（父项目 Android 侧是 jvmTarget 11，
    // 那是产物要求，不是语言/库能力要求）。
    jvmToolchain(21)
}

dependencies {
    // 解析父项目 docs/index/symbols.json。父项目用不到 JSON 库，这里就近选一个最普通的。
    implementation("com.google.code.gson:gson:2.11.0")
    testImplementation("junit:junit:4.13.2")
}

application {
    mainClass.set("com.spacetraveler.predev.techprobe.MainKt")
    // 控制台中文在这台机器上默认按 GBK 解码，显式固定 UTF-8，避免报告里的中文变成乱码。
    applicationDefaultJvmArgs = listOf("-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8")
}

tasks.test {
    useJUnit()
    testLogging { events("passed", "failed", "skipped") }
}

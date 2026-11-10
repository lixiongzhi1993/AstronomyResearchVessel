// 导航员语音系统预研：语音 → 本地小模型 + 宇宙上下文 → 语音反馈。
//
// 全部跑在 JVM 上：不依赖 VR SDK、不启模拟器、不要求联网。
// 外部能力（STT 二进制、本地 SLM）都走"接口 + 探测 + 降级"，缺失时仍能完整跑通文本流程。
plugins {
    kotlin("jvm") version "2.0.0"
    application
}

repositories {
    mavenCentral()
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}

application {
    mainClass.set("com.spacetraveler.predev.navigator.MainKt")
    applicationDefaultJvmArgs = listOf("-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8")
}

tasks.test {
    useJUnit()
    testLogging { events("passed", "failed", "skipped") }
    maxHeapSize = "2g"
}

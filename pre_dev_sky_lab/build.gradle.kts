// 星系 / 星系团天球背景预研：**离屏 CPU 渲染**，不依赖 GPU、不依赖 VR SDK、不启模拟器。
//
// 交付物是"天球贴图的生成公式 + 参数 + 参考图 + 降级顺序"，不是运行时渲染器。
// 详见 docs/decisions/ADR-0001-sky-offline-renderer.md。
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
    mainClass.set("com.spacetraveler.predev.sky.MainKt")
    applicationDefaultJvmArgs = listOf("-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8")
}

tasks.test {
    useJUnit()
    testLogging { events("passed", "failed", "skipped") }
    maxHeapSize = "3g"
}

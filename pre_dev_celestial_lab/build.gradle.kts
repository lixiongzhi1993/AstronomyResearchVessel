// 天体外观 / 地表世界预研：**离屏 CPU 渲染**，不依赖 GPU、不依赖 VR SDK、不启模拟器。
//
// 为什么不是实时渲染器：本阶段目标是"美术效果最优"，判据是一张可反复对比的高分辨率静帧，
// 不是帧率。CPU 路径还带来三个好处 —— 完全确定性（同 seed 同像素）、可在单测里锁回归、
// 不占用父项目模拟器的渲染资源。集成到父项目时再按一体机预算降级。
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
    mainClass.set("com.spacetraveler.predev.celestial.MainKt")
    applicationDefaultJvmArgs = listOf("-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8")
}

tasks.test {
    useJUnit()
    testLogging { events("passed", "failed", "skipped") }
    // 渲染单测会比纯逻辑慢一些；给足堆，避免大图采样时 OOM 中断整轮。
    maxHeapSize = "2g"
}

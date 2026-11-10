// 游戏音效 / 动态音频合成预研：**全程序化、离线、确定性**。
//
// 不依赖 VR SDK、不启模拟器、不联网；产出的 WAV 与参数表可以整体搬进父项目。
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
    mainClass.set("com.spacetraveler.predev.audio.MainKt")
    applicationDefaultJvmArgs = listOf("-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8")
}

tasks.test {
    useJUnit()
    testLogging { events("passed", "failed", "skipped") }
    maxHeapSize = "3g"
}

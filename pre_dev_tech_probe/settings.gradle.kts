// 本子项目**独立构建**，不并入父项目的 settings.gradle.kts。
//
// 构建方式（在任意目录执行均可）：
//   E:\SpaceTraveler\gradlew.bat -p E:\SpaceTraveler\pre_dev_tech_probe build
//
// 这样复用了父项目的 Gradle 8.10.2 wrapper，子项目之间、子项目与父项目之间
// 没有 module 依赖关系 —— 删掉本目录不会影响父项目构建。
rootProject.name = "pre_dev_tech_probe"

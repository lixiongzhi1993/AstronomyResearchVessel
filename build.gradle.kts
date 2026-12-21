// 顶层构建文件。
// 各插件在此声明但不 apply，实际启用由各 module 的 build.gradle.kts 决定。
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.compose.compiler) apply false
}

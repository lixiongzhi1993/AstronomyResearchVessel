pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
        maven {
            url = uri("https://artifact.bytedance.com/repository/Volcengine")
            name = ""
        }
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // GeckoView 只在 Mozilla 自家仓库发布（Maven Central 上没有 org.mozilla.geckoview）。
        // 只对这个 group 开放，避免把整条解析链路都挂到外网仓库上：
        // 若该仓库不可达，只有浏览器模块会解析失败，其余依赖不受影响。
        maven {
            url = uri("https://maven.mozilla.org/maven2/")
            content { includeGroup("org.mozilla.geckoview") }
        }
        maven {
            url = uri("https://artifact.bytedance.com/repository/Volcengine")
            name = ""
        }
    }
}

rootProject.name = "SpaceTraveler"
include(":app")
// 空间资产模块：`res3d/` 打包成 `editor-asset.bundle`（见 editor-asset/build.gradle 与 KB 06 §4.0.3）。
include(":editor-asset")
// 编译阶梯资产模块：`res3d/` 打包成 `ladder-asset.bundle`，只进 debug（见 ladder-asset/build.gradle）。
include(":ladder-asset")

# PICO VibeLab 云端打包要求（参赛提交口径）

- 来源：PICO 开发者平台《Android Spatial 与 Unity 应用的提交要求（中国大陆）》
  <https://developer-cn.picoxr.com/document/distribute/pico-vibelab-requirements/>
  （2026-12-14 读取原文）
- 适用：本项目投「最佳 PICO Spatial 空间应用」，走 Android Spatial（Kotlin + Spatial SDK）分支
- 性质：**平台事实**。官方原文写的记 `官方文档` 档；本项目实测过的才记 `模拟器已验证` / `真机已验证`

---

## 1. 提交方式（先纠正一个常见误解）

| 事实 | 原文要点 |
| --- | --- |
| 提交内容 = **仓库地址 + 完整 40 位 commit id** | `git rev-parse HEAD` 得到 |
| **不接受直接上传 APK** | 原文：「不接受直接上传 APK」 |
| 一个仓库只放一个应用，**工程根目录就是仓库根目录** | 不能是子目录 |
| 审核与构建都锁定在该 commit | 每次更新要提交新 commit 并**重新审核** |
| 私有仓库要给 **只读 Deploy Key** | 不得把私钥写进公开材料 |
| **APK 由 VibeLab 统一签名** | keystore / 签名密码不得进仓库 |

> 推论：**GitHub Release 里的 APK 只是给评审下载体验的补充材料，不是提交载体。**
> 提交失败/构建失败不会因为传了 APK 而被救回来。

## 2. 硬要求清单（Android Spatial 工程）

| # | 要求 | 判据（不满足即云端构建失败） |
| --- | --- | --- |
| 1 | 完整 Gradle 工程，`gradle/` 目录保持导出的原样 | 不得删改 |
| 2 | **只有一个 Application module**；产物是 APK | 不支持 AAB、不支持 Split APK |
| 3 | `gradle.properties` **不写 `org.gradle.java.home`** | — |
| 4 | 根目录 `./gradlew assembleRelease` 能产出**唯一一个** release APK | 提交前本地先跑一次 |
| 5 | 依赖全部来自**公开** Maven，**不用 `mavenLocal()`**、不依赖私有凭据 / 内网源 | — |
| 6 | **构建过程不能调用 Node 等其他工具** | 需要 Node 的产物必须在本地构建好再提交 |
| 7 | **不支持构建时需要 PICO Spatial Editor 的模块** | 3D 内容在本地 `pico-cli editor pack` 打成 `<名称>.bundle` + `<名称>.scenes.json`，放进 `app/src/main/assets/`，并在 `build.gradle` 给 `.bundle` 配 `noCompress` |
| 8 | 不得提交 `local.properties`、任何密钥 / token / 部署私钥 | — |
| 9 | 构建脚本**不要配置 release 签名**；若保留签名配置，签名文件不存在时构建仍须成功 | 签名交给平台 |
| 10 | 包名不得沿用模板默认值，也不得与他人相同 | 首次提交前定死 |
| 11 | Gradle wrapper **8.13** | — |
| 12 | AGP **8.13.x** | — |
| 13 | `compileSdk` / `targetSdk` 为 35 或 36 | — |
| 14 | `minSdk` **不高于 35** | — |
| 15 | 云端用 **JDK 17** 构建；工程内 Java/Kotlin 目标版本与 toolchain **不高于 17** | 本地 JDK 版本不限 |
| 16 | 仅含 C/C++ 源码时才需 NDK/CMake；建议不写 `ndkVersion` | 预编译 `.so`（含 AAR 内）不受限 |
| 17 | `gradlew`、`gradlew.bat`、`gradle/wrapper/`（含 `gradle-wrapper.jar`）都要提交 | — |
| 18 | GitHub 单文件 ≤ 100 MB（> 50 MB 告警） | 超限需联系平台，**不要自行改用 LFS/拆分** |

## 3. 本项目体检（2026-12-14，HEAD `2b24a38`）

| # | 要求 | 现状 | 判定 |
| --- | --- | --- | --- |
| 1 | 完整 Gradle 工程 | `settings.gradle.kts` 含 `:app` / `:editor-asset` / `:ladder-asset` | ✅ |
| 2 | 单一 Application module | 仅 `:app` 是 application，另两个是 library | ✅ |
| 3 | 不写 `org.gradle.java.home` | `gradle.properties` 只有 `jvmargs` / `useAndroidX` 等 | ✅ |
| 4 | `assembleRelease` 产出唯一 APK | 本机 2026-12-10 出过 `app-release-unsigned.apk` | ⚠️ 需在干净 clone 上复验 |
| 5 | 公开 Maven、无 `mavenLocal()` | `git grep mavenLocal` 空；用 google / mavenCentral / Mozilla / Volcengine | ✅ |
| 6 | 构建不调外部工具 | **两条 `Exec` 任务调 `python tools/asset/verify_bundle.py`**，且挂在 `mergeDebugAssets` 与 `mergeReleaseAssets` 上 | ❌ **阻断** |
| 7 | 不依赖 Spatial Editor 模块 | `editor-asset` / `ladder-asset` 用 `com.pico.spatial.tools` 6.2.2 插件在**构建期**把 `res3d/` 打成 `.bundle` | ❌ **阻断** |
| 8 | 无 `local.properties` / 密钥 | 均未入库；`.env*` 已 gitignore | ✅ |
| 9 | 不配 release 签名 | `release` 分支无 `signingConfig`（只有 `perf` 用 debug 签名） | ✅ |
| 10 | 包名 | `com.spacetraveler`（非模板默认） | ✅ |
| 11 | Gradle wrapper 8.13 | `gradle-8.10.2-bin.zip` | ❌ 版本不符 |
| 12 | AGP 8.13.x | `agp = "8.8.2"` | ❌ 版本不符 |
| 13 | compileSdk / targetSdk 35 或 36 | 35 / 35 | ✅ |
| 14 | minSdk ≤ 35 | 35 | ✅ |
| 15 | Java/Kotlin 目标 ≤ 17 | `VERSION_11` / `jvmTarget 11`，无 toolchain | ✅ |
| 16 | NDK | 未声明 `ndkVersion`，只有 GeckoView 预编译 `.so` | ✅ |
| 17 | wrapper 三个文件入库 | `gradle-wrapper.jar` / `.properties` 均跟踪 | ✅ |
| 18 | 单文件 ≤ 100 MB | 历史最大 24 MB | ✅ |

### 3.1 三个阻断项的具体形态

1. **`editor-asset/build.gradle` 第 12 行**：
   `id 'com.pico.spatial.tools' version '6.2.2'`（配合 `spatial { name = "editor-asset" }`），
   打包任务 `spatial_pack_task` 需要本机 PICO Spatial Tools（`spatialbundle.exe`）。
   云端没有这套工具，且官方明确「不支持需要空间编辑器的模块」。
2. **同一文件第 52–59 行的 `verifyBundle`（`Exec` → `python`，`commandLine` 在第 58 行）挂在第 66 行的
   `mergeReleaseAssets`**：即使 bundle 能预打包，云端没有 `python`，release 构建仍会失败。
   同类问题在 `ladder-asset/build.gradle`（只挂 debug，但 cloud 只跑 release，影响较小）。
3. **wrapper 8.10.2 / AGP 8.8.2 ≠ 8.13**：官方要求写的是「为 8.13」，属版本口径不符。
   是否**硬拦**未验证（无云端构建日志）；按「仅符合要求的应用才能打包成功」的原文，
   按不满足处理。

### 3.2 其余风险（不阻断，但会影响评审）

| 风险 | 说明 |
| --- | --- |
| 仓库 410 MB / 43 提交 | 云克隆更慢；`docs/` 里的 zip、大 `.bin`、`symbols.json` 历史版本占比高 |
| README 无「从零构建」章节 | 评分 05（完成度 / 开源）要求可复现构建；当前 README 是项目内部交接口径 |
| 431 个未提交改动 | 提交的 commit id 必须包含**真正要评审的版本**，工作区脏 = 提交内容与本地不一致 |
| `versionCode = 1` | 不随版本增长，多版本云打包会互相覆盖安装 |

## 4. 档位

| 结论 | 档位 |
| --- | --- |
| 提交方式（仓库 + commit id、不收 APK） | 官方文档 |
| §2 十八条硬要求 | 官方文档 |
| §3 体检结果 | 本机实测（`git grep` / 读构建脚本 / Gradle 配置），**未经云端构建验证** |
| 「AGP 8.8.2 是否一定被云端拒绝」 | **未验证** |

## 5. 相关

- 赛事总览：[pico-space-program-2026.md](pico-space-program-2026.md)
- 评分拆解：[scoring.md](scoring.md)
- 仓库侧清单：[submission.md](submission.md)

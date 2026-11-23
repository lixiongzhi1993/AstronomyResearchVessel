# 开发环境搭建、迁移与验证记录

- 实测日期：**2026-10-30**（2026-11-10 补「随仓库携带」的搬迁口径，见 §2.1）
- 状态：**已跑通**。工具链 → 构建 APK → 模拟器启动 → 空间应用运行，全链路验证通过
- 姊妹文档：[`architecture/PICO-emulator-capability.md`](../architecture/PICO-emulator-capability.md)（模拟器能力边界）
- 跨项目知识库：`docs/knowledge-base/pico-emulator/02-environment.md`（版本配套、启动命令、快照恢复的共享版）
- 定位：本文件是**环境事实与迁移步骤的唯一正文**。`README.md` 第 6 节只放「本机现状快照」，不重复步骤
- **搬机专用**：[`portable-dev-environment.md`](portable-dev-environment.md)（整包搬到另一台电脑时的复制清单、重定位脚本、逐子工程构建说明）

> 本文只记**实测到的**东西。凡官方文档说法与实际不符的，以本文为准并注明差异。
> 换机器时按第 2、3 节走一遍即可；第 1 节的版本号是**已核实的配套关系，不要自行升级**。

---

## 0. 一句话结论

**这套版本组合是能跑通的**，且**不需要登录 PICO 官网**：

```
Android Studio 2025.1.4.8 (build 251.27812.49)
  + JBR 21（AS 自带，不是 JDK 17）
  + Android SDK Platform 35 / Sources 35 / build-tools 36.0.0
  + PICO Spatial Plugin 6.1.1（JetBrains 市场，免费）
  + PICO Spatial SDK BOM 6.2.8（2026-11-14 从 6.1.9 升级；插件仍 6.1.1）
  + PICO Emulator 6.2.1 (build 2611101711)　← 2026-11-14 从 6.1.0 升级，旧树在 `pico-sdk-6.1.0`
```

---

## 1. 关键版本号（这是"不许猜"的那几个）

| 项 | 实测值 | 怎么核实的 |
| --- | --- | --- |
| **Spatial SDK BOM** | **6.2.8**（2026-11-14 从 6.1.9 升级） | `https://artifact.bytedance.com/repository/Volcengine/com/pico/spatial/bom/maven-metadata.xml`（`<latest>6.2.8</latest>`，`lastUpdated=20261111`） |
| BOM 全部可用版本 | `0.12.2` / `0.13.3` / `6.0.0` / `6.1.9` / `6.2.8` | 同上 |
| **Spatial Plugin** | **6.1.1** | JetBrains Marketplace plugin id `30401`，免费，`since-build=251 until-build=251.*` |
| Plugin 内部 ID | `org.byted.ide.spatial` | jar 内 `META-INF/plugin.xml` |
| **PICO Emulator** | **6.2.1**（build `2611101711`，2026-11-14 从 6.1.0 升级） | 包内 `source.properties`：`Pkg.Path=emulator`、`Pkg.Desc=PICO Emulator`；平台侧 `ro.build.display.id=6.2.0`、Android 16 / API 36；旧树备份 `docs/emulator/pico-sdk-6.1.0` |
| Emulator 包体积 | 新包 **7.29 GB**（276 文件，含 `system.img` 6659 MB）；旧离线 zip 3,641,329,564 字节（≈3.39 GB），解开 ≈7.3 GB | 实测 |
| Android Studio | **2025.1.4.8**，`ProductVersion 251.27812.49.0-AI` | exe 文件版本 |
| AS 自带 JDK | **JBR 21.0.8** | `jbr\bin\java -version` |

### 1.1 版本配套关系（从 PICO 的配置接口反查出来的）

PICO 插件会从 `https://lf3-config.bytetcc.com/obj/tcc-config-web/tcc-v2-data-pico.spatial-plugin.emulator-default`
拉一份 `primer_tools` JSON，里面写明 SDK 版本与所需插件版本的对应：

| SDK 版本 | 需要的 Plugin 版本 |
| --- | --- |
| **6.2.8** | **6.2.3**（2026-11-12 已上市场，`sinceUntil=251.0+`） |
| 6.2.6 | 6.2.2 |
| **6.1.9** | **6.1.0** / 6.1.1 |
| 6.0.0 | 6.0.0 |
| 0.13.3 | 0.13.1 |

**结论（2026-11-14 更新）**：6.2 线**已经可用** —— 插件 **6.2.3** 在市场里、BOM **6.2.8** 在仓库里。
本项目已把 `spatialBom` 改为 **6.2.8**（`--check` 无关，见 `libs.versions.toml` 注释），
**插件仍是 6.1.1**，但实测 6.2.8 **编译通过且运行稳定**（`javap` 对比证明公开 API 只增不减）。
所以「插件必须同线」这条在**编译与运行**上不成立，只在**IDE 辅助功能（模板 / Device Manager / 代码提示）**上成立。
**真要升级插件请走 IDE GUI**（`Install Plugin from Disk` 或市场），不要手改插件目录。

**旧结论（已作废）**：~~市场最新插件是 6.1.1，所以只能配 SDK 6.1.9；6.2.x 要的插件 6.2.2 还没上市场~~。

### 1.2 ⚠️ 一处官方数据自相矛盾（已知，按文档走）

同一份配置里 `envSettings.androidStudio.version = "2026.1.4.7"`，
但实际市场插件 6.1.1 的 `idea-version` 是 `251.*`（= 2025.1.x）。
**以插件自己的 `idea-version` 与官方《安装 PICO Spatial Plugin》文档为准：2025.1.1–2025.1.4。**
若日后出现 6.2.x 插件，再回头看这条。

---

## 2. 实际落地路径（本机）

> 这些是**本机现状**，不要写进脚本或 Gradle 配置；
> Gradle 只通过每个工程自己的 `local.properties`（已 gitignore）认识 SDK。

| 组件 | 路径 |
| --- | --- |
| Android Studio（便携版解压，未走安装器） | `E:\AndroidDev\android-studio`（`bin\studio64.exe`） |
| AS 自带 JBR 21 | `E:\AndroidDev\android-studio\jbr` |
| Android SDK | `E:\AndroidDev\sdk` |
| ├ platforms / sources / build-tools | `android-35` / `android-35` / `35.0.0` 与 `36.0.0` |
| ├ platform-tools | `E:\AndroidDev\sdk\platform-tools\adb.exe` |
| └ emulator（AOSP 的） | `E:\AndroidDev\sdk\emulator` |
| PICO Spatial Plugin | `E:\AndroidDev\android-studio\plugins\PICOSpatial` |
| Gradle 8.10.2（独立解压） | `E:\AndroidDev\gradle-8.10.2` |
| **PICO Emulator（SDK 布局，随仓库携带）** | `<仓库根>\docs\emulator\pico-sdk` |
| ├ 模拟器本体 | `<仓库根>\docs\emulator\pico-sdk\emulator\emulator.exe` |
| ├ 系统镜像（6.6 GB 的 system.img） | `<仓库根>\docs\emulator\pico-sdk\system-images\system-images\` |
| └ platform-tools / platforms | `<仓库根>\docs\emulator\pico-sdk\platform-tools`、`platforms` |
| **AVD（随仓库携带）** | `<仓库根>\docs\emulator\avd`（`Pico.ini` + `Pico.avd\config.ini`） |
| Gradle 依赖缓存 | `E:\AndroidDev\gradle-home` |

### 2.1 模拟器与知识库为什么在仓库里（2026-11-10 起）

原机器把模拟器装在 `E:\AndroidDev\pico-sdk`、AVD 在 `E:\AndroidDev\avd`、知识库在 `E:\KnowledgeBase`。
为了让**整个项目拷到另一台电脑就能直接开工**（不需要登录 PICO、不重新下载 3.4 GB 安装包），
这三样已经**复制进仓库**：

| 副本 | 路径 | 体积 | 是否入库 |
| --- | --- | --- | --- |
| 模拟器运行时 + 系统镜像 | `docs/emulator/pico-sdk/` | 7.3 GB | ❌ gitignore |
| AVD（含 userdata，app 已装） | `docs/emulator/avd/` | 12.2 GB | ❌ gitignore |
| 手写知识库 | `docs/knowledge-base/` | 0.21 MB | ✅ 入库 |
| 官方 CLI 语料（`pico-cli knowledge pull`） | `docs/pico-cli-corpus/pico-sdk/` | 187 MB | ❌ gitignore |

**旧路径上那份仍然存在，只是本项目的读写路径改成仓库内这份。** 判据：
`git check-ignore -v docs/emulator/avd` 必须命中；搬机流程见
[`portable-dev-environment.md`](portable-dev-environment.md)。

---

## 3. 可复现的步骤（含每个坑）

### 3.0 前置：JDK 用 AS 自带的 21，不要用 Unity 的 17

前一版 README 写「JDK 指向 17」。**实测要改**：

- PICO 插件配置里 `jdk.minMajor = 21`
- Android Studio 2025.1 自带 JBR **21.0.8**
- AGP 8.8.2 + Gradle 8.10.2 在 JDK 21 上构建成功（实测）

Unity 的 `OpenJDK 17.0.20.1` 仍可作备选，但**首选 AS 的 JBR**，省一次踩坑。

### 3.1 Android Studio

官方只认 `2025.1.1 / .2 / .3 / .4`。两种装法都行：

- 安装器：`android-studio-2025.1.4.8-windows.exe`（约 1.40 GB）
- **便携版 zip（本次采用）**：`https://dl.google.com/android/studio/ide-zips/2025.1.4.8/android-studio-2025.1.4.8-windows.zip`

> **坑**：用 `redirector.gvt1.com` 的地址下 545 字节就断（拿到的是错误页）。
> **直连 `dl.google.com` 才对**。

### 3.2 Android SDK

用 `cmdline-tools` 的 `sdkmanager` 装（可用 Unity 那份 `sdkmanager.bat` 做引导）：

```
platforms;android-35
sources;android-35
build-tools;36.0.0      # PICO 配置里写的是 37.0.0，当前仓库只有到 36，36 够用
platform-tools
emulator
cmdline-tools;latest
```

### 3.3 PICO Spatial Plugin —— **不用去官网下载**

官方文档说「从 PICO 开发者官网下载 .zip，仅支持离线安装」。**实际有更省事的路**：

- 插件已在 **JetBrains Marketplace 免费上架**：plugin id `30401`，名字 `PICO Spatial (CN)`
- 直取：`https://plugins.jetbrains.com/plugin/download?updateId=1159517`（= 6.1.1）
- 或直接解压到 `<Android Studio>\plugins\<任意名>\`，使其成为 `plugins\PICOSpatial\lib\*.jar`

**无需登录、无需 PICO 账号。** 本次即按"解压到 plugins 目录"安装。

### 3.4 PICO Emulator —— 也有公开直链

官方路径是「Settings → PICO Spatial Tools → 勾 PICO Emulator → Apply」。
实际下载地址在 PICO 的设置接口里，**可直接下**：

```
https://lf-developer.picovr.com/obj/spatial-toolbox-mycis/oversea/emulator/pico_spatial_oversea_emulator_20260902_v6.1.0_win.zip
```

（来源：`https://is.snssdk.com/service/settings/v3/?app=1&aid=13&caller_name=spatial_plugin`
返回的 `sdk_config_global` 里，`remotePackage path="6.1;emulator"`）

它是**标准 AOSP emulator 的定制分支**（有 `qemu-system-x86_64.exe`、`system.img`、
`advancedFeatures.ini`），不是黑盒。

### 3.5 启动模拟器：三个必须知道的坑

**(1) 必须存在 `C:\Users\<用户>\picoAvdConfig\` 目录。**
不存在时 `emulator.exe` 会**死循环**打印
`Unexpected error while creating: ...\emu-last-feature-flags.protobuf.lock (error: 3)`，
qemu 卡在 ~190 MB 永远不 boot，且不报错退出。**看起来像"卡住"，实际是缺目录。**

**(2) SDK 根目录必须同时满足两个检查：**

- 根下有 `system-images\`（否则 `PANIC: Broken AVD system path`）
- AVD 的 `image.sysdir.1` 指向的目录要真实存在。本次用 `system-images/system-images/`

**(3) 关闭 `-no-window` 调试。**
`-no-window` 会走子进程重启路径，直接报 `can't find the emulator executable.`。
排查阶段请带窗口跑。

正确的启动参数（来自包内 `emulatorParams.ini` 原文）：

```
emulator.exe -avd Pico -gpu angle_indirect -allow-host-audio -writable-system
```

### 3.6 Gradle 分发包：官方源在本机被限速到 ~8 KB/s

`services.gradle.org` 实测 8 KB/s（ETA 4.5 小时），且会被中断。
**改用清华镜像 `mirrors.cloud.tencent.com/gradle/gradle-8.10.2-bin.zip`：5.7 秒完成。**

（注意：镜像文件字节数 136,715,430 与官方 136,920,070 不同，但 zip 完整可解、`gradle --version` 正常。）

### 3.7 模板：不用联网

`tosv.byted.org` 是字节内网域名，**公网解析失败**，所以 PICO 文档里的模板包下不到。
但**模板本来就在插件 jar 里**：

```
template/full_stage/                 ← Stage 模板
template/planar_window_container/    ← WindowContainer 模板（本项目要用这个）
template/volumetric_window_container/
template/editor_project/
```

所以 Android Studio 的「New Spatial Project」向导**离线可用**。

### 3.7.1 本项目工程的生成方式（2026-10-30 实做）

向导要靠鼠标在 IDE 里点，本机当前**无法读屏**（截图回读是黑的，见 §6 第 2 条），
所以改用**等价的离线路径**，避免"手写 Gradle 骨架"：

1. 从 `SpatialPlugin-6.1.1.jar` 解出 `template/planar_window_container/`（已解压到
   `E:\AndroidDev\plugin-extract\templates\planar_window_container`）。
2. 根 Gradle 骨架（`settings.gradle.kts`、`build.gradle.kts`、`gradle/libs.versions.toml`、
   `gradle/wrapper/`、`gradlew`）**直接取自官方示例 `spatialui`**——同 AGP 8.8.2 / Kotlin 2.0.0 /
   BOM 6.1.9，且该示例在本机 `BUILD SUCCESSFUL` 过。
3. 模板里的 `.ftl` 做 `${package_name}` → `com.spacetraveler` 替换，`res/` 原样复制。
4. 唯一的**主动删减**：模板 `HomePage.kt` 会 `AssetBundle.load("asset://editor-asset.bundle")`，
   而 `:editor-asset` 模块尚未引入，故把那段 `SpatialView` 内容换成空实现（已注明）。
   等 V7 试验结论出来再决定是否引入 `editor-asset`。

**判据**：`:app:assembleDebug` 成功、APK 清单含全部 `pico.spatial.windowcontainer.*`、
模拟器里容器正常聚焦——三项都拿到了（见 §4.6）。

---

## 4. 验证结果（有证据的）

### 4.1 构建

| 项 | 结果 |
| --- | --- |
| 基线工程 | PICO 官方示例 `PICO-Spatial-SDK-Sample-SpatialUI`（12.6 MB） |
| 配方 | AGP 8.8.2 / Kotlin 2.0.0 / Gradle 8.10.2 / compileSdk 35 / minSdk 35 |
| 命令 | `gradle :app:assembleDebug` |
| 结果 | **BUILD SUCCESSFUL in 6m51s**，34 个 task |
| 产物 | `app-debug.apk`，**44.49 MB** |
| 清单校验 | 含 `pico.spatial.windowcontainer.id/style/defaultsize/resizetype/worldscaletype/materialbackground`、`pico.spatial.isspatial`，`versionName=6.1.9` |

### 4.2 模拟器

| 项 | 结果 |
| --- | --- |
| 启动 | `Boot completed in 42431 ms` |
| 设备 | `ro.product.model = swan_oversea_x86_64`、`ro.build.version.sdk = 36` |
| 加速 | 日志 `hyperv is enable, nothing todo` → Hyper-V 加速生效 |
| 应用安装 | `adb install -r` → **Success** |

### 4.3 运行时（这才是"验证通过"的证据）

| 证据 | 原文 |
| --- | --- |
| 应用在前台 | `topResumedActivity = com.pico.spatialui.sample/.app.LaunchActivity` |
| 进程存活 | `u0_a89 3835 ... com.pico.spatialui.sample` |
| 空间渲染在跑 | `SPR-SpriteSurface: ... create texture success!` / `create vibrancy texture success!` |
| **空间 UI 节点树** | `PXR-HWUI: processNodeMetrics: spatialNodeCount: 134, newNodeCount: 52, renderNodeCount2: 58, viewTreeCount: 70` |
| **空间感知在跑** | `SPR-OpenXRPicoSpatialSensingExtension: onSenseDataUpdatedPICO` |
| 空间运行时版本 | `com.pico.spatial.runtime 6.1.0.0-rls.24` |
| 崩溃 | **无** `AndroidRuntime` / `FATAL` |
| 窗口 | `Display: mDisplayId=2`，本应用 3 个 WindowState |

### 4.4 内存（回答了"15.8 GB 够不够"）

| 项 | 实测 |
| --- | --- |
| 应用 PSS 总计 | **226,672 KB ≈ 221 MB**（Native 43 MB / Java 15 MB） |
| qemu 进程 | ≈ **3.5 GB**（`hw.ramSize=4096`） |
| 整机可用（启动前） | 4.1–4.8 GB |

**结论**：模拟器**能跑起来**。PICO 的硬门槛其实不是 16 GB——
配置里 `memoryCheckFloorGb = 15`，本机 15.77 GB **过线**。
但「IDE + Gradle + 模拟器」同时开仍会紧张，**"先构建 APK、再单开模拟器"的串行流程要保留**。

### 4.5 帧率：**不能当真机指标，但能用来定位自己的问题**

`PxrMetric` 报的 FPS / `FrmTime` 是 PC 上 ANGLE 间接路径的结果，**与 Space Pro 真机无关**，
不能写进参赛材料。但**同一个模拟器上的相对变化**是可信的，足以判断自己的场景是不是元凶。

2026-10-30 的两次实测（同一 AVD、同一 `angle_indirect`）：

| 场景 | `FrmTime` | `FrmCpu` / `FrmGpu` | FPS |
| --- | --- | --- | --- |
| 半透明星空球包住房间（满屏 overdraw） | 76–92 ms | 3.0–3.9 / 4.8–9.3 ms | 2–4 |
| 只留两块窗面 | 11.6–12.0 ms | 2.0 / 1.0–1.8 ms | 60（满帧） |

**读法**：`FrmCpu` 一直在 2–4 ms，说明 CPU 侧不是瓶颈；变化全在填充/混合。
遇到卡顿先看 `FrmTime` 与 `FrmCpu+FrmGpu` 的差值，差值大就是像素侧（overdraw / 分辨率），
差值小才是逻辑侧。

### 4.6 GPU 后端：只有 `angle_indirect` 能用

| 参数 | 结果 |
| --- | --- |
| `-gpu angle_indirect`（**默认，可用**） | 正常启动 |
| `-gpu host` | ❌ 启动即崩：`OpenGLES emulation failed to initialize`，随后 `WindowsExceptionFilter exception_code=0xc0000005` |
| `-gpu swiftshader_indirect` | 纯软件渲染，只会更慢；未试 |

启动日志里还有一条宿主机告警 `whpx: injection failed, MSI (0,0) delivery ... lost`——
WHPX 的虚拟中断注入在报错，会拖慢模拟器时序，但**不阻塞运行**（偶发 `MTP` 抖到负值）。

**宿主配置**：i7-12800HX（16C/24T）、RTX 3080 Ti Laptop、15.77 GB 内存。
AVD 给 4 vCPU / 4 GB。实测 qemu 只吃 **约 1.3 核**、宿主 GPU **约 30%**，
所以「加核 / 加显存」不解决问题——瓶颈是模拟器自身的合成路径。

### 4.7 本项目工程（`com.spacetraveler`）的实测证据

| 项 | 实测 |
| --- | --- |
| 构建 | `:app:assembleDebug` **BUILD SUCCESSFUL**（首次 43 s，改代码后 11–14 s），APK **30.56 MB** |
| 包名 / 版本 | `package: name='com.spacetraveler' versionName='6.1.9' minSdk=35 targetSdk=35` |
| 清单 | `pico.spatial.windowcontainer.{id,style,defaultsize,defaultsize.unit,resizetype,resizerestriction,worldscaletype,captionbar,materialbackground}` 全部合并进 APK |
| 窗口容器 | `SpatialPack_SpatialContainer: WindowContainer-SpaceTravelerMainWindow onContainerFocusChanged ... hasFocus: true` |
| 运行时 | `com.pico.spatial.runtime versionName=6.1.0.0-rls.24` |
| Stage（V1） | `Stage-UniverseStage ... hasFocus: true`，容器 `type=stage, stageStyle=2, immersion=50, immersion range[0, 100], callerContainerId=6` |
| 无崩溃 | 无 `FATAL EXCEPTION` / `AndroidRuntime`；进程 PSS 稳定 |

**Stage 打开的操作方式**（Compose `Button` 在 `uiautomator` 里**没有 text 节点**）：
`uiautomator dump` → 取 `clickable="true"` 的 `android.view.View` 的 `bounds` 中心 → `input tap`。

> ⚠️ **补充（2026-11-01 实测，KB 03 §3.2）**：`input tap` 只在 **Stage 未打开**时能打到默认窗口。
> Stage 打开后 `display 0` 的顶层换成 `SpatialStubActivity`，同一坐标的注入事件到不了默认窗口
> （点调试滑块、点按钮都无任何反应）。此时要操作默认窗口只能人工用宿主鼠标。
> 另：已存在的 Stage 再 `openStage` 返回 `Allowed`（只重新聚焦），不会新建第二个容器。

---

## 5. 与既有文档的差异（需要改认知的地方）

| 原文档说法 | 实测 |
| --- | --- |
| 「JDK 指向 17」 | **应是 AS 自带的 JBR 21**（插件要求 minMajor 21） |
| 「PICO Spatial Plugin 只能从官网下载 zip」 | **JetBrains 市场免费可下**，无需登录 |
| 「模拟器要求 ≥ 16 GB，本机踩线」 | **实际门槛 15 GB**（`memoryCheckFloorGb`），本机过线，已实测能 boot |
| README §2 未核实 #1「SDK BOM 版本号」 | **6.1.9**（已核实） |
| 「模板要从 PICO 下」 | **模板内置于插件 jar**，`tosv.byted.org` 公网不可达也没关系 |

---

## 6. 仍未做 / 仍未验证

| # | 项 | 说明 |
| --- | --- | --- |
| 0 | **读屏不可用**（2026-10-30） | Computer Use 截图与 GDI `CopyFromScreen` 拿到的图都是黑的（显示器休眠过；唤醒后 GDI 仍为黑），已用像素统计确认。**结论：不要依赖"看截图"做 GUI 操作**，需要界面元素时用 `adb shell uiautomator dump` 取 `bounds` 再 `input tap` |
| 1 | ~~正式工程还没建~~ **✅ 已建（2026-10-30）** | `E:\SpaceTraveler` 下 `app` 模块已生成：根 Gradle 骨架取自官方示例 `SpatialUI`（同版本、构建已验证），模块内的 manifest / Kotlin 源 / res **全部是插件 jar 内 `template/planar_window_container` 的原文**做包名替换。**没有手工臆造任何 Gradle 配置或 SDK 版本号** |
| 2 | Android Studio 首次运行向导 | 便携版解压后停在「Welcome to Android Studio」向导，**需要人工点一次**（选 SDK 路径 `E:\AndroidDev\sdk`）。本机已能自动识别该 SDK |
| 3 | ~~WindowContainer + Stage **共存**（V1）~~ **✅ 已实测通过（2026-10-30）** | 日志同时出现窗口与 `Stage-UniverseStage` 的 `hasFocus: true`，且 Stage 的 `callerContainerId` 指向窗口。结论与约束见 [ADR-0004](../architecture/ADR-0004-stage-immersion-and-singleton.md) |
| 4 | Portal 在模拟器里的可见性（V5） | 未验证 |
| 5 | ~~空间网格**模拟房间**是否可自定义~~ **✅ 已核实（2026-10-30 晚）** | 场景不能自定义（prefab 编译进 system priv-app），但环境**自带空间网格**：实测 69 锚点 / 78388 三角形，直接扫即可，无需自建房间。见 [ADR-0005](../architecture/ADR-0005-emulator-environment-and-test-room.md) |
| 6 | 「不支持高清 UI 渲染」的具体表现 | 未验证 |

---

## 7. 换机器 / 重启模拟器

### 7.0 首选：整包搬过去（不用重装）

2026-11-10 起模拟器、AVD、知识库都在仓库里，换机器**不需要**走 §7.1 的重装流程：

1. 把整个仓库目录拷到新机器（或 `git clone` + 单独拷 `docs/emulator` 与 `docs/pico-cli-corpus`）。
2. `powershell -File tools/emulator/relocate-avd-paths.ps1` —— 重写 AVD 里写死的绝对路径。
3. `powershell -File tools/emulator/restart-clean.ps1` —— 冷启动。

完整清单、体积表、逐子工程构建命令见
[`portable-dev-environment.md`](portable-dev-environment.md)。§7.1 是**没有副本时**从零重装的兜底。

### 7.1 迁移清单（按顺序）

1. 装 Android Studio **2025.1.4.8**（安装器或便携 zip 均可）。
   **不要装 2026.x**：插件 `idea-version` 是 `251.*`，装新版插件加载不了。
2. 解压 PICO Spatial Plugin 到 `<AS>\plugins\PICOSpatial\`（或 IDE 内 Install Plugin from Disk）。
3. 用 `sdkmanager --sdk_root=<新SDK路径>` 装：
   `platforms;android-35`、`sources;android-35`、`build-tools;36.0.0`、`platform-tools`、`emulator`。
4. 下载并解压 PICO Emulator 到 `<新SDK>\`，**使目录变成**：
   ```
   <新SDK>\emulator\emulator.exe
   <新SDK>\system-images\system-images\{system.img, vendor.img, kernel-ranchu, ...}
   <新SDK>\platform-tools\  <新SDK>\platforms\
   ```
5. **建 `C:\Users\<用户>\picoAvdConfig\` 目录**（不建会死循环，见 §3.5）。
6. 建 AVD：`<AVD_HOME>\Pico.ini` + `Pico.avd\config.ini`，
   **`image.sysdir.1=system-images/system-images/`**（相对 SDK 根）。
7. 每个工程写自己的 `local.properties`：`sdk.dir=<新SDK路径>`（已 gitignore）。

### 7.2 构建

```powershell
$env:JAVA_HOME      = "E:\AndroidDev\android-studio\jbr"   # JBR 21，不是 17
$env:ANDROID_HOME   = "E:\AndroidDev\sdk"
$env:GRADLE_USER_HOME = "E:\AndroidDev\gradle-home"
E:\AndroidDev\gradle-8.10.2\bin\gradle.bat :app:assembleDebug --no-daemon --console=plain
```

### 7.3 启停模拟器

首选**一条命令**（脚本自己解析仓库内路径、设三个环境变量、清锁，并等设备就绪）：

```powershell
powershell -File tools/emulator/restart-clean.ps1
```

手敲的等价写法（`$repo` = 仓库根，例如 `E:\SpaceTraveler`）：

```powershell
$repo = (Get-Location).Path          # 在仓库根执行
# 三个环境变量都必须设，否则 emulator 找不到 sdk root / avd
$env:ANDROID_AVD_HOME = "$repo\docs\emulator\avd"
$env:ANDROID_SDK_ROOT = "$repo\docs\emulator\pico-sdk"
$env:ANDROID_HOME     = "$repo\docs\emulator\pico-sdk"
& "$repo\docs\emulator\pico-sdk\emulator\emulator.exe" -avd Pico -gpu angle_indirect -allow-host-audio -writable-system

# 关闭
& "$repo\docs\emulator\pico-sdk\platform-tools\adb.exe" emu kill
# 若残留 emulator 外壳进程，再 Stop-Process 清一次（qemu 会随之退出）
```

> 关掉模拟器后可用内存从约 1.6 GB 回到约 6 GB。**开着模拟器别开 Android Studio。**

**空间渲染资源池满了怎么办**（`TextureResource.create` 报 `NO_MEMORY`）：
一条命令冷启动即可，不用手敲上面两条命令：

```powershell
powershell -File tools/emulator/restart-clean.ps1
```

为什么只有冷启动有效、为什么应用侧"启动时清一下"做不到，见
[ADR-0009](../architecture/ADR-0009-spatial-resource-pool.md) 与 KB `C30`。
**装包节奏提醒**：崩溃后先等 30 s 再试，池子的回收有滞后，连着重启应用会一直在边缘上打转。

### 7.4 2026-10-31 会话对模拟器做过的改动（**按此可恢复**）

本次为排查「手柄能否驱动 3D 抓取」重启并调整过模拟器。**项目代码零改动**。
凡是不落在文件里的开关都不会持久化，重启模拟器即回默认；下表是全部改动与回退方式。

| # | 改动 | 当前值 | 落盘位置 | 怎么回退 |
| --- | --- | --- | --- | --- |
| 1 | **冷启动**（`-no-snapshot-load`） | 本次已冷启动 | `Pico.avd\snapshots\` | 不需要回退：下次正常启动会重新写快照 |
| 2 | **手柄按键模式**（左栏 `keyboard_button`） | **On**（原 Off） | 不落盘（仅运行时） | 重启模拟器即回 Off；或再点一次该按钮 |
| 3 | `interaction_button`（底部工具栏） | On（**本来就是 On**，未改） | 不落盘 | — |
| 4 | `controller_settings.ini` | **未改动**（键位仍是 `LcGrip=E`、`RC_A=32`…） | `Pico.avd\controller_settings.ini` | 无需回退 |

> 结论：**唯一需要人工回退的是第 2 项**，且它不写盘——关掉模拟器就没了。

#### 为什么这次必须冷启动（重要，下次会再遇到）

| 现象 | 证据 |
| --- | --- |
| 热启动后应用起 12–24 s 就死 | `E SPC-spac17-SpatialInstance: Kill self because of LowMemory.`，随后 `Process ... has died: fg TOP` |
| 内存确实枯竭 | `MemAvailable 439 MB → 357 MB`、`SwapFree 1.5 MB`（3 GB swap 耗尽） |
| 诱因 | 上一次模拟器退出时正卡在 `Saving snapshot...` 对话框，进程随后消失（UIA 报 `RPC_E_SERVER_DIED_DNE`），**快照被写坏** |
| 冷启动后 | `MemAvailable 1901 MB`、`SwapFree` 满 3 GB，应用稳定存活 |

**处理办法**：快照写坏时不要反复热启动，直接冷启动一次：

```powershell
$repo = (Get-Location).Path          # 在仓库根执行
# 先彻底杀掉（qemu 与 emulator 外壳都要清）
Get-Process | Where-Object { $_.ProcessName -match "qemu|emulator" } | Stop-Process -Force
Remove-Item "$repo\docs\emulator\avd\Pico.avd\multiinstance.lock" -Force -ErrorAction SilentlyContinue
Remove-Item "$repo\docs\emulator\avd\Pico.avd\hardware-qemu.ini.lock" -Recurse -Force -ErrorAction SilentlyContinue

# 冷启动：不加载快照
$env:ANDROID_AVD_HOME = "$repo\docs\emulator\avd"
$env:ANDROID_SDK_ROOT = "$repo\docs\emulator\pico-sdk"
$env:ANDROID_HOME     = "$repo\docs\emulator\pico-sdk"
& "$repo\docs\emulator\pico-sdk\emulator\emulator.exe" -avd Pico -gpu angle_indirect -allow-host-audio -writable-system -no-snapshot-load
```

#### 本轮踩到的新坑

- **`Unknown AVD name [Pico]`**：上面三个环境变量缺 `ANDROID_AVD_HOME` 就报这个。
  该变量只存在**用户环境变量**里，当前 shell 拿不到它，必须在启动命令里显式设一次
  （`emulator.exe -list-avds` 可用来先验证：日志会出现
  `get avd root dir use env ANDROID_AVD_HOME:docs/emulator/avd`）。
- **`adb ... device offline` 会反复出现**：`adb kill-server` + `start-server` 可恢复，
  不要据此判定模拟器没起来。
- **模拟器窗口内容用 GDI `CopyFromScreen` 仍是白/黑**（同 §6 #0）。
  需要在模拟器 UI 上点按钮时，改用 **UI Automation**（`AutomationElement.FromHandle` +
  `AutomationId`，如 `LeftToolWindow.mainWidget.keyboard_button`、`...controller_button`），
  比坐标盲点可靠。

#### 冷启动的副作用（要知道）

冷启动用的是 AVD 的**初始数据镜像**回放，环境场景可能与上次不同：
本次 `MESH-PROBE` 拿到 **48 锚点 / 75931 顶点 / 96358 三角形**，
而 2026-10-30 记录的是 **69 锚点 / 78388 三角形**。
`PORTHOLE-FIT` 仍然 `覆盖=100% 整个窗框在墙内=true`，所以墙面吸附逻辑不受影响；
但**不要拿跨会话的锚点数量做回归判据**。

---

## 8. 来源

| 内容 | 地址 |
| --- | --- |
| Spatial 文档总入口 | `https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt` |
| 安装 PICO Spatial Plugin | `developer-cn.picoxr.com/document/spatial-toolkit/install-spatial-plugin/` |
| PICO Emulator 与真机差异 | `developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-toolkit_pico-emulator_了解-pico-emulator-与真机的差异.md` |
| 插件市场 | `https://plugins.jetbrains.com/plugin/30401-pico-spatial-cn-` |
| SDK BOM 元数据 | `https://artifact.bytedance.com/repository/Volcengine/com/pico/spatial/bom/maven-metadata.xml` |
| 模拟器/编辑器包清单 | `https://is.snssdk.com/service/settings/v3/?app=1&aid=13&caller_name=spatial_plugin` |
| 官方示例工程 | `https://github.com/Pico-Developer/PICO-Spatial-SDK-Samples` |

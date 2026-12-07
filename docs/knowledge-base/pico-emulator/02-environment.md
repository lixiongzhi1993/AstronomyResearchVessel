# 模拟器环境与工具链

- 核实时间：2026-10-31（本机全流程跑过）；**2026-11-14 在第二台机器（39.4 GB 宿主）复核 AVD 内存与 pico-cli 版本**
- 本机基线：Windows 11 26200 / **39.4 GB**（2026-11-10 起的第二台机器；第一台是 16 GB）/ RTX 3080 Ti Laptop / Android Studio 2025.1.4
- 相关：[01-capability.md](01-capability.md)（能干什么）、[05-observed-limits.md](05-observed-limits.md)

> 本文件里的绝对路径是**本机事实**，换机器要重新确认。
> 不含任何密钥或凭据。

---

## 1. 版本配套（这是最容易白干的地方）

PICO 的工具链是**三个东西绑定**的：Android Studio → Spatial Plugin → Spatial SDK(BOM)。

| 组件 | 本机值 | 说明 |
| --- | --- | --- |
| Android Studio | **2025.1.4** | 官方只支持 2025.1.1 / .2 / .3 / .4 这四个版本 |
| JDK | **JBR 21**（IDE 自带） | 编译 target 21 |
| SDK Platform | **35**（2026-11-02 实测：只有 35，**没有 36**） | `E:\AndroidDev\sdk\platforms\android-35` + `E:\AndroidDev\sdk\sources\android-35`，见 §1.3 |
| PICO Spatial Plugin | **6.1.1**（离线 zip） | 装法：`Settings → Plugins → ⚙ → Install Plugin from Disk`，**不要解压 zip**。**6.2.3 已上市场**（2026-11-14 核实，兼容 AS 2025.1+），见 §1.1 |
| PICO Spatial SDK BOM | **`com.pico.spatial:bom:6.1.9`** | 与插件 6.1.1 配套。**6.2.8 已发布**（2026-11-11），可与插件 6.2.3 配套升级 |
| PICO Emulator | **6.2.1 (build 2611101711)**（2026-11-14 从 6.1.0 升级） | 升级包是"根目录即 emulator"结构，需重排成 `emulator/` + `system-images/` 两层，做法见 [`docs/emulator/README.md`](../../emulator/README.md) §4。旧树保留在 `docs/emulator/pico-sdk-6.1.0/` |
| AVD 内存 | **`hw.ramSize=16384`**（16 GB，2026-11-14 起） | 原值 4096 会让模拟器 RAM+swap 双满、点图标启动链失败，见 [`05-observed-limits.md`](05-observed-limits.md) **C52**。改 `docs/emulator/avd/Pico.avd/config.ini`，**不要写 BOM** |
| `pico-cli`（npm） | **0.7.0**（2026-11-14 全局装） | 之前是"每条命令走 `npx`"，现在 `C:\Users\<user>\AppData\Roaming\npm\pico-cli.cmd` 可直接调用；用 `PICO_CLI_NO_TELEMETRY=1` 关遥测。**它不认仓库内那份便携模拟器**：`emulator doctor` 的 `picoBundles` 为空，只扫 `~/.pico` |

### 1.1 版本配套（2026-11-14 已核实市场与仓库）

**旧结论已作废**：以前记的是"SDK 6.2.6 要 Plugin 6.2.2，而 6.2.2 不在市场里"。
**现在 6.2 全链路都发布了**：

| 组件 | 6.1 线（本项目现用） | 6.2 线（已发布） | 核实方式 |
| --- | --- | --- | --- |
| Spatial Plugin | 6.1.1 | **6.2.3**（39.6 MB，`sinceUntil=251.0+`，**无 AS 上限**） | JetBrains API `plugins/30401/updates` |
| SDK BOM | 6.1.9 | **6.2.8**（`lastUpdated=20261111`） | `bom/maven-metadata.xml` |
| Emulator | 6.1.0 | **6.2.1**（已装；平台侧 runtime `6.2.0.0-rls.2026110102`） | `source.properties` / `getprop sys.spatial.runtime.version` |

**仍要遵守的规矩**：只升 BOM 不升插件 → 编译或运行找不到新 API。**两者必须同线**。

**6.1.9 → 6.2.8 的兼容性实测**（2026-11-14，`javap` 对比 AAR）：

- BOM 模块清单**完全一样**（9 个：core / ui.platform / ui.foundation / ui.design / sense / ml.securemr / ml.readback / tracking / foundation）
- `core` 类数 **533 → 721（+188）**，**0 移除**；`tracking` **78 → 78（完全没变）**
- `Stage` / `WindowContainer` 公开成员**逐条完全一致**；`Entity` 的差异只是 Kotlin 合成内部类与扩展函数
- `minSdkVersion` 都是 **24**
- ⇒ 公开 API 是纯增量，**没有删方法**。运行时行为要单独验：空间网格和平面检测从 6.2 起还要运行时权限 `com.picovr.permission.SPATIAL_DATA`，见 [05-observed-limits.md](05-observed-limits.md) **C66**

### 1.4 6.2 平台侧到底实现了哪些新能力（2026-11-14，符号级核实）

判据：从模拟器 `adb pull /system/lib64/libspatial_client.so` 后搜 C++ 符号。
**符号存在 ≠ 能画出像素**，所以下表"档位"一栏只能给到 `模拟器已验证（实现存在）`。

| 新能力 | `libspatial_client.so` 里的证据 | 档位 |
| --- | --- | --- |
| 粒子系统 | `ParticleColorGradient` / `ParticleMaterial` / `ParticleSimulation` 等 1000 处 | **实现存在 + Kotlin 可调 + 模拟器已绘制**（见 [`06-api-surface.md`](06-api-surface.md) §4.0.1） |
| 后处理 | `BloomPostProcessEffectComponent` / `VignettePostProcessEffectComponent` / `ColorGradingPostProcessEffectComponent`，`Stage::getBloomPostProcessEffectColor` | 实现存在 |
| 传送门 | `PortalComponent` / `PortalCrossableComponent` / `PortalWorldComponent` / `PortalMaterial` | 实现存在 |
| 场景捕获 | `SceneCaptureComponent`（含 `getAntiAliasingMode` / `getBackgroundColor`）、引擎侧 `setSceneCaptureView` | 实现存在 |
| RawMesh 流式网格 | `RawMesh` / `RawMeshBufferWriter` / `RawMeshStreamLayout` / `populateIndicesBuffer` | 实现存在 |
| 动态阴影 | `DynamicShadowComponent` + 调试开关 `debug.spruntime.render.enableDynamicShadow` | 实现存在 |
| IBL 生成 | `ImageBasedLightingGenerationOption` | 实现存在 |
| 空间无障碍 | `AccessibilityComponent` / `addSystemActions` | 实现存在 |
| 骨骼姿态 | `SkeletonPoseComponent` | 实现存在 |
| 视频模糊 | `VideoBlurConfig` | 实现存在 |
| 手部追踪 | `HandTrackingResult::getLeftAim/getRightPinch`，`supportsHandTracking` | 实现存在 |

材质编译：`libspatial.foundation.so` 里有完整的 **filamat**（`MaterialBuilder` / `GLSLPostProcessor` /
`MaterialBuilderCustom*`）+ `ShaderGraphParameter` / `shaderGraphPath` / `customSurfaceShading`。
**未验证**：这条是否意味着「模拟器终于能跑自定义片元着色」——需要真实渲染一帧才能定论，
不要据此改掉「GPU 双路径」的既有判断。

`libspatial_client.so` 里**搜不到** `Surroundings` / `MaterialHighlight`：这两个是
`ui.platform` / `ui.foundation` AAR 新增的 UI 层 API（`StageSurroundingsProperties`、
`SurroundingsEffect$Dimming`/`$ColorMultiply`、`MaterialHighlight`），实现可能在别的库里，
**未验证**它们在本模拟器上真能生效。

### 1.2 依赖来源

```kotlin
// settings.gradle.kts 里必须有这条仓库，否则解析不到 com.pico.spatial
maven { url = uri("https://artifact.bytedance.com/repository/Volcengine") }
```

模板工程是 `:app` + `:editor-asset` 两个 module，**模板里的 `sdk_version` 是占位符**，
生成后必须改成实际版本号——不要猜。

### 1.3 本机有两份 SDK 目录，别混用（2026-11-02 实测）

| 目录 | 装了什么 | 谁用它 |
| --- | --- | --- |
| `E:\AndroidDev\sdk` | `platforms\android-35`（android.jar 齐全）+ `sources\android-35` | **构建**。`local.properties` 的 `sdk.dir` 指的就是这份 |
| `E:\AndroidDev\pico-sdk` | `emulator` / `platform-tools` / `system-images`，`platforms` **只有 `android-34`** | **模拟器启动**与 adb（见 §3 的三个环境变量） |

**踩坑形态**：任何按 `ANDROID_HOME` 去查 platform 的工具，如果把 `ANDROID_HOME` 指到
`pico-sdk`，就会得到「Android SDK 已装，但缺 Platform 35 / Sources for Android 35」这种
**假阳性**（`pico-cli doctor` 实测就是如此，报了三道 error）。

处置：
- 给这类工具设 `ANDROID_HOME=E:\AndroidDev\sdk`；
- **看到"缺 platform"先核对 `platforms` 目录，不要重装 SDK**（项目 `compileSdk`/`minSdk`/`targetSdk` 都是 35，能 `assembleDebug` 就说明 35 在）。

---

## 2. 安装链（从零到能跑）

```
① Android Studio 2025.1.x（四个版本之一）
② SDK Manager → SDK Platform 35 + Sources for Android 35（+ 36 视项目需要）
③ Plugins → Install Plugin from Disk → pico-spatial-plugin-6.1.1.zip
④ Settings → Languages & Frameworks → PICO Spatial Tools
     → 勾选 PICO Emulator → Apply（下载模拟器到 SDK 目录）
⑤ Device Manager → + → Create PICO Emulator
```

⚠️ **模拟器不是独立程序**：它由 PICO Spatial Tools 下载并注册成 Device Manager 里的一台虚拟设备。
但它**可以由命令行直接启动**（见 §3），这在做自动化时更方便。

---

## 3. 命令行启动（自动化首选）

```powershell
# 每次都需要的三个环境变量；不设会报 Unknown AVD name [Pico]
$env:ANDROID_AVD_HOME  = "E:\AndroidDev\avd"
$env:ANDROID_SDK_ROOT  = "E:\AndroidDev\pico-sdk"
$env:ANDROID_HOME      = "E:\AndroidDev\pico-sdk"

# 正常启动（走快照，快）
E:\AndroidDev\pico-sdk\emulator\emulator.exe -avd Pico -gpu angle_indirect -allow-host-audio -writable-system

# 冷启动（快照可疑时用；见 §4）
E:\AndroidDev\pico-sdk\emulator\emulator.exe -avd Pico -gpu angle_indirect -allow-host-audio -writable-system -no-snapshot-load
```

| 参数 | 为什么这么写 |
| --- | --- |
| `-avd Pico` | AVD 名；实际目录 `E:\AndroidDev\avd\Pico.avd` |
| `-gpu angle_indirect` | 本机可用的 GPU 后端；`host` 在部分驱动上花屏 |
| `-allow-host-audio` | 需要听 3D 音频时必须加 |
| `-writable-system` | 要改系统分区（如推文件）时用；不加则 `/system` 只读 |
| `-no-snapshot-load` | **跳过快照**，用于从损坏快照里恢复，或想要干净初始状态 |

默认分辨率 **2064×2208**（2K）。改分辨率要改 AVD 的 `config.ini`，但**改了之后
PICO 侧按 2K 做的布局会变形**，非必要不要动。

### 3.1 `pico-cli emulator start` 不会拒绝「已经有一台在跑」（2026-12-03 实测）

**事实**：已有一台在跑时再发 `pico-cli emulator start`，命令**不报错、也不复用**，
而是再拉起一个 AVD 实例（本机实测是 `Pico_Emulator_6_2`，落在 `emulator-5556`），
于是 `adb devices` 出现两台 `device`。

**证据**：2026-12-03 11:0x，一条后台执行的 `pico-cli emulator stop` 没能停掉旧实例，
紧随其后的 `start` 拉起了第二台：

| serial | AVD | `/proc/uptime` | 说明 |
| --- | --- | --- | --- |
| `emulator-5554` | `Pico` | 31 637 s（约 8.8 h） | 旧实例，应用与调试通道都在它上面 |
| `emulator-5556` | `Pico_Emulator_6_2` | 1 935 s（约 32 min） | 新建的空实例，什么都没装 |

**影响**（这才是要记住的部分）：`adb` / `pico-cli` 不带 `-s` 时直接失败
`adb: more than one device/emulator`；而不少脚本（含 `tools/debug/send-command.ps1`
里的 `adb forward`）都没带 `-s`，于是表现为「调试通道好好的却发不出指令」。

**处理**：
1. 先确认要保留哪一台：`adb -s <serial> shell pidof com.spacetraveler`（有进程的那台）。
2. 收掉多余的：`adb -s <serial> emu kill`（回 `OK: killing emulator`）。
3. `adb devices` 只剩一台后再跑脚本；必要时 `$env:ANDROID_SERIAL = 'emulator-5554'`
   或在每条 `adb` 上加 `-s`。
4. **`emulator stop` 不保证同步完成**：它会挂住/超时，别假设「stop 之后就没有了」，
   要拿 `adb devices` 的实际输出确认。

**档位**：模拟器已验证（2026-12-03）。

---

## 4. 快照 / 内存故障处理（2026-10-31 实录）

### 4.1 症状链

1. 保存快照时宿主卡住（鼠标转圈、模拟器无响应）
2. 强行关掉后重新启动，App 在启动后 **12–24 秒**被杀，日志：

```
SPC-spac17-SpatialInstance: Kill self because of LowMemory.
```

3. 反复重启现象一致。

### 4.2 根因

快照里的内存状态是损坏的：恢复后可用内存（含 swap）低于系统阈值，
低内存杀手把前台 App 杀掉。**不是应用自己的内存泄漏。**

### 4.3 恢复步骤（按顺序，前一步不行再下一步）

```powershell
# ① 确认没有残留进程
Get-Process | Where-Object { $_.ProcessName -match 'emulator|qemu' } | Select-Object Id, ProcessName

# ② 删掉锁文件（异常退出会留下）
Remove-Item "E:\AndroidDev\avd\Pico.avd\multiinstance.lock" -ErrorAction SilentlyContinue
Remove-Item "E:\AndroidDev\avd\Pico.avd\hardware-qemu.ini.lock" -ErrorAction SilentlyContinue

# ③ 冷启动
$env:ANDROID_AVD_HOME="E:\AndroidDev\avd"; $env:ANDROID_SDK_ROOT="E:\AndroidDev\pico-sdk"; $env:ANDROID_HOME="E:\AndroidDev\pico-sdk"
E:\AndroidDev\pico-sdk\emulator\emulator.exe -avd Pico -gpu angle_indirect -allow-host-audio -writable-system -no-snapshot-load
```

冷启动后可用内存回到约 **1.9 GB**（`adb shell cat /proc/meminfo` 里 `MemAvailable`），
App 能稳定存活。

### 4.4 预防

| 做法 | 原因 |
| --- | --- |
| 不要在模拟器「正在保存快照」时关窗口 | 这就是快照损坏的主因 |
| 同时在跑 Android Studio 构建 / Unity 编辑器时，先确认内存够 | 本机物理 16 GB，`memoryCheckFloorGb=15`，余量很小 |
| 出现 LowMemory 就先冷启动，不要连续热重启 | 热启动会反复恢复同一份坏快照 |

### 4.5 「整个模拟器窗口卡死」不是应用卡死 —— 四步判据（2026-11-06 实测）

**事实**：症状是**宿主窗口整体卡住**（鼠标转圈、窗口拖不动、关不掉），设备内 App 看起来也不动了，
但 App 其实还活着。此时 `adb emu kill` 会回 `OK: killing emulator, bye bye`，**qemu 进程却不退出**。

**证据**（2026-11-06 19:30 现场，SpaceTraveler）：

| 判据 | 读到的值 | 说明 |
| --- | --- | --- |
| `adb logcat -d --pid=<app>` | 有输出、`Background concurrent mark compact GC` 正常 | 进程在跑，GC 没抖 |
| `adb shell run-as <pkg> kill -3 <pid>` | `dump java stack succeed` / `Wrote stack traces to tombstoned` | 主线程能被信号打断 ⇒ 没死锁 |
| `adb shell ls /data/anr` | 最新 trace 是当天早些时候，**没有新文件** | 系统没判 ANR |
| `SpatialRuntimeService` Watchdog | `lastRenderTime` 每行都在增长 | 合成器仍在收帧 |
| 宿主 `Win32_OperatingSystem.FreePhysicalMemory` | **1.0 GB / 16 GB** | 真正的瓶颈 |
| 宿主 `qemu-system-x86_64` 工作集 | 2.9–5.9 GB（冷启动瞬间更高） | 16 GB 机器上余量极小 |

**结论**：窗口级卡死 + 宿主内存余量 ≤ 1 GB ⇒ 按**模拟器/宿主**问题处理，不要去查 App 的缺陷库。

**处理**（顺序执行）：

```powershell
adb emu kill                                   # 先礼后兵；注意它可能回 OK 但不真退
Get-Process | Where-Object { $_.ProcessName -match 'qemu|emulator' } | Stop-Process -Force
Remove-Item "E:\AndroidDev\avd\Pico.avd\multiinstance.lock" -ErrorAction SilentlyContinue
Remove-Item "E:\AndroidDev\avd\Pico.avd\hardware-qemu.ini.lock" -ErrorAction SilentlyContinue
# 冷启动（见 §4.3）
```

实测：强行结束后宿主可用内存从 1.0 GB 回到 **5.9 GB**；冷启动完成、进 Stage 后回落到 **1.1 GB**
（qemu 工作集 5.9 GB），设备内 `MemAvailable` 约 **1.0 GB**。所以这套操作**只解决「当前这一次」**，
不是把余量变宽 —— 16 GB 机器同时开模拟器 + IDE + 其他 Electron 应用，本来就在临界线上。

**档位**：`模拟器已验证`（宿主内存与进程状态是实测读数；"窗口卡死由宿主内存不足引起"是**推断**，
未做"关掉其他应用后复测"的对照）。

### 4.6 宿主内存清理的实测收益（2026-11-06，16 GB 机器）

**先看提交内存，不是「可用内存」**：`\Memory\Available MBytes` 到 0 时提交量往往已顶格，
此时真正的判据是 `Committed Bytes / Commit Limit`（提交上限 = 物理 + 页面文件当前大小）。

清理前：`Committed 34.99 GB / Limit 35.75 GB`、`Available 0 MB`、内存压缩 375 MB。

| 动作 | 释放提交 | 是否需提权 | 备注 |
| --- | --- | --- | --- |
| `gradlew.bat --stop`（Gradle + Kotlin 守护进程） | **1.84 GB** | 否 | 下次构建自动重启，零副作用 |
| 关豆包（13 进程） | 1.31 GB | 否 | 用户应用 |
| 关 Steam / steamwebhelper（23 进程） | 1.29 GB | 否 | 用户应用 |
| 全部 127 个运行中服务 | **仅约 0.79 GB** | 是 + 重启 | 可安全禁用的几项合计 0.15–0.25 GB |

**结论**：在这台机器上**关一个普通 Electron 应用 ≈ 关十个 Windows 服务**。想省内存先关应用，
「禁用系统服务」是收益最低的一档。清理后：`Committed 30.12 GB`、`Available 2266 MB`，
qemu 工作集从 5946 MB 被系统修剪到 4969 MB。

**关于 `hw.ramSize`**：guest RAM 是宿主内存 1:1 换来的（qemu 私有内存 ≈ `hw.ramSize` + 1.5 GB）。
本机宿主 39.4 GB，**2026-11-14 起固定给 16 GB**（`hw.ramSize=16384`，实测 `MemTotal 15.6 GiB`、
`MemAvailable 12.1 GB`，点图标启动链稳定）。
但**宿主没余量时不要调大**：4 GB 配额的年代，宿主只剩 2.3 GB 可用还能跑，
调到 16 GB 却同时开着十几个 Electron 应用，只会让宿主先崩。判断依据是
「宿主 `Available` − 16 GB 是否仍 > 6 GB」。

---

## 5. 左侧栏与调试面板（自动化要用的句柄）

模拟器是 Qt/AOSP 混合外壳，用 **Windows UI Automation** 能拿到控件树，
比截屏识别可靠（截屏在黑底/白底两种失败模式下都拿不到内容）。

| 控件 AutomationId | 用途 |
| --- | --- |
| `LeftToolWindow.mainWidget.controller_button` | 切换「手柄」模式 |
| `LeftToolWindow.mainWidget.keyboard_button` | 开关键盘输入映射 |
| `LeftToolWindow.mainWidget.settings_button` | 打开设置面板 |
| `PicoExtendedWindow...` | 设置面板的各个页面（性能 / 调试 / 手势追踪…） |

**截图**：宿主 `ImageGrab` / `CopyFromScreen` 拿到的是**白屏**（窗口画面在 GPU 合成层里）。
三条可用路径，按优先级：

| 方式 | 说明 |
| --- | --- |
| `adb shell screencap -p`（或 `adb exec-out screencap -p`） | 常路，2064×2208，见 C11 / C12 |
| `adb emu screenrecord screenshot <宿主绝对目录>` | 模拟器自带 API，内容与上一条同帧；**目录必须已存在**，见 C39 |
| `PrintWindow(hwnd, dc, PW_RENDERFULLCONTENT)` | 只在 adb 不通时兜底，只有窗口尺寸 682×761，见 C40 |

```powershell
adb shell screencap -p /sdcard/s.png
adb pull /sdcard/s.png .\artifacts\s.png
```

**视角**：没有可用 API。底部工具栏的相机按钮实测无效，控制台也没有 XR 命令（见 C41）。
要换观察位置只能改内容（把物体 / 整个场景挪到眼前），不要指望移动模拟器相机。

---

## 6. 常用命令

```powershell
adb devices
adb install -r app\build\outputs\apk\debug\app-debug.apk
adb shell am start -n <package>/.MainActivity
adb logcat -d -s <TAG>
adb shell cat /proc/meminfo          # 看 MemAvailable
adb emu help                          # 模拟器控制台能力（没有手柄/手部相关命令）
```

---

## 7. 坑位速查

| 坑 | 现象 | 处理 |
| --- | --- | --- |
| 缺 `ANDROID_AVD_HOME` | `Unknown AVD name [Pico]` | 补齐三个环境变量 |
| 快照损坏 | `Kill self because of LowMemory.` | 冷启动 + 删锁文件（§4） |
| 只升 BOM 不升插件 | 编译找不到 API | 版本配套（§1.1） |
| 模板 `sdk_version` 占位符 | 构建报未解析版本 | 显式写实际版本 |
| 改分辨率 | 布局塌陷 | 不要动，按 2K 设计 |
| 宿主截屏全白/全黑 | 看不出界面 | 用 `screencap`（或 `PrintWindow` + `PW_RENDERFULLCONTENT`，见 C40） |
| `/system` 只读 | 推文件失败 | 加 `-writable-system`（需重启动） |
| 一次开两个 AVD | 内存不足，两边都卡 | 一次只开一个 |

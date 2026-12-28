# 在飞船里使用 PICO 和 Windows 应用

2026-12-26 · 可行性复评 · PICO Space Pro（PSP）/ PICO OS 6 · 未改变产品行为

判断标准是用户能否一边看见仍在运行的飞船，一边操作目标应用。能启动进程、能看到画面、能实际交互，分开验收。

| 目标 | 保留完整飞船 | 判断 |
| --- | --- | --- |
| 把已安装的任意 PSP 应用原生窗口摆进舱内 | 要 | 当前公开的 PICO Spatial SDK 不支持跨应用同屏 |
| 用 PSP 原生应用，同时看航行状态 | 否 | 关闭 Stage，回到 Shared Space，保留一个有边界的航行窗口。需验证切换和恢复 |
| 在舱内使用特定服务 | 是 | 可接入网页版、对方 SDK 或双方约定的内容接口，由飞船自己的窗口呈现 |
| 在舱内使用 Windows 软件，有可用电脑 | 是 | 建议先试浏览器远程桌面，再按需求做单应用串流 |
| 在舱内离线运行少量 Windows 程序 | 是 | Android 已有适配先例。需单独验证运行时、显示和交互，暂不建议并入正式包 |

## 1. 现在已经是混合现实

[清单](../../app/src/main/AndroidManifest.xml#L86)把默认容器设为 `LaunchStage`，样式为 `Mixed`，沉浸度初值为 0。
[mainApp](../../app/src/main/java/com/spacetraveler/Main.kt#L47) 的 `DefaultStage` 经 [HomePage](../../app/src/main/java/com/spacetraveler/content/HomePage.kt#L79) 直接显示舱内场景。
[回舱](../../app/src/main/java/com/spacetraveler/content/EgressStageTransition.kt#L148)也显式选用 `StageStyle.Mixed`。

- **样式**决定透视和虚拟环境的呈现。切到 Mixed 或调低 Progressive 的沉浸度都不会释放空间。
- **空间状态**决定哪些应用可以同时显示。打开任意 Stage 就进入 Full Space。此时允许同一应用的一个 Stage 和多个窗口，其他应用窗口转入后台。关闭 Stage 后回到 Shared Space，多个应用可以各自提供 Planar 或 Volumetric 窗口。目标应用若也打开 Stage，就会再次独占空间。见 [PICO 空间容器与空间状态](https://developer.picoxr.com/zh/document/spatial-sdk/learn-about-spatial-containers-and-space-states/) 和 [SpaceState](https://developer.picoxr.com/spatial-api/6.2.8/spatialpack/core/com.pico.spatial.core.container/-space-state/index.html)。
- **系统绘制窗口边框，飞船提供内容。** 多媒体 `MediaScreen` 和天文资料窗都在 [mainApp](../../app/src/main/java/com/spacetraveler/Main.kt#L62) 声明，所以能与舱内同时显示。在舱内再开一个本应用窗口也不会转回共享空间。

### 这次重新核对了什么

| 证据 | 结论和适用范围 |
| --- | --- |
| [项目 BOM 6.2.8](../../gradle/libs.versions.toml#L13) 与 [公开 Maven 仓库](https://artifact.bytedance.com/repository/Volcengine/com/pico/spatial/bom/maven-metadata.xml)本次返回的发布版 [6.3.4](https://developer.picoxr.com/document/spatial-sdk/release-notes/) | 下载两版 `ui:platform`、`core:core` 的 AAR，用 `javap -public` 对照。两版 `SpatialNavigator.openWindowContainer` 都接收 id、tag、Bundle，没有指定外部应用的参数。`SpaceState` 均为 UNKNOWN、SHARED_SPACE、FULL_SPACE。两版均可查询 `getSelfSpaceState()` 和取得 `SurfaceRenderTexture.acquireSurface()`。未发现升级即可跨应用同屏的依据 |
| [BUG-0319 模拟器日志](../bugs/BUG-0319-musicbox-add-music-crashes-stage.md#L43) | PICO Emulator 6.2.1 上，系统文件选择器启动成功，随后桌面回到前台、Stage 的窗口面销毁，飞船进程仍在。这个案例说明启动成功也可能失去座舱。不能据此推断所有应用在真机上的跳转细节 |
| Android 的 [Activity 嵌入](https://developer.android.com/develop/ui/views/layout/activity-embedding#cross-application)、[虚拟显示启动策略](https://source.android.com/docs/core/display/multi_display/activity-launch) 和 [MediaProjection](https://developer.android.com/media/grow/media-projection) | 跨应用嵌入要求目标方允许，虚拟显示有启动限制，投屏需用户授权且只提供画面。这些 API 都不能保证任意 PSP 应用在后台持续出图、接受操作并与 Stage 共存 |

### 如果必须用 PSP 原生窗口

建议先验证一次往返。用户主动暂停飞行，保存状态，关闭 Stage，通过系统打开目标窗口应用。此时保留一个显示目的地、位置和“回舱”的本应用窗口。回舱后其他应用窗口重新转入后台。

1. 先单独测试当前默认 Stage 关闭时，预先打开的航行窗口能否在 Shared Space 继续操作。记录空间状态、窗口生命周期和焦点。如果窗口跟随销毁，再验证以 `DefaultWindowContainer` 作入口、按需开舱内 Stage 的方案。后者会改变启动和权限申请流程。
2. [暂停存档](../../app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt#L2106)可复用。共享时先显示已保存的状态，不承诺后台持续飞行。[现有切换逻辑](../../app/src/main/java/com/spacetraveler/media/adapter/MediaStageTransition.kt#L30)可参考，但应从仍在的窗口发起回舱，不能依赖已销毁的 Stage。重开后检查房间对齐、舷窗、航向和锁定目标。
3. Shared Space 的窗口边界会裁切内容，[空间网格](https://developer.picoxr.com/document/spatial-sdk/spatial-mesh/)和[空间锚点](https://developer.picoxr.com/zh/document/spatial-sdk/spatial-anchor/)依赖 Full Space。可做一扇星景窗或仪表，无法原样保留贴合整间房的舱壁、遮挡和舷窗。若完整飞船是硬要求，这条方案不满足需求。

## 2. 保留飞船，操作 Windows 应用

**可复用的部分是本应用的窗口、显示和部分输入。** [多媒体浏览器](multimedia-browser.md)使用 [GeckoBrowserEngine](../../app/src/main/java/com/spacetraveler/browser/adapter/GeckoBrowserEngine.kt#L276) 向 Android Surface 写入网页画面，[BrowserQuadRig](../../app/src/main/java/com/spacetraveler/browser/adapter/BrowserQuadRig.kt) 通过 [VideoComponent](https://developer.picoxr.com/document/spatial-sdk/use-video-component/) 显示纹理。[BrowserInputBridge](../../app/src/main/java/com/spacetraveler/browser/adapter/BrowserInputBridge.kt#L47) 只把单指操作换算为网页触摸事件。当前实现没有通用的桌面键鼠和输入法转发能力。

### 有电脑时优先验证远程操作

1. 在受信任的局域网部署经过认证的 [Apache Guacamole](https://guacamole.apache.org/)，从现有浏览器经 HTTPS 连接网关，网关再访问已授权的 RDP 或 VNC 主机。首轮用一个窗口打开文本编辑器，不改 APK。先验证普通桌面。仅在服务端已发布 [RemoteApp](https://guacamole.apache.org/doc/gug/configuring-guacamole.html#remoteapp) 时才按单应用验收。
2. 如果必须只显示电脑上选中的一个窗口，可后续验证 [Windows.Graphics.Capture](https://learn.microsoft.com/en-us/windows/apps/develop/media-authoring-processing/screen-capture) 采集、视频传输、头显解码到独立 Surface 的链路。采集本身不负责反向控制，还要实现配对授权、坐标换算、输入回传和失焦释放。不能让解码器和 Gecko 同时写一个 Surface。
3. 这条路线需要电脑和网络。它能在同一个 Stage 中保留飞船与工作内容，不需要在头显上运行 Proton。单独启动另一个远程桌面客户端仍受第 1 节的跨应用规则约束。

### 必须离线时，单独验证 Android 兼容运行时

[Valve Proton](https://github.com/ValveSoftware/Proton/tree/proton_11.0#arm64-builds) 面向 Linux 和 Steam，基于 Wine，已有 ARM64 构建。ARM64 解决了目标架构的一部分，仍需适配 Android 用户空间、进程、图形输出和输入。未找到可直接添加到本项目的 Valve Android 嵌入式 SDK。

| 层次 | 可行性依据和剩余工作 |
| --- | --- |
| 运行 Windows 程序 | [GameNative](https://github.com/utkarshdalal/GameNative/releases) 在 Android 上组合了 Proton、FEX、Box64 等组件。[Winlator](https://github.com/brunodev85/winlator) 是 Wine 与 Box86/Box64 的另一条路线。普通 x86/x64 程序需要指令翻译。先试轻量 Win32/GDI 工具，具体 .NET、WebView2、Direct3D 或驱动依赖要逐个验证 |
| Android 适配 | [本项目](../../app/build.gradle.kts#L136)面向 API 35、真机 arm64-v8a。[Android 对可写目录执行文件有限制](https://developer.android.com/about/versions/10/behavior-changes-10#execute-permission)，不能假设解压 Linux 运行时后可直接启动。[GameNative 构建配置](https://github.com/utkarshdalal/GameNative/blob/master/app/build.gradle.kts)有面向 API 36 的 modern 变体，值得参考。Quest 构建不能证明 PSP 兼容 |
| 与飞船同屏 | 独立 APK 跑通只能验证程序兼容性。还要让运行时不另开前台 Activity，向飞船提供可持续更新的画面，并接收输入。先用一个窗口装一个虚拟桌面。要让多个 Win32 窗口各自可拖，还需处理弹窗、层级、焦点与窗口生命周期 |
| 隔离与分发 | 仅用来源可控的测试程序，不给客体访问浏览器会话、共享盘凭据和存档。拆进程可隔离部分故障，同 UID 进程仍共享应用权限。发布前逐项核对[项目许可](../../LICENSE)、[GameNative 的 GPL 3.0](https://github.com/utkarshdalal/GameNative#license) 和 [Proton 各组件许可](https://github.com/ValveSoftware/Proton/blob/proton_11.0/LICENSE)，本次未引入依赖 |

## 3. 真机验证顺序与停止条件

以下均为建议测试，尚未在 PSP 上执行。先记录系统版本、SDK 版本和目标应用，再用同一存档、同一航段做对照。

1. **原生 PSP 窗口**。用本应用资料窗作对照，再试一个已安装的普通窗口应用。记录 `getSelfSpaceState()`、Stage 的暂停与销毁、外窗可见性、输入焦点。只有双方持续刷新、能轮流操作且飞船没有重建才算同屏。若系统切换空间，单独验共享窗口和回舱恢复。
2. **远程窗口**。在静止和巡航两种状态测试眼手点选、拖选、滚动、右键、中文输入、组合键、断线重连和关闭。输入窗口失焦时不得残留按键或误触驾驶。先用现有页面，只有交互和延迟不达标时再评估专用客户端。
3. **本机运行**。仅在需要离线且有明确目标程序时启动。先做独立 ARM64 测试，再测无外部前台窗口时的持续绘制与输入，最后与飞船并行。如果必须抢占前台，停止集成。对比纯飞船、远程和本地三组的呈现帧时间、长帧、输入延迟、内存峰值与持续运行后的热降频。x86_64 模拟器无法代替这组测量。

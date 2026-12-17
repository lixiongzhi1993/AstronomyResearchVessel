# 行星光照与启动 ANR 排查

2026-12-18，PICO 模拟器，调试版 0.8.1。飞船静止，使用真实太阳方向，关闭 HUD。用项目的 `qa_replay.py` 和 `shot.py` 连拍选帧。下图均取原始左眼图像中的同一区域，等比缩小，未调整亮度。没有在真机上复测。

## 行星居中时亮面停在原处

火星离地 10,900 km，等全球贴图加载完，保持火星居中，翻滚 180°。太阳相对船头的方位从 +90° 变为 −90°。旧版要再偏航 0.5° 才能更新光照。修复后，地貌与亮面一起转动。

| 起始，太阳在右 | 旧版翻滚后，太阳在左 | 修复后翻滚，太阳在左 |
| --- | --- | --- |
| ![火星右侧受光](start.png) | ![旧版右侧仍亮](before-roll.png) | ![修复后左侧受光](after-roll.png) |
| 左 28.0，右 79.1 | 左 28.0，右 79.1 | 左 77.9，右 27.7 |

复测命令按顺序执行。每次读数前等画面稳定。

1. `sun phase auto`，`land 10900000 3 0 95.82785`，`face body 4`。
2. 等候全球贴图，执行 `target angle 太阳` 和 `surface gpu status`，确认火星由 GPU 圆面绘制。
3. 执行 `turn 0 0 180`，再次读取太阳方位，比较亮面。执行 `turn 0.5 0` 后再检查一次。

旧版只比较球心方向、距离、尺寸和天体坐标系中的太阳方向。等距绕行并保持居中时，这些量可以不变，而可见半球已经变化。[圆面刷新判断](../../../app/src/main/java/com/spacetraveler/surface/gpu/PlanetSurfaceRecipe.kt) 现在还比较天体三轴与上一次成功写入的姿态。球面和星环初次创建时也使用与其位置一致的天球姿态。

## 从太阳和火星之间看向火星

沿用 `face body 4`，将 `land` 的经度分别设为 185.82785° 和 5.82785°。前者太阳在船后，后者在火星方向。两条路径都能区分昼夜。旧版直接摆位也能出现正确的昼夜，复现的是姿态变化后保留旧光照的问题。

| 修复后 | 日面，太阳夹角 180° | 夜面，太阳夹角 0° |
| --- | --- | --- |
| GPU 圆面，离地 10,900 km | ![日面](day.png) | ![夜面](night.png) |
| 中央灰度均值 | 94.6 | 43.8，移回夜面仍为 43.8 |
| 球面网格，离地 15,400 km | ![球面日面](sphere-day.png) | ![球面夜面](sphere-night.png) |
| 中央灰度均值 | 91.6 | 24.1 |

读数取 2064 × 2208 原图的 8 位灰度均值。左右采样框分别为 (955,845)–(1120,1065) 和 (1240,845)–(1405,1065)，中央为 (1050,840)–(1310,1060)，右、下边界不计入。仅用于同视角比较。相关 12 个测试类的 111 项单测通过，包含行星与卫星的正反相位、等距绕行、滚转及微小抖动。Debug APK 构建通过。

## 两类 ANR

### 前台失焦事件超时

模拟器的 Android 事件日志记录到 `com.spacetraveler.routeqa` 两次等待 `FocusEvent(hasFocus=false)` 超过 5 秒。00:44:26.402 的进程为 5433，01:06:04.564 的进程为 11246。两次均发生在空间授权界面接管焦点时。12 月 17 日 23:22:45.225，`com.spacetraveler.skyqa` 也有同类超时。本次记录中未见 `com.spacetraveler` 主进程发生该事件。各包共用的启动路径仍有风险。

下表对齐 PID 11246 的 Android events、ActivityThread 超时采样和应用日志。时间为模拟器本地时间。

| 时间 | 观察 |
| --- | --- |
| 01:05:59.018–59.029 | 系统创建空间权限窗口，应用记录请求 `SPATIAL_DATA`。 |
| 01:05:59.542–59.543 | `topResumeLossTimeout` 采样在 `nativeCreateUnlitMaterial`，`pauseTimeout` 采样在 `UnlitMaterial.setBaseColor` 内的 `runBlocking`。两条调用栈都经过 `bindContent → placeImmersiveAnchorIfNeeded → setAnchor → ensureRig → ImmersiveStarMapRig.additiveMaterial`。 |
| 01:05:59.559 | `input_focus` 记录启动界面失焦。 |
| 01:06:03.769 | 主线程完成沉浸星图装配。从创建星图实体算起约 4.23 秒，日志显示请求为 false，星图处于隐藏状态。 |
| 01:06:03.997–05.158 | 主线程装配 HUD，期间 04.564 系统报告 `am_anr`。 |
| 01:06:06.088–06.227 | 导航球和中间屏就绪，系统记录 `wm_on_paused_called`，距失焦 6.668 秒，暂停回调自身耗时 0 ms。 |
| 01:06:06.250 | Choreographer 报告跳过 431 帧。 |

主线程同步创建多个场景组件，延误了焦点事件和生命周期回调。系统完整抓栈超时，表中采样不能证明某一次材质调用阻塞了整整 5 秒。该次行星着色器预热在另一个线程上于 01:05:59.846 完成，耗时 619 ms。

建议先从 [星图锚点初始化](../../../app/src/main/java/com/spacetraveler/starmap/immersive/adapter/ImmersiveStarMapHost.kt) 入手。首次定位只保存姿态，等授权结束或用户请求星图后再分帧创建实体，检查 `rigReady` 与显示选择之间的依赖。用首次申请权限和已授权两种冷启动作对照。

### 浏览器子进程启动超时

旧版主包在 01:21:46.274 创建 Gecko 子进程 `com.spacetraveler:tab29`（PID 15521），01:21:46.630 已绑定。系统于 01:22:01.651 延长启动期限 11,346 ms，01:22:11.163 子进程仍在注册 PICO `AppFormBridge` 监听器。01:22:13.038 系统报告 `failed to complete startup`，距创建约 26.8 秒，01:22:26.009 终止子进程。主进程仍可执行飞行指令。

这与 [BUG-0400](../../bugs/BUG-0400-browser-process-start-anr.md) 一致。系统抓栈超时。ANR 报告中 CPU 压力 `some avg10=79.72`，同期有 APK 备份读取，无法据此确定具体阻塞函数。[舱内场景](../../../app/src/main/java/com/spacetraveler/content/UniverseStage.kt) 会预热 Gecko，[应用入口](../../../app/src/main/java/com/spacetraveler/platform/SpatialApplication.kt) 也没有显式区分主进程和浏览器子进程。建议在无并行构建和备份的环境下，分别测量浏览器预热时机和子进程空间初始化成本。

本次只诊断启动 ANR，未改动启动、权限或浏览器流程。

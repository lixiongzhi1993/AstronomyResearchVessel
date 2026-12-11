# 真机逐模块帧探针 2026-12-10：用例、帧内联动与探针落点

- 环境：PICO Space Pro（真机，Wi-Fi ADB 8020）；本轮只部署探针，**数据待采**
- 代码：`debug/perf/ProbeMeter.kt`（帧外任务 / 独立帧循环）、`debug/perf/PerfLiveReporter.kt`（每 5 s 自报）
- 读数：`PERF:` / `PERF-LIVE:` / `PERF-PROBE:` 三类日志，全部经 `SpaceTraveler` tag
- 档位：**探针代码 `模拟器已验证`（编译 + JVM 单测）；真机读数 `未验证`**
- **本计划的第一批真机读数已采**（跃迁段）：见
  [`2026-12-10-real-device-warp-frame-budget.md`](2026-12-10-real-device-warp-frame-budget.md)
  —— 舱内 / 跃迁已覆盖；地表 / BGM / 浏览器 / 3D 视频四个用例仍未采。

> 一句话：**主舞台帧内**用已有的 `perfTrace` 切片（`ST/*`）回答"每个组件每帧几毫秒"；
> **不在主舞台循环里的成本**（BGM 生成 / PCM 拉取 / 地表 Stage / 视频页 / 浏览器）用
> `ProbeMeter` 按任务或独立帧循环记。两者**不相加**进同一个帧体，避免分母混用。

---

## 1. 探针分层（先分清"谁在量什么"）

| 层 | 量什么 | 代码 | 读数 |
| --- | --- | --- | --- |
| 主舞台帧 | 间隔 / 帧体 / p95 / fps | `FrameBudgetMeter`（`UniverseStage`） | `FRAME:` 慢帧、`PERF-LIVE: 主舞台` |
| 主舞台切片 | 每个 `perfTrace` 每帧耗时 | `SectionMeter` + `FrameSectionRecorder` | `perf report` / `perf report raw` |
| 帧外任务 | 每次调用的次数 / 合计 / 均值 / 最大 | `ProbeMeter.record` | `PERF-PROBE: 任务` |
| 独立帧循环 | 间隔 / 帧体 / fps | `ProbeMeter.recordLoop` | `PERF-PROBE: 循环` / `PERF-LIVE` |
| 周期自报 | 上述三者的紧凑摘要，每 5 s | `PerfLiveReporter` | `PERF-LIVE:` |
| 兄弟进程 | Gecko / `:gpu` / media 子进程 CPU | `ProcessResourceMonitor` | `perf children` |
| 平台层帧时间 | App/Sys FPS、GPU、温度 | `pico-cli perf live run` | 宿主机终端 |

**边界**：GPU 片元、视频解码、网页排版与合成都在别的进程 / 平台运行时里，应用内探针
**拿不到**它们的逐帧时间；只能看"帧间隔 − 帧体"（本文称"非我方"）与 `perf children` /
`pico-cli perf live`。不要用我们的 CPU 读数冒充 GPU 结论。

---

## 2. 各用例的每帧联动与探针落点

### A. 舱内 / 巡航（主舞台）

| 每帧在跑什么 | 画面 | 数据 / 交互 | 探针 |
| --- | --- | --- | --- |
| `advanceSession` → `systemCruise` / `cruiseProximity` | 天体位置、轨道环、导航球 | 飞控状态、档位、目标锁定 | `ST/advanceSession`、`ST/systemCruise`、`ST/cruiseProximity`、`ST/updateNavSphere` |
| 舷窗建窗 / 判档 / 跟眼 | Portal 内天空球、天体、星尘 | 眼位 → 窗面、世界内容档 | `ST/portholeBuild`、`ST/windowCull`、`ST/worldContentTier`、`ST/followEye` |
| 天空层与天体 | 背景球（天图 / 星点 / 星云 / 深空）、行星代理 | 天空层队列、渲染分级 | `ST/skyLayers`、`ST/skyProxy`、`ST/cruiseSkyUpdate`、`ST/proceduralSky`、`ST/renderTiers` |
| 望远镜 / 座舱 / HUD / 星图 | 装配体、四面板、全息沙盘 | 手部 / 手柄 / 眼追输入、HUD 快照 | `ST/telescope*`、`ST/cockpit`、`ST/updateHud`、`ST/starMap` |
| 音效状态机 | 无直接画面 | BGM 起停、抖动边沿、唱片机占位 | `ST/sound` |
| 主舞台帧 | 平台合成 / present | — | `PERF-LIVE: 主舞台` 的"非我方" |

### B. 跃迁飞行

| 每帧在跑什么 | 画面 | 数据 / 交互 | 探针 |
| --- | --- | --- | --- |
| 档位 / 剖面 / 限速 | 船头光束、梭形透镜 | `ThrottleTier`、β、跃迁相位 | `ST/warpShear`、`ST/warpSkyHandoff`、`ST/advanceSession` |
| 红移 / 蓝移遮罩 | 前蓝后红加法水幕 | `WarpRedshiftCurtain.Tuning`、相位、淡出 | `ST/redshiftCurtainBuild`（10 Hz 建网格）、`ST/redshiftCurtainUpload`（换网格）、`ST/redshiftCurtainOrient`（每帧朝向） |
| 星尘拖尾 | 疾驰光束 | 透镜船头方向、脏窗重烘 | `ST/starDustBake`、`ST/starDustField`、`ST/starDustSwap` |
| 天球交接 / 星系离场 | 天球撤换、星系模型 | 天空交接、越界判定 | `ST/skyFollow`、`ST/skyOrientation`、`ST/galaxyBoundary`、`ST/galaxyDeparture` |
| 平台侧 | 全屏水幕与星线的实际绘制 | GPU | 看"非我方"；不要当 CPU 成本 |

### C. 天体接近 / 降落

| 每帧在跑什么 | 画面 | 数据 / 交互 | 探针 |
| --- | --- | --- | --- |
| 接近规划 / 预载 | 目标天体逐步变大 | 距离、半角、相位、预载表 | `ST/cruiseProximity`、`ST/preloadBodies`、`ST/approachBodies` |
| 地形带 / 球面代理 | 行星表面带、代理球 | 地表几何、T2 光栅 | `ST/cruiseSurfaceBand`、`ST/bandGeom`、`ST/bandQuad`、`ST/bandContact` |
| 地表纹理（T2） | 贴地带远景纹理 | 分片光栅 + 上传 | `ST/t2Raster`、`ST/t2Bind`、`ST/t2Upload` |
| 轨道环 / 导航 | 接近轨道、导航球 | 目标与轨道半径 | `ST/approachOrbitRings`、`ST/updateNavSphere` |
| 平台侧 | 地形与水体同一次绘制 | GPU 片元 | 看"非我方"；`terrain` 模块报告会注明 CPU 读数接近 0 的原因 |

### D. 出舱 / 地表（`SurfaceStage`，独立帧循环）

| 每帧在跑什么 | 画面 | 数据 / 交互 | 探针 |
| --- | --- | --- | --- |
| 地表 Stage 帧 | 整个地表世界 | 头姿、手部、摇杆 | `loop:surface`（间隔 / 帧体 / fps） |
| 地形流式 + 锚点 + 形象 | 地形块、飞船、头像 | 块队列、世界平移、ENU→Stage | `surface.rigUpdate`、`surface.terrainTick` |
| 天空 / 云 / 大气穹顶 | 天空色、云、空气透视 | 日照、散射、云参数 | `ST/skyDomeBuild`（建网格一次）、`ST/skyDomeUpdate`（每帧 uniform）、`surface.skyLayers` |
| 回舱弹窗 / HUD | 弹窗、四屏 HUD | 扳机 / 眼追 / 手柄 | `surface.prompt`、`surface.hud` |
| 飞船空间音源 | 无直接画面 | 船体中心 → 声源 | `surface.shipCues` |

### E. 天体唱片机

| 每帧在跑什么 | 画面 | 数据 / 交互 | 探针 |
| --- | --- | --- | --- |
| 公转 / 自转 / 铃铛 / 播放状态机 | 唱片机、行星模型、轨道、铃铛 | `PlaybackSession`、`TrackSequencer`、`ObjectAudioComponent` | `ST/musicBox` |
| 音轨装载 | 无（准备阶段） | 解包后的音轨 → `AudioResource` | `audio.recordAttach`（帧外任务） |
| 起播 / seek | 波形开始 | 平台播放器、时长、进度 | `audio.recordStart`（帧外任务） |
| 平台解码 / 空间化 | 实际出声 | 平台音频进程 | `perf children` / `pico-cli perf live` |

### F. 行星系中央天体背景音乐

| 每帧在跑什么 | 画面 | 数据 / 交互 | 探针 |
| --- | --- | --- | --- |
| 状态机 / 音量 / 生命周期 | 无直接画面 | 120 s 生命周期、唱片机占位衰减 | `ST/sound` |
| 30 s 素材生成 | 无（一次性） | `DockedMusicRender.renderLoop(seed)` | `audio.bgmRender`（帧外任务，约 2–4 s） |
| PCM 拉取 | 实际出声 | 平台 `onMoreData` 回调 | `audio.bgmPull`（每次回调，约 10–20 ms 一次） |

### G. 浏览器访问网页

| 每帧在跑什么 | 画面 | 数据 / 交互 | 探针 |
| --- | --- | --- | --- |
| 窗口尺寸 → 网格 / 视口 | 网页四边形 | `BrowserQuadRig.setSize` / `bindSurface` | `browser.resize`、`browser.bindSurface`、`browser.resizeViewport` |
| 地址变化 → 加载 | 页面 | Gecko `loadIfNeeded` | `browser.load` |
| 网页排版 / 合成 | 页面像素 | Gecko 子进程 | `perf children`（Gecko 进程 CPU）；`非我方` 帧间隔 |

### H. 播放高清 3D 视频（窗口页 / 沉浸页）

| 每帧在跑什么 | 画面 | 数据 / 交互 | 探针 |
| --- | --- | --- | --- |
| 播放页帧循环 | 平面视频面 / 沉浸球面 | `withFrameNanos`、控制条、调试通道 | `loop:media` |
| 播放位置回灌 | 进度条 | `getCurrentPosition()`（跨进程） | `video.positionPoll` |
| 控制条更新 | 浮条 / 标题 / 进度 | 射线、捏合、扳机 | `video.barUpdate` |
| 建网格 / 换投影 / 换源 | 视频面几何 | `VideoPlayerComponent`、`VideoMaterial` | `video.rebuild` |
| 平台解码 / 立体合成 | 实际画面 | 平台播放器进程 | `perf children` / `pico-cli perf live` |

---

## 3. 怎么采（真机）

```powershell
# 1) 开链路 + 起会话（装包、双路日志、启动进 Stage）
powershell -File tools\device\wifi-debug.ps1 -Action start
powershell -File tools\device\test-session.ps1 -Action start -Label "2026-12-10 逐模块性能"

# 2) 打开逐组件统计（此后每 5 s 自动打 PERF-LIVE；BGM/视频/地表任务也开始记）
Invoke-WebRequest "http://<设备IP>:8766/cmd?c=perf%20on"

# 3) 每个用例开始前清一次样本（换场景 / 换功能）
Invoke-WebRequest "http://<设备IP>:8766/cmd?c=perf%20reset"

# 4) 用例结束后取全量
Invoke-WebRequest "http://<设备IP>:8766/cmd?c=perf%20report"       # 模块 + 帧外任务
Invoke-WebRequest "http://<设备IP>:8766/cmd?c=perf%20report%20raw%2060"
Invoke-WebRequest "http://<设备IP>:8766/cmd?c=perf%20children" # Gecko / GPU / media 子进程

# 5) 平台层帧时间 / GPU / 温度（宿主机）
pico-cli perf live run -app com.spacetraveler -d <IP:8020>
```

日志过滤：

```powershell
adb -s <IP:8020> logcat -d -s SpaceTraveler | Select-String "PERF-LIVE:|PERF-PROBE:|PERF:"
```

**采集顺序建议**：先进 Stage 让帧循环跑起来，再 `perf on`；每个用例只改一件事
（例如先只放唱片、再只开浏览器），否则"哪个模块贵"又只能靠猜。用例之间等一次
`PERF-LIVE`（5 s）再 `perf reset`，避免把上一段操作算进下一段。

**启动闸（2026-12-10 第二轮实测，卡了整轮）**：`am start -n com.spacetraveler/.platform.LaunchActivity`
只到「启动游戏」同意页，**HTTP 命令口 8766 不会起**。必须再点那一下：

```powershell
$q = pico-cli interact query --package com.spacetraveler -d "<IP:8020>" --format json
# 取 "<node":"n_xxx","name":"启动游戏" 里的 node，然后
pico-cli interact perform --package com.spacetraveler -d "<IP:8020>" --node n_xxx --action-id 16 --format json
```

**位置设定闸**：`land <高度> [行星下标]` 只摆位不改模式；要出舱必须先让
`landing status` 变成 `模式=LANDING 阶段=DOCKED`（`landing takeoff` → 等 100 m → `landing start` → 约 21 s）。
`模式=FLIGHT 阶段=DOCKED` 状态下 `egress` 会被拒。

**地表 Stage 的读数口**：`res` / `perf` **都不可用**（回「地表 Stage 不支持」）。只能用
`surface world`（含 `帧=(a/b)ms`、`地形tick=(a/b)ms`）与 logcat 的 `T3-FRAME` / `T3-CLOUD` / `T3-TILED`。

---

## 4. 判读口径（别把三个数混用）

| 数 | 含义 | 不能用来回答 |
| --- | --- | --- |
| 帧体均（`PERF-LIVE` 主舞台） | 我们在帧回调里的 CPU 时间 | "GPU 用了多少" |
| 非我方 = 间隔 − 帧体 | 平台渲染 + 合成 + present + 等待 | "我们的某个组件多贵" |
| 任务均 / 最大（`PERF-PROBE`） | 该任务每次调用的成本 | "每帧都这么贵"（先看次数） |
| 循环帧体均（`loop:surface` / `loop:media`） | 那条 Stage 回调里的我们的时间 | 主舞台的帧体 |

- `audio.bgmRender` 只应出现 **1 次 / 每个行星系**；次数变多说明在重复生成（先查 `renderedSystemId`）。
- `audio.bgmPull` 次数 ≈ 播放时长 ÷ 回调周期；均值应是微秒级。若均值到毫秒级，先查
  音频线程是否被我们的锁/日志拖住（`ProbeMeter.record` 只加锁做整数加法，不打日志）。
- `surface.terrainTick` 是地表 Stage 每帧地形成本（建块 + 上传）；`surface.rigUpdate` 是整段。
  两者差值就是天空 / 形象 / 门 / HUD 等其余部分。
- `video.positionPoll` 是跨进程调用；它对"视频页掉帧"的嫌疑排序高于 `video.barUpdate`。
- `ST/redshiftCurtainBuild` 只在 10 Hz 的建网格帧出现（出现率 ≈ 0.1），`Orient` 每帧都有；
  看到 `Build` 每帧都跑，先查 `shearCurtainSinceRebuild` 是否被重置。

---

## 5. 未覆盖 / 未验证

| 项 | 状态 | 说明 |
| --- | --- | --- |
| GPU 每帧耗时 | **未验证** | 应用内拿不到；真机用 `pico-cli perf live run` 的 GPU/FrmGpu，模拟器不能当预算（KB C48 / C70） |
| 视频解码 / Gecko 合成 | **未验证** | 在平台进程；只能看 `perf children` 与帧间隔 |
| 音频线程抖动 | **未验证** | `ProbeMeter.record` 有锁；真机若出现 `audio.bgmPull` 均值异常，下一步改成原子计数 |
| 15 分钟长跑 | **未验证** | `ProbeMeter` 任务表无界增长风险极低（任务名≤10 条），但未做长跑压测 |

---

## 6. 真机读数（2026-12-10 首轮采集，`真机已验证`）

机位：火星系；设备 `PB3110MGLB140225B`（OS 16 / Spatial Runtime 6.3.0）；无线 adb `192.168.31.124:8020`；
取样方式：`perf on` → `perf reset` → 稳态 20–25 s → `perf report`。`帧体` = 主舞台帧内累计，
`间隔` = 含平台等待的真实帧周期，两者差值记作"非我方"。

| 场景 | 档位 / 位置 | 帧体均 | 帧间隔均 | fps | 最贵三块（均摊/帧） |
| --- | --- | --- | --- | --- | --- |
| A 舱内基线 | SUBLIGHT / 火星离地 100 m | **13.8 ms** | 18.9 ms | 52.8 | `flight 7.1`（systemCruise 4.4）· `dust 5.5` · `sky 2.8` |
| B 跃迁飞行 | JUMP_STELLAR | **10.7 ms** | 16.8 ms | 59.7 | `dust 4.6` · `hud 1.3` · `cockpit 0.9`；`warpShear 0.59` |
| C1 近天体 | 火星 200 km | **120.6 ms** | 123.7 ms | 8.1 | `terrain 455`（cruiseSurfaceBand 231 + t2Raster 224）· `flight 258`（systemCruise 255）· `sky 30` |
| C2 近天体 | 火星 15 km | **221.6 ms** | 225.8 ms | 4.4 | `terrain 493`（250 + 243）· `flight 260`（systemCruise 257）· `dust 3.5` |
| E 唱片机（待播） | 同 A | **9.8 ms** | 13.7 ms | 72.7 | `flight 5.5` · `dust 5.3` · `sky 2.6`；`musicbox 0.12` |
| E 唱片机（播放中） | 同 A | **14.1 ms** | 19.9 ms | 50.3 | `dust 5.9` · `flight 5.1` · `sky 2.5`；`musicbox 0.91` |
| D 出舱 → 地表 | 火星贴地 | **不可采** | — | — | 进程被 GPU `NO_RETIRE` 杀掉，见 [BUG-0344](../../bugs/BUG-0344-egress-gpu-no-retire.md) |
| G 浏览器 / H 3D 视频 | — | **不可采** | — | — | `media open` 回执"已执行"但 `media status` 仍是"显示屏未打开"，见 §6.3 |

### 6.1 三条读数结论

1. **舱内 / 跃迁都不慢**（10.7–13.8 ms，50–60 fps），大头上限来自平台等待（"非我方" 4–6 ms），
   不是我们的切片；`warpShear`（红移水幕）只占 0.59 ms ⇒ 跃迁特效本身不是瓶颈。
2. **近天体是真瓶颈，而且瓶颈在 CPU 光栅 / 天体系统推进**：200 km 与 15 km 两档
   `terrain.cruiseSurfaceBand + terrain.t2Raster ≈ 470 ms`、`flight.systemCruise ≈ 256 ms`，
   两者相加已超过整帧（切片有嵌套，所以百分比会 >100%）。这两块都是**逐帧重算**，
   不是"首次建件"的一次性开销 —— `perf reset` 后继续同一机位仍复现。
3. **唱片机播放代价很小**：`musicbox` 从 0.12 ms 升到 0.91 ms，帧体从 9.8 升到 14.1 ms
   （另有一部分是采样期间 `dust` / `flight` 的波动）。音频解码在平台侧，应用内看不到。

### 6.2 「近天体为什么退回 CPU」的前提

真机上 GPU 圆面 / 窗面材质**当前不可用**：`ShaderGraphMaterial.loadFromAssetBundle`
会让平台着色器编译器 OOM 打死整个 XR 运行时（[BUG-0343](../../bugs/BUG-0343-device-shader-graph-load-anr-and-runtime-abort.md)）。
本轮按策略闸把它关掉，所以 C1 / C2 的 `t2Raster` 是 **CPU 光栅**读数。
**这两行不能当成"GPU 路径的真实代价"**，等 0343 解决后要重测。

### 6.3 浏览器 / 3D 视频为什么没采到

`media open` 每次都回执"已执行"，日志有 `MEDIA-STAGE: 记账来源 Stage -> origin=UniverseStage`
与 `BROWSER: 浏览器所有者已持有引擎`，但紧接着 `media status` 始终是"显示屏未打开"。
应用侧没有报错，怀疑该窗口需要产品路径（平板「多媒体」）来挂，调试后门在真机上不生效。
**下一步**：真机上人工从平板打开多媒体 / 视频页，再由本轮探针采数（`perf children` + `PERF-PROBE`）。

### 6.4 缺口

> 本节记录的是**首轮**状态。第二轮已把「浏览器 / 3D 视频」与「出舱地表」补上，见 §7。

| 项 | 首轮状态 | 第二轮结果 |
| --- | --- | --- |
| 浏览器页 / 3D 视频帧与子进程 | `未验证`（窗口没开起来） | ✅ 已采到，见 §7.5 / §7.6 |
| 出舱地表 Stage 帧 | `未验证`（GPU 挂死，见 BUG-0344） | ⚠️ 热态可采（22.2 ms），冷启动首次出舱仍必崩 |
| GPU 侧真实耗时 | `未验证`（需 `pico-cli perf live`；应用内拿不到） | 部分可读：`res` 有 `GPU 占用`（kgsl gpubusy） |
| 近天体 GPU 路径 | `未验证`（被 BUG-0343 挡住） | 仍未验证（策略闸未开） |

---

## 7. 真机读数（2026-12-10 第二轮：全场景收口，`真机已验证`）

同设备 `PB3110MGLB140225B`；同一天（20:30–21:10）；无线 adb `192.168.31.124:8020`。
取样：`perf on` → `perf reset` → 稳态 14–18 s → `perf report`，另用 `res status` 读平台侧帧与 GPU。
`帧体` = 应用内帧内累计，`间隔` = 含平台等待的真实帧周期。

| 场景 | 机位 | 帧体均 | 帧间隔均 | fps | 最贵三块（均摊/帧） |
| --- | --- | --- | --- | --- | --- |
| C1 近天体 | **火星 200 km** | **72.9 ms** | 78.1 ms（p95 111.1 / max 644.4） | **12.8** | `systemCruise 59.9` ⊃ `cruiseSurfaceBand 54.6` ⊃ `t2Raster 36.5`（126/206 帧，出现时 59.7） |
| C1' 近天体 | **地球 200 km** | 61.9 ms | 66.2 ms（p95 100.0） | 15.1 | `systemCruise 54.0` ⊃ `cruiseSurfaceBand 50.5` ⊃ `t2Raster 28.9`（129/246 帧） |
| C2 近天体 | **地球 15 km** | 41.2 ms | 46.9 ms（p95 88.9 / max 444.4） | 21.3 | `systemCruise 32.7` ⊃ `cruiseSurfaceBand 28.8` ⊃ `t2Raster 18.0`（124/341 帧，出现时 49.4） |
| C3 贴地带 | **地球 5 m**（T3 地形接管） | — | 22.4 ms | 44.7 | `systemCruise 8.4` ⊃ `cruiseSurfaceBand 5.2`；`t2Raster` 不再出现 |
| D 出舱 → 地表 | 地球贴地，**热态全图层** | — | **22.2 ms**（p95 22.2） | **45** | 地形 tick 3.5 ms；63/63 块、45423 顶点、槽位 64 |
| D 出舱 → 地表 | 地球贴地，**逐层关掉只留地形** | — | 33.3/44.4 ms | 22.5–30 | 地形 tick 3.4 ms（关层本身不掉帧，差异来自采样窗口） |
| F 行星系 BGM | 行星系 `gravity` | 主线程 8.9–13.8 ms | — | 54.6–84.7 | 渲染线程单核 81.6–88.2%；合成本身 **32.57 s** |
| G 浏览器 | 舱内，`https://example.com` | **16.3 ms** | 22.4 ms（p95 22.2 / max 33.3） | **44.7** | `systemCruise 8.8` ⊃ `cruiseSurfaceBand 5.3`·`updateHud 1.8`·`furnitureGrab 1.5`；GPU 占用 **86.1%** |
| H 3D 视频（窗口页） | 舱内，180 SBS 2048×1024 | **15.7 ms** | 20.0 ms（p95 22.2） | **50.1** | 解码在兄弟进程（`:gpu` 2.7% / `:tab8` 2.7%） |
| H 3D 视频（沉浸页） | 舱内，`media immersive 180` | **0.98 ms** | 11.34 ms（p95 11.11） | **88.2** | 非我方 10.37 ms；`video.rebuild` 4 次均 25.3（max 55.8） |

### 7.1 五条结论

1. **接近段（C）仍是全场景唯一的重瓶颈**，且**离得越远越慢**：火星 200 km 12.8 fps → 地球 15 km 21.3 fps →
   贴地 5 m 44.7 fps。原因是 `t2Raster`（CPU 光栅球面）只在表面带内隔帧触发，而它是 `cruiseSurfaceBand`
   的子切片，`cruiseSurfaceBand` 又是 `systemCruise` 的子切片 —— **三者不能相加**（见 §7.3）。
2. **C 用例比首轮快了约 1.6 倍**：火星 200 km 帧间隔 123.7 ms（首轮，8.1 fps）→ 78.1 ms（本轮，12.8 fps）。
   差异原因**未定位**（本轮热线程里没有 `star-music-rend`，首轮采样时该线程在跑，是一项未排除的混淆因素）。
3. **浏览器不是免费层**：窗口里只有一个静态网页，就把 GPU 吃到 **86.1%**、帧率压到 44.7 fps；
   应用自己的切片只占 16.3 ms，其余是平台合成与网页引擎。Gecko 在兄弟进程（`:gpu` / `:tab8` 各 4–5% 单核）。
4. **3D 视频分两种形态，代价差一个数量级**：窗口页 50.1 fps / 沉浸页 88.2 fps（帧体 0.98 ms）。
   真正贵的是**换源那一刻**：`media source` 后立即采样得到帧间隔均 305.4 ms、p95 777.8、max 1877.8 ms（3.3 fps），
   `video.rebuild` 单次 25.3 ms（max 55.8）——**切源会冻结约 1.9 s**。
5. **BGM 合成不影响帧率但不合计划**：渲染线程单核 81.6–88.2%、耗时 32.57 s（计划写 2–4 s，差 8–16 倍），
   主线程全程 8.9–13.8 ms 无卡顿。PSS 峰值 544.8 MB（+约 99 MB）。

### 7.2 D 用例（出舱 / 地表）与 BUG-0344

- **热态重出舱、全图层**：22.2 ms / 45 fps、地形 tick 3.5 ms、63/63 块，稳定 60 s+。
- **冷进程首次出舱、全图层**：**必崩**。本轮 3 次复现（`stabd` 驱动级 `fault_code=0x00A00100`，
  `thread=AndroidUI`、`ctx_type=vulkan`）：

  | # | 时间 | pid | 出舱后存活 |
  | --- | --- | --- | --- |
  | 1 | 20:32:15 | 18381 | 12 s |
  | 2 | 20:48:08 | 25214 | 32 s |
  | 3 | 20:51:39 | 31401 | 4 s 内（地表 Stage 就绪前） |

- **唯一存活路径**：冷进程首次出舱后 **1.5 s 内**关掉 `dome/cloud/ship/indicator`（只留 terrain）⇒ 存活 72 s+。
- **取证命令**：`adb logcat -d | grep stabd`。`dumpsys dropbox` **两次都没有记录**（首轮结论里那条路是错的）。
- 判定：崩溃窗口在「地表 Stage 首次建件 + 首帧提交」这一段，**晚于**它就没机会关层。

### 7.3 判读更正：切片是**嵌套**的，不是并列的

`systemCruise` ⊃ `cruiseSurfaceBand` ⊃ `t2Raster`，`starDustBake` ⊃ `starDustSwap` ⊃ `starDustUpload`。
`perf report` 的「合计」是各切片**均摊值直接相加**，因此嵌套切片的合计会数倍于真实帧体
（本轮 C1 火星：合计 168.4 ms，真实帧体 72.9 ms）。**判读时先看嵌套关系，再看单个最大项**，不要相加。

### 7.4 `media status` 是过期探针（G/H 首轮"不可采"的真正原因）

`media open` 后日志明确有：

```
SpatialPack_SpatialContainer: [main] opening windowContainer MediaScreen with [...]
WorldSpaceNative: ContainerTransformSolverComponent::onMoveToFrontSolverTransform ... ContainerName=MediaScreen Result=0
DevicePosition=vec3(-1.556967, -0.678523, 1.028704)
```

窗口**确实建出来了并摆了位**。但 `media status` 读的是 `MediaDebugPort.lastReadout` —— 那行字由**播放页**每帧回写，
播放页没起来/没回写时永远是 "显示屏未打开"。**判"窗口开没开"要看 `media browser` 的 `模式=` 与引擎像素读数
（`BROWSER: 页面像素 尺寸=1440x767 平均亮度=203`），不要看 `media status`。**

### 7.5 G 用例的复现步骤（真机）

```powershell
# 1) 开窗口
Invoke-WebRequest "http://192.168.31.124:8766/cmd?c=media%20open"
# 2) 导航（设备无外网时用局域网 HTTP 服务；本机起 python -m http.server 8000 --directory app\src\main\assets\media）
Invoke-WebRequest "http://192.168.31.124:8766/cmd?c=media%20nav%20https://example.com"
# 3) 验"真画出来了"（截图抓不到空间层，只能靠这条）
Invoke-WebRequest "http://192.168.31.124:8766/cmd?c=media%20pixels"
```

### 7.6 H 用例的复现步骤（真机，设备无外网）

```powershell
# 本机起静态服务（设备与宿主同局域网，实测 200 可达）
python -m http.server 8000 --directory app\src\main\assets\media
# 把样片交给播放页（投影固定 180 SBS）
Invoke-WebRequest "http://192.168.31.124:8766/cmd?c=media%20source%20http://192.168.31.125:8000/sample_180_sbs.mp4"
# 沉浸 180 与回退
Invoke-WebRequest "http://192.168.31.124:8766/cmd?c=media%20immersive%20180"
Invoke-WebRequest "http://192.168.31.124:8766/cmd?c=media%20immersive%20off"
```

> 沉浸页里有独立的帧循环（`PERF-LIVE: loop:media`），**主舞台那套指令会全部被拒**
> （回执「沉浸播放中：本 Stage 只处理 media 指令」）。测沉浸必须先 `media immersive off` 才能回舱内读数。

### 7.7 缺口（第二轮之后仍然存在的）

| 项 | 状态 | 说明 |
| --- | --- | --- |
| 冷启动首次出舱 | `无法测量` | BUG-0344 未修，只能测热态；崩溃本身已作为结论记录 |
| 逐层定位单一致崩图层 | `未验证` | 关层窗口只有 1–2 s，第 3 次复现里 Stage 没就绪根本来不及关 |
| 近天体 GPU 路径 | `未验证` | BUG-0343 策略闸未开，`t2Raster` 全是 CPU 光栅 |
| 沉浸页切片明细 | `部分` | 沉浸页只有 `loop:media` 聚合行，`perf report` 不可用 |

### 7.8 逐层归因：GPU 合成天空着色器是唯一的大头（2026-12-10 深夜，真机）

用 `surface world <层> off` 与 `cloud gpu on|off` 在同一台机器、同一个地表 Stage 里做
"起-关-起"对照，每次稳定 14 s 后读 `surface world` 的帧时 p50/p95，同时读
`/sys/class/kgsl/kgsl-3d0/gpubusy`（busy / total 的百分比）。

| 配置 | 帧间隔 p50/p95（ms） | GPU busy | 读法 |
| --- | --- | --- | --- |
| 全层默认 + GPU 合成天空 | 55.6 / 166.7 | 99.3% | 现状基线 |
| 全层默认 + CPU 天空（`cloud gpu off`） | 44.4 / 55.6 | 98.9% | 切换实现即快 20% |
| **其他六层全关** + GPU 合成天空 | 33.3–66.7 / 122–144 | 81.8–99.2% | **只剩这一层仍有 22–55 ms** |
| **其他六层全关** + CPU 天空 | **11.1 / 11.1** | 71.7% | **地表 Stage 的空载底** |
| 关 `cloud`（云量置 0），GPU 合成天空仍在 | 55.6 / 55.6 | 99.2% | 与基线**无差** ⇒ 不是体积步进的量 |

**三条结论**：

1. **GPU 合成天空着色器单层就吃掉 22–55 ms**（空场景 11.1 ms → 开它 33–67 ms），
   是本次全部图层里唯一的大头。与 `docs/design/parallax-texture-cloud-plan.md` 的
   真机事实 F1–F3 **独立复现且一致**（F2 云量置 0 也救不回来；F3 顶点色天空 32.7 fps）。
2. **`surface world cloud off` 在合成天空路径上不省帧**：它只把 `coverage` 置 0
   （`SurfaceWorldRig` 的 `gpuCloudParams`），全屏片元着色器照跑 ⇒ 拿它做"云很贵"的
   取证会得出相反结论。要判断云的开销必须切 `cloud gpu off`（换实现），不是关图层。
3. **`dome` / `air` 两条开关在合成天空路径上是惰性的**：`gpuSkyShown` 为真时
   `SurfaceWorldRig` 根本不建天空穹顶与空气透视层（`airDome = null`、`hideSkyDome()`）。
   所以"关掉灰雾那一层看看"在这条路径上永远量不到差异 —— 灰雾本身就是合成天空着色器
   画出来的（大气渐变 + 环境项；夜里 `日照色=(0,0,0)`、只剩环境色，整片天是中灰）。

**复现命令**（真机，地表 Stage 内；`Cmd` = `http://<设备>:8766/cmd?c=<指令>`）：

```text
surface world terrain off / sky_dome off / cloud off / air off / ship off / indicator off
cloud gpu on   → 读 surface world 的 帧=(p50/p95)
cloud gpu off  → 同一读数（应为 11.1 ms 量级）
```

**对 BUG-0344 的意义**：全屏体积步进着色器是当前唯一能把 GPU 打到 99% 的单次提交；
冷进程首次绘制它时要同时付"着色器首次编译 + 首帧满屏步进"，与"11 s 内没等到 fence"
的形态吻合。它比"云穹顶 / 大气穹顶"更符合现有证据（后两者在合成路径下并不存在）。

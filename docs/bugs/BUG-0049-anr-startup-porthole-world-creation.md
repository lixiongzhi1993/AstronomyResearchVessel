# BUG-0049：应用总是弹「无响应」，进 Stage 后主线程被窗口几何建死

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-06 |
| 最后更新 | 2026-11-18（第 19 次：T3 地形贴地带同步建 36 槽） |
| 状态 | **已修（Phase 1 / 1.5 / 3 / 2026-11-10 二次拆分 / 2026-11-13 星图建件闸门 / 2026-11-15 上传分档 / 2026-11-18 T3 地形分帧建槽）· 观察中** |
| 复现次数 | **19** |
| 影响模块 | `window/render`（`PortholeScene` / `PortholeVisual` / `PortholeSurface`）· `universe`（`Starfield` / `PortholeSpace`） |
| 回归锁 | `window/render/PortholeBuildQueueTest`（5 条，钉排队语义）；"单帧不越 5 s"仍只能靠日志 + `am_anr`，JVM 无法表达 |
| 相关文档 | KB `docs/knowledge-base\pico-emulator\05-observed-limits.md` **C38** · [`handover-2026-11-06.md`](../handover/handoff-2026-11-06.md) 未完成工作 #2 |

## 1. 现象

> **用户原话**：「当前app总是弹窗报无响应，需要分析原因。」

| 关键词 | 说明 |
| --- | --- |
| `无响应` / `not responding` / `ANR` | 用户看到的是系统弹窗 |
| `Input dispatching timed out` | `am_anr` 事件里的原文 |
| `SpatialStubActivity is not responding` | subject 里被点名的永远是 **Stage 那个 activity**，不是 2D 首页 |
| `Waited 5000ms for FocusEvent(hasFocus=…)` | 超时的输入事件是**焦点切换**，不是点击 |
| `am_kill … user request after error` | 用户点「关闭应用」后进程被杀 |
| `hide_error_dialogs` | 系统设置；`0` = 弹窗可见（**它不是原因**，只是让现象可见） |

**可观察的行为**：

- 进 Stage（或冷启动直接进 Stage）后，画面会先"定住"数秒，然后弹出「应用无响应」；
  选「等待」多半能继续，选「关闭」进程被杀。
- 同一次会话里会重复出现；有时一分钟内连弹两次。

**不成立的行为**（用来排除误解）：

- 不是 GLB 锚点模型引入的：锚点模型异步加载实测 ~0.6 s，且 ANR 记录在 2026-11-06 12:12
  （接入锚点模型之前）就已存在。
- 不是内存不足：ANR 文件里 `RssKb ≈ 613 MB`，没有 `LowMemory`；KB C38 记过冷启动
  （`MemAvailable` 1.58 GB）仍复现。
- 不是"对话框自己卡住"：`hide_error_dialogs=1` 挡不住进程被杀（KB C38 ② 已实测）。
- 不是用户在点某个按钮：超时的事件是 `FocusEvent`，属窗口焦点切换。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（Pico AVD / SpaceOS 16），debug 包 |
| 前置 | 房间里 6 扇舷窗（`PORTHOLE-SPACE: … 窗数=6`）；从默认窗口进 Stage 或冷启动直进 Stage |
| 步骤 | 1. 冷启动 → 2. 进 Stage → 3. 等 5–40 s，观察弹窗 |
| 触发概率 | **偶发**（与宿主/模拟器负载强相关）：2026-11-06 21:13 连开 4 次均未触发；12:12–20:38 之间 15 次全部触发 |

> 判据不要用"这次没弹"来否定。真正决定是否 ANR 的是**主线程被占用的总时长 vs 5 s 输入超时**，
> 同一份代码在宿主负载高时必越线（KB C38 的结论）。

## 3. 根因

**一句话**：`PortholeScene.sync()` 在**一次调用**里给全部 6 扇窗建 ECS 几何——
每窗一次 10 m 星空球 + 一次窗面网格 + 4 条边带网格，全部是**原生 `MeshResource` 创建、同步执行在主线程**——
暖机约 0.9 s，冷启动/负载高时可达数秒，越过 WindowManager 的 5 s 输入派发超时 ⇒ ANR。

### 3.1 证据一：15 份 ANR 记录，subject 完全一致

```
Input dispatching timed out (… com.spacetraveler/com.pico.spatial.ui.platform.stub.SpatialStubActivity
is not responding. Waited 5000ms for FocusEvent(hasFocus=true|false), seq=…)
```

时间：12:12:37 / 12:14:12 / 13:11:29 / 13:12:32 / 16:02:16 / 16:04:58 / 16:06:18 / 16:07:50 /
16:09:52 / 16:20:03 / 16:22:24 / 16:23:03 / 16:23:45 / 19:24:26 / 20:38:50（2026-11-06）。

`dumpsys activity lastanr` 还给出：`launchCount=1 lastLaunchTime=-14s303ms`，即 Stage activity
起来后 14 s 内就超时——**不是运行很久才卡**，而是**启动那一段**。

### 3.2 证据二：主线程栈（7 份记录逐个看，只有两类热点）

| ANR 时间 | 主线程栈顶（Java 侧） |
| --- | --- |
| 20:38:50 · 16:23:45 | `MeshResource.createSphere` ← `StarfieldKt.createStarfieldEntity(Starfield.kt:66)` ← `PortholeSpace.createUniverseWorld(PortholeSpace.kt:675)` ← `StarPortholeUniverse.createWorldAt` ← `PortholeScene.createUniverseWorld` ← `ensureVisual` ← **`sync`** ← `attach` |
| 19:24:26 | `MeshResource.nativeCreateWithMeshModel` ← `PortholeSurface.createSolidOrNull(PortholeSurface.kt:203)` ← `PortholeVisual.updateBand(517)` ← `PortholeVisual.update(216)` |
| 16:09:52 · 13:11:29 · 12:12:37 | `MeshResource.nativeCreateWithMeshModel` ← `PortholeSurface.createOrNull(170)` ← `PortholeVisual.updateFace(277)` ← `PortholeVisual.update(215)` |
| 16:02:16 | `PortholeSurface.replaceGeometry(91)` ← `update(57)` ← `updateFace(286)` |

两类热点**都在 `PortholeScene.sync` 的同一条同步路径上**：

```
UniverseStage LaunchedEffect → PortholeEditorHost.supplyRoom → sync
  → PortholeScene.attach/sync
      → ensureVisual(record)          # 每窗一次
          → createUniverseWorld       # MeshResource.createSphere（10 m 球）
          → PortholeVisual.create
      → visual.update(record)         # 每窗一次
          → updateFace / updateBand   # MeshResource.create(窗面 + 4 条边带)
```

栈在 Java 里，但真正耗时在 native（`libspatial.eal.client.so` 的 `MeshResource::load` /
`GeometryUtils::generateSphere2`），所以**移到别的协程也没用**——ECS 创建必须在渲染线程所在的
主线程做。这是"同一帧里做了 6 次"的性质问题。

### 3.3 证据三：暖机时的单窗成本（同一份代码，负载低时）

一次健康启动（`adb logcat -s SpaceTraveler`，21:14）逐窗时间戳：

| 窗口 | `新建宇宙世界` | 距上一扇 |
| --- | --- | --- |
| 1 | 21:14:01.438 | — |
| 2 | 21:14:01.628 | 190 ms |
| 3 | 21:14:01.747 | 119 ms |
| 4 | 21:14:01.868 | 121 ms |
| 5 | 21:14:01.963 | 95 ms |
| 6 | 21:14:02.152 | 189 ms |

**暖机合计 ≈ 0.71 s**（还只是星空球那一半，窗面/边带另算）。同一段代码在 20:38 那次启动里，
主线程从 20:38:45 卡到 20:38:56 之后（>11 s），第 6 扇窗直到 **20:38:56.076** 才建出来。

### 3.4 同一启动窗口里的其它阻塞（叠在同一段 8 s 上）

| 位置 | 实测耗时（暖机） |
| --- | --- |
| `MILKYWAY: 贴图已注册` | 874 ms |
| `HUD: 露出窗口网格已建好` | 791 ms |
| `DEEP-SKY: 形态图集 2048x64 已创建` | 1,092 ms |
| 6 × 星尘层挂载 | ≈ 130 ms |
| `NAV: 锚点模型就绪`（GLB 异步） | ≈ 580 ms |
| **6 × 舷窗宇宙世界 + 窗面/边带** | **≈ 0.9 s（暖机）/ 数秒（冷启动）** |

即：启动期前 8 s 主线程本来就有 ~3.5 s 被占满，任何一次焦点切换落进去都容易被拖过 5 s。
**这也是为什么"修复要看总预算，而不是只看某一处"**。

### 3.5 Phase 0 打点实测（2026-11-06 23:38，模拟器冷启动）

为回答"6 扇窗到底各自花多久、慢在哪一段"，给 `PortholeSpace.createUniverseWorld` 与
`PortholeScene` 的 `visual.update(record)` 加了毫秒打点（`PORTHOLE-SPACE` / `PORTHOLE-SCENE`），
把"建世界"再拆成「球体 / 其余」：

| 窗口 | 建世界 总 / 球体 / 其余 | 窗面构建 |
| --- | --- | --- |
| 1 | **5448 / 445 / 5003 ms** | 1015 ms |
| 2 | 56 / 36 / 20 ms | 940 ms |
| 3 | 989 / 973 / 16 ms | 66 ms |
| 4 | 946 / 923 / 23 ms | **1986 ms** |
| 5 | 28 / 13 / 15 ms | **2008 ms** |
| 6 | 971 / 921 / 50 ms | 1013 ms |

三个此前不知道的事实：

1. **"其余"也能占大头**：第 1 扇 5003 ms 不在星空球上（球只 445 ms），说明冷启动该扇窗的
   `其余` 段（星尘层 / 天体层 / 附加层建实体）同样会被原生创建拖住。
2. **窗面构建与建世界是两条独立尖峰**：第 4、5 扇窗的世界只要 28–946 ms，窗面却要 ~2 s。
   因此只优化 `createUniverseWorld` 不会让 ANR 消失。
3. **单窗一次 5.4 s 已单独越线**：即使把 6 扇窗摊成 6 帧，只要有一帧落到这扇窗上就仍然 ANR。
   ⇒ **"一帧一扇窗"不是充分修法**，必须同时压单扇成本（共享网格 / 缓存 / 推迟到首帧之后）。

> 注：这是 debug 包 + 模拟器 + 宿主高负载下的数，`未验证` 能否在真机复现同等量级；
> 但"批量同步创建"这个性质与设备无关，见 §3.2。

### 3.6 为什么以前没发现
- 现象只在**弹窗出现**时才被注意到，而 `hide_error_dialogs` 在部分调试环境被设成 1，
  弹窗消失但进程仍被杀 —— 看起来像"闪退"（与 BUG-0005 的内存闪退混在一起）。
- 判据必须读 `/data/anr/`（非 root 不可读），要 `bugreport` 才能拿到；
  之前记录的 KB C38 只留了结论、没留栈。
- 栈的位置**不固定**（球 / 窗面 / 边带三处轮流），容易被误判成"偶发的平台抖动"。

## 4. 修复

### 4.1 已实施（2026-11-06 深夜，Phase 1）

| 方案 | 做法 | 落地位置 |
| --- | --- | --- |
| **B. 跨窗共享网格**（本题的最大单项收益） | 10 m 星空球由每窗一份改为**全场景一份** `MeshResource`，6 个 `ModelEntity` 共用；所有权在本类，`dispose` 统一关闭 | `universe/PortholeSpace.kt`（`sharedSkySphereMesh()`）· `universe/Starfield.kt`（`createStarfieldEntity(mesh = …)`） |
| **A. 摊到多帧** | `PortholeScene.sync()` 不再建实体，只把"新建 / 换墙重建"的窗排进 `PortholeBuildQueue`；新增 `pumpPendingBuilds(budgetMs = 8)` 由帧循环逐帧推进，**建完一扇就查预算**、超了留给下一帧，但至少建一扇（否则单扇超预算会永久卡住） | `window/render/PortholeBuildQueue.kt`（新）· `window/render/PortholeScene.kt` · `tablet/PortholeEditorHost.kt`（`ST/portholeBuild`） |
| 观测 | 建世界耗时拆成 `分层 / 壳 / 附加 / 尾段` 四段；新增 `分帧建窗 本次=n 耗时=… 待建=…` 日志 | `PortholeSpace.createUniverseWorld` · `PortholeScene.pumpPendingBuilds` |

**Phase 1.5 / Phase 3（2026-11-07 凌晨追加）**：

| 方案 | 做法 | 落地位置 |
| --- | --- | --- |
| **第 1 扇窗剩余的三份图层网格分帧** | 星点 / 晕圈 / 深空不再在 `attachSkyLayers` 里同步建：只登记到 `requestedSharedLayers`，由帧循环调 `pumpSkyLayers()` **每帧建一份**，建成即补挂所有活跃窗；失败按 500 ms 节流重试 | `universe/PortholeSpace.kt`（`SharedSkyLayer` / `pumpSkyLayers` / `buildSharedLayerMesh`）· `tablet/PortholeEditorHost.kt`（`ST/skyLayers`） |
| **6 个世界 → 1 个共用世界**（ADR-0017 §10 Phase 3） | 全场景唯一 `SharedUniverseWorld`（锚 Stage 原点，被 N 个 Portal 面引用，`openWindowCount` 归零才销毁）；其余 5 扇窗的"建世界"退化成登记一条 `SkyRig`（0 ms） | `universe/PortholeSpace.kt` · `window/render/RealPortholeUniverse.kt`（接口改 `windowId` 键）· `window/render/PortholeScene.kt` · `tablet/PortholeEditorHost.kt` |
| **帧探针** | `FRAME: 间隔=… ms 帧体=… ms`（≥ 50 ms 才打、1 Hz 限流）+ 切片明细 `FrameSectionRecorder` | `content/UniverseStage.kt` · `platform/PerfTrace.kt` |

**实测（模拟器，2026-11-06 23:59 / 2026-11-07 00:03 两次冷启动）**：

| 指标 | 修复前（Phase 0） | 修复后 |
| --- | --- | --- |
| 星空球单窗 | 445 / 973 / 923 / 921 ms（每窗都建） | 首次 **36 ms**，之后 **0–1 ms**（共用一份） |
| 单帧最坏（建窗） | **5448 ms**（6 窗同一帧） | **966–1407 ms**（仅第 1 扇，含三份共用图层网格） |
| 其余各扇 | 28–989 ms 世界 + 66–2008 ms 窗面，全部同帧 | **60–154 ms/扇**，**每扇一帧** |
| 6 窗全部出现 | 一次 `sync` 内 | 约 **1.2 s**（逐帧） |
| `am_anr` | 15 次 | **0 次**（两次冷启动，同期 `lastanr` 仍是修复前那条） |

**不变式**（修复后必须一直成立）：

> 任何一次进入主线程的同步代码块，都不会超过 **1 扇窗**的 ECS 创建成本；
> 且"窗的数量"增加不得线性叠加到同一帧上。

### 4.2 还没做的

| 方案 | 状态 |
| --- | --- |
| C. 懒建（视锥外不建世界） | **仍未做**：行为改动最大（关着的窗怎么表现、跨窗一致性都要重验）；Phase 3 已把"每窗建世界"变成"登记一条 `SkyRig`"（0 ms），懒建的收益随之大幅缩小 |
| ~~把第 1 扇窗的 966–1407 ms 再拆开~~ | **已做（Phase 1.5，2026-11-07）**：三份图层网格改成 `pumpSkyLayers()` 每帧建一份，第 1 扇建窗降到 **100 ms**；代价是"星星晚 1–2 帧出现"，见 §4.3 |
| 单份深空网格本身 651 ms | **未做**：这已是"每帧一份"的下限，再降只能减 subdivision / 顶点数（观感风险，需另开一轮） |

**已排除的候选方向**：窗活跃度分级（[ADR-0017](../architecture/ADR-0017-tiered-activity-rendering.md)
Phase 2，2026-11-06 已落地）**修不了本缺陷** —— 它按头朝向关掉视锥外的窗，
但 6 扇窗的世界都是**启动时**建的，与玩家当时朝哪无关；§3.5 又显示"单窗 5.4 s"本身就能越线。
分级只降低**稳态**开销。

### 4.3 Phase 1.5 + Phase 3 实测（2026-11-07 00:55，模拟器冷启动）

> 前提：模拟器窗口在**前台**。窗口被遮挡时运行时掉到 2–4 fps，读数全部失真（见 §7 第 6 条）。

`FRAME:` 探针逐帧读数：

| 帧 | 帧体 | 明细（最贵 5 段） |
| --- | --- | --- |
| 第 1 帧 | **685 ms** | `ST/updateHud` 362 · `ST/portholeBuild` 162 · `ST/skyLayers` 127 |
| 第 2 帧 | **787 ms** | `ST/skyLayers` 651 · `ST/portholeBuild` 77 · `ST/starDustBake` 15 |
| 之后 | 无 > 50 ms 的帧 | — |

`建窗耗时` 逐窗：

| 窗 | 总 | 壳 | 说明 |
| --- | --- | --- | --- |
| 1 | **100 ms** | 46 ms | 建共用世界（球 0 ms：Phase 1 已共享） |
| 2–6 | **0 ms/扇** | 0 ms | 共用世界已存在，只登记 `SkyRig` |

其它：`PxrMetric` 稳态 **54–57 fps**（`Stuck=0`）；`am_anr` **0 次**；
`porthole side` 读数为 4 扇 Portal 开（星空）/ 2 扇休眠（玻璃），与活跃度判档一致。

**这张表说明什么**：本缺陷的两段尖峰（世界创建 / 窗面创建）都已经**拆到每帧一份**，
单帧最坏从 5448 ms 降到 787 ms，且这 787 ms 里没有一项是"6 扇窗叠加"——
它只是"一份图层网格在模拟器上就要 651 ms"。真机上这一项会低一个量级（未验证）。


### 4.4 残余尖峰的二次拆分（2026-11-10，模拟器冷启动）

> 背景：§4.3 之后又加了一轮功能（T2 曲面带、星尘、多窗），单帧峰值重新回到 8 s：
> 第 1 帧 `updateHud` **4985 ms**、第 2 帧 `systemCruise` 1952 + `starDustBake` 999 + `portholeBuild` 1026。
> 本轮把这三段各自拆到了"一帧一块"。

| # | 改动 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | HUD 七张贴图改**后台创建**（`HudPanelEntity.uploadAsync` + `hud-texture-upload` 单线程） | 四块面板 + 中央球 + 图标 + 光标同帧 `TextureResource.create`，单张 700–900 ms ⇒ `ST/updateHud` **4985 ms** | 主线程只提交任务、每帧 `pumpPendingUpload()` 换绑（O(1) 材质写）⇒ `ST/updateHud` **15–36 ms** | KB C50 |
| 2 | 建窗拆**两阶段**（`pendingFirstUpdate`：建树 / 灌窗面各占一帧） | 单扇 `ensureVisual` + `updateVisual` 同帧 = 3038 ms | 阶段=建树 1031 ms、阶段=灌窗面 63–1033 ms，两帧各一块 | §3.5 的两处尖峰本来就是独立的 |
| 3 | 启动期**单帧预算** `STARTUP_HEAVY_BUDGET_MS = 1200` | 首帧队列 6–8 扇窗，与深空网格 / 星尘同帧叠加 | 本帧已花 > 1200 ms 就跳过 `skyLayers` / `starDustBake`；另加"建过窗就不补天空层" | 单帧峰值必须可预测 |
| 4 | 贴图未就绪时 **HUD 不显示** | 展开瞬间四块无贴图面板画成黑板（实测整块视野发黑 2 s） | `setVisible(... && textureSize != null)` | 无贴图 `UnlitMaterial` 是黑的 |
| 5 | 收起态**预烘焙一次** HUD 贴图 | —（新行为） | 冷启动是收起态，先建好 5 张（hub 128×128 + 4×640×288），展开即有内容 | 展开是玩家动作，不该等 4 s |
| 6 | 预烘焙 / 图标 / 光标的上传**等建窗队列清空**才开始 | —（新行为） | `scene.pendingBuildCount() == 0` 才提交 | 后台贴图创建抢 CPU，与主线程建窗并行会把单扇窗拖长 |

冷启动帧探针（同一台模拟器、窗口在前台、`OPEN_STAGE true`）：

| 阶段 | 第 1 帧 | 第 2 帧 | 第 3 帧 | 之后 |
| --- | --- | --- | --- | --- |
| 修复前 | **8039 ms**（updateHud 4985 · portholeBuild 2027 · skyLayers 1009） | 6053 ms | 2545 ms | 1078–2042 ms |
| 修复后 | **1075 ms**（portholeBuild 1043） | 3071 ms（portholeBuild 1029 + systemCruise 998） | 2036 ms（切片和仅 41 ms，见 §9） | 1030–1038 ms（其余窗逐帧灌窗面） |

`am_anr`：连续 6 次冷启动 **0 次**；`HUD: 贴图已就绪` 5 行（hub + 4 面板）在收起态完成。

**这张表说明什么**：ANR 的直接威胁（单帧 > 5 s）已经消除，剩余最坏一帧 **3071 ms** 是
"一扇窗的建树 + 首次 `advanceSystemCruise` 类加载"两块，各自都在 1 s 量级；
再往下拆只能拆 `PortholeVisual.update` 内部的三次原生创建（窗面 / 边框 / 轮廓），
那是下一轮的事（§9）。

### 4.5 第 20 次的修复：CPU 生成搬出主线程 + 抽稀不再逐次重算（2026-11-27）

**定位**：`STARMAP: 光点云重建` 那条日志的「耗时」只包住 `replaceWithMeshModel`，跨档时它**没有**
超过 120 ms 的日志阈值 ⇒ 919 ms 里有约 **800 ms 是纯 CPU 生成**
（`StarMapPointCloud.*Cloud` + `buildDotMeshModel`），不是上传、不是联动。

**两处改动**（详见 [修改报告](../changes/2026-11-27-starmap-rebuild-offload.md)）：

1. **生成搬进 `Dispatchers.Default`**，主线程只留 `replaceWithMeshModel` 与记账；
   用 `StarMapBuildTicket`（单飞 + 票据号）判定过期结果，`dispose()` 时 cancel + 丢弃。
   快照（眼位 / 常数屏幕尺 / 平移 / 示踪版本）在主线程抓，后台不读任何主线程可变字段。
2. **`thin()` 不再让比较器逐次重算哈希**：`sortedBy { fnv1a64("dot/$key") }` 等价于
   `sortedWith(compareBy(selector))`，38 053 个候选要算约 **120 万次字符串拼接**。
   先算键数组再排序，**抽稀结果逐项不变**（有单测锁住），生成耗时从 1350–2594 ms 降到 **79–273 ms**。

**复测（模拟器，debug 包，2026-11-27 03:22）**：

| 读数 | 修复前 | 修复后 |
| --- | --- | --- |
| 跨档单帧 `明细：…@ST/starMap` | **919–1284 ms** | 上传 43–101 ms（生成不在帧里） |
| `光点云生成` | 与帧同源 | **79–273 ms**（后台） |
| 四段联动序列（缩小 → 取景 → 锁定） | 跨档两帧 1231 / 1279 ms | 序列照常完成（`圈=绿（已锁定）` / `起点段=DOCKED`），无 > 33 ms 帧体 |
| `am_anr` | 0 | 0 |

### 4.6 第 21 次的修复：平台网格加载全面搬出主线程（2026-12-05）

**定位**：4 份 ANR 的主线程栈完全一致（`anr_2026-12-04-23-24` / `23-59` / `2026-12-05-00-07` / `00-15`）：

```
MeshTrackingManager$loadAllAnchors$2$callback$1.onLoad      ← 引擎回调线程（ECSAsyncTaskManager → 主 Looper）
  → DispatchedTaskKt.resumeUnconfined
  → RoomMeshOccluder$Companion$attach$1.invokeSuspend
  → RoomMeshOccluder.attach(RoomMeshOccluder.kt:365)
  → buildOccluder(RoomMeshOccluder.kt:478)
  → MeshResource.loadFromMeshAnchor            ← 同步 JNI，一直不返回
```

两个事实合起来才是根因：

1. `loadAllAnchors()` 是挂起函数，但续体由平台**就地恢复**（`resumeUnconfined`），
   所以 `attach` 在 `withContext(Dispatchers.IO)` 之后**又回到主线程**执行；
2. `MeshResource.loadFromMeshAnchor` 是同步 JNI，模拟器上**每份 180–1787 ms**，
   48 个锚点串行 ⇒ 累计 >30 s。日志里 `ROOM-OCC` 一行都没有（失败/成功都不打）
   ⇒ `attach` 卡在第一个锚点上，从未完成。

**修法（不是加闸门，是把调用挪走）**：

| 位置 | 改法 |
| --- | --- |
| `RoomMeshOccluder.attach` | `loadAllAnchors()` 与每个 `loadFromMeshAnchor` 都在 `Dispatchers.IO`；主线程只做 `ModelEntity` 装配 |
| `loadAnchorMeshes` | 每锚点 `withTimeoutOrNull(4 s) { withContext(IO) { … } }`：超时只丢那一份遮挡，不阻断其余锚点（**超时必须套在 `withContext` 外**，套在里面等不到，因为原生调用不合作） |
| `carvePortholes` / `restoreCarvedNodes` | 恢复整块墙面要重新 `loadFromMeshAnchor`，同样搬 IO；`carvePortholes` 改 `suspend` + `Mutex` 串行，调用方在 `roomOccluderScope` 里 launch |
| 日志 | 新增 `ROOM-OCC: 锚点 <语义> 网格加载 成功/超时 耗时=<ms>`，下次能一眼看出是"慢"还是"卡" |

**为什么这是结构性的**：前四次（舷窗 / HUD / 星图 / T3 地形）的生产者都是"**必须在主线程建**、
只是建得太久"，所以修法是闸门。这一次证明**平台资源加载本身可以离开主线程**，
留在主线程才是自找的 5 s 输入超时。判据一句话：**能在 IO 上跑的同步平台调用，就不要在主线程跑。**

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `adb shell dumpsys activity lastanr` | subject = `Input dispatching timed out … SpatialStubActivity`，`launchCount=1`，14 s 内超时 | `模拟器已验证` |
| `adb bugreport` → `FS/data/anr/anr_2026-11-06-*` | 15 份，subject 全同；7 份主线程栈全部落在 `PortholeScene.sync` 的同步路径 | `模拟器已验证` |
| 应用日志逐窗时间戳 | 暖机 95–190 ms/窗；冷/高负载时单帧 >11 s | `模拟器已验证` |
| 21:13 起连续 4 次冷启动 | **未触发** ANR（负载低），说明"没弹 ≠ 已修" | `模拟器已验证` |
| Phase 0 打点（23:38 冷启动 6 窗） | 单窗最高 **5448 ms**（其中"其余"5003 ms）、窗面最高 **2008 ms**；两处尖峰独立 | `模拟器已验证`（模拟器数字，不填真机预算） |
| Phase 1 修复后两次冷启动（23:59 / 00:03） | 单帧最坏 **966–1407 ms**（第 1 扇 3 份共用图层网格）；其余 5 扇 **60–154 ms/扇、每扇一帧**；球体共用后 0–36 ms；`am_anr` **0 次** | `模拟器已验证`（"这一轮没弹"不等于 ANR 归零，见 §2 判据） |
| Phase 1.5 + Phase 3 冷启动（2026-11-07 00:55，窗口在前台） | 第 1 扇建窗 **100 ms**、第 2–6 扇 **0 ms**；首帧帧体 **685 ms**、第二帧 **787 ms**、之后无慢帧；`PxrMetric` 54–57 fps；`am_anr` **0 次** | `模拟器已验证`（模拟器帧率不代表真机） |
| 截图 `.tmp-shots/phase3-final.png` / `phase3-aim-window.png` | 窗内星空与房间正常显示，无整层缺失 | `模拟器已验证`（人眼） |
| `PortholeBuildQueueTest`（5 条） | 先进先出 / 同 id 留最新且不挪位 / 只保留存活 / 删窗不再建 / 清空可重排 | `未验证`（JVM 单测，未上设备） |
| 2026-11-10 冷启动 6 次（本轮修复后） | 第 1 帧 1075 ms、第 2 帧 3071 ms、第 3 帧 2036 ms；`am_anr` **0 次**；`ST/updateHud` 4985 → 15–36 ms；建窗 `阶段=建树 1031 ms` / `阶段=灌窗面 63–1033 ms`；`HUD: 贴图已就绪` 5 行 | `模拟器已验证`（模拟器数字，不填真机预算） |
| `.\gradlew.bat :app:testDebugUnitTest` | 1494 条全通过（含 `SurfaceViewPreviewTest` 的单帧光栅化粗筛 30–33 ms；并行编译时会因机器负载假红到 93 ms，串行复跑通过） | `模拟器已验证`（JVM） |
| 2026-11-18 贴地带分帧建槽（第 19 次修复后） | 清 events 后冷启动 + `land 5`：`am_anr` **0 次**、`lastanr` 仍是修复前 00:46:43 那条；`T3-POOL: 槽位建满 36 个 合计=1081.2ms 均=30.0ms`（摊在 ~1.76 s 内，每帧一份）、`T3-RIG: 已装好天体 … 着色=36/36`；随后 `T3-DIAG` 逐帧 `上传=1次`，最终 `槽位=36 占用=36 在画=36 上传=36次 失败=0`；20 s 内 540 帧（~27 fps 无卡死） | `模拟器已验证`（"这一轮没弹"仍需宿主高负载复测兜底，见 §2 判据） |

| 2026-11-27 03:22 星图跨档（第 20 次修复后） | `starmap view 0.02 → 14000` ×3 + 四段联动一次：`光点云重建` 读数 `生成 79–273 ms（后台）+ 上传 43–101 ms`；`FRAME` 帧体最大 **33 ms**（`ST/starMap` 3–12 ms）；联动 `缩小 4.5s → 跳过平移 → 取景 2.66s → 锁定` 完整跑完、`圈=绿（已锁定）`、`起点段=DOCKED`；`am_anr` **0 次** | `模拟器已验证` |
| 2026-12-05 01:05 房间遮挡体（第 21 次修复后，`OPEN_STAGE` 冷启动） | `ROOM-OCC: 锚点 <语义> 网格加载 成功 耗时=` 48 行，**180–1787 ms/份（全部在 IO）**；`ROOM-OCC: 深度遮挡体已建立 锚点=48 收=48 剔承重=0 失败=0`；`舷窗挖孔 吸附区=1 重建锚点=3 挖掉三角形=701`；`dumpsys activity lastanr` 仍是修复前 00:15:44 那条、**`Application Not Responding` 窗口数 0**；attach 期间的 `FRAME` 间隔 100–2100 ms（无 5 s 级空洞）；`room carve off` → `舷窗全部移除 → 恢复整块墙面 锚点=3`（390 ms 内完成，帧不卡） | `模拟器已验证`（模拟器数字，不填真机预算） |

**未验证的部分**：

- 真机（Space Pro）是否同样触发：真机 CPU 更强，但"6 窗同帧"的结构问题不因性能而消失；
  真机上的单帧最坏值也还没量。
- Phase 1.5 之后单帧最坏 **787 ms** 的观感影响（启动瞬间仍有约一帧的顿感）未做主观评估；
  这 787 ms 里 651 ms 是**一份**深空网格，已经是"每帧一份"的下限，再拆只能拆网格本身（降低 subdivision）。
- "ANR 归零"未定档：无弹窗只能说明**最坏单帧 < 5 s 的输入超时**，不能排除宿主极端负载下再越线。

## 6. 复测清单

无 JVM 锁（现象是主线程时间预算）。每次改动后按下面四条判：

```powershell
# 0. 先把模拟器窗口调到前台：被遮挡时整个运行时掉到 2–4 fps，下面所有读数都会失真
#    （2026-11-07 实测：遮挡时 withFrameNanos 一秒才来一次、screencap 拿到黑帧）

# 1. 冷启动进 Stage，等 60 s，看有没有新的 ANR
adb logcat -c -b events
adb shell am start -n com.spacetraveler/.platform.LaunchActivity --ez com.spacetraveler.extra.OPEN_STAGE true
adb logcat -d -b events | Select-String "am_anr"

# 2. 拿最近的 ANR 栈（需要 bugreport；/data/anr 无 root 读不到）
adb bugreport .tmp-shots/bugreport.zip

# 3. 逐窗时间戳 + 建窗耗时（判据：第 1 扇 ≤ 150 ms、其余 0 ms、每扇一帧）
adb logcat -d -s SpaceTraveler | Select-String "建窗耗时"

# 4. 帧探针（判据：启动后不再出现 > 200 ms 的帧体）
adb logcat -d -s SpaceTraveler | Select-String "FRAME:"

# 5. 房间遮挡体（第 21 次起）：每份锚点网格都要有一行耗时，且总账要收齐
adb logcat -d -s SpaceTraveler | Select-String "ROOM-OCC:"
adb shell dumpsys activity lastanr | Select-String "Subject"
```

判据：**相邻两窗间隔**（修复目标是"同一帧只出现一条"）+ `am_anr` 为零 + 稳帧无慢帧。

第 21 次起多看一条：`ROOM-OCC` 的 48 行耗时**必须存在**（说明加载路径还在跑），
且 `深度遮挡体已建立 … 失败=0`；若某份锚点超过 `ANCHOR_LOAD_TIMEOUT_MS`（4 s）会打成
`超时/失败`，那是**降级**而不是卡死——判据是"帧不断流"，不是"每份都成功"。

## 7. 踩坑教训

1. **"应用卡死/无响应"的第一步是拿 ANR 栈，不是读我们的代码猜。** 栈在
   `bugreport` 的 `FS/data/anr/` 里；`/data/anr` 直接 `cat` 会 `Permission denied`。
2. **主线程栈位置不固定 ≠ 根因不唯一。** 三处热点（球 / 窗面 / 边带）都是
   `MeshResource` 原生创建，都在 `sync` 的同一条同步链上，所以修法要修"批量"这件事本身。
3. **"这次没复现"不能当证据。** 决定因素是 6 次原生创建的累计耗时 vs 5 s 超时，
   宿主负载一变就翻盘；要用**逐窗时间戳**这种连续量做判据。
4. **弹窗可见与否由 `hide_error_dialogs` 决定，跟修没修无关。**
   把它设成 1 只会把"无响应"变成"莫名闪退"。
5. **ECS 创建不能靠"丢到协程里"解决。** 平台要求渲染线程所在的 main 上建实体；
   能改的只有"一帧建几个"和"能不能复用"。
6. **模拟器窗口被遮挡时，整套性能读数都是假的（2026-11-07 踩到）。**
   宿主上把模拟器窗口切到后台 / 最小化后，`PxrMetric` 只剩 **2–4 fps**（`FrmTime` 仍有 ~80 ms，
   说明不是"算不动"而是"没在画"），`withFrameNanos` 一秒才回调一次，`screencap` 会拿到黑帧
   （截图下半部 mean=0）。那一次我们据此得出"单帧 7054 ms、画面全黑"的结论，**全部作废** ——
   把窗口调到前台后同一份代码是 685 ms / 54–57 fps。测量前先确认窗口在前台。
7. **（2026-11-13，第 17 次）"分帧"不等于"有时间预算"。** 星图的队列确实是"每帧一件"，
   但模拟器只有 12–15 fps，5 件就是 0.4 s 内连做 5 次重活，照样吃掉 5 s 的输入窗口。
   计数闸门（每帧一件）只在 60 fps 下才等价于时间闸门。**新写的资源创建队列必须显式写
   "两次创建至少隔多久"**（星图取 2.5 s），不要只数帧。
8. **（同上）这条缺陷的复现口径是"现象"，不是"生产者"。** 舷窗建完了，星图又变成新的生产者；
   下次还会有人加第三个。要真正收口，必须把"主线程原生资源创建的全局预算"做成**一个**入口
   （现在 `PortholeBuildQueue` 与 `StarMapBuildPacer` 是两套），见 §9。
9. **（2026-11-15，第 18 次）替换网格和新建网格是同一笔账。** 闸门只包住开局队列时，
   之后的 `replaceWithMeshModel`（头动重摆光点、缩放时雾跟光点同一帧上传）照样周期性占住主线程。
10. **（2026-11-18，第 19 次）"装配期建满 N 份网格"这个动作本身就是一种生产者，不分帧就是 ANR。**
   T3 地形的 `TerrainMeshPool.prepare` 早在 §7 教训 8 预言"第三个生产者"时就已存在，但它一直没接入
   任何闸门 —— 直到贴地带首次触发，36 份 `createWithMeshModel` 在 `advanceFlight` 的帧回调里一次做完。
   教训：**"只在 XX 期建一次"的资源池，也要问一句"这 XX 期是在哪个线程、一次建几份"**；
   "建一次"不等于"便宜"，36 × 0.5 s 摊成一帧就是 ANR。
   另有一个量级修正：分帧后**单份只要 30 ms**（合计 1081 ms / 36 份），远低于"连续建"时量到的 0.5 s/份 ——
   说明"36 份连着建"本身有雪崩效应（资源争抢 / GC / 缓存抖动），不是线性叠加；
   按 0.5 s × 36 = 18 s 估会高估，但"一帧里一次建满"这个**性质**才是 ANR 的真因，跟单份绝对值无关。

11. **（2026-12-05，第 21 次）"挂起函数"不等于"不在主线程"，"ECS 只能在主线程"也不等于"平台加载只能在主线程"。**
    `MeshTrackingManager.loadAllAnchors()` 是 `suspend`，但它的续体被平台**就地恢复**
    （`resumeUnconfined`，栈里看得见），于是 `withContext(IO)` 之后紧接着的代码又回到主线程；
    而 `MeshResource.loadFromMeshAnchor` 的同步 JNI 本身就允许在 IO 上跑（第 21 次实测
    48 份全部成功，180–1787 ms/份）。两条误判叠在一起，就是一个"看起来异步、实际卡死主线程"的 ANR。
    教训：**凡是同步平台调用，先问"它真的需要主线程吗"**，再去想闸门 / 拆帧。

**如果只能留一句**：ANR 是"一帧里建了 6 扇窗的原生网格"，不是某一行代码写错。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1–14 | 2026-11-06 12:12–19:24 | 模拟器 | 6 窗 + 冷启动进 Stage | —（首次拿到栈；此前只有 KB C38 的结论，没有栈） | 无 |
| 15 | 2026-11-06 20:38 | 模拟器 | 同上（安装新包后首次启动） | KB C38 只记了"同帧建 6 套"，没记栈位置会漂到窗面/边带 | 栈落在 `createStarfieldEntity`；同批 `bugreport` 里 7 份栈可见三处热点 |
| 16 | 2026-11-10 17:19 | 模拟器（debug 包） | 冷启动进 Stage，首帧 **8039 ms** | 上两轮只拆了"建窗 / 图层网格"两类原生创建，**HUD 的 7 张贴图创建**一直在主线程（`ST/updateHud` 4985 ms），从未被算进这条缺陷的成本账里；另外 §4.3 之后新加的 T2 曲面带 / 星尘又让单扇窗变贵 | 这次没有弹窗（最坏 8039 ms 落在一次输入事件之后的空闲期），但 `FRAME:` 探针给了同一条链的连续证据；按 §4.4 二次拆分后最坏一帧 3071 ms、`am_anr` 0 |
| 17 | 2026-11-13 07:24 | 模拟器（debug 包） | 进 Stage 后星图沙盘开始建件（5 个构件连排） | **"建资源要过时间闸门"只写在 `PortholeBuildQueue` 里，没变成全工程约定**：新加的 `StarMapRig` 自己写了一个"每帧建一件"的队列，没有帧间时间预算 —— 模拟器 12–15 fps 下 5 个连续帧 ≈ 0.8 s 一轮、被帧循环啃掉 5 s 输入派发窗口。修法同 Phase 1，但**闸门是新的**（`StarMapBuildPacer`，2.5 s 间隔） | 生产者从舷窗换成星图（`dumpsys activity lastanr`：`Input dispatching timed out … SpatialStubActivity … Waited 5000ms for MotionEvent`）；`FRAME: 帧体=2505 ms 明细：2272ms@ST/starMap`。修后建件间隔 2.8–3.6 s、单件 11–1125 ms、`FRAME` 无 >500 ms 帧、`帧体最大 39.1 ms`、`am_anr` 0 |
| 18 | 2026-11-15 00:27 | 模拟器（debug 包） | 进场景后弹「没有响应」；之后头一动，`ST/starMap` 反复 64–995 ms | 第 17 次的闸门只包住**开局建件**。取景重建和「头动重摆光点法线」直接 `replaceWithMeshModel`，光点和体积雾还在同一帧。眼位约每秒变几十次，上传就跟着来 | `am_anr`：`Waited 5000ms for FocusEvent`。`00:34:33` 帧体 1000 ms，其中 `995ms@ST/starMap`。修法：头动不再上传；光点与雾各占一档，且让路给还没建完的构件 |
| 19 | 2026-11-18 00:46 | 模拟器（debug 包） | 进 Stage 贴地（`land 5`）触发 T3 真几何地形**首次装配** | §7 教训 8 预言的"第三个生产者"真的来了：T3 地形（`TerrainSurfaceRig.attach → TerrainMeshPool.prepare`）把 36 份 `createWithMeshModel`（每份 ~0.5 s）在**主线程帧回调**里一次同步建满 ≈ 十几秒，从头到尾没接任何分帧 / 时间闸门 | 栈从 PortholeBuildQueue / StarMapBuildPacer 之外的**第三条链路**来：`AndroidUiDispatcher → advanceFlight → advanceSystemCruise → advanceSurfaceShellBand → advanceTerrainBand → TerrainSurfaceRig.attach → TerrainMeshPool.prepare → MeshResource.createWithMeshModel`（`Waited 5000ms for FocusEvent(hasFocus=false)`，`anr_2026-11-18-00-46-43-883`）。修法：`TerrainMeshPool` 拆 `beginPrepare` + `pumpPrepare`（时间闸门 100 ms/帧、至少建 1 个），`TerrainSurfaceRig.attach` 只清池 + 后台生成占位网格，`update` 每帧 `pumpPreparing` 建满前不驱动 `TerrainStreamer`（避免 upload 找不到未建槽） |
| 20 | 2026-11-27 03:06 | 模拟器（debug 包，星图导航联动第二轮） | 星图视半径跨档：`starmap view 0.02 → 14000`；联动的缩小 / 取景段跨档时走同一条重建 | 第 17 / 18 次的闸门只限**频率**（2.5 s 间隔、光点与雾分档、让路给建件），**不限单次时长**：`StarMapPointCloud.universeCloud` 一次要建 38 053 群 + 示踪 2746 / 1350 个点，单次 **1061–1284 ms** | 不涉及联动也能复现（`starmap view` 跳档同样 **1061 ms**，`明细：1061ms@ST/starMap`），所以**不归因于联动**；联动四段序列跨档 2 次，实测出现两帧 **1279 / 1231 ms**，`am_anr` 0。本轮未改代码，按"已知代价"记账：要根治得把顶点批量生成挪出主线程或做 LOD（另开一轮决策）→ **同日已修，见 §4.5** |
| 21 | 2026-12-05 00:15 | 模拟器（debug 包，驾驶台批） | 进 Stage（`OPEN_STAGE`）后 `RoomMeshOccluder.attach` 首次建立房间逐像素遮挡体 | §9 预言的**第四个生产者**应验，且这次**不是"单次建太久"而是"调用卡住"**：`RoomMeshOccluder.attach` 里 `MeshTrackingManager.loadAllAnchors()` 的续体被平台在引擎回调线程上 Unconfined 就地恢复 ⇒ `attach` 余下部分（含 48 次 `MeshResource.loadFromMeshAnchor`）实际跑在**主线程**。此前所有修法都是"给主线程建件加闸门 / 拆帧"，**从没有人质疑过这些平台加载为什么必须在主线程** | 4 份 `/data/anr`（23:24 / 23:59 / 00:07 / 00:15）主线程栈**逐字相同**：`MeshTrackingManager$loadAllAnchors$2$callback$1.onLoad → RoomMeshOccluder.attach → buildOccluder → MeshResource.loadFromMeshAnchor`，`Waited 5001ms for FocusEvent(hasFocus=true)`；日志里 `ROOM-OCC` 一行都没有 ⇒ 卡在**第一个**锚点、`attach` 从未完成。修法：读锚点 / 加载网格全部搬 `Dispatchers.IO`，每个锚点独立 4 s 上限，主线程只留实体装配（§4.6）。修后 48/48 锚点全部成功（180–1787 ms/份，后台）、`am_anr` 0、`lastanr` 仍是修复前那条 |
| 22 | 2026-12-10 04:35 | **真机** `PB3110MGLB140225B` | 冷启动进 Stage，`installSystemScene` 首次挂系统天体层 | 一直按"模拟器口径"估这条链：四张行星圆面的 `ValueNoise3.ridged` 在模拟器上远快于真机，而 `bodyLayerPresentation` 是 `by lazy`，**首建从来没有走过后台**（只有"地球重烘"走后台）。于是第 5 个生产者（圆面图集）在真机上 5 020 ms 直接越线 | `am_anr`：`Input dispatching timed out … SpatialStubActivity … Waited 5000ms for MotionEvent`；主线程栈 `ValueNoise3.ridged → PlanetSurfaceShader.iceSurfaceInto → createBodyDiscAtlas → sharedBodyDiscTexture → bodyLayerPresentation(PortholeSpace.kt:9679) → installSystemScene`，`utm=743 stm=87`。**已另建 [BUG-0342](BUG-0342-disc-atlas-baked-on-main-thread-anr.md)**（同类别、不同生产者与修复位置）：主线程改走占位图集 + 后台补全 |

## 9. 未决 / 边界

- **（2026-11-13 新增，结构性）主线程原生资源创建还没有统一预算入口。**
  现在有**三套**闸门：`window/render/PortholeBuildQueue`（舷窗，每帧一件 + 本帧预算）、
  `starmap/StarMapBuildPacer`（星图，两次创建至少隔 2.5 s）、
  `surface/adapter/TerrainMeshPool.pumpPrepare`（T3 地形，每帧 100 ms 时间闸门）。
  **第三个生产者（T3 地形）已于 2026-11-18 应验并踩坑（第 19 次）**，修法仍是"各写各的闸门"。
  下一步应把"能不能开始建下一件"收敛成一个共享的时间闸门对象（注入，而不是各模块自己写常量），
  这条仍**未做**，且已三套闸门并行 —— 第四个生产者再出现时还会再踩一次。

  > **2026-12-05 更新（第 21 次）**：第四个生产者已应验（房间遮挡体），但它**不是**"建得太久"，
  > 而是"**根本不该在主线程调**"。所以这条的结构性答案一半变了：
  > **先判定"这个调用能不能离开主线程"**（`loadFromMeshAnchor` / `createWithMeshModel` 都能，
  > 第 21 次已在 IO 上实测 48 份全部成功），能离开的就不要闸门、直接搬 IO；
  > 剩下真正必须在主线程的（只挂 ECS 实体）才需要共享闸门。
  > 共享闸门仍未做，但它现在只服务"挂实体"这一小段。
- Phase 1 已实施 A（分帧）+ B（天球网格共享）；Phase 1.5 补了"三份共用图层网格每帧一份"；
  Phase 3 把 6 个世界收成 1 个（§4.3）。**C（懒建）仍未做**。
- 现在单帧最坏是 **787 ms**，其中 651 ms 是**一份**深空网格 —— 已经不是"窗数叠加"，
  而是"单份网格本身在模拟器上的原生创建成本"。要再降只有降 subdivision / 顶点数，另开一轮。
  （2026-11-10 更新：这一项在后来加功能后重新变贵，实测一层深空 **873–1962 ms**；
  本轮用"建过窗就不补层"+"本帧预算"把它挤出重帧，成本本身没降。）
- **2026-11-10 新发现：`FRAME:` 的"帧体"与切片之和不符（差 ~2 s）。**
  第 3 帧帧体 2036 ms，但 5 个切片加起来只有 41 ms。时间花在**没有 `perfTrace` 包裹的代码**里，
  最可能是建窗/建实体时平台侧的大量 `SpatialPack_SceneInspector` 日志（debug 包每条实体创建
  打 3–4 行，logcat 缓冲满会阻塞主线程）。下次要定位它，先在 `advanceFlight` 的几个无打点
  段落（`drainDebugCommands` 之后、活跃度判定之前）补切片，或改用 release 包复测。
- **一扇窗的 `updateVisual` 内部还有三段**（窗面 / 边框 / 轮廓三次原生创建），冷启动实测
  灌窗面 63–1033 ms。要再降得把这三次创建也拆帧 —— 但那是"单扇窗内部"，改动面比本轮大。
- HUD 展开时**注视命中恒为"无"**（`hud status` 里 `命中=无`，把面板方位/仰角摆到头视方向也一样）。
  这是另一个现象，与 ANR 无关，未查；本轮所有 HUD 截图都靠 `hud expand` 强制展开。
- KB C38 的"修法方向"只写了 A；本轮补了 B（共享网格）与 C（懒建）两条，并指出
  **单窗也可能超时**（KB C38 记过 1 扇窗的 ANR），所以 A 单独实施不保证清零 ——
  这也是为什么本轮同时做了 B。
- KB 需要回写的新结论（2026-11-06 实测）：**`MeshResource` 可以被多个 `ModelEntity` 共用**
  （6 扇窗共用一份 10 m 球，`dispose` 只关一次，无渲染异常）→ 已写进
  `docs/knowledge-base\pico-emulator\06-api-surface.md`。
- KB 需要回写的另一条（2026-11-07 实测）：**模拟器窗口被遮挡 ⇒ 运行时 2–4 fps + 黑帧截图**
  → 已写进 `docs/knowledge-base\pico-emulator\05-observed-limits.md`。
- 与 BUG-0005（低内存闪退）的区分：本记录是输入超时被 `user request after error` 杀，
  BUG-0005 是 `Kill self because of LowMemory`，日志判据不同。

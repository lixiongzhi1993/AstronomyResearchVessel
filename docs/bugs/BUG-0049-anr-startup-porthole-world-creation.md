# BUG-0049：应用总是弹「无响应」，进 Stage 后主线程被窗口几何建死

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-06 |
| 最后更新 | 2026-11-07（Phase 1 修复实测） |
| 状态 | **已修（Phase 1）· 观察中**（单帧最坏 966–1407 ms，待真机复测与"图层网格再拆一帧"） |
| 复现次数 | **15**（2026-11-06 一天内 15 份 ANR 记录，同一 subject） |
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
```

判据：**相邻两窗间隔**（修复目标是"同一帧只出现一条"）+ `am_anr` 为零 + 稳帧无慢帧。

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

**如果只能留一句**：ANR 是"一帧里建了 6 扇窗的原生网格"，不是某一行代码写错。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1–14 | 2026-11-06 12:12–19:24 | 模拟器 | 6 窗 + 冷启动进 Stage | —（首次拿到栈；此前只有 KB C38 的结论，没有栈） | 无 |
| 15 | 2026-11-06 20:38 | 模拟器 | 同上（安装新包后首次启动） | KB C38 只记了"同帧建 6 套"，没记栈位置会漂到窗面/边带 | 栈落在 `createStarfieldEntity`；同批 `bugreport` 里 7 份栈可见三处热点 |

## 9. 未决 / 边界

- Phase 1 已实施 A（分帧）+ B（天球网格共享）；Phase 1.5 补了"三份共用图层网格每帧一份"；
  Phase 3 把 6 个世界收成 1 个（§4.3）。**C（懒建）仍未做**。
- 现在单帧最坏是 **787 ms**，其中 651 ms 是**一份**深空网格 —— 已经不是"窗数叠加"，
  而是"单份网格本身在模拟器上的原生创建成本"。要再降只有降 subdivision / 顶点数，另开一轮。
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

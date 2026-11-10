# 修改报告：按官方运行时经验对齐（Trace / ECS 降频 / 剔除 / 画质档）

- 日期：2026-11-02
- 触发：负责人要求「基于当前新增知识库和官方经验，审查项目」，并对审查结论拍板
- 影响面：**需求 · 设计 · 代码**（`star` · `platform` · `settings` · `content` · `window/render` · `tablet` · `universe`）

> 审查原文：[`docs/review/code-review-2026-11-02-official-runtime.md`](../review/code-review-2026-11-02-official-runtime.md)
> 依据：[`docs/knowledge-base\pico-spatial-runtime\`](../knowledge-base/pico-spatial-runtime/00-index.md)
> （官方 agent-vault 6.1 的架构文档、性能预算、32 条经验）

---

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 新增能力 | 帧内各子步骤在 Perfetto 上是一个无结构 Slice | 5 个 `ST/` 切片 | 官方 `performance-optimization.md`「可以用 Trace API 给自己的关键路径加记录」 |
| 2 | 性能修正 | 星体自转 / 脉动**每帧**写 5 次 ECS | 降到 **≤12 Hz 上限**（每窗 450 → 约 50–60 次/秒；模拟器实测 10.0 Hz） | 经验 `only-submit-materially-changed-ecs-values` + 实测单价 KB C35 |
| 3 | 性能修正 | 窗框 PBR（OPAQUE）`CullingMode.NONE` | `BACK`（闭合壳体，背面永不可见） | 经验 `imported-opaque-usd-materials-may-disable-back-face-culling` |
| 4 | **需求修正** | 默认档恒为 4K | **模拟器默认 2K、真机默认 4K** | KB C30 + ADR-0009 的池子耗尽实测；需求"4K 默认"仅对真机成立 |
| 5 | 缺陷修复 | 贴图注册失败直接退回**程序化**星空 | 先降级到 2K，仍失败才退程序化；降级原因显示在设置页 | 审查 P2-1（`FALLBACK_MILKYWAY_ASSET_PATH` 声明了但无引用） |
| 6 | 配置修正 | `DEBUG_START_IN_FRONT_OF_STAR = true` | `false` | 交接文档「不要做」；它会覆盖开局真实天空朝向 |
| 7 | 死代码清理 | `FALLBACK_MILKYWAY_ASSET_PATH` 常量 | 换成 `FALLBACK_SKY_QUALITY`（真的被引用了） | 审查 P3-1 |
| 8 | 文档 | — | 设计文档 §5 同步；本报告；审查报告 | `design-change-report.mdc` |

---

## 2. 每条变更的展开

### 2.1 帧内 Trace 切片

- **原来的设计**：`content/UniverseStage.kt` 的帧循环只有一个 `withFrameNanos` 回调，
  内部顺序是 `advanceSession → preloadArrivalBodies → handleWarpExit → updateShake → skyRig.apply → updateStarAnimation`。
  这套顺序在注释里写得很清楚，但**运行时不可观测**。
- **新的设计**：新增 `platform/PerfTrace.kt` 的 `perfTrace(name) { ... }`，在 `advanceFlight` 里打 5 个切片：
  `ST/advanceSession`、`ST/preloadBodies`、`ST/handleWarpExit`、`ST/updateShake`、`ST/skyOrientation`、`ST/starAnimation`。
- **为什么这么设计**：
  - 用编译期常量 `ENABLE_PERF_TRACE` 而不是 `BuildConfig.DEBUG` —— 本工程没开 `buildConfig` 特性，
    为一个埋点去开它不成比例；且性能问题只在真机（通常是 release）出现，埋点必须留在 release 里。
  - 泛型返回值：好几个子步骤的产出是下一阶段的输入（例如 `state`、`shakeOffset`），
    只能返回 `Unit` 的话调用点得先声明 `var`，容易写错顺序。
  - `finally` 里 `endSection`：块内抛异常时不至于让后续所有切片错位嵌套。
- **影响**：新增 1 文件；`PortholeEditorHost.advanceFlight` 的调用形态改为包装式（行为不变）。
- **没覆盖的**：没有给星尘（`StarDustField.advance`，自带 40 Hz 节流）与网格重建单独打点。
  前者开销已知且小，后者只在抵达瞬间发生、在 `ST/preloadBodies` / `ST/handleWarpExit` 的切片里能看出来。

### 2.2 星体动画降到 12 Hz

- **原来的设计**：`StarLayerEntities.updateAnimation` 每帧调 `applyRotations`（3 次 `setQuaternion`）
  + `pulse`（2 次 `setBaseColor`），即 **5 次跨进程 ECS 写 / 帧 / 窗**。
  当时的理由是"动画只动变换与材质色，比每帧重建网格便宜四个数量级"——这个判断没错，
  但**逐帧**这个频率本身没有必要。
- **新的设计**：新增 `star/StarAnimationCadence.kt`（纯函数，可单测），
  `updateAnimation` 每帧都被调，但只有跨过 **83.3 ms（12 Hz）** 才真正写 ECS。
  动画**速度**不变：角度仍按真实 `elapsedSeconds` 算。
- **为什么是 12 Hz**：逐帧的变化量是 0.0028°（自转）/ ±0.0008（脉动），12 Hz 下是 0.021°，
  仍低于人眼对缓慢旋转的分辨阈值。写频从 450 → 60 次/秒/窗（−87%）。
  **实测值是 10.0 Hz 而不是 12 Hz**：写入只能落在帧边界，60 fps 下 5 帧恰好卡在阈值边缘被推到第 6 帧。
  所以 12 Hz 是**上限**；帧率越低写得更稀（15 fps 时约 7.5 Hz），只会更省。
- **刻意**不降频的两处：
  - `setApparentScale`（抵达放大，1.4 s，必须逐帧）；
  - `applyLayout`（眼睛位置变化时立即重算，否则走路时星体会滞后）。
- **影响**：`StarLayer.kt`、`StarAnimationCadence.kt`；新增 `StarAnimationCadenceTest`（7 条）。
  边界容差 1 µs 是实测需要：`2.0f + 1f/12f` 再减回 `2.0f` 会略小于 `1f/12f`，严格 `>=` 会让到期帧随机不写。
- **没覆盖的**：没有真机 `SPR_sync_time` 的前后对比（没有 Space Pro）。模拟器上量到的单价
  （单次批量写 ≈3.0 ms、跳过帧 ≈20 µs）与 10.0 Hz 的实际频率见 §4.2 与 KB C35；
  模拟器帧率不能当证据（KB C31）。

### 2.3 窗框改 `BACK` 剔除

- **原来的设计**：`FrameMaterialPalette.frameMaterial` 用 `CullingMode.NONE`。
- **新的设计**：`BACK`，抽成 `FRAME_CULLING_MODE` 常量（一行回滚）。
- **为什么安全**：`PortholeSolid.buildPortholeSolid` 挤出的是**闭合壳体** ——
  前环面（`FRONT_NORMAL`）、后环面（`BACK_NORMAL`）、外壁（法线朝外）、内壁（法线朝窗洞），
  四面闭合且朝向一致，背向面永远不可见。以前用 `NONE` 是把"薄片必须双面"的写法套用到了实体上。
- **影响**：只有窗框（PBR 与其 Unlit 降级两条路径）。`outline` 细线保持 `NONE`（薄片）。
- **没覆盖的**：A/B 只覆盖了**当前这一扇整墙舷窗、玩家正对**的姿态（见 §4.2）。
  斜视、近距离、窗角这几种角度仍需人眼看一眼；若出现"能看进窗框内部"，
  把 `FRAME_CULLING_MODE` 改回 `NONE` 并在这里记原因。

### 2.4 默认画质档按运行环境决定（需求修正）

- **原来的设计**：`SkyPanoramaQuality.DEFAULT = STANDARD_4K`，需求写明"4K 为默认"。
- **新的设计**：
  | 环境 | 默认档 |
  | --- | --- |
  | 真机 | `STANDARD_4K`（需求不变） |
  | 模拟器 | `COMPACT_2K`（新增档，2048×1024，约 8 MB） |

  玩家显式选过一次就**以偏好为准**，不再按环境覆盖。
- **为什么改**：4K 解码 33 MB（含 mipmap 约 43 MB），而同一张图在模拟器上曾被记录到把
  空间渲染资源池吃到 `Usage 1122 MB / Available 2 MB`（KB C30 / ADR-0009），
  随后 `create` 抛 `NO_MEMORY`。这不是"模拟器慢"，是**功能不可用**。
  真机的默认值不动，所以需求原文仍然成立。
- **环境判定**：`platform/EmulatorRuntime.kt`，只认强信号（`ranchu`/`goldfish` 硬件、
  `generic`/含 `emulator` 的指纹、`sdk_gphone*` 型号）。**宁可漏判**：把真机判成模拟器
  会让"4K 默认"被悄悄改掉，比漏判严重。漏判的后果只是回到现状。
- **影响**：`SkyPanoramaQuality`（+1 档）、`SkyQualitySettings`（默认参数）、
  `SettingsAppScreen`（自动多一行，无需改代码）、`docs/design/flight-controls.md` §5。
- **没覆盖的**：没在真机确认 `EmulatorRuntime` 对 Space Pro 返回 `false`
  （单测用的是照真机特征构造的字符串，`EmulatorRuntimeTest` 覆盖了 `qcom`/`sparrow` 两种）。

### 2.5 贴图失败降级链

- **原来的设计**：`prepareStageAssets` 与热切换各自 `loadMilkyWayPanorama` → `createSkyTexture`，
  任一失败就 `markFailed` 并**退回程序化星空**。`FALLBACK_MILKYWAY_ASSET_PATH` 声明了兜底却没有任何引用。
- **新的设计**：`content/UniverseStage.kt` 的 `loadSkyTextureWithFallback` +
  纯函数 `skyQualityAttempts`：请求档 → `COMPACT_2K`，第一档成功即停。
  冷启动与热切换共用同一个循环（`inline` + `decode` 回调，让"解码在哪个线程"由调用点决定：
  冷启动同步、热切换 `Dispatchers.IO`；GPU 注册两条路径都在主线程）。
  降级时 `markApplied(实际档位)` + `markFailed(原因)`，设置页因此能显示
  "选了 4K、实际 2K、为什么"。
- **为什么改**：一次注册失败就掉到程序化星空，观感和"真银河"差一个档次，
  而且只有 logcat 里一行 —— 玩家会以为"星空坏了"。
- **影响**：`UniverseStage`（`StageAssets.quality` 现在记**实际**档位）。
  `LaunchedEffect` 的收敛性：降级后 `appliedQuality = 2K ≠ quality = 4K`，
  该 effect 不会因自身写入而重跑（key 是 `quality` 与 `flight`），不会形成循环重试。
- **没覆盖的**：没有构造"4K 必定注册失败"的场景做端到端验证（需要人为删掉 4K 资产或打桩）。

### 2.6 调试开关置回 `false`

- `DEBUG_START_IN_FRONT_OF_STAR = false`。
- 影响：开局姿态恢复为真实天空朝向（`initialFlightAttitude()` / 跃迁瞄准），
  不再挂"正前方调试恒星"，也不再伪造"已抵达"的面板状态。
- 代价：要看"天体占满半屏"的观感时必须临时打开并重编。这是交接文档要求的常态。

---

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/design/flight-controls.md`](../design/flight-controls.md) §5 | 标题 `4K ⇄ 8K` → `2K / 4K / 8K`；表格补 `COMPACT_2K` 与"默认环境"列；补默认档按环境决定、失败降一级；§9 扩展表补"想清哪类环境默认用它" |
| [`docs/design/README.md`](../design/README.md) | 目录摘要补"模拟器默认 2K" |
| [`docs/review/code-review-2026-11-02-official-runtime.md`](../review/code-review-2026-11-02-official-runtime.md) | 本轮审查原文（P1–P3 与预算对账） |
| [`docs/changes/README.md`](README.md) | 本报告加一行索引 |

---

## 4. 验证

### 4.1 自动化

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:compileDebugKotlin` | 通过 | 已实测（JVM） |
| `:app:testDebugUnitTest` | **685 条全绿 / 0 失败**（63 个测试类；新增 `StarAnimationCadenceTest` 7 条 + `EmulatorRuntimeTest` 6 条） | 已实测（JVM） |
| `:app:assembleDebug` | `BUILD SUCCESSFUL` | 已实测 |
| `python tools/index/build_index.py --check` | 退出码 0 | 已实测 |

### 4.2 模拟器装机验证（2026-11-02 19:00 前后，PICO Emulator 6.1.0，`swan_oversea_x86_64`）

装包启动 → 点「进入宇宙场景」→ Stage 打开 → 房间扫描 → 自动舷窗 → 窗口内宇宙世界。全程无崩溃、无异常、无 `NO_MEMORY`。

| 项 | 实测结论 | 档位 |
| --- | --- | --- |
| 模拟器默认切成 2K | **成立**。日志 `MILKYWAY: 已加载真实银河 stars/milkyway_equirect_2048.jpg 2048x1024`（真机路径未被改动） | 模拟器已验证 |
| `EmulatorRuntime` 在该模拟器上判对 | **成立**，且是双信号命中：`ro.hardware=ranchu`、指纹含 `emulator` | 模拟器已验证 |
| 窗框 `BACK` 剔除是否露洞 | **没有可见变化**。同条件 A/B（只改 `FRAME_CULLING_MODE` 为 `NONE` 重编）：整帧均值 54.93 vs 55.07、深空黑 43.61% vs 43.41%；差异 >32 的像素集中在**平板面板文字区**（19.9%），面板以外仅 **0.176%** | 模拟器已验证 |
| 窗框法线朝外（剔除前提） | `PortholeSolidTest` 的有向体积为正、逐面外法线、闭合无边界边三条同时成立 | 已实测（JVM） |
| `ST/` 切片真的出现 | **成立**：`atrace -a com.spacetraveler -t 3 sched gfx view` 抓到 6 个切片共 1080 条标记 | 模拟器已验证 |
| 各切片耗时 | 见下表 | 模拟器已验证（模拟器数字，**不能当真机预算**） |
| 星体动画节流生效 | **成立但值是 10.0 Hz 不是 12 Hz**：180 帧里 30 帧真写，写入间隔中位 99.9 ms | 模拟器已验证 |
| 一次批量写 ECS 的单价 | **≈3.0 ms**（写入段合计 91.8 ms / 30 次），跳过帧 ~20 µs。已回写 KB C35 | 模拟器已验证 |
| 进程稳定性 | 同一 PID 连续存活 >10 min，RSS 549→615 MB 后持平，无 LowMemory kill、无 ANR | 模拟器已验证 |
| 降级链（4K 失败 → 2K） | **未验** —— 需要人为让 4K 失败（删资产或打桩） | 未验证 |
| 真机上 `EmulatorRuntime` 返回 `false` | **未验** —— 无 Space Pro | 未验证 |

切片耗时（180 帧，单位 µs）：

| 切片 | 次数 | 中位 | p95 | 最大 |
| --- | --- | --- | --- | --- |
| `ST/advanceSession` | 180 | 119 | 204 | 401 |
| `ST/preloadBodies` | 180 | 9 | 17 | 80 |
| `ST/handleWarpExit` | 180 | 9 | 24 | 151 |
| `ST/updateShake` | 180 | 11 | 22 | 106 |
| `ST/skyOrientation` | 180 | 23 | 74 | 697 |
| `ST/starAnimation` | 180 | 19 | 3953 | 12038 |

> 读法：`starAnimation` 的中位数 19 µs 是"这一帧没写"的代价；p95 跳到 4 ms 正是写的那几帧。
> 这张表的价值在于**把两种帧分开**——这也是当初埋这 6 个切片的目的。

### 4.3 验证中顺带发现、但本轮未处理的

| # | 现象 | 判断 |
| --- | --- | --- |
| 1 | 驾驶页每 **108 ms** 打两行 `FLIGHT-UI: 控制区/面板内容 …`（≈9 Hz，10 分钟可写掉 2 MB 的 logcat 缓冲，把早期日志冲没）。`onSizeChanged` 上的注释写着"只打一次变化量，不会刷屏"，与实际不符 | 既有问题，与本轮改动无关（`FlightAppScreen.kt` 本轮未改）。成因是 HUD 每 `HUD_REFRESH_INTERVAL_NANOS`（10 Hz）更新 → `attachments` 作用域重注册面板 → 内容重建。要修只改那两处日志（只在尺寸真变化时打） |

---

## 5. 未决问题

| # | 问题 | 卡在哪 |
| --- | --- | --- |
| 1 | **真机验证（本轮只做到模拟器）**：2K/4K 默认、降级链、窗框剔除的多角度观感、12 Hz 在真机帧率下的实际值 | 需要 Space Pro |
| 2 | `ST/` 切片的真机耗时排序 | 需要真机 Space Pro + Perfetto |
| 3 | 每窗 9 层天球的 draw call（多窗口时是否贴 80 的线） | 需要真机 `3D Mesh Draw Call Count`；审查报告 §P2-3 有估算方法 |
| 4 | `StarLayerEntities.setVisible` 仍是死代码 | 本轮只清掉了同样性质的 `FALLBACK_MILKYWAY_ASSET_PATH`；这一条不在已批准的范围内 |
| 5 | 星点层与晕圈层能否合并（同半径、同球面） | 会牺牲"晕圈单独呼吸"，属于表现取舍，需要负责人定 |
| 6 | `FLIGHT-UI` 日志刷屏（见 §4.3） | 一行改动可修，但会再次触发"改代码 → 重装 → 重验"，等负责人排期 |


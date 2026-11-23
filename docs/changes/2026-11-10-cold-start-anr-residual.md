# 修改报告：冷启动 ANR 残余 —— HUD 贴图后台化、建窗两阶段、启动期单帧预算

- 日期：2026-11-10
- 触发：负责人选「先治冷启动 ANR」（首帧 14 s 的 BUG-0049 残余）
- 影响面：设计 · 代码（`hud/adapter`、`tablet`、`window/render`、`content`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 行为修正 | HUD 七张贴图（4 面板 + 中央球 + 图标 + 光标）在**主线程**同步 `TextureResource.create`，单张 700–900 ms，同帧做 ⇒ `ST/updateHud` **4985 ms** | 光栅化 + 创建都在 `hud-texture-upload` 单线程后台做，主线程每帧只 `pumpPendingUpload()` 换绑 ⇒ `ST/updateHud` **15–36 ms** | KB C50（`TextureResource.create` 无 `@MainThread`，后台实测可行） |
| 2 | 行为修正 | 一扇窗的"建实体树 + 灌窗面"在同一帧，冷启动单扇 **3038–3057 ms** | 拆两阶段：`阶段=建树`（~1030 ms）与 `阶段=灌窗面`（63–1033 ms）各占一帧 | BUG-0049 §3.5 的两处尖峰本来就独立 |
| 3 | 行为修正 | 补天空层与建窗同帧 | ①建过窗就不补层；②本帧已花 > **1200 ms** 时 `skyLayers` / `starDustBake` 整段跳过 | 单帧峰值必须可预测，否则叠起来逼近 5 s 输入超时 |
| 4 | 行为修正 | 贴图未就绪时面板照常可见 ⇒ 展开瞬间四块黑板（实测整块视野发黑 ~2 s） | `setVisible(... && textureSize != null)`：内容没就绪就先不显示 | 无 `baseColorTexture` 的 `UnlitMaterial` 画出来是黑的 |
| 5 | 新增 | — | 收起态**预烘焙一次** HUD 贴图（冷启动默认收起，展开即用） | 展开是玩家动作，不该等 4–5 s |
| 6 | 新增 | — | 预烘焙 / 图标 / 光标的上传**等建窗队列清空**才开始（`scene.pendingBuildCount() == 0`） | 后台贴图创建抢 CPU，与主线程建窗并行会把单扇窗拖长 |
| 7 | 新增（可观测性） | 无法判断"面板到底有没有内容" | `HudPanelEntity` 首次绑定时打 `HUD: 贴图已就绪 <名字> WxH` | 截图里面板是黑底+亮字，肉眼/像素统计都容易误判 |

## 2. 每条变更的展开

### 2.1 HUD 贴图改后台创建

- **原来的设计**（`docs/changes/2026-11-10-frame-budget-and-off-main-thread-texture.md` §2.3）：
  只把 **T2 窗面**的 `TextureResource.create` 移出主线程，理由是"单次 800–919 ms"；
  HUD 面板走的是另一条路径（`HudPanelEntity.upload`），没被这条结论覆盖。
- **新的设计**：
  - `HudPanelEntity.uploadAsync(producer, executor)`：光栅化与创建都在后台线程；
  - `HudPanelEntity.pumpPendingUpload(): UploadOutcome`：主线程换绑，返回 `NONE` / `BOUND` / `FAILED`；
  - 同一实体同时只允许一个 in-flight（`AtomicBoolean`），上一张没建完就丢本帧内容
    （HUD 一秒画十次，丢中间帧不影响读数；排队会让面板越来越旧）；
  - `FAILED` 时调用侧要把"这张内容已上传"标记清掉，否则面板永远停在失败那一帧。
- **为什么改**：首帧 `ST/updateHud` **4985 ms**，占 8039 ms 帧体的 62%，是这一轮 ANR 风险的
  头号来源；而它 100% 由 `TextureResource.create` 的调用次数决定（7 张 × ~700 ms）。
- **影响**：`hud/adapter/HudPanelAdapter.kt`、`tablet/PortholeEditorHost.kt`
  （`redrawHudIfDue` / `pumpHudUploads` / `dispose`）、`hud/HudDeckRasterizer.kt`（三个 `render*`
  加 `@Synchronized`：它们复用同一组可变 `Paint`，现在会被后台线程调用）。
- **没覆盖的**：HUD 内容更新的稳态成本没有变化（仍然是每 250 ms 判一次"内容变没变"、
  变了才重建一张），只是重建过程不占主线程。

### 2.2 建窗两阶段

- **原来的设计**：`PortholeScene.pumpPendingBuilds` 里 `ensureVisual`（建实体树 + 宇宙世界）
  后立刻 `updateVisual`（窗面 / 边框 / 轮廓，冷启动最高 2012 ms），一扇窗一帧。
- **新的设计**（`PortholeScene.kt`）：
  - 新增 `pendingFirstUpdate`（第二阶段的队列）与 `stagedFirstUpdateIds`；
  - 阶段一：`ensureVisual` 后把记录放进第二阶段队列，**本帧不算建成**；
  - 阶段二：下一帧 `updateVisual`，`builtWindowCount++`，本帧到此为止；
  - `sync()` 见到 `stagedFirstUpdateIds` 里的窗**跳过刷新**（否则两段又被并回一帧）；
  - `pendingBuildCount()` 返回两队列之和（组合根用它判断"能不能开始后台重活"）。
- **为什么改**：单扇窗 3 s 里，建树 ~1 s / 灌窗面 ~2 s 是两笔独立开销，拆开后单帧峰值
  取两者较大值。
- **影响**：`window/render/PortholeScene.kt`、日志格式（`分帧建窗 阶段=… 本次=… 待建树=… 待灌窗面=…`）。
- **没覆盖的**：`updateVisual` 内部还有三次原生创建（窗面 / 边框 / 轮廓），本轮没再拆。

### 2.3 启动期单帧预算

- **原来的设计**：`skyLayers` / `starDustBake` 各自"每帧一份"，但它们之间、以及与建窗之间
  没有互斥；冷启动第 2–3 帧出现过 `systemCruise 1996 + starDustBake 1047 + portholeBuild 997`。
- **新的设计**：`PortholeEditorHost.advanceFlight` 开头记 `frameStartNanos`；
  ①`builtPortholes == 0` 才补天空层；②本帧已花 > `STARTUP_HEAVY_BUDGET_MS (1200 ms)` 时
  跳过 `skyLayers` / `starDustBake`。稳态下判断点的 elapsed 通常 < 30 ms，不会误跳。
- **为什么改**：单帧峰值要在 5 s 输入超时以内，"各自分帧"不等于"合起来不叠加"。
- **影响**：`tablet/PortholeEditorHost.kt`（新增常量 `NANOS_PER_MILLISECOND`、`STARTUP_HEAVY_BUDGET_MS`）。
- **没覆盖的**：`advanceSystemCruise` 的首次调用（~1–2 s，类加载 + JIT）没有让路机制，
  它属于飞行逻辑不能跳。

### 2.4 贴图未就绪时不显示 + 收起态预烘焙

- **原来的设计**：`panel.setVisible(panelsVisible)`、`hub.setVisible(...)`、`icon.setVisible(true)`
  —— 都假定"实体在 = 有内容"。
- **新的设计**：三处都加 `&& textureSize != null`。另加 `hudPrebakedWhileCollapsed`：
  收起态（且建窗队列为空）时把 4 面板 + 中央球的贴图先建好，只烘一轮。
- **为什么改**：贴图创建移到后台后出现了一个 1–5 s 的窗口期，此时面板是**黑板**
  （实测展开 2 s 内整块视野发黑）；而"晚一点出现"比"先画一块黑板"好。
  预烘焙把"晚一点"从展开时刻挪到冷启动空闲期。
- **影响**：`PortholeEditorHost.kt`（`applyHudPlacement` / `applyHudCursor` / `redrawHudIfDue` / `pumpHudUploads`）。
- **没覆盖的**：预烘焙用的是"展开前最后一次内容"，玩家展开后最多 250 ms 内会重画成最新内容。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/bugs/BUG-0049-anr-startup-porthole-world-creation.md` | 新增 §4.4（本轮二次拆分与帧探针对照）、§5 验证 2 行、§8 复现历史 #16、§9 三条新未决 |
| `docs/bugs/README.md` | BUG-0049 行：次数 15 → **16**、状态加"2026-11-10 二次拆分"、验证列补本轮读数 |
| `docs/knowledge-base/pico-emulator/05-observed-limits.md` | C50 补一条实测：后台贴图创建**抢 CPU**，与主线程建窗并行会把单扇窗从 0.7 s 拖到 3 s |
| `docs/knowledge-base/CHANGELOG.md` | 追加对应一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 冷启动 × 6（`OPEN_STAGE true`，窗口在前台） | 修复前首帧 **8039 ms**；修复后首帧 **1075 ms**、最坏一帧 **3071 ms**、之后 1030–1038 ms/帧；`am_anr` **0 次** | `模拟器已验证` |
| `ST/updateHud` 读数 | 4985 ms → **15–36 ms** | `模拟器已验证` |
| `分帧建窗 阶段=` 日志 | `建树 1031 ms` / `灌窗面 63–1033 ms`，每帧一块 | `模拟器已验证` |
| `HUD: 贴图已就绪` 日志 | hub 128×128 + 4 张 640×288 在**收起态**完成 | `模拟器已验证` |
| `.\gradlew.bat :app:testDebugUnitTest` | 1494 例全绿 | `模拟器已验证`（JVM） |
| 人眼：展开 HUD 后面板有内容、窗内画面正常 | `porthole side` 显示 6 扇窗 3 开 Portal / 3 玻璃；展开前后 A/B 差异集中在四块面板位置 | `模拟器已验证`（截图 + 分块差，**文字清晰度未逐字核**） |

## 5. 未决问题

1. **`FRAME:` 帧体与切片之和不符（差 ~2 s）**：第 3 帧帧体 2036 ms、切片和 41 ms。
   最可能是建实体时平台侧大量 `SpatialPack_SceneInspector` 日志（debug 包每条打 3–4 行）。
   要定位需在那几段补切片，或改用 release 包复测。
2. **`updateVisual` 内部三次原生创建**（窗面 / 边框 / 轮廓）没再拆；这是"单扇窗 1 s"的下限。
3. **HUD 注视命中恒为"无"**（把面板方位/仰角摆到头视方向也一样），与 ANR 无关，本轮未查；
   所有 HUD 截图都靠 `hud expand` 强制展开。
4. 真机（Space Pro）未测：模拟器的单帧数字不能当预算（`research-before-decide.mdc`）。

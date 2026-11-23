# 修改报告：领域读数结构化 + 中 / 英双语（遥测 / 降落 / 航线 / 星图 / 导航）

- 日期：2026-11-23
- 触发：执行缺口补全计划 §6 `P3-C8b`（缺口 #27 尾项）。上一轮 `P3-C8` 只把**静态界面文案**抽到资源，领域层拼好的读数与 HUD 面板仍为中文
- 影响面：需求 · 设计 · 代码（`readout`（新包）· `navigation` · `warp` · `landing` · `autopilot` · `starmap` · `tablet/navigation` · `tablet/flight` · `hud` · `res/values*`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计 | `FlightTelemetry` 存拼好的中文串（`locationChain.readout`、`warpStatusText`、`observingDistance` 等） | 遥测只存**语言无关的量**：`TargetDistance`、`WarpStatus`、`WarpTargetKind`、`ThrottleTier`、层级链原文；措辞由 `readout.ReadoutTexts` 渲染 | 读数要跟界面语言走，而领域快照不该有语言概念 |
| 2 | 设计 | `WarpTransit.statusText()` 直接拼中文一句话 | 新增 `warp.WarpStatus`（相位 + 目标名 + 剩余秒 + 三个门标志）；`statusText()` 保留为**固定中文**（日志 / 调试回执），界面走 `warpStatusLine(texts)` | 日志不能随玩家语言漂移，否则排查时 grep 不到 |
| 3 | 设计 | `RouteRunInfo.lastSkipText` / `abortText` 是拼好的中文（`"谷神星:扫描超时"` / `"起飞超时"`），行状态是 `"当前"` / `"已跳过"` | 改为结构化：`lastSkipBodyLabel` + `lastSkipReason`、`abortReason`、`stateOf(index): RouteRowState?`；文案走 `routeSkipReason` / `skipRecord` / `routeRowState` | 同一个原因原先在两处各拼一次，中英文必然各长一套判定 |
| 4 | 设计 | `StarMapTargetReading.detailText` / `StarMapNavRow.detailText` 存 `"1.2 亿 ly · 约 2 min 10 s"` | 只存 `distanceLightYears` + `etaSeconds`（+ `kind` / `tier`），`detailText(texts)` 现场渲染 | 数值 + 规则不该被中文量级词烘进数据 |
| 5 | 设计 | `NavigationBodyRow` 存 `kindLabel: String` + `detailText: String` | 存 `kind: WarpTargetKind` + `distance: TargetDistance`，界面渲染 | 距离四形态（观测 / 轨道 / 绕母行星 / 光年）在数据层就必须分开 |
| 6 | 设计 | 无统一文案表 | 新增纯 Kotlin 包 `readout`：`ReadoutTexts`（中英相邻写）、`TargetDistance`、`LandingReadouts`、`WarpStatusTexts` | 判据：删掉这个包，领域包仍能编译（只丢文案） |
| 7 | 交互 | 平板英文界面里，导航 / 驾驶台 / 星图的读数仍是中文 | 读数随界面语言即时切换，**日志与调试回执固定中文** | 上一轮设置的界面承诺边界现在兑现 |
| 8 | 界面 | 星图查询状态行是写死的中文 | 5 条资源键（`starmap_status_*`）+ `values-en` 译文 | 状态行属于界面文案，不是领域读数 |
| 9 | 界面 | 设置页脚注写「领域读数与 HUD 仍为中文」 | 改成「平板界面与飞行 / 航线 / 星图读数即时刷新；舱内 HUD 面板仍为中文」 | 承诺必须与实测一致 |
| 10 | 设计 | HUD 四面板的读数与标签全部中文 | **本轮不改**（`HudSnapshot.of` 已有 `texts` 参数、默认中文）；记 `P3-C8c` | 见 §2.4：像素级排版与两字标签是另一件事 |

## 2. 每条变更的展开

### 2.1 为什么先结构化、再本地化

读数的"哪一句该出现、按什么优先"是**判定**，与语言无关；中文 / 英文只是同一份判定的两种措辞。
旧实现把两者写在一起，直接后果是：

- 英文界面无法复用判定 —— 要么在中文串上做字符串替换（脆且必然漏），要么在 UI 里再写一遍
  `when`（两份判定会慢慢长歪，最后"哪一句该出现"都说不清）；
- JVM 单测只能断言中文串，改一个词就动一大片断言。

所以本轮只做一件事：**把"是什么"与"怎么说"分开**。
判定留在领域层（`LandingReadout` / `WarpStatus` / `RouteRunInfo` / `TargetDistance`），
措辞集中在 `readout.ReadoutTexts`，同一个读数的中文与英文**紧挨着写**：

```kotlin
fun throttle(percent: Int): String = "${pick("油门", "Throttle")} $percent%"
fun motion(isStationary: Boolean): String =
    if (isStationary) pick("已悬停", "Hovering") else pick("航行中", "In flight")
```

这样加第三种语言只有一个文件要动；校中文时不用切到另一个 `object` 对照。

### 2.2 中文必须逐字不变（这是本轮的硬约束）

读数串同时被三类消费者使用：玩家界面、日志 / 调试回执、既有 JVM 断言。
所以中文那一份**逐字复刻旧实现**，不是"顺便把措辞改好一点"：

| 读数 | 中文（不变） | 英文（新增） |
| --- | --- | --- |
| 航程 | `航程 1.2 万 km`（量级词千 / 万 / 亿） | `Dist 12.4 Mm`（SI 前缀 km / Mm / Gm / ly / kly / Mly / Gly） |
| 油门 | `油门 45%` | `Throttle 45%` |
| 运动 | `已悬停` / `航行中` | `Hovering` / `In flight` |
| 目标距离（观测） | `观测 0.12 AU` | `Observed 0.12 AU` |
| 目标距离（轨道） | `轨道 0.42 AU` | `Orbit 0.42 AU` |
| 目标距离（卫星） | `绕母行星 384 千 km` | `Moon orbit 384,000 km` |
| 跳过一次 | `谷神星:扫描超时` | `Ceres:scan timed out` |
| 航线读数 | `未运行 · 草稿 1 个航点（不会自动起飞，点「开始航线」才出发）` | `Idle · draft 1 waypoint(s) (nothing starts until you tap Start route)` |

英文航程为什么换成 SI 前缀：中文量级词（万 / 亿）在英文里没有对应短词，
`12.34 thousand km` 会把驾驶台一行撑开且读起来别扭；`Mm` / `Mly` 是天文界通行写法，零歧义。

**英文里不允许出现汉字**已经落成断言（`ReadoutTextsTest` / `FlightReadoutsTest`：
逐条渲染后检查没有 CJK 统一表意文字）。这条断言只覆盖**界面文案**；
天体显示名（`星系群 PGC 41220` 这类星表数据）不翻译，属另一件待办（§5）。

### 2.3 日志为什么固定中文

`WarpTransit.statusText()` 仍是中文一句话，但改成
`ReadoutTexts.Chinese.warpStatus(status())` —— 判定只有一份，日志取中文那一份。

如果日志跟着界面语言走，排查时会出现两种情况：玩家说"我切了 English"，
而日志里变成 `Aligning to …`；或者同一个会话前后两次日志措辞不同，grep 只能靠猜。
**玩家看到的**与**日志里记的**共用同一份判定、不同措辞，这是这一层唯一的正确形态。

### 2.4 HUD 为什么本轮不改（`P3-C8c`）

`HudSnapshot.of(telemetry, extras, texts)` 已经有 `texts` 参数，但默认中文且生产点
（`PortholeEditorHost` 的 `hudDeckContents(HudSnapshot.of(telemetry, hudExtrasOf(...)))`）
没有传英文。看似只差一行，实际卡在排版与标签：

1. **四面板是像素级固定排版**：`HudPanelRasterizer` 在固定位图上按
   `TITLE_BASELINE_PX` / `CONTENT_LEFT_PX` / `VALUE_TEXT_PX` 画字，
   行宽与标签列宽是量出来的。英文普遍比中文长（`Hovering` vs `已悬停`），
   直接换语言会溢出或压到右侧读数。
2. **面板标题 / 行标签是两字设计**（`目标` / `飞行` / `天体` / `辅助`、`航线` / `跳过` / `方向`），
   英文要选缩写（`TGT` / `FLT` / `OBJ` / `AUX`）还是短词（`Target` / `Flight`），
   这是**视觉设计决定**，不是翻译决定；按 `research-before-decide.mdc`，需先定口径再动手。
3. **HUD 还有几处硬编码中文**在 `HudDeckContent` / `HudPanelRasterizer`（`结束` / `航线提前结束` / `方位`），
   本轮只把其中已经走 `ReadoutTexts` 的跳过原因统一到 `skipRecord`，其余原样保留。

因此 `P3-C8b` 按「领域读数已完成、HUD 面板另立 `P3-C8c`」收口，
而不是把 HUD 的半成品一起塞进来。

### 2.5 星图查询状态行为什么走资源、不走 `ReadoutTexts`

状态行（`星系群表载入中…` / `查询「x」命中 N 条`）是**界面状态**，不是领域读数：
它由 Composable 的局部状态（表就绪 / 查询串 / 命中数）决定，没有领域对象承载。
所以按上一轮的既有做法用 `tabletString(R.string.starmap_status_*)`，与静态文案同一条通道。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/plans/2026-11-22-gap-closure-plan.md` | `P3-C8b` 行：改为「领域读数已完成 / HUD 记 `P3-C8c`」，补实测与 JVM 结论；W3 汇总行与 #27 行同步 |
| `docs/requirements/index.md` | 第 § 表追加「领域读数结构化 + 双语」一行；W3 状态行更新 |
| `docs/review/module-gap-audit-2026-11-22.md` | Gap #27 与「本地化」小节的收口范围改为「领域读数已双语，HUD 余 `P3-C8c`」 |
| `docs/handover/handoff-2026-11-23.md` | 新增 §22：本轮的改动、验证、未完成项 |
| `docs/index/files.md` / `docs/index/modules.md` | 新增 `readout` 包（4 个文件 + 模块行）、`LocalReadoutTexts`、`FlightTelemetryReadouts`、`WarpStatus`、2 个测试文件 |
| `res/values/strings.xml` / `values-en/strings.xml` | `starmap_status_*` 5 条；`settings_language_note` 改成与新边界一致 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器 logcat（`NAV-UI`，`locale en`） | `NAV-UI: 读数语言=ENGLISH 锁定=Locked 星系群 PGC 1014 · cluster 本系首行=star Observed 0.72 AU 航线=Idle · draft 1 waypoint(s) (nothing starts until you tap Start route) 星图首行=-` | `模拟器已验证` |
| 模拟器 logcat（`NAV-UI`，`locale zh`） | 同一行立刻变回中文（`锁定=已锁定 星系群 PGC 1014 · 星系团`、`本系首行=恒星 观测 0.72 AU`、航线读数中文） | `模拟器已验证` |
| JVM 全量 | `.\gradlew.bat :app:testDebugUnitTest` ⇒ **3313 例 / 0 失败 / 1 skipped**（349 个测试类文件） | `JVM 已验证` |
| 中文不变 | 既有断言（`RoutePanelTextTest` / `HudRouteReadoutTest` / `NavigationListTest` / `StarMapTargetReadoutsTest`）逐字通过 | `JVM 已验证` |
| 英文无汉字 | 新增断言逐条渲染后检查无 CJK（星表天体名除外） | `JVM 已验证` |
| 英文文案的像素 / 换行 | 平板面板宽度固定，英文更长；空间层截图冻结（KB C20 / C62），无判据 | `未验证` |
| HUD 面板 | 本轮未改 | — |
| 真机 | 全部 | `未验证` |

## 5. 未决问题与「没覆盖的」

1. ~~**HUD 面板（`P3-C8c`）**~~ → **同日已由 `P3-C8c` 完成**（`updateHud` 传 `texts`、行星行缓存键补语言、四面板标签改缩写），见 [`2026-11-23-hud-deck-localization.md`](2026-11-23-hud-deck-localization.md)。
2. ~~**天体显示名不翻译**~~ → **同日由 `P3-C8d` 完成**：`ReadoutTexts.displayName` 在渲染层映射，数据名 / id 不变，见 [`2026-11-23-proper-name-localization.md`](2026-11-23-proper-name-localization.md)。仍未做的只剩星图 3D 沙盘面板与搜索英文前缀输入。
3. **英文长度未做像素判读**：`settings_language_note` 与若干读数变长后是否截断 / 溢出，
   只能等截图通道恢复或真机复核。
4. **`skyFollow.statusText()` / `GalacticOdometry.statusText()`** 仍为中文，但它们只出现在
   调试日志与 `SKY-FOLLOW` 回执里，不属于玩家界面读数，故本轮不动。

本轮刻意没有做的：把 `readout` 做成接口、为第三种语言预留结构、给 HUD 先搭骨架。
判据是 `modular-decoupling.mdc` —— 只为已经出现的第二个实现抽接口；现在只有中 / 英两份。

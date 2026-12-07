# 修改报告：中央仪表台屏的「起飞 / 降落」按钮 + 引导慢闪 + 状态行补齐

- 日期：2026-12-05
- 触发：开发人员提出（截图 `image-65656003` + 文字需求）
- 影响面：需求 · 设计 · 代码（`cockpit` / `settings` / `tablet` / `tablet.settings`）

用户原话（分三段，全部保留）：

> 中央仪表盘增加一个功能，飞船位于天体世界时，仪表盘显示屏的"自动驾驶"标签页下方增加
> "起飞/降落"按钮；并且如果飞船满足降落或者起飞要求时，但是仪表盘显示屏打开的页面不是
> "自动驾驶"页，则"自动驾驶"页的标签背景色慢闪（背景渐变成浅绿色，在渐变回去），
> 切换到"自动驾驶"标签页时，页面标签恢复正常显示，右下角根据飞船当前的状态显示"起飞"或者"降落"按钮；

> 平板设置中增加一个勾选选项"开启操作引导"，默认勾选，如果取消勾选则上述慢闪机制取消，
> 仅仅是符合条件时，起飞/降落按钮变成绿色，不符合条件则按钮置灰。注意，起飞/降落按钮不会
> 同时出现……飞船不在天体世界时，不显示"起飞/降落"按钮。进一步理解：降落按钮有无效置灰和
> 有效绿色状态，起飞按钮起飞之前都是绿色可用，起飞流程过程中置灰防止重复点击，
> 起飞流程完成后切换到"降落"按钮；

> 另外，如图所示左下角的"手动驾驶中..."的飞船当前状态显示文本被截断，需要调整布局，让文本
> 显示完整。并且增加"自动降落中.../已降落/自动起飞中..."等飞船状态与上述起飞状态匹配，
> 注意，这里没有"已起飞"这个状态，因为被"自动驾驶中.../手动驾驶中..."两个状态填补顶替了；

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求新增 | 自动驾驶页只有航线列表 + 开始 / 停止 | 右下角新增**互斥**的「降落 / 起飞」按钮（天体世界里才出现） | 用户原话第 1 段 |
| 2 | 需求新增 | 无引导提示 | 条件满足且不在该页时，「自动驾驶」**标签底色**慢闪；在该页时改为**按钮**慢闪 | 用户原话第 1 段 |
| 3 | 需求新增 | 无此设置 | 平板 → 设置 → 显示与文字 →「开启操作引导」（默认开），只关慢闪 | 用户原话第 2 段 |
| 4 | 需求新增 | 屏底状态只有 手动 / 自动 两态 | 增加 `自动降落中…` / `已降落` / `自动起飞中…`，**不加**「已起飞」 | 用户原话第 3 段 |
| 5 | 版式修正 | 状态行写在 v = 0.965（越过内容区 0.96）⇒ 下半截被面板裁掉 | 按钮行 0.79–0.895、状态行 0.905–0.96 | 用户截图与第 3 段 |
| 6 | 设计口径 | 信息页的驾驶模式文案来自 HUD 的两态 `HudDrivingMode` | 两页共用 `ConsoleDriveStatus`（同一份判定） | 自查：两页写两个值会自相矛盾 |
| 7 | 体验修正（用户选定） | 起飞一完成（100 m、`READY`）「降落」立刻变绿并慢闪 | 起飞完成后 **6 s 静默期**：绿色可点但不闪，之后按普通规则 | 用户 2026-12-05 选择「加 6 s 静默期」 |

## 2. 每条变更的展开

### 2.1 起降按钮：判据收成一个纯函数

- **原来的设计**：`ConsoleScreenLayout` 里 `START_BUTTON_RECT` / `STOP_BUTTON_RECT` 两个按钮，
  命中语义 `Hit.StartAutopilot` / `Hit.StopAutopilot`；屏上没有起降入口（起降只在平板驾驶页）。
  设计文档 [`design/cockpit-console-screen.md`](../design/cockpit-console-screen.md) §4 只写了这两个按钮。
- **新的设计**：新增 `SURFACE_BUTTON_RECT = (0.63, 0.79)–(0.93, 0.895)` 与命中语义
  `Hit.SurfaceAction(action)`；**可点性 / 出现 / 是否慢闪**全部由纯函数
  `consoleSurfaceButtonOf(inCelestialWorld, docked, takingOff, canLand, guideEnabled)` 给出，
  返回 `null` 表示"不画"。

  | 前提 | 按钮 | 可点 |
  | --- | --- | --- |
  | 不在天体世界（或该类天体被 `LandingPermission` 拒绝） | 不画 | — |
  | 在天体世界、未满足降落条件 | 降落 | 灰 |
  | 在天体世界、`LandingSite` 判定 `READY` | 降落 | 绿 |
  | 自动降落流程中 | 降落 | 灰 |
  | 已停靠 5 m | 起飞 | 绿 |
  | 起飞爬升中 | 起飞 | 灰（防重复点击） |
  | 起飞完成（回 `IDLE`、100 m） | 降落 | 看当时判定 |

- **为什么改**：用户要求屏上直接能起降（不必再切平板），且"两种按钮互斥"。
- **影响**：`ConsoleScreenPage` 多一个可选字段 `surfaceButton`；`ConsoleScreenLayout.hitTest`
  多一条分支；`PortholeEditorHost.applyConsoleScreenHit` 多一个分支（转发到**既有**的
  `requestLanding()` / `requestTakeoff()`，不新增第二套起降逻辑）。
- **没覆盖的**：真机扳机在这块面板上的端到端点击（模拟器只验证了同源的 `cockpit screen tap`，
  与 2026-12-04 同一缺口）。

### 2.1b 起飞完成后的 6 s 静默期（用户当轮选定）

- **原来的设计**（本轮第一版）：条件一满足就闪，因此起飞剖面刚结束、判定变 `READY` 的那一帧，
  「降落」按钮立刻开始呼吸。
- **新的设计**：`TAKEOFF_GUIDE_QUIET_MS = 6000`；起飞完成时刻起 6 s 内
  `guide = false`（不闪），但 `enabled` 与绿色不变。时刻取 `SurfacePhase.TAKEOFF` 的**下降沿**，
  由 `PortholeEditorHost` 每帧记录；判定收在纯函数 `takeoffGuideQuiet(elapsedMs)`。
- **为什么改**：用户原话选择"加 6 s 静默期（仍绿色可点、只是先不闪）" ——
  否则观感是"刚起飞就催你降落"。
- **影响**：`consoleSurfaceButtonOf` 多一个默认 `takeoffQuiet = false` 参数；
  `cockpit screen status` 多一项 `起飞静默=是/否`。
- **没覆盖的**：6 s 这个值没有实测观感支撑（起飞剖面约 4 s + 1–2 s 确认，是推算）。

### 2.2 「在天体世界」的判据为什么不是「高度 ≤ 200 m」

- **候选判据** ①：`landingReading.verdict != TOO_HIGH`（高度门槛）。
- **候选判据 ②**：`landingBodyLabel != null`（本帧存在降落候选天体）。
- **采用** ② **且** `LandingPermission.allows(类别)`。理由：主分支只开放类地行星，
  气巨 / 恒星可以被"评估出 `READY`"（平坦伪场）却会被 `requestLanding` 以
  `BODY_NOT_PERMITTED` 拒绝 —— 用高度判会得到一个**永远点不动的绿按钮**（`first-principles` 原则 1：
  不许把不可用的能力画成可用）。
- **"满足降落要求"** 用的是 `LandingSite.Reading.canLand`（`verdict == READY`），
  与平板驾驶页 `LandingReadout.canRequest` 同一条 —— 既含 ≤ 200 m 高度，也含倾角 / 平整度。

### 2.3 慢闪：两处互补，只有一处会亮

- **原来的设计**：无。
- **新的设计**：
  - `ConsoleScreenPage.autopilotTabHint()` = `tab != AUTOPILOT && surfaceButton.guide`
    ⇒ **标签底色**慢闪（浅绿 `#2F7A57` ↔ 常态 `#111A26`）；
  - `ConsoleScreenPage.surfaceButtonHint()` = `surfaceButton.guide`
    ⇒ **按钮底色**慢闪（`#1F7A4C` ↔ `#3ED68E`）；
  - `guide` = `enabled && guideEnabled`（置灰的按钮不闪、条件不满足时不闪）。
  - 周期：`GUIDE_PULSE_HALF_MS = 900` ⇒ 一次完整呼吸 **1.8 s**（三角波，线性缓动）。
    1 s 以内会读成"警告灯"，3 s 以上在一个起降流程里可能只闪一次。
  - 实现：`GuidePulseBox` 内用 `animate` 手动往返（与平板 `StickPad` / `AxisSlider` 同一套
    已验证的动画 API），只有它自己重组，不把整页表情重画。
- **为什么改**：提醒"现在可以降落 / 起飞"，但玩家已经在该页时不该再闪标签（目的已达到）。
- **影响**：`ConsoleScreenPanel.TabBar` / `AutopilotContent`。
- **没覆盖的**：慢闪的实际观感（帧率、亮度是否刺眼）未人眼确认。

### 2.4 「开启操作引导」：只关视觉，不关判定

- **原来的设计**：无此设置。
- **新的设计**：`settings/OperationGuideSettings`（`SharedPreferences` 键
  `ui.operation_guide_enabled`，默认 `true`，与 `WorldHorizonRingSettings` 同一形态）；
  组合根在组屏内容时读它，只影响 `guide` 一个布尔。
- **为什么改**：用户要求可关；同时必须明确"关了也照样能起降、按钮照样变绿"，
  否则设置项会变成绕过飞控的后门（与「天体视界圈只关画线」同一条纪律）。
- **影响**：`PortholeEditorHost.operationGuideSettings`、`TabletShell` 传参、
  `SettingsAppScreen` 新增一行 + 一句说明、中英文案各两条。
- **没覆盖的**：真机上开关切换后`面板是否立刻重绘`（模拟器未验，但页面每帧重组的路径与其它设置相同）。

### 2.5 屏底状态行：版式 + 三态

- **原来的设计**：`STATUS_V0 = 0.965`，文案 `if (running) "自动驾驶中…" else "手动驾驶中…"`。
  `0.965 > CONTENT_RECT.v1 = 0.96` ⇒ 平台面板把下半截裁掉（用户截图里那行字只剩上半）。
- **新的设计**：
  - 按钮行整体上移到 `0.79 … 0.895`（面板高 319 mm ⇒ 33 mm 高，与旧按钮同量级）；
  - 状态行 `0.905 … 0.96`（17.5 mm，一行 11 mm 的字放得下）；
  - 回执行从 `maxLines = 2` 收成 1 行（第二条本来就会和按钮行重叠）；
  - 状态改由纯函数 `consoleDriveStatusOf(autopilotRunning, approaching, docked, takingOff)`
    给出，优先级：起飞 > 自动降落 > 已降落 > 自动驾驶 > 手动；
  - **没有「已起飞」**（需求原文）：起飞一结束就回 `IDLE`，由第 4 / 5 条填。
- **为什么改**：用户报截断 + 要求补齐起降相关状态。
- **影响**：`ConsoleScreenLayout`（三个按钮矩形 / `STATUS_V0`）、`ConsoleScreenPanel` 版式常量、
  `ConsoleInfoPage` 从 `drivingModeLabel + autopilot` 改为 `driveStatus`（信息页与自动驾驶页从此
  只有一份状态判定）。
- **没覆盖的**：`0.905` 这一行在真机的实际可读性（字号 11 mm、屏距 0.5 m，估算约 1.3° 视高）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`design/cockpit-console-screen.md`](../design/cockpit-console-screen.md) | §2 标签表补起降按钮与状态行；新增 §4.1（按钮矩阵 / 慢闪 / 总开关）与 §4.2（版式与状态优先级）；§6 命中语义补 `Hit.SurfaceAction`；§7 验证表补两行 |
| [`requirements/notes-2026-12-05.md`](../requirements/notes-2026-12-05.md) | 新增"第四轮会话"小节，逐条落用户原话与实现指向 |
| [`changes/README.md`](README.md) | 本报告加一行索引 |
| `res/values/strings.xml` / `values-en/strings.xml` | 新增 `settings_operation_guide` / `settings_operation_guide_note` |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:compileDebugKotlin` | BUILD SUCCESSFUL（仅有一处**既有**告警：`SettingsAppScreen` 的 `applied != null` 恒真） | `模拟器已验证` |
| `:app:testDebugUnitTest` | BUILD SUCCESSFUL，全量通过 | `模拟器已验证` |
| `ConsoleScreenLayoutTest` 新增 10 例 | 不在天体世界无按钮 / 降落随 `canLand` / 起飞互斥且爬升置灰、完成后回降落 / 引导开关只关闪 / 静默期 0–5999 ms 内不闪、6000 ms 起恢复（含时钟回拨）/ 静默期仍绿可点 / 标签闪只发生在"不在该页" / 驾驶状态取最具体的一态 / 置灰按钮不接命中 / 版式回归锁（三按钮不重叠、状态行在按钮行下方且在内容区内） | `模拟器已验证`（JVM） |
| 模拟器画面：起降按钮与慢闪 | **未取证**：要走到"100 m 以下满足降落"（实飞）或"已停靠"（完整降落流程）两种状态，且当前截图管道存在冻结问题（KB C93） | `未验证` |

## 5. 未决问题

- 慢闪的**周期与亮度**是否合适（1.8 s、`#3ED68E` 峰值）只有推算，没有人眼结论。
- 6 s 静默期是推算值（起飞剖面约 4 s + 1–2 s 确认），没有实测观感支撑；
  要调只改 `TAKEOFF_GUIDE_QUIET_MS` 一处。
- 「信息」页的驾驶状态行与「自动驾驶」页屏底状态行现在共用一份判定；HUD-3 那一行
  （`HudDrivingMode`，只有两态）**没有跟着改** —— 要不要一起补三态，属于另一条需求。

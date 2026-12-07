# BUG-0021：收起态图标上既看不到手柄光点、也打不开面板（手柄射线不参与命中，且没有光标实体）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-04 |
| 最后更新 | 2026-11-04 |
| 状态 | 已修复 · 待真机 |
| 复现次数 | 1 |
| 影响模块 | `hud`（`HudDeckInput` / `HudGaze` / `HudDeckRasterizer`）+ 组合根 `tablet/PortholeEditorHost` + 调试通道 |
| 回归锁 | `HudDeckInputTest.收起态手柄射线指着图标也算命中` · `注视与手柄共用同一个图标判定` · `光标贴在命中点上且角尺寸不随距离变` · `面板落点按归一化坐标换回世界点` · `DebugCommandParserTest.hud ray 注入一条手指射线且 off 能关掉` |
| 相关文档 | [`../changes/2026-11-04-hud-pointer-cursor-and-icon-click.md`](../changes/2026-11-04-hud-pointer-cursor-and-icon-click.md) · [`../design/navigation-hud.md`](../design/navigation-hud.md) §5 |

## 1. 现象

> **用户原话**（2026-11-04）："当前手柄的指向光点似乎无法出现在虚拟面板收缩按钮(看起来像菜单按钮)上，
> 导致我无法正常打开虚拟面板系统"。

| 关键词 | 说明 |
| --- | --- |
| `指向光点` / `光点` / `准星` | 手柄射线落点上的那个小亮点（本记录之前**根本没有这个实体**） |
| `收缩按钮` / `菜单按钮` / `图标` | 收起态贴在中央球位置的那张 3° 图标（`HudDeckHit.Icon`） |
| `打不开面板` / `展开不了` | 收起态下扣扳机 / 指向图标都不出四块面板 |
| `收起态` | `hudPanelExpanded == false`，四块面板与球都隐藏，只剩图标 |

**可观察的行为**：

- 收起态抬起手柄，视野里**任何位置都没有光点** —— 不是"光点没对准图标"，而是**没有光点**；
- 即使把射线对准图标（模拟器用 `hud ray 0 -20` 注入），`hud status` 里 `命中` 恒为 `无`，
  面板也不会展开；
- 展开态（有面板时）同样看不到光点，只能靠面板高亮猜"指到哪了"。

**不成立的行为**（排除误解）：

- 不是图标没画出来：`图标=已挂`，且注视停 0.4 s 能展开（`HUD 面板展开（指向图标）`）；
- 不是手柄位姿拿不到：`指向=手柄`，`hud status` 里 `手柄射线注入` 分支也能正常写入；
- 不是容差太小：把注入射线的仰角从 −20° 改成 −17°、−18° 结果一样是 `命中=无`
  —— 因为**收起态压根没查过手柄射线**。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | PICO 模拟器（debug 包）；真机同现象（用户报的就是真机） |
| 前置 | Stage 已进入、HUD 已初始化、手柄射线有数据（`hud status` 的 `指向=手柄`） |
| 步骤 | 1. `hud collapse`（或等自动收起）<br>2. 抬起手柄指向图标<br>3. 观察视野里有无光点；`hud status` 看 `命中` |
| 触发概率 | 必现（100%）：收起态永远不会因为手柄命中而展开 |

## 3. 根因

**两条独立根因，各自单独成立**：

### 3.1 根因 A：收起态的命中链路里没有手柄射线

`tablet/PortholeEditorHost.advanceHudPointer()` 在收起态直接走：
`hudCollapsedIconGazeHit(hubPose, viewer)` —— 只吃**注视**（`viewer.eyeM + viewer.forward`）。
手柄射线 `hudControllerRay.currentRay()` 虽然在展开态用到了，收起态一次都没取。

配套地，`HudDeckHit` 里**没有 `Icon` 这一档**，收起态的点击判定用一个临时布尔
`pointingAtIcon: Boolean` 传进 `hudDeckClickAction(expanded, hit, pointingAtIcon)`。
于是"指没指着图标"有两份判断（几何命中 / 布尔），一份改了另一份不会跟着改 ——
这正是 BUG-0020 的同类错误：**同一个物理判定被两套参数描述**。

### 3.2 根因 B：整块 HUD 没有"指向光标"这个实体

工程里**不存在**任何绘制手柄落点的实体：`HudDeckRasterizer` 只画面板 / 图标 / 球的贴图，
组合根只挂 `hudPanels` / `hudHub` / `hudIcon`。手柄射线的命中结果只进日志，
玩家侧零反馈 —— 所以用户看到的是"光点无法出现"，而不是"光点位置偏了"。

**为什么以前没发现**：

- 注视链路在改造前验过（模拟器头姿稳定），手柄是后加的能力；
- 模拟器给右手柄的是一个**静态占位位姿**（KB C37，≈ +38° / −12°），
  它**天然指不到**图标（图标在 0° / −20°），于是"收起态打不开"被当成"模拟器手柄不支持"，
  掩盖了"收起态没查手柄"这个真缺陷；
- 没有光标实体，就没有任何"我在指哪"的可视证据可供截图 —— 缺陷现象只能靠人肉感知。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | `HudDeckHit` 增加 `Icon`；新增 `hudCollapsedIconHit(iconPose, pointer, toleranceDegrees)`（任意 `HudPointer` 都能判） | `hud/HudDeckInput.kt` |
| 2 | `hudCollapsedIconGazeHit` 改成把注视包成 `HudPointer` 后调上面那条 —— 注视与手柄**共用同一个图标判定** | `hud/HudGaze.kt` |
| 3 | `hudDeckClickAction(expanded, hit, lockTargetId)` 删掉 `pointingAtIcon` 布尔，改由 `hit == HudDeckHit.Icon` 决定 | `hud/HudDeckInput.kt` |
| 4 | 新增 `hudPanelPointM(pose, point, widthM, heightM)`：把面板归一化落点换回世界点（光标要贴在落点上） | `hud/HudDeckInput.kt` |
| 5 | 新增 `HudCursorPlacement` / `hudCursorPlacement(pointer, eyeM, anchorM)`：算光标姿态、物理尺寸、是否命中 | `hud/HudPointerCursor.kt`（新文件） |
| 6 | 新增 `renderPointerDot()`：64×64 加色混合的"内点 + 外环"贴图 | `hud/HudDeckRasterizer.kt` |
| 7 | `HudDeckSpec` 增加 `CURSOR_ANGULAR_DIAMETER_DEGREES = 0.7f` 与 `cursorSizeMeters(distanceM)`；`CURSOR_MISS_DISTANCE_M = DISTANCE_M`（1.15 m） | `hud/HudDeckSpec.kt` |
| 8 | 组合根：`hudCursor` 实体按需创建 / 上传 / 每帧摆位；新增 `advanceCollapsedHudPointer()`、`collapsedIconHit()`（`AUTO` 取注视 ∪ 手柄）、`applyHudCursor()`、`hudCursorAnchorM()` | `tablet/PortholeEditorHost.kt` |
| 9 | 调试通道：新增 `hud ray <方位> <仰角>` / `hud ray off`，可从眼睛注入一条任意方向的"手柄射线" | `debug/command/DebugCommand.kt` · `DebugCommandParser.kt` |
| 10 | `hud status` 增加 `光标=显示(0.95 m 命中)` / `(1.15 m 落空)`，并新增 `命中=收起图标` 一档 | `tablet/PortholeEditorHost.kt` |

**不变式**（可断言）：

> 1. 收起态"指着图标"只有一个判定：`hudCollapsedIconHit(iconPose, pointer)`；
>    注视与手柄都只是在构造 `pointer`，不得各自再写一份判据。
> 2. 只要本帧有手柄射线且 HUD 未隐藏，光标实体**必须可见**；
>    有命中时它的中心 == 命中点，没命中时 == 视线方向上 `CURSOR_MISS_DISTANCE_M` 处。
> 3. 光标的**角直径恒为 0.7°**：物理尺寸随距离线性变化（`cursorSizeMeters(distance)`）。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测 `收起态手柄射线指着图标也算命中` | 从眼睛朝图标的方向构造 `HudPointer` → `HudDeckHit.Icon` | `模拟器已验证`（JVM） |
| 单测 `注视与手柄共用同一个图标判定` | 同一条方向，包成注视与包成手柄结果一致 | `模拟器已验证`（JVM） |
| 单测 `光标贴在命中点上且角尺寸不随距离变` | 0.95 m 与 3 m 的角直径都等于 0.7° | `模拟器已验证`（JVM） |
| 单测 `面板落点按归一化坐标换回世界点` | `(0.5,0.5)` 换回面板中心 | `模拟器已验证`（JVM） |
| 单测 `hud ray 注入一条手指射线且 off 能关掉` | 解析 + 非法参数拒绝 | `模拟器已验证`（JVM） |
| 模拟器：默认占位手柄射线 | `光标=显示(1.13 m 落空) 命中=无` —— 光点存在、停在兜底深度 | `模拟器已验证` |
| 模拟器：`hud ray 0 -20`（对准图标） | `光标=显示(0.95 m 命中) 命中=收起图标` —— 光点贴在图标上 | `模拟器已验证` |
| 模拟器：注入后停 0.4 s | 日志 `HUD 面板展开（指向图标）`，`面板=展开` | `模拟器已验证` |
| 模拟器：展开态指向面板 | `光标=显示(1.15 m 命中) 命中=左上·导航 落点=0.50,0.50` | `模拟器已验证` |

**未验证的部分**：

- **真机扣扳机展开**：模拟器不产生真实扳机事件，`手柄点击图标` / `手柄点击（收起态任意位置）`
  两条分支只有代码路径、没有端到端证据 → 待真机；
- **真机手在胸前的视差**：注入射线的原点是眼睛，真机的射线原点在手腕 / 肩。
  光标贴在命中点上与原点无关，但"手抬起多高才指得到图标"只能真机体验 → 待真机。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.hud.HudDeckInputTest" --tests "com.spacetraveler.debug.command.DebugCommandParserTest"
```

人工 / 日志判据（模拟器）：

1. 默认状态 → `hud status` 必须含 `光标=显示(1.13 m 落空)`（光点存在、不指图标）。
2. `hud ray 0 -20` 后立刻 `hud status` → `光标=显示(0.95 m 命中) 命中=收起图标`。
3. 停 0.5 s → `面板=展开`，日志含 `HUD 面板展开（指向图标）`。
4. `hud collapse` 后 `hud ray 0 -20` 再来一次，仍能展开（验证不是"只有第一次能用"）。

> 第 2 条必须在**同一条命令的两帧内**读：展开停留只有 0.4 s，
> 分两次 `send-command.ps1` 会因 PowerShell 启动开销错过窗口（本记录踩过）。

## 7. 踩坑教训

1. **"没有现象"和"现象不对"是两类缺陷**：玩家说"光点不出现"时，先确认实体是否存在，
   再谈位置与命中。本次两条根因里，没有实体那条更致命，却最容易被当成"命中没算对"去查。
2. **一个判定只能有一份代码**：`pointingAtIcon: Boolean` 这种从命中结果里"再抽一次"的布尔，
   等于把同一条判定写两遍。扩展 `HudDeckHit` 用类型表达，比加布尔参数安全。
3. **新增输入源必须同时加"可观测性"**：手柄射线的输入端（模拟器静态位姿）会骗人，
   所以要有 `hud ray` 注入 + `光标=` 读数。没有这两样，模拟器上根本验不了手柄链路。
4. **调试读数要能回答"贴在哪"**：只写 `光标=显示` 时，贴图标（0.95 m）与落空（1.15 m）看起来一样；
   带上距离与命中标志，才能一条 `hud status` 定案。

**如果只能留一句**：新增一种输入，就要同时给它一个"玩家看得见"的反馈和一个"开发者读得出"的读数。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-04 | 真机（用户报告）+ 模拟器复现 | 收起态抬起手柄指向图标 | —（首次） | — |

## 9. 未决 / 边界

- **扳机点击的端到端**（真机）：模拟器无扳机，测试只覆盖 `hudDeckClickAction` 的纯函数分支；
- **光标贴图的对比度**（真机人眼）：0.7° 加色点压在 3° 图标中心上，是否够醒目需真机确认；
  若不够，调 `CURSOR_ANGULAR_DIAMETER_DEGREES` 与 `renderPointerDot` 的外环亮度，不改命中判定；
- **手在胸前的视差**：真机射线原点不是眼睛，"指着图标"的实际手感待真机评估。

## 10. 机制变更（2026-12-03，四屏重做）

"收起态图标"与它的命中类型 `HudDeckHit.Icon` 已**删除**（中央球不再兼任图标）。
展开入口改为**面板原位置的标称矩形**（`nominalHudPanels`），所以本记录的核心教训
——"输入源要同时有玩家可见反馈 + 开发者可读读数"——仍然成立，且手柄射线 / 光标链路不变。
判据改为 `HudDeckInputTest` 的每槽位展开用例 + `hud status` 的 `hud-N=` 相位。
见 `docs/changes/2026-12-03-hud-four-screens-pages-and-auto-orient.md`。

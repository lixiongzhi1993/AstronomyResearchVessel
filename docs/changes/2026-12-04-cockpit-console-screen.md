# 修改报告：中央仪表台中间屏 + 导航球双角色目标 + HUD-3 驾驶模式

- 日期：2026-12-04
- 触发：用户需求（原话见 §2.1）
- 影响面：需求 · 设计 · 代码（`cockpit` / `navsphere` / `hud` / `flight` / `tablet`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 新增功能面 | 中央仪表台中间屏只是一块不显示的玻璃 | 附着一块 512×384 标签页屏：信息 / 定位 / 自动驾驶 | 用户 2026-12-04 |
| 2 | 新增交互 | 舱内面板只能看（HUD 靠射线点选，仪表台屏无交互） | 手柄射线点屏幕：切标签 / 点星球 / 开始停止自动驾驶 | 用户 2026-12-04 |
| 3 | 导航球配色 | 锁定目标 = 黄圈 + 橙红填充 + 黄箭头 | 常驻锁定 = **绿圈 + 绿填充 + 绿箭头**；旧配色改为**临时目标**（黄圈 + 橙红 + 黄箭头，箭头恒 ×0.6） | 用户补充需求 1 |
| 4 | 多目标 | 导航球一次只有常驻锁定一个标记 | 常驻 + 最多一个临时目标；机制相同、仅角色配色与箭头尺寸不同 | 用户补充需求 1 / 2 |
| 5 | HUD-3 新行 | 第七行是空白 | 第七行显示驾驶模式（自动驾驶绿 / 手动默认黄） | 用户补充需求 2 |
| 6 | HUD-3 行为 | 只有玩家看它才展开 | 驾驶模式切换时自动展开一次，之后按既有 5 s 视线离开机制收起 | 用户补充需求 2 |
| 7 | 自动驾驶退出 | 只有玩家点「停止」或调试指令才停 | 玩家操作飞船（轮盘 / 推力杆 / 滚转 / 全停）即自动退出 | 用户 2026-12-04 |

## 2. 展开

### 2.1 中间附着屏

- **原来的设计**：`cockpit-systems.md` 只把中间屏当作仪表台外观的一部分；没有任何内容渲染或点击路径。
- **新的设计**：见 [`design/cockpit-console-screen.md`](../design/cockpit-console-screen.md)。
  屏幕几何从 `console.glb` 实测（中心 / 三轴 / 可视面），挂成仪表台根的子实体；
  内容按不可变数据类比较，变了才后台光栅化。
- **为什么改**：用户原话要求"在中央仪表台的中间显示屏上附着一个显示屏，显示屏上是顶部标签页形式"，
  并逐页给出内容（信息 / 定位 / 自动驾驶）。
- **影响**：新增 `cockpit/ConsoleScreenPage.kt`、`ConsoleScreenLayout.kt`、
  `ConsoleScreenRasterizer.kt`、`cockpit/adapter/CockpitConsoleScreenRig.kt`；
  `CockpitAssemblyRig` 建件时附带建屏；`PortholeEditorHost.advanceCockpit` 每帧组页并处理点击。

### 2.2 临时目标

- **原来的设计**：`NavTargetMarking` 注释写明"本阶段只有一个'当前锁定目标'，
  `stronglyLocked = true`；多目标阶段必须改成每个目标由会话给出自己的标记"。
- **新的设计**：新增 `NavTargetRole`（`PERMANENT` / `TEMPORARY`）。角色只影响
  **显示**（配色 + 箭头尺寸），不影响锁定机制；临时目标不写 `FlightSession`，
  所以锁定读数与 HUD-3 仍只指向常驻目标。刷新签名把 `role` 与 `sizeScale`
  都算进去，换角色会重烘网格而不是被缓存拦住。
- **为什么改**：用户补充需求 1 要求"旧有的黄色线圈 + 橙红色填充 + 黄色箭头，改为给临时目标使用"。
- **影响**：`NavTargetMarking.kt`、`NavSphereTargetGeometry.kt`、`RibbonRefreshPolicy.kt`、
  `NavSphereRig.kt`、`PortholeEditorHost.updateNavSphere`；单测更新。

### 2.3 驾驶模式与自动展开

- **原来的设计**：HUD-3 没有驾驶模式行；HUD 展开只由视线触发。
- **新的设计**：`HudFlightPage.drivingMode`（`MANUAL` / `AUTOPILOT`）。模式变化时
  `hudRuntime.expand(HUD_3, now)` 一次，之后沿用既有 5 s 收起，不新增计时器。
- **为什么改**：用户补充需求 2 的原话。
- **影响**：`HudDeckPage.kt`、`HudDeckContent.kt`、`HudDeckRasterizer.kt`、`PortholeEditorHost`。

### 2.4 手动接管退出自动驾驶

- **原来的设计**：`RouteDirector` 只在收到停止指令 / 航点失败时结束。
- **新的设计**：`FlightControl.noteManualInput()` 只由**玩家输入路径**调用
  （平板轮盘 / 推力杆 / 滚转 / 全停）；`advanceRoute` 比较计数器，变化即在跑航线则
  `stopRouteFromDraft()`。自动驾驶自己发的轴 / 杆位不计入。
- **为什么改**：用户原话"自动驾驶期间，如果玩家手动操作飞船，则会自动退出自动驾驶状态"。
- **影响**：`FlightControl.kt`、`FlightSession.kt`、`tablet/flight/FlightAppScreen.kt`、`PortholeEditorHost.advanceRoute`。

### 2.5 屏幕形状改为梯形 + 挂法回退 + 显隐单一所有者（同日第二轮）

- **原来的设计**（本报告 §2.1 与 `design/cockpit-console-screen.md` 10:30 版）：
  屏是 **0.435 × 0.325 m 的矩形**，中心 `(-0.0046, 0.399, -0.0123)`。
- **现在的设计**：
  1. 屏改成**上宽下窄的等腰梯形**：上底 0.398 / 下底 0.347 / 高 0.297 m（模型局部），
     中心 `(0.06426, 0.00103, 0.00061)`；三轴不变。网格走
     `HudMeshFactory.consoleScreenTrapezoidMesh(0.872)`，命中按每个 `v` 自己的半宽算。
  2. 挂法**回退**成"`consoleRoot` 的子实体 + 局部坐标直接写 `applyPose`"。
     中间试过"顶层实体 + 每帧读父四元数写世界位姿"，屏整体上浮约 0.35 m（悬空）。
  3. 显隐改成"自己的开关 × 父级结论"，实体 `isVisible` 只有一个写者（BUG-0266）。
  4. 新增三条调试指令：`cockpit screen visible <on|off>` / `frame <on|off>` / `shift <右> <上> <法线>`。
- **为什么改**：
  - 用户 2026-12-04 原话："这个中央仪表台上的显示屏区域是一个上宽下窄的等腰梯形区域……
    如果可以的话，建议屏幕形状能适应此梯形显示屏"；另一条："显示屏应该落在绿色方框区域，
    而不是悬浮的 hud 显示屏。应该是和平板电脑类似的附着在模型上的显示屏"。
  - 第二条要的是**贴合**而不是"看起来差不多"：只有子实体 + 同一套局部坐标能做到，
    世界位姿二次换算每次都差几毫米到几十厘米。
- **影响**：`cockpit/ConsoleScreenLayout.kt`（常量与命中）· `hud/adapter/HudMeshFactory.kt`
  （梯形网格）· `cockpit/adapter/CockpitConsoleScreenRig.kt` ·
  `cockpit/adapter/CockpitOcclusionRig.kt` · `cockpit/adapter/CockpitAssemblyRig.kt` ·
  `debug/command/*`（三条指令 + 帮助文本）。
- **没覆盖的**：导航球临时目标配色的**实拍**取景（需要把视线转到 φ=3°/θ=117.7° 那个方位，
  模拟器没有相机位姿 API）；屏幕压在玻璃高光上时的文字对比度取舍。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/cockpit-console-screen.md` | 新增：几何 / 三页 / 临时目标 / 自动驾驶 / 命中 / 验证 |
| `docs/glossary.md` | 新增「临时目标」「中央仪表台中间屏」；更新目标光点 / 目标指向箭头的双角色配色 |
| `docs/changes/README.md` | 本报告一行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `ConsoleScreenLayoutTest` | 7 条通过 | `模拟器已验证`（JVM） |
| 导航球角色 / 刷新签名单测 | 通过 | `模拟器已验证`（JVM） |
| `:app:compileDebugKotlin` | 通过 | `模拟器已验证` |
| `:app:testDebugUnitTest` | 全绿（含 `cockpit screen shift` 拒收多余参数的那条） | `模拟器已验证` |
| 模拟器截图：品红外框对齐玻璃槽 | 四条边落在暗色玻璃槽内沿，屏面共面 | `模拟器已验证` |
| 模拟器 `cockpit screen tap`：三标签 / 星球 / 开始停止 | 命中与回执见 §2.5；自动驾驶 `运行=是 → 否` 往返正常 | `模拟器已验证` |
| 导航球黄点 / 黄箭头观感 | 未取景 | `未验证` |

## 5. 未决问题

- 加法混合材质下黑底文字的可读性需要在模拟器上截图确认（`未验证`）。
- 定位页只画行星；卫星 / 伴生天体是否也要可点，等用户确认。
- 临时目标与常驻目标**同名**时的序号与日志区分（目前临时 id 前缀 `temp:`，显示名相同）尚未在真机核对。

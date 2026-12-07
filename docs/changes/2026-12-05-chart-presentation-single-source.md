# 修改报告：星图呈现三处隐式契约合一（`ChartPresentation`）

- 日期：2026-12-05
- 触发：审查 `docs/review/code-review-2026-12-05.md` R11（自查发现）
- 影响面：设计（星图 / HUD-4 的显隐契约）· 代码（`starmap`、`hud`、`tablet`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计（契约形式） | "hud-4 已放出的星图 = 沉浸星图的 `visible` = 沙盘的 `playerVisible`"只写在三处注释里，靠人手对齐 | 三处由 `ChartPresentationPolicy.resolve(...)` 一次派生：`immersiveVisible` / `tabletopVisible` / `degraded`，`deployed` 是它们的结果 | R11 |
| 2 | 设计（失败语义） | 沉浸星图装配了但实体层建失败时，组合根就地判断 `rigReady` 并"撤回已放出"，行为无测试 | 同样判断改为纯函数；`degraded = true` 时**画不出来就不算已放出**，并给出 `fallbackMode = 桌面沙盘`（下一次进舱生效） | R11 / BUG-0264 形态 |
| 3 | 设计（初始集合来源） | `PortholeEditorHost` 就地手写三件物品的清单 | 抽成 `HudInitialDeployment.cabin()`，组合根从它派生；"谁建成谁写集合"（传送门仍由 `ensureCabinDoor` 写入） | R11 |
| 4 | 代码（装配时刻） | 两套星图的初始显隐靠字段默认值"刚好对上" HUD 初始集合 | 装配后重放一次 `applyChartPresentation()`，显隐由同一份结果写入 | R11 |

## 2. 展开

### 2.1 为什么必须合成一个值对象

修前这条契约是**三个独立的布尔**，分布在三个类型里：

| 状态 | 位置 | 修前的保证 |
| --- | --- | --- |
| HUD 说星图已放出 | `PortholeEditorHost.hudDeployedItems` | 初始集合里不写 `STAR_MAP` |
| 沉浸星图在画 | `ImmersiveStarMapHost.visible = false` | 字段默认值 |
| 沙盘在画 | `StarMapSandboxHost.playerVisible = false` | 字段默认值 |

三者一致时画面正确；任一处改动（新增一种"默认放出"、改默认值、加一条召唤路径）
都会造成"HUD 亮着、画面空着"或"图在画、HUD 说没放出"。这两种状态都是**假的**：
玩家据此点击会得到"点了没反应"或"点了反而收起"。

`ChartPresentationPolicy.resolve` 的输出同时是 HUD 读数与实体显隐的来源，所以
`deployed` 与"有一套在画"在**类型上**等价（`deployed == immersiveVisible || tabletopVisible`，
锁在 `ChartPresentationPolicyTest.任意组合下已放出等于有且只有一套在画`）。

### 2.2 为什么区分"装配了哪套"与"建起来了没有"

两套星图的实体层在装配时二选一（`attachContent`），运行期换不了（BUG-0264 的教训）。
因此"装配的是沉浸"与"沉浸实体层建成功"是两件事：

- 只有装配过的那套能画 —— 没装配的宿主连场景容器都没有；
- 装配了但 `ensureRig()` 失败 ⇒ 本会话什么都画不出来。此时若仍把 `deployed` 置真，
  HUD 就在骗人。所以 `degraded` 时 `deployed = false`，并写回设置
  `IMMERSIVE → TABLETOP`（只在下一次进舱生效，本会话不换实体层）。

### 2.3 传送门为什么仍不在初始集合里

舱内门的存在条件是"已停靠 + 舷窗共享世界就绪"（`PairedPortalAvailability.cabinDoor`），
轨道上根本没有门实体。2026-12-05 那次"传送门无法放置"的假状态就是"初始集合说已放出、
场上没有门"。现行规则保持不变并在 `HudInitialDeployment` 的注释里写明：
**门实体存在 ⇒ 才算放出**，由 `ensureCabinDoor` 建成那一刻写入。

### 2.4 没覆盖的

- 天体表面 Stage 的 hud-4（`BODY_SURFACE` 语境）不涉及星图，本轮未改；
- 沉浸星图"实体层建失败"在模拟器上没有被强制复现（需要人为破坏资产），
  该分支由 `ChartPresentationPolicyTest` 锁定，档位 `未验证（模拟器）`。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/review/code-review-2026-12-05.md` | R11 标为已修复；§4.3 补修复说明与实测判据；整改顺序第 8 条更新 |
| `docs/design/navigation-hud.md` | 增补"星图呈现单源"小节（见下） |
| `docs/changes/README.md` | 加本报告一行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `ChartPresentationPolicyTest`（6 条，覆盖 8 种组合） | 互斥 + `deployed` 等价 + 降级语义，全绿 | JVM 已验证 |
| `ChartPresentationWiringTest`（4 条源码结构断言） | 组合根从 `HudInitialDeployment.cabin()` 派生、两套宿主默认 `false`、星图走 policy | JVM 已验证 |
| `.\gradlew.bat :app:testDebugUnitTest` | 578 套 / 5 458 条 / 0 失败（1 条既有 skip） | JVM 已验证 |
| 模拟器 `hud item star_map` ×2 | 日志 `CHART-PRESENTATION: 装配=沉浸 实体层就绪=true 请求=true → 显示=沉浸` 与 `IMMERSIVE-CHART: 放出整块星图（hud-4）` 一一对应；再点一次 → `显示=无` + `收起整块星图（hud-4）` | `模拟器已验证` |
| 进舱初始状态 | 启动日志 `CHART-PRESENTATION: ... 请求=false → 显示=无`（初始不放星图） | `模拟器已验证` |
| 降级分支（实体层建失败） | 单元测试覆盖；模拟器未强制复现 | `未验证` |

复测命令：

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.starmap.*"
.\tools\debug\send-command.ps1 "hud item star_map"   # 期望回执「已放出」，logcat 有 CHART-PRESENTATION 与 IMMERSIVE-CHART 两行
```

## 5. 未决问题

- 天体表面 Stage 的 hud-4 尚未接入（`HOVER_VEHICLE` 那一行的回执就写着"本轮用
  `surface vehicle on|off` 取证"）。若以后要把"行星飞行器"也纳入同一套呈现契约，
  应新增第二个值对象（例如 `VehiclePresentation`），不要把两个语境塞进 `ChartPresentation`。

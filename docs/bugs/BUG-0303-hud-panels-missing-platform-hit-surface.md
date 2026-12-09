# BUG-0303：四屏 HUD 收不到平台眼追 / 捏合点击（纯手势环境点不到）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-08（补建；真机取证在同一日） |
| 最后更新 | 2026-12-08 |
| 状态 | **已修复 · 真机已验证（舱内 `GAZE_PINCH` 处理=true ≥5 次）· 地表与反向未验** |
| 复现次数 | 1 |
| 影响模块 | `hud`（`adapter/HudDeckSurface`、`adapter/HudDeckRig`、`adapter/HudPanelAdapter`）· `interaction`（`InteractiveSurfaceCatalog`、`adapter/SpatialInputHub` 注册）· `tablet`（`CabinHudTap` 句柄）· `content`（`SurfaceStage` 同一套） |
| 回归锁 | `HudDeckSurfaceTest`（命中几何随显隐挂撤）· `SpatialInputHubTest` / `SpatialInputRulesTest`（注册 / 注销成对） |
| 相关文档 | [BUG-0302](BUG-0302-pinch-never-classified.md)（判不出捏合）· [BUG-0300](BUG-0300-spatial-tap-view-pixel-unit.md)（平台落点是虚拟像素，需换算成米）· [`.cursor/rules/interactive-affordance.mdc`](../../.cursor/rules/interactive-affordance.mdc) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「四块屏看着在那儿，眼睛盯着按钮捏一下，一点反应都没有；手柄扳机倒是能点。」

| 关键词 | 说明 |
| --- | --- |
| 眼追 / 眼动 / `eye` | 平台给的注视点来源 |
| 捏合 / `pinch` | 平台给的点击来源 |
| 手柄扳机能点 | 说明**面板自己的命中判定是对的**，坏的是"平台点击的入口" |
| `CollisionComponent` / 可交互 | 缺的东西 |
| `HudDeckSurface` | 修复后补上的命中面 |

**可观察的行为**：

- 四块面板正常渲染、内容正常，手柄扳机（走 `SpatialInputHub` 的应用侧射线）能点中；
- 眼追 + 捏合（平台侧点击事件）打不动任何按钮，日志里连"平台点击到了某个 slot"都没有；
- 捏合本身平台侧是认出来的（`pinch = 1`，见 BUG-0302）。

**不成立的行为**（用来排除误解）：

- 不是捏合判据问题：那是 [BUG-0302](BUG-0302-pinch-never-classified.md)，且本 bug 在
  手柄扳机正常的前提下依然存在；
- 不是渲染问题（面板看得见、贴图对）；
- 不是应用侧命中判定问题：同一帧用手柄射线能选中同一个格。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | PICO Space Pro 真机（模拟器不给"平台眼追点击"，无法复现） |
| 前置 | 四屏 HUD 已展开、手部追踪已授权、**手柄不参与** |
| 步骤 | 1. 眼睛看向四屏上的任意按钮<br>2. 拇指食指捏合<br>3. 观察按钮是否响应 / 日志是否有平台点击 |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：四块 HUD 面板只有渲染用的 `ModelComponent`，**没有挂 `CollisionComponent` /
可交互组件**，所以平台的"眼追 + 捏合"射线根本没有可命中的对象，点击事件不会产生。

- 根因（路径：`hud/adapter/HudPanelAdapter` 建面板 → `hud/adapter/HudDeckSurface` 缺位）：
  面板是"画出来的四边形"，不是"可被平台射线选中的面"。平台侧命中靠碰撞组件，
  应用侧命中靠自己的 uv 换算 —— 前者从来没建过，所以两条入口只有一条通。
- 附带根因（同一处）：面板的显隐是运行时变的（剑指 / `hud item`），
  即使补了可交互面，**必须随显隐一起挂 / 撤**，否则收起的面板仍然会吃掉捏合点击。

**为什么以前没发现**：HUD 的交互一直是靠手柄扳机验的（应用侧射线那条路），
"纯手势、无手柄"是 2026-12-08 才第一次验收。这也正好违反
`interactive-affordance.mdc` 的"单一事件"一条：两条入口本来都该连通。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增 `HudDeckSurface`：按**本帧实际可见的面板**生成可交互四边形（位置 / 朝向 / 尺寸与渲染同源） | `hud/adapter/HudDeckSurface.kt` |
| 2 | 面板显隐变化时**挂载 / 撤销**对应的可交互面（收起即撤，不允许留残影吃点击） | `hud/adapter/HudPanelAdapter`、组合根 |
| 3 | 平台点击（`eye + pinch`）与手柄扳机**汇聚到同一个 `SpatialInputHub` 回调**，共享同一套 uv → slot 判定 | `interaction/adapter/SpatialInputHub.kt` |
| 4 | 平台点击的**执行推迟到下一帧**：回调里只排队，不在平台回调栈里改场景（避免在渲染中改结构） | `hud/adapter/HudDeckSurface` 的 `PendingTap` + `tablet/CabinHudTap.takePendingTap` |
| 5 | 回归锁：命中几何随显隐挂撤、注册与注销成对、回调不重入 | `HudDeckSurfaceTest`、`SpatialInputRulesTest` |

**不变式**：

> 一块 HUD 面板"能被平台射线选中"的集合，**恒等于**它"这一帧真的画出来了"的集合；
> 平台点击与手柄扳机走同一个 uv → slot 判定函数。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 真机取证（修复前） | 手柄扳机能点、眼追 + 捏合零响应、日志无平台点击 | `真机已验证` |
| 真机（修复后） | `SPATIAL-INPUT: 平台点击(GAZE_PINCH) … 面=hud.deck.panel 处理=true` ≥5 次，点击真的改变了 hud-4 物品状态 | `真机已验证`（见 [`handover/handoff-2026-12-08-device-grab-acceptance.md`](../handover/handoff-2026-12-08-device-grab-acceptance.md) §2） |
| 单测 `HudDeckSurfaceTest` / `SpatialInputHubTest` | 9 + 10 例全绿：挂撤成对、命中集合 = 可见集合、回调只排队 | `JVM 已验证`（2026-12-08 分组跑：`fail=0 err=0`） |
| 面板收起后不再吃点击 | **未验**（真机只验了"能点"，没有验"收起后点不到"） | `未验证` |

**未验证的部分**：

- 面板收起后，原来那块位置是否真的不再吃点击（真机只验了"能点"，反向没验）；
- 地表 Stage 与舱内 Stage 两套是否都覆盖（舱内已验，地表未验）；
- 手柄扳机与捏合点到同一个 slot 的**逐项对照**（只验了各自能点到）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "*HudDeckSurfaceTest*" --tests "*SpatialInputRulesTest*"
```

人工 / 日志判据：

- 真机眼追 + 捏合点击日志里出现平台 slot 与 `格内` 比例（配合 BUG-0307 的读数）；
- 收起某块面板后，同一位置捏合**不得**触发该面板的按钮；
- 手柄扳机与捏合点到的是同一个 slot。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"画出来"与"点得到"是两套系统**：`ModelComponent` 只管画，平台射线只认碰撞组件。
   新加一块面时，两者必须一起加，否则表现是"看得见点不到"。
2. 显隐是运行时状态时，**可交互面必须跟显隐一起挂撤**。否则收起的界面还在偷偷吃点击，
   排查时会以为是"点击错位"。
3. 平台点击回调里不能改场景结构（会重入渲染）：只排队，下一帧执行。
4. 验收时必须区分"手柄扳机能点"和"纯手势能点"—— 前者正常会掩盖后者完全不通。

**如果只能留一句**：一块面要么既画得出又点得到，要么两个都不存在。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-08 | 真机 | 眼追 + 捏合点四屏按钮 | —（首次） | — |

## 9. 未决 / 边界

- 本记录是**补建**：代码与测试注释早已引用 `BUG-0303`，但 `docs/bugs/` 下没有文件
  （见 [`README.md`](README.md) 的「编号缺口」）。
- "眼追落点本身偏一行"是另一件事，记在 [BUG-0307](BUG-0307-hud4-tap-lands-one-row-low.md)；
  本 bug 只关于"事件根本送不到"。

# BUG-0257：HUD 把「T2 窗面接管带」当成「玩家在天体表面」

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-03 |
| 最后更新 | 2026-12-03 |
| 状态 | 已修复 · 已模拟器验证 |
| 复现次数 | 1 |
| 影响模块 | `hud` / `tablet`（`PortholeEditorHost` 组合根） |
| 回归锁 | 无（`PortholeEditorHost` 是组合根，JVM 难实例化）；用 `hud status` 判据复测 |
| 相关文档 | `docs/requirements/notes-2026-12-03.md` · `docs/changes/2026-12-03-hud-suite.md` |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「hud-4：……玩家在天体世界时(飞船外面)，此hud的物体清单切换为……」
> 「hud-1：……显示玩家当前位置……经纬度坐标」

| 关键词 | 说明 |
| --- | --- |
| `语境=天体表面` | hud-4 页脚语境读数，飞船还在太空里就显示成表面清单 |
| `位置=-/Milky Way/Sol/太阳 @ 纬度 +21.0° 经度 8.6°` | hud-1 在太空里打出假经纬度 |
| `surfaceHandover.isActive` | 被误用的判定（T2 窗面接管带） |

**可观察的行为**：

- 飞船停在 Sol 的太空里（`tier` 未贴地），只是舷窗外在画太阳的窗面贴图；
  `hud status` 里 hud-4 的语境就是「天体表面」，清单变成「平板电脑/传送门/行星飞行器」。
- 同一时刻 hud-1 的位置行打出 `纬度 +21.0° 经度 8.6°`（来自窗外那颗天体的方向）。
- hud-2 直接切到「天体 · 太阳 · 已登录」页，而不是所在行星系页。

**不成立的行为**：

- 不是贴图/排版问题：四屏都画出来了，只有"语境"与"经纬度"两个量错。
- 不是房间扫描问题：关掉舷窗挖孔后依然复现。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（PICO Emulator，`LaunchActivity` + `OPEN_STAGE`） |
| 前置 | 飞船靠近主星到 T2 接管带内（默认开局就在 Sol 内侧，看向太阳即可） |
| 步骤 | 1. 启动舱内 Stage 2. `hud expand` 3. `hud status` 读 hud-1 位置行与 hud-4 语境 |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：`surfaceHandover.isActive` 表示"窗面已经切到 T2 贴图"，不是"船停在天体表面"。

- 根因 A（`tablet/PortholeEditorHost.kt:buildHudContents`）：
  `val onSurface = surfaceHandover.isActive` 同时喂给 hud-1 的经纬度和 hud-4 的语境。
  `SurfaceHandoverLatch.update` 在**物理半角 ≥ 接管阈值**时就为真 —— 舱内看舷窗外
  行星/恒星时永远为真。
- 根因 B（`hudCelestialPageOf`）：`landed = surfaceHandover.isActive && bodyName != null`，
  于是 hud-2 在"只是靠近"时就写「已登录」。
- 根因 C（`hudSceneContext()` 私有函数）：同样的判据，把 hud-4 语境切成 `BODY_SURFACE`。

三条根因**各自都能单独**造成对应页面的错误读数。

**为什么以前没发现**：上一轮只验证了"四屏能展开、内容不空"，没有对照"船到底在不在表面"
去读这几个量；`surfaceHandover` 的名字听起来就是"表面交接"，很容易被当成贴地判定。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 经纬度改用停靠锁存 `landedLatched`（船停在 5 m 悬停上不动） | `PortholeEditorHost.buildHudContents` |
| 2 | hud-2「已登录」同样改用 `landedLatched` | `PortholeEditorHost.hudCelestialPageOf` |
| 3 | hud-4 语境统一走 `hudSceneContext()`，本宿主恒为 `SHIP_CABIN` | `PortholeEditorHost.hudSceneContext` |

**不变式**：

> 「在地表」只由「停靠锁存」表达；T2 接管带只决定**怎么画窗外**，不决定任何 HUD 语境。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器日志 `hud status` | 太空里 hud-1 位置=`@ -`、hud-2 行星系 Sol、hud-4 `语境=舱内` | `模拟器已验证` |

**未验证的部分**：

- 真机上"贴地停靠 → 经纬度出现"这一跳尚未实测（模拟器要走 `land` + `landing hover` 才能停靠）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.hud.*"
```

日志判据（模拟器）：

- `hud status` 在纯太空里必须出现 `位置=-/... @ -`、`语境=舱内`；
- 执行 `land 5` + `landing hover 5` 等到 READY 后，经纬度必须出现具体数值。

## 7. 踩坑教训

1. 名字像"在表面上"的判定（`SurfaceHandover`）不一定表示"在表面上"——读它的 `update`
   才知道它是**画法切换**。
2. 任何"语境 / 档位"都应指向**产品状态机**（`SurfaceContactMode` / `landedLatched`），
   不要指向渲染分档（T1/T2/T3）。

**如果只能留一句**：渲染分档（T1/T2/T3）永远不能当产品状态用。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-03 | 模拟器 | 开局靠近太阳即触发 | —（首次） | — |

## 9. 未决 / 边界

- 地表 Stage 还没有 HUD 承载；接上时语境必须由**那边的宿主构造参数**给，不能复用带内判定。
- hud-2「已登录天体 3D 建模」目前是球面示意（颜色 + 条带），不是真模型，见需求备注第 6 条。

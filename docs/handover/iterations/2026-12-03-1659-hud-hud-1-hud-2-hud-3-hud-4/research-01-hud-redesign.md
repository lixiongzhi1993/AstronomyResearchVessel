# 调研：四屏 HUD 改造的现状与落点（T1）

- 日期：2026-12-03
- 触发：用户本轮需求（单屏视线展开 / 自动朝向 / 四屏各自内容）
- 档位：代码现状 `未验证`（只读探索）；结论来自源码，未跑设备

## 1. 现状（只列与本次改动直接相关的）

| 事项 | 现状 | 路径 |
| --- | --- | --- |
| 四块面板槽位 | `HudPanelSlot`：`NAVIGATION`(左上)/`FLIGHT`(左下)/`CELESTIAL`(右上)/`AUXILIARY`(右下) | `hud/HudDeckSpec.kt` |
| 面板尺寸 | 640×288 贴图、4 行、16°×7.2°、1.15 m | `hud/HudDeckSpec.kt`、`hud/HudDeckLayout.kt` |
| 开合 | **整组共用**一个 `HudDeckPortal`；自动收起要"四块全超时 3 s" | `hud/HudDeckPortal.kt`、`tablet/PortholeEditorHost.kt` |
| 露出窗口网格 | **左右各一张**，同侧两块共享一段 UV 窗口（依赖"同开同合"） | `hud/adapter/HudDeckCropMesh.kt` |
| 中央球 | `renderHubBall()` 径向渐变四边形；拖动写 `hudDeckAzimuthDegrees` | `hud/HudDeckRasterizer.kt`、`hud/HudDeckInput.kt` |
| 收起态图标 | `renderCollapsedIcon()` + `HudDeckHit.Icon` + `hudIconDwell`（0.4 s 展开） | 同上 |
| 朝向 | **设计明确"方位固定、不跟随头"**（2026-11-03 拍板） | `hud/HudPanelSpec.kt` 注释、`docs/design/navigation-hud.md` |
| 设置 | SharedPreferences `spacetraveler_settings`，一类设置一个 `settings/*Settings.kt` | `settings/AppLanguageSettings.kt` 等 |
| 航线 | 自动驾驶 `RouteDraft`（`RouteTarget`：天体名 + 经纬度）与 `RouteRunInfo`（游标 / 跳过） | `autopilot/RouteTarget.kt`、`autopilot/RouteRunInfo.kt` |
| 星图航线链 | `StarMapWaypoints`（下潜链，不是 `RoutePlan`） | `starmap/StarMapWaypoints.kt` |
| 位置链 | `LocationChain`（团/星系/行星系/星体，缺级 `-`） | `navigation/LocationChain.kt` |
| 经纬度 | 只有方向 → `SurfaceGeo.latitudeDegrees/longitudeDegrees`（度） | `navigation/SurfaceGeography.kt` |
| 瞄准目标 | 锁定 = `warp.target`；仅瞄准 = `headingCandidate` | `flight/FlightSession.kt`、`navigation/FlightTelemetry.kt` |
| 行星系相对位置 | `Planet.semiMajorAxisAu` + `SystemSkyFromCruise.planetAzimuthRadians`（确定性相位） | `universe/PlanetarySystem.kt`、`navigation/SystemSkyFromCruise.kt` |
| 物体显隐 | 平板"搬到 y=−30"；星图/三件套/望远镜**只有 dispose，没有单品移除** | `tablet/PortholeEditorHost.kt`、各 rig |
| 放置虚影 / 绿红可放 | **不存在**；只有数值 `accepted` 判定 | 各 `*Placement.kt` |
| 飞行器资产 | `assets/vehicle/hover_lowalt_v1.glb`，**零代码** | — |
| 地表 Stage | 没有 HUD（`PortholeEditorHost` 只活在 `UniverseStage`） | `content/UniverseStage.kt`、`content/SurfaceStage.kt` |

## 2. 候选方案

### 方案 A：在现有四面板上做增量（推荐）

- 槽位枚举改名 `HUD_1..HUD_4`（保留物理位置），新增 `hudId` 字符串。
- `HudDeckPortal` 变成**每槽位一个**；`HudDeckCropMesh` 变成每槽位一张。
- 指针链路统一：`hudDeckPickVisible` 只认"画出来的面板"，另用 `hudDeckPick` 找"视线落在哪个槽位的区域"来触发展开。
- 内容改成 `sealed interface HudPage`，每屏一个页面类型；光栅化按页面类型分发。
- 自动朝向作为纯状态机 `HudAutoOrient`（可 JVM 测），由设置项 `MANUAL/AUTO` 选路。
- hud-4 只做**已有显隐入口**的实物（平板 / 星图 / 三件套 / 传送门 / 望远镜）+ 新增飞行器 rig。

代价：`PortholeEditorHost` 的 HUD 段要重写约 600 行；测试要改。风险：中（HUD 每帧只有一次路径）。

### 方案 B：新写一套 HUD 系统，旧的四面板并行保留

代价：渲染资源翻倍、两套命中判定、两套调试指令；违反"删掉模块能独立编译"。
否决：没有第二个实现需求，属于为"以后可能"搭抽象。

### 方案 C：把四屏做成 Compose 面板（虚拟平板风格）

否决：空间 HUD 必须贴在 Stage 里、跟着头位姿，Compose 面板只在平板/首页有承载；改动面比 A 更大。

## 3. 本轮明确不做（与需求原文一致或属前置缺失）

| 项 | 原因 |
| --- | --- |
| hud-2 的"3D 建模" | 位图面板里渲染真实 3D 网格需要场景捕获（另一套管线）；本轮用**同一份程序化数据驱动的二维示意图**（星系形态 / 天体球面明暗），并在修改报告里写清偏差 |
| 物体出现/收起的网格化动画 | 用户明确"动画可以延后" |
| 虚影 + 绿/红可放判定 | 项目没有虚影机制；hud-4 本轮按"开/关"切换，**不明示可放位置**，望远镜沿用"只能装前墙"的既有硬约束 |
| 地表 Stage 的 HUD | 地表没有 HUD 载体；hud-4 的"舱外清单"先落成数据模型 + 单测，标注不可达 |
| 星图/三件套的**重建** | 现有 rig 只有 `dispose()`；本轮只做 `setVisible` 级显隐（可随时切回），不做卸载重建 |

## 4. 结论（第一性原理裁决）

1. 需求要求（用户原话逐条可指）→ A。
2. 架构允许 → A 只改 HUD 模块 + 组合根 + 一个设置类，符合"新增文件 + 组合根一行"。
3. 原则排序：自动朝向属于 P3 交互、航线链属于 P2 画面；两者都不许伪造模拟状态
   （朝向只由 `viewer.forward` 的偏航角驱动，不读任何"假设玩家在看哪"的常量）。
4. 可验证：所有新判定都做成纯函数（span 判据、追随状态机、航线蛇形布局、示意图布局、清单切换），
   JVM 可测；设备侧用日志判据。

## 5. 验收判据

| 任务 | 判据 |
| --- | --- |
| 单屏展开 | 视线落在 hud-k 的区域 → 只有它 `EXPANDING`；离开 5 s → 只有它 `COLLAPSING`；日志 `HUD 开合 hud-k` |
| 自动朝向 | 视线偏出左右边界 > 1 s → `hudDeckAzimuthDegrees` 以固定角速度转向视线方位，追平即停；JVM 单测覆盖"界内不动 / 超界 1 s 才动 / 追平即停 / 再超界再动" |
| hud-1 | 日志 `hud status` 能回读 8 行内容 + 航线点序列；缺级写 `-` |
| hud-2 | 分四档（团 / 星系 / 行星系 / 天体）；行星系页可选中天体与锁定 |
| hud-3 | 第 1 行速度、第 2 行距离（每秒刷新），无目标 `-` |
| hud-4 | 舱内 5 项、舱外 3 项（数据层）；按钮点击切换物品显隐并可回读 |

# 修改报告：新增沉浸式立方体星图（旧桌面沙盘保留为兜底）

- 日期：2026-12-03
- 触发：项目负责人 2026-12-03 口述需求第 1–11 条
- 影响面：需求 · 设计 · 代码（新增 `starmap/immersive` 包；`settings` 与 `tablet/settings` 接线）
- 设计正文：[`../design/immersive-star-map.md`](../design/immersive-star-map.md)

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求新增 | 只有桌面沙盘星图（球面截面、固定底座） | 新增沉浸式立方体星图：2 m 立方体、走进使用、无底座、无旋转 | 负责人第 1 条 |
| 2 | 需求新增 | 无"层级展开边界" | 21 cm 球形边界圈；选中结构半径 = 边界 − 1 cm；结构被夹在立方体内 | 第 2、8 条 |
| 3 | 需求新增 | 缩放只有连续放大 / 缩小 | 展开后在最小尺度上双手挤压：进程 ≥ 10 cm 快速坍缩；< 10 cm 松手回弹；拉伸永不跳级 | 第 3 条 |
| 4 | 需求新增 | 无层级展开 | 五级阶梯：微波背景 → 可见宇宙 → 星系团 → 星系 → 行星系 → 天体；点光点选中、展开、坍缩回退 | 第 2、4、6 条 |
| 5 | 需求新增 | 无"随结构光谱变化的雾" | 每层雾按容器结构光谱混色；可见宇宙固定紫色 | 第 5 条 |
| 6 | 需求新增 | 无航点草稿 / 贴天体标志 | 黄色草稿球 → 确认变绿；高于行星系只能贴结构表面；飞船标志贴天体经纬度 | 第 6、10 条 |
| 7 | 需求新增 | 航线只在旧星图上表示 | 新星图用同一套航线语义（灰 / 飞船 / 绿圈 / 绿点 / 红段）+ 弓形平面图 | 第 7、9 条 |
| 8 | 需求新增 | 无立方体外 HUD | 靠近竖直面 1 m 内、离面 5 cm、水平中线、与玩家横向对齐；两页标签 | 第 9 条 |
| 9 | 设置新增 | 无 | 平板设置新增「沉浸星图」组：立方体边长 / 边界半径 / 挤压进程 / 星图模式 | 第 8 条 |
| 10 | 需求新增 | 无"无数据置灰" | `expandable = false` 时展开按钮置灰，拉伸只回弹 | 第 11 条 |
| 11 | 兜底 | 旧星图是唯一实现 | `ImmersiveChartMode` 双模式；旧星图原样保留，新星图失败时切回 | 负责人第 1 条首段 |

## 2. 每条变更的展开

### 2.1 立方体区域与"无旋转"

- **原来的设计**：星图是一张固定在桌上的全息沙盘，模型边界球做截面，玩家绕桌看 / 拖 / 扭。
- **新的设计**：立方体边长默认 2 m；内容只按六个平面裁剪；平移 / 缩放是仅有的两个自由度。
  坐标是立方体本地坐标（原点在中心，+X 右、+Y 上、−Z 朝玩家），与 Stage 只差一个平移。
- **为什么改**：负责人第 1 条要求"走进星图区域、沉浸式使用、仅支持缩放和平移、不支持旋转"。
- **影响**：旧 `StarMapRig` / `StarMapSandbox` / `StarMapControls` 不改；新逻辑全部在
  `starmap/immersive`，由 `ImmersiveChartMode` 决定用哪一套。
- **没覆盖的**：实体层与六面裁剪的 GPU 实现（见 §5）。

### 2.2 天文结构展开边界

- **原来的设计**：没有"当前结构多大"的统一口径；瞄准圈固定放在区域中心。
- **新的设计**：
  - 边界半径 `boundaryRadiusM` 默认 0.21 m；被选中结构半径 `markedStructureRadiusM = boundary − 0.01`；
  - 选中时黄色细圈出现，圈始终正对玩家（`ImmersiveGeometry.billboardFacing`）；
  - 未选中时圈不显示；
  - 结构球心逐轴夹进 `[-E/2 + r, E/2 − r]`，拖到立方体边缘卡住。
- **为什么改**：负责人第 2、8 条；1 cm 的空隙让圈与球面不共面，避免 z-fighting。
- **影响**：`ImmersiveChartParams` / `ImmersiveGeometry` / `ImmersiveChartSession`。
- **没覆盖的**：菜单贴片的实际排版与点击命中（实体层）。

### 2.3 展开 / 坍缩与挤压进程

- **原来的设计**：星图只有"缩放"，没有"层级"。
- **新的设计**：
  - 展开 1.2 s、坍缩 0.35 s、对齐 / 重置 0.6 s，`smoothstep`；
  - 展开时结构半径 → 立方体半边长、中心 → 0，父层内容同步放大；
  - 坍缩用姿态栈回到展开前那一层；
  - 在最小展开半径上继续向内挤，进程 ≥ `squeezeDistanceM`（默认 10 cm）立刻坍缩；
  - 进程 < 10 cm 松手回弹到最小展开半径；
  - 拉伸软上限 6×、硬上限 6.36×，松手回弹，永不跳级。
- **为什么改**：负责人第 3 条。
- **影响**：`ImmersiveChartSession` / `ImmersiveTransition` / `ImmersiveGesture`。
- **没覆盖的**：回弹与坍缩的画面缓动需要实体层逐帧读 `effectivePose`，目前未接。

### 2.4 层级阶梯与选中

- **原来的设计**：星图层级只是取景半径，不是可展开的状态机。
- **新的设计**：
  - `COSMIC_MICROWAVE_BACKGROUND → OBSERVABLE_UNIVERSE → GALAXY_CLUSTER → GALAXY →
    PLANETARY_SYSTEM → CELESTIAL_BODY`；
  - 内容层 = `container?.tier?.child ?: CMB`；可点选层 = 内容层的 `child ?: 内容层`；
  - 选中其它光点时，原来的选中直接失去圈并缩回光点（同一时刻只有一个选中）；
  - 天体没有"展开"按钮（终点层）。
- **为什么改**：负责人第 2、4、6、10 条。
- **影响**：`ImmersiveTier` / `ImmersiveStructure` / `ImmersiveChartSession` / `ImmersiveMenu`。
- **没覆盖的**：适配层把星表翻译成 `ImmersiveStructure` 的代码（等实体层一起做）。

### 2.5 光谱雾

- **原来的设计**：雾是固定配色 / 按密度场出，不跟结构光谱。
- **新的设计**：`0.70 × 黑体色(spectrumKelvin) + 0.30 × 层级基色`；可见宇宙基色固定紫色；
  内浓 / 外淡 / 浓度按层给。
- **为什么改**：负责人第 5 条。
- **影响**：`ImmersiveFog`；实体层的雾网格未做。
- **没覆盖的**：实体层的体积雾（模拟器版软团 / 真机着色器两版）。

### 2.6 航点与飞船标志

- **原来的设计**：航点只有旧星图的几何表示；飞船标志只在星系 / 行星系位置。
- **新的设计**：
  - 草稿球（黄）→ 拖动 → 确认（绿）；
  - 高于行星系只能贴结构表面；行星系 / 天体可在立方体内自由放，离表面 3 cm 内吸附；
  - 微波背景不能建航点；
  - 飞船落在天体上：未选中时标志在球心（与小球重合），选中时贴到经纬度。
- **为什么改**：负责人第 6、10 条。
- **影响**：`ImmersiveWaypoint` / `ImmersiveShipOnBody` / `ImmersiveWaypointDraft`。
- **没覆盖的**：扳机拖拽与"确定航点"按钮的输入接线。

### 2.7 航线

- **原来的设计**：旧星图的航点链 / 折叠 / 绿色虚线。
- **新的设计**：`ImmersiveRoute` 只读镜像 + `ImmersiveRouteLayout` 蛇形排版；
  站点四态、跃迁目标红段、删除规则与旧星图一致；真实位置仍在 `positionM`。
- **为什么改**：负责人第 7、9 条。
- **影响**：`ImmersiveRoute` / `ImmersiveHud` / `ImmersiveChartScene`。
- **没覆盖的**：航线的三维表示（实体层）与"清除航线"对 `FlightSession` 的调用。

### 2.8 立方体外 HUD

- **原来的设计**：没有"靠近立方体面出现面板"的机制。
- **新的设计**：四个竖直面；距离 ≤ 1 m；离面 5 cm；水平中线；横向与玩家对齐并夹进面内；
  两页标签与四个动作（对齐 / 重置 / 清除航线 / 删除航点）。
- **为什么改**：负责人第 9 条。
- **影响**：`ImmersiveGeometry.hudPose` / `ImmersiveHud`。
- **没覆盖的**：HUD 面板实体与按钮命中（实体层）。

### 2.9 平板设置

- **原来的设计**：设置页没有星图几何参数。
- **新的设计**：
  - 新增「沉浸星图」组：立方体边长、边界半径、挤压进程三个 StepperRow + 模式开关；
  - 每次改动写 `SharedPreferences`（`Double.toRawBits()` 存 Long，保精度）；
  - 读写都过 `ImmersiveChartParams.sanitized()`，设置类不复制第二套真值。
- **为什么改**：负责人第 8 条。
- **影响**：`settings/ImmersiveChartSettings.kt`、`tablet/settings/SettingsAppScreen.kt`、
  `tablet/PortholeEditorHost.kt`、`tablet/TabletShell.kt`、两套 `strings.xml`。
- **没覆盖的**：设置改动实时推给实体层（等实体层建好）。

### 2.10 无数据置灰

- **原来的设计**：没有"该结构能不能展开"的判据。
- **新的设计**：`ImmersiveStructure.canExpand = expandable && tier.hasInterior`；
  菜单「展开」按钮 `enabled = canExpand`；拉伸超过边界只在 `canExpand` 时才触发展开，
  否则松手回弹。
- **为什么改**：负责人第 11 条。
- **影响**：`ImmersiveStructure` / `ImmersiveMenu` / `ImmersiveChartSession`。
- **没覆盖的**：适配层如何判断"有详细数据 / 开了虚拟天体"（等适配层）。

### 2.11 兜底模式

- **原来的设计**：旧星图是唯一实现。
- **新的设计**：`ImmersiveChartMode.IMMERSIVE / TABLETOP`，默认 `IMMERSIVE`；
  持久化键 `immersive.mode`；`fallBackToTabletop()` 给组合根在初始化失败时调用；
  旧 `StarMapRig` / `StarMapSandbox` 一行不改。
- **为什么改**：负责人第 1 条首段"原来的 3 维星图同样保留留作兜底"。
- **影响**：`ImmersiveChartMode` / `ImmersiveChartSettings` / 设置页。
- **没覆盖的**：组合根还没有接 `ImmersiveStarMapRig`，所以现在两种模式的实际画面都是旧沙盘
  （见 §5）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`../design/immersive-star-map.md`](../design/immersive-star-map.md) | 新增：坐标系、参数、状态机、手势、层级、雾、航点、航线、HUD、场景装配、实施状态 |
| [`../design/README.md`](../design/README.md) | 增加本方案的入口行 |
| [`../glossary.md`](../glossary.md) | 新增 §12.4「沉浸式立方体星图」术语表 |
| [`README.md`](README.md) | 本报告的一行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `.\gradlew.bat :app:testDebugUnitTest` | **5185 例，0 失败，1 跳过**（2026-12-03，领域层 + 场景装配落地时） | JVM |
| `--tests "com.spacetraveler.starmap.immersive.*"` | **143 例，0 失败**（2026-12-03，含新增的 12 例网格几何） | JVM |
| 模拟器画面 | 没有实体层，无法截图；不把"测试过逻辑"说成"画面已实现" | `未验证` |
| 真机 | 未测 | `未验证` |

## 5. 没覆盖的（本轮明确不做）

1. **3D 实体层**：`adapter/ImmersiveStarMapRig`、壳 / 光点 / 雾 / 边界圈 / 菜单 / HUD / 航线的实体与材质。
2. **输入接线**：握持平移、双手缩放 / 挤压、扳机点选、菜单按钮命中、航点拖拽。
3. **纯网格 → `MeshModel` 的转换与六面裁剪**：顶点 / 索引已由 `ImmersiveMeshGeometry` 产出，
   但还没包成 SDK 资源，也没有按六个平面裁三角形。
4. **适配层**：把 `ChartCatalog` / 程序化宇宙翻译成 `ImmersiveStructure` 的代码。
5. **组合根分支**：`StarMapSandboxHost` 还没有按 `ImmersiveChartMode` 选实体层；
   设置开关已持久化，但实际画面仍是旧沙盘。
6. **模拟器 / 真机取证**：没有可截图的实体，全部画面判据 `未验证`。

## 6. 未决问题

1. **边界圈的文本 / 按钮排版**：目前只有纯模型（按钮清单 + 朝向），没有字号 / 间距 / 最大宽度的
   设计值；实体层落地时需要定（HUD 与菜单共用同一套光栅化参数）。
2. **航线飞行中"无法操作星图"的边界**：本实现只提供 `interactionEnabled = false`；
   是否连 HUD 的"删除 / 清除"也一起禁用（目前 HUD 模型没有单独的只读标志）需要确认。

## 7. 已拍板

| 日期 | 问题 | 结论 |
| --- | --- | --- |
| 2026-12-03 | 需求第 3 条的"直径 20 cm"与第 2、8 条矛盾 | **20 cm 指半径**；第 3 条按笔误处理，`markedStructureRadiusM` 保持 20 cm |
| 2026-12-03 | 立方体外 HUD 是 3D 贴片还是平台面板 | **3D 贴片**：自己光栅化成纹理贴公告板四边形，位姿完全由 `ImmersiveGeometry.hudPose` 决定 |

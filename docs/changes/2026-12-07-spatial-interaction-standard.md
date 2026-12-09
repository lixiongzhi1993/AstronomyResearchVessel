# 修改报告：自绘 HUD / 3D UI 的标准空间交互规范

- 日期：2026-12-07
- 触发：开发人员反馈 —— 「凡是我们自己做的 UI 界面，眼追和手势操作都不太适配，能否参照系统 UI 的交互设计建立当前项目的标准交互规范，每当新增 hud 或者 UI 界面时必须接入标准手势控制；当前浏览器 / 播放器的窗口模式下的手势 / 眼追功能齐全，似乎是因为调用的系统组件的原因」
- 影响面：需求 · 设计 · 代码（`interaction/`、`egress/`、`hud/`、`content/`、`tablet/`、`platform/`、`debug/command/`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求新增 | 自绘 UI 没有交互规范，能不能点中取决于各自写没写射线 | **自绘 HUD / 3D UI 必须接入一套标准空间输入链路**，新增一块可点面必须同时接入，不能只加欠账 | 开发人员 2026-12-07 原话 |
| 2 | 设计新增 | 无 | `docs/design/interaction-standard.md`：平台链路、四条硬约束、四件套、准入闸、现状清单 | 同日真机 + 模拟器排查 |
| 3 | 实现 | 自绘面只有 `ModelComponent`，平台命中恒为 `null` | 面必须挂 `CollisionComponent` + `InteractableComponent`，且**跟着可见性挂 / 撤** | 真机日志：系统侧 `pinch = 1` 连续出现，应用侧一次没收到 |
| 4 | 实现 | 每个 rig 自己算射线、自己判命中 | `SpatialSurface`（`contains` / `consume`）+ `SpatialClickRouter`（优先级认领）+ `SpatialInputHub`（Stage 级句柄） | 同一套几何判据，避免"看得见点不中" |
| 5 | 架构 | 无闸 | `InteractiveSurfaceCatalog` + `SpatialInputRulesTest`：`MIGRATED` / `PENDING` / `SYSTEM_PANEL` 三类，`PENDING_MAX` 只许减 | 条款不写进闸就一定会烂 |
| 6 | 调试 | 只有 `media tap`（控制条专用） | 新增 `spatial tap|hover|status <x> <y> <z>`，走**产品同一条路由** | 模拟器不给平台 3D 落点（KB C15） |

## 2. 每条变更的展开

### 2.1 自绘面必须挂平台可命中体积

- **原来的设计**：自绘 UI 建一块贴图四边形，用本项目自建的射线 / 26 关节手势分类去点。
- **新的设计**：实体必须同时有 `CollisionComponent` 与 `InteractableComponent`（统一入口
  `platform/InteractableSurface.kt`），且**随可见性挂 / 撤**：隐藏时撤掉，
  否则看不见的面板会继续吃掉眼追落点与捏合点击。
  建实体时**不预挂**：新面板第一帧是隐藏的（贴图还在算），"先挂再撤"会把撤销这步变成可删除的一行。
- **为什么改**：2026-12-07 真机实测，系统侧连续打 `right touch down pinch = 1`，
  应用侧 `MEDIA-IMMERSIVE: 捏合 → 一次点击` 一次都没有 —— 断点就是没有可命中体积，
  平台的选择结果 `targetedEntity` / `tap.position` 恒为空。
- **影响**：`egress/adapter/EgressPromptRig`、`hud/adapter/HudToggleChipRig`、
  `media/adapter/MediaImmersiveBarRig` 三处已迁移；`hud.deck.panel`（四屏）仍是欠账。
- **没覆盖的**：四屏面板本体（`hud.deck.panel`）尚未接入，`PENDING_MAX = 1` 把它钉住。

### 2.2 统一到 `SpatialSurface` + 路由器

- **原来的设计**：每块面自己写"射线和平面求交 → 判断落在哪个按钮 → 执行"。
  多份几何各写一遍，姿态晚一帧或射线没归一化就变成"看着按钮点不中"。
- **新的设计**：领域层 `SpatialSurface` 只有三件事 —— `surfaceId`、`contains(pointM)`、`consume(pointM)`；
  平台已经算好三维落点，领域层不再复算射线。`SpatialClickRouter` 按注册顺序认领（先注册的先赢），
  `SpatialInputHub` 把"注册 / 悬停 / 点击"收成一个 Stage 级句柄（组合根只多一个 `val`）。
- **为什么改**：解耦（`modular-decoupling.mdc`）：面不认识 Stage，Stage 不认识按钮；
  且同一套 `projectOnSurface` 同时服务"命中"与"高亮"，不漂移。
- **影响**：`UniverseStage` / `SurfaceStage` / `MediaImmersivePage` 三处接上
  `.spatialHoverInput(context)` + `.spatialTapInput(context)`。
- **没覆盖的**：`SpatialView` 上的两个 Modifier 各自必须是一个 `pointerInput` 块
  （同一块里放两个检测器会互相吞事件，这条已写进标准 §2.2）。

### 2.3 准入闸（棘轮）

- **原来的设计**：无。新增一块自绘 UI 时，"挂不挂碰撞体"全靠自觉。
- **新的设计**：`InteractiveSurfaceCatalog.entries` 登记每一块可点面（id / 文件 / 状态）。
  `SpatialInputRulesTest` 两个方向都判红：
  ① `MIGRATED` 的目录里找不到挂载入口或 `SpatialSurface`；
  ② `PENDING` 的文件里已经接了却还挂在欠账表里（且 `PENDING_MAX` 只许减）。
- **为什么改**：条款只写文档必然烂；能自动判的必须自动判。
- **影响**：`hud/adapter` 目录里"切换按钮已迁移、四屏还欠着"的粒度问题（按目录会假红），
  所以 `PENDING` 按**本文件**判、`MIGRATED` 按目录判。
- **没覆盖的**：闸只读文本，不校验运行时是否真的挂上（那要真机）。

### 2.4 模拟器验证通道：`spatial tap|hover`

- **原来的设计**：只有 `media tap <u>`，只能验控制条。
- **新的设计**：`spatial tap <x> <y> <z>` / `spatial hover <x> <y> <z>` / `spatial status`。
  只注入落点，后面走产品同一条路由（`SpatialClick` → 路由器 → 面的 `consume`），
  不直接调任何按钮回调。
- **为什么改**：模拟器不给手柄 / 手部位姿，平台手势流也送不出可用的 `SpatialTapValue.position`
  （KB C15）。没有这条口子，"落点 → 面 → 按钮 → 动作"在模拟器里永远验不了。
- **影响**：舱内与地表两个 Stage 的调试通道都能用。
- **没覆盖的**：它只注入落点，**不证明平台真的会把落点送到这块面**（那一层只能真机验）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/interaction-standard.md` | 新增：平台链路 / 四条约束 / 四件套 / 接入模板 / 准入闸 / 现状清单 / 调试通道 / 验收口径 |
| `docs/knowledge-base/pico-emulator/05-observed-limits.md` | C20 补充：改眼位（`walk 0.05`）能逼空间层重新合成，比重建 Stage 便宜 |
| `docs/knowledge-base/CHANGELOG.md` | 追加一行 |
| `docs/index/` | 待本轮最后一步重生成并 `--check` |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest`（639 套 / 5 920 例） | 0 失败 / 1 跳过；新增 `SpatialInputHubTest` 探针 4 例、`DebugCommandSpatialProbeParseTest` 5 例、准入闸随全量跑 | `模拟器已验证`（JVM） |
| 模拟器 `hud.toggle.chip` | `spatial tap 0 1.35 -0.55` → `面=hud.toggle.chip 处理=true`，日志 `HUD-CHIP: 平台点击 uv=(0.50,0.50) → 排队一次切换`，`切换次数` +1 且四屏真的收起 / 展开（截图 A/B 验证，需先 `walk 0.05` 才刷新） | `模拟器已验证` |
| 模拟器 `egress.prompt` | `land 60` → `landing start`（DOCKED 5 m）→ `walk 0.75` 后 `spatial hover 0.14 1.53 -1.65` 命中；`spatial tap 0.14 1.58 -1.65` → 日志 `HUD_PROMPT: 平台点击 uv=(0.75,0.75) → CONFIRM` → 真的切到地表 Stage 并建出 `BOARD` 弹窗 | `模拟器已验证` |
| 模拟器「隐藏的面不抢点」 | 未站上舱盖时同一落点 `spatial hover → 未命中任何面` | `模拟器已验证` |
| 真机 | 眼追瞄准 + 捏合，四种 `InteractionKind` 各覆盖一次 | `未验证`（等开发人员批准上真机） |

## 5. 未决问题

1. `hud.deck.panel`（四屏）仍是最后一块欠账：它现在靠自建射线 + 注视展开，是否要整体接进路由，
   需要先定"四屏内部哪些格子可点"（当前是"整屏可看、不接点击"）。
2. `board.prompt`（地表回舱）与 `egress.prompt` 是同一个 rig、同一套代码，
   但本轮没在模拟器里进入它的可见态（需要站进登船光束 ≤0.60 m），记 `未验证`。
3. 真机上 `InteractionKind` 与实际手势的对应（`GAZE_PINCH` / `DIRECT_PINCH` / `POKE` / `RAY_PINCH`）
   只按文档实现，没有真机样本；标准里已写明"不许按种类过滤"来兜住这条不确定性。

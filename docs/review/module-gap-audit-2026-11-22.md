# 模块缺口审查（2026-11-22）

- 范围：全部一级包 + 四条重点链路（坐标 / 自动驾驶 / 天体外观与地形 / 星图与跃迁）
- 方法：**只读**分模块审查（5 个子审查并行），逐条 grep 核对到文件:行；**未改任何代码**
- 结论档位：**静态代码审查，未新增实测**。文中「模拟器已验证 / 真机已验证」均引自既有文档，本次没有重新跑
- 性质：审查结论 ≠ 已验证缺陷。动手修之前按 [`bug-knowledge-base.mdc`](../../.cursor/rules/bug-knowledge-base.mdc) 先查 bug 库、复现一次
- **优先级依据**：[`first-principles.mdc`](../../.cursor/rules/first-principles.mdc)（模拟效果 > 画面表现 > 交互体验；自动驾驶只能通过飞船操作接口驱动）

---

## 零、本文的优先级口径（2026-11-22 二次定稿）

本文最初按"工程分级（P0/P1/P2）"排序。**该口径已作废**，改为按
[`first-principles.mdc`](../../.cursor/rules/first-principles.mdc) 的三条第一性原理重排：

| 序 | 原则 | 本文的标注 |
| --- | --- | --- |
| 1 | **模拟效果最佳**——世界自己算对：星系结构 / 导航定位 / 巡航飞行 / 天体无缝降落起飞 / 星图导航体 / 跃迁飞行体验 | `P1 模拟` |
| 2 | **画面表现**——太空视角天体 / 表面世界 / 靠近降落起飞的逐帧渐变 | `P2 画面` |
| 3 | **交互体验**——可操作、可读懂；未做的交互只预留接口 | `P3 交互` |

**三条硬连带**（改写了本文的结论）：

1. **违反原则 1 的缺口，哪怕只影响一帧画面，也不得低于最高级。**
2. **自动驾驶只能通过飞船操作接口驱动**，禁止直接设定位置 / 高度；因此
   "航段之间用 `installDebugLand` 摆位"不再是"可接受的简化"，而是
   **违反原则 1 与 §四 硬约束的实现缺陷**（原 #5 由此升级为最高级）。
3. **现有 34 条缺口的"工程分级"列保留**，但只作工作量参考；**排期以 §五 为准**。

---

## 一、总判断（按原则重述）

系统不是"整体残缺"，而是**四条链路各自缺在不同的层**，且缺口的形状高度一致：

| 现象 | 覆盖面 | 违反哪条原则 |
| --- | --- | --- |
| **领域逻辑（纯函数 / 状态机）普遍写完了，但"末端接线"没做** | 停靠输入闸零调用；`RoutePlan.encode()` 零生产调用；T3 裙边零启用；`PhaseBasis` 与 `SurfaceGeo` 各写一套极区退化 | **P1 模拟**（机制存在但没跑） |
| **用"传送"代替飞行过程** | 航线航段靠摆位；自动降落靠每帧摆位而非动力学 | **P1 模拟**（最严重的形态：过程被跳过） |
| **"我在哪"没有连续的位置** | 无 `UniversalPosition`；位置 = 层级字符串 + （方向, 标量距离）；重启必回太阳系；银河系不可锁定 | **P1 模拟** |
| **"玩家怎么操作"这一层大面积缺失** | 航线无 UI / 无持久化；舷窗~~不能移动、换墙、删除、不持久化~~（2026-11-23 已补，见 §二 #1 #2）；星图无搜索 / 书签 / 返航；手柄只有扳机 + 握持 | **P3 交互**（可等，但不能反向拖累 P1） |
| **远带画面塌缩成一张灰球、近带换脸** | T0 除地球共用灰面；T1/T2/T3 底色来源不一致 | **P2 画面** |
| **验证档位停在模拟器** | 渲染 / 地形 / 跃迁全链路无真机数据；性能预算多为几何估算 | 原则 1 的"判据落不下来" |

一句话：**能演示"一段"，不能支撑"一局"**——缺的是存档、返航、可设置、可读状态这四类"把能力交给玩家"的东西；
但按原则排序，**最先要修的仍是"过程被跳过"**，因为这直接让原则 1 无法验证。

系统不是"整体残缺"，而是**四条链路各自缺在不同的层**，且缺口的形状高度一致：

| 现象 | 覆盖面 |
| --- | --- |
| **领域逻辑（纯函数 / 状态机）普遍写完了，但"末端接线"没做** | 停靠输入闸 `DockedInputGate` 零调用；`RoutePlan.encode()` 零生产调用；T3 裙边 `skirt` 零启用；`PhaseBasis` 与 `SurfaceGeo` 各写一套极区退化 |
| **"玩家怎么操作"这一层大面积缺失** | 航线无 UI / 无持久化；舷窗~~不能移动、换墙、删除、不持久化~~（2026-11-23 已补，见 §二 #1 #2）；星图无搜索 / 书签 / 返航；手柄只有扳机 + 握持 |
| **"我在哪"没有连续的位置** | 全项目没有 `UniversalPosition`；位置 = 层级字符串 + （方向, 标量距离）；重启必回太阳系；银河系不可锁定 |
| **验证档位停在模拟器** | 渲染 / 地形 / 跃迁全链路没有真机数据；性能预算多为几何估算 |

一句话：**能演示"一段"，不能支撑"一局"**——缺的是存档、返航、可设置、可读状态这四类"把能力交给玩家"的东西。

---

## 二、按模块的缺口清单（工程分级，排期见 §五）

分级口径（**仅作工作量参考**）：**P0 = 不补则核心循环不成立**；**P1 = 玩家能感知到"做不了"**；**P2 = 打磨**。
按原则的排期与"违反原则 1 优先"的判定见 §五。

| # | 分级 | 模块 | 缺口 | 证据 |
| --- | --- | --- | --- | --- |
| 1 | P0 | `window` | ~~舷窗全部状态只在内存，重启全丢；无序列化、无版本迁移~~ **已修（2026-11-23，`P3-C1`）**：`PortholeSnapshot` v1 整份存档（版本 / 截断 / NaN / 重复 id 一律拒绝回默认）+ 先恢复再装默认窗；**真正的空间锚点仍未做**（现存平面 id + 平面坐标） | `window/session/PortholeRegistryCodec.kt`、`platform/PortholeStore.kt`；模拟器 `force-stop` 重启逐项读回一致 |
| 2 | P0 | `window` | ~~不能移动 / 换墙 / 删除真实窗；`translate()` 零调用、`attachToWall` 仅单测~~ **已修（2026-11-23，`P3-C1`）**：`moveWindow` / `attachWindowTo` / `deleteWindow` + 平板操作卡 + `porthole` 调试指令；**3D 抓取拖动仍未做** | `window/session/PortholeEditSession.kt`、`window/session/PortholeWallOptions.kt`；模拟器 `attach 1 back` → `后墙(15696682)` |
| 3 | P0 | `room` + `tablet` | ~~无墙 / 无权限时编辑器永久"正在扫描"，无错误态 / 重试 / 替代房间；串行最坏约 36 s~~ **已修（2026-11-23，`P3-C2`）**：`RoomScanPhase` 四态 + 失败态两个出口（重扫 / 演示房间）+ 演示房间不读不写存档；重试走 `roomScanRetryToken` 重跑扫描。**`NO_WALL` 只有 JVM 覆盖**（模拟器房间写死，每种内置场景都有可承载墙） | `room/RoomScanStatus.kt`、`room/DemoRoom.kt`、`room/adapter/RoomScanSources.kt`、`tablet/PortholeEditorHost.kt`、`window/pages/ScanGateCopy.kt`；模拟器 `pm revoke` → `相位=NO_PERMISSION 出口=重新扫描,演示房间` → `pm grant` + `room retry` → `READY 墙=11` |
| 4 | P0 | `autopilot` | 航点只能由调试指令 `route start` 设置；无 UI、无持久化、无增删改 | `tablet/flight/FlightAppScreen.kt:1032-1060`；`autopilot/RoutePlan.kt:36-43` |
| 5 | P0 | `autopilot` | 航段之间是传送（`installDebugLand` 摆到 150 m），跨系 / 系内超巡未接进航线 | `PortholeEditorHost.kt:6173-6185`；`docs/changes/2026-11-22-autopilot-route-runner.md:15-17` |
| 6 | P0 | `autopilot` | 停靠"输入全锁"是假的：`DockedInputGate` 全项目零调用，日志却打印"输入全锁" | `autopilot/DockedInputGate.kt:15`；`PortholeEditorHost.kt:6586` |
| 7 | P0 | `warp` | 窗口到期直接 `ARRIVED`，设计要求的 `PASSED_BY` 飞越未实现（全项目无该符号） | `warp/WarpTransit.kt:471-480` |
| 8 | P0 | `starmap` | 银河系不是跃迁目标，原点群锁定返回 null → **离开后无法返航** | `universe/HomeGalaxy.kt:18-26`；`starmap/StarMapTargets.kt:56-59` |
| 9 | P1 | `flight` / `platform` | 船位与进度不持久化，重启固定回银河系 + 太阳系 | `PortholeEditorHost.kt:5226`；`platform/CabinLayoutStore.kt` 无位置字段 |
| 10 | P1 | `math` / `navigation` / `surface` | 体固系按"是不是真实地球"分叉：T1/T2 非地球走天球系，T3 走体固系；无跨带一致性测试 | `porthole/PortholeSpace.kt:3573,4125` |
| 11 | P1 | `navigation` / `celestial` | 天体运动全静态：行星位置由 `systemId.hashCode()` 抖动、卫星固定偏移；开普勒实现只被测试引用 | `navigation/SystemSkyFromCruise.kt:104-109,461-474`；`celestial/orbit/` |
| 12 | P1 | `autopilot` | `SCAN` 不可达：入口要求 `canLand`，进去必 READY → 不会横向找点，只能落"天生 READY"的坐标 | `PortholeEditorHost.kt:6426`；`autopilot/SurfaceApproach.kt:222-241` |
| 13 | P1 | `autopilot` | `DESCENDING` / `TAKING_OFF` 无超时；在虚空里启动航线永久停在 `NEED_PLACE` | `autopilot/RouteRunner.kt:148-167`；`PortholeEditorHost.kt:9777-9784` |
| 14 | P1 | `autopilot` | `noteSiteAssessment` 先改阶段再调产品；产品拒绝后不重试，原因错记为 `SCAN_TIMEOUT` | `autopilot/RouteRunner.kt:122-126`；`PortholeEditorHost.kt:6213-6261` |
| 15 | P1 | `autopilot` | `cancelLanding` 无 `DOCKED` 守卫 → `route stop` 造成 `surfaceMode=FLIGHT` + 阶段仍 `DOCKED` | `PortholeEditorHost.kt:6481-6487` |
| 16 | P1 | `hud` / `tablet` | 航线进度、跳过原因零玩家侧反馈；HUD 右下 `AUXILIARY` 恒为"占位" | `hud/HudDeckContent.kt:118-121`；`PortholeEditorHost.kt:6058-6070` |
| 17 | P1 | `surface` | T3 片元无 albedo / DEM 端口，真实度被 625 顶点限制；裙边从未启用、接缝无测试 | `editor-asset/.../terrainChunk.glsl:1-27`；`surface/TerrainChunkMesh.kt:165` |
| 18 | P1 | `universe` / `surface` | T0 除地球外共用"中心对称灰面"图集，气巨也没有条带；`ICE` 预置不可达 | `porthole/PortholeSpace.kt:3310-3312`；`surface/PlanetAppearanceSource.kt:52-60` |
| 19 | P1 | `surface` / `celestial` | 所有天体共用一套 15 段 fBm，无地貌类型（陨石坑 / 峡谷 / 火山 / 沙丘） | `celestial/terrain/SurfaceTerrain.kt:448-466` |
| 20 | P1 | `starmap` | 无搜索 / 书签 / 历史 / 航线 / 距离读数；38 053 群只能手拖。**2026-11-23 已修搜索 / 书签 / 历史 / 距离与 ETA**（航线属 C3 已修），见 [修改报告](../changes/2026-11-23-starmap-search-bookmarks-eta.md) | `starmap/StarMapControls.kt:29-194`；`starmap/StarMapSearch.kt` |
| 21 | P1 | `starmap` | ~~真实数据只到"群"~~ → **2026-11-24 复核：许可可用（ApJ CC BY 4.0，署名即可商用）；深度下界是"单个星系"**（同目录 `table2` 55 877 颗，带 `1PGC` 归属与距离，未接入）；`table2` 以下（形态 / 光度 / 恒星 / 行星）确实没有真实数据；`Ngal=1` 的群占 85.5% ⇒ 现"每群 1 个中心星系"对多数群成立。**外圈 2.52 Gly 以外写死不扩**（无第二份全天群级星表）。星图上不可区分一层已由 #21b 修（2026-11-23） | `app/src/main/assets/starmap/SOURCE.md`；[修改报告](../changes/2026-11-24-star-catalog-license-and-depth.md) |
| 22 | P1 | `warp` | 抵达预加载无超时，门可能无限等；天图烘失败保留旧星系底图 | `warp/WarpTransit.kt:487-495`；`universe/GalaxySkyTextureCache.kt:35-38` |
| 23 | P1 | `warp` / `flight` | 越界档冲过航点只清目标的规则被 `overdrive = false` 关闭 | `flight/FlightSession.kt:2123` |
| 24 | P1 | `hud` / `navsphere` | 导航球只喂 1 个目标且强锁恒真；多目标无重叠避让 | `PortholeEditorHost.kt:7060-7079` |
| 25 | P1 | `tablet` | 手柄只有扳机 + 握持；摇杆 / ABXY / 震动 / 键位说明全无；左手柄从不读 | `hud/adapter/ControllerRaySource.kt:88-140` |
| 26 | P2 | `settings` | ~~缺音量 / 语言 / 操作说明 / 舒适度（vignette）/ 字号 / 画质预设 / 地平线~~ → **2026-11-23 已补四项**（`P3-C7`）：画质预设 / 平板字号 / 天体视界圈显示开关 / 操作说明页；**音量 / 语言 / 舒适暗角有意不做**（零音频、属 `P3-C8`、无后期管线），理由见 [修改报告](../changes/2026-11-23-settings-completion.md) §5 | `settings/GraphicsPreset.kt` · `settings/TabletTextScaleSettings.kt` · `settings/WorldHorizonRingSettings.kt` · `tablet/help/HelpAppScreen.kt` · `tablet/settings/SettingsAppScreen.kt` |
| 27 | P2 | `content` / `design` | ~~文案硬编码中文（`strings.xml` 仅 3 条），无本地化~~ → **2026-11-23 收口**（`P3-C8` + `P3-C8b` + `P3-C8c`）：平板**静态界面文案**抽到 `values/strings.xml`（~200 条）并配 `values-en/`，设置页新增「语言」组、`TabletShell` 供 `localizedContext`（不重启即切换，冷启回读）；**领域读数**（遥测 / 降落 / 航线 / 星图 / 导航锁定）改为结构化数据 + `readout.ReadoutTexts` 双语，日志与调试回执固定中文；**舱内 HUD 四面板**（标题 / 行标签 / 航线行 / 行星行 / 离面高度 / 中心天体类型）跟界面语言，英文取 3–4 字符缩写以守住行宽，缓存键补语言保证切语言当帧失效。**专名走显示层映射**（`P3-C8d`，同日）：`ReadoutTexts.displayName` 把 `水星` → `Mercury`、`星系群 PGC 1014` → `cluster PGC 1014`、`(虚拟)未知行星-…` → `(virtual) unknown planet-…`，而 `Planet.name` / `StarMapTargets.name` 与 `WarpTarget.id` **不动**（存档、航线草稿、`StarMapSearch` 输入、锁定匹配仍用数据名）；HUD 四面板、导航锁定读数、行星行、航线行、星图行与准星读数都接上这一层。**仍未做**：触摸端字母键盘（星图搜索区是数字键盘，标签回填只服务调试通道 / 将来的文本输入）。**2026-11-24 补齐尾项**（`P3-C8e`）：桌边触摸面板（`StarMapTabletPanel`）六处文案与状态行改由 `ReadoutTexts` 出、`StarMapControls.notice` / `StarMapSandboxHost.status` 改成结构化 `StarMapMessage`（25 变体，日志与调试回执固定中文）、语言经 `StarMapSandboxHost.panelTexts` 进单独组合的面板（重新登记不会重跑登记 lambda），`StarMapSearch` 接受列表标签原样回填（`· 星系` / `· 行星系 #4` / `· galaxy` / `· planetary system #4`）。见 [静态文案报告](../changes/2026-11-23-ui-localization.md) / [领域读数报告](../changes/2026-11-23-readout-localization.md) / [HUD 面板报告](../changes/2026-11-23-hud-deck-localization.md) / [专名报告](../changes/2026-11-23-proper-name-localization.md) / [星图面板报告](../changes/2026-11-24-starmap-panel-localization.md) | `res/values/strings.xml` · `res/values-en/strings.xml` · `settings/AppLanguageSettings.kt` · `tablet/ui/UiStrings.kt` · `readout/ReadoutTexts.kt` · `readout/StarMapMessage.kt` · `tablet/ui/LocalReadoutTexts.kt` · `hud/HudDeckContent.kt` · `starmap/adapter/StarMapTabletPanel.kt` · `starmap/StarMapSearch.kt` |
| 28 | P2 | `surface` | 气巨 / 恒星 / 黑洞"可降落 + 平坦伪高度场"~~未实现~~ → **2026-11-23 已补**：气巨 / 冰巨 / 恒星 / 中子星 / 白矮星走 `TerrainHeightField.flat`（`FlatTerrainRelief`），T3 对非岩质仍正确退回 T2；黑洞因地面画面未定暂不开放（`PlanetLanding.centerProfileOf` 返回 `null`） | `PortholeEditorHost.kt:4620-4700`；`universe/PlanetLanding.kt` `centerProfileOf` |
| 29 | P2 | `surface` | 无行走 / 无地表物体放置 / 无刚体；碰撞是解析高度场扫掠 | `surface/SurfaceContact.kt:18-38` |
| 30 | P2 | `window` | ~~编辑无撤销 / 重做；融合后重心出墙 → `host=null` 悬空窗~~ → **2026-11-24 已收口（`P4-D1`）**：`PortholeEditHistory` 快照栈（容量 50）+ 平板「保存与融合」页撤销 / 重做 + `porthole undo\|redo`；融合重心出墙改成 `MergeRefusal.CENTROID_OUT_OF_WALL` 拒绝（ADR-0006 D10 修订），不再产出悬空窗。模拟器 20 次编辑 undo / redo 逐位回读；拒绝分支 JVM 锁住，模拟器 UI 路径未走 | `window/session/PortholeEditHistory.kt`；`window/session/MergePlanner.kt` |
| 31 | P2 | `window` | ~~尺寸上限半径 0.6 m；叠加每块右移 0.18 m、无夹取、无数量上限~~ → **2026-11-24 已收口（`P4-D2`）**：尺寸区间（外接半径 0.10–0.60 m）下沉为 `window/model/PortholeShapeLimits.kt`，三个写入入口统一夹取（凸包豁免）；`MAX_SHAPES_PER_WINDOW = 6`（并集实测：6 个 96 段圆 9.94 ms vs 12 个 25.70 ms，16 ms 预算）；叠加落点由 `StackPlacement.stackedShapeCenterM` 夹到「整块图元在墙内」，放不下返回 `null` 并提示；`addShape` 返回 `AddShapeResult`；`porthole stack <n>` 模拟器实测 6 块止步 | `window/model/PortholeShapeLimits.kt`；`window/session/StackPlacement.kt` |
| 32 | P2 | `room` | ~~桌面 / 床面明确不承载舷窗；斜墙无 45° 阈值；`DOOR/WINDOW` 被当墙~~ → **2026-11-24 已收口（`P4-D3`）**：判定集中到 `room/HostSurfaceRules.kt`（纯函数）；语义白名单 `WALL`/`UNKNOWN`/`NONE` 之外的 `DOOR`/`WINDOW`/家具一律 `NOT_STRUCTURAL`；墙 `\|n.y\| ≤ 0.7071`、水平面 `≥ 0.7071`，越界 `TOO_OBLIQUE`；高度相对最低地板（`FLOOR_LEVEL_BAND_M = 0.20` / `CEILING_MIN_HEADROOM_M = 1.80`）排除桌面床面；`RoomScanStatus` 只认 `hostWalls()`、恢复布置按准入面表 `reconcileHosts`（装过门的窗会转悬浮）。模拟器 `room surfaces` ⇒ `墙 11→准入 11`、`地板基准=0.39m`；JVM `HostSurfaceRulesTest` 23 例。**门 / 坡面 / 家具分支在模拟器不可达**（房间 11 面全是竖直 `WALL`/`UNKNOWN`，无家具候选） | `room/HostSurfaceRules.kt`；`room/RoomScan.kt`；`room/adapter/MeshRoomScan.kt`；`window/render/RoomSurfaceFrames.kt` |
| 33 | P2 | 多处 | AU / ly 常量四处重复、`AU_PER_LY` 只有 5 位有效数字；调试 `land` 用 ±180、读数用 0–360 | 见 §三.1 |
| 34 | P2 | 组合根 | ~~`PortholeScene` 监听器不摘、`destroy()` 无调用；宿主 `dispose()` 不清 `routeRunner`~~ → **2026-11-24 已收口（`P4-D4`）**：订阅抽成 `window/session/PortholeRegistrySubscription.kt`（`subscribe` 幂等 / 换表先摘旧 / `detach` 幂等）；`PortholeScene` 增加 `detach()`，`destroy()` 内部先摘监听；`PortholeEditorState.detach()` 摘掉面板自己那条；组合根重建场景按「旧场景 `destroy()` → 旧 `space.dispose()` → 旧面板 `detach()`」收尾，`dispose()` 同样收尾；`PortholeRegistry.listenerCount` + `porthole list` 的 `监听=N`。模拟器 `room retry` ×3 与 `room demo → retry` 后恒 `监听=3`、每次重建只入队 1 扇窗。**`routeRunner` 一项是旧账**：字段现名 `routeDirector`，`dispose()` 早已 `stop() + null` | `window/session/PortholeRegistrySubscription.kt`；`window/session/PortholeRegistry.kt`；`window/render/PortholeScene.kt`；`window/editing/PortholeEditorState.kt`；`tablet/PortholeEditorHost.kt` |
| **35** | **P1** | `atmosphere` / `surface` | ~~**气态行星画面细节不足**（2026-11-23 负责人验收「细节不够，看起来很差」）~~ → **①②③④ 已于 2026-11-30 收口（`P2-B9`）**：涟漪四档物理波长 + 屏幕 LOD、云团逐团明暗、尺度只由眼高决定、天气场（风 + 行波 + 涡旋）随 `timeSeconds` 演化。**剩余**：GPU 着色器无时间端口（真机高空走 GPU 时静止）、雷暴 / 闪电未做 | `.tmp-shots/gg-jup-5m.png` / `gg-nep-5m.png`；`atmosphere/GasGiantSeaSkin.kt`、`atmosphere/GasGiantWeather.kt`；[修改报告](../changes/2026-11-30-gas-giant-weather-evolution.md) |
| **36** | **P2** | `atmosphere` / `landing` / `egress` | **气巨「下降过程」没有场景描述**（2026-11-30 审计新增）：需求与设计只规定了"停在流体层顶时看到什么"，没有 45 km → 22 km（云底）→ 200 m → 5 m 的逐高度画面口径。因为天空是不透明云墙，实测木星 45 km 与 3 km 的窗区 `mean\|d\|` 只有 **2.5/255** —— 下降没有任何观感进度；`SHELL ≤ 40 km` 闸也没生效（喂泵高度恒 `+∞`），所以"从球外进到云里"连硬切都没有、只有静止。附带：出舱要求 T3 交接单，而气巨永不到 T3 ⇒ 实际**出不去舱**，文档却只写了"平坦伪高度场用 `contactHeightM`" | 模拟器木星 45 km / 30 km / 3 km 三帧（`gg-alt45km/30km/3km.png`）；`surface gpu` 在 45 km 仍 `T2=激活 四边形=可见`；`tablet/PortholeEditorHost.currentEgressAvailability` + `egress/EgressGate.kt`；建议计划项 `P2-B10` |

---

## 三、四条重点链路

### 3.1 坐标：定义自洽，装配层分叉

**做对了的部分**

- 经纬度只有一份权威实现：极轴 `+Y`、本初子午线 `+Z`、纬度 `asin`、经度 `[0,360)`（`navigation/SurfaceGeography.kt:63-130`），与 `skin/EarthSkin.kt:254-263` 往返有测试锁。
- 立方球地址与 ENU 同向（`surface/TerrainChunkKey.kt:146-158`），地址纯函数、可 JVM 测。
- 角径一律 `asin(R/d)`，深度压缩保角径，有测试（`universe/CelestialDepthCompressionTest.kt`）。
- 星图三层固定旋转常数与文档一致（`starmap/ChartDirection.kt:40-130`）。

**缺口**

| 项 | 内容 | 证据 |
| --- | --- | --- |
| 无全局位置 | ADR-0003 的 `UniversalPosition` / `BodyAddress` / `SectorKey` / `nearestGalaxyOf` **代码里不存在**；"我在哪"= 层级字符串 + （方向, 标量距离） | `docs/architecture/ADR-0003-space-scale-and-coordinates.md:65-111`；`universe/WarpTarget.kt:122-153` |
| 体固系分叉 | T0 体固 / T1 非地球天球 / T2 非地球天球 / T3 体固；判定挂在 `useEarthSkin` 上 | `porthole/PortholeSpace.kt:3573,4125` |
| 共用一个体固系 | `SkyToBodyFrame.up = 黄道法线`、`+Z = 到站船头`；"每颗行星自己的自转轴"不存在 | `math/SkyToBodyFrame.kt:35-60`；`navigation/SurfaceGeography.kt:60` |
| 极区退化三套阈值 | `SurfaceGeo` 0.9995（1.8°）/ `PhaseBasis` 0.97（14.1°）/ `SkyToBodyFrame` 45°；75.9°–88.2° 区间两者东向不一致 | `navigation/SurfaceGeography.kt:72,86-98`；`math/PhaseBasis.kt:86-112`；`math/SkyToBodyFrame.kt:51-57` |
| 同名异量纲 | `SurfaceGeo.directionOf(度)` 与 `SurfaceFrame.directionOf(弧度)` 同名同参数数 | `navigation/SurfaceGeography.kt:186`；`surface/SurfaceFrame.kt:88` |
| 反向换算缺失 | 有"经纬→方向"和"方向→经纬"，没有"体位置（米）→ 经纬高" | 需在 `SurfaceGeo` 补 `sampleOf(bodyPositionM, radiusM)` |
| 远距 Float | `SystemSkyFromCruise.bodiesOf` 在 Float AU 里相减再算距离与角径；1 AU 处 ULP ≈ 9 km | `navigation/SystemSkyFromCruise.kt:233-239,405-412` |
| 常量重复 | `KM_PER_AU` 四处；`AU_PER_LY = 63241.0` 只有 5 位有效数字 | `math/AstronomicalUnit.kt:22`；`surface/SurfaceProximity.kt:45`；`navigation/FlightTelemetry.kt:489`；`starmap/StarMapScale.kt:35` |

**最关键的一条**：加一条跨带一致性 JVM 用例（同一 `(φ,λ)` 在 T0/T1/T2/T3 必须同向），不需要改产品代码就能把 §二 #10 从"隐患"变成红灯。

> **2026-11-22 更新**：「体固系分叉」与「极区退化三套阈值」两条已修 —— 判定改为
> `surface/SurfaceBandBodyFrame.bodyFrameFor(band, frame)`（只按档位），阈值合并为
> `math/PoleGuard.PARALLEL_DOT`。红灯数字（程序化天体四档点积 −1.0、76.5° 东向夹角 126.2°）
> 与复测见 [BUG-0171](../bugs/BUG-0171-cross-band-body-frame-fork.md)。其余各行仍按本表。

### 3.2 自动驾驶：只有"自动起降"，没有"自动飞过去"

**执行链现状**

| 阶段 | 出口 | 超时 | 缺失 |
| --- | --- | --- | --- |
| `NEED_PLACE` | `installDebugLand` 摆到 150 m | 无 | 摆位会强制 `SUBLIGHT`、速度归零、姿态复位 |
| `WAITING_SITE` | `canLand` 且天体名匹配 | 30 s（宿主常量） | 不 READY 就只等，不扫描 |
| `DESCENDING` | `SurfaceApproach.isDocked` | 阶段无超时 | 产品拒绝 → 下一帧按"接近取消"跳过 |
| `TAKING_OFF` | `phase == IDLE` | 无 | `requestTakeoff` 三个拒绝分支全静默 |
| `FINISHED` | — | — | 执行器常驻，`route status` 仍显示"运行=true" |

**完备度矩阵**

| 能力 | 判定 | 依据 |
| --- | --- | --- |
| 目标选择 | 半实现（仅手动点平板 / 导航页；航线不写 `warp.target`） | `flight/FlightSession.kt:943-947` |
| 跨行星系航行 | 半实现（机制在，航线不驱动） | `warp/WarpTransit.kt:632-643` |
| 系内超巡到目标行星 | 未实现（只有杆位积分 + 接近走廊限速） | `navigation/ApproachCorridor.kt:28-69` |
| 近域逼停 / 高度保持 | 半实现（只有地板救援） | `surface/SurfaceContact.kt:164-166` |
| 地表接近 200 m→5 m | 半实现（摆平 / 下降 / 停靠真做了；扫描不可达） | `autopilot/SurfaceApproach.kt:178-290` |
| 起飞 5 m→100 m | 半实现（能飞，但之后是传送） | 同上 |
| 航线队列 / 循环 / 返航 | 未实现 | `autopilot/RouteProgress.kt` 单向游标 |
| 避障 / 燃料 / 重试 | 未实现 | `autopilot/RouteRunner.kt:138-142,178-196` |
| 停靠输入锁 | 未实现（纯类完整、零接线） | `autopilot/DockedInputGate.kt:32-96` |

**测试缺口**：`RouteRunner` 有 8 条用例，但 `PortholeEditorHost.advanceRoute` 的任何一条分支都没有测试——把接线写错不会变红。`DockedInputGateTest` 全绿但产品无人调用，属于"假信心"。

**按第一性原理的定性**：这一段不是"缺功能"，而是**驱动模型不合法**——
自动执行器通过宿主内部函数直达结果，其中"摆到 150 m"是跳变（§四 判据：中间帧看不出"船在飞"）。
所以"自动航线已打通"只能写成"**调试摆位 + 产品起降**已打通"。
地表接近的逐帧垂直剖面属于**允许的连续运动学控制**（时间连续、仍受限速与判定约束），不在此列。

### 3.3 天体外观与地形：远处靠一张灰球，近处靠一套噪声

| 链路 | 真实度 |
| --- | --- |
| 目录 / 平衡温度 | 公式真实；反照率是类别常量 |
| 气候档 | 4 档常量阈值（260 K / 180 K / 重力 18） |
| 外观配方 | 6 种预置色板；`ICE` 不可达 |
| T0 圆面 | 除地球外共用一张中心对称灰面；气巨无条带 |
| T1 球面代理 | 顶点色；只有地球接真实反照率 |
| T2 窗面 | 色板 + 程序化细节；高程真实只限地球；**无 albedo 纹理端口** |
| T3 地形 | 625 顶点/块；地球接真实 DEM + 反照率；片元无贴图端口 |
| T4 | 无独立视觉，`SurfaceBand` 枚举不被主渲染读 |

**地形**

- ~~只有一套 15 段 fBm（2,800 km → 0.035 m），振幅两档（行星 6 km / 卫星 3 km），无地貌类型。~~
  **2026-11-23 已补（`P2-B5`）**：四类地貌成形器（坑 / 谷 / 锥 / 丘）按气候档叠加在程序化途径上，
  `[地貌巡测]` 给出每类的覆盖 / 峰 / 谷 / 糙度。**剩下的缺口**：四类公式没有进 GPU 着色器
  （`planetSurface.glsl`），所以 `supportsGpuPath` 用一条闸门把"地貌还看得见"的整段接近走廊
  压在 CPU 光栅上（火星 300 km 实测 `t2Raster=136 ms`）⇒ 收尾项 `P2-B5b`。
- 裙边代码存在但~~产品路径从未 `skirt=true`~~ **2026-11-22 起已开**（`P2-B3`），跨级接缝无测试。
- T3 槽位是 36（4 环 × 3×3），不是 9；9 是接管门槛。生成失败 60 tick 重试，已上屏不足 9 块继续画 T1/T2。
- 碰撞是解析高度场扫掠，无刚体；无行走、无放置。

**大气 / 云 / 昼夜**

- 散射系数硬编码氮气；天空色只有 4 档；云壳高度固定 2/6/9/13 km。
- 无逐天体大气标高 / 成分；无夜灯 / 极光 / 闪电 / 季节；行星无轴倾角。

**气巨 / 冰巨（2026-11-23 重做，缺口 #35）**：结构已按负责人口径成立 ——
表面 100% 液态**光谱海**（种子选色 + 45 m 解析涟漪 + 900 m 距离雾）、天空是**完全不透明云墙**、
任意高度都有**贴身云团**（84 m 格 × 26–62 m 半径，锚在眼位）。但**细节不足**：
同高度窗面 `p95 − p50 ≈ 10/255`、相邻像素差 ≈ 0.5，涟漪落到亚像素、云团没有轮廓；
无风 / 无演化 / 无雷暴，云团尺度不随天体半径（11 R⊕ vs 3.9 R⊕）自适应。
细节项记为缺口 **#35 → `P2-B9`**，本轮**不处理**（负责人 2026-11-23 明确「先不做处理，记录为缺口项」）。

**验证档位**：T3 装配 90 ms/槽、9 块 4.5 s 是模拟器数字；T1 细分 4 / 5 级是几何估算。**渲染与地形没有任何真机数据**。

### 3.4 星图与跃迁：能看能锁，不能检索不能返航

**覆盖**

| 层 | 数据 | 数量 |
| --- | --- | --- |
| 群 | Cosmicflows-4 | 38 053（星图只画 800） |
| 中心星系 / 行星系 | 程序化（每群 1 + 8） | 真实成员星系在 `J/ApJ/944/94/table2`（55 877 颗，未接入，见 `P4-D5a`） |
| 恒星 / 行星 | 程序化 | 每系 1–3 恒星、4–6 行星 |
| 类星体 | Quaia | 755 850（不是目标） |

**交互**：缩放 / 平移 / 旋转 / 锁定 / 定位 / 复位已实现；搜索、书签、历史、航线、多选、距离读数、返航**均无**。星图层级是 3 级（群 / 星系 / 行星系），文档仍写四级。

**跃迁链路**：锁定 → 0.6 s 对准 → 3 s 充能 → 巡航 → 10–100 s 逼近 + 5–10 s 表演 → 5 s 距离降档 → 10 s 窗口 → 停靠（60° 全角）。主体已接线。

**缺口**

| 项 | 内容 | 证据 |
| --- | --- | --- |
| `PASSED_BY` 缺失 | 窗口到期无条件 `ARRIVED`；设计承诺"未拉杆则飞越"未实现 | `warp/WarpTransit.kt:471-480` |
| 越界规则被关 | 生产调用硬编码 `overdrive = false`，`OVERSHOOT` 到不了 | `flight/FlightSession.kt:2123` |
| 返航 | 银河系不在目标表；原点群 `clusterTargetOf` 返回 null | `universe/HomeGalaxy.kt:18-26`；`starmap/StarMapTargets.kt:56-59` |
| 位置不持久化 | 启动固定 `WarpLocation(HomeGalaxy, SolarSystem)` | `PortholeEditorHost.kt:5226` |
| 预加载无超时 | 门可能无限等 | `warp/WarpTransit.kt:487-495` |
| 射程无运行时校验 | `MAX_JUMP_LIGHT_YEARS` 只被测试引用 | `starmap/StarMapTargets.kt:45-49` |
| 天图失败 | 保留旧底图，可能"窗外不是这里" | `universe/GalaxySkyTextureCache.kt:35-38` |
| 成本 | 无燃料 / 护盾 / 失败态（设计如此），只有时间成本 | `docs/design/navigation.md:50-66` |

### 3.5 舱内与交互（补充审查）

| 项 | 缺口 |
| --- | --- |
| 舷窗编辑 | 六页闭环可用；~~无持久化、无移动 / 换墙 / 删除真实窗~~ **2026-11-23 已补（`P3-C1`）**：整份布置存档 + 移动 / 换墙 / 删除（平板按钮 + `porthole` 调试指令）。~~无撤销 / 重做~~ **2026-11-24 已补（`P4-D1`）**：`PortholeEditHistory` 快照栈 + 撤销 / 重做按钮 + 调试指令；融合重心出墙改拒绝。**仍缺**：3D 抓取拖动、空间锚点存档 |
| 房间扫描 | 失败终点是"什么都不做"；无错误态 / 重试 / 虚拟房间；桌面不承载舷窗 |
| HUD | 缺姿态 / 航线 / ETA / 抵达行；AUX 恒占位 |
| 导航球 | 逻辑支持多目标，产品只喂 1 个；无重叠避让 |
| 平板 | 4 个 App；飞行页无航线卡；无文字输入 / IME（搜索做不了） |
| 设置 | ~~无音量 / 语言 / 操作说明 / 舒适度 / 字号 / 画质预设~~ **2026-11-23 已补（`P3-C7` + `P3-C8`）**：画质预设（流程 / 标准 / 精细，由 `SkyQuality` + 注视分区**派生**，不另存状态）、字号三档（`TabletTextScale` 只缩放 `sp`，`dp` 布局不动）、天体视界圈显示开关（只关画线，限速与退巡航不变）、操作说明页（六类分栏，入口在设置页「帮助」组）、**语言（中文 / English，切换不重启、冷启回读）**。**仍缺（有意不做，理由已定）**：音量（项目零音频，做了也是假控件）、舒适暗角（无主画面后处理管线，见 `gpu-dual-path.mdc`） |
| 输入 | 只有扳机 + 握持；无摇杆 / ABXY / 震动 / 重绑定；左手柄从不读 |
| 本地化 | ~~`strings.xml` 3 条，其余硬编码中文~~ → **平板静态界面文案已双语**（`values/` + `values-en/`）+ **领域读数已结构化并双语**（`readout` 包，日志固定中文）+ **舱内 HUD 四面板已双语**（`P3-C8c`）+ **专名已走显示层映射**（`P3-C8d`：`displayName` 只在渲染时译，数据名 / id 不动）+ **星图桌边面板与状态行已双语、列表标签可回填搜索**（`P3-C8e`）；触摸端字母键盘仍不做 |

---

## 四、跨系统的结构性问题

1. **"能力已写、接线未做"是主要浪费来源**
   `DockedInputGate`、`RoutePlan.encode`、T3 `skirt`、`SurfaceApproach.SCAN`、`PhaseBasis` 与 `SurfaceGeo` 的合并都属此类。共同症状是"文档/日志宣称有，玩家摸不到"。

2. **没有"存档"这个概念**
   舷窗、船位、锁定目标、航线、HUD 摆位全部内存态。`docs/design/throttle-tiers-and-warp.md:882` 写了"存档要能还原"，但没有实现。

3. **没有"位置"这个类型**
   四个互不通话的量（`positionMeters` Float 里程、`SystemCruiseState` Double AU、`SurfaceFrame.anchorPositionM`、`WarpLocation` 字符串）拼出"我在哪"。这是返航、半路跳出、最近星系读数全部做不了的根因。

4. **验证档位停滞在模拟器**
   渲染 / 地形 / 跃迁全链路没有真机数据；组合根 1.4 万行 + 15 组双向依赖（见 `architecture-audit-2026-11-21.md`）会让每次接线都更贵。

5. **文档漂移集中在"档位 / 星图层级 / 已实现口径"**
   文档仍写五档（代码 10 档）、四级星图（代码 3 级）、9 805 目标（代码 8 000）、窗口到期 `PASSED_BY`（代码 `ARRIVED`）、`DOCKED` 输入全锁（代码未接线）。这类漂移会让下一次决策建立在错误前提上。

6. **自动驾驶的驱动模型与第一性原理冲突（2026-11-22 新增判断）**
   `RouteRunner` 通过宿主内部函数驱动，其中 `installDebugLand` 是**跳变**。
   按 [`first-principles.mdc`](../../.cursor/rules/first-principles.mdc) §四，这属于"直接设定位置"。
   这不是"可接受的简化"，而是**让原则 1 无法验证**：过程被跳过，就没有过程可验，
   于是"自动降落成功"这句话既不能证明飞控对、也不能证明判定对。
   结论：**先抽"飞船操作接口"契约（§5.0），再谈航线完备度**；
   在契约落地前，任何"航线已打通"的结论都只能写成"调试摆位打通"。

---

## 五、按原则重排的路线图

### 5.0 第零步：先立"飞船操作接口"契约（原则 1 与原则 3 的交汇点）

**这一步不写新玩法，只抽契约**，因为它是后面所有 P1 工作的前提：

- 现状：`RouteRunner` 通过宿主内部函数 `requestLanding` / `requestTakeoff` / `installDebugLand` 驱动，
  其中 `installDebugLand` 是**跳变**——按 §四 判据看，中间帧看不出"船在飞"。
- 目标：抽出"操作意图"契约（姿态 / 推力 / 档位 / 锁定 / 降落 / 起飞），
  自动驾驶与触摸轮盘、手柄、未来的虚拟操纵杆**都是它的生产者**；
  自动驾驶只发意图，由飞控消费，接受限速、判定、档位门槛。
- 判据：`autopilot` 包不再出现"摆位"调用；把 `installDebugLand` 从航段实现里移除后，
  航线仍能跑通（只是变慢、会失败）——失败是正确结果，不是缺陷。

### 5.1 第一批：原则 1（模拟效果）——把"过程"补回来

按"违反了原则 1 就不能拖"的口径，这一批全部是最高级：

| # | 任务 | 命中判据 | 证据 |
| --- | --- | --- | --- |
| A1 | 抽 `ShipCommand` 契约，`RouteRunner` 改发意图 | §四 硬约束 | §二 #5、#6 |
| A2 | 航段改为真实到达：锁定 → 档位 → 接近走廊限速 → 视界 → 地表接近 | 巡航飞行 / 无缝降落 | §二 #5 |
| A3 | 接 `DockedInputGate`；`cancelLanding` 加 `DOCKED` 守卫；删掉虚假"输入全锁"日志 | 停靠输入闸（飞控机制） | §二 #6、#15 |
| A4 | `SCAN` 真正可进入；`DESCENDING` / `TAKING_OFF` 加超时；产品拒绝回滚阶段并记真实原因 | 降落四段的失败分支 | §二 #12、#13、#14 |
| A5 | `PASSED_BY` 飞越 + 抵达预加载超时 + 越界档语义拍板 | 跃迁飞行（可中断/有失败） | §二 #7、#22、#23 |
| A6 | 加跨带一致性用例 → 解耦 `useEarthSkin` 与体固系 → 合并极区退化 | 同一片地表 | §二 #10、§三.1 |
| A7 | 位置连续性：`UniversalPosition`（或等价的连续坐标）+ 返航目标 + 船位持久化 | 导航定位 | §二 #8、#9、§三.1 |
| A8 | 天体运动接上时间轴（自转 / 公转相位），或明确"轨道与相位恒定"并删掉开普勒死代码 | 星系结构 / 天体运动 | §二 #11 |
| A9 | 预加载 / 天图失败不保留旧星系底图 | 跃迁收尾一致性 | §二 #22 |
| A10 | 真机测一轮，把"模拟器 / 几何估算"替换成档位 | 判据必须落得下来 | 全文档位 |

**验收口径**：一条自动航线的验收不是"最后到了"，而是过程日志里每一步都按规则发生（§四）。

### 5.2 第二批：原则 2（画面表现）

| # | 任务 | 证据 |
| --- | --- | --- |
| B1 | T0 圆面图集扩槽（气巨条带 / 冰巨 / 荒漠 / 冰质）+ `ICE` 预置可达 | §二 #18 |
| B2 | T1/T2/T3 底色来源统一（先做 T2 的 DEM 主色过渡，再等 albedo 端口） | §二 #10、§三.3 |
| B3 | T3 裙边启用 + 接缝测试（纯 CPU） | §二 #17 |
| B4 | T3 片元 albedo / DEM 端口（GPU + 重建回合，排在 B3 之后） | §二 #17 |
| B5 ✅ | 地貌类型成形器（陨石坑 / 峡谷 / 火山 / 沙丘，纯函数可测） | §二 #19 —— **2026-11-23 完成**：四类方程 + 巡测 + 按气候档组合根；JVM 全绿，模拟器 `[地貌巡测]` 六颗天体非零、`T3 地形接管 在画=36/36`。**"看得出坑"的人眼判据 `未验证`**；收尾项 **B5b**（公式搬进 GPU 着色器，删除闸门） |
| B6 | 逐天体大气 / 云参数（先 CPU 光栅与数据，GPU 后补） | §三.3 |
| B7 ✅ | 气巨 / 恒星 / 黑洞平坦伪高度场（先让"能停"成立） | §二 #28 —— **2026-11-23 完成**：气巨 / 冰巨 / 恒星 / 中子星 / 白矮星 5 m 停靠（模拟器实测太阳 `DOCKED 5.000 m`、`READY`）；黑洞仍不开放（画面口径未定） |
| B8 | 换带过渡复核（淡出 < 上传时间会留黑帧） | §三.3、BUG-0157 |
| **B9** | **气态行星画面细节**（涟漪可辨 / 云团有轮廓 / 风暴与演化 / 云团尺度随天体半径）—— 2026-11-23 负责人验收「细节不够，看起来很差」，**结构已成立、细节未做** | §二 #35 |

### 5.3 第三批：原则 3（交互体验）

| # | 任务 | 备注 |
| --- | --- | --- |
| C1 ✅ | 舷窗持久化 + 移动 / 换墙 / 删除真实窗 | 上一轮曾排为"第一批"；按本规则退到 P3 首位。**2026-11-23 已完成**（见 [修改报告](../changes/2026-11-23-porthole-persistence-and-editing.md)） |
| C2 ✅ | 房间扫描四态 + 重试 + 演示房间；网格先到先建场景 | 失败态也是交互体验。**2026-11-23 已完成**（见 [修改报告](../changes/2026-11-23-room-scan-four-states-and-demo-room.md)）；`NO_WALL` 的 live 触发受模拟器写死房间限制，只有 JVM 覆盖 |
| C3 ✅ | 航线 UI（导航页加入 / 开始 / 停止）+ 航线持久化 | 依赖 A1 的契约。**2026-11-23 已完成**（见 [修改报告](../changes/2026-11-23-route-ui-and-persistence.md)） |
| C4 ✅ | 星图搜索（命中 38 053 群）+ 书签 + 距离 / ETA | **2026-11-23 已完成**（见 [修改报告](../changes/2026-11-23-starmap-search-bookmarks-eta.md)）；搜全量星表、书签 32 / 最近访问 16 落盘、`5.2 百万 ly` 对齐星表 1.6 Mpc。像素 / 人眼判据与面板真实点击未验（KB C13 / C20 / C62） |
| C5 ✅ | HUD 补姿态 / 航线 / 抵达；AUX 接真实内容或删掉 | **2026-11-23 已完成 #16**（`HudRouteReadout`：`FLIGHT` 航线行 + `AUX` 跳过 / 结束行，占位行删除）；**#24 导航球多目标已决定记为待定**（会话只给 1 个锁定目标）。见 [修改报告](../changes/2026-11-23-hud-route-progress.md) |
| C6 ✅（设置部分） | 手柄摇杆 / ABXY / 震动；设置补舒适度 / 字号 / 操作说明 | **2026-11-23 设置部分已完成**：画质预设 / 字号三档 / 视界圈开关 / 操作说明页（见 [修改报告](../changes/2026-11-23-settings-completion.md)）。**手柄部分仍未做**——模拟器不给手柄位姿与按键，只能在真机验（KB C13 / `03-input-modes.md`）；舒适暗角因无后期管线不做 |
| C7 ✅ | **只预留接口**：虚拟操纵杆、全息信息台 | 新增"意图生产者"，不改领域层；**2026-11-23 已完成接口层**（`ShipManeuverMixer` + 11 例，产品生产者 0 个有意），见 [修改报告](../changes/2026-11-23-ship-intent-producers.md) |

> **关于上一轮的选择**：用户此前选的是"第一批 P0：舷窗持久化 + 移动/换墙 + 扫描降级 + 航线 UI + 接停靠锁"。
> 按新规则，其中**接停靠锁（A3）升级为原则 1**，其余退到 P3（C1 / C2 / C3）。
> 如果仍要先做舷窗那批，需要在任务表里明确记录"本批服务原则 3，P1 欠账 A1–A9 仍在"，
> 不许因为做了 P3 就说"最早的问题解决了"。

---

## 六、本次没做的

- 没有编译、没有跑测试、没有起模拟器；所有结论来自静态阅读与 grep
- 没有新增 bug 记录（审查结论不等于已验证缺陷，见文件头）
- 没有评估组合根拆分方案（已在 `architecture-audit-2026-11-21.md` 给出 P0–P3，不重复）
- ~~没有核对 Cosmicflows-4 的 CDS 许可~~ → **2026-11-24 已核（`P4-D5`）**：原刊 ApJ 944, 94 为 CC BY 4.0，
  署名即可商用；同目录 `table2` 给出 55 877 颗群成员星系（未接入），外圈不扩。见
  [修改报告](../changes/2026-11-24-star-catalog-license-and-depth.md)
- **没有按新原则重新审一遍"哪些缺口其实是原则 1 的伪装（画面掩盖模拟）"**——
  例如"用固定晨昏线遮住没有自转""用灰面带遮住没有条带"，这类要等 §5.1 的机制修完再回头筛

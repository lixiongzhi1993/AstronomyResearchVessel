# 架构与耦合审查（2026-11-21）

- 触发：用户 2026-11-21「关注各模块调用关系以及耦合度，关注项目当前架构是否因为开发/改动导致不符合设计规范」
- 审查对象：`app/src/main/java/com/spacetraveler/**`（25 个一级包 / 约 **134 000 行**主源 + 约 250 个测试文件）
- 判据来源：[`modular-decoupling.mdc`](../../.cursor/rules/modular-decoupling.mdc)、
  [`ADR-0008`](../architecture/ADR-0008-domain-sdk-boundary.md)、[`ADR-0003`](../architecture/ADR-0003-space-scale-and-coordinates.md)、
  [`ADR-0022`](../architecture/ADR-0022-gpu-render-share-order.md)、[`docs/index/modules.md`](../index/modules.md)（各包自述契约）
- 本轮不改代码（用户明确「先不修复」），本文件只记结论与整改顺序。

---

## 0. 结论（先看这一段）

**没有失控，但已经越界。** 三条最重要的判断：

1. **SDK 边界（ADR-0008）基本守住了**：全项目有 **60 个"非 `adapter/` 却碰 SDK"的文件**，
   其中 **58 个属于渲染 / 探针 / 壳**（`universe` 根 24、`window/pages` 16、`tablet` 10、`surface/probe` 8），
   真正的错位只有 `navigation/SkyFlightRig.kt` 与 `lighting/SystemLightRig.kt` 两个；
   纯领域包（`flight` / `warp` / `galaxy` / `celestial` / `autopilot` / `starmap` / `skin` / `math`）**零 SDK import**。
   这一条没有因为近期开发而漂移。
2. **真正的漂移在"组合根"与"巨型文件"**：`tablet/PortholeEditorHost.kt` 已经长到
   **14 268 行 / 308 个函数 / 218 个 `private var` / 374 条 import（跨 20+ 个模块）**，
   里面住着飞行 tick、跃迁演出、落地状态机、换天、T3 地形流送、云穹顶、调试分发……
   这已经不是"组合根只装配"，而是**一个 14 k 行的隐式功能模块**。
3. **模块图出现 15 组双向依赖**，其中至少 5 组是**领域/表现反向**：
   `flight ↔ warp`、`surface ↔ tablet`、`starmap ↔ tablet`、`universe ↔ surface`、`navigation ↔ surface`。
   按规则「删掉某个功能模块时，除了组合根，其他模块不需要改」——现在**做不到**：
   删掉 `surface` 会同时打断 `universe`（43 个文件）、`navigation`（2）、`landing`（1）、`tablet`（43）。

一句话：**分层规则守住了 SDK 边界，没守住"能力边界"**；近期加功能的方式是"往组合根 + `universe` 里塞"，
而不是"加文件 + 一行注册"。

> **验收进度（2026-11-21）**：§9 的 P0 / P1 / P2 已落地，逐条结果与依赖变化见
> §12（P0 机械整理）、§13（P1 切领域环）、§14（P2 拆 `porthole`、断 `navigation → porthole`）。
> §0–§11 记录的仍是**整改前**的形态；第 2 条（组合根 14 k 行）与 §14.2 的 `universe ↔ surface` 未处理。

---

## 1. 方法与口径（可复现）

| 量 | 怎么得到 |
| --- | --- |
| 模块行数 | `Get-ChildItem app/src/main/java/com/spacetraveler -Directory` → 递归 `.kt` 行数求和 |
| 依赖矩阵 | 逐文件解析 `^import com.spacetraveler.<module>.`，按源文件所属一级包汇总 |
| 环 | 对矩阵做双向检测（A→B 且 B→A） |
| SDK 泄漏 | `rg "^import com\.pico\.spatial" <包>`，再按路径里有没有 `adapter/` 分类 |
| 单测分布 | `app/src/test/java/com/spacetraveler/<module>` 下 `.kt` 计数 |
| 索引一致性 | `python tools/index/build_index.py --check` ⇒ `索引校验通过`（退出码 0） |

> 口径说明：**行数不是质量指标**，这里只用它判断"一个文件是否承担了多个能力"；
> 判断依据始终是"删掉这个模块，别的模块要不要改"。

---

## 2. 分层与 SDK 边界：这一条基本合规

| 包 | 自述契约（`modules.md`） | 实测 SDK import | 判定 |
| --- | --- | --- | --- |
| `flight` / `warp` / `galaxy` / `celestial` / `autopilot` / `starmap` / `skin` / `math` / `horizon` | 纯领域，禁 SDK | **0** | ✅ 守住 |
| `hud` / `navsphere` / `starmap` / `room` / `landing` / `star` | 纯领域 + `adapter/` 才碰 SDK | 全部落在 `adapter/` | ✅ 守住 |
| `navigation` | 飞行姿态 → 天球渲染 | **1 个非 adapter 文件**：`SkyFlightRig.kt`（`com.pico.spatial.core.math.Quat`） | ⚠️ 位置与契约不符（应是 `navigation/adapter/`） |
| `lighting` | 舱内平行光 | **1 个非 adapter 文件**：`SystemLightRig.kt` | ⚠️ 同上（`adapter/`） |
| `surface` | 地表几何 / 着色 / 流送 | 19 个文件：11 个 `adapter/` + **8 个 `probe/`** | ⚠️ 探针属于取证设施，不该在领域包里 |
| `universe` | 宇宙内容 + 窗外渲染 | **24 个根级文件**碰 SDK（`Starfield` / `SkyDome` / `PortholeSpace` …）+ 10 个 `adapter/` | ⚠️ 契约允许（它是渲染包），但**纯领域与渲染混居**（见 §5） |
| `window` / `tablet` | UI / 渲染 | 16 / 10 个非 adapter 文件 | ✅ 契约允许（表现层） |

**结论**：ADR-0008 的"SDK 类型只在适配层"没有被近期改动破坏；
需要修的只有 2 个"文件放错目录"和 1 组"探针放错包"，属于**机械整理**，不涉及设计。

---

## 3. 模块依赖图：15 组双向依赖

检测到的环共 **15 组**；去掉 `debug ↔ *`（3 组探针常量反向引用）后仍有 **12 组**：

| 环 | 依赖宽度（文件数） | 性质 | 危害 |
| --- | --- | --- | --- |
| `flight ↔ warp` | 18 / 9 | **领域 ↔ 领域** | `warp` 依赖 `flight.TierController`，`flight` 又依赖 `warp.WarpLocation/WarpAim/ArrivalRecord` ⇒ 两包无法独立演进；改一个档位规则要同时看两包 |
| `surface ↔ tablet` | 43 / 7 | **领域 → 组合根（反向）** | `surface/probe/*` 引用 `tablet.HmdPoseSource/HeadPose`；`tablet` 又引用 `surface` 43 个文件 ⇒ 领域包不能脱离壳单独编译/测试 |
| `universe ↔ surface` | 43 / 43 | 渲染 ↔ 领域 | `universe/PlanetLanding.kt` 直接用 `surface.SurfaceProximity`，`surface` 又反向引用 `universe` 的类型；谁都不是"下游" |
| `navigation ↔ surface` | 2 / 5 | 领域 ↔ 领域 | 超巡船位与地表接近共用 `SystemCruiseState` 的语义，但两边各持一半 |
| `starmap ↔ tablet` | 1 / 5 | 领域 → 组合根（反向） | `starmap/adapter` 引用 `tablet.detectPanelDrag`；星图无法脱离平板壳单测 |
| `universe ↔ warp` | 11 / 16 | 渲染 ↔ 领域 | `warp` 拿 `universe` 的星表 / 目标类型 |
| `flight ↔ universe` | 6 / 3 | 领域 ↔ 数据 | `FlightSession` 直接用 `universe` 的天体目录类型 |
| `hud ↔ navigation` | 1 / 1 | 表现 ↔ 领域 | `navigation/NavigationList.kt` 引用 `hud.HudPlanetRow`；`hud` 又引用 `navigation` 的只读导出 |
| `navigation ↔ universe` | 33 / 8 | 领域 ↔ 数据 | 遥测直接吃 `universe` 的星表 / 行星系类型 |
| `starmap ↔ universe` | 6 / 4 | 领域 ↔ 数据 | 星图目标与 `universe` 的星表互相引用 |
| `celestial ↔ universe` | 2 / 4 | 纯领域 ↔ 数据 | 天体外观配方与星表互相引用 |
| `tablet ↔ window` | 21 / 1 | UI ↔ UI | `window/pages/PortholeApp.kt` 引用 `tablet.ui.logPanelSize` |
| `debug ↔ surface/universe/window` | 若干 | 探针常量 | 可接受（编译期 `const`），但生产渲染热路径里也读 `DEBUG_*` |

**被依赖排行**（入度）：`math` 21 → `platform` 13 → **`universe` 11** → `surface` 10 → `flight` 9。
`universe` 已经变成事实上的"共享 hub"：既是数据源（星表 / 行星系），又是渲染宿主（Portal 世界），
还是别人拿工具函数的地方 —— 这是它 27 k 行、94 个文件的根源。

---

## 4. 组合根已经变成"第二套架构"

`app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt`：

| 量 | 数值 |
| --- | --- |
| 行数 | **14 268** |
| 函数 | **308** |
| `private var` 字段 | **218** |
| import | **374 条，来自 20+ 个一级包** |
| 内部还住着 | `AutopilotSegment` / `TierDrillSegment` / `StarPortholeUniverse` / `SurfaceBandGeometry` / `ActivityPoseSample` 五个私有类 |

它同时承担了（按文件内分节注释统计）：

| 能力 | 证据（`PortholeEditorHost.kt` 内出现的引用行数） |
| --- | --- |
| HUD 摆位 / 命中 / 抓球 | 643 行提到 `hud` |
| 跃迁与演出 | 381 行提到 `warp`、375 行提到 `galaxy` |
| 落地 / 地表接近 | 260 行提到 `landing`、238 行提到 `terrain`、56 行提到 `SurfaceApproach/autopilot` |
| 换天 / 天空档 | 57 行提到 `skyProfile/skyRig` |
| 调试指令分发 | 242 行提到 `command` |
| 云 / 穹顶 | 40 行提到 `cloud` |

**这违反的不是"文件太长"，而是三条可判定的规则**：

1. **组合根只装配**：现在 308 个函数里绝大多数是**行为**（tick、状态机、结算），不是装配。
2. **单一所有者**：`FlightSession` 声称是飞行状态唯一所有者，但宿主自己另有
   `landingReading` / `landingTargetTerrain` / `landingTargetCenterAu` / `surfaceMode` / `surfaceContactLatched` /
   `arrivalApproachElapsedSeconds` / `arrivalApproachFarAu` / `appliedSkyProfile` / `proceduralSkyKey` 等
   **成套的并行状态**（218 个字段里，`landing*` 11 个、`terrain*` 11 个、`sky*` 6 个、`warp*` 7 个）。
3. **异步与生命周期**：宿主自己持有 `terrainSurfaceRigBuildScope` / `terrainHorizonScope` 等多个协程作用域，
   作用域与"模块"不对应，删模块时无法保证成对取消。

**为什么会长成这样**：每次加功能（自动降落、T3 地形、体积云、导航球、星图）都需要"把某个模块的输出接到下一帧的决策上"，
而**最省事的位置就是组合根**。没有任何机制阻止它继续长 —— 测试也不在它身上（见 §7）。

---

## 5. `universe` 是第二个巨型文件群

| 文件 | 行数 | 函数 | `private var` |
| --- | --- | --- | --- |
| `universe/PortholeSpace.kt` | **7 801** | **185** | **108** |

它内部同时有：`SkyRig`（天球）、`SurfaceWindowEntry` / `SurfaceRenderTask` / `PendingSurfaceRaster`（地表窗面与 CPU 光栅）、
`ProxyBodySource` / `ProxyFadeState`（球面代理与淡出）、`SkyRingAxis`（天空圈轴）。

**问题不是"渲染代码多"**，而是：

- **同一文件里既有"哪个天体在哪个带"的领域判断，又有 ECS 实体的生命周期**；
- `universe` 根目录 24 个文件直接碰 SDK（`Starfield` / `SkyDome` / `BodyImpostorMesh` …），
  与同包的纯领域文件（`PlanetarySystem` / `ProceduralUniverse` / `SolarSystem`，零 SDK）**混在同一层**；
- 于是"领域包不得被表现层反向依赖"这条在 `universe` 内部失效：领域文件与渲染文件互相引用，
  依赖方向只能靠文件名猜。

---

## 6. 反向依赖（最容易修、也最容易再犯）

| 位置 | 引用了谁 | 应该怎么放 |
| --- | --- | --- |
| `surface/probe/*.kt`（7 个文件） | `tablet.HmdPoseSource` / `tablet.HeadPose` | 探针移到 `debug/`（或 `content/`），领域包只留接口 |
| `starmap/adapter/StarMapTabletPanel.kt` | `tablet.detectPanelDrag` | 手势判定下沉到 `platform` 或 `design`，两边都依赖它 |
| `window/pages/PortholeApp.kt` | `tablet.ui.logPanelSize` | 尺寸常量放 `design/DesignTokens` |
| `navigation/NavigationList.kt` | `hud.HudPlanetRow` | 行数据类下沉到 `math`/`navigation` 自己的契约里，HUD 只做渲染 |
| `navigation/FlightTelemetry.kt` | `landing.LandingReadout` | 遥测只暴露"离地/接触面"数值，不暴露 `landing` 的类型 |
| `surface/probe` + `universe` 根 + `window/pages` | `debug.DEBUG_*` 常量 | 可接受；但 `PortholeSpace` 热路径读 `DEBUG_STAR_DUST_RED_PROBE` 应改为组合根注入 |

---

## 7. 可测性倒挂：逻辑住在不可测的那一侧

| 包 | 主源行数 | 测试文件数 |
| --- | --- | --- |
| `tablet`（含 14 k 行宿主） | 19 287 | **3** |
| `surface` | 19 227 | 57 |
| `universe`（含 7.8 k 行 `PortholeSpace`） | 27 693 | 61 |
| `flight` | 5 560 | 16 |
| `autopilot` | 756 | 5 |

宿主 19 k 行只有 3 个测试文件，而它恰恰是"决策 + 编排"最密集的地方 ⇒
**规则里"能否脱离模拟器测试"这一条在组合根上不成立**。
近期几个 bug（BUG-0157 换带、BUG-0160 两次跳变、BUG-0161 夜面天空）都出现在宿主调度的边界上，
而它们的判据只能靠连拍/人眼 —— 正是"逻辑在不可测侧"的直接代价。

---

## 8. 逐条对照规范

| 规则（原文） | 现状 | 判定 |
| --- | --- | --- |
| 模块按能力切，不按技术层 | 有 `design`（UI 样式）、`content`（Stage）、`universe`（数据 + 渲染）这类"层 / 混合"包 | ⚠️ 部分偏离 |
| 领域层不得 import `com.pico.spatial.*` | 纯领域包 0 处；`navigation` / `lighting` 各 1 处非 adapter | ⚠️ 轻微 |
| 依赖方向：表现 → 领域 → 平台，禁止反向 | 15 组环；`surface → tablet`、`starmap → tablet` 是明确反向 | ❌ 违反 |
| 加功能 = 加文件 + 组合根一行注册 | 新功能普遍在宿主里新增字段与分支（218 个字段） | ❌ 违反 |
| 扩展点显式（接口 + 注册表） | 大多数"扩展"仍是宿主内 `when` / `if` 分支 | ❌ 违反 |
| 单一所有者（每份可变状态只有一个模块写） | 宿主与 `FlightSession` / `SurfaceApproach` 并行持有状态 | ⚠️ 部分违反 |
| 回调里不阻塞、不重 IO、不反向调用 | **`runBlocking` 0 处、`GlobalScope` 0 处**；`Thread.sleep` 仅 1 处（资源监控线程） | ✅ 守住 |
| 外部等待都有超时与降级 | 网格/平面有 1–8 s 等待与降级；地形建槽有 100 ms/帧闸门 | ✅ 大体守住 |
| 索引与契约同步 | `build_index.py --check` 通过；`modules.md` 与目录一一对应 | ✅ 守住 |

---

## 9. 整改顺序（建议，不是本轮任务）

> 原则：**先让"删得掉"成立**，再谈拆得细。不要为了"以后可能扩展"先搭抽象层。

### P0（低风险、立刻减少耦合）

1. `navigation/SkyFlightRig.kt`、`lighting/SystemLightRig.kt` 移入各自的 `adapter/`（纯移动，不改逻辑）。
2. `surface/probe/*` 7 个文件移到 `debug/probe/surface/`，断开 `surface → tablet`。
3. `window/pages/PortholeApp.kt` 改用 `design` 的尺寸常量，断开 `window → tablet`。
4. 判据：每个包单独 `compileDebugKotlin` 时，**除 `content` / `tablet` 外没有包引用 `tablet`**。

### P1（把"领域 ↔ 领域"的环切开）

5. `flight ↔ warp`：把 `ThrottleTier` / `TierController` 的**只读视图**提到 `flight` 的公开契约，
   `warp` 只依赖这个视图；`flight` 对 `warp` 只保留 `WarpLocation` 等**值对象**，不引用 `WarpTargeting`。
6. `navigation ↔ hud` / `navigation → landing`：把 `HudPlanetRow` / `LandingReadout` 换成
   `navigation` 自己的只读数据类，HUD 与落地模块只做消费者。
7. 判据：`rd` 出模块图后，**领域包（flight/warp/navigation/landing/autopilot/surface 的纯领域部分）之间无环**。

### P2（组合根瘦身，按"整块能力"搬出去）

8. 以**一整块能力**为单位搬，不做"逐函数搬家"：
   - 落地 / 地表接近：`landing`（+ `autopilot.SurfaceApproach`）吃掉宿主里的 `advanceSurfaceApproach` /
     `updateLandingAssessment` / `surfaceMode` / `landingTarget*` 这一组状态；
   - 换天：`universe` 的 `WarpSkyHandoff` 吃掉 `appliedSkyProfile` / `proceduralSky*`；
   - T3 地形流送：`surface` 吃掉 `terrainSurfaceRig*` / `terrainHorizon*` / `terrainGateRejectKey`；
   - HUD / 导航球：只留"读状态 → 写实体"，状态回各自模块。
9. 判据：宿主行数降到 **≤ 6 000 行**、`private var` ≤ 80、函数 ≤ 120，且**每个搬走的能力都有 JVM 锁**
   （这是 P2 的真正目的：把决策搬到可测的一侧）。

### P3（可选，等真的出现第二个实现再做）

10. 云的三层（T1 顶点色 / T2 片元 / 天穹）统一成一份密度场的三个消费者 —— 这条与
    [BUG-0156](../bugs/BUG-0156-cloud-edge-polygon-cell-aliasing.md) §10 的结构性修复是同一件事。

---

## 10. 不建议做什么

- ❌ 为了"解耦"先造 5 个接口 + 3 个注册表，而每个接口只有一个实现。
- ❌ 把 `PortholeEditorHost` 按"行数"机械切成 5 个 `HostPart1..5` —— 那不叫解耦，
  只是把 god object 切成 god object 的碎片（共享 218 个字段）。
- ❌ 用事件总线把环"藏起来"（A 发事件给 B、B 发事件给 A），环还在。
- ❌ 在修 P2 之前先动 `surface` / `universe` 的渲染路径 —— 那会把"架构整理"和"观感修复"混在一轮，
  出问题时分不清是谁改坏的。

---

## 12. 整改记录（2026-11-21，P0 已落地）

用户 2026-11-21 选择先做 **P0 机械整理**（纯移动 + 改引用，不改行为）。完成后本节记录"改了什么、怎么验"，
上面的 §2 / §3 / §6 描述的是**整改前**的形态。

| # | P0 项 | 结果 |
| --- | --- | --- |
| 1 | `navigation/SkyFlightRig.kt`、`lighting/SystemLightRig.kt` 移入各自 `adapter/` | 已移：`navigation/adapter/SkyFlightRig.kt`、`lighting/adapter/SystemLightRig.kt`；`navigation` / `lighting` 两个包的非 adapter 源**零 SDK import** |
| 2 | `surface/probe/*` 移出领域包 | 已移：9 个文件 → `debug/probe/surface/`（2 个单测 → `app/src/test/java/com/spacetraveler/debug/probe/surface/`）；`surface` 包**不再 import `tablet`** |
| 3 | `window/pages/PortholeApp.kt` 断开 `window → tablet` | 已断：`logPanelSize` 从 `tablet/ui/TabletSizeProbe.kt` 迁到 `design/PanelSizeLogging.kt`（`tablet/ui/TabletSizeProbe.kt` 删除），四个调用点改引 `design` |
| 4 | 判据：除 `content` / `tablet` / `debug` / `window` 外没有包引用 `tablet` | 通过（`surface` 已无 `tablet` 引用；`starmap → tablet` 属 P1） |

**新生成的边界事实**

- `surface → tablet` 这条反向依赖**消失**（探针归 `debug`，`debug` 是取证层，允许同时认识 `tablet` 与 `surface`）。
- `window → tablet` 这条 UI 环**消失**（`window → design` 是单向表现层依赖）。
- 新增的依赖方向：`tablet → debug.probe.surface`（组合根驱动探针）、`content → debug.probe.surface`（Stage 装配探针）、
  `debug.probe.surface → surface · tablet · hud`（取证层，不参与产品渲染路径）。

**验证**

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `.\gradlew.bat :app:compileDebugKotlin` | 通过 | 模拟器无关（编译期） |
| `.\gradlew.bat :app:testDebugUnitTest` | 通过（全量单测） | JVM |
| `rg "import com.spacetraveler.tablet" app/src/main/java/com/spacetraveler/surface` | 0 条 | 静态 |
| `rg "^import com.pico.spatial" navigation lighting -g "!**/adapter/**"` | 0 条 | 静态 |
| `python tools/index/build_index.py --check` | 通过 | 静态 |

**没覆盖的**：`starmap → tablet`、`navigation ↔ hud`、`flight ↔ warp`、`surface ↔ universe` 等环仍在，属 P1/P2；
本次没有改任何渲染或飞行逻辑，观感与行为应与整改前逐位相同（未做画面 A/B，理由：纯路径移动）。

---


## 11. 未验证 / 边界

- 本审查是**静态的**：只依据 import 图、行数、字段数与源码阅读；没有做运行时调用链采样
  （`res` / `FRAME:` 只能给帧开销，给不出"谁调谁"）。
- 真机未参与（模拟器 / JVM 之外的差异不改变依赖图）。
- 15 组环里的 3 组 `debug ↔ *` 属于"探针常量"，本审查按可接受处理，未计入 P1 的整改范围。
- `universe` 内部"领域 vs 渲染"的边界需要**逐文件**判一次（本轮只按 import 是否碰 SDK 分类，
  没有做"这个文件属于哪一层"的语义判定）；这是 P1 的前置工作。

---

## 附录 A：模块依赖矩阵（文件数）

> 由 `^import com.spacetraveler.<module>.` 逐文件统计；只列 `files ≥ 2` 的边，`debug` 的探针常量边一并列出。

| 从 | 到 | 文件数 |
| --- | --- | --- |
| `Main.kt` | `content` | 2 |
| `autopilot` | `landing` | 2 |
| `celestial` | `math` | 9 |
| `celestial` | `universe` | 2 |
| `content` | `debug` | 15 |
| `content` | `platform` | 2 |
| `content` | `surface` | 7 |
| `content` | `tablet` | 6 |
| `content` | `universe` | 36 |
| `content` | `window` | 2 |
| `debug` | `flight` | 4 |
| `debug` | `hud` | 2 |
| `debug` | `settings` | 2 |
| `debug` | `surface` | 4 |
| `debug` | `window` | 4 |
| `flight` | `math` | 4 |
| `flight` | `universe` | 6 |
| `flight` | `warp` | 18 |
| `galaxy` | `math` | 19 |
| `hud` | `math` | 6 |
| `hud` | `platform` | 6 |
| `lighting` | `platform` | 2 |
| `navigation` | `flight` | 21 |
| `navigation` | `math` | 16 |
| `navigation` | `surface` | 2 |
| `navigation` | `universe` | 33 |
| `navigation` | `warp` | 8 |
| `navsphere` | `flight` | 6 |
| `navsphere` | `math` | 9 |
| `navsphere` | `platform` | 3 |
| `platform` | `math` | 3 |
| `room` | `math` | 4 |
| `room` | `platform` | 3 |
| `settings` | `window` | 2 |
| `skin` | `math` | 6 |
| `star` | `math` | 17 |
| `star` | `platform` | 4 |
| `star` | `surface` | 2 |
| `starmap` | `design` | 2 |
| `starmap` | `platform` | 2 |
| `starmap` | `universe` | 6 |
| `surface` | `celestial` | 23 |
| `surface` | `flight` | 3 |
| `surface` | `math` | 67 |
| `surface` | `navigation` | 5 |
| `surface` | `platform` | 13 |
| `surface` | `skin` | 6 |
| `surface` | `tablet` | 7 |
| `tablet` | `autopilot` | 5 |
| `tablet` | `debug` | 40 |
| `tablet` | `design` | 27 |
| `tablet` | `flight` | 33 |
| `tablet` | `galaxy` | 3 |
| `tablet` | `hud` | 54 |
| `tablet` | `landing` | 6 |
| `tablet` | `lighting` | 2 |
| `tablet` | `math` | 6 |
| `tablet` | `navigation` | 37 |
| `tablet` | `navsphere` | 16 |
| `tablet` | `platform` | 13 |
| `tablet` | `room` | 2 |
| `tablet` | `settings` | 11 |
| `tablet` | `starmap` | 5 |
| `tablet` | `surface` | 43 |
| `tablet` | `universe` | 69 |
| `tablet` | `warp` | 18 |
| `tablet` | `window` | 21 |
| `universe` | `celestial` | 4 |
| `universe` | `debug` | 2 |
| `universe` | `flight` | 3 |
| `universe` | `galaxy` | 40 |
| `universe` | `horizon` | 2 |
| `universe` | `math` | 36 |
| `universe` | `navigation` | 8 |
| `universe` | `platform` | 16 |
| `universe` | `skin` | 5 |
| `universe` | `star` | 14 |
| `universe` | `starmap` | 4 |
| `universe` | `surface` | 43 |
| `universe` | `warp` | 11 |
| `universe` | `window` | 8 |
| `warp` | `flight` | 9 |
| `warp` | `math` | 10 |
| `warp` | `universe` | 16 |
| `window` | `debug` | 5 |
| `window` | `design` | 36 |
| `window` | `math` | 8 |
| `window` | `platform` | 4 |
| `window` | `room` | 7 |
| `window` | `surface` | 3 |

---

## 13. 整改记录（2026-11-21，P1 已落地）

用户 2026-11-21 在选择 P0 之后继续选择 **P1：切开领域环**。本节记录"环切开成什么样、怎么验"。
§2 / §6 / 附录 A 描述的是**整改前**的形态。

### 13.1 逐条结果

| # | P1 项（§9 第 5–7 条） | 做法 | 结果 |
| --- | --- | --- | --- |
| 1 | `flight ↔ warp` | 把两者共享的内核拆成**零依赖叶子包 `drive`**（`ThrottleTier` / `ThrottleLever` / `SpeedBand` / `TierController` / `SpeedUnit`）；姿态四元数 `FlightQuat` 迁到 `math` | `warp` 现在只 import `drive · math · universe`，**不再 import `flight`**；`flight → warp` 保留（会话编排跃迁，单向） |
| 2 | `navigation ↔ hud` | `HudPlanetRow` 从 `hud/HudSnapshot.kt` 移到 `navigation/NavigationList.kt` | `navigation` 不再 import `hud`；层次变成 `navigation`（生产者）→ `hud`（消费者） |
| 3 | `navigation → landing` | `FlightTelemetry` 不再携带 `LandingReadout`；驾驶台的降落读数由组合根（`PortholeEditorHost.landingReadout`）单独给出 | `navigation` 不再 import `landing` |
| 4 | `starmap → tablet` | `PanelDrag`（面板拖拽手势）从 `tablet/` 移到 `design/` | `starmap` 不再 import `tablet` |
| 5 | 顺手：`universe → starmap` | `ChartUniverse`（星表目标表）从 `universe/` 移到 `starmap/` | 星图数据与星图放在一起；`universe` 不再 import `starmap` |

**`drive` 的边界（新硬约束）**

`drive` 是**零依赖叶子**：不允许 `import com.spacetraveler.*`。
为此把两条"跃迁调度语义"从档位枚举里拆出去，放进 `flight/TierTargetKind.kt`：

- `ThrottleTier.jumpTargetKind`（无目标跃迁补锁的检索类别）
- `ThrottleTier.crossingKind`（虚空退出时的层级截断）

理由：它们要认识 `universe.WarpTargetKind`；留在 `drive` 就会造出 `drive → universe`，
而 `universe → drive`（跃迁帷幕按档位取色）已存在，环会重新出现。

`TierController` 需要的 `MAX_STEP_SECONDS = 0.1 s` **刻意复制**了一份本地常量
（`warp/WarpTransit`、`warp/WarpApproachPlanner` 早已是同一做法），注释里写明三处要一起改。

### 13.2 依赖图变化（静态，`^import` 统计）

| 边 | 整改前 | 整改后 |
| --- | --- | --- |
| `warp → flight` | 9 个文件（`ThrottleTier` / `TierController` / `FlightQuat`） | **0** |
| `universe → flight` | 2 个文件（`ThrottleTier` / `FlightQuat`） | **0** |
| `navigation → hud` | 1 个文件 | **0** |
| `navigation → landing` | 1 个文件 | **0** |
| `starmap → tablet` | 1 个文件 | **0** |
| `universe → starmap` | 1 个文件（`ChartUniverse`） | **0** |
| `flight → drive` / `warp → drive` / `navigation → drive` … | 不存在 | 5 个包依赖 `drive`（叶子） |

### 13.3 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `.\gradlew.bat :app:compileDebugKotlin` | 通过 | 模拟器无关（编译期） |
| `.\gradlew.bat :app:testDebugUnitTest` | 通过（全量单测，含 `TierControllerTest` / `ThrottleTierTest` / `SpeedReadingTest` / `FlightQuatSlerpTest`） | JVM |
| `rg "^import com\.spacetraveler\.flight\." warp` | 0 条 | 静态 |
| `rg "^import com\.spacetraveler\." drive math` | 仅 `math/FlightQuat.kt` 自引用（已删） | 静态 |
| `python tools/index/build_index.py --check` | 通过 | 静态 |

### 13.4 仍然存在的环（P2 的范围）

整改后领域包**还剩一个 7 包强连通分量**：

```
celestial ↔ flight ↔ hud ↔ navigation ↔ surface ↔ universe ↔ warp
```

根因是三个具体文件（不是"域"本身）：

| 根因文件 | 反向依赖 |
| --- | --- |
| `universe/PortholeSpace.kt`（舷窗宇宙装配） | `→ navigation`（星尘 / 系内超巡）、`→ surface`（地表贴图 / 尺度 / 视界）、`→ window`（活动层）、`→ debug` |
| `universe/adapter/MaterialProbe.kt` | `→ hud.adapter`（单位 HUD 四边形） |
| `universe/PortalShapeProbe.kt` / `PortalWorldShareProbe.kt`（探针） | `→ window.shape` / `→ debug` |
| `surface/SurfaceFrame.kt`、`SurfaceProximity.kt`、`adapter/TerrainSurfaceRig.kt` | `→ navigation`（ENU 帧 / 系内超巡状态 / `toSdkQuat`） |
| `hud/HudSnapshot.kt` | `→ warp.StructureApproachGate` |

这与 §9 的 P2 判断一致：**`universe` 把"宇宙领域"与"舷窗渲染装配"混在同一个包里**，
PortholeSpace 一个文件就有 4 条反向依赖。P2 应按"整块能力"把渲染装配搬出 `universe`，
再把探针文件按 P0 的先例归到 `debug/probe/`，而不是继续在这一层拆值对象。

**没覆盖的**：上述 P2 项；真机未参与；本轮只做依赖方向调整，**没有改任何渲染或飞行逻辑**
（观感与行为应与整改前逐位相同，未做画面 A/B，理由：纯移动 + 拆类型，无算法变更）。

## 14. 整改记录（2026-11-21，P2 已落地）

用户选择 **P2：搬走 `PortholeSpace` 的舷窗装配与探针，消掉最后一个 7 包环**。
§13.4 描述的是 P2 之前的形态。

### 14.1 做了什么

| # | 动作 | 做法 | 结果 |
| --- | --- | --- | --- |
| 1 | 新建一级包 `porthole` | `universe/PortholeSpace.kt`（8 328 行）、`StarDustMesh.kt`、`RedshiftCurtainMesh.kt` 原样迁入 `com/spacetraveler/porthole/` | `universe` 只剩宇宙内容（星表 / 行星系 / 贴图 / 天空剖面），渲染装配独立成包 |
| 2 | 探针归位 | `universe/adapter/MaterialProbe.kt` → `debug/probe/porthole/`；`universe/PortalShapeProbe.kt`、`PortalWorldShareProbe.kt` → 同上 | `universe → hud` / `universe → debug` 清零；探针与 P0 先例一致 |
| 3 | 依赖倒置 | `navigation/adapter/SkyOrientationSink`（新接口，含 `maintainSkyLayers` / `applySkyOrientation`）；`SkyFlightRig` 构造参数由 `PortholeSpace` 改成该接口，`PortholeSpace` 实现它 | `navigation → porthole` 清零；方向变成**实现方**依赖契约 |

`porthole` 的依赖方向（`^import` 计数，迁移后）：

| 边 | 文件数 | 说明 |
| --- | --- | --- |
| `porthole → universe` | 70 | 取星表 / 行星系 / 天空数据，单向 |
| `porthole → surface` | 31 | 分带、代理、贴图（P2 未处理的既有方向） |
| `porthole → navigation` | 9 | 星尘条 / 系内超巡状态，单向（契约在 `navigation`） |
| `porthole → window` | 3 | 活动层读数 |
| `porthole → debug` | 1 | 开关 |
| `navigation → porthole` | **0** | 已由 `SkyOrientationSink` 断开 |

### 14.2 依赖图变化（强连通分量）

| 口径 | P2 前 | P2 后 |
| --- | --- | --- |
| 强连通分量 | 8 包：`celestial · flight · navigation · porthole · star · surface · universe · warp` | 7 包：`celestial · flight · navigation · star · surface · universe · warp` |
| `universe → hud` / `universe → debug` / `universe → starmap` / `universe → window` | 各有 1–3 个文件 | **0** |
| `universe → surface` | 12 | 12（未处理） |

**仍然存在的环**（下一轮的实际范围，不是本轮任务）：

```
celestial ↔ flight ↔ navigation ↔ star ↔ surface ↔ universe ↔ warp
```

根因已收敛成两条**内容层与表现层互引**：`universe → surface`（行星落点 / 天空布局 / 视界几何）
与 `surface → universe`（尺度 / 星表）。要彻底切开，得先定「`surface` 与 `universe` 谁是行星数据的唯一所有者」，
属于**领域划分决策**，不再是一次机械搬迁；下一轮应先写 ADR 再动代码。

### 14.3 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `.\gradlew.bat :app:compileDebugKotlin` | 通过 | 编译期 |
| `.\gradlew.bat :app:testDebugUnitTest` | 通过（全量） | JVM |
| `rg "^import com\.spacetraveler\.porthole\." navigation` | 0 条 | 静态 |
| `rg "^import com\.spacetraveler\.(hud|debug|starmap|window)\." universe` | 0 条 | 静态 |
| 强连通分量重算（脚本，见 §1 口径） | 7 包（见 14.2） | 静态 |
| `python tools/index/build_index.py --check` | 通过 | 静态 |

**没覆盖的**：`universe ↔ surface` 的领域归属（需 ADR）；`porthole/PortholeSpace.kt` 仍是单文件 8 328 行
的巨型装配器（拆分属另一轮，判据见 §5）；真机未参与；本轮纯移动 + 接口抽取，**未改渲染 / 飞行逻辑**，
未做画面 A/B。

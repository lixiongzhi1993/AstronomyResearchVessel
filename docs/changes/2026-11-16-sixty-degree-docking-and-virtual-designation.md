# 修改报告：停靠全角 60° · 无观测数据的天体改用「(虚拟)未知…」命名

- 日期：2026-11-16
- 触发：用户（负责人）2026-11-16 09:38 的两条决定；10:05 追加两条（命名第二版、虚拟天体开关与停靠层级上延）
- 影响面：需求 · 设计 · 代码（`universe` / `navigation` / `starmap` / `warp` / `flight` / `tablet` / `debug`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求修正 | 跃迁到站停稳后中央天体占 **28° 全角**（`ARRIVAL_HALF_ANGLE_DEG = 14f`） | 停靠全角 **60°**（半角 **30°**）；刹车表演从 **50°** 全角（25° 半角）长到 60° | 负责人 2026-11-16 09:38 第 1 条 |
| 2 | 设计修正 | 行星显示角距等分区间 **1.6°–34°** | **1.6°–44°**（爬行视角）；60° 停靠时最内侧被恒星轮廓推到 **35.3°**，实际铺在 **35°–44°** | 变更 1 的直接后果（光球写深度，会真的挡住行星） |
| 3 | 需求新增 | 生成物沿用 `PGC 12345` / `PGC 12345 星 #3` / `<系统 id> A` 这类**看起来像真实编目**的名字 | 没有观测数据的一律 `(虚拟)未知<类型>-<分区>-J<坐标>-<校验>`，**不附任何天文资料** | 负责人 2026-11-16 09:38 第 2 条 |
| 4 | 口径澄清 | 星表能覆盖的范围容易被读成"整条链路都有数据" | 星表只给**星系群**的位置 / 距离（Cosmicflows-4，最远 2.52 Gly）；群内星系、行星系、天体全部是生成物，因此全部走虚拟命名 | 同上；数据分层见 [`2026-11-16-chart-data-authenticity-and-lazy-targets.md`](2026-11-16-chart-data-authenticity-and-lazy-targets.md) |
| 5 | 需求修正（10:05） | 五位十进制序号 `(虚拟)未知恒星-IV10001` | **坐标式**：`(虚拟)未知恒星-IV-J183742+422911-A9F2K`（2MASS 同构坐标 + 5 位 base32 校验，无计数器） | 负责人 10:05：「编号是否太短……不能直接使用前一个虚拟天体命名编号+1 这种简陋方式」 |
| 6 | 需求新增（10:05） | 宇宙一律被生成物填满 | 平板设置 **「开启虚拟天体」**（默认开，只影响下一段锁定 / 跃迁） | 负责人 10:05 |
| 7 | 需求修正（10:05） | 终点写死行星系尺度 | 终点 = **有真实数据的最高层级**（星团 / 星系 / 行星系），60° 构图与 10 s 窗口规则不变 | 负责人 10:05 |
| 8 | 需求新增（10:05） | 团 / 星系抵达后无内容可看 | 60° 内 = 光点 + 大量大小不一的星系贴图 + 与该团光谱对应的体积雾；无可锁定内部天体 | 负责人 10:05 |
| 9 | 需求新增（10:05） | 停靠后仍可朝任意方向推油门 | 朝已停靠结构推油门 → 不升跃迁档 + HUD「当前目标无法继续靠近」；须星图手动锁定或转向离开角范围；锁定后方目标可飞过该结构 | 负责人 10:05 |

## 2. 每条变更的展开

### 2.1 停靠全角 60°（半角 30°）
- **原来的设计**：`SystemSkyLayout.ARRIVAL_HALF_ANGLE_DEG = 14f`（全角 28°），
  选它的理由是"抵达时行星要铺得开"（见旧注释：半角 25° 时行星只剩 31°–34° 一条窄带）。
- **新的设计**：
  - 停稳半角 **30°**（全角 60°），抵达距离 `d = R / sin 30° = 2.0 R`，
    仍在星面之外（`MIN_ARRIVAL_DISTANCE_RADII = 1.6 R` 是硬底线）。
  - 刹车表演（负责人 09:22 澄清的语义）不变：**10° 全角是滑行余量**，
    白光散去那一帧是 **50° 全角**（25° 半角），4 s `easeOut` 长到 60° 全角。
    - 行星角距上限 34° → **44°**（半视场 45°，留 1° 余量）；
    - 铺开跨度下限 8° → **9°**，保证 `planetInnermostOffsetDegrees ≤ 35°`。
  - 行星的实际落位：`max(1.6°, 30° × 1.15 + 0.8°) = 35.3°`，被上限夹到 35°
    ⇒ **35°–44°**，8 颗行星平均间距约 1.3°。
- **为什么改**：负责人明确"跃迁停靠到站停靠全角是 60° 全角"，要的是贴脸停靠。
- **影响**：`universe/SystemSkyLayout.kt`（三个常量 + 注释 + 类文档）、
  `debug/command/DebugCommandParser.kt`（`arrival` 默认半角 14 → 30）、
  `flight/ShakeModel.kt`（配方注释里的角径），以及
  `SystemSkyLayoutTest` / `SystemSkyFromCruiseTest` / `DebugCommandParserTest`。
- **没覆盖的**：60° 构图下 8 颗行星挤在外环带的观感没有在模拟器上看过
  （需要一次 `arrival` 实拍）；如果确认"挤成一串"，可选的调整是把
  `MIN_PLANET_SPREAD_DEG` 降到 8° 并把上限推到 45° 以内，或只显示前三颗——
  这属于观感取舍，等实拍后再定。

### 2.2 虚拟天体命名（**第二版 · 2026-11-16 10:05 修订**）

> ⚠️ **第一版已作废**。第一版是"分区罗马数字 + 五位十进制序号（10001–99999）"，
> 负责人判定"太短、像 +1 计数器"：每层只有 89 999 个，与"可观测宇宙"的量级不匹配，
> 而且连续序号会让人以为"第 N 个生成的"。下面的坐标式是现行方案。
> 第一版的代码（`serialOf` / `SERIAL_FIRST`）已删除，不留兼容层。

- **原来的设计**：生成物沿用"像编目"的名字（`PGC 12345` / `星系群 PGC 12345` /
  `PGC 12345 星 #3` / `A1656-G3-S3 A`）。星表里真实存在的只有群，但名字读起来像
  整个层级都是观测数据。
- **新的设计**（`universe/VirtualDesignation.kt`）：

  ```
  (虚拟)未知<类型>-<分区罗马数字>-J<HHMMSS><±DDMMSS>-<五位校验>
  例：(虚拟)未知恒星-IV-J183742+422911-A9F2K
      (虚拟)未知行星-IV-J183742+422911-A9F2K-b
      (虚拟)未知行星系-III-J183742+422911-A9F2K
      (虚拟)未知星系-II-J015730+390000-7Q3MX
  ```

  | 字段 | 规则 | 为什么 |
  | --- | --- | --- |
  | 前缀 `(虚拟)` | 固定 | 界面上一眼可分；逻辑上 `isVirtual()` 只看它 |
  | `未知<类型>` | 类型用中文（恒星 / 黑洞 / 中子星 / 行星 / 矮行星 / 卫星 / 行星系 / 星系 / 星系团） | 与现有 UI 文案同语言；类型来自 `SystemCenterKind.label` / `PlanetKind.label`，不另造枚举 |
  | 罗马数字 | `I` 团 / `II` 星系 / `III` 行星系 / `IV` 天体 / `V` 无宿主兜底 | 保留第一版的分区语义：从名字能读出它在层级树里的位置，且不依赖距离上下文 |
  | 坐标段 | `J<HHMMSS><±DDMMSS>`，天球方向**整秒量化** | 与 2MASS `J18374212+4229113` / WISE 同构；这是"没有专名时按位置命名"的主流做法。方位角当赤经、仰角当赤纬（本工程内部的球坐标，不是真实天球坐标，注释里写明） |
  | 校验段 | 5 位 Crockford base32（去 `I/L/O/U`），`fnv1a64(key)` 低 25 位 | **无状态、可重算**，与任何计数器无关 ⇒ **结构上不可能"上一个 +1"**。5 位 = 每格 32⁵ ≈ 3 356 万，与"看起来像正式编号"的长度相称 |
  | 行星 / 卫星 | 挂在母系统坐标与校验之后：`…-b` / `…-c`；卫星再挂罗马数字 `…-b-I` | 真实编目里行星挂母天体名（`Kepler-452 b`、`HD 10180 c`）；同一系统的天体名字前缀完全相同，读起来是一条链 |

  **容量**：赤经 86 400 格 × 赤纬 648 000 格 = 5.6×10¹⁰ 个天区格，每格 32⁵ 个校验值
  ⇒ 名字空间 ≈ **1.9×10¹⁸**。比可观测宇宙的恒星数（~10²²）小，但比本项目实际会生成的
  规模（目标表万级、全展开十万级）大十几个数量级。名字**不是主键**，`WarpTarget.id` 才是。

  - **不附资料**：`VirtualDesignation.NO_DATA_NOTE = "无天文资料：位置与形态由星图种子生成，不代表观测结果"`。
    资料 / 百科位置只允许显示这一句，不许拿生成参数拼一段像观测结论的文字。
  - **只改显示名，不改 id**：`WarpTarget.id`、`Planet.name`、落点种子、轨道全部不变，
    所以"星图里锁的那个"与"到了之后看那个"仍是同一个键。
  - **坐标必须同源**：星图目标传 `WarpTarget.direction`，抵达后传 `LandingSite.centerDirection`
    （= `target.direction.normalized()`）。整秒量化只在恰好落在秒边界（概率 ~10⁻⁵ / 轴）时才差一位。

- **落地位置**：
  | 位置 | 变化 |
  | --- | --- |
  | `PlanetarySystem.virtual`（新字段，默认 `false`） | 生成器产出 `true`，太阳系 / 手写数据保持 `false` |
  | `VirtualDesignation.centerNameOf / planetNameOf / moonNameOf` | 显示名唯一来源（各多一个 `direction` 参数）；`virtual = false` 时原样返回"太阳""地球" |
  | `SystemSkyLayout.bodiesOf` / `SystemSkyFromCruise.bodiesOf` | `SkyBody.label` 改用上述函数（`bodyId` 不变） |
  | `SystemBodyTargets` → `WarpTarget.name` | 自动跟着 `SkyBody.label` 走；`id` 仍是 `<系统 id> A` / 行星名 |
  | `StarMapTargets` | 星图目标：星系 = `(虚拟)未知星系-II-J…`，行星系 = `(虚拟)未知行星系-III-J…`；**群保留真实名称** `星系群 PGC n`（有观测数据） |
  | `ProceduralUniverse` | 成员星系 / 行星系改虚拟命名；深空星表里的团保留原编目名 |
  | `WarpLanding.centerName` | 虚拟系统给虚拟恒星名（不再吐内部 id），真实系统给"太阳" |

- **为什么改**：负责人要求"没有详细数据的天体用虚拟命名，无附带天文资料描述，
  以此补充大量模拟假数据，避免锁定的目标无法抵达"。第二版追加要求：
  "编号是否太短……玩家抵达某个虚拟的天体时，其命名不能直接使用前一个虚拟天体命名编号+1 这种简陋方式"。
- **影响**：`StarMapTargetsTest` 之类的名字断言没有单独的测试文件；受影响的是
  `PlanetarySystemTest`（天体列表名字）、`SystemBodyTargetsTest`（中心天体显示名）。
  星图 UI 与 HUD 文案不改代码即生效（它们读 `WarpTarget.name`）。
- **没覆盖的**：
  - 资料区 / 百科面板目前**不存在**，所以 `NO_DATA_NOTE` 只是常量 + 约定；
    将来接资料区时必须用它，否则等于凭空编观测结论。
  - 星图沙盘上的光点标签是否显示全名（`(虚拟)未知行星系-III-J183742+422911-A9F2K` 很长）
    没有实测，若挤在一起需要另做截断规则（建议只显示 `J183742+422911` 这一段）。
  - **调用点已接线（2026-11-16 下午）**：坐标段一律取**系统方向**（`SystemSkyLayout` 的 `forward`、
    `SystemSkyFromCruise` 的 `starForward`、`StarMapTargets` / `ProceduralUniverse` 的 `direction`），
    行星与卫星都挂在同一个系统坐标之后。**行星用实时方位算坐标**会让它在系内飞一圈就换名字，
    这是接线时专门避开的一个坑（`SystemSkyFromCruise` 里有注释）。
  - `ProceduralUniverse.bodiesOf(system)` 改为 `bodiesOf(system, direction)`（唯一调用方是单测，
    不给默认值 —— 默认值会让新调用点悄悄落到 00h00m00s 那段坐标上）。

### 2.3 虚拟天体开关与「停靠到有数据的最高层级」（2026-11-16 10:05 追加）

| # | 原来 | 现在 | 依据 |
| --- | --- | --- | --- |
| 1 | 没有开关，宇宙一律被生成物填满 | 平板设置项 **「开启虚拟天体」**，默认**开**；切换只影响下一段锁定 / 跃迁 | 负责人 10:05 |
| 2 | 终点写死行星系（`exitWindowAllowed = kind == PLANETARY_SYSTEM`，`planDescent` 只有行星系判 TERMINAL） | 终点 = **该目标有真实数据的最高层级**：只有星系数据就停在星系旁、只有团数据就停在团旁，60° 构图与 10 s 窗口规则不变 | 同上 |
| 3 | 团 / 星系抵达后没有可看的落点（清空窗外天体 + "结构里没有可落的天体"） | 停靠时占 60°：**光点 + 大量大小不一的星系贴图 + 与该团光谱对应的体积雾** | 同上 |
| 4 | 停靠后仍可朝任意方向推油门 / 自动锁定前方目标 | 朝已停靠的结构推油门 → 不升跃迁档 + HUD **「当前目标无法继续靠近」**；必须星图手动锁定或转向离开其角范围 | 同上 |
| 5 | — | 星图手动锁定后方目标后**可以飞过**该结构（像穿过光点体积雾），不触发 `PASSED_BY` | 同上 |
| 6 | 关闭虚拟天体 = 没有可落的天体 | 关闭时目标集合 = **38 053 群 + 265 团 + 173 星系 + 银河系 + 太阳系**（群最远 2.52 Gly） | 同上 |

设计与落地顺序见 [`design/virtual-body-mode.md`](../design/virtual-body-mode.md)。

**落地（2026-11-16，第 1–4 步）**：

| 位置 | 变化 |
| --- | --- |
| `settings/UniverseDataSettings.kt`（新文件） | 「开启虚拟天体」开关，键 `universe.virtual_bodies`，默认开；`DEFAULT_VIRTUAL_BODIES_ENABLED` |
| `tablet/settings/SettingsAppScreen.kt` | 顶部新增「宇宙数据」分组 + 两句口径说明 |
| `universe/ChartUniverse.kt` | `targetsOf(group, virtualBodies)`：关闭时每群只出群本身；`expand(chart, budget, virtualBodies)` |
| `universe/ProceduralUniverse.kt` | 降级表的 `expand(clusters, virtualBodies)`：关闭时不展开成员 |
| `starmap/StarMapTargets.kt` | `targetOf(catalog, reading, virtualBodies)`：关闭时只锁到群 |
| `starmap/adapter/StarMapSandboxHost.kt` | 新回调 `virtualBodies`（每次点击现取），锁定前按它选层级 |
| `warp/WarpDescent.kt` | 新纯函数 `isDockingTerminal(kind, id, childrenOf)`：**与 `planDescent` 同源**判定终点 |
| `flight/FlightSession.kt` | `advanceWarp` 的 `exitWindowAllowed` 改用 `isDockingTerminal`（原来写死 `kind == PLANETARY_SYSTEM`） |
| `tablet/PortholeEditorHost.kt` | 目标表构造 / 补表 / `chartTargetById` / 星图回调全部读同一个开关 |

**已知缺口（不许悄悄补）**：Messier 天体（M31 / M33 / M81 / M87 / M51 / M104）在
`deep_sky_catalog.bin` 里**没有距离字段**（实测 2 068 条里只有 173 个星系 + 265 个团有距离），
所以关闭虚拟天体时**去不了仙女座**。要修只能给星表补真实距离列，不能编。

**未做（第 5b–6 步）**：团 / 星系停靠的**画面接线**（把 §3 的构图摊进窗外、4 s 滑行、体积雾网格）与
「当前目标无法继续靠近」的飞控阻挡。第 4 步之后真实模式的停靠会被真的走到，而 `showArrivalOf`
在 `system == null` 时清空窗外天体 —— 那不叫"错"，但看起来像"跃迁到站什么都没有"，别误判成缺陷。

**已做（第 5a 步，2026-11-16）**：`universe/ClusterDockLayout.kt`（核心光点 + 120–300 片大小不一的
成员贴图 + 雾参数）与 `universe/DockingSweep.kt`（50° → 60° / 4 s 的唯一一份曲线），纯数据 + 12 例单测。

**已做（第 5b + 6 步，2026-11-16 下午）**：

| 变更 | 落点 |
| --- | --- |
| 停靠终态字段 `dockedStructureId` | `FlightSession`：`landing == null` 且目标是星系 / 团时写入，五条离开路径清空 |
| 团 / 群 60° 停靠构图接线 | `PortholeEditorHost.startStructureDockOf / advanceStructureDock / voidGalaxiesOf`，按 **0.25° 角径步长**重建（不是每帧） |
| 体积雾的落地形态 | `ClusterDockLayout.fogPuffsOf`：48 片大而暗的椭圆贴图**与成员同一次提交**，不开新材质通道 |
| 星系停靠常驻 | `WarpApproachRig.holdDocked`：距离 = `3.0 / tan(halfAngle)`（25° → 6.43 m、30° → 5.20 m）；天球方向经 `state.skyRotation` 换到 Stage |
| 前方阻挡 | `warp/StructureApproachGate`（30° 挡 / 33° 放行 / 锁了目标放行）+ `TierController.advance(jumpUpshiftBlocked=)`（**只封跃迁档**）+ `FlightSession.structureApproachBlocked` |
| HUD 文案 | `HudSnapshot` 第 1 行次读数写 `当前目标无法继续靠近`，并进告警色 |

**没覆盖的**：§4.2 的"观测距截断（怎么飞它都还在那儿）"没有实现 —— 现在只封跃迁档，
亚光速 / 超巡仍能正常往前飞。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`design/universe-visuals.md`](../design/universe-visuals.md) | §6.13 行星角距区间、§6.16 抵达角径的理由（14° → 30°）与代价 |
| [`design/galaxy-model-and-approach.md`](../design/galaxy-model-and-approach.md) | §3 六段表第 ⑥ 段：50°→60° 全角、`R/sin 25° → R/sin 30°` |
| [`design/throttle-tiers-and-warp.md`](../design/throttle-tiers-and-warp.md) | §6.4.2 刹车表演、超巡井限速的角径、扑面终点角径 |
| [`design/virtual-body-mode.md`](../design/virtual-body-mode.md) | **新增**：开关语义、终点层级上延、团 / 星系停靠的三件元素与配色规则、前方阻挡、目标集合与缺口 |
| [`design/approach-pacing-and-sky-follow.md`](../design/approach-pacing-and-sky-follow.md) | 需求 4 与差距表：30° 已落成 |
| [`design/sky-backdrop-and-approach.md`](../design/sky-backdrop-and-approach.md) | 到站距离公式改为 30°，其余 14° 推导加"历史依据"说明；决策表第 4 条 |
| [`design/flight-controls.md`](../design/flight-controls.md) | 跃迁退出抖动的理由：窗外天体现在长到 30° 半角 |
| [`design/navigation.md`](../design/navigation.md) | 显示约定区间 1.6°–44° |
| [`glossary.md`](../glossary.md) §12.2 | 新增「虚拟天体」「停靠全角」「虚拟天体开关」「停靠层级」四条 |
| [`architecture/ADR-0020`](../architecture/ADR-0020-galaxy-model-and-tiered-warp-descent.md) | 追加「终点层级不是固定的」一条（原决策 4 讲的"上级结构是航点"只对**有真实成员**时成立） |
| [`requirements/notes-2026-11-16.md`](../requirements/notes-2026-11-16.md) | 下午追加一节（开关 / 层级上延 / 命名第二版 / 已知缺口） |
| [`changes/README.md`](README.md) | 本报告一行索引（已按第二版口径改写摘要） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `.\gradlew.bat :app:testDebugUnitTest`（第一版命名，09:38 那轮） | **2 038 例 0 失败** | JVM 已验证 |
| 第二版命名接线 + 开关 + 终点判据（2026-11-16 下午） | **2 045 例 0 失败**（`VirtualDesignationTest` 13 例按坐标式重写；`WarpDescentTest` 新增 3 例终点判据） | JVM 已验证 |
| 停靠构图纯数据 5a（2026-11-16） | **2 057 例 0 失败**（`ClusterDockLayoutTest` 8 例：片数夹紧 / 核心在前 / 外边缘不越包络 / 尺寸有大小 / 同 id 逐位相同 / 包络缩放 / 色温两档 / 雾参数；`DockingSweepTest` 4 例：端点 25°→30° / 单调 / NaN 与负数兜底 / 4 s 才结束） | JVM 已验证 |
| 停靠画面接线 5b（2026-11-16 下午） | **2 071 例 0 失败**；新增 14 例：`StructureApproachGateTest` 8、`ClusterDockLayoutTest` 补 1（雾团）、`FlightSessionWarpTest` 补 3（停靠字段 / 挡路封跃迁 / 摆位清零）、`TierControllerTest` 补 1（只封跃迁档）、`HudSnapshotTest` 补 2（文案与告警色） | JVM 已验证 |
| 新增 `WarpDescentTest` 三例 | 没有成员的团 / 星系是终点、有成员是航点、查表抛异常按终点算 | JVM 已验证 |
| 新增 `SystemSkyLayoutTest` 两例 | 停稳 30° / 起点 25°；行星最内侧 > 恒星半角 + 行星下限、最外侧 < 45° | JVM 已验证（与命名无关，仍有效） |
| 模拟器实拍 60° 构图与行星外环带 | **团级已验（2026-11-16 11:45）**：`DOCK: 停靠在 星系群 PGC 1000862 起始半角=25.00° 停稳半角=30.00° 时长=4.0s`、`VOID-SKY: 星系网格 169 个`（120 成员 + 48 雾 + 1 核心），4 s 内约 14 次重建（不是每帧），舷窗中心一团亮光向外淡；行星外环带未拍 | 模拟器已验证（团级） |
| 挡路闸门（前方阻挡） | **模拟器已验证**：停靠瞬间 `DOCK-GATE: …无目标跃迁已封`，顶杆 6 s 仍停在 `SUPERCRUISE`（速度恒定）；`turn 60 0` 后 `DOCK-GATE: 已离开结构方向…恢复` 并升到 `JUMP_STELLAR`；`turn -60 0` 转回再次封锁 | 模拟器已验证 |
| HUD 文案与告警 | **模拟器已验证**：`hud status` 第 1 行读到 `锁定=未锁定目标（当前目标无法继续靠近）`；手动锁定另一个群之后同一行变成该群信息（说明"锁了目标即放行"在 UI 层也成立） | 模拟器已验证 |
| 星系级停靠（`WarpApproachRig.holdDocked`） | **走不到**：见 §5 第 8 条 | 未验证 |
| 平板开关的实际点击 | **未做**（模拟器空间面板收不到注入事件，KB C13）；改用新增调试指令 `virtual on\|off` 走同一条写路径 | 未验证（点击本身） |
| `virtual` 指令解析（2026-11-16 晚） | **2 072 例 0 失败**：`DebugCommandParserTest.virtual 只接受 on off status`（读数 / on / OFF 大小写 / 拼错与多余参数被拒） | JVM 已验证 |

## 5. 未决问题

1. 60° 停靠 + 8 颗行星铺在 35°–44°，观感是否"挤成一串"——需模拟器 `arrival` 实拍后再定
   （候选调整见 §2.1「没覆盖的」）。
2. 虚拟名字较长，导航列表 / 星图标签的截断规则未定（建议星图只显示 `J183742+422911` 段）。
3. 星表里的群仍是真实名称，但它的"成员星系 / 行星系"全是虚拟的：界面上是否需要
   在群这一级加一句"成员为生成"的提示，待与资料区一起设计。
4. **星表缺距离列**：Messier 天体（M31 / M33 / M81 / M87 / M51 / M104）没有距离，
   关闭虚拟天体时去不了仙女座。补列是一次数据侧工作（`tools/deep-sky` + `SOURCE.md`），不在本轮。
5. **团模型的预算未测**：最多 `300 + 48 = 348` 片贴图（1392 顶点、一次 draw call）没有真机帧率数据；
   模拟器只能证明"画出来了"。
6. **观测距截断未做**：§4.2 的"怎么飞它都还在那儿"只实现了跃迁档闸门（第 6 步），
   亚光速 / 超巡仍可正常远飞。
7. **星系停靠叠加内部天球**：真实模式的星系终点同时有 60° 模型与 `PROCEDURAL` 内部天球，
   叠在一起是否成立待模拟器验收。
8. **星系终点在今天的目标表里走不到（2026-11-16 模拟器实测确认）**：`ChartUniverse.targetsOf`
   虚拟开时给「群 + 中心星系 + 8 个行星系」，虚拟关时只给「群」；深空降级表同理
   （`ProceduralUniverse.expand` 给出的星系一定带恒星系）。于是 `WarpDescent.isDockingTerminal`
   对 `GALAXY` 永远返回 false，`WarpApproachRig.holdDocked` 这一支**当前是死代码**。
   要让它活起来，需要「有距离但没有成员」的星系进目标表（深空星表里那 173 个有距离的星系），
   属于数据侧工作，不在本轮。
9. **已停靠时又处在跃迁档**：闸门只封"升档"。实测在停靠后 `turn 60 0` 解锁升到跃迁档，
   再 `turn -60 0` 转回，闸门重新封锁但档位停在跃迁档（速度照旧）。这与"不许加速到跃迁档"
   的字面一致，但要不要改成"朝向结构时也压回超巡"是规则取舍，待负责人确认。


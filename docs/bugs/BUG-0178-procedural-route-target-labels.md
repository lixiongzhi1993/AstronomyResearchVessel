# BUG-0178：程序化行星系里航线开不动、到站被判「不是本航点」

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-23 |
| 最后更新 | 2026-11-23 |
| 状态 | 已修复 · 模拟器已验证 |
| 复现次数 | 1（本轮 M1 取证时自查） |
| 影响模块 | `tablet`（`PortholeEditorHost` 航线入口 / 航点几何 / 接近评估）· `autopilot`（新纯函数 `RouteWaypointCheck`） |
| 回归锁 | `RouteWaypointCheckTest`（6 例）；主机路径用日志判据（见 §6） |
| 相关文档 | [M1 取证](../plans/2026-11-22-gap-closure-plan.md) · [词汇表](../glossary.md)（虚拟天体命名） |

## 1. 现象（关键词优先）

> **本轮取证时的原话**：`ROUTE: 行星系「Sol」里没有「(虚拟)未知岩石行星-IV-J054521-385740-30M1X-b」；可用：水星 / 金星 / 地球 …`

| 关键词 | 说明 |
| --- | --- |
| `行星系「Sol」里没有` | `route start` 在程序化行星系里被拒时的回执 |
| `当前帧拿不到天体几何` | `NAV: 放弃` 的后半句，航线一直停在 `SEEKING` |
| `候选天体=chart:group/1014/g0/s4 b 不是本航点` | `LANDING: 拒绝接近 原因=目标天体没有可降落的地形` 的附带信息 |
| `skipped=1` / `跳过=1` | 到站后被判"不是本航点"，航点被跳过 |
| `VirtualDesignation.planetNameOf` | 玩家看到的名字与内部名字的分叉点 |

**可观察的行为**：

- 船跃迁到 `chart:group/1014/g0/s4`（黑洞中心 + 两颗岩石行星）后，`route start LAND|<玩家看到的名字>|0|0` 直接回「Sol 里没有这个天体」，航线根本不启动。
- 修掉校验之后 `route start` 回「已开始」，但 `route status` 永远 `阶段=SEEKING`，日志反复打 `NAV: 放弃 —— 当前帧拿不到天体几何 天体=(虚拟)…-b`。
- 再修掉几何查找之后船能飞到 `NAV-ARRIVE`，但立刻 `LANDING: 拒绝接近 … 候选天体=chart:group/1014/g0/s4 b 不是本航点`，航点被跳过（`跳过=1`）。

**不成立的行为**（排除误解）：

- 不是"程序化天体不可降落"：同一颗 `b` 手动 `land` / `landing start` 都正常停在 5.000 m。
- 不是"航线解析失败"：`route status` 能完整读出 2 个航点与目标名，说明解析没问题。
- 不是"名字只差前缀"：内部名是 `chart:group/1014/g0/s4 b`（`planet.name`），玩家看到的是 `(虚拟)未知岩石行星-IV-J054521-385740-30M1X-b`（`VirtualDesignation.planetNameOf`），两者没有可比的公共子串。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（PICO Emulator，已装 debug 包） |
| 前置 | 已跃迁进一个**程序化**行星系（本轮：`chart:group/1014/g0/s4`），本系有可着陆的岩石行星 |
| 步骤 | 1. `route start LAND|(虚拟)未知岩石行星-…-b|0|0`（3 个症状分别对应三个阶段的代码） |
| 触发概率 | 必现（只要航点落在程序化行星系里） |

## 3. 根因

**一句话**：航线链路上有三处拿「内部天体名」当「玩家看到的名字」，而程序化行星系里两者不同源。

- **根因 A（路径：`tablet/PortholeEditorHost.kt:startRouteLine`）**：校验航点时用的是 `debugPlanetSystem()`，它恒返回 `SolarSystem.SYSTEM`，与本会话所在行星系无关 ⇒ 任何非 Sol 的航点标签都会被判"不存在"。
  - 单独成立：即使 B/C 都修好，`route start` 也开不起来。
- **根因 B（路径：`tablet/PortholeEditorHost.kt:waypointBodyGeometryOf`）**：用 `planet.name == label` 匹配航点。程序化天体的 `planet.name` 是内部名（`chart:group/1014/g0/s4 b`），而航线里的 `bodyLabel` 是 `VirtualDesignation.planetNameOf(...)` 生成的展示名 ⇒ 每一帧都找不到几何，`NAV` 每帧放弃。
  - 单独成立：航线启动后一步也不飞。
- **根因 C（路径：`tablet/PortholeEditorHost.kt:advanceSystemCruise → applyProximity`）**：接近评估把 `planet.name` 当候选天体标签。`LandingTargetGuard.rejectionFor(navigationTargetLabel, landingCandidateLabel)` 拿"展示名 vs 内部名"比较，判成"候选天体不是本航点"，按设计拒绝接近 ⇒ 航点被跳过。
  - 单独成立：A/B 修好后，到站那一刻仍会被当成"拉到别的天体上"。

**为什么以前没发现**：此前所有航线验收都在 Sol 里做，Sol 天体的 `planet.name` 恰好等于展示名（水星 / 金星 / 地球…）；`VirtualDesignation` 只在程序化系里生成不同的名字，而程序化系航线直到本轮 M1 才第一次被跑通。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 航点校验改用**本会话**的天体表：`session.systemBodyList()` 的 `name` + `id`，并把"哪些可用"打进回执；纯逻辑抽到 `RouteWaypointCheck.firstUnknown` | `tablet/PortholeEditorHost.kt`（`startRouteLine`）· 新增 `autopilot/RouteWaypointCheck.kt` |
| 2 | 航点几何查找按 `VirtualDesignation.planetNameOf(system, planet, index, starDir)` 匹配展示名（中心天体同样走 `centerNameOf`） | `tablet/PortholeEditorHost.kt`（`waypointBodyGeometryOf`） |
| 3 | 接近评估的候选标签改成同一套展示名：行星用 `planetNameOf`、中心天体用 `centerNameOf` | `tablet/PortholeEditorHost.kt`（`advanceSystemCruise` 的两次 `applyProximity`） |

**不变式**（写成可断言的形式）：

> 航线链路上任何用来"认天体"的标签，必须与 `FlightSession.systemBodyList()` 暴露给玩家的 `name` 同源；内部 id 只能做**额外**的匹配键，不能单独充当展示名。
>
> 等价判据：`LandingTargetGuard.rejectionFor(航点标签, 接近候选标签) == null` 必须在**所有**行星系（含程序化系）成立。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM | 新增 `RouteWaypointCheckTest` 6 例（空航线 / 按名匹配 / 按 id 匹配 / 程序化系不再被 Sol 表判死 / 返回第一个未知 / 本系为空）；全量单测见 §6 | JVM 已验证 |
| 模拟器 · 航线启动 | `route start` 在 `chart:group/1014/g0/s4` 回「已开始 航点=2」 | 模拟器已验证 |
| 模拟器 · 巡航与到达 | 日志 `NAV: 飞向 …-b 球心距=0.004384AU …` 逐秒推进 → `NAV-ARRIVE 球心距=0.000024AU 接近壳=0.000024AU（半角=72.5°）` | 模拟器已验证 |
| 模拟器 · 停靠 | `LANDING: 已停靠 … 离地=5.000m`（`DockedInputGate` 已清零杆位/姿态） | 模拟器已验证 |
| 模拟器 · 自动起飞 | `LANDING: 起飞 … → 100.000m` → `起飞到位` → `航点 2/2 请求接近` | 模拟器已验证 |
| 模拟器 · 两航点全程 | `b → c` 两段都 `跳过=0`；随后新包里 `c → b` 同样 `LANDING: 已停靠 离地=5.000m`（17:35:50）+ `起飞到位`（17:36:10） | 模拟器已验证 |

**未验证的部分**：

- 真机（本轮全部在模拟器上跑）。
- 非岩石天体 / 无地形中心天体（黑洞、恒星）作为航点时的回执：本轮 `route start` 只用了岩石行星；黑洞在 `centerProfileOf` 返回 `null`，预期走"脚下没有解析地形"拒绝，未取证。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.autopilot.RouteWaypointCheckTest"
```

日志判据（程序化系里跑一条两航点航线）：

- `ROUTE: 开始 行星系=<非 Sol> 航点=2` 且**不出现** `行星系「Sol」里没有`；
- **不出现** `当前帧拿不到天体几何`；
- 每个航点都要出现 `NAV-ARRIVE` → `LANDING: 已停靠 … 离地=5.000m`；
- 非末航点出现 `LANDING: 起飞 … → 100.000m` 与 `起飞到位`；
- `route status` 终态 `跳过=0`。

## 7. 踩坑教训

1. **同一个概念两套名字时，"默认分支能跑"最会骗人**：Sol 里 `planet.name` 与展示名相同，所以三处错误一起被掩盖；换到程序化系才暴露。
2. **校验用的数据源必须与运行时同一份**：`debugPlanetSystem()` 是一个"看起来能拿到天体"的捷径，它让校验与真实会话脱钩。
3. **到站判据的"候选人标签"也算契约的一部分**：`LandingTargetGuard` 工作正常，错的是喂给它的标签 —— 安全闸门修不了上游的命名分叉，只能让分叉在同一处收敛。

**如果只能留一句**：认天体的标签只能有一个来源 —— 玩家看到的那份；内部 id 只能做额外匹配键。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-23 | 模拟器 | 在 `chart:group/1014/g0/s4` 对程序化行星 b 起一条航线 | —（首次） | — |

## 9. 未决 / 边界

- 展示名的生成依赖 `starDir`（太阳方向），航线里存的是字符串；如果将来天体展示名会随太阳方向重算，航线会失效。当前 `VirtualDesignation` 的入参在同一行星系内恒定，暂不构成问题，但**改展示名规则时必须同时考虑航线存档**。
- 中心天体（黑洞 / 恒星）航点未取证（见 §5）。

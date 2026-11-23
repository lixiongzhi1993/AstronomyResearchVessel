# 修改报告：卫星层落地（月球可锁定 / 可着陆，表面由种子生成）

- 日期：2026-11-10
- 触发：负责人 2026-11-10 定下「反复到达的天体一律种子生成」，并选择「卫星可着陆」
  （`pre_dev_celestial_lab` 预研出的地表算法将来整体替换，见 [ADR-0018](../architecture/ADR-0018-seeded-celestial-sources.md)）
- 影响面：需求 · 设计（天体层级从 2 级变 3 级）· 代码（`universe` / `navigation` / `surface` / `tablet` / `hud` / `warp` / `debug`）
- 相关：[`2026-11-10-seeded-celestial-sources.md`](2026-11-10-seeded-celestial-sources.md)、
  [`2026-11-10-solar-system-dwarf-planets.md`](2026-11-10-solar-system-dwarf-planets.md)、
  [ADR-0018](../architecture/ADR-0018-seeded-celestial-sources.md)

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求 | 「天体」只有恒星 / 行星 / 矮行星，卫星是"将来再说" | 太阳系加入**卫星层**，首颗 = 月球：可锁定、可着陆、有观测值 | 负责人 2026-11-10 选「可着陆」 |
| 2 | 设计（数据） | `PlanetarySystem` 只有 `planets` | 新增 `moons: List<Moon>`（默认空）+ `Moon` 数据类（观测值 5 项，派生量走 `PlanetModel`） | 同上 |
| 3 | 设计（种子） | 种子路径约定写成 `Sol/moon/2/0`（系统 / 类别 / 行星序 / 卫星序） | 实际落地为 **`Sol/moon/月球`**（系统 / 类别 / 卫星名） | 见 §2.2：序号只在"插入一颗卫星"时就整体移位 |
| 4 | 设计（锁定） | `WarpTargetKind` 只有 PLANET / DWARF_PLANET / 中心天体 | 新增 `MOON`：`isCelestialBody=true`、`isPlanetLike=false`（不画绕主星轨道线） | 卫星绕母行星转，画成"绕太阳的轨道"是错的 |
| 5 | 设计（配对） | `SkyBody` 没有身份，目标表按**数组下标**对齐天体 | `SkyBody.bodyId`（恒星 / 行星 / 卫星都带），目标表按 id 匹配、缺失才退回下标 | 见 §2.3：多一层之后下标会静默错位 |
| 6 | 设计（HUD） | `本系=8 行星 + 5 矮行星`；锁定行只写 `轨道 X AU` | 追加 `+ 1 卫星`；轨道半径 < 0.01 AU 时改写 `绕母行星 384 千 km` | 月球半长轴 0.00257 AU，`%.2f AU` 会显示 `0.00 AU` |
| 7 | 设计（地表） | `PlanetLanding` 只接受 `Planet` | 新增卫星重载：`hasAtmosphere=false`、`ROCKY`、种子走 `celestialBodySeedOf` | 月球没有可画的大气壳 |
| 8 | 设计（近域） | T1 球面代理 / T2 曲壳带 / 撞停只认行星 | 统一摊成 `ProxyBodySource`，卫星同链（T1 ≥12°、T2 ≥ 房间尺度阈值、5 m 悬停） | 玩家贴着月面时走的是同一条地表链 |
| 9 | 代码（换算） | `EARTH_RADII_PER_AU` 两处硬编码 `23_455.0`（赤道半径） | 改为 `METERS_PER_AU / EARTH_RADIUS_M`（平均半径）派生 | 与 `BodyScale` 差 0.11%，贴地时"球比地表大一圈" |
| 10 | 代码（调试） | 没有摆到卫星旁的入口 | `moon <半角°> [卫星下标]`（`PlaceNearMoon`）；**壳内（≥72.5°）摆成亚光速**，否则超巡航速第一帧就把船带走 | 模拟器无手柄位姿，靠指令摆位取证 |
| 11 | 代码（地形） | 卫星沿用地形基准振幅 6 km | 卫星 3 km（设计口径"卫星 0.5–3 km"），且**碰撞与 T2 着色器传同一个常量** | 6 km 起伏在 1 737 km 的月球上是放大的；两处各写一个数会"撞在画面之上" |
| 12 | 缺陷修复 | HUD「天体」行只在撞停那一刻有值 | 每帧按半角最大者写名字与真实离地高度；只在"曲壳带已开 / 干扰成立"时显示 | [BUG-0064](../bugs/BUG-0064-hud-nearby-body-missing-when-close.md) |

## 2. 每条变更的展开

### 2.1 月球观测值（手写，不进生成器）

| 项 | 值 | 说明 |
| --- | --- | --- |
| 母行星 | 地球 | `Moon.parentName` 必须是同系统 `Planet.name` |
| 轨道半长轴 | 384 400 km = 0.00257 AU | 地月平均距离 |
| 平均半径 | 1737.4 km = 0.2727 R⊕ | |
| 质量 | 0.01230 M⊕ | 地月质量比 1 : 81.3 |
| 几何反照率 | 0.136 | 满月亮是相位效应，不是高反照率 |
| 公转周期 | 27.32 d | 恒星月（不是 29.53 d 的朔望月） |

派生量（表面重力 0.166 g、平衡温度 ≈ 270 K）**不写在表里**，走 `PlanetModel` 与行星同一套公式。
平衡温度按"只算日距、忽略母行星遮挡"简化 —— 本项目没有时间演化，写死一个"阴影占比"只会更难解释。

**位置是确定性的，不是真实轨道相位**：卫星中心 = 母行星中心 + `r · [cos φ, 0, sin φ]`，
`φ = fnv1a64("Sol/moon/月球")` 派生的固定方位角，且**落在黄道面内**。
真实月球轨道倾斜 5.145°，这里忽略：0.00257 AU 在系内视角下的张角只差千分之几度。

### 2.2 种子路径改用「卫星名」而不是「序号」

ADR-0018 §5 当时写的是 `Sol/moon/2/0`（行星序 / 卫星序）。落地时改成 `Sol/moon/月球`，理由：

- 序号一旦"在中间插入一颗卫星"就整体移位 —— 地球的第二颗卫星会让原来第 2 号的地形
  换到别的天体上，玩家看到的是"返回同一颗星球，地貌全变了"；
- 名字在同一系统里唯一（`WarpTarget.id` 本来就是这个要求），且与 `celestialBodySeedOf`
  的其它路径同一写法；
- 代价是改名等于换地形。这条已经写在 `Moon` 的注释里，改名属于设计变更，要另写报告。

既有行星的种子**保持 `planet.name.hashCode()` 不动**：改了会把地球地形整体换掉。
新增天体一律走 `celestialBodySeedOf`（FNV-1a 64，Python 可复算）。

### 2.3 为什么加 `SkyBody.bodyId`

卫星出现前，"窗外第 i 颗天体"与"目标表第 i 颗"是同一个下标：`bodies[index + 1] → planets[index]`。
多了卫星层之后，只要窗外列表里少一颗（母行星缺失、或被跳过），后面**所有**目标都会错位一格 ——
表现为"点着月球，锁的是木星"。这类错误不会崩、只会错，最难查。

现在 `SkyBody` 带 `bodyId`（恒星 = 中心天体显示名、行星 = 行星名、卫星 = 卫星名），
`systemBodyTargetsOf` 按 id 找，找不到才退回下标（兼容手工构造的旧测试数据）。
锁定目标的 id 仍是名字，所以 `nav lock` 的下标含义变成
`0 = 中心天体，1..N = 行星（含矮行星），N+1.. = 卫星`（帮助里已写清）。

### 2.4 卫星的陆地链

| 环节 | 行星 | 卫星 |
| --- | --- | --- |
| 天体尺度 | `PlanetLanding.bodyScaleOf(planet)` | `bodyScaleOf(systemId, moon)`，**大气恒 false** |
| 视觉档 | `profileOf(planet)` | `profileOf(systemId, moon)`，恒 `ROCKY` |
| 最低带半径 | `surfaceRadiusAuOf(planet)` | `surfaceRadiusAuOf(systemId, moon)` |
| T1 球面代理 | `proxyBodiesOf` 里的一路 | 同一个 `proxyBodiesOf` 的另一路（`ProxyBodySource` 统一） |
| T2 曲壳带 | `buildSurfaceViewPainter` 的 `planet != null` 分支 | `moon != null` 分支（同一 `TerrainSurfacePainter`） |
| 撞停悬停 | `SurfaceContact` 扫掠 + 解析高度场 | 同一条（卫星恒有高度场，所以不会走"平均球面 + 间隙"） |

于是"贴着月面 5 m 悬停"不是新写的一套，而是把卫星接进同一条判据。**没有新增地形代码**：
月球的地貌完全由 `Sol/moon/月球` 这个种子决定，同种子必得同一张月面。

### 2.5 卫星地形振幅取"卫星档"（3 km），且两处同源

`TerrainHeightField.forBody` 的基准振幅原本只有岩质行星档 6 km。设计文档
（`landing-and-terrain.md` §5.2）写的口径是"岩质 2–8 km、**卫星 0.5–3 km**"，
月球（1 737 km）落在 `0.004 R = 6.9 km` 的上界内，所以照抄行星档会得到 6 km 起伏 ——
比设计口径高一倍。

现在 `TerrainHeightField.MOON_BASE_AMPLITUDE_M = 3_000.0`，并且**碰撞侧
（`PortholeEditorHost.terrainFieldOf(systemId, moon)`）与 T2 着色器侧
（`PlanetSurfaceView.painter(terrainBaseAmplitudeM=…)`）传同一个常量**。
两处分开写是这个项目已经踩过的坑（"画出来的山"与"撞停用的山"不是同一座），
所以这个数只允许有一个来源。

### 2.6 `EARTH_RADII_PER_AU` 统一
`SystemSkyFromCruise` 与 `SystemSkyLayout` 各自写着 `23_455.0`（地球**赤道**半径的换算值），
而 `surface` 包的 `BodyScale` 用**平均**半径 6 371 km。差 0.11%，地球上是 7 km。
单测 `surfaceRadiusAuOf` 与窗外角径各按一个口径算，差 0.11% 正好落在"贴地时球比地表大一圈"
那一档。现在两处都从 `SurfaceProximity.METERS_PER_AU / BodyScale.EARTH_RADIUS_M` 派生。

### 2.7 HUD「天体」行（BUG-0064）

验证 `moon 80` 时看到面板同时写着 `天体=—（视野内没有贴近的天体）` 与 `干扰=是`：
`contactBodyLabel` 只在**撞停**分支里赋值，于是"贴近但还没落地"的整段（50°–72.5° 曲壳带、
72.5° 以上干扰范围）读数是空的。改成每帧按半角最大者写名字与真实离地高度，
HUD 侧只在"曲壳带已开或干扰成立"时显示（否则本系里半角最大的永远是主星）。
细节与复测清单见 [BUG-0064](../bugs/BUG-0064-hud-nearby-body-missing-when-close.md)。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/glossary.md`](../glossary.md) §7 / §12 / §13 | 「系内天体」加上卫星；新增设计词条「卫星」（代码名 `Moon` / `WarpTargetKind.MOON`、种子规则、可着陆）；修掉 §13「矮行星暂不作为生成与降落目标」这条过期结论 |
| [ADR-0018](../architecture/ADR-0018-seeded-celestial-sources.md) §5 / §7 | 卫星从「数据模型里没有」改成「已落地」；种子路径更正为 `Sol/moon/<卫星名>` |
| [`2026-11-10-solar-system-dwarf-planets.md`](2026-11-10-solar-system-dwarf-planets.md) §5 | 「卫星（可着陆）」一行从「未做」改成「已落地」并指向本报告 |
| `docs/changes/README.md` | 本报告加一行索引 |
| [`docs/bugs/BUG-0064`](../bugs/BUG-0064-hud-nearby-body-missing-when-close.md) | 新增缺陷记录；`docs/bugs/README.md` 的症状表与索引表各加一行 |
| [`docs/design/navigation.md`](../design/navigation.md) §"星体只锁定、不跃迁" | 卫星从「暂不存在」改成「已存在，按 `bodyId` 配对」；本系星体列表加上卫星 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 全量单测 | 152 套 / **1490 例** / 0 失败 | `模拟器已验证`（JVM，纯逻辑） |
| `MoonBodyTest` 13 例 | 观测值对公开值、位置在黄道面且确定性、`bodyId` 配对、可锁定、`surfaceRadiusAuOf` 与窗外角径同口径、HUD 文案、**卫星地形振幅 3 km 且不超过 `0.004 R`** | 同上 |
| `DebugCommandParserTest` | `moon 80` / `moon 80 1` / 越界 / 非法角度的解析 | 同上 |
| 装机 + `status` | `天体=15`（1 中心 + 8 行星 + 5 矮行星 + 1 卫星） | `模拟器已验证` |
| `hud status` | `本系=8 行星 + 5 矮行星 + 1 卫星` | `模拟器已验证` |
| `nav lock 14` | `导航：已锁定 月球（卫星）`；HUD `锁定=月球（绕母行星 384 千 km · 偏 0.46°）` | `模拟器已验证` |
| `moon 80`（超巡摆位，修复前） | `SURFACE-GATE: 触地悬停 天体=月球 … 悬停=5.0m`、`SURFACE-BAND: 进入曲壳带 天体=月球`；HUD `天体=月球（半角 87.4° · 离面 5 m）` | `模拟器已验证`（画法/观感未验） |
| `moon 80`（亚光速摆位，修复后） | 稳定停在月面上方：`天体=月球（半角 80.0° · 离面 25.9 km）`、`干扰=是`，船位不再被巡航速度带走 | `模拟器已验证` |
| 真机 | 未跑 | `未验证` |
| 索引校验 | `python tools/index/build_index.py --check` → 退出码 0（新增 `MoonBodyTest.kt` 一行探针） | `模拟器已验证`（脚本判定） |

**已知的模拟器读数**：T2 曲壳带满覆盖时单扇窗光栅化约 1.2 s（[`2026-11-07`](2026-11-07-b-tier-visual-downgrade.md) 已记录），
月球贴脸时 3 扇 A 档窗 ⇒ 帧间隔约 4 s。这是**既有读数、不是本变更引入**，真机数字未测。

## 5. 没覆盖的（明确留给下一次）

| 项 | 状态 |
| --- | --- |
| 小行星带（远看淡环带、近看雾气 + 陨石） | **未做**（负责人已指定形态） |
| 月球以外的卫星（木卫 / 土卫 …） | **未做**：只加了地球这一颗，数据表加行即可，但它们的探测器级细节还没人定 |
| 卫星的环形凹陷地形 | **未做**：`TerrainHeightField` 的"环形凹陷（坑）"本来就没实现（陨石坑缺失在月球上比在行星上更显眼） |
| 真实月球轨道倾角 / 相位 | **未做**：按 ADR-0018「外观用种子、测位用数据」摆成确定性方位角 |
| 母行星遮挡（卫星进出母星阴影） | **未做**：没有时间演化，平衡温度按日距算 |
| 地球单独建模 | **未做**，待负责人给方向 |

## 6. 未决问题

1. **卫星的 T2 进带阈值**：现在与行星共用 `surfaceShellHandoverDeg()`（房间尺度算出的约 50°），
   而月球半径只有地球的 0.27 —— 同样的角径下窗外细节更少。这个阈值该不该按天体尺寸调，未验。
2. **`WarpTarget.distanceLightYears` 对卫星是"绕母行星距离"**，不是到主星距离。
   导航页/跃迁落点目前只拿它当显示用；将来若有"按距离排序"的界面，这里会与行星不可比。
3. **卫星的 HUD 高度只在"贴近时"报**（BUG-0064 的闸门）：50° 以下窗外还看得见整颗球，
   但面板不报它。要不要把闸门放到"球面代理已接管"那一档（约 12°），未定。

> 已解决：调试摆位不再把船甩走 —— `moon <半角>` 在壳内（≥ 72.5°）摆成亚光速，
> 于是"摆到月面 26 km"真的是停在月面 26 km（此前超巡航速第一帧就把船带进地心再弹到 2 000 km 外）。

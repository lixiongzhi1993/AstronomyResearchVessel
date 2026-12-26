# ADR-0018：天体一律程序生成，来源经注册表可替换

| 项 | 值 |
| --- | --- |
| 日期 | 2026-11-10 |
| 状态 | 已采纳 |
| 决策人 | 项目负责人（2026-11-10 会话） |
| 影响面 | `universe`（来源注册表 / 种子派生）· 后续 `surface`（地形）· `warp`（锁定）· `navigation`（轨道线） |
| 相关 | [ADR-0002](ADR-0002-universe-generation.md) · [ADR-0003](ADR-0003-space-scale-and-coordinates.md) · [`algorithm-provenance.mdc`](../../.cursor/rules/algorithm-provenance.mdc) · [`modular-decoupling.mdc`](../../.cursor/rules/modular-decoupling.mdc) |

## 1. 背景与需求原文

> **负责人 2026-11-10**：「对于玩家可能反复到达的天体，采用 seed 程序生成天体的方式，
> 生成方式需要封装好，后续子项目预研出效果更好的生成算法则可以直接替换。
> 这种方式后续各种天体数据只需要保存一串或者几串 seed 数据，根据唯一 seed 直接生成并加载
> 天体 / 天文结构即可，对于已有天文数据的天体 / 天文结构也可以根据天文信息反向解算成对应的 seed。
> 除非特殊天体（比如地球后续需要单独建模），其他天体 / 天文结构尽量采用程序生成的方式。」

三条要求：

| # | 要求 | 现状（2026-11-10 核实） |
| --- | --- | --- |
| R1 | 天体数据只存 seed，按 seed 生成 | **已满足（程序化天体）**：`PlanetarySystemGenerator.generate(id, seed)`；地形 `TerrainChunkKey(bodySeed, face, level, x, y)` |
| R2 | 生成方式封装好、可整体替换 | **未满足**：`ProceduralUniverse.planetarySystemOf` 直连 `PlanetarySystemGenerator` 与 `SolarSystem`（具体单例） |
| R3 | 真实天体由数据反向解算成 seed；特殊天体（地球）单独建模 | **部分不成立**，见 §2 |

## 2. 决策与关键论证

### 2.1 决策

1. **引入 `PlanetarySystemSource` 接口 + `PlanetarySystemSources` 注册表**。
   调用方只认接口；换算法 / 加来源只改注册表一行。
2. **真实天体不做"反向解算种子"，改为两层分工**：天体测量用手写观测值，外观用种子生成。
3. **天体种子由路径派生**（`celestialBodySeedOf("Sol/planet/2")`），不落存档；
   存档里没有种子字段。
4. 特殊天体（地球）走**外观覆盖档**（`LandingVisualProfile` / `PlanetSurfaceKind` 已有这条缝），
   不新开一条渲染链。

### 2.2 为什么"真实天体反向解算成 seed"不可行（必须写清，否则会被重新当作待办）

当前生成器的映射是**伪随机哈希**，不是可逆的连续映射：

```
seed ──SplitMix64──▶ 抽主星质量 ──▶ 抽行星数 ──▶ 抽每颗行星的周期/半径/质量/反照率
```

要让"太阳 + 8 颗行星 × 5 个物理量"同时落进观测值邻域，等于在 2⁶⁴ 个种子中
找同时命中几十个独立实数区间的那一个。以半径 1% 容差粗估，单颗行星约 10⁻⁶ 概率，
八颗同时命中约 10⁻⁴⁸ —— **不是"难"，是量级上不可能**。

可行的只有两种：

| 方案 | 做法 | 代价 |
| --- | --- | --- |
| A（采纳） | 真实天体的**观测值手写**，外观由种子生成 | 每颗真实天体多存约 48 字节；不违反"不存大资产" |
| B（否） | 把生成器改成"可逆"，用观测值反解参数 | 等于取消随机生成（每颗星都要反解出参数），R1 的收益全部丢掉 |

方案 A 同时满足 R1 的**实质意图**（不存贴图 / 网格 / 地形，只存极小的数）与 R3 的**可核对性**
（地球必须真的在 1 AU，否则"以太阳系为样本"不成立）。

### 2.3 三层分工（真实 / 程序化共用同一套公式）

| 层 | 真实天体（太阳系） | 程序化天体 |
| --- | --- | --- |
| 天体测量（半长轴 / 半径 / 质量 / 反照率） | 手写观测值（`SolarSystem`） | 生成器抽样 |
| 外观（地形 / 云 / 贴图） | 种子派生（`bodySeed`） | 同一套 |
| 派生量（重力 / 平衡温度 / 周期） | 同一套公式（`PlanetModel` / `orbitalPeriodYears`） | 同一套 |

第 3 行是既有的硬约束（`SolarSystem` 类注释）：派生量**不许手写**，
否则样本系统与生成系统的读数会来自两条公式。

## 3. 接口形状

```kotlin
interface PlanetarySystemSource {
    val name: String
    fun systemOfOrNull(systemId: String, seed: Long): PlanetarySystem?
}

object AuthoredPlanetarySystemSource    // 真实数据：只认领 Sol
object ProceduralPlanetarySystemSource  // 兜底：永远认领
object PlanetarySystemSources {         // 顺序即优先级
    fun systemOf(systemId: String, seed: Long = 0L): PlanetarySystem
}
```

约束：

- 注册表里**必须有一个永远认领的来源**（当前是程序化），否则 `systemOf` 抛异常；
  单测 `注册表永远能给出系统` 守着这条。
- 真实数据来源**忽略 seed**：观测值不能随平行宇宙变。
- 同一 `id + seed` 必须永远给出同一个系统（确定性），单测守着。

## 4. 与预研工程的接法

`pre_dev_celestial_lab`（2026-11-12 起在 `E:\pico\labs\`，独立仓库；`descent/` 正在做的地形与大气）产出新算法时：

1. 在预研工程里实现 `PlanetarySystemSource` 的等价物（或直接搬实现）；
2. 在 `PlanetarySystemSources.ordered` 插一行（例如 `DenserSurfaceSource`）；
3. 调用方（落点 / 预加载 / 调试摆位 / HUD / 锁定 / 轨道线）**一行不改**。

替换的判据不是"新算法更好看"，而是同一 `id + seed` 下**能通过同一批单测**
（确定性、地球 1 AU、行星数下限、派生量同源）。外观差异走人眼 + 截图对照。

## 5. 代价与边界

| 项 | 说明 |
| --- | --- |
| 真实天体存储 | 每颗约 6 个 double（48 字节）。太阳系 8 颗 + 中心天体 ≈ 0.5 KB，可忽略 |
| 真实天体的地形 | **仍是生成的**：地球地形不会等于真实大陆轮廓，除非另做"地表覆盖图"（本轮不做） |
| 卫星 | **已落地**（2026-11-10）：`PlanetarySystem.moons` + `Moon`，种子路径 `celestialBodySeedOf("<系统>/moon/<卫星名>")`；可锁定、可着陆，见 [`2026-11-10-moon-body-and-seeded-surface.md`](../changes/2026-11-10-moon-body-and-seeded-surface.md) |
| 小行星带 | 未做。负责人 2026-11-10 指定形态：远看淡环带，近处雾气 + 陨石模型 |
| 依赖方向 | `universe` 内部新增一层接口，不引入新包依赖；`surface` 仍只依赖 `universe`（`PlanetLanding` 是唯一桥） |

## 6. 验收

| 判据 | 手段 | 档位 |
| --- | --- | --- |
| 真实数据来源认领太阳系、地球 1 AU | `CelestialSystemSourceTest` | `模拟器已验证`（同源代码在模拟器跑通） |
| 真实天体不随种子变 | 同上 | 同上 |
| 程序化来源兜底任意 id | 同上 | 同上 |
| 同 id + seed 确定性 / 换 seed 结果不同 | 同上 | 同上 |
| 天体种子跨语言可复算 | 同上（FNV-1a 64 已知值对表） | 同上 |

## 7. 未决

- 地球"单独建模"的具体形态（真实大陆轮廓贴图？还是手工地表剖线？）——待负责人给方向。
- 卫星**已落地**（2026-11-10）：`PlanetarySystem.moons` + `systemBodyTargetsOf` 摊开卫星 +
  `PlanetLanding` 接受卫星 + 撞停悬停同一条链。见
  [`docs/changes/2026-11-10-moon-body-and-seeded-surface.md`](../changes/2026-11-10-moon-body-and-seeded-surface.md)。
  2026-12-27 已在第 9 节补齐主要卫星目录和无资料时的生成。环形坑地形与母行星投影不在这次变更内。
- 矮行星**已落地**（2026-11-10，同一天）：太阳系现有 8 行星 + 5 矮行星 = 13 个轨道天体，
  见 [`docs/changes/2026-11-10-solar-system-dwarf-planets.md`](../changes/2026-11-10-solar-system-dwarf-planets.md)。
- 小行星带（远看淡环带 / 近看雾气 + 陨石）：**未开工**，负责人已指定形态。

## 8. 外观身份与分型分开计算

2026-12-23 整理，已实现。开发人员要求同一位置的玩家看到尽量一致的行星，并明确排除用随机数生成外观种子或选择类型。此决策限定在行星外观 v2，前文的布局生成器继续产生原有恒星、轨道和行星物理量。

1. **身份用于复现纹理。** [SurfaceIdentity](../../app/src/main/java/com/spacetraveler/planet/SurfaceStyle.kt) 从版本化的稳定路径计算外观种子。目录键或原始轨道槽固定时，改显示名、换设备、先访问其他天体都不应改种子。保留原文件键，让已有地形、星环、高清包与唱片仍能找到原资产。
2. **资料和物理条件决定类型。** [PlanetSurfaceRules](../../app/src/main/java/com/spacetraveler/universe/PlanetSurfaceRules.kt) 优先查目录，缺资料时按固定条件分型。光谱稀有程度只影响候选范围。不按 seed 抽签、按邻居重新分配或为满足全表占比调换类型。这允许相邻天体相似，也避免在星表中加入无关条目后重排已有外观。

复现前提是星表、宇宙参数、原始槽位和配方版本相同。设备的资源就绪时间和着色器档位仍可影响画面。参见[分型与兼容规则](../design/smooth-landing-appearance.md#行星外观-v2)、[双进程复验](../changes/2026-12-22-deterministic-planet-appearance.md#4-验证)和 [PlanetSurfaceRulesTest](../../app/src/test/java/com/spacetraveler/universe/PlanetSurfaceRulesTest.kt)。

## 9. 卫星以母行星为资料与生成的边界

2026-12-27，已实现。依据[需求清单](../requirements/notes-2026-12-27.md)的资料优先与逐项补值要求，保留现有星系来源注册表。卫星归属由每颗母行星单独决定。

- [MoonModel.forSystem](../../app/src/main/java/com/spacetraveler/universe/MoonModel.kt)区分目录中的空表、已列出的天体与没有条目的母星。空表明确无卫星。已列出的对象只补缺失字段，不用概率额外增加未列出的兄弟。无条目才决定是否生成及生成多少颗。
- 使用原母行星的外观身份，缺失时回退到星系内的母行星路径。后缀 `/satellites/v1` 派生的子种子与宇宙种子组合。卫星布局不消耗行星生成器的序列，调换母行星顺序不重抽其它母星，也不改变既有行星外观分型。
- 物理位置、导航和存档共用原身份。缩略图按母星进行局部排布，不把图标距离写入航点。见[生成条件](../design/universe-generation.md#34-轨道与卫星)、[轨道与示意图](../design/planetary-orbit-model.md#卫星的实景与图示坐标)及[生成回归](../../app/src/test/java/com/spacetraveler/universe/MoonModelTest.kt)。

# 修改报告：天体一律程序生成，来源经注册表可替换

- 日期：2026-11-10
- 触发：负责人 2026-11-10 会话提出（在讨论"卫星可着陆 / 矮行星 / 小行星带"如何落地时）
- 影响面：需求 · 架构（`universe` 新增来源接口与注册表）· 代码（`ProceduralUniverse` 的入口）
- 决策记录：[ADR-0018](../architecture/ADR-0018-seeded-celestial-sources.md)

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求确立 | 天体数据来源没有统一约定 | **天体一律程序生成；生成方式封装好、可整体替换**；只有特殊天体（地球）单独建模 | 负责人 2026-11-10 原话 |
| 2 | 架构 | `ProceduralUniverse.planetarySystemOf` 直连 `PlanetarySystemGenerator` 与 `SolarSystem`（具体单例 + 一处 `if (id == Sol)`） | 新增 `PlanetarySystemSource` 接口 + `PlanetarySystemSources` 注册表（顺序即优先级，程序化兜底） | ADR-0018 §2.1；`modular-decoupling.mdc`「接口 + 注册表」 |
| 3 | 技术修正 | 设想"真实天体按天文信息反向解算成 seed" | **不可行**（伪随机哈希不可逆，八颗行星同时命中观测值约 10⁻⁴⁸）；改为**两层分工**：天体测量用手写观测值、外观用种子生成 | ADR-0018 §2.2（本轮核实） |
| 4 | 新约定 | 地形种子 = `planet.name.hashCode()`（既有星球保持不动） | **新增天体**（卫星 / 矮行星 / 小行星）一律用 `celestialBodySeedOf("Sol/moon/2/0")` 派生，路径不进存档 | ADR-0018 §2.1；跨语言可复算（预研工程要用 Python 对照） |
| 5 | 未变 | 派生量一律走 `PlanetModel` / `orbitalPeriodYears` | 不变（真实天体与生成天体同源） | `SolarSystem` 类注释的既有硬约束 |

## 2. 每条变更的展开

### 2.1 来源接口 + 注册表

**原来的设计**：`ProceduralUniverse.planetarySystemOf(systemId, seed)` 内部是
`if (systemId == SolarSystem.ID) SolarSystem.SYSTEM else PlanetarySystemGenerator.generate(...)`。
类注释写着"放在这里而不是让每个调用方自己判，是因为这条路有 3 个入口"——判断集中了，
但**实现是硬的**：换算法要改这个函数，加"真实数据来源"要再加一个 `if`。

**新的设计**：

```kotlin
interface PlanetarySystemSource {
    val name: String
    fun systemOfOrNull(systemId: String, seed: Long): PlanetarySystem?
}
object AuthoredPlanetarySystemSource    // 真实数据；只认领 Sol；忽略 seed
object ProceduralPlanetarySystemSource  // 兜底；永远认领
object PlanetarySystemSources           // 顺序即优先级；systemOf 取首个认领者
```

- 注册表里**必须有一个永远认领的来源**，`systemOf` 找不到时 `error(...)`
  （编码错误要炸，不要静默返回一个假系统）。
- 真实数据来源**忽略 seed**：观测值不能随平行宇宙变。
- 新增来源（例如把 `pre_dev_celestial_lab` 的算法接进来）只改 `ordered` 一行。

**为什么改**：负责人明确要求"封装好、后续预研出更好的算法可以直接替换"；
且 `modular-decoupling.mdc` 允许"只为已经出现的第二个实现抽接口"——
这里第二个实现（手写太阳系 vs 程序生成）**早已存在**，不是提前抽象。

**影响**：`ProceduralUniverse.planetarySystemOf` 变成一行委托；上游（落点、预加载、
调试摆位、HUD、锁定、轨道线）**零改动**。

**没覆盖的**：卫星 / 矮行星 / 小行星带的数据层都还没做（见 §5）。

### 2.2 真实天体不做反向解算

**原来的设想**：「已有天文数据的天体也可以根据天文信息反向解算成对应的 seed」。

**核实结论**：对当前生成器**不可行**。`seed → SplitMix64 → 抽样` 是伪随机映射，
不是可逆的连续函数；要让"太阳 + 8 行星 × 5 物理量"同时落进观测值区间，
需要在 2⁶⁴ 个种子里命中几十个独立实数区间，量级约 10⁻⁴⁸。

**替代设计（两层分工）**：

| 层 | 真实天体 | 程序化天体 |
| --- | --- | --- |
| 天体测量 | 手写观测值（约 48 字节/颗） | 生成器抽样 |
| 外观（地形 / 云 / 贴图） | 种子生成 | 同一套 |
| 派生量 | 同一套公式 | 同一套 |

这仍然满足"只存极小的数、不存资产"的实质意图，同时保住"地球必须真的在 1 AU"这个
可核对性要求（`SolarSystem` 类注释里写明"否则以太阳系为样本这句话不成立"）。

### 2.3 天体种子路径约定

新天体（卫星 / 矮行星 / 小行星）的种子一律由路径派生：

```
Sol/planet/2      地球
Sol/moon/2/0      地球的第 0 颗卫星（月球）
Sol/dwarf/8       第 9 个轨道天体（矮行星，按半长轴顺序）
```

**既有星球不改**：`PlanetLanding.bodyScaleOf` 仍用 `planet.name.hashCode()`。
换掉会让地球地形全部变样（跨会话一致性没坏，纯属无收益的破坏）。
新规则只约束**新增**天体，并在 ADR-0018 里写明了两者的过渡关系。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/architecture/ADR-0018-seeded-celestial-sources.md`](../architecture/ADR-0018-seeded-celestial-sources.md) | 新增：决策、反向解算不可行的论证、三层分工、接口形状、与预研工程的接法 |
| `docs/changes/README.md` | 本报告加一行索引 |
| `docs/bugs/BUG-0063-locked-target-geometry-frozen.md` | 同轮修复的锁定几何冻结缺陷（独立记录） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `CelestialSystemSourceTest`（新增 8 例） | 真实来源认领 Sol 且地球 1.00 AU、真实天体不随种子变、程序化兜底、同 id+seed 确定、换 seed 变、天体种子跨语言对表、未认领返回空 | `模拟器已验证`（同源代码在模拟器跑通） |
| 全量单测 | 见交付时的套件数 / 用例数 | `模拟器已验证` |
| 装机冒烟 | `OPENING … 天体=9 弧=8`、锁定天王星后 `偏` 随船位变 | `模拟器已验证`（同轮 BUG-0063 复验） |

**未验证的部分**：

- 真机未跑（纯 JVM 逻辑，无平台调用）。
- 预研算法替换的接口适配**未**做（等 `pre_dev_celestial_lab/descent` 收口）。

## 5. 没覆盖的（明确留给下一次）

| 项 | 状态 | 说明 |
| --- | --- | --- |
| 矮行星（谷神星 / 冥王星 / 妊神星 / 鸟神星 / 阋神星） | **未做** | 数值已核（半长轴 2.767 / 39.482 / 43.13 / 45.79 / 67.78 AU）。做的话会新增 `PlanetKind.DWARF_PLANET`（`kindOfRadiusEarth` 按半径判不出来） |
| 小行星带 | **未做** | 负责人指定形态：**远看淡环带，靠近后"雾气滤镜" + 附近陨石模型**（陨石模型优先查可商用素材，否则程序化几何） |
| 卫星（可着陆） | **未做** | 负责人选定"可着陆"。地形链已是纯种子（`TerrainChunkKey(bodySeed, face, level, x, y)`），所以地形本身不是阻塞项；阻塞项是 `PlanetarySystem` 没有卫星层、`systemBodyTargetsOf` 不摊卫星、`PlanetLanding` 只接受 `Planet` |
| 地球单独建模 | **未做** | 待负责人给方向（真实大陆轮廓贴图 / 手工地表剖线） |

## 6. 未决问题

1. **卫星的轨道数据从哪来**：真实卫星（月球）用手写观测值，还是生成器给？
   按 §2.2 的分工推，真实卫星也该手写（月球 0.00257 AU / 0.2726 R⊕）。
2. **可着陆卫星的最低带半径**：月球没有大气，`LandingVisualProfile` 的 "无大气" 分支能直接用，
   但要确认陨石坑（`TerrainHeightField` 里"环形凹陷 未实现"）是否需要先补 ——
   没有坑的月球读起来不像月球。
3. **小行星带与"可锁定"的关系**：陨石模型是纯视觉，还是能锁定/采集？文档里没定。

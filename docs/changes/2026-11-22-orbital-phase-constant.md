# 修改报告：天体运动口径定为「轨道与相位恒定」，移除只被测试引用的开普勒求解

- 日期：2026-11-22
- 触发：执行缺口补全计划 `P1-A8`，负责人在两个方案里选 **②**（明确恒定 + 删死代码）
- 影响面：设计 · 代码（`celestial` / `navigation`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计定稿 | 缺口 #11 一直写着"行星位置由 `systemId.hashCode()` 抖动、卫星固定偏移、开普勒实现只被测试引用"，口径未拍板 | **正式口径**：公转相位与自转都是**布局常量，不随时间演化**；同一 `(系统 id, 天体序号)` + 同一船位，任意两次读到的方位与半角逐位相同 | 负责人 2026-11-22 选 `a8_constant` |
| 2 | 删除代码 | `celestial/orbit/OrbitalElements.kt`（JPL Table 1 轨道根数 + 开普勒方程求解 / 轨道采样）与 `celestial/orbit/SolarSystemCatalog.kt`（太阳系 9 体数据表） | 两个文件删除；对应的 `OrbitalMechanicsCatalogTest` 一并删除 | 产品路径 0 调用，全项目只有该测试引用（`rg OrbitalMechanics\.` / `SolarSystemCatalog\.` 逐条核对） |
| 3 | 新增锁 | 无 | `SystemSkyFromCruiseTest.同一系统同一船位两次生成的窗外天体逐位一致（相位恒定）`：两次 `bodiesOf` 的标签 / 方位 / 半角必须逐位相同 | 把"不许偷偷加时间项"变成可失败的用例 |
| 4 | 注释与文档 | 散落在 `SystemCruiseState`、`universe-visuals.md`、`universe-generation.md` 的"相位不演化"只是零散说明 | 统一到 [`planetary-orbit-model.md`](../design/planetary-orbit-model.md) §5（口径表 + 理由 + 什么时候必须改回 + 验收）；各处只留指针 | `design-change-report.mdc`「设计文档是权威，报告只记从什么改到什么」 |

## 2. 每条变更的展开

### 2.1 口径：轨道与相位恒定

**原来的设计**（缺口审查 §二 #11，`docs/review/module-gap-audit-2026-11-22.md`）：

> 天体运动静态：行星位置由 `systemId.hashCode()` 抖动、卫星固定偏移、开普勒实现只被测试引用。

**新的设计**（可执行细节见 `planetary-orbit-model.md` §5）：

| 量 | 现在是什么 | 是否随时间演化 |
| --- | --- | --- |
| 行星方位角 | `bodyAzimuthRadians(systemId, index, count)` = 均匀扇格 + 确定性抖动（扇格 35%） | ❌ 常量 |
| 轨道线 | `SystemOrbitRings` 共用同一份方位角与半长轴 | ❌ 常量 |
| 卫星位置 | 母行星中心 + `r·[cos φ, 0, sin φ]`，φ 确定性 | ❌ 常量 |
| 自转 | 没有"当前自转角"这个量；地表坐标系由 `SkyToBodyFrame` + `PhaseBasis` 定 | ❌ 不模拟 |
| 昼夜相位 | `PlanetPhase` 按"太阳方向 · 球面法线"着色 | 随**船位**变，不随时间变 |

**为什么改（为什么选②而不是①）**：

1. 全项目没有统一时间轴（没有 `gameTime`），任何"按时刻算相位"都要先造时钟；而目前没有任何功能需要它。
2. 存档 v1（P1-A7）只存"船在哪"，不存"过了多少秒"；加时间项必须同时改存档格式，否则每次启动排布都会变。
3. 分钟级会话里内行星位移不可见，收益接近 0，却会把风险摊到天图 / 轨道线 / 地表经纬 / 日照四个消费方。

**影响**：

- `celestial/orbit` 只剩 `SolarRingTable.kt`（土星环带数据，不是轨道求解，保留）。
- 将来做真星历时，原件在子项目 `E:\pico\labs\pre_dev_celestial_lab`（提交 `e56fa02`），
  不需要从本仓库历史里找（本仓库重建后这些文件本来就是未跟踪状态）。
- `docs/bugs/BUG-0132` 里引用过 `SolarSystemCatalog.mars()` 的配色来源，该引用改为"已移除（A8-②）"。

**没覆盖的**：

- 没有引入时间轴，也没有为将来预留 `gameTime` 参数（按 `modular-decoupling.mdc`：只为已经出现的第二个实现抽接口）。
- 星图侧的缩略轨道与抵达侧的轨道几何同构（`planetary-orbit-model.md` §3 的 D3）仍未做，与本决策无关。

### 2.2 删除死代码

**删除文件**（含文件头记录的来源说明一并消失，来源已转记到 ADR-0021 修订段）：

| 文件 | 行数 | 引用方 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/celestial/orbit/OrbitalElements.kt` | 约 200 | 只有 `OrbitalMechanicsCatalogTest` |
| `app/src/main/java/com/spacetraveler/celestial/orbit/SolarSystemCatalog.kt` | 约 650 | 只有 `OrbitalMechanicsCatalogTest` |
| `app/src/test/java/com/spacetraveler/celestial/OrbitalMechanicsCatalogTest.kt` | 约 160 | 测试自身 |

**保留**：`celestial/orbit/SolarRingTable.kt`（环带内外径 / 光学厚度 / 反照率，属 `ADR-0021` 的环光学预研，不是开普勒求解）。

**不变式**（可断言的一句话）：
`rg "import com\.spacetraveler\.celestial\.orbit" app/src` → **0 命中**，
`rg "OrbitalMechanics\.|SolarSystemCatalog\." app/src/main/java app/src/test/java` → **0 调用**
（只剩两处注释历史记述，一处指向"已移除"，一处说明色号来源）。

### 2.3 新增回归锁

```kotlin
@Test
fun `同一系统同一船位两次生成的窗外天体逐位一致（相位恒定）`() {
    // 若有人引入时间项、无种子随机或"按帧推进的相位"，两次调用会不同 ⇒ 立刻红
    val first = SystemSkyFromCruise.bodiesOf(system, cruise, Vec3.FORWARD)
    val second = SystemSkyFromCruise.bodiesOf(system, cruise, Vec3.FORWARD)
    // 标签 / direction.xyz / halfAngleDegrees 全部 0 容差比较
}
```

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/design/planetary-orbit-model.md`](../design/planetary-orbit-model.md) | 新增 §5（口径表 / 四条理由 / 已移除文件表 / 什么时候必须改回① / 验收）；状态行补本决策 |
| [`docs/design/universe-generation.md`](../design/universe-generation.md) | 「轨道相位」一行改为"由 `(systemId, index)` 确定性给出、不随时间演化"，链到 §5 |
| [`docs/design/universe-visuals.md`](../design/universe-visuals.md) | "角位置是显示约定"一段补正式口径指针 |
| [`docs/architecture/ADR-0021-celestial-lab-integration.md`](../architecture/ADR-0021-celestial-lab-integration.md) | 阶段 A 修订段：两个文件已移除、原因、原件位置、保留 `SolarRingTable` |
| [`docs/glossary.md`](../glossary.md) | §13 补「轨道相位（恒定）」一行 |
| [`docs/plans/2026-11-22-gap-closure-plan.md`](../plans/2026-11-22-gap-closure-plan.md) | `P1-A8` 标完成（②）；缺口 #11 标已决 |
| [`docs/bugs/BUG-0132-mars-rendered-with-earth-template.md`](../bugs/BUG-0132-mars-rendered-with-earth-template.md) | `SolarSystemCatalog.mars()` 的引用补"（该函数已于 A8-② 移除，色值保留在 `PlanetAppearance`）" |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 编译 | `.\gradlew.bat :app:assembleDebug` 通过 | 未验证（JVM）→ 通过 |
| JVM | 全量 **2985 例 / 0 失败 / 1 skipped**（删除 `OrbitalMechanicsCatalogTest` 6 例、新增相位恒定锁 1 例） | 未验证（JVM）→ 通过 |
| 模拟器 | 地球 23°N/220°E、离地 150 m 定点：第一次与 60 s 后第二次读数逐位相同 —— 太阳 `夹角=112.09° / 方位=157.59° / 俯仰=-66.00° / 距离=149,592,051 km`，月球 `127.90° / -127.99° / +3.77° / 384,799.0 km`，`surface where` 经纬与姿态也一字不差 | `模拟器已验证` |
| 静态判据 | `import com.spacetraveler.celestial.orbit` → 0；`OrbitalMechanics.` / `SolarSystemCatalog.` 调用 → 0（仅剩注释历史） | 通过 |

## 5. 未决问题

1. **时间轴要不要做**：本决策只保证"现在不做不撒谎"。若产品出现时间加速、会合窗口、日出日落时刻、跨会话时间感，
   必须按 §5.4 一次改全（时钟 → 存档 → 方位角 → 天图 → 日照 → 卫星），不允许只动方位角。
2. **星图与抵达的轨道同构（D3）**：仍待做，与本决策独立。
3. 真机未验证（无设备），本项无平台相关行为，真机风险低。

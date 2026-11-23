# BUG-0129：黑洞测试系的两颗伴星落在同一方位（重叠成一颗光点）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-18 |
| 最后更新 | 2026-11-18 |
| 状态 | 已修复 · JVM 已验证（模拟器只验了系统可达，未做人眼取证） |
| 复现次数 | 1（本轮新增位置契约测试时发现） |
| 影响模块 | `navigation`（`SystemSkyFromCruise`）、`universe`（`BlackHoleTestSystem`） |
| 回归锁 | `BodyPositionContractTest.黑洞测试系的两颗伴星各在自己的半长轴上 且方位不同` |
| 相关文档 | [`BUG-0127`](BUG-0127-terrain-follows-warp.md)、[`BUG-0128`](BUG-0128-surface-view-hide-log-spam.md)（同一轮审查） |

## 1. 现象（关键词优先）

| 关键词 | 说明 |
| --- | --- |
| `伴星` / `中子星` / `白矮星` / `BH-Test B` / `BH-Test C` | 涉及的天体 |
| `同一方位` / `重叠` / `夹角 0.00°` / `24.2642°` | 观测量 |
| `companionAzimuthRadians` / `fnv1a64` / `bodyAzimuthRadians` | 代码入口 |

**可观察的行为**：

- 黑洞测试系（`bh`）里，绕转的中子星（0.5 AU）与白矮星（2.0 AU）**方位角几乎相同**
  （实测两者都是 24.2642°）。从天体中心看是两条几乎重合的射线，从船上看到的是**一个光点**，
  近的那颗把远的那颗挡掉。
- 两条 `.tmp-shots/2026-11-18-tour/space-blackhole.png` 类取证里，伴星本来就只有"窗外光点"级别，
  少一颗极难察觉 —— 这也是它一直没被看见的原因。

**不成立的行为**：

- 不是"伴星没建出来"：`status` 的天体数 = 3（黑洞 + 中子星 + 白矮星），`bh` 回包与
  `EDITOR-HOST: [黑洞测试] ... 伴生=中子星@0.5AU/白矮星@2.0AU` 都正常。
- 不是半长轴摆错：两颗的距离分别精确是 0.5 AU 与 2.0 AU（修复前也正确）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | JVM（`BodyPositionContractTest`） |
| 前置 | 无 |
| 步骤 | 取 `SystemSkyFromCruise.companionCentersLocalAuDouble(BlackHoleTestSystem.SYSTEM)`，算两个方位的夹角 |
| 触发概率 | 必现（确定性种子） |

## 3. 根因

**一句话**：伴星方位角走的是**名称哈希的高 53 位**，而 FNV-1a 对"只差最后一个字符"的字符串
高位雪崩很弱，两个名字算出的值几乎相同。

- 旧实现（`navigation/SystemSkyFromCruise.kt`）：

```kotlin
fun companionAzimuthRadians(systemId: String, companionName: String): Double {
    val unit = (fnv1a64("$systemId/companion/$companionName") ushr 11).toDouble() / (1L shl 53).toDouble()
    return unit * 2.0 * PI
}
```

- 实测（Python 复算同一公式）：

| 输入 | FNV-1a 64 | `(h ushr 11) / 2^53` | 方位角 |
| --- | --- | --- | --- |
| `BH-Test/companion/BH-Test B` | `1243320526203592619` | 0.0674005408 | 24.2641947° |
| `BH-Test/companion/BH-Test C` | `1243319426691964408` | 0.0674004812 | 24.2641732° |

  两者相差 **0.0000215°**。FNV-1a 的最后一次乘法只把末位差推高几格，而我们取的是最高 53 位，
  所以"末字符不同"几乎不改变取值。

**为什么以前没发现**：

- 伴生天体只存在于调试直达的黑洞测试系，不进星图；两颗都是"窗外光点"级别，
  人眼在 15° 的舷窗里只看到一个点，不会怀疑第二个被挡住。
- 没有位置契约测试（`SolarSystemTest` 只测行星数据表，`MoonBodyTest` 只测月球）。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增 `bodyAzimuthRadians(systemId, index, count)`：均匀扇格 + 扇格 35% 抖动（原 `planetAzimuthRadians` 的公式），`planetAzimuthRadians` 改为委托 | `navigation/SystemSkyFromCruise.kt` |
| 2 | `companionAzimuthRadians` 改为 `(systemId, index, count)`，伴星中心与窗外天体层都按**下标**取方位 | 同上（`bodiesOf` / `companionCentersLocalAuDouble`） |
| 3 | 新增 `BodyPositionContractTest`：13 颗太阳系天体 + 月球 + 2 颗伴星的"位置 / 不重合 / 可贴地"契约 | `app/src/test/.../BodyPositionContractTest.kt` |

**不变式**：

> 同一方位角流里任意两颗天体的方位差 ≥ **扇格的 30%**（抖动各 ≤ 35%）。
> 黑洞测试系有两颗伴星 ⇒ 方位差 ≥ **108°**；太阳系 13 颗 ⇒ ≥ 8.3°（实测最小 > 10°）。

**已知边界**（写进 `bodyAzimuthRadians` 的注释）：行星与伴星各用各的 `count`，
若将来某个系统同时有行星与伴星，两套扇格之间仍可能重合，届时必须合并成一个列表再算。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 新契约测试 | 修复前 `夹角 0.00°` 失败；修复后通过（实测 ≥108°） | `JVM 已验证` |
| 全量单测 | `:app:testDebugUnitTest` 2424 例 / 0 失败 | `JVM 已验证` |
| 模拟器 `bh` | 天体数 = 3，`伴生=中子星@0.5AU/白矮星@2.0AU`，系统可达 | `模拟器已验证`（只到"能到"） |
| 伴星方位的**画面** | 未拍：窗半角只有 ±7.5°，两颗相差 108° 时最多一颗在窗内，需要两次转头分别取证 | `未验证` |

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.universe.BodyPositionContractTest"
```

人工判据（可选）：

1. `bh` 进黑洞测试系，`nav status` 记录两颗伴星的方位；
2. 转头分别对准两颗，确认看到的是两个不同方向的光点（不是同一个）。

## 7. 踩坑教训

1. **"哈希取值"不等于"随机分布"**。FNV-1a 适合做种子，不适合直接当"均匀随机数"用在高位；
   相邻字符串要拉开，必须过混洗（splitmix64 / murmur finalizer）或改成下标扇格。
2. **没有位置测试时，"两颗天体叠在一起"不会被任何现有测试发现** ——
   数量对了、距离对了，方位仍然可以撞。
3. 同一类公式（行星 / 月亮 / 伴星）写三份，就会有一份悄悄弱化。这次是把三份收敛到
   `bodyAzimuthRadians` 的契机，但**月亮的名称哈希路径暂时保留**（只有一颗卫星，改动没有收益）
   —— 将来做多卫星系统时必须一起换，否则同样的问题会在那一层复现。

**如果只能留一句**：天体方位用"扇格 + 抖动"，不要用名称哈希的高位。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-18 | JVM | 新增位置契约测试后立刻失败 | —（首次） | — |

## 9. 未决

- 月亮仍走名称哈希（`moonAzimuthRadians`）。当前只有一颗月球，没有可观察后果；
  多卫星系统出现时必须换成下标扇格，否则会复现本条。
- 伴星方位的画面取证未做（见 §5）。

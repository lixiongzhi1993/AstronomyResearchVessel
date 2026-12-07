# BUG-0282：`clampOutsideEye` 的渲染角径用 `atan`、物理角径用 `asin`，同一对象两套口径

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-05 |
| 最后更新 | 2026-12-05 |
| 状态 | 已修复（当前无产品调用者的潜在缺陷） |
| 复现次数 | 1（2026-12-05 全项目审查发现） |
| 影响模块 | `universe` |
| 回归锁 | `CelestialDepthCompressionTest.clampOutsideEye的渲染角径与物理角径同口径` |
| 相关文档 | 文件头「为什么角径必须是 `asin` 而不是 `atan`」 |

## 1. 现象（关键词优先）

| 关键词 | 说明 |
| --- | --- |
| `角径不对`、`贴表面天体大小不对`、`角径天花板 45°` | 用户视角（当前不产生可见现象） |
| `clampOutsideEye`、`halfAngleDegrees`、`physicalHalfAngleDegrees`、`atan` / `asin` | 代码检索词 |
| `SIN_HALF_ANGLE_LIMIT`、`T1→T2 60°` | 关联常量与档位阈值 |

**可观察的行为**（若接入产品路径）：

- 同一个 `CelestialRenderPlacement` 里，`halfAngleDegrees`（渲染角径）用 `atan(r/d)`、
  `physicalHalfAngleDegrees`（物理角径）用 `asin(r/d)`；`r/d → 1` 时前者天花板 45°、
  后者天花板 90° ⇒ 天体在视野里只有真实大小的一半，且与 `placementOf` 的口径不一致。

**不成立的行为**（排除误解）：

- 不是深度压缩本身错了：半径回收、`idealRenderDistanceM` 都对。
- 不是"只有这一个函数用错"：`placementOf` 与 `physicalHalfAngleDegrees` 都是 `asin`，
  错的只有这一个函数的一半。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | JVM 即可（纯函数） |
| 前置 | 无 |
| 步骤 | 1. 调 `clampOutsideEye(d = r)` → 2. 同时读两个角径字段 → 3. 对比 |
| 触发概率 | 必现 |

**当前是潜在缺陷**：全项目只有单测调它，且旧单测只断言"半径缩小"、没断言角径，
所以线上没有任何可见现象；但它是"壳深兜底"的候选实现，一旦接回产品路径立刻变成角径错算。

## 3. 根因

**一句话**：`clampOutsideEye` 里 `halfAngleDegrees` 写成 `Math.toDegrees(atan(r / d))`，
而同一对象的 `physicalHalfAngleDegrees` 写成 `asin(r / d)`；文件头专门论证过"必须是 `asin`"。

- 根因（`universe/CelestialDepthCompression.kt:194` 旧代码）：
  `halfAngleDegrees = Math.toDegrees(atan(r / d)),`
  `physicalHalfAngleDegrees = Math.toDegrees(asin((r / d).coerceIn(0.0, 1.0))),`
  实测差异：`clampOutsideEye(10, 10)`（半径被间隙缩到 9.65 m）下 `atan` 给 43.98°、
  `asin` 给 74.80°。
- 为什么必须是 `asin`：半角是**视锥与球相切**的角度。`atan(R/d)` 是平面切点的角度，
  只有 `R ≪ d` 时两者才接近；贴表面时差到 45° vs 90°。

**为什么以前没发现**：单测只断言半径被缩小，两个角径字段都没被断言；文件头的论证写了，
但没写成测试。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | `halfAngleDegrees` 改成 `asin(r/d)`，与 `physicalHalfAngleDegrees` 用同一个 `sinHalf` | `CelestialDepthCompression.kt` |
| 2 | 补回归测试：两字段必须相等（1e-9），且 `clampOutsideEye(10, 10)` 时 `asin(9.65/10) = 74.80°`（修前 `atan` 给 43.98°） | `CelestialDepthCompressionTest.kt` |

**不变式**：

> `clampOutsideEye` 返回的 `halfAngleDegrees == physicalHalfAngleDegrees`（同一 `sinHalf`、同一 `asin`）。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测 | 新测试断言两字段差 < 1e-9，且角度值符合 `asin` 口径 | `模拟器已验证`（JVM 单测） |
| 全量单测 | 570 套 / 5 410 例 / 0 失败 | `模拟器已验证` |

**未验证的部分**：

- 该函数当前无产品调用者，所以"画面上的角径"无对应画面可取；等它接回壳深兜底时，
  必须补一次贴表面 A/B（天体屏幕直径）再算彻底闭环。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.universe.CelestialDepthCompressionTest"
```

## 7. 踩坑教训

1. **同一个返回对象里的两个字段必须同源**：只要能写"A 是 B 的别名"，就不要写两遍公式。
   本 bug 的形态是"两个字段各写一遍，其中一遍写错"。
2. 文件头写了一大段"必须是 `asin`"却没有对应测试，等于没写 —— 论证要落成断言。
3. 角径类公式在项目里有 5 份实现（审查 §5.5），每份都是独立漂移点。

**如果只能留一句**：同一个量不许写两遍公式；写了论证就要补断言。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-05 | JVM | 调 `clampOutsideEye(10.0, 10.0)` | —（首次） | — |

## 9. 未决 / 边界

- `d < r`（已穿入球心侧）时 `coerceIn(0.0, 1.0)` 会把 `sinHalf` 钳到 1 ⇒ 90°；
  这是刻意行为（不能返回 >90° 的半角）。

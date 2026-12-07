# BUG-0283：手柄射线仰角 `asin` 未 clamp，`|y|` 略超 1 时返回 `NaN` 污染光标与面板命中

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-05 |
| 最后更新 | 2026-12-05 |
| 状态 | 已修复（潜在缺陷，未在模拟器上撞到真实 `NaN`） |
| 复现次数 | 1（2026-12-05 全项目审查发现） |
| 影响模块 | `hud` |
| 回归锁 | `HudDeckInputTest.仰角对超出一的Y分量仍返回有限值` |
| 相关文档 | [`docs/design/navigation-hud.md`](../design/navigation-hud.md)、[`docs/design/pointer-cursor.md`](../design/pointer-cursor.md) |

## 1. 现象（关键词优先）

| 关键词 | 说明 |
| --- | --- |
| `光标偶尔消失`、`指向点没了`、`面板点不中` | 用户视角（本次未真正复现） |
| `hudPointerElevationDegrees`、`NaN`、`asin`、`elevationDegreesOfUnitY` | 代码检索词 |
| `HudPointer`、`direction.y`、`normalized()` | 输入来源 |

**可观察的行为**（若触发）：

- 手柄射线方向归一化后 `|y|` 可能略大于 1（浮点 1e-7 量级）；`asin(1 + 1e-7)` 返回 `NaN`，
  仰角顺着 `hudPointerElevationDegrees` 传给面板命中、读数、光标高程 ⇒ 比较全部为假、
  光标可能整帧不画、面板点不中。

**不成立的行为**（排除误解）：

- 不是射线没有 `direction`：那会走"零方向返回 0"的分支。
- 不是命中几何算错：`HudDeckInput` 里余弦已 `coerceIn(-1f, 1f)`（第 157 行），只有仰角这条漏了。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | JVM 可直接构造（真机/模拟器取决于归一化残差） |
| 前置 | 传入 `direction.y = 1.0000001f`（或 `-1.0000001f`，或 `NaN`） |
| 步骤 | 1. 构造 `HudPointer` → 2. 调 `hudPointerElevationDegrees` → 3. 看是否 `isFinite()` |
| 触发概率 | 偶发（取决于浮点残差；单测必现） |

## 3. 根因

**一句话**：`hudPointerElevationDegrees` 直接对 `direction.y` 求 `asin`，没有钳到 `[-1, 1]`。

- 根因（`hud/HudDeckInput.kt:214` 旧代码）：
  `return Math.toDegrees(kotlin.math.asin(direction.y.toDouble())).toFloat()`
- 同一文件第 157 行已经是 `Vec3.dot(toHub, direction).coerceIn(-1f, 1f)` ——
  "这里需要 clamp"已有先例，仰角这一处漏了。

**为什么以前没发现**：`direction` 绝大多数来自单位化计算，残差极小；`NaN` 在比较里静默为假，
不会抛异常也不会打日志，表现为"偶尔点不中"，不形成可复现报告。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 抽出 `elevationDegreesOfUnitY(unitY: Float)`：非有限 → 0；否则 `asin(coerceIn(-1.0, 1.0))` | `hud/HudDeckInput.kt` |
| 2 | `hudPointerElevationDegrees` 改走该函数（零方向仍返回 0） | 同上 |
| 3 | 单测覆盖 `1.0000001f` / `-1.0000001f` / `NaN` 三种输入，断言结果有限 | `HudDeckInputTest.kt` |

**不变式**：

> `hudPointerElevationDegrees` 对任意输入（含 `NaN`、`±inf`、`|y| > 1`）都必须返回有限值，
> 且落在 `[-90, 90]`。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测 | 三种退化输入全部返回有限值；正常方向值不变 | `模拟器已验证`（JVM 单测） |
| 全量单测 | 570 套 / 5 410 例 / 0 失败 | `模拟器已验证` |
| 模拟器 | 注入三档射线（`hud ray 45 -6` / `60 0` / `0 40`）回执里仰角分别读到 `-6°` / `0°` / `40°`，命中逐档变化（`hud-4 空白` → `无` → `无`），无 `NaN` 字样；平板覆盖判定照常 | `模拟器已验证` |

**未验证的部分**：

- 真机上"归一化残差真的超过 1"的那一帧没有抓到（概率极低，且需要插桩）；
  修复的价值是把它变成不可能，而不是复现它。
- 真机同断言。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.hud.HudDeckInputTest"
```

## 7. 踩坑教训

1. **三角函数的定义域输入必须钳**：只要输入来自"除以长度"，就存在 `|x| > 1` 的可能。
2. `NaN` 是静默失败：比较为假、不抛异常、不打日志。这类缺陷只能靠断言 `isFinite()` 拦住。
3. 同一文件里已经有一处 `coerceIn`，说明作者知道这件事 —— 相邻 57 行的遗漏是最典型的形态。

**如果只能留一句**：`acos` / `asin` 的输入永远先 `coerceIn(-1, 1)`，`NaN` 显式兜 0。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-05 | JVM | `direction.y = 1.0000001f` | —（首次） | — |

## 9. 未决 / 边界

- `NaN` 输入按 0° 处理（等价于"水平"），而不是抛异常：帧循环里不允许抛。

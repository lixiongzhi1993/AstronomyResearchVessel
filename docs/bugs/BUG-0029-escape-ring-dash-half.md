# BUG-0029：逃逸圈虚线只画了一半，实:空 变成 1:3

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-04 |
| 最后更新 | 2026-11-04 |
| 状态 | 已修复 · 待模拟器人眼 |
| 复现次数 | 1 |
| 影响模块 | `navsphere`（`NavSphereGeometry`） |
| 回归锁 | `NavSphereGeometryTest.逃逸圈每个虚实周期画满开段数` |
| 相关文档 | [nav-sphere.md](../design/nav-sphere.md) §5；[code-review-2026-11-04b.md](../review/code-review-2026-11-04b.md) §2.3 |

## 1. 现象

> **审查发现**（用户未报，2026-11-04 自查）：导航球上那条逃逸虚线比天球上的同款虚线"稀"。

| 关键词 | 说明 |
| --- | --- |
| 虚线稀 / 断续太碎 / 圈不亮 / 实空不一致 | 观感描述 |
| `DASH_SEGMENTS` / `GAP_SEGMENTS` / `ringRibbons` / `ringRibbonCount` | 代码路径 |
| `EscapeConeGuide` | 天球那条虚线的同一套常量 |

**可观察的行为**：

- 导航球上的 60° 逃逸圈看起来是"细碎的短划"，实段明显短于空段；
  而天球上的同款虚线是"开 2 段、空 2 段"。
- `ringRibbonCount()` 的返回值与"实际画出来的条数"始终一致 —— 所以数量类断言永远为真。

**不成立的行为**：

- 不是采样点太少：`RING_SEGMENTS` 足够，取整也正确。
- 不是线宽问题：线宽参数与准星同源于角宽换算，视觉重量正常。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（需要看画面）；数量判定可 JVM |
| 前置 | 进入干扰范围（`escapeAxisStageDirection != null`），球面线条可见 |
| 步骤 | 1. 让船进入某天体的逃逸锥 2. 看球面上的虚线圆 3. 与天球上的干扰虚线对比 |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：`ringRibbons` 的周期内循环写成 `0 until DASH_SEGMENTS - 1`，
每个周期少画一条；而 `ringRibbonCount` 用了同一个 `- 1`，于是自证一致。

- 根因 A（路径：`navsphere/NavSphereGeometry.kt:ringRibbons`）：
  循环上界 `DASH_SEGMENTS - 1` ⇒ 每 4 段周期只画 1 条 ⇒ 实:空 = 1:3。
- 根因 B（路径：同文件 `ringRibbonCount`）：
  统计函数复制了同一个 `- 1`，把"少画"编码成了"期望值"，
  于是所有"数量 == 期望"的测试与日志都成立，缺陷被锁在测试之外。
- A 单独成立；B 的存在让 A 无法被现有断言发现。

**为什么以前没发现**：注释给的理由是"`i + 1` 可能跨出表尾" —— 但 `usable` 已经是周期的整数倍，
`k + 1 ≤ DASH_SEGMENTS < period`，永远在表内。这个理由听上去成立，就没人再看一眼。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 循环上界改回 `0 until EscapeConeGuide.DASH_SEGMENTS`，并写清"每个周期开 2 空 2" | `navsphere/NavSphereGeometry.kt:ringRibbons` |
| 2 | `ringRibbonCount` 同步改成 `DASH_SEGMENTS`，注释写明"必须与 `ringRibbons` 同一个每周期段数" | 同上 |
| 3 | 新增单测：4 个周期必须画出 `4 × DASH_SEGMENTS` 条，且统计函数与之一致 | `test/.../NavSphereGeometryTest.kt` |

**不变式**：

> `ringRibbons(...).size == ringRibbonCount(...)`，且两者都等于
> `usable / (DASH_SEGMENTS + GAP_SEGMENTS) × DASH_SEGMENTS`。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 单测 `NavSphereGeometryTest` 14 例 | 全绿（含新增 1 例） | `未验证`（纯几何，非设备） |
| 全量单测 | 124 套件 0 失败 | `未验证` |

**未验证的部分**：

- 模拟器人眼：逃逸圈与天球虚线的节奏看起来一致。
- 虚线变密之后 60° 圈的观感（会不会显得"太实"）——需人眼确认，必要时调 `DASH/GAP` 比例而不回退本修复。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.navsphere.NavSphereGeometryTest"
```

人眼判据：进干扰范围后，导航球上的圈与天球上的圈**节奏一致**（开 2 空 2），不出现明显更稀的一侧。

## 7. 踩坑教训

1. **统计函数复制实现细节**时，会把缺陷变成"期望值"。凡是"数量必须等于 X"的测试，
   X 必须能独立算出（这里用 `4 × DASH_SEGMENTS`），不能调被测函数自己的统计结果。
2. **注释里的"为什么"也可能是错的**。这条注释写得像有依据，实际前提（`usable` 不是周期整数倍）
   早已在上一行被消掉了。
3. 两份"同一套虚实节奏"的实现在两个模块里（天球 `EscapeConeGuide`、导航球 `NavSphereGeometry`），
   常量共享了，**用法**没共享 —— 这类重复最容易漏一处。

**如果只能留一句**：统计不要调用被测函数自己的计数，用一个独立可算的期望值。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-04 | 代码审查（JVM） | 进干扰范围看逃逸圈 | —（首次） | — |

## 9. 未决 / 边界

- 每周期段数从 1 条变 2 条后，细带数量翻倍（192 采样 ⇒ 96 条）。
  建网格仍在"轴变化 > 1.15°"时重建，未新增每帧重建。
- 天球那条 `EscapeConeGuide` 的实现未改：它本来就是 2:2，本 bug 只在导航球侧。

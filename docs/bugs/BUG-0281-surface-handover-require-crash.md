# BUG-0281：出舱交接单在帧热路径 `require` 抛异常会崩掉应用

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-05 |
| 最后更新 | 2026-12-05 |
| 状态 | 已修复 · 模拟器已验证（单测 + 分支日志） |
| 复现次数 | 1（2026-12-05 全项目审查发现；未在模拟器上撞到真实崩，属"潜在必崩"） |
| 影响模块 | `egress` / 组合根 `tablet` / `surface` |
| 回归锁 | `SurfaceHandoverTest` 新增 4 例（零方向 / 非有限高度 / 退化太阳方向 / 非法玩家数 均不抛异常） |
| 相关文档 | [`docs/design/surface-world.md`](../design/surface-world.md) C1、[`docs/design/egress.md`](../design/egress.md) |

## 1. 现象（关键词优先）

| 关键词 | 说明 |
| --- | --- |
| `出舱时闪退`、`一贴地就崩`、`气巨海面出舱崩` | 用户视角（本次未真正复现到，属预防性修复） |
| `IllegalArgumentException`、`SurfaceHandover`、`require`、`anchorDirection` | 代码与日志检索词 |
| `isUsable`、`交接单不可用，撤回出舱` | 修复后的日志串 |

**可观察的行为**（若不修，触发时的形态）：

- 在 T3 贴地带 / 气巨海面每帧构造 `SurfaceHandover`；天体几何退化（半径 0、相机与球心重合、
  双精度累积误差得到近零向量）时 `init { require(...) }` 抛 `IllegalArgumentException`，
  处于帧循环内、无捕获点 ⇒ **进程直接退出**，没有任何"这一次不出舱"的软失败。

**不成立的行为**（排除误解）：

- 不是"出舱门找不到"：那是 `EgressPlacement` / 门配对的问题，有独立日志。
- 不是"地表接不住"：那是 `EgressHandoverLatch` 过期判定，会有 WARN 而不是崩溃。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 / 真机一致（纯 Kotlin） |
| 前置 | 停靠且处于"每帧发布交接单"的 Stage（T3 贴地带 / 气巨海面） |
| 步骤 | 1. 用调试摆位把飞船摆到"球心与眼重合"或把天体半径设成 0 → 2. 触发一次出舱发布 |
| 触发概率 | 需要构造退化几何才会必现；正常天体几何下不出现 |

**本次没有真复现**：靠单测直接构造退化输入证明"旧实现抛、新实现不抛"。
属于"审查发现的潜在 P1"，不是"用户报告过的崩"。

## 3. 根因

**一句话**：`SurfaceHandover` 在构造函数 `init` 里用 `require` 校验四个几何量，
而它在帧循环里**每帧**被构造，`require` 抛的是 `IllegalArgumentException`，帧循环里没人接。

- 根因 A（`egress/SurfaceHandover.kt:85-94` 旧代码）：4 条 `require` 分别校验
  `groundHeightM.isFinite()`、`anchorDirection.length() > MIN_DIRECTION_LENGTH`、
  `sunDirectionBody.length() > MIN_DIRECTION_LENGTH`、`playerCount >= 1`。
- 根因 B（`tablet/PortholeEditorHost.publishSurfaceHandover`）：每帧构造，
  且历史设计是"构造即合法"，调用方没有 try/catch，也没有"不可用"的返回值约定。

**为什么以前没发现**：四个量正常天体几何下永远合法；只有在半径趋 0、眼点与球心重合
这类退化条件下才破。而这类条件恰恰是调试摆位 / 极端距离切换时最容易造出来的。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 删掉 `init { require(...) }`，改成 `val isUsable: Boolean`（构造时不抛，算一次） | `egress/SurfaceHandover.kt` |
| 2 | 调用方 `publishGasGiantSeaHandover` / `advanceTerrainBand` 检查 `isUsable`；为假时 WARN `EGRESS: … 交接单不可用，撤回出舱` 并 `lastSurfaceHandover = null` | `tablet/PortholeEditorHost.kt` |
| 3 | 单测从"期望抛异常"改成"退化输入 `isUsable == false` 且不抛" | `egress/SurfaceHandoverTest.kt` |

**不变式**：

> `SurfaceHandover` 的构造对**任意**输入都必须正常返回；退化只能让 `isUsable == false`，
> 且读到 `false` 的调用方必须撤回交接单、不得交给 `EgressHandoverLatch`。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测 | `零方向交接单不可用但不抛异常` / `非有限落点高度让交接单不可用` / `退化太阳方向与非法玩家数让交接单不可用` / `正常交接单可用` 全绿 | `模拟器已验证` |
| 全量单测 | 570 套 / 5 410 例 / 0 失败 | `模拟器已验证` |
| 模拟器 | 正常出舱流程未被这次改动影响（舱内 → 出舱 → 地表照常） | `模拟器已验证` |

**未验证的部分**：

- 真实退化几何（半径 0 / 眼点与球心重合）下的**撤回分支**没有在模拟器上目击
  （构造这种几何需要改天体参数，风险高于收益）；撤回逻辑靠单测 + 代码走查。
- 真机同断言。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.egress.SurfaceHandoverTest"
```

日志判据：

- 正常流程 `rg "EGRESS"` 不应出现 `交接单不可用`；
- 出现该串时，必须紧跟一次"不出舱"（地表 Stage 未进入），且进程存活。

## 7. 踩坑教训

1. **帧热路径里的对象不许"构造即校验"**：校验要变成返回值（`isUsable` / `null`），
   由调用方决定"这次不做"，而不是让构造函数抛。
2. `data class` + `init { require }` 是很顺手的写法，但它把"业务失败"编码成了"程序错误"，
   在帧循环里就是崩。
3. 单测写 `expected = IllegalArgumentException::class` 会把**错误行为锁住**；
   这类测试要写"不抛 + 返回不可用"。

**如果只能留一句**：每帧都要 new 的对象，构造函数只许返回值，不许抛异常。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-05 | JVM（构造退化输入） | `anchorDirection = 0` / 高度 `NaN` | —（首次） | — |

## 9. 未决 / 边界

- `isSelfConsistent()` 仍保留为显式方法（不放进构造），调用方在出舱受理前自行判定；
  它也不抛异常。
- 其余"构造即 `require`"的位置见审查文档 §5.1 的清单，本轮只改了帧热路径这一处。

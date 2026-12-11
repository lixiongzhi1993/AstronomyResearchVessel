# BUG-0348：自动驾驶轴每帧在「被消费之前」就被释放，转向永远传不到动力学

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-10 |
| 最后更新 | 2026-12-10 |
| 状态 | 已修复 · 模拟器已验证 |
| 复现次数 | 1（2026-12-10 模拟器，BUG-0347 排查中发现） |
| 影响模块 | `tablet`（组合根帧序）· `flight`（轴来源仲裁） |
| 回归锁 | 无 JVM 锁（帧序在组合根，不可 JVM 化）；结构锁 = 设计条文 §1.6 的显式帧序 + 原位注释 |
| 相关文档 | 设计 [`docs/design/flight-controls.md`](../design/flight-controls.md) §1.6；前置 [`BUG-0347`](BUG-0347-debug-tablet-axis-zero-masks-autopilot.md) |

## 1. 现象（关键词优先）

| 关键词 | 说明 |
| --- | --- |
| `FLIGHT-INPUT 偏航=-0.349 俯仰=-1.000` **但姿态零变化** | 决定性判据：轴算出来了，动力学没吃到 |
| `船头=` 十秒逐位不变、`阶段=SEEKING`、`速度=191.4km/s` | 与 BUG-0347 完全相同的表面症状 |
| `NAV: 干扰离场 … 偏差=45.5°→44.8°` 冻结 | 段 1 在跑，但船不转，偏差不再收敛 |
| `releaseSource(AUTOPILOT)`、`advanceBy`、`advanceSystemCruise`、`advanceWaypointApproach` | 机制关键词 |

**可观察的行为**：

- 清掉平板轴干扰（BUG-0347 修好后）再起航线：`debug` 日志里自动驾驶**确实**在写轴
  （`偏航=-0.349 俯仰=-1.000`），但 `status` 的 `船头=` 在 12 s 内**逐位不变**。
- 手写 `tablet axis pitch 0.6` 能让船立刻抬头 —— 说明"轴 → 动力学"链路本身是通的。
- 唯一差别：平板轴**不被每帧释放**，自动驾驶轴**被每帧释放**。

**不成立的行为**（排除误解）：

- 不是符号/坐标系问题（这是我最初的误判）：俯仰为负究竟是"抬头"还是"低头"，
  在姿态零变化的前提下根本无法从日志分辨 —— 先修好"轴到底有没有进动力学"，才谈得上符号。
- 不是舵面饱和：饱和会表现为姿态缓慢变化，不是逐位冻结。
- 不是 BUG-0347 复现：那条 0 意图已经用 `setAxisOrRelease` 修掉，`tablet stop` 也验证过。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 `emulator-5554`（PICO Spatial），`DEBUG_FLIGHT_INPUT_LOG = true` |
| 前置 | `land 100 2`（地球地面 100 m） |
| 步骤 | `route start LAND|火星|0|0`，观察 `status` 的 `船头=` 与 `FLIGHT-INPUT` |
| 概率 | 必现（100 %）。**自每帧释放引入起就一直存在**，只是被打 0 的平板轴掩盖着 |

## 3. 根因

### 3.1 帧内顺序把「写」放在「消费」之后

`PortholeEditorHost.advanceFlight` 的帧内顺序（修前）：

| 顺序 | 调用 | 对 `AUTOPILOT` 的作用 |
| --- | --- | --- |
| ① | `flight?.releaseSource(FlightAxisSource.AUTOPILOT)` | **清空** |
| ② | `advanceSession` → `FlightSession.advanceBy` → `inputState.snapshot()` → `FlightDynamics.step` | **消费（读到 0）** |
| ③ | `advanceSystemCruise` → `advanceWaypointApproach` → `setAxis(AUTOPILOT, …)` | 写 |
| ④ | `logFlightInput` | 打印（所以日志里**看得到**非零值） |

于是动力学每帧读到的脚本轴恒为 `NO_INTENT`（0），航线算出的转向一次性存在一帧后，
在下一帧①被清掉、且永远排在②之后。

**日志为什么骗人**：`logFlightInput` 排在③之后，打印的是"本帧写进去的值"，
不是"动力学吃到的值"。这一条让故障看起来像"轴到了、符号错了"。

### 3.2 根因的根因：设计条文没有规定三者的相对顺序

设计 §1.6 原文（修前）："自动驾驶：**每帧开头** `releaseSource(AUTOPILOT)`"。
"每帧开头"只约束了"相对帧边界"，没有约束"相对唯一的消费者（`advanceBy`）"。
实现按字面取了"帧开头"，与"这一帧没写 = 没有意图"的语义目标相反 ——
因为这一帧**写了**，却写在消费之后。

按 [`design-first-bugfix.mdc`](../../.cursor/rules/design-first-bugfix.mdc) 判定为
**B 类（设计未覆盖：写 / 释放 / 消费的帧内顺序）**：先补设计条文，再改代码。

## 4. 修复

### 4.1 设计补充

`docs/design/flight-controls.md` §1.6「每帧纪律」新增显式帧序：

```
消费（advanceBy） → 释放（releaseSource(AUTOPILOT)） → 写（航线段 setAxis） → 下一帧消费
```

并写明"不要为了消掉这一帧延迟把航线写者挪到消费之前（航线要读本帧状态）"，
以及"手 / 平板 / 轮盘源不参与每帧释放，写 0 是意图（见 BUG-0347）"。

### 4.2 代码

| 文件 | 改动 |
| --- | --- |
| `tablet/PortholeEditorHost.kt` | 释放从 `advanceFlight` 开头（`advanceSession` 之前）移到 `advanceSystemCruise` 调用之前，即消费之后、写者之前；原位留注释说明为什么不能放回去 |

**不变式**（可断言）：

> 任一帧里，`FlightDynamics.step` 读到的 `AUTOPILOT` 轴值 = 上一帧 `advanceWaypointApproach`
> 写入的值；航线停止后，最迟下一帧归为 `NO_INTENT`。

**代价**：脚本轴比状态晚一帧被消费（≤1 帧，比例控制下可忽略）。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| A/B：`land 100 2` + `route start LAND\|火星\|0\|0`，采样 `status` 的 `船头=` | 修前 `(0.10,0.91,-0.41)` 12 s 逐位不变、停在 `SEEKING`；修后 `(0.10,0.91,-0.41)→(0.05,0.87,-0.50)→(0.01,0.72,-0.69)` 连续变化并升到 `SUPERCRUISE` | 模拟器已验证 |
| 全流程到站 | `SEEKING → 超巡 → 火星接近 → APPROACH（摆平）→ DESCENT → DOCKED`，`阶段=FINISHED 停靠=true 离面 5 m` | 模拟器已验证 |
| 单元测试 | 无新增（帧序在组合根，JVM 不可表达）；`testDebugUnitTest` 全绿 | 模拟器已验证 |

## 6. 复测清单（编译后跑）

1. `land 100 2`，等 `离地=地球:离面 100 m`。
2. `route start LAND|火星|0|0`。
3. **判据 A**：6 s 内 `status` 的 `船头=` 必须变化（逐位相同 = 又退回了本 bug）。
4. **判据 B**：60 s 内 `route status` 必须离开 `SEEKING`（出现 `绕行` 段结束 / 升 `SUPERCRUISE`）。
5. **判据 C**：3 min 内出现 `接近阶段=DOCKED 停靠=true`。

## 7. 踩坑教训

- **"日志里看得到"≠"消费者拿到了"**：打印点必须与消费点对齐，或者干脆打印消费那一刻的快照。
  这次的 12 s 排查全部被一个排在写者之后的打印点带偏。
- **每帧释放类纪律必须写明相对谁**："每帧开头"这种表述在多写者 + 单消费者的帧循环里是歧义的，
  必须写成"A 之后、B 之前"。写设计条文时把 **消费者** 一起点名。
- **同一个表面症状可能有两层根因**：BUG-0347（0 意图压轴）修完症状仍在，
  不代表 0347 没修好，而是它下面还压着 0348。修完一层要用同一判据复测，不要因为"还是不动"就回滚。
- 如果只能留一句：**写轴、释放、消费三者的帧内顺序必须写进设计，别让"每帧开头"决定胜负。**

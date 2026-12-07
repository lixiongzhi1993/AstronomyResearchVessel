# BUG-0252 调试抓握被下一帧的产品路径立刻放手

- 状态：已修复（模拟器已验证）
- 首次发现：2026-12-03
- 复现次数：1
- 模块：`cockpit`（`CockpitFixtureGrab`）
- 严重度：中（只影响调试通道，不影响产品画面；但**堵住了模拟器上唯一能验抓握的入口**）

## 1. 现象

关键词：`cockpit grab`、`COCKPIT-GRAB`、抓起来立刻掉、`没有抓住任何件`、grab 立刻 release

在模拟器上依次发：

```
cockpit grab console      → COCKPIT-GRAB: 抓起 console 于 (0.000, 0.000, -0.980)（调试后门，跳过 3 s）
cockpit move 0 0.1 0      → COCKPIT-GRAB: 没有抓住任何件（先 cockpit grab <id>）
```

**不成立的行为**：不是 `cockpit move` 的增量写错（同一句在连发两次 `cockpit grab` 之后照旧失败），
也不是 `console` 的 id 不在登记表里（`grab` 明确返回了它的位置）。

## 2. 复现条件

- 环境：PICO 模拟器（`adb` 连接，debug 包）
- 前置：三件套装配完成（`cockpit status` 报 `关节=就位`）
- 步骤：`cockpit grab console` → 隔一帧再发 `cockpit move`
- 必现

## 3. 根因

`CockpitFixtureGrab.update(...)` 每帧都会被 `advanceCockpit` 调用一次，参数来自真实输入：

- `aimed` = 右手柄射线指到的件 —— 模拟器的射线是静态占位（KB C37），**指不到** 0.06–0.26 m
  的抓握点，恒为 `null`；
- `gripHeld` = `gripSignalSeen() && hand.gripHeld` —— 模拟器从不派发握持事件，恒为 `false`。

`CockpitGrabHold.update` 在 `GRABBED` 相位看到 `aimed == null || !gripHeld` 就判"松手"，
于是**下一帧**把 `grabbed` 清空。调试指令只是把状态机推到了 `GRABBED`，
没有把后续帧的输入替换掉 —— 两套输入源在同一份状态上打架。

## 4. 修复

`CockpitFixtureGrab` 增加一个**调试冻结位** `debugHeld`：

- `debugGrab(id)` 置 `true`，`debugRelease()` / `close()` 置 `false`；
- `update()` 开头 `if (debugHeld) return`：冻结期间产品路径完全不碰状态机与物体位置。

**不变式**：`debugHeld == true` 时，`grabbed` 只由 `debugRelease()` 清空，
外部帧循环无法把它打回 `IDLE`。

为什么不在 `CockpitGrabHold` 里加"忽略空输入"的闸：那会把"真机上握持松开"也一起忽略，
症状会从"抓起就掉"变成"松手不掉"，是更坏的形态。闸只加在调试适配层。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器 `cockpit grab console` → `cockpit move 0 0 -3.5` | 位置 `(0, 0, −0.980)` → `(0, 0, −4.480)`，稳定保持 | 模拟器已验证 |
| 同上之后 `cockpit release` | `遮挡` 立刻从 `0 件隐藏` 变成 `1 件隐藏`（仪表台已在墙后），说明"松手"确实生效 | 模拟器已验证 |
| 再抓回来搬回 `z = −0.98` | `遮挡=0 件隐藏` | 模拟器已验证 |

## 6. 复测清单

编译后：

1. `.\gradlew.bat :app:testDebugUnitTest`（`CockpitDomainTest` 必须绿）
2. 模拟器：`cockpit grab console` → `cockpit move 0 0.1 0` 必须回位置（不是"没有抓住任何件"）
3. 模拟器：`cockpit release` 之后 `cockpit move` 必须失败（证明冻结位确实解除）

## 7. 踩坑教训

- 调试通道与产品路径**共用一份状态**时，调试写入必须在下一帧之前"锁住"这份状态，
  否则产品路径的空输入会把调试写入清掉 —— 而空输入在模拟器上是常态（KB C37）。
- 判据要选"能区分两种解释"的观测量：这次靠 `遮挡` 从 0 → 1 证明"release 真的生效了"，
  而不是只看 `grab` 的返回串。

**如果只能留一句**：模拟器的输入恒为空，任何"调试写进去、产品每帧再写一次"的状态都必须有冻结位。

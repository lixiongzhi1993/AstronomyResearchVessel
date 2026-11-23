# BUG-0113：跃迁中星系模型从后方飞过、越飞越小并从窗边消失

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-16 |
| 最后更新 | 2026-11-16 |
| 状态 | 已修复 · 待模拟器人眼 |
| 复现次数 | 1 |
| 影响模块 | `tablet`（组合根）、`warp`（摆位方向） |
| 回归锁 | `WarpModelPlacementTest`（6 例） |
| 相关文档 | BUG-0001（同一类"天球 / Stage 坐标系混用"，天体侧）· BUG-0034（导航球漏乘 `R`）· `docs/knowledge-base/pico-emulator/06-api-surface.md` |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「跃迁过程中偶尔有星系模型从后方往前方飞去，然后变小消失(但不是前方正中间位置)，
> 怀疑代码中是否存在前后朝向弄反的地方」

| 关键词 | 说明 |
| --- | --- |
| 从后方往前飞 / 从身后飞过 / 反着飞 | 用户描述的主症状 |
| 变小消失 / 越飞越小 / 剩一个小点 | 远离 + 角径缩小的组合 |
| 不是前方正中间 / 偏在一侧 / 在窗边 | 模型没有落在航向上 |
| `WarpApproachRig` / `gazeForwardM` / `destinationDirection` | 代码入口 |
| `dustNoseStageDirection` / `shearDepartureGalaxyId` / `WarpShearVision` | 疾驰离别的方向来源 |
| `SkyFrameGeometry.stageDirection` / `skyRotation` | 唯一换算处 |

**可观察的行为**：

- 跃迁途中（贴近窗口 / 停靠前那段"贴脸"演出），某个星系模型出现在**非航向**的位置，
  有时在玩家身后，随着跃迁时钟推进越来越小，最后从窗户边缘消失。
- 停靠构图（`holdDocked`）时星系位置是"对"的（同一份目标、同一个窗外），所以只在
  **逼近段**看到异常。

**不成立的行为**（用来排除误解）：

- 不是"星系被换错了"：日志里 id 与目标一致。
- 不是"胶片被切成两半"（Portal 裁剪类，见 BUG-0056）：整块模型可见、只是位置不对。
- 不是"按头姿摆"的老问题（2026-11-15 已经改为按窗心摆）：演示路径与真实路径的差异正好相反
  —— 演示每次都在窗心，真实跃迁才偶发。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（用户实机观察，本轮未复跑） |
| 前置 | 跃迁进入逼近窗口；**跃迁中转过船头**（轮盘调航向 / 抓握标定过姿态） |
| 步骤 | 1. 锁定星系 → 2. 起跃迁 → 3. 窗口期内转动船头 → 4. 看贴脸模型从哪一侧进来 |
| 触发概率 | 偶发（姿态旋转角越大越明显；不动头时几乎看不出） |

## 3. 根因

**一句话**：逼近段把**天球方向**直接当 Stage 方向写进实体 Transform，漏了"天球 → Stage"的
旋转 `R`；另有一处（疾驰离别）把**诊断缓存字段**当时效方向用，缓存为空时静默退回"正前方"。

- **根因 A（主因，坐标系混用）**：`PortholeEditorHost.advanceWarpApproach` 里
  `WarpTarget.direction` 是**天球**坐标（固定在宇宙里、不随船转），却被直接传给
  `WarpApproachRig.advance(gazeForwardM = …)` 当作 Stage 方向；模型中心由
  `eye + direction × modelDistanceM` 摆到窗外。玩家一转船头，天球在转、模型却按
  "天球 ≡ Stage" 钉在某个固定方位 ⇒ 模型可能在侧后方，而时间线又让它越退越远
  ⇒ 正对应用户看到的"从后方飞过、越飞越小、不在正中间"。
  同一份错在项目里是第三次：行星代理（2026-11-03，`SkyFrameGeometry`）、停靠构图
  （2026-11-16 已修，`applyDockedComposition` 内联换算），**逼近段没跟上**。
- **根因 B（次因，"偶尔"的来源）**：`advanceGalaxyDeparture` 的疾驰离别用
  `dustNoseStageDirection?.unaryMinus()` 当船尾方向。`dustNoseStageDirection` 是**星尘层的
  日志取证字段**，只在"星尘层已建好且本帧 `deltaSeconds > 0`"时刷新；为空时旧代码
  `?: windowFacingDirection(viewer.eyeM)` **静默退回正前方**，使这段"把星系甩在身后"的演出
  偶尔反过来（模型摆到玩家前方）。两处合起来就是"偶尔""有时在前有时在后"。

两条各自成立：A 在真实跃迁必现（只是旋转角小时看不出来）；B 只在首帧 / 星尘层缺失时命中。

**为什么以前没发现**：逼近段的 KDoc 写的是"位置只由天球方向 + 船姿态决定"，读起来完全正确，
但**没有一条测试覆盖"这段代码真的乘了 `R`"**；而模型整体在窗户之外时，画面表现与"贴脸没放到"
（BUG-0106 / BUG-0103 那一族）极像。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增 `warp/WarpModelPlacement`：逼近/停靠的模型方向 = `天球方向 → Stage`（转调 `SkyFrameGeometry.stageDirection`），疾驰船尾 = `modelAttitude.rotate(FORWARD).unaryMinus()` | `warp/WarpModelPlacement.kt` |
| 2 | 逼近段改用 `approachStageDirection(target.direction, session.state.value.skyRotation)` | `PortholeEditorHost.advanceWarpApproach` |
| 3 | 停靠构图改为调用同一函数（删掉原地拼的 `skyRotation?.rotate(...)`） | `PortholeEditorHost.applyDockedComposition` |
| 4 | 疾驰离别改**现算**船尾（不再读 `dustNoseStageDirection`，也不再静默退回"正前方"） | `PortholeEditorHost.advanceGalaxyDeparture` |

**不变式**：

> 写进 Stage Transform 的方向，要么本来就是 Stage 量（窗心方向 / `modelAttitude` 派生），
> 要么必须经 `WarpModelPlacement` / `SkyFrameGeometry` 乘过 `R`；不允许把 `WarpTarget.direction`
> 或 `SkyBody.direction` 直接当 Stage 方向用。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `WarpModelPlacementTest`（6 例） | 通过：`R = I` 时等于输入；转过 90° 后落点必须改变且等于 `R·dir`；结果恒为单位向量；零向量不出 NaN；单位姿态船尾 = `+Z`；任意姿态下船尾与机头点积为 −1 | JVM |
| 全量单测 | 通过 | JVM |
| 模拟器人眼（跃迁中转动船头看模型是否仍在航向上） | **未做** | `未验证` |
| **2026-11-16 模拟器真实跃迁（`warp lock` → `lever 1`，升到 `JUMP_GROUP`）** | `GALAXY-DEPARTURE: 模型就绪 … 方位=(-0.00,-0.00,1.00)` = **+Z = 船尾**（机头是 −Z），紧接 `WARP-SHEAR: 船尾星系后掠开始`，5.00 s 末距 10 111 m / 0.034°（1.00 px）后隐藏；贴脸模型建件 255 ms。与"静默退回正前方"的旧行为（−Z）符号相反 | `模拟器已验证`（方向符号与流程） |

**未验证的部分**：

- 修复后的实际观感（模型是否落在窗外 / 是否仍在窗心）没有截图。
- 疾驰离别"甩在身后"按设计本来就看不见，只能靠日志 `WARP-SHEAR: 船尾星系后掠结束` 判断流程走通。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.warp.WarpModelPlacementTest"
.\gradlew.bat :app:testDebugUnitTest
```

人工 / 日志判据：

- 真实跃迁（非演示）在窗口期内**转动船头**，贴脸模型必须留在同一条航向上（滑出窗边而不是跳到身后）。
- `galaxy approach`（演示路径）行为不得变化：它本来就是 Stage 方向，不能再乘一次 `R`
  （乘了会变成"演示时模型乱跑"）。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **同一个坐标系错会以"修好一处"的形式留下三处**。2026-11-03 修行星、2026-11-16 修停靠，
   都没回头审"还有谁把天球方向写进 Stage" ⇒ 这次才收成一个函数（`WarpModelPlacement`）。
   修坐标系类缺陷时必须**顺带全量搜一遍方向来源**，否则下一个路径必然再犯。
2. **不要拿"诊断字段"当输入**。`dustNoseStageDirection` 的 KDoc 明明写着"只用于日志取证"，
   却被当成方向来源；这类字段的刷新条件（星尘层建好 + 本帧有 delta）与使用点的前提完全不同。
3. **`?: 兜底值` 是最危险的静默错误**：`dustNoseStageDirection?.unaryMinus() ?: 窗心方向`
   在类型上完全合法，语义上却把"身后"换成了"身前"。方向类兜底要么用同物理含义的量，要么显式失败。
4. **方向类改动必须有能失败的测试**。这次补的锁是"转过 90° 后落点必须改变"——
   在旧实现上必然失败（旧实现根本不看姿态）。

**如果只能留一句**：天球方向写进 Stage 之前必须乘 `R`，且这个换算只允许有一个入口。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-16 | 模拟器（用户观察） | 跃迁中转动船头 / 疾驰离别首帧 | —（首次） | — |

## 9. 未决 / 边界

- 逼近段的**角径**（`WarpSkyHandoff.approachHalfAngleDegrees`）与 impostor 的接手时机本轮未改，
  只改了位置方向。
- 若后续"贴脸模型"要按窗面构图（像停靠那样按半角反算距离），也要走 `WarpModelPlacement`，
  不要新增第二套换算。
- 真机上"转头时模型是否跟手"仍需要一次人眼验收（JVM 只能锁住数学）。

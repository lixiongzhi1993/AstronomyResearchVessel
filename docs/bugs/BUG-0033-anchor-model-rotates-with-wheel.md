# BUG-0033：锚点模型相对房间的位姿跟着飞船操作轮盘转

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-04 |
| 最后更新 | 2026-11-04 |
| 状态 | 已修复 · 待真机 |
| 复现次数 | 1 |
| 影响模块 | `tablet`（`PortholeEditorHost.updateNavSphere`） |
| 回归锁 | `NavAnchorPoseTest`（含 `anchorGripAllowed` 5 例） |
| 相关文档 | `docs/design/navigation.md` §0.1 · `docs/design/flight-controls.md` |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「锚点模型仅由玩家手动(使用手柄握持键抓握时)调整方位，当前似乎锚点模型相对房间的位姿受到飞船操作轮盘的影响。」

| 关键词 | 说明 |
| --- | --- |
| `锚点模型` | 房间里那个飞船缩比模型（代码里叫"标定物"，见词汇表 §15） |
| `标定物` | 同义词，`NavAnchorDrag` / `ShipAnchorPose` 里的叫法 |
| `轮盘` | 飞行操控输入（yaw / pitch / roll） |
| `navAnchorAttitude` | 本次新增的独立真值字段 |
| `updateNavSphere` | 出问题的函数 |

**可观察的行为**：

- 推杆 / 转舵转向时，房间里那个飞船模型**跟着一起拧**。
- 松手（停止转向）后模型停在新的朝向，与推杆前不一样。
- 只有"抓握拖动"才会把模型姿态写回飞行姿态；这条原本是设计意图，但**轮盘转向也被当成了抓握**。

**不成立的行为**（用来排除误解）：

- 不是"抓握松不开"（那是 BUG-0023 / BUG-0025 的领域，已在旧包修掉）。
- 不是"模型位置漂移"：位置 `(0.00, 1.32, -0.80)` 在转向过程中一直不变。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`emulator-5554`），debug 包 |
| 前置 | `DEBUG_TIER_DRILL = true`（自动转向）或任意推杆转向 |
| 步骤 | 1. 进 Stage 2. 发 `nav status` 记下「方位/俯仰/滚转」 3. 推杆转向 4. 再发 `nav status` |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：模型的姿态被直接赋成了 `FlightState.attitude`，而 `attitude` 恰恰是轮盘在改的那个量。

- 根因（路径：`tablet/PortholeEditorHost.kt:updateNavSphere`）：

```kotlin
// 修复前
val pose = ShipAnchorPose(positionM = anchorPosition, attitude = state.attitude)
...
NavSphereRenderState(..., attitude = latest.attitude, ...)
```

`state.attitude` / `latest.attitude` 每帧都被飞行控制更新，于是模型朝向成了飞行姿态的镜像。
`NavSphereRig.render` 再把它写成 `anchor.transform()?.setQuaternion(attitude)`，
模型就跟着轮盘转。

**为什么设计上不能读 `attitude`**：房间是飞船的舱室，
`房间 ↔ 飞船 ↔ 模型` 三者刚性绑定。所以推杆转向时飞船（和舱室）在 Stage 里**不转**，
转的是窗外的宇宙（天球按 `A⁻¹` 转）。模型读 `attitude` 等于让"舱室"自己转起来。

**为什么以前没发现**：`nav status` 那一行显示的是 `flight.state.attitude` 的欧拉角，
所以日志上"模型方位"和"飞船方位"永远是同一个数字，看不出两者该不该分离。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增独立字段 `navAnchorAttitude`（初值 `initialFlightAttitude()`） | `tablet/PortholeEditorHost.kt` |
| 2 | `ShipAnchorPose.attitude` 改读 `navAnchorAttitude` | 同上 |
| 3 | `NavSphereRenderState.attitude` 改读 `navAnchorAttitude` | 同上 |
| 4 | 抓握成功时同时写 `navAnchorAttitude` 与 `session.resetAttitude(...)` | 同上 |
| 5 | 新增抓握门控纯函数 `anchorGripAllowed(...)`，并接进 `updateNavSphere` | `navsphere/NavAnchorPose.kt` |
| 6 | `nav anchor grab` 调试指令**不绕过**门控 | `tablet/PortholeEditorHost.kt` |
| 7 | `nav status` 状态行改显示模型自己的姿态，并新增「与飞船差」 | 同上 |

**同时实现的飞行期禁抓**（负责人 2026-11-04 明确）：

| 条件 | 不满足时 |
| --- | --- |
| 握持键按住 | 只是指着就改姿态 |
| 标定物可见 | 隐藏的模型被拖 = 飞船无故转向 |
| `FlightState.isStationary()`（**线速度与三轴角速度都≈0**） | 一边转向一边重标定，姿态真值被两条路径同时写 |
| HUD 中央球没被同一个握持键抓走 | 一次握持两颗球互扯 |

**不变式**：

> 只有 `updateNavSphere` 里 `dragged != null` 的那一帧能改 `navAnchorAttitude`；
> 轮盘转向只改 `FlightState.attitude`，`navAnchorAttitude` 必须保持逐字节不变。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测 `NavAnchorPoseTest` | 全绿；`anchorGripAllowed` 5 例（允许 / 未停稳 / 隐藏 / 中央球占用 / 未按握持） | `模拟器已验证` |
| 模拟器 `nav status`（drill 满档，飞船在转向） | 模型 `方位=0.0° 俯仰=0.0° 滚转=-0.0°` 恒定；`与飞船差=55.2°` | `模拟器已验证` |
| 模拟器 `nav anchor grab`（飞行中，3.4×10¹⁹ km/s） | 被拒：`NAV: 飞船没停稳（速度 …km/s），飞行中不能抓握标定物` | `模拟器已验证` |

实测日志（2026-11-04 21:16）：

```
NAV · 半径=5.00 m 窗外侧=1 扇窗 模型=显示 位置=(0.00, 1.32, -0.80)
        方位=0.0° 俯仰=0.0° 滚转=-0.0° 与飞船差=55.2° 逃逸圈=无 抓握=松开
NAV: 飞船没停稳（速度 34058630511663776000.00 km/s），飞行中不能抓握标定物
```

**未验证的部分**（不许省略）：

- **真机握持键 + 6DoF 抓握**：模拟器不派发握持事件（KB C37），停稳后"能抓住并转动模型"这条
  只在 JVM 单测里验过，真机 `未验证`。
- **停稳判据的手感**：`isStationary` 的容差是 0.05 km/s（= 50 m/s）与 0.01 rad/s。
  慢速接近目标时会不会"永远抓不住"或"太容易抓住"，`未验证`。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.navsphere.NavAnchorPoseTest"
```

日志判据：

- 飞行中 `nav anchor grab` 必须回 `NAV: 飞船没停稳…`。
- 飞行中连续两次 `nav status` 的「方位/俯仰/滚转」必须**完全相同**，而「与飞船差」允许变大。
- `nav anchor release` 之后的抓握日志里，位置 **不应**因为转向而变化。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"谁是真值"要在字段命名上就分开写。**
   一个字段同时承担"飞船相对宇宙的朝向"和"模型相对房间的姿态"，两者语义不同却共用，
   表现就是"轮盘一拧房间就跟着转"。**语义不同的量必须各有一个字段。**
2. **状态行不能只显示一个来源。**
   `nav status` 之前显示 `flight.state.attitude`，于是"模型到底转没转"在日志上不可判。
   加上「与飞船差」之后，分离与否一眼可见 —— 这是本次能一次验成的关键。
3. **调试指令不要绕过业务门控。**
   `nav anchor grab` 原本直接 `forceBegin`，等于把"飞行中抓不住"这条需求永久遮住。
   让调试指令走同一套门控，才能用它来验证门控。

**如果只能留一句**：一个字段不能同时表示两个坐标系里的朝向。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-04 | 模拟器（drill 转向） | 任何推杆转向 | —（首次） | — |

## 9. 未决 / 边界

- `nav anchor facing` 这类"程序设定飞船朝向"的调试指令**不会**同步 `navAnchorAttitude`。
  这是按"房间 ↔ 飞船刚性绑定"推出的正确行为（改的是宇宙朝向，不是安装角），
  但**在被明确确认之前算未决**：如果负责人认为这些指令也应该转模型，需要另开一条。
- 逃逸圈"是否对准"仍按 `FlightState.attitude`（飞船真实朝向）判定，而模型可能指向别处。
  模型与飞船分离后，视觉上会出现"模型没对准、系统说对准了"。**需要负责人拍板**。

# BUG-0069：切一次页签回来速度掉了（推力杆被强行拉回行程零点）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-13 |
| 最后更新 | 2026-11-13 |
| 状态 | 已修复 |
| 复现次数 | 1 |
| 影响模块 | `tablet`（Compose 驾驶台） |
| 回归锁 | 无 JVM 锁（Compose 生命周期）；判据见 §6 |
| 相关文档 | `docs/review/code-review-2026-11-13.md` §1.2 · `docs/design/flight-controls.md` §2 |

## 1. 现象（关键词优先，写用户原话）

| 关键词 | 说明 |
| --- | --- |
| 去别的页签看一眼回来速度就掉了、莫名其妙减速 | 玩家原话形态 |
| 杆自己回中了、速度减半、速度归零 | 可观察行为 |
| `DisposableEffect(Unit)`、`restPosition`、`onValueChange(restPosition)` | 便于 `rg` |

**可观察的行为**：

- 从驾驶台切到导航 / 目标页，再切回驾驶台：推力杆位置变了，目标速度随之突变（减半或归零）。
- 玩家通常归因为"自动驾驶"或"阻力"，而不是 UI。

**不成立的行为**：

- 不是会话把速度改了：`FlightSession` 侧的杆位没有被动过。
- 不是回中动画：推力杆 `springReturn = false`。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 / 真机 |
| 前置 | 亚光速或超巡，推力杆在非零点 |
| 步骤 | 1. 推杆到某个速度；2. 切到另一页签；3. 切回驾驶台 |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：`DisposableEffect(Unit)` 把"首次进入页面上报"与"离开页面时保持"写在了同一个副作用里，重新组合必然再上报一次 `restPosition`。

- 根因 A（`tablet/flight/AxisSlider.kt`）：`DisposableEffect(Unit) { onValueChange(restPosition); onDispose { … } }`。
  `restPosition` 是**行程零点**（推力杆 `ThrottleLever.ZERO_SPEED_POSITION`），不是"上次的杆位"。
- 根因 B（同文件 `remember { mutableFloatStateOf(restPosition) }`）：切页销毁 Composable 后
  重新组合从 `restPosition` 起，滑块显示与真实杆位不一致，于是"界面把控制量写回去了"。

**为什么以前没发现**：这个副作用在"一直不切页"的正常流程里只跑一次，看不出问题。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 初值取**权威杆位**：`remember { mutableFloatStateOf(externalValue ?: restPosition) }` | `tablet/flight/AxisSlider.kt` |
| 2 | 进入 / 离开都上报**当前实际位置**（回中型报中心，不回中型报 `position`），不再报 `restPosition` | `tablet/flight/AxisSlider.kt` |
| 3 | 会话值 → 滑块的跟随仍只在"未拖动且有偏差"时发生（原有 `LaunchedEffect` 不变） | `tablet/flight/AxisSlider.kt` |

**不变式**：

> 进入或离开驾驶台页面时，`AxisSlider` 上报的值等于它**当时显示的位置**，
> 与 `restPosition` 无关；推力杆的杆位唯一所有者仍是会话。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:compileDebugKotlin` + 全量单测 | 编译通过、无既有测试回退 | `未验证`（JVM 单测，无设备证据） |
| 模拟器切页往返读数（2026-11-13） | `lever 0.70` → `status`：`档位=SUBLIGHT 速度=37.8km/s 杆位=0.70`；`tablet settings` → `tablet flight` → `status`：`档位=SUBLIGHT 速度=37.8km/s 杆位=0.70`，**逐项相同**（修复前会变成 0.5 → 速度归零） | `模拟器已验证` |

**未验证的部分**：

- 真机上 `externalValue` 在切页瞬间是否已刷新到最新（会话每 100 ms 刷新）未做读数验证；
  即使差一拍，也比"写回零点"安全。
- 滑块的**拖动**手感未验（`adb input` 打不到 Compose 拖拽，见 KB 03 §3.1）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:compileDebugKotlin
```

人工判据：

1. 推杆到 0.8 行程，记下 HUD 目标速度；
2. 切到导航页再切回；
3. HUD 目标速度与推力杆位置必须与切页前一致（不是归零、不是减半）。

## 7. 踩坑教训

1. **"重置为默认"与"恢复上次状态"是两件事**，不能用同一个副作用键。
2. UI 控件把值写回控制层时，写回的必须是"显示的值"，不是"默认值"。
3. Compose 的 `remember` 生命周期跟着页面走，凡是"跨页面要保留"的状态必须由会话持有。

**如果只能留一句**：控件离开页面时只能上报它自己当前的位置，绝不上报默认值。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-13 | JVM 编译（未上设备） | 切页往返 | —（首次） | — |
| 2 | 2026-11-13 | 模拟器（PICO Emulator 6.1.0，装机后冷启动） | `tablet settings` → `tablet flight` 往返，读 `status` 的 `杆位` / `速度` | 上一轮只做了编译 | 本轮读数逐项相同（0.70 / 37.8 km/s），修复成立；真机与拖动手感仍未验 |

## 9. 未决 / 边界

- 与 BUG-0068 的倒车修复无关：杆位数值链路不同（前者是 UI 写回，后者是位移积分）。

# BUG-0347：航线一直停在第一段、船不转向、怎么都不提速（调试命令留下平板轴 0）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-10 |
| 最后更新 | 2026-12-10 |
| 状态 | 已修复 · 模拟器已验证（修复后暴露第二层根因，见 [BUG-0348](BUG-0348-autopilot-axis-released-before-consumer.md)） |
| 复现次数 | 1（2026-12-10 模拟器，自查发现） |
| 影响模块 | `flight`（轴来源仲裁）· `debug/command`（`tablet axis`） |
| 回归锁 | 无 JVM 锁；判据见 §6（命令层目前不可 JVM 化） |
| 相关文档 | 设计 [`docs/design/flight-controls.md`](../design/flight-controls.md) §1.6；同类 [`BUG-0339`](BUG-0339-stick-axes-locked-after-cockpit-stow.md) |

## 1. 现象（关键词优先）

| 关键词 | 说明 |
| --- | --- |
| `阶段=SEEKING`、`跳过=0`、`速度=191.4km/s`、`档位=SUBLIGHT` | 航线走不动时的 `route status` / `status` 读数 |
| `船头=` 12 s 逐位不变 | 最直接的判据：转向链断了 |
| `tablet axis yaw 0`、`tablet stop`、`TABLET_PAD`、`AUTOPILOT` | 触发条件与机制 |
| `NAV: 干扰离场 … 档位=亚光速（径向背离，先出干扰带再瞄准点）` | 离场段在跑，但船没转 |

**可观察的行为**：

- 先发 `tablet axis yaw 0`（本意是"把平板偏航归零"），再 `route start LAND|火星|0|0`：
  航线 `运行=true 阶段=SEEKING`，`船头=(0.10, 0.91, -0.41)` 在 12 s 内逐位不变，
  速度从 9.8 km/s 爬到 191.4 km/s 后不再上升（亚光速巡航速度），永远不升档。
- 同一摆位下**不发**那条 0 的对照：约 12 s 内 `档位=SUPERCRUISE 速度=8 266 286km/s`。
- 发 `tablet stop`（清输入）后 6 s：`档位=SUPERCRUISE 速度=26 246 888km/s`。

**不成立的行为**（排除误解）：

- 不是"轴到姿态的链路坏了"：同一状态下 `tablet axis yaw 0.6` 在 3 s 内把
  `船头` 从 `(0.10, 0.91, -0.41)` 转到 `(0.58, 0.71, -0.41)`，且当时 `干扰=是` ——
  干扰带内姿态积分正常。
- 不是"离场段没跑"：`NAV: 干扰离场 … 偏差=45.5°→39.1°` 每秒一行，段 1 在跑。
- 不是浮点误差：`船头` 两位小数 × 12 s（≈300 帧）逐位相同。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 `emulator-5554`，调试通道 `8766` |
| 前置 | 地球贴地摆位（`land 100 2`），档位 `SUBLIGHT`，杆位 0.95 |
| 步骤 | 1. `tablet axis yaw 0`；2. `route start LAND\|火星\|0\|0`；3. 每 6 s 读 `status` |
| 触发概率 | 必现（A/B 两组各 1 次，差异只有那一条 0） |

## 3. 根因

**一句话**：调试命令 `tablet axis <轴> 0` 写入的是一条**值为 0 的意图**而不是"让出"，
它在 `TABLET_PAD`（优先级 40）上永久生效，按优先级压住 `AUTOPILOT`（20）的同一条轴，
自动驾驶的转向指令因此读不出来。

- 根因（`tablet/PortholeEditorHost.kt` `pushTabletAxis`）：无条件执行
  `control.setAxis(FlightAxisSource.TABLET_PAD, axis, value)`，`value = 0` 也照写；
  函数注释还写着"发 0 归零"——把"归零"当成了"让出"。
- 仲裁口径（`flight/FlightControl.kt` §轴来源）：按优先级取第一个**非空**意图，
  `0` 是合法意图（"我要它停在 0"），只有 `releaseAxis` / `releaseSource` 才清槽。
- 设计原文（`docs/design/flight-controls.md` §1.6）：
  > 让出 | `releaseAxis` / `releaseSource` 把槽清空。**不是写 0**
  > 它会按优先级压住更低的来源。手写 0 会让平板与自动驾驶完全失效；

  优先级表同节写明 `MANUAL(50) / TABLET_PAD(40) / TABLET_SLIDER(30) / AUTOPILOT(20) / DEBUG(10)`。

**判定**（按 [`design-first-bugfix.mdc`](../../.cursor/rules/design-first-bugfix.mdc)）：
**A 类——设计已覆盖，实现偏离**。不是设计漏洞，也不是"自动驾驶控制器不好"。
修法是让命令层回到 §1.6 的口径，不动自动驾驶。

**为什么以前没发现**：BUG-0339 修的是 `CockpitStickAxes`（`MANUAL` 源）的"写 0 当松手"，
调试命令 `tablet axis` 走的是另一个写入点，同一类错误没有一起收掉；
而"写 0 压住"在读数上完全静默——`status` 不会报"这条轴被谁持有"。

## 4. 修复

**未修**（本轮按开发人员要求只测量、不改代码）。设计方案如下，落地时按此执行：

| # | 改什么 | 关键路径 |
| --- | --- | --- |
| 1 | `pushTabletAxis` 在 `value == 0f` 时改走 `releaseAxis(TABLET_PAD, axis)`，非零才 `setAxis` | `tablet/PortholeEditorHost.kt:pushTabletAxis` |
| 2 | 命令帮助文案把"发 0 归零"改成"发 0 让出（等价 `tablet stop` 的单轴版）" | `debug/command/DebugCommandParser.kt` |
| 3 | 结构性收口（防第三次漏）：给"松手 / 归零"只留一个入口，UI 与调试命令都走它 | `flight/FlightControl.kt` |

**不变式**：

> 任何"归零"语义都只能通过 `releaseAxis` / `releaseSource` 表达；
> `axis(TABLET_PAD, YAW) == 0` 与 "TABLET_PAD 未持有 YAW" 必须是同一件事。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| A/B（模拟器读数） | 写 0 → 12 s 船头不变、停在 `SEEKING` + 191.4 km/s；`tablet stop` → 6 s 内 `SUPERCRUISE 26 246 888km/s` | `模拟器已验证` |
| 对照（模拟器读数） | 同摆位不发 0 → 12 s 内 `SUPERCRUISE 8 266 286km/s` | `模拟器已验证` |
| 链路隔离（模拟器读数） | `tablet axis yaw 0.6` 在 `干扰=是` 下 3 s 内改变 `船头` | `模拟器已验证` |
| 修复验证 | 见下 | `模拟器已验证` |

**修复后验证（2026-12-10，`setAxisOrRelease` 已落地）**：

- `tablet axis` 归零不再写意图：命令回显从 `平板轴 YAW = 0.00` 变成 `平板轴 YAW = 让出（归零）`。
- 但**症状没有消失**：船头仍逐位不变。继续排查后定位到**第二层根因**
  —— 自动驾驶轴每帧在「被消费之前」就被释放（[BUG-0348](BUG-0348-autopilot-axis-released-before-consumer.md)）。
  0348 修好后同一判据（`land 100 2` + `route start LAND|火星|0|0`）才真正通过：
  船头连续变化、升 `SUPERCRUISE`、最终 `DOCKED 5 m`。
- 单元测试：`FlightAxisArbiterTest` 新增 3 例（归零落成让出 / 非零仍写意图 / 负零也算让出）。

**未验证的部分**：

- 真机同形态（真机上没有 `tablet axis` 调试入口，只有轮盘；见 §9 第 2 条）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

人工 / 日志判据（本 bug 无法 JVM 化，命令层在组合根里）：

- `land 100 2` → `tablet axis yaw 0` → `route start LAND|火星|0|0`：
  12 s 内 `status` 的 `船头=` **必须变化**，且 `route` 不得停在 `SEEKING`。
- 反向判据：`tablet axis yaw 0` 之后 `tablet axis yaw 0.6` 仍应生效（不能被修成"0 就等于没写"以外的东西）。

## 7. 踩坑教训

1. **"写 0 当松手"会第二次出现**：修 BUG-0339 时只改了 `CockpitStickAxes` 一个写入点，
   而调试命令是另一个写入点。这类错误必须**收口到唯一入口**，否则逐点修必然漏。
2. **取证会被调试命令污染**：这条 0 是调试命令留下的，之后所有"自动驾驶不动"的观察都会
   假的；排查任何"自动驾驶不转向"之前，先 `tablet stop` 清一遍，再开始记录。
3. **判据选对了才测得出来**：`速度`、`档位` 都会被爬升过程掩盖，只有 `船头=` 12 s 逐位不变
   能一眼看出"转向链断了"。

**如果只能留一句**：归零只能"让出"，写 0 是一条会压死自动驾驶的真意图。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-10 | 模拟器 | `tablet axis yaw 0` 后起航线 | —（首次） | — |

## 9. 未决 / 边界

1. **最初那次更严重的形态未复现**：更早一次是 `偏差=180.0°`、`速度=0.0km/s`、
   `地板刷回` 每帧都成立、船头 40 s 完全不动。本轮 A/B 只复现到"船头不动 + 停在 191.4 km/s"，
   速度没被按到 0。差异怀疑来自"每帧地板刷回把速度按在地板"这一路，**未定位**。
   查法与设计依据见 [`docs/design/log-probe-system.md`](../design/log-probe-system.md)（`FLOOR_RESET` 每帧 = 故障形态）与 `BUG-0194`。
2. **产品路径的同类隐患**：`tablet/flight/StickPad.kt:emit` 在"手指按在轮盘中心"时也会写
   `(0, 0)`，同属"0 意图"；但同路径调了 `noteManualInput()`，症状是**航线直接退出**而不是静默卡死。
   设计 §1.6 未规定"按住但位移为 0"该怎么处理，属 **B 类（设计未覆盖）**：补设计后再改。
3. **`status` 与 `surface where` 的离地读数不自洽**：`land 100 2` 后同帧
   `status` 报 `离地=地球:离面 100 m`，`surface where` 报 `离地=12 749.6m`；3 s 后 15.8 km vs 21.2 km。
   两条读数各用哪一路采样未核实，单独记一条待办，不与本 bug 混。

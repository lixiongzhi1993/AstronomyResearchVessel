# BUG-0170：停靠时"输入全锁"只是一句日志，中止接近还能把状态改矛盾

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-22 |
| 最后更新 | 2026-11-22 |
| 状态 | 已修复（模拟器已验证读数；真机未验证） |
| 复现次数 | 1（自查发现，来源：`docs/review/module-gap-audit-2026-11-22.md` #6 / #15） |
| 影响模块 | `autopilot` / `flight` / `tablet`（组合根） |
| 回归锁 | `DockedInputGateTest` · `DockedShipOperationsTest` · `DockedFlightInputTest` · `DebugCommandShipOpsParseTest` |
| 相关文档 | [ADR-0027](../architecture/ADR-0027-ship-control-interface.md) · [修改报告](../changes/2026-11-22-docked-input-gate-handoff.md) · `docs/design/autopilot.md` §3–4 |

## 1. 现象（关键词优先）

> 来源：全模块缺口审查（自查），不是用户报的现象。

| 关键词 | 说明 |
| --- | --- |
| `输入全锁` / `LANDING: 已停靠` | 停靠那一刻的日志，宣称所有输入被锁 |
| `DockedInputGate` | 纯函数闸，审查时**产品里零调用** |
| `cancelLanding` / `landing cancel` / `route stop` | 中止接近的入口 |
| `模式=FLIGHT` + `阶段=DOCKED` | 自相矛盾的读数组合 |
| `surfaceMode` / `SurfacePhase.DOCKED` | 两个各自为真的状态变量 |

**可观察的行为**：

- 停在 5 m（`landing status` 读数 `模式=LANDING 阶段=DOCKED`）时执行 `landing cancel`：
  `surfaceApproach.cancel()` 因 `DOCKED` 拒绝改成 `IDLE`，但宿主随后仍把
  `surfaceMode` 切成 `FLIGHT`、清掉落点与地形 ⇒ 读数变成"阶段停在地面、模式在飞"。
- 同一条路径由 `route stop`（`cancelLanding("航线停止")`）触发；只要航线自己在停靠后被停止，
  就留下同一份矛盾状态。
- 停靠期间推杆 / 转舵：日志说"输入全锁"，但 `DockedInputGate` 从未被调用，
  船仍然接受输入（物理安全出口之外的通道没有任何拦截）。

**不成立的行为**（排除误解）：

- 不是"闸函数写错了"：`DockedInputGate.apply` 的纯函数行为一直是正确的，问题是**没人调用**。
- 不是"停靠位置会漂"：位置锁定由 `advanceSurfaceApproach` 的 `DOCKED` 分支负责，`bug` 与位置无关。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（PICO Emulator，Android 16 AVD）+ JVM |
| 前置 | `land 5 2 0 180` 摆位，`landing start` 降落至 `DOCKED`（5.000 m） |
| 步骤 | 1. `landing status` 确认 `阶段=DOCKED`；2. `landing cancel`；3. 再读 `landing status` |
| 触发概率 | 必现（修复前） |

## 3. 根因

**一句话**：闸只有纯函数、没有接线；而"中止接近"只问了控制器（它拒绝），没问模式所有者（它照改）。

- 根因 A（`tablet/PortholeEditorHost.kt:cancelLanding`）：先调 `surfaceApproach.cancel()`，
  再**无条件**写 `surfaceMode = FLIGHT` 并清落点。控制器拒绝时两步分叉，留下两份矛盾状态。
- 根因 B（`flight/FlightSession` 构造）：`inputFilter` 默认恒等，组合根没传 `DockedInputGate.apply`，
  停靠态杆位 / 姿态按普通飞行处理。
- 根因 C（`autopilot/DockedShipOperations` 尚未存在时）：契约层没有装饰器，
  `requestTier` / `requestLanding` 等意图可以穿到宿主。
- 根因 D（日志）：`LANDING: 已停靠` 写死"输入全锁"，与实现无关 ⇒ 日志成了唯一的"证据"。

**为什么以前没发现**：之前没有任何接线用例；`DockedInputGate` 的单测全绿，
但**零调用**（审查 §3.2 的"假信心"）。`cancelLanding` 也没有测试。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 契约层加 `DockedShipOperations`：姿态 / 推力杆 / 档位 / 导航 / 再降落 / 中止一律拒绝，只有起飞放行 | `autopilot/DockedShipOperations.kt` |
| 2 | `FlightSession` 增加 `inputFilter`，组合根传 `DockedInputGate.apply`（杆位 / 姿态清零、前进速度保持） | `flight/FlightSession.kt`、`tablet/PortholeEditorHost.kt` |
| 3 | `cancelLanding` 改为返回 `Boolean`，`DOCKED` 时早退并打拒绝日志；判据复用 `DockedInputGate.allowsLandingCancel` | `tablet/PortholeEditorHost.kt` |
| 4 | 停靠日志改写为逐条对应真实闸门（`DockedInputGate` / `ShipOperations`），不再笼统写"全锁" | 同上 |
| 5 | 新增调试探针 `shipops status / tier / abort`（经契约请求，验闸用；产品路径不得复用） | `debug/command/DebugCommand*`、组合根 |

**不变式**：

> `surfaceApproach.phase == DOCKED` 的每一帧，`surfaceMode` 必须是 `LANDING`；
> 任何中止接近的请求都必须返回"拒绝"，且不改变 `surfaceMode` / 落点 / 地形字段。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测 | 全量 **2931 例 / 1 skipped / 0 失败**（2026-11-22 15:07） | JVM 已验证 |
| 模拟器读数 | 停靠后 `shipops status` → `允许改档=false 允许中止=false 允许起飞=true` | `模拟器已验证` |
| 模拟器读数 | 停靠后 `shipops tier super` → **拒绝**，档位 `SUBLIGHT → SUBLIGHT` | `模拟器已验证` |
| 模拟器读数 | 停靠后 `shipops abort` → **拒绝**，模式 `LANDING → LANDING`、阶段 `DOCKED → DOCKED` | `模拟器已验证` |
| 模拟器读数 | 停靠后 `landing cancel` → 明确回"已停靠，中止无效"；`landing status` 仍 `模式=LANDING 阶段=DOCKED` | `模拟器已验证` |
| 模拟器读数（A/B） | 停靠时 `tablet axis yaw 1` / `pitch 1` 各 5 s：航向 180.00°、俯仰 −0.00° 不变、离地 5.0 m；起飞后同样推 `yaw 1`：航向 180.00° → 279.40° ⇒ 闸只在停靠态生效 | `模拟器已验证` |
| 模拟器读数 | 起飞解锁未受影响：`landing takeoff` → `模式=FLIGHT 阶段=IDLE 离地=100.000m` | `模拟器已验证` |

**未验证的部分**：

- 真机全部项（无设备）。
- `route stop` 在**停靠态**的原样复现：航线要自己飞到停靠需要 A2（真实巡航），当前做不到；
  已用同一函数入口 `landing cancel` 覆盖判据，`route stop` 走的是 `cancelLanding("航线停止")`。
- 玩家手柄 / 平板轮盘的真实输入（模拟器只能注入轴值，见 KB 03）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.autopilot.*" --tests "com.spacetraveler.debug.command.*"
```

模拟器判据（降落到 `DOCKED` 后逐条）：

- `shipops status` → `停靠=true 允许改档=false 允许中止=false`
- `shipops tier super` → `拒绝；档位 SUBLIGHT → SUBLIGHT`
- `shipops abort` → `拒绝；模式 LANDING → LANDING 阶段 DOCKED → DOCKED`
- `landing cancel` → 回"已停靠…无效"，且 `landing status` 不变
- `tablet axis yaw 1` 5 s → `surface where` 航向不变、离地 5.0 m

## 7. 踩坑教训

1. **纯函数全绿 ≠ 已接线**。审查时要问"谁调用它"，`rg` 调用点比读测试文件可靠。
2. **两份状态各自为真就是缺陷**：`surfaceApproach.phase` 与 `surfaceMode` 必须由同一个判据驱动改；
   本次把判据收敛到 `DockedInputGate.allowsLandingCancel`，契约层与组合根共用。
3. **日志不是证据**。"输入全锁"这种概括句必须改成能逐条对应实现的名字，否则下次修完仍是"看起来锁了"。
4. **验闸不能用后门**：`tier` / `landing cancel` 直接写实现，用它们验闸等于拿后门验前门；
   为此加了 `shipops`（经 `ShipOperations` 请求）。

**如果只能留一句**：闸要有唯一的判据函数，并且**契约层与输入层都必须调用它**。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-22 | 自查（代码审查）+ 模拟器 | 停靠后 `landing cancel` / `route stop`；停靠后推杆 | —（首次） | — |

## 9. 未决 / 边界

- 停靠态的**档位**：契约层拒绝，但调试后门 `tier` 仍可直接改（调试通道按规则允许；
  产品路径中档位来自杆位 / 自动判档，杆位已被输入闸清零）。
- 手柄 / 平板 UI 侧的按钮可用性（禁用「降落」、换成「起飞」）由界面读 `LandingReadout.docked`，
  不属本 bug 范围。

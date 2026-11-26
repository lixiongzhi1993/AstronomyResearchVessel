# BUG-0196：`FLOOR_RESET` 闸门逐帧刷屏，把 logcat 里其它证据冲掉

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-25 |
| 最后更新 | 2026-11-25（**两个出口都修完**：`FLOOR_RESET` 走 1 Hz 节流；`贴到地板` 出口在 BUG-0201 修复里随之消失 / 改为 1 Hz 安全壳口径） |
| 状态 | **已修复 · 模拟器已验证** |
| 复现次数 | 2（① 2026-11-25 复测 BUG-0192 第二种形态；② 2026-11-25 端到端演示开头，黑洞旁） |
| 影响模块 | `trace`（节流能力）、`tablet`（地板刷回闸门调用） |
| 回归锁 | `FlightTraceThrottleTest`（4 例：窗口内只放行一次 / 越过窗口重放 / 不同键互不影响 / 窗口为零即不节流） |
| 相关文档 | [BUG-0192](BUG-0192-star-arrival-traps-autopilot-in-interference.md)（触发场景）· [BUG-0183](BUG-0183-disc-skip-log-spam.md)（同一类伤害） |

## 1. 现象（关键词优先，写用户原话）

> 没有用户原话；本轮取证时 `adb logcat | Select-String 'FLOOR_RESET pass=true'` 数到 **2 332 行 / 3.5 分钟**。

| 关键词 | 说明 |
| --- | --- |
| `GATE name=FLOOR_RESET pass=true` | 刷屏的那一行 |
| `logcat 被冲掉` / `一行 40 ms` | 观测形态 |
| `2 332 行` | 本轮实测条数 |

**可观察的行为**：

- 船被地板刷回卡在火星 100 m 时，`ST-TRACE` 的 `GATE name=FLOOR_RESET pass=true …` 每帧一行（约 40 ms 一行）；
- 3.5 分钟后同批日志里 `FLOW` 阶段行已被挤出环形缓冲，取证只能看到刷回行；
- 该行本身**是正确的**（判据与读数都对），错的是频率。

**不成立的行为**（排除误解）：

- 不是闸门判错：`pass=true` 与现场一致（确实每帧都在刷回，见 BUG-0192 根因 D）；
- 不是 logcat 的问题：同进程其它通道（`FRAME` / `T3-DIAG`）输出正常。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 `emulator-5554` |
| 前置 | `log on`；船贴在地板高度；地板刷回判据成立 |
| 步骤 | 1. `land 100 3`（火星 100 m）<br>2. `route start LAND\|地球\|0.0\|25.0`（进入刷回-死锁，见 BUG-0192）<br>3. `adb logcat -d \| Select-String 'FLOOR_RESET pass=true' \| Measure-Object` |
| 触发概率 | 必现（只要刷回成立且持续） |

## 3. 根因

**一句话**：闸门是逐帧判定的，而 `FlightTrace.gate(...)` **没有节流**；`FLOOR_RESET pass=true`
在死锁态里每帧都成立，于是每帧一行。

- 根因（路径：`app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt` 的刷回分支）：
  该分支同时写了 `FlightTrace.gate("FLOOR_RESET", true) { … }`（不节流）与
  `FlightTrace.lineThrottled("floor.reset.session", 1.0, STATE) { … }`（1 Hz），
  紧邻两行的节流待遇不一致 —— 只有 `GATE` 通道会刷屏。

**为什么以前没发现**：闸门行过去都是"一次性事件"（接管门、停靠门、输入闸），频率天然低；
`FLOOR_RESET` 是 2026-11-25 为 BUG-0194 新加的**逐帧**闸门，第一次进入"每帧都成立"的稳态就暴露。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | `FlightTrace` 新增 `gateThrottled(gate, pass, key, intervalSeconds, detail)`：先判节流、再拼读数，保留 `pass=` 位与 `GATE` 通道 | `app/src/main/java/com/spacetraveler/trace/FlightTrace.kt` |
| 2 | 刷回分支改用 `gateThrottled("FLOOR_RESET", true, key = "floor.reset.gate", intervalSeconds = 1.0)` | `app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt` |
| 3 | 新增 `FlightTraceThrottleTest` 锁住 `passThrottle` 的语义 | `app/src/test/java/com/spacetraveler/trace/FlightTraceThrottleTest.kt` |

**不变式**：

> 同一条闸门在 1 s 内最多输出一行；`pass=` 位不得因为节流丢字段或换通道。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM（2026-11-25） | `:app:testDebugUnitTest` 全量通过；`FlightTraceThrottleTest` 4 例覆盖窗口 / 跨窗口 / 不同键 / 不节流 | `未验证`（JVM ≠ 设备） |
| 模拟器（修前） | 3.5 分钟 **2 332** 行（≈ 11 行/s） | `模拟器已验证`（现象） |
| 模拟器（修后，2026-11-25 18:44 复现同一死锁 45 s） | **40** 行 / 45 s（≈ 1 行/s），时间戳间隔 1.008 s / 1.017 s；死锁态与读数与修前一致 | `模拟器已验证` |
| **模拟器（2026-11-26，第二个出口随 BUG-0201 修完）** | 黑洞 `BH-Test` 停 15 s：`rg "贴到地板"` = **0 行**（黑洞无地形，这句不再误报）；`安全壳刷回` 仅首帧 1 行；两趟行星降落 + 起飞共 2 080 行日志里没有任何按帧重复的闸门行 | `模拟器已验证` |

**未验证的部分**：

- 真机：节流逻辑与设备无关，按"无"处理。
- 其它逐帧闸门是否也存在（本轮只处理 `FLOOR_RESET`）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.trace.FlightTraceThrottleTest"
```

日志判据（模拟器）：

- 进入刷回稳态后，`GATE name=FLOOR_RESET` 行的**相邻时间戳间隔 ≥ 1.0 s**；
- 同一时间窗内 `FLOW` / `STATE` 行仍然存在（没被挤出缓冲）。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **逐帧判定的闸门必须默认节流**：闸门的"一次性"是历史用法，不是语义保证。
   新增逐帧闸门时要问一句"稳态下它一秒出现几次"。
2. **节流键要区分场景**：`floor.reset.gate` 与 `floor.reset.session` 分开，
   否则 `GATE` 与 `STATE` 两个通道会互相吃掉游标。
3. **取证工具当时几乎失效**：BUG-0192 的现象第一次被数出来时，`FLOW` 行已被冲掉，
   只能靠 `status` 的实时回执确认。日志刷屏不是"噪音"，是把证据删掉。

**如果只能留一句**：闸门不节流，稳态下就是把 logcat 变成单行循环。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-25 | 模拟器 | 地板刷回每帧成立（BUG-0192 第二种形态） | —（首次） | — |
| 2 | 2026-11-25 | 模拟器 | 黑洞旁 `100 km` 高度、满杆（见 [BUG-0201](BUG-0201-blackhole-floor-reset-alternating.md)） | 上次只节流了 `FlightTrace.gate("FLOOR_RESET", …)` 这一个出口；**同一个物理事件还有一个 `Log.i` 出口**（`PortholeEditorHost.kt:14180` 的 `SURFACE-GATE: 贴到地板`，由 `if (!surfaceContactLatched)` 守卫），没有走统一通道 | 本次刷屏的是另一个出口：**241 行 / 13 s ≈ 18 行/s**（相邻帧交替成立 ⇒ 锁存每两帧被清一次），且这行**没有 `pass=` 位**、不走 `GATE` 通道 |

## 9. 未决 / 边界

- 其它逐帧闸门（`T2_TAKEOVER` / `T3_TAKEOVER` / 输入闸）是否有同类刷屏，未做全量审计。
- **第二个出口未修**：`SURFACE-GATE: 贴到地板` 目前仍是 `Log.i` + `surfaceContactLatched` 守卫，
  相邻帧交替时 18 行/s。修法（与 BUG-0201 同一批）：并进 `FlightTrace.gateThrottled`，
  并让锁存带滞回。复测判据：同一次进入接触只允许 1 行。

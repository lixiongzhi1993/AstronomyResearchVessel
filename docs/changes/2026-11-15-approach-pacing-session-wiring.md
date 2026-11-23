# 修改报告：逼近调度接入会话（P2 核心）+ 降档只限跃迁档

- 日期：2026-11-15
- 触发：实施 [`approach-pacing-and-sky-follow.md`](../design/approach-pacing-and-sky-follow.md)（负责人 2026-11-15 拍板 Q1–Q4 后"开始实施并测试验证"）
- 影响面：设计（§4.3 降档口径、§4.5 到站门时序）· 代码（`warp` / `flight`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计修正 | §4.3：`v < v_min(档)` 时降到**能容纳 `v` 的任意档**（含 `SUPERCRUISE` / `SUBLIGHT`） | 只降到**跃迁档**（`JUMP_CLUSTER → JUMP_GALAXY → JUMP_SYSTEM`）；已在最低跃迁档就留在原档，跑得比 `D/T` 快只意味着早到 | 实测：f=3801 档位 `JUMP_SYSTEM → SUPERCRUISE`、速度 `6.57e12 → 2.37e7 km/s`，之后 500 s 仍未到站（JVM 会话日志） |
| 2 | 时序澄清 | 距目标 0 的那一帧就开 10 s 窗口（"天体就绪当帧开窗"） | 到站门的**时钟**是逼近时间线：`APPROACH` 期间喂 `transitLeft + perf`，`PERFORMANCE` 期间喂 `perfLeft`，表演结束（`DONE`）才喂 0 ⇒ 窗口一定在表演之后开 | 设计 §4.5「拆成 `approachSecondsLeft` 与 `captureSecondsLeft`」的最小实现；`FlightSession.arrivalGateSeconds` |
| 3 | 测试口径 | 三条既有会话测试用固定帧数（`WINDOW_FRAMES = 660`，10 s）当"表演 + 窗口"的总长 | 改成按**状态**推进（等到"锁定被放开" / "窗口打开"），并写明为什么固定帧数不再覆盖整段 | 同上；表演段 5–10 s 是随机的，固定帧数必然漏 |

## 2. 每条变更的展开

### 2.1 降档只限跃迁档

- **原来的设计**（§4.3 表格第 2 行）：`v` 落在两档之间的空隙就留在原档突破上限；落在**下一档区间内**就降档。
  按字面实现时，"下一档"包括 `SUPERCRUISE`（299.79–6.0×10⁷ km/s）与 `SUBLIGHT`。
- **新的设计**：`WarpApproachPlanner.downshiftTarget` 的候选集合限定 `entry.isJump`。
  理由不是"超巡不该出现"，而是**一旦降到超巡，逼近调度当场失效**：
  `FlightSession.advanceApproach` 的第一条守卫是"目标存在 + 在跃迁中 + `tier.isJump`"，
  降档到超巡后它按设计交还控制权，而飞船此刻离目标还剩几十 AU 到几光年，
  用超巡速度爬过去要几百秒到几小时 —— 表现出来就是"卡在最后一段不动"。
- **为什么改**：实测（JVM，`layeredTargets(1e-6)` 场景，第 3801 帧）
  `档位 JUMP_SYSTEM → SUPERCRUISE`、`速度 6.57e12 → 2.37e7 km/s`、之后 500 s 未到站。
  修正后同一场景在 1 500 帧内正常越过 / 抵达。
- **影响**：`WarpApproachPlannerTest` 的降档用例保持通过（它们本来就只断言跃迁档之间）；
  `FlightSessionWarpTest` 的 4 条失败恢复。
- **没覆盖的**：如果将来出现"确实该降到超巡"的玩法（例如终点就在 1 AU 外），
  正确的入口是"提前把跃迁退到超巡"（`WarpTransit` 的到站），不是让调度器降档。
  这条留给真机手感验收时再定。

### 2.2 到站门 = 表演结束

- **原来的设计**（§2.2 现状表）：10 s 窗口同时充当逼近时钟；航点剩余归零立刻 `ARRIVED`。
- **新的设计**：不动 `WarpTransit` 的窗口语义（10 s 仍是"玩家可退出"的窗口），
  只把**喂给它的剩余时间**换成逼近时间线的读数：

  | 相位 | `arrivalGateSeconds` |
  | --- | --- |
  | `APPROACH` | `transitSecondsLeft + performanceSeconds` |
  | `PERFORMANCE` | `performanceSecondsLeft` |
  | `DONE` | `0.0` |
  | 没接管（`CRUISE`） | `剩余距离 ÷ 当前速度`（原口径） |

- **为什么改**：不换这一处，窗口会在表演段中间打开（`perfLeft ≤ 10` 一直成立），
  玩家看到"贴脸还没结束就能拉杆跳出"，而设计 §4.1 要求表演不可中断。
  换这一处之后表演段完全由调度器独占，且 `WarpTransit` 一行不用改 —— 既有 30 余条时间线单测不受影响。
- **影响**：`FlightSessionWarpTest` 的三条测试（越过、拉杆落虚空、天体未就绪）改成按状态推进。
- **没覆盖的**：`WarpTransit.countdownSeconds` 与逼近时钟仍然是**同一个字段**（`exitWindowSecondsLeft`）。
  设计 §4.5 要求拆成两个字段，本轮没拆 —— 现在靠"喂进去的时间"达到同样的时序，
  真要拆的时候再动 `WarpTransit`（会挂一片既有单测，需先补测试，见 §7.2 的 R5）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/design/approach-pacing-and-sky-follow.md`](../design/approach-pacing-and-sky-follow.md) | 状态从"本轮不写产品代码"改成"P2 核心已落地"；§4.3 补降档只限跃迁档；§4.5 补到站门的最小实现 |
| `docs/changes/README.md` | 加一行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `.\gradlew.bat :app:testDebugUnitTest` | **1 869 例 0 失败**（含新增 `逼近段与表演段各出现一次且时长落在设计区间`） | 模拟器已验证（JVM） |
| 新增会话层时序测试（400 ly、`JUMP_SYSTEM`、杆位 0.5） | 逼近段 **51.85 s**（设计 10–100）、表演段 **6.63 s**（设计 5–10）、随后窗口打开 | 模拟器已验证（JVM） |
| 降档修正的复现 | 修正前 500 s 未到站；修正后 1 500 帧内越过 | 模拟器已验证（JVM） |
| 模拟器 Stage 内的人眼验收（真机 / 截图） | 本轮**没跑**：档位与小节拍都在纯逻辑层，画面部分（光点 → 光斑 → 贴脸 → 白闪）仍是上一轮的固定 10 s 时间线 | 未验证 |

## 5. 未决问题

1. **视觉时间线还没接可变时长**：`WarpApproachRig` 调 `WarpApproachTimeline.visualAt` 时没传
   `durationSeconds`（默认 10 s），而调度器的表演段是 5–10 s 随机 ⇒ 表演段偏短时
   六段会被"提前走完"，表现为白闪比 `SKY_SWAP` 早。下一步：把
   `FlightSession.approachPerformanceSecondsLeft()` 与"本次表演总时长"一起传给 rig。
2. **P1（天球跟随）未开始**：`GalacticOdometry` 还不存在。离线观察者网格（Q1=B）也还没排在构建期任务里。
3 P0 spike 的三条（后台建纹理的 pop、30 m / 300 m / 6 km 可见性、6 档 mesh 建件）仍未做，
  它们决定 §5 的 `θ_model` 与点云档数。

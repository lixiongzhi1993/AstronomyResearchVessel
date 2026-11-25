# 修改报告：回舱 / 重启后恢复"已停靠"（`FlightSave` v3 + `docked`）

- 日期：2026-11-24
- 触发：审查 [`2026-11-24-landing-to-surface-blockers`](../review/2026-11-24-landing-to-surface-blockers.md) §S4
  与交接 [`handoff-2026-11-24`](../handover/handoff-2026-11-24.md)「未完成 1」——回舱后必须重新降落
- 影响面：**需求**（`P4-D6d-2` 的状态恢复部分）· **设计**（`FlightSave` 字段与恢复口径、
  `SurfaceApproach` 新增恢复入口）· **代码**（`flight` / `autopilot` / `tablet`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计 · 存档格式 | `FlightSave` 只有地址 / 全局位置 / 系内船位 / 姿态 / 星空基 / 锁定 | 加 `docked`（该船位是否为已停靠落点），版本 `v2 → v3`，v1 / v2 仍可读（缺项按 `false`） | 审查 S4 的两条路里选①（存档扩展） |
| 2 | 设计 · 恢复口径 | 读档只恢复船位 / 姿态 / 锁定，模式恒 `FLIGHT` | `docked=1` 时恢复为 `LANDING` + 接近阶段 `DOCKED` + 着陆锁存 | 同上 |
| 3 | 设计 · 状态机接口 | `SurfaceApproach` 只有 `begin` / `cancel` / `beginTakeoff` / `hoverAt` / `resetForDebugTeleport` | 新增 `restoreDocked()`：**只在 `IDLE` 受理**，把阶段摆回 `DOCKED`，不做任何位移 | 单一所有者：只有控制器能写阶段 |
| 4 | 设计 · 写盘时机 | 飞行存档只在「层级变化 / 每 3 s / `dispose`」写 | 出舱受理时**同步补写一次**（`reason=出舱`） | 刚落地就出舱会读到"下降途中"的旧存档 |
| 5 | 行为 · 恢复失败 | （无此路径） | 2 s 内解析不到脚下天体地形 ⇒ 退回 `FLIGHT` 并记一行 | 没有它，坏存档会把船永久钉在 5 m 且无法起飞 |
| 6 | 口径 · 未做 | `FlightSave` 里记「落点经纬 / 出舱阶段」 | **不记**：系内船位本身已经唯一确定落点（5 m 就在那个方向上），加经纬是同一份事实的第二份副本 | 见 §2.1 |

## 2. 每条变更的展开

### 2.1 存档只加一个 `docked`，不加经纬度（为什么）

原计划（审查 S4 的修法方向 1）写的是「加 `docked` / **落点经纬** / 出舱阶段」。实测代码后发现后两项是**冗余**：

- `FlightSave.systemPositionAu` 保存的就是停靠那一刻的船位，而停靠位 = 球心 + 该方向 ×（半径 + 接触面高 + 5 m）。
  所以「哪个方向」已经由位置本身唯一确定，再存一份经纬度就成了同一事实的第二份副本 ——
  两份一旦不同步（浮点、改公式、换半径口径），恢复出来的船就会站在**另一个方向**的 5 m 上。
- 「出舱阶段」是 `EgressPhase`（`EgressGate` 的状态机），它活在**地表 Stage 内部**；
  回舱时地表世界整体销毁，阶段本来就该从 `IDLE` 起。真正需要跨 Stage 活下来的只有"这条船停在哪儿"。

因此 v3 只加 `docked: Boolean`（编码 `docked=1|0`）。v1 / v2 存档缺这一项时按 `false` 读 ——
**旧版本本来就不记停靠**，这不是"猜默认值"，而是逐字复现旧行为（与 v1 缺 `upDirection` 的处理同理）。

### 2.2 为什么恢复要分两步（不是读档时直接推 `DOCKED`）

帧循环的顺序是**先推进接近流程、再评估脚下天体**（这样盘面 / 读数不过期，
见 `PortholeEditorHost.advanceSystemCruise` 里 `advanceSurfaceApproach` → `updateLandingAssessment` 的注释）。
而恢复的第一帧，目标天体的地形**还没有被评估喂进来**，此时若阶段已是 `DOCKED`：

```
advanceSurfaceApproach → center == null / field == null → cancelLanding("目标天体的地形不可用")
```

于是"恢复"会在同一帧被自己撤回。所以拆成两步：

| 步 | 时机 | 动作 |
| --- | --- | --- |
| 1 | `applyRestoredFlightScene`（读档，`docked=1`） | `surfaceMode = LANDING`、`landedLatched = true`、`restoreDockedPending = true` |
| 2 | 本帧 `updateLandingAssessment` 之后 | 目标天体齐了 ⇒ `surfaceApproach.restoreDocked()`、清标志、打 `LANDING: 停靠状态已恢复` |

第 1 步把地板切成 5 m 很关键：否则第一帧 `applyProximity` 会按飞行模式的 100 m 地板把船顶上去，
恢复还没开始就先把位置弄丢了。

### 2.3 为什么出舱时要同步补写一次存档

定时写盘是 3 s 一次（`FLIGHT_SAVE_INTERVAL_SECONDS`）。"刚落地就出舱"会读到**下降途中**那一份
（`docked=0`），回舱后船被顶到 100 m。出舱受理点（`requestEgressToSurface`）已经持有当前会话，
在那里补写一次是最便宜的修法，且与定时写盘走**同一个** `writeFlightSave`（不新增第二个写者）。

实测这一条比预期更稳：回舱重建后第一帧的「层级变化」写盘读到的已经是 `停靠=是`，
不存在"文件被写回 `docked=0`"的窗口。

### 2.4 超时降级（2 s）

存档里的位置若在新版本里解析不出地形（生成器配方变了 / 天体被删），停在 `LANDING` 会让船
被钉在 5 m、`landing takeoff` 之前什么也做不了。超时后退回 `FLIGHT`（100 m 地板）并记
`LANDING: 停靠恢复超时 → 退回飞行模式`。取 2 s：正常恢复只花 1 帧（模拟器实测 286 ms / 462 ms，
含评估刷新），2 s 给慢帧模拟器留足余量，又不至于让玩家盯着一个不动的画面。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`design/egress.md`](../design/egress.md) §9 | 模块表「回舱后飞行会话不保留（S4）」→ 已保留（`D6d-2` 落地） |
| [`design/surface-world.md`](../design/surface-world.md) §5 | `D6d-2` 状态标 ✅；"回舱后飞行会话会随 `closeStage()` 销毁"一段改成现行口径 |
| [`design/autopilot.md`](../design/autopilot.md) §3 | 补 `restoreDocked()` 的语义（恢复不是"跳过降落"，也不做位移） |
| [`review/2026-11-24-landing-to-surface-blockers.md`](../review/2026-11-24-landing-to-surface-blockers.md) | S4 加"已修（2026-11-24）"与实测回填；§5 / §6 的第 1 条未决问题结案 |
| [`requirements/index.md`](../requirements/index.md) | `P4-D6` 行的「未做」去掉"回舱后飞行会话保留（S4）" |
| [`changes/README.md`](README.md) | 索引加一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM `:app:testDebugUnitTest` | **3487 例 / 0 失败 / 1 skipped**（`FlightSaveCodecTest` 14、`SurfaceApproachTest` 23，新增 7 例） | `模拟器已验证`（JVM 部分） |
| 模拟器 · 出舱 → 回舱 | `board` 后 `landing status` = `模式=LANDING 阶段=DOCKED 地板=5.000m 锁存=true 下降中=true 离地=5.000m 天体=地球 杆位=0.500`（修前为 `模式=FLIGHT 阶段=IDLE 地板=100 m`） | `模拟器已验证` |
| 模拟器 · 恢复延迟 | `SAVE: 存档是停靠位 → …` 12:08:43.278 → `LANDING: 停靠状态已恢复 天体=地球 离地=5.000m 阶段=DOCKED` 12:08:43.564（**286 ms**）；冷启同链路 **462 ms** | `模拟器已验证` |
| 模拟器 · 回舱后**不再重新降落**即可再出舱 | 回舱后 `egress` 受理 → `EGRESS: 已交接` → 飞船整机 / 起落架展开冻结日志齐全 | `模拟器已验证` |
| 模拟器 · 恢复出来的停靠可起飞 | `landing takeoff` → `TAKEOFF` 71.5 → 91.5 → 98.6 → `模式=FLIGHT 阶段=IDLE 离地=100.000m` | `模拟器已验证` |
| 模拟器 · 进程重启 | `force-stop` + 冷启 → `SAVE: 找到存档 … 停靠=是` → `LANDING: 停靠状态已恢复` → `landing status` = `阶段=DOCKED 离地=5.000m` | `模拟器已验证` |
| 模拟器 · v2 存档迁移 | 旧存档（无 `docked` 键）冷启读回 `停靠=否`，其余字段逐项一致，行为与旧版相同 | `模拟器已验证` |
| 真机 | 未跑 | `未验证` |

复现命令（模拟器）：

```powershell
.\tools\debug\send-command.ps1 "landing start"        # 等到 阶段=DOCKED
.\tools\debug\send-command.ps1 "egress"               # 出舱
.\tools\debug\send-command.ps1 "surface world"        # 确认地表世界在画
.\tools\debug\send-command.ps1 "board"                # 回舱
.\tools\debug\send-command.ps1 "landing status"       # 期望 模式=LANDING 阶段=DOCKED 离地=5.000m
```

## 5. 未决问题

1. **回舱后 `egress` 有一段不可用窗口**：`requestEgressToSurface` 要求 `lastSurfaceHandover` 非空，
   也就是窗口里的 T3 地形已经接管。实测回舱后立刻发 `egress` 被拒
   （`需要先在 T3 贴地带`），等窗口地形上屏后才受理。这属于交接记录里
   「加载就绪 6.94–8.46 s 超 3 s 预算、且没有超时分支」那一项 —— 本轮**没有**动它，
   下一轮要么给遮罩加超时，要么把"能不能出舱"的判定从"T3 已接管"放宽到"交接单可重建"。
2. **回舱重建的观感没有画面判据**：模拟器空间层截图在这台机器上不可靠（KB C20 / C62），
   本轮只验了状态读数与日志，没有验"回舱一瞬间窗外有没有黑帧 / 跳变"。
3. **`landing takeoff` 途中 `锁存=true`**：实测起飞剖面里 `锁存` 一直是 `true` 直到到位。
   这不是本轮引入的（`takeoffRequested` / `LandingHold` 的既有行为），但与"起飞就是解锁"
   的设计口径不一致，登记为待查项，不在本轮改（会动飞控判据）。
4. **`FlightSave` 仍不含"起落架状态"**：舱内不画整机外形，所以不影响回舱；
   但将来若在舱内也要看到"起落架已放下"，需要另加一位或改成由 `docked` 推导（建议后者）。

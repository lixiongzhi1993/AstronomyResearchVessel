# BUG-0412：重启后航线首站被旧锁定目标顶掉（航线草稿不再保留）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-18 |
| 最后更新 | 2026-12-18 |
| 状态 | 已修复（JVM 回归锁已补，待模拟器复测） |
| 复现次数 | 1（2026-12-18 模拟器 `emulator-5554`，release v0.8.3 候选工作树） |
| 影响模块 | `tablet`（航线草稿 / 飞行存档恢复）· `flight`（锁定） |
| 回归锁 | `FlightRouteTest.restoredLockPrefersRouteDraftFirstStopOverStaleFlightSave`（JVM） |
| 相关文档 | [`docs/design/autopilot.md`](../design/autopilot.md) §“主动换锁时先退出自动驾驶，只改首站”；`PortholeEditorHost.kt` 中“只有主动改锁才替换首站。自动换段、读档和跃迁中途的父级目标不能改写计划”的约定 |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「基于当前打包，继续做模拟器全功能测试+性能监测」→ 回归判据 `N1`（重启后航线草稿应保留「火星」）

| 关键词 | 说明 |
| --- | --- |
| `route draft`、`ROUTE-DRAFT`、`ROUTE-SAVE: 读到航线` | 航线草稿读回与落盘 |
| `SAVE: 星表就绪，补锁`、`pendingLockRestoreId`、`retryPendingLockRestore` | 重启后延迟补锁 |
| `routeWithAim`、`publishRouteDraft` | 改锁时改写首站的路径 |
| `占位`、`测试重置`、`DEBUG_FORCE_FIRST_LAUNCH` | 为什么前一轮没暴露 |

**可观察的行为**：

- `clean` 批次 `N0..N1`：`route clear` → `route add 火星` → `route draft` 读回 `1.火星(FLYBY)`；随后 `am force-stop` 后以 `OPEN_STAGE` 冷启。
- 冷启后 `ROUTE-SAVE: 读到航线 1 个航点`（说明草稿本身写盘成功）；
- 但约 2 s 后星表就绪，日志出现：
  - `SAVE: 星表就绪，补锁 chart:group/5064336 星系群 PGC 5064336 → 成功`
  - 紧接着 `WARP-TARGET: 锁定 星系群 PGC 5064336`
- 再读 `route draft` 已是 `1.星系群 PGC 5064336(FLYBY)`，玩家加的「火星」被挤掉。

**不成立的行为**：

- 不是 `RoutePlanStore` 没写盘：日志有明确的 `ROUTE-SAVE: 读到航线 1 个航点`。
- 不是「新版本不支持航线持久化」：同批次 `N0` 中 `route draft` 能读回火星，且 `W2` 结束时 `route draft` 为空符合设计。
- 不是星表搜索失败：补锁日志明确 `成功`。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 `emulator-5554`（`pico_spaceos_emulator_x86_64`，Android 16 / API 36），perf 诊断包 |
| 前置 | 已有旧 `FlightSave`（锁定了某个星表目标，本机为 `chart:group/5064336`），且未开启 `DEBUG_FORCE_FIRST_LAUNCH`（正常产品存档路径） |
| 步骤 | 1. `route clear` → `route add 火星`（或任意新目标），使草稿首站为火星。<br>2. 在 `FlightSave` 的定时写盘间隔内（或锁定变更尚未落盘时）`am force-stop` 并重启。<br>3. 等星表就绪后读 `route draft`。 |
| 触发概率 | 必现（只要磁盘上的旧锁定目标 ≠ 新加航线首站，且旧锁定解析到星表目标） |

## 3. 根因

**一句话**：重启后，定时写盘的飞行存档仍记着旧的锁定目标；读档补锁把这个旧锁定装回会话后，显示路线按「锁定目标 = 首站」用旧锁定顶掉了同步写盘的航线草稿首站（若此时启动航线，还会把替换后的首站写回 `route_plan`）。

- 根因 A（两份存档不一致：草稿同步写、飞行存档定时写）：
  - `route add 火星` 通过 `publishRouteDraft` 立刻同步写 `RoutePlanStore`，内存里把会话锁定改成火星；但 `FlightSave` 只在层级变化 / 每 60 s 定时窗口 / 暂停 / 出舱写盘，锁定变更不触发即时写盘。
  - `N0` 时磁盘上的 `FlightSave` 仍是 27 s 前写的 `chart:group/5064336`；重启后 `resolveRestoredFlightScene` 读到的锁定与 `RoutePlanStore` 的草稿「火星」互相矛盾。
- 根因 B（读档锁定直接覆盖草稿首站的显示与启动）：
  - `restoreLockedTarget` / `retryPendingLockRestore` 直接按存档 `lockedTargetId` 调用 `session.lockTarget(target)`（没有走玩家的 `applyPlayerLock`，因此**没有**改动磁盘里的 `route_plan`）。
  - 但显示与启动入口共用的 `displayedRoute` 是 `routeWithAim(routeDraft, flight?.navigationTarget(), null)`：锁定不是草稿首站时，它用锁定目标替换首站并丢掉其余站点（`PortholeEditorHost.kt:2762-2766`、`FlightRoute.kt` 的 `routeWithAim`）。于是补锁后 `route draft` 读回、平板列表和 `route start` 看到的都是旧锁定「星系群 PGC 5064336」；一旦开始航线，`startRouteLine(..., temporary=false)` 会把替换后的计划写回 `route_plan`，草稿真的被改掉。
  - 设计依据：[`docs/design/autopilot.md`](../design/autopilot.md) §1.2「航线由当前目标和零个或多个后续目标组成」「主动换锁时……只改首站」——读档恢复不是主动换锁，不应让过期锁定改写玩家计划；设计此前没有写两份存档冲突时谁优先，本轮已在 §1.2 补写「草稿首站 > 飞行存档锁定」。

**为什么以前没发现**：上一轮（`docs/testing/emulator-1217`）测试时开启了 `DEBUG_FORCE_FIRST_LAUNCH`，每次启动进舱前清掉 `FlightSaveStore`，因此读档路径不会恢复旧锁定；本轮沿用正常产品路径（未开测试重置），`N1` 才暴露。

## 4. 修复（2026-12-18）

| # | 改什么 | 关键路径 |
| --- | --- | --- |
| 1 | 重启恢复锁定改为按纯函数 `restoredLockSource(draft, savedLockedTargetId)` 决定来源：草稿非空按草稿首站恢复（星表未就绪时挂 `pendingLockRestoreStop` 等就绪后补锁，不退回旧锁）；草稿为空才按存档锁定恢复 | `FlightRoute.kt` `RestoredLockSource` / `restoredLockSource`；`PortholeEditorHost.kt` `restoreLockedTarget` / `retryPendingLockRestore` / `lockRestoredTarget` |
| 2 | 锁定（或航线首站）变化时 `FlightSave` 当场补写一次（`reason=锁定变化`），不等 60 s 定时窗口 | `PortholeEditorHost.kt` `persistFlightIfDue` |
| 3 | 补回归锁 | `FlightRouteTest.restoredLockPrefersRouteDraftFirstStopOverStaleFlightSave` |

**不变式**：

> 重启恢复锁定（含星表未就绪后的延迟补锁）以航线草稿首站为准，不得让飞行存档里的旧锁定顶掉玩家保存的航线首站；只有玩家主动换锁才允许按设计更新首站。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器 `clean` 批次 `N0..N1` 日志回读 | 已复现：补锁后首站由 `火星` 变为 `星系群 PGC 5064336` | `模拟器已验证` |
| 修复后模拟器复测（2026-12-18，`emulator-5554`，perf 包） | 通过：`route clear` → `route add (虚拟)未知岩石行星-IV-J054521-385740-30M1X-b` 后立即 `am force-stop` 冷启；日志 `SAVE: 恢复锁定 草稿首站 (虚拟)未知岩石行星-IV-J054521-385740-30M1X-b → 成功`，重启即刻与等待 12 s 后 `route draft` 均保持 `1.(虚拟)未知岩石行星-IV-J054521-385740-30M1X-b(FLYBY)`；未再被存档旧锁定 `chart:group/1014` 顶掉 | `模拟器已验证` |

**未验证的部分**：

- 未验证其他旧锁定目标（行星系 / 星系 / 系内天体）是否同样触发；从代码路径看同一入口，应同形态。
- 本次复测覆盖草稿首站已解析的路径；星表未就绪时 `pendingLockRestoreStop` 延迟补锁分支由代码审查与原有补锁超时机制保证，未单独构造慢星表场景。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "*Route*"
```

人工 / 日志判据（无法 JVM 化时）：

- 复现步骤同 §2；重启后 `route draft` 首站必须仍为 `火星`，且不得出现因 `SAVE: 星表就绪，补锁 …` 触发 `ROUTE-DRAFT` 首站变化；`WARP-TARGET: 锁定` 与首站不一致时，以草稿为准。

## 7. 踩坑教训

- 上一轮开启「首次启动清飞行存档」提高可重复性，却顺手抹掉了「航线草稿持久化 × 飞行存档恢复锁定」的交互面；发布候选的回归应至少保留一轮**不开启测试重置**的正常存档路径。
- 注释里写了「读档不能改写计划」，但调用链没有把来源分开，说明约定只停留在注释层面时一定会被共享入口绕过去。

如果只能留一句：**「只改首站」是来源约束，不是目标约束——共享入口必须显式区分玩家主动改锁与读档恢复。**

## 8. 复现历史

| 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- |
| 2026-12-18 | 模拟器 `emulator-5554`，perf 诊断包 | `route clear` → `route add 火星` → 立即重启；磁盘旧锁定 `chart:group/5064336` | 上一轮开启 `DEBUG_FORCE_FIRST_LAUNCH` 清空飞行存档，读档补锁不会发生 | 首次在正常存档路径下复现；同时暴露锁定变更未即时写盘 |

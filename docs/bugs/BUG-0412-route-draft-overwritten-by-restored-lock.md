# BUG-0412：重启后航线首站被旧锁定目标顶掉（航线草稿不再保留）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-18 |
| 最后更新 | 2026-12-18 |
| 状态 | 未修复 |
| 复现次数 | 1（2026-12-18 模拟器 `emulator-5554`，release v0.8.3 候选工作树） |
| 影响模块 | `tablet`（航线草稿 / 飞行存档恢复）· `flight`（锁定） |
| 回归锁 | 待补（建议纯函数用例：读档补锁不得改写航线草稿首站） |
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

**一句话**：重启后的「补锁」走了与玩家主动改锁相同的 `onWarpTargetChanged` 入口；该入口把首站改写成当前锁定目标，而设计只允许**主动换锁**改写首站。再加上锁定变更未立即落盘，磁盘里仍是旧锁，于是旧锁在重启后覆盖了新航线首站。

- 根因 A（读档恢复误入主动改锁路径）：
  - `tablet/PortholeEditorHost.kt` `restoreLockedTarget` / `retryPendingLockRestore` 调用 `session.lockTarget(target)`，由 `onWarpTargetChanged` 统一处理。
  - `onWarpTargetChanged` 的代码注释写明「只有主动改锁才替换首站。自动换段、读档和跃迁中途的父级目标不能改写计划」，但实现里没有区分调用来源，任何 `accepted` 的锁定都会执行 `routeWithAim(saved, target, null)` 并 `routeBook.save(next)`（`PortholeEditorHost.kt:17046-17054` 附近）。
  - 设计依据：[`docs/design/autopilot.md`](../design/autopilot.md) 行 118「主动换锁时先退出自动驾驶，只改首站」。读档恢复不是主动换锁，按设计不应改写计划。
- 根因 B（触发条件：旧锁定仍在磁盘）：
  - `FlightSave` 只在层级变化或定时窗口写盘；锁定变更本身不触发即时写盘，因此在写盘窗口内重启会恢复旧锁定。
  - 两者共同成立才会出现本次 `N1` 的可见结果；A 单独存在时只要旧锁 ≠ 航线首站即可能复现，B 单独存在时只表现为「重启后锁定不是刚锁的那个」。

**为什么以前没发现**：上一轮（`docs/testing/emulator-1217`）测试时开启了 `DEBUG_FORCE_FIRST_LAUNCH`，每次启动进舱前清掉 `FlightSaveStore`，因此读档路径不会恢复旧锁定；本轮沿用正常产品路径（未开测试重置），`N1` 才暴露。

## 4. 修复

未修复（待决定是否在 v0.8.3 发布前修）。建议修复方向：

| # | 改什么 | 关键路径 |
| --- | --- | --- |
| 1 | 区分「读档补锁 / 自动锁定」与「玩家主动换锁」；恢复锁定不得改写航线草稿首站（必要时用显式参数标明来源，不用全局状态） | `PortholeEditorHost.kt` `restoreLockedTarget` / `retryPendingLockRestore` / `onWarpTargetChanged` |
| 2 | 锁定变更时尽快落盘 `FlightSave`（或与层级变化同口径），避免重启恢复旧锁 | `persistFlightIfDue` / `writeFlightSave` |
| 3 | 补回归锁：读档补锁后 `route draft` 首站必须与读盘前一致 | 纯函数 / 场景测试 |

**不变式**：

> 读档恢复锁定（含星表未就绪后的延迟补锁）永远不得改写玩家保存的航线草稿；只有玩家主动换锁才允许按设计更新首站。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器 `clean` 批次 `N0..N1` 日志回读 | 已复现：补锁后首站由 `火星` 变为 `星系群 PGC 5064336` | `模拟器已验证` |
| 修复后回归 | 未做 | `未验证` |

**未验证的部分**：

- 未验证其他旧锁定目标（行星系 / 星系 / 系内天体）是否同样触发；从代码路径看同一入口，应同形态。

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

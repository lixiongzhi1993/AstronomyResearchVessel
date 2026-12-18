# 修改报告：重启恢复锁定以航线草稿首站为准 + 锁定变化当场写飞行存档

- 日期：2026-12-18
- 触发：模拟器全功能回归（`docs/testing/emulator-1218`，`N0..N1`）发现 `BUG-0412`
- 影响面：设计 · 代码（`tablet`、`flight` 存档恢复路径）· 测试

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计补齐 | 重启恢复只写了“从存档恢复锁定”，未规定航线草稿首站与飞行存档锁定冲突时谁优先 | **航线草稿首站 > 飞行存档锁定**：草稿非空时按草稿首站恢复锁定（首站解析不到则等就绪后补锁，不退回旧锁）；草稿为空才按存档锁定恢复 | `docs/design/autopilot.md` §1.2；[BUG-0412](../bugs/BUG-0412-route-draft-overwritten-by-restored-lock.md) |
| 2 | 写盘时机 | 飞行存档只在层级变化 / 定时窗口（60 s）/ 暂停 / 出舱写盘；锁定变更不立即落盘 | 锁定或航线首站变化时，飞行存档当场补写一次（`reason=锁定变化`） | 同上；与「层级变化当场写」同口径 |
| 3 | 代码 · 恢复 | `restoreLockedTarget` / `retryPendingLockRestore` 直接按存档 `lockedTargetId` 恢复 | 由 `restoredLockSource` 决定来源：草稿首站优先；草稿首站未就绪时挂 `pendingLockRestoreStop` 等补锁 | `FlightRoute.kt` / `PortholeEditorHost.kt` |

## 2. 每条变更的展开

### 2.1 重启恢复优先级

- **原来的设计**：`docs/design/autopilot.md` §1.2 只写了“主动换锁时先退出自动驾驶，只改首站”，以及草稿同步提交 `route_plan`；飞行存档（`FlightSave`）恢复锁定只有“存档记了 `lockedTargetId` 就该恢复”的实现注释，没有规定两份存档不一致时以谁为准。
- **新的设计**：草稿随编辑同步写盘，飞行存档里的锁定按 60 s 定时写盘，因此磁盘上的旧锁定可能过期。重启恢复时：
  1. 航线草稿非空 → 以草稿首站作为恢复锁定的目标；若首站是星表目标且星表未就绪，等待星表就绪后补锁，不退回存档旧锁；
  2. 航线草稿为空 → 按飞行存档的 `lockedTargetId` 恢复；
  3. 主动换锁、添加 / 删除 / 清空航点等使锁定变化时，飞行存档当场写盘一次。
- **为什么改**：模拟器 `N0..N1` 中 `route clear` → `route add 火星` 后立即冷启，磁盘飞行存档仍记着旧的 `chart:group/5064336`。冷启后补锁把会话锁定改成该星系团，`displayedRoute` 用锁定顶掉了草稿首站「火星」，界面上整条草稿首站被静默替换（若开始航线还会把替换后的首站写回 `route_plan`）。
- **影响**：`PortholeEditorHost.kt` 的 `restoreLockedTarget` / `retryPendingLockRestore` / `persistFlightIfDue` / 挂起补锁待办；新增纯函数 `restoredLockSource` 与 `RestoredLockSource`（`FlightRoute.kt`）；`FlightRouteTest` 新增 1 例。
- **没覆盖的**：空草稿时锁定变化本身也已即时落盘；不改变正常定时写盘间隔 60 s，也不改 `FlightSave` 版本与格式。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/design/autopilot.md`](../design/autopilot.md) | §1.2 新增“重启恢复的优先级是航线草稿首站 > 飞行存档锁定……”一条 |
| [`docs/bugs/BUG-0412-route-draft-overwritten-by-restored-lock.md`](../bugs/BUG-0412-route-draft-overwritten-by-restored-lock.md) | 修正根因（恢复锁定与 `displayedRoute` 合并、定时写盘过期）、补修复与回归锁 |
| `docs/bugs/README.md` | 更新 BUG-0412 状态 / 回归锁 |
| `docs/changes/README.md` | 加本报告索引行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest --tests "*FlightRouteTest*"` | 新增 `restoredLockPrefersRouteDraftFirstStopOverStaleFlightSave` 通过 | JVM 已验证 |
| 模拟器 `N0..N1` 复测 | 见 BUG-0412「验证」表：重启后 `route draft` 保持草稿首站，日志显示以「草稿首站」恢复锁定 | `模拟器已验证` |

## 5. 未决问题

无。空草稿时“锁定立即落盘”已覆盖旧的「锁定最多晚 60 s 持久化」窗口；如果将来恢复多站草稿且首站是跨系星图目标，仍复用原有 30 s 星表等待超时与日志，不另设新机制。

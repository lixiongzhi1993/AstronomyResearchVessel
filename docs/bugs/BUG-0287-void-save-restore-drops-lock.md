# BUG-0287：团外深空重启后位置回来了，锁定没了

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-06 |
| 最后更新 | 2026-12-06 |
| 状态 | 已修复 · 待模拟器人眼 |
| 复现次数 | 1 |
| 影响模块 | `tablet`（组合根存档还原）、`flight`（读只读） |
| 回归锁 | 日志判据 `SAVE: 恢复锁定 … → 成功`（两条还原分支都要有）；JVM 锁难表达（还原分支住在组合根，需要整个会话 + 星表） |
| 相关文档 | [BUG-0198](BUG-0198-out-of-galaxy-deep-space-no-chart-coordinate.md)（同一条还原链的另一半）、[BUG-0286](BUG-0286-upper-level-only-save-restores-to-default.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：全功能测试 J3 复现时观察到（日志取证，非用户口述）。

| 关键词 | 说明 |
| --- | --- |
| `锁定=-` | 团外深空还原日志里的锁定字段为空 |
| `恢复锁定` 一行都没有 | 行星系还原会打这一行，团外深空还原不打 |
| `target angle` 提示「当前没有锁定的目标」 | 重启后锁定真的没了，不是读数没刷新 |
| `lockedTargetId` | 存档字段（`FlightSave.lockedTargetId`），写盘时是有的 |

**可观察的行为**：

- 越界到团外深空 → 锁定 `galaxy:Milky Way` → 写盘行 `锁定=galaxy:Milky Way`；
- `force-stop` + `OPEN_STAGE` 冷启 → `SAVE: 已还原团外深空 … 距离银心=58804.4 ly`，
  但同一行末尾是 `锁定=-`，之后 `target angle` 回「当前没有锁定的目标」。

**不成立的行为**（用来排除误解）：

- 不是存档没写：写盘行明确有 `锁定=galaxy:Milky Way`；
- 不是目标表没有：同一进程里 `target lock galaxy:Milky Way` 与 `target angle` 都成功；
- 不是"深空里锁定本来就该清"：位置都还原了，玩家唯一的参照就是它。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | PICO Emulator `emulator-5554`、debug 包、`OPEN_STAGE=true` |
| 前置 | 在银河系内（`galaxyId = galaxy:Milky Way`）；锁定一个跨星系目标 |
| 步骤 | 1. `galaxy boundary cross`（或真的飞出盘）2. `target lock galaxy:Milky Way` 3. 等一次 `FLIGHT-SAVE: 已写盘（定时）` 确认 `锁定=…` 4. `am force-stop` + `am start … OPEN_STAGE true` 5. 看 `SAVE:` 系列日志 |
| 触发概率 | 必现（只要存档里有锁定且层级是团外深空） |

## 3. 根因

**一句话**：锁定恢复的代码只写在"行星系存档"那条还原分支里，团外深空分支根本没调用它。

- 根因（路径：`tablet/PortholeEditorHost.kt:applyRestoredVoidScene`）：
  该函数只做四件事 —— 拆太阳系、`restoreIntergalacticAnchor`、摆姿态、`applySkyProfileOf`。
  存档里的 `lockedTargetId` 从头到尾没被读过。
- 对照（路径：`applyRestoredFlightScene`）：同一条链的另一支里有完整的"解析 id → 登记星表群 →
  `session.lockTarget` → 失败则挂 `pendingLockRestoreId` 等星表"。

**为什么以前没发现**：团外深空的还原能力是 2026-12-05（BUG-0198 方案 B1）才有的，
当时的验收只看"位置 + 窗外虚空档"，从来没有把「锁定」列进判据；行星系那条分支早就覆盖了，
于是"锁定能还原"这个印象是**从另一条分支借来的**。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 把锁定恢复抽成 `restoreLockedTarget(session, lockedId)`，两条还原分支共用 | `tablet/PortholeEditorHost.kt` |
| 2 | `applyRestoredVoidScene` 在摆姿态之后调用它 | 同上 |
| 3 | 还原日志补上 `锁定=` 字段（判据可见，不必再去 `target angle` 追问） | 同上 |

**不变式**：

> 存档里 `lockedTargetId != null` ⇒ 两条还原分支（行星系 / 团外深空）都必须尝试恢复锁定，
> 解析不到时挂 `pendingLockRestoreId`，不许静默丢弃。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器：团外深空 + 锁定 → 冷启 | `SAVE: 恢复锁定 galaxy:Milky Way Milky Way → 成功` + `SAVE: 已还原团外深空 … 锁定=galaxy:Milky Way`；`target angle` 回到 `夹角=109.92° 距离=59 千 ly`（与重启前逐位一致） | `模拟器已验证` |
| 模拟器：行星系分支回归 | 同一份 `restoreLockedTarget` 走原路径，日志与改动前一致 | `模拟器已验证`（日志） |
| 真机 | — | `未验证` |

**未验证的部分**：

- 星表未就绪时挂 `pendingLockRestoreId` 的补锁分支（需要人为拖慢星表解析才测得到）；
- 真机。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

人工 / 日志判据（无法 JVM 化）：

- 团外深空存档冷启：`SAVE: 已还原团外深空 … 锁定=<id>`，且紧跟一行 `SAVE: 恢复锁定 <id> … → 成功`；
- 行星系存档冷启：仍能看到 `SAVE: 恢复锁定 …`（回归）；
- 存档里本来没有锁定（`锁定=-`）：不许出现 `恢复锁定` 行。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **同一份数据有两条还原路径时，"能还原"必须按路径分别验证**。一条路径做对了，
   另一条的缺口会被"我见过它工作"掩盖 —— 判据要看具体日志行，不看整体印象。
2. 还原日志要把**关键字段**打出来（这轮补了 `锁定=`）。日志里没有的字段，等于没有判据，
   用户报"我的锁定没了"时只能靠 `target angle` 事后追问。

**如果只能留一句**：新增一条还原分支时，把另一条分支的每个字段拿来对一遍，缺一个就是缺陷。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-06 | 模拟器 | 团外深空存档（含锁定）冷启 | —（首次） | — |

## 9. 未决 / 边界

- 补锁待办（`pendingLockRestoreId`）的时限与放弃条件住在 `retryPendingLockRestore`，
  本轮没有改它，也没有测到"星表永远不就绪"的降级路径。
- 团内虚空（有 `clusterId`、没有 `systemId`）的存档仍退默认开局，见 [BUG-0286](BUG-0286-upper-level-only-save-restores-to-default.md)。

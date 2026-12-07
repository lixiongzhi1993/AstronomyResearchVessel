# BUG-0243：望远镜准星"什么都没指着"却锁到了几十度外的天体

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-02 |
| 最后更新 | 2026-12-02 |
| 状态 | 已修复 |
| 复现次数 | 1（自查发现，未出货） |
| 影响模块 | `telescope`（S6 锁定）· `warp`（瞄准锥） |
| 回归锁 | `TelescopeLockTest`「锥外不越级」+ `runtime` 侧 `telescope field 2` + `telescope lock` 日志判据 |
| 相关文档 | [修改报告 §2.3](../changes/2026-12-02-telescope-lock-and-crosshair.md)、施工图 §5.8 |

## 1. 现象（关键词优先）

| 关键词 | 说明 |
| --- | --- |
| `准星下没有目标` / `锁到了别的东西` / `59.05°` / `天鹅座X-1` / `acquireWithin` / `ACQUIRE_CONE_HALF_ANGLE_DEGREES` / `兜底` | 检索用 |

**可观察的行为**：

- 视场 3°（准星锥应 ≈1.5°）时，准星对着天区里的空白处，执行 `telescope lock`，
  日志报 **`已锁定 天鹅座X-1（…）角距 59.05°`** —— 目标在视场外 39 个视场宽的位置。

**不成立的行为**（排除误解）：

- 不是"投影算错"：同一 `θ` 下 `telescope aim body 0` 锁太阳时角距是 **0.02°**，方向换算是对的。
- 不是"星表里确实有东西"：59.05° 已经远超 8° 上限，与"准星锥"的定义矛盾。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`emulator-5554`），JVM 也可表达 |
| 前置 | 望远镜已接线；`telescope field 2`（3° 档）；准星对准无天体的天区 |
| 步骤 | 1. `telescope field 2` 2. `telescope aim <空天区方位> 0` 3. `telescope lock` |
| 触发概率 | 必现（只要结构目标表里存在任意目标） |

## 3. 根因

**一句话**：望远镜的结构检索直接复用了 `WarpTargeting.acquire`，而它**天然带一级 60° 兜底**。

- 根因 A（`warp/WarpTargeting.kt:acquire`）：`acquire` 的设计前提是"驾驶时总要给个目标"，
  所以锥内没有目标时会放宽到 `FALLBACK_CONE = 60°` 再选一次。它对驾驶是对的，
  对"准星指着哪里"是错的 —— 准星是**几何位置**，不是"想要个目标"。
- 为什么以前没发现：望远镜此前没有锁定功能；`acquire` 的 60° 兜底在驾驶场景里从未被当成缺陷，
  没有测试去问"锥外该不该返回 null"。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增 `WarpTargeting.acquireWithin(heading, location, maxAngleDegrees)`：**只在给定锥内选**，不兜底 | `warp/WarpTargeting.kt` |
| 2 | 新增 `FlightSession.acquireStructuralTarget(heading, coneHalfAngle)`：只读转发 `acquireWithin` | `flight/FlightSession.kt` |
| 3 | 望远镜结构检索改走 `TelescopeStructuralFinder` → 上面那个方法 | `telescope/TelescopeLock.kt` |

**不变式**：

> 望远镜锁到的目标，其与准星轴的角距**必须 ≤ `crosshairConeDegrees(F)`**；
> 锥内无目标时返回 `null`（日志"准星下没有目标"），**绝不返回锥外目标**。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `TelescopeLockTest`「锥外不越级」 | finder 收到 8° 锥、锥外候选不被选中 | 已通过（JVM） |
| 模拟器 `telescope field 2` + `telescope lock` | 由"锁到 59.05° 外"变为"准星下没有目标" | 模拟器已验证 |
| 模拟器 `telescope aim body 0` + `telescope lock` | 太阳，角距 0.02°，`viaSystemBody` | 模拟器已验证 |

**未验证的部分**：

- 真机上"准星抖动是否让 0.02° 下限太少/太多"（需要真机手部追踪）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.telescope.TelescopeLockTest"
```

人工 / 日志判据：

- `telescope field 2` + 空天区 + `telescope lock` ⇒ 日志必须出现"准星下没有目标"，不得出现任何 `角距 > 8°` 的锁定。
- `telescope aim body 0` + `telescope lock` ⇒ 日志的 `角距` 必须 ≤ 8°，且 `id=` 与 `telescope status` 的天体表一致。

## 7. 踩坑教训

1. **"能返回一个目标"的 API 不能直接当作"指哪打哪"用**。驾驶要"兜底给个目标"，望远镜要"指哪算哪"，
   两者对"没找到"的处理是相反的，共用同一个函数就会把后者的语义污染掉。
2. 判据要写成**上界**（"角距 ≤ 锥"），不是"锁上了"。只断言"非 null"的话，59° 和 0.02° 都能通过。

**如果只能留一句**：给"锁定"写断言要写下界 —— 锁到多远算失败，不是锁没锁上。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-02 | 模拟器 | `field 2` + 空天区 + `lock` | —（首次；此前无锁定功能） | — |

## 9. 未决 / 边界

- 准星锥下限 0.02° 是"真实仪器手抖"的估计值，真机未量。
- 准星锥与"空放大档"是否联动未定（当前按 `F/2` 一律收窄），见修改报告 §5-2。

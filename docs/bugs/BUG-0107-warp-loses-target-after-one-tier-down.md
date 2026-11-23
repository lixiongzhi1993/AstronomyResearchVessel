# BUG-0107：有目标跃迁只降一档就丢目标（离恒星际跃迁还差好几档）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-16 |
| 最后更新 | 2026-11-16 |
| 状态 | 已修复 · 待模拟器人眼 |
| 复现次数 | 1 |
| 影响模块 | `warp`（下潜判定 / 目标表） · `flight`（会话目标表接线） · `starmap`（id → PGC） · `tablet`（锁定入口补表） |
| 回归锁 | `WarpTargetingTest.补进来的成员能被上级查到` · `WarpTargetingTest.重复补同一个目标不会产生两份` · `StarMapTargetsTest.三种层级的 id 都能反查 PGC` · `FlightSessionWarpTest.抽样外的群按需补表后能逐级下潜到行星系` · `FlightSessionWarpTest.孤立星系没有登记成员时按终点落在星系上 不会丢目标` |
| 相关文档 | [`changes/2026-11-16-warp-descent-ladder-and-on-demand-expansion.md`](../changes/2026-11-16-warp-descent-ladder-and-on-demand-expansion.md) · [`design/throttle-tiers-and-warp.md`](../design/throttle-tiers-and-warp.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「梳理当前有目标跃迁流程。当前出现bug，仅降低1档跃迁就丢失了目标，
> 而此时距离恒星际跃迁还差6档跃迁。」

| 关键词 | 说明 |
| --- | --- |
| `只降一档就丢目标` / `丢目标` / `目标没了` | 用户原话 |
| `还差 6 档` / `没有继续降档` / `一档之后就没了` | 现象的量级描述（档位阶梯断了） |
| `DEAD_END` / `clearsTarget` / `planDescent` / `childrenOf` / `CLUSTER_BUDGET` / `WARP-ARRIVE` / `解除锁定` | 代码 / 日志检索词 |
| `抽样外` / `采样外的群` / `38 053` / `800` | 触发条件的关键词（星图只预采样 800 个群） |

**可观察的行为**（按发生顺序）：

1. 星图上锁一个远处的星系群（**不是**预采样展开的那 800 个之一），推杆进跃迁档；
2. 飞到那个群、档位降 **1 档**，然后 `WARP-ARRIVE` / `解除锁定` 出现；
3. 回到超巡，**锁定没了**，也没有落到任何行星系上；
4. 此时档位离恒星际跃迁（`JUMP_STELLAR`）还有好几档 —— 也就是说"下潜阶梯"根本没走完。

**不成立的行为**（用来排除误解）：

- 不是"没锁上"：锁定时 HUD 与落点预告都在报那个群。
- 不是"飞过头了"：杆位在 1.0（不在降档区），速度也没超过本档上限。
- 不是"那个群本来就没有成员"：星表里它有中心星系与行星系，只是**没进跃迁目标表**。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 / JVM 均可（纯逻辑缺陷，与渲染无关）；`installDebug` 后的星图目标 |
| 前置 | 星表已加载（`starMapHost.catalog` 非空），目标属于抽样外的那 37 253 个群 |
| 步骤 | 1. 星图放大到某个**抽样外**的群并锁定；2. 推杆到任何跃迁档；3. 等它飞到那个群 |
| 触发概率 | 必现（只要锁的目标那座群不在 `ChartUniverse.sampleGroups` 里） |

## 3. 根因

### 3.1 根因 A（主要）：目标表里没有成员 ⇒ 下潜判定走了 `DEAD_END` 并清目标

路径：`warp/WarpDescent.planDescent` + `warp/WarpTargeting.childrenOf`

星表有 38 053 个星系群，跃迁目标表只按距离分层抽样展开 800 个
（`universe/ChartUniverse.CLUSTER_BUDGET`）。锁一个抽样外的群时：

- `childrenOf(群的 id)` 返回空表（不是"它没有成员"，而是"成员没进表"）；
- `planDescent` 拿到空子表，旧实现落到 `DescentOutcome.DEAD_END`，并置
  `clearsTarget = true`（"航点没有可用下一级 = 错过"）；
- `FlightSession` 收到 `clearsTarget` ⇒ `解除锁定`。

于是**触界降的那一档就是玩家看到的最后一档**：一条本该有 3 级（团 → 星系 → 行星系）
的阶梯在小数点后面断掉。`DEAD_END` 的本意是"这个结构不值得下潜"（星体 / 已是最低跃迁档），
被借用成"查不到下级"，语义错位。

### 3.2 根因 B（次要）：目标 id 没有反查 PGC 的入口，补表无从下手

即使判定侧想"现场把成员查出来"，当时也没有"目标 id → 星系群 PGC"的纯函数：
`StarMapTargets` 只有正向的 `clusterIdOf` / `galaxyIdOf` / `systemIdOf`，反向解析散落在
`positionOfLocation` 的内部字符串切分里。没有反向入口，"锁定时按需补表"就写不出来。

### 3.3 不成立的猜测

- **不是 `WarpTargeting` 的层级规则错**：`childrenOf` 按 `parentId` 精确匹配，
  手工构造的三层目标下潜一切正常（`WarpTargetingTest.下级的顺序与目标表一致` 一直绿）。
- **不是 `CLUSTER_BUDGET` 设得太小**：800 个群是性能预算内的抽样，改成全量会让
  目标表从 8 000 条涨到 38 万条（每帧都要遍历）。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 没有可用下一级**且不是错过**时，按"终点落在该结构自身上"处理：`TERMINAL`、`clearsTarget = false`、开退出窗口 | `warp/WarpDescent.kt:planDescent` |
| 2 | 目标表支持**运行时并入**（不改原实例、按 id 去重、空批次原样返回） | `warp/WarpTargeting.kt:mergedWith` |
| 3 | 会话暴露补表入口，并把星图目标 id 反查 PGC 做成纯函数 | `flight/FlightSession.kt:addWarpTargets` · `starmap/StarMapTargets.kt:pgcOf` |
| 4 | **三条锁定入口**（航海照准锁定 / 外部指令锁定 / `warp lock` 调试）锁到星图目标时，现场用 `ChartUniverse.targetsOf` 展开该群并补进表 | `tablet/PortholeEditorHost.kt:registerChartGroupForLock` |
| 5 | 只查得到星图 id 但表里没有的目标，允许按 id 在星表里解析（补表之后同一个对象一定查得到） | `PortholeEditorHost.chartTargetById` |

**不变式**：

> ① `clearsTarget` **只允许**在"错过"（`OVERSHOOT`）时出现；任何"查不到 / 层级不对 / 查询抛异常"
> 都必须落在结构自身上收尾（`TERMINAL` 或 `DEAD_END` 且不清目标）。
> ② 玩家在星图上能锁到的任何目标，锁定之后 `childrenOf(它)` 的结果必须与
> `ChartUniverse.targetsOf(它所属群)` 一致 —— 抽样内外没有可观察差异。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测 `WarpTargetingTest` | 补进来的成员能被 `childrenOf` 查到；重复补不产生两份；空批次返回原实例 | `模拟器已验证`（纯函数） |
| 单测 `StarMapTargetsTest` | 群 / 星系 / 行星系三种 id 都能反查 PGC；脏 id（前缀不对 / 非数字 / 负数 / 空）一律 `null` | 同上 |
| 单测 `FlightSessionWarpTest` | 抽样外的群补表后能逐级下潜到行星系；**孤立星系**（确实没有成员）按终点落在星系自身上、不清目标、不丢锁定 | 同上 |
| 全量 | 2026-11-16 JVM `:app:testDebugUnitTest` **2011 例 0 失败** | 同上 |
| 模拟器人眼 | 未上模拟器（本轮只做逻辑与文档） | `未验证` |

**未验证的部分**：

- 补表发生在**锁定那一帧**：如果玩家锁的是"群以外"的目标（比如调试注入的非星图目标），
  走的是老的空白路径 —— 那些目标本来就不在星表里，补不出来，符合预期。
- 一趟里能看到多少档降档，取决于 [变化报告](../changes/2026-11-16-warp-descent-ladder-and-on-demand-expansion.md)
  里的距离阶梯，与人眼观感一起待验证。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.warp.WarpTargetingTest"
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.starmap.StarMapTargetsTest"
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.flight.FlightSessionWarpTest"
```

人工 / 日志判据：

- 锁一个抽样外的群之后，日志应出现 `WARP: 补表 PGC <n> → 新增 <m> 条`（`m` 为 2 + 前 8 个行星系）；
- 抵达该群时**不能**出现 `解除锁定`，应出现航点降档并转向成员星系；
- 最终应落到某个行星系（`WARP-ARRIVE` / `抵达`），而不是"落在这个群上、锁定没了"。

## 7. 踩坑教训

1. **"查不到"不等于"不存在"**：`childrenOf` 返回空表是"我不知道"，不是"它没有"。
   把查询结果当成事实、又让事实直接驱动"清目标"这种不可逆动作，就是这个缺陷的形态。
2. **预算抽样会制造"看起来一样"的目标**：抽样内外的群在星图、HUD、落点预告里完全一样，
   只有下潜那一刻才分叉。凡是"表里有一份、实际有一大份"的地方，都要问"玩家能不能走到不在表里的那一个"。
3. **清目标是最贵的动作**：它会连带清掉落点、预告、导航线。凡是"清目标"的分支，都要能说清
   "为什么这个结构不值得继续"，而不是"我没找到"。

**如果只能留一句**：查询返回空只表示你没查到，不能当成事实去清玩家的目标。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-16 | 用户报告（模拟器） | 锁抽样外的群并跃迁过去 | —（首次） | — |

## 9. 未决 / 边界

- **补表时机**：目前只在"锁定那一帧"补。如果表后来被重置（`WarpTargeting` 重建），
  已补的成员会丢；当前没有这条路径（目标表只在星表加载时建一次），但需要一个断言盯着。
- **表体积**：每次锁定最多补 10 条（1 群 + 中心星系 + 8 个行星系），一轮几十次锁定也不会膨胀；
  没有做"LRU 淘汰"，因为目标表本来就按 id 索引，每条 100 B 量级。

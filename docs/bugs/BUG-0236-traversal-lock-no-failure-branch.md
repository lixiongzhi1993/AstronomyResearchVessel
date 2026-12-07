# BUG-0236：一次 Stage 切换失败后，舱内门再也不接受穿行

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-01 |
| 最后更新 | 2026-12-02 |
| 状态 | 已修复 · 模拟器已验证 |
| 复现次数 | 2（2026-12-01 读代码自查；2026-12-02 注入失败上机复现 + 修复后验证） |
| 影响模块 | `portal`（`CabinPortalRig` 的穿行锁）、`content`（`EgressStageTransition` 的失败返回）、`tablet`（`PortholeEditorHost.requestEgressToSurface` 的"已受理"语义） |
| 回归锁 | [`PortalTraversalGateTest`](../../app/src/test/java/com/spacetraveler/portal/PortalTraversalGateTest.kt)（10 例）+ 调试注入三开关（`DEBUG_FAIL_STAGE_OPEN` / `DEBUG_FAIL_STAGE_CLOSE` / `DEBUG_DROP_STAGE_SETTLED`） |
| 相关文档 | [`plans/2026-12-01-paired-portal-completion-plan.md` §6](../plans/2026-12-01-paired-portal-completion-plan.md)、[BUG-0235](BUG-0235-portal-traversal-no-hysteresis.md)、[`requirements/notes-2026-12-01.md`](../requirements/notes-2026-12-01.md) |

## 1. 现象（关键词优先）

> **用户原话**：无 —— 本记录是 2026-12-01 读代码自查发现的，**还没有玩家侧报告，也没有上机复现**。

| 关键词 | 说明 |
| --- | --- |
| `traversalPending` / `clearTraversalPending` / `acceptsTraversal` | 舱内门的穿行锁与其"唯一应该存在"的复位入口 |
| `openStageLogged` / `openStage` / `NotAllowed` / `STAGE-OPEN` | 失败只打日志、返回值不携带结果的那一层 |
| `requestEgressToSurface` / `已受理` / `STAGE-SWITCH` | 调用方拿到 `true` 时的真实语义是"请求已排队"，不是"切换已完成" |
| 门不再传送 / 再走进门没反应 / 站在门后看到目标侧画面 | 玩家侧可能的描述（**未实测**） |

**可观察的行为**（代码路径推断，未上机）：

- 一次 `openStage` 失败（三次 `NotAllowed` 仍被拒 / `Error` / 抛异常）之后，玩家仍在舱内 Stage、
  门也还在：**再走进门不会再有 `CABIN-DOOR: 穿门成功`，也不会有任何 Stage 切换**；
  `door status` 的 `接受穿行=false` 一直不变。
- 门的呈现停在请求那一刻那一侧：`advance` 在 `traversalPending` 为真时**提前 return**，
  跳过 `applyFaceSide`（`CabinPortalRig.kt:147`）。所以人绕到门后，仍看到正面的目标侧画面。

**不成立的行为**（用来排除误解）：

- **不是 R9 移动锁**：`door move start|end` 能正常来回切，`door move end` 之后 `接受穿行` 不会因此恢复
  —— 卡住的是另一把锁。
- **不是 BUG-0235 的消抖问题**：那一次是"人没动却被传送"；这里相反，该传的时候**不再传**。
- **不是 `close()` 忘了复位**：`close()` 里有 `traversalPending = false`（`CabinPortalRig.kt:179`）。
  问题是切换失败时 Stage 没有被销毁、`close()` 不会走到。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 代码路径对 JVM / 模拟器 / 真机都成立；本轮只做**静态核实**，未上机 |
| 前置 | 已停靠且 T3 接管、成对门已进产品（2026-12-02 起停靠态即建，无需开关）、舱内门已建（`CABIN-DOOR: 已建成`） |
| 步骤 | 1. 让 `navigator.openStage` 失败（临时开关恒返回 `NotAllowed`，或平台在切 Stage 收尾期拒绝）；2. 从正面走进门，看到 `CABIN-DOOR: 穿门成功 —— 已受理出舱`；3. 等 `STAGE-OPEN[...]: 平台拒绝（NotAllowed …）`；4. **再走进门** |
| 期望 | 第 4 步应能再次发起穿行（或至少给出可解释的拒绝原因） |
| 实际 | 第 4 步没有任何穿行日志；`door status` 的 `接受穿行=false` 持续到 Stage 重建 |
| 触发概率 | **代码路径上必现**（只要第 1 步的失败真的发生）；"平台拒绝"本身在冷启 / 连续切换时偶发 |

## 3. 根因

**一句话**：穿行锁只有"置位"和一条**零调用点**的复位函数，而 Stage 切换失败**没有结果事件**
能传到 rig —— 一次偶发失败就被固化成永久锁。

三条根因**同时成立**，缺一条都不会是现在这个形态：

### 3.1 根因 A：锁在请求时置位，之后整段 `advance` 提前返回

- 路径：`portal/adapter/CabinPortalRig.kt:144-170`（`advance`）。
- `onTraverse` 返回 `true` ⇒ `traversalPending = true` 并 `return`（`:165-167`）；
  此后每帧 `if (traversalPending) return`（`:147`），连 `door.applyFaceSide(step.side)` 都不再执行。
- 同一把锁让 `acceptsTraversal` 恒为 `false`（`:101-102`）。

### 3.2 根因 B：复位入口零调用点

- 路径：`portal/adapter/CabinPortalRig.kt:108-111`（`clearTraversalPending`）。
- KDoc 写的是"Stage 切换失败 / 被取消时**由调用方解开**"，但 `rg -n "clearTraversalPending" app/src`
  只有**定义处 1 处、调用点 0 处**。
- 另一处复位在 `close()`（`:176-181`），只在 rig 被销毁（Stage 被销毁）时执行；
  而"切换失败"恰恰意味着 Stage 没换、rig 还活着。

### 3.3 根因 C：失败没有返回值/事件，调用方拿到的 `true` 是"已受理"

- 路径：`content/EgressStageTransition.kt:139-177`（`openStageLogged`）。
- 返回类型是 `Unit`：`Error` 只 `Log.w` 后 `return`（`:169-172`）；`null` 只打日志（`:173`）；
  三次 `NotAllowed` 用尽后只打一条 `平台拒绝`（`:166-168`），函数照常结束。
- `requestSurface` / `requestCabin`（`:64-90` / `:100-126`）在 `scope.launch` 之后就返回 `true`，
  语义是"请求已受理"；`closeStage` 抛异常也被 `runCatching` 吞掉后继续开新 Stage（`:72-74` / `:111-113`）。
- `tablet/PortholeEditorHost.kt:2826-2863`（`requestEgressToSurface`）的 `true` 同样是
  "已 publish 交接单并发起切换"；`:3086` 把它直接接到 `rig.onTraverse`。
- 结论：**失败在整条链上没有出口**。即使 rig 想复位，也没有任何回调会调用它。

**为什么以前没发现**：成功路径是唯一真正跑过的路径；日志里的"已受理"很容易被读成"已完成"；
没有"注入失败"的调试开关，也没有对应的 JVM 锁。

## 4. 修复（已实施，2026-12-02）

| # | 层 | 改什么 | 关键路径 |
| --- | --- | --- | --- |
| 1 | 纯逻辑 | 新增 `PortalTraversalGate`：`IDLE → PENDING(sinceNanos) → COMMITTED`；`PENDING` 时拒绝新请求并给原因；`onStageOpened` ⇒ `COMMITTED`；`onFailed()` / `tick(now, timeout=3.0 s)` ⇒ `IDLE` | `portal/PortalTraversalGate.kt`（新） |
| 2 | 接线 | `openStageLogged` 返回 `Boolean`；`requestSurface` 通过 `onSettled: (Boolean) -> Unit` 把结果回给调用方；rig 收不到（已销毁）也无害 —— **超时是权威兜底** | `content/EgressStageTransition.kt`、`portal/adapter/CabinPortalRig.kt` |
| 3 | 门 | `traversalPending: Boolean` → `traversalGate: PortalTraversalGate`；`clearTraversalPending()` → `onTraversalSettled(opened, reason)`；`advance()` 每帧 `tick` | `portal/adapter/CabinPortalRig.kt` |
| 4 | 组合根 | `onEgressRequested: (((opened: Boolean) -> Unit) -> Boolean)?`；`requestEgressToSurface` 把结果直接转给 `cabinDoorRig.onTraversalSettled`，**切换没发起时也当场复位** | `tablet/PortholeEditorHost.kt`、`content/UniverseStage.kt` |
| 5 | 可测 | 三个调试注入开关，产品构建必须全 `false` | `debug/DebugSwitches.kt` |

**为什么失败要两条出口**（不是冗余）：

| 出口 | 触发 | 时延 | 覆盖的形态 |
| --- | --- | --- | --- |
| 快路径 `onSettled(false)` | `requestSurface` 的协程跑完、结果 `opened=false` | ≈ 0.75 s（3 × 250 ms） | 平台拒绝、`closeStage` 失败、Stage 还在 |
| 慢路径 `tick` 超时 | 每帧推进，`now - pendingSince ≥ 3.0 s` | 3.0 s | **回调不会到**（rig 已销毁 / 请求被取消 / 回调被丢弃） |

只留快路径 = 又回到"把正确性寄托在有人记得调我"上。

**S3-1 / S3-2 / S3-3 判据与实测**：

| 判据 | 内容 | 实测结论 |
| --- | --- | --- |
| S3-1 | 失败后 0.75 s 内复位，且能再次走进门 | ✅ 模拟器：`穿行锁已复位（reason=出舱）` → 第二次 `穿门成功 —— 已受理出舱` |
| S3-2 | 回调丢失时 3.0 s 超时复位，且能再次走进门 | ✅ 模拟器：`DEBUG_DROP_STAGE_SETTLED` → `穿行锁超时复位（3.0 s 内没收到 Stage 切换结果）` → 第二次 `穿门成功` |
| S3-3 | 成功路径不回退（`COMMITTED` 不被后续失败/超时打开） | ✅ 模拟器：`穿行已落地（reason=出舱）` 之后出现 `穿门被拒（穿行锁状态=ALREADY_COMMITTED）`，且**无**复位日志 |

**不变式**（修复后必须一直成立）：

> 任何一次穿行请求，`PENDING` 的存续时间都不得超过 `3.0 s`；所有失败路径都必须回到 `IDLE`；
> `COMMITTED` 之后不得回退（一次性 commit，对应 U9）。

`3.0 s` 的依据：`openStage` 最多 3 次 × 250 ms = 750 ms（`EgressStageTransition.kt:179-183` 的
`OPEN_STAGE_ATTEMPTS` / `OPEN_STAGE_RETRY_DELAY_MS`），再加余量；见施工图 §12 参数表。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `rg -n "clearTraversalPending" app/src` | 修复前：定义处 1、调用点 **0**；修复后该函数已删除，改为 `onTraversalSettled` | 静态核实 |
| 读 `openStageLogged` / `requestSurface` / `requestCabin` / `requestEgressToSurface` | 修复前失败路径只打日志；现在 `openStageLogged` 返回 `Boolean`、`requestSurface` 触发 `onSettled` | 静态核实 |
| `.\gradlew.bat :app:testDebugUnitTest --tests "*.PortalTraversalGateTest"` | **10/10 通过**（受理 / 重复请求 / 失败复位 / 超时复位 / 回调丢失 / `COMMITTED` 不回退） | JVM 已验证 |
| 注入 `DEBUG_FAIL_STAGE_OPEN + DEBUG_FAIL_STAGE_CLOSE` 后上机走门（S3-1） | 0.75 s 后 `穿行锁已复位`，第二次走门被受理 | **模拟器已验证** |
| 再加 `DEBUG_DROP_STAGE_SETTLED` 上机走门（S3-2） | 3.0 s 后 `穿行锁超时复位`，第二次走门被受理 | **模拟器已验证** |
| 三开关全关后复跑成功路径（S3-3 + 回归） | `closeStage 完成=true` → `STAGE-OPEN 平台接受` → `穿行已落地`；随后 `board` 回舱、舱内门重建、**再出舱一次成功** | **模拟器已验证** |

**实测日志（2026-12-02，模拟器，`adb logcat -s SpaceTraveler` 摘录）**：

```
# S3-1 快路径（Stage 仍在）
STAGE-SWITCH[出舱]: closeStage 完成=false，开地表 Stage
STAGE-OPEN[出舱 → 地表]: NotAllowed（style=Mixed），250ms 后重试（1/3）
STAGE-OPEN[出舱 → 地表]: NotAllowed（style=Mixed），250ms 后重试（2/3）
STAGE-OPEN[出舱 → 地表]: 平台拒绝（NotAllowed, style=Mixed, id=SurfaceStage）
CABIN-DOOR: 穿行锁已复位（reason=出舱）—— 可以再次走进门
CABIN-DOOR: 穿门成功 —— 已受理出舱，保持正面呈现直到切换完成     ← 第二次走门

# S3-2 慢路径（结果回调被丢弃）
STAGE-SWITCH[出舱]: 故障注入 DEBUG_DROP_STAGE_SETTLED -> 丢弃结果（opened=false）
CABIN-DOOR: 穿行锁超时复位（3.0 s 内没收到 Stage 切换结果）—— 可以再次走进门
CABIN-DOOR: 穿门成功 —— 已受理出舱，保持正面呈现直到切换完成     ← 再次走门

# S3-3 成功路径（三个开关全关）
STAGE-SWITCH[出舱]: closeStage 完成=true，开地表 Stage
STAGE-OPEN[出舱 → 地表]: 平台接受（style=Mixed, id=SurfaceStage, 第 1 次）
CABIN-DOOR: 穿行已落地（reason=出舱）—— 本 rig 随 Stage 一起销毁
CABIN-DOOR: 穿门被拒（穿行锁状态=ALREADY_COMMITTED），按普通换侧继续  ← 不回退，无复位日志
```

**仍未验证的部分**（不许省略）：

- **真机**未跑（本机只有模拟器）。`3.0 s` 超时在真机冷启下是否够，仍未量。
- **成功路径的"门停在目标侧画面"**这一观感形态没有单独截图取证；从日志看呈现分支已随
  `COMMITTED` 跳过换侧，但画面本身靠人眼，留待视觉回归。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.portal.PortalTraversalGateTest"
```

人工 / 日志判据（无法 JVM 化时）：

- 注入失败后 **3 s 内**出现复位日志（`CABIN-DOOR: 穿行锁超时复位` 或等价串），
  且 `door status` 的 `接受穿行=true`。
- 复位后再次走进门，必须出现**第二次** `CABIN-DOOR: 穿门成功`，而不是永久沉默。
- 正常成功路径：切换成功后**不出现任何"复位"日志**（一次性 commit 不被破坏）。

注入方法（调试构建，三个开关都在 `debug/DebugSwitches.kt`）：

| 要验的形态 | `DEBUG_FAIL_STAGE_OPEN` | `DEBUG_FAIL_STAGE_CLOSE` | `DEBUG_DROP_STAGE_SETTLED` |
| --- | --- | --- | --- |
| S3-1 快路径（Stage 仍在） | `true` | `true` | `false` |
| S3-2 慢路径（回调丢失） | `true` | `true` | `true` |
| S3-3 成功路径（必须回归一次） | `false` | `false` | `false` |

> ⚠️ 只开 `DEBUG_FAIL_STAGE_OPEN` 验不到"能再次走进门"：`requestSurface` 是先 `closeStage()`
> 再 `openStage()`，关成功而开失败时舱内 Stage 已经没了，门随 Stage 一起销毁
> （那条路径验证的是"降级回 2D 首页面板"）。**必须配 `DEBUG_FAIL_STAGE_CLOSE`** 才是本 bug 的原始形态。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"已受理" ≠ "已完成"**。跨模块异步请求的布尔返回值必须写清是"排队成功"还是"执行成功"；
   否则调用方（这里就是门的 rig）会把"已排队"当成"已完成"，然后自己把锁关上。
2. **锁的置位与复位必须成对，而且要能指到调用点**。`clearTraversalPending()` 的注释承诺了
   "由调用方解开"，但全工程没有调用方 —— **注释里的承诺不是接线**。
3. **失败分支要有超时兜底**。即使回调丢了（rig 已销毁 / 请求被取消 / 平台不给结果），
   也不能把正确性寄托在"谁会记得调我"上；超时是唯一不依赖调用方记性的出口。

**如果只能留一句**：锁没有失败分支，就等于把一次偶发失败变成永久故障。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-01 | 代码自查（未上机） | 读 `CabinPortalRig` 时发现 `clearTraversalPending()` 零调用点，回查 `openStageLogged` 返回 `Unit` | —（首次） | — |
| 2 | 2026-12-02 | 模拟器（`DEBUG_FAIL_STAGE_OPEN + DEBUG_FAIL_STAGE_CLOSE`） | 停靠 5 m → `door walk 3` 走进门 → 注入让 `openStage` 恒 `NotAllowed` | 首次记录时没有注入开关，也没上机；"失败"只存在于代码路径推断 | 这次拿到了真实日志：0.75 s 后 `穿行锁已复位`，第二次走门被受理（修复前该处是永久沉默） |

## 10. 修复后仍存在的相邻风险（不在本 bug 范围）

- **单开关注入的假象**：只开 `DEBUG_FAIL_STAGE_OPEN` 时，`closeStage()` 成功、舱内 Stage 已经销毁，
  失败表现为"掉回 2D 首页面板"。这不是本 bug 兜不住，而是 `requestSurface` **先关后开**的固有语义
  （关掉之后失败就没有退路）。若产品上要求"切换失败留在舱内"，需要给 `requestSurface` 补
  "关之前先探一次 `openStage` 能否成功"的策略 —— 未做，见施工图 §19。
- **`requestCabin` 没有 `onSettled`**：回舱这一段没有穿行锁消费者（舱外门不切 Stage），
  所以刻意不加，见 `EgressStageTransition.requestCabin` 的注释。

## 9. 未决 / 边界

- **"失败"的判定边界**：`openStage` 三次 `NotAllowed` 算失败；`closeStage` 抛异常但随后 `openStage`
  成功，算不算失败？建议以**最终 Stage 是否切换成功**为准，不以中间步骤为准。
- **超时值**：`3.0 s` 是"3 × 250 ms + 余量"的估算，真机冷启是否更长**未量**。
- **覆盖面**：本记录只覆盖舱内门。`PortalDoorRig` 目前没有同款 pending 锁
  （`app/src/main/java/com/spacetraveler/portal/adapter/PortalDoorRig.kt` 里唯一的 `pending`
  是建实体时的局部 `ArrayDeque`），所以舱外门不存在"永锁"；但 S3 若把 gate 抽成共用，
  要顺手给舱外门补同样的失败分支与判据。
- **注释漂移**：原 `CabinPortalRig.kt:62` 的注释写"与舱外门 `traversalPending` 同一机制"，
  而舱外门**没有**这个字段 —— 2026-12-02 修 S3 时一并改成"只对舱内门成立"。
- **与 U9 的关系**：`COMMITTED` 后不得回退；超时只作用于 `PENDING`。

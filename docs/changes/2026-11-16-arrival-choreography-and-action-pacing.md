# 修改报告：抵达表演、动作节拍与降档预算

- 日期：2026-11-16
- 触发：用户反馈（对上一轮审查 W1–W6 的逐条拍板）
- 影响面：需求 · 设计 · 代码（`warp` / `flight` / `starmap` / `universe`）· 文档

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求修正 | 10 s 捕获窗口到期 = 到站结算（自动落点） | 10 s 是**贴脸表演**的时钟；到期仍未拉杆 = **飞越**（穿过行星系、目标远去，不落点） | 用户 W1 原话 |
| 2 | 需求新增 | 窗口内拉杆 = 当帧落在中央天体附近 | 窗口内拉杆 = 白光一闪（0.12 s 抬 / 0.18 s 落）→ **4 s `CB` 刹车震动** → 恒星从"停稳角径 − 10° 全角"涨到停稳角径 | 用户 W1 原话 + 09:22 澄清 |
| 3 | 设计新增 | 一次 `advanceBy` 可以连续完成"到手 + 降档 + 摆速度" | 自动接管期间**每个动作至少 1–5 s 表演窗口**；一个节拍内只允许一次状态切换 | 用户 W1 总结句 |
| 4 | 设计新增 | 抵达角径 14° 半角（28° 全角）= 白光后直接到站 | 停稳角径**不变**（14° 半角）；白光后从 **停稳 − 10° 全角**（18° 全角 / 9° 半角）开始，用这 10° 表演"急刹仍向前滑行" | 用户 W1（含 09:22 澄清） |
| 5 | 设计修正 | 三星系统一刀切"不画轨道线" | **逐天体判**：`a ≥ 2.8 × 系统分离度` 才画；站不住的只画天体 | 用户 W1 轨道句 |
| 6 | 需求修正 | 距离降档"触界之后才开始" | 距离降档**全程存在**；只为**触界降档预留档位**，避免两者抢同一档 | 用户 W2 原话 |
| 7 | 修 bug 方式 | 降档是否清零速度靠 `descendedThisFrame` 与会话内隐式约定 | 收敛到 `TierTransition.keepsForwardSpeed` 一条判据（`DOWN_LEVER` 才归零） | 自查（W3） |
| 8 | 架构决策 | 抽样外群的补表只能由组合根做（`FlightSession` 不认识星表） | 领域层新增**目标源端口**，会话在锁定时按 id 请求展开；星表实现由组合根注入 | 自查（W4） |
| 9 | 架构决策 | 目标表若将来重建，已补成员会丢 | 目标表**只增不减**；重建必须重放"已补群"记录 | 自查（W6）；[BUG-0107](../bugs/BUG-0107-warp-loses-target-after-one-tier-down.md) §9 |
| 10 | 常量统一 | 动作表演时长散落 0.6 / 1.0 / 1.2 / 2.0 / 5.0 s | 统一基准 **1.5 s**；`4 s` 刹车与 `0.30 s` 白闪是**显式列出的例外** | 用户 W5 |

## 2. 逐条展开

### 2.1 W1：10 s 窗口的语义从"到站"改成"贴脸表演 + 飞越"

**原来的设计**（[`throttle-tiers-and-warp.md`](../design/throttle-tiers-and-warp.md) §6.4）：

> 窗口到期那一帧按"到站"结算 —— 抵达判定不再看杆位（2026-11-15 修正，[BUG-0106](../bugs/BUG-0106-top-tier-arrival-white-flash-target-loss.md)）

**新的设计**：

| 时间 | 画面 | 状态机 |
| --- | --- | --- |
| 10.0 → 6.0 s | 光点 | `WINDOW`（贴脸表演） |
| 6.0 → 3.0 s | 径向光斑盖住目标，后台建件 | 同上 |
| 3.0 → 0.35 s | 模型显现 → 贴脸 | 同上 |
| 0.35 → 0.033 s | **最后 2 帧**：模型边缘出框（"贴脸的前 2 帧"） | 同上 |
| 0.0 s，未拉杆 | 飞船**穿过**行星系，目标在船尾迅速缩小消失 | `PASSED_BY`：不落点、不清锁定理由（见下） |
| 窗口内任意时刻拉杆 | 白光一闪 → 中央天体附近 → 4 s 刹车 | `CAPTURE` → `BRAKING` → `SETTLED` |

**飞越之后锁定怎么办**：这条与"越界档冲过航点"不同 —— 玩家没有拒绝目标，只是没抓住时机。
所以 `PASSED_BY` **不清锁定**、不改档位与速度，只把这一段的逼近调度作废并允许"回头再锁"；
`displayTarget` 保留 3 s（HUD 写"已飞越"）后回到普通无目标跃迁。**与 BUG-0106 的关系**：
那条修的是"自动减速被误判成冲过"，`PASSED_BY` 是**显式的时间窗口错过**，两者判据不同，不矛盾。

**4 s 刹车的可执行细节**（`ShakeModel.Presets.ARRIVAL_BRAKE`，本轮已实现）：

| 量 | 值 | 说明 |
| --- | --- | --- |
| 幅频 | `CB` = 0.75° / 2.3 Hz | `C` 幅度 + `B` 频率（项目把"幅频"读成两档，见 `ShakeModel` 文件头） |
| 时长 | 4.0 s | 用户给定 |
| 包络 | 起 0.25 s / 收 1.2 s | 收尾要"停住"，不能突然断 |
| 恒星全角 | **停稳全角 − 10° → 停稳全角**（本报告写作时为 18° → 28°；**09:38 已定为 50° → 60°**） | 10° 是**留给滑行的余量**，不是终值 |
| 前向滑行 | 从 `R / sin(9°)` 收到 `R / sin(14°)`（09:38 后为 `R / sin(25°) → R / sin(30°)`） | 同一段 `easeOut`；`arrivalDistanceAu(30°)` 就是产品停靠距离 |

> **09:22 澄清（重要，先说清口径）**：那 10° 是**视场余量**，不是"到站时天体只占 10°"。
> 负责人原话："比如设计上飞船停靠的目标行星系中央天体占据视角为全角 60 度，
> 则退出跃迁时白光一闪后天体直接从全角 50 度视场角开始，剩余 10 度用于表演"。
> 所以公式是 **起点 = 终值 − 10°（全角）**，终值由设计构图决定（09:38 已定为 **30° 半角 / 60° 全角**，
> 见 [`2026-11-16-sixty-degree-docking-and-virtual-designation.md`](2026-11-16-sixty-degree-docking-and-virtual-designation.md)；
> 本报告写作时按"行星必须留在星面之外"暂取 14° 半角 = 28° 全角）。实现：
> [`SystemSkyLayout.BRAKING_SWEEP_FULL_ANGLE_DEG = 10f`] + `sweepStartHalfAngleDeg(final)`。
> **不要**把 `ARRIVAL_HALF_ANGLE_DEG` 改成 5° —— 那等于把"停稳角径"和"滑行余量"混成一个数。

> **为什么白闪后不是直接停在终值角径**：用户的表演要求是"急速刹车**依然向前滑行一段**"。
> 只有距离真的在变，恒星才会真的在涨角径；把恒星做成原地放大是"缩放代替距离"，
> 侧头一眼看出是贴纸（`galaxy-model-and-approach.md` §2.3 同一条理由）。
> 反过来说，**终值不能被这条规则改小**：改小等于把停靠构图也改了。

**动作节拍（W5）**：本轮只落定常量与判据，**不接线到渲染循环**（见 §5 未覆盖）。

| 常量 | 值 | 用在哪 |
| --- | --- | --- |
| `ACTION_BEAT_SECONDS` | **1.5** | 任意两次"飞船状态切换"（升降档、到站、换目标）之间的最小间隔 |
| `ACTION_MIN_SECONDS` / `ACTION_MAX_SECONDS` | 1.0 / 5.0 | 用户给的允许区间；超出区间的常量必须显式说明 |
| `CAPTURE_FLASH_SECONDS` | 0.12 + 0.18 | 白闪抬盖 / 落盖（沿用既有 `sky-backdrop-and-approach` 的 0.3 s 总长） |
| `BRAKING_SECONDS` | 4.0 | 刹车表演 |

**"一帧内不许连做多个状态切换"** 的可判定形式：会话维护一个**动作队列**，
`advanceBy` 每帧最多出队一个动作；上一个动作未满 `ACTION_BEAT_SECONDS` 时，
后续动作只入队不执行（到站、降档、换目标、落点都走这条）。
这条与现有 `descendedThisFrame` 的关系：`descendedThisFrame` 只挡"同帧第二次降档"，
节拍队列挡的是"不同动作在同一帧挤在一起"（例如"航点降档 + 立刻再降一档"）。

### 2.2 W2：距离降档全程存在，档位按"先留触界"分配

**原来的设计**：触界降档之后每 5 s 判一次，地板是恒星际跃迁。

**新的设计**：距离降档从跃迁开始就生效；**预算**按"还剩几层结构"预留：

| 当前航段目标 | 还要触界几次 | 预留档数 | 距离降档最低可到 |
| --- | --- | --- | --- |
| 星系团 | 团 → 星系 → 行星系 | **2** | 星系内跃迁（`floor + 2`） |
| 星系 | 星系 → 行星系 | **1** | 星区跃迁（`floor + 1`） |
| 行星系（终点） | 无 | 0 | 恒星际跃迁（`floor`） |

判据写成"降这一档之后还留得下预留档数"：`tier.ordinal − reserved > floor.ordinal`。
`reserved = 2` 时星系际跃迁还可以降一档（降到星系内），星系内跃迁就**不许再降** ——
那两档留给两次触界。实现是 `WarpDistanceDescent` 的三个函数各加一个
`reservedTiers: Int = 0` 参数（默认 0 = 旧行为），会话侧由 `boundaryDescentsRemaining(target)` 计算。

**为什么预留必须发生在距离降档而不是触界**：触界降档是"演出节拍"，必须真的降得动；
如果距离降档先把档位花到恒星际跃迁，`WarpDescent.tierBelow` 会原地返回同一档，
航段退化成"新档满杆 1 秒"，看上去像瞬移过级。5 s 节拍（避免与触界重叠）**保持不变**。

### 2.3 W3 决策：速度策略只留一条判据

**问题**：`descendedThisFrame` 是会话里的**逐帧布尔**，`TierTransition.keepsForwardSpeed`
是另一个"看 reason 猜"的属性，两者都对"降档后速度怎么处理"表态，且后者漏了
`DISTANCE_DESCENT`。任何人以后改一处，就会出现"速度被归零"或"应归零却没归零"。

**决策**：`keepsForwardSpeed` 定义为 **`reason != DOWN_LEVER`**（玩家自己拉降档杆才归零，
其余降档都是"按新档区间重标定"）。`descendedThisFrame` 保留，但只作为**同帧防重入**，
不再承担"要不要清零"的语义；会话里那句判断的注释同步改写。
这样两条规则各管一件事，且 `keepsForwardSpeed` 成为可单测的判据。

**本轮实际改动**：`TierController.keepsForwardSpeed` 改成排除法（`reason != DOWN_LEVER && != NONE`），
并加单测 `只有玩家拉杆降档才归零速度`。**这条属性目前在生产代码里没有调用方**
（会话用的是 `descendedThisFrame` 这条防重入），所以本次**不改任何运行时行为** ——
它的价值是：以后真把"要不要清零速度"接到这个属性上时，`DISTANCE_DESCENT` 不会漏。

### 2.4 W4 决策：目标解析下沉为"目标源端口"

**问题**：抽样外的群只能由组合根补成员（`PortholeEditorHost.registerChartGroupForLock`），
因为 `FlightSession` 不认识星表。目前三条锁定入口都接上了，但任何**新**的锁定路径
（调试注入、未来的自动补锁 `adoptTargetWhileTargetless`）都会静默漏掉补表。

**决策**：领域层新增端口：

```kotlin
/** 目标展开：给一个结构 id，返回它的下级成员（没有就返回空表）。 */
fun interface WarpTargetSource {
    fun expand(structureId: String): List<WarpTarget>
}
```

`FlightSession` 在 `lockTarget` 里对 `target.id` 调一次 `source.expand(id)` 并并入目标表；
组合根注入星表实现（`ChartUniverse.targetsOf`）。**领域层仍然不 import 星图 / SDK**，
只认 `String → List<WarpTarget>`。没有注入时行为与今天一致（空展开）。

**本轮不改**：三条入口的补表代码保留（幂等），端口接线放到下一轮（见 §5）。

### 2.5 W5：时间常数统一 1.5 s

| 位置 | 原来 | 现在 |
| --- | --- | --- |
| 动作节拍（新增） | — | **1.5 s** |
| 跃迁途中拉杆降档 | 2.0 s | **1.5 s**（下一轮把 `WARP_DOWNSHIFT_STEP_SECONDS` 改为引用基准常量） |
| 航段下限 | 1.0 s | 1.0 s（保底，不是"表演时长"） |
| 白闪 / 刹车 | 0.3 / — | 0.30 / 4.0（显式例外，写进常量注释） |

> 基准常量本轮只写进文档与注释，**没有改 `WARP_DOWNSHIFT_STEP_SECONDS` 的值**：
> 它会改变 `FlightSessionWarpTest` 的三条时序锁，必须与"动作队列"同批改，
> 否则就是"改了常量、节拍仍然一帧多动作"的半成品。

### 2.6 W6 建议：目标表只增不减，重建必须重放

`WarpTargeting.mergedWith` 已经是 append-only（按 id 去重、返回新实例）。
风险在"整表重建"：`ensureChartTargeting` / `warpTargetingOrBuild` 会丢掉已补的群。
建议：

1. `PortholeEditorHost` 记录 `patchedGroupPgc: MutableSet<Int>`，每次 `registerChartGroupForLock` 追加；
2. 任何整表重建之后，按这个集合**重放**一次 `ChartUniverse.targetsOf`；
3. `addWarpTargets` 保持"只并、不删"，会话里永不出现"表变小"。

本轮不改代码（当前只有"星表未就绪 → 就绪后补建一次"这一条重建路径，
且它只发生在会话创建前；记在 §5）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`throttle-tiers-and-warp.md`](../design/throttle-tiers-and-warp.md) §4.5.5 | 增加"档位预算"表（先留触界、剩下给距离）与"5 s 节拍不变" |
| [`throttle-tiers-and-warp.md`](../design/throttle-tiers-and-warp.md) §6.4 | 窗口语义改为"贴脸表演 + 飞越"；拉杆 = 白光 + 4 s 刹车 |
| [`galaxy-model-and-approach.md`](../design/galaxy-model-and-approach.md) §3 / §4.1 | 六段边界按 10 s 窗口重排；到达行星系的收尾改成刹车表演 |
| [`planetary-orbit-model.md`](../design/planetary-orbit-model.md)（新） | 轨道可绘制性判据（单星 / 双星 / 三星），与 `OrbitStability` 对齐 |
| [`glossary.md`](../glossary.md) | 新增 贴脸表演 / 飞越 / 动作节拍 / 降档预算 / 轨道可绘制性 |
| `SystemSkyLayout` / `ShakeModel` / `WarpDistanceDescent` / `ChartPlanetarySystem` 注释 | 与新数值、新判据对齐 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest --tests WarpDistanceDescentTest` | 新增 4 例：预留学两档 / 一档 / 不预留 / 脏参数，全部通过 | JVM 已验证 |
| `--tests ShakeModelTest` | 新增 `ARRIVAL_BRAKE = CB / 4 s` 与峰值约束，通过 | JVM 已验证 |
| `--tests OrbitStabilityTest` | 新增 6 例：单星全画、2.8 倍门槛、周期比判据、三星"部分轨道"、双星逐个判，全部通过 | JVM 已验证 |
| `--tests SystemSkyLayoutTest` | 新增 3 例：预留量 = 10° 全角且不改停稳角径 / 起点距离 > 停稳距离 / 终值过小时起点夹到 0.6°；通过 | JVM 已验证 |
| `--tests TierControllerTest` | 新增 `只有玩家拉杆降档才归零速度`（四个原因逐条断言）；通过 | JVM 已验证 |
| `--tests StarMapPointCloudTest` | 原`三星不画环`改为`三星只画站得住的那部分`：三星仍有行星环、恒星环为 0、逐颗与判据一致；通过 | JVM 已验证 |
| 全量 `:app:testDebugUnitTest` | **2 026 例 0 失败** | JVM 已验证 |
| 模拟器 | **未验证**：滑行 10° 全角的观感、4 s 刹车频率、飞越的"目标在船尾缩小" | 未验证 |

## 5. 没覆盖的 / 未决

| # | 项 | 为什么这次没做 | 下一步 |
| --- | --- | --- | --- |
| 1 | `WarpTransit` 窗口到期改 `PASSED_BY`、拉杆走 `CAPTURE` | 会改掉 40+ 条既有到站断言，且必须与换天路径同批落地，否则"到了却没换天" | 与 `WarpApproachTimeline` 的六段重排同一期做；先加 `WarpEvent.PASSED_BY` 与测试 |
| 2 | 动作队列（一帧一动作） | 需要给所有 `tierController.force` 加节拍闸门，改动面覆盖 4 条路径 | 与 `WARP_DOWNSHIFT_STEP_SECONDS = 1.5` 同批 |
| 3 | 4 s 刹车接线（`ARRIVAL_BRAKE` + 距离滑行） | 需要 `SystemCruiseState` 增加"刹车进度"，组合根每帧推进 | 与 §5.1 同一期 |
| 4 | `WarpTargetSource` 端口 | 端口是小改，但要同时删掉三处组合根补表才能验证"删得掉" | 下一轮 |
| 5 | 目标表重建重放 | 当前没有运行中的重建路径，属于防御性改动 | 与 §5.4 一起 |

**未决**：`PASSED_BY` 之后"回头再锁"是否要自动补锁？本轮按"不自动"处理
（"朝目标跃迁中不自动重锁"不变，飞越之后就是无目标跃迁）。

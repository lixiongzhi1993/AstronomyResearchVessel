# 修改报告：跃迁档位改由「航段实际距离」决定（8 段连续阶梯 + 20 分钟横跨可见宇宙）

- 日期：2026-11-15
- 触发：用户提出新需求（推翻 2026-11-03 – 2026-11-15 的"档位按天文结构划定"）
- 影响面：需求（升档规则、顶速标定）· 设计（`throttle-tiers-and-warp.md` §2–§4 ·
  `navigation.md` §3.2 · `approach-pacing-and-sky-follow.md` §0 / §3.2 / §4.2 / §4.3）·
  代码（`flight` / `warp` / `debug`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求修正 | 升档上限 = **锁定目标的天文结构层级**（行星系 → `JUMP_SYSTEM` 4 ly/s；星系 → `JUMP_GALAXY`；团 → `JUMP_OBSERVABLE`） | 升档上限 = **本航段的实际距离**（`tierForDistance(航段)`），与锁的是什么结构无关 | 用户 2026-11-15：「将当前的跃迁档位升档由原本的天文结构尺度决定，改为目标实际距离决定档位」 |
| 2 | 需求新增 | 档位之间留 25–700 倍速度缺口（4 ly/s → 2.8 kly/s） | **8 段跃迁档首尾相接**（`v_max(i) = v_min(i+1)`），比值 **10.4077**，底档 0.55 ly/s | 同上；用户选定「连续机制」 |
| 3 | 需求新增 | 顶档 4 ly/s…36 Mly/s（各种旧上限） | 顶档 `JUMP_OBSERVABLE` 上限 **75.723 Mly/s**：90.868 Gly ÷ 1 200 s | 用户原话：「最高档位最高速度要求 20 分钟横跨可见宇宙直径」 |
| 4 | 设计修正 | 逼近上限只看本档上限；顶档另开 `1.5 ×` 突破到 193.5 Mly/s | 越界档上限 = `max(本档上限, 距离上限)`，顶档 = `min`（**取消 1.5×**） | 阶梯连续后"上一档下限"= 本档上限，1.5× 与 20 分钟标定冲突 |
| 5 | 设计保留 | 抵达每级结构必降一档（团 → 星系 → 行星系） | **保留**，并夹紧在 `JUMP_STELLAR`（不再掉进 `SUPERCRUISE`）；再叠加距离降档取 `min()` | 用户原话：「有目标跃迁自动降档依然是按照目标天文结构层级做降档」 |
| 6 | 设计新增 | 越界后按 `higher(档).jumpTargetKind` 重新补锁 | 越界后按 **`parentKindOf(被越过的结构)`** 补锁（行星系 → 星系 → 团） | 距离模型下 `JUMP_STELLAR` 的上一档是 `JUMP_SECTOR`（同为行星系）⇒ 旧规则会重锁同一颗星、无限循环（实测） |

## 2. 每条变更的展开

### 2.1 档位不再描述"结构"，只描述"这段距离有多粗"

- **原来的设计**（`throttle-tiers-and-warp.md` §3.1，2026-11-03 定）：
  `SUBLIGHT → SUPERCRUISE → JUMP_SYSTEM(0.55–4 ly/s) → JUMP_GALAXY(2.8 kly/s) →
  JUMP_CLUSTER(36 Mly/s)`，档位由"要跨越哪一级天文结构"划分。
  2026-11-15 上午的 `warp-descent-sequence-and-lock-retention.md` 又把它写死成
  "锁行星系就只能升到 `JUMP_SYSTEM`"。
- **新的设计**：8 个跃迁档构成几何阶梯，逐档比值可改（当前 10.4077）：

  | 档 | 区间（ly/s） | 一分钟飞完 |
  | --- | --- | --- |
  | `JUMP_STELLAR` | 0.55 – 5.72 | 33 – 343 ly |
  | `JUMP_SECTOR` | 5.72 – 59.6 | 343 ly – 3.6 kly |
  | `JUMP_GALACTIC` | 59.6 – 620 | 3.6 – 37 kly |
  | `JUMP_INTERGALACTIC` | 620 – 6.45 kly | 37 – 384 kly |
  | `JUMP_GROUP` | 6.45 – 67.2 kly | 384 kly – 4 Mly |
  | `JUMP_CLUSTER` | 67.2 – 699 kly | 4 – 41 Mly |
  | `JUMP_SUPERCLUSTER` | 0.699 – 7.28 Mly | 41 – 430 Mly |
  | `JUMP_OBSERVABLE` | 7.28 – **75.723 Mly** | 430 Mly – 4.5 Gly（最远 45.4 Gly 需 10 min） |

  距离 → 档位：`tierForDistance(航段光年)` 取"能装下 `距离 / 60 s` 的最低一档"，
  所以**满杆巡航 6–60 s 飞完本段**，随后逼近段把抵达收敛到 10–100 s 预算。
  60 s 是 `REFERENCE_TRANSIT_SECONDS`，与逼近预算同一量级取中值。
- **为什么改**：旧规则有三个结构性缺陷（已写进 `ThrottleTier` 的 KDoc）：
  ①档间 25–700 倍的缺口里没有任何一档"刚好合适"；②锁 24 kly 外的行星系只能升到 4 ly/s
  ⇒ 实测 **27 893 s（7.7 h）**；③想更快只能再编一个"结构名"。
- **影响**：`ThrottleTier` 枚举重写 + `tierForDistance`；`TierController` 的升档上限
  改为按航段距离；`WarpApproachPlanner` 的上限公式改 `max/min(本档上限, 距离上限)`；
  顶档上限常量 `TOP_CEILING_KM_PER_SECOND` = 顶档上限（不再是 1.5×）；
  调试指令档名换成 `jump_stellar / jump_sector / jump_galactic / jump_intergalactic /
  jump_group / jump_cluster / jump_supercluster / jump_observable`。
- **没覆盖的**：比值 10.4077 是"定点两端反推"的结果（0.55 底 + 20 分钟顶），
  逐档单独可改，但**没有做手感调优**；真机听感 / 观感定下来之前不动。

### 2.2 结构降档保留，并与距离降档叠加

- **原来的设计**：`WarpDescent.tierBelow(kind, tier)` 每级结构降一档；`JUMP_SYSTEM`
  降一档就是 `SUPERCRUISE`（旧模型里下一档确实是超巡）。
- **新的设计**：`tierBelow` 在 `JUMP_STELLAR` 处**夹紧不再下探**
  （`val lower = TierController.lower(tier); if (lower.isJump) lower else tier`），
  因为新的上一档是 `JUMP_SECTOR` —— 与"抵达星系 / 团必降一档"的演出意图无关，
  真正的"进入系内"收尾仍由抵达行星系时的 `SUPERCRUISE` 交接负责。
  再叠加距离约束：`tierForLeg(强制档, 航段) = min(强制档, tierForDistance(航段))`
  —— **只许更低，不许更高**。
- **为什么改**：距离模型下"降一档"不再等于"进入下一级结构"，
  但用户要求"每一层天文结构必须降档一次"这条演出保留。
- **影响**：`WarpDescent`、`FlightSession.advanceWarp`（`ArrivalDescent`）、
  `FlightSessionTierTest` / `WarpDescentTest` / `FlightSessionWarpTest` 的期望值全部换成
  8 档阶梯（例如航点降档从 `JUMP_CLUSTER → JUMP_GROUP`）。
- **没覆盖的**：超星系团 / 超星系这类"极端天体"要不要单独占一级结构降档 ——
  现在结构轴只有 团 / 星系 / 行星系 三级，速度轴另有 `JUMP_SUPERCLUSTER`，
  两个轴刻意解耦；等真有这种目标再加。

### 2.3 逼近上限：越界余量改由"本段距离"给出

- **原来的设计**（`approach-pacing-and-sky-follow.md` §4.2 / §4.3）：
  越界档上限取 `min(上一档下限 × (1 − ε), 顶档兜底)`；顶档用
  `TOP_TIER_BREAKOUT_FACTOR = 1.5` 突破到 193.5 Mly/s。
- **新的设计**：

  ```kotlin
  fun speedCapKmPerSecond(tier, overdrive, ceilingKmPerSecond): Double {
      val bandMax = tier.speedBandKmPerSecond().max
      val ceiling = sanitizeCeiling(ceilingKmPerSecond)   // = D / 剩余预算
      return if (overdrive) max(bandMax, ceiling) else min(bandMax, ceiling)
  }
  ```

  视界 `shouldBegin` 用 `min(本档上限, 距离上限)` —— 该升的档照常升，接管后
  `D/T` 必定落在上限之内，不会再出现"接管挡住升档 ⇒ 预算时钟冻住"的死循环。
- **为什么改**：阶梯首尾相接后"上一档下限"就等于本档上限，越界区间宽度为 0；
  而 1.5× 会让顶档跑到 193.5 Mly/s，直接违反"20 分钟横跨可见宇宙"这条硬标定。
- **影响**：`WarpApproachPlanner` 三个入口的 `ceilingKmPerSecond` 语义统一为
  "本段距离允许的最高速"，缺省 = 顶档上限；`WarpApproachPlannerTest` 的
  "视界只由本段距离上限决定""连续档间上限"两组用例重写。
- **没覆盖的**：`CAPPED_RATIO = 0.999` 的撞上限判据没动；顶档在"预算覆盖不了 D"
  时仍然会提前进入表演（日志写"预算未达成"），这一段没有新的观感结论。

### 2.4 越界后重新锁定：改按"被越过结构"的父级补锁

- **原来的设计**：`adoptTargetWhileTargetless` 用
  `higher(当前档)?.jumpTargetKind` 推下一次该锁什么。
- **新的设计**：`FlightSession` 记 `overshotTargetKind`，补锁时用
  `WarpDescent.parentKindOf(overshotTargetKind)`（行星系 → 星系 → 团）。
- **为什么改**：距离模型下 `JUMP_STELLAR` 的上一档是 `JUMP_SECTOR`，它的
  `jumpTargetKind` 仍是 `PLANETARY_SYSTEM` ⇒ 旧规则会把**刚越过的那颗行星系**重新锁上，
  10 s 窗口再次开启，形成"永远到不了"的循环（模拟器实测三条用例超时）。
- **影响**：`WarpDescent.parentKindOf` 新增；`FlightSessionWarpTest` 的三条越界用例
  恢复通过，帧上限从 1 500 放宽到 3 000（斜坡更长）。
- **没覆盖的**：连续越界两次以上时的补锁层级（现在每越界一次只上跳一级，
  第二次仍从当前记录的 kind 继续上跳，实测未出现死循环）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`throttle-tiers-and-warp.md`](../design/throttle-tiers-and-warp.md) | §2 宇宙参照尺寸；§3 十档速度模型（8 段距离阶梯、精确值、公式、连续无缺口、逼近速度反算）；§4.1 十档状态机；§4.2 硬规则 1–6；§4.3 越界行为；§4.4 斜坡节奏；§4.5.2–§4.5.4 越界补锁 / 多层降档 / 距离升档上限；§10.2 与 §12.2 把"升档是否连续"等旧未决项标为已定 |
| [`navigation.md`](../design/navigation.md) §3.2 | 级别表从"档位 2/3/4 = 三级跃迁"改成"三级视觉构成沿用，档位由距离决定"，并写清为什么改 |
| [`approach-pacing-and-sky-follow.md`](../design/approach-pacing-and-sky-follow.md) §0 / §3.2 / §4.2 / §4.3 | 五条关键判断里的速度与档名；天球跟随的质量分档表（新增"星系内高速档"一行 + 已知缺口）；越界余量来源两次修正；降档表（去空隙、顶档取消 1.5×）；作废"空隙论证" |
| `DebugCommandParser` 帮助文本 | `tier` 的档名列表换成 8 个新档名 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单元测试 | 全量 **1 938 例 0 失败**（含 `ThrottleTierTest` 的"每条航段满杆巡航落在六到六十秒"与"90.868 Gly 恰好 1 200 s"、`WarpDescentTest` 的结构 + 距离双层降档、`FlightSessionTierTest` 的 8 档降档步进） | 模拟器已验证 |
| 模拟器：升档阶梯 | `warp lock chart:group/5064336/g0`（330 kly）→ `lever 1`：`SUBLIGHT → SUPERCRUISE → JUMP_STELLAR → JUMP_SECTOR → JUMP_GALACTIC → JUMP_INTERGALACTIC`，每档约 1.8 s，最后停在 **JUMP_INTERGALACTIC**（330 kly / 60 s = 5.5 kly/s，正好是该档区间） | 模拟器已验证 |
| 模拟器：到站 + 航点降档 | 99.4 s 预算 → 六段逼近（建件 229 ms / 5 574 星）→ `WARP-SKY: 窗口期提交程序化天` → `WARP-WAYPOINT: 到达 PGC 5064336（GALAXY）→ 下一级 星 #2`，同帧 `JUMP_INTERGALACTIC → JUMP_GALACTIC`（`WAYPOINT_DESCENT`），新航段 24 kly / 98.4 s 预算 | 模拟器已验证 |
| 模拟器：顶速标定 | 直接 `tier jump_observable` + `lever 1`：`status` 读数 **7.164e20 km/s = 75.723 Mly/s**，与"90.868 Gly ÷ 1 200 s"一致 | 模拟器已验证 |
| 模拟器：越界补锁 | 10 s 窗口不拉杆 ⇒ 越过行星系后档位回升（`JUMP_GALACTIC → JUMP_INTERGALACTIC → JUMP_GROUP`），未重锁同一颗星（修前会无限循环） | 模拟器已验证 |

## 5. 未决问题

1. **天球跟随的烘焙质量没跟上新档位**（已写进 `approach-pacing-and-sky-follow.md` §3.2）：
   同一颗星系内的 24 kly 航段会落在 `JUMP_GALACTIC`（620 ly/s），0.3 kpc 阈值 **0.48 s**
   就跨一次，而重烘恒用 128×64 / 64 步的 **9.3 s** ⇒ 窗外天图会落后好几秒。
   设计稿预留了"高速档降到 48×24 / 24 步 ≈ 0.5 s"，**代码还没接**。
   触发条件是"当前档位 ≥ `JUMP_SECTOR` 且仍在星系内"，需要组合根把档位喂给烘焙请求。
2. **`JUMP_OBSERVABLE` 在正常玩法里很难被自然触发**：需要 > 436 Mly 的航段
   （星表最远目标约 45 Gly ⇒ 一定会选顶档，但只有"锁最远那几个星系"才会跑到）。
   要不要在 45 Gly 上加一个"手动选顶档"的产品入口，待定。
3. **比值 10.4077 的手感没调过**：真机上"每档约 1.8 s 斜坡"是否偏快、档间冲击是否够，
   要在真机上听 / 看过再定；它是逐档常量，改起来只是改表。

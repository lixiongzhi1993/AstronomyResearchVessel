# 修改报告：抵达表演里的层级改为「抵达帧定档」

- 日期：2026-11-30
- 触发：自查发现（[BUG-0208](../bugs/BUG-0208-assembly-window-never-opens-on-real-warp.md)）+ 负责人选型（A / B / C → **A+**）
- 影响面：需求 · 设计（§6.4 / §16）· 代码（`universe` · `tablet`）· 词汇表

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计修正 | 抵达表演 5–10 s 内由泵把主目标从**入场级别**热替换到完整层级（`装配窗口 = 抵达剩余 − 2 s`），尾段 2 s 冻结 | 层级在**到站那一帧**（白闪满盖）**一次定死**，扑面 5 s 全程不换档；扑面结束解档 | BUG-0208 实测：旧窗口的三条前提（主目标在窗外 / 有 5–10 s 窗口 / 换件由泵执行）一条都不成立 |
| 2 | 代码删除 | `ArrivalAssembly`（状态机 + 抑制降档 / 冻结 / 失败回退三支）+ `ArrivalAssemblyTest` 10 例 | 全删；`RenderTierFrameInput.arrivalSecondsLeft` 一并删除 | 同上 |
| 3 | 代码新增 | — | `universe/ArrivalTierPin.kt`（`pin` / `tierFor` / `advance` / `release` / `describe`）+ `RenderTierPump.pinArrivalTarget` / `releaseArrivalPin` | 同上 |
| 4 | 行为 | `ASSEMBLY:` 在真实到站上 0 行 | 到站一行 `定档`、扑面结束一行 `解档`；`render tiers status` 增 `抵达定档=` | 模拟器实测（§4） |
| 5 | 名词 | 「装配窗口」= 表演内热替换的时间窗 | 「抵达帧定档」（旧称装配窗口，已删除） | `glossary.mdc` §三条硬规矩 |
| 6 | 设计扩展（同日第二轮） | 定档只作用于**一个 id**（中心天体） | 定档名单改成**多目标**：中心天体必修 + 「扑面里会跨档、且终态角色 ≠ `AMBIENT`」的伴星，上限 6 个 | §5.2 实测：伴星 c 0.227°→1.25° 在扑面里跨档；伴星 b 终态离轴 52°（`AMBIENT`）钉了反而可见降档 |

## 2. 每条变更的展开

### 2.1 抵达表演里的层级改由「抵达帧定档」决定

- **原来的设计**（`docs/design/render-target-tiers-and-leg-pacing.md` 旧 §6.4 / §16.3，现已重写）：
  `ARRIVE` 第一帧开窗 → 窗口内计划 = 分类结果、主目标只升不降 → `剩余 ≤ 2 s + 1 帧` 冻结到"上一帧已画层级"。
- **新的设计**（现行 §16）：
  - 到站帧（`WarpApproachRig` 的 `STREAK_FLASH → SKY_SWAP`，`flashCover = 1.0`）由组合根调
    `pinArrivalTarget(中心天体 id, 扑面终点角径, 5.0 s)`；
  - 终点角径 = `asin(中心天体半径 / SystemSkyLayout.arrivalDistanceAu)`，**不是**本帧角径
    （本帧天体摆在扑面起点，恒星半角约 0.05°，按它分类只会得到贴片）；
  - 判档与常规分级同一套上限（`RenderTiers.resolve` + `pipelineCeiling` 取严），**不走滞回**；
  - `RenderTierPump.update` 每帧把该 id 的层级覆写为定档值，滞回起点归位；
  - 扑面结束 / 跃迁中断 / 到期三种解档出口；解档是**无感**的（终态分类值 == 定档值）。
- **为什么改**：
  1. 旧窗口在真实跃迁上从没开过（BUG-0208）：到站前一帧主目标不在候选表里，`primaryId = null`；
  2. 即使开出来，它管的那 5–10 s 也不是"换件危险区"——真正的换件由 `WarpApproachRig` 在白闪里做；
  3. 真正需要锁的是**到站后的 5 s 扑面**：天体从远点摆到落点，主星角径从 0.05° 涨到 30°，
     按本帧分类会一路换档（"纸板长成真球"）。
- **影响**：
  - `ArrivalAssembly.kt` / `ArrivalAssemblyTest.kt` 删除；`RenderTierFrameInput.arrivalSecondsLeft` 删除；
  - `PortholeEditorHost`：`showArrivalOf` 定档、`advanceArrivalApproach` 结束解档、`showVoidExitOf` 出系解档；
  - 日志 `ASSEMBLY: 忽略降级` 改为 `PACE-DEGRADE: 忽略降级`（装配窗口已不存在，前缀不能再借用）；
  - 设计文档 §16 整节重写；§6.4 加作废横幅；词汇表三条重写。
- **没覆盖的**（第一轮时的状态，第二轮已补，见 2.3）：
  - ~~定档只作用于**一个 id**（中心天体）~~ —— 第二轮扩成多目标。
  - `LegPacing.arrivalSecondsLeft` / `assemblyWindowSecondsLeft` 与 `PACE` 的 `装配窗口=` 读数**保留**：
    它们是节奏侧的事实（飞行段预算 / 抵达段倒计时），只是渲染侧不再消费。要不要一起清理另开一项。
  - 真机、多窗未验。

### 2.3 定档扩到伴星：按「会不会跨档 + 终态可不可见」选目标

- **原来的设计**：`ArrivalTierPin` 只记一个 `pinnedId`（中心天体），其余天体按常规分级。
- **新的设计**：
  - 到站帧先按终态（`SystemSkyLayout.observerDistanceAu`）算一遍每个天体的**终态角径**与**终态角色**
    （用 `RenderTargetClassifier.classify(…, forward = centerDirection)`）；
  - `ArrivalPinPlanner.plan` 选人：中心天体必修；伴星只有在
    `tier(起点角径) != tier(终点角径)` **且** 终态角色 ≠ `AMBIENT` 时才进名单；
  - 排序：中心天体优先，其余按终态角径从大到小；`MAX_PINNED_BODIES = 6`，超额的记 `跳过=` 打日志；
  - 泵侧 `ArrivalTierPin` 从单 id 改为 `LinkedHashMap<String, RenderTier>`，每帧整体覆写。
- **为什么改**：400 个程序化系统里有 **41%** 的伴星在 5 s 扑面里跨档（例：`BLOB 0.066° → LOW 3.658°`），
  不钉就是「纸板长成真球」的同一形态，只是发生在伴星身上。
- **为什么必须加「终态可见」这条**：第一版把 `chart:group/186/g0/s1 b`（终态 2.36°、离轴 52°）
  钉成低模，解档那一帧立刻 `低模→光斑 原因=角色上限背景` —— 白建一次模型，还在视野边缘可见地掉一档。
  终态角色是 `AMBIENT` 说明这颗天体到头来只是背景，钉它没有任何收益。
- **影响**：
  - `ArrivalTierPin.kt` 新增 `ArrivalBodyAngles` / `ArrivalPinRequest` / `ArrivalPinPlan` / `ArrivalPinPlanner`；
  - `RenderTierPump.pinArrivalTargets(...)` 取代单目标入口；`describe()` 的 `抵达定档=` 增伴星计数；
  - `PortholeEditorHost.showArrivalOf` 多算一次终态分类（用 `observerDistanceAu` 的天体表）；
  - 新增 `ArrivalPinPlannerTest`（5 例）与 `RenderTierPumpTest.定档覆盖会跨档的伴星`。
- **没覆盖的**：上限 6 之外的跨档伴星仍按常规分级；伴星定档的空白预算影响未测；
  终态角色用的是「船头对准中心方向」这一条假设（与到站构图一致），换构图需重算。

### 2.2 名词：装配窗口 → 抵达帧定档

- 旧名「装配窗口」指一个**时间区间**，新机制没有区间（只有一个帧），继续用旧名会让人以为"窗内还能换"。
- 词汇表处理：新增「抵达帧定档」（旧称指向装配窗口）；「换件」定义改为"到站帧那一次定档"；
  「装配窗口冻结」标为已删除并指向 BUG-0208。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/render-target-tiers-and-leg-pacing.md` | §16 整节重写为「抵达帧定档」（含实测日志）；§6.4 加作废横幅；§2 名词、§1 P2 判据、§9 探针、§10 落地步骤、§15 未覆盖第 5 条同步改词 |
| `docs/glossary.md` | 「抵达帧定档」新增；「换件」重定义；「装配窗口冻结」标删除 |
| `docs/bugs/BUG-0208-…md` | 状态改「已修复（方案 A+）」；§4 修复、§5 验证（含实测原文）、§6 复测清单、§7 教训第 4 条、§9 未决 全部重写 |
| `docs/bugs/README.md` | 索引表该行状态 / 回归锁更新 |
| `docs/changes/README.md` | 本报告一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest` 全量 | 4516 例 / 0 失败（含新增 3 例：定档不随本帧角径换档 / 到期交回 / 解档幂等） | 已验证（JVM） |
| 模拟器真实跃迁到 Sol（330 kly） | `ASSEMBLY: 定档 主=太阳 档=低模 依据=扑面终点 30.00°`；太阳唯一换档 `光斑→低模` 落在到站帧；扑面 5 s 内 0 条 `TIER-SWITCH`；`解档 保持=低模` 与同帧 `RENDER-TARGET` 一致 | `模拟器已验证` |
| 模拟器到中子星系 | 定档 `贴片`，与终态一致（0.69° 小角径） | `模拟器已验证` |
| 模拟器正对照 `chart:group/1047/g0/s1`（2026-11-30 10:54） | `定档 伴=… c 档=贴片 依据=扑面终点 1.25°`；扑面 5 s 内无 c 的 `TIER-SWITCH`；`解档 … 伴=1` 后无换档 | `模拟器已验证` |
| 模拟器负对照 `chart:group/186/g0/s1`（2026-11-30 10:52） | 伴星 b 终态离轴 52°（`AMBIENT`）⇒ **不进名单**：`定档` 无伴行、`解档 … 伴=0`；解档那一帧按终态角径升到光斑（升级，非降档 pop） | `模拟器已验证` |
| 真机 / 多窗 | 未做 | 未验证 |

实测原文见 [方案 §16.9](../design/render-target-tiers-and-leg-pacing.md) 与 [BUG-0208 §5](../bugs/BUG-0208-assembly-window-never-opens-on-real-warp.md)。

## 5. 未决问题

1. ~~**定档要不要覆盖行星**~~ —— **已覆盖**（2026-11-30 第二轮）：只钉「会跨档 + 终态可见」的伴星，
   上限 6 个。剩下的边界是「终态 `AMBIENT` 的跨档伴星」：故意不钉，解档那一帧会有一次按终态角径
   的**升级**（光点→光斑），发生在视野外。若将来真机观感上仍觉得刺眼，再考虑「解档前 0.5 s 淡入」。
2. **`PACE` 的 `装配窗口=` 读数**是否改名或删除：它现在只是"抵达剩余 − 2 s"，与渲染无关。
3. **旧 `arrivalSecondsLeft` 字段**已从 `RenderTierFrameInput` 删除，`LegPacing` 侧的同名字段仍在——
   两侧同名不同义（一个是"节奏事实"，一个是"已删除的窗口输入"），是否统一命名待定。

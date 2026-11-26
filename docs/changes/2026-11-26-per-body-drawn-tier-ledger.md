# 修改报告：逐天体实际档位账本 + 分级装载真正接线

- 日期：2026-11-26
- 触发：方案 [`render-target-tiers-and-leg-pacing.md`](../design/render-target-tiers-and-leg-pacing.md) §15.3 S3 / S7 的最后一项（"逐天体拆档"是 `buildsPerTier` 改回 `true` 的最后一里）
- 影响面：设计要求（就位事件的来源口径）· 代码（`porthole`、`universe`、`tablet`）· 探针（`render tiers status`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计落地 | 分级装载只有"这一层里有没有东西"，没有逐天体答案；`reportDrawn` 只在"数据层就绪 + 主目标"时被调一次，且报的是**计划层级** | `PortholeSpace` 每帧产出**逐天体实际档位** `drawnTierPlan`（`WORLD`/`SHELL`/`PROXY`/`LOW`/`PLATE`），组合根逐天体转发给 `reportDrawn` | 方案 §8.1「就位必须来自真实建件」 |
| 2 | 新增失败通道 | 建件失败只在 `PortholeSpace` 里打一行日志，流水线不知道 | 新增 `failedTierPlan`（`天体 id → 原本要建的层级`），只由**真的去建了**的那一处记账；组合根转 `reportFailed`（同一失败只报一次） | 方案 §8.2 第 4 条「失败立刻降级」 |
| 3 | 开关翻转 | `RenderTierPump(buildsPerTier = false)` | `true`；队列每帧 `advance`，`就位=N 在建=0` 与账本一致 | §15.3 S7 的前提已满足 |
| 4 | 抵达门口径 | `isPrimaryArrivalReady() ?: arrivalBodyPreload.isReadyForGate(...)` | **只问数据层**（`ArrivalBodyPreload`）；泵的就位事件留给装配窗口 | 跃迁途中窗外是出发系统，目的地不在逐天体表里（见 §2.3） |
| 5 | 探针 | `render tiers status` 只有"就位/在建/排队/失败" | 追加 `实际=N[低模=x 贴片=y …]` | 逐天体分档唯一能从日志读到的证据 |

## 2. 每条变更的展开

### 2.1 逐天体账本（`drawnTierPlan`）

- **原来的设计**：`PortholeSpace` 只有"天体层建好了没有"这一个粗粒度事实。抵达门问的是**主目标那一颗**，
  而一个天体可能被五条互斥路径画出来（T2 窗面 / T3 地形 / 圆面 / 球面代理 / impostor 合批）。
  不逐天体记账就只能回答"这一层里有没有东西"，于是"别人画好了"会被当成"它画好了"。
- **新的设计**：`PortholeSpace` 在两处天体层刷新（`updateCruiseSkyBodies` / `showSkyBodies`）里，
  由**真正选画法的那几处**写 `drawnTierPlan`：
  - `WORLD`：T3 真几何地形接管；
  - `SHELL`：T2 窗面接管；
  - `PROXY`：球面代理且**物理**半角 ≥ 12°；
  - `LOW`：球面代理且物理半角 < 12°（低模球），或中心天体真球；
  - `PLATE`：离屏圆面或 impostor 合批里的四边形。
  表里**没有**某个天体 = 这一帧它一个实体都没有。键是 `bodyId ?: label`，与分级流水的目标 id 同源。
- **为什么不拆实体**：impostor 合批是刻意的（15 张四边形、4 个顶点一张，不值得 15 个实体 + 15 份材质）。
  这一轮拆的是**记账**，不是实体生命周期 —— 后者只有在"每颗天体独立建 / 独立销毁"真的有收益时才该做。
- **为什么失败要单独一张表**：只看"计划 ≠ 实际"分不出"注视锥外本来就不画"和"建件失败"。
  前者报失败会把入场级别无故降掉（`planet 5` 的其余 14 颗就属于前者）。

### 2.2 分级装载接线（`buildsPerTier = true`）

- **原来的设计**：队列不进任务，理由是"按层建件器不存在 ⇒ 永远等不到回调 ⇒ `BUILDING` 永久停留 ⇒
  `isPrimaryArrivalReady()` 恒 `false` ⇒ 抵达门被判'未就位'"（P1 回归，2026-11-26 上午实测）。
- **新的设计**：建件仍然发生在 `PortholeSpace` 的同步刷新里（与计划同一帧），
  `LoadPipeline.advance` 返回的 `started` 只用于**预算记账与排队顺序**，不另起异步建件器。
  就位回调由 §2.1 的账本每帧转发（同一档每帧都报，把状态稳定在 `READY`；只有换档时清失败记录）。
- **没覆盖的**：装配窗口里逐天体升档 / 降级（`PROXY → SHELL` 等）还没有消费者；
  那是下一轮，接口（`reportDrawn` / `isArrivalReady` / `degradePrimaryArrivalTier`）已经就位。

### 2.3 抵达门为什么仍然问数据层

`setLegLoadReadyProbe` 回答的是"**目的地**装好了没有"。跃迁途中窗外仍是**出发**系统，
目的地在 `drawnTierPlan` 里根本不存在：

- 问泵 ⇒ 永远是 `false`，装载段卡死（旧 bug 的另一种形态）；
- 不问 id 只问"当前主目标" ⇒ 出发系统里某颗已经画好的天体被当成"目的地已就位"，提前开门。

所以这一问继续问 `ArrivalBodyPreload`（与改动前逐字相同）；泵的就位事件服务的是**装配窗口**。

### 2.4 探针

`render tiers status` 追加 `实际=N[...]`，按层级聚合计数（例：`实际=15[贴片=14 低模=1]`）。
没有这一行，"就位=N"分不出这 15 颗分别画到了哪一档，也就无法证明低模球真的接管了。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`design/render-target-tiers-and-leg-pacing.md`](../design/render-target-tiers-and-leg-pacing.md) | §15.3 S3 / S4 / S7 改写为"已接线"；§15.4 删掉已完成的"逐天体拆档"、补"装配窗口热替换"；新增 §15.5.3 验证读数 |
| [`changes/README.md`](README.md) | 加一行索引 |
| [`handover/handoff-2026-11-26.md`](../handover/handoff-2026-11-26.md) | §13 本轮增补 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest` | 421 套件 / 4 011 例 / 0 失败 | JVM 已验证 |
| `render tiers status`（`planet 5`） | `实际=15[贴片=14 低模=1]`，阋神星走 L4 低模球、其余 14 颗在合批里 | 模拟器已验证 |
| `render tiers status`（抵达太阳） | `主=太阳(低模 θ_phys=34.78°…)` + `TIER-SWITCH: 太阳 光点→低模`，同一份账 `低模=1` | 模拟器已验证 |
| `render tiers off` / `on` | `off` → `实际=15[贴片=15]`（圆面接管）且泵输出空表；`on` 恢复 | 模拟器已验证 |
| 队列状态 | 三个场景都是 `就位=1…2 在建=0 排队=0 失败=0`（旧状态：就位=0 在建=1 持续 32 s） | 模拟器已验证 |
| 真实航段 | 星系群跃迁（`chart:group/10123`）与回到 `Sol` 两段都 `PACE: 本段完成`，到站进系统 `天体=15` | 模拟器已验证 |
| 失败误报 | 两次摆位 + 两段航段 `LOAD-DEGRADE` / `LOAD-STAGE` 0 行 | 模拟器已验证 |
| 帧率 | 同一机位 `res`：`off` 23.6 fps / `on` **28.2 fps**（p95 50 ms）—— 差异在模拟器抖动内 | 模拟器已验证 |
| 真机 | 未验证 | 未验证 |

## 5. 未决问题

1. **装配窗口的消费者**：抵达表演期间按天体升档 / 降级（`PROXY → SHELL`）要先定"谁在什么时刻做决定"
   （泵自己按窗口推进，还是表演脚本逐步请求），本轮只把事实接出来，不做决定。
2. **逐天体实体化**：若将来出现"每颗天体独立可见性 / 独立材质"的硬需求（例如逐天体淡入），
   再把 impostor 合批拆成按天体实体；当前没有收益，拆了只是多 15 个实体。
3. **`render tiers status` 的层级名是否要在 `help` 里解释**（`低模` / `贴片` 等）：目前只在
   `RenderTier.titleZh` 里定义，读数使用者需要知道它对应 `LOW` / `PLATE`。

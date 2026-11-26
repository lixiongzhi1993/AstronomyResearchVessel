# 修改报告：渲染目标分级与航段节奏方案落地（第 4–7 步）+ 三处实施修正

- 日期：2026-11-26
- 触发：负责人「先实施上面制定的 render-target-tiers-and-leg-pacing.md 方案，实施完成后统一验证」
- 影响面：**实现**（`universe` / `warp` / `flight` / `porthole` / `debug` / 组合根）、**设计**（方案 §15 补实施记录与阈值对照表）、**调试指令**（新增 `render tiers` 族）
- 设计正文：[`../design/render-target-tiers-and-leg-pacing.md`](../design/render-target-tiers-and-leg-pacing.md) §15

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 实现（第 4 步） | 抵达段与飞行段混在一个耗时里；装载超时无上限 | `warp/LegPacing.kt`：抵达段**不可压缩**，超时 `Δ` 只压飞行段并按 `v_max` 反算可压量，压到 30 s 地板置标记；`loadWaitCap = clamp(3×L+20, 30, 120)`；装载段速度钉 `v_min`、距离不够提前让渡 | 方案 §6 / §7 |
| 2 | 实现（第 5 步） | 档位由写死 60 s 的 `tierForDistance` 选 | 选档由 `v_avg = D/(L+F+A)` 反推（`tierForBudget`），`tierForDistance` 仅作 `null` 兜底；装载探针改为按 `(阶段, 入场级别)` 回答 | 方案 §6.5 / R6 |
| 3 | 实现（第 6 步） | 无分级编排 | 新增 `universe/RenderTierPump.kt`（纯 Kotlin）：每帧分类 → 四条上限 → 装载队列 → 探针；组合根只做取样与落日志，`ST/renderTiers` 单独切片 | 方案 §10 第 6 步 |
| 4 | 实现（第 6 步） | 无迁移开关 | 新增调试指令 `render tiers on\|off\|auto\|status`；`off` 输出空表并立刻清掉渲染侧计划 | 方案 R18 |
| 5 | 实现（第 7 步） | 中心天体"真球 or 纸板"按写死 2° | 改由**分级层级**判（`LOW` 及以上 = 真球），分级关闭时退回 2° | 方案 §10 第 7 步 |
| 6 | **修正 A** | 方案要求队列开建后由建件器回调就位 | 按层建件器不存在 ⇒ 队列永久 `BUILDING`、抵达门被永久判"未就位" | 模拟器实测，见 §2.1 |
| 7 | **修正 B** | 方案写作 `render tiers status` | 只认裸发；`status` 被拒 | 模拟器实敲，见 §2.2 |
| 8 | **修正 C** | 探针只打主 / 次 / 背景 | 显著目标没打，读数对不上账 | 模拟器读数，见 §2.3 |
| 9 | 实现（阈值口径） | 只有显示半角 | `SkyBody` 增 `physicalHalfAngleDegrees`，到站与超巡两条生产路径都填；判层级用物理值（R1 落地） | 方案 R1 |

## 2. 每条变更的展开

### 2.1 修正 A：分级装载队列在按层建件器存在之前**不进任务**（`buildsPerTier = false`）

- **原来的设计**：§8.2 规定队列开建后由建件器回调 `onReady` / `onFailed`；抵达表演只要求"入场级别"就位。
- **新的设计**：`RenderTierPump` 增加构造参数 `buildsPerTier`，组合根传 `false`。为 `false` 时：
  分类与层级**照常输出**（`PortholeSpace` 仍按计划画）；**不进队列**；`isArrivalReady` / `isPrimaryArrivalReady` /
  `degradePrimaryArrivalTier` 一律回答 `null` / 不做事 ⇒ 抵达门退回数据层（`ArrivalBodyPreload`）；
  `describe()` 打印「装载=未接线（就位由数据层回答）」。
- **为什么改**（模拟器实测，2026-11-26 12:0x）：`render tiers status` 连续 32 s 打
  「装载 就位=0 在建=1 排队=0 失败=0」——`LoadPipeline.advance()` 把项置成 `BUILDING` 后只等回调，
  而 §15.3 S3 已记"按层建件路径未实现"，没有人会回调。由此 `isPrimaryArrivalReady()` 恒为 `false`，
  `setLegLoadReadyProbe` 取到的就是 `false`（`?:` 兜底拿不到），**抵达表演被永久判成未就位**。
  这不是"暂时慢"，是 P1 级别的判定错误。
- **影响**：`RenderTierPumpTest` 新增 1 例锁（未接线时分级照常 / 就位 `null` / `reportDrawn` 不改变状态 /
  读数含"未接线"）；其余 6 例走默认 `true` 不受影响。
- **没覆盖的**：`LOW` 低模球与逐天体拆档（S3）；接线完成后把参数改回 `true` 即可，调用方不动。

### 2.2 修正 B：`render tiers status` 必须被接受

- **原来的设计**：§10 / §13 R18 的读数写法是 `render tiers status`。
- **新的设计**：`on` / `off` / `auto` 之外接受 `status` / `读` / `状态`（等价于裸发），并把该行写进 `help`。
- **为什么改**：实敲 `render tiers status` 被拒（"只接受 on / off / auto"）。本项目其它读数指令
  （`tier status` / `log status` / `shipops status`）都是这个写法，少这一个词就会出现"照着别处的习惯敲，结果被拒"。
- **影响**：`DebugCommandParser.parseRenderTiers` + 帮助文本；`render tier`（单数，活跃度档）语义不变。

### 2.3 修正 C：`RENDER-TARGET` 与 `render tiers status` 必须能对上账

- **原来的设计**：探针只要求打主 / 次 / 背景。
- **新的设计**：补 `显著=<id>(层级 θ_phys θ_disp 视线)`；`describe()` 打「本帧=N(累计=M) 主 / 显著 / 次 / 背景」。
- **为什么改**：实测开局太阳系是「本帧=15 / 主=无 / 次=0 / 背景=14」，差的那一名是 `SALIENT`。
  只差一个字段，读数就会被当成"分类漏了一个"去查。
- **影响**：只改探针文本与计数；分类逻辑不变。

### 2.4 第 7 步只接"中心天体真球 vs 纸板"，不改四段既有阈值

`PortholeSpace` 现在的两条路径是"合并 impostor 网格"与"中心天体真球"。`renderTierPlan` 只接进
`shouldDrawCenterBodyAsSphere()`（`LOW` 及以上 = 真球），其余四段（`PLATE` 到 12°、T2 从 27.7° 起、
显示下限、星点层未接管）**不动**——阈值对照表见方案 §15.2，结论是"目标态阈值不能直接抄进渲染器"。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/render-target-tiers-and-leg-pacing.md` | 新增 §15 实施记录：15.1 已落地（含测试计数）、15.2 阈值对照表、15.3 偏差 S1–S9、15.4 没覆盖的、15.5 统一验证 |
| `docs/index/modules.md` | 新增「渲染目标分级（七档 + 分级装载）」一行（跨包链路 + 探针词） |
| `docs/handover/handoff-2026-11-26.md` | 新增 §10 本轮增补（变更 / 验证 / 未完成 / 注意事项） |
| `docs/changes/README.md` | 本报告一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `.\gradlew.bat :app:testDebugUnitTest` | 420 套件 / 4004 例 / 0 失败 / 1 跳过 | JVM 已验证 |
| `.\gradlew.bat :app:assembleDebug` | BUILD SUCCESSFUL，装进 `emulator-5554` | 模拟器已验证 |
| `python tools/index/build_index.py --check` | 退出码 0 | — |
| `render tiers status` | 一行读数自洽：`本帧=15(累计=15) 主=无 显著=1 次=0 背景=14 · 装载=未接线` | 模拟器已验证 |
| `RENDER-TARGET` | `显著=阋神星(低模 θ_phys=5.00° θ_disp=5.00° 视线=4.9°)`，5° 落在 `LOW` 与方案表一致 | 模拟器已验证 |
| `render tiers off` / `on` | 关后 `模式=off 本帧=0`、渲染侧退回旧阈值；开后恢复 | 模拟器已验证 |
| 画面 A/B（30° 到站、静止） | 开↔关平均差 **1.876**（>8 占 9.08%）／同态两帧 **1.445**（6.83%）⇒ 差在噪声内，没有换脸 | 模拟器已验证 |
| 真实跃迁航段的 `PACE` 三段时间 | 只有 JVM 用例，没有跑一轮真实航段 | 未验证 |
| 真机 | 未接设备 | 未验证 |

## 5. 未决问题

1. **按层建件器**（`LOW` 低模球 + 逐天体拆档）是让 `buildsPerTier` 改回 `true` 的唯一前置；
   在此之前"分级装载"只有判定没有执行。前置还有一条：`PortholeSpace` 的 impostor 是**一份实体装全部天体**。
2. **`PLATE` 上限 12° → 2°** 与 **T1 深度压缩 27.7° → 60°** 各自要单独 A/B，都会改变观感，不能合并做。
3. **星点层接管 `POINT` / `BLOB`**：不接管时天体投影仍靠 impostor 兜底，否则远星会从画面消失。
4. **画面判据**：本轮 A/B 只能证明"开关不改变画面"，不能证明"每档都画对了"——后者要等低模球落地后按档拍。

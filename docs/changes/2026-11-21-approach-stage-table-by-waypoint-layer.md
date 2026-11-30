# 修改报告：抵达演出的段表按「本段会不会换天」分两套

- 日期：2026-11-21
- 触发：用户看录像反馈「跃迁途中经历 2 次星系模型快速接近，第二次切天空背景球」
  （[BUG-0159](../bugs/BUG-0159-warp-two-leg-approach-duplicated.md) §1），并在 2026-11-21 选定方向 1
- 影响面：设计（抵达演出的段表）· 代码（`warp/WarpApproachTimeline`、`universe/adapter/WarpApproachRig`、`tablet/PortholeEditorHost`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计：段表 | 六段固定：光点 → 光斑遮挡 → 模型显现 → 贴脸 → 拉线闪白 → 换天，**每一站都播完** | ④⑤⑥（贴脸 / 拉线闪白 / 换天）只在**本段真的会换天**时播；不换天的到站走新的 `PASS_THROUGH`（过站）：模型停在显形距离，不贴脸、不白闪、不换天 | 用户 2026-11-21 选择方向 1（「团这一站只播到模型显现」） |
| 2 | 设计：判据 | 无（段表与换天无关） | 判据复用 `WarpSkyHandoff.decide` 的 `destinationGalaxyId`：非空 = 落点在星系内 = 本段会换天 | 同一条量必须是"换不换天"的唯一定义，否则段表与换天会各说各话 |
| 3 | 可观测性 | 只能数 `段=` 序列反推 | 每次段表切换写一行 `WARP-APPROACH: 段表=含换天 / 过站 …` | 复测判据要能一指到底 |

## 2. 每条变更的展开

### 2.1 段表分两套

- **原来的设计**：[`galaxy-model-and-approach.md`](../design/galaxy-model-and-approach.md) §3「逼近序列（六段）」——
  `WarpApproachTimeline` 的六段边界（10 / 6 / 3 / 2.4 / 0.6 / 0.05 s）与目标层级无关，
  团航点与星系航点播**完全相同**的一套段。
- **新的设计**：

  | 段的来源 | 10.0 → 6.0 | 6.0 → 3.0 | 3.0 → 2.4 | 2.4 → 0 |
  | --- | --- | --- | --- | --- |
  | 会换天 | 光点 | 光斑遮挡 | 模型显现 | 贴脸 → 拉线闪白 → 换天 |
  | 不换天 | 光点 | 光斑遮挡 | 模型显现 | **过站**：模型停在 9.2 m，白闪恒 0，`skySwapDue` 恒 `false` |

  - 新段名 `WarpApproachStage.PASS_THROUGH`（日志中文名「过站」）；
  - 不换天时 `modelDistanceM` 恒为 `MODEL_REVEAL_DISTANCE_M`（9.2 m）、`modelStretch = 1`、
    `modelExposure = NORMAL_EXPOSURE`、`flashCover = 0`；
  - 5 s 短表演仍按比例缩放（显形结束 = 1.2 s，之后全是过站）。
- **为什么改**：换天只挂在「进入星系内」这一层，团航点根本不换天。原来的团航点照播
  「贴脸 + 拉线 + 白闪」，玩家看到白光一闪、天空和窗外结构却什么都没变 ——
  与"同一次抵达的重播"在画面上无法区分，这就是 BUG-0159 的可观察现象。
- **影响**：
  - `warp/WarpApproachTimeline`：`stageOf` / `visualAt` 增加 `endsWithSkySwap` 入参（默认 `true`，既有调用不变）；
  - `universe/adapter/WarpApproachRig.advance`：同样透传该入参；
  - `tablet/PortholeEditorHost.advanceWarpApproach`：传 `destinationGalaxyId != null`，并在段表变化时打一行日志。
- **没覆盖的**：
  - 团航段末尾**模型是被下一段 `prepare(新 id)` 收走的，没有淡出**：19° 的星系盘会直接消失，
    下一段从「光点」重新开始。这条在模拟器上未做视觉判定（见 §4），
    若真机上这一下太跳，应在 `PASS_THROUGH` 末段加一次收束（例如角径收到 6° 再隐身）；
  - **星系内行星系航段**仍按"会换天"播白闪，但天图已绑好、`commit` 被挡掉 ⇒ 又是"白闪却无可见变化"。
    它不属于本记录的"两次抵达"，按同一条判据收紧留给后续。

### 2.2 判据复用 `destinationGalaxyId`

- **原来的设计**：无对应概念 —— 段表拿不到"本段会不会换天"。
- **新的设计**：`PortholeEditorHost.advanceWarpApproach` 里 `endsWithSkySwap = destinationGalaxyId != null`。
  `destinationGalaxyIdOf(target)` 只对 `GALAXY` / `PLANETARY_SYSTEM` 返回非空，而
  `WarpSkyHandoff.decide` 的 `needsProcedural` 正是"该值非空且不是母星系"。
- **为什么改**：判据必须是同一个量，不能"段表用一个近似、换天用另一个"。
- **影响**：无新增状态；`demo`（`galaxy approach` 演示）的 `destinationGalaxyId` 是演示 id（非空），
  所以演示仍是完整六段 —— 演示的用途就是看白闪。
- **没覆盖的**：母星系（`HomeGalaxy.ID`）落点会让 `needsProcedural = false`（不换天），
  但段表仍判"会换天"。那一路由"窗外剖面从程序化切回全景贴图"的闪光承担，
  属于既有语义，本次不动。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`galaxy-model-and-approach.md`](../design/galaxy-model-and-approach.md) | §3 加「3.2 段表按本段会不会换天分两套」；团航段那条旧说明（"没有模型"）改为现状 + 指向 §3.2；原 3.2 顺延为 3.3 |
| [`BUG-0159-warp-two-leg-approach-duplicated.md`](../bugs/BUG-0159-warp-two-leg-approach-duplicated.md) | 状态、修复、验证、复测清单、未决 |
| [`docs/bugs/README.md`](../bugs/README.md) | BUG-0159 的症状表与索引表该行 |
| [`approach-pacing-and-sky-follow.md`](../design/approach-pacing-and-sky-follow.md) | 未改（那段讲逼近速度预算，不涉及段表） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 单测 | `WarpApproachTimelineTest` 新增 4 例；全量 289 套 / 2825 例 0 失败 | `模拟器已验证`（纯函数，JVM） |
| 模拟器日志（团航点） | `段表=过站（显形后不贴脸、不白闪）目标=chart:group/10009` → `段=光点` → `段=光斑遮挡` → `段=模型显现` → `段=过站`；无 `贴脸` / `拉线闪白` / `换天` / `WARP-SKY` | `模拟器已验证` |
| 模拟器日志（星系航点） | 同一趟的下一段：`段表=含换天…目标=chart:group/10009/g0` → 光点 → 光斑 → 显形 → 贴脸 → 拉线闪白 → 换天 + `WARP-SKY: 窗口期提交程序化天` **1 次** | `模拟器已验证` |
| 人眼观感 | **未做**（模拟器 Stage 帧循环在头姿静止时约 1 Hz，KB C31；本轮的判据是日志序列） | `未验证` |

## 5. 未决问题

- 过站末段模型"直接消失"要不要补一次收束（角径收到 6° 再隐身）—— 需要真机观感判断；
- 星系内行星系航段的白闪与"无可见变化"要不要一并按本条收紧；
- 真机上两段演出的时间间隔（约 10–80 s，取决于航段预算）是否仍会被读成"重播"。

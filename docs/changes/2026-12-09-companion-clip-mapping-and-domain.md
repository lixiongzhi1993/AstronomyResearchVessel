# 修改报告：蜂鸟片段映射换成现行资产 + 行为领域落地

- 日期：2026-12-09
- 触发：资产换成 Animal Animator 摄影测量件（`hummingbird_aa_v2.glb`）；设计 §8 仍按已废弃的 vinish 件写
- 影响面：设计（`docs/design/hummingbird-companion.md` §8 / §10.1）· 代码（新增 `companion/`、`companion/adapter/`）· 索引（`docs/index/files.md`、`modules.md`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计修正 | §8 用 `Fly` / `Glide` / `Idle` / `Call` / `Peck` / `Walk` 六段 | 按现行资产的 `01_Hover_Idle_Loop` / `02_Forward_Flight_Loop` / `03_Perched_Idle_Loop` / `04_Takeoff` / `05_Landing` / `06_Flower_Feeding` 重写 | 资产里的 `animations[].name` 实测 |
| 2 | 设计修正 | "栖停待机"只按模式选 `Idle` | **必须同时"停稳"才收翅**，否则一边飞一边收翅 | 收翅片段 + 身体平移 = 画面穿帮 |
| 3 | 设计修正 | "说话"靠 `Call` 片段 | 现行资产上下喙默认张开（`Open Bill`），说话由音量包络 + 朝向表达 | 资产里没有 `Call` |
| 4 | 设计新增 | 无 | 显隐淡入 0.45 s、收起先淡出 0.6 s；`LEAD` 比悬停点再前 0.45 m | 与 0.55 m 悬停点、0.5 s 到位时间配套 |
| 5 | 实现 | 无 `companion` 包 | 新增纯领域 `CompanionSpec` / `CompanionMode` / `CompanionFlight` / `CompanionClips` / `CompanionPilot` 与适配层 `HummingbirdRig`，41 条 JVM 测试 | ADR-0033 |

## 2. 展开

### 2.1 片段映射按现行资产重写

- **原来**：设计 §8 写 `Fly`（10 Hz 振翅）+ `Glide`（长距离滑翔）+ `Call`（栖停说话）+ `Peck`（指认）+ `Walk`（台面挪步）。这六段属于 vinish 件，该件已因羽毛质感不达标被替换。
- **现在**：现行资产只有 6 段，语义是"原地振翅 / 前飞 / 收翅待机 / 起飞 / 降落 / 采蜜"。
  映射口径：

  | 情形 | 片段 | 速率 |
  | --- | --- | --- |
  | 栖停或待机且**已停稳** | `03_Perched_Idle_Loop` | 1.0 |
  | 速度 < 0.15 m/s | `01_Hover_Idle_Loop` | 1.0 |
  | 速度 ≥ 0.15 m/s | `02_Forward_Flight_Loop` | 1.0–1.6（连续，按速度/限速） |

- **为什么**：设计文档里的片段名不是"可选文案"，它是实现的唯一口径。资产换了不重写，代码就会按不存在的名字去播 —— 运行时不报错、画面停在上一帧。
- **影响**：`docs/design/hummingbird-companion.md` §8；新增 `companion/CompanionClip.kt`；`CompanionClipsTest` 把 6 个名字逐字钉住。
- **没覆盖的**：`04_Takeoff` / `05_Landing` / `06_Flower_Feeding` 是"播一次"的片段，需要"播完再切回循环"的调度，本轮没接（`CompanionClips` 只返回循环片段）。因此现在起飞 / 降落都用 `02_Forward_Flight_Loop` 遮盖，**视觉上不区分起降**。

### 2.2 栖停必须"停稳"才收翅

- **原来**：按模式选片段（`PERCH` → `Idle`）。
- **现在**：按"模式 + 是否停稳（`CompanionFlight.arrived`）"共同决定，未停稳时仍按速度播悬停 / 前飞。
- **为什么**：收翅片段没有振翅动作；一边播它一边让容器平移，画面就是"翅膀定住、身体在飘"，比不播片段更糟。
- **影响**：`CompanionClips.forMotion` 的签名带 `settled`；`CompanionPilot` 每帧传入 `arrived` 结果。
- **没覆盖的**：`arrived` 的门槛（1.5 cm / 0.05 m/s）没有按"栖停"单独收紧，栖停时可能在 1.5 cm 内轻微滑动（抖幅度 1.5 cm 的竖直微动已经排除，栖停不叠抖动）。

### 2.3 "说话"不再依赖片段

- **原来**：`Call` 片段循环 + 音量包络驱动 0.8–1.1 倍速。
- **现在**：现行资产是**上下喙默认张开**的标本式模型，没有闭合状态可做口型；"在说话"由音量包络（将来接 `SpatialVoiceSink`）+ 头部朝向表达。
- **为什么**：做不了的口型不如不做；强行按包络切片段会在"张嘴"与"振翅"之间来回跳。
- **影响**：设计 §8 的"栖停说话"一行；`CompanionClips` 因此**没有** `SPEAKING` 状态。
- **没覆盖的**：将来若要口型，需要带闭喙形态的资产或一张 blend shape，属于资产问题，不是映射问题。

### 2.4 新增显隐与引导口径

- **淡入 0.45 s**：略短于"从 0.62 m 待机位飞到 0.55 m 悬停点"的时间（约 0.5 s），所以"淡入完成"与"到位"几乎同时，不会出现"看得见但还在飘"。
- **收起先淡出 0.6 s**：不再原地消失；淡出结束后才隐藏，随后仍按待机位推进（下次召唤从该处出现）。
- **`LEAD` 再前 0.45 m（约 1.0 m）**：引导是"它先飞过去、你跟着走"；上限不进 1.2 m，否则会贴到星图面板与舱壁上。
- **影响**：`CompanionSpec.FADE_SECONDS` / `HIDE_DELAY_SECONDS` / `LEAD_EXTRA_FORWARD_M`；`CompanionPilotTest` 锁"待机不可见 / 唤醒淡入 / 收起先淡出 / 引导更靠前"。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/hummingbird-companion.md` | §8 全表按现行资产重写并加变更提示；§10 P0 关节数 52 → 58；新增 §10.1 进度表（P0 ✅ / P1 🟡 / P2–P4 ⬜） |
| `docs/changes/README.md` | 加一行索引 |
| `docs/index/files.md` | 新增 9 个文件行（`companion/` 6 个、`companion/adapter/` 1 个、测试 3 个） |
| `docs/index/modules.md` | 新增一级包 `companion` 一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `gradlew :app:testDebugUnitTest --tests "com.spacetraveler.companion.*"` | 41 条全绿（运动学 / 片段映射 / 行为编排） | 模拟器已验证（JVM） |
| `gradlew :app:testDebugUnitTest`（全量） | 全绿 | 模拟器已验证（JVM） |
| `python tools/index/build_index.py --check` | 退出码 0 | — |
| 舱内画不画得出蜂鸟 | **未接**：`HummingbirdRig` 还没有在 `PortholeEditorHost` 里实例化 | 未验证 |

## 5. 未决问题

1. **舱内接线**：`PortholeEditorHost` 的帧循环里加 `CompanionPilot.advance` + `HummingbirdRig.place/play`，并加调试指令 `bird spawn/hover/perch/fly/status`；涉及一个 2.7 万行的组合根，需要按 `HostBudgetRules` 的预算走，单独一轮做。
2. **栖停锚点**：`PERCH` 目前与待机位同点（没有"可栖的固定点"）；要在桌面 / 舱壁上栖停，需要先有可信的落点查询（`InteractableSurface` / 房间网格）。
3. **起降片段调度**：`04_Takeoff` / `05_Landing` 需要"播一次再回循环"，否则现在起降外观与平飞一致。
4. **闭喙形态**：要口型就得有 blend shape 或闭喙资产；属资产决策，不是代码问题。

# 修改报告：手势分类、单手状态机与目标锁存

- 日期：2026-12-11
- 触发：开发人员真机实测反馈（原话见下）
- 影响面：需求 · 设计 · 代码（`interaction` / `tablet` / `musicbox` / `avatar`）

> 用户原话：「关于手势动作，根据我的实测，发现场景内物体变多时则响应率急剧下降……
> 首先是分类，各物体吃哪些手势的操作，以及手势触发时如何准确分配到对应的物体。
> 其次是手的状态，玩家只有 2 只手，且同一只手同时只能有一种状态……
> 最后，关于抓握手势的特殊要求：一只手同一时间只能抓握一个物体，并且一旦抓握，
> 在手势变化之前抓握目标不会改变。」

---

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计新增 | 分配层只看"手离谁近"，不区分手势 | 引入 `GestureKind`（GRAB / PINCH / POINT）+ 目标能力表 `accepts` | 用户 2026-12-11 第 1 条 |
| 2 | 设计新增 | 握拳与掐捏是两个独立布尔，可同帧成立 | 一只手一个唯一状态，优先级「掐捏 > 指向 > 握拳」 | 用户 2026-12-11 第 2 条 |
| 3 | 设计新增 | 掐捏与握拳共用一个判定点（握持腔） | 掐捏用指尖接触点 `pinchPointM`（与握持腔差 3.5 cm） | 2026-12-11 真机"点上了却没选中" |
| 4 | 设计新增 | 无"目标锁存"，每帧可换目标 | 单手锁存：手势不变时目标不变；目标失效只放掉、不改抓 | 用户 2026-12-11 第 3 条 |
| 5 | 设计新增 | 捏合只认主手（右手） | 任意一侧捏合都成立，位置取"谁捏用谁的手" | 用户 2026-12-11；实测 `both_hands` |
| 6 | 设计新增 | 四面板 HUD 无条件认领每一次点击 | 有目标才认领；无目标交回世界层 | 读数 `认领=39 丢弃=39（HUD无目标）` |
| 7 | 实现 | 点选唱片用 `HashMap` + 逐颗求距离 | 走 `GestureRouting`（能力过滤 + 广相位 + 单遍最近） | 用户"物体变多响应率下降" |
| 8 | 设计新增 | 成本未定义 | 广相位判据：+200 个远处物体时 `evaluated` 仍为 2 | 同上 |

---

## 2. 每条变更的展开

### 2.1 手势种类与能力表（设计 §4.6）

- **原来的设计**：`docs/design/interaction-arbitration.md` v1 的候选层只有
  `GrabOffer(partId, moduleId, gapM, insideReach)` —— 它描述"手离谁近"，不描述"手在做什么"。
- **新的设计**：候选层增加手势维度。`GestureTarget` 带 `accepts: Set<GestureKind>`，
  分配层先按能力过滤，再按距离取最近。
- **为什么改**：同一只手在同一帧既能被当成"抓握"又能被当成"点击"，谁先读谁赢；
  且物体没有机会声明"我只接受掐捏"。
- **影响**：`interaction/GestureKind.kt`、`interaction/GestureRouting.kt`；
  `MusicBoxSystem` 的唱片目标声明 `GRAB + PINCH`。
- **没覆盖的**：`POINT` 只做了归类，没有消费者（指向类交互尚未设计）。

### 2.2 单手唯一状态（设计 §4.6.2 / §4.7）

- **原来的设计**：`CabinFistKeys` 分别维护 `rightFist` / `leftFist` / `primaryPinch`，
  三者互相独立。调用点自行组合。
- **新的设计**：`GestureKind.resolve(fistHeld, pinching, pointing)` 给出唯一结论；
  `HandGestureLatch` 每只手一份，负责"手势变化 → 重开持有"。
- **为什么改**：握拳与掐捏几何高度相似；握拳键还有 0.25 s 松手保持，
  不加互斥就会出现"掐捏松手 → 整台琴被抓起来"。
- **影响**：`CabinFistKeys`（每侧捏合 / `pinchSide` / `gestureHand`）、`MusicBoxSystem.feedHand`。
- **没覆盖的**：剑指与捏合的互斥仍由 `CabinSword.suppressesPointer` 在组合根筛一次（既有机制）。

### 2.3 掐捏接触点（设计 §4.6.1）

- **原来的设计**：`feedHand(palmStageM, ...)` 只有握持腔一个点。
- **新的设计**：`HandFrame.pinchPointM` = 拇指尖与食指尖的中点；只读到两个 TIP 关节，
  缺任一返回 `null`（调用方退回握持腔）。
- **为什么改**：握持腔在指根连线（掌前 ≈13.5 cm），指尖 ≈17 cm，差 3.5 cm；
  3.5 cm 缩略唱片的命中半径 5.75 cm，被吃掉 61%。
- **影响**：`avatar/HandPose.kt`、`MusicBoxSystem`、组合根传参。
- **没覆盖的**：手柄 / 调试注入没有指尖关节，只能退回握持腔（已在注释里写明）。

### 2.4 目标锁存（设计 §4.7）

- **原来的设计**：`GrabArbiter` 的连续性优先是**全局单 token**（同一时刻只有一个持有者）。
- **新的设计**：`HandGestureLatch` 每只手一份；`abandonedThisGesture` 保证
  "本手势内放掉之后不再抓第二件"。
- **为什么改**：用户明确"一只手同一时间只能抓一个物体，手势变化前目标不变"；
  两只手要能各做一件事。
- **影响**：`interaction/HandGestureLatch.kt`；`GestureRouting` 的 `LATCH_CONTINUITY`。
- **没覆盖的**：6 个抓握模块仍走 `GrabHold` + 全局 `HandOwnership`（P1）。

### 2.5 左手捏合与 HUD 认领（设计 §4.9）

- **原来的设计**：`primaryPinch` 只认主手；HUD 在算 `hit` 之后、确认目标之前就
  `consumeTriggerClickKind(claim="四面板HUD")`。
- **新的设计**：任意一侧捏合都成立；认领必须以"有目标"为前提。
- **为什么改**：真机读数 39 次捏合 → 39 次 HUD 认领 → 39 次"无目标"丢弃，有效率 0%；
  同时左手（非主手）捏合从未上报。
- **影响**：`CabinFistKeys`、`PortholeEditorHost`（两处）。
- **没覆盖的**：平台眼追通道（`hudTap`）不走这条认领，行为不变。

---

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/interaction-arbitration.md` | 升 v2；新增 §4.6 / §4.7 / §4.8 / §4.9；§8 分期表加 P0.5 |
| `docs/bugs/BUG-0365-left-hand-pinch-never-reported.md` | 新建：左手捏合不上报（BUG-0330 的掐捏侧对应物） |
| `docs/bugs/BUG-0366-hud-claims-click-without-target.md` | 新建：无目标仍认领点击（有效率 0%） |
| `docs/bugs/README.md` | 症状表 / 索引表各加两行 |

---

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest --tests com.spacetraveler.interaction.*` | 全绿（新增 3 个测试类） | JVM 已验证 |
| `:app:testDebugUnitTest --tests com.spacetraveler.tablet.*` | 全绿（`CabinFistKeysTest` +2 例） | JVM 已验证 |
| `musicbox` / `architecture` / `hud` 包测试 | 全绿 | JVM 已验证 |
| 真机手势响应率 | **未验证**（本轮无真机授权） | 未验证 |

---

## 5. 未决问题

1. **6 个抓握模块接 grant**（P1）：会改变真机抓握手感，需要 A/B 各 20 次，待真机授权。
2. **`POINT` 没有消费者**：指向类交互（HUD 远距选择）尚未设计，先只归类。
3. **"响应率随物体数下降"还有帧率成因**：重帧 1633 ms 来自建窗 / 装件，
   与手势分配无关；本报告只解决"判定成本不随物体数增长"与"事件不被错误消费者吃掉"。

# 修改报告：放置权威表（R14 落成数据）+ 凌空形态 `FREE` + 读数口径统一

- 日期：2026-12-08
- 触发：用户 2026-12-08 04:20 的 R14 分工（[`requirements/notes-2026-12-08.md`](../requirements/notes-2026-12-08.md) §1.6）
  + 本轮自查发现"同一件事三份说法"
- 影响面：设计 · 代码（`placement` · `tablet/PortholeEditorHost`）· 测试
- 关联： [BUG-0310](../bugs/BUG-0310-placement-ghost-box-not-matching-asset-envelope.md)
  · [BUG-0308](../bugs/BUG-0308-cockpit-gear-snaps-to-floor-on-confirm.md)
  · [`design/navigation-hud.md`](../design/navigation-hud.md) §5.3

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计新增 | 放置规则散在三处：`placementFormOf`（hud-4）· `CabinPlacementCatalog`（舱内）· 产品路径（跟手 / 装配） | **`placement/PlacementRule.kt` 的 `PlacementRules` 是唯一权威表**：每件物品登记「放置方式 + 允许面 + 包络半尺寸 + 来源」 | 用户 R14：「这四行是**约束表**，不是建议」 |
| 2 | 设计新增 | `PlacementForm` 只有 FLOOR / WALL / EITHER | 新增 **`FREE` = 不吸附任何承载面**（凌空） | R14「驾驶组件可以凌空放置」 |
| 3 | 口径修正 | `placementFormOf(COCKPIT_GEAR) = FLOOR`，而实际路径是跟手凌空 ⇒ `hud place probe` 读数与真实行为相反 | 表的 `surfaces = FREE`、`mode = HAND_FOLLOW`；probe / ray 回执报"跟手凌空、抛物线不适用" | 用户 R14 + 三份说法对账 |
| 4 | 结构修正 | 宿主 4 处 `item == HudInventoryItem.COCKPIT_GEAR` 判放置方式 | 改读表：`isPlaceableByPointer` / `beginHudPlacement` / `advanceHudPlacement` / `confirmHudPlacement` 都问 `PlacementRule` | `modular-decoupling.mdc`：加一件跟手物品不该改宿主分支 |
| 5 | 数据搬移 | 虚影半尺寸是 `ghostHalfExtentsM` 里的 `when (item)` | 半尺寸与推导注释搬进 `PlacementRules` 各行；`ghostHalfExtentsM` 变成薄包装（值一字未改） | 一处数据源；BUG-0310 不变式 |
| 6 | 新增锁 | 驾驶组件"覆盖并集包络"只在注释里说过 | `PlacementRuleTest` 用**座舱常量重算并集**，逐轴断言"盖住且不虚胖（≤ +4 cm）" | BUG-0310 §4 未落地的"权威表"一条 |

## 2. 每条变更的展开

### 2.1 为什么需要一张表：同一件事曾经有三个答案

| 说法的位置 | 对"驾驶组件能不能凌空"的回答 |
| --- | --- |
| `placementFormOf`（hud-4 布置） | `FLOOR` —— 只能落地 |
| `CabinPlacementCatalog`（舱内放置规则） | `VOID_ALLOWED` —— 可凌空 |
| 产品路径（`CockpitGearFollow`） | 跟手凌空 —— **玩家看到的真实行为** |

三份都不算错，但任何人都能引用其中一份得出相反结论：R14 之前 `hud place probe cockpit_gear`
会把一件"跟手悬空"的物品读成"形态要求=FLOOR"，而这正是玩家报 D4（"我准备悬空放置，
但放置后直接贴地了"）时最需要的读数。

新的口径：**一件物品一条记录**，字段彼此独立：

```kotlin
PlacementRule(
    item = HudInventoryItem.COCKPIT_GEAR,
    mode = PlacementMode.HAND_FOLLOW,   // 落点怎么算
    surfaces = PlacementForm.FREE,      // 允许落在什么面上
    halfExtentsM = Vec3(0.77f, 0.18f, 0.31f),
    envelopeSource = "CockpitLayout 装配位置 + cockpit/SOURCE.md 三件资产包络的并集",
)
```

- `mode` 回答"落点怎么算"（跟手 / 抛物线 / 眼前出现 / 动作入口 / 自带安装通道）；
- `surfaces` 回答"这个落点合不合法"；
- 两者正交，不再互相冒充。

### 2.2 为什么给求解器加 `FREE`，而不是让它在凌空时"求个最近的点"

凌空物品的落点由手给，**不存在**"沿射线求交点"这回事。若 `PlacementSolver.solve` 收到 `FREE`
还去解，它必然会给出一个地板或墙上的点 —— 那就是把"凌空"悄悄翻译成"贴面"，
恰好是 D4 的原始形态。所以现在的行为是**明确拒绝**：

```kotlin
if (form == PlacementForm.FREE) {
    return PlacementSolve(positionM = null, form = null, ..., reason = "凌空物品跟手放置，不走抛物线求解")
}
```

虚影仍要画（玩家需要看到"占多大"），所以 `SummonGhostRig` 把 `FREE` 当成
"落点是这一套的底面"来处理：中心 = 底面点 + 半高（与 `FLOOR` 同一种抬起方式）。

### 2.3 为什么包络留在表里、用测试重算，而不是让 `placement` 去 import `cockpit`

真正的装配几何在 `cockpit`（`CockpitLayout` 的缩放 / 抬升 / 位置，`CockpitOcclusionRig` 的
逐件包络），而 `cockpit` **已经** import 了 `placement`（`CabinFootprints`）。反向 import 会成环。

所以采用"**一处数据 + 测试跨模块重算**"：

- 生产代码里只有表里的三个数（0.77 / 0.18 / 0.31），推导写在条目注释里；
- `PlacementRuleTest` 用 `CockpitLayout.CONSOLE_SCALE / CONSOLE_LIFT_M` 与
  `CabinFootprints.DEFAULT_CONTROL_X_M / DEFAULT_CONSOLE_Z_M` 重算并集
  (0.733 / 0.175 / 0.302)，断言表值"盖住且不超过 +4 cm"。

这样既没有反向依赖，也把"两份来源必然漂"变成"漂了会红"。

### 2.4 没有合并的一条：`CabinPlacementCatalog` 仍在

`placement/CabinPlacement.kt` 的 `CabinPlacementCatalog`（VOID_ALLOWED / WALL_ONLY / WALL_OR_FLOOR）
回答的是**舱内物体"能不能放在这个位置"**（含舷窗、含体积碰撞），而 `PlacementRules` 回答的是
**hud-4 召唤时"虚影怎么算、允不允许确认"**。两者的消费方不同，本轮不做合并。

但两边对同一件物品的"允许面"必须一致，这条由 `PlacementRuleTest` 的 R14 用例兜住
（驾驶组件 = 凌空，两边都必须是"不贴面"）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`design/navigation-hud.md`](../design/navigation-hud.md) §5.3 | R14 表后补"谁能放到哪 = 一张表"的口径与 `FREE` 语义；把"已决定未做"的过时标注改为已落地 |
| [`requirements/notes-2026-12-08.md`](../requirements/notes-2026-12-08.md) §1.6 | R14 状态由"未实现"改为"已落成权威表 + 模拟器已验证" |
| [`requirements/tasks-2026-12-08-interaction-and-grab.md`](../requirements/tasks-2026-12-08-interaction-and-grab.md) §8.3 | 第 6 条（逐件收紧放置面）标注本轮完成情况 |
| [`bugs/BUG-0310`](../bugs/BUG-0310-placement-ghost-box-not-matching-asset-envelope.md) §4 | "权威表未建"一条改为已建（`PlacementRules`，名字与原建议的 `PlacementEnvelope` 不同，理由见 §2.3） |
| [`changes/README.md`](README.md) | 新增本报告一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `PlacementRuleTest` 7 例 | R14 四行逐件对上 · 每件都有登记 · 包络按资产实测 · 驾驶组件并集重算（盖住且 ≤ +4 cm，宽/高 ≥ 3）· `FREE` 拒解 · 星图与望远镜同束射线判定相反 | JVM 已验证 |
| 全量 `:app:testDebugUnitTest` | **6143 例 0 失败**（原 6136 + 新增 7） | JVM 已验证 |
| 模拟器 `hud place probe cockpit_gear 0 0` | `形态要求=FREE 放置方式=HAND_FOLLOW · 落点由右手给（掌心前 0.20 m）· 抛物线不适用 · 可确认放置` | 模拟器已验证 |
| 模拟器 `hud place probe star_map 0 -20` | `形态要求=EITHER … 形态=FLOOR 距离=1.60m · 可放置` | 模拟器已验证 |
| 模拟器 `hud place probe telescope 0 -20 / -90 0` | `形态要求=WALL … 形态=FLOOR … 望远镜只能贴墙 · 落点非法` | 模拟器已验证 |
| 模拟器 `hud place cockpit_gear`（调试手 `cabin hand 0 1.35 -0.55`） | 日志 `线框重建 cockpit_gear 包围盒=(-0.773,-0.183,-0.313)-(0.773,0.183,0.313)` ⇒ **1.546 × 0.366 × 0.626 m**（与表逐分量一致） | 模拟器已验证 |
| 模拟器 `hud place confirm`（同一只手） | `三件套整体平移 Δ=(0.01, 0.95, 0.14)m → 中心=(0.01, **1.35**, -0.75)m`；`cockpit status` 中心 y = 1.35 m ⇒ **凌空高度被保留**（D4 的判据） | 模拟器已验证 |
| 星图贴墙形态（`surfaces=EITHER` 的 WALL 分支） | **未在模拟器命中**：本机房扫的墙都在 3.2 m 外，抛物线（初速 4.6 m/s）先落地。求解器的墙分支由 `PlacementSolverTest` 的 WALL 用例覆盖 | 未验证（模拟器）／JVM 已验证 |

## 5. 未决问题

1. **星图贴墙的真机验收**：本机房间尺寸不足以让抛物线打到墙；真机上找一个 2–3 m 的窄房间再验，
   判据是 `hud place probe star_map <朝向墙> 0` 报 `形态=WALL` 且虚影落在墙面高度。
2. **`CabinPlacementCatalog` 与 `PlacementRules` 的长期合并**：本轮只保证"允许面"一致。
   真正合并需要先统一"位置是否符合规则"与"虚影怎么算"两种语义，届时再做（不要顺手改两个消费方）。
3. **`PlacementMode.NOT_PLACEABLE` 的望远镜**：`surfaces=WALL` 目前只服务 `hud place probe`；
   若以后要让望远镜也进布置模式，必须同时接"球冠窗 + 挖孔重建"，成本高，另立任务。

# 修改报告：hud-4 双列按钮 / 放出虚影改包围盒 / 驾驶组件跟右手放置

- 日期：2026-12-08
- 触发：开发人员真机验收反馈（第 2、3、4 条），原话见
  [`requirements/notes-2026-12-08.md`](../requirements/notes-2026-12-08.md) §1
- 影响面：需求 · 设计 · 代码（`hud/` · `placement/` · `tablet/`）
- 状态：**已实施（2026-12-08 自主迭代轮）**：6 条全部落地，均有 JVM 用例；
  R12 贴墙 / 落地与 R13 真机手感**未在真机上验**（见 §4）

> 这份报告先定口径、后实施，两个时点都记在这里：
> 需求整理轮写"已决定未做"，自主迭代轮实现后把 §4 的验证表补成 `JVM 已验证`。
> 读的人不要因为 §2 里还写着"实现要点"就以为代码没改 —— 状态以本行为准。

---

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 交互设计 | hud-4 每件物品占**一整行**，行尾写「已放出 / 已收起」 | 页面分**左右两列**，每列最多 **8** 个按钮；按钮只写物品名，**状态只用颜色**表达 | 用户 2026-12-08 第 2 条 |
| 2 | 交互设计 | 眼追点击 hud-4 时"落点总偏低" | 作为**缺陷**处理（[BUG-0307](../bugs/BUG-0307-hud4-tap-lands-one-row-low.md)），不改判据口径；双列改版必须同时消除它 | 用户 2026-12-08 第 2 条前半句 |
| 3 | 视觉 / 交互 | 放出虚影按物品**形态**画细梁线框（平板 = 板 + 内框、星图 = 底座 + 立柱 + 圆盘、望远镜 = 镜筒 + 三脚架…） | 虚影一律是**刚好包裹该物体的长方体**（12 条棱） | 用户 2026-12-08 第 3 条 |
| 4 | 视觉 / 交互 | 沉浸式星图的虚影用桌面粉盒半长 `(0.45, 0.50, 0.30) m`，与 2.00 m 的显示立方体不符 | 沉浸式星图的虚影 = **星图显示范围立方体**（半长 = `params.cubeEdgeM / 2`，当前 1.00 m） | 用户 2026-12-08 第 3 条 |
| 5 | 交互设计 | 星图 `PlacementForm.EITHER`（墙 / 地都接受），但真机从未验收过"贴墙"分支 | 保留 `EITHER`，**明确两条产品形态**都要能用：贴墙（立方体从墙面往里推半个边长）/ 落地（立方体中心抬到 `IMMERSIVE_CUBE_CENTER_HEIGHT_M`） | 用户 2026-12-08 第 3 条 |
| 6 | 交互设计 | 驾驶组件（座舱三件套）放出虚影跟随**眼见的地面落点**（眼 / 手柄射线 → 抛物线求交） | 虚影**跟随右手**：停在右手掌心前方 **0.20 m**、随右手移动；**掐指（捏合）当帧确认**并落在该处 | 用户 2026-12-08 第 4 条 |

---

## 2. 每条变更的展开

### 2.1 hud-4 改双列（变更 1）

- **原来的设计**：[`design/navigation-hud.md`](../design/navigation-hud.md) §5.3「hud-4：物品召唤 / 收起」
  —— 「点行 ⇔ 切换该物品的放出 / 收起……行尾显示当前状态」；
  实现 `HudInventoryLayout.MAX_ROWS = 5`、`rowRect(index) = HudDeckLayout.lineRect(FIRST_ROW + index)`
  （`hud/HudInventory.kt`），光栅化在 `hud/HudDeckRasterizer.drawInventoryPage`：
  一行一个圆角矩形 + 左侧物品名 + **右侧状态文字**（`entry.stateLabel ?: "已放出"/"已收起"`）。
- **新的设计**：
  - 面板内容区切成**左右两列**，列宽各半、中间留 `BUTTON_GAP`；**每列最多 8 行**（合计 16 个按钮）；
  - 单元格高度 = 内容区高度 / 8（固定 8 格，不随条目数变），所以第 N 件物品的位置**不随清单长度漂移**；
  - 按钮上**只有物品名**：删掉 `stateLabel` 与「已放出 / 已收起」，也删掉页脚里的状态措辞；
  - **状态 = 颜色**：已放出 = 绿色描边 + 绿色字（沿用 `HudPanelSpec.LOCKED_COLOR_ARGB`），
    未放出 = 琥珀描边 + 琥珀字（`PRIMARY_COLOR_ARGB`）；选中 / 悬停仍用既有高亮；
  - 命中与绘制共用同一个 `cellRect(index)`（两列 → `column = index / 8`、`row = index % 8`），
    禁止再各推一份坐标（本项目已因"两份真值"踩过 BUG-0020 / BUG-0300）。
- **为什么改**：用户原话「不要整行按钮，改为整个页面分为左右两列，每列最多放置 8 个按钮，
  按钮上取消'已放出/已收起'等注释性描述，按钮颜色表示状态即可」。现场还伴随眼追落点偏低，
  整行按钮的高宽比（约 8:1）对视线落点误差最不宽容。
- **影响**：`HudInventoryLayout`（新增 `COLUMNS = 2`、`ROWS_PER_COLUMN = 8`、`cellRect`、`cellAt`）、
  `HudDeckRasterizer.drawInventoryPage`、`HudInventoryEntry.stateLabel`（删）、
  `HudDeckContentTest` / `HudSurfacePagesTest` 的布局断言、`design/navigation-hud.md` §5.3。
- **没覆盖的**：不做图标化（用户没要求）；不做分页（16 格暂时够用）；不改地表 hud-4 的两项语义。

### 2.2 眼追点击"总偏低"（变更 2 → 缺陷）

- **现象**：真机上看着某个按钮捏合，动作落在**更下面一行**（日志里 `uv` 可读）。
  这是缺陷不是布局问题，双列改版**不能**把它盖住。
- **处置**：按 [`bug-knowledge-base.mdc`](../../.cursor/rules/bug-knowledge-base.mdc) 建档
  [BUG-0307](../bugs/BUG-0307-hud4-tap-lands-one-row-low.md)，先量再改：
  用 `hud ray` / `SPATIAL-INPUT` 的 `uv` 与按钮中心比对，判定是
  ①可交互面与可见面板不同源、②`upAxis` 与网格朝向差一个倾斜分量、还是 ③`v` 原点反向。
- **没覆盖的**：本轮未改任何判据，也没做像素级 A/B。

### 2.3 放出虚影改"刚好包裹的长方体"（变更 3）

- **原来的设计**：`placement/adapter/SummonGhostRig` 头注释与 `buildGhostGeometry` ——
  2026-12-04 用户要求「放置统一为绿色方块，应该改为对应物体模型的 mesh 网格建模」，
  于是按每件物品的形态画细梁线框（平板薄板 + 内框、星图底座 + 立柱 + 悬浮盘、驾驶三件套分体盒、
  门框、望远镜镜筒 + 三脚架、飞行器机身 + 四翼）。
- **新的设计**：虚影 = **物体包络盒**（`ghostHalfExtentsM(item)` 给的半长）的 12 条棱，
  线宽与颜色规则不变（绿 = 可放、红 = 不可放）。物体自身形态不再画。
- **为什么改**：这是对 2026-12-04 口径的**直接反转**。用户 2026-12-08 原话
  「放出物体时的物体mesh图，改为刚好包裹物体的长方体区域」。反转的理由是**可读性**：
  形态线框在真机上离得远时读成一团，而包围盒能一眼看出"占多大、贴不贴得上"，
  也正好是 `PlacementSolver` 判定合法性用的那份体积。
- **影响**：`SummonGhostRig.buildGhostGeometry`（改为单盒）、`design/navigation-hud.md` §5.3、
  `SummonGhostRig` 的头注释（必须改，否则下一个人又按"形态线框"去加细节）。
- **没覆盖的**：不做包围盒的朝向微调（虚影只按 `solve.yawRadians` 转）；
  不做"物体超出包围盒"的例外（现有 `ghostHalfExtentsM` 已是唯一来源）。

### 2.4 沉浸星图虚影 = 显示范围立方体（变更 4）

- **原来的设计**：`ghostHalfExtentsM(STAR_MAP) = Vec3(0.45, 0.50, 0.30)`
  （桌面沙盘的矮盒），而沉浸式星图的实际显示范围是
  `ImmersiveChartHost.session.params.cubeEdgeM`（`chart status` 实测 `边长=2.00m`）。
  两者差 2 倍以上，虚影看起来"比画面小一半"。
- **新的设计**：当 `immersiveChartActive == true` 时，虚影半长取 `cubeEdgeM / 2`
  （当前 1.00 m），与立方体显示范围**同源同一个字段**；桌面沙盘仍用原矮盒。
  实现上建议让 `ghostHalfExtentsM` 接受一个"当前呈现形态"，由组合根在
  `advanceHudPlacement` 里传（**不要在 `placement` 里 import `ImmersiveChartHost`**，
  领域层不许反向依赖平台 / 装配层）。
- **为什么改**：用户 2026-12-08「其中沉浸式星图的放出mesh即为星图的显示范围立方体」。
- **影响**：`PlacementSolver.ghostHalfExtentsM` 的签名或重载、`SummonGhostRig.show` 的入参、
  `PortholeEditorHost.advanceHudPlacement`、`confirmHudPlacement` 里已有的
  `cubeHalfM = params.cubeEdgeM * 0.5` 必须与虚影同源。
- **没覆盖的**：立方体在地面 / 墙面时的"中心与接触点"换算公式不变（见 2.5）。

### 2.5 星图可贴墙、可落地（变更 5）

- **原来的设计**：`PlacementSolver.placementFormOf(STAR_MAP) = EITHER`，
  `confirmHudPlacement` 里已有 `WALL` / `FLOOR` 两个分支（墙：中心沿内法线推
  `cubeHalfM + IMMERSIVE_CUBE_WALL_GAP_M`；地：中心抬到 `IMMERSIVE_CUBE_CENTER_HEIGHT_M`）。
- **新的设计**：**口径不变**，但要作为**验收项**处理：两条形态都必须真机走通，
  并且虚影（2.4）在墙上时也要跟着变成"贴墙的立方体"，不能只在落地分支对。
- **为什么写进报告**：用户把这条当新需求提，说明真机上没看到 / 没验过贴墙分支；
  报告要记清"代码有分支 ≠ 产品可用"。
- **影响**：不改公式；改的是验收清单与虚影形态（2.4）。
- **没覆盖的**：不做天花板放置；不做倾斜墙面（`PlacementSolver` 只吃竖直墙）。

### 2.6 驾驶组件虚影跟随右手 20 cm（变更 6）

- **原来的设计**：所有可放置物品共一条抛物线放置：`advanceHudPlacement(fallbackRay)` 取
  手柄射线 → 眼 / 头朝向 → `PlacementSolver.solve(FLOOR, …)`，虚影落在地面交点，
  扳机确认。驾驶组件 `placementFormOf = FLOOR`，所以它**只能落在地上**。
- **新的设计**：
  - 驾驶组件（`HudInventoryItem.COCKPIT_GEAR`）的虚影**不求解地面交点**，
    每帧把虚影中心放在**右手掌心前方 0.20 m**：`center = palmM + handForward * 0.20`，
    朝向取手腕偏航（`handQuat`），高度**不贴地**（玩家抬着手它就悬着）；
  - **掐指（捏合）当帧确认**：`stable == HandGesture.PINCH` 的上升沿 →
    等价于 `confirmHudPlacement()`，落点就是当帧虚影中心（仍过一遍
    `PlacementSolver` 的合法性：越界 / 与已有家具重叠 → 红色且确认被拒）；
  - 右手丢失（无手部数据 / 追踪中断）时**不隐藏虚影**，退回旧的射线落点并保持可确认，
    并给出"手部不可用"的降级读数（否则玩家以为按了没反应）；
  - 这个跟随**只对驾驶组件生效**，其他物品仍走射线。
- **为什么改**：用户 2026-12-08「驾驶组件放出时的mesh不随眼追放置在地面，而是跟随玩家右手，
  在玩家右手前方20cm距离处跟随右手移动，玩家掐指时放在对应的空间位置」。
- **影响**：`advanceHudPlacement`（新增 hand-follow 分支）、`confirmHudPlacement`
  （允许"无 solve 但有手位"的提交路径）、`CabinLayoutStore` 落位记录不变。
- **没覆盖的**：不做双手缩放 / 旋转；不给望远镜、星图也做跟手；20 cm 是**初值**，
  真机手感不对时只调这一个常量。

---

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`design/navigation-hud.md`](../design/navigation-hud.md) | §5.3 增补「2026-12-08 改版」：双列 8 行 / 无状态文字 / 颜色表状态；抛物线放置段改为「包围盒虚影」 |
| [`design/grab-interaction.md`](../design/grab-interaction.md) | §7 增补真机验收结论（抓握未通过，见 BUG-0305） |
| [`requirements/notes-2026-12-08.md`](../requirements/notes-2026-12-08.md) | 本轮需求清单与进度（R10–R14 / D1–D3） |
| [`bugs/README.md`](../bugs/README.md) | 新增 BUG-0305 / 0306 / 0307 两表行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 代码校对（`SummonGhostRig` / `HudInventoryLayout` / `advanceHudPlacement` / `confirmHudPlacement`） | 三条"原来是什么"均已在源码与日志中确认 | 代码已核对 / 真机现象已验证 |
| 双列布局（R10） | `HudInventoryLayout` 2×8 / `cellRect` 单一真值 / 颜色表状态 | `JVM 已验证`（`HudDeckContentTest` / `HudDeckSpecTest` 全绿，分组跑 `fail=0`） |
| 包围盒虚影（R11） | 12 棱包围盒，半长来自 `ghostHalfExtentsM` | `JVM 已验证`（`PlacementSolverTest` 15 例） |
| 沉浸星图虚影 = 立方体 + 贴墙 / 落地（R12） | `immersiveCubeCenterM` 的 `WALL` / `FLOOR` 两档 + 半长切换 | `JVM 已验证`（5 例）；**真机形态未验** |
| 跟手 0.20 m（R13） | 掌心 + 手前向 × 0.20 m、捏合上升沿确认、越界 / 无手降级 | `JVM 已验证`（`CockpitGearFollowTest` 7 例）；**真机手感未验** |
| 双列格内字号是否够 | 每格约 320 × 64 px、最长「多媒体浏览器」7 字 | 未验证（留 `HudDeckContentTest` 的宽高断言，真机读一次） |

## 5. 未决问题

1. ~~双列后每格约 320 × 64 px……~~ **已落**：`HudDeckContentTest` 用宽高断言收口，JVM 绿；
   真机仍要读一次字号是否够（7 字格）。
2. ~~无房间时怎么降级~~ **已落**：`CockpitGearFollow` 在"无手 / 越界"时降级回地面射线并限频提示
   （`consumeNoteLog`），不隐藏虚影；无房间时沿用 `placementRoomOf()` 的既有降级。
3. ~~掐指确认与"捏合 = 系统点击"抢边沿~~ **已落**：`COCKPIT_GEAR` 在 `advanceHudPlacement` 里
   独占分支，捏合只作为**上升沿确认**（`CockpitGearFollow.update` 的 `confirmed`），
   不进入 `pendingHandClick`；两者靠"是否处于布置模式"分流。

# 修改报告：HUD 直接手势开关（删除切换按钮）+ 夹角收窄 + 不被房间网格遮挡

- 日期：2026-12-07
- 触发：用户补充需求（`1.开启/隐藏HUD按钮的操作手势直接用户开启和关闭用户HUD；2.用户HUD不应该被房间mesh遮挡；3.用户HUD的中间区域左右夹角减少到90度全角`，以及后续 `剑指下滑=显示HUD、上滑=隐藏HUD，删除切换按钮，下滑比上滑灵敏 10%～15%`）
- 影响面：需求 · 设计 · 代码（`hud/` · `tablet/` · `avatar/gesture/` · `content/` · `debug/command/`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求修正 | 舱内 / 地表各有一个「开启 HUD / 隐藏 HUD」切换控件 | **删除控件**：剑指下滑 = 显示 HUD，剑指上滑 = 隐藏 HUD | 用户 2026-12-07 |
| 2 | 交互参数 | 下滑与上滑同一个位移阈值 `0.12 m` | 下滑 `0.105 m`（灵敏 12.5%），上滑仍 `0.12 m` | 用户「下滑比上滑灵敏度高 10% 至 15%」 |
| 3 | 设计数值 | 槽位方位 `AZIMUTH_DEGREES = 36°`（外侧 44°，整组 88° 全角） | `30°`（外侧 38°，整组 **76°**，中央净空 44°） | 用户「中间区域左右夹角减少到 90 度全角」 |
| 4 | 渲染约束 | HUD 材质 `depthTest` 默认 `true` | HUD 材质 `depthTest = false`（叠加层，不被房间网格 / 舱壁遮挡） | 用户「HUD 不应该被房间 mesh 遮挡」 |

## 2. 展开

### 2.1 剑指滑动直接开关 HUD（删除切换控件）

- **原来的设计**：`HudToggleChip`（自绘小片）+ `HudChipController`，玩家要先找到/瞄准这个控件再点。
  同时剑指下滑只用于"召唤菜单"。
- **新的设计**：
  - 剑指**下滑** → `hudDeck.setVisible(true, eyeM)`；剑指**上滑** → `setVisible(false, eyeM)`；
  - 控件与它的悬停 / 按下 / 命中路由**整体删除**（`HudToggleChip.kt`、`HudToggleChipRig.kt`、
    `HudChipController.kt`、`HudToggleChipTest.kt`、`InteractiveSurfaceCatalog` 的 `hud.toggle.chip`）。
- **为什么改**：控件本身就是"要瞄准的目标"，而手势是"不用找的目标"。少一个可点片 = 少一处
  悬停 / 按下 / 遮挡 / 与面板抢命中 的状态。
- **影响**：`SurfaceStage`、`PortholeEditorHost`（舱内）、`HostBudgetRules` 的函数计数（526 → 525）。
- **没覆盖的**：手势在真机上的手感（需要戴头显握拳起划）——`未验证`。

### 2.2 下滑更灵敏（不对称阈值）

- **原来的设计**：`SwordFingerSwipeDetector.MIN_TRAVEL_METERS = 0.12`，上下同值。
- **新的设计**：阈值按方向取：
  - 上滑（隐藏）`0.12 m`；
  - 下滑（显示）`0.12 × 0.875 = 0.105 m`（`DOWN_TRAVEL_SCALE`），灵敏度高 12.5%，落在 10%–15% 区间。
- **为什么不对称**：下滑是"把界面找回来"，略灵敏没有代价；上滑误触会直接吞掉正在读的界面。
- **影响**：`SwordFingerSwipe.kt` 的 `evaluate` 与常量；`SwordFingerSwipeTest` 新增两条边界用例
  （11 cm 下滑触发 / 11 cm 上滑不触发、12 cm 上滑仍触发）。
- **没覆盖的**：`0.105` 是"手感区间的中点"，真机若仍偏迟钝只需改 `DOWN_TRAVEL_SCALE` 一处。

### 2.3 整组夹角 76°（中央净空 44°）

- **原来的设计**：`HudDeckSpec.AZIMUTH_DEGREES = 36°`，面板半宽 8° ⇒ 外侧 `44°`，整组 `88°` 全角。
- **新的设计**：`30°` ⇒ 外侧 `±38°`，整组 `76°` 全角，中央净空 `44°`（内侧边缘 `22°`）。
- **为什么改**：用户要求"不用转头也能用眼追瞄准"。外侧 38° < 45°（舒适注视半角），
  眼追落在屏幕中心附近即可命中；同时内缘 22° 仍守住"中央不挡飞行视野"（测试下限 20°）。
- **影响**：`HudDeckSpec`、`HudAutoOrientTest`（边界 44→38、边界外移到 40°）、
  `HudDeckSpecTest`（整组旋转 -6→0 / 174→180；新增 `整组外侧边缘必须落在中央 90 度全角之内`）。
  `HUD_DECK_HALF_SPAN_DEGREES` 由常量派生，自动跟着变。

### 2.4 HUD 不被房间网格遮挡

- **原来的设计**：HUD 与普通虚拟物体一样参与深度测试，真实床 / 桌子 / 墙能挡掉一半。
- **新的设计**：HUD 材质 `depthTest = false`（`HudMeshFactory.createHudMaterial` 默认值），
  需要被遮挡的面板才显式传 `true`。
- **为什么改**：HUD 是叠加层读数，被家具挡住等于读数消失；这也是平台系统 UI 的呈现方式。
- **影响**：`HudMeshFactory` / `HudPanelAdapter` / `HudSolidQuadEntity` 的材质创建点。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [docs/design/grab-interaction.md](../design/grab-interaction.md) | 新增（抓握规范；本次 HUD 改动不涉及抓握，仅相邻交叉引用） |
| [docs/glossary.md](../glossary.md) | §6.5 新增抓握语义词条；HUD 相关词条未改名 |
| [docs/design/navigation-hud.md](../design/navigation-hud.md) | 槽位夹角与"无切换控件"的现行口径（本文档为准，细节已同步） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest`（5922 条） | 全绿（含新增的不对称阈值 / 76° 全角用例） | 模拟器已验证（JVM） |
| 剑指下滑 / 上滑在模拟器的合成手势注入 | 未复测（本轮只跑单测） | 未验证 |
| 真机握拳起划手感、眼追瞄准外侧槽位 | 未做 | 未验证 |

## 5. 未决问题

无。`0.105 m` 与 `30°` 都是单点常量，真机验收后按一处调整即可。

# BUG-0269：中央仪表台屏点不动标签页（光标从不出现）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-04 |
| 最后更新 | 2026-12-04 |
| 状态 | 已修复 |
| 复现次数 | 1 |
| 影响模块 | `tablet`（仪表台屏交互）/ `hud`（射线来源） |
| 回归锁 | `DebugCommandHudPlacementParseTest`（解析层）+ §6 的 `hud ray` / `hud click` 判据 |
| 相关文档 | [`changes/2026-12-04-pointer-cursor-round2.md`](../changes/2026-12-04-pointer-cursor-round2.md) §2.1 |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「图 1 在中央仪表台屏幕上无法交互（无法通过点击切换标签页）」

| 关键词 | 说明 |
| --- | --- |
| `无法交互` / `点不动` / `切换不了标签页` | 用户描述 |
| `advanceCockpitScreen` / `hudControllerRay.currentRay` / `controllerRayOf` | 代码路径 |
| `光标=隐藏` | `cockpit screen status` 的读数 |

**可观察的行为**：

- 指向中央仪表台屏时屏上没有任何落点提示；按扳机不发生任何切页。
- `cockpit screen status` 一直读 `光标=隐藏`（别的屏都正常）。

**不成立的行为**：

- 不是贴图 / 显隐被遮挡：`CockpitOcclusionRig` 的显隐回写已经把光标列入自理名单
  （BUG-0266）。这里连"算出一个落点"都没发生。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（真机未测） |
| 前置 | 舱内 Stage；仪表台屏可见 |
| 步骤 | 1. `hud ray 0.4 -35`；2. `cockpit screen status`；3. `hud click` |
| 触发概率 | 必现（模拟器上 100%） |

## 3. 根因

**一句话**：仪表台屏用**平台原始手柄射线**求交，而模拟器的手柄位姿是静态占位（KB C13/C37），
射线永远打不到那块屏。

- 根因 A（`tablet/PortholeEditorHost.kt:advanceCockpitScreen`）：批次写的是
  `hudControllerRay.currentRay()`，不是 HUD 用的 `controllerRayOf()`（后者会吃
  `hud ray <方位> <仰角>` 的注入）。在模拟器上 `currentRay()` 指向前方，
  屏在偏右下 1.25 m 处，永远不命中。
- 根因 B（同函数）：扳机分支没有和"本帧光标落点"绑定——即使落点存在，
  点击也走另一条求交，两边可能算出不同结果。

**为什么以前没发现**：`cockpit screen status` 的读数只在"有人去查"时看得到，
而这块屏是 2026-12-04 上午才接交互；那天的验收只做了 `cockpit screen tap <u> <v>`
（直接给 UV，绕过射线），所以射线链路从来没被走过。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 射线统一走 `controllerRayOf()`（与 HUD / 望远镜 / 星图同一条注入通道） | `tablet/PortholeEditorHost.kt:advanceCockpitScreen` |
| 2 | 扳机分支改成"先确认光标在本屏，再用光标 UV 命中"：`consoleCursorVisible` → `cursorPoint` → `consumeTriggerClick()` → `applyConsoleScreenHit(hitTest(page, clickPoint))` | 同上 |

**不变式**：

> 射线落点（画面上的光标位置）与扳机点击命中的 UV **永远是同一个 UV**；
> 光标不在本屏时，扳机不会被仪表台屏消费。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器 · 读数 | `hud ray 0.4 -35` → `光标=显示(u=0.52 v=0.10 距眼=1.25 m 贴图=64x64) 页=信息` | 模拟器已验证 |
| 模拟器 · 交互 | `hud click` → `页=定位`；再 `cockpit screen cursor 0.813 0.085` + `hud click` → `页=自动驾驶` | 模拟器已验证 |
| 模拟器 · 反向 | 射线移出屏后 `hud click` 不切页（光标 `隐藏`，扳机不被消费） | 模拟器已验证 |
| 真机 | 真实手柄射线的落点与点击一致性 | 未验证 |

**未验证的部分**：

- 真机上手柄抖动的抖动带（光标在标签页边缘时是否会出现"点了没切"——需要触控板式的滞回，见未决）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.debug.command.*"
```

人工 / 日志判据：

1. `hud ray 0.4 -35` → `cockpit screen status` 报 `光标=显示(…)`；
2. `hud click` → 同一行的 `页=` 发生变化；
3. `hud ray 0 60`（移出屏）→ `hud click` 不改变 `页=`。

## 7. 踩坑教训

1. **同一块表面上的"看到"和"点到"必须共用一次求交**：两条独立求交的路径迟早分叉，
   表现是"光标在这儿、点下去在那儿"或者"根本没反应"。
2. 验收要覆盖**射线链路**，不能只验"直接给 UV"的后门。给 UV 的后门能证明渲染对，
   证明不了射线对。

**如果只能留一句**：调用方各自取射线，等于各自实现一套"手柄"。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-04 | 模拟器 | 指向仪表台屏 + 扳机 | —（首次） | — |

## 9. 未决 / 边界

- 标签页在光标边缘时是否需要滞回（像触控板那样"进去容易出来难"），等真机手感反馈。

# 上下文检查点 C2：收尾

- 时间：2026-12-08 02:23:12
- 触发原因：pre-final
- 运行目标：全量实施 2026-12-07~08 会话未完成需求：准星解耦、捏合判据、四屏接平台命中、平板/舷窗/望远镜/星图/传送门抓握

## 1. 当前计划与状态

| ID | 优先 | 状态 | 任务 |
| --- | --- | --- | --- |
| T1 | P1 | done | R7 准星与四屏显隐解耦 |
| T2 | P1 | done | R8-B 捏合判据改用掌宽 + 用例 |
| T3 | P1 | done | R8-A 四屏接平台命中与路由 |
| T4 | P1 | done | R9 平板抓握改掌心 + 容差 + 诊断 |
| T5 | P1 | done | R5.4 舷窗玻璃沿墙滑 / 外边框自锁 |
| T6 | P1 | done | R5.3 望远镜支架自锁 + 松手重建 |
| T7 | P1 | done | R5.2 望远镜镜筒 / 支架屏并入握拳语义 |
| T8 | P1 | done | R5.6 星图白桌 / 传送门门框自锁抓握 |

无 todo / doing / bypassed。下一步只有收尾：反馈用户，不再改代码。

## 2. 已完成的工作（含证据）

- T1 → `NavSphereLinesVisibilityTest`（6 例）；`navSphereLinesVisible(override)` 默认常显。
- T2 → `HandGestureClassifier.isPinch/pinchRatioOf` 掌宽判据 + 5 例。
- T3 → `HudDeckSurface`（`surfaceId = "hud.deck.panel"`）+ `HudDeckSurfaceTest`（9 例）+ `SpatialInputRules` / `HostBudget` 闸。
- T4 → `TabletGrab` 掌心 + 9.5 cm 可达 + 近失诊断；`TabletGrabTest`（14 例）。
- T5 → `PortholeGrabGeometryTest`（14）+ `CabinPortholeGrabTest`（6）。
- T6 → `TelescopeStandPort` / `TelescopeRelocation` / `commitRelocation`；`TelescopeRelocationTest`（5）+ `CabinTelescopeGrabTest`（6）。
- T7 → `GripKeySemantics` + `GripKeySemanticsTest`（8）+ `CabinFistKeys` 接入；`HostBudget` 字段 375→373。
- T8 → `FurnitureGrabPort` + `CabinFurnitureGrab` + `StarMapTableGrab` + `PortalFrameGrab`；`CabinFurnitureGrabTest`（11）+ `DebugCommandFurnitureParseTest`（5）；`HostBudget` import 662→664 / 函数 528→529。
- 全量：`.\gradlew.bat :app:testDebugUnitTest` → BUILD SUCCESSFUL，648 套 / 6 006 例，0 失败（2026-12-08）。
- 索引：`python tools/index/build_index.py --check` 退出码 0。

## 3. 关键决策与依据

- 抓握统一走 `interaction/GripKeySemantics`（唯一判据），而非各处各写 `fist` 判断 —— 依据 `docs/design/grab-interaction.md` §1.3 与 R5.2。
- 家具搬动抽象成 `FurnitureGrabPort` + 一份共享状态机 `CabinFurnitureGrab`，两个 adapter 各管安全边界 —— 依据 `modular-decoupling.mdc`「新增功能 = 新增文件 + 组合根一行」。
- 星图桌拖动**只搬沙盘实体**，松手才写锚点与布局 —— 避免 2D 背板视口在拖动中抖动（P2 画面状态）。
- 门框锁 `floorYM` —— 抬起的门没有门槛可踩，穿行判定会失效（P1）。
- 未放宽任何验收：舷窗 / 望远镜 / 家具的落位手感与门体真机表现标 `未验证`。

## 4. 不可丢的事实

- 账本：`docs/handover/iterations/2026-12-08-0108-2026-12-07-08/state.json`
- 修改报告：`docs/changes/2026-12-08-furniture-grab.md`、`docs/changes/2026-12-08-grip-key-unification.md`
- 设计口径：`docs/design/grab-interaction.md`
- 需求表：`docs/requirements/tasks-2026-12-08-interaction-and-grab.md`（R5.2 / R5.6 行已改状态）
- 帧序：`FrameStage.FURNITURE_GRAB` 位于 `TELESCOPE_GRAB` 与 `TELESCOPE_VIEW` 之间
- 桌心高度下限：`MIN_TABLE_CENTER_Y_M = 0.45f`；门框预览节流：2 cm / 2°
- 调试口：`furniture status | grab <starmap|portal|off> | move <dx dy dz> | turn <deg>`

## 5. 卡点与绕过

无。全部 8 项完成，0 卡点、0 绕过。

## 6. 下一步

1. 向用户提交六段式收尾报告（完成 / 卡点 / 已解决 / 验证 / 遗留 / 产物）。
2. 若用户要继续：真机或模拟器验证抓握手感与门体（门仅在 `DEBUG_CABIN_DOOR = true` 时存在）。
3. 不再自行开启新开发。

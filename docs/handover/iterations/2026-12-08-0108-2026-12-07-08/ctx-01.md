# 检查点 01 — 缺陷三连修复完成，进入抓握接线

- 时间：2026-12-08（run `2026-12-08-0108-2026-12-07-08`）
- 原因：context_meter 判定 MET（估算 144%）

## 1. 当前计划与状态

| ID | 优先 | 状态 | 任务 |
| --- | --- | --- | --- |
| T1 | P1 | done | R7 准星与四屏显隐解耦 |
| T2 | P1 | done | R8-B 捏合判据改用掌宽 |
| T3 | P1 | done | R8-A 四屏接平台命中与路由 |
| T4 | P1 | done | R9 平板抓握改掌心 + 容差 + 诊断 |
| T5 | P1 | todo | R5.4 舷窗玻璃沿墙滑 + 外边框自锁取放与自动吸附 |
| T6 | P1 | todo | R5.3 望远镜支架自锁 + 松手重建 |
| T7 | P1 | todo | R5.2 望远镜镜筒 / 支架屏并入握拳语义 |
| T8 | P1 | todo | R5.6 星图白桌 / 传送门门框自锁抓握 |

下一步：T5。

## 2. 已完成的工作（含证据）

- **T1** 证据：`app/src/test/java/com/spacetraveler/navsphere/NavSphereLinesVisibilityTest.kt`（6 例绿）。
  `navSphereLinesVisible(override: Boolean?)` 只剩一个输入、默认 `true`；`navLinesModeText(override)`；
  `PortholeEditorHost` 的 `linesVisible = navSphereLinesVisible(navLinesOverride)`；
  `tools/emulator/record.py` 的 `hide_occluders` 现在按 `keep_nav` 显式 `nav lines on/off`，
  `restore_occluders` 无条件 `nav lines auto`。
- **T2** 证据：`HandGestureClassifierTest`（含新增 5 例真机数值）绿。
  `HandGestureClassifier.pinchRatioOf(tipToTipM, palmWidthM, handScaleM)` /
  `isPinch(...)`（掌宽 ≤ 0.45 **且** 绝对 ≤ 2.0 cm）；`gestureOf(...)` 的入参从
  `pinchRatio: Float` 改为 `pinch: Boolean`；**删掉 `thumbPose != EXTENDED`**（真机把捏合拇指判成 EXTENDED，
  是"一次 PINCH 都没判出"的第二根因）。
- **T3** 证据：`HudDeckSurfaceTest`（9 例绿）+ 全量 `testDebugUnitTest` 绿（含 HostBudget / SpatialInputRules）。
  新文件 `hud/adapter/HudDeckSurface.kt`（`SpatialSurface`，surfaceId = `interaction/HudDeckSurfaceId.DECK_PANEL`）
  与 `tablet/CabinHudTap.kt`（同包句柄 → 组合根 0 import）。`HudPanelEntity.setInteractable(bool)` 封装
  `setSurfaceInteractive`（副作用：`tablet/` 目录不再出现该符号，SYSTEM_PANEL 判据恢复）。
  舱内 `advanceHud` 的 `platformTap` 与手柄扳机共用同一段动作逻辑；地表 `HudDeckRig.tapSurface` 注册进 `SurfaceStage`。
  `InteractiveSurfaceCatalog`：`hud.deck.panel` → MIGRATED，`PENDING_MAX` 1 → 0；
  `SpatialInputRulesTest` 的"每种状态至少一条"改成"PENDING_MAX>0 时才要求 PENDING"。
- **T4** 证据：`TabletGrabTest`（14 例绿）。`TabletGrab` 新增 `graspSlackM = 0.040f`（可达 = 9.5 cm）、
  `surfaceGapM(...)`、`lastGapM`、`takeDiagnostic(nowSeconds)`（1 s 限频）；
  宿主 `advanceTabletGrab` 改传 `HandJointKind.PALM`（缺失退回腕）。

## 3. 关键决策与依据

- 四屏显隐与球面装饰层**彻底拆开**（不是再加 override）：BUG-0162 的"加 override"是同一根因的第一次局部修复，
  用户 2026-12-08 观察是第二次复现。干净场景 = `hud hide` + `nav lines off` 两条指令。
- 捏合分母改**掌宽**（真机 0.041 m 稳定）而不是手尺度（被夹到 0.040 m 下限）。
- 面板可点面用**平台落点 + 本项目自己的几何**（`hudVisiblePanels`）；不复算射线。
- 平板抓握可达距离取 9.5 cm（手半径 5.5 + 贴脸余量 4.0）：宁可宽容，真机验收后再收紧。

## 4. 不可丢的事实

- 抓握状态机：`interaction/GrabHold.kt`（IDLE / CHARGING / GRABBED，`GrabCatalog.SELF_LOCK_SECONDS = 3.0`）。
- 抓握清单唯一数据源：`interaction/GrabCatalog.kt`（13 个 `GrabPart`）。
- 已接线：`joystick(.lever)` / `throttle(.lever)` / `console`（`cockpit/adapter/CockpitAssemblyRig` + `CockpitFixtureGrab`）、
  `tablet`（宿主直连 `TabletGrab`）。
- 未接线：`telescope.tube` / `telescope.screen` / `telescope.stand` / `porthole.glass` / `porthole` / `starmap` / `portal`。
- 舷窗可复用：`PortholeEditSession.moveWindow`（沿墙滑）、`placement` 包（OBB / 吸附求解）。
- 测试命令：`.\gradlew.bat :app:testDebugUnitTest`（最近一次全绿，5938+ 例）。
- 任务文档：`docs/requirements/tasks-2026-12-08-interaction-and-grab.md`（§2.4 是接线缺口表）。

## 5. 卡点与绕过

无（T1–T4 均未卡）。

## 6. 下一步（最多 3 条）

1. T5：舷窗玻璃即时沿墙滑 + 外边框自锁 3 s 取下 / 松手 20 cm & 20° 自动吸附。
2. T6：望远镜支架自锁 + 松手重解球冠窗与挖孔（成本最高，可先落纯函数 + 单测）。
3. T7/T8：望远镜镜筒 / 支架屏并入握拳；星图白桌 / 传送门门框自锁。

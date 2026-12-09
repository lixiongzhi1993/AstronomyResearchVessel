# 交接：2026-12-08 自主迭代（R10–R13 实现 + BUG-0305/0306/0307 处理 + 0301..0304 建档）

- 前置文档：[`handoff-2026-12-08-device-grab-acceptance.md`](handoff-2026-12-08-device-grab-acceptance.md)（真机验收那一轮）
- 运行账本：[`iterations/2026-12-08-0322-2026-12-08-r10-r13-bug-0305-0306-0307/state.json`](iterations/2026-12-08-0322-2026-12-08-r10-r13-bug-0305-0306-0307/state.json)
- 触发：用户「现在，完成上一轮未完成需求开发，并修复上一轮指出的缺陷与bug，全程由你自主迭代」

---

## 1. 这一轮到底做完了什么

| ID | 事项 | 结论 | 判据 |
| --- | --- | --- | --- |
| T1 | BUG-0305 故障段定位（SDK 关节坐标空间） | ✅ 查证：`HandJoint.position` 是 **global 米**；故障是"掌心口径分裂"（分类器 PALM→五掌骨平均，四个适配器 PALM→WRIST，`advanceFurnitureGrab` 还优先取腕） | SDK api-reference + 源码对照 |
| T2 | 抓握命中链路（坐标 / 掌心 / 容差 / 未命中诊断） | ✅ 新增 `HandFrame.palmM` / `palmPositionOf`（PALM→五掌骨平均，<3 掌骨返 null）；四个适配器接入 `interaction/GrabProbe`（1 s 限频、懒构造、**未命中必打**） | `HandPalmPositionTest` 5 例 + `GrabProbeTest` 7 例 + `TabletGrabTest` 新增；全量绿 |
| T3 | BUG-0306 望远镜降级"只停取样、不改画面" | ✅ 删掉改画面的两条路径（`setFrozenCover` / `setPreviewFrozen` 及常量），`COVERED` 只保留 `setProximity` 眼距淡出 | 结构性锁：方法已删除，编译期回不去 |
| T4 | R10 hud-4 双列 | ✅ 2×8 格、`cellRect` = `cellAt` 单一真值、状态只用颜色 | `HudDeckContentTest` / `HudDeckSpecTest` |
| T5 | BUG-0307 hud-4 落点偏低 | ⏸ **blocked（B1）**：应用侧已排除渲染 / 碰撞盒 / uv 三同源偏差；已加**量化读数日志**（平台 uv / `格内` 0=格顶 1=格底 / 同帧自建射线 uv / 指向来源），等真机一次点击 | 需真机 |
| T6 | R11 + R12 包围盒虚影 + 沉浸星图 `cubeEdgeM` + 贴墙 / 落地 | ✅ 虚影统一 12 棱包围盒；沉浸星图半长 = `cubeEdgeM/2`；虚影与确认共用 `PlacementSolver.immersiveCubeCenterM`（修掉 0.45 m 落差） | `PlacementSolverTest` 新增 5 例 |
| T7 | R13 驾驶组件跟右手 0.20 m | ✅ `CockpitGearFollow`：掌心 + 手前向 × 0.20 m、捏合**上升沿**确认、越界 / 无手降级并限频提示 | `CockpitGearFollowTest` 7 例 |
| T8 | 补建 BUG-0301..0304 | ✅ 四份记录 + README 两表；`0301` 判为 **BUG-0162 第二次复现**（0162 次数已改 2） | `--check` 0 |
| T9 | WiFi ADB 链路（拔 USB 后） | ✅ `192.168.31.124:8020 state=device`、serial 与 USB 一致、logcat / 8766 / 空间截图三通道可用 | `artifacts/device-logs/20261208-0328-wifi-link/` |

---

## 2. 变更清单（文件级，供 review）

**主代码**

| 文件 | 改了什么 |
| --- | --- |
| `avatar/gesture/HandGestureClassifier.kt` | 捏合分母改**掌宽**（`INDEX_METACARPAL`↔`LITTLE_METACARPAL`）、`PINCH_MAX_RATIO 0.32→0.45`、新增绝对上限 `PINCH_MAX_DISTANCE_M = 0.020`、**删掉** `thumbPose != EXTENDED` 前置；剑指与捏合共用同一份掌宽 |
| `avatar/gesture/HandGesture.kt` | `thumbToIndexTipRatio` 注释改口径（掌宽） |
| `avatar/HandFrame.kt`（新增内容） | `palmM` / `palmPositionOf`：PALM→五掌骨平均 |
| `interaction/GrabProbe.kt`（新文件） | 抓握未命中心跳（1 s 限频、懒构造、零热路径分配） |
| `tablet/TabletGrab.kt` | 抓握点腕 → 掌心；`GRASP_SLACK_M = 0.040`（有效 9.5 cm）；2.5 m 只作读数上限 |
| `hud/HudDeckPage.kt` | `HudPageHit.InventoryRow.insideFraction`（格内归一化 v 比例） |
| `hud/adapter/HudDeckSurface.kt` / `HudDeckRig.kt` / `HudPanelAdapter.kt` / `tablet/CabinHudTap.kt` / `interaction/InteractiveSurfaceCatalog.kt` | 四屏平台可点面：随显隐挂 / 撤、只排队下一帧执行、与手柄扳机同一 uv→slot |
| `navsphere/NavSphereRenderState.kt` | `navSphereLinesVisible` **默认值改常显**（不再 `!hudPanelHidden`） |
| `placement/PlacementSolver.kt` | `ghostHalfExtentsM(item, immersiveCubeHalfM)`；新增 `immersiveCubeCenterM(...)` |
| `placement/adapter/SummonGhostRig.kt` | 虚影几何 → 单包围盒 12 棱；`immersiveCubeEdgeM` / `centerOverrideM` |
| `tablet/CockpitGearFollow.kt`（新文件） | 跟手 0.20 m 控制器（纯 Kotlin，零 SDK） |
| `tablet/PortholeEditorHost.kt` | `COCKPIT_GEAR` 走 `advanceCockpitGearPlacement`；确认读 `cockpitGearFollow.centerM`；HUD 平台点击量化日志（`格内`） |
| `telescope/adapter/TelescopeImageRig.kt` / `TelescopePanelRig.kt` | 删除改画面的降级（`setFrozenCover` / `setPreviewFrozen` / `FROZEN_COVER_COLOR`） |

**测试**：`HandPalmPositionTest`（新）、`GrabProbeTest`（新）、`CockpitGearFollowTest`（新）、
`PlacementSolverTest`（+5）、`TabletGrabTest`（+2）、`HandGestureClassifierTest`（掌宽组）、
`HudDeckContentTest` / `HudDeckSpecTest`（双列）、`HostBudgetRules`（530 函数，注明 `advanceCockpitGearPlacement`）。

**文档**：`docs/bugs/BUG-0301..0304`（新）、`BUG-0162`（复现历史 + 教训）、`bugs/README.md`、
`docs/changes/2026-12-08-hud4-two-column-ghost-box-and-hand-place.md`（状态 → 已实施）、
`docs/requirements/notes-2026-12-08.md`（R10–R13 → 已实现）、`tasks-2026-12-08-interaction-and-grab.md` §3、`docs/index/files.md`。

---

## 3. 校验记录

| 项 | 命令 | 结论 |
| --- | --- | --- |
| 全量单测（代码改完后） | `.\gradlew.bat :app:testDebugUnitTest` | **6035 例 / 0 失败**（本轮记录，见各 BUG 记录 §5） |
| 分组单测（本轮收尾复跑） | 见下 | **88 例 / 0 失败**：`HandGestureClassifierTest` 20、`TabletGrabTest` 15、`PlacementSolverTest` 15、`SpatialInputHubTest` 10、`HudDeckSurfaceTest` 9、`GrabProbeTest` 7、`CockpitGearFollowTest` 7、`NavSphereLinesVisibilityTest` 5 |
| 索引 | `python tools/index/build_index.py --check` | **退出码 0**（1 条既有 `[warn]`：`flight/TierTargetKind.kt` 无声明可抽，非本轮引入） |
| 真机 | — | 本轮**没有**装包、没有抓真机运行日志（未获"开始真机调试"授权）；WiFi 链路（`192.168.31.124:8020`）已在拔 USB 前打通并留用 |

分组复跑命令（下一轮照抄）：

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "*NavSphereLinesVisibilityTest*" --tests "*HudDeckSurfaceTest*" --tests "*TabletGrabTest*" --tests "*HandGestureClassifierTest*" --tests "*CockpitGearFollowTest*" --tests "*PlacementSolverTest*" --tests "*GrabProbeTest*" --tests "*SpatialInputHubTest*"
```

---

## 4. 未完成 / 卡点（**不要当成已修**）

| 项 | 状态 | 缺什么 |
| --- | --- | --- |
| **BUG-0305** 抓握 0 命中 | 观察中（应用侧已按 T1/T2 修：掌心口径统一 + 未命中心跳），**真机未复验** | 一次真机握拳 + 看 `GRAB-PROBE` 心跳（现在未命中也会打） |
| **BUG-0307** hud-4 落点偏低 | **blocked（B1）** | 一次真机 hud-4 点击，读 `uv` / `格内` / 同帧手柄射线 uv |
| **BUG-0306** 望远镜空白板 | 已修（删降级），真机未复验 | 1.5–2.0 m 站位看一眼支架屏是否还有星场 |
| **R12** 贴墙 / 落地 | 代码 + JVM 已过，**真机两形态未验** | 真机各放一次 |
| **R13** 跟手 0.20 m | 代码 + JVM 已过，**真机手感未验** | 真机抬手看虚影是否跟、捏合是否落得下 |
| **R11** 包围盒虚影 | 代码 + JVM 已过 | 真机看 12 棱是否"刚好包裹" |
| **R10** 双列字号 | JVM 宽高断言过 | 真机读一次 7 字格是否挤 |

---

## 5. 需要人工配合的真机验收（按这个顺序做，一条一读数）

> 前提：先对 Agent 说「开始真机调试」（授权会说才开工）。
> 打开前先 `hud status` 记一份基线，结束时再记一份。

1. **捏合（BUG-0302）**：眼看 hud-4 任意格 → 拇指食指捏合 5 次。
   期望日志每次 `捏合 → 排入一次点击` + `平台点击(GAZE_PINCH)`。
2. **hud-4 落点（BUG-0307）**：**手柄 R 键**点同一格 2 次、再用**眼追捏合**点同一格 2 次。
   期望两次的 `uv.v` 差 ≤ 半格（约 0.03）。差的数就是下一步校正量。
3. **抓握（BUG-0305）**：把手贴到平板前 3 cm，握拳 3 次。
   期望 `GRAB-PROBE` 心跳给出"掌心到板面距离 + 是否在可达内"。**这一条无论成不成都要读数**。
4. **望远镜（BUG-0306）**：站在望远镜前 1.5–2.0 m，看支架屏。
   期望 `支架屏 层=c1s1m1r1u0`（星场层在），画面有星场。
5. **星图两形态（R12）**：`hud item star_map` + 从 hud-4 放出 →
   一次对着地面捏合（落地）、一次对着墙捏合（贴墙）。期望虚影与最终位置**同高**、贴墙时不嵌进墙。
6. **驾驶组件跟手（R13）**：`hud item cockpit_gear` → 抬手，看虚影是否在掌心前 0.20 m 跟随；
   捏指确认。期望虚影不落地、不抖、确认后就位。
7. **双列（R10）**：看 hud-4 两列是否各 8 格、状态是否只用颜色、7 字名是否被截。

---

## 6. 注意事项（本轮的坑与约束）

1. **不要再用"单测绿 = 真机可用"**：抓握的 JVM 用例两端同源构造，永远命中；
   本轮的价值是补了"未命中也打"的日志，不是"证明修好了"。
2. **`HostBudgetRules` 已到 530 函数**：再加功能前先看预算，加函数必须改预算并写理由。
3. **BUG-0301 是"补 override 不够"的实例**：以后任何"开关解耦"的修复，回归锁必须锁**默认值**。
4. **BUG-0302 的 `thumbPose != EXTENDED` 别再写回来**：捏合时拇指必然被判成伸直（拇指尖贴食指尖 ⇒
   到食指根部距离大）。
5. **望远镜的降级只许"停算"，不许改画面**：`COVERED` 档现在只做眼距淡出。
6. 本轮**没有**动 `docs/knowledge-base/`：新增结论都是项目内部行为，不是平台事实。
7. WiFi 链路仍在（`192.168.31.124:8020`），**但没有得到"开始真机调试"的授权就没有装包 / 抓日志**；
   真机收工仍要先 `test-session finish` 再 `wifi-debug stop`。

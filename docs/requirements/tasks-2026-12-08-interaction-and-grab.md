# 任务文档：舱内交互标准 / 手势 HUD / 抓握规范（2026-12-07 ~ 12-08 会话）

- 建立：2026-12-08
- 触发：开发人员在本会话连续提出「标准交互规范」「剑指开合 HUD」「抓握两语义」，
  并在真机验收后报告 3 条具体缺陷
- 用途：把本会话所有需求**收成一张可勾选的表**，逐项校对「代码里到底接没接」，
  避免"口径已定但没接线"混进"已完成"
- 校对依据：源码路径 + 真机日志 `artifacts/device-logs/20261208-005418-grab-usb/host-logcat.log`
  （USB 安装，pid=24746，2026-12-08 00:54 起）
- 关联设计：[`design/interaction-standard.md`](../design/interaction-standard.md) ·
  [`design/grab-interaction.md`](../design/grab-interaction.md) ·
  [`design/interaction-affordance.md`](../design/interaction-affordance.md) ·
  [`design/navigation-hud.md`](../design/navigation-hud.md)

> **一句话结论（2026-12-08 第二轮真机后更新）**：交互标准、剑指开合 HUD、四屏接平台命中、
> 导航球准星解耦**已在真机通过**；**抓握全链路一次都没命中**（握拳键成立，见
> [BUG-0305](../bugs/BUG-0305-cabin-grab-never-enters-hit-test.md)），hud-4 眼追落点偏低
> （[BUG-0307](../bugs/BUG-0307-hud4-tap-lands-one-row-low.md)），望远镜支架屏被上一轮性能降级
> 改成空白板（[BUG-0306](../bugs/BUG-0306-telescope-panel-frozen-blank-plate.md)）。
> 本轮另收到 4 条新设计需求（hud-4 双列 / 包围盒虚影 / 星图贴墙落地 / 驾驶组件跟手），
> 见 [`notes-2026-12-08.md`](notes-2026-12-08.md)，**全部未实施**。
> 第一轮（12-07）的校对结论保留在 §2 / §3 原文里，状态以 §1 表与 §6 为准。

---

## 1. 需求总表

状态口径：`✅ 已实现` = 代码路径存在且有关闭条件的证据；`⚠️ 有缺陷` = 接了但真机行为不成立；
`⏳ 未接线` = 只有清单 / 口径，没有产品路径；`❌ 缺陷` = 用户真机观察到的失败。

| ID | 需求（本会话原话要点） | 代码落点 | 状态 |
| --- | --- | --- | --- |
| R1 | 「凡是我们自己做的 UI 界面，眼追和手势操作都不太适配……建立标准交互规范，新增 HUD / UI 必须接入」 | `interaction/InteractiveSurfaceCatalog.kt` · `platform/InteractableSurface.kt` · `interaction/adapter/SpatialInputHub.kt` · 准入闸 `test/architecture/SpatialInputRulesTest.kt` | ✅ 规范与闸已落地 |
| R1.1 | 四屏 HUD 必须能「眼追瞄准 + 捏合点击」 | 舱内 `hud/adapter/HudDeckSurface.kt` + `interaction/adapter/SpatialInputHub.kt`；地表 `hud/adapter/HudDeckRig.kt` | ✅ **真机已验证（2026-12-08 第二轮）**：平台点击落到 `hud.deck.panel`、`处理=true`（见 §6）；落点偏低另立 [BUG-0307](../bugs/BUG-0307-hud4-tap-lands-one-row-low.md) |
| R2 | 「剑指下滑=显示 HUD、上滑=隐藏 HUD；删除切换按钮；下滑比上滑灵敏 10%–15%」 | `avatar/gesture/SwordFingerSwipe.kt` · `PortholeEditorHost.sampleCabinHand` | ✅ 真机已验证 |
| R3 | 「用户 HUD 不应该被房间 mesh 遮挡」 | `HudPanelAdapter.create(depthTest = false)` · `hud/adapter/HudMeshFactory.kt` | ✅ 代码口径已落 |
| R4 | 「用户 HUD 中间区域左右夹角减少到 90 度全角，不用转头就能眼追瞄准」 | `HudDeckSpec.AZIMUTH_DEGREES = 30` + `PANEL_WIDTH_DEGREES = 16` ⇒ 半张角 38° | ✅ 76° 全角（≤ 90°） |
| R5 | 「各种物体都有抓握需求：即时抓握 + 自锁定抓握，手保持握拳」 | `interaction/GrabMode.kt` · `GrabCatalog.kt` · `GrabHold.kt` | ✅ 状态机与清单 |
| R5.1 | 飞行摇杆（杆即时 / 底座自锁）、速度推杆（同）、中央仪表台（自锁） | `cockpit/adapter/CockpitAssemblyRig.kt` 登记抓握点 · `CockpitFixtureGrab` | ✅ 已接线（真机未验证） |
| R5.2 | 望远镜镜筒 / 支架显示屏：即时抓握 | `interaction/GripKeySemantics` · `tablet/CabinFistKeys` · `PortholeEditorHost.advanceTelescopeView` | ⚠️ **真机未通过**：握拳键成立，适配器 0 命中（[BUG-0305](../bugs/BUG-0305-cabin-grab-never-enters-hit-test.md)） |
| R5.3 | 望远镜支架：自锁 3 s；拖动预览，松手重解球冠窗 + 重建挖孔 | `tablet/CabinTelescopeGrab` · `telescope/adapter/TelescopeRelocation` · `PortholeEditorHost.advanceTelescopeGrab` | ⚠️ **真机未通过**（0 命中，同 BUG-0305） |
| R5.4 | 舷窗玻璃：即时、仅吸附态、沿当前墙滑；外边框：自锁取下 + 20 cm / 20° 自动吸附 | `tablet/CabinPortholeGrab` · `window/render/PortholeGrabGeometry` · `PortholeEditorHost.advancePortholeGrab` | ⚠️ **真机未通过**（0 命中，同 BUG-0305）。2026-12-16 追加[注视并持续掐捏](../changes/2026-12-16-wall-window-pinch.md)，模拟器已验证，真机待验 |
| R5.5 | 平板电脑本体：即时抓握，跟手移动，松手落位存档 | `tablet/TabletGrab.kt` · `PortholeEditorHost.advanceTabletGrab` | ❌ **真机未通过**：`TABLET-GRAB` 0 条（BUG-0305） |
| R5.6 | 三维星图白桌 / 传送门门框：自锁定 | `tablet/CabinFurnitureGrab` · `starmap/adapter/StarMapTableGrab` · `portal/adapter/PortalFrameGrab` · `PortholeEditorHost.advanceFurnitureGrab` | ⚠️ **本轮不可验**：沉浸星图模式下白桌不存在、门只在 `DEBUG_CABIN_DOOR` 时存在；抓握总链路见 BUG-0305 |
| R6 | 家具位姿跨启动保存（`persist_all`） | `CabinLayoutStore.FixturePose` · `CockpitFixtureGrab.restoreLockedPoses / saveLockedPose` | ✅ 代码就绪（真机未验证） |
| R7 | 「导航球的准星不应算进玩家 HUD，玩家 HUD 仅那 4 块显示屏」 | `PortholeEditorHost` 的 `hudPanelHidden` → `navSphereLinesVisible` → `NavSphereRenderState` | ✅ **真机已验证（2026-12-08）**：`hud hide` 后 `nav lines` 仍为开 |
| R8 | 「HUD 显示屏上，眼动追踪点击按钮不可用」 | 平台命中 + `SpatialInputHub` + 捏合判据 | ✅ **真机已验证（2026-12-08）**：多次 `平台点击(GAZE_PINCH) … 处理=true`；遗留"落点偏低"→ [BUG-0307](../bugs/BUG-0307-hud4-tap-lands-one-row-low.md) |
| R9 | 「握拳抓取物体不可用，以平板即时抓起为例」 | `TabletGrab.overlaps` + 宿主手位置取值 | ❌ **真机未通过（2026-12-08 复现）**：升级为 [BUG-0305](../bugs/BUG-0305-cabin-grab-never-enters-hit-test.md)（四个适配器全哑，不再只是容差） |

---

## 2. 逐项校对

### 2.1 R7 导航球准星被 HUD 手势一起藏掉

**链路（三段都读过）**

1. 剑指上滑 → `setHudPanelVisible(false)` 写 `hudPanelHidden = true`
   （`app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt:15990`）。
2. 导航球渲染把整个"球面装饰层"交给同一个布尔：
   `linesVisible = navSphereLinesVisible(hudPanelHidden, navLinesOverride)`
   （同文件 `:14100`；`navsphere/NavSphereRenderState.kt:144` 的 `auto` 分支就是 `!hudPanelHidden`）。
3. 准星本身**直接等于**这个布尔：
   `reticle = state.linesVisible`
   （`navsphere/NavSphereRenderState.kt:115`）。

**判定**：代码与用户观察一致 —— 手势隐藏四屏时，准星 / 逃逸圈 / 目标箭头 / 读数
一起被收掉。BUG-0162 当初把 `nav lines` 与 `hud hide` 做成"可以覆盖"，但**默认值仍是跟随**，
产品路径（剑指手势）没有自己的开关，于是必然一起消失。

**修复口径（待实施）**：把"四屏显隐"与"球面装饰层显隐"拆成两个状态：
剑指手势只写四屏；`nav lines` 保持自己的默认（常显），`hud hide` 若要"干净场景"
显式调 `nav lines off`（调试通道本来就有）。锚点模型已按同一原则解耦
（`NavSphereRenderState.kt:115-118` 注释），准星应跟它一致而不是跟面板。

### 2.2 R8 四屏 HUD 眼追 + 捏合点不动

**两个独立根因，缺一都不会生效**

**根因 A：四屏没有平台可命中体积（结构性欠账）**

- `InteractiveSurfaceCatalog.kt:96-100`：`hud.deck.panel` 状态仍为 `PENDING`，
  文件里留的是 `TODO(交互标准)`；`HudDeckRig.kt:41-45` 的注释把接入步骤写清了但没做。
- 舱内 `PortholeEditorHost` 里 `spatialInput.register(...)` 只注册了出舱弹窗
  （`PortholeEditorHost.kt:3817`），四屏一次都没有注册。
- 平台事实（`design/interaction-standard.md` §1）：没挂 `CollisionComponent` +
  `InteractableComponent` 的实体，平台眼追 / 捏合**选不中**，`targetEntity` 恒 `null`。
- 真机日志把这条闭合了：系统侧确实收到了捏合
  （`PinchInputAction<Side::RIGHT>: right touch down pinch = 1 … hand tracking = true`），
  但同一刻的 `ViewRootImpl: onInputEvent Space Info[0]: entityUUID=-1 … hitHoverNodeIds=[]`；
  应用侧整份日志**没有一条** HUD 面板的 `INTERACT: 已挂可命中体积`（只有沉浸控制条的两条）。

⇒ 真机上"看着 HUD 按钮捏一下"**平台侧已经发生**，只是在选择阶段找不到实体而被丢弃；
这条与捏合分类无关。

**根因 B：捏合判据在真机的手尺度下不可达**

- 判据是"拇指尖 ↔ 食指尖 / 手尺度 ≤ 0.32"（`HandGestureClassifier.kt:49`）。
- 手尺度取"掌心 ↔ 中指近节"（`HandGestureClassifier.kt:416`），真机日志每帧都是
  `尺度=0.040m` —— 正好等于下限 `MIN_SCALE_M = 0.04`，说明原始值被夹到下限。
- 于是允许的捏合距离只剩 `0.32 × 0.040 = 1.28 cm`；日志里最接近的一次是
  `捏合=0.69`（≈2.8 cm），**必然判不出 PINCH**。
- 证据：整份真机日志没有一条 `CABIN-HAND: 捏合 → 排入一次点击`；而系统侧同一段时间
  连续收到 `right touch down pinch = 1`（捏合成立）。**平台说"捏了"，我们的分类器说"没捏"**。
  手部追踪、剑指、握拳都正常（`HAND: 手部追踪可用（26 关节）`、`手 → Sword`、`握拳开始`）。

**判定**："眼追点击不可用"= A（平台根本收不到）+ B（自建射线兜底也判不出捏合）。
两条都要修：A 决定"平台能不能选中"，B 决定"手势能不能产生一次点击"。

**修复口径（待实施）**

1. A：每屏挂 `attachInteractableSurface("hud.deck.panel")` + `setSurfaceInteractive(画出来, ...)`，
   宿主实现 `SpatialSurface`（点 → 槽位 → `hitAt` → 既有行/锁定动作），注册进 `spatialInputHub`；
   `InteractiveSurfaceCatalog` 改 `MIGRATED`，`PENDING_MAX` 减到 0。
2. B：捏合的尺度换成**掌宽**（食指掌骨 ↔ 小指掌骨，真机约 0.07–0.09 m）
   或改用绝对距离阈值；同时保留 `indexPose != CURLED && thumbPose != EXTENDED` 的形状约束。
   改完必须补 JVM 用例：`尺度=0.04` 与 `尺度=0.08` 两组输入下，2.5 cm 捏合都要判 PINCH。

### 2.3 R9 握拳抓取不生效（平板即时抓握）

**日志证据**

- 手部数据源正常，`握拳开始（抓握）` 出现 5 次（00:55:54 / 00:56:47 / 00:59:33 / 01:01:51 …）。
- 整份日志**没有一条** `TABLET-GRAB: 抓住平板`，也没有 `TABLET-GRAB: 松开平板`。
  ⇒ `TabletGrab.update` 从未进入 `started`，即 `overlaps(...)` 一直为 `false`。

**代码层判据（`tablet/TabletGrab.kt:74-104`）**

- 命中 = 手球心到"有厚度长方体"的距离 ≤ `HAND_RADIUS_M = 0.055 m`；
  板半厚 `0.006 m` ⇒ 掌心必须落在板中面 ±6.1 cm 以内。
- 宿主传的是 `hand.wrist.positionM`（`PortholeEditorHost.advanceTabletGrab`）。
  腕关节在掌心**后**约 6 cm（`AvatarHandBinding.WRIST_BACK_M = 0.06` 同一口径），
  真正贴板的是掌心；用腕位置时，手已经贴到板面也常常超出 6.1 cm。
- 另外整条链路**没有任何距离读数**，所以"没抓到"在日志里只剩"没有那一行"，
  无法区分"手没到"与"判据太紧"。

**判定**：即时抓握的语义没问题，**接触判据与采样点**错了：薄板的容差本就只有 6 cm，
再拿腕点去判，实际容差只剩 0–1 cm。

**修复口径（待实施）**：

1. 命中点改用掌心：`HandFrame` 增加 `palm`（`PALM` 关节优先，缺失时退回五掌骨均值，
   分类器里已有同一份实现），平板 / 座舱抓握统一用它；腕点只保留给"手挂件"。
2. 薄板容差改为"掌心到板面距离 ≤ 手半径 + 板面吸附带"（建议 0.055 + 0.04 = 0.095 m），
   仍远小于"隔空抓"的距离，不会误触。
3. 握拳保持时每 0.5 s 打一条一次性诊断：掌心位置 / 板心 / 局部三轴距离 / 是否重叠，
   让下一次真机验收能直接读出"差几厘米"。

### 2.4 抓握清单的接线缺口（回答"是否存在未完成的缺失"）

`GrabCatalog` 12 个部位里，**只有 5 个**真正接进产品路径：

| 部位 | 语义 | 接线 |
| --- | --- | --- |
| `joystick.lever` / `joystick` | 即时 / 自锁 | ✅ `CockpitAssemblyRig` 登记 + `CockpitFixtureGrab` |
| `throttle.lever` / `throttle` | 即时 / 自锁 | ✅ 同上 |
| `console` | 自锁 | ✅ 同上 |
| `tablet` | 即时 | ⚠️ 宿主直连（未走 `GrabCatalog`），且抓不到（R9） |
| `telescope.tube` / `telescope.screen` | 即时 | ⚠️ 旧握持 / 扳机路径，未接"握拳" |
| `telescope.stand` | 自锁 | ⏳ 无 |
| `porthole.glass` / `porthole` | 即时 / 自锁 | ⏳ 无 |
| `starmap` / `portal` | 自锁 | ⏳ 无 |

⇒ **是的，存在未完成的缺失**。设计文档 `design/grab-interaction.md` 已把它们标成
`⏳ 口径已定（用户 2026-12-07），未接线`，这次校对确认该状态没有变化。

---

## 3. 未完成工作（按建议顺序）

> 修复时按 `bug-knowledge-base.mdc` 建档。**2026-12-08 自主迭代轮已结清**：
> R7 → [BUG-0301](../bugs/BUG-0301-hud-hide-also-hides-nav-sphere-lines.md)（实为
> [BUG-0162](../bugs/BUG-0162-nav-sphere-invisible-in-recording.md) 第二次复现，0162 次数已改 2）；
> R8-B → [BUG-0302](../bugs/BUG-0302-pinch-never-classified.md)；R8-A → [BUG-0303](../bugs/BUG-0303-hud-panels-missing-platform-hit-surface.md)；
> R9 → [BUG-0304](../bugs/BUG-0304-tablet-grab-wrist-instead-of-palm.md)。四条均已进 README 两表。

| 序 | 事项 | 对应需求 | 状态（2026-12-08 自主迭代轮） |
| --- | --- | --- | --- |
| 1 | 准星 / 球面装饰与四屏显隐解耦 | R7 | ✅ 已修（默认值改为常显；JVM 5 例绿；剑指路径真机未复验） |
| 2 | 捏合判据改用掌宽 + JVM 用例 | R8-B | ✅ 已修（掌宽分母 + 删 `thumbPose` 前置；JVM 20 例绿；真机未复验） |
| 3 | 四屏接平台命中 + 路由（舱内 / 地表两份装配） | R8-A · R1.1 | ✅ 已修（真机 `GAZE_PINCH 处理=true` ≥5 次；地表与"收起后不吃点击"未验） |
| 4 | 平板抓握改掌心 + 容差 + 诊断 | R9 | ✅ 已修（腕 → 掌心 + `GRASP_SLACK_M=0.040`，有效 9.5 cm；JVM 15 例绿；真机手感未验） |
| 5 | 舷窗玻璃 / 外边框 | R5.4 | 有可复用的 `moveWindow` / 吸附判定 |
| 6 | 望远镜支架 release_rebuild | R5.3 | 需要与球冠窗 / 挖孔 / 窗内宇宙一起重建，成本最高 |
| 7 | 星图桌 / 传送门门框 | R5.6 | ✅ 2026-12-08 已接线（`CabinFurnitureGrab` + 两个 adapter）；门体仍只在 `DEBUG_CABIN_DOOR` 时存在 |
| 8 | 望远镜镜筒 / 支架屏并入握拳 | R5.2 | 现有握持路径可用，属于语义统一，不阻塞验收 |

---

## 4. 验证口径（本轮校对用到的）

| 判据 | 结论 | 档位 |
| --- | --- | --- |
| 剑指上滑隐藏 / 下滑显示，且下滑阈值低 12.5% | `swipe up … 隐藏 HUD 面板`、`swipe down … 展开 HUD 面板` | 真机已验证 |
| 四屏张角 76° 全角（≤ 90°） | 常量 30° + 16°/2 | 代码口径（真机未量角） |
| HUD 不被房间网格遮挡 | `depthTest = false` 的材质路径 | 代码口径（真机未做 A/B 像素判据） |
| 手部追踪 + 握拳 + 剑指可用 | `HAND: 26 关节`、`握拳开始`、`手 → Sword` | 真机已验证 |
| 捏合分类 | 日志 `尺度=0.040m 捏合=0.69`，无一次 PINCH | 真机已验证（判据不可用） |
| 平板抓握 | 无 `TABLET-GRAB` 日志 | 真机已验证（未抓住） |
| 舱内三件套自锁抓握 | 无 `COCKPIT-GRAB` 日志（本轮未尝试） | 未验证 |
| 家具位姿持久化 | 代码路径存在，本轮未搬动 | 未验证 |
| 舷窗 / 望远镜支架 / 星图桌 / 传送门抓握 | 无实现 | 未实现 |

---

## 5. 未决问题

1. 四屏接平台命中后，**平台落点是视图局部像素**（BUG-0300 已记），
   路由到具体槽位需要 `targetEntity` 或几何回投；实现前先确认 `SpatialTapValue.targetEntity`
   在真机上是否真的带回命中的实体（目前只在沉浸控制条上验过）。
2. 捏合改尺度后，`PINCH_MAX_RATIO` 是否需要同步重标定（现有 0.32 是按"掌心→中指近节"定的）。
3. 自锁定抓握的 3 s 在真机上未做一次完整验收，**不要**先按"已实现"写进需求状态。

---

## 6. 2026-12-08 第二轮真机验收（本轮只取证，不改代码）

设备：PICO Space Pro `PB3110MGLB140225B`，无线 ADB 8020，2026-12-08 02:44 调试包。
日志：`artifacts/device-logs/20261208-024302-grab-accept/host-logcat.log`。

| 判据 | 读数 | 结论 | 档位 |
| --- | --- | --- | --- |
| 帧率 / 负载 | `RES: 间隔均=11.7ms p95=11.1 最大=22.2 帧体均=8.6ms → 85.7fps`；GPU 66.1%、CPU 16.9% (8 核)、PSS 421 MB | 设备健康，卡顿不是本轮缺陷来源 | 真机已验证 |
| 握拳键（右手） | `CABIN-HAND: 握拳开始（抓握） · 右手` ×17 | 手势分类成立 | 真机已验证 |
| 握拳键（左手） | 同串 ×6 | 成立 | 真机已验证 |
| 抓握命中 | `PORTHOLE-GRAB` / `TELESCOPE-GRAB` / `TABLET-GRAB` / `FURNITURE-GRAB` 命中行 **0 条** | **未通过** → BUG-0305 | 真机已验证（失败） |
| 抓握状态机 | `cockpit status` → `抓握=IDLE 语义=— 目标=— 进度=0%` | 同上 | 真机已验证（失败） |
| 四屏平台命中 | `SPATIAL-INPUT: 平台点击(GAZE_PINCH) … 面=hud.deck.panel 处理=true` ×5+ | **通过**（R1.1 / R8-A） | 真机已验证 |
| hud-4 落点 | 10 次点击记录 `uv`；`(0.38,0.25)`→星图、`(0.48,0.45)`→望远镜 | 行映射正确，落点整体偏低 → BUG-0307 | 真机已验证 |
| 导航球准星 | `hud hide` 后 `nav status` 仍 `线条=开（默认）` | **通过**（R7） | 真机已验证 |
| 望远镜支架屏 | `目镜 距离=1.737m` + `支架屏 层=c1s0m1r1u0` | **失败** → BUG-0306 | 真机已验证 |
| 星图桌 / 传送门抓握 | `immersiveChartActive=true`（白桌未建）、门未开 | 不可验 | 未验证 |
| 抓握 3 s 自锁手感 | 从未进入 `CHARGING` | 不可验 | 未验证 |

**本轮没有做**（别当成"验过"）：

- 手柄握持键路径（同一帧没有手柄事件）；
- R12 星图贴墙 / 落地两条形态；
- R10 / R11 / R13 三条新设计（代码未改）；
- 任何帧预算 / 观感 A/B（不属于本缺陷范围）。

---

## 7. 新需求（12 月 8 日提出，R11–R13 于 12 月 16 日更新）

详见 [`notes-2026-12-08.md`](notes-2026-12-08.md) §1 与
[修改报告](../changes/2026-12-08-hud4-two-column-ghost-box-and-hand-place.md)：

| ID | 内容 | 状态 |
| --- | --- | --- |
| R10 | hud-4 改左右两列、每列 ≤ 8 个按钮、去掉状态文字、用颜色表状态 | 已实现（JVM 已验证，真机未验） |
| R11 | 放出虚影改"刚好包裹物体的长方体"；沉浸星图 = 显示范围立方体 | 已实现。[驾驶组件按三件实际包络取并集，星图取显示范围](../changes/2026-12-16-hud4-hand-placement.md)。原反馈见 [BUG-0310](../bugs/BUG-0310-placement-ghost-box-not-matching-asset-envelope.md) |
| R12 | 星图可贴墙 / 可落地（两条形态都要真机验收） | 2026-12-16 已替代。现按[默认手跟随并凌空确认](../design/navigation-hud.md)，取消两项贴面验收 |
| R13 | 驾驶组件虚影跟随右手 0.20 m、捏指确认 | 已实现。2026-12-16 改为可选默认手，含腕部偏航，模拟器已验证，真机待验。原反馈见 [BUG-0308](../bugs/BUG-0308-cockpit-gear-snaps-to-floor-on-confirm.md) |

放下星图后的手势见 §9 R18。2026-12-16 已实现[选中圈菜单与结构选取分流](../changes/2026-12-16-chart-selection-menu.md)，单手平移、双手缩放沿用星图 §5。

---

## 8. 2026-12-08 04:20 第三轮反馈（放置三件 + 抓握复现）

用户一次性提出 4 条反馈，本轮**先落档、随后同轮修完**（用户选定 `fix_all`）。
逐条落点：

| ID | 用户原话要点 | 类别 | 状态 | 落点 |
| --- | --- | --- | --- | --- |
| D4 | 「驾驶组件，我准备悬空放置，但是放置后直接贴地了，释放时跟手动作没有做好」 | 缺陷 | **已修复 · 待真机** | [BUG-0308](../bugs/BUG-0308-cockpit-gear-snaps-to-floor-on-confirm.md) |
| D5 | 「正在释放的物体长方体建模不应该被房间场景 mesh 遮挡，此时还不属于真实物体」 | 缺陷 | **已修复 · 待真机** | [BUG-0309](../bugs/BUG-0309-placement-ghost-occluded-by-room-mesh.md) |
| D6 | 「应该是扁平的长方体，但是放置时却是高而窄的立方体……应该刚好包裹此物体」 | 缺陷 | **已修复 · 待真机** | [BUG-0310](../bugs/BUG-0310-placement-ghost-box-not-matching-asset-envelope.md) |
| D1′ | 「抓握手势功能依然未实现，是选取的握拳手势难以识别吗？即时抓握的平板无法被抓握」 | 缺陷（第 2 次复现） | **已修复 · 待真机** | [BUG-0305](../bugs/BUG-0305-cabin-grab-never-enters-hit-test.md) |
| D7 | 「HUD 的高度不跟头显，在很高的位置」（症状 `pinned`，目标 `eye_level`） | 缺陷 | **已修复 · 待真机** | [BUG-0311](../bugs/BUG-0311-hud-pinned-at-standing-eye-height.md) |

### 8.1 R14 新增：各物品的放置面约束（用户给的分工）

| 物品 | 允许放置面 |
| --- | --- |
| 驾驶组件 | **凌空**（含高度） |
| 天文望远镜 | **必须贴墙** |
| 星图 | 原定贴墙或贴地。2026-12-16 改为与驾驶组件相同的跟手凌空放置 |
| 平板电脑 | **直接出现在玩家眼前**（不走布置模式） |
| 多媒体浏览器 | 动作入口，无虚影 |

### 8.2 新增两条口径（Agent 提出，写进缺陷记录的不变式）

1. **虚影是叠加层**：任何布置虚影都必须 `setDepthTest(false)`；确认后的实物必须恢复深度测试
   （见 BUG-0309 不变式）。
2. **虚影尺寸必须可对账**：盒子的每个尺寸都要能指到一份实测包络，不许是拍的；
   驾驶组件那条额外加"半高 < 半宽"断言，防止再退回"高而窄"
   （见 BUG-0310 §4）。

### 8.3 下一步（按依赖顺序）

1. ~~取一轮抓握日志，把"握拳识别不出来"与"识别出来但没命中"分开~~ **已完成**：
   根因是**握拳被判成剑指**（`手势=SWORD` + 四指 `CURLED` 同帧出现）；
2. ~~改分类器（剑指改用本帧手指姿态 + 握拳优先 + 抬高腕距阈值）+ 补 3 条纯函数锁~~ **已完成**；
3. ~~虚影与确认同源（驾驶组件按并集包络重算）~~ **已完成**（权威表 `PlacementEnvelope` 未建时只修了被报的这件；
   **2026-12-08 09:00 已补建**，名字为 `placement/PlacementRules`，见
   [修改报告](../changes/2026-12-08-placement-rule-authority-table.md)）；
4. ~~`moveGearTo` 支持 y + 下限夹取~~ **已完成**；
5. ~~虚影关深度测试~~ **已完成**；
6. ~~按 R14 逐件收紧放置面约束~~ **已完成（模拟器）**：`PlacementRules` 一行一件登记
   「放置方式 + 允许面」；模拟器 `hud place probe` 四件读数全部符合 R14
   （驾驶组件 `FREE + HAND_FOLLOW`、星图 `EITHER`、望远镜 `WALL` 且拒绝确认、平板 `IN_FRONT` 不进布置）。
   上述为 12 月 8 日记录。星图贴墙测试已由[跟手放置验收](../changes/2026-12-16-hud4-hand-placement.md)替代。
7. 真机复验（握拳抓平板、坐下看 HUD 高度、切换默认手后凌空放驾驶组件与星图、注视贴墙舷窗并保持掐捏）。

---

## 9. 2026-12-08 审计补录：原话里有、这张表里丢掉的需求（R15–R19）

> 来源：`docs/requirements/user-messages-and-decisions-2026-12-08.md` 会话 A 的原话
>（2026-12-08 06:04「5 条建议 + 2 个问题」）。
> 这五条当时只写进 `notes-2026-12-08.md` 的「已定口径、未实施」，**没有进入本任务表**，
> 于是后续几轮按任务表开工时全部漏掉。2026-12-08 22:5x 的独立审计发现并补录于此。

| ID | 需求（原话要点） | 设计落点 | 状态（2026-12-08 审计） | 前置 / 判据 |
| --- | --- | --- | --- | --- |
| R15 | **即时抓握优先于自锁定**：手横跨两区时即时生效、自锁定失效（建议 3） | `design/grab-interaction.md` §4.3 | **❌ 未实现**：`CockpitFixtureGrab.hitFixture` 按 `gap` 取**最近**（`cockpit/adapter/CockpitFixtureGrab.kt:570-583`，注释明确否决"第一件优先"）；`interaction/GrabCatalog.kt:132-149` 的顺序表无调用方 | 前置：R5 抓握已能命中（BUG-0305 已修）。判据：同一只手同时落在推杆与其底座时，日志的"目标="必须是推杆；补纯函数锁 `grabPartPriority` |
| R16 | **双手规则**：双手都要能抓；单手同时只抓一件；同一件可双手；无双手语义时**后抓者接管**（建议 4） | `design/grab-interaction.md` §4.4 | **⚠️ 实现与原话相反**：`interaction/HandOwnership.resolveHandController` 是"先到者锁定 + 全局单控制手 + 右手优先"（`:49-80`，注释 `:11-19`），`PortholeEditorHost:4900` 每帧只喂一只手 ⇒ 同件双手/后抓接管不可能。**2026-12-08 23:5x 开发人员已拍板：按原话改**（见 [`changes/2026-12-08-record-player-scope-decisions.md`](../changes/2026-12-08-record-player-scope-decisions.md) §2.4） | 下一轮单独开一轮做：先落纯函数（每手一份状态 + 后抓接管 + 同件双手位置/姿态融合），再改宿主与 5 个适配器；判据：左手先握 A、右手再握同件 B 时日志出现"接管 左→右"且物体不抖 |
| R17 | **交互源开关**：每类源一个宏开关，只开放 `GAZE_PINCH/DIRECT_PINCH/POKE`（建议 5 + 06:17 修正） | `design/interaction-standard.md` §2.4 | **✅ 代码已实现**（审计更正）：`HudPointerSource` 已删除并改名 `hud/HoverRaySource`，默认眼追优先；`interaction/InputSourceSwitch.PRODUCT` 已接 `SpatialClickRouter`。**文档状态列过期**（`requirements/index.md:13`、`interaction-standard.md:140` 仍写"未实施 / 只开手势"） | 只剩改文档；残留 R4/R5 归 BUG-0307 |
| R18 | **星图三条**：食指触碰天文结构即选中；双手在星图区内同时抓握=拉伸/挤压；单手抓握拖动=平移（需求重提） | [星图 §5](../design/immersive-star-map.md) | 手部输入已接通，原食指触碰选中已改为掐捏 | 视线在菜单内操作按钮，移出后按当前容器选取。单手平移、双手缩放 |
| R19 | 星图设置页用自回中轮盘连续平移，支持斜向，松手保留星图位置 | [星图 §10.1.3](../design/immersive-star-map.md) | 已实现，2026-12-17 模拟器注入通过，真机待验 | 与飞行轮盘共用 12% 死区，回中只更新手柄 |

> 维护约定：这五条以后**以本表状态为准**，`notes-2026-12-08.md` 只作原话记录；
> 任何一条做完都要同时改本表与 §7 的索引。
>
> **执行顺序（2026-12-08 23:48 开发人员定）**：R15 并进座舱抓握的 Phase C（先做 HUD 眼手协同，再做座舱抓握）；
> R16 双手规则排在其后单独一轮；R18 / R19（星图）与唱片机同属 Phase X。
> 施工清单与门槛见 [`tasks-2026-12-09-hud-hand-eye-then-cockpit-grab.md`](tasks-2026-12-09-hud-hand-eye-then-cockpit-grab.md) §0。

## 2026-12-17 连续抓握与重叠选择

开发人员提出，均已实现。以下条款更新起抓和释放行为，验证范围见[联测报告](../changes/2026-12-17-grab.md)。

1. 连续抓放遇到过期手形后应能恢复。长握、短暂遮挡或快速拖动不应频繁掉抓。见[抓握规范 §1.3](../design/grab-interaction.md)和 [BUG-0405](../bugs/BUG-0405-grab-recovery.md)。真机异常仍待佩戴复测。
2. 贴墙玻璃隔空平移要求先捏一次预备，松开后在首次按下起 1 秒内再次捏住。见[舷窗编辑器](../design/porthole-editor.md)。
3. 重叠时按平板、仪表台、速度推杆、飞行摇杆、蜂鸟停歇杆、天体唱片机、天体唱片、舷窗、星图抓握平移的顺序起抓。见[抓握规范 §4.3](../design/grab-interaction.md)。

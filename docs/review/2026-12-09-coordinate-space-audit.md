# 坐标空间审查：还有哪些入点该换算但没有换算

- 日期：2026-12-09
- 触发：开发人员要求「审查项目，分析还有哪些坐标应该转换但是没有做转换的地方」
- 影响面：交互判定（眼位阈值）· 画面摆位（实体相对房间）· 其它 Stage 的同类问题
- 上游记录：[BUG-0328](../bugs/BUG-0328-grab-point-offset-wrist-world-axis-nearest-shell.md) §11/§12 ·
  [2026-12-09-grab-visual-offset](2026-12-09-grab-visual-offset.md) §11

---

## 0. 一句话结论

舱内**手帧**与**手柄位姿**已经换算（BUG-0328 的修复），但 **`HMDTrackingProvider`（头/眼位）与
`PlaneTrackingManager` / `MeshTrackingManager`（房间几何）这两条最大的入口仍然原样使用**。
它们造成的问题不是"手抓不到"，而是两类：

| 类别 | 形态 | 玩家感受 | 审查时状态 | 本轮（§11） |
| --- | --- | --- | --- | --- |
| **A 真不一致** | 真实眼位（Stage）与 content 实体做**距离/角度阈值**判定 | "要探头进目镜 26 cm 才接管"、"回舱弹窗晚 26 cm 才弹" | 全部未换算 | **A1–A3 已修**（A4 随 A2） |
| **B 摆位偏** | 用 Stage 数写 content 实体（或反过来） | 整屋模型相对真实房间偏一个 `T`（窗离墙、HUD 离脸、座舱离地） | 全部未换算 | **B1/B2/B3/B7 随眼位入口已修**；B4/B5/B6/B8 未修 |
| **C 其它 Stage** | 地表 / 媒体沉浸 / 沉浸星图各有独立 `SpatialView`，各有自己的 `T` | 同 A/B，但发生在另一个 Stage | 全部未换算 |

> 档位说明：本文是**静态代码审查 + 一处真机实测**。`Δ=(0.000, 0.000, −0.256) m` 为
> `真机已验证`（PICO Space Pro `PB3110MGLB140225B`，2026-12-09）；其余条目均为
> `未验证` 的推理，每条都给了可执行的验证判据（§9）。

---

## 1. 判据：两个空间差什么

实测（`SPACE-FRAME` 日志，真机已验证）：

```
raw(Stage)=(-0.21, 0.51, 0.17)  content=(-0.21, 0.51, -0.08)  Δ=(0.000, 0.000, -0.256) |Δ|=25.6cm
```

即 `content = stage + d`，`d = (0, 0, −0.256) m`；逆变换 `stage = content − d`。
**这台设备、这个房间里**旋转是单位阵、只有平移；但这是巧合，不是契约：

- `stage` 原点 = 会话开始时的脚下；
- `content` 原点 = `SpatialView` 包围盒中心（官方原文）；
- 换房间、换站位、`SpatialView` 重建都会让 `(R, T)` 变。

所以**任何"加一个固定 26 cm 偏移"的修法都是错的**，必须走 `convertPositionFrom /
convertRotationFrom`（`StageToContentFrame` 已经封装了正确写法）。

---

## 2. 已换算（本轮已完成，不要重复做）

| # | 入点 | 位置 | 说明 |
| --- | --- | --- | --- |
| 1 | 手帧 26 关节 + 捏合点 | `tablet/PortholeEditorHost.kt:4871` `sampleCabinHand()` | 经 `stageFrame.toContent(frame)` |
| 2 | 手柄腕位姿（位置 + 前向/上向） | `PortholeEditorHost.kt:4946` `contentControllerPoses()` | 给抓握 / 望远镜用 |
| 3 | 抓握标定采集的食指尖 | `tablet/GrabCalibrationHost.kt:130` → `sampleCabinHand()` | 间接已换算（见 §8.3 的迁移问题） |

**注意**：`StageToContentFrame` 的锚点实体是**每个 `SpatialView` 各一个**。舱内已有一个，
地表 / 媒体 / 星图都还没有。

---

## 3. A 类：真实不一致 —— 眼位与 content 实体做阈值判定

这一类是**修好手之后最容易漏、也最容易被玩家骂**的：手已经换算了，眼没有。

> **现状（2026-12-09 第二轮复核）**：A1–A4 **四条全部已落地**，但落点不在判定函数里 ——
> `isAtTelescopeEyepiece()` / `activityPoseSample()` / `advanceBoardPrompt()` 一行都没改，
> 改的是它们**共用的眼位入口**（`PortholeEditorHost.currentEyePositionM()`、
> `SurfaceStage.contentHeadPose()`）。判定函数吃到的已经是 content，距离自动同域。
> 下面每条保留"修复前"的写法与症状，作为回归时的对照；
> 本轮另加了静态闸 [`StageSpaceRules`](../../app/src/test/java/com/spacetraveler/architecture/StageSpaceRules.kt)
> 把"平台追踪数据只允许出现在 6 个适配层文件"钉死，防止出现第 16 个漏换算的入点。

### A1 望远镜目镜接管（距离判定，硬伤）

- 位置：`tablet/PortholeEditorHost.kt:5879` `isAtTelescopeEyepiece()`，
  阈值 `TelescopeAim.ENGAGE_RADIUS_M = 0.35 m`
- 输入：`eye = currentEyePositionM()` → **content**（修复前返回 Stage，§11 已改）
- 比较对象：`rig.eyeCupWorldPositionM()` → **content**
- 症状：玩家把眼睛贴到**看见的**目镜上时，Stage 数值上还差 `|d| ≈ 25.6 cm`，
  判定不成立 → 不接管瞄准；要不接管就得把头往镜筒里伸 26 cm（或永远不接管）。
- 修法：`eye` 先 `stageFrame.toContent(...)` 再算 `dx/dy/dz`。

### A2 舷窗档位判定的"距离参与项"

- 位置：`PortholeEditorHost.kt:14637` `activityPoseSample()`（修复前 `eyeM` 为 Stage，现走 `currentEyePositionM()`）→
  `window/activity/WindowActivityCulling.kt:150` `visibleAngle`
- 输入：眼位 Stage；窗口角点 content
- 症状分两种：
  - 窗**钉在墙上**（不跟眼）：眼→窗相对方向被 `T` 改变，2 m 距离上 26 cm ≈ 7°，
    跨档边界时档位跳变（星空整片消失/出现，形态同 BUG-0054）；
  - 窗**跟眼**（`followEye`）：`T` 在"角点 − 眼"里抵消，夹角不受影响。
- 修法：先把 `eyeM` 换算成 content，再交给 `WindowActivityCulling`。
  （这样两种摆位模式下都正确，不必依赖"窗是否跟眼"。）

### A3 地表回舱弹窗（距离判定，硬伤 43%）

- 位置：`content/SurfaceStage.kt:515` `advanceBoardPrompt()`
- 输入：`eye = contentHeadPose()?.positionM` → **content**（修复前是 `hmd.current()?.positionM` = Stage）
- 比较对象：`beacon`（接引光柱，content 实体）
- 阈值：进入 `0.60 m` 显示、离开 `0.75 m` 消失
- 症状：26 cm 的偏移相对 0.6 m 阈值是 **43%** —— 弹窗早触发（人还在光柱外）或晚触发
  （已经穿过光柱）。这是最容易复现的一条。
- 修法：地表 Stage 自己的 `StageToContentFrame`（见 C1）换算 `eye`。

### A4 窗口活跃度 / 视锥 culling 的边界

- 位置：`WindowActivityCulling` 同一个 `eyeM` 入口（由 A2 的调用方提供）
- 症状：视锥边界整体偏 26 cm；多数情况下不影响（视锥宽），但边界帧会闪烁。
- 修法：随 A2 一起修好，无需单独改。

---

## 4. B 类：用 Stage 数写 content 实体 —— 整屋偏 `T`

这一类的共同形态：**数值是从 Stage 量抄来的，却被写进 `TransformComponent`（content）**。
所有用同一个 `T` 摆出来的东西彼此自洽，所以**单看画面"不歪"**；但它们相对
**真实房间（墙/地板/家具）** 和 **平台面片（面板/窗口）** 都偏了 26 cm。

> 关键机制：为什么"手修好了、这些没修"反而一致？
> 手 content 数 = `stage + d`，实体 content 数 = `stage`（原样抄）。
> 判定时两者差 `d` —— 而实体画出来在 `content − d` 的位置。
> 于是"手贴到看得见的模型"正好成立（数值上解出 `手真实位置 = 实体视觉位置`）。
> **一致性是靠两处错误抵消出来的**，不是真的对。

| # | 位置 | 写进 content 的 Stage 量 | 视觉症状（相对真实房间） |
| --- | --- | --- | --- |
| B1 | `PortholeEditorHost.kt:14559` `baseViewerPose()` | `eyeM = head.positionM` | HUD 四屏、平板、圆盖、出舱弹窗全部以眼为基点，整体离玩家多/少 26 cm；HUD 深度判定与平台面片不一致 |
| B2 | `PortholeEditorHost.kt:5966` `placeTabletInFrontOfViewer()` | 同上（`applyTabletPose`） | 平板召唤位置相对真实头位偏 `d` |
| B3 | `PortholeEditorHost.kt:15470` `applyHudPlacement()` + `hud/adapter/HudDeckRig.kt:184/252` | `eyeM`（Stage） | 四屏 HUD 的"眼前 0.75 m"实际是 0.75 m ± `d` 的投影 |
| B4 | `PortholeEditorHost.kt:16698` `placementRoomOf()` | `wall.center` / `floorReferenceYOf()`（Stage） | **舷窗/望远镜离墙 26 cm**（窗飘在墙外）；虚影落点偏；遮挡体偏 |
| B4b | `room/adapter/RoomMeshOccluder.kt` `buildOccluderEntity()` / `rebuildNodeIfCarved()` | 锚点 `transform.position` + 顶点（Stage） | 整块逐像素遮挡体偏 26 cm：舷窗边缘出现错位亮/暗带，吸附区**挖孔挖在窗旁边** |
| B5 | `cockpit/CockpitLayout.kt:8/28` 装配根 | 设计口径写明"Stage 坐标，原点在玩家脚下" | 座舱三件套整体离玩家/离地一个 `d` |
| B6 | `cockpit/CockpitSupportSurface.kt:70-82` `supportYM()` | `floorYM` / slab `topYM`（Stage） | 座舱高度偏（本轮 `d` 的 y 分量为 0 所以看不出来；换房间/换站姿 `R` 变了就会露） |
| B7 | `PortholeEditorHost.kt:12497` `defaultNavAnchorPosition()` / `navAnchorPositionM` | `viewer.eyeM` + 偏移 | 导航锚点（中央球定位）偏 |
| B8 | `starmap/immersive/adapter/ImmersiveStarMapHost.kt:288-323` `anchorStageM` | 眼位（Stage）当立方体锚点 | 沉浸星图立方体整体偏 `d`（其内部射线因同域自洽，命中不歪） |

**修法（两类，任选其一但必须整链统一）**：

1. **推荐**：把 `eyeM` / 房间几何在**入口处**换算成 content（一处换算，下游不动）。
   这样 HUD、平板、锚点、窗、座舱全部自动落回正确位置（它们都是"相对眼/相对墙"摆的）。
2. 不推荐：把每个摆位点各自加 `d` —— 会散落在十几处，且换房间就错。

---

## 5. C 类：其它 Stage（每个都有自己独立的 `T`）

`SpatialView` 一共有 6 个实例，舱内之外的每一个都需要自己的 `StageToContentFrame`：

| # | Stage | 位置 | 未换算的输入 |
| --- | --- | --- | --- |
| C1 | 地表 `SurfaceStage` / `SurfaceWorldRig` | `content/SurfaceStage.kt:254/262/368`；`content/SurfaceWorldRig.kt:2210` | 头姿（A3 已列）、手柄射线、眼追射线、手帧（手挂件 + 手枪指向） |
| C2 | 媒体沉浸 `MediaImmersivePage` | `media/adapter/MediaImmersivePage.kt:110-116/196/203` | `hmd.current()`、`controllerRay.currentRay()`、`eyeRay.currentRay()`、`handSource.sample()`；控制条是 content 实体 |
| C3 | 沉浸星图 `ImmersiveStarMapHost` | `starmap/immersive/adapter/ImmersiveStarMapHost.kt:295/596` | `eyeStageM`、手柄射线 |
| C4 | 窗口页 `MediaScreenPage` / `BrowserPageLayer` | — | 只用平台落点（正确），**无追踪入点，不用改** |
| C5 | 调试探针（`debug/probe/surface/*`） | 各自 `HmdPoseSource` | 只服务调试取证，可不动（但读数会带 `T`，解读时要注意） |

**地表 Stage 的额外风险**：`SurfaceWorldRig` 的手挂件走
`AvatarHandBinding.targetOf(frame)`（`avatar/AvatarHandBinding.kt:82`），注释写的是
"Stage 坐标"，直接把 Stage 腕位写进形象实体。修 C1 时**必须连手一起修**，
否则会出现"手换算了、模型没换"的新不一致（比现在更糟）。

---

## 6. 已经正确、不要动的

| 位置 | 为什么正确 |
| --- | --- |
| `interaction/adapter/SpatialTapSource.kt:168` `spacePointOf()` | `convertPosition(Vector3(x,y,z), ViewCoordinateSpace.Local, localSpatialCoordinateSpace)` —— 平台给的"视图局部像素 → 内容空间米"，口径就是实体坐标 |
| `interaction/adapter/SpatialInputHub.kt:90` | 只是 `spacePointOf` 的转发，唯一口径 |
| `platform/CabinLayoutStore.kt` | 持久化的是 content 数，恢复时写回 content —— 已经是正确域 |
| `tablet/HmdPoseSource.kt` 的零值兜底 | 兜底值本身要在**换算后**使用；不要直接给 content 域写 `(0,1.6,0)` |

---

## 7. 为什么"只修手"让问题更隐蔽（审查结论）

修复前：手与物体都在 Stage 域，判定与视觉一致，但**玩家真实手**与模型差 `T`
（要越过模型 26 cm 才抓到）。

修复后：手进了 content 域，物体还在"Stage 数写在 content 里"。
数值上两者一致（§4 的抵消），视觉也一致 —— **玩家摸到看得见的模型就抓住了**，
所以验收通过。但同一时刻：

- 眼位仍在 Stage → 目镜接管、回舱弹窗、舷窗距离判定全部差 26 cm；
- 实体按 Stage 数摆 → 窗离墙 26 cm、座舱离地/离人 26 cm。

也就是说：**"手"这条链对了，"眼"和"房间"两条链还是旧的**。
这不是回归，是同一个根因剩下的三分之二。

---

## 8. 修法与顺序（建议）

### 8.1 入口收敛（先做这个）

新增（或扩展现有）一个"追踪入点包装"，对每个 Stage 的组合根各建一个实例：

```kotlin
// 只示意形状；实际放进 interaction/adapter，按现有 StageToContentFrame 复用
class ContentSpaceTrackingSources(
    private val frame: StageToContentFrame,
    private val head: HmdPoseSource,
    private val controllerRay: ControllerRaySource,
    private val eyeRay: EyeRaySource,
) {
    fun head(): HeadPose?          // positionM + forward 都换算
    fun controllerRay(): HudPointer? // origin 换算；direction 走 toContentDirection
    fun eyeRay(): HudPointer?
}
```

这样 §3/§4/§5 的消费者**一行替换**，不再各自算。

### 8.2 顺序（按"玩家每天碰几次"排）

1. **A1 目镜接管**、**A3 回舱弹窗**（距离阈值，误差 26 cm 最刺眼）
2. **A2 舷窗判档**（跨档边界是"星空消失"级）
3. **B4 窗/望远镜贴墙**、**B5 座舱三件套**（视觉硬伤，可用"窗到墙距离"量）
4. **B1/B2/B3**（HUD/平板/锚点，跟眼走，修 1 行入口即可全修）
5. **C1 地表 Stage**（先手 + 头姿，再射线）
6. **C2 媒体沉浸**、**C3 沉浸星图**

### 8.3 三个落地坑

| 坑 | 说明 |
| --- | --- |
| **旧抓握标定会双倍偏** | 换算前采集的 `GrabPointCorrection.shift` 已经把 `T` 吸收进去了；换算后再减一次 = 2×26 cm。设备上次启动是 `NO_PREFS`（无旧数据），但**其它设备升级后必须清空或迁移**这份标定 |
| **线程** | `convertPositionFrom` 标了 `@MainThread`；`RoomScanSources.loadRoomScan()` 是 `suspend`＋IO，墙的换算必须在主线程做（或拿到 `RoomScan` 后回主线程换一次），不能塞进 `slabsOf()` 之类的纯函数 |
| **不能重复换算** | 手已经换过一次；§8.1 的包装如果再对手帧调用一次就是双倍。建议在 `HandFrame` / `HudPointer` 上区分"域"，或规定"只有组合根的采样点做换算" |

---

## 9. 每条怎么验（不靠感觉）

| # | 验证手段 | 判据 |
| --- | --- | --- |
| A1 | 真机：走近望远镜，不开调试 | 眼睛贴到**看见的**目镜时立刻接管；`TELESCOPE` 日志 `atEyepiece=true` |
| A3 | 真机 / 模拟器 `avatar travel`：走向光柱 | 弹窗在"视觉进光柱"那一刻出现；读数 `distanceM` 与视觉一致 |
| A2 | 真机：从窗侧走到正视 | 档位切换发生在视觉边界；无"星空整片消失"帧 |
| B1/B2 | 模拟器截图 A/B（`space frame off` 对照） | HUD/平板相对头位的距离，`off/on` 两帧差 ≈ 26 cm |
| B4 | 真机：装一扇窗，量窗框到墙面 | 窗框**贴住**墙（间隙 < 1 cm） |
| B5 | 模拟器截图：座舱三件套与人眼相对高度/前距 | 与设计口径（`CockpitLayout` 注释）一致 |
| C1/C2/C3 | 各 Stage 自己的 `SPACE-FRAME` 日志 | 每 Stage 各有自己的 `Δ`；不能沿用舱内的 25.6 cm |

**统一诊断**：`StageToContentFrame` 的 `SPACE-FRAME` 读数已经能打出 `raw / content / Δ`；
每个 Stage 建一个实例后，四个 Stage 各打一行，`|Δ|` 不一致就是各 Stage 的原点不同（符合预期）。

---

## 10. 未决问题

1. **`d` 的 y / 旋转分量**：本轮实测 `d` 只有 z，`R = I`。换房间、换站姿、
   `SpatialView` 重建后 `R` 是否变化，**未测**。这决定 B6（座舱高度）现在是否已经错。
2. **平台面板（`HudPanelEntity` 之外的系统面片）**：`spacePointOf` 已正确，
   但"平台给的面片位姿"是否也在 content 域，**未核实**。
3. **空间音频**：`sound/adapter/ShipSpatialCues.kt:132` 把 `shipCenterStageM()`
   （实际是 content 数）写进音源实体；平台音频的听者是否也在 content 域，**未核实**。
4. **`CabinLayoutStore` 恢复**：保存的是 content 数，若 `SpatialView` 重建后 content
   原点变化，恢复位置会漂 —— 与本次审查同源，但属另一个缺陷面，未展开。

---

## 11. 本轮修复记录（2026-12-09，A 类 + 眼位入口）

开发人员选定「先修 A 类 + 把眼位收敛到一个 content 域入口」后落地。

### 11.1 改了什么

| # | 位置 | 改动 |
| --- | --- | --- |
| 1 | `tablet/PortholeEditorHost.currentEyePositionM()` | 出口改成 `stageFrame.toContent(head.positionM)`；字段 `eyePositionM` 语义改为 **content**。`baseViewerPose()` / `activityPoseSample()` 的 `forward` 一并走方向换算 |
| 2 | `tablet/PortholeEditorHost.controllerRayOf()` / 弹窗 / HUD 悬停 / 座舱抓握 / 望远镜支架屏 | 手柄射线统一包 `stageFrame.toContentPointer(...)`（原点 + 方向） |
| 3 | `tablet/PortholeEditorHost` 眼追 | `hudEyeRay.currentRay()` / `currentGaze()` 统一换算（`toContentPointer` / `toContentGaze`） |
| 4 | `tablet/ContentSpaceInput.kt`（新文件） | 三个顶层扩展：`toContentDirectionOrSelf` / `toContentPointer` / `toContentGaze`；可空接收者，0 字段 0 可变状态 |
| 5 | `content/SurfaceStage` | 自建 `StageToContentFrame(content)`（随 content 实例重建）；`contentHeadPose()` 换头位 + 头向；手柄 / 眼追 / 调试射线走同一扩展 |
| 6 | `content/SurfaceWorldRig` | 手帧 `source.sample().map { stageFrame.toContent(it) }`（手挂件 + 手枪指向） |

A1（目镜接管）、A2（舷窗判档）、A3（回舱弹窗）**不需要改判定函数本身** ——
它们吃的是眼位入口，入口换域后自动正确。

### 11.2 为什么没有涨组合根预算

`HostBudgetTest` 的结构棘轮要求"涨之前先搬"。三个换算函数搬进 `tablet/ContentSpaceInput.kt`
（顶层扩展），组合根只保留 `stageFrame` 字段与一处调用；`lastStageEyeM` 也去掉
（直接比较换算后的 content 值）。实测仍是 `670 import / 373 字段 / 533 函数 / 41 包`。

### 11.3 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:compileDebugKotlin` | 通过 | 模拟器已验证（编译） |
| `:app:testDebugUnitTest`（全量） | 通过 | 模拟器已验证（JVM） |
| `HostBudgetTest` | 通过（数字未变） | 模拟器已验证（JVM） |
| 真机 A1/A2/A3 判据 | **未做**（本轮未获真机授权，设备虽连着但没动） | 未验证 |

### 11.4 仍未做

> 本节是第二轮（B4/B5/B6）当时的欠账快照。B8 / C3 / C2 已在 **§12.3** 结清
> （B8/C3 为误判、C2 已修待真机），A1–A4 已在 §13 复核完毕。

- B8（星图立方体锚点）：`ImmersiveStarMapHost.anchorStageM` 仍用 Stage 眼位（C3 一并处理）。
- C2（媒体沉浸）、C3（沉浸星图）：各自 Stage 还没有自己的 `StageToContentFrame`。
- C1 剩余：地表手柄射线已换算，但"手枪指向 → 推杆"的落点判定仍需真机确认是否还差一截
  （手帧已 content，地形也是 content，理论上同域）。
- **模拟器的 `T` 没有实测**（本机只在真机量过 `d=(0,0,−0.256)`）。演示房间 / 模拟器扫描房间
  换算后相对玩家的位置会变 —— 模拟器复测时先读一行 `SPACE-FRAME` 再判画面。

---

## 12. 本轮修复记录（2026-12-09 第二轮，B4 / B4b / B5 / B6）

原则：**同一份房间几何只在一个入口换算一次**，下游（选墙 / 装窗 / 挖孔 / 遮挡 / 座舱高度）
一行都不改。这样换房间、换设备时不会漏掉消费者。

| # | 位置 | 改动 |
| --- | --- | --- |
| 1 | `room/RoomScan.transformedPoints(mapPoint, mapDirection)`（新增，**纯函数**） | 换 `WallPlane.center/normal` 与 `HorizontalSurface.center`；`right` / `surfaceUp` / `normal` 是派生量自动跟随，`patches` 是平面内 UV 不换 |
| 2 | `tablet/ContentSpaceInput.toContentRoomScan(scan)`（新增） | 把可空帧适配成"整份扫描换算"，`null` 时原样返回 |
| 3 | `tablet/PortholeEditorHost.supplyRoom()` | **唯一入口**：扫描产出到达时换一次；`scan` 字段语义从此是 **content** |
| 4 | `room/adapter/RoomSupportSlabs.load(mapPoint)` / `slabsOf(anchors, mapPoint)` | 只换俯视包围盒的两个对角点（`R=I` 时精确），不逐顶点（48 锚点 × 数百顶点会把主线程拖住） |
| 5 | `cockpit/adapter/CockpitAssemblyRig.attach(rootShiftM)` | 三个装配根统一 `shiftedBy(shiftX, 0, shiftZ)`；`y` 一律由 `floorY` 管（避免 `T.y` 与地板基准双加） |
| 6 | `tablet/PortholeEditorHost` 座舱装配 | `cockpitRootShiftM = stageFrame.toContent(Vec3.ZERO)`（= `T`）；`slabs` 传同一个点换算 |
| 7 | `room/adapter/RoomMeshOccluder.attach(mapPoint)` | 存 `contentShiftM`；实体位置、挖孔顶点、日志包围盒三处同时换 —— 遮挡体与吸附区**同域**才能挖对洞 |
| 8 | `cockpit/CockpitSupportSurface.Footprint.shiftedBy(dx, dz)`（新增纯函数） + 组合根 | 足迹是按装配根常量写的，必须与承载面**同时**换域；否则"压在哪块家具上"的判据整体偏一个 `T` |

`floorReferenceYOf(scan.horizontalSurfaces)` 与 `placementRoomOf()` **不用改**：
它们吃的是 `scan`，入口换完后自动同域。

### 12.1 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:compileDebugKotlin` | 通过 | 模拟器已验证（编译） |
| `:app:testDebugUnitTest`（全量，含 `HostBudgetTest`） | 通过 | 模拟器已验证（JVM） |
| `RoomScanTransformTest`（5 例：点/方向/派生轴/可逆/恒等） | 通过 | 模拟器已验证（JVM） |
| `CockpitSupportSurfaceTest` 新增 3 例（平移保尺寸 / 零平移同一份 / 两边同挪重叠不变） | 通过 | 模拟器已验证（JVM） |
| 模拟器冷启 + 装包 + `OPEN_STAGE`：`ROOM-OCC: 锚点坐标换算到内容空间 shift=(0.000,0.000,-0.256) m` | 换算在模拟器上生效，且 `T` 与真机逐位相同 | 模拟器已验证 |
| 同一份扫描：`ROOM-SCAN: floor@0.86,0.39,-1.71`（换算前）→ `ROOM-SURFACE: FLOOR#… origin=0.86,0.39,-1.96`（换算后） | z 差 = −0.256，入口换算正确 | 模拟器已验证 |
| `porthole side`：`窗心=(-0.178, 1.902, -4.550)m` vs `EDITOR-HOST: 就绪 墙=wall@0.03,1.93,-4.55` | **窗心与墙心 z 完全相等**（修复前应差 25.6 cm）；`显示=星空 Portal=开 判定=房间侧` | 模拟器已验证 |
| `COCKPIT: 装配完成 … 地板基准 y=0.395m 根平移 x=0.000/z=-0.256m`，仪表台 `z=-1.236` | = 设计值 `-0.98` + `T`；眼位在 content 原点附近 ⇒ 玩家到仪表台 = 0.98 m（设计值） | 模拟器已验证 |
| `ROOM-OCC` 48/48 锚点建立，`舷窗挖孔 吸附区=1 重建锚点=9 挖掉三角形=3979` | 遮挡体与挖孔在换算后仍全部成功，无失败锚点 | 模拟器已验证 |
| 真机画面 | **未做**（本轮只授权模拟器） | 未验证 |

### 12.1b 口径变更带出来的**旧存档**（2026-12-09 补）

坐标口径一改，盘上那些按旧口径写下的数就会"看着是 content、其实是 Stage"。两处都加了版本守卫，旧数据一律作废、不移植（差的是一个平移量，但事后无法判断玩家有没有手动补偿过）：

| 存档 | 键 | 旧数据形态 | 守卫 | 证据 |
| --- | --- | --- | --- | --- |
| 握持标点（`grab_calibration`） | `space_version` | 无版本键，各部位一行 `x,y,z` | `shouldDiscardGrabCalibration`：无版本且有条目 → 清整份 | 模拟器造旧档：`GRAB-CALIB: 旧标定已作废（空间口径 无版本 → v1）`，XML 只剩 `space_version=1`；第二次启动 0 行日志（不重复清） |
| 舱内布局（`cabin_layout`） | `layout_version` | 无版本键，`gear.center` / `tablet.*` / `starmap.anchor` | `isVersionCurrent` + `writable()`：读一律拒，**第一次写时清整份**再写 | 模拟器造旧档（`gear.center.z=-0.687`）：`CABIN-LAYOUT: 布局存档是旧坐标口径（v0 → v1），本次回默认布局`，随后三件套按出厂布局落在 `z=-1.236/-0.796`，`starmap.anchor` 旧值被清掉 |

**为什么写侧也要清**：版本键是**整份文件一个**，三类记录分开写。若只在读侧拒绝、写侧只补版本号，则"保存平板"这一步会把 `starmap` 的旧值一起标成新口径，之后被当成可信数据放回场景 —— 这就是本轮第一次改完时实测到的形态（`layout_version=1` 与 `starmap.anchor.z=-0.813` 并存）。所以改为"第一次以新口径写 = 丢掉全部旧记录"。

**抓握对齐的实测判据**（不是截图）：座舱件顶点与手部判定点都在 content 空间，同一份读数里能对上 ——

- 推杆实体 `z=-0.796`（设计 −0.54 + T）；手放 Stage `(-0.60, 0.55, -0.54)` → 日志 `手=(-0.60, 0.55, -0.93)`（掌心 −0.796，指根再前 0.134），`手贴到 throttle` → `抓住 throttle`；
- 若座舱仍在旧位置（content −0.54），同一点到壳的距离会是 0.39 m，必然 miss —— 即"改动前会 miss、改动后命中"的对照。

### 12.2 已知未覆盖

- `d` 只量过"这台设备、这个房间"。若某次会话 `R` 不是单位阵，
  `RoomSupportSlabs` 的两对角点近似与 `RoomMeshOccluder` 的平移量都不成立（文档 §10 已记）。
- 演示房间（`DemoRoom`）也经同一入口换算。
  **2026-12-09 已实测：模拟器的 `T` 与真机逐位相同**（`shift=(0.000,0.000,-0.256)`，
  见 KB C100）⇒ 演示房间在模拟器上也偏 26 cm。这是**正确**的（对齐真实房间），
  但会让人误以为"演示房间以前是对的"。判据是"窗心 z == 墙心 z"，不是"演示房间看着顺眼"。
- 换算开关（`space frame off`）只影响**之后**发生的换算：`scan` 与遮挡体的 `shift`
  是接到时取一次的静态快照，关掉开关不会把它们还原，要重扫（`room retry`）才生效。
  做 A/B 时注意这一条，否则会把"没变"误读成"开关无效"。
- **舷窗 / 望远镜的存档不需要迁移**（查过，别再加守卫）：`PortholeRecord` 只存
  `planeId` + 平面内 2D 锚点 + 尺寸，墙面几何每次启动由当次扫描重算 ⇒ 窗自动跟着
  换算后的墙走。判据：`porthole side` 的 `窗心 z=-4.550` 与 `EDITOR-HOST: 就绪 墙=wall@…,-4.55`
  相等（同一份日志里两个数完全一样）。
- 平板 / 星图桌**上层的位姿口径**本轮没动（它们不是 B4/B5/B6 的范围），
  所以 `tablet.pos` / `starmap.anchor` 存的是"设计位置"，不随 T 变。
  以后若要统一，必须同时改**放回场景的那一侧**，否则又是"存一处、用一个空间"。

### 12.3 C 组收尾：B8 / C3 是误判，C2 真缺（2026-12-09 晚）

| 项 | 原判断 | 查证结果 | 处理 |
| --- | --- | --- | --- |
| **B8** `ImmersiveStarMapHost.anchorStageM` | 仍用 Stage 眼位 | **误判**。`setAnchor` 的两个调用点给的都是**内容空间**值（`roomFloor.center` 来自已换算的扫描；`placeImmersiveAnchorIfNeeded` 用 `currentEyePositionM()`，它自 2026-12-08 就返回内容空间）；`frame(eyeStageM=)` 同样传内容空间；手柄射线经 `controllerRayOf()` → `stageToContentPointer` 已换算 | 逻辑不动，改掉误导性的命名与注释：`anchorStageM → anchorM`、`anchorTargetStageM → anchorTargetM`、`eyeStageM → eyeM`，注释统一写"内容空间" |
| **C3** `ImmersiveStarMapHost` 要容器绑定 frame | 需要加 `StageToContentFrame` | **同 B8**：所有输入在组合根就已换算，宿主内部只做**相对量**（`eye − anchor`），不需要第二份换算器；再加会**双重换算** | 不加，写明"不要在宿主内再换算" |
| **C2** `MediaImmersivePage` | 缺换算 | **成立**。`HmdPoseSource` / `ControllerRaySource` / `EyeRaySource` 给的是 Stage 量，而控制条与球面实体在内容空间 ⇒ 控制条整体偏 0.256 m、射线落点同偏 | 加 `ImmersiveSpaceFrame`（每个 content 实例一份 `StageToContentFrame`，`===` 判重），帧内把头姿位置 / 前向 / 手柄与眼球射线全部换进内容空间 |

**C2 的判据**（唯一一条，且只在沉浸时打）：通道日志每 2 s 一行，带
`眼位换算Δ=<xx.x>cm`。`25.6` = 换算生效且量值等于实测的 `|T|`；`0.0` = 两个空间重合
或换算器还没建（首帧）。本机**未取到这条读数**：`media open` 之后 `media status` 仍是
"显示屏未打开"，媒体窗口在这个模拟器会话里起不来（浏览器侧），所以 C2 只有编译 + 逻辑
同构（与舱内 / 地表两处完全一样的建法），画面级验证留给真机。

**为什么 C2 不照 B8 的做法**：沉浸页是 `@Composable`，拿不到 `PortholeEditorHost` 那套
已经换算好的入口；`SpatialView` 的 content 只在 `attach` lambda 里出现，所以换算器只能
在这一层建。

---

## 13. A 类复核 + 静态闸（2026-12-09 第三轮）

### 13.1 四条 A 类的现状（逐条查调用栈，不是看结论）

| # | 判定函数 | 眼位实际来源 | 同域证据 | 结论 |
| --- | --- | --- | --- | --- |
| A1 | `isAtTelescopeEyepiece()` | `currentEyePositionM()`（返回 content） | 与 `rig.eyepieceWorldPositionM()`（content 实体）相减 | 已同域 |
| A2 | `activityPoseSample()` | `currentEyePositionM()`；`forward` 走 `stageFrame.toContentDirectionOrSelf` | 交给 `WindowActivityCulling` 的 `eyeM` 已是 content | 已同域 |
| A3 | `advanceBoardPrompt()` | `contentHeadPose()?.positionM` → `frame.toContent(head.positionM)` | 与 `boardingBeaconXZ()`（content 实体）比水平距离 | 已同域 |
| A4 | `WindowActivityCulling.visibleAngle` | 同 A2（同一个 `eyeM` 入参） | 无需单独改 | 随 A2 |

三条降级分支同样查了：`activityPoseSample()` 的 `dropEyeTrustOnce` 与 `headPose == null`
两条路径都回落到 `eyePositionM`（这个字段本身由 `currentEyePositionM()` 维护），
方向走 `toContentDirectionOrSelf` —— 没有一条分支漏出 Stage 值。

### 13.2 新增静态闸：`StageSpaceRules`

审查能一次找出 15 处，是因为人肉读了两个两万行的宿主；**第 16 处不会自己举手**。
所以把"哪些文件还能摸到 Stage 数据"变成可执行的断言：

- 规则：`app/src/main/java` 下任何 `.kt` 出现 `import com.pico.spatial.tracking.`，
  必须在 6 项白名单里；白名单项消失（改名 / 搬家）也报警，防止闸静默放宽。
- 白名单：`tablet/HmdPoseSource.kt`、`hud/adapter/ControllerRaySource.kt`、
  `tablet/EyeRaySource.kt`、`avatar/adapter/HandPoseSource.kt`、
  `locomotion/adapter/ThumbstickInput.kt`（摇杆轴无量纲）、`debug/ControllerProbe.kt`（只打日志）。
- 三个测试：真实源码通过 / 名单外新入点被拦 / 登记项消失会报警。

**判据**：新写一个直接读 `HMDTrackingProvider` 的宿主，`testDebugUnitTest` 立刻红，
报错文案直接指向"必须过 `StageToContentFrame`，确实该读就登记并写清谁换算"。

### 13.3 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `StageSpaceRulesTest`（3 例） | 通过 | 模拟器已验证（JVM） |
| `:app:testDebugUnitTest`（全量） | 通过 | 模拟器已验证（JVM） |
| A1 / A2 / A3 画面判据（§9 的 `distanceM` / `atEyepiece` 读数） | **未做**（本轮无真机授权） | 未验证 |

### 13.4 仍未做

- A1 / A2 / A3 的**画面级**判据只有真机能给（§9 表）。模拟器能验的只有"换算数值等于 `|T|`"，
  而这一条在 §12.1 已经验过（`ROOM-OCC` / `ROOM-SURFACE` 两行读数差 0.256 m）。
- C2 媒体沉浸控制条的 `眼位换算Δ` 读数仍未取到（模拟器里媒体窗口起不来，见 §12.3）。

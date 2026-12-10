# 修改报告：追踪空间（Stage）与内容空间（content）统一口径

- 日期：2026-12-09
- 触发：自查发现（开发人员原话「审查项目，分析还有哪些坐标应该转换但是没有做转换的地方」）
- 影响面：需求 · 设计 · 代码（`interaction` / `tablet` / `room` / `cockpit` / `content` / `media` / `starmap` / `platform`）

## 0. 一句话

平台把**手 / 手柄 / 头 / 眼 / 房间扫描**报在 **Stage 坐标**，而 `SpatialView` 的实体活在
**内容空间**，两者差一个刚体变换 `(R, T)`（本机实测 `T = (0, 0, −0.256) m`、`R = I`）。
本轮把这件事实写成规则：**只允许在"从 provider 取值的那一处"换算一次**，
并给旧存档与新增入点各加一道闸。

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计口径（新） | 无成文口径；各处默认"追踪值可以直接和实体比" | 追踪数据一律 Stage，实体一律 content；换算只在入口做一次，**禁止固定 25.6 cm 常量** | 真机 + 模拟器实测 `\|T\| = 25.6 cm`（KB C100） |
| 2 | 设计口径（新） | 换算位置无约束 | 同一份数据**不许换第二次**：宿主内部只做相对量（`eye − anchor`），加换算器即双重平移 | §12.3 的 B8 / C3 误判 |
| 3 | 需求修正 | 舱内布局 / 握持标定存档跨版本可继续用 | 空间口径一变，旧存档**一律作废**，不尝试移植 | 旧数可能已被玩家手动补偿过，事后无法判断 |
| 4 | 行为修正 | 眼位、手柄射线、眼追射线、房间几何全部未换算 | 舱内 / 地表 / 媒体沉浸三个入口各建一个 `StageToContentFrame`，下游判定函数一行不改 | 审查 §3–§5（A 类 4 条、B 类 8 条、C 类 3 个 Stage） |
| 5 | 工程约束（新） | 靠人读两万行宿主找漏网点 | 静态闸 `StageSpaceRules`：只有 6 个适配层文件能 import 平台追踪模块 | 审查一轮找出 15 处，第 16 处不会自己举手 |

## 2. 每条变更的展开

### 2.1 双空间事实与"入口换算一次"

- **原来的设计**：没有成文口径。代码里两种写法并存 —— 手部关节在 BUG-0328 那次修复里
  已经逐点换算（`HandPoseSource` → `stageFrame.toContent`），但**眼位没有**：
  `PortholeEditorHost.currentEyePositionM()` 直接返回 `HmdPoseSource` 的 Stage 值，
  下游 `isAtTelescopeEyepiece()` / `WindowActivityCulling` 拿它去和 content 实体算距离。
- **新的设计**：
  1. 平台 provider 的原始值只出现在适配层（`HmdPoseSource` / `ControllerRaySource` /
     `EyeRaySource` / `HandPoseSource` / `ThumbstickInput` / `ControllerProbe`）。
  2. 每个 `SpatialView` 容器有自己的 `StageToContentFrame`（`convertPositionFrom` 锚点 +
     每秒一次的 `SPACE-FRAME` 读数 + `space frame off` 开关）。
  3. 换算结果存进本模块的字段（`eyePositionM` 语义即 content），下游**不再判空间**。
  4. 宿主内部只允许出现**相对量**。`ImmersiveStarMapHost` 收到的是已经换算过的锚点与眼位，
     它算 `eye − anchor`；在这里再加换算器会变成双重平移。
- **为什么改**：26 cm 偏移相对 `0.35 m`（目镜接管）是 74%、相对 `0.60 m`（回舱弹窗）是 43%。
  这不是"手感差一点"，是阈值判定失效 —— 玩家把眼睛贴到**看得见的**目镜上，判定不成立。
- **影响**：`PortholeEditorHost`（眼位出口、`baseViewerPose`、`activityPoseSample`、
  `controllerRayOf`、`currentGaze`、座舱抓握 pointer、望远镜支架屏射线）、
  `SurfaceStage`（新增 `contentHeadPose()`，头姿 / 手柄 / 眼追 / 调试射线）、
  `SurfaceWorldRig`（手帧）、`MediaImmersivePage`（新增 `ImmersiveSpaceFrame`）、
  `RoomScan.transformedPoints` + `supplyRoom()`（房间几何唯一入口）、
  `CockpitAssemblyRig.attach(rootShiftM)`、`RoomMeshOccluder.attach(mapPoint)`、
  `RoomSupportSlabs.load/slabsOf(mapPoint)`、`CockpitSupportSurface.Footprint.shiftedBy`。
- **没覆盖的**：`MediaScreenPage` / `BrowserPageLayer`（只用平台落点，无追踪入点，确认不用改）；
  `debug/probe/surface/*`（只服务调试取证，读数会带 `T`，不修但解读时要注意）。

### 2.2 存档口径版本化（旧数据作废）

- **原来的设计**：`grab_calibration` / `cabin_layout` 两个 `SharedPreferences` 只存数值。
- **新的设计**：各加一个整份文件级的版本号 —— `space_version` / `layout_version`，
  当前值 `1`。读：版本不符一律拒（回默认）。写：**第一次以新口径写就清空整份文件**。
- **为什么写侧也要清**：版本键是整份文件一个，而三类记录（`gear.center` / `tablet.*` /
  `starmap.anchor`）分开写。只拒读不清理时，"保存平板"这一步会把 `starmap` 的旧值
  一起标成新口径，之后被当成可信数据放回场景 —— 这是本轮第一次改完时实测到的形态
  （`layout_version=1` 与 `starmap.anchor.z=-0.813` 并存）。
- **为什么是"作废"而不是"移植"**：差值是一个平移量，但**事后无法判断玩家有没有手动补偿过**。
  宁可让玩家重标一次（面板本来就给了一键标定），不要放一个"看起来对、其实差 26 cm"的数。
- **影响**：`interaction/GrabCalibration.kt`（`shouldDiscardGrabCalibration` 纯函数）、
  `tablet/GrabCalibrationHost.kt`、`platform/CabinLayoutStore.kt`（`acceptVersion` / `writable`）。

### 2.3 静态闸 `StageSpaceRules`

- **新的设计**：`app/src/main/java` 下任何 `.kt` 出现 `import com.pico.spatial.tracking.`
  都必须在白名单里；白名单项消失（改名 / 搬家）也报警。
- **为什么需要**：审查能一次找出 15 处，是因为人肉读完了两个两万行的宿主。第 16 处
  （下一个人加"抬头看某物"的功能）不会自己举手。
- **判据**：新写一个直接读 `HMDTrackingProvider` 的宿主，`testDebugUnitTest` 立刻红，
  报错文案直接给出两条出路（过 `StageToContentFrame`，或登记进白名单并写清谁换算）。
- **没覆盖的**：这只是 import 级闸，挡不住"在适配层里提前做了判定"这类语义错误。

### 2.4 A 类四条为什么一行没改

`isAtTelescopeEyepiece()` / `activityPoseSample()` / `advanceBoardPrompt()` /
`WindowActivityCulling.visibleAngle` 的判定逻辑本身是对的 —— 它们错在**入参是 Stage**。
入口换域后，这四条自动落在同一个空间里，改判定函数反而会遮挡"入口才是唯一负责换算的地方"。
本轮只逐条复核调用栈（审查 §13.1），不发明新算法。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`review/2026-12-09-coordinate-space-audit.md`](../review/2026-12-09-coordinate-space-audit.md) | 新增 §12（B4/B5/B6 修复记录 + 存档迁移）、§12.3（B8/C3 误判、C2 修复）、§13（A 类复核 + 静态闸）；§3 每条补"现状"并改正行号 |
| [`design/hand-eye-interaction-lessons.md`](../design/hand-eye-interaction-lessons.md) | 新增经验条目 **E11**（双空间 + 只换一次 + 换第二次的表现） |
| [`requirements/notes-2026-12-09.md`](../requirements/notes-2026-12-09.md) | 追加「第 8 轮」：入口换算、存档作废、静态闸、明确未做项 |
| [`knowledge-base/pico-emulator/05-observed-limits.md`](../knowledge-base/pico-emulator/05-observed-limits.md) | 新增 **C100**：模拟器与真机的 Stage→content 偏移逐位相同（`−0.256 m`） |
| [`index/files.md`](../index/files.md) | 新增 4 个文件行（`StageToContentFrame.kt` / `ContentSpaceInput.kt` / `StageSpaceRules.kt` / `StageSpaceRulesTest.kt`）与 2 个测试行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `ROOM-OCC: 锚点坐标换算到内容空间 shift=(0.000,0.000,-0.256) m` | 换算生效，且模拟器与真机 `T` 逐位相同 | 模拟器已验证（KB C100） |
| 同一份扫描 `floor@…-1.71` → `FLOOR#… origin=…-1.96` | 入口换算量 = 25.6 cm | 模拟器已验证 |
| `porthole side` 窗心 `z=-4.550` vs `EDITOR-HOST: 就绪 墙@…,-4.55` | 窗与墙同域（修复前应差 26 cm） | 模拟器已验证 |
| 座舱装配根 `z=-0.256m`、仪表台 `z=-1.236` | = 设计 `-0.98` + `T` ⇒ 玩家到台面 = 0.98 m | 模拟器已验证 |
| 注入 Stage `(-0.60, 0.55, -0.54)` 的手抓住推杆 | `手=(-0.60, 0.55, -0.93)` → `抓住 throttle`；不换算会差 0.39 m 必然 miss | 模拟器已验证 |
| 造旧档后冷启 | `GRAB-CALIB: 旧标定已作废（无版本 → v1）`、`CABIN-LAYOUT: 布局存档是旧坐标口径（v0 → v1）` | 模拟器已验证 |
| `:app:testDebugUnitTest` 全量（含 `RoomScanTransformTest` / `CabinLayoutStoreVersionTest` / `StageSpaceRulesTest` / `HostBudgetTest`） | 通过 | 模拟器已验证（JVM） |
| A1 目镜接管 / A2 舷窗判档 / A3 回舱弹窗的画面判据 | **未做**（本轮无真机授权） | 未验证 |
| C2 媒体沉浸控制条 `眼位换算Δ` 读数 | **未取到**（模拟器里媒体窗口起不来） | 未验证 |
| B4 窗框到墙间隙、B5 座舱三件套人眼相对高度 | **未做** | 未验证 |

## 5. 未决问题

1. **A1 / A2 / A3 的画面级判据只有真机能给**。模拟器能验的只有"换算量 = 25.6 cm"，
   而"眼贴上去立刻接管"这种事模拟器没有眼追（KB C37）。
2. **C2 的读数**等媒体窗口能在模拟器起来、或直接上真机。
3. **`T` 只量过这台设备这个房间**。若某次会话 `R` 不是单位阵，
   `RoomSupportSlabs` 的两对角点近似与 `RoomMeshOccluder` 的平移量都不成立（审查 §10 已记）。
   要不要改成"整份扫描逐点换算 + 支撑面按换算后的锚点重算"，取决于真机上 `R` 是否真的恒为单位阵。
4. **平板 / 星图桌上层的位姿口径**本轮没动（存的是设计位置，不随 `T` 变）。若要统一，
   必须同时改"放回场景的那一侧"，否则又是"存一处、用一个空间"。

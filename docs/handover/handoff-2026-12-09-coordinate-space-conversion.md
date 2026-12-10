# 交接 2026-12-09（坐标空间：B 类剩余 · C 组收尾 · A 类复核 · 存档迁移）

> 本文件是**过程记录**，不是规格。平台事实见 `docs/knowledge-base/`，
> 现行设计见 `docs/design/`，缺陷见 `docs/bugs/`，需求状态见 `docs/requirements/index.md`。
> 本轮接 [`handoff-2026-12-09-grab-calibration-and-visual-offset.md`](handoff-2026-12-09-grab-calibration-and-visual-offset.md) 之后，
> 只做坐标空间这条链的收尾，**没有动观感参数、没有动飞行机制**。

## 1. 变更内容

### 1.1 一句话

审查文档 [`review/2026-12-09-coordinate-space-audit.md`](../review/2026-12-09-coordinate-space-audit.md)
里的 15 条（A 类 4 / B 类 8 / C 类 3）已全部有着落：A 类与 B1–B3 由"眼位入口收敛到 content"一并解决，
B4–B7 在房间几何入口换算，B8 / C3 复核为误判，C1 / C2 补各自 Stage 的换算器。
本轮另补两道闸：**旧存档作废**与**追踪入点白名单**。

### 1.2 代码路径（27 个文件改动 / 8 个新文件）

| 组 | 文件 | 做了什么 |
| --- | --- | --- |
| 换算基建 | `interaction/adapter/StageToContentFrame.kt`（新）、`tablet/ContentSpaceInput.kt`（新） | 单位变换锚点 + 点/朝向/方向/整帧手换算；`SPACE-FRAME` 每秒一行 `raw / content / Δ`；`space frame off` 开关。三个顶层扩展（方向 / 指针 / 眼追）放在 `ContentSpaceInput`，0 字段 0 可变状态（不涨 `HostBudgetTest`） |
| 舱内宿主 | `tablet/PortholeEditorHost.kt` | `currentEyePositionM()` 出口改 content；`baseViewerPose` / `activityPoseSample` 头向换算；手柄 / 眼追 / 座舱抓握 pointer / 望远镜屏射线统一走扩展 |
| 房间几何 | `room/RoomScan.kt`（`transformedPoints` 纯函数）、`tablet/PortholeEditorHost.supplyRoom()`、`room/adapter/RoomSupportSlabs.kt`、`room/adapter/RoomMeshOccluder.kt`、`cockpit/adapter/CockpitAssemblyRig.kt`、`cockpit/CockpitSupportSurface.kt` | 扫描**接到时换一次**（`scan` 字段语义从此是 content）；支撑面只换俯视包围盒两对角点；遮挡体位置 / 挖孔顶点 / 日志包围盒三处同时换；座舱三装配根统一 `shiftedBy`；支撑面足迹与承载面同挪 |
| 地表 Stage | `content/SurfaceStage.kt`、`content/SurfaceWorldRig.kt` | 自建 `StageToContentFrame(content)`（随容器实例重建）；新增 `contentHeadPose()`；手柄 / 眼追 / 调试射线同域；手帧逐点换算（手挂件 + 手枪指向） |
| 媒体沉浸 | `media/adapter/MediaImmersivePage.kt` | 新增 `ImmersiveSpaceFrame`：头姿位置 / 前向、手柄与眼球射线的起点与方向全部换进 content |
| 沉浸星图 | `starmap/immersive/adapter/ImmersiveStarMapHost.kt`、`ImmersiveStarMapRig.kt` | **只改名不改逻辑**：`anchorStageM → anchorM`、`anchorTargetStageM → anchorTargetM`、`eyeStageM → eyeM`，KDoc 写明"入参已是 content，宿主内不要再换算" |
| 存档迁移 | `interaction/GrabCalibration.kt`、`tablet/GrabCalibrationHost.kt`、`platform/CabinLayoutStore.kt` | 加 `space_version` / `layout_version = 1`；读拒旧档，**第一次以新口径写就清整份文件** |
| 调试通道 | `debug/command/DebugCommand.kt`、`DebugCommandParser.kt` | `space frame on|off|status` |
| 静态闸 | `architecture/StageSpaceRules.kt`（新）、`StageSpaceRulesTest.kt`（新） | 只有 6 个适配层文件能 `import com.pico.spatial.tracking.`；白名单项消失也报警 |

### 1.3 文档

| 文档 | 改了什么 |
| --- | --- |
| [`changes/2026-12-09-coordinate-space-conversion.md`](../changes/2026-12-09-coordinate-space-conversion.md)（新） | 修改报告：双空间事实、"只换一次"、存档作废、静态闸 |
| [`review/2026-12-09-coordinate-space-audit.md`](../review/2026-12-09-coordinate-space-audit.md) | 新增 §12（B4–B7 修复 + 迁移）、§12.3（B8/C3 误判、C2）、§13（A 类复核 + 静态闸）；§3 补现状与行号 |
| [`design/hand-eye-interaction-lessons.md`](../design/hand-eye-interaction-lessons.md) | 新增 **E11**（平台报 Stage、实体在 content；三种错法） |
| [`requirements/notes-2026-12-09.md`](../requirements/notes-2026-12-09.md) | 追加「第 8 轮」 |
| [`knowledge-base/pico-emulator/05-observed-limits.md`](../knowledge-base/pico-emulator/05-observed-limits.md) | 新增 **C100**（模拟器与真机 `T` 逐位相同） |
| [`bugs/BUG-0328`](../bugs/BUG-0328-grab-point-offset-wrist-world-axis-nearest-shell.md) + [`bugs/README.md`](../bugs/README.md) | 补记"座舱整体后移 0.256 m 后抓握仍命中"的实测（判定点已在 content） |
| `docs/index/` | 新增 4 个文件行 + 2 个测试行，`symbols` 重生成，`--check` 通过 |
| `.cursor/rules/coordinate-space.mdc`（新） | 坐标空间规则：三问判断原则、必须换算的场景清单、六种错法、新增入点检查单、验证判据；并在 `skill-triggers.mdc` 登记入口 |

## 2. 开发总结

**已验证（模拟器）**

- `ROOM-OCC: 锚点坐标换算到内容空间 shift=(0.000,0.000,-0.256) m` —— 换算生效，且与真机逐位相同。
- 同一份扫描：`floor@0.86,0.39,-1.71` → `FLOOR#… origin=0.86,0.39,-1.96`，z 差 −0.256。
- `porthole side`：窗心 `z=-4.550` 与 `EDITOR-HOST: 就绪 墙@…,-4.55` **完全相等**（修复前差 26 cm）。
- 座舱装配根 `z=-0.256`、仪表台 `z=-1.236` = 设计 `-0.98` + `T` ⇒ 玩家到台面 0.98 m（设计值）。
- 抓握对齐（对照实验）：手放 Stage `(-0.60, 0.55, -0.54)` → 日志 `手=(-0.60, 0.55, -0.93)`
  → `手贴到 throttle` → `抓住 throttle`；若不换算，同一点到壳距离 0.39 m，必然 miss。
- 旧档作废：造无版本 `grab_calibration.xml` / `cabin_layout.xml` 后冷启，日志
  `GRAB-CALIB: 旧标定已作废（空间口径 无版本 → v1）`、`CABIN-LAYOUT: 布局存档是旧坐标口径（v0 → v1）`；
  第二次启动不再重复清理。**只清读不清写会出问题**（`layout_version=1` 与旧 `starmap.anchor` 并存），
  已改为写侧清整份，并复测通过。
- `ROOM-OCC` 48/48 锚点建立；`舷窗挖孔 吸附区=1 重建锚点=9 挖掉三角形=3979`（换算后仍全成功）。

**已验证（JVM）**

- `:app:testDebugUnitTest` 全量通过，含新增 `RoomScanTransformTest`（5 例）、
  `CabinLayoutStoreVersionTest`、`StageSpaceRulesTest`（3 例）、`GrabCalibrationTest` 新增例、
  `CockpitSupportSurfaceTest` 新增 3 例；`HostBudgetTest` 数字未变。
- 索引 `python tools/index/build_index.py --check` 退出码 0。

**未验证**

- A1 目镜接管（眼贴到**看得见的**目镜是否立刻 `atEyepiece=true`）、A2 舷窗判档（是否在视觉边界换档）、
  A3 回舱弹窗（是否在"视觉进光柱"那一刻出现）—— 需要真机 + 人眼。
- B4 窗框到墙间隙、B5 座舱三件套人眼相对高度、B6 座舱高度。
- C2 媒体沉浸控制条的 `眼位换算Δ` 读数：模拟器这次 `media status` 一直是"显示屏未打开"，
  媒体窗口起不来，C2 只有编译 + 逻辑同构的证据。
- 本轮所有改动**未提交 git**（见 §3 第 6 项）。

## 3. 未完成工作

| # | 事项 | 前置条件 | 判据 |
| --- | --- | --- | --- |
| 1 | **真机验 A1 / A2 / A3** | 每轮一句明确的真机授权；戴头显配合走近望远镜与接引光柱 | `TELESCOPE` 日志 `atEyepiece=true` 在"眼睛贴到看见的目镜"时成立；`BOARD` 弹窗在视觉进光柱那一刻出现；档位切换发生在视觉边界、无"星空整片消失"帧 |
| 2 | **真机验 B4 / B5** | 同上 | 窗框贴墙间隙 < 1 cm；座舱三件套相对人眼的高度 / 前距与 `CockpitLayout` 注释一致 |
| 3 | **C2 媒体沉浸读数** | 媒体窗口能起来（模拟器浏览器侧或真机） | 通道日志每 2 s 一行 `眼位换算Δ=25.6cm`（`0.0` = 换算器没建或两空间重合） |
| 4 | **`T` 的普适性** | 换房间 / 换站姿时各读一次 `SPACE-FRAME` | 若 `R` 不是单位阵，`RoomSupportSlabs` 两对角点近似与 `RoomMeshOccluder` 平移量都不成立，要改成逐点换算 |
| 5 | **平板 / 星图桌上层位姿口径** | 需要设计决定 | 现在存"设计位置"不随 `T` 变；统一时必须同时改"放回场景那一侧" |
| 6 | **提交本轮改动** | 用户决定 | 35 个文件（8 新增）建议分 4 笔：A 类修复入口 / 房间与座舱换算 / C 组 + 存档迁移 / 静态闸 + 文档 |

## 4. 注意事项

1. **换算只能做一次**。宿主内部只允许出现相对量（`eye − anchor`）。
   `ImmersiveStarMapHost` 已经证明"再加一个换算器 = 双重平移"，改它之前先看它的 KDoc。
2. **`space frame off` 只影响之后发生的换算**。`scan` 与遮挡体 `shift` 是接到时取一次的静态快照，
   关掉开关不会还原，要 `room retry` 重扫才生效 —— 做 A/B 时容易把"没变"误读成"开关无效"。
3. **写侧也必须清旧档**。版本键是整份文件一个，三类记录分开写；只拒读会让"保存平板"
   把旧 `starmap.anchor` 一起标成新口径（本轮真实踩到）。
4. **不要把 25.6 cm 写成常量**。换房间 / 换站姿 / 容器重建都会变；一律走 `StageToContentFrame`。
5. **静态闸只挡 import**。它在适配层里挡不住"提前做了判定"这类语义错误 —— 判定函数必须留在下游。
6. **模拟器验不了眼追相关判据**（KB C37）。`SPACE-FRAME` 只能证明"换算数值等于 `|T|`"。
7. **新写任何摸追踪数据的代码，先读 [`coordinate-space.mdc`](../../.cursor/rules/coordinate-space.mdc)**。
   它给的是"三问"判断法，不是清单背诵：来源（Stage / content / 无量纲）→ 与谁相遇 → 是否已换过。
   静态闸 `StageSpaceRules` 只能挡 import，挡不住"在适配层里提前做了判定"。

## 5. 不要做

- ❌ 用固定 `25.6 cm` 常量代替换算器
- ❌ 在宿主内部再加一份换算（双重平移）
- ❌ 只改读侧版本守卫、不清写侧旧数据
- ❌ 拿模拟器读数当 A1/A2/A3 的画面判据
- ❌ 为了让 `StageSpaceRules` 变绿去放宽白名单而不写清"谁换算"
- ❌ 顺手开始下一项开发（本轮收尾）

# 交接 2026-12-09（握持标点校准与视觉偏移调研）

> 过程记录，不是规格。现行设计看 [`design/grab-interaction.md`](../design/grab-interaction.md) §4.5、
> [`design/celestial-music-box.md`](../design/celestial-music-box.md) §8.1；缺陷看
> [`bugs/README.md`](../bugs/README.md)；需求状态看 [`requirements/index.md`](../requirements/index.md)。
>
> 同日另有一份 [`handoff-2026-12-09-grab-offset-and-hand-ownership.md`](handoff-2026-12-09-grab-offset-and-hand-ownership.md)
> （06:00 写的分析轮）。那份 §1.1 的「三条根因全部未修」与「没有改任何产品代码」**已过期**，
> 本文件为准：三条根因、握持腔、左手出口都已在 07:00 后的修复批里改完。

## 1. 变更内容

### 1.1 已完成的任务

| # | 任务 | 结果 | 关键路径 |
| --- | --- | --- | --- |
| 1 | hud-4 第四行「天文望远镜」换「天体唱片机」 | 点一下 `MusicBoxSystem.summon`（眼前 1.6 m、高 1.2 m），再点 `dismiss`；进舱不再自动装望远镜；`TELESCOPE` 枚举 / 安装 / 挖孔 / `telescope` 调试指令全保留，只把 `shipLabel` 置空 | `hud/HudInventory.kt`、`placement/PlacementRule.kt`（新增 `recordPlayer`）、`tablet/PortholeEditorHost.deployRecordPlayer` |
| 2 | 标点名单去望远镜、加天体唱片机 | `GrabCatalog.calibrationOptions()` 滤掉 `telescope.*`，加 `musicbox`（中心乐器 / 即时）；`all` 仍含望远镜 | `interaction/GrabCatalog.kt` |
| 3 | 设置页「校准握持」 | 物体 × 抓握类型单选（12 项）；八点黄 / 绿；食指手势停稳 0.3 s；八点收在 2 cm 内给该部位一个**房间平移**；偏好 `grab_calibration`，一行一件 `"x,y,z"` 米 | `tablet/GrabCalibrationHost.kt`、`tablet/GrabCalibrationMarkers.kt`、`tablet/settings/SettingsAppScreen.kt`、`tablet/TabletShell.kt`、`res/values*/strings.xml` |
| 4 | 标点纯函数与会话 | `CLUSTER_TOLERANCE_M=0.02`、`CORNER_COUNT=8`、`CALIBRATION_HOLD_SECONDS=0.30`、`MUSIC_BOX_HALF_M=0.10`、`NAV_ANCHOR_HALF_M=0.12`；八角顺序底四角后顶四角；按住只确认当前点 | `interaction/GrabCalibration.kt`、`app/src/test/java/com/spacetraveler/interaction/GrabCalibrationTest.kt` |
| 5 | 平移接到判定点 | 每部位一个 `handAdjust`：座舱按件、平板、锚点、舷窗玻璃 / 外框、家具、唱片机中心乐器；绝对位置跟手的部位用平移后的点做命中与跟手，帧间差值的部位只改命中 | `CockpitFixtureGrab` / `TabletGrab` / `NavAnchorHandGrab` / `CabinPortholeGrab` / `CabinFurnitureGrab` / `MusicBoxSystem` |
| 6 | BUG-0328 三条根因 | 判定点收成 `HandFrame.grabPointM`；杆位 / 杆倾改部位局部轴投影；命中改即时优先 | `interaction/GrabPartPriority.kt`、`cockpit/adapter/CockpitFixtureGrab.kt`、`cockpit/GrabLeverAxis.kt` |
| 7 | BUG-0331 握持腔与握把壳 | `fistGripPointM` = 四指根平均 + 前推 3 cm（缺指骨退回掌心）；推杆两条握把盒；摇杆轴杆胶囊 + 握把盒；`LeverShellMotion.placed` 绕枢轴旋转 | `avatar/HandPose.kt`、`cockpit/adapter/CockpitGrabEnvelope.kt` |
| 8 | BUG-0330 左手 / 控制手 | 座舱改走 `cabinFistKeys.grabHand` / `grabKey` / `grabPointM` | `tablet/PortholeEditorHost.advanceCockpit` |
| 9 | 视觉偏移调研报告 | 07:25 与 05:27 两份真机日志的原始读数；点屏走平台二维事件；握拳路径没有 `convertPositionFrom`；同帧食指尖对照**未采到** | [`review/2026-12-09-grab-visual-offset.md`](../review/2026-12-09-grab-visual-offset.md) |

### 1.2 文档

| 文档 | 改了什么 |
| --- | --- |
| [`changes/2026-12-09-grab-calibration-points.md`](../changes/2026-12-09-grab-calibration-points.md) | 标点方案、名单、规划盒；「没覆盖的」写明判定壳未换 |
| [`changes/2026-12-09-hud4-record-player-replaces-telescope.md`](../changes/2026-12-09-hud4-record-player-replaces-telescope.md) | hud-4 换件与保留项 |
| [`design/grab-interaction.md`](../design/grab-interaction.md) | §4 表加天体唱片机；新增 §4.5 握持标点 |
| [`design/celestial-music-box.md`](../design/celestial-music-box.md) | §8.1 触发改 hud-4；§7.1 / §15 写明工作室按钮仍未做 |
| [`requirements/tasks-2026-12-08-record-player.md`](../requirements/tasks-2026-12-08-record-player.md) | O2：hud-4 已接，工作室按钮仍开 |
| [`glossary.md`](../glossary.md) | 增「校准握持」 |
| [`review/README.md`](../review/README.md)、[`bugs/BUG-0328`](../bugs/BUG-0328-grab-point-offset-wrist-world-axis-nearest-shell.md)、[`bugs/README.md`](../bugs/README.md) | 报告索引；BUG-0328 相关文档与索引行指向报告；复现次数未加（07:25 是采集，不是新报） |
| [`requirements/notes-2026-12-09.md`](../requirements/notes-2026-12-09.md) | 文末追加「第 2 轮」需求清单 |
| [`requirements/index.md`](../requirements/index.md) | 新增本轮主题行；更新旧行的「全部未修」状态 |
| `docs/index/files.md` / `modules.md` / `symbols.*` | 新增文件的探针与符号；`build_index.py --check` 退出码 0 |

## 2. 开发总结

**已验证（JVM）**

- `GrabCalibrationTest`：名单（12 项、无望远镜、含 `musicbox`）、八角随姿态转、手势只认食指竖起、
  不看离点多近、三点 0.1 s 仍能确认（单步被夹到 0.1 s）、按住不连点、2 cm 收拢生效 / 离群拒绝、
  `from(1,1,1)` 减平移后为 `(0.90, 0.99, 1.02)`、未标过的部位平移为零。
- `CockpitDomainTest`（即时集合含 `musicbox`）、`CockpitGrabEnvelopeTest`、`HostBudgetRules`：同一批通过。
- 修复批（BUG-0328 / 0330 / 0331）当时跑过 `:app:testDebugUnitTest` 全绿；本会话末尾只定向跑了
  上述四套，**没有再次重跑全量**。
- 索引：`python tools/index/build_index.py --check` 退出码 0（唯一告警：`TierTargetKind.kt` 没有声明）。

**未验证**

- 新包**没有装进头显**。黄点是否贴在模型角上、标完之后抓握是否对齐、hud-4 点一下是否召出装置：全部未验证。
- BUG-0328 / 0330 / 0331 的真机复测未做。
- 房间平移的厘米数没有实测（玩家还没标点）。
- 模拟器验不了这一段（模拟器不给可动手部关节，`cockpit aim/grab` 绕过命中判据）。

## 3. 未完成工作

按建议顺序，前两项不要调换。

| # | 事项 | 状态 | 前置 | 判据 |
| --- | --- | --- | --- | --- |
| 1 | 装新包并做一次冒烟（设置页能开、hud-4 四行、黄点能画） | 未做 | 开发人员本轮一句真机授权；`adb` 显式指定设备 | 设置页出现「校准握持」；hud-4 第四行是天体唱片机 |
| 2 | 逐件标点 12 项（摇杆杆 / 底座、推杆 / 底座、仪表台、舷窗玻璃 / 外框、平板、唱片机、星图桌、传送门、锚点） | 未做，等玩家自己点 | 第 1 步；目标物体已召唤 / 装上 | 每件八点收在 2 cm 内、状态行显示已记录；散开要记下散在哪一轴 |
| 3 | 标点后验收抓握与跟手 | 未做 | 第 2 步 | 手贴模型即抓住；平板 / 锚点 / 座舱整件跟手不跳 |
| 4 | 把命中壳换成标点规划盒（摇杆底座 `y=0.043`、推杆两握并一盒等） | 已决定未做 | 第 3 步仍觉得区域不对 | 壳与黄点重合；底座不再比网格高 |
| 5 | 同帧食指尖取证：日志加「原始关节 + `convertPositionFrom` 之后 + 实体角」三值 | 未做 | 真机授权；加日志字段（只加读数，不改判据） | 一次贴平板 + 一次贴推杆，能把「关节与实体不同系」钉死或排除 |
| 6 | BUG-0328 / 0330 / 0331 真机复测 | 未做 | 第 1 步 | 贴模型即命中；两只手都能抓；推杆方向正确 |
| 7 | hud-4 天体唱片机在头显上的召唤 / 收起 | 未做 | 第 1 步 | 点一下 `MUSICBOX: 召唤`，再点收起且唱片保留 |
| 8 | BUG-0329 P1「授予」闸 | 设计已写，未实现 | 无（口径已定） | 任意帧持握者数 ≤ 1 |
| 9 | BUG-0320 容差复核（薄板外扩 0.010 → 0.025–0.035） | 未做 | 第 3 / 5 步之后仍抓不到平板边缘 | 掌心在板面上方 6–9 cm 时命中 |
| 10 | 控制手「退让」（另一手持续握拳 ≥0.4 s 可接管） | **待拍板**，未做 | 开发人员决定 | 换手不发生"两只手都抓不住"的窗口 |
| 11 | 唱片工作室右下「召唤」按钮（O2） | 未做，明确在本轮范围外 | 无 | 工作室按钮能召出装置 |
| 12 | 07:25 日志末尾「手 = (−0.31, 0.80, −0.14)、距固定 33.1 cm」重复约 90 s 的原因 | 未查 | 无 | 确认它不是新的卡死；下次采集前先排除 |

**标点方案的已知边界**

- 只校正**一个房间平移**。八点散开（> 2 cm）会被拒绝，该部位保持原样；旋转 / 缩放标定未做，也未经开发人员拍板。
- 舷窗玻璃与外框按**部位 id** 存平移，不按窗实例；多扇窗共用同一份。
- 平移不跟物体偏航转。这是有意的：偏移固定在房间一侧，与「物体转了偏移不转」的现象一致。

## 4. 注意事项

1. **标点盒 ≠ 判定壳**。黄点画的是重新规划的盒（例如摇杆底座半高 0.043 m），命中仍用 `CockpitGrabEnvelope`
   的壳（底座半高 0.060 m）。标点只平移手点，不改壳。别把"黄点贴着模型"当成"判定区已经改了"。
2. **每帧只采一次手**。`sampleCabinHand` 是 cache-once，标点器不能自己再采一帧，否则两处读数会错开一帧。
3. **组合根不加新 import、不加新 fun**。这是靠同包 `GrabCalibrationHost` 与把字段 `private` 放宽成
   `internal` 做到的；`HostBudgetRules` 只数 `var`，`val` 不进可变字段数，`private → internal` 不改计数。
   再加功能前先看 [`architecture/HostBudgetRules.kt`](../../app/src/test/java/com/spacetraveler/architecture/HostBudgetRules.kt)。
4. **八角顺序**是底四角再顶四角，每圈 −X−Z / +X−Z / +X+Z / −X+Z。改顺序会让旧的偏好与新会话错位。
5. **手势是食指竖起**（中指 / 无名指 / 小指收拢、拇指张开），不是剑指；会话把单步夹到 0.1 s，
   三次 0.1 s 刚好过 0.30 s。不要改成 0.2 + 0.15 去"修正"。
6. **变绿不看距离**是有意的：同一套错位会把"指尖离顶点多远"一起挡住。
7. **绝对位置跟手的部位**（平板、锚点、座舱整件）必须命中与跟手用同一个平移后的点；只改命中会在抓住那一帧跳一下。
8. **偏好文件名 `grab_calibration`**，一行一件 `"x,y,z"` 米。改格式要写迁移，旧值不能默默当 0。
9. **调研报告里的 3.7 / 6.2 / 2.3 cm 不是同帧**。掌心和背板姿态相隔数秒，报告已标 `未验证`；
   引用时不要去掉这个限定。
10. **07:25 的点屏不走本项目**。`HandDirectPokeInteractorRight` 直接把面板像素投进 Compose；
    抓握用的「平台点击」计数当时是 0。不要把点屏对齐当成"关节与实体同系"的证据。
11. **本轮没有停止真机调试会话，也没有装包**。下一轮先确认 `adb devices` 与日志会话是否还在，
    再按 [`real-device-debug-gate`](../../.cursor/rules/real-device-debug-gate.mdc) 拿本轮的明确授权。

## 5. 不要做

- ❌ 在没装新包的情况下报告"标点已可验收"（本轮只到 JVM）。
- ❌ 替玩家点头。手势采集点由开发人员自己标。
- ❌ 为了让"贴上能抓"调大 `HAND_RADIUS_M` 或判定容差——它同时影响所有物件。
- ❌ 把标点平移写成"根因已修"。它是绕行；根因（关节与实体是否同系）还没定罪。
- ❌ 把偏移写成随物体旋转的局部量，或故意把黄点挪到"看起来更对"的位置。
- ❌ 用模拟器帧率 / 手感数字填真机结论。
- ❌ 删除望远镜的安装、挖孔、调试抓握——只从玩家清单与标点名单里拿掉。
- ❌ 顺手做唱片工作室按钮或控制手退让（一个在范围外，一个待拍板）。
- ❌ 收尾时跳过索引校验：本会话已跑 `--check`（退出 0），若下一轮再改代码要重跑。

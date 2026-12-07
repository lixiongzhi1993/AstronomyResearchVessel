# 交接：舷窗墙面挖孔扩到所有舷窗 + 托盘显示件抬到 60 mm（2026-12-03）

- 入口需求（用户原话）：
  1. 「中央仪表台的托盘显示件，太高再增加一倍到 60mm」
  2. 「舷窗附着的墙面，舷窗区域范围内的墙体不遮挡此舷窗，当前只适用于望远镜的外凸舷窗，
     现在需要扩展到所有舷窗」
- 同轮一并收口（同日第六轮的四条）：凸面舷窗挖孔落地、托盘抬升 20 → 30 mm、
  推杆 / 摇杆 ↔ 飞控联动核查、托盘小飞船姿态符号（`BUG-0256`）。
- 修改报告：`docs/changes/2026-12-03-porthole-aperture-all-portholes.md`、
  `docs/changes/2026-12-03-porthole-aperture-carve.md`、
  `docs/changes/2026-12-03-cockpit-tray-display-polish.md`
- 缺陷记录：`docs/bugs/BUG-0255-room-occluder-covers-convex-porthole.md`、
  `docs/bugs/BUG-0256-tray-ship-yaw-roll-inverted.md`
- 需求清单：`docs/requirements/notes-2026-12-03.md` 第六轮 / 第七轮

## 1. 变更内容

| # | 内容 | 关键路径 |
| --- | --- | --- |
| 1 | 挖孔区换算成纯函数：`PortholeRecord` + `PlaneFrame` → `PortholeAperture`（圆心 = 轮廓面积重心、半径 = 轮廓最远顶点、窗框 = 当前档带宽）；悬浮窗 / 平面 id 对不上跳过 | `app/src/main/java/com/spacetraveler/window/render/PortholeApertures.kt` |
| 2 | 组合根把挖孔区改成两路来源（注册表 + 望远镜），注册表监听只置脏位、帧循环合并重算；遮挡体就绪 / 房间扫描换代 / 望远镜安装三处强制刷新 | `app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt` |
| 3 | `carvePortholes(emptyList())` 语义改为「把挖过的洞补回整块墙面」（节点保留 `originalMesh`，从锚点重新 `loadFromMeshAnchor`） | `app/src/main/java/com/spacetraveler/room/adapter/RoomMeshOccluder.kt` |
| 4 | 判定值类型本体的注释与适用范围改成"所有吸附在墙上的舷窗" | `app/src/main/java/com/spacetraveler/room/occlusion/PortholeAperture.kt` |
| 5 | 托盘显示件 `TRAY_DISPLAY_LIFT_M` `0.030 → 0.060`（沿盘面法线；倾角 24.8° ⇒ 竖直 ≈ 54.5 mm），地形盘与飞船壳共用 | `app/src/main/java/com/spacetraveler/cockpit/CockpitLayout.kt` |
| 6 | 单测：挖孔区换算 6 例；托盘抬升区间断言放宽到 `≤ 0.060` | `app/src/test/java/com/spacetraveler/window/render/PortholeAperturesTest.kt`、`app/src/test/java/com/spacetraveler/cockpit/CockpitDomainTest.kt` |
| 7 | 文档：设计文档补 §6.4 墙面遮挡与挖孔 + §10 参数四行 + §11 验证行；需求索引新增一行；第六 / 七轮需求清单补 Agent 改进 | `docs/design/porthole-editor.md`、`docs/requirements/index.md`、`docs/requirements/notes-2026-12-03.md` |
| 8 | 索引：`files.md` 补 `PortholeApertures.kt` / `PortholeAperturesTest.kt` 探针；`modules.md` 那条链路改写成"每扇吸附在墙上的舷窗"；`symbols.json` 重生成 | `docs/index/` |

## 2. 开发总结（已验证）

**模拟器已验证（`emulator-5554`，debug 包）**

- 冷启后默认布置自动恢复 2 扇真实窗，挖孔区合并：
  `ROOM-OCC: 舷窗挖孔区 触发=遮挡体就绪 窗=2 望远镜=1 合计=3`
  → `ROOM-OCC: 舷窗挖孔 吸附区=3 重建锚点=5 挖掉三角形=250`
- 逐扇回读：两扇窗均 `Portal=开 显示=星空 面可见=true`（墙不再压在窗面上）
- 缩表方向：删掉两扇测试窗后 `合计` 回到 1（只剩望远镜），日志触发 `restoreCarvedNodes`，
  墙面按原始网格补回 —— 证明"空表 = 补墙"，不是"什么都不做"
- 托盘：`cockpit status` 报 `托盘抬升=60.0mm`；截图可见地形盘与飞船壳离盘面约 55 mm（竖直分量）

**JVM 已验证**

- `.\gradlew.bat :app:testDebugUnitTest`：0 失败（含 `PortholeAperturesTest` 6 例）
- `python tools/index/build_index.py --check`：`[ok] 索引校验通过`（退出码 0）

**未验证**

- 挖孔开 / 关的逐像素 A/B（关遮挡体会让件级判定接管，差异不只来自挖孔）
- 整墙大窗（轮廓 ≈ 6.3 × 3.2 m，挖孔半径 3.67 m，挖掉 3726 块）里是否混着贴墙家具面
- 内凹窗洞（玻璃在墙的房间侧以内）没有专门样例，只推过几何路径
- 60 mm 抬升的真机观感；托盘小飞船姿态可读性

## 3. 未完成工作

| 优先级 | 事项 | 前置 / 说明 |
| --- | --- | --- |
| P1 | 真机复测 60 mm 抬升与挖孔观感 | 需真机。判据：托盘显示件读成"浮在盘上的全息件"；窗前墙面没有"墙还在挡"的毛刺，也没有把贴墙家具挖穿 |
| P1 | 大窗附带挖孔逐块核对 | 用日志 `ROOM-OCC: 舷窗挖孔锚点 …` / 诊断行回读，确认 3726 块里哪些属于家具；必要时只调 `intoRoomDepthM` |
| P2 | 普通窗是否该用更浅的走廊 | 现在与望远镜共用 `[−0.45, +0.55] m`，缺真机数据；若"窗前家具被挖穿"先调小走廊，不要加新规则 |
| P2 | 挖孔逐像素 A/B | 当前没有"只关挖孔、不动遮挡体"的独立开关；要做得先加一个调试开关，否则差异归因不清 |
| P3 | 内凹窗洞样例 | 需要在模拟器造一扇窗面在墙内侧的窗，确认走廊 `outsideDepthM = 0.45` 够用 |

## 4. 注意事项（会坑下一次的）

- **挖孔是打在遮挡体上的补丁，不是改墙面几何**：`cockpit occluder off` 会让件级判定接管，
  画面变化不只来自挖孔 —— 不能拿它当挖孔的 A/B 手段。
- **重建锚点网格是几十毫秒级**（模拟器单锚点 15–70 ms，一次可达 5–10 个锚点）：
  注册表监听里**只能置脏位**，重算放帧循环合并一次；任何"每次变更都 `carvePortholes`"的改法都会掉帧。
- **空表语义已改**：`carvePortholes(emptyList())` 不再是"无操作"，而是"把洞补回整块墙面"。
  想表达"这次不改"必须**不调用**，不能传空表。
- **望远镜那扇窗不在舷窗注册表里**：它在安装流程里直接建，只改 `aperturesOfPortholes`
  不会影响它；两路来源都要看（`portholeApertures = 注册表那批 + telescopeAperture`）。
- **挖孔半径是算出来的**（窗缘 + 窗框档带宽 + 5 cm）：改窗尺寸或换窗框档会自动跟着变，
  不要在任何地方写死一个半径。
- **托盘抬升沿盘面法线**：60 mm 法向 = 54.5 mm 竖直。按竖直方向改会少抬 5.5 mm，
  而且四周离面量不均（近端比远端更贴）。
- **改模拟器上的舷窗布置要先备份** `shared_prefs/porthole_layout.xml`：本轮造了两扇测试窗，
  验证完已按原值恢复；不恢复会让下一次冷启看到的窗数与默认布置不同。
- **`adb` 不在 PATH 上**：本轮用的是仓库内 `docs\emulator\pico-sdk\platform-tools\adb.exe`
  （PowerShell 里必须 `& "路径\adb.exe"`），见 `README.md` §6。
- 索引已结账（`--check` 退出码 0，2026-12-03）；当前分支 `feature/tiered-rendering`，
  工作区有大量未提交改动，不要 `git add -A` 一把提交。

## 5. 不要做

- ❌ 不要用 `cockpit occluder off` 证明挖孔生效（差异来源不唯一）
- ❌ 不要在舷窗注册表监听里直接调 `carvePortholes`
- ❌ 不要把 `carvePortholes(emptyList())` 当"这次不动"
- ❌ 不要只改注册表那一路就宣布"所有舷窗都覆盖了"（望远镜不在这条链路上）
- ❌ 不要把托盘抬升写成竖直方向的距离
- ❌ 不要为了"大窗不漏"直接把走廊调到米级（会把整个房间的家具面挖掉）

## 6. 追加（同日第二次复现：离墙的窗没被挖孔）

用户又发了一张头显截图，两扇窗都被墙挡住。查日志得到根因：存档里那扇整墙窗恢复成
`PORTHOLE-RESTORE: #1 REAL … 墙=悬浮`（`record.host == null`）—— 渲染侧退回默认面（前墙）
照样把窗画出来，挖孔侧却按 `record.host?.planeId ?: continue` **整扇跳过**，
于是 `ROOM-OCC: 舷窗挖孔区 … 窗=0`，画面上只剩墙。

改成"**画在哪面墙就挖那面墙**"：落面判断抽到唯一来源
`window/render/PortholePlaneFrames.frameOfPorthole`（`host` 那面墙 → 这次扫描没有就退回默认面；
离墙 → 空中坐标系 → 默认面），`PortholeScene.frameOf` 与 `PortholeApertures.aperturesOfPortholes`
都调它；壁纸口径从"吸附在墙上（`host != null`）"改成"被画在某面墙上"。

**模拟器已验证**：修复前 `窗=0`；修复后 `窗=1（离墙=1） 合计=2` → `挖掉三角形=3794`。
新增取证指令 `room carve on/off`（只把墙面补回整块，件级判定不动）后同机位 A/B：
`平均差=0.367`、`差异>8 的像素=1.27%`、8×8 分块里只有窗面那块非零。

**仍未做**：离墙窗按设计只显示玻璃（不是星空）。要不要"重心已落在墙内的离窗自动重新吸附"
是产品判断，没做。详见 [BUG-0255](../bugs/BUG-0255-room-occluder-covers-convex-porthole.md) 复现历史 #2、
[修改报告](../changes/2026-12-03-porthole-aperture-detached-windows.md)。

- 新坑：**渲染与挖孔必须共用同一个"落在哪面墙"的答案**。两边各写一份 `frameOf`，
  一边兜底、一边跳过，就等于"窗画在墙上但墙上没洞"。**（这条仍然成立；但下面 §7 把挖孔范围收回到"吸附窗"）**
- 新坑：`host == null` 不等于"这扇窗不该存在"，只等于"这次扫描没认出它附着的墙"。

## 7. 追加（同日第三版：改为「边框轮廓柱体」，且只在吸附状态生效）

用户给出第四版口径：**吸附在墙上时**，以窗的**边框轮廓为截面**、沿墙面法线**两侧各 0.5 m
（合计 1 m）** 拉出的柱体范围内的墙面 mesh 不遮挡该窗，窗夹在柱体中间层；
**未吸附状态没有这条区间**，可以被所有物体与房间 mesh 按空间位置正常遮挡。

- 截面：`PortholeAperture` 从 `centerM + rimRadiusM` 的圆盘改成 `rimPolygonM`（轮廓逐点），
  判定 = 朝向 → 柱体厚度 → 外接半径快速排除 → 与"轮廓膨胀 窗框带宽+5cm 余量"相交/最近距离。
  望远镜那扇圆窗缘改用 `PortholeAperture.circle(...)`（24 边形，误差 < 1 cm）。
- 厚度：`halfThicknessM = 0.5`（旧的 `intoRoomDepthM 0.55 / outsideDepthM 0.45` 删除）。
- 范围：`aperturesOfPortholes` 跳过 `host == null`；`portholeDetachedFrames` 字段删除
  （渲染侧的 `PortholeScene.detachedFrames` 仍在）。日志改成 `窗=N（吸附=A 离墙=B不挖）`。
- 与 §6 的关系：§6 的"离墙窗也挖默认面"**被推翻**，§6 的落面唯一来源仍然有效
  （吸附窗这次扫不到那面墙时，挖孔跟着渲染落面走同一面）。

**模拟器已验证**（`emulator-5554`，debug 包，默认布置）：
`舷窗挖孔区 触发=望远镜安装 窗=1（吸附=1 离墙=0不挖） 望远镜=1 合计=2` →
`舷窗挖孔 吸附区=2 重建锚点=10 挖掉三角形=3690`（BED 3943→3060 / PLANT 3840→2546 / WALL 1158→1076 …）；
`room carve off` 后同机位 A/B `平均差=6.90`、`差异>8=7.66%`，8×8 分块只有窗面那一格非零
（关=墙色均值 68.6，开=星空均值 25.6）；`room carve on` 再拍 `平均差=0.000`。
存档里那扇 `墙=悬浮` 的整墙窗冷启 ⇒ `窗=0（吸附=0 离墙=1不挖） 望远镜=1 合计=1`。

**JVM 已验证**：`PortholeApertureTest` 12 例（含"矩形窗四角在外接圆内也要保留"、
"±0.30 m 挖 / ±0.60 m 不挖"、"圆形窗缘 24 边形"）+ `PortholeAperturesTest` 6 例
（含"离墙窗 0 条"），全量 `:app:testDebugUnitTest` 0 失败。

**仍未做 / 未验证**：
- 真机观感（斜看窗洞边缘毛刺、1 m 柱体够不够）；
- 柱体内**贴墙家具**会被一起挖掉（默认布置 BED 少 883 个三角形）—— 要不要只挖 `WALL` 语义锚点，
  需先确认 `UNKNOWN` 锚点里有多少是墙（48 个锚点里 `WALL` 只有 2 个）；
- 离墙窗在恢复时是否该按几何重新吸附（产品判断）；
- 模拟器上原来那份存档（一扇离墙整墙窗）已被我换成默认布置做验证，备份在
  `C:\Users\LXZ-W\AppData\Local\Temp\porthole_layout_backup.xml`，要还原就 `cat` 回
  `shared_prefs/porthole_layout.xml`。

- 新坑：**用户口径里的"厚度 1 m"是两侧各 0.5 m 的对称柱体**，不是旧的两段走廊（0.55 / 0.45）。
  旧数是为了分别迁就球冠与床头板量出来的，换口径时两段都要按 0.5 重判。
- 新坑：**截面必须用轮廓**。外接圆在 2.0 × 0.4 m 的细长窗上半径 1.02 m，两端会整块多挖；
  矩形四角在圆内、轮廓外，必须保留（`PortholeApertureTest` 有专门的用例钉这一条）。
- 新坑：**"离墙"不是"可以忽略"**。用户明确要离墙窗被正常遮挡，别再把"画在墙上"当挖孔条件 ——
  这次是口径变了，不是回归。

## 8. 收尾（同日，整理项目 + 交接会话）

本轮（与 §7 同一会话）在 §7 之后**没有新代码改动**，只把口径**记账结清**并复测读数。以下只记 §7 没写的状态。

### 变更内容

- 索引结账：`docs/index/files.md` 的 `PortholeAperture.kt` / `PortholeApertures.kt` /
  `PortholePlaneFrames.kt` / `PortholeAperturesTest.kt` 四条探针改成柱体口径
  （"轮廓 / 两侧各 0.5 m / 只挖吸附窗 / 离墙窗不挖"），删掉"圆心半径 / 离墙窗照样挖"的旧词 ——
  旧探针会把人引到已被推翻的第一版判据上。
- 测试条数订正：`PortholeApertureTest` 实为 **12 例**（§7 与修改报告此前写 11 例，
  漏算了"重心与柱体厚度按口径算"与"离窗太远保留"两例）。修改报告、`BUG-0255`、
  `notes-2026-12-03.md`（第八轮）三处已同步。
- 需求清单：`docs/requirements/notes-2026-12-03.md` 新增「同日第八轮」，
  含开发人员原话、四条 Agent 改进、未决（并注明第七轮未决第 3 条随本轮作废）。

### 开发总结

**已实测（模拟器 `emulator-5554`，debug 包，默认布置：1 扇吸附窗 + 望远镜）**：

| 判据 | 读数 |
| --- | --- |
| 挖孔区建立 | `舷窗挖孔区 触发=遮挡体就绪 窗=1（吸附=1 离墙=0不挖） 望远镜=1 合计=2` |
| 实际挖掉 | `舷窗挖孔 吸附区=2 重建锚点=10 挖掉三角形=3690` |
| A/B（`room carve off` 同机位） | `平均差=6.904`、`差异>8=7.66%`，8×8 分块只有窗面那一格非零 |
| 复原（`room carve on` 再拍） | `平均差=0.000`（补洞无损） |
| 离墙窗（冷启读存档 1 扇 `墙=悬浮`） | `窗=0（吸附=0 离墙=1不挖） 望远镜=1 合计=1` |
| 索引校验 | `python tools/index/build_index.py --check` 退出码 0（`[ok] 索引校验通过`） |
| JVM | `PortholeApertureTest` 12 例 + `PortholeAperturesTest` 6 例，0 失败 0 错误 |

**未实测**：真机全部；柱体内贴墙家具被挖穿的观感；斜看窗洞边缘毛刺。

### 未完成工作

- **真机复测**（前置：借到 Space Pro / OS 6 真机）：按 §7 的"仍未做 / 未验证"三条逐条看，
  重点是 1 m 柱体是否够厚、窗前家具被挖穿是否可接受。
- **要不要只挖 `WALL` 语义锚点**（前置：先确认 `UNKNOWN` 锚点在真实房间里有多少是墙）：
  模拟器 48 个锚点里 `WALL` 只有 2 个，按语义过滤会把大部分墙一起放掉，不能直接过滤。
- **离墙窗是否按几何重新吸附**（产品判断，未做）：现在离墙窗按用户口径被正常遮挡，
  玩家重启后看到"窗被墙挡住"是预期行为，不是回归。
- 模拟器存档当前是**默认布置**（1 扇吸附窗）；原来那份一扇离墙整墙窗的存档仍在
  `C:\Users\LXZ-W\AppData\Local\Temp\porthole_layout_backup.xml`，需要时拷回
  `shared_prefs/porthole_layout.xml` 再冷启。

### 注意事项

- **§6 的"离墙窗也挖默认面"已被 §7 推翻**，读这份文档时不要照 §6 改代码。
- **"画在哪面墙"仍只有一个答案**（`frameOfPorthole`）：挖孔范围收紧到吸附窗，
  但吸附窗这次没扫到那面墙时，挖孔与渲染必须落到同一面。
- **截面必须是轮廓不是外接圆**：细长窗（2.0 × 0.4 m）外接圆半径 1.02 m，两端会整块多挖。
- **不要用语义标签过滤锚点**：`UNKNOWN` 里大部分是墙，过滤会留下"墙还在挡"的毛刺。

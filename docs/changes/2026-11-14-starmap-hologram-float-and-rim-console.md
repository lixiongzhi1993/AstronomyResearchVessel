# 修改报告：全息球浮到桌面上方 · 控制屏改到桌沿外侧 · 紫雾方案撤销

- 日期：2026-11-14
- 触发：用户反馈（模拟器截图三连问）+ 用户当场否决紫雾方案
- 影响面：需求 · 设计 · 代码（`starmap` · `starmap/adapter` · `assets/starmap`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计修正 | 沙盘中心只比桌面高 6 cm（`CENTER_HEIGHT_M = TABLE_HEIGHT_M + 0.06`），球半径 = 桌半径 = 0.34 m ⇒ 下半球沉进桌面 0.28 m | 球心 = 桌面 + 球半径 + 5 cm（`HOLOGRAM_FLOAT_GAP_M`），球底离桌面 5 cm，整球在桌子上方 | 用户 2026-11-14 反馈第 1 条：「应该悬浮在桌面上空，而不是嵌入桌面只有半球在上面」 |
| 2 | 设计修正 | 控制面板挂在桌子正中的一块斜屏位置（面板世界坐标 z≈0，与星图球同轴） | 面板挂到**玩家正前方桌沿外侧**（+Z，`r = 0.395 m`，比桌沿多出 5.5 cm），上仰 15°，并由一根从桌沿伸出的程序化支臂托住 | 用户 2026-11-14 反馈第 2 条：「应该从桌子边沿突出朝桌子外面，当前小控制屏位置在桌子正中间」 |
| 3 | 资产修正 | GLB `hologram_table_v1.glb` 把控制斜屏**烘在桌面中央**（r<0.20 m、y 0.361–0.500 m 的 1 190 个三角面） | 离线切掉中央斜屏，产出 `hologram_table_v2.glb`（6 273 面），UV / 材质字节不动 | 同上：斜屏与 3D 星图球同轴，抬高球之后必然穿模 |
| 4 | 撤销（未采纳） | 本轮实现过"淡紫色絮状烟雾"雾片云（`StarMapFog` 64³ 密度场 + 2200 片加法雾片，约 22k 顶点） | **全部删除**（源码 / 单测 / 材质 / 调试层 / 重建链），回到只有光点云 | 用户 2026-11-14：「紫色雾气不是重点，重点是光点颜色目前是纯白色，另外取消你当前额外渲染的紫色雾气」 |

## 2. 每条变更的展开

### 2.1 全息球浮到桌面上方

- **原来的设计**（`docs/changes/2026-11-13-starmap-table-model.md` ③ + `StarMapSandbox.CENTER_HEIGHT_M` 原文）：
  「尺度从模型比例反推：`worldScale = 0.34/0.411 = 0.827`、桌面高 0.695 m、**球心 0.755 m**」。
  球半径等于桌半径，所以球心只比桌面高 6 cm 时，下半球有 0.28 m 落在桌面以下。
- **新的设计**：
  - 新增常量 `HOLOGRAM_FLOAT_GAP_M = 0.05f`（米，球底与桌面上表面的间隙）；
  - `CENTER_HEIGHT_M = TABLE_HEIGHT_M + MODEL_RADIUS_M + HOLOGRAM_FLOAT_GAP_M`
    = 0.695 + 0.34 + 0.05 = **1.085 m**；
  - 等式本身写成"球底 = 桌面 + 间隙"，所以以后改球半径不会重新穿模（以前是独立观感值，改半径就会穿模）；
  - 桌子顶面在沙盘局部坐标里的高度同步改成 `tableTopLocalY() = -MODEL_RADIUS_M - HOLOGRAM_FLOAT_GAP_M`，
    雷达屏圆盘与"桌面 + 1 mm"的贴合关系不变。
- **为什么改**：实测截图里桌面中央的绿色雷达屏被橙色球壳整个盖住，只露出上半球。
  5 cm 是"站在桌边平视能明确看出浮空、球顶又不会挡住正前方舷窗"的取值。
- **影响**：`StarMapSandbox.kt`、`StarMapTableModel.kt`（`tableTopLocalY`）、
  `StarMapRig.applyShellPose`（壳心跟随）、`starmap status` 读数。
- **没覆盖的**：真机上"5 cm 够不够看出来"未验证；没有做可调参数（先按一个定值落地）。

### 2.2 控制屏移到桌沿外侧

- **原来的设计**（`docs/changes/2026-11-13-starmap-table-model.md` ⑤）：
  「操作面板**没有**挂到模型斜屏上……仍挂桌沿外 3 cm + 白色金属支座」。
  实际落地时的面板位置是按"桌子中心上方"算的，与球同轴 —— 用户看到的就是"屏在桌子正中间"。
- **新的设计**（`starmap/adapter/StarMapConsoleMount.kt`，新增文件）：
  - 面板 296×140 dp（≈0.221×0.105 m）、厚 18 mm、四角 6 mm 圆角；
  - 位置：桌沿正前方 `r = TABLE_RADIUS_M + 0.055 m`，上仰 15°，法线
    `Vector3(0, sin15°, cos15°)` —— 朝玩家、朝上；
  - 支臂：宽 100 mm、厚 22 mm、长 105 mm，外端半径 0.405 m，从桌沿下方伸出托住面板；
  - 面板与支臂是两个独立实体（`panelBackplate` / `consoleArm`），都挂在 `rigRoot` 下，
    跟沙盘一起搬（`setFloorHeightM` 改地板高度时一起抬）。
- **为什么改**：用户明确要求"从桌子边沿突出朝桌子外面"；同时在中央会被抬高的球体穿过。
- **影响**：新增 `StarMapConsoleMount.kt`；`StarMapSandboxHost.kt` 挂载与同步；
  GLB 换成 `hologram_table_v2.glb`；`tools/tripo3d/strip_console.py`（离线切面脚本）。
- **没覆盖的**：面板是否要可上下摆动 / 可折叠未定；支臂形态是几何近似，没有做倒角与螺丝细节。

### 2.3 紫雾方案撤销

- **原来的设计**：无（本工程的现行设计里从来没有紫雾）。
- **本轮中间产物**（已删除，仅作记录）：
  - `starmap/StarMapFog.kt`：从星系群 + Quaia 类星体 + 160³ 统计延续构造 64³ 密度场，
    算法移植自子项目 `pre_dev_sky_lab` 的 `UniverseMapRenderer.marchFog` / `UniverseScale`；
  - `StarMapPointCloud.fogCloud` + `adapter/StarMapSandboxMesh.buildFogMeshModel`：
    把过密格变成"中心亮、边缘黑"的加法雾片（2200 片 / 22k 顶点）；
  - `StarMapRig`：后台构造、独立建件步、按 `StarMapScale.fogStrength/fogGain` 淡入淡出。
- **为什么撤销**：用户 2026-11-14 明确说紫雾**不是重点**，并要求取消；真正的问题是
  **光点颜色全是纯白**（见 [BUG-0078](../bugs/BUG-0078-starmap-dots-render-pure-white.md)）。
  实测也确实没做出子项目那种"絮状"观感：64³ 密度格在沙盘尺度上一格 ≈ 10 mm，
  雾片只能读成一粒粒紫色雪片。
- **影响**：上述代码与单测全部删除；`starmap layer fog` 调试层取消；
  `StarMapScale` 的 `fogStrength/fogOutsideMix/fogGain` 与四个常量删除。
  光点云颜色**恢复原状**（本轮曾顺手改成紫色系，一并回滚）。
- **没覆盖的**：如果以后要重做"絮状"，需要用户重新提出，并且必须先解决
  "平台无自定义着色器 / 无后期处理"这个前提（见 §5）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/bugs/BUG-0078-starmap-dots-render-pure-white.md` | 新增：光点全白的根因（色板满值 + 加法截顶 + 亚像素点径）与修复方向 |
| `docs/bugs/README.md` | 症状表、索引表各加 BUG-0078 一行 |
| `docs/requirements/notes-2026-11-14.md` | 新增本次会话的需求清单 |
| `docs/handover/handoff-2026-11-14.md` | 新增本轮交接记录 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `gradlew :app:compileDebugKotlin` | 通过（紫雾删除后 0 error） | 本机编译 |
| `gradlew :app:testDebugUnitTest` | BUILD SUCCESSFUL（全量 JVM 单测绿） | 本机 JVM |
| `gradlew :app:installDebug` + `shot.py --burst 6 --hide-panels` | 装机成功；截图可见白色金属桌 + 绿色同心圆雷达屏 + 桌沿外控制屏 | `模拟器已验证` |
| 日志 `控制面板已挂上…` / `桌沿支臂已建…` / `星图桌已就绪（…v2.glb）` | 代码中存在，**本轮未进入 Stage 实测** | `未验证` |
| 5 cm 悬浮间隙的观感 | 本轮截图里球体偏暗、间隙被球体自身挡住，没有专门取证 | `未验证` |
| 光点颜色 | 用户判定仍是纯白 | `模拟器已验证`（缺陷成立） |

**未验证的部分**：

- 真机上的悬浮间隙观感、控制屏的可读性与伸手可及性；
- 星系层光点的颜色（缺陷未修，见 BUG-0078）。

## 5. 未决问题

1. **"真实渲染"能到什么程度**：本工程**没有后期处理管线**（无 bloom / 模糊 / 雾），
   但有 `ShaderGraphMaterial`（只能加载 Spatial Editor 导出的 `.bundle`）。
   所以子项目那种逐像素 ray-march **不是不能做**，而是要额外引入 Spatial Editor 产出的着色器资产；
   而 `docs/design/universe-visuals.md` §0 的现行决定是「Spatial Editor 引入，但先做 V7 试验，
   Shader Graph 路线暂按"待 V7 通过"推进」⇒ 这条路**目前未开**。
   需要负责人决定：先按"几何 + 加法贴片"把配色做对（成本低、当天可见），还是先做 V7 试判定。
   是否试 `setApplyToneMapping(true)` 的滚降，需要真机 A/B 后再定。
2. **星系层没有调试入口**：目前只能靠手势放大，`adb input` 复现不了双指缩放，
   取证全靠人眼。建议补一条 `starmap view <视半径Mpc>`。
3. **控制屏的最终形态**：现在是一块固定 15° 的背板 + 支臂；是否需要铰接 / 折叠未定。

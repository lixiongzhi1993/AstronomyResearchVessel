# BUG-0155：节点图里用 `ND_constant_*` 会让整份材质参数表变空（`setParameter` 全 `NO_ENTRY`、材质走默认）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-20 |
| 最后更新 | 2026-11-20 |
| 状态 | 已修复 · 待真机 |
| 复现次数 | **2**（①`ND_constant_*` 节点；②`uaddressmode = "wrap"`，见 §3.2） |
| 影响模块 | `surface`（GPU 表面探针材质 `PlanetSurfaceScene.usda`） |
| 回归锁 | `PlanetSurfaceShaderParityTest`：断言 `.usda` 不含 `ND_constant_`，且贴图节点的 `u/vaddressmode` 不含 `"wrap"` |
| 相关文档 | [KB 06 §4.0.11](../knowledge-base/pico-emulator/06-api-surface.md) / [ADR-0024](../architecture/ADR-0024-gpu-dem-texture-channel.md) |

## 1. 现象（关键词优先，写用户会说的词）

| 关键词 | 说明 |
| --- | --- |
| `NO_ENTRY` | `material.setParameter` 抛的运行时错误：`No parameter named ...` |
| `DemHalfUp_value` / `DemPlaneTerm_value` / `CustomFunction_Default_14` | 日志里被拒的参数名 |
| 参数表变空 / `uniformValues:{}` | `shader_origin_parm_info.data` 里的特征串 |
| 材质走默认 / 窗面不出图 | 画面上一块灰壳，`debug N` 任何档位都没反应 |
| `ND_constant_float` / `ND_constant_vector3` | 触发条件所在的节点类型 |

**可观察的行为**：

- P1 探针在 `.usda` 里加了 8 个 `ND_constant_*` 节点、并把 `Dem…_value` 加进 Kotlin 的 `applyParameters` 后，
  `logcat` 里一次性出现多条 `NO_ENTRY: No parameter named DemHalfUp_value / DemSphereCenter_value /
  CustomFunction_Default_14 …`，连**原有的** `CustomFunction_Default_1..13` 也一起消失。
- 解包 `editor-asset.bundle`：该材质的 `shader_origin_parm_info.data` 变成 `"uniformValues":{}`、
  文件从 7380 B 缩到 558 B；同一 bundle 里其它材质（`TerrainChunkMaterial` 9648 B）不受影响。

**不成立的行为**（用来排除误解）：

- 不是"参数名拼错"：`Kotlin` 常量与 `.usda` 节点名逐字一致，且改回常量节点后**同一批名字**全部命中。
- 不是"端口太多"：同一材质 34 个端口（KB 06 §4.0.9 记到 28 个）在去掉常量节点后参数表完整。
- 不是"两条连线喂 `CustomFunction` 不行"：去掉 Dem 段、把两个连线端口都接 `ProbeImage` 后参数表正常（7380 B）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | Windows + SDK 6.2.8 `spatialbundle`（模拟器） |
| 前置 | `editor-asset` 的 `PlanetSurfaceScene.usda` 里，参数载体用 `ND_constant_float` / `ND_constant_vector3` |
| 步骤 | 1. `.\gradlew.bat :editor-asset:spatial_pack_task` 2. `python tools\emulator\list_params.py Dem` 3. 装到模拟器看 logcat |
| 触发概率 | 必现（8 个中的任意一个被引入即触发） |

## 3. 根因

**一句话**：`spatialbundle` 不支持在材质节点图里使用 MaterialX 的 `constant` 节点；
遇到它们时整份材质的 shader 生成失败，**静默**降级成默认材质（不报错、退出码 0），
于是所有端口（包括原本正常的）都不再进参数表，`setParameter` 一律 `NO_ENTRY`。

- 根因（路径：`editor-asset/.../PlanetSurfaceScene.usda` 的 `def Shader "DemCenter"` 等 8 处）：
  `info:id = "ND_constant_vector3" / "ND_constant_float"`。
  这一层是 `MaterialXCore` 的合法 nodedef（库里确实有定义），所以 `.usda` 语法检查、
  编辑器打开都不报错 —— 失败只发生在 `spatialbundle` 的 shader 生成阶段。
- 判别手段（可用脚本复现）：`python tools\emulator\list_params.py <关键字>` 直接读
  `editor-asset.bundle` 里 `shader_origin_parm_info.data` 的 `uniformValues` 键。

**为什么以前没发现**：KB 06 §4.0.11 只验证过"未接线输入 → 可写参数"这一种形态，
本项目所有能跑的材质都是那个形态；`constant` 节点从未在任何场景里用过，
而 `spatialbundle` 失败是**静默**的（任务 `BUILD SUCCESSFUL`、bundle 里文件还在，只是内容退化）。

## 3.2 根因 B：打包器不认的**地址模式词**（`wrap`）—— 同一失败形态的第二个触发器

**一句话**：`ND_image_color3` 的 `u/vaddressmode` 只认 MaterialX 词表 `constant / clamp / periodic / mirror`。
照 USD 习惯写 `"wrap"`，`spatialbundle` 同样静默丢掉整份材质。

- 触发点（路径：`editor-asset/.../PlanetSurfaceScene.usda` 的 `def Shader "DemElevationImage"`）：
  `string inputs:uaddressmode = "wrap"`。
- 读数：重打包后 `42.shader_origin_parm_info.data` / `47.shader_origin_parm_info.data`（两份材质）
  **都是 0 参数**；`python tools\emulator\list_params.py Dem` 无输出；
  运行期 `setParameter` 全 `NO_ENTRY`，logcat 里连 DEM 绑定日志都没有。
- 修复：改成 `"periodic"` → 两份材质各 **86** 个参数恢复，`samplerParameters` 里出现
  `DemElevationImage_file` / `DemMapPreview_file`。
- 判别：先 `list_params.py` 读打包产物的参数键，再看画面。**打包期就能发现，不必装应用。**

> 两条根因的**失败形态完全相同**（`uniformValues:{}` + 全端口 `NO_ENTRY` + 灰壳画面），
> 只有触发物不同。所以本记录保留为一个 bug：判据与修复流程共用，触发物清单可持续追加。

## 3.3 根因 C（附带）：贴图参数不在 `uniformValues` 里

用 `list_params.py` 只看 uniform 段会**误判**"贴图节点没进材质"。`<ImageNode>_file` 只出现在
`shader_origin_parm_info.data` 的 **`samplerParameters`** 段。**这是正常形态，不是缺陷**，
记在这里是因为它和根因 A/B 的"参数表变空"极易混淆。详见 KB 06 §4.0.14。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 8 个 `ND_constant_*` 换成"恒等加法 + 未接线 `in1`"：`ND_add_vector3(in1=未接线, in2=0)` / `ND_add_float(in1=未接线, in2=0)`，输出恒等于 `in1` | `editor-asset/src/main/res3d/probe/Sources/Scenes/PlanetSurfaceScene.usda` |
| 2 | 参数名随之从 `Dem…_value` 改为 `Dem…_in1` | `PlanetSurfaceShaderSurface.kt` |
| 3 | 加回归锁：`.usda` 里出现 `ND_constant_` 即测试失败 | `PlanetSurfaceShaderParityTest.kt` |
| 4 | 新增两个取证脚本：列参数键 / 统计标记色包围盒 | `tools/emulator/list_params.py`、`tools/emulator/color_bbox.py` |
| 5 | （根因 B）`DemElevationImage` 的 `uaddressmode` 由 `"wrap"` 改 `"periodic"`，`vaddressmode` 保持 `clamp` | `PlanetSurfaceScene.usda` |
| 6 | （根因 B）加锁：`.usda` 里出现 `"wrap"` 即测试失败 | `PlanetSurfaceShaderParityTest.kt` |

**不变式**：

> `PlanetSurfaceScene.usda` 中任何节点图**只用**「未接线输入」承载运行时参数、
> 地址模式**只用** `constant / clamp / periodic / mirror`；
> 打包后 `PlanetSurfaceMaterial` / `PlanetSurfaceLiteMaterial` 的 `uniformValues` 必须非空
> （`list_params.py` 应列出 `Dem…_in1` 等键），`samplerParameters` 里必须有所有 `<ImageNode>_file`。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `list_params.py Dem`（修复后重打包） | 两份材质各 **76** 个参数，含 `DemCenter_in1` … `DemToBodyZ_in1` | `模拟器已验证` |
| logcat（模拟器 `land 800 2` + `surface gpu debug 19`） | 无 `NO_ENTRY`；`SURFACE-GPU: 调试档 19.0（已写）` | `模拟器已验证` |
| 截图（`shot.py` + `color_bbox.py`） | `debug 19` 窗区**整窗纯绿**（`preset near` 30706 px / `preset far` 1143087 px，红色 0）；未命中射线呈深蓝 147 px | `模拟器已验证` |
| 单测 | `:app:testDebugUnitTest` 全绿（含新断言） | `模拟器已验证`（JVM） |
| `list_params.py Dem`（根因 B 修复后重打包，2026-11-20） | 两份材质各 **86** 个参数；`samplerParameters` 含 `DemElevationImage_file` / `DemMapPreview_file` | `模拟器已验证` |
| logcat（`land 800 2` + `surface gpu debug 20/22`） | `DEM 贴图已建件 2048×1024`、`DEM 贴图已绑 -> DemElevationImage_file`、`-> DemMapPreview_file`；无 `NO_ENTRY` | `模拟器已验证` |

**未验证的部分**：

- 真机 `spatialbundle` 是否同样拒绝 `ND_constant_*`（推测同源，未实测）。
- 是否**所有** `constant` 变体都触发（只测了 `_float` / `_vector3` 两种）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.surface.gpu.PlanetSurfaceShaderParityTest"
.\gradlew.bat :editor-asset:spatial_pack_task
python tools\emulator\list_params.py Dem    # 两份材质都必须列出 Dem…_in1 等键，且不是空表
python tools\emulator\list_params.py _file  # samplerParameters 段必须有所有 <ImageNode>_file
```

人工 / 日志判据（无法 JVM 化时）：

- logcat 搜 `NO_ENTRY` 必须为 0；搜 `着色器窗面建件` 必须有输出。
- `surface gpu debug 19` + 截图：窗区纯绿（`color_bbox.py` 命中 > 0、纯红 = 0）。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **`spatialbundle` 的失败是静默的**：`BUILD SUCCESSFUL` + bundle 里文件都在，只有内容退化。
   所以"加节点图后参数写不进去"不要去猜名字，直接读 `shader_origin_parm_info.data` 的 `uniformValues`。
2. MaterialX 的**合法 nodedef ≠ 本项目打包器支持的节点**。库里能查到定义只能证明"语法对"，
   不能证明"能出材质"。新节点类型必须先打包 + 读参数表，再进应用。
3. 参数载体只认 KB 06 §4.0.11 那一种形态：**未接线输入**。想放常量就放"恒等节点"，不要用 `constant`。
4. **打包器的词汇表比 MaterialX 规范更窄**：节点 id（`constant`）、地址模式词（`wrap`）都是"语法合法、打包失败"。
   第二个触发器出现时说明这不是单点问题 —— 凡是从 USD / UsdPreviewSurface 习惯搬过来的**枚举字符串**，
   都要先在 `%USERPROFILE%\.pico\...\materialx\libraries\stdlib\stdlib_defs.mtlx` 里核对词表，再打包读参数表。
5. **"贴图没绑上"先分清是哪种空**：`uniformValues` 空 ⇒ 整份材质被丢（本 bug）；
   只有 `samplerParameters` 有、uniform 段没有 ⇒ **正常**（§3.3）。

**如果只能留一句**：加完节点图先跑 `list_params.py` —— `uniformValues` 变 `{}` 就是打包器静默丢了材质，别去猜参数名。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-20 | 模拟器（SDK 6.2.8） | `.usda` 引入 8 个 `ND_constant_*` | —（首次；此前的材质全用未接线输入，没有触发面） | — |
| 2 | 2026-11-20 | 模拟器（SDK 6.2.8） | 新增贴图节点时写 `uaddressmode = "wrap"` | 上一次的锁只断言"不含 `ND_constant_`"，把失败**范围**记成了具体节点类型，而不是"打包器不认的写法"；也没有"加节点后先读参数表"的强制步骤 | 触发物是**枚举字符串**而非节点类型；已把锁扩成 `u/vaddressmode` 词表检查 |

## 9. 未决 / 边界

- `Dem…_in1` 的默认值来自 `add` 的 0；若 Kotlin 一个都不写，UV 是固定无效值 ⇒ `debug 19` 应整窗发红/发蓝，
  不会"看起来对"。这条依赖 `applyParameters` 每次都写全 8 个量（已有 `allWritten` 日志）。
- 探针材质与产品材质共用同一次打包，所以本 bug 会同时影响两条链路 —— 判据必须两份都看（`40` / `45` 两个 entry）。

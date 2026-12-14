# 上下文检查点 C1：R0 复审：现状与官方事实基线

- 时间：2026-12-12 17:45:14
- 触发原因：threshold
- 运行目标：无缝登陆 v3 单树 CDLOD：结合 PICO Space Pro 官方资料复审方案，自主迭代完整实施（R0→R4）

## 1. 当前计划与状态

账本：`docs/handover/iterations/2026-12-12-1743-v3-cdlod-pico-space-pro-r0-r4/state.json`

| 任务 | 状态 |
| --- | --- |
| T1 R0 复审（官方资料 + 星际公民目标重审 v3） | doing |
| T2 R1 单一树 MVP | todo |
| T3 R2 频带分解 + 小材质 | todo |
| T4 R3 大气 + 预加载 | todo |
| T5 R4 真机全流程 | todo |

下一步：完成 R0 复审调研（联网最新技术 + 星际公民对标）→ 产出复审结论 → 更新计划 → 实施 R1。

## 2. 已完成的工作（含证据）

- 建账本：`iteration_ledger.py init`（5 任务）。
- 读权威方案 `docs/design/seamless-landing-v3-continuous-cdlod.md` 全文（R0–R4 分阶段、D1–D5 待拍板、V1–V7 探针、C1–C3 不变量）。
- 读 R0 探针源码（`debug/probe/surface/InstanceCustomDataProbe.kt`、`CdlodShaderBench.kt`）：V1/V2 探针已写且模拟器验证，V3/V4 冷编探针已写好待真机。
- 读高度场纯函数现状：`surface/TerrainHeightField.kt` + `celestial/terrain/SurfaceTerrain.kt`（15 段频带，C2 高度连续已成立）。
- 读 R0 探针着色器：`editor-asset/.../vertexNoise18.glsl`（18 octave 32 位哈希）、`dFdxNormal.glsl`（片元导数法线）。
- 读官方 API 事实：`docs/knowledge-base/pico-emulator/06-api-surface.md` §4.0.8/4.0.9/4.0.20/4.0.21 + 官方语料 `api-reference/com.pico.spatial.core.ecs.resource.md`（MeshInstancesResource/MeshModel 定义）。

## 3. 关键决策与依据

- 采纳 v3「一棵树 + morph + 纯函数」路线（用户本轮已授权推倒重构，D1–D5 由我按第一性原理裁决，不再等待拍板）。
- D1 高度来源：选 A（低频烘焙 + 中频顶点 + 高频片元），依据 BUG-0343 的 64 位哈希挂死结论与 32 位 `tcHashU32` 唯一可行形态。
- 关键发现：`MeshModel` 官方 API 有 `uv0/uv1` 构造参数，但 KB 06 §4.0.8 实测「UV 通道引擎端不可用」——**待核实项**，但不阻塞 v3（共享网格用 position 直接编码 (u,v) 即可，即 vertex pulling）。

## 4. 不可丢的事实

- 方案权威：`docs/design/seamless-landing-v3-continuous-cdlod.md`（§6 R0–R4、§8 D1–D5、§7 V1–V7、§1 C1–C3）。
- 修改报告：`docs/changes/2026-12-12-seamless-landing-v3-single-tree-cdlod.md`。
- v2 可复用结论：`docs/design/seamless-landing-v2-bake-first.md`（编译成本阶梯、预加载调度器）。
- 频带表：`SurfaceTerrain.BANDS` 15 段（2,800 km → 3.5 cm）；中 6 段 = 索引 6..11（1400/340/85/21/5.5/1.8 m），振幅 60/20/5.5/1.4/0.35/0.06 m，各 3 octave = 18 octave。
- 高度纯函数：`TerrainHeightField.heightM(x,y,z)`（足迹固定 GEOMETRY_FOOTPRINT_M=1.0，纯函数，C2 成立）。
- 32 位哈希 `tcHashU32`（`terrainChunk.glsl` 里的混洗常数表，`vertexNoise18.glsl` 已逐字复用）。
- 官方 API：`MeshInstancesResource.create(name, customDataCount=0..16, list)`；`Instance(id, transform, customFloatData: FloatArray)`；`transform` 引擎自动应用。
- 着色器节点：`ND_instancecustomdata`（index 0–15，`getInstanceCustomData(i/4)[i%4]`）、`ND_geometrymodifier_vertexshader` 的 `modelPositionOffset`、`ND_vertexindex`（顶点索引，morph 用）。
- 材质冷编：无异步/预编译入口；64 位哈希 Adreno 挂死；一份材质只能一个 Custom Function。
- 模拟器 adb：`docs/emulator/pico-sdk/platform-tools/adb.exe`；调试通道 8766（`tools/debug/send-command.ps1`）；截图 `tools/emulator/shot.py`。
- 当前 app 状态：舱内，海王星轨道外（天体=15，离面 98.99 AU）；设备 `emulator-5554`。
- 截图盲区：5s 级过程（下降/换带）截图管道冻结（KB C93），逐帧连续只能落日志。

## 5. 卡点与绕过

（无）

## 6. 下一步

1. 联网调研：星际公民天体无缝登陆的最新公开实现（立方球四叉树 + morph 的具体工程细节），补进 R0 复审。
2. 产出 R0 复审结论（research-NN 记录 + 更新 v3 方案的优化点）。
3. 更新账本任务 → 开始 R1 MVP。

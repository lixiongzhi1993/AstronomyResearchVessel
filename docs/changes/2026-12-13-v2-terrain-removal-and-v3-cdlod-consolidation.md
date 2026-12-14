# 修改报告：删除 V2 多阶段地形残留，V3 单一树 CDLOD 成为唯一实现

- 日期：2026-12-13
- 触发：用户指令「将以上清单保存成文档，然后全量实时 V3 CDLOD 方案，由你自主迭代」
- 影响面：代码（`surface/` 大规模删除 + `tablet/` 等引用清理）· 设计 · 索引 · 结构预算

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 代码删除 | V2 多阶段地形（T0 假盘 → T1 球代理 → T2 壳带 → T3 瓦片槽 → T4 地表）30 个源文件 | 全部删除 | 2026-12-12 `seamless-landing-v3-single-tree-cdlod` 已宣布 v2 废弃 |
| 2 | 代码删除 | V2 地形专属测试 22 个 | 全部删除 | 被测类已删除 |
| 3 | 代码清理 | `PortholeEditorHost` 持有 V2 rig / 探针 / 接管闸 / 调试分支（import 696 / 字段 370 / 函数 535） | 清理到 import 684 / 字段 357 / 函数 530 | V3 `advanceCdlodTerrain` 已是唯一路径 |
| 4 | 代码清理 | `DebugSwitches` / `DebugCommand` / `DebugCommandParser` / `SurfaceWorldRig` / `SurfaceStage` 里的 V2 调试指令与空方法 | 删除 | 指令指向已删文件 |
| 5 | 结构预算 | `HostBudgetRules` 预算 696/370/535/43 | 下调到 684/357/530/43 | 棘轮只许下降 |
| 6 | 设计确认 | V2 相关设计文档仍挂「方案」状态 | 头部标注「已废弃，实现已删除」 | 代码已删，文档必须同步 |

## 2. 每条变更的展开

### 2.1 删除 V2 多阶段地形源文件（30 个）

- **原来的设计**：`seamless-landing-v2-bake-first.md` §4.2 的表示梯——T0 圆面假盘、T1 球面代理、
  T2 壳带、T3 瓦片槽（`TerrainStreamer` 流式建块 + `TerrainSeamStitch` CPU 缝合）、T4 地表 Stage，
  层间阈值切换 + 交叉渐隐。
- **新的设计**：V3 单一立方球四叉树（`surface/cdlod/` 6 文件：`CdlodSurfaceRig` / `CdlodSharedGrid` /
  `CdlodInstanceStreamer` / `CdlodNodeSelector` / `CdlodHeight` / `CdlodBandBudget`），
  一个 9×9 共享网格 + `MeshInstancesResource` 实例化，顶点着色器算高度 + morph 连续过渡。
- **为什么改**：v2 的表示梯在 2026-12-12 已被判定废弃（多阶段每个换人点都是边界条件），
  2026-12-13 起 `advanceTerrainBand` 已无条件转发 `advanceCdlodTerrain`，V2 全部成为死代码。
- **删除的 30 个源文件**：
  - `surface` 根 15 个：`HorizonGrid` / `HorizonMap` / `HorizonMapFrame` / `TerrainChunkMesh` /
    `TerrainLodPolicy` / `TerrainPath` / `TerrainRenderCompression` / `TerrainRingSwitch` /
    `TerrainSeamStitch` / `TerrainShell` / `TerrainSlotLifetime` / `TerrainSlotPlaceholder` /
    `TerrainStreamer` / `TerrainTakeoverGate` / `TerrainTakeoverLatch`
  - `surface/adapter` 8 个：`BakedHorizonShadowSource` / `DisabledHorizonShadowSource` /
    `HorizonShadowControls` / `HorizonShadowSource` / `TerrainMeshPool` / `TerrainShellAdapter` /
    `TerrainShellLayer` / `TerrainSurfaceRig`
  - `surface/gpu` 3 个：`DetailTextureFrame` / `HorizonUvBasis` / `TerrainChunkShaderParams`
  - `surface/tiled` 3 个：`TileBudget` / `TileResidency` / `TiledTerrainPlanner`
  - `debug/probe/surface` 1 个：`TerrainStreamProbe`
  - `tablet` 2 个：`TerrainLayerProbe` / `TerrainTakeoverWait`
- **没覆盖的**：`TerrainChunkKey` / `gpu/TerrainChunkDetailFrame` / `gpu/PaletteColor`（在
  `PlanetSurfaceRecipe.kt`）/ `SurfaceFrame` / `SurfaceDrawDistance` / `SurfaceSkyDistance` /
  `AtmosphereLayerFade` / `GroundSkyPalette` / `ShipLamp` / `LimbHaloGeometry` /
  `adapter/TerrainLimbHaloLayer` / `SurfaceBand*` / `CrossBandFade` / `RingProxy` / `SphereProxy` /
  `T2TakeoverGate` / `MillimeterTier` 等**保留**——它们要么被 V3 `cdlod/` 直接依赖，要么属于
  T1 球面代理 / T2 窗面路径（未废弃），要么是共享高度场基础层（`TerrainHeightField`）。

### 2.2 删除 V2 地形测试（22 个）

- 被测类已删，测试失去意义。删除 `surface` 根 14 个（`TerrainSeamStitchTest` / `TerrainShellTest` /
  `TerrainStreamerTest` / `TerrainRingSwitchTest` / `TerrainChunkMeshTest` / `TerrainChunkPlanTest` /
  `TerrainChunkSeaSurfaceTest` / `TerrainDetailTextureShaderTest` / `TerrainSlotLifetimeTest` /
  `TerrainSlotPlaceholderTest` / `TerrainTakeoverGateTest` / `TerrainTakeoverLatchTest` /
  `ChunkBuildBudgetTest` / `HorizonMapTest`）、`gpu` 2 个、`tiled` 6 个。
- **保留**：`ShipLampTest`（重写为对 `cdlodVertex.glsl` / `CdlodVertexScene.usda` /
  `CdlodSurfaceRig.kt` 的一致性锁）、`SurfaceAmbientLightTest` / `GroundShadowTest` /
  `AtmosphereLayerFadeTest` / `LimbHaloGeometryTest` / `cdlod/*` 等共享 / V3 / CDLOD 测试。

### 2.3 清理 `PortholeEditorHost` 的 V2 引用

- **原来的实现**：组合根持有 `terrainSurfaceRig` / `terrainSurfaceRigBuildScope` /
  `terrainSurfaceRigBodyLabel` / `terrainSurfaceRigPath` / `terrainSurfaceRigSunDirection` /
  `terrainHorizon*` / `terrainStreamProbe*` 等 13 个可变字段，以及 `terrainRigOrCreate` /
  `terrainHorizonSource` / `terrainPinningLine` / `setTerrainHorizonLine` / `terrainHorizonLine`
  等函数，还有 `SetTerrainReliefDepth` / `SetShipLampGain` / `SetTerrainPath` /
  `SetTerrainEdgeBand` / `SetTerrainSeamStitch` / `SetTerrainDetailTextureMix` /
  `SetTerrainDetailMacroStrength` 等调试命令分支。
- **新的实现**：`advanceCdlodTerrain`（`advanceTerrainBand` 顶部无条件走它）是唯一地形入口，
  只依赖 `cdlodSurfaceRig`（`surface/cdlod/adapter/CdlodSurfaceRig`）与共享高度场
  `terrainFieldOf` / `terrainPlacementViewpointM` / `currentEyePositionM`。
- **为什么改**：V2 rig 的 `reset / dispose / setOwnershipActive(false) / describe /
  visibleSlotCount / apertureContentReady` 等只在 V2 槽位流里被调用，V3 的 `CdlodSurfaceRig`
  用 `setOwnershipActive(false)` 原子切可见性，接管门 / 闩 / 等待（`TerrainTakeoverGate` /
  `TerrainTakeoverLatch` / `TerrainTakeoverWait`）整套都不再需要。
- **影响**：`dropSurfaceOwnership` / `destroySurfaceWorld` / `probeSurfaceFrame` /
  `advanceTerrainBand` / `resetLandingState` 里对 `terrainTakeoverWait.reset()` /
  `terrainTakeoverLatch.reset()` / `terrainSurfaceRig` 的调用全部删除；结构预算下调（见 2.5）。

### 2.4 清理 V2 调试指令与空方法

- `DebugSwitches` 删 `terrainPath`（`TILED` / `RING_BAND` 死代码）与 `terrainEdgeBand` 相关，
  并清掉残留的 `[terrainPath]` KDoc 链接。
- `DebugCommand` / `DebugCommandParser` 删 `SetTerrainPath` / `SetTerrainEdgeBand` /
  `SetTerrainSeamStitch` / `SetTerrainReliefDepth` / `SetTerrainDetailTextureMix` /
  `SetTerrainDetailMacroStrength` / `SetShipLampGain` 的**定义、序列化与解析分支**（`terrain path` /
  `terrain edges` / `terrain seam` 子指令 + `parseSurfaceRelief` / `parseSurfaceTexture` /
  `parseSurfaceMacro` / `parseSurfaceLamp` 四个方法 + `surface` 帮助文本里的对应行）。
- `SurfaceWorldRig` 删 `applyReliefDepthScale` / `applyDetailTextureMix` / `applyTerrainEdgeBand` /
  `applyTerrainSeamStitch` / `applyDetailMacroStrength` / `applyShipLamp` **六个**空方法。
- `SurfaceStage` / `PortholeEditorHost` 删对应的 `when` 分支（各 6–7 个"随 V2 废弃"提示分支）。
- `DebugCommandSurfaceReliefParseTest` 删除（测的是已删的 `SetTerrainReliefDepth` 解析）。
- **保留**：`SetTerrainRelief`（高度场途径，CDLOD 用）、`TerrainStatus`（已改 CDLOD 读数）、
  `ShowMillimeterTier`（毫米档调试，与 V2 无关）。

### 2.5 结构预算棘轮下调

- `HostBudgetRules` 里 `PortholeEditorHost.kt` 的 shape 从 `696 / 370 / 535 / 43` 下调到
  `684 / 357 / 530 / 43`（import −12 / 可变字段 −13 / 函数 −5 / 一级包 0）。
- 一级包不变的原因：删除的 import 都落在 `surface` / `debug` 两个仍在用的一级包下
  （`tiled` 是 `surface` 的子包，不计入一级包口径）。

### 2.6 帧阶段表同步

- V2 槽位池预热的 `ST/terrainPrewarm` 阶段（`frame/FrameStage`）已随 V2 删除；
  `FrameStageOrderTest` 重新对齐后通过。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/plans/2026-12-13-v2-terrain-removal-plan.md` | 新建：V2 删除清单 + 保留清单 + 执行顺序（T1 产物） |
| `docs/design/t3-terrain-implementation-plan.md` | 头部标注「已废弃，实现已删除」 |
| `docs/design/tiled-terrain-path.md` | 头部标注「已废弃，实现已删除」 |
| `docs/design/terrain-lod-streaming-research.md` | 头部标注「适用路径已废弃」 |
| `docs/design/terrain-horizon-shadow.md` | 头部标注「已废弃，HorizonMap 实现已删除」 |
| `docs/design/landing-and-terrain.md` | 头部加指针：V2 多阶段部分已被 v3 取代、实现已删除 |
| `docs/changes/README.md` | 加索引行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `.\gradlew.bat :app:compileDebugKotlin` | 0 错误 | `模拟器已验证`（JVM 编译） |
| `.\gradlew.bat :app:testDebugUnitTest` | 6849 例全绿（含 `HostBudgetTest` 棘轮、`FrameStageOrderTest` 帧序、`ShipLampTest` 重写后一致性锁） | `模拟器已验证` |
| `python tools/index/build_index.py --check` | 退出码 0 | `模拟器已验证` |
| 真机 V3 路径回归（R4） | 未跑 | `未验证`（需真机授权） |

## 5. 未决问题

- 删除 V2 后，V3 单一树在真机上的端到端（R4：顶点噪声冷编 / 帧时、碰撞偏差、9×9 密度最优性）
  仍需一次真机授权复测，与 `seamless-landing-v3-continuous-cdlod.md` 的 R4 口径一致。
- `docs/design/landing-and-terrain.md` 等主设计文档里仍可能残留对已删 V2 类名的引用，
  本轮只在头部加指针、未逐章改写（文档债，后续「整理项目」时统一清）。

# 计划：删除 V2 多阶段地形、固化 V3 单一 CDLOD

- 日期：2026-12-13
- 触发：用户指令「全量实施 V3 CDLOD 方案，由你自主迭代」
- 影响面：代码（`surface/` 包大规模删除 + `tablet/PortholeEditorHost.kt` 等引用清理）· 文档 · 索引

## 0. 背景与目标

V2 多阶段地形（T0 disc impostor → T1 sphere proxy → T2 shell band → T3 tiled terrain chunks
→ T4 surface stage）已废弃。新路径是 `surface/cdlod/`（6 文件，`CdlodSurfaceRig` 等），
`PortholeEditorHost.advanceTerrainBand` 已无条件转发到 `advanceCdlodTerrain`，`DebugSwitches`
中的 `cdlodEnabled` 开关已不存在，V2 的 `terrainPath`（TILED/RING_BAND）是残留死代码。

目标：删除 V2 多阶段地形的全部残留代码与测试，让 V3 CDLOD 成为唯一实现。

## 1. 可删文件清单（纯 V2 专属）

> 每项附证据（谁 import 了它）。删除前必须先清理引用方。

### 1.1 多阶段地形 rig 簇
- `surface/adapter/TerrainSurfaceRig.kt` — 仅 `PortholeEditorHost.kt` import；渲染已停用，只剩 reset/dispose/setOwnershipActive(false)/describe/visibleSlotCount/apertureContentReady/attachedWorldEntity + 调试命令。**删除前必须先清 PortholeEditorHost 引用。**
- `surface/TerrainShell.kt` — 仅 `adapter/TerrainShellLayer.kt` import。
- `surface/adapter/TerrainShellLayer.kt` — 仅 `TerrainSurfaceRig.kt` 构造。
- `surface/adapter/TerrainShellAdapter.kt` — 全仓库无 import（已死）。
- `surface/adapter/TerrainMeshPool.kt` — `TerrainSurfaceRig.kt` + `debug/probe/surface/TerrainStreamProbe.kt`。

### 1.2 流式 / 块 / 缝合 / 环 / 槽
- `surface/TerrainStreamer.kt` — `PortholeEditorHost.kt`（仅调试命令引用 DEFAULT_SLOT_CAPACITY）+ `TerrainSurfaceRig.kt` + `TerrainStreamProbe.kt`。
- `surface/TerrainChunkMesh.kt` — V2 CPU 块网格（`TerrainSeamStitch.plan` 引用），仅 V2 簇使用。
- `surface/TerrainSeamStitch.kt` — `TerrainSurfaceRig.kt` + 调试命令 `SetTerrainSeamStitch`（DebugCommand/DebugCommandParser/SurfaceStage/SurfaceWorldRig.applyTerrainSeamStitch）。
- `surface/TerrainRingSwitch.kt` — 仅 `TerrainStreamer.kt`。
- `surface/TerrainSlotPlaceholder.kt` — 仅 `TerrainSurfaceRig.kt`。
- `surface/TerrainSlotLifetime.kt` — 仅 `TerrainSurfaceRig.kt`。
- `surface/TerrainRenderCompression.kt` — 仅 `TerrainSurfaceRig.kt`（SurfaceDrawDistance/LimbHaloGeometry 仅注释提及）。

### 1.3 接管闸 / LOD / 画色 / 路径
- `surface/TerrainTakeoverGate.kt` — `TerrainSurfaceRig.kt` + `PortholeEditorHost.kt`（import 已死，仅注释）。
- `surface/TerrainLodPolicy.kt` — `TerrainSurfaceRig.kt` + `TerrainStreamProbe.kt` + `TerrainStreamer.kt`。
- `surface/gpu/TerrainChunkShaderParams.kt` — `TerrainSurfaceRig.kt` + `TerrainMeshPool.kt`（PaletteColor 本身保留）。
- `surface/TerrainPath.kt` — `PortholeEditorHost.kt`（调试命令 SetTerrainPath）+ `DebugSwitches.kt` + `TerrainSurfaceRig.kt`。
- `surface/MillimeterTier.kt` — 与 TerrainLodPolicy/TerrainStreamer 的"毫米级常驻"配套，仅 V2 簇使用（待确认后删）。

### 1.4 tiled 瓦片流
- `surface/tiled/TiledTerrainPlanner.kt` — 仅 `TerrainSurfaceRig.kt`（+ 多个测试）。
- `surface/tiled/TileResidency.kt` — 仅 `TerrainSurfaceRig.kt`。
- `surface/tiled/TileBudget.kt` — `TerrainSurfaceRig.kt` + `PortholeEditorHost.kt`（仅调试命令引用 SLOT_CAPACITY_TARGET）。
- `surface/tiled/TileAdjacency.kt` — 仅 `TerrainSurfaceRig.kt`（依赖 TerrainChunkKey，保留后者）。

### 1.5 地平线阴影（T3 烘焙，CDLOD 路径不用）
- `surface/HorizonGrid.kt` — 仅 `adapter/BakedHorizonShadowSource.kt`。
- `surface/adapter/HorizonShadowSource.kt` — `PortholeEditorHost.kt`。
- `surface/adapter/BakedHorizonShadowSource.kt` — `PortholeEditorHost.kt`。
- `surface/adapter/HorizonShadowControls.kt` — `PortholeEditorHost.kt`。
- `surface/adapter/DisabledHorizonShadowSource.kt` — `PortholeEditorHost.kt`。

### 1.6 接管等待 / 层探针（tablet 包）
- `tablet/TerrainTakeoverWait.kt` — 待确认：`dropSurfaceOwnership` 仍调 `terrainTakeoverWait.reset()`（V3 共用出口，倾向保留，见 §2）。
- `tablet/TerrainLayerProbe.kt` — `PortholeEditorHost.kt` 字段声明后 `.note` 全仓库无调用（注释明说"只服务 v2 瓦片流路径"）。

## 2. 必须保留清单（V3 CDLOD 直接/传递依赖）

### 2.1 cdlod/ 目录直接 import 的 surface 类型
| cdlod 文件 | import 的 surface 类型 |
| --- | --- |
| `adapter/CdlodSurfaceRig.kt` | AtmosphereLayerFade, GroundSkyPalette, ShipLamp, SurfaceFrame, adapter/TerrainLimbHaloLayer, gpu/PaletteColor, cdlod/* |
| `CdlodNodeSelector.kt` | TerrainChunkKey |
| `CdlodSharedGrid.kt` | TerrainChunkKey |
| `CdlodInstanceStreamer.kt` | TerrainChunkKey, gpu/TerrainChunkDetailFrame |
| `CdlodHeight.kt` | （无，委托 celestial.noise.TcHashU32） |
| `CdlodBandBudget.kt` | （无，委托 TcHashU32） |

### 2.2 必须保留（cdlod 直接依赖）
1. `SurfaceFrame`（根）
2. `TerrainChunkKey`（根）
3. `AtmosphereLayerFade`（根）
4. `GroundSkyPalette`（根）
5. `ShipLamp`（根）
6. `adapter/TerrainLimbHaloLayer`
7. `gpu/TerrainChunkDetailFrame`
8. `gpu/PaletteColor`（定义在 `gpu/PlanetSurfaceRecipe.kt`，故 PlanetSurfaceRecipe.kt 保留）

### 2.3 传递依赖必须保留
9. `LimbHaloGeometry`（根）← TerrainLimbHaloLayer

### 2.4 V3 路径 advanceCdlodTerrain 额外直接依赖
- `TerrainHeightField`（terrainFieldOf 返回值 + contactHeightM）
- `SurfaceDrawDistance`（horizonReachM）、`SurfaceSkyDistance`（layerRadiusM）
- `AtmosphereSky`（sunUp）、`SunDisk`（brightness）
- `GroundSkyPalette` / `groundSkyLook`、`terrainPlacementViewpointM`
- `tablet/SurfaceBandAssembly` / `tablet/SurfaceBandGeometry`
- `TerrainTakeoverLatch`、`tablet/TerrainTakeoverWait`（dropSurfaceOwnership 共用出口）

## 3. PortholeEditorHost 高度场方法归属结论

`terrainFieldOf` / `terrainFieldCached` / `terrainFieldsByPlanetName` **被 V3 `advanceCdlodTerrain` 使用，不是 V2 专属，必须保留。**

证据（`advanceCdlodTerrain`，PortholeEditorHost.kt:23420-23423）：
```kotlin
val heightField = when {
    planet != null -> terrainFieldOf(planet)
    moon != null -> terrainFieldOf(system.id, moon)
    else -> null
}
```
三者还被大量非地形渲染功能使用（contactHeightAt、gasDeckTopAltitudeM、出舱交接、着陆、月球接触高），是共享高度场缓存基础层。

## 4. 可删测试清单（纯 V2）

- `TerrainSeamStitchTest.kt`、`TerrainShellTest.kt`、`TerrainStreamerTest.kt`、`TerrainRingSwitchTest.kt`
- `TerrainSlotPlaceholderTest.kt`、`TerrainSlotLifetimeTest.kt`、`TerrainTakeoverGateTest.kt`
- `TerrainSeamPlanBudgetTest.kt`、`ScratchSeamPullAnalysis.kt`、`ScratchSeamRefreshCost.kt`、`ScratchSeamGapAndHoleAnalysis.kt`
- `tiled/TiledTerrainPlannerTest.kt`、`tiled/TileResidencyTest.kt`、`tiled/TileAdjacencyTest.kt`、`tiled/TiledStreamSimulationTest.kt`、`tiled/TiledSeamDepthTest.kt`、`tiled/TiledAltitudeProbe.kt`
- `gpu/TerrainChunkShaderParamsTest.kt`

### 保留测试（共享/CDLOD/V3）
- `cdlod/*`（7 个）、`SurfaceDrawDistanceTest`、`SurfaceSkyDistanceTest`、`SurfaceAmbientLightTest`、
  `GroundShadowTest`、`ShipLampTest`、`SurfaceContactTest`、`AtmosphereLayerFadeTest`、
  `LimbHaloGeometryTest`、`TerrainTakeoverLatchTest`、`TerrainPlacementViewpointTest`、
  `SurfaceGatePlacementTest`、`VehicleSummonPlacementTest`、`SurfaceViewRasterizerTest`、
  `SurfaceViewSliceBudgetTest`、云/天空/大气全系列、气巨/画色/图集系列。

## 5. 执行顺序（先清引用，再删文件）

1. 保存本清单文档（本文件）。
2. 调研 `PortholeEditorHost.kt` 全部 V2 引用点，定精确删除方案。
3. 清理引用方：`PortholeEditorHost.kt`、`DebugSwitches.kt`、`DebugCommand.kt`、`DebugCommandParser.kt`、
   `SurfaceWorldRig.kt`、`SurfaceStage.kt`、`debug/probe/surface/TerrainStreamProbe.kt`、`TerrainChunkShaderProbe.kt` 等。
4. 删除纯 V2 专属源文件。
5. 删除 V2 专属测试文件。
6. 编译 + 全量单测验证。
7. 写 `docs/changes/` 修改报告 + 同步设计文档 + 维护索引。

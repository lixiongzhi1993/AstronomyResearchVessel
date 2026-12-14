# 上下文检查点 C1：T2调研完成：V2删除范围与引用清理点

- 时间：2026-12-13 09:59:48
- 触发原因：threshold
- 运行目标：全量实施 V3 CDLOD 方案：删除 V2 多阶段地形残留代码，固化 V3 单一树为唯一路径

## 1. 当前计划与状态

| ID | 优先 | 状态 | 任务 |
| --- | --- | --- | --- |
| T1 | P1 | done | 保存 V2 删除清单文档（docs/plans/2026-12-13-v2-terrain-removal-plan.md） |
| T2 | P1 | doing→即将done | 调研 PortholeEditorHost 全部 V2 引用点 |
| T3 | P1 | todo | 清理 PortholeEditorHost 的 V2 残留引用 |
| T4 | P1 | todo | 清理 DebugSwitches/DebugCommand/SurfaceWorldRig/SurfaceStage/调试探针 的 V2 引用 |
| T5 | P1 | todo | 删除纯 V2 专属 surface 源文件 |
| T6 | P1 | todo | 删除 V2 专属测试文件 |
| T7 | P1 | todo | 编译 + 全量单测验证 |
| T8 | P1 | todo | 写 docs/changes 修改报告 + 同步设计文档 + 维护索引 |

## 2. 已完成的工作（含证据）

- T1 done：清单文档 `docs/plans/2026-12-13-v2-terrain-removal-plan.md` 已落盘（四节清单 + 执行顺序）。
- T2 调研完成：全部 V2 引用点已定位（见 §4 不可丢的事实）。
- 确认 V3 已接管：`PortholeEditorHost.advanceTerrainBand`（~23338）无条件转发 `advanceCdlodTerrain`；
  `DebugSwitches` 无 `cdlodEnabled` 开关；`terrainPath` 是残留死代码。

## 3. 关键决策与依据

- 删除策略 = **先清引用，再删文件**（否则编译失败）。
- `MillimeterTier` **保留**（被 PortholeVisual/SettingsTablet/PortholeEditorHost 毫米档调试命令用，与 V2 无关）。
- `TerrainTakeoverLatch` / `TerrainTakeoverWait`（tablet）**保留**（advanceCdlodTerrain 与 dropSurfaceOwnership 共用出口调 reset）。
- `TerrainLayerProbe`（tablet）**可删**（.note 全仓库无调用）。
- 调试探针：仅 `TerrainStreamProbe` 依赖 V2（可删）；`TerrainChunkShaderProbe`/`TerrainMeshBudgetProbe`/`VertexStageProbe`/`VertexTextureProbe`/`SurfaceShaderProbe`/`DepthPrecisionModel`/`DepthPrecisionChart`/`CdlodShaderBench`/`ShaderCompileLadder`/`SurfaceSunPhase`/`InstanceCustomDataProbe`/`PlanetSurfaceGpuProbe` **保留**（不 import V2 surface 类）。
- DebugCommand 删除：`SetTerrainPath`/`SetTerrainEdgeBand`/`SetTerrainSeamStitch`/`SetTerrainReliefDepth`/`SetTerrainDetailTextureMix`/`SetTerrainDetailMacroStrength`/`SetShipLampGain`；保留：`SetTerrainRelief`（高度场途径，CDLOD 用）/`TerrainStatus`（已改 CDLOD 读数）/`ShowMillimeterTier`。
- `CrossBandFade`/`RingProxy`/`RingProxyAdapter`/`SurfaceBandBodyFrame`/`SurfaceBand`/`T2TakeoverGate`/`SphereProxy` **保留**（T1 球面代理/T2 窗面路径未废弃）。

## 4. 不可丢的事实

**待删 V2 源文件清单（完整）：**
- surface 根：`TerrainStreamer`(含 StreamState/Request/Tick/SlotTask)、`TerrainShell`、`TerrainSeamStitch`(含 TerrainSeamPlanner/ChunkEdgeChords)、`TerrainChunkMesh`(含 ChunkMesh/TerrainChunkMeshBuilder)、`TerrainRingSwitch`、`TerrainSlotPlaceholder`、`TerrainSlotLifetime`、`TerrainRenderCompression`、`TerrainTakeoverGate`、`TerrainLodPolicy`(含 RankedTerrainChunk)、`TerrainPath`、`HorizonGrid`、`HorizonMap`、`HorizonMapFrame`
- surface/adapter：`TerrainSurfaceRig`、`TerrainShellLayer`、`TerrainShellAdapter`、`TerrainMeshPool`(含 chunkMeshModel)、`HorizonShadowSource`、`BakedHorizonShadowSource`、`HorizonShadowControls`、`DisabledHorizonShadowSource`
- surface/tiled：全部 4 个（`TiledTerrainPlanner`/`TileResidency`/`TileBudget`/`TileAdjacency`）
- surface/gpu：`TerrainChunkShaderParams`、`DetailTextureFrame`、`HorizonUvBasis`
- tablet：`TerrainLayerProbe.kt`
- debug/probe/surface：`TerrainStreamProbe.kt`

**必须保留（cdlod/V3/共享）：** TerrainChunkKey、gpu/TerrainChunkDetailFrame、gpu/PaletteColor(在 PlanetSurfaceRecipe.kt)、SurfaceFrame、SurfaceDrawDistance、SurfaceSkyDistance、AtmosphereLayerFade、GroundSkyPalette、ShipLamp、LimbHaloGeometry、adapter/TerrainLimbHaloLayer、TerrainHeightField、AtmosphereSky、SunDisk、SurfaceBand*、SurfaceBandBodyFrame、tablet/SurfaceBandAssembly、tablet/SurfaceBandGeometry、TerrainTakeoverLatch、tablet/TerrainTakeoverWait、MillimeterTier、CrossBandFade、RingProxy、T2TakeoverGate、SphereProxy、Cloud*、AerialPerspective、AtmosphericSky、SurfaceSky、TerrainSurfacePainter、PlanetSurfaceView、HorizonUvBasis 的删除不牵连 HorizonMap 以外。

**PortholeEditorHost.kt 待清理 import（行号近似）：**
107 TerrainPath、108 TerrainStreamer、110 TileBudget、118 TerrainTakeoverGate、120 BakedHorizonShadowSource、121 DisabledHorizonShadowSource、125 HorizonShadowControls、126 HorizonShadowSource、127 TerrainSurfaceRig、428 TerrainStreamProbe。

**PortholeEditorHost.kt 待清理字段/调用：**
- 字段：terrainSurfaceRig(1328)、terrainSurfaceRigBuildScope(1331)、terrainSurfaceRigBodyLabel(1803)、terrainSurfaceRigPath(1811)、terrainSurfaceRigSunDirection(1862)、terrainStreamProbe(1314)/terrainStreamProbeContent(1317)/terrainStreamProbeScope(1320)、terrainHorizonControls(1780)/terrainHorizonBakedSource(1783)/terrainHorizonScope、terrainLayerProbe(1246)。
- 方法：terrainHorizonSource()(1794)。
- 调试命令分支（~9640-9830）：SetTerrainReliefDepth/SetShipLampGain/SetTerrainPath/SetTerrainEdgeBand/SetTerrainSeamStitch 已返回"废弃提示"字符串，需删这些 when 分支。
- dropSurfaceOwnership(~23033)：`val rig = terrainSurfaceRig; rig?.reset(); rig?.setOwnershipActive(false)` 需删，保留 cdlodSurfaceRig。
- destroySurfaceWorld(~23190)：terrainSurfaceRig 置空/dispose 需删，保留 cdlodSurfaceRig。
- probeSurfaceFrame(~23250)：terrainSurfaceRig 泄漏检查需删。
- advanceTerrainBand(~23348)：`terrainSurfaceRig?.setOwnershipActive(false)` 需删。
- 其它 rig 引用：~4116 describe、~4183 apertureContentReady、~4393/4406 describe/attachedWorldEntity、~22889 visibleSlotCount、~25643 horizonReadout。

**其它文件待清理：**
- `DebugSwitches.kt`：`terrainPath: TerrainPath`(71)、import TerrainPath(7)、terrainEdgeBand 相关。
- `DebugCommand.kt`：SetTerrainPath/SetTerrainEdgeBand/SetTerrainSeamStitch/SetTerrainReliefDepth/SetTerrainDetailTextureMix/SetTerrainDetailMacroStrength/SetShipLampGain 定义 + 序列化(3313-3325)。
- `DebugCommandParser.kt`：对应解析分支(1085-1110、4572-4694)。
- `SurfaceWorldRig.kt`：applyReliefDepthScale/applyDetailTextureMix/applyTerrainSeamStitch/applyDetailMacroStrength/applyShipLamp 五个空方法(2920-2930)。
- `SurfaceStage.kt`：SetTerrainSeamStitch 分支(~1018)。
- `UniverseStage.kt`：需确认是否 import V2（之前 grep 未见 V2 import，但引用了 TerrainChunkShaderProbe 等保留探针）。

**待删测试文件：**
TerrainSeamStitchTest、TerrainShellTest、TerrainStreamerTest、TerrainRingSwitchTest、TerrainSlotPlaceholderTest、TerrainSlotLifetimeTest、TerrainTakeoverGateTest、TerrainSeamPlanBudgetTest、ScratchSeamPullAnalysis、ScratchSeamRefreshCost、ScratchSeamGapAndHoleAnalysis、tiled/TiledTerrainPlannerTest、tiled/TileResidencyTest、tiled/TileAdjacencyTest、tiled/TiledStreamSimulationTest、tiled/TiledSeamDepthTest、tiled/TiledAltitudeProbe、gpu/TerrainChunkShaderParamsTest。

## 5. 卡点与绕过

无。删除范围与引用点已全部定位。

## 6. 下一步

1. T3：清理 PortholeEditorHost.kt（import + 字段 + 调试命令分支 + dropSurfaceOwnership/destroySurfaceWorld/probeSurfaceFrame/advanceTerrainBand + 零散 rig 引用）。
2. T4：清理 DebugSwitches/DebugCommand/DebugCommandParser/SurfaceWorldRig/SurfaceStage。
3. T5：删除 V2 源文件 + TerrainStreamProbe + TerrainLayerProbe。

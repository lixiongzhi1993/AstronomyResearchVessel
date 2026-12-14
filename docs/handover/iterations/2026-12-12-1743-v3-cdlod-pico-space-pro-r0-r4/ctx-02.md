# 上下文检查点 C2：R2 频带分解实施（R2-A/B/C 完成，R2-D/E 待做）

- 时间：2026-12-12（R2 中段）
- 触发原因：已读 >8 大文件，切换大主题（R2 顶点段 → 片元/烘焙）
- 运行目标：无缝登陆 v3 单树 CDLOD，自主迭代完整实施（R0→R4）

## 1. 当前计划与状态

账本：`docs/handover/iterations/2026-12-12-1743-v3-cdlod-pico-space-pro-r0-r4/state.json`

| 任务 | 状态 | 说明 |
| --- | --- | --- |
| T1 R0 复审 | done | 官方资料 + 星际公民目标复审完成 |
| T2 R1 单一树 MVP | done | 模拟器验证（116→417 实例，1 draw call） |
| T3 R2 频带分解 + 材质 | doing | **R2-A/B/C 完成，R2-D/E/F 待做** |
| T4 R3 大气 + 预加载 | todo | |
| T5 R4 真机全流程 | todo | |

R2 细分进度：
- R2-A 统一 32 位中频高度（`TcHashU32.kt` + `CdlodHeight.kt`）**done**
- R2-B CPU 碰撞链迁移（`SurfaceTerrain.heightMeters` 顶点段走 `TcHashU32`）**done**
- R2-C `cdlodVertex.glsl` 升级 9 段（27 octave）**done**，单测全绿
- R2-D 片元着色（光照 + 反照率 + 高频微法线）**待做**
- R2-E 低频烘焙（bands 0–2 → 512² 图集 + 顶点采样）**待做**
- R2-F 模拟器验证 + 构建部署 **待做**

## 2. 已完成的工作（含证据）

- R2-A/B/C 全链路 JVM 单测通过：`.\gradlew.bat :app:testDebugUnitTest` → BUILD SUCCESSFUL
  （`CdlodLowFreqAtlasTest`、`CdlodHeightTest`、`CdlodInstanceStreamerTest`、
  `CdlodInstanceCountProbeTest`、`CdlodNodeSelectorTest`、`CdlodSharedGridTest`、`SurfaceTerrainTest`）。
- R2-A：`celestial/noise/TcHashU32.kt`（32 位 `hashU32` 混洗 + `& 0xFFFFFF` + 3-octave fBm/ridged，
  归一化常数 FBM3_MEAN=0.43717607 / FBM3_SIGMA=0.11469925 / RIDGED3_MEAN=0.43616120 / RIDGED3_SIGMA=0.15880185）。
- R2-B：`SurfaceTerrain.kt` 顶点段 3–11 走 `TcHashU32.signedVertexNoise`；低频 0–2 走
  `lowFreqHeightMeters`（64 位 `ValueNoise3`，`BANDS[0..2]` 无足迹）；高频 12–14 走 `HIGH_BANDS`。
- R2-C：`cdlodVertex.glsl` 的 `cdHeight` = 9 段（95 km 山脊 → 1.8 m 土埂），频率/振幅/种子与
  `TcHashU32.VERTEX_BANDS` 逐位一致。
- 低频烘焙 CPU 侧已写：`surface/cdlod/CdlodLowFreqAtlas.kt`（`CdlodLowFreqBake.bake` 产出
  512² 六面图集，护边 `CubeSphereAtlas.TEXEL_PADDING=1`）。

## 3. 关键决策与依据

- **D1 高度来源已定 A（低频烘焙 + 中频顶点 + 高频片元）**，不改。依据：64 位 `ValueNoise3`
  （bands 0–2 用 `fnv1a64` + Double）在 Adreno 上挂死（BUG-0343），GLSL 只能跑 32 位
  `tcHashU32`；因此 bands 0–2 必须烘成贴图、GPU 采样，才能保留 64 位大陆轮廓并与 T2 壳
  同源（迁移到 32 位会改大陆形状、造成壳/地表换脸，属设计变更，不擅自做）。
- **R2-D 片元着色走「顶点写 color 通道 + 片元读 GeomColor」**，**不**走「合并 vertex+fragment
  进同一个 Custom Function」——后者 KB 06 §4.0.8 第 3 条明确**未验证**。顶点着色器第二个
  `out color3f` 输出 → `GeometryModifier.inputs:color` → 片元 `ND_geomcolor_color3` 读回，
  这是 §4.0.8 已验证路径。dFdx 片元法线留到 R2-D 第二阶段（若「合并」路径探针可行）。
- **R2-E 图集采样走「节点图造 UV + `ND_image_color3` 采样 + 采样值进 Custom Function 端口」**：
  Custom Function 无 sampler（KB §4.0.4.5 端口只有 float/float3/color3f），采样必须在节点图。
  UV 由 (face,u,v) 纯算术得：`u = u0 + i*step`（i=round(position.x*32+16)），
  `s = (face*514 + 1 + (u+1)/2*512)/3084`，`t = (1 + (v+1)/2*512)/514`（faceSize=512, pad=1）。
- 运行时贴图绑定：`material.setParameter("<image节点名>_file", TextureResource.create(bitmap))`
  （VertexTextureProbe P0 已验证）；节点输入可写 `setParameter("EastDot_in2", Vector3)`（P1 已验证）。

## 4. 不可丢的事实

- 权威方案：`docs/design/seamless-landing-v3-continuous-cdlod.md`；修改报告
  `docs/changes/2026-12-12-seamless-landing-v3-single-tree-cdlod.md`。
- 频带表：`SurfaceTerrain.BANDS`（15 段）；LOW=0..2（2800/900/360 km，6/5/4 oct，64 位）；
  VERTEX=3..11（95 km→1.8 m，9 段×3 oct，32 位）；HIGH=12..14（0.42/0.12/0.035 m，64 位）。
- 海平面：`SurfaceTerrain.seaLevelMeters = 0.55 * sqrt(ΣA²)`（材质 uniform，顶点着色器减）。
- 图集坐标（`CubeSphereAtlas`）：`uvOf(face, u01, v01, faceSize)`；
  `u01=(u+1)/2`；`faceWidth=faceSize+2`；atlasU=(face*faceWidth+1+u01*faceSize)/atlasWidth；
  atlasV=(1+v01*faceSize)/atlasHeight。`directionOfTexel` 是它的逆（烘焙用）。
- 材质参数命名：`CustomFunction_Default_7`=cameraBody、`Default_8`=radiusM（`CdlodSurfaceRig` 常量）。
- 共享网格顶点色已设白色（`Color4(1,1,1,1)`），`HAS_ATTRIBUTE_COLOR` 成立，color 通道可用。
- 材质路径：`CdlodVertexScene/Root/CdlodVertex/CdlodVertexMaterial`；bundle `asset://editor-asset.bundle`。
- 片元 magenta 占位：`UnlitSurface.inputs:color = (1,0,1)`（R1-C 探针标记色，R2-D 要替换）。
- 模拟器 adb：`docs/emulator/pico-sdk/platform-tools/adb.exe`；调试 8766；截图 `tools/emulator/shot.py`。
- 打包：`tools/bundle/pack_bundle.ps1`（或对应脚本，改动 `.usda`/`.glsl` 后要重打 + 重装 APK）。

## 5. 卡点与绕过

（无硬卡点。已识别的技术风险：① 图集 Float32 米 → RGBA8 编码精度；② 节点图 UV 与
Custom Function 的位对位；③ 「合并 vertex+fragment」未验证路径。都留有余量方案。）

## 6. 下一步（按优先级）

1. **R2-D 第一阶段**：`cdlodVertex.glsl` 加第二个 `out color3f`（高度分层 biome + 径向 Lambert
   光照），`CdlodVertexScene.usda` 接线 color→GeometryModifier.color、片元改 `ND_geomcolor_color3`，
   `CdlodSurfaceRig.kt` 加 `sunDir`/`seaLevel` uniform。→ 打包 + 模拟器截图验「不再 magenta」。
2. **R2-E**：图集 Bitmap 编码 + 节点图 UV/采样 + Custom Function 低高频输入端口。
3. **R2-F** 全链路模拟器验证。

# 上下文检查点 C3：R2-D 完成（顶点色链路已验证「不再品红」），R2-E 低频烘焙待做

- 时间：2026-12-12（R2 后段，21:10 后）
- 触发原因：主题切换（R2-D 片元着色验证完成 → R2-E 低频图集采样）
- 运行目标：无缝登陆 v3 单树 CDLOD，自主迭代完整实施（R0→R4）

## 1. 当前计划与状态

| 任务 | 状态 | 说明 |
| --- | --- | --- |
| T1 R0 复审 | done | |
| T2 R1 单一树 MVP | done | 116→417 实例，1 draw call |
| T3 R2 频带分解 | doing | **R2-A/B/C/D 完成，R2-E/F 待做** |
| T4 R3 大气+预加载 | todo | |
| T5 R4 真机全流程 | todo | |

R2 细分进度：
- R2-A 统一 32 位中频（`TcHashU32.kt` + `CdlodHeight.kt`）**done**
- R2-B CPU 碰撞链迁移（`SurfaceTerrain` 顶点段走 `TcHashU32`）**done**
- R2-C `cdlodVertex.glsl` 升级 9 段（27 octave）**done**
- R2-D 片元着色（高度分层反照率 + 径向 Lambert）**done（本检查点记录）**
- R2-E 低频烘焙（bands 0–2 → 512² 图集 + 顶点采样）**待做**
- R2-F 模拟器验证 + 构建部署 **待做**

## 2. 已完成的工作（含证据）

### R2-D 完成的证据（本检查点新增）

### 2.1 R2-D 第一阶段（代码，compileDebugKotlin 通过）

- `cdlodVertex.glsl`：加 `cdBiomeElevation(h)`（深水/浅水/沙滩/低地/山地/雪线 6 档
  `smoothstep`）+ 径向 Lambert `lit = albedo * (0.10 + 0.90 * ndl)`，函数签名加第二个
  `out vec4 color`。
- `CdlodVertexScene.usda`：`CustomFunction.outputs:Default_11`（color4f）→
  `GeometryModifier.inputs:color`；片元 `ND_geomcolor_color3`（index 0）→
  `UnlitSurface.inputs:color`；暴露参数 `CustomFunction_Default_9`（sunDir）。
- `CdlodSurfaceRig.kt`：加 `PARAM_SUN_DIR = "CustomFunction_Default_9"`，`update()` 里
  `setParameter` 写 `sunDirectionBody.toVector3()`。
- `PortholeEditorHost.kt`：`advanceCdlodTerrain` 里 `sunDirectionBody =
  surfaceBands.sunDirectionOf(geometry, cruiseStarDirection)` 并传给 `rig.update(...)`。

### 2.2 R2-D 第二阶段（打包 + 模拟器验证「不再品红」）

- 打包：`tools/asset/pack-shaders.ps1 -Scene CdlodVertex` → bundle 更新 2,031,887 字节；
  `.\gradlew.bat :app:assembleDebug` BUILD SUCCESSFUL；`adb install -r` Success。
- mtlx 编译产物已核对：`GeometryModifier.inputs:color = CustomFunction.outputs:Default_11`、
  `GeomColor(index 0) → UnlitSurface.inputs:color`、`ToVector3(Default_10) → modelPositionOffset`，
  节点图接线与预期一致。
- 模拟器验证：`surface cdlod rig on` + `land 300 2` →
  `CDLOD-RIG: attach 天体 seed=721619 半径=6371000m` + `实体已建（材质 CdlodVertexScene/.../CdlodVertexMaterial）`，
  `surface cdlod rig status` → **实例=395 可见=true**。
- 颜色取证（`tools/emulator/shot.py`，两张图）：
  - 夜面 `cdlod-r2d-1.png`：品红 0.01%（282 px）、绿 7.32%、蓝 3.69%。
  - 日面 `cdlod-r2d-day.png`（`sun phase 45`）：**品红 0.00%（0 px）**、绿 10.84%、
    蓝 15.24%、棕/褐 37.86%。
  - 空间分布图（M=品红/G=绿/B=蓝/T=棕）：**整幅无 M**，舷窗区域 B（海）/G（低地）与
    舱内 T（棕）清晰分离 ⇒ 顶点色 GeomColor 链路在跑，反照率按高度分层生效。
- uniform 写入：`CustomFunction_Default_7/8/9`（cameraBody/radiusM/sunDir）**无 setParameter 失败**。

## 3. 关键决策与依据（延续 C2，无新增决策）

- 顶点色链路走「顶点写 color + 片元 GeomColor 读回」（KB 06 §4.0.8 已验证路径），
  **不走**「合并 vertex+fragment 进同一 Custom Function」（未验证路径）。已验证成立。
- 法线用径向 dir（球面 Lambert）；dFdx 片元法线留 R2-D 第二阶段探针（受「一份材质一个
  Custom Function」限制），暂不做。

## 4. 不可丢的事实（延续 C2 + 新增）

- 打包脚本是 `tools/asset/pack-shaders.ps1`（不是 `tools/bundle/pack_bundle.ps1`，后者不存在）。
- `surface cdlod rig on|off|status`：开关/读数单一树 CDLOD；`status` 回报 `describe()`
  （实例数/天体/半径/可见/根变换）。
- `land <高> <行星序> [纬] [经]`：行星序与 `face body` 下标差 1，地球 `land` 序=2。
- `sun phase` 覆盖的是**旧 T3 地形路径**的太阳，CDLOD 的 `sunDir` 走
  `surfaceBands.sunDirectionOf`（真实几何 `body.sunDirectionStage`），**不受 sun phase 影响**。
- 顶点色链路前提：共享网格 `MeshModel.colors` 已设白色（`Color4(1,1,1,1)`），
  `HAS_ATTRIBUTE_COLOR` 成立（`CdlodSurfaceRig.buildSharedGridModel`）。
- 模拟器截图管道：`shot.py` 唯一入口；连拍/单帧均可；色值分析用 PIL。

## 5. 卡点与绕过

（无硬卡点。R2-E 已知技术风险，见下节。）

## 6. 下一步（R2-E 低频烘焙运行时接线）

1. **图集 Float32 → RGBA8 编码**：先查 KB 06 §4.0.10 `texture` 支持哪些格式；若只有
   ARGB_8888，则用「4 通道 fract 编码 Float32（含符号偏移）」或「R16F 若可用」，保证
   bands 0–2 高度（±10 km 量级）解码精度 < 数米。
2. **节点图 UV 算术 + 采样**：`CdlodVertexScene.usda` 加 `image` 节点（如 `LowFreqImage`）+
   从 (faceIndex,u0,v0,step,position) 造 UV 的算术节点，采样值进 Custom Function 新端口
   （`Default_10` 输入，接在 `sunDir` 之后）。
3. **顶点着色器**：`cdlodVertex` 加 `float lowFreq` 输入，`totalHeight = lowFreq + cdHeight(dir) − seaLevel`，
   反照率键改用 `totalHeight`（相对海平面）。
4. **运行时绑定**：`CdlodSurfaceRig` 里 `CdlodLowFreqBake.bake(SurfaceTerrain.lowFreqHeightMeters)`
   → 编码成 Bitmap → `material.setParameter("LowFreqImage_file", TextureResource.create(bitmap))`
   （VertexTextureProbe P0 已验证此入口；参数名是「image 节点名 + `_file`」）。
5. **R2-F** 全链路模拟器验证（含碰撞/渲染同源读数的抽样比对）。

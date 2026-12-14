# 上下文检查点 C4：R2 全部完成（R2-F 模拟器验证通过），R3 大气+预加载起步

- 时间：2026-12-12 23:55 后
- 触发原因：主题切换（R2 收尾 → R3 大气 + 预加载）
- 运行目标：无缝登陆 v3 单树 CDLOD，自主迭代完整实施（R0→R4）

## 1. 当前计划与状态

| 任务 | 状态 | 说明 |
| --- | --- | --- |
| T1 R0 复审 | done | |
| T2 R1 单一树 MVP | done | |
| T3 R2 频带分解 | **done** | A/B/C/D/F 完成；E 被 D1=Option C 取代 |
| T4 R3 大气+预加载 | doing | 本检查点起步 |
| T5 R4 真机全流程 | todo | |

## 2. 已完成的工作（含证据）

### R2-F 模拟器验证结论（本检查点新增）

- 命令链：`surface cdlod rig on` → `land 300 2` → `surface cdlod rig status`。
- attach：`天体 seed=721619 半径=6371000m 实例=375 可见=true`（地球，正确）。
- 12 段着色器已打包：`.CacheData/MaterialCache/CdlodVertexMaterial_*.mat`
  含全部 12 段常量（`2.2753572`…`3539444.44`），bundle 时间 23:50:34。
- 不再品红：连拍取证 `品红像素=0`（night/day/noon 三张），顶点色 GeomColor 链路跑通。
- 反照率分层：地形区域出现红/黄/绿/青（`cdBiomeElevation` 按高度生效），非纯灰。
- 冷编：352 ms（V3 预算 2 s），来自 R1 末实测。
- CPU/GPU 位对位：`CdlodVertexShaderParityTest` 锁死 12 段振幅/频率/归一化四常数/混洗常量。

### 遗留观察（不阻塞 R2 收尾，归 R3 处理）

- **灰白天空**：`advanceCdlodTerrain` 藏了 skyDome/cloudDome/airDome/sunDisk 后，
  窗外上半仍是灰白（150,150,150）。来源待查：疑似星空层在贴地带的渲染，或气辉残留。
  R3 大气散射壳会取代这段天空。
- **日面验证受限**：`sun phase` 对 CDLOD 的 sunDir **无影响**（实测 `sun phase 45`/`90`
  均值不变）。CDLOD sunDir 走 `surfaceBands.sunDirectionOf`（真实几何），
  sun phase 覆盖的 bodies 表没同步到 `advanceCdlodTerrain` 的 geometry.body。
  海陆分层在夜面暗光下不易读；不影响"不再品红 + 反照率有色"的核心结论。

## 3. 关键决策与依据

### R3 现状调研结论（本检查点新增）

### 3.1 预加载现状

- `ArrivalBodyPreload`（`universe/ArrivalBodyPreload.kt`）：跃迁抵达前后台生成行星系 + 天体列表，
  门 1 在 Ready/Failed 时放行。**已存在**。
- `LoadTimeEstimator`：按阶段自适应耗时估计（先验 8 s，窗口 5）。**已存在**。
- `ArrivalPreloadTimeout`：15 s 超时降级。**已存在**。
- **缺口**：现有预加载只生成"行星系 + 天体"，**不预热 CDLOD 地形资源**
  （`cdlodVertex` 材质 bundle + 共享 33×33 网格 + MeshInstancesResource）。
  CDLOD 资源在 `advanceCdlodTerrain` 第一次 `attach` 时才懒加载（`CdlodSurfaceRig.ensureResources`）。

### 3.2 大气现状

- 解析模型已存在：`SkyOptics`（臭氧/多次散射/阴天）、`AtmosphereSky`/`AtmosphericSky`（散射主模型）、
  `AerialPerspective`（空气透视）。
- GPU 穹顶已存在：`ShaderDomeGpu` + `SurfaceSkyScene`/`surfaceSky`（天空+云合成，12 端口），
  但它是**眼心穹顶**（跟着眼睛走），不是 R3 要的**天体心散射壳**（以天体为心）。
- `advanceCdlodTerrain` 里 `hideSkyDome()/hideAirDome()` 贴地段藏了眼心穹顶。

## 4. 不可丢的事实（延续 C3 + 新增）

- 打包脚本 `tools/asset/pack-shaders.ps1`；bundle 路径 `asset://editor-asset.bundle`。
- `surface cdlod rig on|off|status`、`land <高> <行星序> [纬] [经]`、`sun phase <度|auto>`。
- `sun phase` 对 CDLOD sunDir 无效（见上），取证别再用它改 CDLOD 的日面。
- CDLOD 资源懒加载入口 `CdlodSurfaceRig.ensureResources()` / `attach(body)`。
- 材质路径常量 `MATERIAL_PATH = "CdlodVertexScene/Root/CdlodVertex/CdlodVertexMaterial"`。

## 5. 卡点与绕过

（无硬卡点。已识别技术风险：① 天体心大气散射壳需新建着色器 + 节点图，走「一份材质一个
Custom Function」约束下的探针；② prewarm 需保证资源 `.toGlobal()` 钉成全局、防 Stage 切换
后 closed（BUG-0112 同机制）。都留有余量方案。）

## 6. 下一步

1. **预加载**（先做，独立且验收清晰）：给 `CdlodSurfaceRig` 加 `prewarm()`（提前加载
   共享网格 + 材质 bundle + 实例集合），在预加载链路里进 2° 前触发，日志 `PRELOAD:`。
2. **大气散射壳**（后做，涉及新着色器）：天体心壳 + Rayleigh/Mie + 临边，复用现有解析模型。

# T3 真几何地形：落地实施方案

> ⚠️ **2026-12-13 已废弃，实现已删除**。本文描述的 T3 真几何地形（瓦片槽流式建块 +
> `TerrainSeamStitch` CPU 缝合 + 地平线阴影）已由
> [`seamless-landing-v3-continuous-cdlod.md`](seamless-landing-v3-continuous-cdlod.md)
> 取代，相关源文件与测试已删除。保留本文与"多阶段"无关的结论。

- 状态：**方案（A/B/C/V3/M0–M3/D 第一档已落地，F1 / F2 已落地，G/H 待实施）**。2026-11-17 用户拍板走 T3 后制定；
  同日 08:35 按 R-T3-1 / R-T3-2 收紧（见 [修改报告](../changes/2026-11-17-celestial-3d-mesh-and-gpu-first.md)）；
  同日下午切片 F 方案经源码层调研后**修正**（见 [修改报告](../changes/2026-11-17-slice-f-mesh-surface-shader.md)）；
  同日傍晚 **F1 落地并模拟器验证**（片元 Lambert + 色板 + 距离雾出图，见 §6.6 / KB 06 §4.0.4.3）；
  同日夜间 **F2 落地并模拟器验证**（反照率细节 + 微法线 + 跨块连续，噪声坐标改「整数格号」方案，
  见 §6.6.2 / KB 06 §4.0.4.4 / [修改报告](../changes/2026-11-17-slice-f2-detail-frame.md)）
- 上位：[`landing-and-terrain.md`](landing-and-terrain.md) §0.1（**两条硬要求**）/ §4 / §5 / §6 / §8、[`ADR-0003`](../architecture/ADR-0003-space-scale-and-coordinates.md)、[`ADR-0022`](../architecture/ADR-0022-gpu-render-share-order.md)
- 触发缺陷：[`BUG-0123`](../bugs/BUG-0123-surface-dark-and-flat-when-grounded.md)（贴地发黑已修；贴地无细节 / 帧率由 T3 解决）
- 本轮已落地（纯逻辑，见 [修改报告](../changes/2026-11-17-t3-real-terrain-over-window-quad.md)）：`SurfaceFrame`（锚点系）、`TerrainLodPolicy`（环带选级）、`TerrainChunkKey.containing`（方向→块地址）、`TerrainChunkMeshBuilder`（625 顶点/块，含裙边）

---

## 0. 一句话结论

T3 不是"把窗面贴图换成网格"这么简单，它要**把窗外世界从 10 m 压缩天球改成"近处真实米制 + 远处按距离放粗糙"**，
并且从 2026-11-17 起多两条硬要求：**近域天体必须是真 3D 网格**（R-T3-1）、**渲染默认走 GPU**（R-T3-2）。

### 0.1 硬约束（违反任一条就不算 T3 完成）

| # | 约束 | 对应要求 | 判据 |
| --- | --- | --- | --- |
| 1 | 近域地表由 `ChunkMesh` 承担，**不允许**用窗面四边形 | R-T3-1 | 产品路径日志里不出现"曲壳带窗面" |
| 2 | 光照 / 水 / 大气 / 近处细节在**片元阶段** | R-T3-2 | 地形块材质是 `ShaderGraphMaterial`，不是顶点色 `UnlitMaterial` |
| 3 | **视距 ≥ 地平线距离 `sqrt(2Rh)`** 才允许进 T3，否则地平线外会露出天 | §2.2 | 9 m 悬停必须 ≥ 10.7 km；地形块边缘不得在天空里露边 |
| 4 | 顶点与片元坐标**必须锚点相对**（`|value| ≤ 4 km`） | ADR-0003 + §2.4 | 单测断言 + 着色器里不出现 `direction × (R/λ)` |
| 5 | 壳半径按 **40 km** 封顶（V3 已出结论：40 km 处深度量子 ~2 km，再远就只能靠分层） | ADR-0003 §5 + §6.4.1 | 产品代码里 `groundDrawDistanceM ≤ 40 km`；更远层次不写深度 |
| 6 | **可见极限分三段**：太空段守住 `spaceDrawDistanceM ≥ 1e12 m`；**表面接管带**内平滑过渡；地面段按地形精度缩水到 `groundDrawDistanceM = min(1.2 × sqrt(2Rh), 40 km)` | [修改报告](../changes/2026-11-17-space-vs-ground-draw-distance.md) §2.1 | 太空段不得因地形精度降低；接管带内 `t` 单调、无跳变；地面段 `≥ 1.2 × sqrt(2Rh)` 且 `≤ 40 km` |
| 7 | **表面天空必须随位置变化**（R-T3-4）：朝向 = `StageFromENU ∘ ENUFromBody ∘ BodyFromSky`，每帧转基；转角 = **表面角位移 `σ = s/R`**；无大气天体天空 = 参考天空球的半球（**不是纯黑**）；半球裁切仰角 ≥ −1.5° | [修改报告](../changes/2026-11-17-ground-sky-and-airless-stars.md) §2.1–§2.6 | 走 111.2 km（地球 1°）星空必须转 1°；地平线以下不得有星；接管带内 `t` 与可见极限共用 |

第 2 条的含义要说清：**宏观顶点位置仍在 CPU 生成**（平台无 compute / geometry shader，顶点纹理拾取未验证），
这不与"GPU 优先"冲突。GPU 承担的是**每个像素的成本**，CPU 承担的是**每个顶点一次的成本**。

---

## 1. 现状（全部实测 / 已拍板，方案不得违背）

### 1.1 Stage 布局（现行代码，实测）

| 量 | 值 | 出处 |
| --- | --- | --- |
| 天球半径 | **10 m** | `PORTHOLE_SKY_RADIUS_M = 10f` |
| 天球球心 | 窗面中心（`anchorWorldM`） | `PortholeSpace` |
| 眼睛到窗 | ~4.55 m（默认舷窗 1.2×0.8 m）/ ~3.19 m（3R 调试大窗） | 实测 |
| 背景闪光壳 | 0.92 × 10 = 9.2 m | `skyCoverRadiusM` |
| 天体球心最远 | 0.90 × 10 = 9 m | `SKY_BODY_DEPTH_FRACTION` |
| Portal 世界远平面 | **到 1e12 m（6.7 AU）仍画得出**，没找到开始被裁的距离 | KB C69 |
| 舷窗视野 | 半角 7.5° × 5.0°（默认窗） | 实测 |

### 1.2 数值精度（ADR-0003）

| 量 | 值 | 后果 |
| --- | --- | --- |
| Scene 坐标上限 | **\|pos\| ≤ 10 km**，超过视为缺陷 | 地形块必须用锚点相对坐标 |
| float32 在 10 km | 0.98 mm | XR 近距抖动临界 |
| float32 在 4 km（锚点重定距离） | **0.24–0.49 mm** | 锚点系的常用工作区间 |
| float32 在 763 m（近带首片） | 0.06 mm | 比人眼在 9 m 的分辨率（≈0.6 mm）细一个量级 |
| float32 在 60 km | 3.9 mm | 远景顶点可接受 |
| 体坐标（6371 km）直接给顶点 | ulp ≈ 0.5 m | **崩**，所以有锚点系；**float64 渲染无通道**（KB 06 §4.0.5） |
| 片元里出现 6.4e6 量级的几何量（`radiusM` / `eyeDistanceM` 参与求交） | 命中距离被量化到 ~0.5 m 一档 | **T3 足迹 1 m 时是缺陷**（半个纹素）⇒ 切片 F0，见 §6.6.1 |
| 深度缓冲 | **标准深度缓冲（非 reversed-Z），量子 `q ≈ z²/(n·2^24)`，`n ≈ 0.05–0.14 m`**；40 km 处 ~2 km，4.65 km 处 8–25 m，1 km 处 0.4–1 m，30 m 处 0.5 mm，10 m 处 28 µm（模拟器已验证） | 靠深度分前后的几何上限 40 km；毫米级只在 ≤ 30 m（§6.4.1） |

### 1.3 网格成本（S0 实测，模拟器，只有相对关系可信）

| 操作 | 耗时 | 结论 |
| --- | --- | --- |
| `createWithMeshModel` | **~0.66 s / 对象**（与顶点数无关，是对象成本） | 不能每块建、不能销毁重建 |
| `replaceWithMeshModel` | 9.29 ms / 625 顶点，≈ 11.5 ms / 千顶点 | 每帧预算 ≤ 700 顶点 = 1 块 625 顶点 |
| 8 × 5329 顶点连建 | 7.9 s | 必须预热，不能抵达时建 |

### 1.4 地形数据（已就位）

- 高度场 15 段频带：2 800 km → **0.035 m（草叶级，振幅 1.15 mm）**。
  数据本身是**厘米级特征、毫米级振幅**，没缺。
- 几何固定 `GEOMETRY_FOOTPRINT_M = 1.0`（碰撞/顶点采样），最细参与 1.8 m 波段。
- 网格 `GRID_QUADS = 24` ⇒ 625 顶点 / 1,152 三角形。
- LOD 级别：L19 块 19 m / 间距 0.79 m，L21 块 4.8 m，L23 块 1.2 m（间距 5 cm）。

---

## 2. 总体路径：八个切片

依赖关系：

```
切片 A（footprint 修复）        ✅ 已落地  ──┐
切片 B（片元锚点相对坐标）      ✅ 已落地  ──┤
切片 C（网格槽池 + Streamer）   ✅ 已落地（槽池 `surface pin` 设备回执 + 产品接线随 D 完成） ──┤
切片 V3（深度精度探针）       ✅ 已落地 2026-11-17（结论见 §6.4.1） ──┤→ 切片 D（扩壳 + ENU→Stage）
切片 D（扩壳 + ENU→Stage）      ✅ 第一档已落地（1 km 壳 + `terrainRoot` + 槽池接线，顶点色 `UnlitMaterial`）
切片 F（网格 GPU 着色）         🟢 F1 + F2 已落地（2026-11-17：片元光照/雾/色板 + 反照率细节/微法线/跨块连续）
切片 G（删四边形 + 视距判据） ⏳ 未开工  ──┤
切片 H（地面天空 + 半球裁切） 🟡 领域一半已落地（`AtmosphereSky` + 整球穹顶）；方向性辉光 / 太阳盘未做  ──┘（旋转部分依赖 D 的 ENU→Stage）
```

> **2026-11-18 环带参数修订（不属于任何切片，改的是 D 的常数）**：`RING_COUNT` 3 → 4、
> 槽位 24 → 36（= 环数 × 9）、雾饱和系数 3.0 → 1.5（整跨当半径是错的）。
> 结果：5 m 眼高覆盖 **487 m → 1948 m**、窗内地面占比 **25.5% → 50.3%**、
> `T3-DIAG` 从 `计划=24 丢=3` 变成 `计划=36 丢=0 … 雾饱和=1948m`。
> 见 [BUG-0125](../bugs/BUG-0125-terrain-band-coverage-half-of-fog.md)。

- **A / B / C / V3 / F 互不阻塞，可并行**；D 依赖 V3 的结论；G 依赖 D（要先有地形块可看）。
- 每一个切片都是"新增文件 + 组合根一行"（`modular-decoupling.mdc`），删掉不伤别的模块。

### 2.1 为什么要多出 F 与 G（2026-11-17 新增）

| 切片 | 为什么它必须是一个独立切片，不能塞进 D |
| --- | --- |
| **F（网格 GPU 着色）** | 它换的是**材质挂载对象**（四边形 → `ChunkMesh`），与 D 的"壳半径 + Transform"是两件独立可回滚的事。拆开之后，D 可以先用顶点色 `UnlitMaterial` 验几何对不对，F 再把着色接上 —— 否则一次改两样，画错时无法定位是几何还是着色 |
| **G（删四边形 + 视距判据）** | 它是**删除动作**（`surfaceViewBodyLabel` 的代理分支、`SurfaceWindowEntry` 的贴图槽），删除必须等替代品可用；它还要补一条**分带判据**（视距 ≥ 地平线距离），与 D 的坐标变换互不重叠 |

**F 的关键事实**（2026-11-17 下午源码层调研，**修正了本段原表述**）：

- `ModelEntity` 的网格与材质是解耦的（这条仍对）：同一个 `ShaderGraphMaterial` 能挂任意 `MeshResource`。
- **但「挂上现有材质」是错的**：现有 `planetSurface.glsl` / `planetSurfaceLite.glsl` 的
  主函数 `planetSurface()` 是**球面光线追踪器** —— 它从窗面四边形重建视线、与球求交、再在球面法线上着色，
  **完全不消费网格几何**（网格只是光栅化宿主）。直接把 `ChunkMesh` 转 `MeshModel` 挂上它，画出的是**一颗球**，不是地形块。
- 所以切片 F 需要一份**新的网格表面片元着色器**（`terrainChunk.glsl`），主函数输入是插值的
  顶点位置 + 顶点法线，而不是视线。详见 §6.6 与
  [修改报告](../changes/2026-11-17-slice-f-mesh-surface-shader.md)。

---

## 3. 切片 A：修复 footprint（近处细节的闸门）

**目标**：让 `heightForTexelM` / GPU 着色器在贴地时拿到**真足迹**（0.15–0.31 m），
于是 `bandWeight = smoothstep(0.6, 2.4, λ/footprint)` 把 0.42 / 0.12 / 0.035 三段全开。

**现状依据**（BUG-0123 根因 B）：

```kotlin
fun footprintM(eyeDistanceM, windowWidthM, windowDistanceM, widthPx) =
    eyeDistanceM * (windowWidthM / widthPx) / windowDistanceM
// 传入 eyeDistanceM = 眼→天体中心（13 544 510 m）⇒ 贴地报 207 025 m
// 真值 = (窗宽/px) / 眼到窗 × 眼到命中点 / 入射余弦 ≈ 0.15–0.31 m
```

**改法**：

```kotlin
fun footprintM(eyeAltitudeM, groundDistanceM, windowWidthM, windowDistanceM, widthPx, incidenceCos) =
    (windowWidthM / widthPx) / windowDistanceM * (groundDistanceM / incidenceCos)
```

- `groundDistanceM = eyeDistanceM - radiusM`（9.0 m），不是 `eyeDistanceM`。
- `incidenceCos = |dot(centerDirectionUnit, 视线)|`（窗心处取一次即可）。
- 输入与输出都是纯函数，加 6–8 条单测（贴地、高空、正下方、掠射四组已知值）。

**连带影响（必须一起做，否则判据失守）**：

1. `PlanetSurfaceRecipe.supportsGpuPath` 的 64 m 门槛现在会**拒绝贴地**（真足迹 < 64 m）
   ⇒ 落回 CPU 14.7 fps。所以要同时放宽门槛，见切片 B 的"门槛按着色器变体取"。
2. CPU 光栅 `SurfaceViewRasterizer` 的 `heightForTexelM` 同样传真足迹 ⇒ 近处 CPU 路径也有细节。

**验收**：`surface gpu status` 的 `足迹=` 在贴地 9 m 时读回 **0.x m**（不再是 207025 m）；
`heightForTexelM` 在贴地时 0.42 / 0.12 / 0.035 三段权重 > 0（日志或单测）。

**未决**：窗边（半角 46.7°）的足迹是窗心的 ~2 倍，逐纹素算还是取窗心一次？首片取窗心一次即可，
逐纹素留给"窗边拉丝"出现后再做。

---

## 4. 切片 B：片元着色器锚点相对坐标（突破 float32 噪声坐标）

**目标**：让 GPU 片元路径在 λ < 85 m 时不崩，近处能画出厘米级纹理。

**现状依据**（float32 采样 `R/λ` 的 ulp）：

| λ | k = R/λ | float32 ulp（格） | 结论 |
| --- | --- | --- | --- |
| 85 m | 7.5e4 | 0.0078 | 安全（现门槛 64 m 的由来） |
| 21 m | 3.0e5 | 0.031 ≈ 0.66 m | 会闪 |
| 5.5 m | 1.2e6 | 0.125 ≈ 0.69 m | 崩 |
| 0.035 m | 1.8e8 | 16 | 完全乱 |

**改法**：片元求交后不直接用天体方向 `dir × (R/λ)`，改算**锚点相对坐标**：

```
hitLocal = 命中点体坐标 − 锚点体坐标        // 量级几 m ~ 4 km
k_local = hitLocal / λ                     // λ=0.035 时 |k_local| ≤ 4km/0.035 ≈ 1.1e5
```

- `k_local` 量级 ≤ 1.1e5，float32 ulp ≈ 0.0078 格，**和现在 85 m 波段一样安全**。
- 三个轴各走 `uvec2` 整数拆分（真机版 `planetSurface.glsl` 已有的 4×16 位种子通道同思路），
  保证跨块连续（`hitLocal` 连续变化，不因锚点跳变而断）。
- 锚点与 `SurfaceFrame`（已写）共用同一个量：`anchorPositionM` 经 `skyToStage` 传进着色器。

**门槛按着色器变体取**（与切片 A 配套，`gpu-dual-path.mdc` 斜切只在组合根）：

```kotlin
val minFootprintM = if (EmulatorRuntime.isEmulator()) GPU_MIN_FOOTPRINT_LITE_M else GPU_MIN_FOOTPRINT_M
// Lite 最细带 26 km，float32 精度允许远低于 64 m；真机版保持 64 m（真机再实测）
```

**两版分两步改，不在同一步**（2026-11-17 落地后修正）：

| 版 | 现在改 | 何时改 | 为什么 |
| --- | --- | --- | --- |
| Lite 版 | ✅ 已改 `psLandDetail` / `psWaveNormal` | 本步 | 门槛放宽到 1 m 后这两项 k 会涨到 1e6–1e8，不改就崩 |
| 真机版 | ⏸ 暂不改 | "加段到 21 m 以下 + 放宽真机门槛"时一起改 | 64 m 门槛下它最细 85 m 段 k=7.5e4、`psLandDetail` k=3.3e4 本就安全 |

改完由 `PlanetSurfaceShaderParityTest` 锁：Lite 版用了锚点相对坐标（`hitLocalBody`）、
不再出现 `pixelsPerRadian` 与 `dot(direction, east) * radiusM` 旧写法。真机版保留
`pixelsPerRadian`（64 m 门槛下合法），等加段那一步再锁"两版都锚点相对"。

**验收**：贴地 9 m 时地面出现坡向 / 纹理明暗（不再是纯渐变）；`res` 帧率不劣于现在的 32.8 fps。

**未决**：Lite 版只有 3 段高程（最细 26 km），即便坐标修对也画不出亚公里细节。
**模拟器上"近处厘米级"只能由 CPU 光栅（`SurfaceViewRasterizer`）证**，GPU Lite 版只证"不闪、不崩"。
真机版（九段）才是"近处厘米级"的最终载体，只能在真机验。

---

## 5. 切片 C：网格槽池

**目标**：预建 N 个 625 顶点网格槽，会话内只 `replace` 不 `create`，把"进 T3 卡 0.66 s"消掉。

**现状依据**：S0 三行（§1.3）。拍板（`landing-and-terrain.md` §6.5）：槽位池 + 每块 625 顶点 + 预热放跃迁期。

**关键矛盾与解法**：

1. **首片块数 vs 槽位**：~~3 环 × 9 = 27 块 > 拍板 24 槽~~。
   **2026-11-18 已结**：槽位数改为 `RING_COUNT × 9`（4 环 = 36 槽），不再有"丢 3 块"。
   实机读数 `计划=36 丢=0 在画=36`（`T3-DIAG`）。原两条解法（丢角块 / 按窗过滤）都不再用：
   丢角块会让覆盖半径掉一档（这正是 24 槽时的实际后果），按窗过滤是 S5 流式调度的优化，
   不是首片必须。
   - 遗留（S5）：`rankForView` 的注视方向优先仍在，但只在"块数 > 槽位"时才有意义。

2. **槽位盖不到地平线 11.6 km**。4 环（36 槽）覆盖 1948 m，仍只到地平距的 17%。
   **必须压缩距离**（§8.3 ÷4 的思路），否则 36 块 × 90 ms 只够近带。
   - 首片只做近带 4 环，窗上部露大气色（贴地抬头看天是合理的）；
   - 远带压缩是**后续切片**（依赖 V3 远平面与压缩比例实测）。

**模块划分**（纯逻辑可单测，适配层碰 SDK）：

```
surface/TerrainStreamer.kt      ✅ 2026-11-17 纯逻辑落地（Idle/Warming/Tracking/Degraded/Evicting + 槽位记账 + 预算）
surface/TerrainLodPolicy.kt     ✅ 已有（选级 + 环带；2026-11-17 补 rankForView：环号 → 注视方向）
surface/adapter/TerrainMeshPool.kt  ✅ 2026-11-17 落地（预建槽位 + replaceWithMeshModel + 按顶点算包围盒；由 `surface pin` 探针驱动，产品路径待切片 D 接线）
```

**`TerrainStreamer` 的契约（2026-11-17 落地，`TerrainStreamerTest` 17 例锁住）**：

| 项 | 值 / 规则 | 依据 |
| --- | --- | --- |
| 输入 | `TerrainStreamRequest`（位置 + 环数 + 注视方向 + `deltaSeconds` + `isTerrainEnabled`），纯值 | 可在 JVM 逐帧驱动 |
| 输出 | `TerrainStreamTick`（`builds` / `uploads` / `evictions` 三个列表，**互不重叠**且已按预算裁过） | 适配层不必再数上限 |
| 槽位 | 24；`在画 + 在飞 + 待传 + 上传中 + 空闲 = 24` 恒成立 | 漏归还表现为"跑一会儿不出新块"，不报错 |
| 预算 | 生成 ≤ 2 / 帧，上传 ≤ 1 / 帧，在飞 ≤ 3，每秒新块 ≤ 8（令牌桶，burst 2 s），归还 ≤ 1 / 帧 | §5 每帧预算 + S0 的 9.29 ms/块 |
| 截断 | 按 `rankForView` 取前 24 块：**环号优先**，同环按与注视方向夹角；丢掉的块数报 `droppedByCapacity` | `droppedByCapacity > 0` ⇒ `DEGRADED`（冻结最外环） |
| 丢弃 | 算完时已不在计划里的块**直接丢**（不 `replace`）；不需要的待传块当场归还槽位 | 省一次 9.29 ms |
| 失败 | 生成 / 上传失败都归还槽位并进 60 帧冷却 | 失败每帧重试会把预算吃光 |
| 离开 | `isTerrainEnabled=false` ⇒ `EVICTING`，逐帧归还（≤ 1 / 帧），空后转 `IDLE` | 一帧几十次 ECS 写会掉帧 |

**踩坑（已写进 `leastRecentlyUsedResident` 的 KDoc）**：离开 T3 时不能用"只淘汰不在计划里的块"那个过滤器 —— 位置没变时
同位置的块全部"还在计划里"，于是一个都不归还，状态永远停在 `EVICTING`。单测 `离开地形带逐帧归还_最终回到空闲` 就是为了这条。

**槽池的设备回执（2026-11-17）**：`surface pin run` 在模拟器上驱动真实 `TerrainStreamer` + 9 个真实 625 顶点槽位，
合成位姿三段（9 m 悬停 / 305 m 巡航 / 离带），回执 `上传=18 次 均=5.55ms 最坏=10.05ms 失败=0`、
`常驻=4 弃常驻=0`、三段 `槽位=9/9` 守恒、离带回到 `IDLE`。实体**不可见**（位置化要等 `terrainRoot`）。
详见 [`millimeter-tier.md`](millimeter-tier.md) §5.2。

**未写**：槽池的产品接线（谁把 `terrainRoot` 的 ENU→Stage 变换喂给 `TerrainMeshPool`），随切片 D1 一起。

**每帧预算**（S0 后）：生成 ≤ 2 块（后台线程）、`replace` ≤ 1 块（625 顶点，9.29 ms）、
在飞生成任务 ≤ 3、每秒进入新块 ≤ 8。

**预热窗口**：跃迁期（拍板 #6）。抵达倒计时 10 s 内只做 `replace`，不建新对象。

**验收**：以设计速度飞 3 min，块数 ≤ 上限、每秒 `replace` ≤ 1、回到原处地形一致（seed 哈希锁）；
进 T3 瞬间无 0.66 s 停顿（日志 `T3-` 无 `create`，只有 `replace`）。

**未决**：`createWithMeshModel` 0.66 s 是模拟器数字，真机快慢未知（S0 明确"绝对值不当真机预算"）。

---

## 6. 切片 D：ENU → Stage 的 `terrainRoot` Transform（含扩壳）

**这是整个 T3 最难、且唯一"必须先实测再写代码"的一片。**

### 6.1 为什么必须扩壳

- 现行天球 10 m，天球球心在窗面中心。T3 真几何要**真实米制**（脚下 5 m 一块石头 = 真实 5 m），
  而 5 m 放进 10 m 天球会被压到 0.8 mm ⇒ float32 崩。
- "近景独立 PortalWorld"被 §8.1 丙排除：一扇窗只能挂一个 `PortalWorldComponent`。
- 所以**唯一解是扩天球壳**：把近带视距（8 km）放进来，地形真实米制落在壳内。

### 6.2 扩壳半径与分级

| 带 | Stage 距离 | 画法 |
| --- | --- | --- |
| 近带 | ≤ 763 m（首片）→ 8 km（完整） | 真实米制，锚点相对坐标 |
| 远带 | 8 km → 40 km（视距） | 压缩 ÷4（150 km 画在 37.5 km，§8.3），角径/曲率靠 `scale` |
| 远景壳 | 0.92 × 壳半径 | 不写深度、最先画 |

- 壳半径：**40 km**（2026-11-17 定案，依据是 §6.4.1 的深度量子；原"60 km 候选"作废）。
  **第一档仍先做 1 km**（模拟器已验证 1000 m 壳可用，KB C71），把锚点系 / Transform / 槽池验通再扩。
- **SkyLayerRadii 四条比值不变**（0.995 / 0.992 / 0.985 / 2.2），加一条断言：
  `地形视距 < 背景壳半径 × 0.95`。
- 天空层（星点/晕圈/深空/星系）按**角度**给尺寸（`StarPointMesh` 已写明"半径变化时视角大小恒定"），
  扩壳只改 entity position，不改网格 —— C69 又证明远到 6.7 AU 都画得出，所以天空层扩壳无碍。
  唯一的已知风险是**大半径的球网格本身**（2026-11-03 的 2000 m OOM）；1000 m 已复测通过。

#### 6.2.1 可见极限分三段（2026-11-17 负责人补充后新增）

壳半径只约束**容器**，不约束**可见极限**。两者被同一个词"60 km"混过，这里拆开：

| 段 | 张角区间 | 可见极限 | 允许缩水吗 |
| --- | --- | --- | --- |
| 太空段 | `θ < 60°` | `spaceDrawDistanceM` **≥ 1e12 m** | ❌ 任何地形精度理由都不许 |
| 表面接管带 | `60° ≤ θ < θ_ground`（≈ 现行 T2 曲壳带） | 由 `spaceDrawDistanceM` 单调降到 `groundDrawDistanceM` | ✅ 但必须单调、先淡出再缩水 |
| 地面段 | `θ ≥ θ_ground` | `groundDrawDistanceM = min(1.2 × sqrt(2Rh), 40 km)` | ✅ 这就是缩水的目的 |

- 过渡系数：`t = smoothstep(θ_space, θ_ground, θ)`，
  `drawDistanceM(t) = exp(lerp(ln space, ln ground, t))`（**对数插值**；线性插值在 t=0.5 给出 5e11 m，等于没缩水）。
- **`θ_ground` 不能被当成 85°**。85° 在类地行星上对应 h = 24.3 km、地平线 557 km，
  40 km 远壳差 17 倍；`k = 1.2` 的 40 km 只支撑到 **h = 87 m（θ ≈ 89.70°）**。
  所以 `θ_ground` 由 `canUseTerrainBand(viewDistanceM, horizonM)`（切片 G1）反解，**两者是同一个判据**。
- 细节与算术见 [修改报告](../changes/2026-11-17-space-vs-ground-draw-distance.md) §2.1–§2.3；
  五层（物理 / 尺度分配 / 深度与顺序 / 连续过渡 / 验收）、四方位（下降 / 上升 / 贴地平移 / 极端天体）
  与五条不变式（S-1 / G-1 / G-2 / T-1）见同一份 §2.5–§2.6。
- **口径澄清**：`groundDrawDistanceM` 是**距离**，不是摄像机高度；`h` 只是它的输入
  （`= min(1.2 × D(h), 40 km)`，每帧重算）。雾用连续 `D(h)`、地形延伸量化到
  LOD 环，`canUseTerrainBand` 必须包进 `SurfaceBandSelector` 的 2° 回滞（否则在 87 m
  边界悬停会反复进出 T3、重建整层）。

**已落地（2026-11-17，纯逻辑）**：`surface/SurfaceDrawDistance.kt` —— 上表三段全部可调用，
`SurfaceDrawDistanceTest` 18 例锁住数值：

| 函数 | 对应设计的哪一条 |
| --- | --- |
| `SPACE_DRAW_DISTANCE_M = 1e12` | 太空段能力门槛；`handoverDrawDistanceM` 会 `require` 传入值 ≥ 它 |
| `groundDrawDistanceM(R, h) = min(1.2 × D(h), 40 km)` | 地面段视距（每帧由 `h` 重算） |
| `canUseTerrainBand(R, h)` | 切片 **G1** 的判据：`1.2 × D(h) ≤ 上限` |
| `groundCeilingAngleRad(R)` | **反解** `θ_ground`（地球 **87.2 m / 89.70°**，不是 85°） |
| `handoverFraction(θ, R)` | `t = smoothstep(60°, θ_ground, θ)`；小天体上退化成硬切 |
| `handoverDrawDistanceM(space, ground, t)` | 对数插值；中点 = 几何平均（`√(1e12 × 1.3e4) ≈ 1.1e8 m`） |
| `surfaceAngularTravelRad(s, R)` | R-T3-4 的 `σ = s/R`（地球 111.2 km = 1°、1 km 小行星 17.5 m = 1°） |

**没做**：把这套函数接到 `SurfaceBandSelector` / `PortholeSpace`（切片 D1 + G1 的接线），
以及 V3 的深度对照（那是测量，不是算术）。

### 6.3 `terrainRoot` 的 Transform

```
terrainRoot.position  = 锚点在天球里的 Stage 位置 = 窗心 + 锚点方向(Stage) × 锚点离眼距离
terrainRoot.rotation  = ENU 基 → Stage 基（把 up/east/north 映到 Stage 轴）
地形块子实体 position  = 块内相对坐标（≤ 几 km，直接 float）
```

- 锚点方向（天体坐标）经 `skyToStage`（与 T1 球面代理同一旋转）转成 Stage 方向；
  `SurfaceFrame` 的 `up`（= 锚点方向）、`east`、`north` 三个轴同乘这一次旋转即得 Stage 朝向。
- `terrainRoot` 只存 Transform，不存网格；锚点重定（> 4 km）时只改 `terrainRoot` 的
  position/rotation 一次，块顶点仍相对各自块中心，**不重写**。
- 这条与 T1 球面代理摆放完全同构（球心 = 方向 × 距离），差异只在"地形块是平的、锚点是
  脚下点而非球心"。

### 6.4 深度精度（V3 的"深度"一半，必须先验）

**先纠正一个口径**：地面段的深度比是「近 0.1 m / 远 `groundDrawDistanceM`（40 km 档）= **4×10⁵**」，
且这**只是地面段**。太空段的 far 假设是 1e12 m 量级（KB C69 只能证明"画得出"，
证明不了"深度够"），两者**不是同一个投影**，不能互相代入 —— 早先"近平面 0.1 m / 远平面 60 km ≈ 6×10⁵"
把地面距离当成了相机远平面，见 [修改报告](../changes/2026-11-17-space-vs-ground-draw-distance.md) §2.4。

已知 float32 顶点精度没问题（锚点相对坐标 + 60 km 处 3.9 mm），**问题在 z-buffer**。

#### 6.4.1 V3 实测结论（2026-11-17，模拟器，`模拟器已验证`）

四档各扫 4–5 个间隔（`s` = 后方那块相对前方那块的后退量，米），判据是「后方块还能盖住前方块多少面积」。
证据与判据写法见 KB [`06-api-surface.md` §4.0.6](../knowledge-base/pico-emulator/06-api-surface.md)：

| 观察距离 | 深度量子（反演） | 该距离还分得开什么 |
| --- | --- | --- |
| 10 m | 28 µm | 毫米级富余 35 倍（脚下碎石 / 草叶 / 薄壳边缘） |
| 30 m | 0.5 mm | 毫米级富余 2 倍 —— **"毫米级档"推荐值** |
| 50 m | 1.0 mm | 毫米级**卡边**（1 mm 时蓝块只剩 4%，再小就分不出） |
| 100 m | 4.5 mm | 厘米级 |
| 1 km | 0.4–1 m | 亚米级：仪表、手柄、贴地薄壳 |
| 4.65 km | 8–25 m | 米级：地形块之间的前后、站在地表的物体 |
| 10.7 km | 120–150 m | 十米级：山脊对山脊 |
| 40 km | 1 000–2 500 m | 公里级：只能分"大块"，块内细节不可靠 |

**1 mm 量子**：反解公式（近平面 0.05 m）给 **29.0 m**，实测落在 30 m（0.5 mm）与 50 m（1.0 mm）之间
⇒ **毫米级档取 30 m，最多 50 m**。10 m 档虽然有 35 倍余量，但近带首环的块边长是 19 m，
再往下拆档在几何上没有意义（一块 1.2 m 的块本身就只占 10 m 档的 1/25 屏）。

拟合 `q = z²/(n·2^24)`（`n` = 近平面）取 `n ≈ 0.05 m` 时四档全部落在反演区间内 ⇒
**平台是标准深度缓冲（按 `z²` 退化），不是 reversed-Z，也不是对数深度。**
位宽（24 位归一化 vs float32）本探针区分不了，两者都给 `Δz ∝ z²`，对结论无影响。

另外两条同批测出的事实：

1. **比较函数是 `LEQUAL`，同深度后画的赢**：`s`=0 的共面对照里，后画的块 100% 覆盖先画的块。
2. **约 150 km 以上深度判定不再可靠**：200 km 档的同一对照不再出现遮挡（未定位是 clamp 还是裁剪）。

#### 6.4.2 由此定下的四条判据

| 任务 | 距离上限 | 做法 |
| --- | --- | --- |
| 靠深度缓冲分前后 | **40 km** | 40 km 处量子 ~2 km ⇒ 壳半径 40 km 是"还能靠深度排序"的上限，`k = 1.2` 封顶的拍板被实测支持 |
| 米级 / 十米级分辨 | **≤ 4.65 km** | 地形块的内外边界、贴地物接触面必须落在这个环带里 |
| 亚米级分辨（贴地薄壳、仪表、手柄） | **≤ 1 km** | 量子 0.4–1 m ⇒ 薄壳让开 1 m 就够 |
| **毫米级**分辨（脚下碎石 / 草叶 / 薄壳边缘） | **≤ 30 m**（10 m 档 28 µm、30 m 档 0.5 mm、50 m 档 1.0 mm 卡边、100 m 档 4.5 mm） | 契约、薄壳让位、常驻判据见 [`millimeter-tier.md`](millimeter-tier.md)；近带首环（L19 块 19 m）落在这一档 |
| 40 km 以外（远景壳、太空星空、行星） | 不靠深度 | **容器分层 + 绘制顺序**；远景壳不写深度且最先画（§6.2 表） |

**`LEQUAL` 的副作用**：同深度时"谁盖谁"取决于绘制顺序，换视角会跳 ⇒ 贴地薄壳（大气壳、水膜、
航线）**必须让开至少一个量子**，不能靠"后画"取胜。40 km 处那是 ~2 km，所以薄壳只布置在 ≤ 1 km 邻域。

**这条对 `docs/emulator/05-observed-limits.md` C69 的修正**：C69 只证"1e12 m 远的壳画得出"，
**不证深度够**；现在知道 40 km 以外深度不再能判前后，所以远景层次一律不靠深度。

#### 6.4.3 还没验的

- **真机是否同样是标准深度缓冲** `未验证`。若真机是 reversed-Z，40 km 不是硬上限，但分带 + 绘制顺序
  的做法仍然有效（不白做）。
- **接管带的 t=0/0.5/1 连拍** 本轮**没拍**：接管带在代码里还不存在（切片 D 才建 `terrainRoot`），
  没有可拍的态。留到切片 D 的验收（§8 步 6）。
- **太空段 far 回退**：本轮没有改任何产品渲染代码，`spaceDrawDistanceM ≥ 1e12 m` 仍是**能力门槛、
  不进投影**（[修改报告](../changes/2026-11-17-space-vs-ground-draw-distance.md) §2.4）；
  关掉探针后的太空基准帧 `均值 71.19 / 方差 62.18`（非黑非白，画面正常）作为"无回退"的取证。
- **相机 near/far 是否有可设入口**：仍未查实，但不影响上面四条 —— 判据用的是实测量子，不是投影参数。

**结论门槛已解除**：V3 出结论后，壳半径按 **40 km** 写（`k = 1.2`），不必再等真机。

### 6.5 若 V3 深度不过的退路

**前提：退路只允许压地面段。** `spaceDrawDistanceM`（1e12 m 能力门槛）**不在退路范围内**
——它不参与深度，压它只会白丢太空视距（[修改报告](../changes/2026-11-17-space-vs-ground-draw-distance.md) §2.4）。

| 退路 | 做法 | 代价 |
| --- | --- | --- |
| 压地面尺度 | `groundDrawDistanceM` 从 40 km 档再降（**只有真机实测更差时才用**；模拟器已给 40 km 可用） | 地面视距缩水、地平线更近 ⇒ **接管带终点随之上移**（`k=1.2`：40 km 只够 h ≤ 87 m；10 km 只够 h ≤ 5.4 m），必须同步改 `θ_ground` |
| 近景壳 + 远景壳两段 | 近景写深度（真实米制，≤ 40 km）、远景不写深度且最先画 | 两段之间要有"遮挡带"（山脊/雾色）掩盖接缝；远景壳上的前后关系只能靠绘制顺序 |

**已排除的退路**：换更深 / 更宽位深的深度缓冲 —— 没有 API（KB 06 §4.0.5），且实测是 `z²` 退化，
位宽只给一个常数因子，救不回 40 km 之外的 4 个数量级。

> 注意：压地面尺度**不会**让太空段的深度变好，因为那是另一个绘制上下文；反过来也成立。

---

## 6.6 切片 F：网格 GPU 着色（R-T3-2 的落地）

**目标**：地形块的**每个像素**由 `ShaderGraphMaterial` 的 `Custom Function` 现算（光照 / 水 / 大气 / 近处细节），
顶点只带**位置**；不再由 CPU 逐像素光栅，也不再顶点色烘焙 Lambert。

**现状依据**：

| 事实 | 出处 | 用途 |
| --- | --- | --- |
| `Custom Function` 可手写 `.usda`，接受外部 GLSL（含循环） | KB 06 §4.0.4 | 不需要 Spatial Editor 图形界面 |
| 同一材质可挂任意 `MeshResource` | `PlanetSurfaceShaderSurface` / 星系底盘 | 材质与网格解耦，F 不用新通道 |
| 片元路径已验（模拟器出图） | KB 06 §4.0.4.1 | 但**只有 Lite 版**（3 段）能在模拟器编译 |
| 真机版（9 段 + `uvec2` 64 位模拟）**冻死模拟器渲染线程** | KB 05 C73 | 模拟器上不能验九段版 |

**改法（2026-11-17 下午修正后，分两阶段）**：

先纠正一个通道事实：现有 `planetSurface.glsl` 是球面光线追踪器，**不能**直接挂到地形块上
（见 §2.1）。切片 F 需要一份新的网格表面着色器 `terrainChunk.glsl`，与现有着色器共用
`psValueNoise` / `psFbm2` / `psLandDetail` / `psBiome` 这些已被模拟器验证能编译的函数体，
只换主函数入口。三条已核实的通道事实：

| # | 事实 | 依据 |
| --- | --- | --- |
| 1 | `ND_position_vector3 space="object"` = `getPositionObjectSpace()`，即**网格局部坐标**（地形块的块内相对坐标，不含实体 Transform） | KB 06 §4.0.4.1 |
| 2 | 平台 MaterialX stdlib 有 **`ND_normal_vector3`** 节点（`space` ∈ `model,object,tangent,world`），输出「指定空间的几何法线」——这是把**顶点法线**送进 Custom Function 的通道（现有着色器只接了 `ND_position_vector3`） | `spatialbundle/resources/materialx/libraries/stdlib/stdlib_defs.mtlx:1117`（**模拟器已验证** 2026-11-17，F1 主函数出图，见 KB 06 §4.0.4.3） |
| 3 | 跨块噪声连续需要**锚点相对坐标**：块内 object 坐标以块中心为原点，直接当噪声坐标会在每块（近环 ~19 m）重复平铺出接缝 | §6.3 `terrainRoot` 摆位 + `TerrainMeshPool.place()` 已算 ENU 偏移 |

```
                    ┌─ F1（先验机制）：光照 / 雾进片元，消除顶点色插值条带
ChunkMesh.positionsM ──┤  新 terrainChunk.glsl 主函数：
  + normals（暂留）    └─ F2（微细节 + 连续）：微法线扰动 + 反照率细节 + 跨块连续
ModelEntity + ShaderGraphMaterial（每槽位一份实例，锚点相对偏移作 uniform）
```

| 阶段 | 目标 | 做法 | 依赖 |
| --- | --- | --- | --- |
| **F1** | 光照 / 距离雾逐像素现算，不再有 625 顶点插值条带 | 新 `terrainChunk.glsl`（Lite 先行）：主函数输入 = 插值顶点位置 + 插值顶点法线（`ND_normal_vector3`，若编译不过则退化为片元中心差分）；Lambert + 距离雾 + 色板；**无微细节** | `ND_normal_vector3` 探针构建 |
| **F2** | 微法线扰动 + 反照率细节 + 跨块连续 | 复用 Lite 的 `psValueNoise`/`psLandDetail`；噪声坐标 = object 坐标 + 每槽位「锚点相对偏移」uniform（`place()` 已算）；法线可改片元中心差分（加微细节），此后才删法线顶点属性 | F1 |

- **F1 与 F2 拆开的理由**：F1 只验「机制 + 逐像素光照」这一件事，风险最大的未知
  （`ND_normal_vector3` 在模拟器能否编译）被单独隔离；F2 才引入跨块噪声连续与微细节。
- 「删除法线顶点属性」这条副产品**后移到 F2**：F1 用插值顶点法线当最简单的机制证明，
  法线改片元中心差分（§6.6 原「三条副产品」第 2 条）在 F2 一起做，否则 F1 要同时验证
  两件不相关的事。

### 6.6.1 前置项（2026-11-17 新增，必须先做）：把 6.4e6 从片元里赶出去

> 范围限定：本节只作用于 **T2 球面着色器路径**（`planetSurface.glsl`，窗面四边形求交）。
> 切片 F 的新网格表面着色器 `terrainChunk.glsl` **不做球面求交**，与本节正交、不需要 F0。
> 只要 T2 GPU 路径还会跑（海拔 > 87 m 或降级兜底），F0 就有独立价值。

现在 `planetSurface.glsl` 的主路径仍用绝对量求交：`centerStage = centerDirStage * eyeDistanceM`
→ `b = dot(...)`（6.371e6，ulp 0.5 m）→ `cTerm = dot(oc,oc) - R²`（4.06e13，ulp 4.2e6）
→ `tHit = b - sqrt(b² - cTerm)`。**两个 6.4e6 量级的数相减**，本应 9 m 的命中距离被量化到约 **0.5 m** 一档。
T2 只在足迹 ≥ 64 m 时走这条路（误差 < 1 像素），但 T3 足迹 ~1 m 时等于**半个纹素**，会表现成贴地噪声随视点跳格。

改法（不加顶点编码、不加 double，只换公式）：锚点切平面 + 曲率项，全部量 ≤ 40 km。

| 量 | 现在 | 改成 | 由谁算 |
| --- | --- | --- | --- |
| 高度 | `eyeDistanceM` − `radiusM`（**片元里相减**，各带 0.25 m 误差） | `altitudeM`（9 m 量级，单独一个 uniform） | CPU，double |
| 曲率 | `radiusM`（6.371e6） | `invTwoRadiusM = 1/(2R)` | CPU，double |
| 向下分量 | `dot(ray, centerDirStage * eyeDistanceM)` | `mu = dot(ray, centerDirStage)`（O(1)） | 片元 |
| 水平分量 | 无（靠 `1 - cos²` 隐含） | `r = length(cross(ray, centerDirStage))`（叉积，不丢有效位） | 片元 |
| 命中距离 | `tHit = b - sqrt(b² - cTerm)` | `tHit = 2·altitudeM / (mu + sqrt(mu² − 4·(r²·invTwoRadiusM)·altitudeM))`；**`mu ≤ 0` 与判别式 < 0 都判天空** | 片元 |
| 命中点法线 | `hitStage - centerStage`（6.4e6 相减） | `hitLocal = hitStage - anchorStage`（≤ 40 km）；`hitDirection_body = normalize(toBody(hitLocal)·invRadiusM − centerDir_body)` | 片元 |

- 这是**稳定根**写法（`2c/(−b+√Δ)`），不做 `(−b−√Δ)/(2a)`：后者在 `a ≈ 7.8e-8` 时把误差放大 10⁷ 倍。
- 抛物面近似在 `ρ = 60 km` 处的截断误差约 `ρ⁴/(8R³) = 6 mm`，比 float32 在 40 km 的 3.9 mm 同量级 ⇒ 够用。
- **这个几何不是新发明的**：`terrainProbe.glsl` 的地形探针已经在用 `tpCurvatureDrop = −r²/(2R)`
  把切平面压弯成球面（注释：少了它 8000 m 外会看到一条本该沉到地平线以下的地面），F0 只是把主路径统一过来。
- 收益：命中距离与顶点坐标的误差从 **~0.5 m** 降到 **10 km 0.98 mm / 40 km 3.9 mm**。
- **判据**：改完后 `grep` 着色器参数表，不允许出现 `6.4e6` 量级的 float（`radiusM` / `eyeDistanceM` 只能以
  `altitudeM` / `invRadiusM` / `invTwoRadiusM` 形式出现）。ADR-0003 §2.2.1 已把这条写成硬约束。


三条副产品（都是**负成本**，即删代码）：

1. **删除顶点色烘焙** ⇒ 太阳方向变化不再重建网格。
   `quantizedSunDirectionKey` 与它背后的整类 BUG（BUG-0067 第二层根因）一起消失。
2. **删除法线顶点属性** ⇒ 每块从 3 个数组降到 1 个，625 顶点的 `replace` 数据量降 1/3。
   法线在片元里用中心差分从高度场现算（`psNormalAt` 已有，与 CPU 同一条公式）。
   **后移到 F2**（§6.6）：F1 先用插值顶点法线证明机制，避免同时验两件不相关的事。
3. **删除 CPU 光栅与贴图上传** ⇒ 每帧 38 KB 分配 + `TextureResource.create`（慢帧 800 ms）归零。

**两版怎么办**（`gpu-dual-path.mdc`：斜切只在组合根）：

| 版 | 谁用 | 段数 | 门槛 |
| --- | --- | --- | --- |
| 真机版 | 产品默认 | 9 段（最细 85 m，扩到 0.42 m 需加段） | 产品路径 |
| Lite 版 | 模拟器（真机版编译不过） | 3 段（最细 26 km） | 只验"不闪、不崩、布局对" |

- 模拟器上"近处厘米级"由 **CPU 光栅**证（现状）；真机上由 **9 段片元**证。
  这不是"两套产品"，是**同一条路径的两个着色器变体**。
- **探针 P-GPU-1**（新增）：真机版能否降到模拟器可编译 —— 试"只在前两段保留 `uvec2` 64 位哈希，
  其余段用 32 位"。若成立，模拟器就能直接验 GPU 路径，CPU 光栅可以彻底退役。

**验收**：

- 地形块材质读数为 `ShaderGraphMaterial`（日志），不是 `UnlitMaterial`；
- 太阳方向变化后 `replaceWithMeshModel` 调用次数为 **0**；
  **2026-11-22 已达成**（太阳走 uniform 就地重写，见 [BUG-0169](../bugs/BUG-0169-sun-phase-drops-grounded-sky.md)
  与 [修改报告](../changes/2026-11-22-sun-direction-in-place-uniform.md)）：实测 `sun phase ±30`
  两次换相位后 `T3-DIAG 上传=` 不增、`在画` 保持 36。顶点色烘焙本身仍在（降级路径用），
  这一步的"删代码"收益改为"降级路径才付"，不再阻塞产品路径。
- 画面与 CPU 光栅版同姿态 A/B：坡向、纹理、水岸线方向一致（不要求逐像素相同，LOD 与段数本就不同）。

**未决**：片元代价**只能真机量**（KB C70：模拟器基线 33.3 ms，改步数不改变帧间隔）。

### 6.6.2 F2 已落地：反照率细节 + 微法线 + 跨块连续（2026-11-17，`模拟器已验证`）

**与原方案的一处偏离（已按实测改）**：计划里写的是「噪声坐标 = object 坐标 + 每槽位锚点相对偏移
uniform」，实做改成 **「CPU double 取整得到整数格号 + 格内小数」两个端口**（[`TerrainChunkDetailFrame`](../../app/src/main/java/com/spacetraveler/surface/gpu/TerrainChunkDetailFrame.kt)）。
理由：`object 坐标 + 锚点偏移` 两项都在 6.4e6 量级，加完再进 float32 已被量化到 0.5 m，
相邻块对同一个物理点会算出不同的格号 ⇒ 接缝（这正是 BUG-0123 根因 B）。整数格号走 `ivec3` 加法，
永远精确。修改报告见 [`changes/2026-11-17-slice-f2-detail-frame.md`](../changes/2026-11-17-slice-f2-detail-frame.md)。

**落地内容**：

| 件 | 做什么 | 关键常量 / 依据 |
| --- | --- | --- |
| `terrainChunk.glsl` | 新增 `tcHashU32` / `tcCellNoise` / `tcDetailAt` / `tcDetailMultiplier` / `tcPerturbNormal`；主函数从 15 端口扩到 22 端口（20 参数 + 2 连线） | 细格 2 m / 粗格 8 m（≈ 近环顶点间距 0.8 m 的 2.5 倍，避免与顶点抢频率）；细节强度 0.35；微法线步长 0.6 格、强度 0.55 |
| `TerrainChunkDetailFrame` | 把块锚点绝对坐标拆成「整数格号 + 格内小数」，细 / 粗各一份；`isExact` 标记是否超出 2²⁴ | `floor` 而不是截断（南半球否则偏一格）；超限截断并置 `isExact=false` |
| `TerrainChunkShaderParams` | 19 个参数端口的定型结构；`detailSeed` 取天体种子低 24 位 | float32 尾数 24 位，除法不引入额外量化 |
| `TerrainMeshPool.setShaderParams` | 按固定顺序写 `Default_2`…`Default_20` | 端口顺序错一位不报错、只画错（KB 06 §4.0.4） |
| `TerrainSurfaceRig` | 上传时按块构造参数并写入 | 眼睛偏移 = 观察者 − 块锚点（CPU double 相减后转 float，6.4e6 不进片元） |

**距离淡出**：细节在 `0.02 × 视距` 起淡、`0.12 × 视距` 淡完（10 km 视距 ⇒ 200 m–1200 m）。
不淡出就是满屏摩尔纹：2 m 格宽在公里级距离远小于一个像素。

**验收（本轮实测）**：

| 判据 | 结果 | 档位 |
| --- | --- | --- |
| 22 端口材质打包 | `spatialbundle pack` 退出码 0，`editor-asset.bundle` 544 716 B | 模拟器已验证 |
| 逐槽位写参 | `land 9` 后 `T3-DIAG … 上传=24次 失败=0` | 模拟器已验证 |
| 出图 | 舷窗外地形可见（`.tmp-shots/f2-terrain.png`，均值 99.3 / 方差 63.3），法线探针立方体已不再挡视野 | 模拟器已验证 |
| 格坐标连续性 | `TerrainChunkDetailFrameTest` / `TerrainChunkShaderParamsTest`（JVM 纯函数） | 未验证（真机逐像素接缝未做 A/B） |

**没做的（明确留到后续）**：

- 「删除法线顶点属性、法线改片元中心差分」—— 仍用插值顶点法线 + 片元微法线扰动，网格数组未瘦身；
- 「删除顶点色烘焙」—— `SurfaceColorizer` 顶点色路径仍在（组合根开关二选一），F 阶段结束后再删；
- 真机帧率代价、细节在真机上的观感 —— 只能真机量（KB C70）。

---

### 6.6.3 T4 已落地：照片细节贴图层（2026-11-29，`模拟器已验证`）

**动机**：F2 的程序化细节在近景读成「豹纹」。根因不是带宽、也不是分支没进，而是
**标量值噪声在格心处偏导恒为 0**（三线性插值），多八度叠加后每个格子是一块
「中心平、边缘陡」的各向同性圆斑；振幅摊到像素上只有 ≤1 级 / 255，既不像土也不像岩。
调幅度只能得到更软或更硬的斑，不改变形态 ⇒ 引入照片层承担 1–15 cm 颗粒，程序化噪声只留低频。
实测见 [`plans/2026-11-29-terrain-nearfield-contrast.md`](../plans/2026-11-29-terrain-nearfield-contrast.md)。

**资产（T4 当时）**：ambientCG `Gravel022`（CC0 1.0，物理边长 **1.5 m**）→ `tools/asset/make-ground-detail.py`
→ `assets/ground/detail_albedo_512.png`（灰度、均值 **0.1979** 线性空间）+ `detail_normal_512.png`
（OpenGL 约定，线性编码）。来源与许可见同目录 `SOURCE.md`。

> **2026-11-29 起资产已换**：`Gravel022` 在 ambientCG 元数据里是 `PBRProcedural`（扫描件被重新拼贴），
> 近景读成"浮着的石子"而不是土。现行资产是 `Ground103`（真摄影测量，**3.0 m**），
> 并且多了一层宏观变异 —— 见下一节 §6.6.4。本节保留为 T4 的落地记录。

**取样框架**（[`DetailTextureFrame`](../../app/src/main/java/com/spacetraveler/surface/gpu/DetailTextureFrame.kt)）：

| 量 | 值 | 变不变 |
| --- | --- | --- |
| 轴 `east` / `north` | 落地点局部切平面（`reference × up`、`up × east`），与 `HorizonMapFrame` 同规则 | 落地算一次，之后不变 |
| 偏置 | `fract(dot(块锚点, 轴) / 1.5)`，逐块 | 每块不同 |
| 片元 UV | `dot(块内相对坐标, 轴 / 1.5) + 偏置` | 跨块连续 |

**两条否定项**（下次别重新讨论）：

- 轴**不能**写死在 `.usda`：块内坐标的轴就是天体轴，写死成 `(1,0,0)` / `(0,0,1)` 时，
  天体 ±X / ±Z 附近 `dot(位置, 轴)` 沿地表方向导数为 0 ⇒ 贴图拉成无限长条纹。
- 轴**不能**跟着地平线图：那张图的 UV 相对图中心、每 512 m 重烘一次，重烘会让偏置跳
  `512/1.5 ≈ 341` 格 ⇒ 整片地面重新掷一次；固定框架走 5 km 的投影拉伸仅 `5/6371 ≈ 0.08%`。

**着色**（`terrainChunk.glsl`）：只贡献**相对起伏**、不改天体底色相 ——
`texRel = clamp(texLum / max(detailTexMean, 0.02), 0.30, 2.20)`、
`albedo *= mix(1.0, texRel, texWeight × 1.0)`；切线法线 `nTex = texNormal × 2 − 1`
经 `tcTerrainTangent` 组装后与几何法线 `mix`。`texWeight = clamp(detailTexMix) × texFade × detailFade`，
10 m 起淡、160 m 淡完；`≤ 0.002` 直接跳过（权重 0 逐位等于旧帧）。
贴图必须 `mipmapMode = GENERATE_ALL`：2.9 mm/纹素，10 m 处一个纹素 0.33 px，无 mip 就是满屏摩尔纹。

**端口**：31 `detailTexMix` / 32 `detailTexAlbedo`（`color3f`，连 `DetailAlbedo.outputs:out`）/
33 `detailTexNormal`（`color3f`）/ 34 `detailTexMean`（float，运行期写 0.1979）/ 35 `colorOut`。
两个 `ND_image_color3` 的 `uaddressmode` / `vaddressmode` **必须 `periodic`**（`wrap` 编译器不认，静默回退）。
贴图 `file` 由 `material.setParameter("DetailAlbedo_file", textureResource)` 运行期绑定（KB 06 §4.0.10）。

**A/B 开关**：`surface texture <0–1>|on|off|status` → `DebugSwitches.terrainDetailTextureMix`，
只重写全部槽位的 `Default_31`，下一帧生效。

**验收（本轮实测）**：

| 判据 | 结果 | 档位 |
| --- | --- | --- |
| 36 端口打包 | `editor-asset.bundle` **1 706 490 B** | 模拟器已验证 |
| 同机位 A/B（`surface texture 1` vs `0`，`cloud freeze on`） | 逐像素均差 **3.24**、最大 **31**、`>8` 级 **8.93%**，天空带 **0.00** | 模拟器已验证 |
| 近景高频 | 3×3 拉普拉斯能量 `0.234 → 1.399`（**+498.7%**）；5×5 局部 σ `0.183 → 1.639`（**+794.0%**） | 模拟器已验证 |
| 全幅明暗不偏 | 均值 **+0.45 级**（阈值 ±8） | 模拟器已验证 |
| JVM 锁 | `TerrainDetailTextureShaderTest`（乘法归一 / 零权重早退 / OpenGL 解码 / `periodic` / 均值一致）+ `DetailTextureFrameTest`（跨块同 UV / `[0,1)` / 正交 / 确定性） | 模拟器已验证（纯函数） |

**没做的**：人眼观感判读、真机帧成本（+2 采样/片元）、陡壁三平面投影、火星/冰原组合实测。

---

### 6.6.4 T5 已落地：真摄影测量底图 + 两尺度宏观变异（2026-11-29，`模拟器已验证`）

**为什么换图**：T4 的 `Gravel022` 在 ambientCG 元数据里标成 `PBRProcedural` —— 它是一张**扫描件被重新拼贴**
出来的程序化图（石子逐颗散布），原始土体的连贯起伏与灌缝被抹掉了。近景读感因此是"地上浮着一层石子"，
而不是"一片被压实过的土"。候选里唯一**真摄影测量**（`PBRPhotogrammetry`）的同族土体是
`Ground103`，见 [`plans/2026-11-29-terrain-texture-candidates.md`](../plans/2026-11-29-terrain-texture-candidates.md)
（六张对比图 + 五种生成方法的取舍表）。

**资产**：ambientCG `Ground103`（CC0 1.0，物理边长 **3.0 m**）→ 同一支 `make-ground-detail.py`
（`--contrast 1.7` 把 sRGB 标准差从 `0.0623` 抬到 `0.0919`，免得把"换图"和"变淡"混在一起）
→ `detail_albedo_512.png`（线性均值 **0.1483** / sRGB 0.4213）+ `detail_normal_512.png`。
三处常量（`TILE_M` / `MEAN_LUMINANCE` / 节点图里 `TexEastDot` 的兜底值）必须与 `detail.txt` 的读数一致，
由 `TerrainDetailTextureShaderTest` 卡住。

**宏观变异（为什么要第二层）**：3.0 m 的图铺到 30 m 外就是一张规则网格 —— 每 3 m 出现同一块石子，
人眼立刻读成"贴图重复"。做法与 UE 的 Landscape macro variation 同源：**同一张反照率图**在 3.7× 尺度上再采一次，
只用它的亮度调制相对起伏：

    macroRel = clamp(macroLum / detailTexMean, 0.60, 1.70)
    albedo  *= mix(1.0, macroRel, macroWeight)
    macroWeight = texWeight × clamp(detailMacroStrength)

| 量 | 值 | 为什么是它 |
| --- | --- | --- |
| 宏观边长 | `MACRO_TILE_M = 11.1 m`（= 3.7 × 3.0） | 不能取整数倍：整数倍会让两层颗粒对齐，读成"同一张图放大了" |
| 夹取范围 | `0.60–1.70` | 比细节层的 `0.30–2.20` 紧：宏观层的职责是"这片土深浅略不同"，放开会变成大块斑驳，比规则网格更假 |
| 强度 | `MACRO_STRENGTH = 0.55` | 0 = 逐位回退到只有细节层；`surface macro <0–1>` 同机位扫 |
| 是否另占资产 | **否** | 绑的是同一个 `TextureResource`（`DetailMacro_file`），只多一次采样 |

**跨块连续性**：节点图里宏观轴 = 细节轴 × `0.27027`（`TexMacroScaleU/V` 接的是**未加偏置**的 `TexEastDot`），
偏置由 Kotlin 逐块写成 `fract(dot(块锚点, 轴) / 11.1)`（`TexMacroU_in2` / `TexMacroV_in2`）。
用 `3.0 m` 去算宏观偏置会差出非整数格 ⇒ 块边界上出现**直线接缝**。

**端口**：35 `detailMacroAlbedo`（`color3f`，连 `DetailMacro.outputs:out`）/ 36 `detailMacroStrength`（float）/
37 `colorOut`。形参与 `.usda` 端口由 `TerrainChunkShaderParamsTest` 逐位锁住。

**A/B 开关**：`surface macro <0–1>|on|off|status` → `DebugSwitches.terrainMacroStrength`，
只重写全部槽位的 `Default_36`，下一帧生效（同 `surface texture` 的理由：贴图与 UV 不动）。

**验收（本轮实测，地球落地 45° 太阳，同机位）**：

| 判据 | 结果 | 档位 |
| --- | --- | --- |
| 打包 | `editor-asset.bundle` **1 713 886 B**，`parameterinfo` 里 `DetailMacro_file` / `TexMacroScaleU_in2=0.27027` / `TexMacroU_in2` / `Default_36` 全部就位 | 模拟器已验证 |
| 漂移基线（macro 都为 0 的两次连拍） | 逐像素均差 **0.00**、`>2` 级 **0.0%** ⇒ 本轮 A/B 不含云漂移 | 模拟器已验证 |
| macro 0 vs 0.55 | 地面带均差 **6.85** 级、相对亮度中位 **3.45%**、64 px 块均差 2.57 | 模拟器已验证 |
| macro 0 vs 1.00 | 均差 **12.35** 级、相对亮度中位 **6.25%** ⇒ 随强度单调，不是噪声 | 模拟器已验证 |
| 全幅明暗不偏 | 均值 **+0.61%**（宏观层是乘性归一化，不应整体提亮） | 模拟器已验证 |
| JVM 锁 | `TerrainDetailTextureShaderTest`（乘法归一 / 权重随细节层淡出 / 强度 0 早退 / 夹取范围 / 宏观边长非整数倍 / 强度默认值两处一致）+ `TerrainChunkShaderParamsTest`（37 端口） | 模拟器已验证（纯函数） |

**没做的**：人眼观感判读（近景是否真读成土、远景 30 m 外网格是否真的消失）；
真机帧成本（+1 次采样/片元）；第二套土/岩材质（B2，`nearfield` 计划里仍挂着）。

---

## 6.7 切片 G：删掉窗面四边形 + 补"视距 ≥ 地平线"判据（R-T3-1 的落地）

**目标**：产品路径里不再出现"曲壳带窗面"；并且**只有在视距够得到地平线时才允许进 T3**，
否则地形块边缘会在天空里留一道"世界尽头"。

**前置事实（本轮核对，推翻了"拿代理当背景"的写法）**：`SphereProxy` 是**单位球放在 9 m 处按角径缩放**，
没有真实半径、没有真实距离 ⇒ T3 带里它必须隐藏（否则一颗 9 m 的小球插在地形中间）。
"地平线外"看到的应该是**天**：站在 `h` 米高，地平线在 `sqrt(2·R·h)` 米外。

| 高度 h | 地平线距离 | 远壳 40 km 够吗 |
| --- | --- | --- |
| 5 m | 8.0 km | ✓ |
| 9 m | 10.7 km | ✓ |
| 100 m | 35.7 km | ✓ 勉强 |
| 1 km | 112.8 km | ✗ ⇒ 该档仍走 T2 |

**改法（三步，顺序不能换）**：

| 步 | 动作 | 为什么必须这个顺序 |
| --- | --- | --- |
| G1 | 新增判据 `canUseTerrainBand(viewDistanceM, horizonM)`（纯函数，天体重力半径 `R` 与高度 `h` 直接算 `sqrt(2Rh)`） | 先有判据，才能决定"这一档该不该收地形" |
| G2 | `surfaceViewBodyLabel` 的"不建代理"分支改成 `if (canUseTerrainBand) 不建代理`，并保留四边形作降级 | 四边形**先留**，直到地形块实测可看 |
| G3 | 删除 `SurfaceViewAdapter` 的产品调用点，只留探针入口 | 最后删，删早了就没有对照 |

**验收**：

- 产品路径不出现 `SURFACE-VIEW: 曲壳带窗面`；
- 9 m 悬停时，地形块的外边缘在**地平线以下**（人眼 + 截图判"天空与地面交界处没有一条直边"）；
- 海拔 1 km 时判据返回 `false`，窗外回落到 T2（不给"世界尽头"）；
- 向后兼容：`surface gpu debug N` 与 `DEBUG_PLANET_SURFACE_PROBE` 仍能拉起四边形探针。

**已定（V11，2026-11-17）**：`k = **1.2**`（负责人拍板）。越过切点的部分被球面自身挡在地平线以下、
看不见，所以 1.2 买的是**离散化安全**（无大气天体的硬边地平线不露缝），不多看到地面。
代价是深度比与三角预算同步 ×1.2；因 40 km 封顶，`k = 1.2` 让"到顶高度"从 126 m 降到 **87 m**。

### 6.7 切片 H：地面天空与半球裁切（R-T3-4）

**要解决的问题**：`PortholeSpace.followEye` 只平移不旋转天球根，KDoc 写着「天空层方向不随玩家走动变化
—— 无限远应有行为」。这句在**惯性系**成立、在**当地地平线系**不成立 ⇒ 地表走动时星空相对地平线
纹丝不动，且无大气天体天空**纯黑**。

**两个正交的量，不许混**：

| 量 | 定义 | 谁决定 |
| --- | --- | --- |
| **表面角位移** `σ` | 玩家在两个时刻的当地 `up` 夹角 = `s/R`（弧度） | 双精度天体坐标积分（不依赖锚点重定） |
| **天空转角** | 当地基中星空整体转过的角 | **等于 `σ`**，与天体半径无关 |

**朝向**（纯旋转，三层复合）：

```
R_ground = StageFromENU ∘ ENUFromBody ∘ BodyFromSky
```

| 因子 | 来源 | 约束 |
| --- | --- | --- |
| `StageFromENU` | 与 `terrainRoot` 的旋转**同一个**（切片 D） | 不许各算一份，否则天空与地形各转一半 |
| `ENUFromBody` | `SurfaceFrame.up/east/north`（本身就是天体坐标） | 极区退化保护已在该类里 |
| `BodyFromSky` | **天体基准姿态**：从 `BodyScale.seed` 确定性派生 | 叙事用，**不是**真实自转轴；时间变化不覆盖 |

**接管带**：`slerp(R_flight, R_ground, t)`，**`t` 与 §6.2.1 的可见极限共用同一个**。
两个不同步的插值会让"天空对齐"与"世界缩小"错拍。

**半球裁切**：地形最外缘落在地平线以下 ⇒ 全天球下半球会露星。改**半球网格**
（仰角 ∈ [−ε, 90°]，`ε = 1.5°`），几何裁切、跟着球转、不需要着色器。接缝藏在 `−ε`。

**参考天空球**：一颗天体一张（星系重烘阈值 0.30 kpc 与天体周长差 13 个数量级），
进入表面世界时绑定一次。天球实体**复用同一批**，不另建一套（`createWithMeshModel` 0.5–0.66 s/对象 + 双份 VRAM）。

**不做（默认）**："按 `σ` 阈值重烘半球贴图并替换"。理由：2048 宽贴图 2 texel 阈值 = 0.352°，
在 1 km 小行星上只有 **6.1 m**，物理上不可行。重烘只在"要把地平线渐亮/消光/裁切烘进贴图"时开分支，
届时复用 `SkyFollow` 的"排订单 → 缓存 → 就绪才换"骨架，**绝不先黑后换**。

**验收**：

| 判据 | 手段 |
| --- | --- |
| 地球走 111.2 km，星空转过 1°（可放大到 10° 看） | 模拟器截图 A/B + 日志 `σ` 读数 |
| 无大气天体（月球）地平线以下**没有星** | 截图 + 人眼 |
| 无大气天体天空**不是纯黑**（能看出银河带/星点） | 截图色值 + 人眼 |
| 有大气天体地平线以上靠近地平线**渐亮** | 截图梯度 |
| 接管带 `t = 0 / 0.5 / 1` 三帧天空朝向连续 | 连拍 |
| 升降对称：同一 `h` 两个方向同一画面 | A/B |

### 6.7.1 已落地（2026-11-17 傍晚）与一个反证

| 落地物 | 位置 | 实测 |
| --- | --- | --- |
| `GroundSkyOrientation`：`σ` 积分、`StageFromENU ∘ ENUFromBody ∘ BodyFromSky`、`slerp` 接管 | `app/.../surface/GroundSkyOrientation.kt` + 单测 | JVM 通过 |
| 半球网格（仰角 ∈ [−1.5°, 90°]）替换整天球 | `app/.../surface/AtmosphereSky.kt` 等 | `land 5` 出图 |
| 大气渐变带 `HORIZON_BAND_DEG` | 同上 | **25° → 12°**（理由：舷窗竖直半视场只有 ±5.0°，25° 的带比整窗宽 5 倍，窗内份额恒为 0.92–1.0） |
| 距离雾改"近处不吃雾" | `terrainChunk.glsl` / `SurfaceColorizer` | `smoothstep(0.55V, 1.0V, d)`；见 [修改报告](../changes/2026-11-17-slice-h-haze-curve-and-sky-band.md) |

**反证（必须记住，否则会继续在错的层上优化）**：改完上面两处、同机位重拍 `land 5`，
整帧只变了 **334 / 4 456 512** 像素。2026-11-17 20:00 的第二次取证（BUG-0123 §12）把方法修正了：

| 探针 | 结果 | 能得出什么 |
| --- | --- | --- |
| 穹顶色调临时改洋红 | 窗内**天空**变洋红 | 穹顶 = 窗外那片天（§11 的"0 px"是探针无效） |
| `porthole force back` | 整窗变**白玻璃** | 这条不是"关掉地形"，不能当层归属证据 |
| 地形材质换顶点色 / 整条改雾曲线 | 窗内地面几乎不变（334 px） | 窗内那块地面**没有可辨识的地形特征** |
| `land 30000`（T3 拒绝接管） | 构图与 5 m 时相同（平直地平线 + 淡色地面） | **无法从画面上区分 T3 与 T2 谁在画** |

结论：切片 H 的几何与逻辑是对的，但**验收判据不能看"整帧有没有变好看"**。
下一步必须先做"地形调试标记色"这一次截图，把层归属钉死（计划 §10 未决项 9），再谈配方。

**2026-11-17 21:05 已钉死**（BUG-0123 §13）：清 `MaterialCache` + `BundleCache` 重打包后
`T3-POOL … 着色=24/24`，`DEBUG_TERRAIN_MARK=1` 时窗内**地平线以下整片地面都是洋红** ⇒
窗内那块地面**就是 T3 地形块**，没有 T2 / 代理球叠加，层归属这件事结束。
剩下"一块色块"是**未做的设计工作**，三条都已量出数字（同机位 `land 5`）：

| 缺口 | 数字 | 该做什么 |
| --- | --- | --- |
| 地面只画到 **490 m** | 真实地平距 `√(2Rh+h²)` = **11 638 m**（R = 13 544 501 m，h = 5 m）⇒ 只覆盖 **4.2%** | §8 步 6 扩壳（按地平距而不是固定 3 环） |
| 起伏落在最低一档 | 振幅 6 000 m，锚点高 13.2 m ⇒ `heightRatio ≈ 0.0022`；岩石阈值 0.06、雪线 0.62 都进不去 | ✅ **已修（2026-11-18）**：配色改**局部起伏**归一化（`h/(振幅×0.02)`）、岩石改**线性坡度**（阈值 0.04/0.18），见 [修改报告](../changes/2026-11-18-terrain-biome-local-relief.md)；雪线仍在「远场山脉」语义下按全球 `heightRatio`，贴地本就该为 0 |
| 天空是常量色 | 穹顶 = 常量色 + 12° 渐变带，无太阳 / 无星点 | §6.7 的"参考天空 / 渐亮" |

**这轮新增的判据（写进后续所有地形截图）**：打包前必须清
`editor-asset/src/main/res3d/probe/.CacheData/{MaterialCache,BundleCache}` + `editor-asset/build/spatial`，
否则 bundle 可能**混着旧材质**（实测同一构建里一部分地形块是标记色、一部分是正常着色，
见 BUG-0123 §13.1），任何 A/B 都不能用。

---

## 7. 切片 E 的目标口径：近处厘米级 / 远处放粗糙（贯穿 A–H 的总验收）

**这条不是新工作，是 A–D 的目标口径**（回答用户"近处毫米级/厘米级、远处放粗糙"）：

| 距离档 | 特征 | 实现 |
| --- | --- | --- |
| 脚下 0–5 m | 厘米级特征（照片土体 3.0 m 平铺 + 11.1 m 宏观层 + 0.42 m 碎石 / 0.12 m 土块 / 0.035 m 草叶），毫米级振幅 | **照片细节贴图（T5，§6.6.4）** + 片元锚点相对坐标（B）+ 真足迹（A） |
| 5 m–763 m | 米级到几十米级（石块 / 草丛 / 坡面） | 真几何顶点（L19/L17/L15）+ 片元细节（照片层 160 m 内淡出） |
| 763 m–10.7 km | 百米级（冲沟 / 谷地），随距离放粗糙 | 压缩远带 + 顶点色雾收边 |
| 地平线外 | 大气色 | 距离雾（`SurfaceColorizer`），平台无雾 |

**反例（2026-11-29 记）**：只用程序化值噪声承担近景颗粒时，画面读成「豹纹」——
标量值噪声在格心偏导恒为 0，多八度叠加即各向同性圆斑，且振幅摊到像素 ≤1 级 / 255。
判据：近景带 3×3 拉普拉斯能量与 5×5 局部 σ 必须显著高于「只有程序化噪声」的基线。
现在的承担者是照片细节层（§6.6.3），程序化噪声只留低频。

**"毫米级"分两种，代价不同（必须写进验收，否则会做出 1 m² 百万顶点的灾难）**：

- **视觉细节**（法线扰动 + 高频噪声，看起来有毫米级纹理）：数据现成，走片元着色器，正确且便宜。
- **几何位移**（顶点真毫米级起伏）：顶点数爆炸，不现实，不做。

**"看得见毫米"与"不闪"是两件事**（[`millimeter-tier.md`](millimeter-tier.md) §1）：

| 要什么 | 由谁保证 | 有效距离 |
| --- | --- | --- |
| **看得见** 1 mm 的起伏 | 像素足迹（≈1 mrad/px） | 只有 **1–2 m** 内（30 m 处 1 mm = 0.03 px） |
| **不闪**（两层差 1 mm 靠深度分开） | 深度量子（30 m 处 0.5 mm） | 直到 **30 m**（毫米档），50 m 卡边 |
| 贴地薄壳离地表多远 | `MillimeterTier.requiredNormalOffsetM` | ≤ 1 km；1 km 处要 2 m，已不是薄壳 |

---

## 8. 实施顺序（推荐，2026-11-17 按 R-T3-1 / R-T3-2 重排）

| 步 | 内容 | 出什么 | 阻塞 |
| --- | --- | --- | --- |
| 1 | 切片 **C 纯逻辑**（`TerrainStreamer` 状态机 + 槽位记账 + 注视方向优先）+ 单测 | ✅ **已落地（2026-11-17）**：`TerrainStreamer` 17 例，全量 2 213 例 0 失败 | 已完成 |
| 2 | 切片 **V3 探针**：三组 —— A 地面 far（`k=1.2`：1 / 4.65 / 10.7 / 40 km 逐档）· B 太空 far（≥ 1e12 m，**不许回退**）· C 接管带过渡档（t=0/0.5/1 连拍，**同时看天空朝向**） | ✅ **A 组已落地（2026-11-17）**：量子 0.4–1 m / 8–25 m / 120–150 m / 1 000–2 500 m，`q ∝ z²`、`LEQUAL`、>150 km 不可靠（§6.4.1）。B 组：本轮无渲染改动，关探针后太空基准帧正常。**C 组未拍**：接管带代码还不存在，留到步 6 | 无 |
| 3 | 切片 **D 第一档**：壳 10 m → **1 km** + `terrainRoot` + 槽池接线（顶点色 `UnlitMaterial`） | ✅ **已落地（2026-11-17 下午）**：`TerrainSurfaceRig` / `TerrainMeshPool` / `terrainRoot` 接线，`land 9` 时 24 块在画；距离雾已接 `observerPositionM`+`viewDistanceM`（`.tmp-shots/land9-fog.png` 已验地平线收边） | 已完成 |
| 3′ | 切片 **M0 / M1**（毫米档，[`millimeter-tier.md`](millimeter-tier.md)）：`MillimeterTier` 纯逻辑 + 单测，`surface mm` 读数 | ✅ **已落地（2026-11-17）**：阶梯 / 反解 / 薄壳让位 / 可见性 + 18 例；`surface mm` 指令 + 4 例解析 | 无（M1 可在步 3 前做） |
| 3″ | 切片 **M2 / M3**：`pinnedChunks` 常驻 + `placementFor` 薄壳单一入口 | ✅ **已落地（2026-11-17）**：M2 = `TerrainLodPolicy.millimeterPinnedChunks` + 9 例；M3 = `MillimeterTier.auditShell` + `surface mm used` + 6 例（当前无贴地薄壳实现，无构造器需改） | 无 |
| 4 | 切片 **F**：网格挂 `ShaderGraphMaterial`（新 `terrainChunk.glsl`，F1 机制 → F2 微细节，先 Lite 验流程） | ✅ **F1 已落地（2026-11-17 傍晚）**：`terrainChunk.glsl` 主函数（Lambert+色板+距离雾）+ `TerrainChunkMaterial`（15 端口节点图）+ `TerrainChunkShaderParams` + `TerrainMeshPool` 每槽位独立 `ShaderGraphMaterial` + `TerrainSurfaceRig` 上传时写参数 + 组合根开关 `TERRAIN_CHUNK_SHADER_PATH`；`land 9` 模拟器出图（陆地/海面/天空三层，KB 06 §4.0.4.3）。✅ **F2 已落地（2026-11-17 夜间）**：反照率细节（两八度值噪声）+ 微法线扰动（切平面有限差分）+ 跨块连续（`TerrainChunkDetailFrame` 的整数格号方案，22 端口）；`TerrainChunkShaderParamsTest` 锁端口三链，`land 9` 上传 24 槽位 0 失败（§6.6.2 / KB 06 §4.0.4.4）。**仍留到后续**：删法线顶点属性、删顶点色烘焙 | 步 3 ✅ |
| 4′ | 切片 **F0**（前置，**仅 T2 球面路径**）：§6.6.1 去绝对量 —— `altitudeM` / `invTwoRadiusM` 进片元，球面求交换切平面抛物面 | 命中距离从 ~0.5 m 量化降到 10 km 0.98 mm；贴地噪声不再跳格；与切片 F 正交 | 步 3（可与步 4 同批，但**必须先于真机帧率验收**） |
| 5 | 切片 **G1**：`canUseTerrainBand` 判据（视距 ≥ `sqrt(2Rh)`） | ✅ 判据本身已落地（`SurfaceDrawDistance.canUseTerrainBand` + 18 例）；**未接线**到 `SurfaceBandSelector` | 步 3 |
| 6 | 切片 **D 完整**：按步 2 结论扩到真正可用的壳半径（**40 km**，见 §6.4.2） | 近带视距 763 m → 8 km，再按 `k=1.2` 抬到地平距。**2026-11-17 21:05 实测缺口**：`land 5` 只画到 **490 m**，而该天体真实地平距是 **11 638 m**（R = 13.544e6 m）⇒ 地面覆盖率 4.2%，窗外"地面在近处断掉 + 一片淡色天" | 步 2 结论 ✅ |
| 7 | 切片 **G2 / G3**：四边形只在降级分支，产品调用点删除 | R-T3-1 达成。**2026-11-17 已确认**：T3 接管时 `hideSurfaceView()` 生效、层归属探针证明窗内地面就是地形（BUG-0123 §13）；**但产品调用点仍在**，删掉后才能去掉"同一块地面两条画法"的维持成本 | 步 4 + 5 |
| 8 | 切片 **H**：`GroundSkyOrientation`（纯逻辑 + 单测：`σ` 积分、三层旋转复合、`slerp`）+ 半球网格 + 无大气星空接线 | ✅ **已落地（2026-11-17 傍晚）**：`GroundSkyOrientation` + 半球网格 + 大气带 25°→12° + 距离雾改 `smoothstep(0.55V, 1.0V)`（§6.7.1）。⚠️ **同机位 A/B 只变 334 像素**：窗内那片由窗面层选择决定，不由穹顶/地形着色器决定 ⇒ 验收要等步 7（根因 F）先修 | 已完成 |
| 9 | 真机验证：深度、帧率、远带压缩比例、九段着色器 | 数字进预算 | 步 6 + 7 + 8 |

**为什么先做 1 km 档而不是直奔 60 km**：

- 1 km 壳的 float32 ulp 是 **0.06 mm**，几何精度毫无风险，能先把"锚点系 / Transform / 槽池"这三件
  与深度无关的事验完；
- 深度的风险只在"近 0.1 m 到远 40 km"这个 4×10⁵ 的比值上（V3 已测：40 km 处量子 ~2 km），
  所以 1 km 档先用"深度毫无风险"的距离把几何链路验通，再按 §6.4.2 的分档扩；
- 每档都是同一个变量的一个值（壳半径），改回去只改一行 —— 符合"两版只切在组合根"。

---

## 9. 风险与禁止项

| 禁止 | 为什么 |
| --- | --- |
| ❌ 用窗面四边形充当产品路径的世界内容 | R-T3-1；无透视、立体深度错在窗面距离、地平线被窗框截断 |
| ❌ 把"GPU 优先"读成"顶点也在 GPU 生成" | 平台无 compute / geometry shader；宏观顶点必须 CPU |
| ❌ 在着色器里用 `direction × (R/λ)` 当噪声坐标 | float32 在 6371 km 上 ulp 0.5 m，k 到 1e6 就崩 |
| ❌ 指望 float64 渲染 | 顶点入口是 Float，GLSL ES 无 double；正解是锚点相对坐标 |
| ❌ 在片元里用 `radiusM` / `eyeDistanceM` 这类绝对量求交 | 两个 6.4e6 量级数相减，9 m 的命中距离被量化到 0.5 m（§6.6.1）；改成 `altitudeM` + `1/(2R)` |
| ❌ 设计顶点级 hi/lo（`positionHigh`/`positionLow`）或 uint16 顶点 | 通道不存在：`MeshModel` 只有位置/法线/颜色（KB 06 §4.0.5.1） |
| ❌ 靠深度缓冲给 40 km 以外的层次分前后 | 40 km 处量子 ~2 km、~150 km 以上根本不遮挡（§6.4.1）；远景层次只能分层 + 绘制顺序 |
| ❌ 让贴地薄壳与地表同深度、指望"后画盖住" | 比较函数是 `LEQUAL`（同深度后画者胜）⇒ 换个视角就跳；薄壳必须让开 ≥ 一个量子 |
| ❌ 每块一个 `MeshResource`、进 T3 时建 | 0.66 s × 27 = 18 s 停顿 |
| ❌ 把天体坐标（6371 km）直接给顶点 | float32 ulp 0.5 m |
| ❌ 用 `delay()` 等槽位就绪 | 时间是机制，不是同步机制（`modular-decoupling.mdc`） |
| ❌ 碰撞查渲染网格 | LOD 一变碰撞就变 |
| ❌ 真机帧率用模拟器数字填预算 | `shared-knowledge-base.mdc` 档位纪律 |

---

## 10. 未决项（按开工前必须答）

1. ~~**壳半径最终值**~~ **已定（2026-11-17）**：**40 km**（V3 实测：40 km 处量子 ~2 km，再远深度不再分前后）。
   首档仍按 §8 先做 **1 km**（把锚点系 / Transform / 槽池验通），再扩到 40 km。
2. **远带压缩比例**：÷4 是 §8.3 的示例值，未实测；真机量出"地平线处块边长与视距"后再定。
3. **按窗过滤的输入**：地形块按窗法线过滤，还是复用 `GazeConeLod` 的锥？首片建议直接按
   "窗心方向 + FOV + 余量"过滤，不做平滑（玩家在房间里看窗外，头基本不动）。
4. **槽位数**：24（拍板）还是按窗过滤后实测的 12–18 —— 以实测为准，24 是上限不是目标。
5. **远场角径门槛**：≥ 0.5° 用网格 / < 0.5° 用 impostor（[修改报告](../changes/2026-11-17-celestial-3d-mesh-and-gpu-first.md) §2.5）——
   **待负责人拍板**。0.5° 在 2064 px 宽屏上约 18 px。
6. **P-GPU-1**：真机版 9 段着色器能否降到模拟器可编译（只在前两段保留 `uvec2` 64 位哈希）。
   成立 ⇒ 模拟器可直接验 GPU 路径，CPU 光栅退役。
7. **V11（已定）**：`sqrt(2Rh)` 视距判据的 `k = 1.2`（拍板）；40 km 封顶 ⇒ T3 覆盖到 h ≈ 87 m。
8. **片元代价**：只能真机量（KB C70）。模拟器上任何"着色器变快了/变慢了"的结论都不成立。
9. **"窗内那块地面到底是谁画的" —— 当前"效果极差"的主因，优先级最高**（2026-11-17 20:10 更正）：
   实测：`land 5` 时 `T3-DIAG 在画=24 失败=0`，但 ①把地形材质换成顶点色、②把雾曲线整条改掉，
   窗内像素几乎不动（334 px / 4.5 M）；③`land 30000` 让 T3 拒绝接管后，窗外构图与 5 m 时**结构相同**
   （都是"平直地平线 + 一片淡色地面"）。所以现在**无法从画面上区分 T3 与 T2 谁在画**。
   做法：先给地形材质加一个**调试标记色**（洋红），一次截图判定归属，再决定修着色还是修绑定。
   详见 BUG-0123 §12（根因 F「窗面层判成星空」已撤回 —— `显示=星空` 就是 Portal 正常态）。

---

## 11. 与既有文档的关系

- 本方案是 [`landing-next-implementation-plan.md`](landing-next-implementation-plan.md) §5（阶段 T3）
  的**可执行展开**；§5 的行业依据（Geometry Clipmaps / 立方球实践）仍是本方案的来源。
- 拍板记录（槽位池、预热窗口、24 槽）在 `landing-and-terrain.md` §6.5 / §11，本方案不推翻，只补
  "按窗过滤"与"壳半径分级"两处 §8 未定档的数值。
- 近场毫米档（深度契约 / 薄壳让位 / 常驻 / 可见性边界）见 [`millimeter-tier.md`](millimeter-tier.md)，
  它是本方案 §6.4.2 与 §7 的展开，不新增渲染层。

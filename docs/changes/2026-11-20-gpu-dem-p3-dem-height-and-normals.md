# 修改报告：GPU 路径接管真实高程（ADR-0024 · P3，四向邻域法线）

- 日期：2026-11-20
- 触发：BUG-0154（低空舷窗只剩天空）的根因之一 `supportsGpuPath` 排除 `usesRealElevation`
- 影响面：需求 · 设计 · 代码（`surface` / `debug` 包；`editor-asset` 的 `.usda` 与 GLSL）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计 | `PlanetSurfaceRecipe.supportsGpuPath` = `!usesRealElevation && …`，真实高程天体一律退回 CPU 光栅 | 去掉 `!usesRealElevation`；是否用 DEM 由着色器端口 `demRealElevation` 决定 | ADR-0024 §14；负责人 2026-11-20 选 N1 |
| 2 | 设计 | GPU 高度 / 法线只有三段程序化频带 | DEM 米（贴图）+ 26 km 细节（护栏让位）；法线 = DEM 四向中心差分（一个纹素）+ 细节项足迹差分 | 同上 |
| 3 | 实现 | 材质图 3 个 `ND_image_color3`（探针 / 物理 uv / 整幅预览） | 每份材质 7 个（+ 东 / 西 / 南 / 北邻域），端口 `Default_37..40` 接邻域、`Default_41` 接真实高程标志，输出顺延 `Default_42` | 同上 |
| 4 | 调试 | `surface gpu debug 0-22` | `0-23`（23 = 邻域采样对拍：`0.5 + 40·(北 − 中心)`） | 需要一条能证明"四向真的采到不同纹素"的判据 |
| 5 | 实现 | `PlanetSurfaceView.shaderRequest` 的振幅固定用 `terrainBaseAmplitudeM`（6 000 m） | 有途径声明的 `preferredAmplitudeM` 就用它（真实高程 11 500 m） | 否则 DEM 的高差会被 6 000 m 量程夹掉，与 CPU 侧的 `heightRatio` 口径不一致 |

## 2. 展开

### 2.1 邻域偏移必须取「一个 DEM 纹素」

- **原来的想法**：沿用 `psNormalAt` 的步长 `足迹 × 1.5`，换算成 uv 后作为邻域偏移。
- **实测结果**：近景足迹 60–96 m，而 DEM 纹素 19.5 km，`Δu ≈ 1e-5` ⇒ 四个邻域采样
  **全部落回中心纹素**，`debug 23` 满屏恒灰 188（= 线性 0.5，差为 0），法线会完全平掉。
- **现在的做法**：`Δu = 1 / 2048`、`Δv = 1 / 1024`（一个纹素），由 Kotlin 每帧写进
  `DemUvOffsetU_in1` / `DemUvOffsetV_in1`；同一档立刻出现 179–245 的真实差异。
- **为什么不用屏幕足迹**：DEM 的地形信息本来就只有纹素尺度以上；更细的起伏只能由
  程序化细节项提供（本轮取 26 km 一段，因为 2.8 Mm 大陆段与 360 km 山脉段已由 DEM 提供，
  再叠一次就是双计）。

### 2.2 海陆符号不许翻转

细节项按 CPU 侧 `taperDetailToDemSide` 的同一式子让位：
`d' = d · |dem| / (|dem| + |d|)` ⇒ `|d'| < |dem|` 恒成立 ⇒ `sign(dem + d') = sign(dem)`。

### 2.3 真实高程标志走端口，不做推断

`.usda` 新增 `DemRealElevation` 节点（恒等加法 + 未接线输入），Kotlin 写 0 / 1。
不选「有没有绑上贴图」的推断：绑不上时着色器没法知道，会把 8 条灰带当地形，
画面不报错但地形全错。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/architecture/ADR-0024-gpu-dem-texture-channel.md`](../architecture/ADR-0024-gpu-dem-texture-channel.md) | 新增 §14：P3 改动清单、纹素偏移的坑、验证表与未验证项 |
| [`docs/design/landing-and-terrain.md`](../design/landing-and-terrain.md) | §5.2.1 与 §5.2.3 的「真实高程禁用 GPU 路径」改为现在的口径 + 未取证提示 |
| [`docs/knowledge-base/pico-emulator/06-api-surface.md`](../knowledge-base/pico-emulator/06-api-surface.md) | 新增 §4.0.17：邻域采样偏移小于一个纹素时四向必然同值（判据与修法） |
| [`docs/bugs/BUG-0154-low-altitude-window-shows-sky-only.md`](../bugs/BUG-0154-low-altitude-window-shows-sky-only.md) | 关断条件已消失；状态改为「待人工画面取证」 |
| [`docs/handover/handoff-2026-11-20.md`](../handover/handoff-2026-11-20.md) | §13 本轮进展与下一步 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:editor-asset:spatial_pack_task` + `list_params.py Dem` | 两份材质各 144 参数，含 4 个 `Dem*Image_file` / 两个 uv 偏移 / `DemRealElevation_in1` | 模拟器已验证 |
| `debug 23`（`relief earth-dem` + `land 3000`） | 灰度 179–245（非恒定）⇒ 四向采样落在不同纹素 | 模拟器已验证 |
| `surface gpu on` 判据行 | `T2=激活 … 接管=地球 … 足迹=60.6m GPU参数=有`（真实高程天体已上图） | 模拟器已验证 |
| 绑定日志 | `DEM 贴图已绑` / `DEM 预览贴图已绑` / `DEM 四向邻域贴图已绑` 三条齐 | 模拟器已验证 |
| GPU / CPU 同机位画面 | 窗心区亮度分布差异大（std 52.8 vs 18.0），统计不足以判对错 | **未验证** |
| `:app:testDebugUnitTest` | 2737 例 0 失败 | 模拟器已验证（JVM） |

## 5. 未决问题

1. **画面未人工取证**：GPU 与 CPU 光栅同机位两帧（`.tmp-shots/p3-gpu-dem.png` / `p3-cpu-dem2.png`）
   需要人眼判断地貌是否一致、法线是否过硬或翻折。
2. `debug 2`（法线色）在 DEM 模式仍调 `psNormalAt`（程序化），取证前要同步改。
3. `psDemNormalAt` 的坡度权重（当前 1.0）与 26 km 细节段是否够用，需要按画面调。
4. 反照率仍是程序化色板（P2 只做了高程通道），海岸线与山色仍未对齐。

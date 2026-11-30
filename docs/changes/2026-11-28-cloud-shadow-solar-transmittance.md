# 修改报告：地表云影改按太阳方向体积透过率（不再垂直投影）

- 日期：2026-11-28
- 触发：负责人反馈「地上的云影太规则，完全是云的边缘形状到地面的投影，效果太差」，
  要求比较「光影优化」与「取消云影」两条方向后给结论
- 影响面：需求（云影的验收口径）· 设计（`docs/design/surface-visuals-research.md` §4 对照表、
  `docs/design/petalwake-and-star-citizen-research.md`）· 代码（`surface` 包 + 两份着色器）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计（云影算法） | 沿**径向**（地表法线）取一次云密度：`shadow = 1 − 0.34 × density(anchorDir)` | 沿**太阳方向**对云体积求透过率：`shadow = 1 − 0.34 × (1 − T)`，`T = psCloudSunTransmittance(地表点, sunDir, …)` | 负责人选定 `a2`（见 [方案分析](../plans/2026-11-28-cloud-shadow-option-analysis.md)） |
| 2 | 设计（阴影几何） | 影子永远落在云的正下方，与云逐像素同形 | 影子落在云的**背光侧**，位移 `d = h / tanθ`（云底 750 m：60°/20°/10° → 0.62/2.95/6.10 km） | 同上，几何推导见方案分析 §4.1 |
| 3 | 设计（阴影强度） | 满云一律 −34%（台阶式），薄云与厚云同深 | 由光学厚度决定：厚云接近 −34%，薄云几乎无影；低日角光程变长而略加深 | 同上 §2.2 |
| 4 | 设计（云量口径） | 影子另乘 `PS_CLOUD_SHADOW_COVERAGE = 0.80`，影子比画出来的云更零星 | 去掉该系数，影子与可见云用**同一个 `coverage`**，形状才对得上 | 自查发现：0.80 是垂直投影时代的补偿项，换成透过率后只会让边缘错位 |
| 5 | 设计（步长） | 自阴影与地表云影共用固定 1200 m 光程步长 | 地表云影按太阳高度角放大步长：`step × clamp(1/max(sunUp, 0.08), 1, 3)`，保证低日角时 3 步仍能穿过云底 | 20° 时 `h/tanθ ≈ 2.1 km`，固定 1200 m × 3 步只覆盖 3.6 km 的斜距，勉强；放大后覆盖 10 km |

## 2. 每条变更的展开

### 2.1 为什么选「光影优化」而不是「取消云影」

方案分析里量到的是：现实现的「影子掩膜」与「云密度掩膜」同形 IoU **恒为 1.000**（同一场、同一方向，
影子就是云的复制品），这解释了反馈里"完全是云的边缘形状到地面的投影"。
取消（B）能消掉穿帮，但会丢掉云与地面唯一的耦合，而且省不到可测的帧
（云影是 1 次密度采样，主步进是 32 次）。
**A2** 的成本是 +3 次体积密度采样（≈ +2% 云合成开销），收益是几何正确 + 强度分层，
按第一性原理「原则 1 模拟效果最佳」优先，选 A2。

### 2.2 实现位置

| 文件 | 改动 |
| --- | --- |
| `editor-asset/.../planetSurface.glsl` | `psCloudSunTransmittance` 新增 `float stepM` 形参；`psCompositeCloudDecks` 的云影块改成沿 `sunDirBody` 从 `anchorDir × radiusM` 起算；删 `PS_CLOUD_SHADOW_COVERAGE` |
| `editor-asset/.../planetSurfaceLite.glsl` | 同上（模拟器版，逐字镜像） |
| `app/.../surface/CloudField.kt` | 新增 `Sampler.sunTransmittance(...)`；`shade` 改用它；删 `SHADOW_COVERAGE_FACTOR`；新增 `SHADOW_STEPS_CPU = 2` |
| `app/.../surface/CloudLayer.kt` | `compositeVolumeInto` 的云影块改调 `sampler.sunTransmittance` |
| `app/src/test/.../CloudFieldParityTest.kt` | 去掉 `PS_CLOUD_SHADOW_COVERAGE` 的常量核对；新增「云影按太阳方向求透过率_不再退回垂直投影」（4 条结构锁 + 2 条 CPU 调用锁） |
| `app/src/test/.../CloudLayerTest.kt` | 新增 2 例：透过率边界（云量 0 / 零步 = 1）、随云量单调不增且落在 (0, 1] |

GLSL 里的关键三行（两份着色器相同）：

```glsl
vec3 shadowPoint = anchorDir * radiusM;
float sunUp = dot(anchorDir, sunDirBody);
float shadowStepM = PS_CLOUD_LIGHT_STEP_M * clamp(1.0 / max(sunUp, 0.08), 1.0, 3.0);
float sunT = psCloudSunTransmittance(shadowPoint, radiusM, radiusM, footprintM, coverage,
                                     sunDirBody, warp, volumeSeed, deck, deckEdge, towerSeed, shadowStepM);
vec3 base = color * (1.0 - shadowAmount * PS_CLOUD_SHADOW_STRENGTH * (1.0 - sunT));
```

### 2.3 为什么复用 `psCloudSunTransmittance` 而不是新写一个

它已经是云自身的受光函数（3 步沿太阳方向的光学厚度积分 + `exp(−τ)`），
输入只差「从哪开始、走多长」。复用意味着**影子和云的自阴影用同一套光学参数**，
不会出现"云被照成这样、影子按另一套消光算"的裂缝；也让 GLSL 与 Kotlin 的镜像面只多一个形参。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/surface-visuals-research.md` §4 云影行 | 「投影到云层高度取样 / 有（强度 0.34）」→「沿太阳方向求体积透过率，影子按 `h/tanθ` 落到背光侧」 |
| `docs/design/petalwake-and-star-citizen-research.md` §5 已有能力 | 云影一条补「2026-11-28 起按太阳方向体积透过率」 |
| `docs/plans/2026-11-28-cloud-shadow-option-analysis.md` §6 | 追加「选定与落地」：A2 已实施、量到的数字 |
| `docs/changes/README.md` | 本报告一行索引 |
| `docs/index/files.md` | `CloudShadowProjectionHarnessTest.kt` 的探针数字按最近一次运行更新（0.583 / 0.475） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `CloudShadowProjectionHarnessTest`（JVM，定量对照台） | 现实现同形 IoU **1.000**；沿太阳方向后：60° / 20° / 10° 的 IoU = **0.729 / 0.583 / 0.475**，逐像素均差 0.0138 / 0.0221 / 0.0282；偏移量 621 m / 2 954 m / 6 097 m，与 `h/tanθ` 一致（图见 `app/build/cloud-shadow-projection/`） | 模拟器已验证（纯函数级） |
| `CloudFieldParityTest` + `CloudLayerTest` + 全量 `:app:testDebugUnitTest` | 0 失败 | 模拟器已验证 |
| `tools/asset/pack-shaders.ps1` | bundle 重打成功（1 637 141 字节），`.material` 里能搜到 `psCloudSunTransmittance`（3 / 4 次），说明新代码真的进了包 | 模拟器已验证 |
| `:app:assembleDebug` + `adb install` + 地表 / 轨道两种取景 | 装包成功、无闪退；地球落地帧正常（均值 161–164、无黑块） | 模拟器已验证（仅"没坏"） |
| **画面判据**（影子变软 / 偏移 / 低日角淡出） | **未人工目视**：本轮截图我无法自己判读，需要负责人看一眼 | **未验证** |
| 画面判据的取证尝试（30 km 舱内，`sun phase 60 / 20` × `cloud coverage 0.44 / 0`，共 4 帧） | **读数作废**：截图通道停在 `land 30000` 重建后的第一帧 —— `turn` / `sun phase` / `porthole force` / `hud` 四种改法各拍一帧与改前**逐像素相同**（max=0），说明拿到的四张是同一张图；`focus-window.ps1` 调前台也无效。已按 KB **C20** 追加记录（同机位改参数的 A/B 必须在两帧之间夹一次 Stage 重建） | 未验证 |
| 贴地（出舱后）地面亮度随太阳高度角变化（`sun phase 45` vs `10`，同机位） | 整幅均值 164.7 → 146.5、逐像素均差 **33.0**、`>20` 占 **59.7%**，差异成大片块状 ⇒ 出舱地面确实受太阳方向强烈影响，与 **地形自阴影 / 坡向漫反射**一致（`terrainChunk.glsl` 没有云项，见 §5） | 模拟器已验证（读数） |

## 5. 没覆盖的

- **真机帧成本**：+3 次密度采样在模拟器上量不出来（模拟器帧率不代表真机），
  仍挂在待办「真机量 32 步 + 地形 +2 宏观采样的帧预算」上；超预算的退化路径是 A1（只偏移、不取值）。
- **影子最大强度**（0.34 是否该提到 0.45–0.5）：要人眼在低空下降段定。
- **T3 贴地地形（`terrainChunk.glsl`）本身没有云影**：它只有地形自阴影（地平线图），
  `SurfaceWorldRig` 也没把云量传给地面材质。所以本轮修的是**看得见行星地表**的两条路：
  舷窗 GPU 着色器（轨道 / 下降）与**低空舱内窗口**的 CPU 光栅
  （`TerrainSurfacePainter` → `GpuCloudMarch.compositeVolumeInto`，足迹 < 64 m）。
  若要在出舱后的地面上加云影，得多一条每帧通道（云影贴图或共享噪声场），成本高一个量级，
  本轮不做。

## 6. 未决问题

1. 负责人看到的「地上的云影」是**低空舱内 / 舷窗看行星**（本文覆盖的路径），还是
   出舱贴地后脚下的暗块（那条路是 `terrainChunk`，没有云项，暗块来自地形自阴影 /
   地貌省）。若是后者，需要单独立项：给地形加云影要多一条每帧通道。
2. 20° 太阳高度角时 3 步里只有 1 步落在云层内（`alt 1 799 m`）。画面会不会出现"影子忽有忽无"的
   空间跳变，需要低头看一段地表再定；若明显，把 `SHADOW` 的光程采样从 3 步提到 4 步（+1 次采样）。

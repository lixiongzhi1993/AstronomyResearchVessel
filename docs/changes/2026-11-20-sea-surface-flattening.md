# 修改报告：T3 深海块几何压到海面（方案 A，GPU 片元路径）

- 日期：2026-11-20
- 触发：用户反馈 —— 「这张图看起来是天空云层，而不是太平洋」；随后拍板方案 A；
  补充约束「渲染需要使用 gpu 路径」
- 影响面：设计 · 代码（`surface` / `surface.adapter` / `surface.gpu`）· 测试

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计（渲染几何） | T3 地形块顶点一律用 `field.heightM`，深海块因此画在**海床**上（太平洋 4 542.8 m 之下） | 天体有液态水、且整块顶点都在水面以下（`max(height) < 0`）时，顶点压到海面球面 `方向 × R`，法线取径向；块锚点搬到水面；裙边根也设在水面 | 用户拍板 A + BUG-0153 根因（距离雾锚点与渲染锚点相差 4.5 km ⇒ `haze=1`） |
| 2 | 设计（参数语义） | 一个 `anchorHeightM` 同时表示"块画在哪"与"水深从哪量" | 拆成两个：`anchorPositionM`（渲染位置 = 水面）与 `seabedHeightAtCenterM`（水深基线 = 真实海床高） | 压平后径向高度为 0，若同时把 `anchorHeightM` 写 0，片元会判成 0 m 高的陆地，水面分支不执行 |
| 3 | 设计（路径边界） | —（无此开关） | 压平**只在 GPU 片元路径**开启（`shaderMaterialPath != null`）；顶点色降级路径不压平 | 用户「渲染需要使用 gpu 路径」；顶点色路径把光/雾烘进顶点色，几何挪了会颜色错位 |
| 4 | 遥测 | `T3-DIAG` 无海面计数 | 新增 `海面=<压平槽位数>` | 让"压平生效"与"画面像水"分成两条独立证据 |
| 5 | 测试 | 无 | `TerrainChunkSeaSurfaceTest` 5 例：压平几何 / 水深基线 / 不压平保持原样 / 陆地逐位不变 / 干天体不压平 | BUG-0153 的回归锁 |

## 2. 每条变更的展开

### 2.1 深海块几何压到海面

- **原来的设计**（[`docs/design/landing-and-terrain.md`](../design/landing-and-terrain.md) §5.2.6
  末段原文）：「T3 没有独立的水面几何 —— 水色是"海床按深度着色"，停在海面时那块着色面在
  2 km 之下（深水区像悬浮、近岸会看出水面下陷）。」
- **新的设计**：
  - 判据：`hasLiquidWater && 块内全部网格顶点 heightM < 0`（用网格顶点最大值，不用块中心，
    否则近岸块会被整块压平、把海岸线抹掉）。
  - 几何：顶点位置改成 `direction * bodyRadiusM - renderAnchorPosition`，法线取 `direction`
    （球面水面的外法线）；裙边根部 `constantSurfaceHeightM = 0.0`。
  - 锚点：`anchorPositionM = direction * bodyRadiusM`，块模型按 `frame.toBodyOffset(anchorPositionM)`
    摆放 ⇒ 距离雾的 `eyeOffsetFromAnchorBody` 从"海床 4.5 km 外"变成"水面 5 m 外"。
  - 水深：`seabedHeightAtCenterM` 仍传真实海床高（−4 542.8 m），片元的 `heightM` 于是是
    负的水深，`tcShadeWater` 正常执行 —— 波法线、菲涅耳、掠射高光、深度吸收全部保留，
    且**都在 GPU 片元阶段算**。
- **为什么改**：修前 36 块全部沉在海床，`distanceM ≈ 4 547 m` 超过雾饱和 1 832 m ⇒
  `haze = 1` ⇒ 整窗被涂成 `TC_SKY`。这不是"没有水面"，而是"有水面却被距离雾吃掉"。
- **影响**：
  - `TerrainChunkMeshBuilder.build`（压平分支）、`ChunkMesh`（三个新字段）、
    `TerrainMeshPool`（`Slot.seaSurface` + `isSeaSurfaceSlot`）、`TerrainSurfaceRig`
    （开启开关、拆锚点、地平线阴影 UV 基按海面重算）。
  - 近岸 / 浅水会看到按块量化的水色与泡沫；浅水看不见水底。
- **没覆盖的**：
  - 方案 B（每顶点水深的独立海面壳层）没做；近岸观光需要它。
  - T0/T1/T2 高度下的海面没有同类处理（T2 曲壳带仍画海床），本条只改 T3。
  - 顶点色降级路径仍是"整窗天空色"，属于已知降级行为。

### 2.2 渲染锚点与水深基线分离

- **原来的设计**：`writeShaderParamsIfEnabled` 只有 `anchorBodyM / anchorHeightM` 一对，
  既是模型位置又是水深基线。
- **新的设计**：模型位置与视距用 `chunk.anchorPositionM`（水面）；`anchorHeightM` 用
  `chunk.seabedHeightAtCenterM`（海床）。两者只在压平块上不同，非压平块逐位相等。
- **为什么改**：见第 1 节第 2 行。这是"几何位置改了而语义没变"的典型，必须显式拆开。
- **影响**：`TerrainChunkShaderParams` 文档、`TerrainSurfaceRig.writeShaderParamsIfEnabled`。
- **没覆盖的**：无。

### 2.3 只在 GPU 片元路径开启

- **新的设计**：`flattenSubmergedToSeaLevel = shaderMaterialPath != null`。
- **为什么**：负责人补充约束；且顶点色路径的雾与光照已烘进顶点色，几何位置与烘色时的
  假设不一致会错色 —— 宁可保持旧的降级外观，也不引入"位置对、颜色错"的第三种状态。
- **影响**：`TerrainSurfaceRig.submitBuilds`。
- **没覆盖的**：降级路径若长期存在，需要单独设计（它是唯一仍会整窗天空色的路径）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/design/landing-and-terrain.md`](../design/landing-and-terrain.md) | §5.2.6 表格「地形面」消费者加例外说明；「未决：没有独立水面几何」整段换成方案 A 的现行规则与代价 |
| [`docs/bugs/BUG-0153-…`](../bugs/BUG-0153-ocean-surface-missing-so-window-is-haze.md) | 状态改「已修复 · 模拟器已验证」；补 §5 验证数据、§6 三条判据、§7 教训 3 与 5、§9 边界 |
| [`docs/bugs/README.md`](../bugs/README.md) | BUG-0153 的状态、锁、验证列；症状表加 `海面=` / 压平两个探针词 |
| [`docs/index/files.md`](../index/files.md) | 登记新测试文件（探针：海面块压平 / 水深基线 / 距离雾锚点 / 径向法线 / 陆地不变） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `TerrainChunkSeaSurfaceTest` | 5 例全绿（含"陆地块开压平也逐位不变"、"干天体不许压成海面"） | JVM |
| 全量单测 | `.\gradlew.bat :app:testDebugUnitTest` 全绿 | JVM |
| 模拟器 `land 5 2 0 180` + `landing start` | `T3-DIAG 离地=5.00m 接触面高=0.0m 地形高=-4542.8m 槽位=36 占用=36 海面=36 着色=36`（全部压平且全部走 GPU 片元材质） | `模拟器已验证` |
| 窗内竖直剖面（同机位） | y≈1150 `(156,176,196)` → y≈1410 `(81,106,124)` → y≈1540 `(63,92,109)`：上亮下暗的蓝面 + 掠射反射 | `模拟器已验证` |
| A/B 逐像素差（修前 vs 修后同机位） | 平均差 40.7/255，差异 > 8 的像素 73.2%（修前整块中性灰 `(146,152,159)`） | `模拟器已验证` |
| 陆地回归（撒哈拉 23°N 10°E 5 m） | 仍是暖沙、中性灰不出现；几何逐位不变有 JVM 锁 | `模拟器已验证`（人眼） |
| 真机 | 未测 | `未验证` |

## 5. 未决问题

1. **近岸 / 浅水的量化代价**：块内水深退化成"块中心常量"，块边长 19–610 m 时浅滩会看到
   按块跳变的水色。要解决就是方案 B（每顶点水深），需要独立海面壳层 + 重开 bundle 回合。
2. **T0/T1/T2 的海面**：低空 100 m 时地形块是 T2 曲壳带，仍按海床画、仍会被距离雾吃掉。
   另有 `relief earth-dem` 下 T2 退回 CPU 光栅（`PlanetSurfaceRecipe.supportsGpuPath` 第三条判据），
   与"渲染必须走 GPU"这条约束冲突，需要单独立项。
3. **顶点色降级路径**：目前不压平，保持"整窗天空色"。是否要在该路径上做 CPU 版压平（雾改用
   水面锚点）待定。
4. **人眼观感未复核**：像素剖面能证明"是蓝色水面"，但"像不像太平洋"仍需负责人看一眼。

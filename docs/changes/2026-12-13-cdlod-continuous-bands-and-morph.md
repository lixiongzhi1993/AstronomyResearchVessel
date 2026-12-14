# 修改报告：CDLOD 频带裁剪改逐顶点距离连续 + morph 口径统一（消除方块悬崖）

- 日期：2026-12-13
- 触发：自查发现（模拟器 200 km 高度截图出现大量「正方形未拼接方块」；对照 OVGrid / nickyvanurk / cuberact 三个开源实现定位根因）
- 影响面：设计 · 代码（`surface/cdlod/` + `editor-asset/…/cdlodVertex.glsl` + `CdlodVertexScene.usda`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计口径 | `CdlodBandBudget.maxBandFor(level, radius)` 按**四叉树 level** 离散取频带上限 | `maxBandForDistance(distM)` 按**逐顶点到相机球面距离**连续取（`nyquist = dist × 0.1`） | 违反 C2「高度是方向的纯函数、与 level 无关」；OVGrid「距离决定 octave」 |
| 2 | 实现修正 | morph 偶顶点高度 `eh = cdHeight(evenDir, maxBand)` 用**当前节点** maxBand | `evenDist` → `cdMaxBand(evenDist)` → `eh`，用**偶顶点自己的距离**重算频带 | nickyvanurk「morph 后直接重采样全局高度函数」 |
| 3 | 设计细化 | morph 因子线性 `clamp((dist-lodStart)/span)` | `smoothstep(lodStart, lodEnd, dist)`（C1 连续、端点导数为 0） | nickyvanurk 同款，零成本 |
| 4 | 实现修正 | 节点选择用**中心距离** `centerWorldM.distanceTo(cameraBodyM)` | **最近点距离** `nearestSurfaceDistanceM`（四角 ∪ 四边大圆弧最近点） | 设计 §3.6 本就写「最近点」；实现偏离设计 |
| 5 | 实现修正 | per-instance `maxBand` 随节点 level 传给 GPU | 移除 per-instance `maxBand`；customData[6] 保留为废弃槽位（恒 0） | GLSL 顶点分支自算 `cdMaxBand(dist)`，不再需要该槽 |

## 2. 每条变更的展开

### 2.1 频带裁剪改逐顶点距离连续（核心）

- **原来的设计/实现**：`CdlodBandBudget.maxBandFor(level, radius)` 按节点 level 取频带上限，
  per-instance 传给顶点着色器；相邻 level 差 1 个频带（L6↔L7 处 band 4 振幅 550 m、
  3σ 峰值 >1.6 km），共享边界两侧高度悬崖 —— 画面里的「正方形方块」主因。
- **新的设计**：GLSL 内新增纯函数 `cdMaxBand(dist)`，`dist = distance(cameraBody, dir*radiusM)`
  是**顶点到相机的球面距离**（不含地形高度），`nyquist = dist × 0.1`，频带上限 = 满足
  `波长 ≥ nyquist` 的最高频带。相邻节点共享边上的顶点 `dist` 逐位一致 ⇒ maxBand 一致 ⇒
  高度一致，悬崖数学上闭合。CPU 侧 `CdlodBandBudget.maxBandForDistance` 是 GLSL 的 JVM 镜像。
- **为什么 `nyquist = dist × 0.1`**：leaf 细分边界 `dist ≈ levelSize × 2.5`（`LOD_DIST_SCALE=5`
  的 0.5 系数），顶点间距 = `levelSize / 8`，奈奎斯特 = `2 × 间距 = levelSize / 4 = dist / 10`。
  与旧 level 口径在 leaf 边界**逐位等价**（`CdlodBandBudgetTest.leaf boundary distance maps to the same band` 锁死），
  所以「改口径」不改变每个 leaf 该算多少段，只消除边界处的离散台阶。
- **影响**：`CdlodBandBudget.kt`（API 变更）、`cdlodVertex.glsl`（新增 `cdMaxBand`）、
  `CdlodInstanceStreamer.kt`（不再算 per-instance maxBand）、`CdlodVertexScene.usda`（槽位废弃）。

### 2.2 偶顶点高度用偶顶点自己的距离重算

- **原来的实现**：`eh = cdHeight(evenDir, bodySeed, maxBand)`，偶顶点高度带的是**当前节点**的
  maxBand；即使 `morphK = 1.0`，奇顶点收敛到的也不是粗邻居在偶顶点处的真实高度。
- **新的实现**：`evenDist = distance(cameraBody, evenDir * radiusM)` →
  `eh = cdHeight(evenDir, bodySeed, cdMaxBand(evenDist)) − CD_SEA_LEVEL_M`。morphK=1 时奇顶点
  精确落到粗级网格高度。

### 2.3 morph 因子改 smoothstep

- **原来的实现**：`clamp((dist − lodStart) / span, 0, 1)` 线性插值，起止点导数不连续。
- **新的实现**：`smoothstep(lodStart, lodEnd, dist)`（`t²(3−2t)`），C1 连续、端点导数为 0。
  Kotlin `CdlodMorph.morphFactor` 与 GLSL 位对位（同一 `t²(3−2t)` 形态）。

### 2.4 节点选择改最近点距离（实现回到设计）

- **原来的实现**：`distM = centerWorldM.distanceTo(cameraBodyM)`（块中心距离）。
- **新的实现**：`nearestDirection(node)`（四角 ∪ 四边大圆弧里离天底最近的方向）× `bodyRadiusM`
  到相机的距离。与 morph 的顶点距离（GLSL `distance(cameraBody, dir*radiusM)`）同口径。
  设计 §3.6 原文就是「相机到节点最近点的 3D 距离」，实现曾偏离，本轮拉回。
- **为什么必须对齐**：淘汰临界与 morph 区间端点错开 ~`levelSize` 时，节点被淘汰瞬间边界顶点
  morphK 只有 ~0.3，奇顶点没收缩就换级 ⇒ 裂缝。

### 2.5 「法线 eps 随距离」评估后不单独实施

nickyvanurk 的 `eps = max(1.0, dist*0.004)` 手法目标是「远处粗节点采样更平滑坡度、消除高频坡度混叠」。
本项目坡面法线差分**已用**「`bandLimit`（距离连续频带上限）+ `step`（随 level 的顶点间距）」
双重随距离：远处 `bandLimit` 小、差分样本本身就不采高频频带，已达成同一目标；额外引入
世界空间 eps 差分步长反而会破坏「同一频带集差分」的节点边界法线一致性（新接缝风险）。**不单独实施**。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/seamless-landing-v3-continuous-cdlod.md` | §3.3 morph 公式改 smoothstep + 频带上限改逐顶点距离；§3.6 补「实现曾用中心距离、已拉回最近点」说明 |
| `docs/bugs/BUG-0386-cdlod-level-band-budget-square-cliffs.md` | 新建：现象 / 三根因 / 修复 / 教训 |
| `docs/bugs/README.md` | 症状表 + 索引表各加一行 BUG-0386 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM `surface.cdlod.*` 55 例 | 全通过（`CdlodBandBudgetTest` 8 距离口径例含 leaf 边界等价锚点、`CdlodVertexShaderParityTest` 12 例含 cdMaxBand 阈值/系数位对位、`CdlodNodeSelectorTest` 7 例含 `no lod gap`、`CdlodInstanceStreamerTest` 9 例含 maxBand 槽位恒 0） | `模拟器已验证`（JVM 纯函数） |
| bundle 重建 + matc | 待 T6 执行 | `未验证` |
| 模拟器 / 真机画面 | 待 T7（200 km 与近地截图 A/B） | `未验证` |

## 5. 未决问题

- 模拟器重装后 200 km 方块悬崖是否消除、近地 morph 是否平滑，待 T7 截图取证；
- 真机复测（需授权）；
- morph 区间是否要按「节点完整存活区间」重排（当前仍 `[0.85×5s, 5s]`，只改插值形态不改端点），
  属后续可选设计变更，本轮不动。

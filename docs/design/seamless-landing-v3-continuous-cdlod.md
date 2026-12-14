# 无缝登陆 v3：单一连续 CDLOD（推翻多阶段框架）

- 日期：2026-12-12（实施 R0→R3 完成于 2026-12-13，R4 待真机）
- 状态：**已实施（R0–R3 完成，模拟器已验证；R4 真机待授权）**。本文**推翻**
  [`seamless-landing-v2-bake-first.md`](seamless-landing-v2-bake-first.md)
  的"多视角阶段"框架，改为**一棵树 + morph** 的连续表示。v2 里与"多阶段"无关的结论（平台事实、
  编译成本阶梯、频带分解、碰撞同源）**保留并复用**，被推翻的只有"分层换人"这一件事。
  实施中的两处设计调整（R2/R3 定，见 [docs/changes/2026-12-13-cdlod-implementation-adjustments.md](../changes/2026-12-13-cdlod-implementation-adjustments.md)）：
  **D1 定 Option C（12 段全顶点算，不烘焙低频）**；**法线用径向 Lambert（dFdx 片元法线归观感专门分支）**。
- 上位：`first-principles.mdc`（先算对 → 再看对 → 最后摸对）、`no-ship-teleport.mdc`、
  `design-first-bugfix.mdc`、`research-before-decide.mdc`。
- 关联缺陷：[BUG-0378](../bugs/BUG-0378-close-body-shell-reads-as-in-your-face-dome.md)（球壳贴脸）·
  [BUG-0361](../bugs/BUG-0361-terrain-block-seams-long-straight-steps.md)（地块缝）·
  [BUG-0350](../bugs/BUG-0350-descent-lod-rekey-blocks-t3-takeover.md)（换级作废计划）·
  [BUG-0343](../bugs/BUG-0343-device-shader-graph-load-anr-and-runtime-abort.md)（巨材质编译 35–152 s）·
  [BUG-0372](../bugs/BUG-0372-terrain-streaming-frame-stalls.md)（建块 / 缝合帧停顿）

---

## 0. 一句话结论

"无缝登陆"的物理感受**只有一个来源：从 1 AU 到 5 m，玩家看到的是同一个连续的几何体**。
v2 把它拆成 T0 圆面 → G 壳 → P 近层 → S 地表四个"换人"的阶段，**每个换人点都是一条边界条件**
（新旧不一致、时机不对、换脸）。本文把四个阶段压成**一棵立方球四叉树**：根是整颗天体，
叶是脚下的土埂，中间每一级由**顶点 morph** 连续过渡，没有"换人"，没有阈值切换。
高度场仍然是**位置的纯函数**（同一方向永远同一高度，这是项目里已经成立的 `TerrainHeightField`），
所以几何、碰撞、着色**天然同源**。这套做法与 Star Citizen / Elite 的立方球四叉树、
CDLOD、以及 2026 年最新的 OVGrid / NoMansSkyThreeJS 是同一族，且已经被 Android GLES 3 实现
（`terrain-sandbox`）证明能在移动端跑。

---

> **实施态索引（2026-12-14）**：§3 是设计与推导；已经在模拟器上跑通、并已进包的落地口径见
> §11「当前可用 CDLOD 方案」。两者冲突时以 §11 为准。

## 1. 第一性原理：无缝 = 连续，连续 = 三个不变量

从太空到地面，玩家能感知的"跳"只有三类，分别对应三个必须守住的不变量：

| # | 不变量 | 违反时的体感 | 谁来守 | 项目现状 |
| --- | --- | --- | --- | --- |
| C1 | **几何连续**：相邻细节级的网格共享边界，无 T 形缝、无裂缝、无台阶 | 地面裂开、竖墙、台阶 | **morph**（顶点着色器里把细级奇顶点向粗级偶顶点弯曲） | ❌ 缺（现用 CPU 缝合 `TerrainSeamStitch`，是 morph 的静态近似，会"旧弦过期"） |
| C2 | **高度连续**：同一方向永远同一高度，与块地址、级别、缓存无关 | 山错位、海岸线漂移、换级换脸 | **纯函数**高度场 | ✅ 已有（`TerrainHeightField.heightM` 是位置纯函数） |
| C3 | **视觉连续**：层与层之间没有 pop、没有"整片换人" | 圆面→球→壳→地面的瞬跳 | **单一表示**（一棵树，不是多层） | ❌ 缺（v1/v2 都是多层换人） |

v2 的问题在于：它把 C3（视觉连续）交给了"多个载体在阈值处渐隐/淡入"，
而没有意识到 **C1 才是根**——只要几何本身是"一层换一层"，就永远存在"换人瞬间"这个边界。
本文的立场：**C3 由 C1 + C2 自然导出**。一棵树 + morph + 纯函数，三者合一，
"换人"这个动作根本不存在，也就没有"换人的边界"。

> 记忆句：**先算对（纯函数）→ 再连续（morph）→ 最后才谈画质**。
> "多个阶段"是症状，"没有 morph 的单一树"是病因。

---

## 2. 为什么 v2 的多阶段框架必然失败（不是"没调好"，是"结构错"）

v2 的表示梯（T0 圆面 / G 全球壳 L6 / P 近层补丁 / A 大气 / S 地表）里，
G 与 P 是**两个不同的网格、两套不同的材质、两套不同的高度来源**。于是：

1. **换人必然有 pop**：G 壳是"烘焙图集 + 小材质"，P 是"CPU 建块 + `terrainChunk.glsl`"。
   两者对同一片地面的反照率、法线、高度求值**不是同一个函数**，交界处必然不一致（D5 换脸）。
2. **换人时机必然有边缘情况**：P 的接管判据（"≥9 块 + 覆盖够 + 停留够"）本质是给"换人"
   配一个定时器。0.72 s 穿越（BUG-0378）就是"定时器永远不响"的边缘情况。
3. **换人后的一致性必须另写代码守**：v2 要用"补丁边缘 alpha 渐隐"盖住 P 的边界，用
   "下降期间不换级"回避 BUG-0350，用"壳在下 `R_shell < R+h−ε`"回避 z-fight——
   每一处都是"因为有两个载体，所以要多写一套交接"，而这套交接本身又是新的边界。

结论：**只要存在"两个载体", "无缝"就永远是需要无限个特例去逼近的极限**。
正确的形状是"一个载体"：一棵四叉树，远近只是树上的不同节点，节点之间用 morph 相连。

---

## 3. 目标架构：一棵树

### 3.1 一张图

```
                    视角距离                 谁在画（同一个载体，只是不同节点）
 ┌──────────────────────────────────────────────────────────────────────────────┐
 │ 1 AU → 5 m     立方球四叉树（6 面，L0 根 → L18 叶）                            │
 │                └─ CPU 按体固相机变化选节点，GPU 每帧用同一张共享网格绘制          │
 │                └─ 节点之间用顶点 morph 连续过渡，无 T 缝、无台阶、无 pop          │
 │                └─ 高度 = 纯函数（低频烘焙 + 中频顶点算 + 高频片元算，全部同源）    │
 └──────────────────────────────────────────────────────────────────────────────┘
        A 大气壳（以天体为心，解析临边 + 空气透视）：2° → 贴地全程在画（独立物理层，非阶段）
        S 地表 Stage（DOCKED 出舱后）：物理动作（浮动原点重置），非渲染阶段
```

与 v2 的本质差别：**T0 圆面 / G 壳 / P 近层这三个东西消失，合并成"一棵树"**。
- "远看一个点" = 树的根节点（6 个面，甚至根面都不用细分）。
- "近看一片地" = 树的叶子节点（最细到 ~1.5 m 顶点间距）。
- 中间**没有切换**，只有"哪些节点被选中"的变化，且由 morph 连续衔接。

### 3.2 载体：共享网格 + 实例化（根治建块成本）

| 项 | v2 | v3 |
| --- | --- | --- |
| 网格 | G 壳（25k 顶点）+ P 近层（64 块 × 625 顶点，CPU 每块建 0.9 s） | **一个 9×9 共享网格**，所有节点复用（真机帧时从 33×33→17×17→**9×9** 逐档降，见 §8 D2） |
| 顶点来源 | CPU 建块（噪声 0.9 s/块） | **顶点着色器现算**（低频烘焙 + 中频噪声） |
| 上传 | `replaceWithMeshModel`（11.5 ms/1000 顶点，主线程） | **零逐帧顶点上传**（按需更新实例差集；静止复用） |
| draw call | 壳 1 + 近层 ≤64 | **1 个 `MeshInstancesResource` = 1 draw call**（目标） |
| 建块瓶颈（BUG-0372） | 存在 | **不存在**（没有"块"这个对象了） |

关键平台事实（已收录 KB 06 / 官方文档）：

- `MeshInstancesResource` 支持 `customDataCount = 0..16`，每实例一个 `FloatArray`；
  逐实例 `transform` 由引擎自动应用（`EXT_mesh_gpu_instancing`）。
- ShaderGraph 有 **`instancecustomdata` 节点**（`ND_instancecustomdata`，index 0–15），
  GLSL 实现是 `getInstanceCustomData(i/4)[i%4]`（`spatial_lib_defs.mtlx` + `spatial_lib_genglsl_impl.mtlx`）。
- 顶点着色器阶段可用（`outputs:spatial:vertex`，模拟器已验证 §4.0.8），可采样贴图（§4.0.9）、
  可改位置（`modelPositionOffset`）、可写插值色（§4.0.8 三约束）。
- 片元有 `dFdx`/`dFdy` 节点（`math_advanced_ddx/ddy`），可做屏幕空间导数法线。

**每个 chunk 一个 instance**，`transform` 编码"立方体哪一面 + 面内位置 + 尺度"，
`customFloatData` 编码"LOD 级、morph 因子、频带上限"等标量。顶点着色器据此把
共享网格的每个顶点投影到球面、位移、morph。**这就是 CDLOD 论文 + ARM 官方
`Terrain Rendering` 样例 + `terrain-sandbox` 的同一套做法。**

### 3.3 顶点着色器（几何唯一来源）

```
输入：共享网格局部坐标 (u, v) ∈ [0,1]²（33×33 顶点）
      instance transform（立方体面定位，引擎自动应用）
      customFloatData：faceIndex、chunkCenter、scale、lod、morphRange

0. (i,j) 网格坐标：`i = vertexIndex % 33, j = vertexIndex / 33`（`ND_vertexindex` 节点，避免 position 浮点编码），
   `uv = (i, j) / 32`
1. 局部坐标 → 该立方体面的世界方向：p = faceBasis * (uv) + offset   （顶点拉取 / vertex pulling）
2. morph：把奇索引顶点向最近的偶索引顶点弯曲（CDLOD 的 8 三角 → 2 三角退化），**公式与常量见下**：
   ```
   dist = distance(camera, vertexWorld)          // 顶点到相机的 3D 距离（高度忽略）
   lodEnd   = tileSize * LOD_DIST_SCALE          // 本节点被淘汰时的距离
   lodStart = lodEnd * (1 - MORPH_ZONE)          // morph 开始的距离
   t        = clamp((dist - lodStart) / max(lodEnd - lodStart, 1e-4), 0, 1)
   morphK   = t * t * (3.0 - 2.0 * t)            // smoothstep，C1 连续、端点导数为 0
   finalPos = mix(finePos, evenPos, morphK)      // finePos=细级奇顶点，evenPos=最近的粗级偶顶点
   ```
   > **2026-12-13 修正**：morphK 从线性 `clamp` 改为 `smoothstep`（`t²(3−2t)`，端点导数为 0）。
   > `evenPos` 的偶顶点高度必须用**偶顶点自己的距离**重算频带：
   > `eh = cdHeight(evenDir, cdMaxBand(evenDist))`，保证 morphK=1.0 时奇顶点精确收敛到粗级网格
   > 在该偶顶点处的真实高度，而不是带「当前节点频带」的高度（否则 morph 结束后仍有残余台阶）。
   > 见 [changes/2026-12-13-cdlod-continuous-bands-and-morph.md](../changes/2026-12-13-cdlod-continuous-bands-and-morph.md)。
   常量约束（Taos Engine 2026 推导，缺失即出 1-texel 边界裂缝）：
   `LOD_DIST_SCALE * (0.5 - MORPH_ZONE) > √2`，推荐 `LOD_DIST_SCALE = 5, MORPH_ZONE = 0.15`
   （`5 × 0.35 = 1.75 > 1.414`，余量舒适）。morph 是**逐顶点**（每顶点按自己的 dist 算 morphK），
   不是逐节点 —— 这正是 CDLOD 论文与逐节点 morph（Ulrich 02）的分界。
3. 归一化 → 球面方向 dir
4. 高度 h = lowFreqBaked(dir) + midFreqNoise(dir, cdMaxBand(dist))   ← 低频烘焙 + 中频现算（频带上限随 dist 连续）
5. 位移：pos = dir * (R + h)
6. 节点内相对量：relative = (dir − anchor)·R 展开 + mix(dir·h, evenDir·eh, k) − anchor·根偏移
7. **位移输出到场景根坐标系**（不是体固系，也不是 world）：
   skyToStage = conj(stageToSky)
   offset     = q·(relative · displayScale − position)     // position = 共享平面/object 空间坐标
8. 输出 world position（相机相对，floating origin）
```

> **实施态（2026-12-14）：位移与法线必须换成「场景根坐标系」再交给修改器。**
> 平台把 `modelPositionOffset` 加到 world 位置上时只乘 `inverse(getWorldToRootMatrix())`
> （平台根），**不代做 `cdlodRoot` 的天体姿态旋转**（KB 06 §4.0.23）。所以 `cdlodRoot.rotation`
> 摆对了块中心、位移却留在体固系时，块会被撕成互不相连的矩形片，斜视时表现为浮空蓝片。
> 三条要点不可拆：① 先减**未缩放的** `position`（共享平面本身受父级旋转）；② 再整体乘 `skyToStage`；
> ③ `relative` 用小量展开，禁止 `finalPos − centerPos`（大数相消 ~0.5 m）。法线同理：
> 顶点输出 `skyToStage·n`，片元用 `stageToSky` 转回体固系后才与太阳/局部坐标点积。
> 完整实施态见 §11.3，缺陷与教训见 [BUG-0386](../bugs/BUG-0386-cdlod-level-band-budget-square-cliffs.md) 根因 D。

> **实施后（2026-12-13）共享网格密度 9×9、网格坐标用 position 编码而非 `ND_vertexindex` 节点**：
> 上面是方案稿的写法（33×33 + `ND_vertexindex`）。实际实施按真机帧时把网格降到 **9×9（8×8 格）**，
> 且平台没有稳定的 `ND_vertexindex` 可用，改用共享网格的局部 `position` 反解网格坐标
> （`i = round(position.x * 8 + 4)`），`uv` 由 `u0 + i·step` 算出。网格密度逐档降的历史
> 33×33 → 17×17 → 9×9 与最终拍板见 [changes/2026-12-13-cdlod-shared-grid-9x9.md](../changes/2026-12-13-cdlod-shared-grid-9x9.md)。

> **CPU/GPU 位对位硬约束（Taos Engine 实测坑）**：高度场在 CPU（Float64 碰撞）与 GPU（Float32 顶点）
> 必须逐位一致，否则玩家"陷地数米"。**禁止 `fract(sin(...))` 哈希**（CPU f64 与 GPU f32 结果不同）；
> 必须用整数哈希 + **`& 0xFFFFFF` 掩码到 24 位**（float32 尾数正好 24 位，往返无损）。
> 本项目的 `tcHashU32` + `vertexNoise18.glsl` 已满足（`& 0xFFFFFFu`），照抄即可。

### 3.4 片元着色器（颜色与质感）

```
1. 法线 = normalize(cross(dFdx(worldPos), dFdy(worldPos)))   ← 导数法线，0 份额外高度求值
2. 反照率 = colorAt(dir, h, slope) 的低频/中频部分（或烘焙图集 + 细节）
3. 细节法线扰动 = 3 段高频噪声（贴地才长出，波长 ≤ 0.42 m，总振幅 ~1.5 cm）
4. 光照 = Lambert + 软终结线 + 环境光地板 + 载具灯（现有公式）
5. 大气 = 临边 + 空气透视（`psLimbHaze` 抽成可复用）
```

> **实施后（R2-D，2026-12-13）反照率与光照落在顶点着色器，且按气候分两套色板**：
> 受「一份材质只能一个 `Custom Function`」限制（见 2.2 的 changes 报告），反照率
> `cdBiomeElevation(h, hasWater)` 与径向 Lambert 光照都在 `cdlodVertex` 顶点阶段算，
> 片元只读 `GeomColor` 写回。`hasWater` 来自 `body.climate.hasLiquidWater`，
> 决定**干盆色板**（暖红棕，`PlanetAppearance.MARTIAN` 族）还是**海陆色板**（深水→雪线）。
> 这是 [BUG-0142](../bugs/BUG-0142-mars-ground-drawn-as-deep-water.md) 教训的落实：
> **"高度 < 0 判水"是错的，要把"有没有液态水"当气候属性传进来**；干天体（火星/水星）
> 的低地不再被画成深水蓝。具体色值属观感，归专门分支，本项目只保证"干/海两套色板分对"。

> **2026-12-13 补（片元微法线拉回本项目）**：上面的「反照率与光照落在顶点着色器」是受
> 「一份材质只能一个 Custom Function」限制的**中间态**。该限制已被双阶段 Custom Function
> 突破（KB 06 §4.0.8 #3：一个 Custom Function 双输出分别驱动 vertex + fragment），
> 片元微法线拉回本项目：第 1 步的 dFdx 导数法线改为**有限差分坡度**（复用 T3 已验证的
> `tcPerturbNormal`），高频噪声坐标改用**绝对整数格号**（复用 `TerrainChunkDetailFrame`，
> 规避 Float32 精度崩坏）。完整架构见
> [ADR-0034](../architecture/ADR-0034-cdlod-dual-stage-fragment-micronormal.md)。

### 3.5 高度来源：频带分解（这是编译能过的关键）

`SurfaceTerrain.BANDS` 是 15 段频带（2,800 km → 3.5 cm），几何足迹 `GEOMETRY_FOOTPRINT_M = 1.0` 下
**只有前 12 段参与几何**（`bandWeightFor` 把 <0.6 m 波长压成 0）。这是现成的"频带分解"：

| 频带段（BANDS 索引） | 波长范围 | 振幅 1σ | octaves | 决定什么 | 放哪算 |
| --- | --- | --- | --- | --- | --- |
| 前 3 段（0–2） | 2,800 / 900 / 360 km | 3000/1600/1600 m | 15（含 band 2 山脊） | **大陆轮廓**（慢变，决定无缝感） | **烘焙** 全球 512² 高度图（一次 ~23.8 s，现有图集量级） |
| 中 9 段（3–11） | 95 km – 1.8 m | 1100/550/200/60/20/5.5/1.4/0.35/0.06 m | 27（含 band 3 山脊） | **可见地形细节**（山脊/丘陵/坡面/石块/土埂） | **顶点着色器算**（32 位哈希） |
| 后 3 段（12–14） | 0.42 – 0.035 m | 0.014/0.004/0.00115 m | 6 | **贴地质感**（碎石/草叶，总振幅 ~1.5 cm） | **片元算**（法线扰动） |

> **频带上限是「逐顶点距离」的连续函数，不是「level」的离散量（2026-12-13 修正）**：
> 顶点着色器的频带上限 `cdMaxBand(dist)` 由该顶点到相机的球面距离 `dist`（`dir × R` 到相机，
> 不含地形高度）决定：`nyquist = dist × 0.1`，取「波长 ≥ nyquist」的最高频带。相邻 level 的
> 共享边顶点 `dist` 逐位一致 ⇒ 频带上限一致 ⇒ 高度一致，从数学上消除跨 level 边界的高度悬崖。
> 旧实现按**节点 level** 取频带，相邻 level 差 1 频带（band 4 处振幅 550 m、3σ >1.6 km），
> 是 200 km 高度「正方形方块」的主因（见 [BUG-0386](../bugs/BUG-0386-cdlod-level-band-budget-square-cliffs.md)）。
> CPU 侧 `CdlodBandBudget.maxBandForDistance(distM)` 是同一函数的 JVM 镜像；`nyquist = dist × 0.1`
> 在 leaf 细分边界（`dist ≈ levelSize × 2.5`）与旧 level 口径逐位等价，故不改变各 leaf 的算段数。

> **低频烘焙段从「前 6 段（0–5）」收窄到「前 3 段（0–2）」—— 这是 2026-12-12 实施时按
> 奈奎斯特极限修正的一处（`research-notes/` 已留证）。** 512² 每面一纹素在面心约 19.5 km、
> 到角点拉伸到 ~39 km，奈奎斯特波长 ≈ 39 km。band 2（360 km）最高八度 45 km 勉强过线，
> band 3（95 km）的 23.75 / 11.9 km 两个八度、band 4（26 km）的 6.5 / 3.25 km、band 5（6 km）
> 全部八度都在奈奎斯特之下 —— 烘焙会把这些八度**混叠**成错误的低频（碰撞偏差 ~600–1400 m，
> 远超 30 cm 同源预算）。所以 95 km 以下的波段必须**在顶点着色器里现算**，不能进 512² 图。
> 顶点段数因此从 6 段（6–11）扩到 9 段（3–11），冷编成本按 §11 外推仍 <2 s（18→27 octave
> 是弱因子，见 BUG-0343 §11）。band 3（95 km）用 32 位脊状噪声（`cdRidged3`），bands 4–11
> 用 32 位 fBm（`cdFbm3`），octave 统一为 3（`TcHashU32` 约定，原 64 位 4-octave 的第 4 个
> 八度由相邻波段覆盖，见 `SurfaceTerrain` 注释）。

**两个硬前提**（BUG-0343 + perf 文档 §2 的实测结论）：

1. **必须 32 位哈希**（`tcHashU32` 已有先例，~12 条指令/次）：64 位 `uvec2` 模拟 ~290 条/次，
   是"编过了也跑不动"的根因（§2.2）。顶点着色器 18 octave × 8 格点 = 144 次哈希 × 12 条 ≈
   1 700 条/顶点；16 万顶点 ≈ 2.7 亿条/帧 ≈ 0.14 ms（2 TFLOP 估），可控。
2. **法线走片元 dFdx**（0 份额外高度求值）：BUG-0343 §11 证明编译时间随"同一噪声子树的内联份数"
   超线性增长（法线内联 4 份 → 12.3 s），八度数是**弱因子**（27→36 只多 3.7 s）。

为什么这样能过编译：
- 顶点着色器只有 **1 份** 32 位中频高度（18 octave），没有重复内联——法线走片元 dFdx。
- 片元只有 **3 段**高频细节（6 octave）+ 1 份 dFdx 法线 + 采样。
- 低频**不占任何着色器预算**（是贴图采样）。
- 按 §11 阶梯外推：顶点 1 份 32 位 ≈ **<1 s**，片元 3 段 ≈ **<0.5 s**，合计 **~1.5 s 冷编**，
  远低于 35–152 s。**但这是外推，不是承诺**——R0 必须用探针实测（BUG-0343 的教训就是"不能凭估算"）。

> **同源约束（比 v2 更紧的一处）**：现有着色器版 `psHeightM` 只有 **9 段 36 八度**（2,800 km – 85 m），
> 与 CPU 几何的 12 段（到 1.8 m）**本来就差 3 段**（21 m / 5.5 m / 1.8 m，总振幅 ~1.44 m 1σ，峰值 ~4 m）。
> v3 的顶点着色器必须把中频**补到 12 段**（与 CPU 几何同频带），否则"看到的山比撞到的山矮 ~4 m"。
> 这是 v3 明确要修的同源债，不是新引入的。高频 3 段（≤0.42 m，总振幅 ~1.5 cm）仍归纯视觉——
> 碰撞（Float64 前 12 段）与渲染（Float32 前 12 段）的最大偏差只剩浮点误差（厘米级），
> 可接受；**仍需 V5 真机实测确认**。

### 3.6 节点选择（CPU，纯函数）

每帧检查选级输入；首次、体固相机变化或驻留失效时，CPU 遍历六面四叉树，按**节点到相机的 3D 距离 vs 节点大小**选节点
（SpaceEngine / Taos 的判据，比"屏幕误差"更简单且无投影奇点）：

```
selectNodes(node, camera):
    levelSize = node.sideLengthMeters            // 该节点覆盖的地表弧长
    dist = 相机到节点最近点的 3D 距离（忽略高度）
    shouldSubdivide = depth < MAX_DEPTH && dist < levelSize * 0.5 * LOD_DIST_SCALE
    if shouldSubdivide:
        对 4 个子节点递归
    else:
        选中 node（写进 instance 列表）
```

- 这是**纯函数**，JVM 可测（给定相机位姿 + 天体参数 → 确定性节点集合）。
  `LOD_DIST_SCALE` 与 §3.3 的 morph 共用同一个常量（`5`），保证「分选判据」与「morph 区」对齐。
- 「最近点」= 节点球面凸四边形的四角 ∪ 四条边大圆弧上离相机天底最近的点
  （`CdlodNodeSelector.nearestSurfaceDistanceM`，与 §3.6.1 地平线剔除的最近点同源）。
  **2026-12-13 修正**：实现一度用**块中心距离**（与 morph 的逐顶点距离口径错开 ~`levelSize`，
  淘汰临界处边界顶点 morphK 只到 ~0.3 就换级 ⇒ 裂缝），已拉回最近点距离口径。
- 节点数目标：同屏 ~100–200 个；地球停靠实测 774 个，已超过原方案目标（详见 §5.1）。
- 同一棵树只复用成功提交的实例集合。相机是 `CdlodView.cameraBodyM`（体固系、双精度米），
  飞行、出舱时完全相同才复用。仅座舱连续 `DOCKED`、位置被锁定时，允许忽略 AU 往返造成的
  尾差，仍要求三轴传给 GPU 的 Float 全等；锁定或解锁首帧重新选级。不按时间抽帧。
  换天体或半径重建流，增删失败下帧重新对账。
  移动时只提交实例差集（共享 transform + 13 float），不上传顶点。
- 浮动原点仍连续：顶点用相机方向展开相对位移。实体位置、姿态、光照和显示比例各按实际输入更新，
  不让选级缓存冻结视角、出舱交接、碰撞或飞控。材质跨场景切换必须重绑。
- GPU 继续逐帧绘制。仅当有水且细点与偶点混合后的海床高度严格小于 0 时，法线取径向，
  可省略被丢弃的两次坡度邻点采样；两端几何、混合和海岸线判据不变。
  依据见 [BUG-0387](../bugs/BUG-0387-cdlod-stationary-rework.md)。

#### 3.6.1 地平线剔除（判据必须保守，漏删可见地形是 P2 缺陷）

节点选择里的**地平线剔除**是纯性能优化：把"整块（连同子树）都在几何地平线之下"的节点
跳过，不再往下递归。它**不是**正确性机制，所以判据必须**保守**——宁可多画一块，不可
少画一块（第一性原理 P2「该在的在」压过"少发几个实例"）。

判据（`CdlodNodeSelector.isBelowHorizon`）：

1. **脚下点在节点内** → 一定可见，不剔（节点包含天底方向）。
2. 否则，节点是球面凸四边形，离天底**最近**的点只可能在**角**上或**边**上：
   四个角 + 四条边的大圆弧最近点，只要有一个在地平线之上就保留。

**为什么必须查边**（BUG-0385 根因）："凸四边形离外部点最近的点必在角上"只在**平面**
成立，在**球面**上不成立。天底靠近某个面共享边时，相邻面的四个角都落在地平线之下
（大块角点相对天底张角 ~35°），但共享边本身离天底只有几度、清晰可见 —— 只查四角
会把可见的整面误剔、露出天空（「旋转视角后某方向是空的」）。

边上的最近点 = 天底投影到该边大圆弧所在大圆平面、归一化；若投影点落在短弧之外则退回
较近端点。这是**精确**判据（球面凸四边形的最近点必在四角∪四边，没有第三处），不是近似。

地平线角之外再加一个安全余量（`horizonMarginFor`，按天体半径算，盖住 3σ 地形起伏），
避免贴地时"近地平线的山整块 pop 进/出"。

#### 3.6.2 视锥分级（头显锥内细、锥外粗，不挖洞）

地平线剔除只删掉球面自己挡住的背面。地平线**以上**先全覆盖，再按 VR 头显朝向分级：

| 区域 | 做法 |
| --- | --- |
| 头显半角 50° + 缓冲 20°（细级锥 70°） | 与无分级时同一条距离判据，一路细分到 L18 |
| 细级锥外、仍在地平线以上 | **停止细分**，当前节点作为粗叶子留下，继续每帧绘制 |
| 几何地平线以下 | 仍跳过（§3.6.1），那一块球面自己看不见 |

轴是 `currentViewerPose().forward`（头显），不是舷窗法线。头显看得到、但没落在舷窗里的地面也要画。

对标：Strugar CDLOD 用六平面把锥外节点整棵丢掉（`IT_Outside` 不入选）；Proland 的 `splitInvisibleQuads=false` 则是锥外不再细分、叶子仍可画（`DrawTerrainTask culling=false`）。本项目引擎对共享网格的包围盒是 ±50 000 km，GPU 视锥裁剪失效，实例一旦提交就每帧跑顶点着色器。因此不能学 Strugar 把锥外删掉（2026-12-14 真机：50° 硬切后地形残缺），也不能隔帧从实例表里拿掉（会闪洞）。锥外改成粗叶子，三角形数下来，几何仍在。

LOD 落差只允许出现在细级锥边界。边界在头显画面外 20°，屏内相邻叶子仍差 ≤ 1。头显前向夹角 < 2° 时复用上次选级（只滞回头显轴，不滞回相机位置）。

### 3.7 大气与地表

- **大气**：独立的天体心散射壳（Rayleigh + Mie 近似 + 临边 + 空气透视）。它是物理上独立的一层
  （大气确实包在天体外面），**不是渲染阶段**，与 v2 §4.5 相同，保留。
- **地表 Stage**：出舱是一个物理动作（开门、走出去），伴随 floating origin 重置为脚边原点。
  这是"场景切换"，不是"渲染层切换"，与 v1/v2 的地表 Stage 相同，保留。
  **但**：出舱后脚下那片地面仍是同一棵树的叶子节点（继续用 v3 的地形），不再有
  "P 近层 ↔ 地表 Stage" 的第二次换人。

---

## 4. 与业界 / 开源的对标（本次新增调研）

| 来源 | 关键做法 | 搬什么 | 不搬什么 |
| --- | --- | --- | --- |
| **CDLOD**（Strugar 2010，[论文](https://aggrobird.com/files/cdlod_latest.pdf)） | 四叉树 + **顶点着色器 morph**（8 三角退化到 2 三角），无缝合、无裙边；**一个共享网格 + 高度图位移** | morph 算法、共享网格、节点选择 | DX9 实现；我们用立方球 + 实例化 |
| **terrain-sandbox**（[sduenasg](https://github.com/sduenasg/terrain-sandbox)，Android Java/GLES3） | **移动端** CDLOD：6 面立方球四叉树，顶点归一化球面，顶点着色器定位/位移/morph | **"移动端可行"的直接证据** | Shader Optimizer C++ 库（我们无 C++ 通道） |
| **ARM OpenGL ES SDK**（[Terrain](https://arm-software.github.io/opengl-es-sdk-for-android/terrain.html) / [Ocean FFT](https://arm-software.github.io/opengl-es-sdk-for-android/ocean_f_f_t.html)） | 官方结论："无 tessellation 设备用**顶点着色器 + instancing + morph**"；高度图 `GL_TEXTURE_2D_ARRAY` + `RG16F`（当前层 + 下一层）morph 混合；`glDrawElementsInstanced` | morph 混合的贴图组织、instancing 结论 | 平面 clipmap（我们要球面四叉树） |
| **OVGrid**（[estebanrfp](https://ovgrid.com/engineering-a-planet-in-the-browser-the-decisions-behind-ovgrid)，WebGPU，MIT） | **静态 25×25 网格 + vertex pulling + 每 chunk 实例元数据 + floating origin + 距离决定 octave**（相邻 chunk 边界共享距离 → 高度数学一致） | **静态网格 + 实例化 + floating origin 的完整形态**；22 视觉 LOD 级映射 14 物理级 | WebGPU compute culling（我们无 compute，用 CPU culling） |
| **NoMansSkyThreeJS**（[SMUsamaShah](https://github.com/SMUsamaShah/NoMansSkyThreeJS)，2026-06，three.js） | **每个行星 = 两个纯函数 `height(dir, maxFreq)` + `colorAt(dir, h, slope, maxFreq)`**；所有 LOD/碰撞/行走采样同一函数；LOD 切换 geomorphed；**行走用 `height(dir)` 而非 mesh raycast** | **"纯函数 + morph + 碰撞同源"的完整形态**；`maxFreq` 封顶 octave | JS 引擎 |
| **Star Citizen / Elite** | 立方球四叉树 + 分层流式；离线高度图 + GPU 补细节；渲染与物理同源 | 立方球 + "低频离线 + 高频 GPU"的频带分解思路 | 桌面 tessellation / Gen12 / compute |

**跨项目一致的三条**（与 v2 §2 相同，但这次落到"一棵树"）：

1. 没有任何能用的行星渲染器在"下降时把整颗天体换成一块地形"——**它们都是同一棵树的节点**。
2. 没有任何一个把 15 段噪声放在每帧每顶点/每像素——**低频烘焙 + 高频 GPU 补**是共识。
3. 缝隙靠 **morph**，不靠深裙边；"渲染与碰撞同源"靠**纯函数**。

---

## 5. 预算与数值

### 5.1 三角形 / 顶点 / draw call

| 项 | 值 | 备注 |
| --- | --- | --- |
| 共享网格 | 9×9 = **81 顶点 / 128 三角** | 一个，所有节点复用，见 §8 D2 |
| 同屏节点 | ~150（原目标） | 地球 5 m 停靠样本提交 774 实例，不等于全部出现在视野内 |
| 顶点总数 | 81 × 774 = **62,694** | 该样本单份几何 99,072 三角，不代表双眼实际着色开销 |
| draw call | **1**（MeshInstances） | 若按材质/大气拆分，额外 1–3 |
| 顶点上传 | **0/帧** | 只写实例列表 |

### 5.2 时间预算（真机目标，需 R0 实测校准）

| 项 | 目标 | 现状/依据 |
| --- | --- | --- |
| 低频高度图烘焙（6 面 512²） | ~24–30 s（一次） | 现有图集 23.8 s（P6） |
| 顶点中频噪声冷编 | ≤ 2 s | §11 阶梯外推 |
| 片元细节冷编 | ≤ 1 s | 同上 |
| 节点选择（CPU） | < 0.5 ms/帧 | 纯函数 + ~100 节点 |
| 顶点着色器运行时 | 待测 | 16 万顶点 × 18 octave 中频（32 位，带 maxBand 后更少） |

### 5.3 降级阶梯（每级写日志）

| 触发 | 动作 |
| --- | --- |
| 低频图未就绪 | 顶点只算中频 + 低频（回到全噪声，但只此一帧过渡） |
| 材质冷编超时 | 退回 `UnlitMaterial` 纯色 + 顶点色（现有代理） |
| 节点数超预算 | 提高屏幕误差阈值（少选节点，画面略粗） |
| 帧超预算 | 停止本帧细分（`TILED-BUDGET` 语义保留） |

---

## 6. 分阶段实施（每阶段可单独验收、可停）

| 阶段 | 内容 | 验收判据 | 预估 |
| --- | --- | --- | --- |
| **R0 取证（决定生死的探针）** | ① 顶点着色器能否读 `instancecustomdata` + 改 `modelPositionOffset`（真机）；② 顶点算 18 octave（32 位）的冷编与帧时；③ 片元 dFdx 法线冷编；④ 碰撞偏差（Float32 渲染 vs Float64 碰撞）实测 | 四项各给读数，决定"纯着色器 / 混合 / 烘焙"三选一 | 1–2 天 |
| **R1 单一树 MVP** | 共享网格 + MeshInstances + 顶点球面投影 + 高度位移 + morph + CPU 选节点（JVM 纯函数 + 模拟器） | 模拟器：从 1 AU 拉到 5 m 全程**无换人、无台阶、无 pop**，节点集合确定性 | 3–5 天 |
| **R2 频带分解 + 小材质** | 低频烘焙 + 中频顶点 + 高频片元；反照率 + dFdx 法线 + 细节 + 光照 + 临边 | 冷编 ≤ 3 s（真机）；60° 视角面片感消失 | 3–4 天 |
| **R3 大气 + 预加载** | 天体心大气壳（复用 v2 §4.5）+ `PreloadCoordinator`（烘焙图 + 材质预热，复用 v2 §4.6） | 跃迁到站 → 进 2° 前图/材质就绪 | 2–3 天 |
| **R4 真机全流程** | 真机两轮：编译/帧成本 + 人眼无缝验收 | 全程无球壳贴脸、无天体消失、无黑帧、无裂缝 | 1–2 天 |

> R0 是**必须先做的闸门**：顶点读 instance customData 若在真机不可用，则退到"每节点一个实体 +
> 每实体 transform"（draw call 回到 O(节点数)，需另评估是否可接受）。这不是推翻方案，是选实现形态。

---

## 7. 未验证项与探针（必须真机，逐条给判据）

| # | 未验证 | 为什么关键 | 探针 / 判据 |
| --- | --- | --- | --- |
| V1 | 顶点着色器能否读 `instancecustomdata`（Geometry Modifier 阶段） | 决定"1 draw call + 实例化"能否成立 | 网格 2 实例，customData 写不同高度偏移，A/B 截图两实例高度不同 |
| V2 | 顶点着色器能否改 `modelPositionOffset`（真机） | 决定位移通道 | 位移常量 → 画面可见位移 |
| V3 | 顶点算 18 octave（32 位）的冷编与帧时 | 决定"中频顶点算"可不可行 | `surface ladder` 同口径；目标冷编 ≤ 2 s、帧时占预算 < 20% |
| V4 | 片元 dFdx 法线冷编 | 决定"法线 0 份额外高度" | 目标 ≤ 1 s |
| V5 | 碰撞偏差（Float32 渲染 vs Float64 碰撞） | 决定"看到 = 撞到"是否成立 | 同一方向两套求值，量最大偏差；> 30 cm 需回退"碰撞只用前 12 段" |
| V6 | 顶点纹理采样成本 / 顶点纹理单元数（真机） | 决定低频烘焙图能否进顶点阶段 | 一张 512² + 16 万顶点，量帧时 |
| V7 | MeshInstances 实际 draw call 数 | 决定 1 DC 目标是否成立 | 引擎计数器 |

---

## 8. 待拍板（需要开发人员决定）

| # | 问题 | 选项 | 建议 |
| --- | --- | --- | --- |
| **D1** | 高度来源（R0 之后的最终形态） | A. 低频烘焙 + 中频顶点算 + 高频片元（**混合**）· B. 全烘焙（低频 + 中频都烘焙，顶点只采样）· C. 全顶点算（不烘焙，编译风险高） | **A 先做**；V3/V6 通过就 A，V3 不通过退 B，V6 不通过才考虑 C |
| **D2** | 共享网格密度 | A. 33×33（1089 顶点）· B. 25×25（625）· C. 17×17（289） | **已拍板 9×9（81 顶点）**：真机 17×17 时 GPU ALU 99.2% / 19.3 fps，降 9×9 后 87.5% / 22.3 fps（CDLOD 论文说 16–128 均可，9×9=8 格仍是 2 的幂，morph 退化干净）；见 [changes/2026-12-13-cdlod-shared-grid-9x9.md](../changes/2026-12-13-cdlod-shared-grid-9x9.md) |
| **D3** | 最细几何分辨率 | A. 最细 chunk ~1.5 m 顶点间距（L18）· B. 更细（L20，靠更多节点） | **A**：贴地质感由片元高频补，几何不必到厘米（`no-ship-teleport` 之外的 P2 判据） |
| **D4** | 碰撞偏差兜底 | A. 保持碰撞用完整 15 段，接受 ±24 cm · B. 碰撞也只用前 12 段（高频纯视觉） | **看 V5 读数**；> 30 cm 选 B |
| **D5** | v2 的去留 | A. v2 文档标注"被 v3 取代"保留 · B. 删除 | **A**：保留编译成本阶梯、预加载调度器等可复用结论 |

---

## 9. 不做什么

- ❌ 不再建"G 壳 + P 近层"两个载体（换人框架的根，本条是 v3 与 v2 的分界）
- ❌ 不再有 2° / 27.7° / 60° / 100 km / 9 块的阈值切换（全部换成 morph + 屏幕误差选节点）
- ❌ 不用限速、传送、摆位制造"已经到达"（`no-ship-teleport.mdc`）
- ❌ 不把 15 段全搬回着色器（BUG-0343 天花板是"噪声链规模"）
- ❌ 不在 R0 未过时就开始 R1（顶点读 customData 是生死的闸门）
- ❌ 不用 compute shader（ES 3.1 在本机不可用，KB 06 已有结论）

---

## 10. 参考

| 来源 | 用途 | 许可 / 档位 |
| --- | --- | --- |
| [CDLOD 论文](https://aggrobird.com/files/cdlod_latest.pdf) · [fstrugar/CDLOD](https://github.com/fstrugar/CDLOD) | morph 算法、共享网格、节点选择 | 公开论文 + 源码（只取算法） |
| [sduenasg/terrain-sandbox](https://github.com/sduenasg/terrain-sandbox) | 移动端 CDLOD 立方球实现 | 开源（移动端可行性证据） |
| [ARM OpenGL ES SDK Terrain](https://arm-software.github.io/opengl-es-sdk-for-android/terrain.html) | 顶点 + instancing + morph 的官方移动端实践 | ARM 官方（只取结论） |
| [OVGrid 工程博客](https://ovgrid.com/engineering-a-planet-in-the-browser-the-decisions-behind-ovgrid) · [repo](https://github.com/estebanrfp/ovgrid) | 静态网格 + 实例化 + floating origin + 距离 octave | MIT |
| [NoMansSkyThreeJS](https://github.com/SMUsamaShah/NoMansSkyThreeJS) | 纯函数行星 + morph + 碰撞同源 | 开源（只取思路） |
| Star Citizen OCS / Elite 六面四叉树（见 v2 §11） | 立方球 + 低频离线 + 高频 GPU | 公开资料（只取思路） |

算法来源按 `algorithm-provenance.mdc` 属第 1–2 档；真正移植代码时必须在文件头写明来源、许可证与日期。

---

## 11. 当前可用 CDLOD 方案（2026-12-14 基线，实施态）

> 本节记的是**在模拟器上跑通、并已进包的实现**，不是方案稿。与 §3 冲突时以本节为准
> （§3 保留设计推导与调研，本节只写落地口径）。改动这里任何一条都必须同时改对应的
> JVM 镜像与 `CdlodVertexShaderParityTest`，否则契约会漂。

### 11.1 一句话

**一棵**立方球四叉树；每个被选中节点是**一个实例**，全部共用同一张 **9×9 平面网格**；
顶点着色器按实例 `customData` 还原面内坐标 → 球面方向 → 高度 → 逐顶点 morph → **场景根坐标系的位移**；
CPU **只在选级输入变化时**重选节点，只上传实例差集与 13 个 float。

### 11.2 数据通路与每帧成本

| 环节 | 实现 | 每帧成本（真机 B3110 实测） |
| --- | --- | --- |
| 选节点 | `CdlodNodeSelector.selectNodes()`：六面四叉树 + 最近点距离 + 地平线保守剔除 | 仅输入变化时跑；停靠 1 次 / 1,982 帧复用 |
| 实例提交 | `CdlodInstanceStreamer`：与上次**成功提交**的集合对比，只 `add` / `remove` 差集 | 0（静止时无增删） |
| 静态材质参数 | 天体半径、种子、有水 / 大气、灯增益、DEM 图、地貌配方：绑定字段时一次 | 0 |
| 动态 uniform | 体固相机、太阳（变了才写）、`stageToSky`、高度比例、根偏移 | 1 次/帧 |
| 根变换 | `cdlodRoot.position = 摆位视点 + 指向球心(Stage)×眼高×renderScale`；`rotation = skyToStage`（体固→Stage） | 1 次/帧 |
| 顶点 / 片元 | 共享网格原尺寸绘制；只在最后几何乘 `displayScale`（默认 40 km 显示上限） | 主开销在 GPU（见 §5.1、§11.7） |

**`customData` 13 个槽位**（顺序必须与 `CdlodInstanceStreamer.kt` 常量、`CdlodVertexScene.usda`
端口一一对应，错位不报错只读错量）：

| 槽 | 含义 | 槽 | 含义 |
| --- | --- | --- | --- |
| 0 | `face` 立方球面号 | 7–9 | `fineBase`：绝对 2 m 格号的整数部分（xyz） |
| 1–2 | `u0 / v0` 面内起点（绝对，[−1,1]） | 10–12 | `fineFraction`：同一格号的小数部分（[0,1)） |
| 3 | `step` 面内步长 | 6 | **已废弃**（恒 0，保留槽位维持端口顺序） |
| 4–5 | `lodStart / lodEnd`（morph 区间，米） | | |

**静止复用判据**（BUG-0387）：只复用「上次**完整成功**提交」的集合；输入是体固双精度相机。
座舱连续 `DOCKED` 时允许忽略 AU 往返尾差，但仍要求三轴传给 GPU 的 Float 全等；
进 / 出停靠首帧必重选；换天体、半径重建、任一增删失败 → 下帧重新对账。**不按时间抽帧。**

### 11.3 坐标系：三层，写错就浮空（本节是 2026-12-14 修复的落点）

| 量 | 所在空间 | 精度 | 谁负责换 |
| --- | --- | --- | --- |
| `cameraBodyM`、节点中心方向、`dir`、`sunDir`、`localBody`、绝对格号 | **天体固定系** | Double（CPU）/ Float 小量（GPU） | — |
| 实例 `transform`、`cdlodRoot` 位姿 | **场景根（Stage）** | Float | `CdlodSurfaceRig.placeRoot` |
| 修改器输入 `offset`、输出 `normalOut` | **场景根（Stage）** | Float | 顶点分支乘 `skyToStage` |
| 片元读回 `worldNormal` | 插值后的场景根系 | Float | 片元乘 `stageToSky` 转回体固系 |

**不变式**（跨面 / 跨节点的唯一判据）：

> 同一物理点（同 `dir`、同 `dist`）无论在哪个面、哪个节点、`cdlodRoot` 取何姿态，
> 在场景根坐标系里的最终位置唯一；共享边两侧顶点差 < 0.05 m，坡面法线同向。

由此派生 4 条硬约束：

1. `offset = q_stage←body · (relative·displayScale − position)`：**先减未缩放的 `position`，再整体旋转**。
2. 共享平面（`position`）保持原尺寸；只缩放最终几何、根偏移与光晕。缩放共享平面会让
   2,000 km 处格距落到 Float32 间隔以下，格号合并（BUG-0386 §8.1）。
3. 块内位移一律用小量展开（方向差 × R + 高度项），**禁止** `finalPos − centerPos` 两个 6.4e6 大数相减。
4. 法线与位移同空间输出；片元再用共轭转回体固系，`sunDir / localBody / 格号` 不换空间。

### 11.4 高度、频带与 morph（几何连续的唯一来源）

| 项 | 口径 |
| --- | --- |
| 接触面权威 | CPU `TerrainHeightField`（DEM + 地貌配方），飞控与降落判据只读它 |
| GPU 高度 | `cdHeight(dir, bodySeed, dist, relief, peakM)` = DEM + bands 3–11（32 位哈希）+ 地貌 forms，`clamp(±relief.y)`；`h` 是**海平面相对**高程（`CD_SEA_LEVEL_M`） |
| 海洋 | `hasWater` 是**气候属性**（不是 `h < 0`）；水面法线固定径向，海床高只用于分色 |
| 频带上限 | `cdMaxBand(dist)`：`nyquist = dist × 0.1`，取波长 ≥ nyquist 的最高频带；**逐顶点**、连续，不看 level |
| CPU 镜像 | `CdlodBandBudget.maxBandForDistance(distM)`，与 GLSL 位对位（`CdlodVertexShaderParityTest` 锁） |
| morph | `morphK = smoothstep(lodEnd·(1−0.15), lodEnd, dist)`；偶顶点的 `eh` 用**偶顶点自己的** `cdMaxBand(evenDist)` |
| 节点选择 | 细级锥内：`subdivide = depth < 18 && 最近点距离 < levelSize × 0.5 × 5`。锥外停细分，留粗叶子 |
| 细级锥 | VR 头显半角 50° + 缓冲 20°。轴 = 头显前向，不是舷窗法线 |
| 地平线剔除 | 四角 ∪ 四边大圆弧最近点，含 3° 基础余量 + 按天体半径加的地形起伏余量（宁可多画一块） |

**常量联动**：`LOD_DIST_SCALE = 5`、`MORPH_ZONE = 0.15` 满足 `scale·(0.5 − zone) > √2`（1.75 > 1.414），
保证最远角在换级前就进入 morph 区；`scale ≥ 4` 保证相邻节点 level 差 ≤ 1（只处理 2:1 过渡，
**不需要 T-junction 缝合**）。改这两个数必须重算不等式与 §11.4 全表。

### 11.5 片元：微法线 + 光照 + 大气

- 一个 Custom Function 双阶段（ADR-0034）：`#ifdef HAS_MODIFIER_POSITION` 分顶点 / 片元两支。
- 顶点回传 `GeomColor = (localBody / max(1, lodEnd/32768), h)`：局部坐标按块距离缩放后再传，
  避免超半精度插值器量程；片元按同系数还原。
- 微法线 = **有限差分**（`cdPerturbNormal`，距相机近才启用），格号 = `ivec3(fineBase) + ivec3(floor(fineFraction + localBody/2m))`；
  禁止 `dir × 频率`（band 12–14 在 Float32 下 fract 崩坏）。
- 光照 = 微法线 Lambert + 软终结线 + 环境光地板 + `ShipLamp`；`sunUp` 用径向 `dir`。
- 反照率按气候分两套色板（干盆 / 海陆），**干天体的负高程不能画成深水**（BUG-0142）。

### 11.6 当前验收状态（不把「应该好了」写成「已验证」）

| 项 | 结论 | 档位 |
| --- | --- | --- |
| 共享边跨面 / 跨节点几何一致（含斜视姿态） | JVM 用例复现旧路径 >1,000 m 错位，新路径 <0.05 m | `模拟器已验证`（纯函数） |
| 频带 / morph / 选级 / 省采样契约 | `surface.cdlod.*` 8 套件 56 例全绿；全量 6,854 例、1 跳过、0 失败 | `模拟器已验证`（纯函数） |
| 着色器进包 | 清 material cache 后重打，`verify_bundle.py` 通过 | `构建期核实` |
| 停靠 CPU 成本 | 选级 1 次 / 复用 1,982 次；12.779 → 0.703 ms、p95 13.380 → 0.938 | `真机已验证`（B3110） |
| 停靠绘制成本 | 可见 30.0 FPS / 隐藏 41.1 FPS（240 帧窗口） | `真机已验证`，**距 90 Hz 仍远** |
| 200 km 俯视方块悬崖 | 强边缘 8,084 → 2,683 px，轴对齐占比 66.2% → 27.2% | `模拟器已验证` |
| 2,000 km 侧视透星 | 同区域暗像素 5,319 → 0；滚转 45° 无成排黑缝 | `模拟器已验证` |
| 斜视（−25°/−10°）浮空蓝片 | 四机位截图已采集，自动指标混合地形明暗，**未做人眼判定** | `未验证` |
| 真机起降移动 / 出舱 / 非地球全航段 | 未测；模拟器读数不作性能结论 | `未验证` |

### 11.7 代码地图

| 层 | 文件 |
| --- | --- |
| 选级 / morph / 地平线（纯函数） | `surface/cdlod/CdlodNodeSelector.kt`、`CdlodBandBudget.kt`、`TerrainChunkKey` |
| 实例与复用 | `surface/cdlod/CdlodInstanceStreamer.kt` |
| 共享网格 / 面内投影 / 显示比例 | `surface/cdlod/CdlodSharedGrid.kt`、`CdlodVertexProject.kt` |
| SDK 适配（根位姿、材质端口、所有权、`terrain draw`） | `surface/cdlod/adapter/CdlodSurfaceRig.kt` |
| 着色器（双阶段 Custom Function） | `editor-asset/src/main/res3d/probe/Sources/Assets/cdlodVertex.glsl` + `CdlodVertexScene.usda` |
| 回写地基（CPU 接触面） | `celestial/terrain/SurfaceTerrain.kt`、`TerrainHeightField` |
| 回归锁 | `src/test/.../surface/cdlod/*`（8 套件） |

### 11.8 不要做

- ❌ 把 `offset` 写回体固系小量（斜视浮空蓝片会立刻回来）
- ❌ 在高度函数里按 level / 块地址切频带（频率裁剪只能是 `dist` 的连续函数）
- ❌ 让节点选择用块中心距离、morph 用顶点距离（两口径错开 ~`levelSize`）
- ❌ 缩放共享平面网格本体（只缩最终几何与根偏移）
- ❌ 用位移阈值 / 时间抽帧判断「相机没动」（会跨过细分与地平线临界）
- ❌ 把头显视锥外的节点从实例表删掉（地形残缺；锥外只许停细分）
- ❌ 只改材质 uniform 而不改 shader 契约，或反之（端口顺序错位不报错）

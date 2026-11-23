# ADR-0023：天体只有「一层皮」——外部视角与地表同源的 GPU 皮肤

- 状态：**已定（2026-11-20 负责人拍板：真实地球数据 + T0 按皮肤烘焙）· 实施中**
- 决策者：项目负责人（提出「外部视角与地表必须一脉相承 + 按距离逐帧精细化 + 为地球独立建模」）、
  Agent（现状取证与方案排序）
- 触发：负责人 2026-11-20 反馈 —— 「地面效果初见成效；外部太空视角的天体外观太差；
  不能外部看到绿色星球、降落之后地面与太空视角毫无关联」
- 关联：[ADR-0021](ADR-0021-celestial-lab-integration.md)（外观配方唯一入口）·
  [ADR-0022](ADR-0022-gpu-render-share-order.md)（渲染归 GPU）·
  [`landing-and-terrain.md`](../design/landing-and-terrain.md) §5.2 / §5.5 / §10 ·
  [`universe-visuals.md`](../design/universe-visuals.md) §3.4 / §5
- 关联知识库：`06-api-surface.md` §4.0.4（Custom Function 通道）· §4.0.4.0（一份材质只能一个
  Custom Function）· §4.0.4.5（端口数量）

---

## 0. 一句话

**今天不是「外部视角画得糙」，而是同一天体被五套不同的公式各画了一遍。**
要让外观「一脉相承」，唯一的做法是把天体表面收敛成**一个**纯函数
`skin(方向, 足迹)`，让 T0/T1/T2/T3 只做「用多密的采样去求它」，
而不是「各自换一种画法」。

---

## 1. 现状取证：一颗天体现在有几层「皮」

| 层 | 何时生效 | 谁在画 | 皮肤来源 | 采样密度 | 有云 / 雾 / 水面高光吗 |
| --- | --- | --- | --- | --- | --- |
| **T0** 圆面 impostor | 角径 < 12° | `BodyImpostorTexture`（共享 256 px 贴图） | **径向渐变 + alpha 剖面**，不含任何地貌 | 无 | 无 |
| **T1** 球面代理 | 12° ≤ θ < 60°（40° 换细档） | `SphereProxy` + `UnlitMaterial` | CPU **顶点色**，`TerrainHeightField.continentHeightM`（30 km 带限） | 4.3°（subdiv 4）/ 2.2°（subdiv 5） | 云只有一层覆盖率染色；**无雾、无高光** |
| **T2** 窗面光线追踪 | θ ≥ 60° | `planetSurface.glsl`（79 KB，真机）/ `planetSurfaceLite.glsl`（43 KB，模拟器） | GPU 逐像素：15 段带限高度 + 生物群系 + 水面 + 四层云壳 + 边缘霾 | 逐像素（纹素地距） | 全有 |
| **T3** 真几何地形 | 落地 / 贴地 | `terrainChunk.glsl`（55 KB） | GPU 逐像素，但**另一套**色板 / 雾 / 细节公式 | 24×24 网格 / 块 | 有距离雾与细节，**没有云影、没有水面** |
| （CPU 镜像） | 降级 / 预览 | `SurfaceColorizer` / `CloudField` / `TerrainHeightField` | Kotlin 再实现一遍 | — | — |

**判据**：同一个「天体表面」在四条产品路径上有 **4 套着色实现 + 2 份人手镜像的 GLSL
（真机 / 模拟器）+ 3 份 Kotlin 镜像**。任何一处调色，其余六处都不会跟着变。

## 2. 为什么现在做不到「一脉相承」

1. **公式不是一个。** `planetSurface.glsl` 与 `terrainChunk.glsl` 的文件头自己写着
   「两者不是同一份代码的两版，不能互相替换」。前者从窗面反推视线求交球面，后者读网格顶点。
   几何入口不同是合理的，**但配色、光照、雾、云必须共用**，今天没有共用。
2. **T1 的采样密度绑在顶点上。** 4.3° 的顶点间距在地球半径下是 **~440 km**，
   也就是说 12°–60° 这一段的大洲轮廓被量化到 440 km 的格子上；
   而同一个方向如果逐像素求值，在 12° 角径（约 30,600 km 远）时一像素只有 **~19 km**。
   两者差 **23 倍**，所以「远处一颗团块球、近处才有海岸线」。
3. **分级换的是「皮」而不是「采样密度」。** 现有跨带淡出（`CrossBandFade`）只能掩盖颜色跳变，
   掩盖不了「公式本身换了」——这正是用户看到的「绿色星球 → 灰白地面」。

## 3. 第一性原理的模型

### 3.1 皮肤的唯一定义

```
SkinSample skin(vec3 dirBody, float footprintM, PlanetParams p)
  → { heightM, normalBody, albedoLinear, waterMask, cloudAlpha, hazeTau }
```

- `dirBody`：天体坐标系单位方向（与 `TerrainHeightField` / `ChunkMesh.normals` 同框）
- `footprintM`：**一个采样跨越的地面米数**（不是像素，不是米每纹素）
- `p`：一份参数块（seed / 色板 / 海平面 / 振幅 / 大气 / 云量）

### 3.2 两条不变量（后续所有实现都必须满足）

1. **足迹决定细节，层级不决定外观**：
   `skin(dir, f)` 对 `f` 单调带限（波长 < 2f 的成分必须淡出），
   因此同一 `(dir, f)` 在任何宿主上必须给出同一个颜色（容差内）。
2. **层级只决定「怎么采样」**：网格 / 四边形 / 贴图是采样器，不是配方。

### 3.3 由不变量直接得到「逐帧精细化」

`footprintM` 随距离连续变化 → 颜色连续变化。**不需要任何按距离触发的换皮逻辑**。
用户要的「每一帧按距离精细化」是这条性质的推论，不是一个额外功能。

## 4. 目标架构

### 4.1 一份核心 + 三个薄宿主

```
tools/shader/planetSkinCore.glsl        单一真源（全部分带/配色/云/霾公式）
        │  由脚本拼接（`#include` 在 filamat 链路不可用，只能物理拼接）
        ├── planetSkinSphere.glsl   ← T1 球面代理（片元阶段，读顶点方向）
        ├── planetSurface.glsl      ← T2 窗面（片元阶段，读反推视线）
        └── terrainChunk.glsl       ← T3 网格（片元阶段，读顶点位置）
```

- 宿主文件只保留「怎么拿到 `dirBody` / `footprintM` / 太阳方向」这三件事。
- 一致性由 JVM 测试锁住：抽出拼接后的核心段落，逐字比对三份宿主里必须相同
  （做法与现有 `PlanetSurfaceShaderParityTest` 一致）。
- `planetSurfaceLite.glsl`（模拟器版）继续存在，但**也由同一核心生成**，
  只替换噪声次数与种子端口宽度。

### 4.2 各宿主的 `footprintM`

| 宿主 | 算法 | 12° 角径时的量级（地球） |
| --- | --- | --- |
| T3 网格 | 每顶点地距 × 屏幕插值 | 0.3–13 m |
| T2 窗面 | 视线-球求交的射线微分 | 0.5–3 km（贴边更大） |
| T1 球面 | `距离 × 像素角 / cos(入射角)` | **~19 km** |
| T0 圆面 | 固定值（烘贴图时选定，如 80 km） | 80 km |

T1 的 `footprintM` 可以在顶点阶段算好、插值到片元；若 `dFdx` 在 Custom Function 里不可用
（未验证，见 §7），这是唯一需要的兜底。

### 4.3 T0 也要同源

现状那 256 px 径向渐变贴图**没有任何地貌**，是「外部视角太差」在最小角径段的直接原因。
两条路（择一，取决于 §8 的拍板）：

- **A（推荐）**：按 `(预设, seed)` 烘一张 512 px 圆面贴图，取 `skin(dir, 80 km)`，
  再按相位旋转。缓存 8 颗 ≈ 4 MB；一次烘焙 26 万次求值（`GalaxySkyTexture` 的量级）。
- **B**：删掉圆面，T0 段也用低模球 + 同一皮肤（subdiv 2 只有 15.8° 边长，轮廓会看出多边形）。

### 4.4 地球专属配方（本期唯一的「独立建模」对象）

在核心之上加一份 `EarthRecipe`（只给 `PlanetPreset.EARTHLIKE` 且 `body.isEarth` 时启用），
它与现在所有岩质行星共用同一套宿主与同一套带限规则：

| 要素 | 做法 | 为什么必须进核心（而不是某个宿主里） |
| --- | --- | --- |
| 大陆 | 域扭曲 + 2.8 Mm / 900 km 两段的低频 fBm，阈值取 29% 陆地（与现有海平面口径一致） | 否则 T1 与 T3 的海岸线位置不同 |
| 海洋 | 0.71 覆盖；0–200 m 浅海偏青、深海偏靛；太阳方向镜面高光 | 外部视角最缺的就是高光与深浅 |
| 冰盖 | `|纬度| > 66°` 叠噪声，向海面延伸 | 极区是最容易被认出的「地球特征」 |
| 云 | 5 条纬向带（赤道辐合 / 副热带晴 / 中纬风暴 / 极区）驱动现有四层云壳 | 云是「从太空看地球」的主要观感来源 |
| 云影 | 沿太阳方向偏移采样一次云密度，压在地表反照率上 | 外部与地表同时生效，观感提升最大 |
| 大气 | 现有 `psLimbHaze` / 晨昏线红化，按高度衰减 | 边缘蓝边是「精致」的关键 |
| 夜面 | 沿海陆地稀疏暖点（仅太阳在地平线下时） | 夜面不再是死黑，且与地表一致 |

## 5. 备选方案与取舍

| 方案 | 做法 | 主要代价 | 结论 |
| --- | --- | --- | --- |
| **A 单核心 + 三宿主**（推荐） | §4.1 | 需要一次 bundle 重建回合；核心拼接脚本 + 一致性测试 | 唯一能真正做到「一脉相承」的路 |
| B 全用光线追踪四边形 | 删掉 T1 球面，T0/T1 也用贴地平面的反推视线 | 违反 R-T3-1「天体必须是真 3D 网格」；环系遮挡与轮廓出问题 | 不采纳 |
| C 顶点色加密 | subdiv 6/7（4 万 / 16 万顶点）继续用 `UnlitMaterial` | 顶点色仍然做不了云、雾、水面高光；只是把 440 km 变 110 km | 只作 A 失败时的降级 |
| D 真实地球数据 | NASA Blue Marble（公有领域）+ ETOPO/Natural Earth 高程烘成 mip 金字塔 | 仓库增重几十 MB；CPU 碰撞与 GPU 皮肤都改读同一张纹理（一致性反而最容易保证） | 与 A 不冲突，是 A 的「数据版核心」 |

## 6. 实施分期与验收判据

| 期 | 做什么 | 验收 |
| --- | --- | --- |
| **E1** | 抽出 `planetSkinCore.glsl`；T2 两份 GLSL 改为由它生成；`--check` 级的一致性测试 | 现有 `testDebugUnitTest` 全绿；T2 画面像素差 ≤ 现有抖动 |
| **E2** | T3 `terrainChunk.glsl` 改用同一核心（保留网格入口，只换配色/雾） | 落地后地面颜色与 T2 同 `dir + footprint` 一致（JVM 采样比对） |
| **E3** | 新增 `planetSkinSphere.glsl` + `SphereProxyMaterial`，T1 改逐像素 | 12°/40°/60° 三个角径下，同一经纬点的颜色与 T2 差 ≤ 5% |
| **E4** | T0 圆面按皮肤烘焙（§4.3 A） | 角径 3°/8°/12° 三档下，大洲轮廓与 T1 同貌 — **已落地（2026-11-20），但「与 T1 同貌」未达成：圆面恒定非洲半球，见 [BUG-0149](../bugs/BUG-0149-t0-earth-disc-hemisphere-fixed.md)** |
| **E5** | `EarthRecipe` 全套（§4.4） | 人眼：太空 → 降落全程录一段，不出现「换了颗星球」 |

E1–E2 不动几何与调度，风险最低；E3 需要一次 bundle 重建回合（`editor-asset` 加一份场景 + 材质）。

## 7. 风险与未验证项

| # | 未验证 | 怎么验 | 不通过的后果 |
| --- | --- | --- | --- |
| 1 | `Custom Function` 里能否用 `dFdx` / `fwidth` | E3 前置探针（一次 bundle 回合） | 退回「顶点阶段算 footprint 再插值」 |
| 2 | `ShaderGraphMaterial` 的 `opacity` 能否逐帧 `setParameter`（跨带淡出需要 alpha） | 同上 | 跨带只能硬切，或把淡出改到节点图里用 `ND_*` 组合 |
| 3 | 一份材质的 33 个端口是否够 T1 皮肤（`terrainChunk` 已用到 33） | E3 前数清楚端口 | 打包参数（把常量合并进向量） |
| 4 | 单核心拼接后着色器体积（T2 现 79 KB）在模拟器上的编译时间 | E1 后测冷启动 | 模拟器版继续走 lite 变体 |

## 8. 拍板结果与实施进度（2026-11-20 追加）

负责人通过两轮结构化选择拍板：

| 问题 | 选择 | 含义 |
| --- | --- | --- |
| 地球皮肤从哪来 | `real_data` | NASA Blue Marble 系反照率 + 真实高程，离线烘 mip 金字塔 |
| T0 圆面怎么处理 | `bake` | 按同一皮肤烘 512 px 圆面贴图，每颗天体一张、缓存 8 颗约 4 MB |

### 8.1 已落地（E5 的「数据 + CPU 宿主」这一段）

| 项 | 状态 | 证据 |
| --- | --- | --- |
| 真实数据离线烘焙 | **完成** | `tools/earth/bake_earth.py`；产物 `albedo_4096.png` 4.8 MiB + `height_2048.png` 0.7 MiB；脚本自带 6 条定点校验（珠峰 / 马里亚纳 / 撒哈拉 / 太平洋 / 沙漠色 / 海水色），失败即退出码非 0 且不写盘 |
| 数据来源与许可 | **完成** | `app/src/main/assets/earth/SOURCE.md`（反照率 CC BY 4.0 需署名；高程只用 z ≤ 4 的公有领域档） |
| 皮肤领域模型 | **完成** | `com.spacetraveler.skin.EarthSkin`（等距圆柱采样 + 4 级 mip + 足迹选级）、`OceanGlint`（海面镜面斑） |
| T1 球面代理改用真实皮肤 | **完成（模拟器待取证）** | `SphereProxy.build(earthSkin=…)` + `EarthSkinSurfacePainter`；`EarthSkinSuitability` 只放行「岩质 + 有大气 + 温带」 |
| A/B 开关 | **完成** | `DebugSwitches.DEBUG_EARTH_REAL_SKIN`（关 = 旧程序化色板，连资产都不读） |
| 数据正确性锁 | **完成** | `EarthSkinTest` 8 例（含自写的 `TestPngDecoder`，因为 Android 单测里没有 `javax.imageio`） |

### 8.1.1 T0 圆面（E4）已落地（2026-11-20 上午）

| 项 | 状态 | 证据 |
| --- | --- | --- |
| 圆面按皮肤烘焙 | **完成** | `skin/EarthDiscBake`（纯函数）+ `universe/BodyImpostorTexture.fillEarthDiscSlot`；`EarthDiscBakeTest` 锁「左陆右海」与临边/大气混色 |
| 地球槽顶点色改纯白 | **完成** | 圆面槽里已是 sRGB 反照率，再乘生成侧 tint 会双重滤色（实测整颗深蓝、大洲看不见）；`BodyDiscAtlasTest` 新增两例锁「地球槽白 / 其余仍 tint」 |
| 模拟器验证 | **完成** | `planet 12 2` + `sun phase 90`：圆面色相 58.2% 天蓝（210–240°）+ 21.9% 橙（30–60°，撒哈拉）+ 白（云/极冠）。档位 `模拟器已验证` |
| 与 T1 同貌 | **未达成** | T0 烘的是固定半球（天体固定系 `+Z`），T1 按真实观察者方向取色 ⇒ 12° 跨带大洲挪位。建档 [BUG-0149](../bugs/BUG-0149-t0-earth-disc-hemisphere-fixed.md)（观察中） |
| T2 仍在程序化色板 | **未达成** | `planet 70 2` 窗内色相 18% 黄 / 27% 黄绿 / 27% 绿 / 25% 青，无海蓝、无沙漠橙 ⇒ 60° 处仍「换一颗星球」 |

### 8.1.2 T3 地形几何接真实高程（E5 的「几何宿主」，2026-11-20 下午）

| 项 | 状态 | 证据 |
| --- | --- | --- |
| 生成途径可插拔 | **完成** | `surface/TerrainRelief.kt`；程序化（默认）/ 真实高程 / 混合三条途径，`TerrainReliefContractTest` 14 例（JVM 已验证） |
| 真实高程当几何基座 | **完成（模拟器已验证）** | `ElevationDemTerrainRelief`：`EarthSkin` 高程 + 程序化补 `< 30 km` 细节；地球振幅 11 500 m、海平面覆盖 0.5 |
| 组合根唯一开关 | **完成** | `DebugSwitches.DEBUG_TERRAIN_RELIEF` + `DEBUG_TERRAIN_RELIEF_BODIES`；日志前缀 `EDITOR-HOST: [地形途径]` / `[地形采样]` / `[地形颜色]` |
| 量测 | **完成** | 三点采样 撒哈拉 −151 / 太平洋 −3 681 / 珠峰 +4 852 m（Python 独立采样同图 739 / −4 294 / 5 550）；`land 9 2` 正常。详见 [`changes/2026-11-20-terrain-relief-pathway.md`](../changes/2026-11-20-terrain-relief-pathway.md) |
| T3 顶点色接反照率 | **完成（模拟器已验证）** | `TerrainRelief.albedoInto(..., footprintM, out)` 第四条契约；`TerrainChunkMeshBuilder` 逐顶点取真实底色，失败回落色板。三点探针 `[地形颜色]` 撒哈拉 0.81/0.67/0.50 · 太平洋 0.01/0.04/0.18 · 珠峰 0.64/0.64/0.64。详见 [`changes/2026-11-20-terrain-relief-pigment.md`](../changes/2026-11-20-terrain-relief-pigment.md) |
| T2 底色接反照率 | **完成（模拟器已验证）** | `TerrainSurfacePainter` 真实底色优先、明暗仍走 `SurfaceColorizer.shadeInto`；落地画面 `R−B` 由 0.011（灰）变 0.033（暖） |
| T3 **片元着色器**底色接反照率 | **未达成** | `terrainChunk.glsl` 是 `ShaderGraphMaterial`，图里没有贴图端口 ⇒ 87 m 以下（T3 接管）仍程序化色板，与 T2 不一致。需一次 bundle 回合 |
| T2 几何接真实高程 | **未达成** | `usesRealElevation` 时 GPU 路径被关掉、退回 CPU 光栅；GLSL 里的高度仍是程序化公式（E1/E2 才能放开） |

### 8.1.3 底色（反照率）接进地形途径（E5 的「颜色宿主」，2026-11-20 傍晚）

负责人选择 **`albedo`**：把 T3/T2 的底色换成真实反照率，**保留**程序化明暗
（而不是整条着色器改采样贴图）。

| 项 | 状态 | 证据 |
| --- | --- | --- |
| 「底色」成为途径契约的一部分 | **完成** | `TerrainRelief.albedoInto(x,y,z,footprintM,out): Boolean`，默认 `false`（程序化途径零改动） |
| 零分配 mip 采样 | **完成** | `EarthSkin.albedoLinearInto` + 256 项 sRGB→线性查表；按 `footprintM / bodyRadiusM` 选级 |
| T2 底色 | **完成（模拟器已验证）** | `TerrainSurfacePainter` 真实底色优先、失败回落 `biomeColorInto`；有真实底色时海面不再乘 ridged 细节 |
| T3 顶点色 | **完成（模拟器已验证）** | `TerrainChunkMeshBuilder` 逐顶点采样，足迹 = 顶点间距 |
| 混合途径不被压暗 | **完成** | 只对「成功给出底色」的成员归一化权重（否则 `blend:60:40` 的地面亮度只剩 40%） |
| 量测 | **完成** | `[地形颜色]` 三点：撒哈拉 0.81/0.67/0.50 · 太平洋 0.01/0.04/0.18 · 珠峰 0.64/0.64/0.64；落地画面 `R−B` 0.011 → 0.033。详见 [`changes/2026-11-20-terrain-relief-pigment.md`](../changes/2026-11-20-terrain-relief-pigment.md) |
| T3 片元着色器底色 | **未达成** | 见 §9 第 4 条；后果是 87 m 上下底色不一致 |

### 8.2 与草案的偏差（连同理由）

| 草案写法 | 实际做法 | 理由 |
| --- | --- | --- |
| 「NASA Blue Marble + ETOPO/Natural Earth 高程」 | 反照率用 **Solar System Scope 8K daymap**（Blue Marble 衍生，CC BY 4.0）；高程用 **joerd Terrarium 瓦片 z ≤ 4** | 2026-11-20 本机实测：`eoimages.gsfc.nasa.gov` 与 `ngdc.noaa.gov` connect timeout、Wikimedia 429。可达的公有领域/CC-BY 源只有这三个 |
| 「T1 改逐像素」（E3） | **本轮先做顶点色 + 真实数据**，逐像素仍待 bundle 回合 | 顶点色这条路**零 bundle 成本**、当天可验证；逐像素需要 Editor 回合，排到 E3 |
| 未提 mip 选择规则 | 补「取满足『一个纹素 ≤ 一个足迹』的**最粗**一级」 | 直接采 2048 图会复现 4.3° 顶点的**花斑**（`landing-and-terrain.md` §5.2 同坑） |
| 未提贴图格式 | 反照率存 **PNG**（4.8 MiB，而非 JPEG 0.9 MiB） | Android 单测没有 `javax.imageio`；PNG 能被自写解码器读 ⇒ 测试能直读仓库资产做定点断言 |

## 9. 待办（按依赖排序）

1. **E3 探针**：`editor-asset` 加 `PlanetSkinSphereScene.usda` + `planetSkinSphere.glsl`，用
   `ShaderGraphMaterial` 的 `Image_file` 绑 `albedo_4096.png` / `height_2048.png`，
   一次 bundle 回合验三件事：`dFdx` 可用、`opacity` 可逐帧、33 端口够不够。
2. **E1/E2**：抽 `planetSkinCore.glsl`，T2 / T3 接同一核心（当前两套调色板仍会漂）。
3. **E4 圆面跟随观察者**：当前圆面恒定非洲半球（[BUG-0149](../bugs/BUG-0149-t0-earth-disc-hemisphere-fixed.md)）。
   三条修法（重烘 / 地球不用圆面 / 只修滚转）代价见该记录 §9，**待拍板**。
4. **T2/T3 与真实数据的衔接**：T2 的 `psBiome` 目前 100% 程序化；真实数据的低频段必须先落进
   `psBiome`，否则 60° 跨带那一刻仍会「换一颗星球」——这是「一脉相承」验收的真正门槛。
   **2026-11-20 下午进展**：T3 的**几何**已能走真实高程（§8.1.2），
   且 T2 / T3-顶点色的**底色**已能走真实反照率（§8.1.3）——
   **仍未接的是 T3 片元着色器那一路**：`terrainChunk.glsl` 的着色器图里没有贴图采样端口，
   接真实贴图必须做一次 Editor + `spatialbundle` 回合（约束见 [`gpu-dual-path.mdc`](../../.cursor/rules/gpu-dual-path.mdc)），
   做完才能消掉「< 87 m 与 > 87 m 底色不一致」。

### 8.1.4 途径可**运行时**切换（取证手段，2026-11-20 晚）

负责人要求「后续多条生成途径效果做**交叉对比**，甚至混合使用」；`DEBUG_TERRAIN_RELIEF`
是编译期常量 ⇒ 换一次要重装一次包，凑不齐"同机位只变一个变量"的三帧。

| 项 | 状态 | 证据 |
| --- | --- | --- |
| 运行时切换 | **完成（模拟器已验证）** | 调试指令 `relief procedural\|earth-dem\|blend:60:40` → `PortholeEditorHost.activeTerrainReliefId`；入口校验在 `DebugCommandParser.parseRelief`（格式错当场拒，不交给 `terrainReliefOf` 静默退回） |
| 切完必须是同一机位 | **完成** | 记录 `LandRequest` 并按原参数重摆；不重摆会让离地从 5 m 变 2 360 m（超 T3 上限 87 m）⇒ 退回 T2，比的是渲染器不是途径 |
| 混合权重算术 | **完成（2026-11-20 下午修正）** | ⚠️ 原口径把**比例**加权相加（各成员分母是自己的振幅），修正前 `blend:60:40` 报 −2 943.4 m / −2 748.8 m 并误当作"与手算差 0.6 m"；改成**米口径**后撒哈拉 `earth-dem` **+334.9 m** / `procedural` −2 506.8 m / `blend:60:40` **−1 370.1 m**（手算 −1 370.06）。见 [BUG-0152](../bugs/BUG-0152-blend-mixes-normalized-ratios-not-meters.md) |
| 像素判据 | **完成**（2026-11-20 下午按新行为重测） | 同机位 5 m（`sun phase 55`）：`dem↔proc` 平均差 **39.35**（>8 占 46.60%）· `dem↔blend` **89.56** · `proc↔blend` **51.26**（>8 占 50.73%）。三者变大的原因是修正前两条途径都是"深海"、画面趋同 |
| 三帧读数一致 | **完成** | 三帧 `离地=5.00m`、`视点` / `上Stage` / `窗外·上` / `太阳·地法线` 逐项相同 |
| 运行期间顺带修的缺陷 | **已修复** | `sun phase` 的天顶写死成 `(0,0,−1)`，换经纬度落点后白昼被算成夜面（[BUG-0150](../bugs/BUG-0150-sun-phase-zenith-hardcoded.md)）|
| 观感评判（哪条更像真实地球） | **未达成** | 本轮只交付可重复的取证手段与数值判据；人眼结论留给下一轮 |

**2026-11-20 下午续作**（[修改报告](../changes/2026-11-20-terrain-coastline-guard-and-blend-units.md)）：
同一条途径链上又查出两处"接缝"——真实高程的 `< 30 km` 细节会把陆地压到 0 m 以下、
被画成海（[BUG-0151](../bugs/BUG-0151-land-detail-noise-flips-coastline-sign.md)），
混合途径的权重是**比例**口径而不是米口径（[BUG-0152](../bugs/BUG-0152-blend-mixes-normalized-ratios-not-meters.md)）。
前者加护栏（3° 网格 7 080 点翻转 709 → 0），后者改为米口径；`earth-dem` 单途径读数在修正前后同值。

设计与取舍详见 [`changes/2026-11-20-terrain-relief-runtime-switch.md`](../changes/2026-11-20-terrain-relief-runtime-switch.md)。

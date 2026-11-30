# 对标调研：tellux（three.js 地球引擎）——大气 / 体积云 / 地形 / 光照

- 调研日期：2026-11-28
- 触发：开发人员给出的参考项目（`https://github.com/cyanfish-x/tellux`，
  示例页 `…/sandcastle?example=atmosphere`、`…/sandcastle?example=ground-clamp`）
- 档位：**未验证**（只读仓库源码与官方文档，没有在本项目复现任何效果）
- 结论状态：**未拍板**（本文只给依据、代价与建议，不改代码）

> 名词口径见 [`../glossary.md`](../glossary.md)：本文的「云穹顶」「体积云」「空气透视」「天球」
> 都按词汇表用，不另造词。

---

## 0. 一句话结论

**tellux 自己没有写大气和体积云**：它把 `@takram/three-atmosphere`（Bruneton 预计算 LUT）
与 `@takram/three-clouds`（Skybolt 系四层密度场 + 多次散射 + 级联 Beer 阴影图）**集成**进
three.js，并在这两个包外面做补丁（夜光、星点、贴地、AgX）。

所以「照 tellux 抄一套」这句话拆开是两件事：

| 想借的东西 | 在哪个仓库 | 能不能借 |
| --- | --- | --- |
| 大气 / 体积云的**算法与参数** | `takram-design-engineering/three-geospatial`（MIT） | ✅ 借结构与数值（纯函数可移植） |
| 云的**逐像素 raymarch + 时间抖动 + 重投影** | 同上（GLSL，每像素最多 500 步） | ❌ 平台没有这个入口（详见 §4.3） |
| tellux 的「云与大气联合积分」补丁 | `cyanfish-x/tellux`（MIT） | ✅ 借思路，可闭式落地（§5） |
| 地形 | tellux 用 Cesium / 天地图**流式瓦片** | ❌ 形状完全不同（§6） |

**许可**：两个仓库都是 MIT（`license.spdx_id = MIT`），属
[`asset-sourcing.mdc`](../../.cursor/rules/asset-sourcing.mdc) 的白名单档 2；
但代码是 TypeScript / GLSL，**不能直接搬**，移植算法必须按
[`algorithm-provenance.mdc`](../../.cursor/rules/algorithm-provenance.mdc) 在文件头写明来源、许可证与移植日期。

---

## 1. 取证方式（可追溯）

| 项 | 值 |
| --- | --- |
| tellux 仓库 | `cyanfish-x/tellux`，默认分支 `dev`，648 个文件（`git/trees?recursive=1`） |
| 版本 | `package.json` → `0.3.0`，`tellux` 本身 MIT |
| 关键依赖（pin 死版本） | `@takram/three-atmosphere 0.19.1`、`@takram/three-clouds 0.7.6`、`@takram/three-geospatial 0.9.1` |
| 被引实现仓库 | `takram-design-engineering/three-geospatial`（MIT，1796★） |
| 落地副本（不入库，`/tmp/` 已 gitignore） | `tmp/ref/takram/*`、`tmp/ref/tellux/*` |

读过的文件与用途：

| 文件 | 用途 |
| --- | --- |
| `packages/clouds/src/shaders/clouds.frag`（31 KB） | 云的主步进、多次散射、阴影图、能量守恒积分 |
| `packages/clouds/src/shaders/clouds.glsl`（6 KB） | 密度场：天气图、形状侵蚀、细节、湍流、高度剖面 |
| `packages/clouds/src/CloudLayers.ts` | 四层默认参数（高度 / 厚度 / 密度 / 形状） |
| `packages/clouds/src/qualityPresets.ts` | 四档质量的步数与阈值 |
| `packages/atmosphere/src/AtmosphereParameters.ts` | 瑞利 / 米氏 / 臭氧的物理系数 |
| `packages/atmosphere/src/shaders/bruneton/*.glsl` | LUT 预计算 + 运行时采样 |
| `packages/clouds/src/CloudsEffect.ts`、`CloudsMaterial.ts` | 参数表与 uniform 打包方式 |
| tellux `src/rendering/AtmosphereShaderPatches.ts`（21 KB） | tellux 在 takram 之上打的所有补丁 |
| tellux `examples/rendering-prototypes/IntegratedCloudAtmosphere.ts` | 云 × 大气联合积分（§5） |
| tellux `docs/guide/atmosphere-and-effects.md`、`docs/guide/lighting.md` | 对外参数面与两条光照路径 |
| tellux `docs/design/ground-clamp.md` | 贴地方案与「为什么否决 CPU 采样」 |

---

## 2. 它的大气：Bruneton 预计算 LUT（不是我们现在的闭式单次散射）

### 2.1 事实

`AtmosphereParameters.ts` 里是 Bruneton「Precomputed Atmospheric Scattering」那套参数表，
**长度单位是千米**（`bottomRadius = 6360000` 米，写进 uniform 时乘 `METER_TO_LENGTH_UNIT`）：

| 参数 | 值 | 备注 |
| --- | --- | --- |
| `solarIrradiance` | `(1.474, 1.8504, 1.91198)` | 大气顶太阳辐照度 |
| `sunAngularRadius` | `0.004675` rad ≈ 0.268° | 与我们的 `SunAngularSize` 同量级 |
| `bottomRadius` / `topRadius` | 6360 km / 6420 km | 大气层厚 60 km |
| `rayleighScattering` | `(0.005802, 0.013558, 0.0331)` /km | 垂直 τ = 0.0464 / 0.1085 / 0.2648 |
| `mieScattering` / `mieExtinction` | `0.003996` / `0.00444` /km | 单次反照率 0.9 |
| `miePhaseFunctionG` | `0.8` | Cornette-Shanks，不是 HG |
| `absorptionDensity` | 两层线性拼接，25 km 处为峰的**帐篷** | 有效积分厚度 **15 km**（0–10 km 被 clamp 成 0，10→25 线性升，25→40 线性降；见 §2.3 的核对） |
| `absorptionExtinction` | `(0.00065, 0.001881, 0.000085)` /km | 臭氧，垂直 τ = 系数 × 15 km |
| `groundAlbedo` | 0.1 | 地面反照率**参与**散射 |
| `muSMin` | `cos(120°)` | 预计算覆盖到太阳高度 −30° |

运行时读四张 LUT（2D 透射 / 3D 散射 / 2D 辐照度 / 3D 高阶散射），
`HigherOrderScattering` 与单次散射分开存，再按 4D 双线性插值取天空辐射。

**与我们对照**：我们的 `AtmosphereProfile` 存的是**垂直光学厚度** τ（`tauRayleighRgb` / `tauMie` /
`tauOzoneRgb`），上一轮新增的 `SunPathOptics` 用 Kasten-Young 气团把 τ 换成太阳方向的相对透过率，
再叠 `MULTIPLE_SCATTER_PATH_SHARE = 0.35` 近似多次散射。两者是**同一个物理量的两种参数化**：

- 他们存「每 km 的系数 × 密度剖面」，我们存「整根垂直柱的 τ」——换算关系
  `τ_vertical = coefficient × scale_height`，两边数值对得上（瑞利 0.0464 对 0.049，差 5%，
  是我们按地球实测标定过的那 5%）。
- **他们多出的东西**：多次散射的 3D LUT、地面反照率耦合（`groundAlbedo = 0.1`）、
  地平线以下的球面几何裁切。我们都没有，且**本轮不建议补**（见 §7 B1）。

### 2.2 一处容易误判的口径差异（记下来防止以后改错）

臭氧系数两边「哪个通道最大」不同：

| | R | G | B |
| --- | --- | --- | --- |
| 我们 `tauOzoneRgb` | **0.032** | 0.020 | 0.004 |
| takram `absorptionExtinction × 15 km` | 0.0098 | **0.0282** | 0.0013 |

这**不是矛盾**，是通道基不同：我们按 (600 / 550 / 450) nm 取 Chappuis 带
（峰在 600 nm ⇒ R 最大），takram 按 (680 / 550 / 440) nm 取（680 nm 已在带外 ⇒ G 最大）。
两边都符合各自基下的物理。**下次谁看到「臭氧吃绿色」不要直接改我们的 R/G 顺序**，
先确认通道基。

换算成吸收截面（÷ 300 DU = 8.06×10¹⁸ molec/cm²）就能直接比：

| | λ | σ（我们） | σ（takram） | 公开 Chappuis |
| --- | --- | --- | --- | --- |
| R | 600 / 680 nm | 3.97e-21 | 1.21e-21 | ≈5.4e-21（603 nm 峰） / ≈0.9e-21 |
| G | 550 / 550 nm | 2.48e-21 | **3.50e-21** | ≈3.2e-21 |
| B | 450 / 440 nm | 0.50e-21 | 0.16e-21 | ≈0.1e-21 |

两边都在同一量级、同一个数量级关系上成立；我们的 R 比公开峰值**低约 26%**
（等价约 240 DU 在峰值截面下的效果），属于"标定偏保守"，不是量纲错。

### 2.3 外部口径对拍（本轮的 C 项产出）

把 takram 的参数换成与我们同口径的**垂直 τ**（`τ = 系数 × 标高`），再比：

| 量 | 我们（地球） | takram / Bruneton | 差 | 判断 |
| --- | --- | --- | --- | --- |
| 标高 `H` | **8.433 km**（`R·T/(μ·g)`，T=288.15 K） | 8 km（`exp_scale = −0.125` /km） | +5.4% | 两边各自自洽，我们用的是理想气体式 |
| Rayleigh β（反推） | 0.005810 / 0.013637 / 0.033321 /km | 0.005802 / 0.013558 / 0.033100 /km | **+0.15% / +0.58% / +0.67%** | ✅ **通过**：说明我们那组"按天顶/地平线标定"的 τ 与 Bruneton 的独立系数只差不到 1% |
| Rayleigh 垂直 τ | 0.049 / 0.115 / 0.281 | 0.0464 / 0.1085 / 0.2648（8 km） | +5.6% / +6.0% / +6.1% | 这 6% **全部**来自标高 8.43 vs 8.0，不是系数错 |
| Mie 垂直 τ | **0.040** | 0.00533（消光）/ 0.00480（散射），H=1.2 km | **7.5×** | ⚠️ 口径不同：我们是"约 15° 日晕"标定值，它是晴空边界层气溶胶。**不改**（改了整条地平线亮度要重标） |
| Mie 单次反照率 ω | 无（`tauMie` 同时当散射与消光，`AerialPerspective` L193 已写明） | **0.9**（0.004 / 0.00444） | —— | ⚠️ 真实缺口：火星尘埃 ω≈0.9 ⇒ 我们让尘埃**完全不吸收**，火星地平线偏亮 |
| Mie 相位函数 | HG，`g = 0.76` | Cornette-Shanks，`g = 0.8` | —— | 差异在背向散射：CS 多一个 `(1+cos²θ)` 因子。视觉上低于一档，不改 |
| 臭氧 LUT 位置 | 均匀可压式（`exp(−τ·airMass)`，airMass 上限 33） | 15 km 帐篷 → 预计算进透射 LUT | —— | 我们的"平面平行 + 上限 33"是标准近似，与 LUT 同族，不改 |

**结论（C 项）**：

1. **瑞利这条最该担心的，其实已经对了**——外部独立实现反推出的系数与我们差 <1%。
   以后不要再用"τ 是不是偏大"当理由去调瑞利。
2. **米氏 τ 的 7.5× 是设计选择，不是错**；但**缺 `ω`（吸收）**是真的物理缺口，
   对火星这种 `τMie = 0.9` 的尘埃大气影响最大。
3. 臭氧 26% 偏保守，改它只影响暮光段的紫红程度，**必须 A/B 看图**，不能只按数字改。

---

## 3. 它的体积云：四层密度场 + 多次散射 + 级联 Beer 阴影图

### 3.1 密度场四件套（`clouds.glsl`）

```
weather(2D, 4 通道)  ×  heightScale(半圆)  →  coverage remap
      ↓
3D shape 侵蚀（1 - shape）
      ↓
3D detail 细节（顶部 pow6 蓬松、底部 1-detail 絮状），按 mip 淡出
      ↓
turbulence 3D 位移（随云移动速度滚动）
      ↓
densityProfile（exp / linear / constant 四系数，逐层）
      ↓
density × densityScale → scattering / extinction
```

几个可直接拿走的**公式**（不是代码，是方法）：

1. **形状高度函数**（`clouds.glsl` L68-72）：
   `shapeAlteringFunction(h, b) = 1 − (2·h^b − 1)²`，把云底压平、云顶收圆。
   比线性高度渐变更像积云，且只有一次 `pow` + 一次乘。
2. **覆盖度到密度的连续映射**（L93-105）：
   ```
   factor = 1 − coverage · heightScale
   density = remap(localWeather, factor, factor + coverageFilterWidth)
   ```
   注意它是**插值区间宽度** `coverageFilterWidth`（0.5–0.6）控制软硬，
   **不是**我们这种「`proxyDensity <= 0.005` 就整格丢掉」的二值门。
   本轮给远云带做的 `footprintPresence` 是「把二值门改成面积平均」，
   这条公式是同一个问题的**另一半答案**：把门本身变成斜坡。
3. **高度剖面**（L108-112）：`expTerm·e^{expScale·h} + linearTerm·h + constantTerm`，
   用来同时表达「低层平底」「高层卷云薄」。
4. **能量守恒积分**（`clouds.frag` L591-597，Frostbite 2016 §5.6.3）：
   `∫ = (L − L·T) / σ`，前提是 `σ` 在一步内为常数。

### 3.2 受光：三步太阳光 + 阴影图 + 多次散射八阶

`clouds.frag` L534-583 的顺序是：

1. `marchOpticalDepth` 沿太阳方向走 2–3 步（近处细节）；
2. 再叠**级联 Beer shadow map** 的光学厚度（远处大尺度阴影）；
3. `approximateMultipleScattering(opticalDepth, cosTheta)` —— Kulla「oz_volumes」那套
   几何级数近似（L397-415）：
   ```
   coeffs = (1,1,1);  attenuation = (0.5,0.5,0.5)
   for i in 0..N:  S += a·e^{−τ·b}·phase(cosTheta, c);  coeffs *= attenuation
   ```
   默认 `multiScatteringOctaves = 8`，低档也不降（注释里说降了会整体变黑，需要补 fudge）。
4. `powder`（L581-583）、`skyGradient`（L574-576）、`groundBounce`（L560-572）。

**我们现在的对应物**：`CloudDomeShading` 用 `STEPS_FULL = 16` / `LITE = 8` / `CPU = 5` 次主步进，
`LIGHT_STEPS = 3` / `2` / `0` 次太阳步进，`MAX_STEP_ALPHA = 0.35`，**没有多次散射项**。
差距不是「精度差一点」，是**背光面会直接掉到单次散射的极暗**，
这在积云底部会表现为「本该发灰、结果发黑」。

### 3.3 性能量级（决定哪些能搬）

`qualityPresets.ts`：主步进最坏 500 次 / 像素（high），low 档 200 次；
阴影图 3 级 × 512²，50 次/像素；再叠 8 阶多次散射展开。
这是**1440p 桌面 WebGL** 的预算，和「模拟器上一块 249 级、约 5 px 核心的盘」不是一个量级。

---

## 4. 为什么这些渲染手法在 PICO 上「不能照搬」（三条硬边界）

### 4.1 没有逐像素 raymarch 入口

我们云穹顶是**烘焙的顶点色网格**（`CloudDomeMesh` + `CloudDomeShading`，CPU 一次算完），
真机 GPU 版的 `GpuCloudMarch` 还停在「资源未绑定」状态。
所以 takram 的 `mipLevel`、STBN 抖动、`maxIterationCount = 500` 这些**全部不适用**：
我们每像素只有顶点插值，没有循环。

### 4.2 没有时间抖动 / 重投影 / TAA

`clouds.frag` 的 `temporalJitter` + `reprojectionMatrix` + `outputDepthVelocity`（L940-950）
依赖一张历史缓冲。平台既没有后期通道也没有历史帧缓冲（KB `04-...` / `C82`：`StageStyle.Full`
下连天空盒都没有）。**没有抖动 ⇒ 步数必须靠更大的步长省，边缘只能靠几何密度。**

### 4.3 顶点密度就是边缘分辨率的上限

远云带的顶点格是 `2.8125° × 0.45°`（`CloudLayer.DOME_VERTEX_FOOTPRINT_RAD`）。
本轮 `footprintPresence` 把二值门改成面积平均后，相邻顶点最大差值从 0.36 降到约 0.30
（`CloudDomeShadingTest`），已经接近「一个顶点格内能做到的极限」。
**再往下要软，只能换采样方式**（逐像素贴图），不是继续调阈值。

---

## 5. tellux 最有价值的一条原创：云与大气的**联合积分**

`examples/rendering-prototypes/IntegratedCloudAtmosphere.ts` 的做法（`integrateCloudAtmosphere`）：

> 不在云的「前沿深度」处对云做一次空气透视，而是**在云步进的每一步**都乘上该点的
> 空气透过率与内散射：`∫ T_air · (S_cloud + S_air · dT_cloud)`。
> 它用分部积分把「先算云、再套大气」变成「一次联合积分」。

**为什么这条对我们直接有用**：我们的 `AerialPerspective` 现在是一张**单独的薄片**，
距离取「眼 → 云带中面」（`AerialPerspective.alphaAt`），也就是**单一深度**。
后果与 takram 修之前一模一样：

- 厚云与薄云被按**同一个深度**洗白 ⇒ 云的层次被压平；
- 天顶方向的云被过度洗白（文件头已写明「取到无限远会让天顶也走完一整根垂直柱」）。

**可闭式落地的版本**（不需要逐像素）：在 `CloudDomeShading` 的步进里，
把每步的 `T_air(距离)` 用我们已有的解析式（`SkyOptics` / `AerialPerspective` 同族）算一次，
乘进 `transmittanceIntegral`。/ 这是纯函数，JVM 可测，不碰平台 API。

---

## 6. 地形：它做的是**流式瓦片 + 贴地分类**，不是生成地形

用户给的 `ground-clamp` 示例，演示的是**实体贴合地形**，不是地形生成。

| 它有什么 | 实现 | 我们有吗 |
| --- | --- | --- |
| 地形数据 | Cesium / 天地图 `quantized-mesh` 瓦片流（`TerrainTilesetFactory`、`QuantizedMeshTerrainSampler`） | ❌ 我们是程序化高度场，无瓦片流 |
| 贴线 / 贴面 | **GPU 阴影体 + 读主场景深度纹理逐片元分类**（`GroundClampPass`） | 不需要：我们高度场是闭式的，`SurfaceContact` / `GroundStandability` 直接算 |
| 为什么否决 CPU 采样重建（`ground-clamp.md` §0.2） | 「流式 LOD 一动就过时、仍会穿山 / 浮空」 | 这条**不适用于我们**（没有 LOD 流动） |
| 地形预算 | 依赖几何误差 + 瓦片 LOD | 我们是固定分层 |

**结论：地形部分不取。** 唯一值得记的是它那条判断：**「贴地」的正确判据是逐片元分类而不是
CPU 采样高度**——这反过来印证我们的做法（闭式高度场 = 采样永不过时）是另一种正解，
不需要因为它用了 GPU 分类就怀疑自己。

---

## 7. 差距清单与建议（按本项目三条原则排序）

| # | 差距 | 现状 | 参考做法 | 代价 | 建议 |
| --- | --- | --- | --- | --- | --- |
| **C1** | 云**背光面发黑**（无多次散射） | `LIGHT_STEPS = 3`，单次散射 | Kulla 八阶几何级数（可只取 3 阶） | 纯函数，O(3) 每采样点 | ✅ **P2，先做** |
| **C2** | 云与大气的**单一深度**耦合 | `AirDomeMesh` 一张薄片 | 每步乘 `T_air`（§5） | 纯函数，改 `CloudDomeShading` | ✅ **P2，随 C1 做** |
| **C3** | 云只有**一层高度剖面** | 单层穹顶 + 包络 | 四层（低积云 / 中积云 / 高卷云） | 采样成本 ×2–3 | ⏸ 等 C1/C2 之后再评估 |
| **C4** | 覆盖度仍是**门 + 面积平均** | `smoothstep` + 4 抽样 | `1 − coverage·h^b` 连续映射 | 小 | ⏸ 与 C1 一并重算时顺手换 |
| **C5** | 边缘软化的**顶点密度上限** | 顶点色穹顶 | 逐像素 | 需要换采样方式 | ⚠️ 需先验平台通路（见下） |
| **C6** | 大气多次散射 / 地面反照率 | 0.35 路径份额近似 | 3D LUT + `groundAlbedo` | 预计算 + 存储，大 | ❌ **不建议**：我们不需要 4D LUT 精度，现有闭式已够用 |
| **C7** | 米氏**没有吸收项**（`ω = 1`） | `tauMie` 同时当散射与消光 | `ω = 0.9`（地球）/ 火星尘埃同量级 | 加一个字段 + 三处消费点 | ⏸ 只对火星这类尘埃大气有感，需 A/B |
| **C8** | 臭氧比公开截面**低约 26%** | `tauOzoneRgb = 0.032 / 0.020 / 0.004` | 按 300 DU × 公开截面 ≈ 0.044 / 0.026 | 只改数据 | ⏸ 只影响暮光紫红，必须 A/B 看图（§2.3） |

### 关于 C5：唯一需要先做探针的一条

`UnlitMaterial` 是**唯一**能挂贴图的非着色器材质
（KB `06-api-surface.md` §4.0.10.1：`setBaseColorTexture`；同一行已注明「贴图与顶点色是否相乘
**未验证**」）。如果这条路成立，云穹顶可以从「顶点色」换成「预烘 RGBA 贴图」，
边缘就是**逐像素**的，C5 直接消掉。**但三条前提交叉未验证**：

1. `UnlitMaterial(TRANSPARENT)` + `setBaseColorTexture` 能否出**带 alpha 的软边**；
2. 贴图是否与 `setBaseColor` 相乘（否则云色昼夜变化要另找通道）；
3. 必须 `setApplyToneMapping(false)`（KB **C56**），且该材质是否也吃「位图几乎全透明 ⇒
   `INVALID_CONTENT`」（KB **C79**）。

⇒ 这是一次 **10–20 分钟的模拟器探针**（一块四边形 + 一张 128² 径向渐变贴图 + 开关 A/B），
不该直接开工。

---

## 8. 建议的下一步（三选一，需拍板）

| 选项 | 做什么 | 得到什么 | 风险 |
| --- | --- | --- | --- |
| **A（推荐）** | C1 + C2：把多次散射近似与「逐空气透过率」写进 `CloudDomeShading` 的纯函数层，配单测与 A/B 截图 | 云底不再发黑、云层有厚薄层次；**不动平台材质**，不依赖任何未验证通路 | 需要一次重烘焙 + 人工看图；模拟器帧率若掉要在 `STEPS_LITE` 上让步 |
| **B** | C5 探针：`UnlitMaterial + setBaseColorTexture` 的软边通路 | 若成立，边缘台阶**根因**消失（现在只是被面积平均压住） | 三条前提交叉未验证，可能整条路不通 |
| **C（已完成）** | 什么都不动，先把 takram 的臭氧 / 米氏系数当**外部口径**校一遍我们的大气 | 一次低成本的对拍 | 收益最小（我们上一轮刚做完太阳方向光学厚度） |

**我建议 A**：它落在原则 2（画面表现）的缺口上、且完全可 JVM 测；B 应该先探针再决定，
不宜当主线的第一步。

> **进展（2026-11-28）**：C 已执行完毕，产出见 §2.3——瑞利系数经外部对拍**确认无误**
> （差 <1%），米氏 τ 的 7.5× 属设计选择，新记下两条可选项 C7（米氏吸收）/ C8（臭氧 26% 偏保守），
> 两者都要 A/B 看图才动。**A 与 B 仍未开工。**

---

## 9. 不取清单（明确写下，避免下次重新评估）

| 不取 | 原因 |
| --- | --- |
| Bruneton 4D LUT 预计算 | 我们是烘焙 + 顶点；LUT 的收益是逐像素精度与多次散射，我们没有逐像素 |
| 500 步逐像素 raymarch | 平台无逐像素云通道；且预算差两个量级 |
| STBN / 时间抖动 / TAA 重投影 | 平台无历史缓冲、无后期 |
| 瓦片流的**数据源**（`quantized-mesh` 解码 / Cesium / 天地图） | 与程序化高度场是两套形状，且我们不做网络依赖 |
| 瓦片流的**调度架构**（四叉树 + 屏幕误差） | ~~我们的解法没有它的 LOD 问题~~ **2026-11-28 更正：有**（覆盖只到 1948 m、细化不看视向、槽位一满就冻结）。已单独立项评估，见 [`tiled-terrain-path.md`](tiled-terrain-path.md) |
| 视频 / 示例页的观感作为验收 | 那是 WebGL + 桌面 GPU；本项目验收只认模拟器 / 真机取证 |

---

## 10. 参考

- tellux：<https://github.com/cyanfish-x/tellux>（MIT，`dev`，v0.3.0）
- three-geospatial：<https://github.com/takram-design-engineering/three-geospatial>（MIT）
- 算法原文：
  - Bruneton & Neyret, *Precomputed Atmospheric Scattering*（2008）
  - Hillaire, *A Scalable and Production Ready Sky and Atmosphere Rendering Technique*（2020）
  - Schneider, *Real-Time Volumetric Cloudscapes*（2015）
  - Kulla & Conty, *Revisiting Physically Based Shading*（2019，`oz_volumes` 多次散射近似）
  - Frostbite, *Physically Based Sky, Atmosphere and Cloud Rendering in Frostbite*（2016，§5.6.3 / §5.9.1）
- 本项目相邻文档：[`cloud-lod-and-translucency-research.md`](cloud-lod-and-translucency-research.md)、
  [`sky-scattering-and-ambient-research.md`](sky-scattering-and-ambient-research.md)、
  [`petalwake-and-star-citizen-research.md`](petalwake-and-star-citizen-research.md)

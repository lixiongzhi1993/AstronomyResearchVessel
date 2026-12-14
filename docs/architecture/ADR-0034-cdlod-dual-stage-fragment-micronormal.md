# ADR-0034：CDLOD 片元微法线 —— 双阶段 Custom Function + 绝对格号高频噪声 + 有限差分扰动

- 状态：**已定（2026-12-13，用户选定「adr_then_probe」：先落 ADR + changes，再从阶段 1 探针动手）·
  决策落定，实施待阶段 1 探针验证两个通道假设（§7）**
- 决策者：Agent（按 [`first-principles.mdc`](../../.cursor/rules/first-principles.mdc) §2 +
  [`research-before-decide.mdc`](../../.cursor/rules/research-before-decide.mdc) 的实证），
  由负责人以「执行计划下一步」放行
- 触发：真机截图确认 CDLOD 地形 96.4% 平坦块状观感；根因是「顶点坡面法线差分 → 插值」，
  4.8 m quad 内法线线性插值，亚顶点尺度的碎石 / 草叶起伏全部缺失
- 关联：[ADR-0024](ADR-0024-gpu-dem-texture-channel.md)（贴图通道）·
  [ADR-0008](ADR-0008-domain-sdk-boundary.md)（领域层不碰 SDK）·
  [BUG-0343](../../docs/bugs/BUG-0343-*.md)（64 位 `uvec2` 挂死）·
  [`seamless-landing-v3-continuous-cdlod.md`](../design/seamless-landing-v3-continuous-cdlod.md) §3.4
- 关联知识库：`06-api-surface.md` §4.0.8（双阶段 Custom Function / `#ifdef HAS_MODIFIER_POSITION`）·
  §4.0.4.3（`ND_normal_vector3` 四空间）· §4.0.4.4（绝对格号跨块连续）

---

## 0. 一句话

**CDLOD 的片元微法线不沿用「顶点坡面差分 → 插值」，而是在同一个 Custom Function 里开两条阶段分支：**
顶点分支继续算几何位移 + 坡面法线，片元分支用 **「CPU 传绝对整数格号 + 片元块内偏移」**（复用 T3 已验证的
`TerrainChunkDetailFrame`）算高频细节噪声，再用 **有限差分坡度**（复用 T3 已验证的 `tcPerturbNormal`）
把微法线扰动叠加在插值坡面法线上。它同时解决「96.4% 平坦」与「高频噪声 Float32 精度崩坏」两个问题，
且**不发明任何新噪声实现**。

---

## 1. 现状：为什么 96.4% 是平坦的

上一轮 `cdlodVertex.glsl`（R2-D）把法线做成**顶点坡面差分**：

```glsl
// 3a. 坡面法线：数值差分沿 u/v 参数方向各一步
vec3 dirU = cdFaceDirection(faceIndex, u + step, v);
vec3 dirV = cdFaceDirection(faceIndex, u, v + step);
float hU = cdHeight(dirU, ...) - CD_SEA_LEVEL_M;
float hV = cdHeight(dirV, ...) - CD_SEA_LEVEL_M;
vec3 n = normalize(cross(tangentU, tangentV));
```

`n` 是**逐顶点**算的，片元拿到的是 `n` 在 4.8 m quad 内的**线性插值**——quad 内没有任何
亚顶点尺度的法线变化。而 `SurfaceTerrain.BANDS` 的 band 12–14（0.42 m / 0.12 m / 0.035 m，
碎石 → 草叶）在几何段**根本不参与**（`GEOMETRY_FOOTPRINT_M = 1.0` 把 < 0.6 m 波长压成 0），
v3 §3.4 明确这些频带「贴地质感，片元算法线扰动」——但上一轮受「一份材质只能一个 Custom Function」
限制，这条片元扰动被推迟，于是贴地只剩插值坡面 = 平坦块状。

## 2. 两个硬约束（决定方案形状）

### 2.1 片元高频噪声不能用 `dir × 频率`（Float32 精度，数值已验证）

band 12–14 若沿用顶点着色器的 `cdFbm3(dir × freq)`，`dir × freq` 的绝对值超 Float32
精确整数上限 2^24（数值验证：band 12 在 `|dir|>0.55` 时 fract 精度 ≤ 1 位，band 13/14 全线
fract=0），三线性插值退化成 cell 阶跃。**唯一解是 T3 已验证的「绝对格号」**：

```
片元格坐标 = 整数格号（CPU double 取整，float32 精确 ≤ 2^24）
            + 格内小数（CPU [0,1)）
            + 块内偏移 / cellM（片元，量级 ≤ 1e4）
整数部分走 ivec3 加法（精确），小数部分走 float ⇒ 相邻节点还原同一格号，逐像素连续。
```

`TerrainChunkDetailFrame.of(anchorBodyM)` 就是 CPU 侧的完整实现（精度上界 2^24，
最大岩石行星 2.5 R⊕ 细格号 ≤ 7.96e6 安全）。CDLOD 片元直接复用，把 `anchorBodyM`
换成**节点球面中心 `centerBodyM = centerDir × R`**。

### 2.2 片元只能用 32 位哈希，编译时间随内联深度超线性

64 位 `uvec2` 在 Adreno 挂死（BUG-0343 / KB C73）；`tcHashU32`（32 位 + `& 0xFFFFFF`）
是唯一「编得过也跑得动」的形态。所以片元高频噪声**复用 `tcHashU32` + `tcCellNoise`**，
不改哈希、不引入 64 位。

## 3. 决策

### 3.1 双阶段 Custom Function（复用上一轮已验证的机制）

一个 `Custom Function` 双输出，分别接 `GeometryModifier.modelPositionOffset`（vertex）
与 `UnlitSurface.inputs:color`（fragment）。函数体用 `#ifdef HAS_MODIFIER_POSITION` 隔离：
顶点分支做位移、片元分支做微法线（`dualStageGuarded` 探针已进包验证，KB 06 §4.0.8 #3）。

### 3.2 片元微法线用有限差分，不用 dFdx / Mikkelsen 屏幕导数

上一轮 changes 报告里写的「dFdx 片元法线」在本 ADR **改为有限差分**。理由（实证）：

| 方法 | 原理 | 风险 | 状态 |
| --- | --- | --- | --- |
| Mikkelsen `PerturbNormal`（dFdx/dFdy 屏幕导数） | 对 `surf_pos` / 高度求屏幕导数 | 需要 dFdx 隔离；`surf_pos` 导数在三角形内是常数，仍可能 faceted；本项目无验证 | 探针只验了编译 |
| **有限差分坡度（`tcPerturbNormal`）** | 沿切平面基采样 4–5 个高度邻点求坡度 | 每点一次噪声采样（4–5 次） | **T3 已验证**（terrainChunk.glsl，真机） |

有限差分复用 T3 已验证代码、**不依赖 dFdx**（`#ifdef HAS_MODIFIER_POSITION` 隔离仍保留，
但片元分支里没有 dFdx，隔离更简单），是本项目「能指到已验证代码」的第一选择。

### 3.3 数据流（顶点 → 片元）

| 通道 | 顶点写 | 片元读 | 装什么 |
| --- | --- | --- | --- |
| `modelPositionOffset` | `offset = finalPos − centerPos − position` | （引擎位移） | 几何位移（不变） |
| `GeometryModifier.color`（color4，已验证） | `vec4(localBody, h)` | `ND_geomcolor_color3` | 节点局部天体坐标 `localBody = finalPos − centerPos`（量级 ~ 节点尺度）+ 高度 h |
| `GeometryModifier.normal`（vec3，**待验证 §7**） | 坡面法线 `n` | `ND_normal_vector3 space="world"` | 宏观坡面法线（微法线扰动的基础） |

- **`localBody` 必须顶点显式传**，不能从片元 world 坐标反推：反推要加 6.4e6 量级的
  `anchorPosition`（Float32 0.5 m 精度），对 2 m 格高频噪声会跳 0.25 格；而 `localBody`
  顶点直接算（量级几米），精度完美。
- **宏观坡面法线不能丢**：它是山体迎光面 / 背光面明暗的来源，微法线扰动叠加在它上面，
  不能用径向 `dir` 顶替（否则回到塑料球）。
- CPU 侧每节点算一份 `TerrainChunkDetailFrame.of(centerBodyM)`（节点球面中心绝对格号），
  走 uniform 传给片元；种子 / 光照参数沿用现有 uniform。

### 3.4 片元分支的职责

1. 从 color4 拆 `localBody`、`h`；从 normal 通道拆 `n`（归一化后）。
2. `cell = ivec3(fineBase) + ivec3(floor(fineFraction + localBody / FINE_CELL_M))`（绝对格号还原）。
3. 高频噪声 = 一段 32 位 fBm（cell 噪声），按 maxBand / 距离淡出（复用 `tcOctaveFade` 思路）。
4. 微法线 = `tcPerturbNormal` 同构（切平面基 + 有限差分坡度），叠加到 `n` 上。
5. 光照 = `cdBiomeElevation(h, hasWater) × (ambient + CD_DIFFUSE × ndl + shipLamp)`，与顶点
  现公式同形，但 `ndl` 用扰动后的微法线（这是 96.4% 平坦消除的关键：quad 内有高频明暗）。
6. 输出 lit 到 `UnlitSurface.color`。

## 4. 被否决的方案

| 方案 | 否决理由 |
| --- | --- |
| 片元沿用 `dir × 全局频率` | Float32 fract 崩坏（§2.1 数值） |
| 64 位 `uvec2` / `umulExtended` | Adreno 挂死（BUG-0343 / KB C73） |
| Mikkelsen dFdx 屏幕导数 | `surf_pos` 导数在三角形内为常数 → 仍 faceted；无已验证实现；有限差分更稳 |
| 细节噪声仅节点局部（跨节点跳变） | 违反第一性原理 §2「同一位置稳定」 |
| 从片元 world 坐标反推 localBody | 6.4e6 量级加法精度 0.5 m，高频格号跳格 |
| 用径向 `dir` 顶替坡面法线 | 山体坡面明暗丢失，回到塑料球 |

## 5. 明确不做

- 不改几何段（bands 0–11）的 `cdHeight` 与碰撞 bit-exact 同源（仍走 `dir × 频率`，只在顶点算）。
- 不改 CDLOD 的 morph / 节点选择 / 频带预算（`CdlodBandBudget` / `CdlodInstanceStreamer` 不动）。
- 不引入第三套噪声实现：片元高频复用 `tcHashU32` + `tcCellNoise`（T3 同源）。
- 不调整 band 12–14 的振幅 / 坡度（观感归专门分支）；本项目只保证「微法线通道状态正确」。

## 6. 分阶段实施

| 阶段 | 做什么 | 通过判据 |
| --- | --- | --- |
| **1 探针** | `DualStageProbeScene` 加一个球面片探针：验证 `ND_normal_vector3 space="world"` 读「顶点写 GeometryModifier.normal 后的法线」、color4 传 localBody、绝对格号噪声 + 有限差分微法线出图、跨节点连续 | 探针色板 + 两个通道假设判据（§7） |
| **2 改造** | `cdlodVertex.glsl` / `CdlodVertexScene.usda` 拆双阶段；`CdlodSurfaceRig` 传节点锚点格号 uniform；CPU 侧 `CdlodDetailFrame`（`TerrainChunkDetailFrame` 同构，参数化为 CDLOD 节点锚点） | 单测锁「相邻节点共享边界点还原同一格号」；`verify_bundle.py` 进包 |
| **3 验证** | 真机截图 A/B（贴地 5 m 眼高，同一机位） | 贴地近景不再 96.4% 平涂，有碎石 / 草叶法线起伏；跨节点无缝 |

## 7. 待验证点（阶段 1 探针的第一目标）

| # | 假设 | 判据 | 备选（若不通） |
| --- | --- | --- | --- |
| 1 | 片元 `ND_normal_vector3 space="world"` 读到「顶点写 `GeometryModifier.normal` 修改后的法线」，不是网格原始占位 `(0,1,0)` | 立方体 / 球面片各面出 6 种方向色（与 T3 `normalProbe` 同判据） | color4 改传 `n`，`localBody` 用 `ND_position_vector3 space="world"` + uniform 反推（精度降到 0.5 m，细节格从 2 m 放宽到 8 m） |
| 2 | 顶点写 `GeometryModifier.normal` 不破坏 `modelPositionOffset` 位移 | 位移与法线同时生效，无材质降级 | 见上 |

## 8. 来源（可追溯）

- 本项目已验证代码：`terrainChunk.glsl`（`tcHashU32` / `tcDetailAt` / `tcPerturbNormal`）、
  `TerrainChunkDetailFrame.kt`、`cdlodVertex.glsl`（12 段几何 + 坡面差分）。
- 平台实测：KB 06 §4.0.8 #3（双阶段 Custom Function + `#ifdef HAS_MODIFIER_POSITION`，2026-12-13 验证）、
  §4.0.4.3（`ND_normal_vector3` 四空间）、§4.0.4.4（绝对格号跨块连续）、KB 05 C73（64 位挂死）。
- Filip Strugar, *Continuous Distance-Dependent Level of Detail for Rendering Heightmaps*（CDLOD 架构前提）。
- 以上均为公开文献与自有代码，未使用任何逆向工程实现细节
  （见 [`algorithm-provenance.mdc`](../../.cursor/rules/algorithm-provenance.mdc)）。

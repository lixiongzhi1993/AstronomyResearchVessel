# 调研 R1：CDLOD 片元高频微法线的 Float32 精度卡点与局部重定基裁决

- 任务：T1（P2 画面）
- 日期：2026-12-13
- 卡点现象：方案 B 要在片元阶段重算 band 12–14 高频噪声做微法线扰动，第一版设想
  沿用顶点着色器的 `cdFbm3(dir * frequency)`，但撞上 Float32 精度墙。

## 1. 问题定义

方案 B 要在片元阶段重算 band 12–14 高频噪声（波长 0.42–0.035 m）做微法线扰动，
替代当前「顶点坡面法线差分 → 插值」导致的 96.4% 平坦块状观感。要决定的是：
片元里高频噪声的**坐标通道怎么选**，才能既不崩 Float32 精度、又保证跨节点逐像素连续。

怎样算解决：片元能还原 band 12–14 的高频细节，且相邻节点共享边界点得到同一绝对格号。

## 2. 检索记录

| 来源 | URL | 版本 / 日期 | 许可 | 可借鉴的具体机制 | 是否采纳 |
| --- | --- | --- | --- | --- | --- |
| 本项目 `terrainChunk.glsl`（T3 地形块，真机已验证） | 自有代码 | 当前 | 自有 | CPU 绝对整数格号 + 片元块内偏移 | ✅ 采纳 |
| `TerrainChunkDetailFrame.kt` | 自有代码 | 当前 | 自有 | 拆「整数格号 + 格内小数」+ 精度上界 | ✅ 采纳 |
| `TcHashU32.kt` / `cdlodVertex.glsl` | 自有代码 | 当前 | 自有 | 32 位哈希是唯一编译得过又跑得动的形态（BUG-0343 / KB C73） | ✅ 采纳 |
| Filip Strugar CDLOD 论文 | 公开文献 | — | — | morph 网格 + LOD 判据（与本卡点无关，确认方案 B 架构前提） | 否（仅背景） |
| Mikkelsen PerturbNormal（unparametrized bump mapping） | 公开文献 | — | — | `surf_norm + dFdx/dFdy(surf_pos) + 高度导数` | 否（仅补充） |
| KB 05 `C73` / `C101` / `C102` | 官方实测 | 当前 | — | 64 位 `uvec2` 在 Adreno 挂死；编译时间随内联深度超线性 | ✅ 采纳（排除 64 位） |

检索词：`cdlod` `fragment normal` `perturb normal` `float32 precision` `absolute cell id` `terrain detail normal`。

## 3. 候选方案

### 方案 A：CDLOD 片元复用 T3「绝对格号 + PerturbNormal」（**推荐**）

- 片元高频细节噪声改用 `tcDetailAt` 同款「CPU 传节点锚点绝对格号 + 片元块内偏移」；
- 微法线用 `tcPerturbNormal`（有限差分坡度，T3 已验证）；
- 顶点阶段保持 12 段 `cdHeight` 几何位移（bit-exact 不破坏）+ 坡面法线差分（宏观法线）；
- 代价：CDLOD 需新增「节点锚点格号」uniform（CPU 侧每节点算一次，复用
  `TerrainChunkDetailFrame` 的 splitCell 逻辑）；片元需要「节点内相对天体坐标」。

### 方案 B：Mikkelsen PerturbNormal + dFdx（纯屏幕导数）

- 片元 `surf_norm`（插值法线）+ `dFdx/dFdy(surf_pos)` + `dFdx/dFdy(height噪声)`；
- 高度噪声仍要片元重算高频段，精度问题照旧 → 必须叠加方案 A 的绝对格号；
- 结论：不能替代 A，只能作为 A 的「梯度来源」补充。

### 已否决的低频替代

| 方案 | 不采纳理由 |
| --- | --- |
| 片元沿用 `dir × 全局频率` | Float32 fract 崩坏（§1 数值） |
| 64 位 `uvec2` / `umulExtended` | Adreno 挂死（KB C73 / BUG-0343） |
| 低频替代（降低细节噪声频率） | 丢失 0.42 m 以下的贴地质感，治标不治本 |
| sin 解析噪声 + 绝对相位 | sin 相位 `2πx/λ` 同样超 Float32 精度（x ~ 6.4e6 m） |
| 细节噪声仅节点局部（跨节点跳变） | 违反第一性原理 §2「同一位置稳定」 |

## 4. 第一性原理裁决

- **需求是否要求**：是。第一性原理 §2「同一位置稳定」要求同一片地表同一位置，
  微法线必须逐像素连续，不能跨节点跳变；§1 模拟效果要求地表细节真实在算而非贴图。
- **架构是否允许**：允许。CDLOD 已有 CPU→GPU 的 instance customData 通道，可扩展；
  片元世界法线经 `ND_normal_vector3 space="world"` 已有验证（T4 探针 H1）。
- **P1/P2/P3**：P2 画面状态（微法线消除 96.4% 平坦块状，不是观感调参）。
- **最小改动可验证**：方案 A 复用已验证的 T3 机制，只换坐标通道、不引入新噪声实现，
  单测可锁「相邻节点共享边界点还原同一格号」。

**最终裁决：方案 A**。它复用已验证的 T3 方案，同时解决「精度」与「跨节点连续」两个问题，
且不引入新的噪声实现（直接复用 `tcDetailAt` 的 32 位 hash + 绝对格号）。

## 5. 结论与验收判据

选**方案 A**。判据：

- JVM：`TerrainChunkDetailFrameTest`（已存在，锁格号拆分与 glsl 同值）；
- 新增：CDLOD 片元细节噪声的 CPU 参考（`TerrainChunkDetailFrame` 同构，参数化为 CDLOD
  节点锚点），单测锁「相邻节点共享边界点还原同一格号」；
- 真机/模拟器：跨节点截图 A/B，判据「无块缝」，日面漫反射出现高频坡度对比。

失败分支：若片元读回 world normal 与顶点坡面法线口径不一致（光照跳变），退回
「顶点法线 + 片元仅微扰动」的分层，保证宏观法线不动。

### 数值验证（Float32 位对位）

```
Float32 精确整数上限 2^24 = 16777216
band11(1.8m,  f=3.5e6):  dir=0.99 时 ulp=0.25  （当前顶点极限，勉强可用）
band12(0.42m, f=1.5e7):  dir=0.80 时 ulp=1.0, fract 完全丢失
band13(0.12m, f=5.3e7):  dir=0.10 起 fract 全 0
band14(0.035m,f=1.8e8):  dir=0.10 起 fract 全 0, ulp 高达 16
```

结论：band 12 在 `|dir| > 0.55` 时 fract 精度 ≤ 1 位，band 13/14 全线崩坏。
`dir × 全局频率` 在片元 Float32 下**不可行**。

### 可借鉴的机制（决定性：T3 已验证方案）

`terrainChunk.glsl` 的 `tcDetailAt` + `TerrainChunkDetailFrame.of()`：

```
片元格坐标 = 整数格号（CPU double 取整，float32 精确，≤2^24）
            + 格内小数（CPU [0,1)，float32 精度足够）
            + fragPos / cellM（片元块内相对坐标除法，量级 ≤ 1e4）
整数部分走 ivec3 加法（精确），小数部分走 float。
两个块描述同一物理点时得到同一绝对格号 ⇒ 噪声逐像素连续，无需 rebase。
```

精度上界：最大岩石行星 2.5 R⊕ = 1.59e7 m，细格号 ≤ 7.96e6 < 2^24，安全。
`TerrainChunkDetailFrameTest` 单测已锁 FINE_CELL_M=2.0 / COARSE_CELL_M=8.0 与 glsl 同值。
这套方案已在真机 T3 地形块验证（细节跨块无缝），是**本项目已验证的、可复用的答案**。

## 6. 未采纳与风险

- 方案 B（Mikkelsen dFdx）不采纳：仍要求片元重算高频段，精度照旧崩，只能作为 A 的
  梯度来源补充，本轮不引入（避免双路径）。
- 遗留风险：片元 `dFdx/dFdy` 在 Adreno 上的导数精度未单独验证；本轮用 CPU 有限差分
  `cdPerturbNormal`，不依赖屏幕导数，规避该风险。
- 对上一轮 changes 报告「片元重算 band 12–14」的修正：方案骨架不变，坐标通道从
  `dir × 频率` 换成「绝对格号」；几何段（0–11）与碰撞的 bit-exact 同源不受影响
  （仍走 dir × 频率，且只在顶点算）。

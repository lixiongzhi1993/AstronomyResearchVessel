# BUG-0009：系内巡航时天体一顿一顿（每 0.2 s 阶跃一次）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-03 |
| 最后更新 | 2026-11-03 |
| 状态 | 已修复 · 待模拟器人眼 |
| 复现次数 | 1 |
| 影响模块 | `universe`（`CelestialDepthCompression`）· `star`（`StarLayerEntities`）· `tablet` |
| 回归锁 | `universe/CelestialDepthCompressionTest` |
| 相关文档 | [`changes/2026-11-03-cruise-depth-compression.md`](../changes/2026-11-03-cruise-depth-compression.md) · `design/sky-backdrop-and-approach.md` §3.3.1 |

## 1. 现象（关键词优先，写用户原话）

> **用户反馈**：行星系巡航飞近 / 飞远时，天体尺寸**阶跃**变化，像"一顿一顿"。

| 关键词 | 说明 |
| --- | --- |
| `巡航顿挫` `天体阶跃` `一顿一顿` `跳变` | 现象 |
| `0.2 s` `CRUISE_SKY_REFRESH_INTERVAL` `showSkyBodies` | 代码检索词 |
| `半角` `14° → 0.03°` | 数值指纹 |

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（视觉）/ 真机（人眼更明显） |
| 前置 | 系内超巡档；持续改变与中心天体的距离 |
| 步骤 | 巡航飞近中心天体，观察窗外天体大小 |
| 触发概率 | 必现（只要距离在变） |

## 3. 根因

**一句话**：把连续量做成了"每 0.2 s 重建一次"，且重建时是**固定距离改半径**。

- 旧路径：`CRUISE_SKY_REFRESH_INTERVAL_SECONDS = 0.2` + 距离变化 ≥ `2e-4 AU` 才
  `showSkyBodies` → `showCenterBodySphere` detach/attach → 用**新半角**重建 `StarApproach`
  （壳距固定 ⇒ 只改半径）。
- 5 Hz 的离散化 + 半径跳变 ⇒ VR 里一眼可见的阶跃；固定距离改尺寸本身也不符合"在飞近"。

**为什么以前没发现**：功能上"天体在动"，只有近距离连续观察才暴露；没有"角径连续"的断言。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 每帧 `CelestialDepthCompression` → `setRenderPlacement`（距离与半径**同乘**压缩因子） | `universe/CelestialDepthCompression.kt` |
| 2 | 语义 AU → 理想渲染距：近限内恒等，以外对数压缩；`R_c = tan(θ)·d_c` | 同上 |
| 3 | 真球只写 Transform，不再 detach/attach | `star/StarLayerEntities.setRenderPlacement` |
| 4 | θ 跨 2° 才切 impostor（域切换不逐帧抖） | `PortholeSpace.updateCruiseSkyBodies` |
| 5 | 删除 0.2 s / Δd 常量 | `PortholeEditorHost.advanceSystemCruise` |

**不变式**：

> 角径随距离**连续**变化（近限内 C¹），任何"定时重建"都不许出现在逐帧可视量上。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `CelestialDepthCompressionTest` | 角径保真、近限 C¹、单调连续 | `模拟器已验证`（JVM） |
| 编译 | `compileDebugKotlin` 通过 | `模拟器已验证` |
| 模拟器人眼 | 巡航是否还顿 | **未验证** |

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.universe.CelestialDepthCompressionTest"
```

人眼判据：巡航全程角径连续变化，不出现"每 0.2 s 跳一档"的节奏。

## 7. 踩坑教训

1. **"定时重建"就是把连续量离散化**：在 VR 里 5 Hz 的尺寸跳变非常明显，
   哪怕功能"是对的"。
2. **固定距离改尺寸 vs 改距离**：先定不变式（角径 = f(距离)），再决定动哪个量；
   两者混用会出现"越飞越近但大小不变"（与 BUG-0003 同源）。
3. 性能优化（去掉 0.2 s 重建）与视觉正确性在这里是**同一个修复**，不是两件事。
4. 删除常量要连注释一起删，否则下一个人会以为还有定时重建。

**如果只能留一句**：逐帧可视量不许用"定时重建"实现。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-03 | 模拟器 | 系内超巡飞近 | —（首次） | 0.2 s 重建 + 固定距离改半径 |

## 9. 未决 / 边界

- 2° 域切换的交叉淡入仍待接（当前只保证角径连续）。
- 每帧写中心体 Transform + 行星 impostor replace 的帧时占比未在真机量。

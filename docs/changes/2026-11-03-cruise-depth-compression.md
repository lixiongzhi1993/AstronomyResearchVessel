# 修改报告：系内超巡径向压缩（消除天体一顿一顿）

- 日期：2026-11-03
- 触发：用户反馈行星系巡航飞近/飞远时天体阶跃；并确认截图红带来源
- 影响面：设计 · 代码（`universe` / `star` / `tablet`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 缺陷修复 | 超巡每 0.2 s + Δd 门闸后 `showSkyBodies` 拆装真球，半角阶跃 | **每帧** `CelestialDepthCompression` → `setRenderPlacement`（距离与半径同变） | 用户反馈；InertialRef ADR-0003；本项目 ADR-0003 / sky-backdrop §3.3 |
| 2 | 说明（非改代码） | — | 截图顶部橙红带 = 程序化天图银盘/尘埃区（不透明背景球），非独立烟雾 | 用户截图 + `GalaxySkyTexture` |

## 2. 展开

### 2.1 巡航顿挫

- **原来的设计**：`CRUISE_SKY_REFRESH_INTERVAL_SECONDS = 0.2`，距离变化 ≥ 2e-4 AU 才 `showSkyBodies` → `showCenterBodySphere` detach/attach，用**新半角**重建 `StarApproach`（壳距固定 ⇒ 只改半径）
- **新的设计**：语义 AU → 理想渲染距 → 近限内恒等 / 以外对数压缩；`R_c = tan(θ)·d_c`；真球只写 Transform；θ 跨 2° 才切 impostor
- **为什么改**：固定距离上改尺寸在 VR 一眼穿帮；5 Hz 重建就是「一顿一顿」
- **影响**：`CelestialDepthCompression.kt`、`StarLayerEntities.setRenderPlacement`、`PortholeSpace.updateCruiseSkyBodies`、`PortholeEditorHost.advanceSystemCruise`；删除 0.2 s / Δd 常量
- **没覆盖的**：2° 域切换交叉淡入（设计已有，本轮只保证角径连续）；程序化天图配色

### 2.2 红带

- 到站程序化档贴图贴在不透明银河带球内壁；顶部饱和橙红 = 银盘高亮度 + 消光偏红，不是单独 VFX

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `sky-backdrop-and-approach.md` | 增 §3.3.1 超巡径向压缩 |
| `docs/changes/README.md` | 本行 |
| 本报告 | — |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测 `CelestialDepthCompressionTest` | 角径保真、近限 C¹、单调连续 | 模拟器已验证（JVM） |
| 编译 `compileDebugKotlin` | 通过 | 模拟器已验证 |
| 模拟器超巡肉眼 | 收尾装包后验 | 未验证 |

## 5. 未决问题

- 真机上每帧写中心体 Transform + 行星 impostor replace 的帧时占比（KB C35 量级）
- 域切换 2° 交叉淡入仍待接

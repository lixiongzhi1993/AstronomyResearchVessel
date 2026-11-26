# BUG-0205：盆地 / 海沟里舷窗地面整片消失（T2 曲壳求交用平均球面）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-26 |
| 最后更新 | 2026-11-26 |
| 状态 | 已修复 · JVM 已验证 · 待模拟器人眼 / 待真机 |
| 复现次数 | 1 |
| 影响模块 | `surface` / `tablet` |
| 回归锁 | `SurfaceShellBasinTest`（2 例） |
| 相关文档 | [修改报告](../changes/2026-11-26-preload-driven-leg-pacing.md)（同轮的地面取证记录见交接） |

## 1. 现象（关键词优先，写用户原话）

> **负责人原话**：「画面渲染看起来不对，没有地面纹理」

| 关键词 | 说明 |
| --- | --- |
| `没有地面纹理` | 用户口径 |
| `T2=激活 画=0` / `足迹=0.000m` / `CPU原因=足迹(0.0m<1m)` | `surface gpu` 读数 |
| `离面=-2330.6m` / `接触面高=-2335.6m` | `surface where` 读数（盆地） |
| `insideBody` / `degenerate` | `SurfaceViewRasterizer.SliceJob` 的跳过判据 |

**可观察的行为**：

- 火星落点（盆地，接触面高 ≈ −2336 m）下降段与落地后，窗面只有旧贴图 / 球面代理色块，没有 T2 地形纹理。
- `surface gpu` 同时显示 `T2=激活` 且 `画=0`：图层在、但一帧都没画。

**不成立的行为**：

- 不是"T2 没激活"，也不是"贴图没生成"：同一摆位把求交球面抬高后整窗命中 100%。
- 不是纯夜间问题（夜面 `太阳·地法线=-0.99` 是另一个叠加因素，见 §9）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`surface gpu status` 读数）+ JVM |
| 前置 | 火星量级天体，落点在平均球面以下（盆地 / 海沟），T2 曲壳带激活 |
| 步骤 | 1. `route start LAND\|火星…` 进入下降段 2. `surface where` / `surface gpu status` |
| 触发概率 | 必现（只要落点低于平均球面） |

## 3. 根因

**一句话**：T2 光栅器用**平均球面**判断"眼是否在天体内部"，而船在盆地里比平均球面还低，
于是被判成"在天体内部"，整幅跳过。

- 根因 A（`surface/SurfaceView.kt` 的 `SurfaceViewRasterizer.SliceJob`）：
  `insideBody = !(eyeDistanceM > painter.radiusM)`。`painter.radiusM` 是平均半径，
  盆地摆位下 `eyeDistanceM = R_mean − 1491 m < R_mean` ⇒ `insideBody = true` ⇒ `degenerate = true`
  ⇒ 0 个采样，`hitPixelCount = 0`、`coverage = 0`。
- 根因 B（连带）：`surface gpu` 的 GPU 判据是"纹素地距 / 足迹"，足迹来自 CPU 覆盖范围；
  覆盖为 0 ⇒ 足迹 0 m ⇒ GPU 分支永不接管。两个现象是同一根因的两级表现。

**为什么以前没发现**：落点此前都在平均球面以上；`surface where` 只报"离地"，
不报"离平均球面"，负高度在读数里看不出来。验收判据只有"T2 激活"，没有"命中像素 > 0"。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | `SurfaceBandGeometry` 增加 `contactHeightM` 与 `paintingRadiusM = radiusAu·AU + contactHeightM` | `tablet/SurfaceBandGeometry.kt` |
| 2 | `TerrainSurfacePainter` / `PlanetSurfaceView.painter` 增加 `sphereRadiusM`（只改求交球面，不动高度场与色板） | `surface/TerrainSurfacePainter.kt`、`surface/PlanetSurfaceView.kt` |
| 3 | 组合根用 `contactHeightAt(gravity, system)` 补这一笔，读数行加 `接触面=` | `tablet/PortholeEditorHost.kt` |
| 4 | 新增 JVM 锁：盆地摆位下地距 = 离地，命中 ≥ 90%；平均球面摆位命中 = 0（锁住缺陷形态） | `test/.../SurfaceShellBasinTest.kt` |

**不变式**：

> `painter.eyeDistanceM − painter.radiusM` 恒等于玩家看到的"离地高度"（米），
> 与平均球面高低无关。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM | `SurfaceShellBasinTest` 2 例通过（误差 < 1e-6 m；命中 512/512） | 模拟器已验证（JVM 层） |
| 模拟器读数 | 修复前 `画=0 足迹=0.000m`；修复后**尚未复测** | 未验证 |
| 真机 | 未做 | 未验证 |

**未验证的部分**：

- 模拟器上"盆地落点窗面真的有地面纹理"的截图取证。
- 夜面同时存在（`太阳·地法线=-0.99`）时的人眼判据：修完几何后仍需 `sun phase 45` 之类对照。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.surface.SurfaceShellBasinTest"
```

人工 / 日志判据：

- `surface where` 的 `离面` 为负时，`surface gpu status` 必须 `画 > 0`、`足迹 ≥ 1m`。
- 窗面截图必须能看出地形色块与明暗变化，而不是均匀色。

## 7. 踩坑教训

1. 求交几何与显示几何必须用同一个半径；"平均球面"只是近似，不是地面。
2. "图层激活"不等于"画出来了"：验收要判命中像素（或覆盖率），不能只判 `T2=激活`。
3. 读数要能看出负高度：只报"离地"时，盆地与平地看起来一样。

**如果只能留一句**：只要船可能低于平均球面，所有"球面求交"都必须用接触面半径，而不是平均半径。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-26 | 模拟器 | 火星盆地落点（接触面高 −2335.6 m） | —（首次） | — |

## 9. 未决 / 边界

- 夜面叠加：同一帧 `太阳·地法线=-0.99`，地面接近全黑；这是光照问题，不是本 bug，改日单独处理。
- 求交球面抬到接触面后，远处山脊的遮挡关系是否仍正确（只验证了平坦盆地摆位）。

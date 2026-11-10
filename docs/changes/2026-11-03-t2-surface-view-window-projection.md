# 修改报告：T2 曲壳带改为"窗面贴图"（现行实现 + 与环带网格的取舍）

- 日期：2026-11-03
- 触发：补上一轮欠账（`handoff-2026-11-03.md` §10.3 #3）；实现与验证发生在同日 13:17–14:10
- 影响面：设计（`landing-and-terrain.md` §10.2）· 代码（`surface` / `star` / `universe`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计变更 | T2（θ 12°–85° 近域）按 §4.2 用**环带网格 + 锚点重定** | 先落地**窗面贴图**：单位四边形贴在窗平面，CPU 逐像素光栅化球面 | 环带网格要动锚点重定、背景壳放大（V3 未验）；窗面贴图能直接接进现有窗平面 |
| 2 | 新增能力 | 窗内只有 impostor / 球面代理 | `SurfaceView` + 三种 painter（岩质 / 气巨 / 光球），按天体类型分派 | 阶段 L 的类型矩阵（计划 §3.2） |
| 3 | 性能约束 | 朴素实现每帧 2–5 MB 分配 | 热循环复用 `MutableVec3` / `MutableLinearRgb`，约 30 KB/帧 | 一体机 GC 抖动；预算 65,536 B/帧 |
| 4 | 坐标系修正 | 眼睛 / 窗面在 Stage，`centerDirectionUnit` 在天球 | 三者**整体换算到天球坐标**再光栅化 | 混用不报错，只会"整窗糊满同一块地表"（`BUG-0001` 同族） |
| 5 | 明确不做 | — | 黑洞**不接管** T2 窗面（吸积盘不是球面） | 光球画法会得到"发黑光的球"（设计 §11 #13） |

## 2. 每条变更的展开

### 2.1 窗面贴图替代环带网格（本阶段）

- **原来的设计**：[`landing-and-terrain.md`](../design/landing-and-terrain.md) §10 S4 与
  [`landing-next-implementation-plan.md`](../design/landing-next-implementation-plan.md) §4.2
  要求"环网格 + 锚点重定 + 背景壳放大"，验收是"5 m 悬停时地面铺满、切边在地平线附近消失"。
- **新的设计（现行）**：
  - `surface/SurfaceView.kt` 在**窗平面**上光栅化，输出低分辨率贴图（实测 128×62 量级）；
  - `surface/adapter/SurfaceViewAdapter.kt` 建一次单位四边形，之后只换贴图，不重建网格；
  - 三种 painter：`TerrainSurfacePainter`（岩质，`TerrainHeightField` 求高）、
    `GasGiantSurfacePainter`（纬度条带）、`star/PhotosphereSurfacePainter`（光球）；
  - 眼睛、窗面、`centerDirectionUnit` 全部在天球坐标（`SkyFrameGeometry.skyFrameViewport`）；
  - 判据日志：`SURFACE-VIEW: 曲壳带窗面 WxH 覆盖=…% 纹素地距=…m`。
- **为什么改**：环带网格依赖背景壳放大与远平面结论（V3 至今未验证），
  而窗面贴图在现有窗平面内即可落地，且"只有窗内看得见地表"与产品形态一致。
  先用它把"贴地时看得到地表在放大"这条观感跑通，再决定要不要付锚点重定的代价。
- **影响**：新增 `surface/SurfaceView.kt`、三个 painter、`SurfaceViewAdapter`；
  `PortholeSpace.showSurfaceView` 接线；`math/MutableVec3.kt`、`math/MutableLinearRgb.kt`；
  `SeededNoise` / `TerrainHeightField` / `SurfaceColorizer` 增加标量重载。
  设计 §10 S4 行与 §10.2 改写。
- **没覆盖的**：环带网格、锚点重定、背景壳放大、T3 流式地形；
  **窗内人眼观感未判读**（14:05 的截图流程被 `BUG-0001` 打断，`artifacts/t2/*.png`
  是 CPU 离线预览，不是模拟器空间层）。

### 2.2 零分配优化

- **原来的设计**：无（朴素实现每像素新建 `Vec3` / 颜色对象）。
- **新的设计**：热循环复用 `MutableVec3` / `MutableLinearRgb`；噪声与高度函数加标量重载，
  与向量版本**逐位一致**（`SeededNoiseScalarTest` / `TerrainScalarOverloadTest` 锁住）。
- **为什么改**：实测 2,084,483 B/帧（气巨）~ 4,957,974 B/帧（岩质），
  在 72 Hz 下是每秒数百 MB 的垃圾。
- **影响**：`SeededNoise.kt`、`TerrainHeightField.kt`、`SurfaceColorizer.kt`、`SurfaceView.kt`。
- **没覆盖的**：真机 GC 表现（模拟器字节计量不能代替真机帧时间）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`design/landing-and-terrain.md`](../design/landing-and-terrain.md) | 新增 §10.2「T2 现行实现：窗面贴图」；§10 S4 行标注"环网格未实施、取舍未拍板" |
| [`design/landing-next-implementation-plan.md`](../design/landing-next-implementation-plan.md) | §4 顶部"现状对照"：已实现的是窗面贴图，环带网格未实施 |
| [`changes/README.md`](README.md) | 新增本行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 零分配字节计量 | 气巨 30,443 B / 岩质 30,425 B / 光球 30,425 B（预算 65,536 B） | `模拟器已验证`（JVM 字节计量） |
| 优化前后视觉等价 | 导出 PNG **SHA256 逐张相同** | `模拟器已验证` |
| 标量 / 向量重载一致 | 两条测试逐位比对 | `模拟器已验证`（JVM） |
| 模拟器 T2 真的接管窗面 | `SURFACE-VIEW: 曲壳带窗面 128x62 覆盖=100.0% 纹素地距=7015.3m`，转向后覆盖 96.9% → 80.9% → 40.9% | `模拟器已验证` |
| 窗内人眼观感 | 空间层截图命中率低（KB C20），当时的判读未完成 | **未验证** |
| 真机 | 未跑 | **未验证** |

## 5. 未决问题

- **窗面贴图 vs 环带网格**：前者地平线在窗框截断、视野扩大后不会"地面铺满"；
  后者要付锚点重定 + 背景壳放大 + V3 的代价。**未拍板**，等真机视野与观感反馈。
- **贴图分辨率**：128×62 是模拟器实测值，真机上是否够清晰未验。
- **T2 与 T3 的衔接**：窗面贴图没有"块"的概念，T3 流式地形接进来时要重新设计边界。

# 修改报告：删除 CPU 窗面光栅，近域地表只画真几何

- 日期：2026-12-10
- 触发：用户反馈（窗面贴图效果差、帧率低）与明确要求「全面去掉 CPU 光栅，研究完整的天体无缝登陆」
- 影响面：设计（渲染分带 / 接管判据）· 代码（`tablet` / `porthole` / `surface`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计变更 | 近域（半角 > 代理上限）用 **T2 曲壳带**：逐纹素 CPU 射线求交 → 位图 → 贴到窗外 1 m 的四边形 | 近域只画 **T3 真几何地形**；球外档仍是球面代理 | 用户 2026-12-10；`t3-takeover-altitude-research.md` §8–§9 |
| 2 | 设计变更 | 进带阈值取「代理上限」与「四边形铺满整窗所需半角」的较小值 | 只剩代理上限一条（四边形已退场） | 同上 |
| 3 | 代码 | `PortholeSpace.showSurfaceView` / `surfaceQuadCoverageDeg` / 窗面实体与贴图槽辅助函数 | 删除（入口不存在 ⇒ 无法被重新接回） | 同上 |
| 4 | 代码 | 组合根每帧构造 painter + shader 请求并调 `showSurfaceView` | 组合根只保留读数用的 painter，进带仅作「允许 T3 接管」的标记 | 同上 |
| 5 | 诊断 | `T2_TAKEOVER` 门 / `T2 窗面` 2 Hz 行 | `SURFACE_BAND` 门 / `近域带 开|关` 行 | 名词与实现一致 |

## 2. 展开

### 2.1 为什么删掉 CPU 光栅

- **观感**：128×127 的图要覆盖 14° 的球冠，角度上已欠采样 2 倍；而且是贴在窗上的平面，
  没有曲率、没有视差。用户原话：「场景完全贴在舷窗上，似乎仅有一层 2 维图层，没有天体世界的距离感」。
- **帧率**：真机实测 **≈78 µs/纹素**，一扇 64 px 窗面 ≈135 ms，三扇窗一轮 ≈0.9 s，
  队列永远补不完 ⇒ `t2Raster` 每帧必付。删掉它同时是观感修复与帧率修复。
- **依据链**：`docs/design/t3-takeover-altitude-research.md` §8.1 的探针表证明同一份 64 叶计划
  从 1 m 到 985 km 都能覆盖到地平线，且**离得越远越省**（33–63 叶），与贴图路径的成本曲线相反。

### 2.2 删掉之后靠什么顶住画面

| 阶段 | 画面来源 |
| --- | --- |
| 球外档（半角 < 代理上限） | `SphereProxy` + 一次性生成的 impostor 贴图 |
| 近域带、T3 尚未就绪 | 同上（`setTerrainOwnedBody(null)` ⇒ 代理不被压制） |
| 近域带、T3 内容就绪 | `TerrainSurfaceRig` 的 64 / 36 槽位真几何 + `TerrainRenderCompression` |

装配期**不再回退到 CPU 光栅**；占位块（`TerrainSlotPlaceholder`）与球面代理负责顶住。

### 2.3 外部调研（完整天体无缝登陆）

- 官方示例里没有行星示例；最接近的成品 Skerry（PICO Spatial SDK 6.3.4）用
  **动态 `RawMesh` + 顶点色 + 4 个 draw call** 画地形 —— 与 T3 同一条路。
- 四份开源实现（KSP PQS / cuberact Godot MIT / threejs-planet-terrain / Shmaug）的共同骨架：
  立方球四叉树 + 每帧预算 + 滞回 + 裙边 + 分块池 + 以眼为原点的渲染空间。
- 平台没有相机 near/far、没有裸片元通道、深度 40 km 以上不可靠 ⇒
  用 `TerrainRenderCompression` 做「以眼为中心的等比压缩」，等价于浮动原点且**保角**。
- 完整对照表见 `docs/design/t3-takeover-altitude-research.md` §9。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/t3-takeover-altitude-research.md` | 新增 §9：官方资料 / 官方示例 / 开源项目对照、决定 D1–D5、落地顺序 S1–S5 |
| `docs/changes/README.md` | 本报告一行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `.\gradlew.bat :app:compileDebugKotlin` | 通过 | 构建已验证 |
| `.\gradlew.bat :app:testDebugUnitTest` | 通过（6 700+ 用例） | JVM 已验证 |
| 真机 15 / 200 km 帧时与「窗外有没有地表」 | **未做**（需真机班次） | 未验证 |

## 5. 没覆盖的 / 未决

- **死代码未删净**：`SurfaceViewRasterizer` / `SurfaceRasterWorker` / `SurfaceWindowRaster` /
  `SurfaceWindowMaterialSlot` / `PlanetSurfaceShaderSurface` 及其单测仍在仓库里。
  入口已不存在（`showSurfaceView` 删除），但文件级删除是 S2–S4 的机械收尾。
- **气巨 / 冰巨 / 恒星 / 黑洞**仍由 `LandingPermission` 挡在近域之外，只走球面代理；
  删光栅**没有**放开它们的近域画面（否则等于把未验收画面放出来）。
- **着色器图路径**（`PlanetSurfaceShaderSurface`）不再有调用者；是否保留为「以后逐像素地貌」的
  资产入口，等专门分支决定。

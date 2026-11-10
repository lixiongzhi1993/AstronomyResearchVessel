# 修改报告：降落准备 · 全体可降落 · P0+S2

- 日期：2026-11-03
- 触发：用户反馈（靠近已见球内；要求逼停碰撞刷回 + 近距退超巡；拍板 C 全体可降落 + P0+S2；补充全体类型允许降落、类型视觉后做）
- 影响面：需求 · 设计 · 代码（`surface` / `universe` / `tablet` / `navigation`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求拍板 | 未明确哪些天体可降落 | **所有天体类型都允许降落**；类型只影响后续登陆视觉 | 用户 2026-11-03 |
| 2 | 需求范围 | 近域未做逼停 | **P0**：眼外钳制 + 表面刷回 + 亚光速×100s 强制退超巡 | 用户拍板 P0 |
| 3 | 设计/实现 | S2 仅域层，未接线 | **S2**：行星 θ≥12° 挂 `SphereProxy`；主星仍星体三层 | 用户拍板 S2；不做完整 T3 |
| 4 | 设计 | 无注视 LOD 约定 | **ADR-0012**：头朝向代理粗版，不接 GPU FFR，本轮不接线 | 用户「可粗版」 |

## 2. 每条变更的展开

### 2.1 全体天体可降落

- **原来的设计**：`landing-and-terrain.md` 以行星地表为主叙事；未写「恒星/气巨是否可落」
- **新的设计**：门控一律允许；近域碰撞本轮用语义平均球壳；各类型登陆视觉后续单独规划
- **为什么改**：用户明确补充
- **影响**：`SurfaceProximity` 注释；设计拍板 #8；逼停对主星+全部行星生效（`PortholeEditorHost.advanceSystemCruise`）
- **没覆盖的**：类型化登陆 VFX、恒星「光球表面」叙事、气巨大气层手感

### 2.2 P0 眼外钳制与表面逼停

- **原来的设计**：径向压缩可让 `tanθ·d ≥ d`，眼睛进球内；无表面刷回 / 强制退超巡
- **新的设计**：`CelestialDepthCompression.clampOutsideEye`（净空 0.35 m）；`SurfaceProximity` 刷回 `R+clearance`；高度 ≤ 0.01c×100s 强制 `SUBLIGHT`
- **为什么改**：用户「靠近已见内部」+「逼停碰撞刷回」+「近距退超巡」
- **影响**：`CelestialDepthCompression.kt`、`SurfaceProximity.kt`(+Test)、`PortholeEditorHost`
- **没覆盖的**：T3 解析高度碰撞；穿模后的抖动配方

### 2.3 S2 行星球面代理接线

- **原来的设计**：`SphereProxy` 域层就绪，组合根未挂
- **新的设计**：`PortholeSpace.updateCruiseSkyBodies(system, cruise)` 在 θ≥12° 时按 name+细分缓存网格，每帧只改 Transform；低于阈值仍 impostor
- **为什么改**：用户要 S2；放大观感依赖真球而非贴片
- **影响**：`PortholeSpace.kt`（`planetProxyMeshes` / `SkyRig.planetProxies`）
- **没覆盖的**：真机人眼；按注视锥过滤（ADR-0012）；T2/T3

### 2.4 注视点 LOD 粗版 ADR

- **原来的设计**：无
- **新的设计**：头朝向锥代理；本轮不接线
- **为什么改**：用户要粗版、明确不做完整眼动 FFR
- **影响**：仅 `docs/architecture/ADR-0012-gaze-proxy-lod.md`
- **没覆盖的**：运行时过滤逻辑

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/landing-and-terrain.md` | §10 S2 状态；§11 拍板 #8/#9 |
| `docs/architecture/ADR-0012-gaze-proxy-lod.md` | 新建 |
| `docs/changes/README.md` | 本报告索引行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 单测（压缩 / 逼停 / SphereProxy） | `SurfaceProximityTest` / `CelestialDepthCompressionTest` / `SphereProxyTest` 通过 | 模拟器已验证（JVM） |
| 模拟器飞近行星见球 / 强制退超巡 | 未跑 | 未验证 |
| 真机眼外钳制与代理观感 | 未跑 | 未验证 |

## 5. 未决问题

- 到站第一眼角径三选一（仍属 `throttle-tiers-and-warp.md` §7.4）
- 恒星 / 气巨登陆视觉规格（用户明确后做）
- ADR-0012 锥半角真机初值

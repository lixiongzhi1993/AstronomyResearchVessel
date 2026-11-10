# 修改报告：注视锥 LOD 接线（阶段 G）· 分类型降落视觉档（阶段 L0）

- 日期：2026-11-03
- 触发：实施 [`landing-next-implementation-plan.md`](../design/landing-next-implementation-plan.md) §2（阶段 G）与 §3（阶段 L0）
- 影响面：需求（气巨"可降落"的语义）· 设计（`landing-and-terrain.md` §10.1/§10.3/§11、`ADR-0012`）· 代码（`surface` / `universe`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 功能接线 | 行星 θ≥12° 一律建 T1 代理，与"玩家在看哪"无关 | **按窗**判定注视锥，锥外的窗不建 / 隐藏代理 | ADR-0012；Patney 2016 的"外周降质须时间回滞" |
| 2 | 设计修正 | ADR 写"锥轴 = 头朝向（Stage 前向）" | 锥轴 = **每扇窗朝外的法线**，逐窗成员资格 | 船头 `A·f` 与乘过 `R = P·A⁻¹` 的天体方向跨坐标系比较会把偏航角放大一倍 |
| 3 | 需求澄清 | 气巨"可降落"，但没写停在哪 | 最低带 = **云顶**（参考壳 × 1.02），顶点位移禁用；冰巨并入同一档 | 计划 §3.5；用户 2026-11-03 已拍板"全体可降落" |
| 4 | 设计新增 | 岩质 / 气巨以外的类型没有近域视觉契约 | `LandingVisualProfile` 四类（岩质 / 云顶 / 光球 / 吸积盘阴影） | 类型差异只影响视觉，不进"能不能落"门控 |
| 5 | 缺陷预防 | 行星半径在四条链路各写一份 `radiusEarth / EARTH_RADII_PER_AU` | 统一走 `PlanetLanding`（类别 / 尺度 / 视觉档 / AU 半径） | `BUG-0006`（早退分支挡死一整类天体）的同类形态 |
| 6 | 视觉一致 | 气巨 T1 代理沿用岩质海陆顶点色 | 气巨 / 冰巨 T1 代理改用**纬度条带壳**，亮度与基色复用 T2 的 `bandBrightness` / `baseColor` | 两处各写一套条带必然漂移 |

## 2. 每条变更的展开

### 2.1 注视锥 LOD 接线（阶段 G）

- **原来的设计**：ADR-0012 只有约定、没有接线；`updatePlanetSphereProxies`
  对所有 θ≥12° 的行星都建 / 显示代理，多颗行星同时在窗外时顶点预算全花。
- **新的设计**：
  - `surface/GazeConeLod.kt`（纯函数，不 import SDK）：
    `angleRadOf`（退化向量 → `+∞`，安全降级）、`isInsideCone`、
    `GazeConeMembership`（进入 `≤ 半角 − 2°` 立刻生效、退出 `≥ 半角 + 2°`、
    最短停留 0.4 s）。
  - 组合根：`PortholeSpace.updatePlanetSphereProxies` 先按**每扇窗**算成员资格，
    `rigsSeeing` 为空的行星直接跳过建代理；已建的代理在本帧不属于
    `gazeInside` 的窗里被隐藏。成员表 key = `行星 label@窗序号`，
    离开 T1 / 离开本层的 key 每帧清理。
  - 锥轴取 `-viewport.normalAxis`（窗朝外的法线）。`FlightState.headingDirection()`
    返回 `A · forward`（虚拟天球朝向），而天体方向已经乘过 `R = P · A⁻¹`；
    两者跨坐标系相比，偏航 40° 会得到 80°（相当于把转向放大一倍），舷窗本身倾斜时
    更不对应任何一扇窗。
  - 拿不到窗位姿时返回 `true`（全升格）：锥只用来省顶点，不许把天体藏掉。
- **为什么改**：ADR-0012 的决策是"只给正在看的那颗升格"；窗是固定的观测面，
  "透过哪扇窗看"才是本项目的注视语义。
- **影响**：`PortholeSpace`（过滤 + 隐藏 + 日志）、新增 `GazeConeLod.kt`、
  ADR-0012 §3.1、设计 §10.3。**既有行为变化**：行星代理在锥外的窗里现在会被隐藏，
  `行星球面代理 激活=N` 的 N 是按"窗 × 行星"计数的。
- **没覆盖的**：真正的头姿 / 眼动输入；按锥角调细分（现在只决定"建不建"）；
  真机上的 30° / ±2° / 0.4 s 阈值。

### 2.2 分类型降落视觉档（阶段 L0）

- **原来的设计**：只有 `PlanetSurfaceKind`（岩质 / 气巨）与 `BodyScale`；
  气巨的"最低带"就是固体半径，T1 代理用岩质的海陆顶点色。
- **新的设计**：
  - `surface/LandingVisualProfile.kt`：`LandingSurfaceKind` 四类 +
    `LandingVisualProfiles`（`rocky` / `cloudDeck` / `photosphere` / `accretionShadow` /
    `forPlanet`）。`cloudDeck` 的 `surfaceRadiusM = 参考壳 × 1.02`，
    `displacementEnabled = false`。
  - `universe/PlanetLanding.kt`：生成侧 `Planet` → 表面类别的**唯一映射**
    （`ICE_GIANT` 与 `GAS_GIANT` 同为 `GAS_GIANT`）、`bodyScaleOf`、`profileOf`、
    `surfaceRadiusAuOf`。
  - 组合根：T1 代理按 `displacementEnabled` 选 `SphereProxy.build` 或
    `SphereProxy.buildBandedShell`；T2 着色器半径用 `profile.surfaceRadiusM`；
    逼停 / 刷回 / 升档锁 / T2 地平线全部取 `surfaceRadiusAuOf` 的同一个数。
  - `SphereProxy.buildBandedShell` / `bandedShellColorAt`：直接对单位 icosphere
    按纬度上色，不建高度场；亮度与基色调用 `GasGiantSurfacePainter` 的
    companion 函数，保证 T1 与 T2 是同一条条带。
- **为什么改**：气巨没有固体地表；若沿用岩质路径，近域会长出"大陆 + 海岸线"，
  且 T1 与 T2 的条带会各画一套。恒星 / 中子星 / 黑洞的视觉档先落契约，
  外观仍由 `CenterBodySurface` 负责。
- **影响**：`PortholeSpace`、`PortholeEditorHost`、`SphereProxy`、
  `GasGiantSurfacePainter`（抽出 `internal` companion 函数）、新增
  `LandingVisualProfile.kt` / `PlanetLanding.kt`；设计 §10.1、§11 #10–#13。
- **没覆盖的**：恒星"观光带"高度常量、大气辉光外壳（加法壳 + 预烘渐变）、
  冰巨独立色板、气巨云顶的完整碰撞语义（现在只有最低带半径）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`design/landing-and-terrain.md`](../design/landing-and-terrain.md) | §10 表格 S2/S4 状态；新增 §10.1（视觉档）、§10.2（T2 窗面贴图现行实现）、§10.3（注视锥）；§11 新增拍板 #10–#13；§13 新增 V8/V9 未验证项 |
| [`architecture/ADR-0012-gaze-proxy-lod.md`](../architecture/ADR-0012-gaze-proxy-lod.md) | 状态改为已接线；新增 §3.1 接线后事实（锥轴、逐窗、回滞、停留、降级、清理、判据） |
| [`design/landing-next-implementation-plan.md`](../design/landing-next-implementation-plan.md) | §0 对照表：注视锥 LOD、分类型登陆视觉的状态改为已实施，并指向设计 §10.1/§10.3 |
| [`changes/README.md`](README.md) | 新增本行 |
| [`handover/handoff-2026-11-03.md`](../handover/handoff-2026-11-03.md) | 追加本轮段落（实施内容、验证、剩余项、索引校验） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `GazeConeLodTest` | 正前 / 边缘 / 背后 / 退化向量 / 即时进入 / 回滞稳定 / 最短停留 / 重置后再进 | `模拟器已验证`（JVM） |
| `GazeConeFrameTest` | 窗法线夹角随偏航从 0° 长到 40° 并出 30° 锥；两扇窗对同一天体一内一外；船头当轴会算出 80° | `模拟器已验证`（JVM） |
| `LandingVisualProfileTest` | 四类档的半径 / 位移；云顶 = 参考壳 × 1.02；`forPlanet` 分派 | `模拟器已验证`（JVM） |
| `SphereProxyBandShellTest` | 条带壳左右镜像同色（纯纬度相关）、极区与赤道不同、单位球几何、Lambert 生效 | `模拟器已验证`（JVM） |
| 全量单测 | **101 套件 / 972 用例 / 0 失败**（2026-11-03） | `模拟器已验证`（JVM） |
| 模拟器：注视锥真的会翻转 | 摆位行星 80° + 自动驾驶左转：`SURFACE-VIEW` 覆盖 96.9% → 80.9% → 40.9%；`GAZE-CONE: 锥内=1` → `锥内=0 []`，随后 `行星球面代理 全部隐藏` | `模拟器已验证` |
| 窗内人眼观感 | 条带壳 / 云顶是否"像气巨"、锥降级时是否闪烁 | **未验证**（空间层截图命中率低，KB C20） |
| 真机 | 全部 | **未验证** |

## 5. 未决问题

- **T2 窗面贴图 vs 环带网格**：现行实现是窗面贴图（设计 §10.2），
  地平线在窗框处截断；是否要为"地面铺满"补环带网格仍未拍板。
- **气巨云顶 1.02**：初值，真机观感确认后才定；它与 T2 云顶着色器的偏移量必须同时调。
- **注视锥阈值**：30° / ±2° / 0.4 s 只在 JVM 与模拟器变化沿上验过，真机扫视时是否跳变未知。
- **恒星观光带**：`LandingVisualProfiles.photosphere` 只有契约，没有"进入光球观光带"的
  高度常量与提示。

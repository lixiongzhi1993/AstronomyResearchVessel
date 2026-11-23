# 修改报告：天球系 ↔ 天体固定系 统一到 `SkyToBodyFrame`

- 日期：2026-11-20
- 触发：修 [BUG-0149](../bugs/BUG-0149-t0-earth-disc-hemisphere-fixed.md) 时自查发现（根因 C）
- 影响面：需求 · 设计 · 代码（`math` / `universe` / `surface` / `tablet`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计（口径） | 「方向向量」不区分坐标系：`SkyBody.direction`、`EarthSkin` 采样方向、`PhaseBasis` 的轴都叫"单位向量" | 明确两层坐标：**天球系 / Stage 系**（`SkyBody.direction`、顶点位置）与 **天体固定系**（皮肤、经纬度、DEM、`PhaseBasis`）；两者之间只能经 `SkyToBodyFrame` 换算 | BUG-0149 根因 C：到站船头 `(0,0,-1)` 时两系差 `(x,y,z)→(−x,y,−z)`，实测把撒哈拉画成 170°W |
| 2 | 设计（单向入口） | `SystemSkyFromCruise.localDirectionOf / localBasisOf` 各自实现一套映射 | 两者都委托 `SkyToBodyFrame`，映射只有一份实现（含极点退化与零向量兜底） | 同一映射两处实现必然漂移 |
| 3 | 行为 | T0 圆面 / T1 球面代理直接拿天球系方向采 `EarthSkin` | 先换到天体固定系再采样；圆的"上"与球代理的"上"共用 `phaseBasisOf` 的基 | 同上 |
| 4 | 行为 | `sun phase` 的目标高度角只在"旧默认落点"口径下成立（见 [BUG-0150](../bugs/BUG-0150-sun-phase-zenith-hardcoded.md)） | 覆写用的天顶在天体固定系里算，再由 `toSky` 换回天球系交给 `SurfaceSunPhase` | 换系之后两侧必须同源 |
| 5 | 行为 | T2/T3 的太阳方向直接用 Stage 系向量（BUG-0138 §9 的遗留口径） | `surfaceSunDirectionOf` 把 Stage 系太阳换成天体固定系 | 与地形高度 / 反照率的采样系一致 |

## 2. 每条变更的展开

### 2.1 为什么要有一个具名类型，而不是"约定俗成地换一下"

原来的写法是「在调用点自己乘三个轴」：`SystemSkyFromCruise.localToStage` 一份、
`BodyImpostorMesh` 用 `tangentBasis`、`SphereProxy` 用 `phaseBasis`。三处都"看起来对"，
因为输入输出都是 `Vec3` / `DoubleVec3`，**类型上无法区分**。

实测代价（BUG-0149）：`land 20000000 2 23 10` 的 `圆面图集 … 地球中心=(-0.16, 0.39, -0.91)`，
反解是 23°N / 170°W —— 正是撒哈拉的对跖点；而 `surface where` 一直诚实地读 23°N / 10°E。
两个数都不报错，画面"还是一颗蓝绿球"。

所以现在的约束是：**跨系只允许经 `SkyToBodyFrame`**，且它放在 `math`（不依赖平台 SDK），
领域层与表现层都只能调它。

### 2.2 新设计（可执行细节）

- 基：`forward = 天体在 Stage 的方向`（退化用 `(0,0,-1)`），`right = cross(北极, forward)`
  （与极点重合时退到 `cross(+X, forward)`），`up = cross(forward, right)`；右手正交。
- `toBody(sky)`：把天球方向投到 `(right, up, forward)`；`toSky(body)` 反之。
- `basisToBody(skyBasis: PhaseBasis)`：三个轴**分别**换系再归一化 —— 只换 `outward`
  会漏掉"方向没变、滚转变了"这一档。
- 皮肤采样：**方向 / 太阳 / 视线三者一起换**（同一旋转，点积逐位不变）。
- 圆面重烘：`PhaseBasis` 整份进 `EarthDiscRefresher`（`east / north` 决定贴图朝向），
  阈值判据仍只看 `outward` 夹角（10°）。

### 2.3 影响

| 位置 | 改动 |
| --- | --- |
| `math/SkyToBodyFrame.kt` | 新增（唯一真相） |
| `math/PhaseBasis.kt` | 从 `surface/SphereProxy.kt` 上移（T0 与 T1 共用一个基实现） |
| `navigation/SystemSkyFromCruise.kt` | `localDirectionOf / localBasisOf` 委托 |
| `universe/PortholeSpace.kt` | 圆面重烘请求换系；球面代理传 `skinFrame`；缓存键带船头方向 |
| `universe/EarthDiscRefresher.kt` | 状态从 `DoubleVec3` 改为 `PhaseBasis` |
| `surface/SphereProxy.kt` | `build / vertexColorAt` 新增 `skinFrame` |
| `tablet/PortholeEditorHost.kt` | 太阳相位覆写 `toSky`、`surfaceSunDirectionOf` `toBody` |

### 2.4 没覆盖的

- T2 CPU 光栅与 T3 块网格**本来就在天体固定系**里工作（地形根变换承担了换系），
  本轮没有改动它们；只是把太阳方向那一项对齐到同一系。
- 真实地球之外的其它天体没有皮肤，本轮不涉及（但它们**共用** `SkyToBodyFrame`，
  加第二份皮肤时不需要再写一次映射）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [BUG-0149](../bugs/BUG-0149-t0-earth-disc-hemisphere-fixed.md) | 补齐根因 C、修复、不变式、三条落点的实测 |
| [design/landing-and-terrain.md](../design/landing-and-terrain.md) §5.2.1 | 追加一句"皮肤 / 反照率的采样系"。见 §5 |
| [ADR-0023](../architecture/ADR-0023-planet-skin-single-source.md) | 追加 §8（坐标口径）—— 见 §5 |
| `docs/bugs/README.md` | 索引行改为「已修复」 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `SkyToBodyFrameTest`（6 例） | `(0,0,-1)` 映射 / round-trip / 全船头右手正交基 / `basisToBody` 三轴 | JVM 已验证 |
| `SphereProxyEarthSkinTest`（4 例） | 映射后与直接喂天体固定系**逐位相等**；不映射则采到对跖点 | JVM 已验证 |
| 模拟器 `land 20000000 2 <三个落点>` | 烘图中心逐点等于落点方向 | `模拟器已验证` |
| 模拟器 `landing start`（撒哈拉 5 m） | `锚向=(0.160, 0.391, 0.907)`、`太阳·地法线=1.00` | `模拟器已验证` |
| 真机 | 未跑 | `未验证` |

## 5. 未决问题

- **T2 窗面跨度口径**：`relief` 切途径重摆瞬间，`曲壳带窗面 … 窗跨=9141335.0m`
  与常规状态的 `69782.7m` 相差两个数量级（同高度 300 km）。这可能是"换途径重摆"留下了
  一帧（或一段时间）过期几何，也可能是跨度按"到球心距离"而非"到地表距离"算。
  **本轮只记录，没有定位**；下一次动 T2 时先量这一点。
- 真机档位全部未验。

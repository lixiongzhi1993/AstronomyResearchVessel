# 修改报告：航线 `LAND` 的经纬度真正参与接近与降落（落点对准段）

- 日期：2026-11-25
- 触发：自查（BUG-0191 根因确认后修实现）+ 负责人「在非洲任意某个坐标点登录」的要求
- 影响面：设计（地表接近段新增"落点对准"）· 代码（`autopilot/`、`tablet/PortholeEditorHost.kt`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 缺陷修复（设计随之补一段） | `requestWaypointApproach` 只读 `ShipWaypoint.bodyLabel`，丢掉了 `latitudeDegrees` / `longitudeDegrees`；`requestLanding` 在船当时正下方开始下降 | 经纬度在导航阶段就记成天体固定系的**目标方向**，接近段先沿大圆弧横移对准（残差 ≤ 100 m）再下降 | [BUG-0191](../bugs/BUG-0191-route-land-coordinates-ignored.md)：`LAND\|地球\|0\|25` 会在 111° 以外的经度落地 |
| 2 | 设计补充 | 地表接近四段：`APPROACH`（降到 200 m）→ `LEVEL` → `SCAN` → `DESCENT` | `APPROACH` / 低空入口的 `LEVEL` 在有落点请求时**先保持高度横移**；对准后才继续原来的四段 | 下降段沿径向摆位，一旦开始下降落点就被钉住；不先对准就没有任何机制能把船移到请求的经纬度 |
| 3 | 新增纯几何 | 无 | `autopilot/GroundTrackAlign.kt`：大圆分离角 / 弧长 / 绕 `normalize(from × to)` 的罗德里格斯步进（末端被剩余角夹住） | 线性插值方向向量在大角度下角速度不均；球面旋转是精确解，且能写 JVM 测试 |
| 4 | 新增读数（可关闭） | 无 | `LANDING-ALIGN: 落点对准`（1 Hz：当前 / 目标经纬度、剩余 km、横速、离地）与 `落点到达`（实际 vs 请求 + 残差）；`NAV-ALIGN: 到达交接`（到达时船正下方 vs 请求 + 待对准 km）；全部走既有 `FlightTrace` 通道开关 | 负责人要求"全程可查 log、可开关、探针可查可删"；本轮把 P18 登记进 `docs/design/flight-trace.md` |

## 2. 每条变更的展开

### 2.1 落点从"被丢弃"变成"目标方向"

- **原来的设计**：`RouteTarget` / `RoutePlan` 有经纬度，`RouteDirector` 也把 `ShipWaypoint(bodyLabel, lat, lon)` 交给 `ShipOperations.requestWaypointApproach`；但宿主只按 `bodyLabel` 找天体、锁定、转向，**没有保存经纬度**。`requestLanding` 用的是"船当时正下方的接触面"，于是 `LAND|地球|0|25` 实际落在船到达接近壳时的那个点（与 25°E 可差上百经度）。
- **新的设计**：
  - `requestWaypointApproach` 成功受理时写 `waypointTargetLatitudeDeg` / `waypointTargetLongitudeDeg`，并用 `EarthSkin.directionOfLatitudeLongitudeDeg(lat, lon)` 算出 `waypointTargetDirectionLocal`（天体固定系单位向量；本地系 = 天体固定系，见 `levelShipTowardLocalHorizon` 的单位约定）。
  - 取消导航、落点到达、起飞到位、调试摆位（`resetLandingForDebugTeleport`）都清掉它 —— 落点方向**不得跨天体存活**。
- **为什么改**：BUG-0191；负责人明确要求"在非洲任意某个坐标点登录"。
- **影响**：`PortholeEditorHost` 新增 4 个字段与 1 个 1 Hz 日志间隔常量；导航阶段日志多一行 `落点已记录=`；`ShipWaypoint` 不需要改（本来就有这两个字段）。
- **没覆盖的**：跨行星系航点（A7）仍不解经纬度；极点附近经度天然无意义（`SurfaceGeo.hasDefinedLongitude` 已有判据，本轮没有在日志里特别标注）。

### 2.2 接近段新增"落点对准"

- **原来的设计**：`docs/design/autopilot.md` §3 只有四段（`APPROACH` → `LEVEL` → `SCAN` → `DESCENT`）与起飞；`SurfaceTelemetry` 只有离地 / 倾角 / 脚下 READY。
- **新的设计**：
  - `SurfaceTelemetry` 追加 `lateralErrorM: Double = Double.NaN`（船正下方到请求落点的大圆距离；`NaN` = 没有落点请求，行为与改动前**逐帧一致**）。
  - `SurfacePhase.APPROACH`：`lateralErrorM > 100 m` 时**保持当前高度**，`lateralSpeedM = ReactionSpeedLaw.speedM(lateralErrorM)`；≤ 100 m 才按原剖面降到 200 m。
  - `SurfacePhase.LEVEL`（低空入口：进入时本来就不高于 200 m）：同一条判据，保持 `holdAltitudeM` 横移，同时仍 `levelAttitude = true`。
  - 宿主 `advanceSurfaceApproach`：有目标方向时用 `GroundTrackAlign.stepToward` 走一步（角步长 = 横移米数 / `半径+高度`，末端夹住）；没有目标方向时退回原来的 `SurfaceGeometry.driftEast`（扫描段东漂）。
  - 残差判据 100 m 的理由写在 `SurfaceApproach.ALIGN_TOLERANCE_M` 注释里：行星尺度上没有叙事意义（地球 100 m ≈ 0.0009°），而扫描段本来还会横漂 ≤ 1.2 km；下限不能取 0（`ReactionSpeedLaw` 速度下限 1 m/s，最后几十米会拖很久）。
- **为什么改**：`DESCENT` 沿径向摆位 —— 一旦开始下降，落点就钉在那一刻正下方；必须先横移。
- **影响**：`SurfaceApproach`（+ 3 个 JVM 用例族）与宿主一帧的推进顺序；`docs/design/autopilot.md` §3 / §4 同步。
- **没覆盖的**：对准过程没有加速度剖面（与径向升降共用"即时按限速律走一步"的既有口径）；`SCAN` 仍会横漂 ≤ 1.2 km（落点精度以"对准容差"而非"扫描后位置"为准）。

### 2.3 探针

| 探针 | 位置 | 何时打印 |
| --- | --- | --- |
| P18 `落点对准` | `PortholeEditorHost.advanceSurfaceApproach` | 有目标方向、处于 `APPROACH` / `LEVEL`、1 Hz |
| `落点到达` | `advanceSurfaceApproach`（`command.finished && DOCKED`） | 停靠那一帧一次 |
| `到达交接` | `advanceWaypointApproach` 进接近壳那一帧 | 每次到站一次 |

P18 已登记进 [`docs/design/flight-trace.md`](../design/flight-trace.md) 的探针台账；关闭方式与其它探针相同（`log off`，或按台账删除 `// TRACE-PROBE(P18)` 块）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/design/autopilot.md`](../design/autopilot.md) | §3 状态机表 `APPROACH` / `LEVEL` 两行补"先横移对准"，表后新增「落点对准（2026-11-25，BUG-0191）」段落；§4 状态表新增一行 |
| [`docs/bugs/BUG-0191-route-land-coordinates-ignored.md`](../bugs/BUG-0191-route-land-coordinates-ignored.md) | 补根因、修复、不变式、验证与复测清单 |
| [`docs/design/flight-trace.md`](../design/flight-trace.md) | 探针台账新增 P18 |
| [`docs/index/files.md`](../index/files.md) / [`modules.md`](../index/modules.md) | 新增 `GroundTrackAlign.kt` / `GroundTrackAlignTest.kt`，`SurfaceApproach.kt` 与 `autopilot` 模块探针补"落点对准 / 大圆弧横移" |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `GroundTrackAlignTest`（7 例） | 90° 弧长 = 四分之一周长；同向为 0；单步只减不越；200 帧单调收敛；超大一步落在目标而非穿过；极点 / 反向不出 NaN；非法半径 / 步长原地不动 | JVM 已验证 |
| `SurfaceApproachTest`（新增 4 例） | 有横向偏差时保持高度 + 给出横速；对准到容差内才开始下降；无落点读数时逐帧行为不变；低空入口先在 `LEVEL` 横移对准 | JVM 已验证 |
| `:app:compileDebugKotlin`、`:app:testDebugUnitTest` | 通过（3712 例 / 0 失败 / 1 skipped） | JVM 已验证 |
| 模拟器端到端（`emulator-5554`）：`land 200000 2`（起点 23°N / 10°E、200 km）→ `route start LAND\|地球\|0.0\|25.0` | `NAV-ALIGN` 交接 `待对准=3028.4km`；`LANDING-ALIGN` 保持 `离地=200000.000m`、剩余 3123.4 → 490.8 km 单调收敛；停靠 `0.0007°N / 24.9996°E`、`5.0 m`、`残差=93.8 m`、`跳过=0`；重跑一次 `残差=96.4 m` | 模拟器已验证 |

**仍未验证**：真机；跨行星系航点的落点坐标传递（A7）。

## 5. 未决问题

1. ~~**对准过程的速度上限**：远处落点（上万公里）时 `ReactionSpeedLaw` 给出上千 km/s 的横移速度（实测 3123 km 残差 → `624685.4 m/s`），一帧跨约 10 km。是否给横移单独限一个上限（例如 200 km/s）需要负责人按观感决定。~~
   **2026-11-25 已决**：负责人给的是一条通用原则（速度上限按剩余距离与所处尺度动态给），落成横向的
   `autopilot/LateralSweepLaw`（可见地面直径 ÷ 20 s，与反应律取小），见
   [`2026-11-25-lateral-sweep-speed-law.md`](2026-11-25-lateral-sweep-speed-law.md)。
   模拟器复测：同一残差 989 km 时横速从 ≈198 km/s 压到 160.9 km/s，落点残差 96.8 m。
   真机观感与 20 s 这个常数的定稿仍待验证。
2. **对准与扫描的精度口径**：当前"落点"以对准容差 100 m 为先，`SCAN` 之后仍可能横漂 ≤ 1.2 km。若要求"落在指定点 100 m 内"，后续要么缩小扫描漂移，要么把对准放在扫描之后再做一次。
3. **极点附近**：纬度 ±90 时经度无意义，当前会照常按 `directionOfLatitudeLongitudeDeg` 对准（方向仍然正确），日志里的经度读数不解释。

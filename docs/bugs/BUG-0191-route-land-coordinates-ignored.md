# BUG-0191：航线 `LAND` 的经纬度不参与接近与降落，落点由当前航迹决定

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-25 |
| 最后更新 | 2026-11-25 |
| 状态 | **已修复并验收**（`2026-11-25` 落点对准段；JVM + 模拟器端到端） |
| 复现次数 | **1**（本轮取证） |
| 影响模块 | `autopilot` / `tablet` |
| 回归锁 | `autopilot/GroundTrackAlignTest`（7 例）+ `autopilot/SurfaceApproachTest` 的对准 4 例（保持高度横移 / 容差内才下降 / 无落点读数行为不变 / 低空入口 LEVEL 对准） |
| 相关文档 | [`../design/autopilot.md`](../design/autopilot.md) §3 / §4 · [`../design/flight-trace.md`](../design/flight-trace.md) · [`../changes/2026-11-25-route-land-alignment.md`](../changes/2026-11-25-route-land-alignment.md) |

## 1. 现象

> **触发指令**：`route start LAND|地球|0.0|25.0`（目标：0°N, 25°E，非洲中部）

| 关键词 | 说明 |
| --- | --- |
| `航线落点不对` | 航线写 0/25，实际落在别处 |
| `LAND\|地球\|0.0\|25.0` | 航线文本 |
| `纬度=-7.5478° 经度=135.8076°` | 实际停靠点（新几内亚附近） |
| `ROUTE · 航点=1/1 天体=地球 动作=LAND` | 航线确实按 LAND 解析了 |

**可观察的行为**：

- 航线 `SEEKING → ARRIVED → LANDING_REQUESTED → DESCENDING → FINISHED` 全程正常，`跳过=0`；
- 停靠点读数是 `纬度=-7.5478° 经度=135.8076°`，与请求的 `0.0 / 25.0` 相差约 **111° 经度**；
- 停靠后 `surface where` 同样报 `-7.5478 / 135.8076`，不是读数丢失，是真的落错了地方。

**不成立的行为**：

- 不是“航线没解析经纬度”：`RouteTarget` / `RoutePlan` 里经纬度完整保留，`action=LAND`；
- 不是“落点判定失败”：判定 `READY`，自动下降与 5 m 停靠都成功。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`emulator-5554`） |
| 前置 | 已在太阳系、`target lock 地球`；`log on` |
| 步骤 | 1. `route start LAND\|地球\|0.0\|25.0`；2. 等 `route status` 到 `DESCENDING`；3. 读 `surface where` |
| 触发概率 | 必现（只要从任意航迹接近地球） |

## 3. 根因

**一句话**：`LAND` 的坐标只被航线层保存，接近与降落层从来没有读取它。

- 根因 A（`tablet/PortholeEditorHost.kt:requestWaypointApproach`）：
  实现只按 `waypoint.bodyLabel` 查天体、锁定、转向；`latitudeDegrees` /
  `longitudeDegrees` **没有被读**。所以“去地球”只保证到地球的接近壳，不保证到指定经度。
- 根因 B（`tablet/PortholeEditorHost.kt:requestLanding`）：入口没有落点参数，
  使用的是当前帧 `landingReading`（脚下那块地形）与 `landingBodyLabel`；
  位置由 `advanceWaypointApproach` 的直线航迹决定，落在哪里就在哪里降。
- 根因 C（设计缺口）：[`../design/autopilot.md`](../design/autopilot.md) §3 写明
  `LAND` 挂经纬度，但 §3 的“未实现”清单里没有“落点经纬度制导”这一项，
  于是实现与文档看起来都“完整”，实际少了一段。

**为什么以前没发现**：验收用的是 `LAND|地球|0|0`，而默认航迹恰好落在 0°/180° 附近；
即使落点偏差 100° 以上，日志也只报“到站 / 停靠”，没有“请求落点 vs 实际落点”的判据。

## 4. 修复（2026-11-25，落点对准段）

**四处改动，缺一条都不成立**：

1. **保存目标**（`PortholeEditorHost.requestWaypointApproach`）：受理航点时写
   `waypointTargetLatitudeDeg` / `waypointTargetLongitudeDeg`，并用
   `EarthSkin.directionOfLatitudeLongitudeDeg(lat, lon)` 算出天体固定系的
   `waypointTargetDirectionLocal`。取消导航 / 落点到达 / 起飞到位 / 调试摆位都清掉，
   落点方向**不跨天体存活**。
2. **状态机给横向速度**（`SurfaceApproach`）：`SurfaceTelemetry` 追加
   `lateralErrorM`（默认 `NaN` = 没有落点请求，行为逐帧不变）。`APPROACH` 与低空入口的
   `LEVEL` 在残差 > 100 m 时**保持高度、只给横速**（同一条 `ReactionSpeedLaw`），
   对准了才继续下降。
3. **宿主沿大圆弧推进**（`advanceSurfaceApproach`）：有目标方向时用
   `GroundTrackAlign.stepToward`（绕 `normalize(from × to)` 的精确球面旋转，
   角步长 = 横移米数 / `半径 + 高度`，末端被剩余角夹住），没有目标方向时退回原来的东漂。
4. **巡航把船送到落点上方**（`autopilot/WaypointAim` + `advanceWaypointApproach`，同日补）：
   原来系内接近瞄天体中心，交接残差由"从哪儿飞过来"决定（最坏半个周长）。
   现在瞄"落点方向上的接近壳点"，偏轴 > 80° 夹到安全锥，到达判据留 2% 壳距余量。
   这一段把交给横向对准的残差从万公里级压到千公里以内（实测 748 km），
   横向扫掠律因此退化为保险带。设计见 [`../design/autopilot.md`](../design/autopilot.md) §3.2。

**为什么必须先对准再下降**：`DESCENT` 是沿径向摆位 —— 一旦开始下降，落点就钉在
"开始下降那一刻正下方"，后面的摆平 / 扫描都不会再把它改回请求的经纬度。

**不变式**：

> 航线里写的 `(纬度, 经度)` 必须出现在 `surface where` 的停靠读数里；
> `LANDING-ALIGN: 落点到达` 的 `残差` 必须 ≤ 100 m（对准容差），
> 超过落点扫描半径即判失败，不得静默落在航迹下方。

**修前取证时用过的调试摆位**（保留，仅供复现历史参考，不是产品路径）：

```text
landing takeoff
land 150 2 0.0 25.0     # 调试摆位，不是产品路径
landing start           # 从 150 m 自动下降到 5 m 停靠
```

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器（修前） | 航线 0/25 → 停靠 −7.55/135.81，偏差约 111° 经度 | `模拟器已验证` |
| 模拟器（修前，调试摆位） | `land 150 2 0 25` + `landing start` → 停靠 `0.0000 / 25.0000`、5.000 m | `模拟器已验证`（调试摆位） |
| JVM：`GroundTrackAlignTest` 7 例 | 90° 弧长 = 四分之一周长；同向为 0；单步只减不越；200 帧单调收敛；超大一步落在目标而非穿过；极点 / 反向不出 NaN；非法半径 / 步长原地不动 | `JVM 已验证` |
| JVM：`SurfaceApproachTest` 对准 4 例 | 有横向偏差时保持高度 + 给出横速；对准到容差内才开始下降；无落点读数时照旧直接下降；低空入口先在 `LEVEL` 横移 | `JVM 已验证` |
| 模拟器（修后端到端，2026-11-25，`emulator-5554`） | `land 200000 2`（起点 23°N / 10°E、离地 200 km）→ `route start LAND\|地球\|0.0\|25.0`：`NAV-ALIGN` 报 `当前=23.000°N,10.000°E 请求=0.000°N,25.000°E 待对准=3028.4km`；`LANDING-ALIGN` 每帧保持 `离地=200000.000m`、剩余 3123.4 → 490.8 km 单调收敛；停靠 `0.0007°N / 24.9996°E`、`5.0 m`、`残差=93.8 m`、`跳过=0` | `模拟器已验证` |
| 模拟器（修后第二次，同一判据） | 同一条航线重跑：`落点到达 实际=0.001°N, 25.000°E 残差=96.4 m`，`surface where` = `纬度=+0.0007° 经度=24.9995° 离地=5.0m 着陆=已着陆` | `模拟器已验证` |
| 模拟器（横向扫掠限速，2026-11-25） | 同一条航线第三次：`LANDING-ALIGN` 首条 `剩余=989.0km 横速=160885.1m/s 扫掠上限=160.9km/s`（无上限时同一残差会给 ≈198 km/s），随残差递减到 21 km/s；`离地` 全程 200 000.000 m；`落点到达 实际=0.001°N, 25.000°E 请求=0.000°N, 25.000°E 残差=96.8 m`；`已停靠 离地=5.000m` | `模拟器已验证` |
| 模拟器（巡航瞄准落点，2026-11-25） | `planet 20 2`（下点 0°N / 180°E、离面 10 197.6 km）→ `route start LAND\|地球\|0.0\|130.0`：`NAV: 飞向 … 瞄落点 偏轴=44.6° → 6.7°`、`NAV-ALIGN 当前=0.000°N,136.730°E 请求=0.000°N,130.000°E 待对准=748.3km` → `LANDING-ALIGN` 10.1 → 3.5 → 0.1 km（`扫掠上限=239.6km/s` 从不生效）。同一摆位瞄球心的旧行为 ≈ 5 560 km（下点差 50°） | `模拟器已验证` |
| 模拟器（安全锥，2026-11-25） | 同摆位 → `route start LAND\|地球\|0.0\|25.0`（偏轴 155°）：`NAV: 飞向 … 瞄落点 偏轴=80.0°（夹到安全锥）`，档位超巡 → 亚光速正常，未穿模 | `模拟器已验证` |

**未验证的部分**：

- 真机（横向限速的观感，以及 `GROUND_SWEEP_SECONDS = 20` 是否合适）；
- 跨行星系航线（A5 / A7）里落点坐标如何传递。

## 6. 复测清单（每次编译后）

日志判据（修复后）：

- `route start LAND|地球|0.0|25.0` 结束后 `surface where` 的纬度 / 经度与请求值之差 ≤ 落点扫描半径；
- 过程中必须能看到 `LANDING-ALIGN: 落点对准 … 剩余=…km` 在收敛（1 Hz），
  且 `落点到达` 那一行的 `残差` ≤ 100 m；
- `NAV-ALIGN: 到达交接` 必须同时给出"当前 / 请求 / 待对准 km"三个数，缺一即判未实现；
- `ROUTE` 事件里必须能读到"请求落点"和"实际停靠落点"两个数。

JVM 判据（每次编译后必跑）：

```text
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.autopilot.GroundTrackAlignTest" --tests "com.spacetraveler.autopilot.SurfaceApproachTest"
```

## 7. 踩坑教训

1. **“解析成功”不等于“生效”**：坐标在 `RoutePlan` 里完整，只说明文本层没问题；
   要在**使用点**（接近 / 降落）确认它被读。
2. **验收坐标要选不会碰巧命中的点**：`0/0` 与默认航迹接近，掩盖了缺口；这次用 `0/25`
   才暴露 111° 的偏差。
3. 文档写了“LAND 挂坐标”但没有对应的“未实现”条目，会让读文档的人以为已经做了。

**如果只能留一句**：航线坐标必须在接近与降落两处都被读，否则它只是文本。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-25 | 模拟器 | `route start LAND\|地球\|0.0\|25.0` | 旧验收用 0/0，航迹恰好接近；无“请求 vs 实际落点”判据 | 首次用 0/25，偏差 111° 经度 |

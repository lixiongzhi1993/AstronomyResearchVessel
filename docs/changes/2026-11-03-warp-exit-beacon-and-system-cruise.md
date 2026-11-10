# 修改报告：跃迁退出信标 · 异步预加载 · 系内超巡 · 天球跟死

- 日期：2026-11-03
- 触发：负责人审查偏差反馈（跃迁窗口叙事、加载卡顿、系内无法巡航、天球跟随卡顿、程序化天空）
- 影响面：需求 · 设计 · 代码（`warp/` · `navigation/` · `universe/` · `flight/` · `tablet/` · `star/`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求修正 | 10 s 窗口内真天体以远点亮盘可见，退出时逼近 | 窗口内只显示白像素→光斑信标（真天体隐藏）；退出时解除隐藏并逼近 | 传送引擎叙事：窗口期仍在高速跃迁，不能看清目标 |
| 2 | 实现修正 | 落点天体在飞行帧同步生成并挂窗 | 后台预加载，主线程只 bind；门 1 可拖长跃迁 | 避免档位到达尺度时卡顿；允许因加载变长 |
| 3 | 新增能力 | 系内天体角位置为显示约定；`positionMeters` 不进渲染 | 超巡下语义位移驱动方向/半角 + 轨道投影线 | 对齐 ED 公开玩法形状（系内可飞向天体） |
| 4 | 实现修正 | 天球跟眼 10 Hz + 1 cm 量化 | 每帧跟死眼位（只平移）；半径目标 2 km（远平面探针通过后） | 消跟走卡顿；非 Skybox API，不挂 HMD 旋转 |
| 5 | 实现修正 | 程序化天 512×256；换天偶发需再加速 | 1024×512；pending 换天可重试，不依赖再提速 | 质量与换天时机 |

## 2. 每条变更的展开

### 2.1 跃迁退出窗口信标

- **原来的设计**（`universe-visuals.md` §6.13）：预加载后 `beginStarApproach`，窗外远点亮盘；抵达 `startStarArrivalApproach`。
- **新的设计**：预加载装资源但中心天体层隐藏；窗口期正前方 `WarpExitBeacon`（半角从亚像素放大到光斑）；抵达关信标、亮真天体、再逼近。
- **为什么改**：窗口是「剩余能量传送」操作窗，飞船仍在高速跃迁；真天体不该提前可读。
- **影响**：`warp/WarpExitBeacon.kt`、`PortholeSpace`、`PortholeEditorHost`、§6.13。
- **没覆盖的**：信标像素观感（模拟器 C20）；吸积盘透镜仍不做。

### 2.2 异步预加载

- **原来的设计**：`preloadArrivalBodies` 同步生成并 `showSkyBodies`。
- **新的设计**：`ArrivalBodyPreload` 后台算 `PlanetarySystem`/`SkyBody`；`arrivalReadiness` 在 Ready/Failed 后为真；主线程 bind。
- **为什么改**：同步创建网格/贴图卡主飞行帧。
- **影响**：`universe/ArrivalBodyPreload.kt`、组合根探针。
- **没覆盖的**：真机内存/帧率（未验证）。

### 2.3 系内超巡语义位移

- **原来的设计**：天球固定排布；轨道线待建；星体可锁不可当跃迁落点。
- **新的设计**：`SystemCruiseState` 积分船位（AU）；`SystemSkyFromCruise` 重算方向与 `atan(R/d)`；`OrbitProjectionMesh` 画锁定+近 3 行星环。不引入行星停靠状态机。
- **为什么改**：需求要求系内可飞向行星（ED 形状）；低速难飞离保留。
- **影响**：`navigation/SystemCruise*.kt`、`universe/OrbitProjectionMesh.kt`、`FlightSession`、组合根。
- **没覆盖的**：行星落点/地形/扑面；引力井限速数值表。

### 2.4 天球跟死

- **原来的设计**：`SkyEyeAnchor` 1 cm snap + 10 Hz 采样。
- **新的设计**：每帧写眼位；epsilon 仅防浮点；产品半径目标 2000 m（探针失败则回退 10 m）；60 km 仍 debug。
- **为什么改**：阶跃被读成「天跟着顿」；挂 HMD 会与飞行姿态叠转。
- **影响**：`SkyEyeAnchor`、`PortholeEditorHost`、`PORTHOLE_SKY_RADIUS_M`。
- **没覆盖的**：真机远平面 V3/V4。

### 2.5 程序化天空

- **原来的设计**：512×256；失败永久跳过。
- **新的设计**：1024×512；失败可重试一次；就绪闪光换底。
- **没覆盖的**：与照片档观感差距仍存在（文献模型 vs ESO）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/universe-visuals.md` | §6.13 信标叙事；§6.7.2 轨道线改为现行 |
| `docs/design/throttle-tiers-and-warp.md` | §6.4.1 后台预加载 |
| `docs/design/sky-backdrop-and-approach.md` | 跟死与半径策略 |
| `docs/requirements/notes-2026-11-03.md` | 本轮条目 |
| `docs/changes/README.md` | 本报告索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 单测 | `:app:testDebugUnitTest` 全绿（含新增信标/船位/轨道/预加载/跟眼用例） | 已实测 |
| 模拟器 | `assembleDebug` + `adb install -r` 成功；进程常驻主窗口、无 `FATAL EXCEPTION`；进 Stage 需人工点（未自动点进） | 模拟器已验证（装包/启动） |
| 窗内信标/超巡观感 / 真机侧头 / 2 km 远平面 / 帧率 | — | 未验证 |

## 5. 未决问题

- Portal 远平面是否 ≥ 2 km / 60 km（真机 V3/V4）。
- 系内引力井限速是否本轮后单独定标。
- 程序化天是否还要更高分辨率（内存 vs 观感）。

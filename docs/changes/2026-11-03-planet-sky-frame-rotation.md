# 修改报告：行星的天球方向必须先乘姿态再进房间（T1 位置 / T2 窗面）

- 日期：2026-11-03
- 触发：负责人反馈（转向时天体不动、只在原地自转，因而"飞不离星球"）
- 影响面：设计（`universe-visuals.md` §6.18）· 代码（`universe`、`navigation`、`surface` 的注释）· 测试（新增 8 条）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 缺陷修复（T1） | 行星球面代理的位置 = 天球方向 × 距离，**只有实体的四元数**写了天球姿态 | 位置 = `R · 天球方向 × 距离`（`R` = 天球 → Stage），四元数仍写 `R` | 负责人 2026-11-03 反馈；恒星同族缺陷见 §6.11 |
| 2 | 缺陷修复（T2） | 眼与窗面留在 Stage，`painter.centerDirectionUnit` 是天球方向 | 眼与窗面整体换到天球坐标再光栅化，球心方向原样使用 | 同上（两者坐标系不一致 ⇒ 转向不改变射线与球心夹角） |
| 3 | 缺陷修复（T1 新建实体） | 新建代理实体不套当前姿态，要等下一次转头才对齐 | 建实体时立即写当前 `R` | 同上（首次进入 T1 时地表朝向错误） |
| 4 | 新增纯函数 | 无 | `universe/SkyFrameGeometry`：`stageDirection` / `localPositionM` / `skyFrameViewport` | 换算必须有唯一入口，否则下次还会漏一条路径 |
| 5 | 接口收窄 | `PortholeSpace.applySkyOrientation(rotation: Quat)` | 收 `FlightQuat`（本项目纯数学四元数），写 ECS 时才转 SDK 类型 | 位置换算需要它参与数学，跨到 SDK 类型再换回来多一处符号风险 |
| 6 | 测试 | 只有恒星层的方位回归锁 | 新增 `SkyFrameGeometryTest`（6 条场景 + 2 条反向锁） | 本缺陷与恒星那次的同族，必须同样有锁 |

## 2. 每条变更的展开

### 2.1 T1 球面代理：位置没乘 `R`

- **原来的设计**（`PortholeSpace.updatePlanetSphereProxies`，本次修改前）：

  ```kotlin
  val local = Vector3(dir.x * distanceM, dir.y * distanceM, dir.z * distanceM)
  ```

  其中 `dir` 是 `SkyBody.direction`（天球坐标）。代理实体挂在**天球根**下，而天球根只平移
  （`createUniverseWorld` 的注释与 `SkyEyeAnchor` 的文件头都这么约定），
  同时该实体又被放进了 `rotatingEntities`，于是每帧被写入 `R` 作为**自身四元数**。

- **新的设计**：

  ```kotlin
  val local = SkyFrameGeometry.localPositionM(dir, skyRotation ?: FlightQuat.IDENTITY, distanceM)
  ```

  位置与四元数**一起**被 `R` 旋转，才等价于"整片宇宙刚体旋转"。
  距离不变 ⇒ 角径不变 ⇒ 「转向只改方位、不改大小」。

- **为什么改**：实体自身四元数不影响它的位置。只转四元数，球就停在原方位、地表绕自身轴转，
  与用户描述的「天体在视角方位位置不动而是天体在自转」逐字对应。

- **影响**：`PortholeSpace` 的字段从 `skyOrientation: Quat?` 改名 `skyRotation: FlightQuat?`，
  写 ECS 处统一 `.toSdkQuat()`；`SkyFlightRig` 的下发入参随之改类型（行为不变）。

- **没覆盖的**：代理网格里烘死的`sunDirection` 仍是常量 `(0,0,1)`（体固定坐标）。
  它随姿态刚体旋转，因此"光照方向跟着宇宙转"是对的，但"行星绕到恒星另一侧后
  光照方向应该变"仍不成立 —— 那是下一条（真实自转轴 + 真实太阳方向）。

### 2.2 T2 窗面投影：球心方向与窗面不在同一坐标系

- **原来的设计**（`PortholeSpace.showSurfaceView`）：

  ```kotlin
  SurfaceViewRasterizer.render(
      eyeM = eyeWorldM（Stage）, viewport = rig.viewport（Stage）, painter = painter（天球方向）)
  ```

- **新的设计**：

  ```kotlin
  SurfaceViewRasterizer.render(
      eyeM = DoubleVec3.ZERO,
      viewport = SkyFrameGeometry.skyFrameViewport(eyeStage, rig.viewport, skyToStage),
      painter = painter)
  ```

  把眼与窗面**整体**换到天球坐标后，`painter.centerDirectionUnit`（天球方向）与射线同坐标系；
  方位换算只在每帧做 4 次向量旋转，逐纹素不加成本。

- **为什么改**：球心方向不随姿态变、窗面也不变 ⇒ 每条射线与球心的夹角恒定 ⇒
  整窗永远糊满同一块地表，玩家看不出自己在飞离。这是"无法飞离星球"的渲染侧原因
  （物理侧从未被限制）。

- **影响**：`SurfaceViewPainter.centerDirectionUnit` 与三个 painter 的 `toBodyX/Y/Z`
  注释改为「天球坐标」；`SurfaceViewRasterizer.render` 增加「三者必须同坐标系」的约定。
  天体花纹现在固定在**天球**里，转向时随行星一起刚体旋转（不再是"画在窗上的壁纸"）。

- **没覆盖的**：体固定坐标仍是"天球坐标的单位基"（没有自转轴、没有真实自转相位）。
  `GasGiantSurfacePainter` 的纬向条带因此仍以天球 Y 为参考轴，T3 引入体固定坐标后一起改。

### 2.3 新建代理实体立刻套姿态

- 原来的 `ensurePlanetProxyEntities` 只 `addChild` + 登记 `rotatingEntities`，
  四元数要等下一次 `applySkyOrientation`（姿态变化）才写。首次进入 T1 时地表朝向错误，
  一转头又"跳"一下。现在与其它层一致：建完立即写当前 `R`。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/universe-visuals.md` | 新增 §6.18：天球方向必须先乘姿态再进房间（两条路径 + 不变式 + 回归锁） |
| `docs/changes/README.md` | 追加本报告一行索引 |
| `app/src/main/java/com/spacetraveler/universe/SkyFrameGeometry.kt` | 新文件的类注释即"两个坐标系 + 两条漏算路径"的现行说明 |
| `docs/index/files.md` | 补 `SkyFrameGeometry.kt` / `SkyFrameGeometryTest.kt` 两行（人工关键词探针）；`build_index.py --check` 退出码 0 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `SkyFrameGeometryTest`（6 条场景） | 船不动时天体在窗外正中；右转 30° 天体左移且距离恒为 250 m；转 180° 到身后；T2 覆盖率 100% → < 90% | `模拟器已验证`（JVM 单测，纯数学） |
| 两条反向回归锁 | 把 `localPositionM` 改回"直接用天球方向"⇒ 3 条失败；把窗面留在 Stage ⇒ 2 条失败（已实测复现再改回） | `模拟器已验证` |
| 全量单测 | `:app:testDebugUnitTest` 97 套件 / 0 失败 | `模拟器已验证` |
| 真机人眼 | 转向时行星划过舷窗、贴地时地表随行星一起转、能看着星球退出视野 | `未验证` |

## 5. 未决问题

| # | 问题 | 影响 | 下一步 |
| --- | --- | --- | --- |
| 1 | 体固定坐标（自转轴 / 自转相位）仍缺失 | 气巨条带方向与真实自转无关；`sunDirectionBody` 是常量 | T3 前补 `BodyOrientation`，与块地形一起设计 |
| 2 | 舷窗姿态 `P` 每面墙不同，但 `applySkyOrientation` 是 Space 级单一 `R` | 侧墙看到的天空朝向与前墙相同（几何上不严格） | 现有设计如此（`SkyFlightRig` 只持一个 `portholeFrame`）；多窗前需要逐窗 `R`，与本次缺陷无关 |
| 3 | 模拟器截不到空间层（KB C20） | 本次只能给出方向/覆盖率的数值证据 | 真机连拍 + 颜色掩膜筛帧复核 |

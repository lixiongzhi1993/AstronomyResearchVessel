# 修改报告：月球无大气表面验证（阶段 2.1）——贴地摆位补偿 + 地面天空朝向接线

- 日期：2026-11-18
- 触发：用户反馈（2026-11-18 需求第 4 条）「其余无大气星球(例如月球)、恒星、气态行星、冰行星、星环/陨石带等等天体都在太阳系内做找对应天体直接做测试开发」
- 影响面：需求（阶段 2.1 验收）· 代码（`tablet/PortholeEditorHost` 调试摆位 · `universe/PortholeSpace` 地面天空朝向）· 测试（无新锁，靠日志判据）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 缺陷修正 | `moon <半角>` 按月球**平均球面**摆位，不补偿地形高度；月球 −Z 侧是 571.7 m 深的盆地 ⇒ 离实际地表 637.9 m，超过月球 T3 视距门槛（离地 ≤ ~319 m），地形永不接管 | 摆位补偿 `groundHeightM`（与 `installDebugLand` 同款），`distanceAu = radiusAu + (groundHeightM + altitudeM)/AU` | 实测 `T3-GATE 退：视距不够 离地=637.9m` |
| 2 | 缺陷修正 | `moon` 壳内（≥72.5°）姿态保持 `IDENTITY`：舷窗朝 +Z 而月球局部 sub-point 法线是 −Z ⇒ 窗外·上 = 0.995，窗朝天顶看不到地面 | 壳内用 `FlightQuat.aligning(UP → −Z)` 水平化，窗外·上 = 0.072（看地平线） | 实测 `窗外·上=0.995` |
| 3 | 设计落地 | 地面天空朝向 `GroundSkyOrientation` 只在领域层有纯函数，未接进组合根 | `advanceTerrainBand` 每帧算 `R_ground = StageFromENU ∘ ENUFromBody ∘ BodyFromSky` 喂 `setGroundSkyOrientation`；`advanceSurfaceShellBand` 清空 | 切片 H（R-T3-4）收尾 |

## 2. 每条变更的展开

### 2.1 月球 T3 视距门槛比地球严一个量级

`SurfaceDrawDistance.canUseTerrainBand` 要求「地平线距离 × 1.2 ≤ 40 km」。地平线距离
`D(h) = √(2Rh)`：

| 天体 | R（m） | 离地 319 m 时 D | 进 T3 允许的最大离地高度 |
| --- | --- | --- | --- |
| 地球 | 6 371 000 | 63.7 km | ≈ **87 m**（40 km ÷ 1.2 反解） |
| 月球 | 1 737 400 | 33.3 km | ≈ **319 m** |

月球上 319 m 就能让地平线到 40 km，所以进 T3 的离地上限是 319 m。`moon 89.5` 的
`altitudeM`（相对平均球面）只有 66 m，但因为 −Z 侧盆地地形高 −571.7 m，实际离地
= 66 − (−571.7) = 637.9 m > 319 m，T3 被拒。补偿 `groundHeightM` 后离地回到 66 m，
T3 干净接管。

### 2.2 壳内姿态水平化

`installDebugMoonAhead` 把船摆在月球局部 −Z 侧（sub-point 方向 `(0,0,−1)`）。如果
`shipAttitude` 是 `IDENTITY`，舷窗 +Z 轴与 sub-point 法线 −Z 反向 ⇒ 窗朝天顶。
用 `FlightQuat.aligning(from = UP, to = (0,0,−1))` 把局部上方向转到 Stage +Y，舷窗
落到当地地平线（窗外·上 0.995 → 0.072）。与 `installDebugLand` 的壳内水平化同一套做法。

### 2.3 地面天空朝向接线（切片 H 收尾）

`GroundSkyOrientation` 领域层（`σ = s/R` 积分、三层旋转复合、`slerp`、半球网格、天体
基准姿态）此前已落地（`2026-11-17-ground-sky-and-airless-stars.md` 只写设计，纯函数在
`surface/GroundSkyOrientation.kt`）。本轮补组合根接线：

- `PortholeSpace.setGroundSkyOrientation(rotation: FlightQuat?)`：无大气天体上把星空层
  朝向覆盖为地表朝向，取代纯飞行姿态；`null` 恢复飞行姿态。
- `advanceTerrainBand` 每帧算 `GroundSkyOrientation.rotation(look.enuToStage, enuFromBody, bodyBaseAttitude)`；
  `look.enuToStage` 与天空穹顶、地形块**共用同一个** ENU→Stage（"不许各算一份"）。
- 大气穹顶 / 云穹顶用 `groundSkyLook`（轴对称，**不含** `BodyFromSky` 叙事姿态），
  星空层（星点 / 银河带）用带 `BodyFromSky` 的 `GroundSkyOrientation.rotation`。
- `advanceSurfaceShellBand`（退出表面世界）清空朝向。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/changes/README.md` | 追加本报告一行索引 |
| `docs/changes/2026-11-18-real-solar-system-and-black-hole-test.md` §5 | 阶段 2 拆成 2.1–2.4，2.1（月球无大气）标已完成 |
| `docs/bugs/BUG-0126-moon-debug-placement-missing-terrain-compensation.md` | 新建缺陷记录（摆位漏补偿 + 姿态未水平化） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 日志 `T3-DIAG` | `moon 89.5` 后 `离地=66.16m 地形高=-571.7m 半径=1737400m 状态=TRACKING 计划=36 在画=32 槽位=36` | `模拟器已验证` |
| 日志 `T3-GATE` | 修复前 `退：视距不够 离地=637.9m 需要视距=40000m`；修复后不出现 | `模拟器已验证` |
| 日志 `窗外·上` | 修复前 0.995（朝天顶）；修复后 0.072（看地平线） | `模拟器已验证` |
| 日志 `太阳·地法线` | `sun phase 0` → `太阳·地法线=0.00`，掠射光照（硬晨昏线判据） | `模拟器已验证` |
| 源码 `AtmosphereSky.dayFactor` / `CloudLayer.cloudBaseColor` | `hasAtmosphere=false` 时 dayFactor=0、云基色 `(0,0,0)`、地平线色 `NIGHT_SKY`（无蓝色大气散射） | `已核实（源码）` |
| 星空直下地平线（无大气天体上星点一直亮到地平线） | 未截图人眼确认 | `未验证` |
| 真机 | 未做 | `未验证` |

## 5. 未决问题

1. **「星空直下地平线」只有源码/日志判据，没有人眼截图**。无大气天体上星空不被大气
   散射淹没、直下地平线，是阶段 2.1 的核心验收点；本轮确认了 `dayFactor=0`、云穹顶黑、
   地平线色 `NIGHT_SKY`，但"星点实际画到地平线"的画面取证留待模拟器截图（半球裁切的
   `−1.5°` 接缝也待看）。
2. **半球裁切是否已接进星空层**。`GroundSkyOrientation` 定义了 `HEMISPHERE_MIN_ELEVATION_DEG`
   与半球网格方向，但本轮只接了朝向旋转，没有接"地平线以下裁掉星点"的几何（切片 H 的
   半球网格部分仍缺）。无大气天体上"地平线以下露星"的问题因此还在。
3. 阶段 2.2（太阳盘 / 日冕 / 日珥）尚未开始，见 `real-solar-system-and-black-hole-test.md` §5。

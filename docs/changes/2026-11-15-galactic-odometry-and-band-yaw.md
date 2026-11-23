# 修改报告：星系内位置追踪（P1 前半：`GalacticOdometry` + 天球方位角旋转）

- 日期：2026-11-15
- 触发：实施 [`approach-pacing-and-sky-follow.md`](../design/approach-pacing-and-sky-follow.md) §3.1 / §3.2（负责人拍板 Q1=B 后）
- 影响面：设计（`GalacticObserver` 三个量的语义分清）· 代码（`galaxy` 新模块、`universe/PortholeSpace` 新入口）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 新能力 | 没有"星系内位置"：`WarpLocation` 只存 id，`WarpTarget.distanceLightYears` 是标量 | `galaxy/GalacticOdometry`：把"这一帧飞了多少光年 + 朝天上哪个方向"积分成星系模型系里的观察者（半径 / 高度 / 方位角），并判定"该重烘了没有"、给缓存桶号 | 方案 §3.1；根因是"没有位置就没有随位置变" |
| 2 | 语义澄清 | 方案里 `GalacticObserver` 的三个量没写清谁是绝对、谁是相对 | `radiusKpc` / `heightKpc` = **绝对**（喂给 `InteriorSkyParameters`）；`azimuthDegrees` = **相对进入点**的累计角（直接当天球偏航用），不进缓存桶 | 方案 §3.1「基线 = 进入点」与 §3.2「方位角靠旋转免费实现」是同一条理由的两面 |
| 3 | 新入口 | `PortholeSpace.applySkyOrientation` 只接受飞行姿态 `R` | 新增 `setGalaxyBandYaw(弧度)`；合成 `R · yaw` 时**只给天球球面**，星点 / 深空 / 行星代理仍用 `R` | 方案 §3.2 的三行式子 |

## 2. 展开

### 2.1 为什么方位角不进"重烘判据"

重烘一张 128×64 / 64 步要 **9.3 s**（模拟器热，P4b 实测）。在盘内换个方位角，看到的东西只是整体转了一个相位 ——
转一个实体是零成本的。所以：

| 量 | 变了要不要重烘 | 为什么 |
| --- | --- | --- |
| 半径 | 要（≥ 0.30 kpc） | 带的位置与宽度随半径变，转不回来 |
| 高度 | 要（≥ 0.40 kpc） | 同上（薄盘 slab 半高 4 kpc，阈值放宽） |
| 方位角 | **不要** | 只影响相位，`setGalaxyBandYaw` 一个四元数乘法解决 |

### 2.2 方位角必须"累计"而不是"取当前位置的角度"

若每帧把 `atan2(z, x)` 当偏航角，绕过 ±180° 时角度会从 +179° 跳到 −179°，
天球实体在一帧里反向转 358°（肉眼是一下闪烁）。所以本类累加的是**两段方位向的夹角**
`atan2(叉, 点)`：跨 ±180° 连续，绕多圈也不会翻。用例 `方位角绕行超过 180 度仍然连续累积` 锁住这条。

### 2.3 边界与降级

- 不在星系内（`leave()` 之后）：`observer` 为 `null`、不积分、不重烘、没有桶号 —— 组合根据此切 `SkyProfile.VOID`。
- 穿过星系中心（半径 → 0）：方位角没有定义，那一帧跳过累加（不让 `atan2` 抖出 ±180°）。
- 半径读数夹到 `[0.25, 1.30] × 盘半径`：贴核球 / 飞出盘外时公式退化。**夹紧只作用于读数**，位移本身继续累加
  （否则玩家飞出去再飞回来，位置会错账）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`approach-pacing-and-sky-follow.md`](../design/approach-pacing-and-sky-follow.md) | 状态行补"P1 前半已落地"；§3.1 补三个量的语义表 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `.\gradlew.bat :app:testDebugUnitTest` | **1 880 例 0 失败**（新增 11 例 `GalacticOdometryTest`） | 模拟器已验证（JVM） |
| 阈值用例 | 径向 0.29 kpc 不触发 / 0.31 触发；纵向 0.39 不触发 / 0.41 触发；切向 1 kpc 不触发 | 模拟器已验证（JVM） |
| 夹紧用例 | 25 kpc 盘外夹到 31.2 kpc（1.30×24）、内飞夹到 6.0 kpc（0.25×24） | 模拟器已验证（JVM） |
| 盘面倾斜用例 | `tilt = 90°` 时天球 +Y 的 1 kpc 位移变成**切向**（半径 8.15 → 8.211、高度不变），证明换算真的过了一遍 `GalacticFrame` | 模拟器已验证（JVM） |
| `setGalaxyBandYaw` | 只编译通过，**没有**在 Stage 里看过天球是否真的转了 | 未验证 |

## 5. 没覆盖的（下一轮 P1 后半）

1. **组合根接线**（`PortholeEditorHost`）：每帧 `advance()`（只在跃迁中给里程）、`rebakeDue()` 时排一次后台烘焙、
   `observer.azimuthDegrees` 喂 `setGalaxyBandYaw`。没有这一段，上面两块都还不会在模拟器里动起来。
2. **缓存键改成"星系 + 位置桶"**：`GalaxySkyTextureCache` 现在只按 `galaxyId` 做键，
   跟随重烘会与"抵达那一张"撞键，必须一起改（`request/isReady/takeReady/peek` 四个入口）。
3. **母星系离线观察者网格**（Q1=B）：径向 10 档 × 高度 2 档预烘，网格外才实时兜底。
4. **离别 3D 模型缩到 < 1 px**（Q2=B）：依赖 P0 spike 的"30 m / 300 m / 6 km 是否可见"结论。
5. 日志 `SKY-FOLLOW: …`（[GalacticOdometry.statusText] 已备好文本，但还没有调用方）。

## 6. 未决问题

- 方位角绕的是**天球本地 +Y**。对等距圆柱天图来说本地 +Y 就是图上的银极，所以倾斜星系也应当正确；
  但这一条**没有实测**过（需要在 Stage 里把 galaxy 盘的 tilt 调非零再看带是否跟着转）。真机验收时确认。

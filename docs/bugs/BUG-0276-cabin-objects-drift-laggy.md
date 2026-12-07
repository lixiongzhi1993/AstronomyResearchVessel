# BUG-0276：房间物体看起来"定位不准、延迟漂移"

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-05 |
| 最后更新 | 2026-12-05 |
| 状态 | 已修复 · 模拟器已验证 |
| 复现次数 | 1 |
| 影响模块 | `tablet`（组合根帧推进）/ `telescope` / `surface`（贴地带判定） |
| 回归锁 | 无 JVM 锁（性能量）；用 `FRAME:` 明细与 `res` 帧统计复测，判据见 §6 |
| 相关文档 | [BUG-0065](BUG-0065-frame-rate-collapse-every-frame-rebuild.md)（同为"每帧全量重算"一族） |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「当前模拟器里画面看起来很卡顿，玩家移动位置时，所有的房间物体都会延迟相对移动，
> 看起来就是所有物体在房间内定位不准，卡顿漂移；」

| 关键词 | 说明 |
| --- | --- |
| 卡顿 / 掉帧 / 漂移 / 延迟相对移动 / 定位不准 | 用户口径 |
| 房间物体 / 舱内 / 舷窗 / 望远镜 | 场景 |
| `FRAME: 帧体=` / `ST/cruiseProximity` / `ST/telescopeView` / `ST/cruiseSurfaceBand` | 日志判据 |

**可观察的行为**：

- 舱内宇宙 Stage（舷窗 + 望远镜 + 巡航），玩家转头 / 移动位置时，舱内的虚拟实体
  （舷窗、望远镜、模拟平板）相对真实房间**滞后 1–2 帧**，观感是"物体在房间里漂"。
- `res` 读数：帧体均 **65.6 ms**、**10.6 fps**；慢帧明细前几名：
  `ST/telescopeView` 15–35 ms（其中 `ST/teleSample` 11–31 ms）、
  `ST/cruiseSurfaceBand` 8–20 ms、`ST/cruiseProximity` 11–28 ms。

**不成立的行为**（排除误解）：

- 不是渲染管线错位：把望远镜收起后帧体只降到 38 ms，说明还有别的热点，不是单一模块。
- 不是房间网格 / 遮挡体的锅：`ROOM-OCC` 相关切片不在慢帧明细里。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | PICO 模拟器（宿主 Windows，前台窗口） |
| 前置 | debug 包，`--ez com.spacetraveler.extra.OPEN_STAGE true` 进舱内 Stage；望远镜已部署（`hud item telescope`） |
| 步骤 | 1. 进舱内 Stage 2. 等世界重建完成（约 30 s，避开 `ST/portholeBuild`） 3. `res reset` → 等 12 s → `res`，同时 `adb logcat -s SpaceTraveler \| Select-String "FRAME:"` |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：三条"每帧做全量工作"的路径把帧体推到 65 ms（10 fps），
低于平台合成频率后，虚拟内容的位姿更新就落后于房间透传 —— 视觉上就是"物体在房间里漂"。

- **根因 A（`PortholeEditorHost.applyProximity`）**：对系内**每一颗**天体（中心 + 15 颗行星 + 卫星）
  每帧跑 16 段 `SurfaceContact.minimumAlong` 地形扫掠 + 起止两次 `SurfaceContact.sample`，
  不论船在几 AU 之外。实测 `ST/cruiseProximity` 11–28 ms。
- **根因 B（`PortholeEditorHost.advanceSurfaceShellBand` 的 `!active` 分支）**：带外**每帧**
  调 `dropSurfaceOwnership`，里面有 30+ 次 ECS 写（reset 36 个地形槽 + 6 层隐藏 + 天球朝向）。
  实测 `ST/cruiseSurfaceBand` 8–20 ms。
- **根因 C（`TelescopeAssemblyRig.update`）**：`tablesChanged` 用**引用**比较 `input.bodies`，
  而 `arrivedBodies` 由 `SystemSkyFromCruise.bodiesOf` **每帧重建** ⇒ 引用恒变 ⇒
  望远镜静止时也按 20 Hz 重采样整张星表（8 920 颗）。实测 `ST/teleSample` 11–31 ms；
  观测：两次 `telescope status` 间隔 6 s，`求值` 从 955 涨到 1025（= 每帧一次），
  而 `指纹=e8d7192e` 完全不变 —— 结果一模一样，采样纯属浪费。

**为什么以前没发现**：`FRAME:` 明细只留 top 5 段，而父段（`ST/telescopeView`、
`ST/systemCruise`）总把子段挤掉；另外 A 的错误形态是"算了一个会被丢弃的值"，
没有断言能发现它。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 远天体（球面离地 ≥ 1 000 km）跳过地形扫掠，直接用球面离地。三个消费者（地板 100 m/5 m、天体视界、降落候选）都只在近处成立 | `PortholeEditorHost.applyProximity` + 新常量 `SURFACE_CONTACT_SWEEP_MAX_ALTITUDE_M` |
| 2 | 带外分支先判"是否真的还占着画面"（`hasSurfaceView` / `isTerrainActive` / 可见槽位 / 出舱单），撤干净就不再重复撤 | `PortholeEditorHost.advanceSurfaceShellBand` |
| 3 | 天体表改**内容指纹**比较（label + 量化方向 0.01° + 量化角径 0.01° + 颜色）；同时把"星场是否需要重采样"改成比较**天球方向**（0.05° 阈值），顺带修掉"飞船转向时望远镜画面不刷新"的隐患 | `TelescopeAssemblyRig.update` / `sampleAndPaint` / `bodiesSignatureOf` |
| 4 | 慢帧明细从 top 5 提到 top 8，让父段与子段能同时进榜 | `UniverseStage.SLOW_FRAME_SECTION_COUNT` |

**不变式**（修复后必须一直成立）：

> 1. 望远镜在"镜筒不动、天体表内容不变、天球方向变化 < 0.05°"时，`求值` 计数**不得增长**。
> 2. 远天体（离地 ≥ 1 000 km）的接近判定只由球面离地决定，与是否跑地形扫掠无关 ——
>    扫掠结果在那一段的三种消费者里都不可能被采纳。
> 3. 带外稳态下 `dropSurfaceOwnership` 每帧**至多执行一次**，且只在首次退出时执行。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器 `res` + `FRAME:`（修复前，舱内） | 帧体均 65.6 ms，10.6 fps；`teleSample` 11–31 ms/帧 | `模拟器已验证` |
| 模拟器（A 生效后） | 帧体均 33.3 ms，13.2 fps；`teleSample` 退出 top 榜 | `模拟器已验证` |
| 模拟器（A+B+C，深空巡航稳态） | 帧体均 **15.9 ms**、最长 34.3 ms、**15.7 fps**；`ST/systemCruise` 2–5 ms、`ST/cruiseSurfaceBand` 0–1 ms、`ST/telescopeView` 2–5 ms | `模拟器已验证` |
| 模拟器 `telescope status` × 2（间隔 8 s） | `求值=10 → 10`、`已应用=10 → 10`（修复前 6 s 涨 70） | `模拟器已验证` |
| `.\gradlew.bat :app:testDebugUnitTest` | BUILD SUCCESSFUL，0 失败 | `模拟器已验证`（JVM） |

**未验证的部分**：

- 真机帧率与"移动时是否还漂"的人眼判定（`未验证`）；模拟器 15.7 fps 已受平台合成限制
  （`帧体 15.9 ms` < `间隔 63.8 ms`，大部分时间在等引擎，见 KB C31 / C43）。
- T2 / T3 带内（贴地飞行）的 `cruiseSurfaceBand` 未被本次改动覆盖，仍按原逻辑每帧推进。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

人工 / 日志判据：

- 进舱内 Stage 等 30 s 稳态后 `res reset` → 12 s → `res`：`帧体均` 应 ≤ 25 ms（深空巡航）。
- `FRAME:` 明细里 `ST/teleSample` 不应出现在稳态帧中。
- `telescope status` 连续两次（间隔 ≥ 5 s，镜筒未动）：`求值` 计数不变。

## 7. 踩坑教训

1. **"幂等"不等于"免费"**。`dropSurfaceOwnership` 的注释写着"每帧调也安全"，
   安全性是对的，但 30+ 次 ECS 写 × 每帧 = 8–20 ms。带外分支必须加"还需不需要撤"的闸。
2. **引用变化 ≠ 内容变化**。每帧重建的列表（`bodiesOf(...)`）不能拿引用当"表变了"的判据；
   要么存内容指纹，要么让上游复用同一份列表。
3. **扫掠采样要先判距离**。解析高度场扫掠的代价与"离得多远"无关，必须自己加近域闸。
4. **top-N 切片明细会掩盖子段**。父段永远比子段大，只留 5 个名额时子段进不了榜；
   定位性能问题期间应临时调大。

**如果只能留一句**：每帧路径上的"幂等清理"和"全量采样"都要先问一句"这一帧真的需要做吗"。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-05 | 模拟器 | 舱内 Stage + 望远镜部署 + 巡航稳态 | —（首次） | — |

## 9. 未决 / 边界

- 模拟器 15.7 fps 的天花板在平台合成侧（`帧体 15.9 ms` vs `间隔 63.8 ms`）；
  真机能否到 60+ fps 需真机实测。
- 玩家移动时的"滞后 1–2 帧"是否完全消失，需要人眼在真机确认；
  本次只把帧体压回预算内，没有改位姿跟随的插值策略。

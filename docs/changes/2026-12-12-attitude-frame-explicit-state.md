# 修改报告：姿态口径从「渲染态代理」改成「显式状态」

- 日期：2026-12-12
- 触发：真机全流程测试，超巡接近地球满速穿过（[BUG-0375](../bugs/BUG-0375-near-surface-flight-heading-frame-inversion.md) 第 2 次复现）
- 影响面：设计（`landing-and-terrain.md` §4.1.1）· 代码（`flight` / `tablet`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计修正 | 贴地带 `A` 的口径判据 = `terrainSurfaceRigBodyLabel != null`（T3 是否在画） | 口径 = `FlightState.attitudeFrame` **显式状态**，与 `A` 在同一次 `withShipAttitude` 原子更新 | 全程分级加载让 T3 在 60° 半角（970 km）就接管，`A` 要到摆平段（200 m）才体固；旧代理覆盖不了这段空窗 |
| 2 | 新增状态 | 无显式口径字段 | `flight` 包新增 `enum AttitudeFrame { SKY, BODY }` + `FlightState.attitudeFrame` 字段 | 口径必须随 `A` 的写入走，不能随渲染态走 |
| 3 | 写入规则 | 只有 `terrainSurfaceRigBodyLabel` 一处代理 | 写 `BODY`：摆平段 / `land` `moon` 摆位 / `surface attitude`；回 `SKY`：`dropSurfaceOwnership`；`FlightDynamics.step` 保留入参口径 | 单一写者 + 原子更新 |

## 2. 每条变更的展开

### 2.1 口径判据从渲染态代理改成显式状态

- **原来的设计**（[上一份报告 §2.1](./2026-12-12-near-surface-attitude-frame-split.md)）：
  贴地带判据 `terrainSurfaceRigBodyLabel != null`（T3 地形 rig 正在画）。
- **新的设计**：`FlightState.attitudeFrame` 是 `SKY` / `BODY` 二值显式状态，只在
  `withShipAttitude(attitude, frame)` / `resetShipAttitude(attitude, frame)` 里与 `A` 一起原子更新；
  `FlightDynamics.step` 的转向右乘局部增量**保留**入参口径；`dropSurfaceOwnership`（离开地表 / 飞出星系 /
  进跃迁档）回切 `SKY`。
- **为什么改**：2026-12-12 真机超巡接近地球，杆位 1.00（112.7 c）。T3 在 60° 半角（970 km）接管
  （`terrainSurfaceRigBodyLabel` 变 `"地球"`），但 `A` 仍是天球口径（摆平段尚未发生）。旧代理把它判成体固，
  `HeadingFrameBridge` 直通不换算 ⇒ 接近走廊的 `closingCosine` 由应然的 +0.964 算成 −0.054，
  不触发「闭合速度 ≤ 距离 ÷ 10 s」限速，船半秒内从 970 km 冲到 0.44 AU 穿过地球。
- **影响**：`flight/FlightState.kt`（枚举 + 字段）、`flight/FlightSession.kt`（`resetShipAttitude` 加 `frame`）、
  `flight/FlightDynamics.kt`（`step` 保留口径）、`tablet/PortholeEditorHost.kt`（写入口标注 + `dropSurfaceOwnership` 回切）；
  `app/src/test/.../HostBudgetRules.kt`（`PortholeEditorHost` 预算同步：import 694 / 函数 534，其中 +1 import 是本改动）。
- **没覆盖的**：出站方向（起飞后 `A` 从体固回天球）**不 re-express 四元数值**，只切口径标记，
  与旧代理翻 `null` 逐位一致 —— 若日后发现"起飞后星空/导航方向有微差"，需单独评估是否补一次体固 → 天球的旋转换算。

### 2.2 显式口径状态的落点

- **原来的设计**：口径散在 `terrainSurfaceRigBodyLabel`（渲染态）一处，隐含"渲染在画 = `A` 体固"。
- **新的设计**：口径跟着 `A` 的**写入者**走，不在渲染态上反推。
- **为什么改**：渲染态（T3 接管）与姿态态（`A` 体固）在全程分级加载下**分时**（970 km vs 200 m），
  反推必然在某一段错。
- **影响**：见 §2.1；回归锁 `DualFrameTest` 新增 1 例（默认 SKY / 显式 BODY / 转向不冲回）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/landing-and-terrain.md` | §4.1.1 判据改为 `FlightState.attitudeFrame`，补写入规则表 |
| `docs/bugs/BUG-0375-*.md` | 根因补第 2 次复现 + 修复条目 7–10 + 复现历史 + 复测清单 |
| `docs/bugs/README.md` | 症状表 / 索引表更新（复现次数 1→2、状态、修法、锁） |
| `app/src/test/.../HostBudgetRules.kt` | `PortholeEditorHost` 预算同步（+1 import 为本改动） |
| `docs/changes/README.md` | 本报告索引一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 全量 `:app:testDebugUnitTest` | 全绿（含 `HeadingFrameBridgeTest` 5 例、`DualFrameTest` 口径锁、`HostBudgetTest`） | `模拟器已验证`（JVM） |
| 真机（第 2 次复现 → 修复后重测） | 待重测：地球超巡接近（走廊必须限速）+ `landing start` 到 5 m + 起飞 | `未验证` |

## 5. 未决问题

- 出站方向「体固 → 天球」的四元数是否要显式 re-express（本次只切口径标记，不 re-express），
  留到真机起飞段观测后再定。
- ADR-0015 正文「`A` = 船体 → 天球」仍未加贴地带例外条款（与上一份报告同一条未决问题）。

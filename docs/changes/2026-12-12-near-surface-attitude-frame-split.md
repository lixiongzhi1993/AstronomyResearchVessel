# 修改报告：贴地带姿态口径分叉（位移 / 逃逸锥必须跟画面同源）

- 日期：2026-12-12
- 触发：用户反馈「贴地低头加速，星尘方向对、地面却在后退」（[BUG-0375](../bugs/BUG-0375-near-surface-flight-heading-frame-inversion.md)）
- 影响面：设计（`landing-and-terrain.md` §4.1.1）· 代码（`navigation` / `tablet` / `surface`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计补写 | 只有 ADR-0015 写着「`A` = 船体 → 天球」，贴地带没有例外条款 | §4.1.1 明确：贴地带 `A` = **船体 → 天体固定系**，并列出"谁需要哪个系的方向"表 | 实现自 BUG-0148 起就按体固摆几何；设计缺这句导致位移链漏了分叉 |
| 2 | 设计补写 | 无"船头消费者"清单 | 位移 / 走廊限速 / 逃逸锥 / 星尘 / 姿态回读五类，各自写清用哪个系 | 同一族缺陷两次复现（BUG-0148、BUG-0375） |
| 3 | 新增约定 | 各处自己判"要不要换算" | 唯一入口 `HeadingFrameBridge`（纯函数），宿主侧经 `SurfaceHeadingFrameHost` | 只在组合根选模式，禁止散落 `if` |
| 4 | 判据 | 只能人眼看"地面在不在后退" | `船头 · 外法线` 必须等于姿态正弦（低头 60° ⇒ −0.863），探针 `NAV-FRAME` 每 0.5 s | 让这条口径可断言、可回归 |

## 2. 每条变更的展开

### 2.1 贴地带 `A` 的语义写进设计（§4.1.1）

- **原来的设计**：`docs/architecture/ADR-0015-delta-sky-rotation-split.md` 定义
  `A = shipAttitude` 为「船体 → 天球」，且写"**没人写** `A`"；`docs/design/landing-and-terrain.md` §4.1.0
  只讲"上下是导航概念"，没有一句说贴地带的 `A` 落在哪个系。
- **新的设计**：贴地带（T3 地形 rig 在画，判据 `terrainSurfaceRigBodyLabel != null`）里，
  地形 / 大气穹顶 / 太阳盘都由 `R = A⁻¹` 直接摆进天体固定系几何 ⇒ `A` 是**船体 → 天体固定系**。
  ADR-0015 的"船体 → 天球"只在非贴地带成立。设计新增 §4.1.1 给出"谁需要哪个系的方向"表与可断言判据。
- **为什么改**：不是新决策，是把**已经跑在产品里的口径**写下来。缺这句的代价是 2026-12-11
  位移积分多转一层，低头推杆把船推上高轨（21 km → 553 km），而画面回读一切正常。
- **影响**：`docs/design/landing-and-terrain.md` 新增 §4.1.1；`BUG-0375` 记录据此判定为"设计已覆盖的语义、实现漏用"。
- **没覆盖的**：贴地带其余 `A` 消费者（目标锁定 / 跃迁对准 / 导航球 / HUD 指向）**未逐条审计**，
  设计表里按"应与星尘同源（直接用 `A`）"登记，但没有逐个验证用例。

### 2.2 唯一换算入口

- **原来的设计**：换算函数存在（`SystemSkyFromCruise.localDirectionOf`），但没有"什么时候不该用它"的规定。
- **新的设计**：`navigation/HeadingFrameBridge.localHeadingOf / stageDirectionOfLocal` 是**唯一**入口，
  参数 `attitudeInBodyFrame` 决定走直通还是星向映射；调用方不得自己判断系。
- **为什么改**：BUG-0018（逃逸锥各算一次）、BUG-0148 §10.4、BUG-0375 三次都是"某条链自己算了一遍"。
- **影响**：`tablet/PortholeEditorHost.kt` 的 `advanceSystemCruise` 与 `escapeCone` 段改为经
  `SurfaceHeadingFrameHost` 调用；`surface/SurfaceProximity.escapeConeDotFromSkyHeading` 加 KDoc 限定适用范围。
- **没覆盖的**：`escapeConeDotFromSkyHeading` 未删除（可能仍有飞行态调用方）；审计后再决定去留。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/landing-and-terrain.md` | 新增 §4.1.1（贴地带 `A` 口径 + 消费者表 + 判据） |
| `docs/bugs/BUG-0375-*.md` | 新建缺陷记录 |
| `docs/bugs/README.md` | 症状表 / 索引表各加一行 |
| `docs/changes/README.md` | 本报告索引一行 |
| `docs/index/files.md` / `modules.md` | 索引结账（新文件 3 个） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 全量 `:app:testDebugUnitTest` | 771 个测试类全绿，含 `HeadingFrameBridgeTest` 5 例与 `HostBudgetTest` 2 例 | `模拟器已验证` |
| 模拟器探针 `NAV-FRAME`（重构后） | `口径=地形态 船头·外法线=−0.863 换算俯仰=−59.7° 另一种口径·外法线=+0.959` | `模拟器已验证` |
| 模拟器高度趋势（重构后） | `surface attitude 0 -60 0` + `lever 0.55`：266.5 → 225.0 km 单调下降，之后持续降到离地 100 m 地板停住、无回升；贴地时 `锥=否` | `模拟器已验证` |
| 真机 | 未跑 | `未验证` |

## 5. 未决问题

- 贴地带 `A` 的其它消费者（目标锁定 / 跃迁对准 / 导航球）是否需要桥接：**未审计**，
  按 §4.1.1 表登记为"应同源"，等下一次动这几条链时逐条核对并补用例。
- ADR-0015 正文是否要加一句"贴地带例外，见 design §4.1.1"：本轮只在设计侧补写，
  ADR 仍写着"船体 → 天球"；两份文档的措辞冲突需要一次专门的 ADR 修订（本轮未做，避免一条 ADR 改两处口径）。

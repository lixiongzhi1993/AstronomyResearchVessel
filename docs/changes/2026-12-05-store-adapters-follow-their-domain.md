# 修改报告：存档适配器跟着被存的数据走（R7 拆 `platform` 分层倒置）

- 日期：2026-12-05
- 触发：自查（[`docs/review/code-review-2026-12-05.md`](../review/code-review-2026-12-05.md) §1 R7 / §3.3）
- 影响面：结构（`platform` / `autopilot` / `flight` / `window`）；需求与行为不变

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 结构 | `platform/RoutePlanStore.kt` **import `autopilot.RouteDraft` / `RoutePlan`** | 文件移到 `autopilot/RoutePlanStore.kt`，不再跨包 import 领域模型 | 审查 R7；`modular-decoupling.mdc` §一（依赖只能向下） |
| 2 | 结构 | `platform/FlightSaveStore.kt` **import `flight.FlightSave` / `FlightSaveCodec`** | 移到 `flight/FlightSaveStore.kt` | 同上 |
| 3 | 结构 | `platform/PortholeStore.kt` **import `window.session.PortholeRegistryCodec` / `PortholeSnapshot`** | 移到 `window/session/PortholeStore.kt` | 同上 |
| 4 | 规则 | 三条 `platform → autopilot / flight / window` 在 `LayeringRules.frozenEdges`（冻结债务） | 从债务表销账，改为 `forbiddenEdges` 硬禁止（新增会当场红） | `LayeringRules` 的"修好必须销账"纪律 |
| 5 | 调用点 | `PortholeEditorHost` import 三个 `platform.*Store` | 改 import 到各自领域包，其余一行未改 | 组合根本来就同时认识这些领域 |

## 2. 每条变更的展开

### 2.1 口径：适配器跟着被存的数据走

- **原来的设计**：`platform` 是"最低层 / 平台适配"，所有持久化 IO 都放这里。
  于是 `platform/RoutePlanStore.kt:5-6` 直接 `import com.spacetraveler.autopilot.*`。
- **新的设计**：持久化适配器**跟着它序列化的模型走** —— 谁定义存档格式（版本行、字段顺序、
  "坏一份就整份作废"的判据），谁拥有它的 IO 类：

  | 存档 | 格式定义者 | 适配器新位置 |
  | --- | --- | --- |
  | 航线草稿 | `autopilot.RouteDraft.decode` / `RoutePlan.encode` | `autopilot/RoutePlanStore.kt` |
  | 飞行存档 | `flight.FlightSaveCodec` | `flight/FlightSaveStore.kt` |
  | 舷窗布置 | `window.session.PortholeRegistryCodec` | `window/session/PortholeStore.kt` |

- **为什么改**：`modular-decoupling.mdc` §一 的依赖方向是 `表现层 → 领域能力 → 平台适配`。
  最低层反过来认识三个领域包，等于把三个领域的存档契约钉死在"谁都能改"的位置；
  更实际的问题是这条边**不会自己消失**——只要有人在 `platform` 里加一行 `import`，
  就没有任何机制会拦住。
- **先例**：仓库里本来就有正确形态 —— `starmap/StarMapNavStore.kt` 一直是"存档跟领域走"，
  所以 R7 不是发明新架构，而是把三个旧文件对齐到既有做法。
- **影响**：`PortholeEditorHost` 的三处 import；`LayeringRules` 两条表；`platform` 对项目内
  领域的直边归零（只剩 `math` 这个叶子包）。

### 2.2 不变式（可断言）

> `platform` 包内任何 `.kt` 文件都不得 `import com.spacetraveler.{autopilot,flight,window}`。

回归锁：`LayeringContractTest.禁止方向一条都不许出现`（规则在 `LayeringRules.forbiddenEdges`）。
注入验证见 §4。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/review/code-review-2026-12-05.md`](../review/code-review-2026-12-05.md) | §1 表 R7 标 ✅ 已修复（含口径与剩余项）；§3.3 补"已修复"小节、新路径表与"仍未做的部分"；§六 第 6 条销账 |
| [`docs/index/files.md`](../index/files.md) | 三条文件行改路径，探针补 `R7 适配器跟着数据走` |
| [`docs/index/modules.md`](../index/modules.md) | "全局位置与存档"与"舷窗布置存档"两条里的文件路径 |
| [`docs/design/porthole-editor.md`](../design/porthole-editor.md) | 模块树：`PortholeStore` 从 `platform/` 移到 `session/` |
| [`docs/requirements/index.md`](../requirements/index.md) | 缺口 #4 条目里的实现路径 |

历史记录（`docs/changes/2026-11-23-*`、`docs/handover/*`、`docs/plans/*`、
`docs/review/module-gap-audit-2026-11-22.md`）保留旧路径 —— 按 `glossary.mdc`，
历史变更报告可保留旧名，改它反而会让当时的证据失真。

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 编译 | `:app:compileDebugKotlin` 通过 | `模拟器已验证`（编译） |
| 分层契约 | `:app:testDebugUnitTest --tests "com.spacetraveler.architecture.*"` 8 例全过 | `模拟器已验证`（单测） |
| 负向注入 | `platform/VectorBridge.kt` 加 `import com.spacetraveler.flight.FlightSave` ⇒ `LayeringContractTest` 报 `platform → flight：platform/VectorBridge.kt（import com.spacetraveler.flight.FlightSave）`，撤销后复绿 | `模拟器已验证`（单测） |
| 全量单测 | 580 套 / 5 469 例 / 0 失败 | `模拟器已验证`（单测） |
| 模拟器 · 存档三份仍可恢复 | 改一份存档（`porthole move 1 0.1 0.1` + `route add 火星`）→ `force-stop` 冷启 → 读回：`PORTHOLE-SAVE: 读到布置 1 扇 下一id=2` / `PORTHOLE-RESTORE: 已恢复 1 扇 …`（重心 `(-0.207,0.067)m` = 移动后的值）、`ROUTE-SAVE: 恢复航线草稿 1 个航点`（`1.火星(LAND)`）、`SAVE: 已恢复 … 系内=(0.543747,0.000017,0.839292)AU 停靠=是` + `LANDING: 停靠状态已恢复`。`status` 的 `船位` / `船头` / `离地=地球:离面 5 m` 与重启前逐项一致 | `模拟器已验证` |

**未验证的部分**：真机（本轮只有模拟器）；`platform` 作为"技术层抽屉"的拆分
（`SpatialApplication → mainApp` / `debug.perf`）**本报告不做**，归属 R1/R2。

## 5. 未决问题

- `platform` 里仍留 `SpatialApplication`（Application 入口）与 `PerfTrace` / `DeviceStatusMonitor`
  （观测）。它们不是"领域模型存档"，不构成 R7 那条倒置；入口在最低层是 R1/R2 的问题
  （组合根与入口的位置）。
- 三个 `*Store` 的 IO 骨架（`runCatching` + `commit()` + "坏存档不抛异常"）现在有 4 份近似实现
  （含 `starmap/StarMapNavStore`、`platform/CabinLayoutStore`）。**本轮不抽公共基类**：
  按 `modular-decoupling.mdc` §六"只为已经出现的第二个实现抽接口"，这属于可以等的一致性
  问题，而不是本轮的分层缺陷；真要抽，抽的是 `TextSlotStore`（只认字符串），另立条目。

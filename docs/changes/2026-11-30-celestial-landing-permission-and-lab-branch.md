# 修改报告：天体登陆许可开关 + 天体研发分支（`labs/celestial-lab`）

- 日期：2026-11-30
- 触发：负责人指令（"当前登陆效果验收的天体只有类地行星"；天体登陆与外观研发要拉分支并行推进）
- 影响面：需求 · 设计（`landing-and-terrain.md` §3.1）· 代码（`planet` / `universe` / `tablet` / `autopilot`）· 工程结构（`labs/`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求 · 登陆范围 | 所有天体都可接近 / 降落（气巨、恒星、黑洞都走平坦伪场，5 m 可停靠） | **主分支只开放类地行星**；其余类别由 `lab/celestial-lab` 分支继续研发 | 负责人 2026-11-30：已验收登陆的只有类地行星 |
| 2 | 设计 · 新增口径 | 无"登陆许可"这一层 | `planet/LandingPermission`（代码常量集合），设计写进 `landing-and-terrain.md` §3.1 | 同上 |
| 3 | 代码 · 近域闸 | `advanceSurfaceShellBand` 对所有天体一律判分带 | 闸在最前面：类别未开放 ⇒ `dropSurfaceOwnership` 并 return，**不接管 T2/T3** | 口径选"连 T2 近域一起挡"（负责人 2026-11-30） |
| 4 | 代码 · 降落入口 | `requestLanding()` 只判读数 / 地形 / 导航目标 | 追加 `BODY_NOT_PERMITTED`（`Rejected`，不重试），三态语义不变 | 入口只有一个，拒绝原因原样传出（审查 #14 的既有口径） |
| 5 | 代码 · 出舱 | 气巨在 T2 接管 + 停靠 + 眼高 ≤ 50 m 时写交接单 | 不变；**近域不接管 ⇒ 交接单不会产生** ⇒ `EgressGate` 自然拒绝 | 单一闸门，不新增第二处判断 |
| 6 | 工程 · 分支形态 | 只有一个工作树 + `feature/tiered-rendering` | `labs/celestial-lab` 是 `lab/celestial-lab` 分支的 **git worktree**，`/labs/` 不入主分支索引 | 分支要能"完全沿用当前项目代码 + 模拟器验证路径" |
| 7 | 工程 · 分支规范 | 无 | 新增 `docs/labs/celestial-lab-branch-spec.md`（同步、验收、集成、禁止项） | 负责人要求"编写一套分支开发规范" |

## 2. 每条变更的展开

### 2.1 开关为什么放在 `planet/LandingPermission`，而不是 `DebugSwitches`

- **原来的设计**：没有"能不能落这一类天体"的概念。`LandingVisualProfiles` 给每类天体一个视觉档，
  `landingTargetTerrainOf` 对非岩质返回 `TerrainHeightField.flat`，于是气巨 / 恒星 / 黑洞都恒 `READY`，
  能一路降到 5 m 并写出舱交接单。
- **新的设计**：一个纯 Kotlin 对象，只有一个集合：

  ```kotlin
  object LandingPermission {
      val enabled: Set<LandingBodyClass> = setOf(LandingBodyClass.TERRESTRIAL)
      fun allows(bodyClass: LandingBodyClass): Boolean = bodyClass in enabled
  }
  ```

  类别枚举只有五项（`TERRESTRIAL` / `GAS_GIANT` / `ICE_GIANT` / `STAR` / `BLACK_HOLE`），
  与"近域画面 + 接触面"的形态一一对应，不按叙事分型增长。
- **为什么不进 `DebugSwitches`**：那个文件的定义是"调试观感、玩家/调试者当场可改"。本开关是
  **产品能力边界**，改了会改变"哪些天体能落"，必须走代码评审与集成流程；放进调试开关等于
  留了一条绕过验收的运行时后门。
- **影响**：主分支静默关闭四类天体的近域与降落；代码里没有任何 `if (kind == ...)` 分支增长。

### 2.2 近域闸放在 `advanceSurfaceShellBand` 的最前面

- **原来的设计**：`advanceSurfaceShellBand` 先算 `widestGeometryOf`，再按半角判 T2 接管；
  气巨额外判"云顶之上不进 T2"（`P2-B10`）。
- **新的设计**：在拿到 `gravity` 之后立刻判类别，未开放就撤所有权并 return。
  只在**真的占着画面**时调 `dropSurfaceOwnership`（它会 reset 地形 rig，逐帧调等于每帧一次 teardown）。
- **为什么不是"不画 painter"**：不接管窗面但保留地形槽 / 出舱交接单，会留下"半接管"状态；
  而"进不进带"本来就是产品口径，应该只有一处判。
- **副作用（已知）**：船仍可以飞到非开放天体的球外档以内（近域画面不接管，只剩球面代理）。
  本轮**没有**加"硬性拦在 T2 入口角"的飞行限制，见 §5 未决。

### 2.3 降落入口的第三态复用

- **原来的设计**：`LandingRejectReason` 有五个值，`Rejected` 表示"这一趟就是落不下去"。
- **新的设计**：新增 `BODY_NOT_PERMITTED("这一类天体的登陆尚未开放")`，在 `requestLandingInternal`
  里紧跟"已停靠"之后判。语义与 `TARGET_HAS_NO_TERRAIN` 同类（下一帧重试无意义），
  所以自动驾驶 `RouteDirector` 会在收到 `Rejected` 后结束该航点，不需要额外改。
- **为什么用 `Rejected` 而不是 `Retryable`**：许可不会因为多等一帧而变；用 `Retryable` 会让
  航线一直重试到超时，现场读起来像"卡住了"。

### 2.4 分支形态：worktree，不是独立仓库

- 仓库里已有的 `pre_dev_*` 子项目是**独立 git 仓库**（放在 `E:\pico\labs\`，代码不入父仓库）。
  本次要的是"**完全沿用当前项目代码**"的分支，所以用 `git worktree`：
  `labs/celestial-lab` 检出 `lab/celestial-lab` 分支，与主分支共享对象库，合并回主分支是一次 merge。
- 代价：`labs/` 必须加入主分支 `.gitignore`（worktree 是同一仓库的第二个工作树，不是待入库内容）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/landing-and-terrain.md` §3.1 | 新增"登陆许可"口径表（唯一开关、四类关闭行为、集成方式） |
| `docs/labs/celestial-lab-branch-spec.md` | 新建：分支开发规范（同步 / 验收 / 集成 / 禁止项） |
| `docs/glossary.md` | 新增词条「登陆许可」 |
| `docs/requirements/notes-2026-11-30.md` | 记入负责人本轮需求原文与判定 |
| `docs/changes/README.md` | 本报告索引行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:compileDebugKotlin` | 通过 | JVM 已验证 |
| `LandingPermissionTest`（4 例：只开类地 / 四类拒绝 / 映射 / 读数） | 通过 | JVM 已验证 |
| `:app:testDebugUnitTest` 全量 | 见本轮交接文档 | JVM 已验证 |
| 模拟器：飞近气巨 / 恒星，确认不接管近域、降落被拒 | 本轮**未跑** | 未验证 |

## 5. 未覆盖的 / 未决

- **未覆盖**：非开放天体仍允许物理上飞得很近（只挡画面接管与降落，没挡接近）。
  如果要"硬性保持在球外档"，需要在 `applyProximity` 里加一道按 `T1_T2_BOUNDARY_DEG` 的距离保持，
  那会改变飞行手感与既有接近测试，需单独拍板。
- **未覆盖**：出舱拒绝文案仍是 `BLOCKED_TERRAIN` 的通用文案（与本轮之前一致）。
- **未决**：lab 分支的代码与主分支并行演化时的冲突处理，按
  `docs/labs/celestial-lab-branch-spec.md` §4 的"上游优先、单类集成"执行，尚未实战验证。

## 6. 没覆盖的为什么可以没有

- **未做飞行硬拦**：本轮目标是"主分支不再把未验收的近域画面当可用功能"，画面闸 + 降落入闸
  已经满足；飞行手感改动会同时影响类地行星的接近体验，不该与本次收口混在一起。
- **未做黑名单文案**：拒绝文案只进日志与调试指令，产品路径上（近域不接管）按钮不可达，
  单独做文案没有观测价值。

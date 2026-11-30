# 交接 2026-11-30（第四轮：登陆许可 + 天体研发分支拆分，主分支侧）

> 本轮做的是**分工**：把未验收的天体登陆与外观研发从主分支切出去，主分支只保留类地行星。
> 同一天另有四份交接（[`handoff-2026-11-30.md`](handoff-2026-11-30.md) 传送门、
> [`handoff-2026-11-30-session2.md`](handoff-2026-11-30-session2.md) 起飞退层、
> [`handoff-2026-11-30-blackhole-gasgiant.md`](handoff-2026-11-30-blackhole-gasgiant.md) 黑洞 + 气巨、
> [`handoff-2026-11-30-celestial-lab.md`](handoff-2026-11-30-celestial-lab.md) **lab 分支侧**），与本轮无重叠。
> 本文只服务**主分支继续推进其他功能**。

- 接续入口（先读这三份）：
  - [`docs/changes/2026-11-30-celestial-landing-permission-and-lab-branch.md`](../changes/2026-11-30-celestial-landing-permission-and-lab-branch.md)
  - [`docs/design/landing-and-terrain.md`](../design/landing-and-terrain.md) §3.1
  - [`docs/labs/celestial-lab-branch-spec.md`](../labs/celestial-lab-branch-spec.md)（分支规范；主分支侧只关心 §4 集成流程）

---

## 1. 变更内容

| 文件 | 改了什么 | 为什么 |
| --- | --- | --- |
| `planet/LandingPermission.kt`（新） | 天体类别枚举 `LandingBodyClass`（5 类）+ 唯一开关 `enabled = setOf(TERRESTRIAL)` + `allows` / `classOf` / `describe` | 主分支只开放类地行星；四类天体的研发移到 lab |
| `tablet/PortholeEditorHost.kt` | ① `advanceSurfaceShellBand` 拿到 `gravity` 后立刻判类别，未开放就 `dropSurfaceOwnership` 并 return<br>② `updateLandingAssessment` 增加 `bodyClass` 参数，随 `landingBodyLabel` 同生命周期写 / 清<br>③ `requestLandingInternal` 在"已停靠"之后返回 `Rejected(BODY_NOT_PERMITTED)`<br>④ `applyProximity` 增加 `landingClass` 参数，三个调用点各传一次 | 闸只挂两处（进带 / 降落入口）；出舱交接单随"不接管"自然消失 |
| `autopilot/ShipOperations.kt` | `LandingRejectReason` 新增 `BODY_NOT_PERMITTED("这一类天体的登陆尚未开放")` | 拒绝原因从入口原样传出（审查 #14 的既有口径），不新造布尔 |
| `universe/PlanetLanding.kt` | 新增 `landingClassOf(planet)` / `landingClassOf(systemId, moon)` / `landingClassOfCenter(SkyBodyKind / SystemCenterKind)` | 行星 / 卫星 / 中心天体各一条唯一映射，避免各处 `if (kind == ...)` |
| `tablet/SurfaceBandGeometry.kt` | 新增 `landingBodyClass`（行星 / 卫星 / 中心天体三分支） | 近域闸只需要问一个属性 |
| `app/src/test/.../planet/LandingPermissionTest.kt`（新） | 4 例：只开类地、四类拒绝、类别映射、读数两侧 | 产品口径锁：改错 `Set` 会在这里红 |
| `.gitignore` | 加 `/labs/`（worktree 目录）与 `/tmp_*.py` `/tmp_*.ps1` `/tools/tripo3d/_scratch_*.py` | 前者是第二个工作树；后者是根目录遗留的一次性脚本（与 `/.tmp-*` 同类） |
| `docs/` | 新增 §3.1、修改报告、lab 规范、lab 交接、glossary「登陆许可」、`requirements/index.md` 三行回写、`notes-2026-11-30.md` 第四节 | 见下 §1.1 |

### 1.1 文档落点

- 设计口径：`design/landing-and-terrain.md` **§3.1 登陆许可**（唯一开关、四类关闭后的行为、集成方式）。
- 修改报告：`changes/2026-11-30-celestial-landing-permission-and-lab-branch.md`（含"未覆盖的"与"未决"）。
- 分支规范：`docs/labs/celestial-lab-branch-spec.md`（lab 侧必读全文；主分支侧只需 §4）。
- 需求回写：`requirements/index.md` 第 15 行（仓库布局新增"仓内 worktree"形态）、
  第 37 行（多天体降落观光）、第 50 行（所有天体都可降落 → 加产品口径修正）；
  `requirements/notes-2026-11-30.md` 第四节的"开发人员提出 / Agent 改进 / 已实现未记录"三段。
- 术语：`glossary.md`「登陆许可」一行 + 2026-11-30 状态段。

### 1.2 仓库结构变了（读这段再动手）

```
E:\pico\SpaceTraveler                    主工作树  feature/tiered-rendering  9a1386b
E:\pico\SpaceTraveler\labs\celestial-lab   lab 工作树  lab/celestial-lab      b8f4a09
```

- 两个工作树**共享同一个 `.git`**：`git worktree list` 能看到两行。
- `/labs/` 已在主分支 `.gitignore`（`git check-ignore -v labs/celestial-lab/LAB.md` 命中）。
- 主分支**不读** lab 的代码；lab 的成果由主分支**按类别 merge** 回来（规范 §4.2）。

---

## 2. 开发总结（只写真正跑过的）

| 项 | 结果 | 档位 |
| --- | --- | --- |
| `:app:compileDebugKotlin` | 通过 | JVM 已验证 |
| `LandingPermissionTest`（4 例） | 通过 | JVM 已验证 |
| `:app:testDebugUnitTest` 全量 | `BUILD SUCCESSFUL`，0 失败 | JVM 已验证 |
| `python tools/index/build_index.py --check` | 退出码 0（`files.md` 补 2 行后重生成） | 脚本已验证 |
| `git worktree add` + 主分支 `check-ignore` | 两行工作树、`/labs/` 命中 | 本机已验证 |
| **模拟器：非开放天体不接管 / 降落被拒** | **未跑** | 未验证 |
| 真机 | 未跑 | 未验证 |

> 本轮没有任何画面类结论，所以**没有引用截图**。上一轮的取证图（`.tmp-shots/ggb-*.png`）与本轮无关。

---

## 3. 未完成工作

### 3.1 主分支自己的（可以做）

| # | 事项 | 前置 |
| --- | --- | --- |
| 1 | **模拟器补基线**：飞近气巨 / 恒星，确认日志 `SURFACE-GATE: 不接管近域`、窗面停在球面代理；`landing start` 回 `BODY_NOT_PERMITTED` | 模拟器 + `OPEN_STAGE true` |
| 2 | 决定要不要**飞行硬拦**（非开放天体物理上也保持在球外档）。要做需按 `T1_T2_BOUNDARY_DEG` 加距离保持，会改飞行手感与既有接近测试 | 先拍板 |
| 3 | 气巨 3 km / 20 km 的**人眼 A/B**，确认 `SEA_FOG_NEAR_GAIN = 4.0`（图在 `.tmp-shots/ggb-*.png`） | 人眼 |
| 4 | 冰巨云底 18.4 km 是否要单独增益 | 待第 3 项 |
| 5 | `PlanetSurfaceLite` 在模拟器报 `NO_ENTRY` 的根因（**尚未建档**，所有 GPU 档取证都被它挡着） | 模拟器 + shader 日志 |
| 6 | 出舱拒绝文案仍是通用 `BLOCKED_TERRAIN` | 低优先（产品路径上按钮本来就不可达） |
| 7 | 真机跑黑洞 `HORIZON` 窗面、气巨 `PS_GAS_SEA_FOG_NEAR_GAIN` | 真机 |
| 8 | 常量数值漂移清理（木星 20 km 雾距实际 1 263 m 而文档写 1 289 m；冰巨云底实际 18 319 m 而文档写 18.4 km；冰巨 3 km 雾距实际 3 910 m 而文档表里是木星的 4 014 m）——都在断言容差内，调常量时一起改 | 无 |

> **注意**：第 1 / 3 / 4 / 5 / 7 项都是**天体相关**的。第 1 项属于"主分支闸门的验收"，应留在主分支；
> 第 3 / 4 / 7 是 lab 的研发范围，**不要**在主分支做（规范 §3.2）；第 5 项是平台/工具链问题，
> 两边都要用，建议在主分支查明后同步给 lab。

### 3.2 等 lab 的（主分支只负责集成）

气巨 → 冰巨 → 恒星 / 中子星 / 白矮星 → 黑洞，逐类验收后由 lab 提交"该类可落"的结论，
主分支按规范 §4.2 一次放开一类（改 `enabled` + 改测试期望 + 主分支模拟器复测 + 集成报告）。

---

## 4. 注意事项

1. **`git status` 看到的 `labs/celestial-lab` 不是未跟踪文件**：它是被忽略的工作树目录。
   不要 `git add`、不要为了"清爽"删掉它（删了 lab 分支的检出就没了，`git worktree remove` 才是正确出口）。
2. **shell 的工作目录会被留在 `labs/celestial-lab`**：本轮就踩过一次（后续 `docs/...` 相对路径读到了
   lab 工作树）。每次跨工作树操作前先 `cd E:\pico\SpaceTraveler`，或全部用绝对路径。
3. **两个工作树不要同时跑 Gradle**：用户级缓存共用，会 `Timeout waiting to lock`。
4. **主分支不要引用 lab 的截图当证据**：集成时必须在主分支同机位重跑（规范 §4.2 第 4 步）。
5. 登陆许可**只挡画面接管与降落入口**，不挡飞行：贴近非开放天体时窗外是球面代理，
   这是**预期**，不是"没接上"。
6. 改动 `LandingBodyClass` 枚举会同时影响两边的闸与测试 —— 只改 `enabled`。
7. 取证纪律照旧：`land` 不重建 Stage（KB C93，先 `egress` → `board`）；
   窗面先确认 `porthole side` 是 `Portal=开`；`am start` 带 `OPEN_STAGE true`；
   出舱取证先 `avatar travel` ≥ 15 m 再 `surface world ship off`；判据用窗区读数。

---

## 5. 不要做

- ❌ 在主分支恢复气巨 / 恒星 / 黑洞的登陆或近域（那是 lab 的范围）
- ❌ 把 `labs/` 拷进主分支工作树
- ❌ 一次放开四类天体
- ❌ 改 `LandingBodyClass` 枚举来"临时放行"
- ❌ 把"机制存在"写成"产品可用"（登陆许可就是为了区分这两件事）

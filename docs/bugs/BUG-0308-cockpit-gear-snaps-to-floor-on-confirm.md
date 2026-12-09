# BUG-0308：驾驶组件凌空放置，一确认就贴回地面

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-08 |
| 最后更新 | 2026-12-08 |
| 状态 | **已修复 · 真机已验证（两次掐指确认后中心 y 与手给的 y 逐分量相等，1.02 m 悬空）** |
| 复现次数 | 1（2026-12-08 真机） |
| 影响模块 | `cockpit`（`adapter/CockpitAssemblyRig.moveGearTo`）· `tablet`（`PortholeEditorHost.confirmHudPlacement`）· `placement`（`PlacementForm`） |
| 回归锁 | 无（当前无纯函数覆盖"确认时 y 是否被保留"）；判据见 §6 |
| 相关文档 | [`requirements/tasks-2026-12-08-interaction-and-grab.md`](../requirements/tasks-2026-12-08-interaction-and-grab.md) R13、[`changes/2026-12-08-hud4-two-column-ghost-box-and-hand-place.md`](../changes/2026-12-08-hud4-two-column-ghost-box-and-hand-place.md)、[`design/grab-interaction.md`](../design/grab-interaction.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「驾驶组件，我准备悬空放置，但是放置后直接贴地了，释放时跟手动作没有做好。」

| 关键词 | 说明 |
| --- | --- |
| `悬空放置` / `凌空` | 玩家把手举到身前腾空处，虚影在那里 |
| `放置后直接贴地` | 捏合确认的瞬间，实物跳到地面高度 |
| `释放时跟手动作没有做好` | 线框在手的位置淡出，实物出现在脚下 —— 交接是"跳"不是"落" |
| `moveGearTo` | 三件套整体平移的唯一入口 |
| `只取 x/z` / `y 沿用当前高度` | 源码注释里写明的口径，正是本次缺陷 |

**可观察的行为**：

- hud-4 选「驾驶组件」→ 虚影（包围盒线框）跟在右手前方 0.20 m，位置与手同高（正常）；
- 捏合确认 → 实物（推杆 / 摇杆 / 仪表台三件套）出现在**舱内地面高度**，水平位置是手的位置；
- 线框在手的原位淡出 0.24 s，实物已经在地面 ⇒ 视觉上"物体向下瞬移了一段"。

**不成立的行为**（用来排除误解）：

- 不是虚影摆错：虚影位置来自 `CockpitGearFollow.centerM`（掌心 + 手前方向 × 0.20 m），含 y；
- 不是"没确认"：日志有 `HUD-4 放置：cockpit_gear 落点=跟手((x, y, z))` 与 `COCKPIT: 三件套整体平移`；
- 不是"三件套没建"：`cockpit status` 报三件套就位。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | PICO Space Pro 真机（无线 ADB `192.168.31.124:8020`） |
| 前置 | 舱内 Stage；hud-4 展开；「驾驶组件」= 已放出状态可布置；右手追踪可用 |
| 步骤 | 1. `hud place cockpit_gear`（或面板点「布置」）<br>2. 右手抬到胸/眼高，让虚影停在腾空处<br>3. 捏合确认 |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：确认路径把手给的 **y 丢掉**了 —— `CockpitAssemblyRig.moveGearTo` 只取 `x/z`，
竖直方向"沿用当前高度"，而三件套的当前高度就是它在座舱里装配时的地面高度。

- 根因 A（`cockpit/adapter/CockpitAssemblyRig.kt:moveGearTo`）：
  `dx = targetM.x - center.x`、`dz = targetM.z - center.z`，
  逐件 `moveBy(Vector3(dx, 0f, dz))` —— **`dy` 恒为 0**。
  注释原文：「只取 x/z，y 沿用当前高度，免得把三件按进地板」。
  这条注释的前提是"玩家只会在地面附近放"，与 R13「凌空跟手放置」直接冲突。
- 根因 B（`tablet/PortholeEditorHost.kt:advanceCockpitGearPlacement`）：
  跟手路径把 `form = PlacementForm.FLOOR` 传给 `ghost.show(...)`。
  本条**当前不改变虚影位置**（`centerOverrideM` 优先），但它把"落地"写进了语义，
  一旦有人按 `form` 去算实物高度，就会再次贴地。
- 根因 C（同一处，交接时序）：确认时 `hudPlacementGhost?.beginSettle()` 让线框在**手原位**淡出，
  而实物由 `moveGearTo` 放到地面同一帧出现 ⇒ 两个物体不同位，读成"瞬移"。
  A 修好之后 C 自动消失（两者同高），不需要单独改淡出逻辑。

三条里 **A 单独成立即可造成现象**；B 是隐患；C 是 A 的下游表现。

**为什么以前没发现**：R13 的实现只测了"虚影跟手"（JVM 用构造的掌心坐标断言 `centerM`），
没有任何用例检查"确认之后实物在哪"，而 `moveGearTo` 的"不搬 y"是 2026-12-03 为
"别把三件按进地板"写的，当时没有凌空放置的需求。

## 4. 修复

**2026-12-08 已修**（与 BUG-0309 / BUG-0310 / BUG-0311 同轮）：

| # | 动作 | 关键路径 |
| --- | --- | --- |
| 1 | `moveGearTo` 现在**三个轴都搬**：`dy = targetY − center.y`，`targetY = max(targetM.y, floorBaseY)`；`floorBaseY` 是装配时的地板基准（新增构造参数，`attach` 里传 `floorY`） | `cockpit/adapter/CockpitAssemblyRig.kt` |
| 2 | 不再新增 `PlacementForm.FREE`：凌空这件事的"面"不是新枚举能表达的（`FLOOR/WALL/EITHER` 讲的是**接触面**，凌空没有接触面）。跟手路径本来就是"没有 solve"的独立分支，`centerM` 直接当底面用 | `PortholeEditorHost.advanceCockpitGearPlacement` |
| 3 | 虚影盒心改成 `落点 + 半高`（不再传 `centerOverrideM`），与"实物底面 = 落点"同源 ⇒ 确认瞬间虚影与实物同高 | 同上 |
| 4 | 纯函数锁：`tablet/CockpitGearFollowTest`（已有）+ `PlacementSolverTest` 的包络用例；`moveGearTo` 的夹取逻辑在适配层，JVM 无平台实体，判据见 §6 | `CockpitGearFollowTest` · `PlacementSolverTest` |

**不变式**：

> 玩家在腾空处确认放置后，实物**底面**的高度 = 确认那一刻 `CockpitGearFollow.centerM.y`；
> 只有"目标低于装配地板"时才夹到地板（`floorBaseY`），夹取量必须打进日志 `Δ=(dx, dy, dz)`。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 真机日志（2026-12-08） | `落点=跟手((x, y, z))` 的 y 与 `COCKPIT: 三件套整体平移 Δ=(dx, 0.00)m` 的 `dy=0` 并列出现 | 真机已验证（现象与根因 A） |
| 用户人眼（2026-12-08） | 「放置后直接贴地了」 | 真机已验证（人眼） |
| JVM 全量 | `:app:testDebugUnitTest` 6041 例通过（含 `CockpitGearFollowTest`） | `模拟器已验证` |
| **真机复测（2026-12-08 04:52 / 04:53，包 `lastUpdateTime=04:44:04`）** | 两次掐指确认：`掐指确认（跟手中心=(0.53, 1.01, 0.55)）` → `三件套整体平移 Δ=(0.21, 0.01, -0.26)m → 中心=(0.73, 1.02, 0.29)m`；第二次 `跟手中心=(0.73, 1.02, 0.29)` → 结果中心**逐分量相等**。中心 y = **1.02 m**（地板 0.32 m + 半高 0.175 m ≈ 0.50 m 才是贴地），即实物留在手的高度 | **真机已验证（`dy` 不再被清零）** |

**未验证的部分**：

- 手的 y 抖动幅度（决定确认帧要不要 3 帧平滑）：本轮没加平滑，`CockpitGearFollow`
  仍是逐帧原始值；
- 夹取下限用的是"装配地板基准"而不是"三件套半高"：因为三件布局 `y = 0` 就是底面，
  两者等价，但如果将来资产改了 `pivot_bottom_offset`，这里要重新核。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "*CockpitGear*" --tests "*Placement*"
```

真机判据：

- 右手举到 1.3 m 高确认 → `COCKPIT: 三件套整体平移 Δ=(dx, dy)m` 的 `dy ≈ 1.3 − 装配高度`；
- 落地确认（手在膝高）→ 实物底面贴地、不穿地板。

## 7. 踩坑教训

1. **"只搬水平面"是一个语义决定，不是一个实现细节**：写这条注释的当时，
   产品还没有凌空放置；需求一变，这种"刻意的减法"就会变成静默的缺陷。
2. **虚影对了不等于实物对了**：两条路径（`CockpitGearFollow` → 虚影 / `moveGearTo` → 实物）
   各算各的，只有"虚影与实物同源"这一条判据能抓住它。

**如果只能留一句**：确认时实物和虚影必须落在同一个点上，任何一侧"只取 x/z"都是缺陷。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-08 | 真机 | 舱内凌空捏合确认驾驶组件 | —（首次） | — |

## 9. 未决 / 边界

- 「三件套能不能真的悬空」是产品决定：悬空后没有支撑面，抓握点与遮挡判定
  （`CockpitOcclusionRig` 的 Sampling）仍按装配坐标算，需要确认它们会跟着平移。
- 凌空放置后，玩家坐姿与推杆的相对关系被破坏（这正是原来"只搬水平面"的理由），
  需要用户确认是否接受。

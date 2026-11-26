# BUG-0211：停靠和起飞时，`landing status` 报「下降中=true」

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-27 |
| 最后更新 | 2026-11-27 |
| 状态 | **已修复 · 模拟器已验证** |
| 复现次数 | **1** |
| 影响模块 | `tablet`（`PortholeEditorHost` 的调试读数）、`surface`（只读使用其相位） |
| 回归锁 | `SurfaceApproachTest` 相位判定（既有）+ 人工判据（下表） |
| 相关文档 | [`docs/review/loop1-audit-2026-11-27.md`](../review/loop1-audit-2026-11-27.md) B1 |

## 1. 现象

| 关键词 | 说明 |
| --- | --- |
| `下降中=true` | `landing status` / `landing disk` 的读数 |
| `DOCKED` / `TAKEOFF` | 同一行里同时出现的相位 |
| 停靠 / 落地停住 / 起飞 | 玩家会说的词 |

**可观察的行为**：

- `landing start` 走完到 `5.000m DOCKED` 之后，`landing status` 仍打印 `下降中=true`。
- `landing takeoff` 进入 `TAKEOFF` 之后，同样打印 `下降中=true`。

**不成立的行为**：

- 不是状态机真的在下降：`phase` 读数正确（`DOCKED` / `TAKEOFF`），高度也不再变化。
- 不是遥测其它字段错：`接地` / `起降` 两栏都正常。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 6.2.1，Stage 混合模式 |
| 前置 | 任意行星系，`land 150` 摆到 150 m |
| 步骤 | 1. `landing start`；2. 等到 `DOCKED`；3. `landing status`；4. `landing takeoff`；5. `landing status` |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：读数用的 `landingDescentActive` 是"这一趟进近是否还活着"（`phase != IDLE`），
不是"此刻是否正在下降"。

- 根因（`tablet/PortholeEditorHost.kt:landingModeStatusLine` / `landingDiskStatusLine`）：
  `SurfaceApproach.isActive` 定义为 `phase != SurfacePhase.IDLE`，`DOCKED` 与 `TAKEOFF` 都算"活着"。
  对内部闸门（禁用按钮、禁止重入）这是对的；对**文字读数**就是错的。

**为什么以前没发现**：调试读数没有单测，而 `DOCKED` / `TAKEOFF` 两行的 `相位=` 是对的，
人眼容易只看相位不看 `下降中=`。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增只读派生 `landingDescendingNow`＝`phase == APPROACH || phase == DESCENT`，两行读数改用它 | `PortholeEditorHost.kt` |
| 2 | `landingDescentActive`（`isActive`）**保持不变**，继续服务内部闸门 | 同上 |

**不变式**：

> `下降中=true` ⇔ `phase ∈ {APPROACH, DESCENT}`。`DOCKED` / `TAKEOFF` / `IDLE` 一律 `false`。
> 内部闸门语义（是否还在这一趟进近里）不得为了读数而改。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器 · 150 m 起降 | `DESCENT` → `下降中=true`；`5.000m DOCKED` → `下降中=false`；`TAKEOFF` → `下降中=false` | 模拟器已验证 |
| 全量单测 | 4 152 例 / 0 失败 | JVM 已验证 |

**未验证的部分**：真机读数（纯字符串，风险低）。

## 6. 复测清单

- 进 Stage 后 `land 150` → `landing start` → 每 2 s `landing status`：高度递减期间必须 `true`，落地后必须 `false`。
- `landing takeoff` 后立刻 `landing status`：必须 `false`。

## 7. 踩坑教训

1. **一个布尔量服务两种用途时，迟早有一边读错**。生命周期判断（是否还在这一趟）与瞬时状态（是否正在下降）要分开命名。
2. 读数 bug 也要有判据；"相位对就行"会放过它。

**如果只能留一句**：布尔量的名字必须说出它回答哪个问题，`isActive` 回答不了"是否正在下降"。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-27 | 模拟器 | 停靠后 / 起飞中读 `landing status` | —（首次） | — |

## 9. 未决 / 边界

- 无。

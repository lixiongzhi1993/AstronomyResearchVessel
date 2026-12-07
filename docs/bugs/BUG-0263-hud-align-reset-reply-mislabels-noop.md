# BUG-0263：HUD「对齐 / 重置」在已是目标状态时被回执成「被拒绝（相位 X）」

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-04 |
| 最后更新 | 2026-12-04 |
| 状态 | **已修复 · 模拟器已验证**（「导航中 / 过渡中」分支 `未验证`） |
| 复现次数 | 1 |
| 影响模块 | `starmap/immersive/adapter`（`ImmersiveStarMapHost.alignmentReply`） |
| 回归锁 | 无 JVM 锁（文案只在宿主回执里）；判据 = `chart click` / `chart align` / `chart reset` 回执文本 |
| 相关文档 | `docs/design/immersive-star-map.md` §10、BUG-0261 / BUG-0262 |

## 1. 现象（关键词优先）

> 观察者：本轮 HUD 指向验收时的调试回执

| 关键词 | 说明 |
| --- | --- |
| `被拒绝（相位 SHELL）` | 实际回执原文 |
| `chart click` / `重置星图` / `星图对齐` | 触发路径 |
| `boolReply` | 出问题的函数 |

**可观察的行为**：星图已经在初始状态（`相位=SHELL 平移=(0,0,0) 选中=无`）时，
指向 HUD 的「重置星图」或「星图对齐」按钮并点击，回执是
`重置星图 被拒绝（相位 SHELL）`。

**不成立的行为**（用来排除误解）：

- 不是点错了按钮：同一条 `chart status` 里 `指向=u=0.75 v=0.09 钮「重置星图」`；
- 不是相位不允许：`ImmersiveChartSession.align()` / `reset()` 对 `SHELL` **都有分支**，
  唯一的前置条件是 `interactionEnabled`（导航中 / 过渡中才拒绝）；
- 不是链路断了：点击确实路由到了 `performHudAction`（换按钮会换名字）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（PICO Emulator 6.2.1） |
| 前置 | 沉浸星图，`相位=SHELL` 且 `平移=(0,0,0)`（冷启动就是） |
| 步骤 | 1. `chart ray 15 13` → 指向「重置星图」；2. `chart click` |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：`Bool` 返回值的三种含义（做成了 / 相位不允许 / 已经是目标状态）被压成了一个
`false`，回执把**所有** `false` 都解释成"相位不允许"。

- `ImmersiveChartSession.reset()`：`pose == target` 时返回 `false`（**已经是初始状态**）；
- `ImmersiveChartSession.align()`：`SHELL` 下只清 `panM` / `squeezeProgressM`，
  这些本来就是零时返回 `false`（**已经对齐**）；
- `ImmersiveStarMapHost.boolReply(label, accepted)`：
  `false` → `"$label 被拒绝（相位 ${session.state.phase}）"`。

**为什么以前没发现**：两条指令在调试里通常用在"已经动过"的状态下（展开后、拖动后），
那时 `false` 确实等于相位拒绝；冷启动直接点按钮是第一次。

**危害**：下一次排查会照着回执得出"`align` 在 `SHELL` 被相位拒绝"的**错误结论**，
进而去改状态机（本来是对的）。

## 4. 修复（2026-12-04 已实施）

`ImmersiveStarMapHost` 新增专用回执，把三种含义拆开：

```kotlin
/**
 * 「对齐 / 重置」这类**没有相位门槛、只有 no-op** 的动作专用回执（BUG-0263）。
 *
 * 与 [boolReply] 的区别：那边的 `false` 通常确实是相位 / 前置条件不满足；
 * 这两个动作在目标状态上返回 `false` 的含义是「无事可做」，不是「被拒绝」。
 */
private fun alignmentReply(label: String, changed: Boolean): String = when {
    changed -> "$label 完成"
    !session.interactionEnabled -> "$label 被拒绝（导航中 / 过渡中，星图不可操作）"
    else -> "$label 无变化（已经处于该状态）"
}
```

四个出口全部改调它（`boolReply` 保留给其它真有相位门槛的动作）：

| 出口 | 原来 | 现在 |
| --- | --- | --- |
| `chart align` / HUD `ALIGN_CHART` | `boolReply("星图对齐", …)` | `alignmentReply("星图对齐", …)` |
| `chart reset` / HUD `RESET_CHART` | `boolReply("重置星图", …)` | `alignmentReply("重置星图", …)` |

**不变式**：`false` 的回执必须说清是「不可操作」还是「无变化」，不能只说相位。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器 `chart click`（修前） | 复现：`重置星图 被拒绝（相位 SHELL）`，同时 `chart status` 显示 `平移=(0.00,0.00,0.00)` | `模拟器已验证` |
| 模拟器 冷启动 SHELL + 平移 0 → 点「重置星图」 | `chart ray 15 -10` → `指向=u=0.81 v=0.14 钮「重置星图」` → `chart click` 回 `重置星图 无变化（已经处于该状态）` | `模拟器已验证` |
| 模拟器 `chart pan 0.1 0 0` 后点「重置星图」 | 回 `重置星图 完成`，`chart status` 平移回 `(0.00,0.00,0.00)` | `模拟器已验证` |
| 模拟器 `chart align`（SHELL、平移 0） | 回 `星图对齐 无变化（已经处于该状态）` | `模拟器已验证` |
| 模拟器 `chart reset`（无选中、无平移） | 回 `重置星图 无变化（已经处于该状态）` | `模拟器已验证` |
| 模拟器 `chart expand` 后 `chart reset` | 回 `重置星图 完成`，再发一次回「无变化」 | `模拟器已验证` |
| 导航中 / 过渡中点击 | 未取到：过渡窗口短于一次 HTTP 往返（实测 `chart expand` 之后 `chart reset` 已回「完成」），没有"置 navigating"的调试口 | `未验证` |

## 6. 复测清单

1. 冷启动 `chart status` 确认 `相位=SHELL 平移=(0,0,0)`；
2. `chart ray 15 13` → `chart click`，回执必须是「无变化（已经处于该状态）」；
3. `chart cancel` / `chart expand` 之后 `chart click`，回执必须是「完成」；
4. `chart` 导航中（`navigating=true`）再点，回执必须是「被拒绝（导航中…）」。

## 7. 教训

**`Boolean` 不够表达三种结果**。凡是"没做成"的回执，必须能区分
「条件不满足」与「无事可做」，否则下一次排查会被自己的日志误导。

**如果只能留一句**：调试回执里的"被拒绝"必须指到具体条件，而不是笼统一句相位。

## 8. 复现历史

| 日期 | 环境 | 触发 | 结论 |
| --- | --- | --- | --- |
| 2026-12-04 | 模拟器 6.2.1 | 冷启动 `chart ray 15 13` → `chart click` | 发现（第 1 次） |
| 2026-12-04 | 模拟器 6.2.1 | 重启后按 §6 复测清单逐条 | 修复验证通过（未计入复现次数，是同一现象的验证） |

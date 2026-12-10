# BUG-0339：收起驾驶组件后船还在自己转 / 平移（摇杆轴锁死）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-09 |
| 最后更新 | 2026-12-09 |
| 状态 | 已修复 · 待模拟器实测 |
| 复现次数 | 1（2026-12-09 代码审查发现，未实测） |
| 影响模块 | `cockpit` / `flight` / `tablet`（`PortholeEditorHost` 帧编排） |
| 回归锁 | `FlightAxisArbiterTest` / `CockpitStickAxesTest`；模拟器 `cockpit status` 读数判据见 §5 |
| 相关文档 | [审查 §2.1](../review/2026-12-09-cockpit-stick-and-grab-audit.md) · [修改报告](../changes/2026-12-09-flight-axis-arbiter-and-relative-stick.md) |

## 1. 现象（关键词优先）

| 关键词 | 说明 |
| --- | --- |
| `松手后船还在转` / `船自己飘` | 玩家口径 |
| `轴锁死` / `五个轴不复位` | 码层口径 |
| `axis locked` / `releaseSource` / `setAxis(...0f)` | 检索词 |
| `advanceCockpit` 早退 / `perf` 关 / `COCKPIT_GEAR` 收起 | 触发路径 |

**可观察的行为**：

- 手推着摇杆（俯仰 / 偏航有非零值）→ 用 HUD 收起驾驶组件（`hud item cockpit_gear` 关）→
  杆模型消失，但飞船**继续**按最后一次杆位转 / 平移，松手也不停。
- 同样的形态出现在两条早退闸上：`perf` 性能闸关掉座舱帧，或座舱帧加载中。

**不成立的行为**（排除误解）：

- 不是"松手那一刻残留一帧"：会**一直**保持，直到重新推杆改写。
- 不是推力 / 速度惯性：姿态角速度也停在杆位对应的值上。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 任意（纯帧编排逻辑，与设备无关） |
| 前置 | 飞行会话在跑，驾驶组件已安装 |
| 步骤 | 1. 推杆到非零位并保持；2. 不松手直接收起驾驶组件（或关 `perf` 闸） |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：`advanceCockpit` 的早退分支不释放飞行轴，最后写入的值留在状态里继续生效。

- 根因 A（`tablet/PortholeEditorHost.kt:advanceCockpit`）：早期版本只在"拿到 `deckStep.channels`"
  分支里写轴，早退（`cockpitRig == null` / 加载中 / perf 闸关）直接 `return`，
  既不写也不释放 ⇒ 轴停在最后的值。
- 根因 B（同一函数）：即便走到写轴分支，手松开的判定是"写 0"而不是"让出"，
  写 0 会压住平板与自动驾驶在同一轴上的意图（这条后来变成审查 R2 的仲裁问题）。

**为什么以前没发现**：早退分支只在"收起组件 / 关性能闸"时才走到，日常推杆测飞不会碰；
且旧实现没有"轴来源"概念，写 0 与不让出一时间看不出区别。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 引入轴来源仲裁：写入按 `FlightAxisSource` 分槽，让出用 `releaseSource` | `flight/FlightControl.kt` |
| 2 | 五轴写入 / 让出成对收进 `CockpitStickAxes`，早退分支统一调 `stickAxes.release(control)` | `tablet/CockpitStickAxes.kt` · `tablet/PortholeEditorHost.kt` |

**不变式**：

> 任何一帧结束时，`MANUAL` 源要么持有全部五个轴（手在杆上），要么一个都不持有（手离开 / 早退）。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM | `CockpitStickAxesTest` 4 例（写五轴 / 幂等让出 / 未持有不释放 / 空控制不崩）；全量 6615 例 0 失败 | `模拟器已验证`（JVM） |
| 模拟器 | 待做：`cockpit grab joystick.lever` 给非零杆位 → `hud item cockpit_gear` 关 → `cockpit status` 看角速度 / 速度归零 | `未验证` |

**未验证的部分**：真机手感（早退那一帧的视觉连续性）、`perf` 闸路径读数。

## 6. 复测清单

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.tablet.CockpitStickAxesTest" --tests "com.spacetraveler.flight.FlightAxisArbiterTest"
```

人工 / 日志判据：

- 推杆非零 → 收起驾驶组件 → `cockpit status` 的 `角速度` 与 `速度` 应回 0，而不是停在杆位值。

## 7. 踩坑教训

1. **"不写"不等于"归零"**。任何"手在才生效"的连续量都必须显式区分「未持有」与「持有且为 0」，
   否则早退路径必然把值锁死。
2. **早退分支要成对收拾**：函数里每多一个 `return`，就要问一次"这个 return 之前欠了什么收尾"。
3. 如果只能留一句：**连续输入用「让出」表达离开，不要用「写 0」**。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-09 | 代码审查（未实测） | 推杆非零 + 收起驾驶组件 / 关 perf 闸 | —（首次） | — |

## 9. 未决 / 边界

- 平板轮盘与自动驾驶在同一轴上的优先级冲突另记设计变更（审查 R2），不在本条缺陷内。

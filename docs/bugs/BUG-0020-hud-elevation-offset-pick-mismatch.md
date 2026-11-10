# BUG-0020：`hud elevation` 把画面上抬了，命中框还留在原位（看着面板点不中）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-03 |
| 最后更新 | 2026-11-03 |
| 状态 | 已修复 |
| 复现次数 | 1 |
| 影响模块 | `hud`（`HudDeckInput.hudDeckPick`）+ 调试通道 |
| 回归锁 | `HudDeckInputTest.仰角偏移必须同时移动命中框` |
| 相关文档 | [`../changes/2026-11-03-hud-quad-deck-and-hub.md`](../changes/2026-11-03-hud-quad-deck-and-hub.md) §2.6 |

## 1. 现象

> **程序员自查**（模拟器验注视链路时）：`hud elevation 21` 之后，日志里四块面板"画在哪"与
> "打得到哪"不是同一组；`hud status` 恒为 `命中=无`，可视线明明正对左下那块面板。

| 关键词 | 说明 |
| --- | --- |
| `hud elevation` | 临时整组仰角偏移（调试指令） |
| `命中=无` | 面板在视线上、却什么都打不中 |
| `仰角偏移` | `hudDeckElevationOffsetDegrees` |

**可观察的行为**：

- `hud pointer gaze` + `hud azimuth 36` + `hud elevation 21` 后，`头视=方位 0° / 仰角 7°`，
  按几何左下那块面板中心正好在 0° / +7°，`hud status` 却是 `命中=无`；
- 改回 `hud elevation 0` 后（此时面板不在 7° 上）反而可能命中别的东西。

**不成立的行为**（排除误解）：

- 不是"偏移指令没生效"：`仰角偏移=21°` 确实写进了状态，`hud status` 里有；
- 不是命中容差太小：落点算的是正中心，差 0.1° 都不该整块 miss；
- 不是 `hud pointer` 没切过去：`指向=注视（强制）`。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | PICO 模拟器（debug 包） |
| 前置 | 四边形 HUD 展开，`hud pointer gaze` |
| 步骤 | 1. `hud pointer gaze`；2. `hud azimuth 36`；3. `hud elevation 21`；4. `hud status` |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：摆位用了仰角偏移、命中没用 —— 同一组面板被两套姿态描述。

- 根因 A（`tablet/PortholeEditorHost.kt:applyHudPlacement`）：调
  `hudDeckSlotPose(..., elevationOffsetDegrees = hudDeckElevationOffsetDegrees)`，画面跟着抬。
- 根因 B（`tablet/PortholeEditorHost.kt:advanceHudPointer`）：调
  `hudDeckPick(pointer, hudDeckAzimuthDegrees, anchorM = ...)`，`hudDeckPick` 内部
  `hudDeckSlotPose(anchorM, slot, deckAzimuth)` 用的是**默认偏移 0** ⇒ 命中框停在 −14°。

产品路径偏移恒为 0，所以这条缺陷**只影响调试通道**；但调试通道的全部意义就是把
模拟器（头姿固定 0°/7°）抬到能验注视 —— 它坏了，注视链路就验不了。

**为什么以前没发现**：`hud elevation` 是旧单面板就有的指令，改成四面板时新写了
`hudDeckPick`，参数表照抄"方位角"而漏了新增的"仰角偏移"；旧单面板的注视链路在
改造前验过，改造后没有人再用 `hud elevation` 验过。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | `hudDeckPick(...)` 增加 `elevationOffsetDegrees` 参数，透传给 `hudDeckSlotPose` | `hud/HudDeckInput.kt` |
| 2 | 组合根调用时传 `hudDeckElevationOffsetDegrees`（与摆位同一个值） | `tablet/PortholeEditorHost.kt` |
| 3 | 单测锁"偏移进命中"：同一条 7° 视线，偏移 0 打不中、偏移 21 命中左下 | `HudDeckInputTest` |

**不变式**：

> 对任意 `elevationOffsetDegrees`，`applyHudPlacement` 摆放四块面板所用的姿态与
> `hudDeckPick` 命中判定所用的姿态**必须是同一个函数、同一组入参**。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测 `仰角偏移必须同时移动命中框` | 偏移 0 → `null`；偏移 21 → `Panel(FLIGHT)` | `模拟器已验证`（JVM） |
| 模拟器 `hud status` | `指向=注视（强制） 命中=左下·飞行 落点=0.50,0.47`（正中心） | `模拟器已验证` |
| 模拟器自动收起 | 修好后视线离开 3 s 仍正常收起，说明命中链路没被改坏 | `模拟器已验证` |

**未验证的部分**：无（产品路径偏移恒 0，行为不变）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.hud.HudDeckInputTest"
```

人工 / 日志判据：

- 模拟器 `hud pointer gaze` → `hud azimuth 36` → `hud elevation 21` → `hud status`，
  必须看到 `命中=左下·飞行` 且落点接近 `0.50,0.47`。

## 7. 踩坑教训

1. **"画"与"打"必须同源**：任何"姿态 / 坐标 / 偏移"参数，摆位与命中要么共用同一个函数，
   要么在参数表里把差异写清楚。照抄参数表最容易漏掉**新加的那个参数**。
2. **调试参数也要进回归锁**：产品路径偏移恒 0 不等于"这条分支不用测"——
   调试通道坏了，等于把整条注视链路的验证能力一起废掉。

**如果只能留一句**：同一组物理对象，摆放与命中必须调用同一个姿态函数。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-03 | 模拟器 | `hud pointer gaze` + `hud elevation 21` | —（首次） | — |

## 9. 未决 / 边界

- 中央球（`hudDeckHubPose`）**不受**仰角偏移影响：它是把手，位置产品固定在中下方；
  模拟器上因此无法把球抬进视线，握球拖动的端到端验证仍待真机（见 changes 报告 §4）。

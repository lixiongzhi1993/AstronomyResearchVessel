# BUG-0244：调试握筒一注入就"自己转到限位"，松手锁定的角度和转完看到的不是一个

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-02 |
| 最后更新 | 2026-12-02 |
| 状态 | 已修复 · 模拟器已验证 |
| 复现次数 | 1 |
| 影响模块 | `telescope`（调试通道） |
| 回归锁 | 无纯函数可锁（现象只在"调试握持 + 真实手位姿同时存在"时成立）；复测用 §6 的指令序列 + 读数判据 |
| 相关文档 | [`docs/bugs/BUG-0235`](BUG-0235-portal-traversal-no-hysteresis.md)（同类"调试/产品输入混用"形态）、[`docs/changes/2026-12-02-telescope-eyepiece-observation.md`](../changes/2026-12-02-telescope-eyepiece-observation.md) |

## 1. 现象（关键词优先，写用户原话）

| 关键词 | 说明 |
| --- | --- |
| `telescope tube grab` / `telescope tube turn` / `telescope tube release` | 调试握筒三条指令 |
| `镜筒 HOLDING 手=RIGHT 写入=N帧 抓握转向` | `telescope status` 的握筒读数 |
| `Δ=45.131°（限位）` | 松手后读数里出现的被夹住的转角 |
| `debugHoldActive` | 握持态里"这次握持是调试注入的"标志 |

**可观察的行为**：

- 模拟器上依次发 `telescope tube grab` → `telescope tube turn 12 8`，`turn` 的回执与紧随其后的
  `status` 都报 `方位=+12.00° 俯仰=+8.00°`（这一步是对的）。
- 再发 `telescope tube release`，回执里**角度已经不是 12°/8°**：实测变成
  `方位=-50.68° 俯仰=-12.26°`，并且 `Δ=45.131°（限位）` —— 也就是说"松手即锁定"锁住的
  不是上一次读到的角度。

**不成立的行为**：

- 不是 `TelescopeTubeGrip.turn` 的夹紧算错：单独发 `turn` 时夹角正确、`clamped` 为 `false`。
- 不是松手指令自己在改角度：`TelescopeTubeGripRig.release()` 只清状态，不写关节。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | PICO 模拟器（`emulator-5554`，调试包，Stage 已起、8766 通） |
| 前置 | 望远镜可见；发过 `telescope tube grab`（`debugHoldActive = true`） |
| 步骤 | 1. `telescope tube grab` 2. `telescope tube turn 12 8` 3. 等 ≥1 帧 4. `telescope tube release` |
| 触发概率 | 必现（只要模拟器给了那条静态右手位姿） |

## 3. 根因

**一句话**：`TelescopeTubeGripRig.update()` 不区分"这次握持是真实手还是调试注入"，
每帧都拿**真实右手位姿**去算相对转角，而模拟器的右手是静态占位（KB 05 C37）——
它与调试注入的抓取起点不是同一个姿态，于是每帧都算出一个大角度，一路夹到指向锥边缘。

- 根因 A（`telescope/adapter/TelescopeTubeGripRig.kt:update`）：`state == HOLDING` 时无条件
  用 `handPosesStage` 里的右手算 `TelescopeTubeGrip.turn(...)`；`debugHoldActive` 只用来
  放过"松开握持"事件，没有用来挡住位姿输入。
- 根因 B（调试入口的本意）：`debugTurn()` 按"相对抓取起点的旋转增量"正确换算了一次；
  但同一帧之后的 `update()` 又用另一只手重算，等于把调试结果覆盖掉。

**为什么以前没发现**：`TelescopePanelRig` 的调试抓取先写完、当时只在握屏上用过；握筒是
本轮新接线，之前没有任何读数依赖"调试握持能稳定停在某个角度"。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 握持态里 `debugHoldActive == true` 时**直接返回 `null`**，不再消费真实手位姿（调试握持只由 `debugTurn` 驱动） | `telescope/adapter/TelescopeTubeGripRig.kt` |

**不变式**：

> 一次 `telescope tube grab` 之后，除 `telescope tube turn` 与 `telescope tube release` 之外
> 的任何输入都不得改变镜筒角度；`release` 前后 `telescope status` 的 `θ` 必须逐位相同。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器指令序列 + 读数 | 修复后 `grab` → `turn 12 8` → `status` → `release` → `status`：四步都是 `方位=+12.00° 俯仰=+8.00°`，`Δ=14.390°`（单次增量，未夹紧） | `模拟器已验证` |
| 全量单测 | `:app:testDebugUnitTest` 0 失败 | `模拟器已验证`（JVM 全量） |

**未验证的部分**：

- 真机上"真实手握筒"与"调试握筒"会不会同时存在（正常不会：调试指令只在调试包里）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

人工 / 日志判据（无法 JVM 化）：

```powershell
.\tools\debug\send-command.ps1 "telescope tube grab"
.\tools\debug\send-command.ps1 "telescope tube turn 12 8"
.\tools\debug\send-command.ps1 "telescope status"    # 判据：方位=+12.00° 俯仰=+8.00°
.\tools\debug\send-command.ps1 "telescope tube release"
.\tools\debug\send-command.ps1 "telescope status"    # 判据：角度不变、镜筒 IDLE
```

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"调试注入"必须独占输入通道**：只要产品输入还在同一帧里被消费，调试读数就不可信，
   而且失败形态看起来像"物理限位算错"，会把人引到错的模块。
2. 读数"刚发完对、下一帧不对"是输入被覆盖的典型指纹，先查每帧 update 的所有写者。

**如果只能留一句**：调试握持要像"接管"一样隔离真实手，否则每帧都在和静态占位手打架。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-02 | 模拟器 | `tube grab` → `turn 12 8` → `release`，中间隔 ≥1 帧 | —（首次） | — |

## 9. 未决 / 边界

- 真实手握筒时"手丢帧 0.15 s 即松手"的口径未在真机验证。

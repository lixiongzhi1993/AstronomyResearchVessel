# BUG-0031：锁定行星后，轨道弧不变亮也不变粗（分不清"我在去这里"）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-04 |
| 最后更新 | 2026-11-04 |
| 状态 | 已修复 · 待真机人眼 |
| 复现次数 | 1 |
| 影响模块 | `universe`（`OrbitArcMesh` / `PortholeSpace`）+ 组合根 `tablet/PortholeEditorHost` |
| 回归锁 | `OrbitArcTargetsTest.锁定状态变化必须重建轨道弧` · `OrbitArcTargetsTest.账本自己记账，锁定与解锁都各重建一次` · `OrbitArcTargetsTest.直接记账的路径不会被下一帧重复重建` · `OrbitArcMeshTest.锁定目标的弧既更亮又更粗` |
| 相关文档 | [修改报告 2026-11-04](../changes/2026-11-04-orbit-arc-locked-style.md) · [`design/navigation-hud.md` §4.1](../design/navigation-hud.md) |

## 1. 现象（关键词优先，写用户原话）

> **本次是自查发现的缺陷**（打磨 N2/C7「锁定高亮与背景弧的区分」时，在模拟器上验证不到），
> 不是用户报的。用下面这些词能找到它。

| 关键词 | 说明 |
| --- | --- |
| `锁定高亮不生效` / `锁定后弧没变` | 玩家视角的说法 |
| `轨道弧已装上 … 无锁定` 之后再也没有第二条日志 | 日志视角的判据（首次那条之后应当出现"样式翻转"） |
| `orbitArcTargetsChanged` / `shouldRefreshOrbitArcs` / `lastCruiseOrbitLockedIndex` | 代码位置 |
| `弧数=1` 且锁定的就是那颗行星 | 最容易命中的摆位 |

**可观察的行为**：

- `arrival` 到站（单行星系统，`debug-star-ahead-0 b`）→ 日志 `轨道弧已装上 弧数=1 … 无锁定`。
- 用注视 / 手柄锁定该行星 → 日志出现 `导航：已锁定 debug-star-ahead-0 b（行星）`，
  HUD 面板行星行立刻变 `●行星=…`（**锁定本身生效**）。
- 但轨道弧的亮度与线宽**完全不变**，`logcat` 里也再没有第二条轨道弧日志。

**不成立的行为**（用来排除误解）：

- 不是"没锁定"：`hud status` 的 `锁定=` 与平板导航页都显示已锁定。
- 不是"网格没建"：首次那条 `轨道弧已装上` 就说明网格在了。
- 不是"锁定样式算错"：`orbitArcStyleOf(locked = true)` 单独看是对的（单测早就有）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`adb` + 调试 HTTP 通道），也可在 JVM 用账本单测复现 |
| 前置 | 进入系内超巡（`arrival`），窗外行星数 = **1**（或锁定的就是"最近那颗"） |
| 步骤 | 1. `arrival` → 看到首次轨道弧日志<br>2. `hud expand` → `hud pointer gaze` → `hud azimuth 31` → `hud elevation -21`（把行星行推进注视点）<br>3. 等 0.6 s 让注视停留触发锁定<br>4. 看 `logcat` 与窗外弧的亮度 / 粗细 |
| 触发概率 | **必现**（只要锁定不改变弧的角距与顺序）；多行星且锁定的不是最近那颗时**不触发**，所以历史上看着"有时灵" |

## 3. 根因

**一句话**：锁定只换样式、不换角度，而"要不要重建网格"的判据只比角度；
偏偏那两位账本状态在比较**之前**就被写掉了，于是永远判"没变"。

三条根因**同时存在**，任一条单独就能让现象成立（逐条修掉也只是把失败点挪到下一行）：

- **根因 A（判据不含锁定）**：`OrbitArcMesh.orbitArcTargetsChanged` 只比
  `offsetDegrees` / `azimuthDegrees`。锁定只改变 `lockedFirst`（哪条亮、哪条粗），
  一个角度都不动 —— 判据返回 false，`showOrbitRings` 根本不会被调用。
- **根因 B（账本提前更新）**：组合根里那段

  ```kotlin
  if (lockedIndex != lastCruiseOrbitLockedIndex) {
      lastCruiseOrbitLockedIndex = lockedIndex
  }
  ```

  是上一版"按锁定变化刷新"留下的空壳：**只写不判**。它把"锁定变了"这件事在判据之前吃掉，
  即使把锁定并进判据（A 修掉），`previousLocked` 读到的也已是最新值。
- **根因 C（哨兵 ≠ 判据口径）**：字段是 `Int? = Int.MIN_VALUE`（非空哨兵），
  判据却写 `lastCruiseOrbitLockedIndex != null` —— 恒为 true，"上一次是锁定的"永远成立，
  等于把锁定位压成常量。

**为什么以前没发现**：只有"锁定会改变弧的顺序"时才偶然重建成功（多行星系统、锁的不是最近那颗），
而首次日志固定写 `无锁定`（网格只建一次），日志与画面都拿不到"样式换没换"的证据。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 判据并入锁定状态，抽出纯函数 `shouldRefreshOrbitArcs(previousLocked, locked, previous, current)` | `universe/OrbitArcRefresh.kt` |
| 2 | "上一次画的是什么"收进 `OrbitArcRefreshGate`：判定与记账在同一个方法里，调用方无法提前写 | `universe/OrbitArcRefresh.kt` |
| 3 | 删掉只写不判的空壳，`reset()` 取代 `Int.MIN_VALUE` 哨兵；调试摆位 / 到站预装改走 `markDrawn` | `tablet/PortholeEditorHost.kt` |
| 4 | `showOrbitRings` 在**替换路径**上补一条"样式翻转"日志（绘制样式的唯一运行时证据） | `universe/PortholeSpace.kt` |
| 5 | `status` 的 `弧=` 改读账本 `drawnArcCount`（问的是"画出来几条"） | `tablet/PortholeEditorHost.kt` |

**不变式**（修复后必须一直成立）：

> 只要"首条是否锁定"与"弧的角距 / 方位角"这两者中有任意一项与**上一次真正烘进网格**的不同，
> 就必须重建网格；两者都相同时一帧都不重建。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 日志（模拟器，单行星系统，注视锁定） | 首次 `轨道弧已装上 弧数=1 弧长=84° 线宽=0.12° 无锁定` → 锁定后 `轨道弧样式翻转 → 首条=锁定(亮 0.18°) 弧数=1` | `模拟器已验证` |
| JVM（判据 + 账本） | `OrbitArcTargetsTest` 新增 3 例通过；`--tests "com.spacetraveler.universe.OrbitArc*"` 全绿 | `模拟器已验证`（JVM 侧同一套代码） |
| 解锁方向 | 单测 `账本自己记账，锁定与解锁都各重建一次` 覆盖；模拟器上**没有**调试指令能解除行星锁，未端到端跑 | `未验证` |

**未验证的部分**：

- 解锁后的视觉回落（0.18° → 0.12°）没有模拟器端到端证据 —— 缺 `unlock` 类调试指令。
- 2.4 px / 3.6 px 的**观感差异**是否够读（真机阈值），只能真机人眼看。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.universe.OrbitArcTargetsTest" --tests "com.spacetraveler.universe.OrbitArcMeshTest"
```

模拟器日志判据（单行星系统最严格）：

```powershell
# 1. 到站（应出现"无锁定"那一条）
.\tools\debug\send-command.ps1 "arrival"
# 2. 盯住行星行 0.6 s 触发锁定（应出现"轨道弧样式翻转 → 首条=锁定(亮 0.18°)"）
.\tools\debug\send-command.ps1 "hud expand"
.\tools\debug\send-command.ps1 "hud pointer gaze"
.\tools\debug\send-command.ps1 "hud azimuth 31"
.\tools\debug\send-command.ps1 "hud elevation -21"
adb logcat -d | Select-String -Pattern "轨道弧"
```

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"要不要重建"的判据必须包含所有会改变绘制结果的状态**。锁定换的是样式（颜色 + 线宽），
   它不进角度容差、不需要容差，但必须比 —— 判据漏一个维度，等于那个维度永远不生效，
   而且**不会报错**，只表现为"画面没变"。
2. **账本状态和判据不许分家**。"上一次是什么"和"这次要不要重建"放在两个地方，
   就会长出"先写后判"这种只有靠注释维持的隐式契约；上一版的空壳 `if` 正是这么长出来的。
   收进一个对象（`OrbitArcRefreshGate`）后，顺序只有一种可能。
3. **哨兵值要和判据口径一致**。`Int.MIN_VALUE` 表示"没有"，判据却用 `!= null` 判断，
   等于把一位状态压成常量 —— 这类错误编译器不会说话。
4. **只建一次的日志要补"属性翻转"日志**。`轨道弧已装上` 只在建网格时打，样式换在替换路径上，
   不补一条就只能靠人眼看，而人眼在明亮银河带上看不出 2 px 与 3 px。

**如果只能留一句**：判据漏一个维度，功能就静默失效 —— 让"记账"和"判定"住在同一个对象里。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-04 | 模拟器（`arrival` + 注视锁定）+ JVM | 单行星系统，锁定项本来就是第一条弧 | —（首次） | — |

## 9. 未决 / 边界

- 解锁的模拟器端到端验证：缺一条 `unlock` / `lock <下标>` 调试指令；要不要加由负责人定
  （加指令本身是调试面扩张，不是产品行为）。
- 真机观感阈值（0.18° 是否够粗、亮 0.85 是否在银河带上可读）未验。

# BUG-0051：星点层的可见性谁最后写谁赢（补建后永久全量 / 出虚空档两套星点同亮）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-07 |
| 最后更新 | 2026-11-07 |
| 状态 | 已修复 · 待模拟器人眼 |
| 复现次数 | 1（架构审查发现，尚未被用户报告） |
| 影响模块 | `universe`（`PortholeSpace` / `SkyRig`）· `window/activity`（`WorldContentTier`） |
| 回归锁 | `WorldContentTierVisibilityTest`（6 例：四档组合 + 全组合不变式 + 幂等） |
| 相关文档 | `docs/architecture/ADR-0017-tiered-activity-rendering.md` §6.5.2 / §6.5.3 |

## 1. 现象（关键词优先）

| 关键词 | 说明 |
| --- | --- |
| 降档没生效 / 外周还是满星 | 补建出来的全量星点永久可见 |
| 星星突然变亮 / 亮度翻倍 | 两套星点同时可见 |
| 出虚空档后星点变多 | `setStarCatalogVisible(true)` 覆盖了档位判断 |
| `世界内容档=LIGHT` 但画面是全量 | 决策与结果不一致 |
| `applyWorldContentTier` / `attachSkyLayers` / `setStarCatalogVisible` | 三处写入方 |

**可观察的行为**：

- 在 `LIGHT` 档期间，若全量星点层是**后补建**出来的（资源池偶发失败后重试成功），
  它会一直以全量可见 —— 即使再回到 `LIGHT` 档也没人把它关掉，除非档位先切走再切回；
- 从虚空档（`setStarCatalogVisible(true)`）回到照片档时，若当时档位是 `LIGHT`，
  **全量星点与限额星点会同时可见**（同一颗星画两遍，亮度翻倍、位置微抖）。

**不成立的行为**：

- 不是网格没建（日志有 `分帧补图层 星点 建成`）；
- 不是天球半径 / 绘制顺序（那是 BUG-0002 的另一半，本 bug 与几何无关）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 / 真机 |
| 前置 | 开注视分区；星点层曾建失败（资源池紧张，KB C30）或曾进过虚空档 |
| 步骤（路径 1） | 1. `force b` 进入 `LIGHT` 2. 触发星点层补建（重进房间 / 重试节流到点） |
| 步骤（路径 2） | 1. 进虚空档 2. `force b` 3. 离开虚空档回照片档 |
| 触发概率 | 路径 1 偶发（依赖建层失败）；路径 2 必现 |

## 3. 根因

**一句话**：三层的可见性由三处各写一半，条件互不相同，结果取决于调用顺序。

- 根因 A（`applyWorldContentTier`）：只在**档位变化时**被调用（`setWorldContentTier`
  里有 `if (tier == worldContentTier) return false`）。补建发生时不调用它 ⇒ 新层保持
  实体创建时的默认可见性。
- 根因 B（`attachSkyLayers`）：挂层时按当时档位写一次可见性，但**之后没有任何人再收敛**；
  且它自己的一套条件是"全量 = 档位不是 LIGHT"，漏掉"轻量层是否就绪"的组合。
- 根因 C（`setStarCatalogVisible`）：直接写 `visible`，把档位维度整个覆盖掉
  （`lightStarPoints` 那行还额外按档位写，于是两套星点同时为真）。
- 三条各自都能单独造成现象的一半；B/C 叠加时就是"亮度翻倍"。

**为什么以前没发现**：`LIGHT` 档只在"没有任何注视窗"时出现，而补建 / 虚空档往返
都发生在玩家"正在看别处"的窗口期，画面不是注视中心；且两类现象都只持续到下一次档位切换。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增纯函数 `skyLayerVisibility(tier, lightStarPointsReady, starCatalogAllowed)`，判定唯一权威 | `window/activity/WorldContentTier.kt` |
| 2 | `applyWorldContentTier` 改为**幂等收敛**：读当前状态 → 算全量结果 → 逐项写入；日志按结果去重 | `universe/PortholeSpace.kt` |
| 3 | `attachSkyLayers` 挂上新层后调用 `applyWorldContentTier()`（`added > 0`） | `universe/PortholeSpace.kt` |
| 4 | `setStarCatalogVisible` 不再自己写三层，改为 `applyWorldContentTier()` | `universe/PortholeSpace.kt` |

**不变式**：

> 星点 / 晕圈 / 轻量星点三层的可见性**只有** `applyWorldContentTier` 写；
> 任何时刻 `fullStarPoints && lightStarPoints` 必须为假；
> 同一状态重复收敛结果完全相同（幂等）。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测 `WorldContentTierVisibilityTest` | 6 例：四档组合 + 全组合不变式 + 幂等 | `模拟器已验证`（JVM） |
| 全量单测 | `.\gradlew.bat :app:testDebugUnitTest` 1412 例全绿 | `模拟器已验证`（JVM） |
| 日志去重 | 一次建窗不再刷三行同样的 `世界内容档=FULL` | `模拟器已验证`（JVM 逻辑） |
| 人眼（补建后仍限额 / 出虚空档不翻亮） | **未跑**，需要构造建层失败与虚空档往返 | `未验证` |

**未验证的部分**：

- 模拟器上"故意让星点层建失败再补建"的链路（可用 `porthole` 调试命令反复重建窗逼近）；
- `LIGHT` 档下虚空档往返的人眼亮度比对。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.window.activity.WorldContentTierVisibilityTest"
```

人工 / 日志判据：

1. `render tier force b` 等 1 s → 只有一行 `世界内容档=LIGHT（星点=限额 晕圈=关）`；
2. 期间重建窗（补建星点层）→ 日志**不应**再出现一行 `LIGHT`，且星点保持稀疏；
3. 进虚空档 → `星点层关闭`；`render tier force auto`；出虚空档 → `星点层恢复`，
   星点**不应**变亮一倍。

## 7. 踩坑教训

1. **"只在变化时写"的优化会制造隐身的不写者**：档位没变就不写，于是"层变了但档位没变"
   这一类事件没人处理。凡是"稀疏事件驱动的状态"都要有一个幂等的收敛入口。
2. **可见性的组合必须穷举**（档位 × 就绪 × 允许），三个布尔各自的意图拼起来很容易出现
   "两套都亮"这种非法组合。放进一个纯函数 + 一条全组合断言，成本极低。

**如果只能留一句**：可见性这类"状态 × 条件"的开关，只能有一个写者，且必须幂等。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-07 | 代码审查 | 降档期间补建星点层 / 虚空档往返 | —（首次） | — |

## 9. 未决 / 边界

- `setWorldContentTier` 仍保留"档位不变就早退"。这是**返回语义**（调用方需要知道是否变化），
  与可见性收敛已解耦：真正的收敛由 `applyWorldContentTier` 承担。
- 深空层 / 天体层不在此判定范围内（`setDeepSkyVisible` 仍独立写）。

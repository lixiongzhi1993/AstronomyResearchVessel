# BUG-0306：望远镜支架屏变成一块空白板（准星浮在白底上）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-08 |
| 最后更新 | 2026-12-08（**已修：只停取样、不改画面**；真机层位已回到 `s1`，人眼未复验） |
| 状态 | **已修复 · 真机层位已验证（`层=c1s1m1r1u0` @ 1.799 m）· 画面人眼未复验** |
| 复现次数 | 1（2026-12-08 真机） |
| 影响模块 | `telescope`（`TelescopeVisibility` · `TelescopePanelRig` · `TelescopeImageRig`）· `tablet`（`PortholeEditorHost` 档位推进） |
| 回归锁 | `TelescopeVisibilityGateTest`（档位与迟滞）+ **结构性锁**：`setPreviewFrozen` / `setFrozenCover` / `FROZEN_COVER_COLOR` 已删除，编译期回不到盖板路径 |
| 相关文档 | [`changes/2026-12-07-frame-scheduling-and-context-degrade.md`](../changes/2026-12-07-frame-scheduling-and-context-degrade.md)、[`perf/2026-12-07-frame-budget-and-ablation.md`](../perf/2026-12-07-frame-budget-and-ablation.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「5.当前望远镜支架平面上的准星被改掉恶略，怎么回事？而且显示了一个长方形白色区域；」
> （"恶略" 按上下文读作"恶劣 / 改坏了"）

| 关键词 | 说明 |
| --- | --- |
| `长方形白色区域` / 空白板 | 支架屏上原本有星场缩略图，现在只剩白底 |
| `准星` 被改坏 | 准星还在，但底下的星场没了，黄准星直接压在白板上 |
| `支架屏 层=c1s0m1r1u0` | `telescope status` 的层位读数：`s0` = **星场层被关闭** |
| `目镜 距离=1.737m` | 玩家到目镜的距离，大于 1.20 m 的冻结阈值 |
| `TelescopeVisibilityGate` / `setPreviewFrozen` / `setFrozenCover` | 2026-12-07 性能调度轮新增的降级路径 |

**可观察的行为**：

- 真机舱内，玩家站在离望远镜约 **1.74 m** 处看支架屏：屏幕上是一块**白色长方形**，
  只剩下边框 / 刻度 / 准星，**没有星场画面**；
- `telescope status` 同时报 `支架屏 层=c1s0m1r1u0`（星场 `s` 为 0）与
  `目镜 距离=1.737m 可见度=0.32 不透明度=0.32`；
- 凑近到 1.20 m 以内会恢复（`ACTIVE` 档），但玩家在舱内的正常站位就在 1.5–2 m，
  所以"看到的永远是空盘"。

**不成立的行为**（用来排除误解）：

- 不是星表采样失败：同一行读数 `星=120 天体=0 指纹=16e85091`，采样在跑；
- 不是贴图 / 材质缺条目：`画面=1帧(16.7ms)`、`指示块=1帧` 都写了；
- 不是准星网格本身被改：准星仍在，颜色状态（黄 = 未锁定）也正确。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | PICO Space Pro 真机；2026-12-08 02:44 的调试包 |
| 前置 | 舱内、望远镜已装配（`telescope status` 有完整读数）、玩家距目镜 > 1.20 m |
| 步骤 | 1. 站在舱内正常站位（约 1.5–2 m 处）看望远镜支架屏<br>2. 执行 `telescope status` 对照层位读数 |
| 触发概率 | 必现（距离 > 1.20 m 即触发） |

## 3. 根因

**一句话**：2026-12-07 性能调度轮给望远镜加了"远则冻结"的三档
（`TelescopeVisibilityGate`：≤ 1.20 m `ACTIVE` / 1.20–2.20 m `COVERED` / > 2.20 m `HIDDEN`），
`COVERED` 档**主动把支架屏的星场层关掉**（`TelescopePanelRig.setPreviewFrozen(true)`
→ `setStarsVisible(false)`），于是玩家在正常站位看到的是一块空板。

- 根因 A（`telescope/adapter/TelescopePanelRig.kt:setPreviewFrozen`）：
  冻结时执行 `setStarsVisible(!frozen)`，并清空指纹让解冻时重建。
  注释里写的意图是"屏幕看起来是一块空盘，这正是'望远镜没在更新'要表达的意思" ——
  但这条意图**没有任何需求依据**（用户没要求过"远看要变成空盘"）。
- 根因 B（`telescope/adapter/TelescopeImageRig.kt:setFrozenCover`）：
  目镜像面同样被换成单色盖板（`FROZEN_COVER_COLOR = 0.08/0.09/0.11`）。
  目镜在 0.32 不透明度下影响较小，但同一条降级口径。
- 根因 C（`tablet/PortholeEditorHost` 的档位推进）：档位写进
  `adaptiveFrame.publishContext(telescopeFrozen = …)` 之后**只是不让别的段开工**，
  但冻结的"画面改写"是立即生效的 —— 省的是 1.17–1.9 ms 采样，付出的是"玩家以为屏坏了"。
- 三个根因**各自都能单独造成**"看到空盘"：A 让支架屏空，B 让目镜变灰板。

**为什么以前没发现**：这轮验收是**第一次在真机上站在 > 1.20 m 处看支架屏**；
模拟器验证时用的是贴到目镜前 0.6 m 的机位（`ACTIVE`），所以只看到"正常画面"。
`TelescopeVisibilityGateTest` 只断言档位与迟滞，不关心"冻结后屏幕上还剩什么"。

## 4. 修复（2026-12-08 已落地）

**结论**：撤掉"改画面"的降级，只保留"停取样"。用户没有要求过"远看要变空盘"，
性能措施不能以改用户可见画面为代价。

| # | 动作 | 关键路径 | 状态 |
| --- | --- | --- | --- |
| 1 | 删除 `TelescopeImageRig.setFrozenCover` / `frozenCover` / `FROZEN_COVER_COLOR` | `telescope/adapter/TelescopeImageRig.kt` | ✅ 已删 |
| 2 | 删除 `TelescopePanelRig.setPreviewFrozen` / `previewFrozen`（不再 `setStarsVisible(false)`） | `telescope/adapter/TelescopePanelRig.kt` | ✅ 已删 |
| 3 | `COVERED` 档只保留 `setProximity`（眼距淡出）与"不推进采样" | `telescope/adapter/TelescopeAssemblyRig.kt` | ✅ 已改 |
| 4 | 保留 `HIDDEN` 档（> 2.20 m 不透明度到 0，画面本来不可见） | 不变 | ✅ 不变 |

**不变式**：

> 任何一档里，只要支架屏 / 目镜的 `不透明度 > 0`，屏幕上就必须能读出**同一帧或更早的星场画面**；
> 不允许出现"只有边框 / 刻度 / 准星、星场层被关掉"的形态。

**结构性锁**：三个方法 / 常量已从源码删除，任何人想回到"盖板"路径都要先恢复一个被删掉的 API，
并在 code review 里解释为什么 —— 比一条单测断言更难被绕过。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 真机 `telescope status`（修复前） | `距离=1.737m` → `层=c1s0m1r1u0`（星场层 0） | 真机已验证（现象与故障段） |
| 真机画面（修复前） | 用户报告"长方形白色区域" | 真机已验证（人眼） |
| **真机 `telescope status`（修复后）** | `距离=1.799m` → **`层=c1s1m1r1u0`**（星场层 1），`画面=1帧(24.0ms)`、`准星=黄（未锁定）`、`星=170` | **真机已验证**（2026-12-08 04:08，会话 `20261208-040551-r10-r13-bug0305-0307`） |
| 真机画面（修复后，人眼） | **未看** | `未验证` |
| 模拟器（修复前） | 贴近目镜（0.6 m）时 `ACTIVE`，看不到本缺陷 | 模拟器已验证（掩盖了缺陷） |

**未验证的部分**：

- 修复后真机人眼：1.5–2.0 m 处支架屏是否真的画出星场（层位 `s1` 只能说"没被关掉"，**不等于像素在**）；
- `HIDDEN` 档（> 2.20 m）下支架屏是否也应完全隐藏（现在只是不推进）；
- 撤掉盖板后 `ST/telescopeView` 的帧耗时（应回到 1.17–1.9 ms，需要再量）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "*TelescopeVisibility*"
```

人工 / 日志判据：

- `telescope status` 在 1.5–2.0 m 处必须出现 `层=c1s1m1r1u0`（星场层为 1）；
- 截图：支架屏区域必须有非白底纹理（`pico-cli capture screenshot --spatial`）。

## 7. 踩坑教训

1. **"降级"必须只降"没人看时的工作"，不能改"有人看时的画面"**：`COVERED` 档的定义是
   "像面仍可见但已停止更新"，但实现改成了"换一块单色板" —— 玩家第一眼看到的是故障。
2. 性能措施要有**画面前后对比**的验收，而不只是帧耗时：这一轮的 606 号用例
   （`TelescopeVisibilityGateTest`）全绿，但没人看"冻结后屏幕上有什么"。
3. 用户会把这读成"无需求异常改动"——它确实是。**下次动别处的性能时，不要顺手改一个用户没提的界面状态。**

**如果只能留一句**：远处冻结算性能，改画面不算。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-08 | 真机 | 距目镜 1.74 m 看支架屏 | —（首次） | — |

## 9. 未决 / 边界

- 本缺陷是"无需求的异常改动"，是否**整体回退** `TelescopeVisibilityGate`（连 `HIDDEN` 也撤）
  还是只撤画面改写，需要开发人员裁决；两案的帧预算差异要再量一次（1.17–1.9 ms / 帧）。

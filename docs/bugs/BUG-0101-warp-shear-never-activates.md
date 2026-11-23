# BUG-0101：疾驰档从来没进去过 / 高速跃迁窗外明明该熄天球，却一直在正常显示

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-15 |
| 最后更新 | 2026-11-15 |
| 状态 | 已修复 · 待真机人眼 |
| 复现次数 | **1** |
| 影响模块 | `warp`（触发判据）、`navigation`（天球剖面）、`tablet`（组合根） |
| 回归锁 | `WarpShearVisionTest.逼近接管不算退出但表演要退出` |
| 相关文档 | [`design/warp-vision-filter.md`](../design/warp-vision-filter.md) §1 · [`changes/2026-11-15-warp-vision-filter.md`](../changes/2026-11-15-warp-vision-filter.md) §4 |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：（本轮无用户原话，是**自查发现**——按设计稿 R1，`tier ≥ JUMP_SECTOR` 的巡航段
> 应该熄天球，但模拟器日志里一行 `WARP-SHEAR` 都没有）

| 关键词 | 说明 |
| --- | --- |
| `WARP-SHEAR` | 进 / 出疾驰档各打一行；一行都没有 = 判据从未为真 |
| 疾驰档 / 跃迁疾驰 / `WARP_SHEAR` | 剖面名 `SkyProfile.WARP_SHEAR`、标签"跃迁疾驰档" |
| `SKY-PROFILE: 已应用跃迁疾驰档` | 该剖面生效时必打这一行 |
| 熄天球 / 窗外还有星空 / 天球没撤 | 玩家视角：高速档窗外应该只剩光束，实际还是整张星空 |
| `GALAXY-SKY: 排入` / 每 0.5 s 一张 | 连带症状：烘焙队列没停，仍在排队 |

**可观察的行为**：

- 模拟器 `warp lock chart:group/5064336/g0` + `lever 1`，档位日志一路升到 `JUMP_OBSERVABLE`
  （`FLIGHT-TIER: … → JUMP_INTERGALACTIC → … → JUMP_OBSERVABLE`），但 logcat 里
  **`WARP-SHEAR` 与 `已应用跃迁疾驰档` 都是 0 行**，`SKY-PROFILE` 仍停在 `母星系档`。

**不成立的行为**（用来排除误解）：

- **不是** `SkyProfile.WARP_SHEAR` 没接上：把判据临时改成常量 `true` 时剖面能正常切、日志能打。
- **不是**档位没升上去：同一批日志里档位升到了顶档。
- **不是**"没在 `TRANSIT`"：`WARP-PHASE: CHARGING → TRANSIT` 早在进档前就打过了。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`emulator-5554`，宿主 GPU） |
| 前置 | 任一跨行星系目标；`warp lock` + `lever 1` |
| 步骤 | 1. 锁定目标 → 2. 推杆到底 → 3. 等档位升到 `JUMP_SECTOR` 及以上 → 4. `adb logcat -s SpaceTraveler \| Select-String WARP-SHEAR` |
| 触发概率 | **必现**（判据恒为假） |

## 3. 根因

**一句话**：触发判据里的"逼近未接管"（`!approachPhase.isControlling`，含 `APPROACH`）
与档位选择规则在时间尺度上**必然重叠**，于是"纯巡航段"永远不存在，
判据恒为假。

- 根因 A（路径：`warp/WarpShearVision.kt:isActive` 原写法
  `inTransit && !approachPhase.isControlling && tier ≥ JUMP_SECTOR`）：

  `ApproachPhase.isControlling = (APPROACH || PERFORMANCE)`。所以"进 `TRANSIT` 的同时
  逼近没开始"才允许疾驰 —— 这是把"光点段"也算成了必须显天球的段。

- 根因 B（路径：`warp/WarpApproachPlanner.kt:shouldBegin` 与本轮的距离分级档位）：

  档位按 **`距离 ÷ 60 s`** 选（见 `tierForDistance`），而逼近视界按
  **`secondsToArrive ≤ budget.totalSeconds`** 判，预算 `T_transit` 是 **10–100 s**。
  60 s 落在 10–100 s 区间内 ⇒ **一条按 60 s 标定的航段，一进 `TRANSIT` 就已经落在视界里**，
  逼近从第一帧接管到最后一帧。

**两条都成立，且必须同时成立才造成现象**：A 让 `APPROACH` 也算退出，B 让 `APPROACH`
覆盖整段飞行。任何一条单独存在都不会造成"一次都没进过"（A 单独存在时，只要有一段
没被逼近覆盖就会进档；B 单独存在时若判据只排除 `PERFORMANCE` 也照样能进档）。

**为什么以前没发现**：判据是**纯函数写对过一次就再没人看**的地方；而"进档"没有独立的
自检日志 —— 只有进档成功才打 `WARP-SHEAR`，进不去就**静默**。设计稿 §1 当时写的
"逼近之后必须退回普通档"也是照着同一个错误前提写的，文档与代码互相印证，谁都发现不了。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 判据从「逼近未接管」收窄为「逼近相位 ≠ `PERFORMANCE`」 | `warp/WarpShearVision.kt` |
| 2 | 同步改组合根与设计稿里三处"逼近一接管就退出"的措辞 | `tablet/PortholeEditorHost.kt` · `design/warp-vision-filter.md` §1 |
| 3 | 单测把相位边界写成可失败的断言（原来只测"逼近接管不算"，把错误口径**锁进了测试**） | `warp/WarpShearVisionTest.kt` |

**不变式**：

> `isActive(tier, inTransit, phase)` 为真 ⇔ `inTransit` 且 `phase != PERFORMANCE`
> 且 `tier.ordinal >= JUMP_SECTOR.ordinal`。**`APPROACH` 必须仍为真**
> （逼近前 90% 窗外只有目标一个光点，这一段仍是疾驰）。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测 | `WarpShearVisionTest` 4 条相位断言（`CRUISE` 假 / `APPROACH` 真 / `PERFORMANCE` 假 / `DONE` 真）全绿 | `JVM 已验证` |
| 模拟器日志 | 修复后同一操作路线：`20:24:38.676 WARP-SHEAR: 进入 档位=星区跃迁 色层=#A9D4FF α=0.08 光束最长=2.4 m` → `SKY-PROFILE: 已应用跃迁疾驰档 全景底=false 星点=false 深空=false`；`20:26:11.139 WARP-SHEAR: 退出 档位=星系际跃迁` → `已应用母星系档 全景底=true` | `模拟器已验证` |
| 复核 | 同日 `20:41:45`、`20:43:23` 两次复现同样的进出对 | `模拟器已验证` |

**未验证的部分**：

- **观感**（窗外真的黑了没有、光束是不是直的）：模拟器空间层截不到窗外（KB C20），
  只能戴真机眼镜看。
- 退出/进入是否**抖动**：见 §9 第 1 条，本修复没动逼近调度。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.warp.WarpShearVisionTest"
```

人工 / 日志判据（无法 JVM 化时）：

- `warp lock chart:group/5064336/g0` + `lever 1`，8 s 内必须出现 `WARP-SHEAR: 进入`；
- 进档那一帧必须紧跟 `SKY-PROFILE: 已应用跃迁疾驰档`，且此后**不再出现** `GALAXY-SKY: 排入`；
- 逼近表演开始时必须出现 `WARP-SHEAR: 退出`。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"没发生"比"发生错了"更难发现**：进档才打日志 ⇒ 进不去就完全静默。凡是"某状态
   应当周期性出现"的东西，都要有一条"没进来"的日志或自检，否则第一次发现它靠的是
   用户抱怨窗外没变。
2. **两套时间尺度必须放在一起看**：档位按 `距离 ÷ 60 s`，逼近按 `上限 × 10–100 s`。
   各自看起来都对，叠起来就是"60 s 永远落在预算区间内"。凡是"两个模块各自算一个视界"
   的地方，都要问一句"它们的交集是否覆盖了全部时间"。
3. **写错的判据会被单测锁住**：首版测试写的是"逼近接管就不算疾驰"，于是修复时
   **测试先红**——这是好事（说明锁住了行为），但也说明**测试只能锁口径，锁不住口径对不对**。
   判定口径对不对只能靠"这个状态下玩家该看到什么"这个物理/需求问题。
4. **文档与代码互相印证不等于对**：设计稿当时照着错误前提写，代码照着设计稿写。

**如果只能留一句**：判据里出现"未接管 / 没开始 / 不活跃"这类**否定式**状态时，
先问"这个否定状态在整段里到底能占多久"，再决定要不要用它。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-15 | 模拟器 | `warp lock chart:group/5064336/g0` + `lever 1`，档位升到 `JUMP_INTERGALACTIC` 仍无 `WARP-SHEAR` | —（首次） | — |

## 9. 未决 / 边界

1. **逼近 `PERFORMANCE` 抖动**：模拟器上出现过 `20:26:11` 退出 → `20:26:16` 又进入，
   中间白做一次全景重烘。这是逼近相位在 `APPROACH` / `PERFORMANCE` 之间来回切，
   与判据无关；修法是在逼近调度里加迟滞（`PERFORMANCE` 一旦开始就不许回 `APPROACH`）。
   **本修复没动它**，因此疾驰档仍会闪断一次。
2. **真机观感**没验：熄天球后的黑场跳变是否需要 0.3 s 色层过渡，待真机看。

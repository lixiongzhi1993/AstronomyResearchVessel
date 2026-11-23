# 修改报告：P1-A5 跃迁完备（飞越记账 + 预加载超时 + 天图失败改黑底）

- 日期：2026-11-22
- 触发：缺口关闭计划 P1-A5（缺口 #7 / #22）；负责人选定 `PASSED_BY` 口径为 `dead_end`、
  A5 顺序为"先 ③ 再进 A7"
- 影响面：需求（M1 放行条件的表述）· 设计（[`galaxy-model-and-approach.md`](../design/galaxy-model-and-approach.md) §4.1/§4.4、
  [`approach-pacing-and-sky-follow.md`](../design/approach-pacing-and-sky-follow.md) 换天失败口径）· 代码（`flight`、`universe`、`tablet` 组合根、`debug`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计修正 | 设计文档写"一个成员都取不到 ⇒ 按错过处理" | 分两件事：**飞越**（`PassedByRecord`，到了但无下一级）与**错过**（`MISSED`，没入档就飞过去） | 负责人 2026-11-22 选项 `dead_end`；缺口 #7 |
| 2 | 行为补充 | 抵达死路结构只清目标，日志里看不出来 | 清目标的同时排一条 `PassedByRecord`；组合根打 `WARP-ARRIVE: 飞越 … · 未换天`，**不**调 `applySkyProfileOf` | 缺口 #7「事后无法归因」 |
| 3 | 行为补充 | 预加载后台任务卡住 ⇒ 门 1 永不开，飞船一直飞 | `Loading` 超过 **15 s** 转 `Failed`（原因写明超时）⇒ 门 1 放行，改走现场生成 | 缺口 #22；`ArrivalPreloadTimeout` |
| 4 | 事实更正 | 计划把"窗口到期会飞越"当现网行为 | 排查结论：`DEAD_END` 现网**不可达**（无成员 = `TERMINAL`；星体不可跃迁；杆位判据已按 BUG-0106 删除）⇒ 飞越是兜底路径 | 见 §2.3 |
| 5 | 行为补充 | 天图烘不出来 / 绑不上去时**保留当前底图**（= 上一颗星系的天） | 改**黑底**（`ProceduralSkyFallback` → `BLACK_SKY`），保留星空层 / 深空层由剖面单独控制 | 缺口 #22 后半；第一性原理 §二「不许伪造观感」 |
| 6 | 调试新增 | 失败分支只能靠 OOM 触发，模拟器无法验收 | `sky fail [星系id]`：把该键当场判为烘不出来（只改缓存失败账本） | 验收纪律：模拟器实现效果为准 |

## 2. 每条变更的展开

### 2.1 飞越与错过分开记账

- **原来的设计**：`FlightSession.releaseAfterWaypoint` 只清目标，记 `overshotTargetKind`；
  组合根只在 `ARRIVED` / `MISSED` 上有日志。抵达一个"无处可落"的结构与"充能没完成"
  在日志里都只能看到"目标没了"。
- **新的设计**：
  - `PassedByRecord(arrived, location, reason)`，队列 `pendingPassedBy`，由 `drainPassedBy()` 一次取空；
  - 记账点放在 `releaseAfterWaypoint`（四个调用点：死路 / 下潜计划缺 `nextTarget` / `续飞失败` / 显式要求不停）。
    放一处而不是四处，避免漏记；
  - `location` **原样带出**：飞越不换天，组合根据此**跳过** `applySkyProfileOf`，
    只打 `WARP-ARRIVE: 飞越 <名字> · 未换天 · <原因>`。
- **为什么改**：缺口 #7 的核心不是"状态名"，而是"事后能不能归因"。
- **影响**：`FlightSession`、`PassedByRecord.kt`（新）、`PortholeEditorHost.handleWarpExit`。
- **没覆盖的**：`OVERSHOOT` 分支与死路共用同一条路（生产已不走）。

### 2.2 预加载超时与降级

- **原来的设计**：`ArrivalBodyPreload` 只有 `Ready` / `Failed` 放行门 1；
  `Loading` 可以无限持续（任务卡死、线程池被更早的任务堵住）。
- **新的设计**：
  - 纯函数 `ArrivalPreloadTimeout.overdue(startedAtMillis, nowMillis)`，上限 **15 s**
    （依据：8 个 5 329 顶点网格连续创建实测 7.9 s，取约 2 倍；KB 06 §7.4.1 第 3 条 / BUG-0049）；
  - `stateOf()` 是唯一状态出口：`Loading` 超时被**提升**为 `Failed(reason="预加载超时 …")` 并写回；
  - 降级口径 = **放行到站**，由主线程按非预加载路径现场生成（`showArrivalOf` 本来就有这条路），
    日志 `ARRIVAL-PRELOAD: 落点 … 失败（预加载超时 15s …），放行到站`。
- **为什么改**：缺口 #22。宁可到站时卡一下，也不要飞船一直飞、玩家只能重启。
- **影响**：`ArrivalBodyPreload.kt`、`ArrivalPreloadTimeout.kt`（新）。
- **没覆盖的**：超时后主线程现场生成仍可能耗 2–8 s（这是既有路径，不是本次引入）。

### 2.3 天图烘不出来：改黑底，不保留上一颗星系的天

- **原来的设计**：程序化档换天靠 `applyPendingProceduralSky` / 跟随层逐帧取 `takeReady`。
  烘焙失败时缓存只记一笔 `failed`，组合根**什么都不做** —— 窗外继续挂着上一颗星系的贴图。
- **新的设计**：
  - 纯函数 `ProceduralSkyFallback.backdropFor(BakeStatus)`：
    `READY → SHOW_BAKED_SKY`、`BAKING → KEEP_PREVIOUS`、`FAILED → BLACK_SKY`；
  - 组合根 `dropProceduralSkyToBlack`：先换 `sharedVoidSkyTexture()` 再关旧图（顺序反了会有一帧采样到已释放纹理）；
  - 判据在**两处**每帧判一次（失败时机不确定，剖面应用时往往还在 `BAKING`）：
    `applyPendingProceduralSky`（抵达换天）与跟随层重烘路径；
  - "注册两次都失败"也按 `FAILED` 算 —— 与"烘不出来"对玩家的后果相同；
  - 同一星系只打一行 `SKY-PROFILE: … → 改黑底`，且 `dropProceduralSkyToBlack` 幂等（二次进入直接返回），
    避免逐帧重绑同一条黑底（那会每帧刷一条 `PORTHOLE-SPACE` 日志）。
- **为什么改**：缺口 #22 后半。保留上一颗星系的天 = 告诉玩家"这里就是那儿"，
  比黑底（= 没画出来）更糟。黑底只撤掉程序化底图，星空层 / 深空层仍由剖面控制。
- **影响**：`ProceduralSkyFallback.kt`（新）、`GalaxySkyTextureCache.hasFailed`、
  `SkyFollow.onDropped`（读数不再声称窗外有那张图）、`PortholeEditorHost` 三处接线。
- **没覆盖的**：GPU 侧 `TextureResource.create` 仍有 0.8 s 主线程代价（既有欠账，见审查 `code-review-2026-11-14-gpu.md`）。

### 2.4 调试注入：`sky fail [星系id]`

- **原来的设计**：只能等真实生成失败（OOM / 参数越界），模拟器上造不出来。
- **新的设计**：`GalaxySkyTextureCache.markFailedForDebug(key)` 只往失败账本写一笔
  （顺手清掉在飞 / 已就绪的同键位图），`sky fail` 指令把它接到"当前窗外那颗"。
  之后走的是**产品判据**（`proceduralSkyBackdropOf` → `dropProceduralSkyToBlack`），注入只替代"失败"这一事实。
- **为什么新增**：验收纪律要求"以模拟器实现效果为准"；这条分支没有注入就永远是 JVM 单测结论。
- **影响**：`DebugCommand.SkyBakeFail`、`DebugCommandParser.parseSky`、`PortholeEditorHost.skyBakeFailLine`。
- **没覆盖的**：调试后门，不参与产品路径；真机上同样可用（局域网指令通道）。

### 2.5 事实更正：`DEAD_END` 现网不可达

排查代码后确认：

| 曾经会走死路的场景 | 现在走哪 |
| --- | --- |
| 团 / 星系没有登记成员 | `TERMINAL`（2026-11-16 改为"落在结构自身"） |
| 抵达行星系 | `TERMINAL`（10 s 窗口 → 落点） |
| 抵达星体 | 星体**不可跃迁**，`lockTarget` 后根本不会入档 |
| 到站仍压在越界档 | 判据已删（BUG-0106；生产调用一律 `overdrive = false`） |

因此 M1 放行条件里"窗口到期会飞越"这句**不能按现网行为读**，已改为
"飞越分支存在且可归因，但当前不可达"。这也解释了为什么模拟器造不出飞越。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`design/galaxy-model-and-approach.md`](../design/galaxy-model-and-approach.md) | §4.1 注：无成员按终点；新增 §4.4「飞越与错过」表，删除"越界档冲过去"判据，补 8° 补锁 |
| [`design/approach-pacing-and-sky-follow.md`](../design/approach-pacing-and-sky-follow.md) | 换天失败口径：烘不出来 / 绑不上去 ⇒ 改黑底（`ProceduralSkyFallback`），新增 `sky fail` 取证指令 |
| [`plans/2026-11-22-gap-closure-plan.md`](../plans/2026-11-22-gap-closure-plan.md) | §9 A5 行改为"完成（①②③）"；§10 缺口 #7 / #22 标记已闭环 |
| [`handover/handoff-2026-11-22.md`](../handover/handoff-2026-11-22.md) | §18 ①②；§19 ③ 与实测读数 |
| `docs/index/files.md` | 新文件探针（`PassedByRecord.kt`、`ArrivalPreloadTimeout.kt`、`ProceduralSkyFallback.kt`、两个测试） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM `ArrivalBodyPreloadTest`（假时钟 + 永不执行的线程池） | 差 1 ms 不放行；到 15 s 转 `Failed` 且放行；原因含"超时" | 未验证（JVM 单测） |
| JVM `FlightSessionPassedByTest` | 正常到站**不**留飞越记录；队列不重复消费 | 未验证（JVM 单测） |
| JVM `ProceduralSkyFallbackTest` | `READY / BAKING / FAILED` 三种阶段各自映射到对的做法 | 未验证（JVM 单测） |
| JVM `SkyFollowTest`（`天图判为烘不出来之后读数不再声称窗外有那张图`） | `onDropped` 之后 `窗外键=-`，待烘槽仍占着该键（不重排） | 未验证（JVM 单测） |
| JVM `DebugCommandParserTest`（`sky fail`） | 带一个 id / 不带 id 均可；多余参数与 `sky fails` 被拒 | 未验证（JVM 单测） |
| JVM 全量 `:app:testDebugUnitTest` | **2968 例 / 0 失败 / 1 skipped**（基线 2957，+11） | 未验证（JVM 单测） |
| 模拟器 `emulator-5554`：`warp lock chart:group/1014` → `lever 1` | 团 → 星系两级 `WARP-WAYPOINT` 下潜；`ARRIVAL-PRELOAD: 落点天体就绪（后台） chart:group/1014/g0/s4 …`；`ARRIVAL: … 落点距=0.000AU`；全程无「预加载超时」 | `模拟器已验证`（正常路径未回归） |
| 模拟器健康路径：`sky procedural` | `GALAXY-SKY: bind ok 键=chart:group/5064336/g0|r27|h0` + `SKY-FOLLOW: 已换上跟随天图`，**无**「改黑底」 | `模拟器已验证` |
| 模拟器失败分支：`sky fail`（改前/改后同视角各一帧，`nav aim window`） | `GALAXY-SKY: 调试注入——天图判为烘不出来` → `PORTHOLE-SPACE: 星空贴图已替换` → `SKY-PROFILE: … → 改黑底` 各 1 条；读取 `窗外键=-`；帧差**只落在舷窗矩形内**（8×8 分块：窗外行 0.0，窗内块 13–25 → 0–5），全图均值 65.42 → 59.67，逐像素平均差 5.75、窗外区域 0 | `模拟器已验证` |
| 模拟器触发飞越 | **造不出**（`DEAD_END` 不可达，见 §2.5） | 未验证 |
| 模拟器触发预加载超时 | **未做**（需要人为制造后台卡死） | 未验证 |

## 5. 未决问题

1. 「飞越」是否值得做成可达的产品行为（例如"窗口到期不拉杆就飞越"）？
   这需要一个产品取舍：现在到站一律捕获。**未拍板前不动**。
2. M1 放行条件里"窗口到期会飞越"已按 §2.5 改为"存在且可归因、当前不可达"；
   若第 1 项拍板为"要可达"，这条口径要再改一次。
3. 天图烘焙失败后，跟随层若飞到**另一个桶**会排一次新烘焙并重新绑图 —— 那是"新的位置该有新天图"，
   属于预期行为，本次未加防护（也无需加）。

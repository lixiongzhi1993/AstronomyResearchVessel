# BUG-0098：锁着目标跃迁，最高档就弹 10 秒窗口，跳出后落虚空且锁定被清

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-15 |
| 最后更新 | 2026-11-15 |
| 状态 | 已修复 · 待模拟器人眼 |
| 复现次数 | 1 |
| 影响模块 | `flight` / `warp` |
| 回归锁 | `FlightSessionWarpTest`（逐级降档 / 升档上限 / 半路退出保锁 / 显示目标）· `WarpTransitTest`（航点不开窗 / 取消保锁）· `TierControllerTest.锁行星系时杆顶也升不过行星系跃迁` · `WarpDescentTest` |
| 相关文档 | [throttle-tiers-and-warp.md](../design/throttle-tiers-and-warp.md) §4.5.3 · [galaxy-model-and-approach.md](../design/galaxy-model-and-approach.md) §4.1 · [修改报告](../changes/2026-11-15-warp-descent-sequence-and-lock-retention.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「有目标跃迁时序不对，按照设计应该是先逐级加速到对应天文结构级别的跃迁速度，
> 抵达目标结构时降 1 档继续飞向下 1 级天文结构 …… 直到降档到行星系级跃迁时，
> 在抵达目标之前有 10 秒抵达目标跳出空窗期。当前测试发现会在**跃迁最高档位**就出现
> 10 秒跳出空窗期，跳出后**落在虚空且目标锁定被解除** …… 没有根据抵达目标层级自动降档的步骤。」

| 关键词 | 说明 |
| --- | --- |
| `10 秒跳出空窗期` / `倒计时` / `退出窗口` | `WarpTransit.exitWindowSecondsLeft`、`COUNTDOWN_SECONDS` |
| `最高档位就出现窗口` | 锁着行星系却升到了 `JUMP_OBSERVABLE` |
| `落在虚空` | 跳出后走 `exitWarpToVoid` |
| `目标锁定被解除` | `WARP-TARGET: 清空`、`warp.reset()` |
| `没有自动降档` | `WarpDescent.planDescent` 从未被调用到 |
| `分数段手动飞行` | 航点续飞把整段日心距离当航段行程 |

**可观察的行为**（锁星系团 / 星系，把推力杆推到越界档）：

- 档位一路升到 `JUMP_OBSERVABLE`（设计上限应是目标层级），中途没有任何降档；
- 抵达上级结构（团 / 星系）那一刻，HUD 直接出现 10 秒倒计时，而不是"降一档转向下一级"；
- 倒计时内把杆拉回 → 跳出跃迁，落在虚空，`warp.target` 被清空；
- 若不跳出，航点续飞要飞几十分钟到几小时（航段行程被算成整段日心距离），
  玩家只能"飞一段 → 手动重新锁 → 再飞一段"。

**不成立的行为**（用来排除误解）：

- **不是**"窗口本身不该存在"：最终落点（行星系）抵达前必须有 10 秒窗口。
  错的是**上级结构（团 / 星系）到站也开窗**。
- **不是**"跃迁档升不上去"：升档本身正常，缺的是**上限**与**逐级下潜**。
- **不是**"拉杆不该落虚空"：半路退出落超巡虚空是设计（方案 §7.1）。
  错的是半路退出**顺手把玩家的锁定偷走**。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 / 真机（玩家实机复现）；JVM 可把整条时序钉住 |
| 前置 | 星图里锁定一个**星系团或星系**（上层结构）；推力杆推到越界档 |
| 步骤 | 1. 锁定团 / 星系 → 2. 杆推到底，等档位逐级升 → 3. 抵达上级结构那一刻看 HUD |
| 触发概率 | 必现（只要锁的是上层结构且在最高档抵达） |

## 3. 根因

**一句话**：「到站」只有一种语义（开 10 秒窗口），「能升到多高」没有上限，
「半路退出」又把锁定当成可随手丢弃的中间状态 —— 三件事合起来让逐级下潜永远走不到。

- 根因 A（路径：`TierController.advance`）：升档只看杆位与按住时长，**不看锁定目标的天文结构层级**
  ⇒ 锁行星系也能一路升到 `JUMP_OBSERVABLE`（速度是行星系跃迁上限的数倍）。
  现象里的"跃迁最高档位"就是这条。
- 根因 B（路径：`WarpTransit.tick` 的 ④ 分支）：剩余时间归零时**无条件**开 10 秒窗口并返回
  `NONE`，`ARRIVED` 要再等 10 秒窗口走完才发出 ⇒ 团 / 星系的到站被当成"终点"，
  下潜被推迟 10 秒；玩家在窗口里拉杆，走的是"被捕获"那一支，看起来就是"在最高档跳出"。
- 根因 C（路径：`FlightSession.exitWarpToVoid` / `WarpTransit.abort`）：退出路径无条件
  `warp.reset()`，`abort()` 也没有"保留锁定"的参数 ⇒ **任何**中途退出都清目标。
  这直接违反"解除锁定只有三条路（手动 / 抵达 / 错过）"，也是"跳出后还得重新锁"的成因。
- 根因 D（路径：`FlightSession.descendToWaypoint`）：航点续飞时把**子结构自己的日心距离**
  当成航段行程（65 Mly 的团之后再飞成员星系的 65 Mly）⇒ 航段长到几小时，
  玩家只能分段手动飞。更深一层：上一段行程被写回 `warp.target.distanceLightYears` 之后，
  下一次减法又会拿它当"上级几何"，算出两万光年这种假航段。
- 根因 E（路径：`FlightSession.predictedLanding` / `arriveAtTarget`）：落点每帧按**当前船头**重算，
  而"提前生成哪颗星的天体层"与"真正停靠的那一颗"各算一次 ⇒ 漂移
  （预告了一个行星系、真到了另一个，观感是"到站后中央天体不在该在的位置"）。

**为什么以前没发现**：现象只在"锁上层结构 + 杆推满"时出现；HUD 的 10 秒倒计时看起来像
"正常到站"，而 `WARP-TARGET: 清空` 只说明"锁定没了"，不说明是谁清的。
另外航段行程的错误量级（小时级）在模拟器上要真等半小时才看得出，靠人眼验收不可能覆盖。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 升档上限 = 锁定目标的天文结构层级（行星系 → 行星系跃迁；星系 → 星系跃迁；团 → 可观测跃迁）。到顶后按住时长清零，杆顶按着也不会"补升" | `TierController.advance(upshiftCeiling)` · `FlightSession.upshiftCeilingFor` |
| 2 | 10 秒窗口只给**最终下行行星系**；团 / 星系到站直接 `ARRIVED` → 下潜 | `WarpTransit.tick(exitWindowAllowed)` · `FlightSession.advanceWarp` |
| 3 | 航点下潜：降一档（不跳级）+ 速度按新档对数重标定（不清零）+ 转向落点链上的下一级 | `WarpDescent.planDescent` · `FlightSession.descendToWaypoint` |
| 4 | 航段行程 = 子结构与上级的**真实距离差**，并取"径向差最小"的边缘成员；下限 = 新档满杆 1 秒行程（防 0 光年航段当帧到站） | `WarpDescent.legDistanceLightYears` · `WarpLanding.edgeMemberOf` |
| 5 | 上级几何从**星表**取（航段副本的 `distanceLightYears` 已被改写，不能当上级） | `FlightSession.catalogGeometryOf` |
| 6 | 落点在**锁定那一刻**定好，落点预告 / 下潜方向 / 到站停靠共用同一份 | `FlightSession.lockedLanding` · `plannedChildOf` |
| 7 | 半路退出（拉杆 / 确认）**保留锁定**；只有手动解除 / 抵达 / 错过才清 | `WarpTransit.abort(retainTarget)` · `FlightSession.exitWarpToVoid(retainLock)` |
| 8 | 导航栏只报最初锁定的结构名，航段目标只驱动物理与剩余时间 | `WarpTransit.displayTarget` · `navigationTarget` |

**不变式**：

> 锁着上层结构跃迁时，档位单调升到该结构对应档位后停住；每抵达一级上级结构，
> 档位恰好降一档、画面只在该级是一次 `TIER_SHIFT` 抖动；10 秒窗口只在目标行星系前出现；
> 半路退出后 `warp.target` / `displayTarget` 与退出前一致。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 单测 | `FlightSessionWarpTest.团到星系到行星系 逐级降档并最终落点`（6 段时序：团 → 星系 → 行星系 → 落点，且第二段航程 < 10 ly，不是 20 000 ly）· `锁行星系时推到底也只升到行星系跃迁` · `半路退出跃迁不解除目标锁定` · `航点续飞时导航只报最初锁定的结构` · `到站时还压着越界档会越过目标并放开锁定` · `WarpTransitTest.航点到站不开 10 秒窗口而是直接抵达` · `半路取消保留锁定与显示目标` · `航点续飞之后导航仍报最初锁定的结构` · `TierControllerTest.锁行星系时杆顶也升不过行星系跃迁` · `WarpDescentTest` 4 例 · `WarpLandingTest` 4 例 | `模拟器已验证`（JVM 全量 196 文件 / 1844 例，0 失败） |
| 模拟器日志 | 调试链路可用（`status` / `tier` / `lever` 均生效），但**锁定深空目标**没有可注入的入口（模拟器不给手柄位姿，KB C13），整条时序未能在设备上跑到 | `未验证` |

**未验证的部分**（不许省略，没有就写"无"）：

- 设备上"锁星系团 → 逐级升档 → 两级航点下潜 → 行星系 10 秒窗口"的**端到端时序**未跑；
  依据是 JVM 把同一批状态机（`TierController` / `WarpTransit` / `WarpDescent` / `FlightSession`）
  串起来跑过，且模拟器上档位 / 杆位注入、`SYSTEM-DETACH` 副作用都正常。
- 下潜那一刻的人眼观感（转向幅度、震动、窗外由"正在接近的星系"切到"某个行星系"）未验。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.flight.FlightSessionWarpTest"
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.warp.WarpTransitTest"
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.warp.WarpDescentTest"
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.flight.TierControllerTest"
```

日志判据（有输入链路时）：

- 逐级升档：`FLIGHT-TIER: SUPERCRUISE → JUMP_SYSTEM → JUMP_GALAXY → JUMP_OBSERVABLE`，
  到目标层级后**不再出现**下一行升档；
- 航点到站：出现 `WAYPOINT` 降档（`FLIGHT-TIER: … → … 原因=航点下潜`）且**没有** 10 秒倒计时读数；
- 行星系到站：HUD 倒计时出现且 `WARP-TARGET` 在拉杆后才变 `无`；
- 半路退出：跳出后 `WARP-TARGET` 仍是原来的结构名。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"到站"不是一个语义**。同一个 `剩余时间 = 0` 在两种结构上含义相反（航点要续飞、终点要停），
   把它写成一个分支，就必然把其中一种做错。判定必须先看**目标层级**，再看时间。
2. **上限属于"意图"，不属于"输入"**。玩家压着越界档表达的是"再快"，不是"快过我要去的地方"。
   速度上限从锁定目标推导（`upshiftCeilingFor`），而不是让玩家自己记着别推满。
3. **改目标必须改显示目标**。航点续飞把 `target` 换成子结构之后，HUD 若读 `target` 就会
   在导航栏里报"某个行星系"——那泄露了本该是"伪随机落点"的后台数据。物理目标与显示目标必须分开两个字段。
4. **中间状态不是垃圾**。半路退出时"目标还在前方"是一个合法状态；退出逻辑顺手 `reset()`
   等于把玩家的意图当临时变量丢掉。凡是"清状态"的代码，都要能回答"这是不是三条解除路径之一"。
5. **航段的量纲**：日心距离 ≠ 航段行程。凡是拿"两个天体的距离"做减法的地方，
   都要先问"这两个量的原点是不是同一个"（`catalogGeometryOf` 就是为这条存在的）。

**如果只能留一句**：`剩余时间归零` 只能说明"到这一段了"，不能说明"到了" ——
到没到要看层级，退没退要看是不是三条解除路径之一。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-15 | 真机（用户实测） | 锁星系团 / 星系，杆推满，最高档到站 | —（首次） | — |

## 9. 未决 / 边界

- **航点下潜时玩家仍压着越界档**：现行是"航点一律下潜"（不管杆位），理由是负责人要求
  "抵达目标结构时降 1 档继续飞"。而 `WarpDescent.planDescent` 里仍保留 `overdrive → OVERSHOOT`
  这条规则，只在"调用方已按杆位判过"时使用。两者谁优先，等真机上试过手感再定。
- **调试试注入入口**：`warp lock <id>` 这类指令还不存在，所以设备端只能验副作用
  （档位、`SYSTEM-DETACH`），验不了完整时序。若以后要设备验，优先加这个入口，
  而不是给 `FlightSession` 加测试专用分支。
- **下潜后"还剩多久"的读数**：导航栏现在报的是航段行程折算的时间（几十秒到几分钟），
  与"到最终行星系还有多远"不是同一个量。是否要在 HUD 上区分"航段"与"总航程"，未决。

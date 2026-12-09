# BUG-0326：手势大多数无效 / 一开始好用，场景一重就"失灵"

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-09 |
| 最后更新 | 2026-12-09 |
| 状态 | 已修复（帧内有效口径 + 计数落地）· 真机复验待做 |
| 复现次数 | 1（用户真机实测报告，与 [BUG-0325](BUG-0325-hand-pinch-click-rejected-by-source-switch.md) 同一次测试的后续观察） |
| 影响模块 | `hud`（点击槽）· `tablet`（舱内手势采样与帧序） |
| 回归锁 | `TriggerClickLifetimeTest`（6 例）+ `CabinGestureStatsTest`（7 例） |
| 相关文档 | [修改报告](../changes/2026-12-09-injected-click-frame-lifetime.md) · [点击认领口径](../changes/2026-11-13-hud-trigger-claim.md) · [BUG-0325](BUG-0325-hand-pinch-click-rejected-by-source-switch.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「当前测试app，我做了很多手势操作，但是大多数无效，需要要采集手势操作数量，以及手势响应率，感觉似乎是手势操作一开始好用，很快就失灵几乎无法使用，是否存在手势指令阻塞丢弃的逻辑处理导致大量丢失手势操作指令？」

| 关键词 | 说明 |
| --- | --- |
| 手势大多数无效 | 用户主诉；捏合 / 点击后无动作 |
| 一开始好用很快就失灵 | **关键时序特征**：与绝对时长无关，与"场景变重"相关 |
| 掐捏 / 捏合 | 系统默认点击手势（`HandGesture.PINCH`） |
| 放置星图时 | 高概率场景（星图建件 / 跨档重建是重帧） |
| 手势指令阻塞 / 丢弃 | 用户对根因的猜测，方向正确 |
| `CABIN-GESTURE:` | 本轮新增的计数行（注入 / 认领 / 丢弃归因） |
| `ST/updateHud` | 点击消费点在**帧末** |
| `TRIGGER_CLICK_MAX_AGE_SECONDS` | 旧口径 0.25 s 墙钟年龄 |
| `injectClick` / `consumeTriggerClickKind` | 注入与消费两端 |

**可观察的行为**：

- 舱内捏合（`DIRECT_PINCH`）在简单场景里能点动 HUD / 确认放置；
- 场景一重（星图放置、装望远镜、建窗、跨档重建）就"捏了没反应"，连做十几次也只有零星响应；
- 同一台设备上**越到后面越差**：画面越复杂，失效比例越高。

**不成立的行为**（用来排除误解）：

- 不是 [BUG-0325](BUG-0325-hand-pinch-click-rejected-by-source-switch.md) 的源开关拒绝：注入已经申报 `DIRECT_PINCH`，日志里不再出现连续「被源开关拒绝」；
- 不是"平台没给手"：同一批日志里有手部关节（`手帧` 有手计数在涨），分类器也判出了捏合；
- 不是剑指互斥：`剑指压制` 计数为 0（或有明确计数，与现象不同量级）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 真机（PICO Space Pro，`HAND_TRACKING` 已授权），舱内 Stage |
| 前置 | 四屏 HUD 展开；星图 / 望远镜至少一项在装配或重建；允许出现 > 250 ms 的重帧 |
| 步骤 | 1. 正常捏合点 HUD / 放置星图 → 有响应；2. 连续操作直到场景变重（星图建件、跨档、装望远镜）；3. 再捏合十几次 → 大多无动作 |
| 触发概率 | 偶发到高频（**随帧时长变长而升高**，不是固定概率） |

## 3. 根因

**一句话**：自建手势的点击在**帧首**注入、在**帧末**（`ST/updateHud`）消费，却和真实扳机共用"墙钟 0.25 s"的过期判据 ⇒ 只要这一帧超过 250 ms，这一次捏合在**同一帧内**就已经被判过期丢掉。

- 根因 A（路径：`tablet/PortholeEditorHost.kt:advanceFlight` → `flushHandClick` → `hud/adapter/ControllerRaySource.kt:consumeTriggerClickKind`）：
  帧首 `flushHandClick()` 调 `injectClick(ClickKind.DIRECT_PINCH)`，写入时刻 = **帧首**；
  `advanceFlight` 的最后一步才是 `ST/updateHud → advanceHudPointer`，在那里
  `consumeTriggerClickKind()` 用 `System.nanoTime()` 现算年龄。
  重帧（星图建件实测可到 1 s 以上）里年龄必然 > 0.25 s ⇒ 返回 `null`，点击被静默丢弃。
  这正是"一开始好用、场景一重就失灵"的形状：**丢点击的比例 = 重帧的比例**。
- 根因 B（同一条链路的第二形态）：`advanceHudPointer` 在 `hudPanelHidden` 时**帧首就早退**，
  根本不消费点击；点击留到下一帧，旧实现只能等它自己 0.25 s 过期。它不会误触发，
  但会让"这一下没反应"没有任何归因日志。

**为什么以前没发现**：

- 0.25 s 有效期是 2026-11-13 为**真实扳机**定的（防幽灵点击），当时没有"自建注入 + 帧首排队"这条链路；
- [BUG-0325](BUG-0325-hand-pinch-click-rejected-by-source-switch.md) 修完后只看"有没有出现「捏合点击已注入」"，没有看"注入之后有没有人认领 / 年龄多少"；
- 没有任何计数器把"注入 / 认领 / 丢弃原因"分开记，现象只能靠"感觉不灵敏"描述。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 点击寿命判定抽成纯函数，并区分两类来源：自建注入**帧内一律有效**，真实扳机保留 0.25 s | `hud/adapter/TriggerClickLifetime.kt` |
| 2 | 帧首 `beginFrame()`：推进帧序号，并清掉上一帧注入、没人认领的点击（防幽灵点击） | `hud/adapter/ControllerRaySource.kt` |
| 3 | 每帧在 `flushHandClick` 帧首调 `beginFrame()`；注入走同一函数 | `tablet/PortholeEditorHost.kt` |
| 4 | 新增手势计数表：手势进入次数 / 手帧 / 系统捏合帧 / 判出捏合帧 / 注入 / 认领（按消费者）/ 丢弃原因 / 本帧超龄 | `tablet/CabinGestureStats.kt` |
| 5 | 每个点击消费者都申报认领标签（出舱弹窗 / 望远镜 / 四面板 HUD / 沉浸星图）；认领后无目标单独记丢弃 | `tablet/PortholeEditorHost.kt` |
| 6 | 每 5 s（有活动时）输出一行 `CABIN-GESTURE:`；`avatar gesture status` 追加同一行 | `CabinGestureStats.tick()` / 调试回执 |

**不变式**：

> 帧首注入的点击，只要消费者在**同一帧**取走就必须接受；跨帧的自建点击必须作废。
> 两个来源各自的有效期口径由 `triggerClickLifetime(...)` 一处裁决，禁止在调用点另写年龄闸。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测 | `TriggerClickLifetimeTest` 6 例：本帧注入 + 2 s 必须 `LATE_ACCEPT`、上一帧注入必须 `EXPIRE`、真实扳机 0.1 s 接受 / 0.3 s 作废 | `JVM 已验证` |
| 单测 | `CabinGestureStatsTest` 7 例：空帧 / 系统捏合 vs 判出捏合 / 捏合边沿 / 响应率与有效率 / 过期 / 本帧超龄 / 剑指压制 | `JVM 已验证` |
| 编译 | `:app:compileDebugKotlin` 通过 | `JVM 已验证` |
| 真机 | 计数行是否出现、`本帧超龄` 是否 > 0、`过期未认领` 是否归零 | `未验证` |
| 模拟器 | 无手部追踪，只能验"注入 → 认领"（`hud click`）与计数行格式 | `未验证` |

**未验证的部分**：

- 真机上"捏合 → 认领"的实际比例（需要下一轮授权后采集 `CABIN-GESTURE:` 行）；
- 手部数据冻结（`最长捏合` 是否异常大）是否会成为第二个独立根因 —— 计数表已能判，但还没有数据。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.hud.adapter.TriggerClickLifetimeTest" --tests "com.spacetraveler.tablet.CabinGestureStatsTest"
```

人工 / 日志判据（无法 JVM 化时）：

- 开测前先 `avatar gesture reset` 清零（计数是进程内累计，不清零就只能拿两次读数相减）；
- `adb logcat -s SpaceTraveler | Select-String "CABIN-GESTURE"`：
  - 正常：`注入` 与 `认领` 同步增长，`响应率` 不是 0；`过期未认领` 只在"指着一片空白"时出现；
  - 本 bug 复现：`本帧超龄` > 0 且旧口径下 `过期未认领` 暴涨（修复后应只增长 `本帧超龄`）；
- 若 `手帧` 为空帧占绝大多数 → 属于"平台没给手"，不是本条；
- 若 `系统捏合帧` 远大于 `判出捏合帧` → 分类器阈值问题（[BUG-0302](BUG-0302-pinch-never-classified.md) 方向）；
- 若 `最长捏合` 持续涨到几百帧而玩家早已松手 → 手部数据冻结，另立一条。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"有效期"是相对来源的，不是绝对时间**：同一条点击通道里住着"帧首注入"和"异步回调"两种来源，
   用同一条墙钟阈值必然错一头。判据应该写成"它属于哪一帧"，而不是"它几秒前出生"。
2. **帧序要写进契约**：注入点与消费点分别在帧首 / 帧末，这种跨整个帧的排队关系必须显式声明，
   否则下一次给别的输入接"注入"时还会踩同一条。
3. **计数要按阶段拆**：`手势进入 / 注入 / 认领 / 丢弃原因` 是四个不同的事实，
   合并成一个"响应率"就只剩一个数，定位不到任何一行代码。

**如果只能留一句**：点击有没有效，先看它属于哪一帧，不要看它几秒前出生。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-09 | 真机 | 舱内连续捏合；星图 / 望远镜装配期间加重 | —（首次） | 与 BUG-0325 同批测试：源开关已放行，失效比例随帧时长升高 |

## 9. 未决 / 边界

- 本修复只改"点击寿命"，不改"射线指向 / 谁先认领"的优先级；
- `advanceHudPointer` 在 `hudPanelHidden` 时仍不消费点击（设计如此：收起态不响应面板点击），
  但它现在会被 `beginFrame` 明确计入"过期未认领"，不再是静默丢弃；
- 计数表是**累计值**（进程内）；做"这一轮"的实测前先 `avatar gesture reset` 清零，否则只能拿两次读数相减。
  它不落盘，进程重启即归零。

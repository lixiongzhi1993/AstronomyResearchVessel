# BUG-0267：hud-4 收起某个物体后，前方一直悬着这个物体的线框 mesh（停留直接进了布置模式）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-04 |
| 最后更新 | 2026-12-04 |
| 状态 | 已修复 · 待模拟器人眼复核 |
| 复现次数 | 1（用户报告 + 模拟器复现，同一现象两次独立观察） |
| 影响模块 | `hud`（hud-4 物品行激活）· `tablet`（组合根 `PortholeEditorHost`）· `placement`（虚影 `SummonGhostRig`） |
| 回归锁 | `HudInventoryActivationTest`（12 例：停留/点击判定 7 条 + 免疫窗 5 条）· `DebugCommandParserTest` 的 `hud click` 解析例 |
| 相关文档 | [设计 §5.3 / §5.4](../design/navigation-hud.md) · [修改报告](../changes/2026-12-04-hud-4-hover-placement.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「我注意到 hud-4，在收起某些物体的时候，似乎会立刻触发此物体的放置(bug)，
> 让前方一直悬着一个此物体的 mesh 模型」

| 关键词 | 说明 |
| --- | --- |
| `悬着一个 mesh` | 玩家看到的"东西"（不是实体，是布置模式的线框虚影） |
| `收起时立刻放置` | 收起的同一次操作 / 紧接的停留，把行翻成"未放出"后立刻进布置 |
| `hud place status` | 复现判据：必须是 `未激活`，出现 `虚影 可放置` 就是复现 |
| `hudInventoryDwell` | 停留计时（0.6 s），**唯一**能进布置的非点击入口 |
| `HudInventoryRowPolicy` / `HudRowRearmGuard` | 本次修复新增的两个纯函数零件 |

**可观察的行为**：

- 只把射线停在 hud-4 的"星图"行上（不扣扳机、不发任何指令），约 0.6 s 后
  `hud place status` 变成 `HUD-4 布置：星图 虚影 可放置 落点=(-0.87, 0.39, -1.56)m 形态=FLOOR`。
- 虚影不会自己消失：射线移开、面板收起、甚至再指着别的行，它都还挂在 1.9 m 外的前方。
- 同一次操作里"收起"先发生（行尾从 `已放出` 变 `已收起`），紧接着就进布置 ——
  对玩家就是"我把它收了，它却在我面前留下一个壳"。

**不成立的行为**（用来排除误解）：

- 不是实体没隐藏：`hud status` 里该物品确实是 `已收起`，`summon ghost` 是**线框**（按物品几何画的），
  不是实体模型。
- 不是渲染残留：`hud place cancel` 之后虚影立刻消失，实体也没有回来。
- 不是"只对星图"：驾驶组件同属"可布置"（`STAR_MAP` / `COCKPIT_GEAR`），同样会中招。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | PICO 模拟器（`emulator-5554`），debug 包 |
| 前置 | `hud pointer controller`、`hud expand`；hud-4 里"星图"处于**已收起**（或先把驾驶组件收起） |
| 步骤 | 1. `hud ray -20 -12`（射线落在 hud-4 的"星图"行，UV≈`0.22,0.27`）<br>2. 等 ≥ 0.6 s（模拟器不派发扳机，只有停留）<br>3. `hud place status` |
| 触发概率 | 必现（射线固定 + 行稳定时） |

补充说明：真实手柄上还有第二条更隐蔽的路径 —— 玩家**扣扳机**收拾物品时，
如果停留计时恰好也在同一帧到达 0.6 s，`advanceHudPointer` 会先执行停留那条分支（收起），
再执行扳机那条分支（此时行已变 `未放出` + 可布置 ⇒ 进布置）。
一次动作两次激活，结果同样是"收起后立刻多出一个虚影"。

## 3. 根因

**一句话**：hud-4 的物品行是**二值开关**，但"停留 0.6 s"和"扣扳机"被当成两条独立入口，
两边都能翻转状态；只要同一次动作被算成两次，或者停留落在"未放出且可布置"的行上，
第二次翻转就把"收起"解释成"进布置模式"，虚影于是挂在前方。

- 根因 A（路径：`PortholeEditorHost.advanceHudPointer` → `hudInventoryDwell.update` →
  `handleHudInventoryRowClick`）：**停留可以进入布置模式**。
  停留判定只要求"同一 id 连续 0.6 s"，而面板自己会动（注视展开 0.26 s 动画、整组自动朝向），
  固定射线会在动画期间"走过"多行 —— 停留不是明确意图，却触发了"挂虚影 + 改下一次扳机语义"这种
  重动作。设计文档 §5.3 写的是"虚影 + **扳机**确认"，实现多给了停留一条路。
- 根因 B（同一函数，两条分支）：**同一次动作可能产生两次激活**（停留与扳机落在同一帧、
  扳机双击、指针抖出再回来使停留清零重计）。二值开关被翻两次就回到原状态，
  而"原状态"在未放出的可布置物品上恰好就是"进布置"。

**为什么以前没发现**：判据只看 `hud status` 的行尾文字（`已放出 / 已收起`），
它反映的是 `hudDeployedItems`，看不到"当前是否在布置模式"；
而虚影在画面里是一个线框 mesh，容易被当成"模型没加载完 / 残留"。只有
`hud place status` 能把它和实体区分开。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增纯函数判定：**停留只能收起已放出的行**（未放出的行停留不做任何事）；放出 / 布置只能点击发起 | `hud/HudInventoryActivation.kt`（`HudInventoryRowPolicy`） |
| 2 | 新增**免疫窗**：同一物品行 0.40 s 内只接受一次激活（挡同帧双发 / 双击 / 停留重计） | `hud/HudInventoryActivation.kt`（`HudRowRearmGuard`） |
| 3 | 停留与点击收敛到**唯一入口** `activateHudInventoryRow(item, source, now)`，删掉旧的两套判断 | `tablet/PortholeEditorHost.kt` |
| 4 | `resetHudGaze()` 一并清免疫窗（换场景 / 整组隐藏时旧时间戳不跨状态生效） | 同上 |
| 5 | 新增 `hud click`：给模拟器注入一次扳机点击（消费侧仍走 `consumeTriggerClick`），点击链路可在模拟器上验 | `hud/adapter/ControllerRaySource.kt` · `debug/command/*` |

**不变式**（修复后必须一直成立的那句话，写成可断言的形式）：

> 一次物品行激活最多把 `hudDeployedItems` 改一次；`HudRowActivationSource.HOVER` 只能在
> 该物品**已放出**时改状态（只会收起），并且在任何状态下都不会让 `hudPlacementItem`
> 从 `null` 变成非 `null`。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `HudInventoryActivationTest` | 12 例全绿；全量 `:app:testDebugUnitTest` **5304 例 0 失败 / 1 skipped** | `模拟器已验证`（JVM） |
| `DebugCommandParserTest` | `hud click` 解析 + 拒绝多余参数 | `模拟器已验证`（JVM） |
| 模拟器复现（修复前） | `hud ray -20 -12` 停留 0.6 s → `hud place status` = `星图 虚影 可放置 落点=(-0.87,0.39,-1.56)m` | `模拟器已验证` |
| 模拟器复核（修复后） | 同一行（`命中=hud-4 物品:star_map`、`落点=0.13,0.27`）停留 **2 s** → `hud place status` 保持 `未激活`，hud-4 星图仍 `已收起` | `模拟器已验证` |
| 模拟器点击链路（`hud click`） | 同机位 `hud click` → `HUD-4 布置：星图 虚影 可放置 落点=(0.93,0.39,-1.61)m`；再 `hud click` → `未激活` + 星图 `已放出` | `模拟器已验证` |
| 真机扳机双击 | 未测（模拟器不派发扳机，只能注入单次点击） | `未验证` |

**未验证的部分**：

- 真机上"停留与扳机同帧"这条概率路径没有实测（模拟器无法注入扳机）。
  免疫窗对它的拦截由 JVM 用例覆盖（`免疫窗_同一行的第二次激活被拒`）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.hud.HudInventoryActivationTest"
```

人工 / 日志判据（模拟器）：

```powershell
.\tools\debug\send-command.ps1 "hud pointer controller"
.\tools\debug\send-command.ps1 "hud expand"
.\tools\debug\send-command.ps1 "hud ray -20 -12"      # 落在 hud-4 的"星图"行
Start-Sleep -Seconds 2
.\tools\debug\send-command.ps1 "hud place status"     # 判据：必须是「未激活」
.\tools\debug\send-command.ps1 "hud click"            # 点击才会进布置（星图未放出 + 可布置）
.\tools\debug\send-command.ps1 "hud place status"     # 判据：`星图 虚影 可放置`
```

反例判据：出现 `虚影 可放置` 就是回归。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"停留 = 点击"只对幂等动作成立**。锁定天体停留两次没有副作用，切换放出/收起停留两次就转回来了；
   而"进布置模式"还有额外状态（虚影 + 改下一次扳机的语义），停留根本不该拥有这个权限。
2. **二值开关的入口必须收敛成一个**。两条入口各自都能翻转状态时，任何重复（同帧、抖动、重计）
   都会变成"自己撤销自己"，而且第二次的结果往往不是原状态（因为中间状态已经变了）。
3. **虚影是线框，容易被误认成实体残留**。判据必须是 `hud place status`，不是画面观感。

**如果只能留一句**：停留只配做"能一眼撤销"的事，需要二次确认的动作必须由明确点击发起。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-04 | 模拟器 | `hud ray -20 -12` 停在 hud-4"星图"行 0.6 s | —（首次） | — |

## 9. 未决 / 边界

- 停留现在的语义是"直接切换放出 / 收起"（放出时落在默认位，不进布置）。
  如果后续希望"停留也要能选落点"，必须给它一个**显式**的第二段确认（例如停留后要求扣扳机），
  不能回到"停留即进布置"。
- 免避窗是 0.40 s 的固定值；真机上如果发现"连着点两下都点不动"，先量扳机双击间隔再调。
- 模拟器仍无法注入扳机点击（`ControllerRaySource` 没有调试注入口），
  真机点击链路的端到端取证缺口存在。

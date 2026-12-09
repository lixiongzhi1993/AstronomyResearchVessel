# 修改报告：自建注入点击改为「帧内有效」，与真实扳机分开口径

- 日期：2026-12-09
- 触发：用户反馈（真机实测）「手势大多数无效、一开始好用很快就失灵」，并怀疑存在指令阻塞 / 丢弃
- 影响面：需求（手势点击的时效口径）· 设计（点击寿命契约）· 代码（`hud/adapter`、`tablet`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计口径 | 点击槽里所有点击一律按**墙钟 0.25 s** 判过期 | **按来源分开**：自建注入（帧内产生）→ 本帧有效、跨帧作废；真实扳机（异步回调）→ 保留 0.25 s | 注入点在帧首、消费点在帧末，同帧排队与墙钟年龄不是同一件事 |
| 2 | 设计口径 | 没人认领的点击只能等自己过期 | 帧首 `beginFrame()` 明确作废上一帧的注入点击，并计入 `过期未认领` | 防幽灵点击，同时让"没反应"可归因 |
| 3 | 新增观测 | 无 | `CabinGestureStats`：手势进入次数 / 手帧 / 系统捏合帧 / 判出捏合帧 / 注入 / 认领（按消费者）/ 丢弃原因 / 本帧超龄，每 5 s 一行 `CABIN-GESTURE:` | 用户要求「采集手势操作数量与响应率」 |
| 4 | 调试通道 | 无读数 | `avatar gesture status` 追加同一行计数 | 取证需要可查询 |

## 2. 每条变更的展开

### 2.1 点击寿命改按来源分（本条是修复主体）

- **原来的设计**：`ControllerRaySource.consumeTriggerClickKind(maxAgeSeconds)` 对槽里唯一的点击做
  `ageSeconds = now - clickAt`，超过 `TRIGGER_CLICK_MAX_AGE_SECONDS = 0.25` 就返回 `null`（静默丢弃）。
  这条口径是 2026-11-13 为**真实扳机**定的：扳机是异步回调，可能在任何时刻到达，需要防"旧点击被当成新点击"。
- **新的设计**：
  - 点击槽记 `injectedFrame`（注入时的帧序号）与 `frameSerial`（`beginFrame()` 每帧推进）；
  - 判定抽成纯函数 `triggerClickLifetime(hasClick, injectedFrame, currentFrame, ageSeconds, maxAgeSeconds)`，
    返回 `NONE / ACCEPT / LATE_ACCEPT / EXPIRE`；
  - `injectedFrame >= 0`（自建注入）时：**同帧必收**（`ACCEPT` 或 `LATE_ACCEPT`），**跨帧必弃**（`EXPIRE`）；
  - `injectedFrame < 0`（真实扳机 / 旧调用点）时：维持 0.25 s 墙钟口径。
- **为什么改**：`flushHandClick()` 在帧首注入、`ST/updateHud → advanceHudPointer` 在帧末消费。
  重帧（星图建件 / 装望远镜 / 跨档重建，实测可达 1 s 以上）里，点击在**同一帧内**就已经"超龄"。
  ⇒ 丢点击比例 = 重帧比例，正是用户说的"一开始好用、场景一重就失灵"。
- **影响**：
  - `hud/adapter/ControllerRaySource.kt`（新增 `beginFrame` / `injectedFrame` / `outcomeObserver`，改写消费判定）；
  - `tablet/PortholeEditorHost.kt`（帧首调 `beginFrame()`；各消费者申报认领标签）；
  - 真实扳机行为**不变**（仍是 0.25 s）。
- **没覆盖的**：不改"射线指向 / 谁先认领"的优先级；不改 `hudPanelHidden` 时"收起态不响应面板点击"的产品口径。

### 2.2 帧首作废跨帧注入点击

- **原来的设计**：没被认领的点击留在槽里，只能靠年龄自然过期（最长 0.25 s 内可能误触发下一帧的消费者）。
- **新的设计**：`beginFrame()` 在帧首检查"有没有上一帧注入、且还没人认领"的点击 —— 有就作废并计入 `过期未认领`。
- **为什么改**：既然帧内已经保证必收，跨帧的注入点击就一定是"这一帧没人要"，留着只会变成幽灵点击。
- **影响**：同上。
- **没覆盖的**：每条帧首只有一个注入点（`flushHandClick`），如果以后有第二个注入点需要自己评估是否同样帧内。

### 2.3 手势计数表（用户明确要求）

- **原来的设计**：只有零散日志（`CABIN-HAND: 捏合点击已注入`、`HUD 点击：手柄扳机被源开关拒绝`），
  没有"做了多少次手势、成功多少次"的汇总。
- **新的设计**：`tablet/CabinGestureStats`（纯 Kotlin，无 SDK 依赖）累计：
  - 采样：`手帧` / `空帧`；
  - 分类：`系统捏合` / `判出捏合`（两者差 = 分类器或去抖吃掉的）；
  - 手势进入：`捏合` / `握拳` / `张手` / `剑指` 次数，以及 `最长捏合` 帧数（判"手部数据冻结"）；
  - 点击链：`注入` / `认领`（按消费者标签）/ `丢弃`（按原因）；
  - 两个率：`响应率 = 认领/注入`、`有效率 = (认领 − 无目标丢弃)/注入`；
  - 每 5 s 有活动时打一行 `CABIN-GESTURE:`，`avatar gesture status` 也能读，`avatar gesture reset` 清零。
- **为什么改**：用户要"采集手势操作数量与响应率"，且需要区分"平台没给手 / 分类器没判出 / 源开关拒绝 / 无目标 / 过期"。
- **影响**：`CabinGestureStats.kt`（新文件）、`PortholeEditorHost.kt`（接线）、调试命令回执。
- **没覆盖的**：计数是**进程内累计**，不落盘；跨轮回看要么先 `reset`，要么按时间戳切分。

## 3. 代码与文档同步

| 资源 | 改了什么 |
| --- | --- |
| `tablet/CabinGestureStats.kt` | 新文件：手势计数表（手帧 / 系统 vs 判出捏合 / 手势进入 / 注入 / 认领 / 丢弃 / 两个率） |
| `hud/adapter/ControllerRaySource.kt` | 帧序号 `frameSerial` / `beginFrame()` / 帧内有效判定 / `outcomeObserver` |
| `hud/adapter/TriggerClickLifetime.kt` | 新文件：点击寿命判定纯函数 |
| `tablet/PortholeEditorHost.kt` | 帧首 `beginFrame` + 计数接线 + 四个认领标签 + `avatar gesture reset` |
| `debug/command/DebugCommand.kt` · `DebugCommandParser.kt` | 新增 `avatar gesture reset`（计数清零） |
| [`docs/bugs/BUG-0326`](../bugs/BUG-0326-gesture-clicks-expire-in-heavy-frames.md) | 新建：现象 / 根因（帧首注入 + 帧末消费 + 墙钟年龄）/ 修复 / 复测清单 / 教训 |
| [`docs/bugs/README.md`](../bugs/README.md) | 症状表 + 索引表各加一行 |
| [`docs/changes/2026-11-13-hud-trigger-claim.md`](2026-11-13-hud-trigger-claim.md) | 在 §2.2 追加"后续修正"：0.25 s 只管真实扳机 |
| [`docs/design/interaction-standard.md`](../design/interaction-standard.md) | 新增 §2.4.6：自建注入的点击寿命按帧 |
| [`docs/design/hand-eye-interaction-lessons.md`](../design/hand-eye-interaction-lessons.md) | 新增 §2.4 计数行口径与指标 M7（响应率 / 有效率） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测 | `TriggerClickLifetimeTest` 6 例（本帧 + 2 s → `LATE_ACCEPT`；上一帧 → `EXPIRE`；真实扳机 0.1 s 收 / 0.3 s 弃） | `JVM 已验证` |
| 单测 | `CabinGestureStatsTest` 7 例（空帧 / 系统 vs 判出捏合 / 捏合边沿 / 两率 / 过期 / 本帧超龄 / 剑指压制） | `JVM 已验证` |
| 编译 | `:app:compileDebugKotlin` 通过 | `JVM 已验证` |
| 真机 | `CABIN-GESTURE:` 行是否出现、`响应率` 是否随修复上升 | `未验证` |

**未验证的部分**：

- 真机上 `注入 → 认领` 的真实比例（下一轮需授权采日志）；
- 是否存在第二个独立根因（手部数据冻结 / 分类器阈值），计数表已能判但本轮无数据。

## 5. 未决问题

- `advanceHudPointer` 在 `hudPanelHidden` 时仍不消费点击（产品口径：收起态不响应面板点击）。
  目前这类点击会被 `beginFrame()` 计入 `过期未认领`，但它们**不属于缺陷**；如果读数里这一项占比高，
  需要给计数表加一个"面板收起时注入"的独立口径，否则会误导排查。
- 手柄真实扳机的 0.25 s 是否需要收紧（重帧时扳机点击也可能超龄），本轮未动，等真机数据。

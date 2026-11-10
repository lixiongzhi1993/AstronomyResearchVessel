# 修改报告：眼位可信闸门加不对称防抖（ADR-0017 §9 #9 / E3）

- 日期：2026-11-07
- 触发：自查（上一轮架构审查登记 E3；负责人指定"先做防抖"）
- 影响面：设计 · 代码（`window/activity`、`window/render`、`debug/command`、`tablet`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计 | 眼位闸门是布尔：可信 ⇒ **当帧**判档 | 三态闸门 + **不对称防抖**：下降沿立即、上升沿需连续可信 ≥ **0.4 s** | ADR-0017 §9 #9；单帧毛刺会反复开关 Portal 并强制重烘 6 份星尘 |
| 2 | 设计 | 启动首帧若头姿可信，立刻判档 | 初值保守（`DISTRUSTED`）：首次可信也要数满 0.4 s | 启动那一两帧常是零值占位头姿，不能拿它落下 C 档 |
| 3 | 读数 | `眼位=可信` / `眼位=不可信` | 三态：`眼位=可信` / `眼位=不可信（分级停用，全部 A 档）` / `眼位=恢复防抖中 x.xx/0.40 s（分级暂挂，全部 A 档）` | 后两者呈现相同、原因不同，不能混为一谈 |
| 4 | 数据契约 | `WindowActivitySummary.eyeTrusted` | 改名 `gradingEnabled` | "眼睛可信" ≠ "已经在判档"（恢复防抖期间前者真、后者假） |
| 5 | 观测 | 无分级启停事件日志 | `分级状态 DISTRUSTED / RECOVERING / TRUSTED`，**只在变化那一帧**打 | 否则读数里的中间态一闪而过，事后无法归因 |
| 6 | 调试 | 无手段造出"眼位不可信" | `render trust drop`（**下一帧**按不可信上报，消费即清）/ `render trust ok` | 模拟器头姿一直有效，这是唯一能跑通"停用 → 防抖 → 恢复"的入口 |

## 2. 每条变更的展开

### 2.1 不对称防抖（#1）

- **原来的设计**：`shouldEvaluateActivityTiers(eyeTrusted) = eyeTrusted`，布尔、无记忆。
  ADR-0017 §9 #9 原文：「不可信时切全 A 是**立即**生效，恢复也是**立即**重判。若平台偶发单帧
  返回 null，会反复开关 Portal 并强制重烘 6 份星尘（`bakeForced`）—— 成本比"多画一帧"高一个量级。」
- **新的设计**：新增纯逻辑类 `EyeTrustGate`（`window/activity/EyeTrustGate.kt`）：

  | 状态 | 条件 | 判档 |
  | --- | --- | --- |
  | `DISTRUSTED` | 本帧眼位不可信 | 否 |
  | `RECOVERING` | 眼位已可信，连续可信 < 0.4 s | 否 |
  | `TRUSTED` | 连续可信 ≥ 0.4 s | 是 |

  下降沿（→ `DISTRUSTED`）**0 延迟**；上升沿延迟 `DEFAULT_EYE_TRUST_HYSTERESIS_SECONDS = 0.4`。
  中间任何一帧不可信都把计时清零，必须**重新数满**。时钟非有限或回拨 → 保守处理（重新数满）。
- **为什么改**：恢复判档可能立刻落一批 C 档（关 Portal + 换玻璃）并强制重烘 6 份星尘；
  这是"降级/恢复"两级成本里最贵的一侧。两个方向刻意相反，与 `WorldContentTierGate`
  的"掉画面比掉效果更不可接受"同一原则。
- **0.4 s 的依据**：比 72 Hz 的 1–2 帧（14–28 ms）大一个数量级，足以滤掉单帧毛刺；
  比 1 s 小，玩家戴上头显后感觉不到"分级迟迟不生效"。与 `GazeConeMembership` 的 0.4 s
  最短停留同量级但**不是同一个概念**，没有合并常量。
- **影响**：`PortholeScene.cullInactiveWindows` 内部改调 `eyeTrustGate.update(...)`；
  `forceAllWindowsActive()` 对两态共用（呈现相同，日志原因不同）；`lastEyeTrusted` 字段删除。
- **没覆盖的**：真机上"毛刺不引起可见闪动"的观感验收；平台抖动频率本身仍未实测
  （`HmdPoseSource.current()` 返回 null 到底是单帧还是持续，是 E3 的前提假设）。

### 2.2 `eyeTrusted` 改名 `gradingEnabled`（#4）

- **原来的设计**：`WindowActivitySummary.eyeTrusted`，含义是"这一帧真的按夹角判了档"。
  加防抖后，"眼睛可信"与"已判档"不再等价（`RECOVERING` 期间前者真、后者假），
  沿用旧名会让调用方把恢复防抖期误读成"正常判档但结果都是 A"。
- **新的设计**：字段名 `gradingEnabled`，KDoc 写明两种停用原因。
- **影响**：`PortholeScene` 三处构造点、`WindowActivityEyeTrustTest` 两处断言。
  组合根没有读这个字段（只读 `gazeCount`），所以外部行为不变。

### 2.3 调试入口 `render trust drop|ok`（#6）

- 只设一个**一次性标记** `dropEyeTrustOnce`，由 `activityPoseSample()` 消费即清：
  所以它精确等于"一帧假不可信"，正是要防的那种毛刺。
- 非法值（`render trust`、`render trust 1`、`render trust drop now`）一律拒绝，不猜。
- **没覆盖的**：持续不可信（设备故障态）没有注入手段；模拟器上也造不出现场。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/architecture/ADR-0017-tiered-activity-rendering.md` | §6.4 新增「恢复防抖」小节（三态表 + 0.4 s 依据 + 读数三态 + 实测波形）；§9 #9 标记已修复、#10（E4，`lastEyeTrusted` 初值）随本项关闭 |
| `docs/bugs/BUG-0054-eye-trust-gate.md` | §5 验证表补 `EyeTrustGateTest` 9 例与模拟器注入实测；§6 复测清单加 `render trust drop` 判据；§7 加第 5 条教训（闸门本身也要防抖且方向相反） |
| `docs/glossary.md` | 「活跃度档」条目补眼位三态与 0.4 s 恢复防抖 |
| `docs/changes/README.md` | 本文件一行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `.\gradlew.bat :app:testDebugUnitTest` | **1425 例全绿**（新增 `EyeTrustGateTest` 9 例 + `render trust` 解析 1 例） | `模拟器已验证`（JVM） |
| 模拟器启动（冷启动） | `分级状态 RECOVERING（已累计 0.00/0.40 s 可信）` → 建窗后 `TRUSTED`，期间窗 1 保持 `GAZE` | `模拟器已验证` |
| 模拟器注入 `render trust drop` | `DISTRUSTED`（6 窗全 `GAZE`、夹角读数 `—`）→ `RECOVERING 0.00/0.40 s`（**仍全 A 档**）→ `TRUSTED`（恢复 `DORMANT`/`PERIPHERAL`） | `模拟器已验证` |
| 读数 `render tier`（注入后） | `眼位=不可信（分级停用，全部 A 档） · 窗1..6=GAZE(—)` | `模拟器已验证` |
| 画面取证（`nav aim window` + 连拍 6 帧） | 恢复后舷窗内星空正常（均值 48–86、方差 60+，非全黑/全白） | `模拟器已验证` |
| 真机 | 未跑 | `未验证` |

注：模拟器该次实测的帧间隔约 1 s（建窗期），所以 0.4 s 的**时长精度**由 JVM 用例锁，
日志只证明**状态机顺序**。

## 5. 未决问题

- 平台抖动频率未实测：如果真机上 `current()` 返回 null 通常是**持续**状态而非单帧毛刺，
  0.4 s 防抖的收益会小很多（但不会有害：持续不可信时本来就不判档）。
- 真机观感：需要一次"人为制造追踪丢失"（遮挡手柄 / 转头出界）的实测。
- `UniverseStage.kt:210` 等 4 处编译警告 `Condition is always 'false'/'true'` 是既有问题，
  本次未处理（不属于本变更范围）。

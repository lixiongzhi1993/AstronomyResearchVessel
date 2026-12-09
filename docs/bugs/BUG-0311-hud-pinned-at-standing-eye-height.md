# BUG-0311：HUD 高度不跟头显，整组悬在站立眼高处（像被钉在空中）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-08 |
| 最后更新 | 2026-12-08 |
| 状态 | **已修复 · 待真机** |
| 复现次数 | 1（2026-12-08 真机；用户口述"刚开始出现"） |
| 影响模块 | `tablet`（`PortholeEditorHost.baseViewerPose` / `eyePositionM` / `HmdPoseSource`）· `hud`（读数） |
| 回归锁 | `TabletPlacementTest`（2 例：半躺低位头位原值使用 / Y 报到地面仍抬回兜底）；HUD 端到端只能真机验收 |
| 相关文档 | [`design/navigation-hud.md`](../design/navigation-hud.md)、[`knowledge-base/pico-spatial-runtime/06-interaction-and-gestures.md`](../knowledge-base/pico-spatial-runtime/06-interaction-and-gestures.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「刚开始出现玩家 HUD 的高度不跟头显，在很高的位置」
> （`AskQuestion` 复选：症状 = `pinned`「一直高，位置不随头显移动（像被钉在空中）」；
> 目标 = `eye_level`「眼中高水平：跟着眼高上下，不跟俯仰」）

| 关键词 | 说明 |
| --- | --- |
| `HUD 的高度不跟头显` | 期望：整组高度 = 当前眼高 |
| `在很高的位置` | 观察到：明显高于眼睛 |
| `pinned` / `钉在空中` | 对照组特征：**不随头显平移**（常量，不是"跟随有延迟"） |
| `eye_level` | 目标口径：只跟眼高，不跟俯仰（俯仰不进摆位，现行实现本来就满足） |
| `EYE: 眼位更新为` | 本项目的眼位采样日志（`currentEyePositionM`） |
| `HMD: pos=` / `不可用（平台零值）` | 平台头姿读数与兜底判据 |

**可观察的行为**：

- 坐下 / 半躺后 HUD 四屏仍停在站立眼高附近，低头看不见、抬眼才在；
- 身体前倾、左右移动，HUD **完全不跟着平移**（说明用的是常量兜底，不是真实头位）。

**不成立的行为**（用来排除误解）：

- 不是"跟随有延迟"：延迟会在 0.2 s 内追平，这里是永远不动；
- 不是俯仰耦合：`hudDeckSlotPose(eyeM, …)` 只吃眼位，头显俯仰根本不进这条公式；
- 不是面板重建失败：`HUD: 四边形已挂上 HudPanel-HUD_1..4` 四块都建出来了。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 真机（PICO Space Pro，无线 `IP:8020`），半躺 / 坐姿 |
| 前置 | 舱内 Stage 已经重建过一次（进出沉浸媒体 / 重开场景） |
| 步骤 | 1. 进入舱内，HUD 自动出现（自动跟随）<br>2. 坐下或半躺，左右移动头部<br>3. 观察 HUD 高度与位移 |
| 触发概率 | 平台侧给零值时必现；给真实头位时不出现 |

## 3. 根因

**一句话**：头姿来源在 Stage 重建后**新起一个追踪会话却一直只拿到 `(0,0,0)`**，
兜底逻辑把 1.6 m 站立眼高当成眼位；而 HUD 每帧摆位只读这个兜底值，
于是整组被钉在 1.6 m —— 玩家实际眼高是 **0.97 m**（同一份日志里的 `EYE:` 读数）。

### 3.1 设备日志证据（`artifacts/device-logs/full-0420.log`，同一 PID 13944）

```
04:15:35.198 I SpaceTraveler: EYE: 眼位更新为 (0.50, 0.97, 0.20)（第 36650 次采样）   ← 真实眼高 0.97 m
04:22:09.594 I SpaceTraveler: HMD: supportState=SUPPORTED
04:22:09.594 I SpaceTraveler: HMD: start=SUCCESS state=STARTED
04:22:09.616 I SpaceTraveler: HMD: pos=(0.20, 1.13, 0.36) forward=(0.95, -0.18, -0.25)（按 Stage 坐标解释）
04:23:01.835 I SpaceTraveler: HMD: supportState=SUPPORTED
04:23:01.835 I SpaceTraveler: HMD: start=SUCCESS state=STARTED
04:23:01.835 W SpaceTraveler: HMD: pos=(0.00, 0.00, 0.00) 不可用（平台零值），修正为 (0.00, 1.60, 0.00)
04:23:02.216 I SpaceTraveler: HUD: 露出窗口网格已建好（每槽一张，共 4 张，用时 44ms）
```

- `start()` 报 `SUCCESS`，但**第一次读就是零值**，之后没有任何 `EYE:` 更新
  ⇒ 这个会话从头到尾没给过有效位姿；
- HUD 是在这个会话建立之后 0.4 s 建的，所以它拿到的每帧眼位都是兜底值；
- 平台零值 ⇒ `usableHeadPose` 返回 `(x, 1.6, z)`、`lastReadUsedFallbackPosition = true`
  ⇒ `baseViewerPose` 退回 `eyePositionM`（新 host 的初值 = 1.6 m）。

- 根因 A（`tablet/PortholeEditorHost.kt:baseViewerPose`）：直接读字段 `headPose`，
  **没有走 `ensureHeadPose()`**。HUD 是每帧都摆的东西，一旦它是本帧唯一读头姿的调用点，
  这一帧就拿不到 provider（甚至不会启动），退回常量 1.6 m。
- 根因 B（`tablet/PortholeEditorHost.kt:eyePositionM`）：初值是 `playerEyePositionM()` =
  站立眼高 1.6 m。Stage 重建会新建 host，**把上一轮实测到的 0.97 m 丢掉**。
- 根因 C（`tablet/HmdPoseSource.kt`）：会话"活着但一直给零值"时没有任何自我修复；
  平台侧同进程二次 `start()` 拿到空会话之后，整轮运行都不会再恢复。
- 根因 D（`tablet/TabletPlacement.kt:MIN_VALID_EYE_HEIGHT_M = 0.9`）：半躺时头部中心
  报到 0.6–0.85 m 完全正常，被这条判成"平台坏数据"抬回 1.6 m。这条与 A–C 独立成立：
  即使会话正常，半躺玩家也会被抬到站立眼高。

**为什么以前没发现**：`EYE:` 日志只打"位置变了"，没有打"这一帧用的是不是兜底"；
`hud status` 也没有眼高读数。画面问题在模拟器上复现不了（模拟器恒给 1.6 m 零值占位）。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | `baseViewerPose()` 改走 `ensureHeadPose()`：HUD 不再是"可能不启动追踪"的调用点 | `tablet/PortholeEditorHost.kt` |
| 2 | `eyePositionM` 初值改成"进程内最后一次实测眼高"（`HmdPoseSource.lastValidEyeHeightM`），Stage 重建不再跳回 1.6 m | 同上 + `tablet/HmdPoseSource.kt` |
| 3 | 新增 `HmdPoseSource.healIfStuck()`：连续 2 s 只读到零值 → `stop()` + `start()` 重启会话（冷却 5 s），由每帧的 `currentEyePositionM()` 调用 | `tablet/HmdPoseSource.kt` |
| 4 | `MIN_VALID_EYE_HEIGHT_M` 0.9 → **0.5**：半躺的真实头位不再被当成坏数据；"位置落在原点 0.3 m 内"的零值判据不变 | `tablet/TabletPlacement.kt` |
| 5 | `hud status` 增加眼高读数 `眼高=0.97m 原始=(0.20, 0.97, 0.36) 实测`（含兜底标记） | `tablet/PortholeEditorHost.kt` |

**不变式**：

> 每一帧 HUD 的面板中心高度 = `eyeM.y + DISTANCE·sin(elevation)`，其中 `eyeM` 必须是
> **最近一次实测头位**；只有在"平台从未给出过有效头位"时才可以退到
> `HmdPoseSource.lastValidEyeHeightM`（= 同一进程里最后一次实测值，绝不是常量 1.6）。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 设备日志（`full-0420.log`） | 定位到"会话 SUCCESS 但全零值" + 眼睛实测 0.97 m vs HUD 兜底 1.6 m | 真机已验证（根因） |
| JVM `TabletPlacementTest` | 半躺 0.72 m 头位原样使用；0.2 m 仍抬回兜底 | `模拟器已验证`（纯函数） |
| JVM 全量 | `:app:testDebugUnitTest` 6041 例通过 | `模拟器已验证` |
| 真机复测（2026-12-08 04:45，包 `lastUpdateTime=04:44:04`） | `hud status` 报 `眼高=1.13m 原始=(0.03, 1.13, 0.14) 实测`，与同轮 `EYE: 眼位更新为 (0.02, 1.14, 0.04)` 差 1 cm；HUD 跟随不再钉在 1.6 m | `真机已验证（诊断读数 + 眼高来源）` |
| 真机复测（2026-12-08 04:50，同包） | 眼高读数随头显连续变化：`眼高=1.13m 原始=(0.03, 1.13, 0.14)` → `眼高=1.15m 原始=(0.00, 1.15, 0.16)` → `眼高=1.16m 原始=(-0.01, 1.16, 0.15)`，全部标 `实测`（不是兜底 1.6 m） | `真机已验证（跟随头显）` |
| 真机复测（平台零值 → 自愈） | 本轮没有再次触发"会话 SUCCESS 但恒零值"，`healIfStuck` 的重启分支**未被实际走到** | `未验证` |

**未验证的部分**：

- `healIfStuck()` 能否真的把平台会话抢回来：JVM 无法表达（`HMDTrackingProvider` 是平台类），
  判据 = 真机日志出现 `HMD: 连续 2.0 s 只拿到平台零值（原始=(0,0,0)） → 重启追踪会话`
  且随后出现 `EYE: 眼位更新为 …`；
- 平台为什么在第二次 `start()` 给空会话，本轮没有定论（可能是上一个 provider 的 `stop()`
  还没释放完；重启策略能覆盖这个形态，但没有证实机理）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "*TabletPlacement*"
```

真机 / 日志判据（无法 JVM 化）：

- `hud status` 里 `眼高=` 后面的数值与 `EYE: 眼位更新为` 的 y 一致（差 < 3 cm）；
- 坐下 / 半躺后 HUD 四屏中心与眼睛同高（抬眼 0–10° 就能读）；
- 头部平移 20 cm，HUD 跟着平移到新位置，**不是**停在原地。

## 7. 踩坑教训

1. **"平台返回零值"不是少一帧数据，而是把一个常量塞进产品路径**。任何
   `?: 兜底` 都必须问一句：这个兜底会不会被当成真值一直用下去。
2. **新建 host 时把上一轮的实测值丢了**：跨 Stage 重建的状态要显式设计
   （进程级单写者），不能指望"下一轮马上就采到"。
3. **每帧都用的读数必须有"这一帧是真是假"的标记**，否则日志里只有"位置没变"，
   排查时看不出兜底（`lastReadUsedFallbackPosition` 早就有，只是没打进状态行）。
4. **判据阈值要按"玩家真实姿态"取，不能按教科书姿态取**：0.9 m 的眼高下限
   对半躺玩家就是个陷阱。

**如果只能留一句**：兜底值一旦进入每帧摆位，就要有"它在被使用"的可观测标记和自我恢复路径。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-08 | 真机 | Stage 重建后平台头姿全零值 | —（首次） | — |

## 9. 未决 / 边界

- 平台二次 `start()` 给空会话的机理未定（见 §5）；
- 眼高下限 0.5 m 是否还会误伤"趴着 / 躺着"的玩家：没有实测，暂按"低于 0.5 m 视为坏数据"处理；
- HUD 的**方位**跟随（`applyHudAutoOrient`）这条链路没动：本轮只修高度。

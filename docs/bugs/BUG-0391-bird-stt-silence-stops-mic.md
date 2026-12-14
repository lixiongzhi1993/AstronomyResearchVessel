# BUG-0391：蜂鸟听一会儿就不听了，喊它也没反应，得重启应用

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-14 |
| 最后更新 | 2026-12-14 |
| 状态 | 已修复 · 真机已验证 |
| 复现次数 | 1 |
| 影响模块 | `companion`（STT 适配层：`adapter/PpsSpeechInput`）、`companion`（纯策略 `CompanionSpeechPolicy`） |
| 回归锁 | `CompanionSpeechPolicyTest.1013 静音窗口不算链路失败` |
| 相关文档 | [`KB pico-device/02-platform-services.md`](../knowledge-base/pico-device/02-platform-services.md) §1（PPS 失败码表）；[`docs/design/hummingbird-companion.md`](../design/hummingbird-companion.md) §3.2（`LISTENING` 的退出条件是"8 s 无语音 → DORMANT"，不是"麦克风永久关闭"）；[BUG-0390](BUG-0390-bird-stt-silent-init-failure.md)（前置缺陷：App ID / 网络那条链） |

## 1. 现象（关键词优先）

> **用户原话（本轮转述）**：「语音指令跑通了，但说几句之后它就不听了；再喊『啾啾过来』完全没反应，
> 得把应用重启一次才好。」

| 关键词 | 说明 |
| --- | --- |
| `PPS 连续 9 次失败` · `停止重开` · `用 bird mic on 再试` | 应用侧停麦时的原话 |
| `识别错误 1013` · `No valid speeches found in input audio` | 平台侧每次停麦前刷的那条错误 |
| `initEngine return: -1` · `PPS 初始化失败 result=-1` | 停麦之后再开麦时的失败 |
| `BIRD-STT` · `bird mic on` · `静音` | 检索词 |

**可观察的行为**（真机 PICO Space Pro / OS 6.3.1，Wi-Fi ADB）：

- 09:52:00 起每 ~10.4 s 一轮：`PPS 开麦（startAsr=0）` → 10 s 后 `识别错误 1013 — No valid speeches found in input audio`
  → `失败 pps_1013` → 下一轮。**这十轮里玩家一句话都没说**（窗口内确实静音）。
- 第 9 轮之后：`PPS 连续 9 次失败（最后一次 1013），停止重开；用 bird mic on 再试` ⇒ `在听=否`。
- 之后 `bird mic on` 想救回来：`PPS 初始化 appId=…` → `initEngine return: -1` → `PPS 初始化失败 result=-1`。
  **从此这条路彻底死掉，只能重启应用**（`am force-stop` + `am start`）。

**不成立的行为**（排除误解）：

- 不是麦克风权限：`RECORD_AUDIO: granted=true`，且同一进程内此前确实识别出过「啾啾过来」。
- 不是 App ID / 网络（BUG-0390 那两项）：同一个进程里 `initEngine return: 0`、`最终「啾啾过来。」` 都出现过。
- 不是"没人说话还硬要结果"：1013 的语义就是"这一段音频里没有语音"，平台行为本身正确。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 真机 PICO Space Pro，OS 6.3.1，Wi-Fi ADB `192.168.31.124:8020` |
| 前置 | debug 包，App ID 有效（`pvr.app.id=1b446454…`），控制台已启用「语音转文字」，网络 `VALIDATED` |
| 步骤 | 1. 应用进 Stage 2. `bird mic on` 3. **一句话都不说**，等约 100 s 4. `bird mic status` 5. `bird mic on` 再试 |
| 触发概率 | 必现（每个静音窗口一条 1013，累计到第 9 条就停麦） |

## 3. 根因

**一句话**：把"静音窗口"（平台错误码 `1013`）当成"链路失败"计进了"连续失败就停麦"的刹车；
刹车停麦时**没有卸引擎**，而引擎已初始化时再 `initAsrEngine` 必回 `-1`，于是救不回来。

### 根因 A：1013 被当成链路失败（`companion/adapter/PpsSpeechInput.kt:onSpeechError`）

- 旧代码对**所有** `onSpeechError` 一律 `failureCount++ / consecutiveFailures++`，
  超过 `MAX_CONSECUTIVE_FAILURES = 8` 就 `running = false` 并停麦。
- 但 `startAsr(autoStop=true, 10 s)` 的语义是"10 s 一轮"：**没人说话**这一轮就必然回 1013。
  于是"安静 90 s"和"链路坏了"在计数上完全等价 —— 这是判据混淆，不是阈值调小了。
- 设计口径看 [`docs/design/hummingbird-companion.md`](../design/hummingbird-companion.md) §3.2：
  `LISTENING` 的退出条件是"8 s 无语音 → `DORMANT`"（鸟回去待机），**没有任何一句允许"麦克风永久关闭"**。
  即"静音"属于常态输入，不属于失败。

### 根因 B：停麦不卸引擎 + 重复 init 必回 `-1`（`PpsSpeechInput.startOnMain` / SDK `initEngine`）

- 根因 A 那条刹车只把 `running = false`，**不调用 `unInitAsrEngine`、也不清 `client`**；
  引擎因此还处在"已初始化"状态。
- `bird mic on` 再进来时旧代码**无条件**再调 `initAsrEngine(application)`；
  PPS 对同一引擎的二次初始化直接返回 `-1`（SDK 日志 `PPS-SDK[SpeechSDK-ReflectHelper]: initEngine return: -1`）。
- 对照实验（同一天早些时候）：`bird mic off`（**会** `unInitAsrEngine` 并清 `client`）之后
  `bird mic on` 是 `init=0`。⇒ 能复现 `-1` 的唯一差别就是"上一个引擎没卸"。

### 为什么以前没发现

- BUG-0390 之前链路根本走不到"识别错误"这一步（配置都拿不到），1013 一次没出现过；
- `-1` 只有在"停麦之后又开麦"这条路上出现，而此前没人能在真机上跑到停麦之后；
- 两个根因**叠加后才可见**：只修 A 也能让日常使用不再停麦，但 `bird mic off/on` 之外的
  任何"异常停麦"仍会掉进 B。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增纯策略 `CompanionSpeechPolicy.isSilenceError(code)` + 常量 `ASR_ERROR_NO_SPEECH = 1013`（零 SDK、JVM 可测） | `companion/CompanionSpeech.kt` |
| 2 | `onSpeechError` 先判静音：是 1013 就**只加静音读数、只重开会话**，不计失败、不上报 `Failure` | `companion/adapter/PpsSpeechInput.kt` |
| 3 | `startOnMain` 在 `engineReady` 为真时**跳过** `initAsrEngine`，直接开麦（并打一行说明） | 同上 |
| 4 | 状态行加 `静音=N` 读数（`bird mic status` 直接能看到"静了多久"） | 同上 |

**不变式**（可断言）：

> 只要玩家没说话，麦克风就一直在听：`静音` 计数可以无限增长，`在听` 必须恒为 `是`。
> 反过来，任何一次"已经在听却因为静默变成 `在听=否`"都是本 bug 的复发。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 单测 `CompanionSpeechPolicyTest`（新增 1 例 6 断言） | `1013` 判静音；`-1 / 0 / 1014` 仍判失败 | 本机核实 |
| 真机静音 130 s 后再读状态 | `状态=在听 在听=是 最终=7 中间=17 静音=10 失败=2` —— **10 个静音窗口之后仍在听**（修前第 9 个就停） | `真机已验证` |
| 真机 `bird mic off` → `bird mic on` | `初始化中` → `在听=是`（`init=0`），静音 11、失败 3 | `真机已验证` |
| 停机后再开麦（根因 B 的目标场景） | 由不变式覆盖：`engineReady` 为真时不再 init；真机上以"静音 10 次仍能继续识别"间接证明会话重启链正常 | `真机已验证`（间接） |

**未验证的部分**：

- "连续失败刹车之后 `bird mic on`" 这条**直接**路径没在同一台机上一次跑通 ——
  修完 A 之后静音不再触发刹车，要构造它得人为制造真实失败（例如断网），本轮没做。
- 静音窗口的 10 s 周期来自 `startAsr(autoStop=true, 10 s)`；改这个常量会改电量与响应，未调。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.companion.CompanionSpeechPolicyTest"
```

真机 / 日志判据（无法 JVM 化）：

1. `bird mic on` 之后一句话不说，等 ≥110 s，再 `bird mic status`：
   必须是 `状态=在听 在听=是 静音≥10`，且日志里**没有** `PPS 连续 … 次失败`。
2. 日志形态应为 `BIRD-STT: PPS 静音窗口结束（1013 — No valid speeches found in input audio），接着听`，
   不应再出现 `BIRD-STT: 失败 pps_1013`。
3. `bird mic off` → `bird mic on`：日志必须出现 `PPS 引擎就绪（init=0）`（或修后路径的
   `引擎已就绪（跳过重复 initAsrEngine）`），且不得出现 `initEngine return: -1`。

## 7. 踩坑教训

1. **"错误码"不等于"故障"**。平台把"没有输入"也放在 error 回调里，
   把它和无权限 / 网络失败混在一个计数器里，阈值再大也只是推迟故障。
2. **刹车动作要写清"刹的是什么"**。停麦只改 `running` 而不卸引擎，
   等于给下一次开麦埋一个必然失败的入口（`-1`）。
3. **纯策略外提很值**：`isSilenceError` 三行代码让"静音 vs 故障"变成 JVM 里可断言的句子，
   真机只用来验"计数确实在涨、麦确实没停"。

**如果只能留一句**：*"没听到"和"听坏了"必须分开计数。*

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-14 | 真机（Wi-Fi ADB） | `bird mic on` 之后静音约 100 s | —（首次） | — |

## 9. 未决 / 边界

- **识别精度**：同一轮真机上出现过 `最终「舅舅，过来！」`（把「啾啾」听成「舅舅」）⇒ 指令未被解析。
  这是 ASR 精度问题，不是本 bug；若后续要做"同音容错"，先在设计里写词表与阈值，
  不要在解析器里随手加模糊匹配。
- **静音电量**：无语音时每 10 s 一轮 `startAsr`，耗电与发热未测；若以后要长时间常听，
  按设计 §3.2 先回 `DORMANT` 再停麦，而不是关掉整条通道。

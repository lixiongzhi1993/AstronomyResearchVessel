# BUG-0390：蜂鸟「语音指令没反应」，而且日志里完全看不出为什么

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-14 |
| 最后更新 | 2026-12-14 |
| 状态 | **已修复 · 真机已验证**（语音端到端跑通：说话 → 文本 → 指令）；两个外部前提已由开发人员补齐（`pvr.app.id` = API 测试页的 App ID、控制台包名 `com.spacetraveler`、启用「语音转文字」、网络 `VALIDATED`） |
| 复现次数 | 1 |
| 影响模块 | `companion`（STT 适配层）、`platform`（进程入口） |
| 回归锁 | `HudUploadOrderTest`（无关）；STT 侧无 JVM 可断言面，判据见 §6 |
| 相关文档 | [`KB pico-device/02-platform-services.md`](../knowledge-base/pico-device/02-platform-services.md) §1；[`docs/design/hummingbird-companion.md`](../design/hummingbird-companion.md) §10.2；[BUG-0391](BUG-0391-bird-stt-silence-stops-mic.md)（链路跑通后暴露的下一个缺陷：静音被记成失败） |

## 1. 现象（关键词优先）

| 关键词 | 说明 |
| --- | --- |
| `语音指令没反应` · `bird mic` · `PPS 初始化` · `pvr.app.id` · `getConfig->onFailure` | 用户侧说法与日志检索词 |
| `initAsrEngine` · `onSpeechInitResult` · `MLog` · `PPSSdkCore.logBridge` | SDK 内部符号 |

**可观察的行为**：

- 真机开麦（`bird mic on`）后日志只有一行 `BIRD-STT: PPS 初始化 appId=（缺失 pvr.app.id）（矩阵配置 → asr → initEngine）`，
  之后**再无任何 PPS 相关输出**；说「啾啾过来」没有任何识别结果。
- 同一时段日志里**没有** `initAsrEngine` 的回调、没有 `errMsg`、也没有 SDK 自己的失败行。

**不成立的行为**（排除误解）：

- 不是麦克风权限问题：权限已授予时状态行仍停在同一处。
- 不是"麦克风没开"：`bird mic status` 显示通道已启动。
- 不是上层没注册监听：`setAsrResultCallback` 在 `initAsrEngine` 之前就注册了。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 真机 PICO Space Pro，OS 6.3.1（Wi-Fi ADB） |
| 前置 | debug 包，`local.properties` **没有** `pvr.app.id`；进程冷启 |
| 步骤 | 1. 启动应用进 Stage 2. `bird mic on` 3. 说「啾啾过来」 |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：`pvr.app.id` 为空，而 PPS 在拿不到 asr 配置时**只写自己的日志、不回调上层**，
且那处日志的落点（`PPSSdkCore.logBridge`）从来不注册 ⇒ 失败被三层静默叠加成了"什么都没发生"。

- 根因 A（`platform-service-speech-1.0.0.aar`，`SpeechClientImpl$1.onFailure`）：
  失败分支只有一句 `MLog.e("getConfig->onFailure() called with: exc = […]")`，
  **不调用** `SpeechListener.onSpeechInitResult`。上层唯一能感知的只有自己的 20 s 超时，
  而超时信息里没有任何 SDK 侧原因。
- 根因 B（`pps_sdk_base-1.0.0.aar`，`MLog`）：`android.util.Log` 分支受静态 `sPrintable` 控制
  （只有 `MLog.setEnabled(true)` 才开），另一条分支固定转发给 `PPSSdkCore.logBridge` ——
  本项目**从未**调用 `PPSSdkCore.enableLog(...)`，所以两处落点都是空的。
- 根因 C（`pps_sdk_base-1.0.0.aar`，`PPSSdkCore.getCurrentAppId` /
  `AppUtils.getAppIdFromManifest`）：APP ID **只**从清单 meta-data `pvr.app.id` 读，
  取不到返回空串、**不回退包名**；空串原样进 `GetConfigurationRequest.appId`。
  本项目 `app/build.gradle.kts` 从 `local.properties` 取该值，而开发者机器上没配 ⇒ 清单里是空串。

三条各自都能让"语音没反应"发生；同时成立时现象就是"完全无声"。

**为什么以前没发现**：判据缺失 —— 这条链上所有失败点都只写日志，
而日志桥没装，等于三道门都关着。设计文档 §10.2 也只写到"缺的是把麦克风语音变成文本那一段"。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增 PPS 日志桥：`PPSSdkCore.enableLog(bridge)` → `PPS-SDK[tag]: msg` 进项目日志串；并每次进程启动打一行清单 `pvr.app.id` 读数 | `companion/adapter/PpsLogBridge.kt` |
| 2 | 进程入口在**诊断构建**里装桥（判据同 `DiagnosticsGate`，release 不装） | `platform/SpatialApplication.kt` |
| 3 | `initAsrEngine` 时若 APP ID 为空，额外打一条警告说明"配置失败不会回调上层、原因见 `PPS-SDK` 行" | `companion/adapter/PpsSpeechInput.kt` |
| 4 | 初始化超时的事件码拆成 `init_timeout_no_app_id` / `init_timeout`，消息里点名空 APP ID | 同上 |

**不变式**（可断言）：

> PPS 出现任何失败时，项目日志串里必然至少有一行 `PPS-SDK:` 说明原因；
> 换言之「日志里只有 `PPS 初始化` 一行、没有 `PPS-SDK:` 行」本身就是一个可判定的故障态（日志桥没装）。

### 4.1 日志桥装上之后第一次读到真原因（2026-12-14 08:55:53 真机）

```text
I SpaceTraveler: PPS-SDK: 日志桥已装；清单 pvr.app.id=（空）
I SpaceTraveler: PPS-SDK[getAppVersion]: MatrixSdk: packageInfo ... com.spacetraveler versionName 6.2.8
I SpaceTraveler: PPS-SDK[ApiAvailableHelper]: MatrixSdk: canResolveCoreService = true
I SpaceTraveler: PPS-SDK[SpeechSDK-ClientImpl]: getConfig->onFailure() called with:
    exc = [com.pico.pps.sdk.base.PPSSDKException: code:-100012 msg:Network is unavailable]
W SpaceTraveler: BIRD-STT: PPS 初始化超时（20000 ms 没回调）…
```

读法（三条各自独立成立）：

1. **Matrix 服务在**：`canResolveCoreService = true` ⇒ 不是"系统没有 Matrix"。
2. **失败点是拿配置这一步**，错误码 `-100012`、语义 `Network is unavailable`；
   这一行**之前**没有任何 APP ID 相关拒绝 ⇒ 空 APP ID 这次**还没有成为被拒的理由**（请求没走到那一步）。
3. **上层确实收不到回调**：同一时刻只有我们的 20 s 超时，SDK 的 `onSpeechInitResult` 一次没来 ——
   正是 §3 根因 A 预测的形态，实测吻合。

**这条错误语义与设备真实联网状态矛盾**（同机同时测得）：

| 判据 | 读数 | 结论 |
| --- | --- | --- |
| `ping www.baidu.com`（经 DNS 解析到 180.101.49.44） | 1 包回、18.4 ms | 设备**有**真实外网 |
| `dumpsys connectivity` 的 WIFI 网络 | `PARTIAL_CONNECTIVITY`，capabilities 里**没有** `VALIDATED` | Android 认为该网络"连上了但没通过连通性验证" |
| `settings get global captive_portal_http_url` / `_https_url` | `null`（= 用系统默认的 `connectivitycheck.gstatic.com` / `www.google.com`） | 该探测地址在本网络不可达 ⇒ 验证永远失败 |

**推定（未验证）**：Matrix 的 `Network is unavailable` 判据要求"已验证网络"（`NET_CAPABILITY_VALIDATED`），
所以"有网但没验证"会被它读成"无网"。验证办法见 §9 第 2 条。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 反编译（`javap -c` 反查两个 AAR） | 三条根因的调用链与分支已核实 | 本机核实 |
| 编译 | `:app:compileDebugKotlin` 通过 | 本机核实 |
| 全量单测 | `:app:testDebugUnitTest` 通过（6907+ 用例） | 本机核实 |
| 真机跑一遍看 `PPS-SDK:` 行 | 日志桥生效，读到 `getConfig->onFailure … code:-100012 Network is unavailable`；上层 20 s 超时如期出现 | `真机已验证`（原因可见性）；STT 本身仍 `未验证` |
| 补 `pvr.app.id` + 网络改成已验证后重跑（2026-12-14 09:31） | `-100012` 消失、网络这项**不再是阻塞点**；换成 `code:11000 msg:… message: AppID无效`（同一请求、同一 `asr` 模块） | `真机已验证` |
| 换成控制台「API 测试」页的 App ID `1b446454c0f40208e96394190d9e4eca` + 包名对齐 `com.spacetraveler` + 启用「语音转文字」后重跑（2026-12-14 09:48 / 10:01） | **端到端跑通**：`initAsrEngineInner(), asrJsonStr = {"app_id":…,"token":…}` → `initEngine return: 0` → `startAsr=0` → `局部「啾」「啾啾」「啾啾过来」` → `最终「啾啾过来。」` → `BIRD-STT: 解析 → bird：过来（飞到眼前悬停，等手势 20 s）` | `真机已验证` |

**2026-12-14 09:31 这一步的完整判据**（设备 `PB3110MGLB140225B` / Wi-Fi ADB `192.168.31.124:8020`，
APK = `app-debug.apk` 2026-12-14 09:09，清单 `pvr.app.id=7718958718477942835`）：

```text
I SpaceTraveler: PPS-SDK: 日志桥已装；清单 pvr.app.id=7718958718477942835
I SpaceTraveler: BIRD-STT: PPS 初始化 appId=7718958718477942835 （矩阵配置 → asr → initEngine）
I SpaceTraveler: PPS-SDK[ApiAvailableHelper]: MatrixSdk: canResolveCoreService = true
I SpaceTraveler: PPS-SDK[SpeechSDK-ClientImpl]: MatrixSdk: getConfig->onFailure() called with: exc =
  [com.pico.pps.sdk.base.PPSSDKException: code:11000 msg:trace id: …, message: AppID无效]
W SpaceTraveler: BIRD-STT: 初始化超时（20000 ms 没回调）
```

即：**App ID 这一关从"读不到"变成了"读到了但平台不认"**。失败仍不回调上层（§3 第 2 条那条缺陷照旧），
只能靠日志桥 + 自己的超时看到。

### 5.1 换成有效 App ID 之后：整条链跑通（2026-12-14 09:48 / 10:01 真机）

开发人员补齐三件事后（App ID 取「概览 → API 测试」页、控制台包名 = `com.spacetraveler`、
「平台服务」里启用「语音转文字」），同一台机上重跑：

```text
I SpaceTraveler: PPS-SDK: 日志桥已装；清单 pvr.app.id=1b446454c0f40208e96394190d9e4eca
I SpaceTraveler: BIRD-STT: PPS 初始化 appId=1b446454c0f40208e96394190d9e4eca （矩阵配置 → asr → initEngine）
I SpaceTraveler: PPS-SDK[SpeechSDK-ClientImpl]: MatrixSdk: initAsrEngineInner(), asrJsonStr = {"app_id":"najz…","token":"…"}
I SpaceTraveler: PPS-SDK[SpeechSDK-ReflectHelper]: MatrixSdk: initEngine return: 0
I SpaceTraveler: BIRD-STT: PPS 引擎就绪（init=0）
W SpaceTraveler: BIRD-STT: PPS startAsr 返回 -402        ← 紧接 init 的第一次开麦，0.4 s 后重开即成功
I SpaceTraveler: BIRD-STT: PPS 开麦（startAsr=0）
I SpaceTraveler: BIRD-STT: 局部「啾」/「啾啾」/「啾啾过来」
I SpaceTraveler: BIRD-STT: 最终「啾啾过来。」
I SpaceTraveler: BIRD-STT: 解析 → bird：过来（飞到眼前悬停，等手势 20 s）
```

读法：

1. **网络 + App ID 两个前置都过了**（`initAsrEngineInner` 拿到了 `app_id` / `token`）。
2. **失败不再静默**：即便成功路径，`PPS-SDK:` 行也完整（日志桥是长期资产，不是临时调试）。
3. **文本落到同一条解析器**：`bird say 啾啾，过来` 与真机语音走的是同一个 `CompanionCommand.parse`，
   所以在模拟器上回归过的指令表在真机上直接生效。

**未验证的部分**：

- `11000 AppID无效` 的确切判定条件（包名不符 / 服务未开通 / 签名不匹配，三者都会落到这一条）——
  本次是"三件一起补齐"后成功的，**没有二分**。
- 空 APP ID 时 Matrix 是**拒绝**还是照发配置（历史请求在联网判定就被拒了，没走到 APP ID 判定）。
- 识别精度：同一天真机出现过 `最终「舅舅，过来！」`（把「啾啾」听成「舅舅」）⇒ 指令未被解析；
  这是 ASR 精度，不是本记录的现象，记在 [BUG-0391](BUG-0391-bird-stt-silence-stops-mic.md) §9。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

真机 / 日志判据（无法 JVM 化）：

1. 冷启后 `adb logcat -s SpaceTraveler | Select-String "PPS-SDK"` —— 必须看到
   `PPS-SDK: 日志桥已装；清单 pvr.app.id=…`。
2. `bird mic on` 之后：要么出现 `PPS-SDK[SpeechSDK-ClientImpl]: … initAsrEngineInner(), asrJsonStr = …`，
   要么出现 `PPS-SDK[…]: getConfig->onFailure() called with: exc = […]`。**两者都没有 = 判本次取证无效**。
3. 出现 `onFailure` 时把 `exc` 原文抄进 §9。

## 7. 踩坑教训

1. **SDK 的"失败"不一定回到你的回调**。凡是对接第三方 SDK，先反查它的失败分支到底走哪条路，
   再决定要不要相信自己的超时。
2. **日志默认是关的**。PPS 的 `MLog` 有两个落点、两个开关，一个都没开时"没有日志"不等于"没有失败"。
3. **清单 meta-data 是硬前提**：此前假设"Matrix 也可能按包名下发配置"，反编译后证实 SDK 只读
   `pvr.app.id`、没有回退 —— 这条假设不该再被拿来做决策。

**如果只能留一句**：*先确认"失败原因到底有没有被打出来"，再谈失败原因是什么。*

**这次实测补的第二句**：*`Network is unavailable` 不等于"没网"，要先查网络有没有被标成已验证。*

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-14 | 真机（Wi-Fi ADB） | 冷启 → `bird mic on` → 说唤醒词 | —（首次） | — |

## 9. 未决 / 边界

> **2026-12-14 10:0x 状态**：第 1、2 条已有结论 —— App ID 换成 API 测试页那个、控制台三项核对完、
> 网络 `VALIDATED` 之后整条链跑通（§5.1）。下面保留原始排查过程，供下一次"换设备 / 换应用"复用。

1. **`pvr.app.id` 必须外部提供**：在 PICO 开发者平台创建应用后取（我的应用 → 概览 →
   平台服务 / API 测试），写进 `local.properties` 的 `pvr.app.id`，再重装。
   本次实测有效值 = `1b446454c0f40208e96394190d9e4eca`（32 位十六进制；旧的
   `7718958718477942835` 被 Matrix 判为 `11000 AppID无效`）。
2. **网络验证看起来是第二个独立前提**（2026-12-14 实测推定）：设备能上网，但 Android 把该
   Wi-Fi 标成 `PARTIAL_CONNECTIVITY`（缺 `VALIDATED`），而 `captive_portal_http_url` 是 `null`
   ⇒ 用系统默认的 gstatic / google 探测地址、在本网络必然失败。可行验证（设备侧全局设置，
   可回滚，且 USB 与无线同时在线时可安全切 Wi-Fi）：

   ```powershell
   adb -s <serial> shell settings put global captive_portal_http_url http://connect.rom.miui.com/generate_204
   adb -s <serial> shell settings put global captive_portal_https_url https://connect.rom.miui.com/generate_204
   # 促使重新验证（USB 仍在，掉无线不影响）
   adb -s <serial> shell svc wifi disable; adb -s <serial> shell svc wifi enable
   # 判据：dumpsys connectivity 里该网络 caps 出现 VALIDATED，再 `bird mic on` 看是否还报 -100012
   ```

   **这是设备设置改动，需开发人员同意后再执行**（改完记录原值以便还原）。
3. 若 `-100012` 消失但仍失败：下一个怀疑点是 APP ID 是否被 Matrix 拒绝（那一行会出现在
   `PPS-SDK` 里），以及 Matrix 服务版本（要求 ≥ `600304000`）。

   **2026-12-14 09:31 已实测到这一条**：`code:11000 … message: AppID无效`。此时能确认的、平台侧
   必须由开发人员核对的三件事（顺序照官方文档，§5 末尾有日志原文）：

   | 检查 | 判据 | 官方依据 |
   | --- | --- | --- |
   | App ID 的出处 | 必须是**该应用**「概览 → API 测试」页显示的 APP ID，不是开发者账号 ID 或别的应用的 ID | 《接入 PICO Platform Service SDK》第三步 |
   | 包名一致 | 控制台里这个应用的包名必须是 `com.spacetraveler`（我们 APK 的 `applicationId`，不含任何后缀） | 《应用发布前准备》「包名」必填项 |
   | 语音转文字是否开通 | 控制台该应用的「平台服务」里要**启用「语音转文字」** | 《PICO 平台服务》「按需在 PPS 开发平台启用并配置功能」 |

   另外记一条本机事实：`app-debug.apk` 用的是 **Android Debug** 证书
   （SHA-256 `a8bfd677e71790c2c5e063f49ea0aca964e3122dbfa893934ec183ec7dd777ff`）。
   若控制台要求应用签名匹配，这个自签证书需要单独登记；否则改用与登记一致的签名出包。
   以上三条哪一条不满足都会落到同一个 `11000`，**在没有平台侧读数前不要靠改代码去试**。

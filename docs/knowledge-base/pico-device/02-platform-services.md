# 平台服务（PPS）与云端语音：本机能核到什么程度

- 建立时间：**2026-12-10**
- 适用范围：任何要接「平台语音识别 / 豆包对话 / 语音合成」的 PICO Spatial 项目
- 与 `pico-emulator/` 的分工：本文件写**平台服务**（不是渲染 / 追踪），模拟器能力仍看 `pico-emulator/01-capability.md`

> PPS STT 依赖真机 Matrix 服务。未查到公开 PPS TTS 接口。当前教程在开发电脑预生成，头显播放本地录音。系统 TTS 探测记录见 §3.1。

---

## 1. PICO 平台语音识别（PPS Speech Pack）

| 事实 | 证据 | 档位 |
| --- | --- | --- |
| Maven 坐标 `com.pico.pps:platform-service-speech:1.0.0` 存在且可下载（AAR 19 KB） | 2026-12-10 `HEAD` 请求 `artifact.bytedance.com/repository/Volcengine/com/pico/pps/platform-service-speech/1.0.0/platform-service-speech-1.0.0.aar` → 200 | 本机核实 |
| 官方文档写的 **1.1.1 在该仓库 404** | 同日同路径直接 404 | 本机核实 |
| 仓库里**确实存在的版本**到 `1.0.1-alpha.15` 为止（`maven-metadata.xml`，`lastUpdated=20260709`）；稳定版只有 `1.0.0` | 同日拉 `maven-metadata.xml` 原文 | 本机核实 |
| 对外 API（`javap` 反查 AAR 内 `classes.jar`） | 见下代码块 | 签名已核实（jar 反查），行为 `未验证` |
| 依赖系统 Matrix 服务 `action = com.bytedance.matrix.action.speech`，运行版本要求 ≥ `600304000` | AAR 内 `AndroidManifest.xml` + 类常量字符串 | 签名已核实（jar 反查） |
| **只能在真机**：模拟器不提供 Matrix 语音服务 | 依据同上一行（模拟器没有该服务） | `未验证`（未在模拟器上跑过初始化失败路径） |
| 每句最长 **60 s**；必须 `android.permission.RECORD_AUDIO`；必须写 `pvr.app.id` | 官方文档 <https://developer-cn.picoxr.com/document/platform_service/speech-to-text/> | 官方文档（未实测） |
| **`pvr.app.id` 只从清单 meta-data 读，没有任何回退**：`PPSSdkCore.getCurrentAppId` = `AppUtils.getAppIdFromManifest(context, "pvr.app.id")`，取不到返回空串（不会退化成包名），空串原样进 `GetConfigurationRequest.appId` | 2026-12-14 `javap -c` 反查 `pps_sdk_base-1.0.0.aar` | 本机核实（jar 反查） |
| **配置失败不回调上层**：`SpeechClientImpl$1.onFailure` 只写一句 `MLog.e("getConfig->onFailure() …")`，**不调用** `SpeechListener.onSpeechInitResult` ⇒ 上层只能等自己的超时、拿不到 `errMsg` | 同上，反查 `platform-service-speech-1.0.0.aar` | 本机核实（jar 反查） |
| **`MLog` 默认两处落点都关**：`android.util.Log` 受静态 `sPrintable` 控制（`MLog.setEnabled`），另一处走 `PPSSdkCore.logBridge`（`PPSSdkCore.enableLog`）。不注册桥 ⇒ 失败原因**彻底不可见** | 同上，反查 `MLog` / `PPSSdkCore` | 本机核实（jar 反查） |
| `BaseClient` 构造时自动调 `PPSSdkCore.init(sdkContext)` ⇒ 只要用 `PicoSpeechClient.getSportClient`，`getCurrentAppId` 不会抛"please init ppssdkcore first" | 同上 | 本机核实（jar 反查） |

```text
PicoSpeechClient.getSportClient(Context) : ISpeechClient
ISpeechClient.initAsrEngine(Application)
ISpeechClient.startAsr(autoPunctuate: Boolean, maxDurationSeconds: Int, realtime: Boolean)
ISpeechClient.stopAsr()
ISpeechClient.setAsrResultCallback(SpeechListener)
SpeechListener.onSpeechMessage(SpeechAsrResult)   // getText() / getFinal() / getSessionId()
```

**影响**

1. 任何"语音输入"都要先做成接口 + 两个实现（平台实现 / 文本注入实现），否则真机调试成本极高
   （一天只能调十条口令），且模拟器一条都回归不了。
2. 平台**不给唤醒词**：一句"这句话是不是对这个角色说的"必须自己判（词表 → 本地否决 → 交给对话模型）。
3. 60 s 上限意味着"常听"必须到点重启；**重启间隙是否丢字未验证**，要做成 55 s 主动重启并统计丢字率。
4. 依赖 Matrix 版本 ⇒ 4 Ultra（OS 5）与旧系统上必然不可用，必须有降级路径。
5. **排障顺序（2026-12-14 起）**：先看进程日志里有没有 `PPS-SDK:` 行 ——
   没有说明日志桥没装（`PPSSdkCore.enableLog` 未注册），此时"语音没反应"是**无证据**状态，
   不要去猜 APP ID / 网络；有 `getConfig->onFailure` 才读得到 Matrix 那一侧的拒绝理由。

**实测的失败码（2026-12-14 真机）**：

| 读数 | 含义 | 备注 |
| --- | --- | --- |
| `PPS-SDK[ApiAvailableHelper]: canResolveCoreService = true` | 系统里**有** Matrix 核心服务 | 排除"设备缺服务"这一类问题 |
| `getConfig->onFailure … PPSSDKException: code:-100012 msg:Network is unavailable` | 拿 asr 配置这一步被拒 | **不等于设备没网**：同机 `ping www.baidu.com` 18.4 ms 通，但 `dumpsys connectivity` 把该 WLAN 标成 `PARTIAL_CONNECTIVITY`（无 `VALIDATED`），`captive_portal_http_url` / `_https_url` 为 `null`（用系统默认 gstatic / google 探测地址，本网络不可达）⇒ **推定**它要求"已验证网络"（未验证） |
| 上层 `BIRD-STT: PPS 初始化超时（20000 ms 没回调）` | SDK 失败不回调的证据 | 与 `SpeechClientImpl$1.onFailure` 反编译结果一致 |
| `getConfig->onFailure … PPSSDKException: code:11000 msg:… message: AppID无效` | 网络这一关过了之后，**卡在 App ID 判定** | 2026-12-14 09:31，清单已注入 `pvr.app.id`、WLAN 已 `VALIDATED`。同一个 `11000` 覆盖三种可能，**没有平台侧读数就分不开**（见下） |
| `PPS-SDK[SpeechSDK-ClientImpl]: initAsrEngineInner(), asrJsonStr = {"app_id":…,"token":…}` + `PPS-SDK[SpeechSDK-ReflectHelper]: initEngine return: 0` | **初始化成功**（真机首次跑通） | 2026-12-14 09:48 / 10:01，App ID `1b446454…`、控制台包名 `com.spacetraveler`、已启用「语音转文字」。**这条一连串出现在 09:48，说明前面两个前置（网络已验证 + App ID 有效）都已满足** |
| 上层 `BIRD-STT: PPS 引擎就绪（init=0）` → `PPS 开麦（startAsr=0）` → `局部「啾」…「啾啾过来」` → `最终「啾啾过来。」` | 端到端语音识别通了（离麦说话 → 文本 → 指令） | 2026-12-14 真机；见 [`BUG-0390`](../../bugs/BUG-0390-bird-stt-silent-init-failure.md) §5 |
| `PPS-SDK[SpeechSDK-ReflectHelper]: initEngine return: -1`（对**已初始化**的引擎再调 `initAsrEngine`） | 二次 init 必失败 | 2026-12-14 10:0x 前实测：`bird mic` 停止走的是"连续失败刹车"（不卸引擎），再次开麦又调 `initAsrEngine` ⇒ `-1`，直到重启应用。修法：`engineReady` 为真时跳过 init（[`BUG-0391`](../../bugs/BUG-0391-bird-stt-silence-stops-mic.md)） |
| `PPS startAsr 返回 -402`（紧接 `init=0` 的第一次开麦） | 引擎刚就绪、内部还没收尾 | 每次冷启都会撞一次，0.4 s 后重开即成功；`-402` 不表示配置错 |
| `PPS 识别错误 1013 — No valid speeches found in input audio` | **这一段窗口里没有语音**（autoStop 10 s 内没人说话），不是链路故障 | 2026-12-14 真机：连续静音窗口每秒级重试都能正常出结果；把它记作"失败"会让安静一分钟左右就停麦（[`BUG-0391`](../../bugs/BUG-0391-bird-stt-silence-stops-mic.md)） |

**`11000 AppID无效` 的三个前置（官方文档口径，`未在控制台实测`）**：

| 前置 | 要求 | 出处 |
| --- | --- | --- |
| App ID 出处 | 取该应用「概览 → **API 测试**」页显示的 APP ID；不是开发者账号 ID、不能是别的应用 | 《接入 PICO Platform Service SDK》第三步 |
| 包名一致 | 控制台里应用的包名必须等于 APK 的 `applicationId`（本项目 `com.spacetraveler`，debug 无后缀） | 《应用发布前准备》「包名」 |
| 服务开通 | 该应用「平台服务」里要**启用「语音转文字」** | 《PICO 平台服务》「按需在 PPS 开发平台启用并配置功能」 |
| 签名（未证实） | 若控制台校验签名，debug 自签证书需登记；本项目 `app-debug.apk` = Android Debug 证书 SHA-256 `a8bfd677…d777ff` | `apksigner verify --print-certs`，是否被校验 `未验证` |


```text
initAsrEngine
  → get_platform_configuration(appId = 清单 pvr.app.id, modules = ["asr"])
      ├─ 成功 → initAsrEngineInner：asr JSON{app_id, cluster, token, host, path} → Matrix 引擎
      └─ 失败 → 仅 MLog.e（不回调上层）
```

---

## 2. 豆包 / 火山方舟（云端，非平台服务）

| 事实 | 证据 | 档位 |
| --- | --- | --- |
| PICO OS 的**系统豆包**没有任何第三方 API（不能调用、不能隐藏悬浮球） | 项目 ADR-0032 的调研结论 | 官方文档（未实测） |
| 对话：方舟 Ark Chat Completions（OpenAI 兼容） | 官方文档 | 官方文档（未实测） |
| 语音合成：`wss://openspeech.bytedance.com/api/v3/tts/bidirection`，`seed-tts-2.0`，流式返回 PCM **24 kHz 单声道 16 bit** | 官方文档 | 官方文档（未实测） |
| 端到端"首包"延迟预算：STT final 0.2–0.4 s + LLM 首 token 0.3–0.8 s + TTS 首包 0.2–0.4 s | 各环节公开量级，非本机实测 | `未验证` |

**影响**：云端不可达 / 无密钥 / 首包超时都必须降级到本地脚本行为，不能阻塞主循环；
密钥只走环境变量或 `.env`，不入库。

---

## 3. 播放侧（本项目已跑通的两条通道，见 `pico-emulator/06-api-surface.md` §6.3）

| 通道 | 用在哪 | 档位 |
| --- | --- | --- |
| 实体 PCM **拉流**（`Entity.prepareAudioStream` + `AudioStreamDataCallback`） | TTS 这种"边收边放"的流 | `模拟器已验证`（节奏与控制器；出声未验证） |
| 实体**文件型**音频（`AudioResource.load(..., FROM_STORAGE)` + `entity.playAudio`，wav / ogg） | 短音效（鸟叫、提示音） | `模拟器已验证`（通道；出声与方位未验证） |
| 非循环音效**没有播完回调**，只能轮询 `isCompleted()` | 两条通道都一样 | `模拟器已验证` |

---

### 3.1 系统 TTS 探测（2026-12-14 真机，OS 6.3.1）

独立测试包成功绑定 Qualcomm Speech 1.0.0，初始化返回成功，枚举 8 个 Voice 条目，含声明不需联网的 zh-CN。指定引擎合成中英文文件各等 10 秒，默认引擎短句静音朗读及中文文件合成各等 15 秒。四次均入队后超时，文件为零字节，未收到有效音频回调。只验证了这版固件和这些调用，根因未定。测试包已卸载，证据在 `artifacts/tts-check-1214-b3110/`。游戏不依赖这条链路。

## 4. 未核实

- `startAsr(..., realtime = true)` 的部分结果节奏与字段（只有 `getFinal()` 之外的语义未测）。
- 60 s 重启间隙丢字率。
- 模拟器上 `initAsrEngine` 的具体失败形态与异常类型（只按"依赖服务缺失"推定失败）。
- **空 APP ID 时 Matrix 到底拒绝还是照发**（2026-12-14 未取到：第一次跑到 `bird summon` 时
  设备被 GPU 看门狗杀掉，超时分支还没到；下一次带日志桥跑一遍就能回答）。
- **`11000` 的确切判定条件**（2026-12-14 09:31 只拿到错误码）：包名不符 / 服务未开通 / 签名不匹配
  都会落到这一条，未做二分。要回答它必须能读控制台状态，代码侧无法探。
- 平台是否对 STT 有并发 / 频次限制。

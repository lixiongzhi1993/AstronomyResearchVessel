# 平台服务（PPS）与云端语音：本机能核到什么程度

- 建立时间：**2026-12-10**
- 适用范围：任何要接「平台语音识别 / 豆包对话 / 语音合成」的 PICO Spatial 项目
- 与 `pico-emulator/` 的分工：本文件写**平台服务**（不是渲染 / 追踪），模拟器能力仍看 `pico-emulator/01-capability.md`

> 一句话结论：**STT 是"真机限定 + 依赖 Matrix 系统服务"的一条通道，模拟器验不了；TTS 没有平台服务，
> 只能走火山引擎云端 WebSocket。** 两条都不属于 Spatial SDK，版本与依赖要单独核。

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

## 4. 未核实

- `startAsr(..., realtime = true)` 的部分结果节奏与字段（只有 `getFinal()` 之外的语义未测）。
- 60 s 重启间隙丢字率。
- 模拟器上 `initAsrEngine` 的具体失败形态与异常类型（只按"依赖服务缺失"推定失败）。
- 平台是否对 STT 有并发 / 频次限制。

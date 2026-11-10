---
name: navigator-voice-backends
description: 接本机 STT / 平台 TTS / 本地小模型时使用，含探测与降级
---

# 语音后端接入

## 原则

**接口先行，后端可换**。`SpeechRecognizer` / `SpeechSynthesizer` / `NavigatorLanguageModel`
三个接口是本子项目与外部世界的全部接触面。接一个新后端 = 新增一个实现类，不改会话逻辑。

## 1. 语音转文字（STT）

### 本机验证（推荐先做）

```powershell
$env:NAVIGATOR_STT_COMMAND = "whisper-cli -m <模型路径> -f {audio} -nt"
.\gradlew.bat -p pre_dev_navigator_voice run --args="doctor"
```

`{audio}` 会被替换成临时 WAV 路径；程序只读标准输出第一行。
超时（4 秒）/ 非零退出 / 空输出 → 返回 null → 会话降级为"没听清"。

### 集成到父项目

平台 STT 通常给的是**流式回调**。包一层时注意：

1. 把回调结果攒成一句完整的话再返回 `Transcript`，不要把每个中间结果都送进来；
2. 明确"一句话结束"的判据（静音 600ms / 平台 VAD 事件），否则会反复触发会话；
3. 置信度拿不到就给 `null`，不要伪造 `1.0`。

## 2. 语音合成（TTS）

当前只有 `WavToneSpeechSynthesizer`：**占位音节，不是人声**，用途是验时长与时序。

接平台 TTS 时：

| 要点 | 做法 |
| --- | --- |
| 异步 | 平台 TTS 一般异步；`speak()` 只负责**发起**，用队列保证按序播放 |
| 打断 | 玩家插话要能 `stop()`；当前接口还没有，集成时加 `cancel()` |
| 时长 | 用真实音频时长回填 `SpeechClip.durationSeconds`，不要用字数估算 |
| 失败 | 返回 null，文字回复照常显示 |

## 3. 本地小模型

默认关闭。启用：

```powershell
ollama pull qwen2.5:1.5b
$env:NAVIGATOR_USE_SLM = "1"
$env:NAVIGATOR_SLM_MODEL = "qwen2.5:1.5b"
.\gradlew.bat -p pre_dev_navigator_voice run --args="ask 还有多远 --slm"
```

**必须验证的三件事**：

1. 模型胡说数字时，回复退回规则版本（`NavigatorSessionTest` 里已有这条用例，可照着写）；
2. 模型卡住时 1.5 秒内放弃（同上）；
3. 模型不可达时 `doctor` 报"端口不可达"而不是崩。

### 换别的推理后端

实现 `NavigatorLanguageModel` 即可（llama.cpp server、LM Studio、自建 HTTP 都行）。
**不要**在 `NavigatorSession` 里写后端分支——那会把降级逻辑和实现耦死。

## 不要做

- ❌ 在仓库里存模型权重、二进制、API Key
- ❌ 让 STT 的原始识别文本直接进 `NavigatorResponder`（先过 `IntentParser`，否则会"猜"）
- ❌ 把 TTS 失败当成致命错误：文字回复才是主通道

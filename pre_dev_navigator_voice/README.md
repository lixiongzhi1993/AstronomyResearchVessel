# pre_dev_navigator_voice —— 导航员语音系统预研

目标是"能听懂玩家问什么、只说自己知道的事、并且不让人等"。
本子项目在**不用模拟器、不联网**的前提下把整条链路跑通，集成时替换后端即可。

## 1. 范围

| 做 | 不做 |
| --- | --- |
| 意图识别（七类）+ 基于快照的事实回复 | 自由对话 / 闲聊 |
| 本地小模型**只改写措辞**，并做数字校验 | 让小模型决定"回答什么"、决定数值 |
| STT / TTS 的接口 + 本机可用的实现 + 降级 | 内置语音模型权重、下载模型、打包二进制 |
| 句子长度 / 时长预算、端到端耗时统计 | 音频后处理（降噪、混响）——属 `pre_dev_audio_synthesis` |
| 文本输入 / 脚本输入 / 外部进程输入三种驱动 | 麦克风采集与 VAD |

## 2. 快速开始

```powershell
# 1) 生成样本宇宙快照（可手改字段做实验）
.\gradlew.bat -p pre_dev_navigator_voice run --args="sample"

# 2) 脚本回放六个典型问题（不需要麦克风）
.\gradlew.bat -p pre_dev_navigator_voice run --args="demo"

# 3) 单问
.\gradlew.bat -p pre_dev_navigator_voice run --args="ask 还有多远"

# 4) 交互
.\gradlew.bat -p pre_dev_navigator_voice run --args="repl"

# 5) 自检（缺什么会明说）
.\gradlew.bat -p pre_dev_navigator_voice run --args="doctor --probe-slm"
```

产物：`out/voice/navigator-<指纹>.wav`（**占位音节**，只用于验证时长与时序）。

## 3. 链路与降级

```
麦克风/文本
   │  SpeechRecognizer（可选）
   ▼
IntentParser ──► NavigatorResponder ──►（可选）本地小模型改写 ──► GroundingValidator
                                                     │ 不合规 → 丢弃改写
                                                     ▼
                                              SpeechSynthesizer
```

| 缺失 / 超时 | 行为 | 事实是否仍正确 |
| --- | --- | --- |
| 没有 STT | 只能文本输入，`listen()` 返回 null | ✅ |
| STT 超时（默认 1.2s） | 提示重说 | ✅ |
| 没有小模型 / 超时（1.5s） | 用规则回复 | ✅ |
| 小模型输出了没出处的数字 | 丢弃改写，标 `degraded` | ✅ |
| TTS 失败 / 超时（0.8s） | 只返回文字 | ✅ |

## 4. 目录

```
pre_dev_navigator_voice/
├── src/main/kotlin/com/spacetraveler/predev/navigator/
│   ├── Main.kt                     CLI：doctor / sample / context / ask / repl / demo
│   ├── context/UniverseContext.kt  导航员唯一的事实来源（不可变快照）
│   ├── context/ContextJsonLoader.kt 快照 JSON 读写
│   ├── intent/…                    意图定义 + 关键词识别
│   ├── reply/…                     规则回复 + 事实格式 + 数字校验
│   ├── language/…                  本地小模型接口 + Ollama 实现 + 提示词
│   ├── speech/…                    STT / TTS 接口 + 脚本 / 外部进程 / 占位合成
│   ├── session/NavigatorSession.kt 串联全链路 + 预算 + 降级
│   ├── support/Timeouts.kt         统一超时入口
│   └── json/MiniJson.kt            零依赖 JSON 解析
├── docs/design/navigator-dialogue.md
├── docs/decisions/ADR-0001-grounded-rule-first.md
└── docs/findings/README.md
```

## 5. 与父项目的技术对齐

| 维度 | 父项目 | 本子项目 |
| --- | --- | --- |
| 语言 / 构建 | Kotlin 2.0.0 / JBR 21 / 同一份 wrapper | 同 |
| 数据单位 | 米、秒、百分比 | 同（只在念出来时换算成公里） |
| 名词口径 | `docs/glossary.md`（行星系 / 中央天体 / 锚点） | 同；见 `UniverseContext` 的枚举 |
| 平台 API | PICO Spatial SDK | **不依赖**；平台能力通过接口注入 |

## 6. 集成到父项目的顺序

1. 父项目实现 `UniverseContext` 的导出（字段见 `context/UniverseContext.kt`）；
2. 把平台 STT 包一层 `SpeechRecognizer`，把平台 TTS 包一层 `SpeechSynthesizer`；
3. `IntentParser` 与 `NavigatorResponder` 原样搬过去（纯 Kotlin，无依赖）；
4. 小模型改写**先不上**：用规则回复跑一段时间，收集"哪些问题识别不了"再决定要不要上 SLM。

## 7. 当前已知短板

1. 占位语音不是人声；音色 / 韵律属于音频合成子项目与集成时的平台 TTS。
2. 意图是关键词匹配，没有同义词表之外的泛化能力；"到那颗蓝色的星球还有多远"只能靠"多远"命中。
3. 没有上下文记忆（"那它呢"这种追问不成立）。
4. 没有打断（barge-in）：导航员说话时玩家插话不会被截断。
5. 英文关键词只覆盖少量说法，双语混说时会退化。
6. 时长估算按 4 字/秒；真人语速与平台 TTS 会不同，集成时要用真实音频重测。

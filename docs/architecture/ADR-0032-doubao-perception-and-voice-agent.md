# ADR-0032：豆包接入——系统豆包不开放第三方调用，自建「注视感知 + 云豆包语音代理」

- 状态：**调研完成（2026-12-08）· 未实施 · 待负责人拍板**
- 决策者：Agent（按 [`research-before-decide.mdc`](../../.cursor/rules/research-before-decide.mdc)），
  由负责人 2026-12-08 的需求触发
- 触发：负责人提出三件事 ——
  ① 视线落在驾驶舱物体上立即取该物体信息；
  ② 把①的数据接进豆包，让豆包在被问「我看到的是什么」时调用感知接口并查本项目教程；
  ③ 若真机豆包能被外部接口调用，做一个蜂鸟模型承载豆包、隐藏唤起时的悬浮球、声音从蜂鸟发出
- 关联：[ADR-0008](ADR-0008-domain-sdk-boundary.md)（领域层不碰 SDK）·
  [ADR-0012](ADR-0012-gaze-proxy-lod.md)（注视方向的使用口径）·
  [`interactive-affordance.mdc`](../../.cursor/rules/interactive-affordance.mdc)（命中范围四件套）·
  [`pointer-cursor.mdc`](../../.cursor/rules/pointer-cursor.mdc)（指向点唯一权威）·
  [BUG-0307](../bugs/BUG-0307-hud4-tap-lands-one-row-low.md)（真机眼追精度实测）
- 平台文档：`docs/pico-cli-corpus/pico-sdk/6.2/agent-vault/spatial/documentation/`
  `spatial-sdk_tracking_eye-tracking.md`、`spatial-sdk_audio_use-spatialaudiotrackextension.md`；
  API 索引 `api-reference/com.pico.spatial.audio.md`、`api-reference/com.pico.spatial.core.ecs.audio.md`

---

## 0. 一句话

**PICO OS 里那个系统豆包，第三方应用一行接口都拿不到**（不能调、不能注册工具、不能隐藏悬浮球、
不能把球塞进模型里）；要在应用内做到「豆包听懂 → 调感知接口 → 控制蜂鸟 → 声音从蜂鸟出来」，
唯一可行路径是**火山方舟的豆包实时语音 API（Seeduplex `1.2.6.1`）+ Function Calling + 应用内自建代理**，
声音用 `SpatialAudioTrackExtension(OBJECT)` 绑到蜂鸟实体上做 3D 定位。
第 1 件事（注视取物）**本项目已有 90% 的零件**，缺的只是「物体注册表 + 停留判定」。

---

## 1. 取证

### 1.1 系统豆包：没有任何对外接口

| 事实 | 证据 | 档位 |
| --- | --- | --- |
| PICO Spatial SDK 不带任何「助手 / 豆包 / AI 对话」能力 | 语料库 1,594 个文件（6.1 / 6.2 / 6.3）全文检索 `豆包` / `doubao` / `悬浮球` = **0 命中**；`com.pico.spatial.core` AAR 的一级包只有 `audio` 与 `core`，其余能力在 `sense` / `tracking` / `ui` / `tools`，没有 assistant / AI 包 | 语料检索 + jar 反查已验证（2026-12-08） |
| 系统级 UI（悬浮球）不归应用管 | 悬浮球是 OS 系统进程的窗口；第三方应用既没有绘制权也没有隐藏/移动/覆写权（Android 侧只有"在自己的窗口上画"，没有"改别人的窗口"） | 平台事实（无接口 = 无法实现） |
| 想"把球塞进模型里"也不行 | 同上：应用无法给系统窗口挂父实体、无法改它的位姿，也无法把它渲染进本应用的 Stage | 平台事实 |

> 结论：**「隐藏悬浮球」「塞进蜂鸟」这类方案在应用侧不可实现**，不是"没找到 API"，是"设计上不开放"。
> 只要不召唤系统豆包，就**不会出现**那个球 —— 这是唯一可用的"隐藏"方式。

### 1.2 眼动追踪：API 齐、精度有限，判定要分层

| 事实 | 证据 | 档位 |
| --- | --- | --- |
| 眼追只在 **Full Space** 可用，且 `EYE_TRACKING` 是**运行时**权限 | 官方《眼动追踪》原文："Eye tracking data can only be retrieved when the app's mode is Full Space."；权限必须 `requestPermissions` 动态申请 | 官方文档 |
| 本项目已接好眼追射线，并已处理"首帧零值位姿" | `tablet/EyeRaySource.kt`：`EyeTrackingProvider` → `eyeGazeDirection()`（局部 −Z → 世界）→ `eyeRayUsable()`（零值/退化拒用），并每 120 帧打一行读数 | 真机已验证（2026-12-08，见 BUG-0307 §8.1） |
| 真机眼追**有数据，但精度约 1°**，且可能未校准 | BUG-0307：hud-4 平台落点系统性地低一行（1.1 m 处 ≈ 2.1 cm ≈ 1.1°）；`EYE-RAY` 与头视相差 31° 方位；首帧 `起点=(0,0,0) 方向=(0,0,-1)` | 真机已验证 |
| **点击/选择判定以平台 GazePinch 落点为准**，自建射线只配做悬停反馈 | BUG-0307 §8.3：平台"不向应用开放注视 hover 细节"；结论是"点击判定完全交给平台派发，我们只做 `uv` 映射与视觉反馈" | 真机已验证 + 官方口径 |
| 平台要"选中"一个实体，必须有 `CollisionComponent` + `InteractableComponent`；只隐藏 `isVisible` 仍会吃掉命中 | `platform/InteractableSurface.kt` 顶部注释（2026-12-07 真机：`pinch=1` 但应用侧零点击）与 `setSurfaceInteractive()` | 真机已验证 |

> 对第 1 件事的含义：**"视线落上去立刻出信息"可以做，但不能指望 1° 精度**。
> 有捏合的场合以**平台落点**为准；纯注视（没有任何平台事件）只能走自建射线，
> 判据要用「大包围盒 + 停留 200–300 ms + 回滞 + 置信度」，并允许玩家纠正。

### 1.3 空间音频：能把任意 PCM 绑到实体上（本项目首次拿到确切接口）

| 事实 | 证据 | 档位 |
| --- | --- | --- |
| `SpatialAudioTrackExtension` 在 6.2.8 core AAR 里存在 | `javap`：`attachToEntityWithAudioTrack(Entity, AudioTrack)`、`attachToEntityWithBuilder(...)`、`enableSpatialAudio(bool, AudioTrack)`、`SpatialAudioMode.{CHANNEL, AMBIENT, OBJECT}` | jar 反查已验证 |
| `OBJECT` 就是"每路音源有独立 3D 位置与朝向"的完全空间化 | 官方《使用 SpatialAudioTrackExtension》：`OBJECT` = "Full 3D positional audio with both position and orientation … such as character dialogue in a video panel"；示例明确 `attachToEntityWithBuilder(targetEntity, builder)` | 官方文档 |
| 另有实体级音频流接口（**文档没有，只反查到**） | `Entity.playAudioStream(AudioStreamConfig, AudioStreamDataCallback)` → `AudioStreamPlayerController.writeStreamData(ByteBuffer, int, boolean)` / `play()` / `stop()` / `flushStream()` / `setVolume()` | jar 反查已验证；**行为未验证** |

> 结论：**"声音从蜂鸟身上出来"这件事有官方通道**，不需要自己想 DAC 偏移。
> 先用文档里那条 `SpatialAudioTrackExtension`（有官方示例），`playAudioStream` 留作性能优化备选。

### 1.4 豆包云 API：三种形态，能力与限制完全不同

| 形态 | 能做什么 | 对本需求的关键限制 |
| --- | --- | --- |
| **① 系统豆包（PICO OS 内）** | 系统级语音助手、悬浮球、系统快捷键 / 唤醒词 | **零接口**：不能调、不能注册工具、不能隐藏球（§1.1） |
| **② 火山方舟 · 豆包大模型 API**（`POST /api/v3/responses`，`doubao-seed-2-1-pro-260915`） | 文本推理、**标准 Function Calling（JSON Schema）**、可自定义 system prompt | 只给文本/工具；语音要自己接 ASR/TTS |
| **③ 火山方舟 · 实时语音（Seeduplex）** | `wss://openspeech.bytedance.com/api/v3/duplex/realtime/dialogue`，`model` 固定 `1.2.6.1`；上行 PCM 16 kHz、下行 PCM 24 kHz；**原生 tools + FC 回传**；`speech_text_buffer.replacement.append/commit` 可直接指定文本合成 | 需长连 WebSocket；按量计费；**未实测延迟** |
| ④ 豆包助手 API（"豆包 App 同款"） | `chat` / `deep_chat` / `ai_search` / `reasoning_search`，`header: ark-beta-doubao-app: true` | **仅文本输入、单次只能开一个功能、明确"不支持与自定义 Function Calling 同时调用"、默认 2 QPS、按次计费** ⇒ **不能用来做"豆包调感知接口"** |
| ⑤ 豆包开放平台（插件 / 技能 / MCP） | 把你的 MCP 工具装进**豆包 App**（发布到插件市场后用户安装即可用） | **PICO 头显里的系统豆包是否支持插件 = 未验证**；即使支持，MCP 是 HTTP 往返，**不能实时驱动 3D 实体** |

> **②③ 才是本需求的通道；④ 是陷阱**（名字最像"豆包 App"，却恰好不能挂自定义工具）。

实时语音的关键事件（来自官方文档，已存档）：

```
session.create       → audio.input{ pcm, 16000 } / audio.output{ pcm, 24000, voice }
                       tools: [{ type: "function", name, description, parameters(JSON Schema) }]
下行 response.function_call_arguments.done → {call_id, name, arguments}
上行 conversation.item.create { role: "tool", call_id, content:[{type:"input_text", text}] }
下行 response.output_audio.delta → Base64 PCM（24 kHz）
上行 speech_text_buffer.replacement.append/commit → 直接指定文本合成音频（不经模型闲聊）
```

---

## 2. 决策

### D1 不用系统豆包，做**应用内语音代理**

系统豆包满足不了「调感知接口 / 控 3D 实体 / 隐藏球 / 3D 声源」中的任何一条。
自建代理一次拿走全部四条，且**没有悬浮球**（不存在需要隐藏的东西）。

### D2 感知模块 = 本地注视感知；**平台落点优先，纯注视走自建射线 + 停留**

| 层 | 做法 |
| --- | --- |
| 预判（悬停反馈、立即出信息卡） | 复用 `EyeRaySource` 的自建射线 + 停留判定（`DWELL_MS`），带 `confidence`；**只读、不当作点击** |
| **权威判定（有捏合时）** | **平台 `GazePinch` 落点 / `targetedEntity`**（§1.2）：200 ms 内出现过平台落点就用它覆盖预判 |
| 语音提问（"这是什么"）时没有捏合事件 | 用最近 `GAZE_HOLD_MS`（≈ 400 ms）内的预判目标，返回 `confidence`；说错允许玩家纠正 / 追问 |
| 兜底 | 玩家捏合确认；或指一下再说"这个" |
| 停留判定 | 纯函数：同一 `objectId` 连续 ≥ `DWELL_MS`（建议 200–300 ms）且角速度低于阈值才触发；离开需 `RELEASE_MS` 回滞 |

物体必须有 `CollisionComponent` + `InteractableComponent`，且**隐藏时同步撤掉**（`setSurfaceInteractive`），
否则看不见的物体会继续吃掉注视命中（`BUG-0303` / `BUG-0307` 同一坑）。

### D3 工具面：只发**意图**，不写位置

| 工具（FC） | 参数 | 返回 | 约束 |
| --- | --- | --- | --- |
| `get_gazed_object` | 无 | `{id, name, oneLiner, confidence}` | 只读最近一次有效注视目标；无目标时返回 `{found:false}` |
| `get_object_tutorial` | `objectId` | `{steps[], docPath, aliases[]}` | 本地教程库；查不到返回 `{found:false}`，**不许编** |
| `fly_to` | `anchorId`, `offsetHint` | `{accepted:bool}` | 蜂鸟的**运动学**在本地跑，工具只说"去哪"（原则 1：可连续、可打断、有限速） |
| `look_at` | `targetId` | `{accepted:bool}` | 只改朝向意图 |
| `highlight_object` | `objectId`, `durationMs` | `{accepted:bool}` | 视觉反馈（复用指向光标的唯一风格，见 `pointer-cursor.mdc`） |
| `set_bird_mode` | `idle / follow / lead` | `{accepted:bool}` | 行为状态，不涉及位置 |

**禁止**：任何 `teleport` / `setPosition` / `setGazeTargetEntity` 类工具。
蜂鸟"飞过去"必须看得见过程（第一性原理 §四）。

### D4 声音：同一条实时会话 + 实体绑定

```
麦克风 16 kHz PCM ──(WebSocket)──> Seeduplex（ASR + LLM + TTS + FC）
                                      │
              response.output_audio.delta（24 kHz PCM）
                                      ↓
                    AudioTrack(MODE_STREAM) ── SpatialAudioTrackExtension(OBJECT)
                                      ↓
                         attachToEntityWithAudioTrack(birdEntity, track)
```

- 主动说话（"你看到的是天文望远镜，按这个键…"）走 `speech_text_buffer.replacement.append/commit`，
  **不经模型闲聊**，音色与同一会话一致，延迟最低。
- 文本推理（判断该说什么、查教程）可用 ② 文本 API 先在本地拼好，再交给 ↑ 合成。
- 不重建 `AudioTrack`：一条会话复用一条 track，只写 PCM；说话结束 `flushStream`/写静音。

### D5 悬浮球：不做"隐藏"，做"不召唤"

`hideFloatingBall()` / `attachBallTo(entity)` 这类需求**在本平台无法实现**（§1.1）。
产品口径写成：**本功能不使用系统豆包；游戏内的蜂鸟是应用自有代理**。

### D6 分层与解耦（ADR-0008）

```
perception/   注视感知（GazeTarget）           ← 纯函数 + SDK 适配层
knowledge/    物体注册表 + 教程库（id → 说明/步骤/文档）
assistant/    VoiceAgent 状态机 + ToolRouter  ← 只依赖端口，不 import SDK
audio/        EntityVoiceSink（端口）→ SpatialAudioTrackExtension 适配
avatar/bird/  蜂鸟行为（运动学、动画、位姿）   ← 只读意图
```

- `assistant` 不 import `com.pico.spatial.*`；WebSocket 走 `VoiceTransport` 端口，
  组合根选「真实 Seeduplex / 录制回放 / 本地 mock」（模拟器无麦克风也能跑）。
- 新增一种输入或一个工具 = 新增一个实现 + 组合根一行。

---

## 3. 三件事逐条判定

| # | 需求 | 判定 | 依据 | 代价 |
| --- | --- | --- | --- | --- |
| 1 | 视线落到物体上立即取信息 | **可行（已有 90%）** | `EyeRaySource` + 平台 `targetedEntity` 都已跑在真机；缺注册表与停留判定 | 小：1 个注册表 + 1 个纯函数 + 给舱内物体挂命中体 |
| 2 | 感知数据接进豆包，豆包调接口查教程 | **系统豆包不可行；自建可行** | 系统豆包零接口（§1.1）；②③ 原生 FC（§1.4） | 中：Realtime 客户端 + 工具注册 + 教程库 |
| 3 | 蜂鸟承载豆包、隐藏悬浮球、3D 声源 | **"隐藏球/塞进球"不可行；"蜂鸟承载"可行** | 球不开放（§1.1）；`SpatialAudioTrackExtension(OBJECT)` + `attachToEntity`（§1.3）；FC 控意图（D3） | 中：模型 + 行为 + 音频绑定 + 断线降级 |

---

## 4. 风险与边界

| 风险 | 影响 | 处置 |
| --- | --- | --- |
| 眼追精度 ~1° / 未校准 | 注视取物误判 | 大包围盒 + 停留 + 回滞；有捏合时用平台落点，纯注视时带 `confidence`；引导玩家做系统校准 |
| 必须联网 | 断网即不可用 | 降级：本地教程卡片 + 系统 TTS（音色不同，须在 UI 说明"离线模式"）；断线重连指数退避 |
| 麦克风权限 | 首启被拒就没有语音 | `RECORD_AUDIO` 运行时申请（当前清单**没有**这条权限）；拒绝后给"文字提问"入口 |
| 延迟 | 语音回合体验 | 首轮量三个数：说话结束→首帧音频、FC 往返、首帧到满音量；未量前不写进体验承诺 |
| 隐私 | 眼动 + 麦克风都是敏感数据 | **眼动原始位姿不出设备**，只上传文字描述；麦克风录音需明示并只在会话期间开启 |
| 计费 | 实时语音按时长/用量 | 按会话计；未使用时立即断连；单价以控制台为准（**未核实**） |
| 品牌表述 | 合规 | 不得写"与豆包联合出品"；写明"由火山方舟豆包大模型提供能力" |
| 音色不完全一致 | 用户预期 | 实时会话内可选音色；"与系统豆包一模一样"**未验证**，先按"接近"交付 |
| `playAudioStream` 无文档 | 走错路会白花时间 | 先只用官方示例那条 `SpatialAudioTrackExtension` |

---

## 5. 验证计划（分档）

| 层 | 手段 | 判据 |
| --- | --- | --- |
| JVM | 停留/回滞纯函数、教程库查找、工具参数序列化、PCM 分块节奏 | 全绿；边界（0 帧、跳目标、重复触发）有断言 |
| 模拟器 | 眼追不可用 ⇒ 调试注入固定射线；麦克风不可用 ⇒ 录制 WAV 按 20 ms 分帧喂 `input_audio_buffer.append`；WebSocket 用本地 mock 服务端回放事件 | 状态机走完一轮；无网络时降级路径可达 |
| 真机 | 端到端：看物体→问豆包→答出正确物体与教程→蜂鸟飞过来→声音方位跟蜂鸟 | 10 次里 ≥ 8 次物体正确；声源方位可辨；断网降级可用 |

**未验证项必须先标明**：`playAudioStream` 是否自带空间化；实时语音纯文本触发回复；
PICO 系统豆包是否支持豆包开放平台插件。

---

## 6. 未决问题（需要拍板 / 需要实测）

1. **是否接受"不使用系统豆包"**？若坚持要系统豆包参与，只剩"上架豆包插件（MCP）"一条路，
   且它**只能查资料，不能控蜂鸟**，还要先验证 PICO 头显的豆包是否支持插件市场。
2. 蜂鸟的交互深度：只做"跟随 + 解说"，还是要做"带路 / 拾取 / 停肩"？
   （决定行为状态机与动画数量）
3. 离线降级做到什么程度：只出文字卡片，还是也要出声（系统 TTS 音色不同）？
4. 教程库来源：手写 15–25 条（可控、可审）还是从 `docs/design/**` 半自动生成（快、易漂）？

---

## 7. 不做什么

- ❌ 不去逆向 / Hook 系统豆包进程（`algorithm-provenance.mdc` 的同类红线）
- ❌ 不做"隐藏系统悬浮球"的伪实现（改系统设置、无障碍覆写、录屏合成都不算）
- ❌ 不让 FC 直接写蜂鸟位置（原则 1：过程必须连续）
- ❌ 不把眼动原始数据上传云端
- ❌ 不在模拟器上编性能/延迟数字

---

## 8. 常见误解（2026-12-08 追问后补，防再次混淆）

> 这一节回答的四个问题在会话里被明确问过，说明 §1 的表述还不够直白。
> 每条的判据都是"**这条声音/这句话是谁的进程产的**"。

### Q1 「声音从蜂鸟出来」是用系统豆包还是接 API key？

**接 API key（火山方舟）。** 系统豆包在本项目里参与度为 0：

| 环节 | 系统豆包 | 云豆包（方舟） |
| --- | --- | --- |
| 拿到回复的 PCM | ❌ 拿不到（系统进程的音频，应用没有句柄） | ✅ `response.output_audio.delta`（Base64 PCM 24 kHz） |
| 把 PCM 送进 3D 声源 | ❌ 连 PCM 都没有 | ✅ 自己的 `AudioTrack` → `SpatialAudioTrackExtension(OBJECT)` |
| 让模型调你的接口 | ❌ 不能注册工具 | ✅ `tools` + `response.function_call_arguments.done` |

### Q2 「PSP 上的豆包空间音频可以接到其他物体上」——这个理解对吗？

**不对，这是把两件不同归属的事拼在了一起。**

| 容易混淆的说法 | 事实 |
| --- | --- |
| "豆包的空间音频" | **不存在这样一个东西**。`SpatialAudioTrackExtension` 是 **PICO Spatial SDK** 的类，跟豆包无关；它作用于**本应用进程里的一条 `AudioTrack`** |
| "接到其他物体上" | 可以做，但前提是**这条音频由你的进程产生**：自己合成的、自己解码的、自己从网络收到的 PCM。它绑的是**你的 `Entity`** |
| 系统豆包的声音能不能绑 | **不能**。那条音频在系统进程里，应用既没有它的 `AudioTrack` 句柄，也不能把系统窗口挂到自己的 `Entity` 下 |

一句话：**PICO 提供"把任意 PCM 绑到实体"的能力；能不能用上，取决于那条 PCM 是不是你自己产出的。**
云豆包满足这个前提（PCM 从 WebSocket 来，落在你手里）；系统豆包不满足。

> 顺带排除"录系统音频再绑"这条路：`AudioPlaybackCapture` / `MediaProjection` 技术上存在，
> 但①要用户授权录屏级权限、②延迟到百毫秒量级、③会把提示音/其它应用的声音一起录进来、
> ④拿不到"这一句是豆包说的"的边界 —— 而且它实质上是在**窃取系统助手输出**，
> 与 [`algorithm-provenance.mdc`](../../.cursor/rules/algorithm-provenance.mdc) 的同类红线冲突。**不做。**

### Q3 「有接口直接获取豆包的文本输出，从而控制蜂鸟」——对吗？

**有一半对，但推荐的接法不是"读文本再解析"。**

| 做法 | 可行性 | 评价 |
| --- | --- | --- |
| 读 `response.output_text.delta` / `.done`，自己 NLP 解析出"飞到哪里" | 可行 | ❌ 不要。自然语言 → 意图的解析必然不可靠，且模型措辞一变就坏 |
| **Function Calling**：模型直接产出受 JSON Schema 约束的 `{name, arguments}` | 可行 | ✅ **推荐**。参数是结构化的，`anchorId` 是枚举，解析层不存在 |
| 系统豆包的文本输出 | ❌ 不存在该接口 | —— |

已确认的下行事件（实时语音）：`response.output_text.delta` / `response.output_text.done`（模型回复文本）、
`response.function_call_arguments.done`（工具调用）、`conversation.item.input_audio_transcription.delta/completed`（用户说话转写）。
文本输出仍有用：驱动字幕 / 气泡文案 / 日志，但**不用于控制动作**，动作一律走 FC。

### Q4 「有上下文注入接口，还有系统提示词编写路径」——对吗？

**对，两样都有。**

| 能力 | 通道 | 细节 |
| --- | --- | --- |
| 系统提示词 | `session.create.instructions`（实时语音，官方样例已给）；文本 API 用 `instructions` 字段 / system 消息 | 可写角色、语气、边界（"只讲本项目舱内装置，不知道就说不知道"） |
| 上下文注入 | `conversation.item.create`（`role=user/assistant`，`content[].type=input_text`） | **每次最多 20 轮（40 条）完整 QA**，用于开场前预置"你是这艘船的蜂鸟向导"或玩家画像 |
| 上下文编辑 | `conversation.item.update` / `retrieve` / `delete` | 按 `id` 改 / 查 / 删；删除以**对话轮**为单位（传 user 侧 id 会连带删 assistant 那一半） |
| 工具回传 | `conversation.item.create` + `role=tool` + 同一个 `call_id` | FC 结果回填的唯一方式 |

> 注意区分：**系统提示词 ≠ 知识库**。教程内容建议走 `get_object_tutorial` 工具按需取，
> 而不是全塞进 `instructions` —— 提示词越长，首 token 延迟越高，且改一条教程要重连会话。

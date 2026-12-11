# 机械蜂鸟「小蜂」交互与喂养：可行性评估（仅研究，不实施）

- 状态：**只研究**。本轮不改任何 Kotlin / 资产 / Manifest / Gradle 配置，只把口径、证据、代价
  与阶段划分写清；所有"能 / 不能"都能指到一条 AAR 反查、一段项目既有代码或一份官方文档。
- 触发：负责人 2026-12-10 七条需求（STT + 双路控制 + 气泡与语音 + 仲裁 + 碰撞与手势 +
  停歇杆抓放 + 饥饿与商城 + 花朵拆分）。
- 前置：伴飞体本身**尚未接线**（见 §1.1）。七条需求全部建立在"鸟已经在场景里能飞、能换段"之上。
- 关联：[`design/hummingbird-companion.md`](../design/hummingbird-companion.md)、
  [`changes/2026-12-10-mechanical-companion-bird.md`](../changes/2026-12-10-mechanical-companion-bird.md)、
  [`architecture/ADR-0032-doubao-perception-and-voice-agent.md`](../architecture/ADR-0032-doubao-perception-and-voice-agent.md)、
  [`architecture/ADR-0033-hummingbird-companion.md`](../architecture/ADR-0033-hummingbird-companion.md)、
  [`knowledge-base/pico-emulator/06-api-surface.md`](../knowledge-base/pico-emulator/06-api-surface.md) §6.3 / §7.3 / §7.5。
- 档位口径：`模拟器已验证` / `真机已验证` / `未验证`。**AAR 反查只证明"签名存在"，不证明"行为可用"**，
  本文一律标成 `签名已核实`，不写成"已验证"。

---

## 0. 一页结论

| # | 需求 | 判断 | 一句话依据 |
| --- | --- | --- | --- |
| 1 | 真机 STT（PICO 平台服务） | ✅ 可做，**只限真机** | `com.pico.pps:platform-service-speech:1.0.0` 可下载（文档写的 1.1.1 是 404，仓库实际到 `1.0.1-alpha.15`），`ISpeechClient.startAsr(boolean,int,boolean)` 签名反查通过；依赖 Matrix 系统服务 `com.bytedance.matrix.action.speech`，模拟器没有 |
| 2 | 双路控制（脚本 / AI）+ 气泡 HUD + 颈部 TTS | ✅ 可做；**"多模态"要收窄成"文本 + 世界状态"** | 气泡有现成贴图→面片通道（`TelescopeNamePlate`）；颈部 TTS 有**本项目已跑通**的实体拉流（`StarMusicRig`）与 `SpatialAudioTrackExtension(OBJECT)` 两条路 |
| 3 | 未配置 AI 走脚本，配置后 AI 覆盖 | ✅ 可做（纯 Kotlin 仲裁器） | `CompanionPilot` 已经是"唯一写者 + 纯函数"的形态，仲裁器插在它前面即可，JVM 可全测 |
| 4 | 房间 mesh / 舱内虚拟物体**体积**碰撞 + 手势输入 | ✅ 可做（6.2.8 签名已核实） | `Scene.rayCast` / `Scene.convexCast` / `ShapeResource.createCapsule|createStaticMesh` / `MeshResource.createWithMeshModel` 均在 6.2.8 AAR 里；手势侧已有 26 关节与自锁抓握 |
| 5 | 停歇杆作为默认栖位、玩家自锁定抓放 | ✅ 可做（**必须先改 `CompanionPilot`**） | 现在 `PERCH` 只是"停在待机位"，没有锚点（源码注释明写）；栖位相对姿态可以直接从本体 `prop_perch` 骨骼的烘焙姿态反解，不必手工对位 |
| 6 | 饥饿值 + 平板商城 + 领取/背包 + 放平面 + 吸食 | ✅ 可做（复用三处既有设施） | 商城 = `TabletAppId` 加一项；落位 = `PlacementSolver`；抓放 = `CabinFurnitureGrab` 的 3 s 自锁；存档 = 既有节流 `SharedPreferences` 模式 |
| 7 | 花朵减面 + 花瓣/花蕊拆成独立部位 | ✅ **比预想简单：已经是独立节点，不用切几何** | 道具 GLB 的场景根就是 5 个网格节点：`V3_LabPerch` / `V3_FlowerStem` / `V3_LabPod` / `V3_MarsFlower`（花瓣）/ `V3_FlowerCore`（花蕊）。只需减面 + 起名规整 |

**五条最容易当成"到时候再说"的硬结论：**

1. **0 号前提是"把鸟接上"**。`CompanionPilot` 目前只被测试引用，`CompanionSpec.ASSET_PATH` 还指着
   生物蜂鸟，组合根里没有伴飞体。七条需求里 **2/4/5/6/7 都要求"鸟已经在飞、在栖、在吃"**，
   没有阶段 0 就全部无从验收。
2. **STT 在模拟器上永远验不了**。它依赖系统 Matrix 服务（运行版本 ≥ 600304000），模拟器不提供；
   而且每句最长 60 s、必须 `RECORD_AUDIO`、必须写 `pvr.app.id`。因此**必须现在就把"语音输入"
   做成接口 + 两个实现**（平台实现 / 文本注入实现），否则真机一天只能调十条口令。
3. **气泡不能逐字更新**。`TextureResource` 没有"就地更新像素"的入口（6.2.8 只有 `create(Bitmap)`），
   而 `create` 在 512×288 上就要 116 ms（KB C70）。所以文本流必须**按句 / 按块**换贴图，
   配合"三点打字指示"，否则每来一个 token 就掉一帧。
4. **吸食动画和"自由摆放的花朵"对不上**。`06_Flower_Feeding` 把花绑在 `prop_flower` 骨骼上
   （`[0.8872, 0.0283, -0.0086]`，与道具文件里花朵组的平移正好互为反号），也就是说**动画自带一朵花**。
   世界里的那朵花如果要留在桌面上被吸，就得让鸟"对准"它（§2.6 两个方案），不能直接播完事。
5. **"AI 覆盖脚本"已拍板为全覆盖（不留硬否决例外）**，因此"让它停"的延迟 = 一次 LLM 往返。
   必须单独实现两条不受仲裁管辖的路径：**本地立刻掐音频**、**物理输入（B 键 / 摆手 / 捏合）立即生效**，
   否则 AI 一卡，玩家就没有退出手段（§2.3）。

---

## 1. 现状盘点

### 1.1 伴飞体：有行为内核，没有接线

| 已有 | 位置 | 说明 |
| --- | --- | --- |
| 行为 / 运动学纯函数 | `companion/CompanionPilot.kt`、`CompanionFlight`、`CompanionHover` | 60 Hz 纯 Kotlin，`CompanionPilotTest` 覆盖；唯一写者 |
| 6 段动作语义 | `companion/CompanionClip.kt` | 悬停 / 前飞 / 栖停 / 起飞 / 降落 / 采蜜（`06_Flower_Feeding`） |
| 适配层骨架 | `companion/adapter/HummingbirdRig.kt` | 会加载 GLB、播片段、交叉淡入 |
| 定值唯一来源 | `companion/CompanionSpec.kt` | 悬挂距离 0.55 m、禁飞球 0.30 m、限速 1.8 m/s 等 |

| 缺 | 证据 | 影响 |
| --- | --- | --- |
| 组合根没有伴飞体 | 全仓 `CompanionPilot(` 只出现在 `app/src/test/**` | 模拟器里召唤不出来 |
| 资产还是生物版 | `CompanionSpec.ASSET_PATH = "asset://companion/hummingbird_aa_v3.glb"` | 与科幻设定不符（切机械版要同批做署名） |
| `PERCH` 没有锚点 | `CompanionPilot.kt` 类注释与 `targetFor()`：`PERCH` 与 `OFF` 同点 | 需求 5 必须改这里 |
| 没有避障 | 同一处注释："没有路径避障：舱壁、星图面板、平板都不绕" | 需求 4 要在这里加 |
| 没有"外部目标"入口 | `advance()` 的入参只有 `eye / forward / up` | 需求 5/6 需要"去某个世界点" |

### 1.2 资产：鸟与道具的解剖结构（本轮实测）

| 件 | 面数 | 结论 |
| --- | --- | --- |
| `hummingbird_robot_v1.glb` | 18,336 | 10 个网格全是鸟身（`mech_*`），**没有道具网格**；`prop_perch` / `prop_flower` / `flower_core_pulse` 只是 80 根骨里的**空道具骨**（带 0.0001↔1.0 缩放通道） |
| `V3_LabPerch` | 2,748 | 独立网格节点，可直接做可抓放家具 |
| `V3_FlowerStem` | 4,624 | 花茎 |
| `V3_LabPod` | 5,044 | 花液舱（可视为"花的底座"） |
| `V3_MarsFlower` | 14,032 | **花瓣**：4 个图元 = 玻璃花瓣 / 石英玻璃 / 内层花瓣 / 280 面的花萼 |
| `V3_FlowerCore` | 9,588 | **花蕊**（琥珀 LED + 铬 + 白芯） |
| 合计 | 36,036 | 鸟 : 花 ≈ 1 : 2 |

**关键结论**：需求 7 说的"把花瓣花蕊切割成独立部位"在**几何上已经成立**——道具 GLB 的场景根就是
5 个兄弟节点，各自带静止 TRS。要做的是：

1. **减面**（36 k → 建议 6 k 量级，花 ≈ 鸟的 1/3 才不喧宾夺主）；
2. **起名规整**（把 `V3_MarsFlower` 明确成 `FlowerPetals`，避免下一次把"花萼"误当花蕊）；
3. **拆文件**（花与栖杆分成两件 GLB，各自有独立包围盒与 SOURCE 记录）。

> 唯一的"切割"是**可选**的：如果想让"吃剩的花萼"留在桌上，从 `V3_MarsFlower` 里把 280 面
> 花萼图元单独提成一个节点即可——那是按材质拆图元，不是切几何，脚本可做。

### 1.3 可以复用的现成设施

| 需求 | 现成设施 | 复用程度 |
| --- | --- | --- |
| 文字贴片 | `TelescopeNamePlate`（Canvas 光栅化 → `TextureResource.create` → `UnlitMaterial` 面片）、`HudPanelRasterizer`、`EgressPromptRasterizer` | 抄三段式：主线程判变化 → 后台光栅化 → 下一帧换绑 |
| 方向永远朝玩家 | `NavTargetReadoutQuad` / `TelescopeNamePlate` 的 billboard 布局 | 逐帧算法线，**不用 `lookAt`**（会万向节翻转） |
| 空间语音 | `StarMusicRig`：`Entity.prepareAudioStream(config, callback)` + `ObjectAudioComponent`，平台做 HRTF | 直接把 TTS 的 PCM 灌进同一条拉流 |
| 短音效 | `sound/adapter/CuePlayer.kt`（SoundPool）+ 实体 `playAudio`（文件型，模拟器通道已验证） | 鸟叫走文件型更省事 |
| 抓放 | `CabinFurnitureGrab`（3 s 自锁）、`PlacementSolver` + `HorizontalSurface` | 栖杆 / 花朵同用 |
| 商城 | `tablet/TabletShell.kt` + `TabletAppId` + `tablet/ui/TabletApps.kt` | 加一个 `STORE` 项 |
| 存档 | `PortholeEditorHost` 的节流 `SharedPreferences` 模式 | 饥饿值 / 背包照抄节流写法 |
| 手势 | `avatar/HandPose.kt`（26 关节）、`HandGestureClassifier`、`CabinFurnitureGrab` | 直接吃 |

---

### 1.4 与现有设计的关系（改了什么、没改什么）

`docs/design/hummingbird-companion.md`（2026-12-08）已经写过一版"触发 / 对话 / 飞行"方案，
P0 资产与 P1 行为内核已落地（41 条 JVM 测试）。本需求**不是从零开始**，也不是推倒重来：

| 现有设计 | 新需求 | 结论 |
| --- | --- | --- |
| 唤醒词 KWS（sherpa-onnx，`小蜂小蜂`）+ B 键 + 剑指 | 平台 STT 出文本，再由 STT / AI 判"是不是对鸟说的" | **主路径替换**：KWS 降级为"离线备用入口"（无网络时的唤醒手段）。新路径的问题从"唤醒率"变成"这句判得对不对" |
| Seeduplex 实时（ASR + LLM + TTS 同一条 WS，**上行麦克风 PCM**） | PPS STT 出文本 → Ark 对话 → Ark TTS（下行 PCM） | **改成分段文本管线**。代价：多一跳（STT final → LLM）；收益：音频不出设备、平台 STT 免费、ASR 错了可以直接看文本 |
| `SpatialAudioTrackExtension(OBJECT)` + `AudioTrack` 绑实体 | "音频输出放在鸟的脖颈处" | **保留**。项目另有已跑通的 `prepareAudioStream` 拉流，作 Plan B（两者都要绑到颈部实体，§2.2.3） |
| 8 个 Function Calling 工具（`fly_to` / `look_at` / `play_gesture` / `set_bird_mode` …） | "除待机外行为都由 AI 主动控制" | **直接复用**：工具面就是"AI 主动控制"的契约，不需要发明新协议 |
| 状态机 `DORMANT…OFFLINE` | 需求 3 的仲裁 | 状态机保留（它管"对话会话"），仲裁器在它外层管"行为授权"（§2.3） |
| 降级时"舱内浮出文字卡" | 新需求要一颗**常驻**的气泡 | 气泡复用那套贴图通道，但布局与生命周期是新的（§2.2.4） |
| 饥饿 / 商城 / 花 / 栖杆抓放 | 全新 | 见 §2.5–§2.7，不与既有设计冲突 |

> 因此本方案的**第一个动作不是写代码，而是决定"旧方案里哪几段作废"**：
> 主路径从 KWS 换到 STT 之后，`§2.3 误触发治理`（逐词阈值 / 冷却 / 否定窗口）那三行数值全部失效，
> 要换成"判定准确率 / 误判率"的指标；否则下一次读文档的人会以为还要调 `0.55` 这个阈值。

---

## 2. 逐条评估

### 2.1 STT（需求 1）

**签名已核实（javap，`platform-service-speech-1.0.0.aar`）**

```
PicoSpeechClient.getSportClient(Context) : ISpeechClient
ISpeechClient.initAsrEngine(Application)
ISpeechClient.startAsr(autoPunctuate: Boolean, maxDurationSeconds: Int, realtime: Boolean)
ISpeechClient.stopAsr()
ISpeechClient.setAsrResultCallback(SpeechListener)
SpeechListener.onSpeechMessage(SpeechAsrResult)   // getText() / getFinal() / getSessionId()
```

**硬约束（按风险排序）**

| 约束 | 后果 | 应对 |
| --- | --- | --- |
| 只在真机，依赖 Matrix ≥ 600304000 | 模拟器初始化必然失败 → 整条链路无法在模拟器回归 | `CompanionSpeechInput` 接口 + `EmulatorTextInput` 实现（走现有 `debug/command` 的文本注入，不叫 `*ForTest`） |
| 每句 ≤ 60 s | 常听必须"到点重启"，重启间隙那段话会丢 | 55 s 主动重启 + 重启后 200 ms 内不判终点；**重启间隙是否丢字 = 未验证** |
| 无唤醒词 | 平台 ASR 是通用识别，不会告诉"这句话是不是对鸟说的" | 三层判定，见 §2.2 |
| 必须 `RECORD_AUDIO` + `pvr.app.id` | 首次要授权；`pvr.app.id` 漏了会静默失败 | 初始化失败必须打一条明确日志并**降级为脚本驱动**，不能黑屏等 |
| 只在有 `final` 时给全文 | 边说边判要靠 `realtime=true` 的部分结果 | 部分结果只用于"三点打字指示"，**不喂给 LLM**（半句会诱发答非所问） |
| 常听会耗电、且误识别进上下文 | —— | **已拍板**：默认"鸟在场 + 手势触发"才开麦（`LISTENING` 之外的 `AudioRecord` 一律停），常听留成可选 |

**参考**：官方 STT 文档 <https://developer-cn.picoxr.com/document/platform_service/speech-to-text/>；
本地取证：`maven-metadata.xml` 里存在的版本是 `0.1.0-alpha.*` → `1.0.0` → `1.0.1-alpha.15`，
**没有 1.1.1**（那是文档笔误或与另一个仓库混了）。先钉稳定版 `1.0.0`；
若后面确实需要 1.0.1 的修好项，再单独核对 alpha 的差异，不要在生产依赖上跟 alpha。

### 2.2 双路控制（需求 2）

#### 2.2.1 "这句话是不是对鸟说的" —— 三层判定

平台不给唤醒词，豆包也不可能对每一句都跑一次（每次 300–800 ms、按量计费）。建议：

| 层 | 判据 | 延迟 | 谁做 |
| --- | --- | --- | --- |
| L1 命中即走 | 词表：`小蜂`、`小蜂你…`、`过来`、`停`、`别动`、`吃吧`、`回去`… | ~0 ms | 纯函数（JVM 可测） |
| L2 明确无关 | 与飞船 / 天体 / 平板强相关的词（`跃迁`、`锁定`、`开窗`…）且不含 L1 词 | ~0 ms | 纯函数 |
| L3 判不了 → 问 AI | 把 `上一句 + 这一句 + 在场状态` 给对话模型，让它返回 `addressed_to_bird: bool` + 意图 JSON | 1 次 LLM | Ark Chat Completions |

L3 的比例就是**成本指标**：目标 < 20%，超过说明词表没做够。所有 L1/L2 判据放一处常量表，
方便按真机日志回补（真机日志里"哪句判错了"是最值钱的调参素材）。

**两种配置下的行为**（对应需求 3）：

| 配置 | L1 / L2 | L3 | 结果 |
| --- | --- | --- | --- |
| 未配置 AI | 命中即执行 | **不调用**（默认判"不是对鸟说的"） | 纯脚本驱动；没配 AI 时不会莫名其妙开始对话 |
| 已配置 AI | 命中即判为"对鸟说"，直接进对话（省掉路由那一次调用） | 判不了的才交给 AI 路由 | AI 接管；L1 只省一次路由调用，**不改变授权**（命中也不会由脚本执行动作） |

#### 2.2.2 第 1 路：脚本驱动

- **行为调度**：`Idle` → 每 20–40 s 随机挑一个"小动作"（歪头、理羽、短促两声叫、绕一圈）。
  用一个显式种子的伪随机，**同种子同序列**（可复现、可单测）。
- **命令响应**：词表命中 → 直接映射到 `CompanionIntent`（`Hover` / `Perch` / `Come` / `Stop` /
  `Feed`），延迟预算 ≤ 100 ms（不含鸟飞过去的时间）。
- **叫声**：建议**程序化合成**（asset-sourcing 第 1 档，零许可）：2–5 kHz 的 FM 扫频，30–120 ms，
  8–12 条 + 音高 ±15% 随机。每条 10–30 KB，可烘成 wav/ogg。
  播放走文件型 `playAudio` + 轮询 `isCompleted()`（**没有播完回调**，KB §6.3 已记）。

#### 2.2.3 第 2 路：AI 驱动

| 环节 | 选型 | 证据 / 备注 |
| --- | --- | --- |
| 对话 | 火山方舟 Ark Chat Completions（豆包） | ADR-0032；密钥走 `.env` / 环境变量，**不入库** |
| 语音合成 | Ark v3 双向 WebSocket TTS，`seed-tts-2.0`，PCM 24 kHz 单声道 | 流式 chunk，首包决定"开口延迟" |
| 播放 | `Entity.prepareAudioStream` + `ObjectAudioComponent`（本项目已跑通） | 音源实体每帧摆到**颈部骨骼**世界位置；`distanceAttenuationMode` 用 `FIXED`/`INVERSE_SQUARED` 需实测 |
| 备选 | `SpatialAudioTrackExtension(OBJECT).attachToEntityWithAudioTrack` | 6.2.8 签名在、官方示例全；但项目未跑过，作为 Plan B |

**"多模态"必须收窄。** 目前能稳定喂给模型的只有：STT 文本、对话历史、在场状态（饥饿值 / 是否被召唤 /
当前片段 / 玩家与鸟的相对位置 / 最近锁定的天体）。**画面**这条要先做探针：
`Entity.captureSceneOnce()` 存在（6.2.8 签名），但"能不能把捕获结果取成像素给云端"**未验证**；
实时透传画面（玩家的房间）没有任何公开读取入口，且涉及隐私。
所以第一版按"**文本 + 世界状态**"做，把 image 输入留成接口上的空位。

#### 2.2.4 气泡 HUD（需求 2 输出 1）

| 事 | 方案 | 依据 |
| --- | --- | --- |
| 承载 | 一张 `UnlitMaterial` 面片（`BlendingMode.TRANSPARENT`）+ 一个尾巴楔形网格 | `TRANSPARENT` / `FADE` 在 6.2.8 枚举里（签名已核实）；alpha 是否可靠需探针，失败则退回"深底白字 + 加法混合"（NamePlate 的做法） |
| 朝向 | 每帧 `n = normalize(eyePos − 气泡中心)`，**不用 `lookAt`** | 视线与气泡平面接近平行时 `lookAt` 会翻；nameplate 已踩过 |
| 尖角指向鸟头 | 平面**过鸟头点**、法线朝眼 ⇒ 鸟头在该平面上的投影就是自身 ⇒ 尾巴尖端对准"头在该平面内的位置"，数学上恒成立，不需要每帧解三角形 | 见 §5.1 公式 |
| 尺寸 | 512×256 px，正文 26 px，每行 ~14 个汉字，最多 4 行（≈ 56 字），超出**下一颗气泡** | `create` 116 ms @512×288（KB C70），再大就不值 |
| 文本更新 | **按句换贴图**（已拍板）：遇到 `。！？` 或逗号且 ≥ 12 字就换一张，同时显示三点打字指示 | 没有就地更新入口；逐 token 换图必掉帧 |
| 自动关闭 | `文本完成时刻 + 10 s`；新回复到达则取消旧计时并**替换**同一颗气泡 | 需求原文"文本输出完成后超过 10 秒自动关闭" |
| 隐藏条件 | 鸟不可见 / 玩家转身背对超过 3 s / 玩家说"闭嘴" | 否则会有一块字飘在脑后 |

**未决**：气泡会不会挡中央球（0.95 m）与星图面板？需在模拟器里按 §5.1 的偏移量摆一次看。

### 2.3 仲裁（需求 3）

```
                 ┌──────────────────────┐
  脚本词表/定时 ─┤                      │
                 │  CompanionArbiter    ├─→ CompanionIntent ─→ CompanionPilot ─→ CompanionFrame
  AI 意图流    ──┤  （唯一写者，纯函数） │
                 └──────────────────────┘
```

- **优先级**：`AI(高)` > `脚本(低)`，符合需求 3。AI 每条意图带**租约 8 s**（每来一条新意图续租）；
  租约过期 → 自动回落脚本。断网 / 无密钥 / 首包超时（1.5 s）都按"过期"处理。
- **唯一写者**：`CompanionPilot` 现在就是唯一写者，仲裁器只产出 `CompanionIntent`，**不直接改实体**。
- **声道互斥**：同一时刻只有一路在说话；AI 可以打断脚本叫声，脚本**不能**打断 AI 一句未完的话。
- **硬否决（2026-12-10 已拍板：不要例外）**：AI 已配置时，`停 / 收起来 / 喂它` 也走 AI ——
  由模型的 Function Calling 返回 `set_bird_mode(off)` / `end_conversation` / `feed`，脚本不再直通。
  残余风险：这条路的"停"延迟 = 一次 LLM 往返（目标 ≤ 1 s，实测 `未验证`），
  而 TTS 正在播时还需要**本地立刻掐音频**（服务端取消 + 写静音），否则会出现
  "它嘴上答应了，声音还在继续"。**掐音频不受仲裁管辖**，这条必须实现。
  **补充**：手柄 B 键 / 摆手 / 捏合取消是**物理操作**，不属于"脚本驱动"，仍然立即生效
  （否则玩家在 AI 卡住时没有任何退出手段）。

### 2.4 碰撞与手势（需求 4）

**6.2.8 签名已核实**（`javap`，`core-6.2.8.aar`）：

| API | 用途 |
| --- | --- |
| `Scene.rayCast(origin, direction, length, hitMode, group, referenceEntity)` | 视线 / 落点 / 单条射线 |
| `Scene.convexCast(shape, origin, orientation, direction, length, hitMode, group, referenceEntity)` | **体积**扫掠（鸟的胶囊沿速度扫） |
| `ShapeResource.createCapsule / createBox / createSphere / createStaticMesh / createConvexMesh` | 鸟用胶囊；舱内物体用盒；房间用静态网格或凸包 |
| `MeshResource.createWithMeshModel(MeshModel(positions, indices), bbox, name)` | 把**任意三角形**变成网格（房间网格、简化后的家具） |
| `Entity.createCollisionShapes(boolean)` | 给已加载的模型实体直接生成碰撞体 |
| `Entity.scene` | 拿到 `Scene` 去查询（不必依赖特定容器） |
| `CollisionComponent(shapes, material, responseMode, filter, detailLevel)` | 需要"真被挡住 / 推着走"时才挂 |

**建议分两级，不要一上来就上物理**：

| 级 | 做法 | 用在 |
| --- | --- | --- |
| A 查询式避障 | 每帧从鸟的位置沿速度做一次 `convexCast`（胶囊 r≈0.02 m、长≈0.13 m），命中就沿法线偏转 + 降速 | **鸟**（运动学飞行，不需要被推） |
| B 静态碰撞体 | 房间里挂 `CollisionComponent`（`STATIC`） | 停歇杆 / 花 / 需要被玩家"放上去"的物件 |

**房间 mesh 的代价点**：`MeshResource.createWithMeshModel` 需要自己给 `positions + indices`。
项目已经有三角形数据（`RoomMeshOccluder` 在读 `MeshTrackingManager` 的顶点与索引），
但**整张房间网格直接建碰撞体太大**（房间扫描动辄几万面）。建议：
① 只取**支撑面 / 墙面 slab**（`RoomSupportSlabs` 已经在算）；② 或对墙面做 2D 多边形简化后拉成盒。
判据：静态碰撞体的三角形总数 ≤ 2,000，构建一次 ≤ 50 ms（超了就说明该简化）。

**性能预算**：`convexCast` 每帧 1 次（鸟）+ 玩家交互时 1 次（落点）；不要每帧遍扫全部家具。
按 72 Hz 算 ≤ 144 次/s。**没有实测过 convexCast 单次成本**，阶段 3 第一步就是量它（见 §6 风险 R3）。

**手势**：已有 26 关节 + 分类器 + 3 s 自锁抓握，需求 4 的"手势数据输入"实际上是**定义手势词表**：

| 手势 | 语义 | 现状 |
| --- | --- | --- |
| 食指指向鸟 1 s | 选中 / 唤醒对话 | 需要"射线打到鸟的胶囊"才选中（用 A 级查询） |
| 捏合 + 拖 | 抓栖杆 / 抓花 | `CabinFurnitureGrab` 已有 |
| 掌心向上托 2 s | "过来"（落到手上） | 需要新增手势，鸟的目标点 = 掌心 + 上向偏移 |
| 摆手（左右各一次） | "停 / 别动" | 需要新增 |

### 2.5 停歇杆（需求 5）

**现状问题**：`PERCH` 目标点 = 待机位，没有锚点；`CompanionPilot` 也没有"外部世界目标"入口。

**方案**

1. 栖杆做成**独立可抓放家具实体**（`V3_LabPerch` 单出一件 GLB，底面对齐 `y=0`、原点在杆中央）。
2. 抓放直接复用 `CabinFurnitureGrab` 的 3 s 自锁 + `PlacementSolver` 贴面。
3. 栖位姿态**不要手工对**：本体 `prop_perch` 骨骼在 `03_Perched_Idle_Loop` 里的姿态，就是
   "鸟抓住杆"那一刻的真实相对位姿。构建期把它采样出来，写成一个 `PerchSocket`
   （`position + rotation`，鸟 → 杆），运行期 `birdRoot = perchWorld * inverse(socket)`。
   这样换栖杆角度、换缩放都不需要重调。
4. `CompanionPilot` 增加入口：`advance(dt, eye, forward, intent)`，`intent` 里可带
   `perchAnchor: Transform?`。**保持纯函数**，JVM 测试照跑。

**风险**：栖杆被玩家放到"鸟飞不进去"的位置（柜子后面、桌子底下）。判据不是拒绝放置，而是
"到不了就回到悬停并播一声短叫"——按 `first-principles` 原则 3，宁可降级也不要卡死。

### 2.6 饥饿 / 商城 / 喂食（需求 6）

| 子项 | 方案 | 备注 |
| --- | --- | --- |
| 饥饿值 | 0–100，饱食 100，`−1 / 90 s`（≈ 2.5 h 见底），吃一朵 `+35` | 纯函数 `CompanionHunger`，JVM 可测；数值待手感调 |
| 商城 | `TabletAppId.STORE` + 一个 Compose 页 | 与现有 6 个 App 同构 |
| 领取 | `库存 +1` → 立刻在**玩家面前 1.2 m 的支撑面上**生成实体；不领取则在背包 | 复用 `PlacementSolver`；找不到平面时退回"悬浮在眼前 0.8 m 并提示" |
| 背包 | 纯数据 `FlowerInventory`，节流落 `SharedPreferences` | 跟 `PortholeEditorHost` 同一套写法 |
| 落地 | 花实体挂 `CollisionComponent` 静态体；放桌面 / 地面靠 `HorizontalSurface` | 需求"放置在平面 mesh 上" |
| 到花 | 饥饿 < 40 且花存在 → 鸟自行飞去（AI 未配置时由脚本调度） | 需要 §2.4 的避障，否则会穿桌 |
| 吸食 | 播 `06_Flower_Feeding`，结束时 `+35`、花瓣与花蕊隐藏 | 见下 |

**吸食对位的两个方案（2026-12-10 已拍板：O1）**

| 方案 | 做法 | 优点 | 代价 |
| --- | --- | --- | --- |
| **O1 世界花不动，鸟对准**（**已拍板**） | 采样 `06_Flower_Feeding` 里"喙尖 / 花心"相对鸟根的位置，反解鸟根变换，使喙恰好落到世界花的中心；播放时**隐藏**动画自带的那朵（`prop_flower` 骨缩放本来就是通道，直接压 0） | 花留在桌上、玩家看得见"它在吸这一朵" | 需要一次构建期采样 + 一次反解；鸟的姿态被夹死，不能同时"看玩家" |
| O2 花吸附到鸟（**不采用**，留作降级） | 把世界花隐藏，改显示绑在 `prop_flower` 骨上的副本 | 零对位误差、实现最小 | 视觉上花会"跳"到鸟嘴里，且花离开桌面（读起来像被叼走了） |

O1 的判据：吸食全过程里**花心与喙尖的距离 ≤ 5 mm**（每帧可断言），否则退回 O2。

**消耗表现**：`V3_MarsFlower.isVisible = false`（花瓣没了）+ `V3_FlowerCore.isVisible = false`
（花蕊没了），只留 `V3_FlowerStem` + `V3_LabPod` 当"空杆"。因为它们是**普通网格节点**
（`skins = 0`），节点可见性直接生效（KB §7.5.1）。若想更到位，可再给花蕊播一个"收缩 + 熄灭"
的 0.3 s 缩放动画，避免硬消失。

### 2.7 花朵资产加工（需求 7）

**不需要切几何**（见 §1.2）。流水线建议（与 `build_hummingbird_robot.py` 同一风格、同带断言）：

1. 拆文件：`props_flower_v1.glb`（花）与 `props_perch_v1.glb`（栖杆）分开出，各自原点归位。
2. 减面：花 33,288 → **6,000 面**（花瓣 3,500 / 花蕊 1,600 / 茎 + 舱 900）。
   栖杆 2,748 已经够低，不动。
3. 节点重命名：`V3_MarsFlower` → `FlowerPetals`、`V3_FlowerCore` → `FlowerCore`、
   `V3_FlowerStem` → `FlowerStem`、`V3_LabPod` → `FlowerPod`。
4. 材质并集：`V3_OpticalQuartzGlass` 同时被花瓣与花液舱使用（6,528 + 88 面），减面时
   不能只按"一个节点一套材质"处理，要按**材质并集**判重。
5. 断言：4 个节点各在、面数上限、包围盒、底面 `y=0`、总材质数不增加。

**许可**：与鸟同源（Sketchfab CC BY 4.0，同一件 *Robotic Hummingbird V4* 的道具）。
署名文案已经写在 `app/src/main/assets/companion/SOURCE.md` §8.1，拆件后**要在两件新 GLB 旁边各写一份
`SOURCE.md`**（asset-sourcing 要求"与资产同目录留痕"）。

---

## 3. 架构落点

新增模块（全部挂在 `companion/` 下，表现层只依赖 `CompanionIntent`）：

| 文件 | 层 | 职责 | 可测 |
| --- | --- | --- | --- |
| `companion/CompanionIntent.kt` | 领域 | 意图 sealed 类型（`SetMode` / `GoTo` / `Perch` / `Say` / `Emote` / `FeedIn`）+ 来源枚举 | JVM |
| `companion/CompanionArbiter.kt` | 领域 | 优先级 + 租约 + 硬否决；唯一出口 | JVM |
| `companion/CompanionCommandLexicon.kt` | 领域 | L1/L2 词表与命中判定 | JVM |
| `companion/CompanionIdleScript.kt` | 领域 | 定时 / 随机小动作（显式种子） | JVM |
| `companion/CompanionHunger.kt` | 领域 | 衰减 / 进食 / 阈值 | JVM |
| `companion/CompanionBubbleLayout.kt` | 领域 | 文本 → 气泡尺寸 / 换行 / 平面偏移 / 尾巴尖端 | JVM |
| `companion/CompanionSpeechInput.kt` | 领域接口 | 语音输入契约（部分结果 / 最终结果 / 失败码） | 接口 |
| `companion/adapter/PlatformSpeechInput.kt` | 适配 | PPS 实现（**唯一** import `com.pico.pps.*` 的文件） | 真机 |
| `companion/adapter/DebugSpeechInput.kt` | 适配 | 文本注入实现（走 `debug/command`，不叫 `*ForTest`） | 模拟器 |
| `companion/dialog/CompanionDialogGateway.kt` | 领域接口 | 一轮对话（文本进 / 文本流 + TTS 流出） | 接口 |
| `companion/adapter/ArkDialogGateway.kt` | 适配 | Ark SSE + TTS WebSocket，超时 / 断流 / 降级 | 真机 / 联调 |
| `companion/adapter/CompanionBubbleEntity.kt` | 适配 | 光栅化 + 面片 + 尾巴 + billboard + 自动关闭 | 模拟器 |
| `companion/adapter/CompanionVoiceEmitter.kt` | 适配 | 颈部实体 + 拉流 / 文件播放 + 互斥 | 模拟器 |
| `companion/adapter/CompanionAvoidance.kt` | 适配 | `convexCast` 查询 + 偏转（策略在领域侧纯函数） | 模拟器 |
| `food/FlowerInventory.kt`、`food/FlowerSpawner.kt` | 领域 / 适配 | 库存、领取、落位 | JVM + 模拟器 |
| `tablet/store/StoreAppScreen.kt` | 表现 | 商城页 + `TabletAppId.STORE` | 模拟器 |

**硬约束**：`com.pico.spatial.*` 与 `com.pico.pps.*` 只允许出现在 `adapter/`（`modular-decoupling.mdc`）。
删掉 `food/` 与 `dialog/` 之后，除组合根外其它模块应当仍可编译 —— 这是本方案的验收线之一。

---

## 4. 阶段划分（每阶段都能独立验收）

| 阶段 | 内容 | 验收判据 | 档位 |
| --- | --- | --- | --- |
| **P0 接线** | 切机械版 `ASSET_PATH` + 「关于」页署名；召唤 / 收起；组合根注册 | 模拟器里召唤出鸟，6 段动作按速度切换；截图可见 | 模拟器 |
| **P1 脚本层** | 词表 + 空闲调度 + 叫声；文本注入通道 | JVM：同种子同序列、词表命中表；模拟器：喊"过来"（注入）鸟飞过来 | 模拟器 |
| **P2 栖杆** | 栖杆独立件 + 抓放 + `PerchSocket` + `PERCH` 锚点 | 放到桌上 → 鸟落杆；喙尖到杆中心距离稳定；再抓起换位置鸟跟过去 | 模拟器 |
| **P3 避障** | `convexCast` + 房间 slab / 家具几何；先量单次成本 | 鸟撞墙前 5 cm 转向；`convexCast` 单次 ≤ 0.3 ms（72 Hz 下 ≤ 2% 帧） | 模拟器 |
| **P4 花与饥饿** | 花减面拆分 + 商城 + 背包 + 落位 + 饥饿值 | 买 → 领 → 出现在面前 → 放桌上；退出重进饥饿值与背包不变 | 模拟器 |
| **P5 喂食** | 对位（O1）+ 消耗（花瓣 / 花蕊隐藏） | 花心↔喙尖 ≤ 5 mm；吃完只剩杆；饥饿 +35 | 模拟器 |
| **P6 真机 STT** | PPS 接线 + 60 s 重启 + 权限 + 失败降级 | 真机连续说 5 句，正确率与延迟记表；断麦后自动回脚本 | **真机** |
| **P7 AI 通道** | Ark 对话 + TTS 拉流 + 气泡 + 仲裁 | 首包 ≤ 1.5 s；气泡 10 s 自动关；拔网线 → 回脚本且不卡 | 真机 / 模拟器 |

**顺序理由**：P0 是前提；P1–P5 全部可在模拟器闭环，且**不依赖任何密钥**；P6/P7 才是真机与外部服务。
把 P6/P7 放最后，是因为"鸟不会飞"时接 STT 只能测"识别对不对"，测不出"它听懂了没有"。

---

## 5. 关键几何与公式

### 5.1 气泡（面朝玩家 + 尖角指头）

设鸟头世界点 `H`、玩家眼点 `E`：

```
n  = normalize(E − H)                  // 气泡平面法线，永远朝眼
c  = H + n · d                          // 气泡中心，d = 0.20 m（初值，待手感调）
u  = normalize(cross(worldUp, n))       // 平面内右向（退化时用右眼向量兜底）
v  = cross(n, u)                        // 平面内上向
尾巴尖 = H                              // 头就在这个平面上 ⇒ 尖角恒对准，无需每帧解三角形
quad 四角 = c ± u·(w/2) ± v·(h/2)      // 尾巴占下方 h_tail 的楔形
```

- `d` 太小会贴脸（< 0.15 m 出现强烈会聚），太大就飘到中央球上（0.55 m 处中央球在 0.95 m）。
  初值 0.20 m，模拟器按 §5.2 的连拍看一次再定。
- 鸟头与眼距离 < 0.30 m（玩家把鸟叫到脸前）时，`d` 按 `clamp` 收缩并淡出，避免糊在角膜上。

### 5.2 栖位反解

```
perchSocket = sampleBone("prop_perch") @ 03_Perched_Idle_Loop 的稳定帧   // 鸟局部 → 杆局部
birdRoot    = perchWorld · inverse(perchSocket)
```

`sampleBone` 在构建期做（Python + glTF 通道采样），结果烘成 7 个浮点常量写进 `CompanionSpec`，
**运行期不读骨骼**（KB §7.5：写骨不出画，读骨也没有必要增加一个每帧依赖）。

---

## 6. 风险登记

| # | 风险 | 概率 | 影响 | 应对 |
| --- | --- | --- | --- | --- |
| R1 | 气泡 alpha 混合在平台上不可靠 | 中 | 气泡变半透明方块 / 全黑 | 先做 1 帧探针；失败退"深底白字 + 加法混合"（NamePlate 已验） |
| R2 | TTS 24 kHz 单声道与 `AudioChannelLayout` 不匹配 | 中 | 没声音 / 变调 | 拉流配置实测；退到 48 kHz 上采样后再喂 |
| R3 | `convexCast` 单次成本未知 | 高 | 每帧查询吃满预算 | P3 第一件事就是量；超预算就降到 15 Hz 查询 + 预测 |
| R4 | 房间 mesh 三角形太多，建碰撞体慢 | 中 | 进舱卡 1 s | 只用 slab 简化体；上限 2,000 面 |
| R5 | STT 重启间隙丢字 | 中 | 常听模式下漏指令 | 55 s 重启 + 重启窗口内不判终点；真机日志统计丢字率 |
| R6 | Ark TTS 首包慢 / 断流 | 中 | 鸟"卡住不说话" | 1.5 s 超时 → 取消 → 播一声短叫 + 气泡写短句；不阻塞飞行 |
| R7 | 喂食时鸟穿模到桌面 | 中 | 观感崩 | O1 对位 + 喙尖距离断言；失败退 O2 |
| R8 | 道具与本体骨骼缩放通道冲突（花被动画自动显隐） | 低 | 吃了花还在嘴里 | 播 `06_Flower_Feeding` 时把世界花隐藏、动画花保持可见；其余片段把 `prop_flower` 压 0 |

---

## 7. 本轮明确未做的事

- 没有改任何 Kotlin / 资产 / Manifest / Gradle；没有跑构建。
- `convexCast` / `SpatialAudioTrackExtension` / `TextureResource` alpha 三处只有**签名**，**行为未验证**。
- 商城价格、饥饿参数、叫声数量都是**初值**，不是拍板值。
- "多模态"的图像输入没做探针（`captureSceneOnce` 能否取像素 = 未验证）。

---

## 8. 已拍板（2026-12-10 负责人）

| # | 问题 | 决定 | 落点 |
| --- | --- | --- | --- |
| 1 | 气泡文本怎么"长出来" | **按句换贴图 + 三点打字指示** | §2.2.4；判据：单次 `create` ≤ 300 ms、换图时不掉帧 |
| 2 | 吸食对位 | **O1：世界花不动、鸟对准** | §2.6；判据：喙尖↔花心 ≤ 5 mm；超差退 O2 |
| 3 | "AI 覆盖脚本"要不要留硬否决例外 | **不留例外，全部走 AI** | §2.3；**但本地掐音频与物理输入（B 键 / 摆手 / 捏合）必须立即生效**，否则 AI 卡住时玩家没有退出手段 |
| 4 | 麦克风策略 | **默认"鸟在场 + 手势触发"** | §2.1；常听留成可选（55 s 重启），不进首版 |

**仍未定（不阻塞 P0–P5）**

| # | 问题 | 影响 |
| --- | --- | --- |
| 1 | 花减面目标：6,000 面（建议）还是 8,000 面 | §2.7 的减面参数；只影响观感与包体 |
| 2 | 商城价格 / 饥饿衰减速率 / 吃到 +N | §2.6 的手感初值，可在模拟器里调 |
| 3 | 气泡平面距离 `d`（初值 0.20 m） | 需要一次模拟器连拍确认不挡中央球 |

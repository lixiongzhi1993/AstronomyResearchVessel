# ADR-0033：蜂鸟代理体的资产、动画策略、唤醒词与语音传输

- 状态：2026-12-08 原始调研保留。2026-12-14 已落地的语音与知识库决策见 §6，覆盖原方案 D3、D4 的当前实现路径。
- 决策者：Agent（按 [`research-before-decide.mdc`](../../.cursor/rules/research-before-decide.mdc)），
  由负责人 2026-12-08 的需求触发
- 触发：负责人要求「先找一个有飞行动作、转头 / 眨眼的蜂鸟模型，再调研豆包 API，
  给一套完整接入方案，语音触发词 `小蜂小蜂`；先看专业资料与开源项目，能直接复用开源
  AI 虚拟机器人就复用，把机器人模型换成蜂鸟」
- 上游：[`ADR-0032`](ADR-0032-doubao-perception-and-voice-agent.md)（系统豆包不可调用、
  自建语音代理、`SpatialAudioTrackExtension(OBJECT)` 绑实体、FC 只发意图）
- 下游：[`docs/design/hummingbird-companion.md`](../design/hummingbird-companion.md)（交互方案）
- 关联：[`ADR-0014`](ADR-0014-3d-asset-format-and-skeleton.md)（骨骼预算与例外）·
  [`asset-sourcing.mdc`](../../.cursor/rules/asset-sourcing.mdc)（许可优先级）·
  [`algorithm-provenance.mdc`](../../.cursor/rules/algorithm-provenance.mdc)（不逆向第三方）

> 本 ADR **不重复** ADR-0032 已经定过的事（系统豆包零接口、注视感知口径、工具面只发意图）。
> 它只回答本轮新出现的四个问题：**用哪个模型、动画怎么来、唤醒词怎么实现、语音走哪条线**。

---

## 1. 背景与约束

| 约束 | 来源 | 对本轮的影响 |
| --- | --- | --- |
| 骨骼动画只走 glTF，且只有 `playAnimation` 一条通道能改姿态 | ADR-0014 §2.1、KB `06-api-surface.md` §7.5（`模拟器已验证`） | **运行时写关节变换不出画** ⇒ 转头 / 眨眼只能是"预烘焙片段"或"整机节点变换"，不能逐帧摆骨 |
| 普通节点（`skins = 0`）写 `setQuaternion` **会出画** | KB §7.5.1（`模拟器已验证`） | 整机 yaw/pitch（挂在容器上的 `TransformComponent`）可靠 |
| 单模型骨骼 ≤72、蒙皮网格整场 ≤15、材质 1、贴图 ≤1024 | ADR-0014 §2.4 | 选型要卡这三条 |
| 模拟器是 **x86_64**，真机是 **arm64-v8a** | `app/build.gradle.kts` 两种 ABI 都装 | 任何只出 arm64 的第三方库**模拟器上跑不了** |
| 领域层不得 import `com.pico.spatial.*` | ADR-0008 / [`modular-decoupling.mdc`](../../.cursor/rules/modular-decoupling.mdc) | 唤醒词、语音、工具路由都要能被 JVM 单测 |
| 资产许可：优先复用 → 程序化 → 公开可商用 → Tripo | [`asset-sourcing.mdc`](../../.cursor/rules/asset-sourcing.mdc) | Tripo **不绑骨**（`riggable=false`），解决不了动画 |

---

## 2. 决策

### 2.1 D1 资产：vinish「Ruby Throated Hummingbird」（CC BY 4.0）+ 本地减面

**候选与淘汰理由**（2026-12-08 逐个核过许可与结构）：

| 候选 | 许可 | 三角面 | 骨骼 | 片段 | 判定 |
| --- | --- | --- | --- | --- | --- |
| **vinish.dev Ruby Throated Hummingbird** | **CC BY 4.0** | 46,871 | 52（`Head` / `Neck1-2` / `Jaw` / `Wing_*` / 尾羽） | `Idle` `Walk` `Peck` `Call` `Fly` `Glide` | **采用**：唯一同时有「飞、张嘴、低头、滑翔」四类表现，且骨名有语义 |
| Gamideo「Cozy Animals」Hummingbird | CC0 | 1,640 | 24（`Bone_001…` 无语义） | 只有 `fly 0.97 s` | 兜底：预算最省，但**没有嘴 / 头 / 尾的语义骨**，做不出「说话」「指认」 |
| Sketchfab `LasquetiSpice` / `alexi.smnd` | 页面未标 CC | 7.4k / 2k | 未核 | 悬停循环 | 许可不可商用判定 ⇒ 不用 |
| Poly Pizza / Poly by Google | CC BY | — | 无 | 无 | 静态，不解决需求 |
| Tripo 生成 | 自有额度 | 可控 | **不支持绑定** | 无 | 只能得静态模型 |

**减面是必须的**（46,871 面对一件 13 cm 的伴随体是浪费）：本机实测
`gltf-transform simplify --ratio 0.055 --error 0.003` 得 **8,513 面**，
`skins` / 52 关节 / 6 段动画 / `JOINTS_0`+`WEIGHTS_0` **全部保留**，文件 2.32 MB → 0.93 MB。

| 项 | 决定 | 与预算的关系 |
| --- | --- | --- |
| 面数 | 8,513 | 略超「部件 ≤8,000」，按**角色**登记（ADR-0014 §2.3「有机形变」例外同口径）；再降需 `--error` 放宽 |
| 骨骼 | 52 | ≤72 ✓ |
| 材质 | **7**（7 个图元 / 7 张 JPEG） | **偏离「单材质」**：`palette` 只合并不带贴图的常数材质，实测没合掉。代价 = 7 个 draw call，可接受；要合规得自己做 UV 图集烘焙，不在本轮 |
| 贴图 | 7 张降到 1024² | 符合上限 |
| 尺度 / 轴心 | 0.1318 × 0.0522 × 0.0730 m、底面 `y=0`、Y 上、面朝 +Z | 直接可用，不改缩放 |

> **署名义务**：CC BY 4.0 要求可读的署名。落地时在应用内「关于」页与
> `assets/companion/SOURCE.md` 同时写
> `"Ruby Throated Hummingbird" by vinish.dev, CC BY 4.0 (decimated)`。
> 不署名的 CC BY 资产**不许进包**。

### 2.1b 品质复核：这件资产"不够精致"的三个真正原因（2026-12-08 负责人反馈）

负责人看过查看器后判断「羽毛颜色光泽太差」。逐项量过，原因**不是**渲染设置，是资产本身：

| 原因 | 实测 | 影响 |
| --- | --- | --- |
| **贴图本身很小** | `Plumage` **512²**、`Feather` **256²**、`Leg` 256²（GLTFLoader 读回） | 13 cm 的鸟在 0.55 m 处占视野约 13°，512² 摊到整只鸟 ⇒ 羽毛纹理糊，越靠近越明显 |
| **没有金属度/粗糙度贴图** | 7 个材质 `metallicRoughnessTexture` **全为空**，`metallic=0`，`Plumage roughness 0.75`、`Feather 0.62` | 整只鸟只有漫反射，**没有随角度变化的高光**；真蜂鸟的红喉是结构色，平涂红完全给不出来 |
| **减面砍掉 82%** | 46,871 → 8,513；`Feather` 21,808 → 大部分被削。**同机位 A/B 实测**：细节方差 915 vs 原件 2,921、高光像素 1.42% vs 2.97%、暗部 15.7% vs 4.1% | 羽毛轮廓与分离感丢失，远看像一坨实体 |

**在查看器里试过"补光泽"**（把材质换成 `MeshPhysicalMaterial` 并加 `sheen` + `iridescence` + 提饱和）：
两种强度都**过曝发白**（第一版 50.2% 像素亮度 > 200、饱和度 0.269 → **0.050**；收敛后仍 47.1% / 0.047）。
说明**光靠加 sheen 不解决问题** —— 没有粗糙度贴图与足够贴图分辨率，加物理层只会把颜色洗掉。
这不是查看器的问题，是"在 512² 平涂贴图上叠光学效果"这条路本身不成立。

**更高保真的替代候选（已核实许可，未采用）**：

| 项 | 内容 |
| --- | --- |
| 作品 | **Hummingbird – Rigged, 6 Animations (Open Bill)** by Animal Animator |
| 许可 | **CC Attribution 4.0**（Sketchfab API：`license.label=CC Attribution`、`isDownloadable=true`） |
| 规格 | **52,622 三角面** / 26,673 顶点 / **6 段** / 58 骨 / **2K PBR** / 10.9 MB |
| 来源 | 真实**摄影测量扫描**（195 万面）→ 重拓扑 17,328 四边形 → 手工绑骨 |
| 六段动画 | Hover Idle（**2 s 无缝循环**、每振翅 10 帧、124° 扫掠）/ 前飞 / 栖停 / 起跳 / 降落 / 采蜜，**首尾相接** |
| 额外好处 | 「Open Bill」= 喙天然张开，说话不必依赖 `Call`；有 7 根舌头骨与 16 根脚趾骨 |
| 代价 | ① 52,622 面需减到 12–15k；② **61 个 mesh shell** ⇒ 必做并材质 / UV 图集，否则 61 个 draw call；③ Sketchfab 下载需登录，本机无凭据 |
| 决策 | **未采用**，等负责人拍板（见 §2.1c） |

### 2.1c 已拍板：换资产（方案 A）+ 面数预算放行到 ~20k

**2026-12-08 负责人决定**：采用方案 A；面数按**角色例外**登记，允许到约 20,000 面。

| 项 | 决定 | 备注 |
| --- | --- | --- |
| 资产 | 换成 Animal Animator 摄影测量件（CC BY 4.0） | 需负责人从 Sketchfab 下载（本机无登录凭据） |
| 面数 | ~20,000（超「单件 ≤8,000」，按 ADR-0014 §2.3 角色例外登记） | 上限仍受真机帧率约束，实测不达标就回落到 12k |
| 材质 | 目标**合并到 1–2 个材质**（原件 61 个 shell ⇒ 61 draw call 不可接受） | 并材质要处理 UV 冲突，见加工计划 |
| 贴图 | 允许 2048² 单张（替换掉现在 7 张 512²/256²） | 数量减少、单张变大，总显存反而可控 |
| 片段映射 | 新的 6 段（Hover/前飞/栖停/起跳/降落/采蜜）要重写 §8 的映射表 | **Open Bill** 喙常开 ⇒ 「说话」不再依赖 `Call` |
| 旧资产 | `vinish_*` 三个文件**保留**作为备份与复现基准，不删 | 换资产后若真机跑不动，回落路径明确 |

加工步骤与验收见 [`docs/plans/2026-12-08-hummingbird-asset-swap.md`](../plans/2026-12-08-hummingbird-asset-swap.md)。

**2026-12-09 补充：不采用 Tripo 生成新鸟**。试产一只火喉蜂鸟（H3.1，19,652 面，30 credits）的结论是
「能看不能动」：翅膀整片无飞羽分件、上下喙融合、ORM 的 roughness 近似常数 0.83；而且 Tripo 的
avian 骨架**没有任何 retarget 预设**。完整读数与"为什么借用原件动作也得不到会动的羽毛"见计划 §5。
计划已执行：交付件 `app/src/main/assets/companion/hummingbird_aa_v3.glb`（v2 / v1 留作回退基准），
面数 19,993 / 58 骨 / 4 材质 / 3 张 1024²–512² 贴图，来源与改动记录见该目录的 `SOURCE.md`。

**2026-12-09 补充：喉部改「火喉」观感**（0 额度，只重画贴图，不动几何与动作）。喉部掩码内
`R−G` 62.45 → 106.53、彩度 64.27 → 122.96、亮度 31.03 → 74.69、粗糙度 0.510 → 0.238；
几何 / 骨骼 / 蒙皮 / 片段 / 法线贴图逐字节不变。为什么不做真虹彩、没做什么见
[`docs/changes/2026-12-09-hummingbird-fiery-gorget-repaint.md`](../changes/2026-12-09-hummingbird-fiery-gorget-repaint.md)。

**2026-12-09 补充：材质提亮 + 对比度 +10%（v3）**。粗糙度均值 0.407 → 0.294、金属度 0 → 0.12、
基色亮度标准差 +9.7%、`R−G` +9.2%；几何 / 骨骼 / 片段 / 法线贴图不变。**注意**：金属度必须写进
metallicRoughness 贴图的 B 通道（v2 的贴图是灰度图，只改 `metallicFactor` 会得到相反效果）。
见 [`docs/changes/2026-12-09-hummingbird-plumage-gloss.md`](../changes/2026-12-09-hummingbird-plumage-gloss.md)。



| 方案 | 做法 | 代价 | 风险 |
| --- | --- | --- | --- |
| **A 换资产**（推荐） | 人工从 Sketchfab 下 GLB → 减面到 ~12k → 并材质 → 复用现有 52 骨/6 片段之外的 6 段新片段 | 一轮资产加工 + 重新标定片段名与状态机映射 | 61 shell 并材质可能破坏 UV；减面后仍需实测画面 |
| **B 重做材质** | 保留现有骨架与片段，自建 1024–2048 的 baseColor（重绘/超分）+ 程序化 MR 贴图 + gorget 渐变 | 美术工作量大；**上限被 512² 贴图与原拓扑卡死** | 重绘后与 `Call` 等片段的口型/贴图对应关系要重核 |
| **C 只调参数** | 降 roughness + 加强环境反射 | 最便宜 | **已实测无效**（§2.1b 的过曝实验），不建议 |


### 2.2 D2 动画策略：三件事分开，别指望一件资产全给

需求里的「飞 / 转头 / 眨眼」在平台上**不是同一类问题**，混着谈一定会做出假的实现：

| 表现 | 手段 | 为什么不能换一种 | 档位 |
| --- | --- | --- | --- |
| **飞 / 悬停** | 播 `Fly`（0.1 s 循环，10 Hz 振翅）；长距离移动且速度 > 2 m/s 切 `Glide` | 蒙皮片段只能整段播 | 资产自带 |
| **栖停说话（张嘴）** | 播 `Call`（1.6 s，含 `Jaw` + 翅膀收拢） | `Call` **没有位移通道**，且姿态是"翅膀收拢" ⇒ 只能在栖停态用 | 资产自带 |
| **悬停时"看着你 / 瞄一眼目标"** | **整机 yaw/pitch**（容器 `TransformComponent`） | 关节写不生效（KB §7.5） | `模拟器已验证`（同类做法见 §7.5.1） |
| **悬停时只转头、身体不转** | **烘焙片段变体**：`FlyLookL/R/Down` = `Fly` 全 51 条通道 + `Head`/`Neck2` 四元数乘一个固定增量 | 无此片段就只能整机转 | **未实现**（脚本可行，见下） |
| **眨眼** | **先不做** | 有眼睑网格但**没有眼睑骨 / morph target**（2026-12-08 复核订正） | 见 D2c |

**D2a 为什么"悬停说话"不能播 `Call`**：`Call` 的通道只有 rotation，未被动画的关节停在
绑定姿势 ⇒ 播它等于"翅膀定住 + 张嘴"。实测通道数 51、`paths = ['rotation']`，
这就是证据。所以产品上必须分成两态：**快速应答 = 悬停（`Fly`，不张嘴）**、
**讲解 = 栖停到目标物旁（`Call`，张嘴）**。这条不是妥协，是让两个姿态各自成立。

**D2b 转头变体的烘焙口径**（脚本 `tools/asset/bake_hummingbird_look.py`，**未实现**）：

1. 读 `Fly` 的 51 条通道，原样复制到一个新动画；
2. 对 `Head`（必要时 `Neck2`）的 rotation sampler，**每个关键帧**左乘一个固定偏航/俯仰增量
   （`q' = q_delta ⊗ q`，本地空间），**不减少关键帧**；
3. 输出 `FlyLookL(+25°)` / `FlyLookR(-25°)` / `FlyLookDown(-15°)`；
4. 运行时在三个变体之间 `playAnimation` + 交叉淡入，看起来就是"边悬停边扭头"。

代价：三段片段各 0.1 s、51 通道，体积可忽略。风险：引擎对"同一蒙皮连续换片段"的过渡
是否平滑 —— **未验证**（现有 `AvatarRigEntity` 已在同一骨架上换片段，可作参照）。

**D2c 眨眼为什么先不做**（这是量化判断，不是偷懒）：模型翼展 0.132 m，
眼睛直径按比例约 2 mm。观看距离 2 m 时张角 `atan(0.002/2) ≈ 0.057°`，
在头显约 20–40 px/° 下不到 **1 px**；即使贴到 0.5 m 也只有约 4 px。
**订正（2026-12-08 复核）**：这件资产**有眼睑网格**（`Eyelid` 图元，416 顶点 / 832 面，
权重挂 `Head`），但 52 个关节里**没有眼睑骨**、也没有 morph target ⇒ 没有可控自由度，
眨眼要"加骨 + 重刷权重 + 烘 `Blink` 片段"三步。收益仍是 1–4 px，
因此列为 **P3 可选**，等"玩家会不会贴到脸上看"有实测再说。
**2026-12-08 负责人已确认本轮不做**（只做记录，不排任务）。

### 2.3 D3 唤醒词：本地 KWS（sherpa-onnx），不用"云端 ASR 听关键词"

| 方案 | 中文四字词 | 免训练 | 离线 | x86_64 模拟器可跑 | 许可 | 判定 |
| --- | --- | --- | --- | --- | --- | --- |
| **sherpa-onnx KWS（zipformer 3M，中英）** | ✅ 开放词表 | ✅ 只改关键词文本 | ✅ | ✅（JitPack AAR 带 `x86_64`） | Apache-2.0 | **采用** |
| Porcupine（Picovoice） | ⚠️ 中文支持有限 | 需控制台训练 | ✅ | ✅ | 商业授权 | 淘汰：许可成本 + 训练绑定账号 |
| openWakeWord | ❌ 以英文为主 | 自定义需训练数据 | ✅ | ✅ | Apache-2.0 | 淘汰：中文叠词没有现成权重 |
| 云端 VAD + ASR 关键词匹配 | ✅ | ✅ | ❌ 必须联网 | ✅ | — | 淘汰：多 1–2 s 延迟，且断网就没有唤醒 |

**具体做法**（官方文档可照抄，已核）：

```
# keywords_raw.txt 一行就够；不改模型、不重训
小蜂小蜂 :2.0 #0.55 @小蜂小蜂

sherpa-onnx-cli text2token --tokens <model>/tokens.txt --tokens-type ppinyin \
  keywords_raw.txt keywords.txt
```

- 模型 `sherpa-onnx-kws-zipformer-zh-en-3M-2025-12-20`，3M 参数；`chunk-8` 延迟 160 ms、
  `chunk-16` 320 ms（本项目取 `chunk-8`）。
- Android 依赖：JitPack `com.github.k2-fsa.sherpa-onnx:sherpa-onnx:v2.0.3`，
  官方 Demo `minSdk 28`（本项目 35 ✓），API 是 `KeywordSpotter` / `KeywordSpotterConfig` /
  `createStream(keywords)` / `isReady` / `decode` / `getResult` / `reset`。
- 默认 `keywords_score = 1.5`、`keywords_threshold = 0.25`；**叠词短且重复，误触发风险高**，
  所以逐词写 `:2.0 #0.55`（抬 boost、抬阈值）并加 **1.5 s 冷却**。

> 备用触发（必须一起做）：手柄 **B 键长按 0.4 s**、剑指下滑（已有手势通道）。
> 理由：KWS 在舱内音乐 / 浏览器视频播放时召回率一定下降，没有备用入口就等于"不可用"。

### 2.4 D4 语音传输：**自建 WebSocket 客户端**，不用官方 Android SDK

| 方案 | ABI | PCM 是否到手 | 模拟器可验 | 依赖 | 判定 |
| --- | --- | --- | --- | --- | --- |
| 官方 `speechengine_tob`（豆包语音 Android SDK） | **仅 `armeabi-v7a` / `arm64-v8a`**（官方文档原话） | 要靠"解码后原始音频回调"才拿得到 | ❌ **跑不了** | Maven 私有仓 + okhttp/ttnet + AEC 模型文件 | 淘汰（作为兜底） |
| **自建 WebSocket（OkHttp / java.net.http）** | 纯 JVM，无 so | ✅ 直接读 `response.output_audio.delta` | ✅ | 只有 OkHttp | **采用** |

**为什么 ABI 这一条就够否决 SDK**：本项目模拟器是 `x86_64`，而 SDK 不提供该 ABI。
若走 SDK，"开发期内一次都验不了"，与"能 JVM 单测、能模拟器跑"的解耦要求直接冲突。
另一个同等重要的原因：**我们要的是 PCM 本身**（要写进自己的 `AudioTrack` 再绑实体），
SDK 的默认路径是它自己播。

**用哪条协议**：

| 产品 | 端点 | 有 `tools`（FC） | 有 `instructions` | 判定 |
| --- | --- | --- | --- | --- |
| **Seeduplex 1.2.6.1** | `wss://openspeech.bytedance.com/api/v3/duplex/realtime/dialogue` | ✅ `session.create.tools` + `response.function_call_arguments.done` + `conversation.item.create(role=tool)` | ✅（与内部 SP、历史、FC 结果合计 64K token） | **采用** |
| 端到端实时语音 O2.0/SC2.0 | `wss://openspeech.bytedance.com/api/v3/realtime/dialogue` | ❌ `StartSession` 只有 asr / dialog / tts 三个字段 | ✅（`system_role` / `dialog_context`） | 备用：只有"念预置文案"的需求才用得上 |

> **未验证**：`1.2.6.1` 的 FC 与音频并发行为、AEC（我方不传 AEC 模型，依赖设备硬件 AEC）。

### 2.5 D5 分层：五个新包，领域层零 SDK

```
perception/   注视目标（复用 ADR-0032 D2）          纯函数 + 适配
knowledge/    物体注册表 + 教程库                    纯数据
companion/    蜂鸟领域：模式、悬停运动学、片段选择    纯 Kotlin，可 JVM 测
companion/adapter/  实体装配：加载 GLB、播片段、写位姿  唯一 import SDK
wake/         KWS 端口 + 关键词文本                   纯 Kotlin（关键词编码可测）
wake/adapter/ sherpa-onnx KeywordSpotter             唯一 import 第三方 KWS
voice/        VoiceSession 状态机 + VoiceTransport 端口 + ToolRouter
voice/adapter/Seeduplex WebSocket 客户端 + PCM 帧解析
audio/adapter/ SpatialVoiceSink（AudioTrack + SpatialAudioTrackExtension）
assistant/    组合根：把上面接成一条链
```

**新增一种输入 = 新增一个生产者 + 组合根一行**（虚拟操纵杆、手柄、文字输入同理）。
`companion` 只读"意图"（去哪、看谁、什么模式），**不写位置**（第一性原理 §四）。

---

## 3. 开源项目：没有可"直接换了模型就用"的成品

负责人明确希望"有类似 AI 虚拟机器人的开源项目就直接用，把模型换成蜂鸟"。逐个核过：

| 项目 | 技术栈 | 能否搬进 PICO Spatial 应用 | 能借什么 |
| --- | --- | --- | --- |
| **moeru-ai/airi**（MIT） | Web（Vue/Nuxt + three.js + VRM），Electron/浏览器运行 | **不能**：它是网页运行时，Stage 里没有 `AndroidView`/WebView 3D 通道能承载它的角色渲染 | **分层**（Brain / Ears / Mouth / Body）与 **MCP 工具运行时契约**（`listTools` / `callTool`）—— 正是本项目 `ToolRouter` 的形状 |
| **semperai/amica**（MIT） | Web（Svelte + three.js + VRM） | 不能，同上 | **External API** 的思路：外部脑通过 SSE 推"动作"，渲染层只执行 —— 对应本项目 `VoiceTransport` + 工具回执 |
| **Open-LLM-VTuber**（MIT） | Python 本地服务 + **Live2D**（2D） | 不能：2D Live2D + Python 后端 | 产品细节：**打断（不用耳机也不自听）**、主动说话、内心独白、模块化 ASR/TTS/LLM 插拔 |
| ChatVRM（pixiv） | Web + VRM | 不能 | 最小闭环「语音 → 文本 → 语音 → 口型」的映射关系 |

**结论**：不存在"改个模型路径就能用"的项目 —— 它们全部是 Web/Python 运行时，
而本项目是 **Kotlin + ECS + Stage** 的原生空间应用，连渲染管线都不是同一套。
可复用的是**架构分段与产品判据**，代码一行用不上。把这句话写进文档，是为了避免
下一轮又去"找一个能直接跑的开源虚拟人"。

---

## 4. 后果

**正**

- 资产一次到位：飞 / 栖停 / 张嘴 / 低头 / 滑翔五类表现都有片段，且能减面到 8.5k 保住蒙皮；
- 唤醒词**不需要训练、不需要账号**，改一行文本就能换词（将来"小蜂醒醒"之类）；
- 语音链路纯 JVM：模拟器能跑通状态机，真机只补"麦克风 + 网络"两个变量；
- PCM 落在自己手里 ⇒ 3D 声源用官方 `SpatialAudioTrackExtension(OBJECT)`，不猜 DAC 偏移。

**负**

- 7 个材质偏离"单材质"预算（7 个 draw call），要合规得另做 UV 图集；
- 自建 WebSocket 要自己处理：二进制/JSON 帧、心跳、重连退避、打断、错误码；
- 没有 AEC 模型 ⇒ 扬声器外放时蜂鸟可能"听到自己"（依赖设备硬件 AEC，**未验证**）；
- 眨眼前置成本（眼睑网格 + 绑定 + 片段）明显大于收益。

**后续**

- 真机拿到后量：KWS 唤醒率 / 误触发率、FC 往返、首帧音频延迟、3D 声源方位可辨度；
- 若 AEC 不达标，退回官方 SDK 的 AEC 模型文件（拿得到模型就可单独用）。

---

## 5. 未验证清单（不要当结论引用）

| # | 未验证项 | 为什么重要 |
| --- | --- | --- |
| 1 | `Fly` 0.1 s 循环在引擎里的循环接缝 | 10 Hz 振翅如果有 1 帧顿挫会非常明显 |
| 2 | 同一蒙皮在 `Fly` / `Glide` / `Call` 之间交叉淡入的观感 | 决定"D2a 两态切换"是否生硬 |
| 3 | 烘焙 `FlyLook*` 变体后引擎是否照常播 | 决定"悬停只转头"能不能实现 |
| 4 | PICO 设备**硬件 AEC** 是否真的强制生效 | 决定外放时会不会自激 |
| 5 | Seeduplex `1.2.6.1` 的 FC 与音频下行并发时序 | 决定"先说后做"还是"边说边做" |
| 6 | KWS 3M 模型在 Space Pro 上的实时因子与功耗 | 常驻监听会不会拖帧 / 掉电 |
| 7 | 模拟器 `AudioRecord` 是否有可用输入 | 决定唤醒链路能否在模拟器端到端验 |

## 6. 2026-12-14 语音与文本资料分离

- 输入沿用已经跑通的 PPS 最终文本。明确动作走完整句式与在场检查，教程走本地稀疏检索。此阶段没有接入本地 KWS 或实时大模型会话。
- 教程内容可预知，合成移到开发机。预录文件保持角色音色，运行时只解码播放。天文长文共用提示音，避免录音数量随天体数增长。代价是台词变化需要重建，开发阶段合成需联网。
- 大型资料以可审阅的纯文本分片交付，开发端编译可替换的 SQLite 库，按键查询。与小规模教程语料分开，避免启动时遍历全库。无本地记录时限于内置官方主题目录在线补充，来源摘要独立缓存。精确别名有歧义时不任选一行，当前不提供任意未知目标搜索。

实现边界见[设计 §2.5–2.6](../design/hummingbird-companion.md)和[资料包协议](../handover/astronomy-text-agent-brief.md)。

## 7. 系统提示与问答的边界（2026-12-14）

系统提示由飞行状态驱动，和问答共用开发机合成工具及音色。录音和问法分开维护，避免数字与档位提示进入教程检索。独立数字便于组合并跟随游戏时钟跳过过期读数，代价是需预载短音频并协调同一时刻的多条提示。具体顺序见[飞行音频 §9](../design/flight-audio.md)。蜂鸟主动问答的叫名门控和卡片内容见[蜂鸟设计 §2.6–2.8](../design/hummingbird-companion.md)。

## 8. 唤醒词的离线读音匹配（2026-12-17）

**已实现，来源为自定义中文名的同音唤醒需求。** 固定近音表难以覆盖玩家任取的名字。沿用 §6 的最终转写文本，在 [CompanionCommand](../../app/src/main/java/com/spacetraveler/companion/CompanionCommand.kt) 中先比较原字，必要时再按字查表。读音匹配无需另发网络请求，动作解析仍使用原始指令文字。

[生成脚本](../../tools/companion_voice/wake_pinyin.py)把 Unihan 首选普通话读音压缩为[音节编号表](../../app/src/main/resources/wake/mandarin.bin)，覆盖 20,924 个汉字，占 41,984 字节。首次需要时加载，未知读音不互相匹配。这个取舍会漏掉部分多音字读法，也可能把同音词当成呼叫。适用范围和示例见[改名设计](../design/hummingbird-companion.md#动作续时与改名)。

# 修改报告：新增「蜂鸟代理体」——资产、唤醒词与语音链路的四项设计决定

- 日期：2026-12-08
- 触发：负责人要求「找一个有飞行 / 转头 / 眨眼动作的蜂鸟模型，调研豆包 API，
  给一套完整接入方案，唤醒词 `小蜂小蜂`；先调研并参考开源项目，能直接复用就复用」
- 影响面：设计（新增交互方案）· 架构（新增 ADR-0033）· 资产（新增 3 个候选文件）·
  代码（**未改**）· 索引（无需重建，本轮无 `.kt` 变更）
- 关联：[`ADR-0032`](../architecture/ADR-0032-doubao-perception-and-voice-agent.md)（上游，系统豆包零接口）·
  [`ADR-0033`](../architecture/ADR-0033-hummingbird-companion.md)（本轮决策）·
  [`design/hummingbird-companion.md`](../design/hummingbird-companion.md)（交互方案）

---

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求细化 | 「蜂鸟要有飞行动作、转头 / 眨眼」 | 拆成四件事：**飞=片段**、**只转头=烘焙变体片段**、**整身看向玩家=节点变换**、**眨眼=本轮不做** | 平台「写关节不出画」（KB 06 §7.5）+ 该资产无眼睑 |
| 2 | 资产选型 | 无 | **vinish Ruby Throated Hummingbird（CC BY 4.0）**，本地减面 46,871 → **8,513 面** | 6 个片段含 `Call`（张嘴）/`Peck`（低头）；其余候选许可不可用或无表现力 |
| 3 | 唤醒词方案 | 未定 | **sherpa-onnx 开放词表 KWS**（3M 中英模型，`chunk-8`，改一行关键词文本即可） | 中文叠词免训练、离线、AAR 带 `x86_64` |
| 4 | 语音传输 | ADR-0032 只写"走 Seeduplex WebSocket" | **自建客户端**，**不用**官方 Android SDK（其 ABI 只有 `armeabi-v7a`/`arm64-v8a`） | 官方 SDK 文档「兼容性」表；模拟器是 `x86_64` |
| 5 | 交互口径 | ADR-0032 只给了工具列表 | 补全**状态机 / 五种飞行行为 / 运动学参数 / 片段映射 / 降级矩阵** | 本轮方案文档 |
| 6 | 开源复用 | 期望"有成品直接换模型" | 结论：**没有**可搬的成品（AIRI / Amica / Open-LLM-VTuber 全是 Web/Python 运行时） | §3 |

---

## 2. 展开

### 2.1 「转头 / 眨眼」不是一件事（本次最容易做错的地方）

原来的要求是一句话，落到平台上必须拆成四条互不相同的通道：

| 想要的效果 | 平台允许的唯一手段 | 为什么 |
| --- | --- | --- |
| 悬停时**整身**转向玩家 | 容器 `TransformComponent` 的 yaw/pitch | 普通节点写旋转**会出画**（KB §7.5.1，`模拟器已验证`） |
| 悬停时**只转头**、身体不转 | 烘焙 `FlyLookL/R/Down` = `Fly` 全通道 + `Head` 四元数增量 | 写关节**不出画**（KB §7.5，`模拟器已验证`）⇒ 只能是预烘焙片段 |
| 栖停**说话**（张嘴） | 播 `Call`（1.6 s，51 条 rotation，含 `Jaw`） | 通道里**没有位移**且翅膀是收拢姿态 ⇒ 只能在栖停态用 |
| **眨眼** | 无 | 该资产眼睛是贴图画的，**没有眼睑网格与骨** |

顺带量化了"眨眼值不值得做"：翼展 0.132 m，眼睛约 2 mm；2 m 观看距离张角 **0.057°**，
按头显 20–40 px/° 不到 **1 px**；贴到 0.5 m 也只有约 4 px。
⇒ 列为可选项，前置成本是"离线加眼睑 + 绑定 + 烘片段"。

### 2.2 资产：采用 CC BY 4.0 的 vinish 模型并本地减面

- **原来的候选池**：Sketchfab 两个动画蜂鸟（页面**未标** CC，按不可商用处理）、
  Poly Pizza（静态）、Gamideo CC0 包（1,640 面但只有 `fly` 且骨名无语义）、Tripo（**不绑骨**）。
- **选定**：vinish「Ruby Throated Hummingbird」，唯一同时具备飞 / 张嘴 / 低头 / 滑翔的蜂鸟。
- **加工**：`gltf-transform simplify --ratio 0.055 --error 0.003` ⇒ 8,513 面，
  `skins` / 52 关节 / 6 段动画 / `JOINTS_0`+`WEIGHTS_0` 全部保留（逐项解析确认）。
- **代价**：① 必须署名（CC BY 4.0）；② **7 个材质**（`palette` 合不掉带贴图的材质），
  偏离 ADR-0014「单材质」，代价是 7 个 draw call；③ 面数 8,513 略超「部件 8,000」。

### 2.3 唤醒词：改一行文本，不重训

`sherpa-onnx` 的 KWS 是**开放词表**：`keywords_raw.txt` 里写
`小蜂小蜂 :2.0 #0.55 @小蜂小蜂`，`text2token` 生成 tokens 序列即可。
模型 3M 参数，`chunk-8` 延迟 160 ms；Android 依赖走 JitPack，`minSdk 28`（本项目 35）。

**风险**：叠词短、重复，误触发率天然偏高 ⇒ 抬阈值 + 1.5 s 冷却 + 0.35 s 内可当场取消，
并要求真机量"静默 10 分钟误触发次数"。同时必须做**手柄 B 键**备用入口
（舱内放音乐 / 看视频时召回一定下降）。

### 2.4 传输：自建 WebSocket，理由只有一条但足够

官方 Android SDK（`com.bytedance.speechengine:speechengine_tob`）的「兼容性」写的是
**`armeabi-v7a`、`arm64-v8a`** —— 没有 `x86_64`。本项目模拟器是 `x86_64`，
走 SDK 等于"开发期内一次都验不了"，与"能 JVM 单测、能模拟器跑"的要求直接冲突。
另有一条同等重要的：**我们要 PCM 本身**（要写进自己的 `AudioTrack` 再绑实体），
SDK 默认自己播。

协议选 **Seeduplex 1.2.6.1**（`/api/v3/duplex/realtime/dialogue`），因为只有它有
`session.create.tools`；旧版 `StartSession` 只有 asr / dialog / tts 三个字段，**没有 tools**。

### 2.5 交互方案（新文档）

新增 [`design/hummingbird-companion.md`](../design/hummingbird-companion.md)：
角色定值 · 三条触发入口 · 六态状态机（含每个状态播哪个片段、录不录音） ·
时序预算（指出**最大的延迟是服务端 VAD 默认 1.5 s**）· 感知上下文注入 ·
8 个工具 · 3D 声源链路 · 五种飞行行为 + 临界阻尼弹簧参数 · 片段映射表 ·
降级矩阵 · P0–P4 交付顺序 · 三档验收判据。

### 2.6 开源复用：没有成品，只有架构

| 项目 | 为什么不能直接用 |
| --- | --- |
| moeru-ai/airi（MIT） | Web（Vue + three.js + VRM）运行时；PICO Stage 里承载不了它的角色渲染 |
| semperai/amica（MIT） | 同上（Svelte + three.js + VRM） |
| Open-LLM-VTuber（MIT） | Python 后端 + **Live2D（2D）** |

可借用的是**分层（Brain / Ears / Mouth / Body）与工具运行时契约**，
也就是本项目 `voice` + `companion` 的切法；**代码一行用不上**。

---

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/architecture/ADR-0033-hummingbird-companion.md` | **新建**：资产 / 动画 / 唤醒词 / 传输四项决策 + 未验证清单 |
| `docs/design/hummingbird-companion.md` | **新建**：完整交互方案 |
| `docs/glossary.md` §15 | 新增 4 条易混对照（唤醒词 ↔ 系统豆包的唤醒、`Call` ↔ `Fly`、悬停 ↔ 栖停、跟随 ↔ 带路） |
| `docs/changes/README.md` | 索引加一行 |
| `docs/requirements/index.md` | 加一行（资产已选定、未接线） |
| `tools/asset/candidates/SOURCE.md` | **新建**：许可、署名文本、派生命令、实测读数、缺什么 |

---

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 资产结构解析（本机 Python，GLB JSON chunk） | 46,871 面 / 52 关节 / 6 片段（`Fly` 0.1 s）/ 7 材质 / 包围盒 0.1318×0.0522×0.0730 m | 本机已实测 |
| 减面 | `simplify` 后 8,513 面，蒙皮与 6 段动画全保留 | 本机已实测 |
| 官方文档：SDK ABI | 「兼容性」表只列 `armeabi-v7a`、`arm64-v8a` | 官方文档 |
| 官方文档：KWS 自定义词 | `keywords_raw.txt` + `text2token`，免重训 | 官方文档 |
| 官方文档：Seeduplex | `session.create.tools` / `instructions` / `conversation.item.create(role=tool)` | 官方文档 |
| 引擎行为（短循环、片段切换、混合） | **未测** | 未验证 |
| 唤醒率 / 误触发 / 延迟 / AEC | **未测**（模拟器无麦克风） | 未验证 |

---

## 5. 没覆盖的

- **代码一行没写**：本轮只做调研与方案（按负责人"先调研再制定方案"的要求）。
- 眨眼、`FlyLook*` 烘焙脚本、UV 图集合并（降到 1 材质）都**没做**，只在 ADR 里写了口径与前置。
- 教程库（`get_object_tutorial` 的数据源）仍沿用 ADR-0032 的未决项，本轮没有扩。
- 音色没有选（要试听），代码里只留一个可换常量。
- 没有跑索引 `--check`：本轮只改 `docs/**` 与 `tools/asset/candidates/**`，无 `.kt` 变更，
  索引描述的对象未变（`maintain-index.mdc` §1 判据表）。

## 6. 未决问题

1. CC BY 4.0 的署名放在「关于」页是否足够（我建议再加首次唤醒的一次性提示）。
2. 「讲解时栖停」会让人鸟距离偶尔 > 1 m，是否接受。
3. 常驻监听（KWS 常开）的功耗代价未测，是否接受。
4. 眨眼要不要投成本（收益 1–4 px）。

---

## 7. 追加（2026-12-08 深夜）：负责人反馈「羽毛颜色光泽太差」，复核后订正三处

- 触发：负责人看过查看器后判断「这个蜂鸟模型不够精致好看，是羽毛颜色光泽太差」，并要求找更漂亮的。
- 影响面：资产选型（新增候选，**未采用**）· 事实订正（眼睑 / 贴图分辨率 / 减面档位）· 设计（ADR-0033 §2.1b/§2.1c 新增）

| # | 类别 | 原来写的 | 订正为 | 依据 |
| --- | --- | --- | --- | --- |
| 7.1 | 事实订正 | 「资产**没有眼睑**（眼睛是贴图画上去的）」 | **有眼睑网格**（`Eyelid` 图元 416 顶点 / 832 面，权重挂 `Head`）；但**没有眼睑骨、没有 morph target** ⇒ 仍做不了可控眨眼 | GLB JSON 逐图元解析 |
| 7.2 | 事实补充 | 「贴图降到 1024²」暗示余量充足 | 原件贴图**本身只有 512²（Plumage）/ 256²（Feather、Leg）**，`resize` 只能降不能升 ⇒ 派生件仍是 512² | GLTFLoader 读回 `map.image.width` |
| 7.3 | 判断订正 | 「减面到 8,513 面，可接受」 | 减面**不是可调旋钮**：同机位 A/B 得 8,513 面细节方差 915 / 14,109 面 884 / 46,871 面 **2,921**。14k 与 8.5k 同档，想精致必须回 4 万面量级 | 三档截图逐像素统计 |

**新增候选（未采用，等拍板）**：

| 项 | 值 |
| --- | --- |
| 作品 | Hummingbird – Rigged, 6 Animations (Open Bill) · Animal Animator |
| 许可 | **CC Attribution 4.0**（Sketchfab API 直读 `license.label` 与 `isDownloadable=true`） |
| 规格 | 52,622 面 / 26,673 顶点 / 6 段（Hover 2 s 无缝循环 + 前飞 + 栖停 + 起跳 + 降落 + 采蜜，首尾相接）/ 58 骨 / **2K PBR** |
| 好处 | 摄影测量扫描出身；**喙天然张开**（"Open Bill"）⇒ 说话不必依赖 `Call`；7 根舌头骨 + 16 根脚趾骨 |
| 代价 | 需减面到 ~20k（超 8,000 预算，按角色例外登记）；**61 个 mesh shell** 必须并材质，否则 61 draw call；Sketchfab 下载要登录，本机无凭据 |

**"只加 sheen/iridescence 补光泽"已实测无效**：两种强度都过曝（第一版高光像素 50.2%、饱和度 0.269→0.050），
说明在 512² 平涂贴图上叠光学层只会把颜色洗掉。这条记进 ADR-0033 §2.1c 作为"方案 C 不建议"的依据。

**顺带（工具）**：`tools/model-viewer` 新增**动画片段面板**（片段按钮 / 播放暂停 / 0.1–2× 速度 / 循环或单次），
并给 `__modelViewer` 加了 `listAnimations` / `playClip` / `seekAnimation`，`serve.py` 的自动补全目录加了
`tools/asset/candidates`。这样"看蜂鸟动作"不用再手打绝对路径。

**本轮仍未改任何 Kotlin 代码**；索引无需结账（只有 `docs/**` 与 `tools/**` 变更）。

### 7.4 拍板结果（2026-12-08 深夜，负责人）

- **选方案 A：换资产**。负责人从 Sketchfab 手动下载（Agent 无凭据），放到 `tools/asset/candidates/aa_hummingbird/`。
- **面数预算放行到约 20,000**，按 ADR-0014 §2.3「角色 / 有机形变」例外登记，真机实测不达标再回落。
- 加工步骤、7 条验收判据与已知风险已落成 [`docs/plans/2026-12-08-hummingbird-asset-swap.md`](../plans/2026-12-08-hummingbird-asset-swap.md)。
- 现行 `vinish_*` 三个文件**保留**为回落基准，不删。



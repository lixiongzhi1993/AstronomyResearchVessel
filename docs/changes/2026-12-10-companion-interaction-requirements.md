# 修改报告：机械蜂鸟新增七条交互与喂养需求（含语音主路径改写）

- 日期：2026-12-10
- 触发：负责人 2026-12-10 提出七条需求（STT / 双路控制 / 仲裁 / 碰撞与手势 / 栖杆抓放 /
  饥饿与商城 / 花朵拆分），并当场回答四项口径
- 影响面：需求（新增 7 条 + 4 项口径）· 设计（语音主路径与对话链路改写）· 代码（**本轮零改动**）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求新增 | 伴飞体只有"悬停 / 跟随 / 引导 / 栖停 / 收起"五种行为与一轮问答 | 追加：双路控制（脚本 + AI）、气泡 HUD、颈部 TTS、仲裁、体积碰撞与手势、栖杆抓放、饥饿与商城、花朵消耗 | 负责人 2026-12-10 七条需求 |
| 2 | 设计改写 | 唤醒主路径 = 本地 KWS（sherpa-onnx，`小蜂小蜂`）+ B 键 + 剑指 | 主路径 = **平台 STT 文本 + "这句是不是对鸟说的"三层判定**；KWS 降为离线备用 | 需求 1 / 2；`platform-service-speech:1.0.0` 签名反查 + 依赖 Matrix |
| 3 | 设计改写 | 对话 = Seeduplex 实时（ASR + LLM + TTS 同一条 WS，上行麦克风 PCM） | 对话 = **PPS STT 文本 → 火山方舟 Ark → Ark TTS（下行 PCM）** | 同上；收益是音频不出设备、ASR 结果可读可回放 |
| 4 | 口径 | 反问"AI 覆盖脚本要不要留硬否决例外" | **不留例外**：AI 已配置时连"停"也走 AI；但本地掐音频与物理输入（B 键 / 摆手 / 捏合）立即生效 | 负责人 2026-12-10 |
| 5 | 口径 | 气泡文字更新方式未定 | **按句换贴图 + 三点打字指示** | 同上（`TextureResource` 无就地更新，512×288 一次 116 ms） |
| 6 | 口径 | 喂食对位未定 | **O1：世界花不动、鸟对准**（喙尖↔花心 ≤ 5 mm；超差降级 O2） | 同上 |
| 7 | 口径 | 麦克风策略未定 | **默认"鸟在场 + 手势触发"**；常听留成可选 | 同上 |
| 8 | 资产结论 | 以为花朵需要"切几何"拆花瓣与花蕊 | **不用切**：道具 GLB 场景根就是 5 个独立网格节点，只需减面 + 起名 + 拆文件 | 本轮 glTF 结构实测 |

## 2. 展开

### 2.1 需求 1/2：语音主路径从 KWS 换成平台 STT

- **原来的设计**：[`design/hummingbird-companion.md`](../design/hummingbird-companion.md) §2
  用本地 KWS 做唤醒（逐词阈值 `0.55`、冷却 1.5 s、0.35 s 否定窗口），§6 用 Seeduplex
  一条 WebSocket 同时做 ASR / LLM / TTS（上行麦克风 PCM、下行 24 kHz PCM 绑实体）。
- **新的设计**：平台 STT 出文本 → 三层判定（L1 词表 / L2 明确无关 / L3 交 AI 路由）→
  Ark 对话（复用既有 8 个 Function Calling 工具）→ Ark TTS → PCM 绑到颈部实体。
- **为什么改**：负责人明确要求"已知真机有 STT 可用"，并且要"STT 负责识别玩家语音是否为下发给机械鸟的"。
  平台 STT 是设备本地服务，音频不出设备；Seeduplex 需要持续上行麦克风 PCM。
- **影响**：§2.3 的三行 KWS 阈值全部作废（要换成"判定准确率 / 误判率"）；
  §3.3 的时序预算要加"STT final 延迟"一段；§6 的传输路径整段替换。
- **没覆盖的**：Seeduplex 那条路**不作废**（它是唯一能拿到音色与情绪的一条），
  只是不再作为主路径；等平台 STT 的真机延迟量出来之后再决定要不要留作备选。

### 2.2 "AI 覆盖脚本"不留例外带来的两条强制要求

- **本地掐音频**：TTS 正在播时收到"停"，必须立刻停写 PCM + 写静音，不能等服务端回执。
- **物理输入直通**：B 键、摆手、捏合取消不属于"脚本驱动"，任何时刻都立即生效 ——
  这是 AI 卡住时玩家唯一的退出手段（`first-principles.mdc` 原则 3 的下限）。

### 2.3 花朵：不用切几何

- **原来的判断**：需求 7 写"需要把花瓣花蕊切割成独立部位"，看起来要动几何。
- **实测**：`props_perch_flower_v1.glb` 的场景根就是 5 个网格节点 —— `V3_LabPerch` 2,748 /
  `V3_FlowerStem` 4,624 / `V3_LabPod` 5,044 / `V3_MarsFlower`（花瓣）14,032 / `V3_FlowerCore`（花蕊）9,588。
- **影响**：需求 7 的工程量从"切几何 + 重新绑定材质"降为"减面 + 重命名 + 拆文件"，
  且四个节点都是 `skins = 0` 的普通节点，`isVisible` 直接生效。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`plans/2026-12-10-companion-interaction-feasibility.md`](../plans/2026-12-10-companion-interaction-feasibility.md) | **新建**：逐条可行性、五条硬结论、与既有设计的差异、P0–P7 阶段、风险与已拍板口径 |
| [`design/hummingbird-companion.md`](../design/hummingbird-companion.md) | 顶部加一条**改写提示**：§2 的 KWS 主路径与 §6 的 Seeduplex 链路已被新需求改写（尚未实施），实施前不要照旧口径调参 |
| [`knowledge-base/pico-device/02-platform-services.md`](../knowledge-base/pico-device/02-platform-services.md) | **新建**：PPS STT 的版本真相、签名、真机限定与 Matrix 依赖、Ark TTS 端点 |
| [`knowledge-base/pico-emulator/06-api-surface.md`](../knowledge-base/pico-emulator/06-api-surface.md) | 新增 §7.8 碰撞查询（`rayCast` / `convexCast` / `ShapeResource` / `MeshResource`），并把 §8 待复核 #1 改成"语义与耗时待测" |
| [`plans/README.md`](../plans/README.md)、[`changes/README.md`](README.md)、KB `CHANGELOG.md`、KB `README.md` | 各追加一行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `javap` 反查 `core-6.2.8.aar` | `Scene.rayCast` / `convexCast` / `ShapeResource.createCapsule|createStaticMesh` / `MeshResource.createWithMeshModel` / `Entity.getScene` 签名存在 | 签名已核实（jar 反查） |
| 拉 `maven-metadata.xml` + 两个版本 HEAD | `platform-service-speech` 存在版本到 `1.0.1-alpha.15`，**1.1.1 是 404**，`1.0.0` 可下载 | 本机核实 |
| glTF 结构解析（`inspect_flower_split.py`） | 道具 5 个网格节点 / 花瓣与花蕊本就分开 / 鸟件 10 个网格全是 `mech_*`（无道具网格） | 本机核实（结构级） |
| 行为 | `convexCast` 实际查询、气泡 alpha、TTS 24 kHz 播放、AI 路径的"停"延迟 | **未验证** |

## 5. 未决问题

| # | 问题 | 需要谁定 |
| --- | --- | --- |
| 1 | 花减面目标 6,000 面还是 8,000 面 | 负责人（可先用 6,000 做，观感不够再抬） |
| 2 | 商城价格 / 饥饿衰减速率 / 吃到 +N | 模拟器里调手感，不必先拍板 |
| 3 | 气泡平面距离 `d`（初值 0.20 m）是否挡中央球 | 模拟器连拍确认 |
| 4 | 平台 STT 的 final 延迟与 60 s 重启丢字率 | 真机量（本轮不开真机） |

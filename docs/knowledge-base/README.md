# 共享知识库（多项目共用）

- 建立时间：**2026-10-31**
- 适用范围：本机所有 VR / 空间应用项目（当前：`E:\SpaceTraveler`、`E:\CivilizationSandbox`）
- 定位：**跨项目的事实层**。这里只放「多个项目都会用到、且已经核实过」的内容；
  单个项目自己的决策、需求、设计仍留在各自仓库的 `docs/` 下。

> 为什么要独立出来：同一个模拟器、同一套赛事规则、同一批官方文档，
> 在两个项目里各抄一遍必然会漂移（已有先例：模拟器锚点数一处记 69、另一处记 48，
> 其实只是场景不同）。事实只写一次，项目里引用路径即可。

---

## 1. 目录

| 路径 | 内容 | 什么时候读 |
| --- | --- | --- |
| [`pico-emulator/01-capability.md`](pico-emulator/01-capability.md) | 模拟器能做什么、不能做什么（能力边界） | 决定「这件事能不能在模拟器验」之前 |
| [`pico-emulator/02-environment.md`](pico-emulator/02-environment.md) | 安装、版本配套、启动命令、环境变量、坑 | 起模拟器、换机器、构建失败 |
| [`pico-emulator/03-input-modes.md`](pico-emulator/03-input-modes.md) | 眼手 / 手柄 / 键位映射 / UIA 自动化 / 注入输入 | 涉及点击、抓取、射线、手柄的任何事 |
| [`pico-emulator/04-scene-and-sense.md`](pico-emulator/04-scene-and-sense.md) | 环境系统、空间网格、平面检测、语义标签 | 要用真实房间几何时 |
| [`pico-emulator/05-observed-limits.md`](pico-emulator/05-observed-limits.md) | 实测结论清单（编号 + 档位 + 证据） | 想引用某条结论、判断真伪 |
| [`pico-emulator/06-api-surface.md`](pico-emulator/06-api-surface.md) | Spatial SDK 关键类与签名（本地 aar 反查） | 写代码前确认 API 到底有什么 |
| [`pico-spatial-runtime/00-index.md`](pico-spatial-runtime/00-index.md) | **PICO OS 6 运行时架构、性能预算、官方 32 条经验、手势/交互能力**（官方语料整理，非实测） | 判断「官方怎么设计的 / 该看哪条 Trace / 官方认不认这个写法 / 支持哪些手势」 |
| [`pico-device/01-connection-and-logs.md`](pico-device/01-connection-and-logs.md) | **PICO Space Pro 真机连接、装包、无线调试与日志**（含设备侧 `nohup logcat`） | 真机第一次连不上、装不上、日志抓不到时 |
| [`pico-device/02-platform-services.md`](pico-device/02-platform-services.md) | **平台服务（PPS）语音识别与云端豆包 / TTS**：Maven 坐标与版本真相、`ISpeechClient` 签名、真机限定与 Matrix 依赖、Ark TTS 端点与 PCM 格式、播放侧两条通道 | 要接语音输入 / 语音合成 / AI 对话时 |
| [`competition/pico-space-program-2026.md`](competition/pico-space-program-2026.md) | 赛事事实：赛道、奖金、评分、日程、资格 | 任何与参赛有关的判断 |
| [`competition/scoring.md`](competition/scoring.md) | 评分维度拆解与取舍 | 排优先级、评估要不要做某功能 |
| [`competition/submission.md`](competition/submission.md) | 提交规则、仓库要求、时间线 | 提交前、建 GitHub 仓库时 |
| [`competition/vibelab-submission.md`](competition/vibelab-submission.md) | **VibeLab 云端打包的 18 条硬要求 + 本项目体检**（提交 = 仓库 + commit id，不收 APK） | 判断「这工程能不能被云端构建出来」时 |
| [`competition/vibelab-upload-guide.md`](competition/vibelab-upload-guide.md) | **VibeLab 上传方式操作手册**：Deploy Key 配置、commit 锁定、表单材料清单、常见失败判读 | 真正要提交作品、配置私有仓库访问时 |
| [`references/official-docs.md`](references/official-docs.md) | 官方文档入口与抓取方法 | 需要查原文、核对版本 |
| [`CHANGELOG.md`](CHANGELOG.md) | 本知识库的变更记录 | 想知道某条结论什么时候来的 |

---

## 2. 使用约定（重要）

### 2.1 引用方式

项目文档不要复制本库正文，只引用路径并说明取用哪一节，例如：

```markdown
模拟器的输入能力见 [`E:\KnowledgeBase\pico-emulator\03-input-modes.md`](file:///E:/KnowledgeBase/pico-emulator/03-input-modes.md)
```

复制粘贴会导致两处结论不同步。**要改结论，改这里，然后项目里只留指针。**

### 2.2 结论必须带档位

每条实测结论都要标三档之一，与各项目既有约定一致：

| 档位 | 含义 |
| --- | --- |
| `模拟器已验证` | 真的跑过、拿到日志或像素证据 |
| `真机已验证` | 在 PICO Space Pro 上跑过 |
| `未验证` | 官方文档有说法，但本机没测过 |

**禁止**把「官方文档写了」写成「已验证」，也禁止把模拟器数字当真机数字。

### 2.3 与项目文档的分工

| 内容 | 放哪 |
| --- | --- |
| 平台 / 模拟器 / 赛事的事实 | **本库** |
| 本项目的技术选型与理由 | 项目 `docs/architecture/ADR-*.md` |
| 本项目的需求、验收、未完成项 | 项目 `docs/requirements/`、`docs/design/` |
| 本项目的会话过程记录 | 项目 `docs/handover/handoff-*.md` |

### 2.4 不写进来

- ❌ 密钥、令牌、账号、完整 IP（部署地址只写到域名）
- ❌ 未核实的推断（写进对应文件的「未核实」小节，不能写成结论）
- ❌ 从商业软件逆向得到的实现细节（见各项目 `algorithm-provenance` 规则）

### 2.5 「实测」与「官方设计」是两套文件，不要混

| 你想要的 | 文件 | 档位特征 |
| --- | --- | --- |
| 这台机器上**实际**能不能跑、跑出什么数 | `pico-emulator/` | `模拟器已验证` / `真机已验证` |
| 官方**怎么设计**的、建议怎么用、预算是多少 | `pico-spatial-runtime/` | 全部标 `官方文档（未实测）` |

两者冲突时**以实测为准**，并把冲突写进 `CHANGELOG.md`。
理由很直接：官方语料自述「设备行为、版本兼容以及未收录的运行时细节不应只依赖本语料」。
已知的一个「看起来冲突、其实不冲突」的例子：
官方说手部追踪在**眼手模式 + 实验室开关**下可用，而 `C15` 实测的是**手柄模式没有手柄位姿**
——两条描述的是不同通道，不要拿一条去否掉另一条。

---

## 3. 怎么补充这条知识（给 Agent）

1. 先在本库对应的文件里搜关键词，**避免重复记录**。
2. 新结论按「事实 → 证据 → 档位 → 影响」四段写，证据要能复现（命令、日志原文、日志标签）。
3. 同一现象在两个项目里表现不同时，**不要折中**：分别写清设备/场景前提。
4. 改完在 [`CHANGELOG.md`](CHANGELOG.md) 追加一行：日期 / 文件 / 一句话。

---

## 4. 已知的跨项目差异（别互相套用）

| 项 | SpaceTraveler | CivilizationSandbox |
| --- | --- | --- |
| 技术栈 | Kotlin + PICO Spatial SDK | Unity（走 OpenXR 模式） |
| 模拟器里的支持面 | Spatial 模式全量（眼手 / 手柄 / 网格 / 平面） | Unity OpenXR 模式下部分功能不可用 |
| 设备基线 | PICO Space Pro（OS 6） | PICO Space Pro（OS 6） |

**同一个模拟器，两个技术栈的支持面不同**。看 `01-capability.md` 时先确认自己走哪条线。

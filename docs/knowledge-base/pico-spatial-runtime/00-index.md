# PICO Spatial 运行时：架构、性能预算与官方经验

- 建立时间：2026-11-02
- 语料来源：`pico-cli knowledge pull` 拉取的官方 **agent-vault 6.1 / spatial**
  （落盘位置与更新方法见 [05-toolchain.md](05-toolchain.md)）
- 性质：**官方文档与官方经验库的整理**，不是本机实测。每条都带档位，
  凡是没在本机跑过的一律写「官方文档（未实测）」。

> ⚠️ 阅读纪律（与 [`README.md`](../README.md) §2.5 一致）：
> 这里回答「平台怎么设计的、官方建议怎么用、预算数字是多少」；
> **「本机模拟器到底能不能跑」仍然只有 [`../pico-emulator/`](../pico-emulator/) 能回答**，
> 那边是实测，这边是设计意图。两者冲突时以实测为准，并把冲突记进 CHANGELOG。

---

## 1. 与既有文件的分工

| 你手上的问题 | 查哪里 |
| --- | --- |
| 帧为什么掉了 / 该看哪个进程哪条 Trace | **[03-performance-budget.md](03-performance-budget.md)** |
| 「这个写法官方认不认、有没有已知坑」 | **[04-official-experience.md](04-official-experience.md)** |
| 「平台支持哪些手势、接口叫什么、怎么区分眼手/手/手柄」 | **[06-interaction-and-gestures.md](06-interaction-and-gestures.md)** |
| 「窗口怎么拖动/缩放、最小化与关闭有什么语义、视频（2D/3D/全景）怎么播」 | **[07-window-and-video.md](07-window-and-video.md)** |
| 模拟器能做什么、和真机差在哪、调试面板怎么用 | **[02-emulator.md](02-emulator.md)** |
| 容器怎么选、空间状态怎么切、坐标系原点在哪 | **[01-architecture.md](01-architecture.md)** |
| 官方知识包在哪、怎么更新、怎么全文检索 | **[05-toolchain.md](05-toolchain.md)** |
| 某项能力本机实测能不能用 | [`../pico-emulator/01-capability.md`](../pico-emulator/01-capability.md) |
| 本机环境 / 版本配套 / API 签名 | [`../pico-emulator/02-environment.md`](../pico-emulator/02-environment.md)、[`06-api-surface.md`](../pico-emulator/06-api-surface.md) |
| 已实测的踩坑与数字 | [`../pico-emulator/05-observed-limits.md`](../pico-emulator/05-observed-limits.md) |

**本项目（SpaceTraveler）的映射**：每个文件末尾都有「对本项目的结论」小节，
把官方事实对到我们具体的代码位置与既有 KB 编号上，别只看通用结论。

---

## 2. 一句话抓住整个架构

> 空间应用**自己不画 UI 的 GPU 帧**。它把 2D/3D 内容都翻译成 **EC 数据**提交给
> **PICO 空间引擎进程**（`com.pico.spatial.runtime`），由引擎统一渲染 + 合成，
> 再交给**合成器**与 V-Sync 对齐上屏。

由此推出四条会反复用到的推论：

1. **两套帧率**：应用进程的 FPS 与引擎的 FPS 是两个数，**应用帧率永远不可能高于引擎**。
   诊断第一步永远是先比这两个数（[03](03-performance-budget.md) §2）。
2. **跨进程提交有成本**：每帧写 ECS 组件不是免费的赋值，高频率写入 = Binder +
   引擎侧同步工作（[04](04-official-experience.md) §2.1）。
3. **丢帧不报错**：引擎没按时交帧，合成器就**复用上一帧**。表现是"卡"，日志里什么都不一定有。
4. **引擎会为省电主动降帧**：HMD 几乎静止 + 无输入 + 无内容更新时，引擎进低帧率模式。
   **这条直接解释了 KB C31 观察到的约 1 Hz**（见 [02](02-emulator.md) §5）。

---

## 3. 版本与语料边界

| 项 | 值 | 说明 |
| --- | --- | --- |
| 知识包版本 | **6.1** | 与项目 BOM `6.1.9` 同大版本；**6.2 的语料未拉** |
| 平台 | `spatial` | 另有 `unity` 语料，本项目不用 |
| 文档数 | 544 篇 | `documentation/` |
| 官方经验条目 | **32 条**（另有 6 个索引文件，目录内共 38 个 .md） | `experience/`，中文原文 5 条 |
| API 参考 | 58 个包级索引 | `api-reference/`，单文件最大 213 KB（`core.ecs`） |
| 代码样例 | 31 个主题 | `sample-snippets/`，总计约 1.6 MB |
| 语料总体积 | 1289 文件 / **187.3 MB** | 装在 `E:\PicoKnowledge\pico-sdk` |

> 语料自述：「**它最擅长回答架构与实现的路由问题**；设备行为、版本兼容以及未收录的运行时细节
> 不应只依赖本语料，需结合更新说明、升级与兼容性文档核对。」
> —— 也就是说不拿它当"某功能在 OS 6.1.x 上能用"的证据。

---

## 4. 本目录的更新方式

1. `pico-cli knowledge pull` 刷新语料（见 [05](05-toolchain.md) §2）。
2. 语料变了，重读 `experience/index.md` 与 `documentation/` 的目录清单，
   把**新增条目**补进 [04](04-official-experience.md)。
3. 本目录只写「提炼 + 对项目的结论」。**不要**把语料正文整段抄进来（两个来源必然漂移）。
4. 每次改动在 [`../CHANGELOG.md`](../CHANGELOG.md) 追加一行。

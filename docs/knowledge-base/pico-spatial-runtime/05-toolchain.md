# 官方知识包：安装位置、更新与检索

- 建立时间：2026-11-02
- 档位：**本机已验证**（安装、路径、文件数、Junction 均实际执行过）

---

## 1. 装在哪

| 项 | 值 |
| --- | --- |
| 实体目录 | **`E:\PicoKnowledge\pico-sdk\`** |
| 语料根 | `E:\PicoKnowledge\pico-sdk\6.1\agent-vault\spatial\` |
| 体积 | **1289 个文件 / 187.3 MB** |
| 兼容联接 | `C:\Users\MSI1\AppData\Local\PICO\sdk` → Junction → `E:\PicoKnowledge\pico-sdk` |
| CLI 环境记录 | `E:\PicoKnowledge\pico-cli-knowledge\.pico-env.json`<br>`{"agentVaultWorkspace":"6.1/agent-vault/spatial","version":"6.1","platform":"spatial"}` |

**为什么要有 Junction**：`pico-cli` 默认把语料写到 `%LOCALAPPDATA%\PICO\sdk`，
不听 `--projectRoot`（那只控制 `.pico-env.json` 的位置）。
把实体搬到 E 盘、再用目录联接把原路径指回去，两边都满足：
**内容在 E 盘**，`pico-cli` 仍然找得到。

> Junction 是 NTFS 目录联接，删 E 盘目录会让联接悬空。
> 真要搬走，先 `rmdir` 联接，别直接删目标。

---

## 2. 怎么更新

```powershell
# 更新到最新（会自动写到实体目录，因为联接指向 E 盘）
npx -y @picoxr/pico-cli@latest knowledge pull

# 指定版本
npx -y @picoxr/pico-cli@0.6.1 knowledge pull 6.1 --platform spatial `
  --projectRoot "E:\PicoKnowledge\pico-cli-knowledge"
```

`pull` 的可选参数：

| 参数 | 作用 |
| --- | --- |
| `[version]` | 语料版本，如 `6.1`；不填取最新 |
| `--source auto\|internal\|cn\|global` | 下载源，默认 `auto` |
| `--platform spatial` | 语料平台（另有 `unity`） |
| `--projectRoot <path>` | 只决定 `.pico-env.json` 写哪，**不决定语料落盘位置** |

更新后必做：

1. 看 `6.1\agent-vault\spatial\experience\index.md` 有没有**新条目**（带 `last_verified`）。
2. 目录变了就同步 [`04-official-experience.md`](04-official-experience.md) 的分类计数。
3. 版本升级到 6.2 时，[`00-index.md`](00-index.md) §3 的版本表要改。

---

## 3. 目录结构与怎么用

```
agent-vault/spatial/
├── documentation/        544 篇文档（Markdown，英文文件名，正文有中文版）
│     文件名规则：<分类>_<子分类>_<页面标题，短横线化>.md
│     例：spatial-toolkit_pico-emulator_ui-debugging.md
├── experience/           32 条官方经验 + 6 个索引（本目录最有价值的来源）
│     index.md            ← 总表：ID / category / tags / last_verified / path
│     debugging/  pitfalls/  patterns/  tradeoffs/  checklists/
├── api-reference/        58 个包级 API 索引（纯签名 + KDOC 摘要）
│     com.pico.spatial.core.ecs.md（213 KB，最大）
│     com.pico.spatial.ui.design.md（90 KB）
│     com.pico.spatial.core.math.md（138 KB）
├── sample-snippets/      31 个主题样例（1.6 MB，可直接抄结构）
│     sample_portal.md / sample_tracking.md / sample_spatial_view.md …
└── graphify-out/         知识图谱（graph.json 51 MB，别整份读）
      GRAPH_REPORT.md     113 KB，可以当"概念之间怎么连"的导读
```

### 3.1 检索（比逐个翻目录快）

```powershell
$V = "E:\PicoKnowledge\pico-sdk\6.1\agent-vault\spatial"

# 按关键词找文档
rg -l "WindowContainer" "$V\documentation"

# 在经验库里找（最有用的用法：按现象找坑）
rg -l "fillrate|overdraw" "$V\experience"

# 找某个 API 到底在哪个包里
rg -n "fun loadSuspend" "$V\api-reference"

# 找可抄的调用写法
rg -n "MeshInstancesResource" "$V\sample-snippets"
```

### 3.2 引用的写法

在项目文档里引用语料，**写"官方文档 + 文件名 + 小节"**，不要只写"官方说"：

> 例：`官方 6.1 · spatial-toolkit_pico-emulator_ui-debugging.md`「容器裁切」

### 3.3 不要做

| ❌ | 原因 |
| --- | --- |
| 把语料正文整段抄进 `E:\KnowledgeBase\` | 两个来源必然漂移；只写提炼 + 指针 |
| 把 `graph.json`（51 MB）读进上下文 | 会吃掉整个上下文预算 |
| 把语料目录放进项目仓库 | 187 MB，且是外部素材 |
| 拿语料当"某能力在 OS 6.1.x 上可用"的证据 | 语料自述不管设备行为与版本兼容 |
| 在项目里 import 语料里的样例代码 | 样例是片段，不是可编译工程 |

---

## 4. 与 `pico-cli` 其它子命令的关系

| 子命令 | 用途 | 我们用不用 |
| --- | --- | --- |
| `knowledge pull` | 拉语料（本节） | ✅ 已用 |
| `knowledge server` | 起一个 MCP server 暴露语料 | 可选；本目录的 Markdown 已够用 |
| `emulator list` | 只列 `%USERPROFILE%\.pico\avd` 下的 AVD | ❌ 我们没用它建的模拟器 |
| `perf live run -app <pkg>` | 拿 App/Sys FPS、CPU、GPU、GPU 频率与温度 | ⏳ 真机阶段再用 |
| `setup` | 给 AI 宿主装提示词与 MCP | ❌ 会写全局配置，没必要 |

**环境提醒**：跑 `pico-cli` 前把 `ANDROID_HOME` 指向 **`E:\AndroidDev\sdk`**
（有 platform 35），不要指向 `E:\AndroidDev\pico-sdk`（那是模拟器运行时，只有 android-34）。
见 [`../pico-emulator/02-environment.md`](../pico-emulator/02-environment.md) §1.3。

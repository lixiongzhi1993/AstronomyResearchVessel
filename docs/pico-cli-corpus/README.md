# 官方 CLI 语料副本（pico-cli knowledge）

- 快照时间：**2026-11-10**
- 来源：旧机器 `E:\PicoKnowledge\`（`pico-cli knowledge pull` 拉下来的官方语料，6.1 版）
- 体积：**187.28 MB / 1290 个文件**
- 入库：❌ **gitignore**（`/docs/pico-cli-corpus/pico-sdk/`）；只有 `.pico-env.json` 入库

---

## 1. 这里有什么

| 路径 | 是什么 |
| --- | --- |
| `pico-sdk/6.1/agent-vault/spatial/documentation/` | 544 篇官方文档（Markdown，英文文件名、正文有中文版） |
| `pico-sdk/6.1/agent-vault/spatial/experience/` | 32 条官方经验 + 6 个索引（**最有用的一栏**：按现象找坑） |
| `pico-sdk/6.1/agent-vault/spatial/api-reference/` | 58 个包级 API 索引（纯签名 + KDOC 摘要） |
| `pico-sdk/6.1/agent-vault/spatial/sample-snippets/` | 31 个主题样例 |
| `pico-sdk/6.1/agent-vault/spatial/graphify-out/` | 知识图谱；`graph.json` 51 MB，**不要整份读** |
| `.pico-env.json` | `pico-cli` 的环境记录：`{"agentVaultWorkspace":"6.1/agent-vault/spatial","version":"6.1","platform":"spatial"}` |

> 这份语料与 [`../knowledge-base/`](../knowledge-base/VENDORED.md) 不是一回事：
> **这里是官方原文**，**那里是项目提炼过的结论**（带编号 C1–C48 与档位）。
> 引用时写"官方 6.1 · 文件名 · 小节"，不要只写"官方说"。

---

## 2. pico-cli 为什么需要 Junction

`pico-cli` 默认把语料写到 `%LOCALAPPDATA%\PICO\sdk`，`--projectRoot` 只决定
`.pico-env.json` 写哪、**不决定语料落盘位置**。所以旧机器的做法是
"实体放 E 盘 + 目录联接把默认路径指过去"，现在实体换成了本仓库这份。

**旧机器上已重指（2026-11-10，实测可读）**：

```powershell
cmd /c rmdir "C:\Users\<用户>\AppData\Local\PICO\sdk"
cmd /c mklink /J "C:\Users\<用户>\AppData\Local\PICO\sdk" "<仓库根>\docs\pico-cli-corpus\pico-sdk"
```

**新机器上照上面两条做一次**（Junction 不需要管理员权限）。验证：

```powershell
Test-Path "$env:LOCALAPPDATA\PICO\sdk\6.1\agent-vault\spatial\experience\index.md"   # 应为 True
```

> Junction 是 NTFS 目录联接：删仓库目录会让联接悬空；真要搬走先 `rmdir` 联接，别直接删目标。

---

## 3. 怎么更新语料

> **2026-11-14 状态**：CLI 已升到 **0.7.0**（全局安装）；语料本身**未重新拉取**，
> 仍是 `6.1`（`agent-vault` 6.1.2）。要更新就跑下面第一条（可以直接调，不必先 `setup`）。

```powershell
# 最新版
npx -y @picoxr/pico-cli@latest knowledge pull

# 指定版本（写到实体目录，因为联接指向仓库）
npx -y @picoxr/pico-cli@0.6.1 knowledge pull 6.1 --platform spatial `
  --projectRoot "<仓库根>\docs\pico-cli-corpus"
```

| 参数 | 作用 |
| --- | --- |
| `[version]` | 语料版本，如 `6.1`；不填取最新 |
| `--source auto\|internal\|cn\|global` | 下载源，默认 `auto` |
| `--platform spatial` | 语料平台（另有 `unity`） |
| `--projectRoot <path>` | 只决定 `.pico-env.json` 写哪，**不决定语料落盘位置** |

更新后必做：

1. 看 `6.1/agent-vault/spatial/experience/index.md` 有没有新条目（带 `last_verified`）。
2. 目录变了就同步 [`../knowledge-base/pico-spatial-runtime/04-official-experience.md`](../knowledge-base/pico-spatial-runtime/04-official-experience.md) 的分类计数。
3. 升到 6.2 时，`../knowledge-base/pico-spatial-runtime/00-index.md` §3 的版本表要改。

---

## 4. 检索（比逐个翻目录快）

```powershell
$V = "<仓库根>\docs\pico-cli-corpus\pico-sdk\6.1\agent-vault\spatial"

rg -l "WindowContainer" "$V\documentation"      # 按关键词找文档
rg -l "fillrate|overdraw" "$V\experience"       # 按现象找坑（最常用）
rg -n "fun loadSuspend" "$V\api-reference"      # 找某个 API 在哪个包
rg -n "MeshInstancesResource" "$V\sample-snippets"   # 找可抄的调用写法
```

---

## 5. 不要做

- ❌ 把 `pico-sdk/` 目录提交进 git（187 MB 外部素材；`.gitignore` 已拦）
- ❌ 手改官方语料正文（下一次 `knowledge pull` 就覆盖；要写结论去 `docs/knowledge-base/`）
- ❌ 把 `graph.json`（51 MB）读进上下文
- ❌ 拿语料当"某能力在 OS 6.1.x 上可用"的证据 —— 语料自述不管设备行为与版本兼容
- ❌ 在项目里 import 语料里的样例代码（是片段，不是可编译工程）
- ❌ 对着 `ANDROID_HOME=docs/emulator/pico-sdk` 跑 `pico-cli doctor`（那里只有 android-34，会误报缺 Platform 35）

# 关于这份知识库副本

- 快照时间：**2026-11-10**
- 来源：旧机器上的**跨项目共用**知识库 `E:\KnowledgeBase`（多项目共用，不属于本项目）
- 体积：**0.21 MB / 18 个 Markdown 文件**（已排除来源目录里的 `.tmp/` 临时解包物）
- 本副本**入库**（体积小、纯文本），其余大块头副本见 [`../emulator/README.md`](../emulator/README.md)

---

## 1. 为什么复制一份进仓库

本项目的规则原本要求"知识库统一放 `E:\KnowledgeBase`，项目里只留指针"。
2026-11-10 起这条口径改为：**读写路径 = 仓库内 `docs/knowledge-base/`**，原因是这个项目要
**整包拷到另一台电脑继续开发**，而新机器上不存在 `E:\KnowledgeBase`。
只留指针会让新机器上所有"见 KB C48"之类的引用变成死链。

代价（必须承认）：仓库与外部目录可能出现**两份不同步的正文**。对策见 §3。

---

## 2. 路径替换表（读旧文档时用它翻译）

副本正文是**原样快照**，里面出现的绝对路径是**当时那台机器**的事实，没有改。
在本仓库里，按这张表翻译：

| 副本里写的 | 本仓库的意思 |
| --- | --- |
| `E:\KnowledgeBase\...` | `docs/knowledge-base/...`（就是本副本自身） |
| `E:\AndroidDev\pico-sdk` | `docs/emulator/pico-sdk` |
| `E:\AndroidDev\avd` | `docs/emulator/avd` |
| `E:\PicoKnowledge\pico-sdk` | `docs/pico-cli-corpus/pico-sdk` |
| `C:\Users\<用户>\AppData\Local\PICO\sdk` | pico-cli 的默认语料路径（Junction，重指向后同上） |
| `E:\AndroidDev\sdk` | **没有随仓库携带**，新机器要自己装 Android SDK 35 |
| `E:\AndroidDev\android-studio` / `gradle-8.10.2` | **没有随仓库携带**，按 `docs/handover/portable-dev-environment.md` §4 装 |

可直接执行的命令以 [`docs/handover/portable-dev-environment.md`](../handover/portable-dev-environment.md) 为准，
不要直接抄副本里的 `E:\...` 命令。

---

## 3. 同步口径（避免两份正文打架）

| 方向 | 做法 |
| --- | --- |
| 本项目产出新结论 | **只写 `docs/knowledge-base/`**（规则文件 `shared-knowledge-base.mdc` 已改） |
| 需要给其它项目也拿到 | 手工把这几个文件拷回旧机器的 `E:\KnowledgeBase`（单向：仓库 → 外部） |
| 外部目录有了更新 | 手工拷进 `docs/knowledge-base/`，并更新本文件 §1 的"快照时间"与 `CHANGELOG.md` |
| 判断哪份有效 | **仓库内这份**。外部那份只是来源 |

`docs/knowledge-base/CHANGELOG.md` 里的历史行（日期 + 文件 + 变更）不需要改；
新行照旧追加，追加的就是仓库内这份。

---

## 4. 不要做

- ❌ 在 `docs/` 的**其它位置**再抄一份知识库正文（`docs/knowledge-base/` 自身除外）
- ❌ 直接编辑 `docs/knowledge-base/` 里被标注为"官方语料"的内容 —— 那是
  [`../pico-cli-corpus/`](../pico-cli-corpus/README.md)，由 `pico-cli knowledge pull` 生成，改了下一次就被覆盖
- ❌ 把 `.tmp/` 之类的解包残留拷进来（本次已排除）
- ❌ 写入密钥、令牌、账号、完整 IP

# BUG-0285：跑一次索引生成器，整份文件在 `git diff` 里变成"全改"

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-05 |
| 最后更新 | 2026-12-06 |
| 状态 | 已修复 |
| 复现次数 | 1（Windows 上必现） |
| 影响模块 | `tools/index`（仓库工具，非运行时） |
| 回归锁 | 无单测；判据 = 生成/编辑后用 `git ls-files --eol` 看 `i/lf w/lf`，且 `--check` 对 CRLF 输出 `[warn]` |
| 相关文档 | [`handover/handoff-2026-12-05-intergalactic-void-coordinate.md`](../handover/handoff-2026-12-05-intergalactic-void-coordinate.md) §4；`handover/portable-dev-environment.md` §4.4（换行约定） |

## 1. 现象（关键词优先）

> **开发者原话**（交接时的自查）：「`git diff` 里 `PortholeEditorHost.kt` 改了 2.8 万行，但我只加了几个方法。」

| 关键词 | 说明 |
| --- | --- |
| `w/crlf` / `w/mixed` | `git ls-files --eol` 的读数，最直接的判据 |
| 整份文件全改 / 假改动 / diff 几万行 | 实际只有几十行真改动时的观感 |
| `eol=lf` / `.gitattributes` | 仓库约定；违反它的写法就是根因来源 |
| `symbols.json 226234 ++++----` | 索引生成后的典型读数 |
| CRLF / `\r\n` / 0x0D | 同义词，便于检索 |

**可观察的行为**：

- 跑 `python tools/index/build_index.py` 后 `git diff --stat` 显示 `docs/index/symbols.json` 二十余万行、
  `docs/index/files.md` 上千行发生变化，而实际只新增了几条。
- `git ls-files --eol -- docs/index/files.md` 报 `i/lf w/crlf`：索引里是 LF、工作区是 CRLF。
- 同一个症状也会出现在**被编辑工具整份改写的 `.kt`** 上（本轮 `PortholeEditorHost.kt` 25 463 行、
  `FlightSession.kt` 3 283 行全变 CRLF）。

**不成立的行为**（用来排除误解）：

- **不是索引内容过期**：`--check` 通过，解析出的符号结构与源码一致。
- **不是 git 配置错**：`core.autocrlf=false`，`.gitattributes` 钉 `* text=auto eol=lf`。
- **不是文件被改坏**：去掉 `0x0D` 后逐行内容与之前一致。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | Windows 10 + Python 3.12 + 本仓库（`.gitattributes` 钉 LF） |
| 前置 | 无 |
| 步骤 | 1. `python tools/index/build_index.py` 2. `git ls-files --eol -- docs/index/files.md docs/index/symbols.json docs/index/symbols.md` |
| 触发概率 | 必现（Windows 上每次生成） |

## 3. 根因

**一句话**：`Path.write_text(...)` 在 Windows 上默认把 `\n` 翻成 `\r\n`，而仓库约定是 LF。

- 根因 A（`tools/index/build_index.py` · `write_symbols` / `seed_or_validate_files`）：
  三处 `write_text` 都没传 `newline=`，Windows 用 `os.linesep` 写出 ⇒ 整份文件 CRLF。
- 根因 B（编辑工具侧，独立来源）：整份文件被重写时也带 CRLF，违反同一条约定。

**为什么以前没发现**：`--check` 只比对解析后的 JSON 结构、不比对字节，"通过"掩盖了换行差异；
`handover/portable-dev-environment.md` 只记了"工作区有 89 个 CRLF 文件"这个现象，没定位到生成器。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 三处 `write_text` 显式 `newline="\n"`（`symbols.json` / `symbols.md` / `files.md`） | `tools/index/build_index.py` |
| 2 | `--check` 增加 `warn_crlf_index_files()`：索引文件含 CRLF 时打 `[warn]`（不判失败，内容正确性仍由 `validate_symbols` 管） | 同上 |
| 3 | 已污染的工作区文件按字节删 `0x0D` 归一化 | `docs/index/*`、`FlightSession.kt`、`PortholeEditorHost.kt`、`WarpTargeting.kt`、`BUG-0198` |

**不变式**（写成可断言的形式）：

> 仓库内任何由脚本或 agent 写出的文本文件，在 Windows 上 `git ls-files --eol` 必须是 `i/lf w/lf`；
> 生成索引后 `git diff --stat` 的行数必须与"真正改的条目数"同量级。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 生成后 `git ls-files --eol` | `files.md` / `symbols.md` / `symbols.json` 三行都是 `i/lf w/lf` | — |
| `python tools/index/build_index.py --check` | 退出码 0，无 CRLF 告警 | — |
| 负向注入：往 `files.md` 末尾追加一个 `\r\n` 再 `--check` | 打出 `[warn] docs\index\files.md 含 CRLF（仓库约定 LF）…`，恢复后告警消失 | — |
| 归一化后 `git diff` | 三个 `.kt` 的改动行数从 28 368 回到真实规模（`WarpTargeting.kt` 34 行 / `FlightSession.kt` 155 行） | — |

**未验证的部分**：编辑工具侧（agent 的整份重写）没有自动检测，仍靠 `git ls-files --eol` 自查。

## 6. 复测清单（每次跑索引后）

```powershell
python tools/index/build_index.py --check
git ls-files --eol -- docs/index/files.md docs/index/symbols.md docs/index/symbols.json
```

判据：`--check` 退出码 0 且没有 `含 CRLF` 告警；三行 eol 读数都是 `i/lf w/lf`。

## 7. 踩坑教训

1. **`--check` 通过 ≠ 文件没被写坏**：它比结构不比字节，换行符这类"噪声缺陷"它天生看不见。
2. **看到 `git diff` 几千行先查换行符**，不要先怀疑"索引过期"去重生成 —— 重生成会再污染一次。
3. Windows 上写仓库内文本一律显式 `newline="\n"`（或按字节写），`write_text` 的默认值不安全。
4. 交接/整理时顺手把这类噪声清掉，比留给下一次会话"猜哪几百行是真的"便宜得多。

**如果只能留一句**：Windows 上写文本必须显式 LF，否则"通过"的校验只会把噪声留给你下一次 `diff`。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-05 | 本机（Windows + Python 3.12） | 跑索引生成器 / 编辑工具整份改写 `.kt` | —（首次） | — |

## 9. 未决 / 边界

- **编辑工具侧**（agent 的 `Write` / 整份重写）不在本修复范围内；是否在 `--check` 里顺带扫
  `app/src/**/*.kt` 的换行符（会误报存量 CRLF 文件）未定。

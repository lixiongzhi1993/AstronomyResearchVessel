# 项目索引

> 目的：**在不知道名字的情况下找到代码**。
> 索引的每一行都带**关键词探针** —— 一组"想找它时可能想得起来"的词（中英文都有）。
> 它不是文档，不解释设计；它只回答「这个功能 / 类 / 函数在哪个文件的第几行」。

## 1. 文件夹里有什么

| 文件 | 谁维护 | 内容 |
| --- | --- | --- |
| [`modules.md`](modules.md) | **人** | 14 个代码模块 + 15 条跨包功能链路：职责、探针、主路径、边界约定 |
| [`files.md`](files.md) | **人**（脚本可播种） | 每个 `.kt` 一行：语义探针 + 一句话职责 |
| [`symbols.md`](symbols.md) | **脚本** | 每个类 / 函数 / 顶层常量：行号 + 探针 + KDoc 第一句 |
| [`symbols.json`](symbols.json) | **脚本** | 同上，机器可读（校验与差分用） |
| `../../tools/index/build_index.py` | 脚本 | 生成 + 校验全部索引 |

统计口径（2026-11-01 生成时）：150 个源文件 · 1536 条声明 · 14 个模块。

## 2. 怎么用

### 找"某个功能"

1. 先看 `modules.md` 第 2 节「功能模块」，找到主路径；
2. 到 `files.md` 确认文件职责；
3. 到 `symbols.md` 找具体函数行号。

### 只知道一个词

```powershell
# 探针都在 markdown 里，直接搜（中文也行）
rg "速度感" docs/index
rg "抖动" docs/index
rg "capture|捕获锥" docs/index

# 只想要行号，不想要说明
rg -o "\| .*(抖动).*" docs/index/symbols.md
```

### 找"这个文件里有什么"

```powershell
rg -A 40 "### \`AccelerationModel.kt\`" docs/index/symbols.md
```

## 3. 探针是什么、怎么来的

一条探针 = **能被搜到的词**，不是一句话描述。三类来源：

| 来源 | 例子 | 谁来写 |
| --- | --- | --- |
| 模块 / 文件级语义探针 | `抖动 · 幅频 · 启停 · 换挡 · 降落` | **人**（想不起来的时候真的会去搜的词） |
| 声明名拆词 | `rampToward` → `ramp` `toward` | 脚本 |
| KDoc 里的加粗短语与名词片段 | `**加速度上限**` → `加速度上限` | 脚本 |

**人只写模块与文件级**。函数级手写一千条必然漂移，脚本每次从 KDoc 重新抽，
所以改代码后重跑一次就自动跟上。这也是本项目「注释即索引」的落点：
`coding-standards.mdc` 要求每条声明都有 KDoc，索引才有东西可抽。

### KDoc 与索引的关系（写代码时注意）

- 加粗（`**…**`）= 高优先级探针：把"这句话的关键概念"加粗，索引就抓它；
- 第一句 = 索引里的摘要：写成"它是什么"，不要写成"把 a 赋给 b"；
- 没有 KDoc 的声明也能进索引（名字拆词兜底），但探针质量明显更差 —— 这就是要求注释的现实理由。

## 4. 维护（这是规则的执行点）

```powershell
python tools/index/build_index.py           # 改完代码：重生成 symbols.md / symbols.json
python tools/index/build_index.py --check   # 提交 / 交接前：校验四条
python tools/index/build_index.py --seed    # 新增文件后：先把 files.md 的空行补上（探针是待填占位）
```

`--check` 的四条判据：

1. `symbols.json` 与源码一致（不同 = 改了代码没重生成）；
2. `files.md` 覆盖全部 `.kt`，且探针列不是 `TODO`；
3. `modules.md` 覆盖全部一级包；
4. 每条声明至少有一个探针。

新增 / 删除 / 改名**函数、类、功能模块、文件**时，按
[`../../.cursor/rules/maintain-index.mdc`](../../.cursor/rules/maintain-index.mdc) 记账，
在会话最后一步执行 [`../../.cursor/skills/maintain-index/SKILL.md`](../../.cursor/skills/maintain-index/SKILL.md)。

## 5. 为什么不把探针写进每个源文件

考虑过在每条声明上加 `@probe` 注释行，否决，原因三条：

1. **数量**：1500+ 条声明，手写必漂移，脚本写等于把索引复制进源码，两处都得同步；
2. **可读性**：函数 KDoc 会被探针行淹没，与 `coding-standards.mdc`
   「注释写为什么」直接冲突；
3. **可校验性**：markdown 索引能被 `--check` 四条判据卡住；源码里的注释行没有等价校验。

所以：**源码里靠 KDoc（本来就强制要有），探针集中到本目录，由脚本保证不漂移。**

## 6. 不要做

- ❌ 手改 `symbols.md` / `symbols.json`（下次生成就没了）
- ❌ 改了代码不重跑脚本就提交（`--check` 会失败）
- ❌ 新增一级包不加 `modules.md` 行
- ❌ 把设计正文抄进索引（权威在 `docs/design/`、`docs/architecture/`）

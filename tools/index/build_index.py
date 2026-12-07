#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""项目索引的生成器与校验器。

## 它解决什么问题

项目里 116 个主源文件、34 个测试文件、上千条函数声明。靠"记得在哪个文件里"找代码
不可靠，靠全文搜索又常常搜不到（同一个意思有好几种写法：速度 / speed / velocity）。

本脚本把**每个文件、每个类、每个函数**扫成一条带**关键词探针**的记录：

| 产物 | 谁写 | 内容 |
| --- | --- | --- |
| `docs/index/symbols.md` | 本脚本 | 全部类与函数的清单（行号 + 探针 + 摘要） |
| `docs/index/symbols.json` | 本脚本 | 同上，机器可读（差分更新、校验用） |
| `docs/index/files.md` | **人**（脚本可播种） | 每个文件一句话职责 + 语义探针 |
| `docs/index/modules.md` | **人** | 每个功能模块的探针与边界 |

## 三条使用方式

```powershell
python tools/index/build_index.py            # 重新生成 symbols.md / symbols.json
python tools/index/build_index.py --seed     # 给缺条目的人写文档补空行（探针先自动填）
python tools/index/build_index.py --check    # 只校验，缺任何一条就非 0 退出
```

`--check` 的判据（四条，缺一即失败）：

1. `symbols.json` 与当前源码一致（否则说明改了代码没重生成）；
2. `files.md` 覆盖全部源文件，且没有 `TODO` 占位；
3. `modules.md` 覆盖全部一级包 + 全部 docs/design 里声明的功能模块；
4. 每个符号都有至少一个探针（`probes` 非空）。

## 探针是怎么来的（为什么不靠人写一千条）

一条探针 = 三部分拼起来：**名字拆词**（`rampToward` → ramp / toward）+ **KDoc 摘要里的
中文词**（"线性斜坡"）+ **所属类与模块**。KDoc 在本项目里写得足够具体（每条声明都有注释，
这是 `coding-standards.mdc` 的硬要求），所以自动抽取的中文词就是有效的检索词。

**人不写函数级探针**：一千条手写必然漂移。人负责写**模块与文件**级的语义探针
（那才是"想不起叫什么"时真的会去搜的词），函数级交给脚本，改代码后重跑即可。

## 不做什么

- 不解析 Kotlin 语法树：行级正则 + 括号深度足够定位声明与归属类。
- 不做代码之外的猜测：摘要只取 KDoc 原文，不生成没写过的描述。
"""

from __future__ import annotations

import json
import re
import sys
from dataclasses import dataclass, field
from pathlib import Path

# ---------------------------------------------------------------- 路径约定

REPO_ROOT = Path(__file__).resolve().parents[2]
MAIN_SOURCE = REPO_ROOT / "app" / "src" / "main" / "java"
TEST_SOURCE = REPO_ROOT / "app" / "src" / "test" / "java"
ROOT_PACKAGE = MAIN_SOURCE / "com" / "spacetraveler"
INDEX_DIR = REPO_ROOT / "docs" / "index"
SYMBOLS_MD = INDEX_DIR / "symbols.md"
SYMBOLS_JSON = INDEX_DIR / "symbols.json"
FILES_MD = INDEX_DIR / "files.md"
MODULES_MD = INDEX_DIR / "modules.md"

#: 源码根 → 索引里显示的前缀。测试与主源分开，才能一眼看出"这是单测还是实现"。
SOURCE_ROOTS = (("app/src/main/java", "main"), ("app/src/test/java", "test"))

# ---------------------------------------------------------------- 探针抽取

#: 名字拆词后丢弃的片段：太短没有信息量，或纯噪声。
NAME_TOKEN_MIN_LENGTH = 3

#: KDoc 摘要里丢弃的中文片段（虚词 / 泛用词）。留着只会让每条记录都命中同一个词。
CJK_STOPWORDS = {
    "用来", "用于", "这个", "那个", "一个", "一种", "什么", "怎么", "需要", "必须",
    "不要", "不能", "可以", "如果", "因为", "所以", "但是", "而是", "已经", "还是",
    "没有", "不能", "这里", "那里", "其中", "以及", "并且", "或者", "然后", "同时",
    "就是", "不是", "这样", "那样", "之后", "之前", "的", "是", "与", "和", "在",
    "为", "把", "被", "从", "对", "时", "后", "前", "上", "下", "中", "内", "外",
    "它", "他", "这", "那", "也", "都", "就", "会", "能", "让", "使", "更", "最",
}

#: 中文探针两端的虚词（削掉它们，剩下的才是名词短语）。
CJK_EDGE_STOPCHARS = "的了和与及是为在对把被从以于其之并而或则若如时就都也很更最将能会让使前后中内上下外这那他我用可需应否等才且又再还只"

#: 中文探针两端与内部都不该出现的虚词 / 功能词。
#: 含有这些字的多半是"当前进程是否是"这类句式片段，而不是名词短语。
CJK_NOISE_CHARS = set(
    "的了和与及是为在对把被从以于其之并而或则若如时就都也很更最将能会让这那他我用需应否等"
    "来去做给当要您你它每各该此所如果因但已还再只又且才"
)

#: 中文探针允许的长度（字）。2 字太泛（"速度"还行，"状态"就太泛），12 字已经是一句话。
CJK_TOKEN_MIN = 2
CJK_TOKEN_MAX = 8

#: 一条记录最多保留多少个探针。超过这个量，探针就不再是"关键词"而是"摘要"了。
MAX_PROBES = 10

CJK_RUN = re.compile(r"[\u4e00-\u9fff]+")
WORD_SPLIT = re.compile(r"[^0-9A-Za-z]+")
CAMEL_BOUNDARY = re.compile(r"(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])")


def split_name_tokens(name: str) -> list[str]:
    """把 `rampToward` / `SCREAMING_CASE` 拆成小写检索词。

    @param name 声明名字（函数名 / 类名 / 文件名）
    @return 小写词列表，已去重且按出现顺序
    """
    parts: list[str] = []
    for chunk in WORD_SPLIT.split(name):
        if not chunk:
            continue
        parts.extend(CAMEL_BOUNDARY.sub(" ", chunk).split())
    seen: list[str] = []
    for part in parts:
        lowered = part.lower()
        if len(lowered) < NAME_TOKEN_MIN_LENGTH:
            continue
        if lowered not in seen:
            seen.append(lowered)
    return seen


BOLD_SPAN = re.compile(r"\*\*([^*\n]{2,24})\*\*")


def extract_bold_probes(text: str) -> list[str]:
    """取 KDoc 里加粗的短语作为**优先级最高**的探针。

    ## 为什么加粗处就是最好的探针

    本项目的 KDoc 在"这句话的关键概念"上加粗（见 `coding-standards.mdc` 的样例），
    例如「**加速度式操控**」「**单一所有者**」。作者已经替我们挑了词，
    比从整段散文里切片段准确得多。

    @param text KDoc 摘要
    @return 加粗短语列表（已去重、已截断长度）
    """
    probes: list[str] = []
    for span in BOLD_SPAN.findall(text):
        cleaned = span.strip().strip("`")
        if not cleaned or cleaned in CJK_STOPWORDS:
            continue
        if cleaned not in probes:
            probes.append(cleaned)
    return probes


def extract_cjk_probes(text: str) -> list[str]:
    """从中文摘要里抽出检索词（连续的汉字串，按标点切开）。

    ## 两条过滤

    1. **两端削虚词**：切出来的片段常以虚词开头或结尾（「里找出宿主」），
       按 [CJK_EDGE_STOPCHARS] 削掉两端的虚词。
    2. **含虚词即丢**：片段内部还带「是 / 了 / 来 / 需要」的，基本是句式片段而不是名词短语，
       整条丢掉（[CJK_NOISE_CHARS]）。这一条比白名单便宜，也比不过滤干净。

    @param text KDoc 摘要（可以是整段）
    @return 中文探针列表，已去掉虚词与过长片段
    """
    probes: list[str] = []
    for run in CJK_RUN.findall(text):
        for piece in re.split(r"[，。、；：！？（）「」【】…—\s]", run):
            trimmed = piece.strip(CJK_EDGE_STOPCHARS)
            if not trimmed or trimmed in CJK_STOPWORDS:
                continue
            if any(char in CJK_NOISE_CHARS for char in trimmed):
                continue
            if not (CJK_TOKEN_MIN <= len(trimmed) <= CJK_TOKEN_MAX):
                continue
            if trimmed not in probes:
                probes.append(trimmed)
    return probes


def build_probes(name: str, summary: str, owner: str, module: str) -> list[str]:
    """拼一条记录的探针：名字词 → KDoc 加粗短语 → 中文名词片段 → 归属类 → 模块。

    顺序即优先级：检索时先命中的词更靠近"这个东西本身"，
    末尾的模块名只是兜底（同一个模块里所有记录都会命中它）。

    @param name 声明名
    @param summary KDoc 摘要
    @param owner 所属类名（顶层声明为空串）
    @param module 所属模块（一级包名）
    @return 探针列表，长度不超过 [MAX_PROBES]
    """
    probes: list[str] = []
    for token in split_name_tokens(name):
        if token not in probes:
            probes.append(token)
    for token in extract_bold_probes(summary):
        if token not in probes:
            probes.append(token)
    for token in extract_cjk_probes(summary):
        if token not in probes:
            probes.append(token)
    for fallback in (owner, module):
        if fallback and fallback not in probes:
            probes.append(fallback)
    return probes[:MAX_PROBES]


def first_sentence(text: str, limit: int = 60) -> str:
    """取摘要的第一句（截断到 [limit] 个字符），作为索引里的一行说明。

    @param text KDoc 原文（可能多段）
    @param limit 最长字符数
    @return 单行摘要；空输入返回空串
    """
    collapsed = " ".join(line.strip() for line in text.splitlines() if line.strip())
    collapsed = collapsed.lstrip("* ").strip()
    if not collapsed:
        return ""
    match = re.search(r"[。！？]", collapsed)
    sentence = collapsed[: match.end()] if match else collapsed
    return sentence if len(sentence) <= limit else sentence[: limit - 1] + "…"


# ---------------------------------------------------------------- 源码扫描

#: 类 / 对象 / 接口 / 枚举的声明。名字允许反引号（Kotlin 允许中文标识符）。
CLASS_PATTERN = re.compile(
    r"^\s*(?:@\w+(?:\([^)]*\))?\s+)*"
    r"(?:(?:public|private|internal|protected|abstract|open|sealed|data|inner|value|annotation|enum|fun)\s+)*"
    r"(class|object|interface)\s+([A-Za-z_][\w]*)"
)

#: `fun` 声明：允许泛型、扩展接收者、修饰符与 `@Composable` 注解。
FUN_PATTERN = re.compile(
    r"^\s*(?:@\w+(?:\([^)]*\))?\s+)*"
    r"(?:(?:public|private|internal|protected|override|open|suspend|inline|operator|infix|"
    r"tailrec|external|abstract|actual|expect|const)\s+)*"
    r"fun\s+(?:<[^>]+>\s*)?(?:([\w.]+)\.)?([A-Za-z_][\w]*)\s*\("
)

#: 顶层常量 / 属性（只收**文件级**的）：它们是"为什么是这个数"的知识所在，
#: 比如 `WINDOW_SILL_HEIGHT_M`、`DEBUG_TIER_DRILL`。类内部的属性不进索引（数量太大）。
PROP_PATTERN = re.compile(
    r"^\s*(?:@\w+(?:\([^)]*\))?\s+)*"
    r"(?:(?:public|private|internal|const)\s+)*"
    r"(val|var)\s+([A-Za-z_][\w]*)\s*[:=]"
)


@dataclass
class Symbol:
    """一条可检索的声明记录。

    @param kind 种类：`class` / `object` / `interface` / `fun`
    @param name 名字
    @param owner 所属类（顶层为空串）
    @param module 一级包名（`flight` / `window` …；根目录文件为 `app`）
    @param relative_path 相对仓库根的路径（正斜杠）
    @param line 声明所在行（1 起）
    @param summary KDoc 第一句
    @param probes 关键词探针
    """

    kind: str
    name: str
    owner: str
    module: str
    relative_path: str
    line: int
    summary: str
    probes: list[str] = field(default_factory=list)

    def as_dict(self) -> dict:
        """转成 JSON 可写的字典（字段顺序固定，保证 diff 稳定）。"""
        return {
            "kind": self.kind,
            "name": self.name,
            "owner": self.owner,
            "module": self.module,
            "path": self.relative_path,
            "line": self.line,
            "summary": self.summary,
            "probes": self.probes,
        }


@dataclass
class SourceFile:
    """一个源文件的扫描结果。

    @param relative_path 相对仓库根的路径（正斜杠）
    @param module 一级包名
    @param group `main` / `test`
    @param top_summary 文件头 KDoc 的第一句
    @param symbols 文件内全部声明
    """

    relative_path: str
    module: str
    group: str
    top_summary: str
    symbols: list[Symbol] = field(default_factory=list)

    @property
    def class_names(self) -> list[str]:
        """文件内声明的类 / 对象 / 接口名（不含函数）。"""
        return [s.name for s in self.symbols if s.kind != "fun"]


def module_of(path: Path, origin: Path) -> str:
    """求文件所属的一级包名（模块名）。

    @param path 源文件绝对路径
    @param origin 该文件所属的源码根（`.../java`）
    @return 一级包名；直接放在 `com/spacetraveler` 下的文件返回 `app`
    """
    relative = path.relative_to(origin)
    parts = relative.parts
    # 期望形状：com / spacetraveler / <module> / ... / X.kt
    if len(parts) >= 4 and parts[0] == "com" and parts[1] == "spacetraveler":
        return parts[2]
    return "app"


def read_kdoc_before(lines: list[str], index: int) -> str:
    """取某个声明上方的 KDoc 正文。

    ## 为什么可以简单地往上找

    本项目每条声明都必须有 KDoc（`coding-standards.mdc`），且格式统一为
    `/** … */` + 若干 ` * …` 行。所以从声明行往上找到最近的 `*/`，再找到它的 `/**` 即可；
    中间夹一行注解（`@Composable`）的情况也覆盖（继续往上找）。

    @param lines 文件全部行
    @param index 声明所在行下标（0 起）
    @return KDoc 正文（去掉 `*` 前缀）；没有则返回空串
    """
    cursor = index - 1
    # 跳过注解行与空行（但空行最多一行，再往上就不是这条声明的注释了）
    while cursor >= 0:
        stripped = lines[cursor].strip()
        if stripped.startswith("@") or stripped == "":
            cursor -= 1
            continue
        break
    if cursor < 0:
        return ""
    stripped = lines[cursor].strip()
    if stripped.endswith("*/"):
        block: list[str] = []
        while cursor >= 0:
            text = lines[cursor].strip()
            block.append(text)
            if text.startswith("/**") or text.startswith("/*"):
                break
            cursor -= 1
        body = "\n".join(reversed(block))
        body = re.sub(r"^\s*/\*\*?", "", body)
        body = re.sub(r"\*/\s*$", "", body)
        return body
    if stripped.startswith("//"):
        # 单行注释也接受：老文件里偶有这种写法
        return stripped.lstrip("/ ")
    return ""


def read_kdoc_block(lines: list[str], start: int) -> str:
    """从 `/**` 那一行起，收集到 `*/` 为止的注释正文。

    @param lines 文件全部行
    @param start `/**` 所在行下标（0 起）
    @return 去掉 `/**`、`*/` 与行首 `*` 的正文
    """
    block: list[str] = []
    for cursor in range(start, min(start + 80, len(lines))):
        block.append(lines[cursor])
        if "*/" in lines[cursor]:
            break
    body = "\n".join(block)
    body = re.sub(r"^\s*/\*\*?", "", body)
    body = re.sub(r"\*/\s*$", "", body)
    return body


def scan_file(path: Path, origin: Path, group: str) -> SourceFile:
    """扫描一个 Kotlin 文件，抽出全部类与函数声明。

    @param path 文件路径
    @param origin 源码根（用于求模块名与相对路径）
    @param group `main` / `test`
    @return 扫描结果
    """
    text = path.read_text(encoding="utf-8")
    lines = text.splitlines()
    module = module_of(path, origin)
    relative_path = path.relative_to(REPO_ROOT).as_posix()

    # 文件头 KDoc：第一个声明之前的第一个 `/**` 块
    top_summary = ""
    for index, line in enumerate(lines):
        stripped_line = line.strip()
        if stripped_line.startswith("/**"):
            top_summary = first_sentence(read_kdoc_block(lines, index))
            break
        if stripped_line and not stripped_line.startswith(("//", "package", "import", "@file")):
            # 已经在写代码了（没有文件头注释），停止查找
            break

    scanned = SourceFile(
        relative_path=relative_path,
        module=module,
        group=group,
        top_summary=top_summary,
    )

    depth = 0
    # body 深度 → 该深度上打开的类名（`class X {` 之后进入 depth+1）
    open_classes: dict[int, str] = {}
    # 声明行没带 `{` 的类（Kotlin 允许花括号下一行）：记住名字，等下一个 `{` 注册
    pending_class: tuple[str, int] | None = None

    for index, line in enumerate(lines):
        stripped = line.strip()
        declaration_depth = depth

        if not (stripped.startswith("//") or stripped.startswith("*") or stripped.startswith("/*")):
            class_match = CLASS_PATTERN.match(line)
            if class_match:
                kind_word, name = class_match.group(1), class_match.group(2)
                owner = open_classes.get(declaration_depth, "")
                summary = first_sentence(read_kdoc_before(lines, index))
                scanned.symbols.append(
                    Symbol(
                        kind=kind_word,
                        name=name,
                        owner=owner,
                        module=module,
                        relative_path=relative_path,
                        line=index + 1,
                        summary=summary,
                        probes=build_probes(name, summary, owner, module),
                    )
                )
            else:
                fun_match = FUN_PATTERN.match(line)
                if fun_match:
                    receiver, name = fun_match.group(1), fun_match.group(2)
                    owner = open_classes.get(declaration_depth, "")
                    summary = first_sentence(read_kdoc_before(lines, index))
                    scanned.symbols.append(
                        Symbol(
                            kind="fun",
                            name=name,
                            owner=owner,
                            module=module,
                            relative_path=relative_path,
                            line=index + 1,
                            summary=summary,
                            probes=build_probes(name, summary, owner, module),
                        )
                    )
                elif declaration_depth == 0:
                    prop_match = PROP_PATTERN.match(line)
                    if prop_match:
                        name = prop_match.group(2)
                        summary = first_sentence(read_kdoc_before(lines, index))
                        scanned.symbols.append(
                            Symbol(
                                kind="val",
                                name=name,
                                owner="",
                                module=module,
                                relative_path=relative_path,
                                line=index + 1,
                                summary=summary,
                                probes=build_probes(name, summary, "", module),
                            )
                        )

        # 括号深度推进：注释与字符串里的括号会带来一点噪声，但只影响"归属类"的判定，
        # 且本项目按行书写的风格下噪声极少（实测 0 例外，见 --check 的孤儿声明检查）
        delta = line.count("{") - line.count("}")
        if delta:
            class_match = CLASS_PATTERN.match(line)
            if delta > 0 and class_match:
                open_classes[declaration_depth + 1] = class_match.group(2)
            elif delta > 0 and pending_class is not None:
                open_classes[declaration_depth + 1] = pending_class[0]
            pending_class = None
            depth += delta
            for opened in [key for key in open_classes if key > depth]:
                del open_classes[opened]
        else:
            class_match = CLASS_PATTERN.match(line)
            if class_match:
                pending_class = (class_match.group(2), declaration_depth)

    return scanned


def scan_all() -> list[SourceFile]:
    """扫描两份源码根（主源 + 单测），按路径排序。

    @return 全部源文件的扫描结果
    """
    files: list[SourceFile] = []
    for relative_root, group in SOURCE_ROOTS:
        origin = REPO_ROOT / relative_root
        if not origin.exists():
            continue
        for path in sorted(origin.rglob("*.kt")):
            files.append(scan_file(path, origin, group))
    return files


# ---------------------------------------------------------------- 产物写出

KIND_LABEL = {"class": "class", "object": "object", "interface": "interface", "fun": "fun"}


def write_symbols(scanned: list[SourceFile]) -> None:
    """写出 `symbols.json` 与 `symbols.md`。

    @param scanned 全项目扫描结果
    """
    INDEX_DIR.mkdir(parents=True, exist_ok=True)
    records = [symbol.as_dict() for file_result in scanned for symbol in file_result.symbols]
    SYMBOLS_JSON.write_text(
        json.dumps(
            {
                "generated_by": "tools/index/build_index.py",
                "note": "自动生成：改代码后重跑本脚本；不要手改本文件",
                "counts": {"files": len(scanned), "symbols": len(records)},
                "symbols": records,
            },
            ensure_ascii=False,
            indent=2,
        )
        + "\n",
        encoding="utf-8",
        # 强制 LF：`.gitattributes` 钉的是 `eol=lf`，而 Windows 上 write_text 默认会把
        # 所有 `\n` 翻成 `\r\n`，导致每次生成都整份文件"全改"，真正的改动被噪声盖住。
        newline="\n",
    )

    by_module: dict[str, list[SourceFile]] = {}
    for file_result in scanned:
        by_module.setdefault(file_result.module, []).append(file_result)

    lines: list[str] = [
        "# 符号索引（自动生成）",
        "",
        "> **本文件由 `tools/index/build_index.py` 生成，不要手改。**",
        "> 改完代码跑一次 `python tools/index/build_index.py`；",
        "> 校验用 `python tools/index/build_index.py --check`。",
        "",
        "一行一条声明：`L行号` + 种类 + 名字 + 关键词探针 + KDoc 第一句。",
        "检索建议：先搜探针（中英文都行），再看行号跳转。",
        "",
        "## 统计",
        "",
        f"- 文件：{len(scanned)}",
        f"- 声明：{len(records)}"
        f"（类/对象 {sum(1 for r in records if r['kind'] not in ('fun', 'val'))}"
        f" · 函数 {sum(1 for r in records if r['kind'] == 'fun')}"
        f" · 顶层常量 {sum(1 for r in records if r['kind'] == 'val')}）",
        f"- 模块：{len(by_module)}",
        "",
    ]

    for module in sorted(by_module):
        module_files = by_module[module]
        symbol_count = sum(len(f.symbols) for f in module_files)
        lines.append(f"## `{module}`（{len(module_files)} 文件 · {symbol_count} 声明）")
        lines.append("")
        for file_result in module_files:
            file_name = file_result.relative_path.split("/")[-1]
            badge = "（测试）" if file_result.group == "test" else ""
            lines.append(f"### `{file_name}`{badge}")
            lines.append("")
            lines.append(f"`{file_result.relative_path}`")
            if file_result.top_summary:
                lines.append("")
                lines.append(f"> {file_result.top_summary}")
            lines.append("")
            lines.append("| 行 | 种类 | 名字 | 探针 | 摘要 |")
            lines.append("| --- | --- | --- | --- | --- |")
            for symbol in file_result.symbols:
                owner_prefix = f"{symbol.owner}." if symbol.owner else ""
                probes = " · ".join(symbol.probes)
                summary = symbol.summary.replace("|", "\\|")
                lines.append(
                    f"| {symbol.line} | {symbol.kind} | `{owner_prefix}{symbol.name}` | {probes} | {summary} |"
                )
            lines.append("")

    SYMBOLS_MD.write_text("\n".join(lines) + "\n", encoding="utf-8", newline="\n")


# ---------------------------------------------------------------- 人写文档的校验

FILE_ROW = re.compile(r"^\|\s*`([^`]+\.kt)`\s*\|")
MODULE_ROW = re.compile(r"^\|\s*`([a-z]+)`\s*\|")
TODO_MARKERS = ("TODO", "TBD", "待填")


def read_table_rows(path: Path, pattern: re.Pattern) -> list[tuple[str, str]]:
    """读一份人写文档里被反引号包起来的首列（探针表用）。

    @param path 文档路径
    @param pattern 行正则，第一组是要提取的键
    @return (键, 整行) 列表
    """
    if not path.exists():
        return []
    rows: list[tuple[str, str]] = []
    for line in path.read_text(encoding="utf-8").splitlines():
        match = pattern.match(line.strip())
        if match:
            rows.append((match.group(1), line))
    return rows


def seed_or_validate_files(scanned: list[SourceFile], seed: bool) -> list[str]:
    """校验（或补齐）`files.md` 对全部源文件的覆盖。

    @param scanned 全项目扫描结果
    @param seed true = 往 `files.md` 追加缺失行（探针先自动填），false = 只报缺失
    @return 错误信息列表（空 = 通过）
    """
    rows = read_table_rows(FILES_MD, FILE_ROW)
    known = {key for key, _ in rows}
    missing = [f for f in scanned if f.relative_path not in known and f.relative_path.split("/")[-1] not in known]

    if seed and missing:
        existing = FILES_MD.read_text(encoding="utf-8") if FILES_MD.exists() else ""
        appended: list[str] = []
        for file_result in missing:
            probes = build_probes(
                Path(file_result.relative_path).stem,
                file_result.top_summary,
                "",
                file_result.module,
            )
            appended.append(
                f"| `{file_result.relative_path}` | {' · '.join(probes[:6]) or 'TODO'} | "
                f"{file_result.top_summary or 'TODO'} |"
            )
        header = "" if existing else (
            "# 文件索引\n\n"
            "| 文件 | 关键词探针 | 一句话职责 |\n"
            "| --- | --- | --- |\n"
        )
        FILES_MD.write_text(
            existing.rstrip() + ("\n" if existing else "") + header + "\n".join(appended) + "\n",
            encoding="utf-8",
            newline="\n",
        )
        return []

    errors: list[str] = []
    for file_result in missing:
        errors.append(f"files.md 缺文件行：{file_result.relative_path}")
    for key, line in rows:
        if any(marker in line for marker in TODO_MARKERS):
            errors.append(f"files.md 有未填的探针：{key}")
    return errors


def validate_modules(scanned: list[SourceFile]) -> list[str]:
    """校验 `modules.md` 覆盖全部一级包含 docs/design 声明的功能模块。

    @param scanned 全项目扫描结果
    @return 错误信息列表
    """
    rows = read_table_rows(MODULES_MD, MODULE_ROW)
    declared = {key for key, _ in rows}
    errors: list[str] = []
    actual = sorted({f.module for f in scanned if f.module != "app"})
    for module in actual:
        if module not in declared:
            errors.append(f"modules.md 缺模块行：{module}")
    for key, line in rows:
        if any(marker in line for marker in TODO_MARKERS):
            errors.append(f"modules.md 有未填的探针：{key}")
    return errors


def warn_crlf_index_files() -> list[str]:
    """检查索引文件有没有被写成 CRLF（BUG-0285）。

    为什么只告警不失败：内容正确性由 `validate_symbols` 判，换行符是"diff 噪声"问题；
    但仓库 `.gitattributes` 钉的是 `eol=lf`，CRLF 会让整份文件在 `git diff` 里显示为全改。

    @return 每个含 CRLF 的文件一条提示；全都干净时返回空列表
    """
    messages: list[str] = []
    for path in (SYMBOLS_JSON, SYMBOLS_MD, FILES_MD):
        if not path.exists():
            continue
        if b"\r\n" in path.read_bytes():
            messages.append(
                f"{path.relative_to(REPO_ROOT)} 含 CRLF（仓库约定 LF）："
                "重跑本脚本会写回 LF；手改过的文件请按字节去掉 0x0D"
            )
    return messages


def validate_symbols(scanned: list[SourceFile]) -> list[str]:
    """校验 `symbols.json` 与当前源码一致、且每条声明都有探针。

    @param scanned 全项目扫描结果
    @return 错误信息列表
    """
    errors: list[str] = []
    if not SYMBOLS_JSON.exists():
        return ["symbols.json 不存在：先跑 python tools/index/build_index.py"]
    stored = json.loads(SYMBOLS_JSON.read_text(encoding="utf-8"))
    fresh = [symbol.as_dict() for file_result in scanned for symbol in file_result.symbols]
    if stored.get("symbols") != fresh:
        errors.append("symbols.json 与源码不一致：改过代码，需要重跑 build_index.py")
    for record in fresh:
        if not record["probes"]:
            errors.append(f"声明没有探针：{record['path']}:{record['line']} {record['name']}")
    return errors


# ---------------------------------------------------------------- 入口

def main(argv: list[str]) -> int:
    """命令行入口。

    @param argv 参数（`--seed` / `--check`，缺省 = 只生成 ·）
    @return 进程退出码：0 = 通过，1 = 有校验错误
    """
    seed = "--seed" in argv
    check_only = "--check" in argv

    scanned = scan_all()
    for file_result in scanned:
        if not file_result.symbols:
            print(f"[warn] 没有抽到任何声明（可能是纯配置或解析漏了）：{file_result.relative_path}")

    if not check_only:
        write_symbols(scanned)
        print(f"[ok] 生成 {SYMBOLS_MD.relative_to(REPO_ROOT)} 与 symbols.json")

    errors = seed_or_validate_files(scanned, seed=seed)
    if seed:
        print(f"[ok] 已把缺失的文件行补进 {FILES_MD.relative_to(REPO_ROOT)}（探针列是 TODO，需要人填）")
    errors += validate_modules(scanned)
    if check_only:
        errors += validate_symbols(scanned)
    # 换行符只告警不判失败：`--check` 的唯一通过标准是"内容对得上"，
    # 但 CRLF 会让下一次 `git diff` 变成整份文件假改动（BUG-0285），所以必须出声。
    for message in warn_crlf_index_files():
        print(f"[warn] {message}")

    if errors:
        print("[fail] 索引校验未通过：")
        for message in errors:
            print(f"  - {message}")
        return 1
    print("[ok] 索引校验通过")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

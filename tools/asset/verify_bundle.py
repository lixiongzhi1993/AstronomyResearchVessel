# -*- coding: utf-8 -*-
"""构建期 bundle 守卫：打包"看起来成功"但材质被静默丢掉时，让构建失败。

## 为什么需要它（BUG-0124，第 4 次复现才有）

`spatialbundle pack` 对单个材质编译失败的处理是**跳过**：退出码 0、默认日志零输出、
bundle 里少掉 `*.shader.data` / `*.materialinstance.data`，运行时才报
`NO_ENTRY: No entry for path: <Scene>/Root/<Node>/<Material>`，画面退化成 CPU 光栅或常量色。
血泪史：BOM（#1 / #3）、保留字 `sample`（#2）、**函数定义被删而调用还在**（#4）。
前三次都只靠"人记得看体积/看运行时日志"，所以第 4 次照样漏到装机之后 ——
这个脚本把判据搬到构建里：**打包产物与源码引用不一致，就别出包。**

## 四组判据

| # | 判据 | 拦的形态 |
| --- | --- | --- |
| A | `.glsl` 不许带 UTF-8 BOM、不许为空 | #1 / #3 |
| B | 调用的 `ps*` 函数必须有定义，且**定义在首次调用之前**；实参个数要对得上 | #4（`matc: no matching overloaded function found`） |
| C | 每个 `.usda` 里的 `def Material "X"`，bundle 的 `AssetInfo` 里必须有 X 的 materialinstance | 任何编译失败导致的静默丢材质 |
| D | app 源码里出现的每个 `<Scene>/Root/...` 路径字面量，bundle 里必须有 | 代码引用了没打进包的材质 |

另有一条**反向自检**：解析出来的材料数 / 路径数太少就直接判"解析器失效"，
防止正则被改坏之后守卫永远通过（这正是 BUG-0124 里"锁看起来在、实际没拦"的同型问题）。

## 用法

    python tools/asset/verify_bundle.py
    python tools/asset/verify_bundle.py --bundle <其它 bundle>   # 对着旧产物复验

退出码：0 = 全过；1 = 有失败项（构建会因此失败）。
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
DEFAULT_BUNDLE = REPO_ROOT / "editor-asset/build/spatial/bundle/editor-asset.bundle"
SHADER_ROOT = REPO_ROOT / "editor-asset/src/main/res3d"
APP_SOURCE_ROOT = REPO_ROOT / "app/src/main/java"

# 解析器自检下限：低于这些数字说明正则/路径解析坏了，而不是"仓库里刚好没有"。
MIN_EXPECTED_MATERIALS = 10
MIN_EXPECTED_CODE_PATHS = 10

GLSL_TYPE = r"(?:float|vec2|vec3|vec4|int|ivec2|ivec3|ivec4|uint|uvec2|uvec3|bool|mat3|mat4|void)"
DEFINITION = re.compile(rf"\b{GLSL_TYPE}\s+([A-Za-z_]\w*)\s*\(", re.S)
MATERIAL_DEF = re.compile(r'def\s+Material\s+"([^"]+)"')
CODE_PATH_LITERAL = re.compile(r'"([A-Za-z0-9_]+(?:/[A-Za-z0-9_]+)+)"')
ASSET_PATH = re.compile(r"/[A-Za-z0-9_]+(?:/[A-Za-z0-9_.-]+)+")


class Failure(Exception):
    """一条可读的判据失败（消息直接进构建日志）。"""


def strip_comments(source: str) -> str:
    """去掉 `//` 与 `/* */` 注释，保留换行以便报行号。

    GLSL 源码里没有字符串字面量，所以不需要处理引号；注释里的 `sample` 之类不算命中。
    """
    without_block = re.sub(
        r"/\*.*?\*/", lambda m: re.sub(r"[^\n]", " ", m.group(0)), source, flags=re.S
    )
    return re.sub(r"//[^\n]*", lambda m: " " * len(m.group(0)), without_block)


def line_of(text: str, offset: int) -> int:
    """字符偏移换算成 1 基行号。"""
    return text.count("\n", 0, offset) + 1


def scan_parens(text: str, open_index: int) -> int:
    """从 `(` 的位置向后找配对的 `)`，返回它的下标；找不到返回 -1。"""
    depth = 0
    for index in range(open_index, len(text)):
        char = text[index]
        if char == "(":
            depth += 1
        elif char == ")":
            depth -= 1
            if depth == 0:
                return index
    return -1


def count_arguments(text: str, open_index: int, close_index: int) -> int:
    """数一对括号之间的顶层逗号个数 + 1（空参数表算 0）。"""
    inner = text[open_index + 1 : close_index].strip()
    if not inner or inner == "void":
        return 0
    depth = 0
    commas = 0
    for char in inner:
        if char in "([{":
            depth += 1
        elif char in ")]}":
            depth -= 1
        elif char == "," and depth == 0:
            commas += 1
    return commas + 1


def check_shader_sources() -> list[str]:
    """A + B：源码侧（BOM / 空文件 / 未定义函数 / 定义晚于调用 / 实参个数）。"""
    problems: list[str] = []
    shaders = sorted(SHADER_ROOT.rglob("*.glsl"))
    if len(shaders) < 5:
        raise Failure(f"只找到 {len(shaders)} 个 .glsl，目录判据失效：{SHADER_ROOT}")

    for shader in shaders:
        raw = shader.read_bytes()
        relative = shader.relative_to(REPO_ROOT).as_posix()
        if raw[:3] == b"\xef\xbb\xbf":
            problems.append(f"{relative}: 带 UTF-8 BOM —— 打包会静默丢掉这个材质（BUG-0124 #1/#3）")
        if not raw.strip():
            problems.append(f"{relative}: 空文件")

        code = strip_comments(raw.decode("utf-8", errors="replace"))
        definitions: dict[str, list[tuple[int, int]]] = {}
        for match in DEFINITION.finditer(code):
            open_index = match.end() - 1
            close_index = scan_parens(code, open_index)
            if close_index < 0:
                continue
            arity = count_arguments(code, open_index, close_index)
            definitions.setdefault(match.group(1), []).append((match.start(), arity))

        # 只查本项目自己的 ps* 命名空间：内置函数不在此列，避免维护一张巨大的白名单。
        # 注意要覆盖"**完全没有定义**"的调用 —— 只遍历已定义的名字会漏掉这种形态
        # （BUG-0124 #4 正是函数定义被删、调用还在，若不查调用名就永远看不见）。
        called_names = {match.group(1) for match in re.finditer(r"\b(ps\w+)\s*\(", code)}
        for name in sorted(name for name in called_names if name.startswith("ps")):
            definition_sites = definitions.get(name)
            if not definition_sites:
                first_call = re.search(rf"\b{name}\s*\(", code)
                problems.append(
                    f"{relative}:{line_of(code, first_call.start()) if first_call else 0}: 调用了 {name}，"
                    "但整个文件里没有定义 —— 打包会静默丢掉这个材质（BUG-0124 #4）"
                )
                continue
            first_definition = min(site for site, _ in definition_sites)
            for call in re.finditer(rf"\b{name}\s*\(", code):
                if call.start() in {site for site, _ in definition_sites}:
                    continue  # 定义自身
                if call.start() < first_definition:
                    problems.append(
                        f"{relative}:{line_of(code, call.start())}: 调用了 {name}，但它的定义在后面 —— "
                        "GLSL 没有前向声明（BUG-0124 #4 的形态：`no matching overloaded function found`）"
                    )
                else:
                    open_index = call.end() - 1
                    close_index = scan_parens(code, open_index)
                    if close_index < 0:
                        continue
                    arity = count_arguments(code, open_index, close_index)
                    if arity not in {definition_arity for _, definition_arity in definition_sites}:
                        problems.append(
                            f"{relative}:{line_of(code, call.start())}: {name} 传了 {arity} 个实参，"
                            f"定义要 {sorted({a for _, a in definition_sites})} 个"
                        )
    return problems


def load_asset_info(bundle: Path) -> tuple[str, list[str]]:
    """读出 bundle 里 `AssetInfo.json` 的文本与其中所有类路径字符串。"""
    if not bundle.is_file():
        raise Failure(f"bundle 不存在：{bundle}（先跑 :editor-asset:spatial_pack_task）")
    sys.path.insert(0, str(REPO_ROOT / "tools/debug"))
    import bundle_info  # noqa: PLC0415 —— 仓库内工具，按需导入

    payload = b""
    with bundle.open("rb") as handle:
        raw = handle.read()
    for name, content in bundle_info.iter_entries(raw):
        if name.endswith("AssetInfo.json"):
            payload += content
    if not payload:
        raise Failure(f"bundle 里没有 AssetInfo.json：{bundle}")
    text = payload.decode("utf-8", errors="replace")
    paths = [match.group(0) for match in ASSET_PATH.finditer(text)]
    return text, paths


def check_bundle_materials(bundle: Path) -> list[str]:
    """C：每个 `.usda` 里的 Material 必须在 AssetInfo 里有 materialinstance 记录。"""
    problems: list[str] = []
    info_text, paths = load_asset_info(bundle)

    declared: dict[str, str] = {}
    for scene in sorted(SHADER_ROOT.rglob("*.usda")):
        for match in MATERIAL_DEF.finditer(scene.read_text(encoding="utf-8", errors="replace")):
            declared[match.group(1)] = scene.name
    if len(declared) < MIN_EXPECTED_MATERIALS:
        raise Failure(
            f"只从 .usda 里读出 {len(declared)} 个材质（预期 ≥ {MIN_EXPECTED_MATERIALS}），"
            "材料扫描器失效 —— 守卫会恒过，先修扫描器"
        )

    record_count = info_text.count("materialinstance")
    if record_count < MIN_EXPECTED_MATERIALS:
        raise Failure(
            f"AssetInfo 里只有 {record_count} 条 materialinstance（预期 ≥ {MIN_EXPECTED_MATERIALS}），"
            "说明解析失效或打包整体崩了"
        )

    for name, scene in sorted(declared.items()):
        if not any(path.rstrip("/").endswith("/" + name) for path in paths):
            problems.append(
                f"{scene}: 材质 {name} 没进 bundle（AssetInfo 无 materialinstance）—— "
                "`spatialbundle pack` 遇到编译失败是静默跳过；用 "
                "`spatialbundle pack ... --log-level debug --log-file <log>` 看 MATC 的 ERROR 行"
            )
    return problems


def check_code_references(bundle: Path) -> list[str]:
    """D：app 源码里的 `<Scene>/Root/...` 路径字面量必须在 bundle 里存在。"""
    problems: list[str] = []
    _, paths = load_asset_info(bundle)
    tails = {"/".join(path.split("/")[-2:]) for path in paths if path.count("/") >= 2}

    referenced: dict[str, str] = {}
    for source in sorted(APP_SOURCE_ROOT.rglob("*.kt")):
        for match in CODE_PATH_LITERAL.finditer(source.read_text(encoding="utf-8", errors="replace")):
            literal = match.group(1)
            if "/" in literal and re.match(r"^[A-Za-z0-9_]+Scene/", literal):
                referenced[literal] = source.name
    if len(referenced) < MIN_EXPECTED_CODE_PATHS:
        raise Failure(
            f"只从 app 源码里读出 {len(referenced)} 条材质路径字面量（预期 ≥ {MIN_EXPECTED_CODE_PATHS}），"
            "源码扫描器失效 —— 守卫会恒过，先修扫描器"
        )

    for literal, file_name in sorted(referenced.items()):
        normalized = "/" + literal.strip("/")
        tail = "/".join(literal.split("/")[-2:])
        if any(path.rstrip("/").endswith(normalized) for path in paths):
            continue
        if tail in tails:
            continue
        problems.append(
            f"{file_name}: 代码引用 `{literal}`，bundle 里没有这条路径 —— 装机后会报 "
            "`NO_ENTRY: No entry for path`"
        )
    return problems


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description="构建期校验 editor-asset.bundle 与源码引用是否一致")
    parser.add_argument("--bundle", type=Path, default=DEFAULT_BUNDLE, help="要校验的 bundle 路径")
    parser.add_argument("--json", action="store_true", help="失败项按 JSON 输出（给工具消费）")
    args = parser.parse_args(argv[1:])

    problems: list[str] = []
    try:
        problems += check_shader_sources()
        problems += check_bundle_materials(args.bundle)
        problems += check_code_references(args.bundle)
    except Failure as failure:
        problems.append(str(failure))

    if problems:
        if args.json:
            print(json.dumps({"ok": False, "problems": problems}, ensure_ascii=False, indent=2))
        else:
            print(f"bundle 守卫：失败 {len(problems)} 条（BUG-0124 的形态：打包静默丢材质）")
            for problem in problems:
                print(f"  - {problem}")
        return 1

    print(f"bundle 守卫：通过（{args.bundle.name}）")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))

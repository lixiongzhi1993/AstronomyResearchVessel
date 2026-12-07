"""R17 第二步：给搬动之后缺少的 import 补齐（只读+追加 import 行，不改任何逻辑）。

背景：20 个 `universe` 根文件搬进 `universe/adapter/` 之后，两个方向都出现"跨包却无 import"：

- 被搬文件用到根目录里的符号（`SkyBody` / `BodyDiscSkin` / `direction` / `times` …）；
- 根目录文件用到被搬符号（`BodyDiscSkinRules` 用 `BodyDiscSkin`）。

本脚本按"顶层声明表 + 标识符使用"配对，**只补 import**，不删不改。

安全性规则（宁可少补，交给编译器再报一次）：

1. 只补 `app/src/main/java/com/spacetraveler/universe/` 与 `.../universe/adapter/` 里声明的符号；
2. 跳过文件自己声明的符号；
3. 跳过文件所在包内已声明的同名符号（避免 explicit import 抢走同包解析）；
4. 跳过已经 import 过的符号；
5. 只处理 `universe` 包家族内部的文件 + 明确报了未解析的那些外部文件（外部已由第一步处理）。

用法：`python tools/refactor/add_universe_imports.py [--apply]`
"""

from __future__ import annotations

import argparse
import re
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
MAIN = REPO / "app/src/main/java"
ROOT_PKG = MAIN / "com/spacetraveler/universe"
ADAPTER_PKG = ROOT_PKG / "adapter"

TOP_LEVEL_DECL = re.compile(
    r"^(?:(?:public|internal|private|protected|abstract|open|final|data|sealed|enum|value|inline|const|external)\s+)*"
    r"(?:class|interface|object|fun|val|var|typealias)\s+(?:<[^>]*>\s*)?([A-Za-z_][A-Za-z0-9_]*)",
    re.MULTILINE,
)

# 常见局部量 / 关键字：即使同名也绝不补 import（避免把 `name`、`direction` 之外的东西也扫进来）
NEVER = {
    "it", "this", "super", "null", "true", "false", "Int", "Long", "Float", "Double", "String", "Boolean",
    "Unit", "Any", "List", "Map", "Set", "Array", "Pair", "Triple", "Sequence", "Result", "Nothing",
}


def declarations(directory: Path) -> dict[str, set[str]]:
    """`符号 -> 声明它的文件 stem 集合`。"""
    table: dict[str, set[str]] = {}
    for path in directory.glob("*.kt"):
        for name in TOP_LEVEL_DECL.findall(path.read_text(encoding="utf-8")):
            table.setdefault(name, set()).add(path.stem)
    return table


def strip_comments(text: str) -> str:
    """去掉块注释与行注释：只按**代码**判断"这个符号有没有被用到"。

    踩过的坑：第一版按整段文本匹配，`WarpApproachRig` / `GalaxyModelRig` 只出现在 KDoc 的
    说明表里，也被判成"用到却没 import"，于是补了两条谁也解析不到的 import。
    """
    text = re.sub(r"/\*.*?\*/", "", text, flags=re.DOTALL)
    return re.sub(r"//[^\n]*", "", text)


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()

    root_decls = declarations(ROOT_PKG)
    adapter_decls = declarations(ADAPTER_PKG)

    files = sorted(ROOT_PKG.glob("*.kt")) + sorted(ADAPTER_PKG.glob("*.kt"))
    total = 0
    for path in files:
        text = path.read_text(encoding="utf-8")
        own_pkg_decls = set()
        for sibling in path.parent.glob("*.kt"):
            own_pkg_decls.update(TOP_LEVEL_DECL.findall(sibling.read_text(encoding="utf-8")))
        own_decls = set(TOP_LEVEL_DECL.findall(text))
        imported = set(re.findall(r"^import com\.spacetraveler\.universe\.(?:adapter\.)?([A-Za-z0-9_]+)", text, re.MULTILINE))
        code = strip_comments(text)

        # 目标包：根目录文件要 adapter 的符号；adapter 文件要根目录的符号
        target_decls = adapter_decls if path.parent == ROOT_PKG else root_decls
        target_pkg = "com.spacetraveler.universe.adapter" if path.parent == ROOT_PKG else "com.spacetraveler.universe"

        needed = []
        for name, declaring_files in target_decls.items():
            if name in NEVER or name in own_decls or name in imported or name in own_pkg_decls:
                continue
            if re.search(rf"\b{re.escape(name)}\b", code):
                needed.append(name)

        if not needed:
            continue
        needed.sort()
        total += len(needed)
        print(f"{path.relative_to(REPO).as_posix()}: +{len(needed)} -> {', '.join(needed)}")
        if not args.apply:
            continue

        lines = [f"import {target_pkg}.{n}" for n in needed]
        # 插到 import 块里并保持字典序：找到第一个以 "import " 开头的连续块
        text_lines = text.split("\n")
        import_idx = [i for i, line in enumerate(text_lines) if line.startswith("import ")]
        if import_idx:
            block_start, block_end = import_idx[0], import_idx[-1]
            block = text_lines[block_start : block_end + 1] + lines
            block.sort()
            text_lines[block_start : block_end + 1] = block
        else:
            pkg_idx = next(i for i, line in enumerate(text_lines) if line.startswith("package "))
            text_lines[pkg_idx + 1 : pkg_idx + 1] = [""] + lines
        path.write_text("\n".join(text_lines), encoding="utf-8", newline="\n")

    print(f"共补 {total} 条 import" + ("" if args.apply else "（dry-run）"))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

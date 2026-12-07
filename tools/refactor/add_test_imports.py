"""R17 第四步：给 **测试源码** 补齐 `universe` 家族搬家后缺的 import。

测试里大量 `com.spacetraveler.universe.XxxTest` 与领域包同名，所以搬家前"同包不用 import"，
搬家后每条引用都要显式 import。本脚本按"顶层声明表 + 代码里是否出现"配对补齐。

安全性规则与 `add_universe_imports.py` 相同，另外加两条：

1. **不补 private 顶层声明**（`DeepSkyMesh.kt` 里那份 `private fun dot` 就踩过：补了不是少补，
   而是编译期 `Cannot access`）；
2. **不补测试自己包内已声明的名字**（`AsteroidBeltTest` 自己的常量不能被 import 抢走）。

用法：`python tools/refactor/add_test_imports.py [--apply]`
"""

from __future__ import annotations

import argparse
import re
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
MAIN = REPO / "app/src/main/java"
TEST = REPO / "app/src/test/java"
UNIVERSE = MAIN / "com/spacetraveler/universe"

TOP_LEVEL_DECL = re.compile(
    r"^(?:(?:public|internal|private|protected|abstract|open|final|data|sealed|enum|value|inline|const|suspend|external)\s+)*"
    r"(?:class|interface|object|fun|val|var|typealias)\s+(?:<[^>]*>\s*)?([A-Za-z_][A-Za-z0-9_]*)",
    re.MULTILINE,
)
PRIVATE_DECL = re.compile(
    r"^private\s+(?:(?:const|inline|suspend|operator|external)\s+)*"
    r"(?:class|interface|object|fun|val|var|typealias)\s+(?:<[^>]*>\s*)?([A-Za-z_][A-Za-z0-9_]*)",
    re.MULTILINE,
)


def strip_comments(text: str) -> str:
    text = re.sub(r"/\*.*?\*/", "", text, flags=re.DOTALL)
    return re.sub(r"//[^\n]*", "", text)


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()

    # 目标包（根 + adapter）的公开顶层符号 → 包名
    exported: dict[str, str] = {}
    private: set[str] = set()
    for directory in (UNIVERSE, UNIVERSE / "adapter"):
        for path in directory.glob("*.kt"):
            text = path.read_text(encoding="utf-8")
            pkg = "com.spacetraveler.universe" if directory == UNIVERSE else "com.spacetraveler.universe.adapter"
            for name in TOP_LEVEL_DECL.findall(text):
                exported.setdefault(name, pkg)
            private.update(PRIVATE_DECL.findall(text))

    total = 0
    for path in sorted(TEST.rglob("*.kt")):
        rel = path.relative_to(TEST).as_posix()
        own_pkg_dir = path.parent
        own_pkg_names: set[str] = set()
        for sibling in own_pkg_dir.glob("*.kt"):
            own_pkg_names.update(TOP_LEVEL_DECL.findall(sibling.read_text(encoding="utf-8")))

        text = path.read_text(encoding="utf-8")
        code = strip_comments(text)
        imported = set(re.findall(r"^import (?:static )?([\w.]+)\.([A-Za-z0-9_]+)$", text, re.MULTILINE))
        imported_names = {name for _, name in imported}
        own_decls = set(TOP_LEVEL_DECL.findall(text))

        needed: dict[str, str] = {}
        for name, pkg in exported.items():
            if name in private or name in own_decls or name in own_pkg_names or name in imported_names:
                continue
            if len(name) < 3:  # `it` / `io` 之类的短名不碰
                continue
            if re.search(rf"\b{re.escape(name)}\b", code):
                needed[name] = pkg

        if not needed:
            continue
        lines_to_add = sorted(f"import {pkg}.{name}" for name, pkg in needed.items())
        print(f"{rel}: +{len(lines_to_add)}")
        total += len(lines_to_add)
        if not args.apply:
            continue

        out = text.split("\n")
        idx = [i for i, line in enumerate(out) if line.startswith("import ")]
        if idx:
            block = out[idx[0] : idx[-1] + 1] + lines_to_add
            block.sort()
            out[idx[0] : idx[-1] + 1] = block
        else:
            pkg_idx = next(i for i, line in enumerate(out) if line.startswith("package "))
            out[pkg_idx + 1 : pkg_idx + 1] = [""] + lines_to_add
        path.write_text("\n".join(out), encoding="utf-8", newline="\n")

    print(f"共补 {total} 条 import" + ("" if args.apply else "（dry-run）"))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

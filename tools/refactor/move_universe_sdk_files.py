"""R17 迁移的机械步骤：把 universe 根目录下 20 个吃 SDK 的文件搬进 adapter/。

做四件事，全部是文本级、可回滚：

1. `git mv` 到 `universe/adapter/`；
2. 包声明 `package com.spacetraveler.universe` → `...universe.adapter`；
3. 全仓（main + test）把 `com.spacetraveler.universe.<被搬符号>` 改成 `...universe.adapter.<符号>`；
4. 打印"仍在使用但没有任何 import 的符号"清单，供人工/编译器交叉核对。

用法：`python tools/refactor/move_universe_sdk_files.py --dry-run | --apply`
"""

from __future__ import annotations

import argparse
import re
import subprocess
import sys
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
UNIVERSE = REPO / "app/src/main/java/com/spacetraveler/universe"
MAIN = REPO / "app/src/main/java"
TEST = REPO / "app/src/test/java"

# 与 `LayeringRules.frozenSdk` 的清单逐字一致：审查 R17 点名的 20 个文件。
MOVED_FILES = [
    "BodyImpostorMesh",
    "BodyImpostorTexture",
    "DeepSkyAtlas",
    "DeepSkyMesh",
    "EarthDiscRefresher",
    "MeshProbe",
    "OrbitRingMesh",
    "PlaneProbe",
    "PortalMaterialProbe",
    "ResourcePoolProbe",
    "SkyBackdropCover",
    "SkyDome",
    "StarGlareTexture",
    "StarPointMesh",
    "Starfield",
    "SunDiskMesh",
    "UniverseWorldDecorator",
    "VoidGalaxyImpostor",
    "VoidGalaxyMesh",
    "VoidSkyBackdrop",
]

# 顶层声明：只认行首（列 0）的声明，缩进的都是成员。
TOP_LEVEL_DECL = re.compile(
    r"^(?:(?:public|internal|private|protected|abstract|open|final|data|sealed|enum|value|inline|const|external)\s+)*"
    r"(?:class|interface|object|fun|val|var|typealias)\s+(?:<[^>]*>\s*)?([A-Za-z_][A-Za-z0-9_]*)",
    re.MULTILINE,
)


def top_level_names(path: Path) -> list[str]:
    text = path.read_text(encoding="utf-8")
    return TOP_LEVEL_DECL.findall(text)


def kt_files(root: Path) -> list[Path]:
    return sorted(p for p in root.rglob("*.kt"))


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    dry = not args.apply

    moved_paths = {name: UNIVERSE / f"{name}.kt" for name in MOVED_FILES}
    missing = [n for n, p in moved_paths.items() if not p.is_file()]
    if missing:
        print(f"[fail] 这些文件不在 universe 根目录：{missing}", file=sys.stderr)
        return 1

    # 1) 收集被搬文件的全部顶层符号（一个文件可能声明多个）
    symbols: dict[str, str] = {}
    for name, path in moved_paths.items():
        for decl in top_level_names(path):
            symbols[decl] = name
    print(f"被搬文件 {len(moved_paths)} 个，顶层符号 {len(symbols)} 个")

    # 2) 搬文件
    for name, path in moved_paths.items():
        dest = UNIVERSE / "adapter" / f"{name}.kt"
        if dest.exists():
            print(f"[fail] 目标已存在：{dest}", file=sys.stderr)
            return 1
        print(f"{'[dry] ' if dry else ''}git mv {path.relative_to(REPO)} -> {dest.relative_to(REPO)}")
        if not dry:
            subprocess.run(
                ["git", "mv", str(path.relative_to(REPO)), str(dest.relative_to(REPO))],
                cwd=REPO,
                check=True,
            )

    # 3) 改包名 + 改 import 前缀
    import_re = re.compile(
        r"^import com\.spacetraveler\.universe\.(" + "|".join(map(re.escape, symbols)) + r")\b",
        re.MULTILINE,
    )
    touched = 0
    for root in (MAIN, TEST):
        for path in kt_files(root):
            text = path.read_text(encoding="utf-8")
            new = text
            if path.parent == UNIVERSE / "adapter" and path.stem in moved_paths:
                new = new.replace(
                    "package com.spacetraveler.universe\n",
                    "package com.spacetraveler.universe.adapter\n",
                )
            new = import_re.sub(r"import com.spacetraveler.universe.adapter.\1", new)
            if new != text:
                touched += 1
                print(f"{'[dry] ' if dry else ''}rewrite {path.relative_to(REPO)}")
                if not dry:
                    path.write_text(new, encoding="utf-8", newline="\n")
    print(f"改写文件 {touched} 个")

    # 4) 报告：搬完之后，还有谁在用这些符号却没有任何 import（同包引用变成跨包引用）
    if not dry:
        no_import: dict[str, list[str]] = {}
        pattern = re.compile(r"\b(" + "|".join(map(re.escape, symbols)) + r")\b")
        for root in (MAIN, TEST):
            for path in kt_files(root):
                if path.parent == UNIVERSE / "adapter":
                    continue
                text = path.read_text(encoding="utf-8")
                used = set(pattern.findall(text))
                if not used:
                    continue
                imported = set(
                    re.findall(r"^import com\.spacetraveler\.universe\.adapter\.([A-Za-z0-9_]+)", text, re.MULTILINE)
                )
                missing_imports = sorted(used - imported)
                if missing_imports:
                    no_import[path.relative_to(REPO).as_posix()] = missing_imports
        for path, names in sorted(no_import.items()):
            print(f"[need-import] {path}: {', '.join(names)}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

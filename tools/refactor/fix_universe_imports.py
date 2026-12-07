"""R17 第三步：删掉"补错了"的 import（目标是 private 顶层声明），并补 `suspend fun` 漏网的几条。

第一/第二步的两个真实踩坑，写在这里防止下次重犯：

1. 补 import 时没有区分可见性：`universe/adapter/DeepSkyMesh.kt` 里有**文件私有**的
   `private fun dot` / `private const val MIN_HALF_ANGLE_DEG`。给别的文件补一条
   `import ...adapter.dot` 不是"少补"，而是**编译期直接报 Cannot access**。
   ⇒ 本脚本按"被搬文件里的 private 顶层声明"黑名单，把这类 import 全删。
2. 顶层符号抽取漏了 `suspend fun`（第一版正则没写 `suspend`），于是
   `content/UniverseStage.kt` 里 `probeMeshAnchors` / `probePlaneAnchors` /
   `runMeshPoolProbe` / `runResourcePoolProbe` 四条 import 没被改写。
   ⇒ 本脚本用一次全仓扫描重新定位这些符号的**当前包**再补。

用法：`python tools/refactor/fix_universe_imports.py [--apply]`
"""

from __future__ import annotations

import argparse
import re
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
MAIN = REPO / "app/src/main/java"
ROOT_PKG = MAIN / "com/spacetraveler/universe"
ADAPTER_PKG = ROOT_PKG / "adapter"

PRIVATE_DECL = re.compile(
    r"^(?:private)\s+(?:(?:const|inline|suspend|operator|external)\s+)*"
    r"(?:class|interface|object|fun|val|var|typealias)\s+(?:<[^>]*>\s*)?([A-Za-z_][A-Za-z0-9_]*)",
    re.MULTILINE,
)
TOP_LEVEL_DECL = re.compile(
    r"^(?:(?:public|internal|private|protected|abstract|open|final|data|sealed|enum|value|inline|const|suspend|external)\s+)*"
    r"(?:class|interface|object|fun|val|var|typealias)\s+(?:<[^>]*>\s*)?([A-Za-z_][A-Za-z0-9_]*)",
    re.MULTILINE,
)

# 明确需要补的符号：第一版漏掉的那些（见文件头第 2 条）。
MISSING_IN_CONTENT = ["probeMeshAnchors", "probePlaneAnchors", "runMeshPoolProbe", "runResourcePoolProbe"]


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()

    # 1) 被搬文件里的 private 顶层声明 = 不许 import 的名字
    private_names: set[str] = set()
    for path in ADAPTER_PKG.glob("*.kt"):
        private_names.update(PRIVATE_DECL.findall(path.read_text(encoding="utf-8")))
    bad = sorted(n for n in private_names if n in {"dot", "MIN_HALF_ANGLE_DEG", "MAX_HALF_ANGLE_DEG"})
    print(f"private 顶层名（需清掉 import）：{bad}")

    removed = 0
    for path in MAIN.rglob("*.kt"):
        text = path.read_text(encoding="utf-8")
        new = text
        for name in bad:
            new = re.sub(
                rf"^import com\.spacetraveler\.universe\.adapter\.{re.escape(name)}\n", "", new, flags=re.MULTILINE
            )
        if new != text:
            removed += 1
            print(f"clean {path.relative_to(REPO).as_posix()}")
            if args.apply:
                path.write_text(new, encoding="utf-8", newline="\n")
    print(f"清理文件 {removed} 个")

    # 2) 重新定位漏网符号的当前包，补 import
    where: dict[str, str] = {}
    for path in MAIN.rglob("*.kt"):
        rel = path.relative_to(MAIN).as_posix()
        pkg = ".".join(rel.split("/")[:-1])
        for name in TOP_LEVEL_DECL.findall(path.read_text(encoding="utf-8")):
            where.setdefault(name, pkg)

    target = MAIN / "com/spacetraveler/content/UniverseStage.kt"
    text = target.read_text(encoding="utf-8")
    add = []
    for name in MISSING_IN_CONTENT:
        pkg = where.get(name)
        if pkg is None:
            print(f"[warn] 找不到符号 {name}", flush=True)
            continue
        line = f"import {pkg}.{name}"
        if line in text:
            continue
        add.append(line)
    if add:
        lines = text.split("\n")
        import_idx = [i for i, line in enumerate(lines) if line.startswith("import ")]
        block = lines[import_idx[0] : import_idx[-1] + 1] + add
        block.sort()
        lines[import_idx[0] : import_idx[-1] + 1] = block
        print(f"UniverseStage 补 {len(add)} 条：{add}")
        if args.apply:
            target.write_text("\n".join(lines), encoding="utf-8", newline="\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

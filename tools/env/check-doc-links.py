"""检查 docs/ 下的相对 Markdown 链接是否指向存在的文件（一次性工具）。"""

import pathlib
import re

ROOT = pathlib.Path(__file__).resolve().parents[2]
SKIP_PARTS = {"knowledge-base", "pico-cli-corpus", "example"}

files = [p for p in (ROOT / "docs").rglob("*.md") if not (SKIP_PARTS & set(p.parts))]
bad = []
for f in files:
    text = f.read_text(encoding="utf-8-sig", errors="replace")
    for m in re.finditer(r"\]\(([^)#]+?)\)", text):
        target = m.group(1).strip()
        if target.startswith(("http", "mailto:", "<", "#")):
            continue
        p = (f.parent / target).resolve()
        if not p.exists():
            bad.append((f.relative_to(ROOT), target))

print(f"检查 {len(files)} 份文档，坏链 {len(bad)}")
for f, t in bad:
    print(f"  {f} -> {t}")

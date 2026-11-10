"""把项目内对「外部知识库 / 模拟器 / 官方语料」的绝对路径改成仓库内相对路径。

一次性搬迁脚本（2026-11-10）。只改路径前缀，不改任何结论与正文；
历史文档也一起改，因为新机器上 E:\\KnowledgeBase 与 E:\\AndroidDev 都不存在，
旧指针会让读者找不到文件。副本本体（docs/knowledge-base、docs/emulator、
docs/pico-cli-corpus）保持原样，不动内容。
"""

from __future__ import annotations

import sys
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]

# 旧机器上的绝对路径 → 仓库内相对路径（顺序有意义：先长后短）
# 用字符串拼接构造左侧，避免本脚本自己被下一次批量替换改坏。
_EXT = "E:" + "\\"
REPLACEMENTS = [
    (_EXT + r"PicoKnowledge\pico-sdk", "docs/pico-cli-corpus/pico-sdk"),
    (_EXT + r"PicoKnowledge\pico-cli-knowledge", "docs/pico-cli-corpus"),
    (_EXT + r"KnowledgeBase", "docs/knowledge-base"),
    (_EXT + r"AndroidDev\pico-sdk", "docs/emulator/pico-sdk"),
    (_EXT + r"AndroidDev\avd", "docs/emulator/avd"),
]

# 不动的目录：副本本体、索引生成物、临时取证材料
SKIP_DIRS = {"docs/knowledge-base", "docs/emulator", "docs/pico-cli-corpus", "docs/index", ".git"}


def targets() -> list[Path]:
    """要改的文件：规则、技能、脚本、README 与 docs 下的 Markdown（排除副本与索引）。"""
    patterns = [
        ".cursor/**/*.mdc",
        ".cursor/**/SKILL.md",
        "tools/**/*.ps1",
        "tools/**/*.py",
        "README.md",
        "AGENTS.md",
        "docs/**/*.md",
    ]
    seen: dict[Path, None] = {}
    for pattern in patterns:
        for path in REPO.glob(pattern):
            if not path.is_file():
                continue
            rel = path.relative_to(REPO).as_posix()
            if any(rel == d or rel.startswith(d + "/") for d in SKIP_DIRS):
                continue
            seen[path] = None
    return sorted(seen)


def main() -> int:
    changed = 0
    total_hits = 0
    for path in targets():
        original = path.read_text(encoding="utf-8-sig")
        text = original
        hits = 0
        for old, new in REPLACEMENTS:
            count = text.count(old)
            if count:
                text = text.replace(old, new)
                hits += count
        if hits:
            # 保留原文件的 UTF-8（无 BOM）编码
            path.write_text(text, encoding="utf-8", newline="")
            changed += 1
            total_hits += hits
            print(f"{hits:3d}  {path.relative_to(REPO).as_posix()}")
    print(f"\n共 {changed} 个文件、{total_hits} 处替换")
    return 0


if __name__ == "__main__":
    sys.exit(main())

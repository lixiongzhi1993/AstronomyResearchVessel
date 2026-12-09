# 一次性脚本：扫描 agent-transcripts 目录，列出每个 transcript 的 user 消息摘要。
# 用于"找回用户历史需求原话"（2026-12-08 需求审计）。只读，不改项目文件。
# 用法：python tools/debug/scan_transcript_users.py <transcripts-dir> [--day 2026-12-08]
import json
import os
import re
import sys

TIMESTAMP = re.compile(r"<timestamp>(.*?)</timestamp>", re.S)
QUERY = re.compile(r"<user_query>(.*?)</user_query>", re.S)


def user_texts(path):
    texts = []
    with open(path, "r", encoding="utf-8", errors="replace") as handle:
        for line in handle:
            line = line.strip()
            if not line:
                continue
            try:
                event = json.loads(line)
            except json.JSONDecodeError:
                continue
            if event.get("role") != "user":
                continue
            parts = []
            for block in (event.get("message") or {}).get("content") or []:
                if isinstance(block, dict) and block.get("type") == "text":
                    parts.append(block.get("text") or "")
            text = "\n".join(parts).strip()
            if text:
                texts.append(text)
    return texts


def main():
    root = sys.argv[1]
    day = None
    if "--day" in sys.argv:
        day = sys.argv[sys.argv.index("--day") + 1]
    for directory, _, files in os.walk(root):
        for name in sorted(files):
            if not name.endswith(".jsonl"):
                continue
            path = os.path.join(directory, name)
            try:
                texts = user_texts(path)
            except OSError:
                continue
            if not texts:
                continue
            stamps = [TIMESTAMP.search(t).group(1) for t in texts if TIMESTAMP.search(t)]
            if day and not any(day in s for s in stamps):
                continue
            unique = []
            for text in texts:
                if text not in unique:
                    unique.append(text)
            print("== %s  user=%d unique=%d  size=%d" % (path, len(texts), len(unique), os.path.getsize(path)))
            for stamp, text in zip(stamps[:2], unique[:2]):
                head = QUERY.search(text).group(1).strip() if QUERY.search(text) else text
                head = " | ".join(head.splitlines()[:2])[:150]
                print("   [%s] %s" % (stamp, head))
            print()


if __name__ == "__main__":
    main()

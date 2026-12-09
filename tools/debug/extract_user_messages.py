# 一次性脚本：从 agent transcript 里抽出 user 消息原文，供"用户消息与决策"建档使用。
# 只读 transcript，不改任何项目文件。用法：python tools/debug/extract_user_messages.py <transcript.jsonl> <out.md>
import json
import sys


def text_of(message):
    parts = []
    for block in message.get("content") or []:
        if isinstance(block, dict) and block.get("type") == "text":
            parts.append(block.get("text") or "")
    return "\n".join(parts).strip()


def main():
    src = sys.argv[1]
    dst = sys.argv[2]
    rows = []
    with open(src, "r", encoding="utf-8") as handle:
        for index, line in enumerate(handle, start=1):
            line = line.strip()
            if not line:
                continue
            try:
                event = json.loads(line)
            except json.JSONDecodeError:
                continue
            if event.get("role") != "user":
                continue
            text = text_of(event.get("message") or {})
            if not text:
                continue
            rows.append((index, text))
    with open(dst, "w", encoding="utf-8") as out:
        out.write("# user messages (%d)\n\n" % len(rows))
        for index, text in rows:
            out.write("<<<LINE %d>>>\n%s\n\n" % (index, text))
    print("wrote %d user messages to %s" % (len(rows), dst))


if __name__ == "__main__":
    main()

# 一次性脚本：打印 transcript 末尾若干条 assistant 纯文本消息（用于找回"交接提示词"原文）。
# 用法：python tools/debug/tail_assistant_text.py <transcript.jsonl> [条数]
import json
import sys

def main():
    path = sys.argv[1]
    limit = int(sys.argv[2]) if len(sys.argv) > 2 else 3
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
            if event.get("role") != "assistant":
                continue
            parts = []
            for block in (event.get("message") or {}).get("content") or []:
                if isinstance(block, dict) and block.get("type") == "text":
                    parts.append(block.get("text") or "")
            text = "\n".join(parts).strip()
            if text:
                texts.append(text)
    for index, text in enumerate(texts[-limit:], start=1):
        print("===== assistant text %d/%d =====" % (index, limit))
        print(text)
        print()

if __name__ == "__main__":
    main()

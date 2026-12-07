#!/usr/bin/env python3
"""自主迭代的上下文预算估算器。

用途
----
回答一个问题：**现在该不该做上下文检查点？**

做法：从本项目的 agent transcript（JSONL）或指定文件估算 token 占用，和阈值比较。
命中阈值时退出码为 10，技能据此触发检查点；未命中退出码 0。

为什么用估算
------------
不同模型的 tokenizer 不同，平台也不保证 transcript 与会话上下文一一对应，
所以这里只给"量级与趋势"，不用于性能预算。规则见
`.cursor/skills/autonomous-iteration/SKILL.md` §2。

命令
----
    python tools/iteration/context_meter.py --transcript path/to/session.jsonl
    python tools/iteration/context_meter.py --files a.md b.kt
    python tools/iteration/context_meter.py --chars 350000
    python tools/iteration/context_meter.py --window 200000 --threshold 0.6
    python tools/iteration/context_meter.py --latest   # 仅趋势参考，会告警
    python tools/iteration/context_meter.py --selftest

为什么默认不取"最近修改的 transcript"
------------------------------------
harness 可能尚未把当前会话落盘。最近修改的文件很可能是**上一个会话**，
拿它判阈值会误触发检查点；因此必须显式 `--latest` 才会回退到旧会话。

退出码
------
0   未达阈值（OK）
10  达到阈值（MET，应写检查点）
2   无法取得输入（找不到当前 transcript 等）
"""

from __future__ import annotations

import argparse
import os
import sys
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
# 默认按 200k token 窗口估算；不同模型可能不同，用 --window 覆盖。
DEFAULT_WINDOW = 200_000
# 60% 是留给"写检查点本身 + 收尾"的余量；不是平台限制。
DEFAULT_THRESHOLD = 0.60


def _enable_utf8_stdout() -> None:
    for stream in (sys.stdout, sys.stderr):
        reconfigure = getattr(stream, "reconfigure", None)
        if reconfigure is not None:
            try:
                reconfigure(encoding="utf-8", errors="replace")
            except (ValueError, OSError):
                pass


def estimate_tokens(text: str) -> int:
    """粗略估算 token 数。

    CJK 字符按 1 token/字（常见 tokenizer 约 0.6–1.2），其余字符按 4 字符/token。
    目的只是判断量级；不要把结果当精确账单。
    """
    cjk = 0
    other = 0
    for char in text:
        codepoint = ord(char)
        # CJK 统一表意文字 + 扩展 A + 中日韩标点/全角形式。
        if (
            0x4E00 <= codepoint <= 0x9FFF
            or 0x3400 <= codepoint <= 0x4DBF
            or 0x3000 <= codepoint <= 0x303F
            or 0xFF00 <= codepoint <= 0xFFEF
        ):
            cjk += 1
        else:
            other += 1
    return int(cjk + other / 4)


def project_slug(repo_root: Path) -> str:
    """把仓库路径压成 agent transcript 的项目目录名。

    例：E:\\pico\\SpaceTraveler -> E-pico-SpaceTraveler（与 harness 的命名一致）。
    """
    return str(repo_root).replace(":", "").replace("\\", "-").replace("/", "-")


def _candidate_from_env(repo_root: Path) -> list[Path]:
    """优先使用 harness 暴露的"当前会话"线索，而不是最近落盘的旧会话。"""
    candidates: list[Path] = []
    explicit = os.environ.get("AGENT_TRANSCRIPT") or os.environ.get("AGENT_TRANSCRIPT_PATH")
    if explicit:
        candidates.append(Path(explicit))
    directory = os.environ.get("AGENT_TRANSCRIPTS") or os.environ.get("AGENT_TRANSCRIPTS_DIR")
    conversation = os.environ.get("CURSOR_CONVERSATION_ID")
    if directory and conversation:
        base = Path(directory)
        # 两种已知布局：<dir>/<uuid>.jsonl 与 <dir>/<uuid>/<uuid>.jsonl。
        candidates.append(base / f"{conversation}.jsonl")
        candidates.append(base / conversation / f"{conversation}.jsonl")
    return candidates


def find_transcript(repo_root: Path, explicit_dir: str | None) -> Path | None:
    """按优先级找一个 transcript：

    1. `--transcripts-dir`
    2. 环境变量 `AGENT_TRANSCRIPT` / `AGENT_TRANSCRIPTS` + `CURSOR_CONVERSATION_ID`
    3. `~/.grok/agent-host-daemon/projects/<project-slug>/agent-transcripts`

    只认**当前会话可定位**的文件。harness 可能尚未把当前会话落盘，
    这时不要拿"最近修改的旧会话"冒充当前上下文（见 `--latest`）。
    """
    directories: list[Path] = []
    if explicit_dir:
        directories.append(Path(explicit_dir))
    for candidate in _candidate_from_env(repo_root):
        if candidate.is_file():
            return candidate
    home = Path.home()
    directories.append(
        home
        / ".grok"
        / "agent-host-daemon"
        / "projects"
        / project_slug(repo_root)
        / "agent-transcripts"
    )

    if not explicit_dir:
        return None
    for directory in directories:
        if not directory.is_dir():
            continue
        # transcript 可能是 <uuid>.jsonl，也可能放在 <uuid>/<uuid>.jsonl 里。
        candidates = sorted(
            list(directory.glob("*.jsonl")) + list(directory.glob("*/*.jsonl")),
            key=lambda path: path.stat().st_mtime,
            reverse=True,
        )
        if candidates:
            return candidates[0]
    return None


def find_latest_transcript(repo_root: Path, explicit_dir: str | None) -> Path | None:
    """显式 `--latest` 时才取最近修改的 transcript；调用方必须提示可能不是当前会话。"""
    directory = Path(explicit_dir) if explicit_dir else (
        Path.home()
        / ".grok"
        / "agent-host-daemon"
        / "projects"
        / project_slug(repo_root)
        / "agent-transcripts"
    )
    if not directory.is_dir():
        return None
    candidates = sorted(
        list(directory.glob("*.jsonl")) + list(directory.glob("*/*.jsonl")),
        key=lambda path: path.stat().st_mtime,
        reverse=True,
    )
    return candidates[0] if candidates else None


def collect_text(args: argparse.Namespace) -> tuple[str | None, str | None, bool]:
    """返回 (文本, 来源描述, 是否取的是最近旧会话)。"""
    if args.chars is not None:
        return "x" * max(0, args.chars), f"--chars {args.chars}", False
    if args.files:
        chunks: list[str] = []
        sources: list[str] = []
        for raw in args.files:
            path = Path(raw)
            if not path.is_file():
                raise SystemExit(f"找不到文件：{path}")
            chunks.append(path.read_text(encoding="utf-8", errors="replace"))
            sources.append(str(path))
        return "\n".join(chunks), ", ".join(sources), False
    transcript = Path(args.transcript) if args.transcript else find_transcript(
        REPO_ROOT, args.transcripts_dir
    )
    used_latest = False
    if transcript is None and args.latest:
        transcript = find_latest_transcript(REPO_ROOT, args.transcripts_dir)
        used_latest = True
    if transcript is None or not transcript.is_file():
        return None, None, used_latest
    return (
        transcript.read_text(encoding="utf-8", errors="replace"),
        str(transcript),
        used_latest,
    )


def cmd_selftest(_args: argparse.Namespace) -> int:
    """用已知样本校验估算量级，避免估算器被改坏后无人发现。"""
    chinese = "中文上下文检查点" * 100  # 800 个 CJK 字符 => 约 800 token
    estimate = estimate_tokens(chinese)
    assert 700 <= estimate <= 900, f"CJK 估算异常：{estimate}"
    ascii_text = "context " * 400  # 3200 字符 => 约 800 token
    ascii_estimate = estimate_tokens(ascii_text)
    assert 700 <= ascii_estimate <= 900, f"ASCII 估算异常：{ascii_estimate}"
    assert estimate_tokens("") == 0
    slug = project_slug(Path(r"E:\pico\SpaceTraveler"))
    assert slug == "E-pico-SpaceTraveler", slug
    print("selftest OK")
    return 0


def main(argv: list[str] | None = None) -> int:
    _enable_utf8_stdout()
    parser = argparse.ArgumentParser(description="自主迭代上下文预算估算")
    parser.add_argument("--transcript", help="显式指定 transcript .jsonl")
    parser.add_argument("--transcripts-dir", help="transcript 所在目录")
    parser.add_argument(
        "--latest",
        action="store_true",
        help="找不到当前会话时，退而取最近修改的 transcript（可能是旧会话，会告警）",
    )
    parser.add_argument("--files", nargs="+", help="改为量这些文件")
    parser.add_argument("--chars", type=int, help="改为量 N 个字符（用于自检 / 粗估）")
    parser.add_argument("--window", type=int, default=DEFAULT_WINDOW, help="上下文窗口估算值")
    parser.add_argument("--threshold", type=float, default=DEFAULT_THRESHOLD, help="阈值比例，默认 0.6")
    parser.add_argument("--selftest", action="store_true", help="跑内置自检")
    args = parser.parse_args(argv)

    if args.selftest:
        return cmd_selftest(args)
    if args.window <= 0:
        raise SystemExit("--window 必须为正数")
    if not 0 < args.threshold <= 1:
        raise SystemExit("--threshold 必须在 (0, 1] 内")

    text, source, used_latest = collect_text(args)
    if text is None:
        print("找不到当前会话的 transcript。harness 可能还没把它落盘。")
        print("可按优先级处理：")
        print("  1) 用 --transcript / --transcripts-dir 显式指定当前会话文件；")
        print("  2) 用 --files / --chars 直接量输入；")
        print("  3) 用 --latest 取最近修改的 transcript（可能是旧会话，仅作趋势参考）。")
        print(f"默认查找：~/.grok/agent-host-daemon/projects/{project_slug(REPO_ROOT)}/agent-transcripts")
        return 2
    if used_latest:
        print("[warn] 当前会话 transcript 不可定位，--latest 取的是最近修改的旧会话；")
        print("       结果只能当趋势参考，不要用它单独判定阈值。")

    tokens = estimate_tokens(text)
    ratio = tokens / args.window
    threshold_tokens = int(args.window * args.threshold)
    verdict = "MET" if tokens >= threshold_tokens else "OK"

    print(f"来源：{source}")
    print(f"字符数：{len(text)}")
    print(f"token 估算：{tokens}（窗口 {args.window} 的 {ratio:.1%}）")
    print(f"阈值：{args.threshold:.0%} = {threshold_tokens} token")
    print(f"判定：{verdict}")
    if verdict == "MET":
        print("动作：写上下文检查点，然后只依赖检查点继续。")
        print("命令：python tools/iteration/iteration_ledger.py checkpoint --title \"<阶段名>\" --reason threshold")
        return 10
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

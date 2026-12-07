#!/usr/bin/env python3
"""自主迭代运行账本。

用途
----
把一次「自主迭代」会话的计划、任务、卡点、调研与上下文检查点落成可校验的文件，
供 `autonomous-iteration` 技能在长会话里反复读写。状态唯一源是
`docs/handover/iterations/<run-id>/state.json`。

为什么需要它
------------
长会话最容易丢的是三样东西：任务状态、绕过原因、以及"哪条结论有证据"。
靠对话记忆维护这三样，上下文一长就必然漂移；本脚本把它们变成可 `verify` 的结构化账本。

命令速览
--------
    python tools/iteration/iteration_ledger.py init --goal "..." --task "..."
    python tools/iteration/iteration_ledger.py task add --title "..." --priority P1
    python tools/iteration/iteration_ledger.py task set --id T1 --status done --evidence "..."
    python tools/iteration/iteration_ledger.py block add --task T2 --kind external --summary "..."
    python tools/iteration/iteration_ledger.py block resolve --id B1 --bypass "..."
    python tools/iteration/iteration_ledger.py research --topic "..."
    python tools/iteration/iteration_ledger.py checkpoint --title "..." --reason threshold
    python tools/iteration/iteration_ledger.py status
    python tools/iteration/iteration_ledger.py report --write
    python tools/iteration/iteration_ledger.py verify
    python tools/iteration/iteration_ledger.py selftest

退出码
------
0  成功 / 校验通过
1  校验失败（缺证据、缺绕过说明、检查点不完整）
2  用法或状态错误（找不到账本、ID 不存在等）
"""

from __future__ import annotations

import argparse
import json
import re
import sys
import tempfile
from datetime import datetime
from pathlib import Path

# 仓库根 = 本文件上两级（tools/iteration/ -> 仓库）。
REPO_ROOT = Path(__file__).resolve().parents[2]
# 账本根目录：跨会话可追溯，同时不污染 docs/handover 根目录的交接文件。
DEFAULT_ROOT = REPO_ROOT / "docs" / "handover" / "iterations"
STATE_NAME = "state.json"
REPORT_NAME = "final-report.md"
# 模板占位符：verify 看到它即判定"没填"。
PLACEHOLDER = "（待填写）"
TASK_STATUSES = ("todo", "doing", "done", "blocked", "bypassed")
BLOCKER_KINDS = ("external", "capability", "license", "resource", "decision")
CHECKPOINT_REQUIRED_HEADINGS = (
    "## 1. 当前计划与状态",
    "## 2. 已完成的工作（含证据）",
    "## 3. 关键决策与依据",
    "## 4. 不可丢的事实",
    "## 5. 卡点与绕过",
    "## 6. 下一步",
)
RESEARCH_REQUIRED_HEADINGS = (
    "## 1. 问题定义",
    "## 2. 检索记录",
    "## 3. 候选方案",
    "## 4. 第一性原理裁决",
    "## 5. 结论与验收判据",
)


def _enable_utf8_stdout() -> None:
    """Windows 默认控制台编码可能不是 UTF-8，中文输出会抛 UnicodeEncodeError。"""
    for stream in (sys.stdout, sys.stderr):
        reconfigure = getattr(stream, "reconfigure", None)
        if reconfigure is not None:
            try:
                reconfigure(encoding="utf-8", errors="replace")
            except (ValueError, OSError):
                pass


def now_text() -> str:
    """本地时间，精确到秒；账本只用于排序与追溯，不参与跨时区计算。"""
    return datetime.now().strftime("%Y-%m-%d %H:%M:%S")


def slugify(text: str, fallback: str = "run", limit: int = 40) -> str:
    """把标题压成路径安全的短横线片段；中文等非 ASCII 无法入 slug 时用 fallback。"""
    lowered = text.strip().lower()
    pieces = re.findall(r"[a-z0-9]+", lowered)
    slug = "-".join(pieces)[:limit].strip("-")
    return slug or fallback


def load_state(run_dir: Path) -> dict:
    """读取并做最小结构校验；文件坏了就明确报错，不要静默新建覆盖。"""
    state_path = run_dir / STATE_NAME
    if not state_path.is_file():
        raise SystemExit(f"找不到账本：{state_path}")
    try:
        state = json.loads(state_path.read_text(encoding="utf-8"))
    except json.JSONDecodeError as error:
        raise SystemExit(f"账本不是合法 JSON：{state_path}（{error}）") from error
    if not isinstance(state.get("tasks"), list):
        raise SystemExit(f"账本缺少 tasks 列表：{state_path}")
    return state


def save_state(run_dir: Path, state: dict) -> None:
    """原子写入，避免会话中断留下半截 JSON。"""
    state["updated_at"] = now_text()
    run_dir.mkdir(parents=True, exist_ok=True)
    target = run_dir / STATE_NAME
    temp = target.with_suffix(".json.tmp")
    temp.write_text(
        json.dumps(state, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )
    temp.replace(target)


def resolve_run(root: Path, run: str | None) -> Path:
    """把 `--run`（目录路径或 run-id）解析成账本目录；省略时取最新一份。"""
    if run:
        candidate = Path(run)
        if not candidate.is_absolute():
            under_root = root / run
            candidate = under_root if under_root.is_dir() else candidate
        if not (candidate / STATE_NAME).is_file():
            raise SystemExit(f"指定目录不是账本：{candidate}")
        return candidate.resolve()

    states = sorted(
        root.glob(f"*/{STATE_NAME}"),
        key=lambda path: path.stat().st_mtime,
        reverse=True,
    )
    if not states:
        raise SystemExit(
            f"在 {root} 下没有找到账本；先运行 init，或用 --run 指定目录。"
        )
    return states[0].parent.resolve()


def next_id(items: list[dict], prefix: str) -> str:
    """生成 PREFIX<n> 形式的递增 ID；删除中间项后也不复用旧 ID。"""
    highest = 0
    for item in items:
        match = re.fullmatch(rf"{prefix}(\d+)", str(item.get("id", "")))
        if match:
            highest = max(highest, int(match.group(1)))
    return f"{prefix}{highest + 1}"


def find_task(state: dict, task_id: str) -> dict:
    for task in state["tasks"]:
        if task.get("id") == task_id:
            return task
    raise SystemExit(f"找不到任务 {task_id}")


def find_blocker(state: dict, blocker_id: str) -> dict:
    for blocker in state.get("blockers", []):
        if blocker.get("id") == blocker_id:
            return blocker
    raise SystemExit(f"找不到卡点 {blocker_id}")


CHECKPOINT_TEMPLATE = """# 上下文检查点 {cid}：{title}

- 时间：{time}
- 触发原因：{reason}
- 运行目标：{goal}

## 1. 当前计划与状态

{PLACEHOLDER}（任务 ID / 状态 / 优先级 / 下一步）

## 2. 已完成的工作（含证据）

{PLACEHOLDER}（每条写：做了什么 → 证据命令 / 日志 / 文件；档位）

## 3. 关键决策与依据

{PLACEHOLDER}（选了什么、否决了什么、依据哪条需求 / 架构 / 实测 / 调研）

## 4. 不可丢的事实

{PLACEHOLDER}（路径、常量、坐标系、hash、命令；写指针，不抄正文）

## 5. 卡点与绕过

{PLACEHOLDER}（卡点 / 类型 / 已尝试次数 / 绕过方式 / 恢复入口）

## 6. 下一步

{PLACEHOLDER}（最多 3 条，按优先级排序）
""".replace("{PLACEHOLDER}", PLACEHOLDER)


RESEARCH_TEMPLATE = """# 调研 {rid}：{topic}

- 日期：{time}
- 对应任务：{task}
- 卡点现象：

## 1. 问题定义

{PLACEHOLDER}（要决定什么、边界是什么、怎样算解决）

## 2. 检索记录

| 来源 | URL | 版本 / 日期 | 许可 | 可借鉴的具体机制 | 是否采纳 |
| --- | --- | --- | --- | --- | --- |
| {PLACEHOLDER} | | | | | |

检索词：

## 3. 候选方案

{PLACEHOLDER}（至少 2 个；每个写代价、风险、验收判据、推荐与否）

## 4. 第一性原理裁决

{PLACEHOLDER}（需求是否要求 → 架构是否允许 → P1/P2/P3 → 最小改动可验证）

## 5. 结论与验收判据

{PLACEHOLDER}（选哪个、怎么验证、失败分支怎么处理）

## 6. 未采纳与风险

{PLACEHOLDER}（没选的理由、遗留风险、许可或版本约束）
""".replace("{PLACEHOLDER}", PLACEHOLDER)


def write_template(path: Path, template: str) -> None:
    if path.exists():
        raise SystemExit(f"拒绝覆盖已有文件：{path}")
    path.write_text(template, encoding="utf-8")


def render_table(rows: list[list[str]], headers: list[str]) -> str:
    """极简 Markdown 表格；内容里的竖线替换掉，避免把表格打断。"""
    safe = lambda value: str(value).replace("|", "\\|").replace("\n", " ")
    lines = ["| " + " | ".join(headers) + " |", "| " + " | ".join("---" for _ in headers) + " |"]
    for row in rows:
        lines.append("| " + " | ".join(safe(cell) for cell in row) + " |")
    return "\n".join(lines)


def cmd_init(args: argparse.Namespace, root: Path) -> int:
    stamp = datetime.now().strftime("%Y-%m-%d-%H%M")
    run_id = args.id or f"{stamp}-{slugify(args.goal, 'iteration')}"
    run_dir = root / run_id
    if run_dir.exists():
        raise SystemExit(f"运行目录已存在：{run_dir}")
    run_dir.mkdir(parents=True)
    state = {
        "version": 1,
        "run_id": run_id,
        "goal": args.goal,
        "created_at": now_text(),
        "updated_at": now_text(),
        "tasks": [],
        "blockers": [],
        "research": [],
        "checkpoints": [],
    }
    for title in args.task or []:
        task = {
            "id": next_id(state["tasks"], "T"),
            "title": title,
            "priority": args.priority,
            "acceptance": "",
            "status": "todo",
            "evidence": "",
            "created_at": now_text(),
            "updated_at": now_text(),
        }
        state["tasks"].append(task)
    save_state(run_dir, state)
    print(f"RUN_DIR={run_dir}")
    print(f"目标：{args.goal}")
    print(f"任务：{len(state['tasks'])} 条")
    return 0


def cmd_task(args: argparse.Namespace, root: Path) -> int:
    run_dir = resolve_run(root, args.run)
    state = load_state(run_dir)

    if args.task_action == "add":
        task = {
            "id": next_id(state["tasks"], "T"),
            "title": args.title,
            "priority": args.priority,
            "acceptance": args.acceptance or "",
            "status": "todo",
            "evidence": "",
            "created_at": now_text(),
            "updated_at": now_text(),
        }
        state["tasks"].append(task)
        save_state(run_dir, state)
        print(f"{task['id']} 已加入：{task['title']}")
        return 0

    if args.task_action == "set":
        task = find_task(state, args.id)
        if args.title:
            task["title"] = args.title
        if args.priority:
            task["priority"] = args.priority
        if args.acceptance is not None:
            task["acceptance"] = args.acceptance
        if args.status:
            if args.status not in TASK_STATUSES:
                raise SystemExit(f"非法任务状态：{args.status}")
            task["status"] = args.status
            if args.status == "done" and not args.evidence:
                # 先允许写入，再由 verify 拦截；不要在这里悄悄塞假证据。
                print("警告：done 但没有 --evidence，verify 会失败。")
        if args.evidence is not None:
            task["evidence"] = args.evidence
        task["updated_at"] = now_text()
        save_state(run_dir, state)
        print(f"{task['id']} → {task['status']}")
        return 0

    rows = [
        [
            task["id"],
            task["priority"],
            task["status"],
            task["title"],
            task.get("evidence", "") or "",
        ]
        for task in state["tasks"]
    ]
    print(render_table(rows, ["ID", "优先", "状态", "任务", "证据"]))
    return 0


def cmd_block(args: argparse.Namespace, root: Path) -> int:
    run_dir = resolve_run(root, args.run)
    state = load_state(run_dir)

    if args.block_action == "add":
        if args.kind not in BLOCKER_KINDS:
            raise SystemExit(f"非法卡点类型：{args.kind}")
        task = find_task(state, args.task)
        blocker = {
            "id": next_id(state["blockers"], "B"),
            "task": task["id"],
            "kind": args.kind,
            "summary": args.summary,
            "attempts": args.attempts or 1,
            "status": "open",
            "bypass": "",
            "created_at": now_text(),
            "updated_at": now_text(),
        }
        state["blockers"].append(blocker)
        # 卡点一旦登记，任务状态必须反映出来，避免最终报告把阻塞当完成。
        task["status"] = "blocked"
        task["updated_at"] = now_text()
        save_state(run_dir, state)
        print(f"{blocker['id']} 已登记（{blocker['kind']}），{task['id']} → blocked")
        return 0

    blocker = find_blocker(state, args.id)
    if args.block_action == "resolve":
        if args.bypass:
            blocker["status"] = "bypassed"
            blocker["bypass"] = args.bypass
            target_status = "bypassed"
        else:
            blocker["status"] = "resolved"
            blocker["bypass"] = args.note or ""
            target_status = args.task_status
        blocker["updated_at"] = now_text()
        task = find_task(state, blocker["task"])
        task["status"] = target_status
        task["updated_at"] = now_text()
        save_state(run_dir, state)
        print(f"{blocker['id']} → {blocker['status']}；{task['id']} → {task['status']}")
        return 0

    rows = [
        [item["id"], item["task"], item["kind"], item["status"], item["summary"], item.get("bypass", "")]
        for item in state.get("blockers", [])
    ]
    print(render_table(rows, ["ID", "任务", "类型", "状态", "卡点", "绕过 / 说明"]))
    return 0


def cmd_research(args: argparse.Namespace, root: Path) -> int:
    run_dir = resolve_run(root, args.run)
    state = load_state(run_dir)
    research_id = next_id(state.get("research", []), "R")
    if args.from_file:
        source = Path(args.from_file)
        if not source.is_file():
            raise SystemExit(f"找不到 --from 文件：{source}")
        text = source.read_text(encoding="utf-8")
    else:
        text = RESEARCH_TEMPLATE.format(
            rid=research_id,
            topic=args.topic,
            time=now_text(),
            task=args.task or "（未指定）",
        )
    filename = f"research-{research_id[1:]}-{slugify(args.topic, 'topic')}.md"
    target = run_dir / filename
    if target.exists():
        raise SystemExit(f"拒绝覆盖：{target}")
    target.write_text(text, encoding="utf-8")
    state.setdefault("research", []).append(
        {
            "id": research_id,
            "file": filename,
            "topic": args.topic,
            "task": args.task or "",
            "created_at": now_text(),
        }
    )
    save_state(run_dir, state)
    print(f"{research_id} 已创建：{target}")
    if not args.from_file:
        print("下一步：用 Write 工具把模板里的「（待填写）」替换成真实内容；verify 会拦截占位。")
    return 0


def cmd_checkpoint(args: argparse.Namespace, root: Path) -> int:
    run_dir = resolve_run(root, args.run)
    state = load_state(run_dir)
    checkpoint_id = next_id(state.get("checkpoints", []), "C")
    filename = f"ctx-{int(checkpoint_id[1:]):02d}.md"
    target = run_dir / filename
    if target.exists():
        raise SystemExit(f"拒绝覆盖：{target}")

    if args.from_file:
        source = Path(args.from_file)
        if not source.is_file():
            raise SystemExit(f"找不到 --from 文件：{source}")
        text = source.read_text(encoding="utf-8")
        if len(text.strip()) < 40:
            raise SystemExit("--from 文件内容过短，拒绝登记为空检查点。")
        target.write_text(text, encoding="utf-8")
    else:
        text = CHECKPOINT_TEMPLATE.format(
            cid=checkpoint_id,
            title=args.title,
            reason=args.reason,
            goal=state["goal"],
            time=now_text(),
        )
        target.write_text(text, encoding="utf-8")

    state.setdefault("checkpoints", []).append(
        {
            "id": checkpoint_id,
            "file": filename,
            "title": args.title,
            "reason": args.reason,
            "tokens_est": None,
            "created_at": now_text(),
        }
    )
    save_state(run_dir, state)
    print(f"{checkpoint_id} 已登记：{target}")
    print("执行纪律：后续只依赖这份检查点 + 当前任务最小文件集，不再回读旧对话。")
    return 0


def cmd_status(args: argparse.Namespace, root: Path) -> int:
    run_dir = resolve_run(root, args.run)
    state = load_state(run_dir)
    print(f"# {state['run_id']}")
    print(f"目标：{state['goal']}")
    print(f"目录：{run_dir}")
    print()
    rows = [
        [task["id"], task["priority"], task["status"], task["title"]]
        for task in state["tasks"]
    ]
    print(render_table(rows, ["ID", "优先", "状态", "任务"]))
    print()
    open_blockers = [item for item in state.get("blockers", []) if item["status"] == "open"]
    bypassed = [item for item in state.get("blockers", []) if item["status"] == "bypassed"]
    print(f"未解决卡点：{len(open_blockers)}；已绕过：{len(bypassed)}")
    for item in open_blockers:
        print(f"  {item['id']} [{item['kind']}] {item['task']}：{item['summary']}")
    print(f"检查点：{len(state.get('checkpoints', []))}")
    for item in state.get("checkpoints", []):
        print(f"  {item['id']} {item['file']}（{item['reason']}）")
    next_task = next(
        (task for task in state["tasks"] if task["status"] in ("todo", "doing")), None
    )
    print(f"下一项：{next_task['id'] + ' ' + next_task['title'] if next_task else '无（全部结束或阻塞）'}")
    return 0


def cmd_report(args: argparse.Namespace, root: Path) -> int:
    run_dir = resolve_run(root, args.run)
    state = load_state(run_dir)
    tasks = state["tasks"]
    done = [task for task in tasks if task["status"] == "done"]
    bypassed_tasks = [task for task in tasks if task["status"] == "bypassed"]
    blocked_tasks = [task for task in tasks if task["status"] == "blocked"]
    remaining = [task for task in tasks if task["status"] in ("todo", "doing")]
    blockers = state.get("blockers", [])
    by_task: dict[str, list[dict]] = {}
    for blocker in blockers:
        by_task.setdefault(blocker["task"], []).append(blocker)

    lines = [
        f"# 自主迭代报告：{state['run_id']}",
        "",
        f"- 目标：{state['goal']}",
        f"- 生成时间：{now_text()}",
        "",
        "## 1. 本轮自主迭代完成的工作",
        "",
    ]
    if done:
        for task in done:
            lines.append(
                f"- **{task['id']}（{task['priority']}）{task['title']}**："
                f"证据 {task.get('evidence') or '（缺证据，verify 会失败）'}"
            )
    else:
        lines.append("- 无")

    lines += ["", "## 2. 不可抗力卡点与绕过", ""]
    if bypassed_tasks:
        for task in bypassed_tasks:
            related = [item for item in by_task.get(task["id"], []) if item["status"] == "bypassed"]
            detail = "；".join(
                f"卡点「{item.get('summary', '')}」→ 绕过：{item.get('bypass') or '（缺绕过说明）'}"
                for item in related
            )
            lines.append(f"- **{task['id']} {task['title']}**：{detail}")
    else:
        lines.append("- 无")

    lines += ["", "## 3. 已解决卡点", ""]
    resolved = [item for item in blockers if item["status"] == "resolved"]
    if resolved:
        for item in resolved:
            lines.append(
                f"- {item['id']} / {item['task']}：{item['summary']} → "
                f"{item.get('bypass') or '已解决'}"
            )
    else:
        lines.append("- 无")

    lines += ["", "## 4. 未完成与仍阻塞", ""]
    if remaining or blocked_tasks:
        for task in remaining + blocked_tasks:
            lines.append(f"- **{task['id']}（{task['status']}）{task['title']}**")
    else:
        lines.append("- 无")

    lines += ["", "## 5. 上下文检查点", ""]
    if state.get("checkpoints"):
        for item in state["checkpoints"]:
            lines.append(f"- {item['id']} `{item['file']}`（{item['reason']}）")
    else:
        lines.append("- 无")

    lines += ["", "## 6. 验证与证据缺口", ""]
    missing = [task for task in done if not task.get("evidence")]
    if missing:
        for task in missing:
            lines.append(f"- {task['id']} 缺证据：{task['title']}")
    else:
        lines.append("- 所有已完成任务均登记了证据。")

    lines += ["", "## 7. 调研与产物", ""]
    if state.get("research"):
        for item in state["research"]:
            lines.append(f"- {item['id']} `{item['file']}`：{item['topic']}")
    else:
        lines.append("- 无调研记录")
    lines.append(f"- 账本：`{run_dir / STATE_NAME}`")

    text = "\n".join(lines) + "\n"
    if args.write:
        target = run_dir / REPORT_NAME
        target.write_text(text, encoding="utf-8")
        print(f"已写入：{target}")
        if missing:
            print("警告：存在缺证据的已完成任务，verify 会失败。")
    else:
        print(text)
    return 0


def verify_state(run_dir: Path, state: dict) -> tuple[list[str], list[str]]:
    """返回 (错误, 警告)。错误导致退出码 1；警告只提示。"""
    errors: list[str] = []
    warnings: list[str] = []
    task_ids = set()
    for task in state["tasks"]:
        task_id = task.get("id", "")
        if not task_id or task_id in task_ids:
            errors.append(f"任务 ID 缺失或重复：{task_id!r}")
        task_ids.add(task_id)
        if task.get("status") not in TASK_STATUSES:
            errors.append(f"{task_id} 状态非法：{task.get('status')!r}")
        if task.get("status") == "done" and not str(task.get("evidence", "")).strip():
            errors.append(f"{task_id} 已 done 但缺 evidence")

    blockers_by_task: dict[str, list[dict]] = {}
    for blocker in state.get("blockers", []):
        blockers_by_task.setdefault(blocker.get("task", ""), []).append(blocker)
    for task in state["tasks"]:
        status = task.get("status")
        related = blockers_by_task.get(task["id"], [])
        if status == "bypassed":
            if not any(item.get("status") == "bypassed" and str(item.get("bypass", "")).strip() for item in related):
                errors.append(f"{task['id']} 是 bypassed，但没有已登录的绕过说明")
        if status == "blocked":
            if not any(item.get("status") == "open" for item in related):
                errors.append(f"{task['id']} 是 blocked，但没有 open 状态的卡点记录")

    for item in state.get("checkpoints", []):
        path = run_dir / item["file"]
        if not path.is_file():
            errors.append(f"检查点文件缺失：{path}")
            continue
        text = path.read_text(encoding="utf-8")
        if PLACEHOLDER in text:
            errors.append(f"检查点仍有占位：{path}")
        for heading in CHECKPOINT_REQUIRED_HEADINGS:
            if heading not in text:
                errors.append(f"检查点缺章节「{heading}」：{path}")

    for item in state.get("research", []):
        path = run_dir / item["file"]
        if not path.is_file():
            errors.append(f"调研文件缺失：{path}")
            continue
        text = path.read_text(encoding="utf-8")
        if PLACEHOLDER in text:
            errors.append(f"调研记录仍有占位：{path}")
        for heading in RESEARCH_REQUIRED_HEADINGS:
            if heading not in text:
                errors.append(f"调研记录缺章节「{heading}」：{path}")

    open_blockers = [item for item in state.get("blockers", []) if item.get("status") == "open"]
    if open_blockers:
        warnings.append(f"仍有 {len(open_blockers)} 个未解决卡点；最终报告须单列")
    return errors, warnings


def cmd_verify(args: argparse.Namespace, root: Path) -> int:
    run_dir = resolve_run(root, args.run)
    state = load_state(run_dir)
    errors, warnings = verify_state(run_dir, state)
    for warning in warnings:
        print(f"[warn] {warning}")
    if errors:
        for error in errors:
            print(f"[fail] {error}")
        print(f"校验失败：{len(errors)} 项")
        return 1
    print(f"校验通过：{run_dir}")
    return 0


def cmd_selftest(_args: argparse.Namespace, _root: Path) -> int:
    """在临时目录跑一遍完整流程，避免污染真实账本。"""
    with tempfile.TemporaryDirectory(prefix="iteration-ledger-") as temp:
        root = Path(temp) / "iterations"
        init_args = argparse.Namespace(
            goal="自检验证账本流程", id="selftest", task=["任务甲", "任务乙"], priority="P1"
        )
        assert cmd_init(init_args, root) == 0
        run_dir = root / "selftest"

        set_args = argparse.Namespace(
            run=str(run_dir),
            task_action="set",
            id="T1",
            title=None,
            priority=None,
            acceptance=None,
            status="done",
            evidence="python -c \"print(1)\" → 1",
        )
        assert cmd_task(set_args, root) == 0

        block_args = argparse.Namespace(
            run=str(run_dir),
            block_action="add",
            task="T2",
            kind="external",
            summary="自检卡点",
            attempts=2,
        )
        assert cmd_block(block_args, root) == 0
        resolve_args = argparse.Namespace(
            run=str(run_dir),
            block_action="resolve",
            id="B1",
            bypass="自检绕过；条件满足后从 T2 继续",
            note=None,
            task_status="todo",
        )
        assert cmd_block(resolve_args, root) == 0

        checkpoint_text = "\n".join(
            ["# 自检检查点", ""] + [f"{heading}\n\n真实内容。" for heading in CHECKPOINT_REQUIRED_HEADINGS]
        )
        checkpoint_source = Path(temp) / "ctx-source.md"
        checkpoint_source.write_text(checkpoint_text, encoding="utf-8")
        checkpoint_args = argparse.Namespace(
            run=str(run_dir),
            title="自检检查点",
            reason="threshold",
            from_file=str(checkpoint_source),
        )
        assert cmd_checkpoint(checkpoint_args, root) == 0

        research_text = "\n".join(
            ["# 自检调研", ""] + [f"{heading}\n\n真实内容。" for heading in RESEARCH_REQUIRED_HEADINGS]
        )
        research_source = Path(temp) / "research-source.md"
        research_source.write_text(research_text, encoding="utf-8")
        research_args = argparse.Namespace(
            run=str(run_dir),
            topic="自检主题",
            task="T2",
            from_file=str(research_source),
        )
        assert cmd_research(research_args, root) == 0

        report_args = argparse.Namespace(run=str(run_dir), write=True)
        assert cmd_report(report_args, root) == 0
        report_text = (run_dir / REPORT_NAME).read_text(encoding="utf-8")
        assert "任务甲" in report_text and "自检卡点" in report_text

        verify_args = argparse.Namespace(run=str(run_dir))
        assert cmd_verify(verify_args, root) == 0

        # 反例：把已完成任务的证据清空，verify 必须失败。
        state = load_state(run_dir)
        state["tasks"][0]["evidence"] = ""
        save_state(run_dir, state)
        assert cmd_verify(verify_args, root) == 1

    print("selftest OK")
    return 0


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="自主迭代运行账本")
    parser.add_argument(
        "--root",
        default=str(DEFAULT_ROOT),
        help="账本根目录（默认 docs/handover/iterations）",
    )
    subparsers = parser.add_subparsers(dest="command", required=True)

    init = subparsers.add_parser("init", help="新建一次运行账本")
    init.add_argument("--goal", required=True, help="本会话目标")
    init.add_argument("--id", default="", help="自定义 run-id（默认日期时间-目标 slug）")
    init.add_argument("--task", action="append", help="初始任务，可重复")
    init.add_argument("--priority", default="P1", choices=["P1", "P2", "P3"])
    init.set_defaults(handler=cmd_init)

    task = subparsers.add_parser("task", help="管理任务")
    task.add_argument("--run", help="账本目录或 run-id；省略取最新")
    task_sub = task.add_subparsers(dest="task_action", required=True)
    task_add = task_sub.add_parser("add")
    task_add.add_argument("--title", required=True)
    task_add.add_argument("--priority", default="P1", choices=["P1", "P2", "P3"])
    task_add.add_argument("--acceptance", default="")
    task_set = task_sub.add_parser("set")
    task_set.add_argument("--id", required=True)
    task_set.add_argument("--title")
    task_set.add_argument("--priority", choices=["P1", "P2", "P3"])
    task_set.add_argument("--acceptance")
    task_set.add_argument("--status", choices=TASK_STATUSES)
    task_set.add_argument("--evidence")
    task_sub.add_parser("list")
    task.set_defaults(handler=cmd_task)

    block = subparsers.add_parser("block", help="登记 / 关闭卡点")
    block.add_argument("--run", help="账本目录或 run-id；省略取最新")
    block_sub = block.add_subparsers(dest="block_action", required=True)
    block_add = block_sub.add_parser("add")
    block_add.add_argument("--task", required=True)
    block_add.add_argument("--kind", required=True, choices=BLOCKER_KINDS)
    block_add.add_argument("--summary", required=True)
    block_add.add_argument("--attempts", type=int, default=1)
    block_resolve = block_sub.add_parser("resolve")
    block_resolve.add_argument("--id", required=True)
    block_resolve.add_argument("--bypass", help="不可抗力绕过说明（写入后任务变 bypassed）")
    block_resolve.add_argument("--note", help="已解决说明")
    block_resolve.add_argument("--task-status", default="todo", choices=TASK_STATUSES)
    block_sub.add_parser("list")
    block.set_defaults(handler=cmd_block)

    research = subparsers.add_parser("research", help="新建卡点调研记录")
    research.add_argument("--run", help="账本目录或 run-id；省略取最新")
    research.add_argument("--topic", required=True)
    research.add_argument("--task", default="")
    research.add_argument("--from", dest="from_file", help="使用已写好的 Markdown")
    research.set_defaults(handler=cmd_research)

    checkpoint = subparsers.add_parser("checkpoint", help="登记上下文检查点")
    checkpoint.add_argument("--run", help="账本目录或 run-id；省略取最新")
    checkpoint.add_argument("--title", required=True)
    checkpoint.add_argument(
        "--reason",
        default="threshold",
        choices=["threshold", "topic-switch", "pre-final", "budget"],
    )
    checkpoint.add_argument("--from", dest="from_file", help="使用已写好的 Markdown")
    checkpoint.set_defaults(handler=cmd_checkpoint)

    status = subparsers.add_parser("status", help="输出当前状态与下一项")
    status.add_argument("--run", help="账本目录或 run-id；省略取最新")
    status.set_defaults(handler=cmd_status)

    report = subparsers.add_parser("report", help="生成最终报告")
    report.add_argument("--run", help="账本目录或 run-id；省略取最新")
    report.add_argument("--write", action="store_true", help="写入 final-report.md")
    report.set_defaults(handler=cmd_report)

    verify = subparsers.add_parser("verify", help="校验账本完整性")
    verify.add_argument("--run", help="账本目录或 run-id；省略取最新")
    verify.set_defaults(handler=cmd_verify)

    selftest = subparsers.add_parser("selftest", help="在临时目录自检全部流程")
    selftest.set_defaults(handler=cmd_selftest)
    return parser


def main(argv: list[str] | None = None) -> int:
    _enable_utf8_stdout()
    parser = build_parser()
    args = parser.parse_args(argv)
    root = Path(args.root).resolve() if args.root else DEFAULT_ROOT
    return args.handler(args, root)


if __name__ == "__main__":
    raise SystemExit(main())

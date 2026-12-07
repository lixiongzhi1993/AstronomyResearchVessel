#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""打一个「并行开发包」zip：源码 + 文档 + skill/rule + 模拟器相关知识与语料。

## 为什么需要它（与 `docs/handover/portable-dev-environment.md` §9 的区别）

那份手册打的是**整包搬机**包（含 19 GB 模拟器运行时 + AVD），目的是"拷过去直接开机"。
本脚本打的是**开发包**：不含任何模拟器二进制与 AVD，新机器按包内
`DEVPACK-README.md` 的「环境构建提示词」自己装模拟器与工具链。它解决的是
「两台机器**并行**改代码」：包要小到能随手复制，但要完整到能构建、能跑单测、能查平台事实。

## 清单口径（为什么用白名单而不是 `git ls-files`）

仓库里有大量**未被 git 跟踪但在用**的新文件（本轮望远镜 / 传送门功能就是这样长出来的），
用 `git ls-files` 会漏；而全目录扫描会把 17 GB 的 `.tmp-shots`、`build/`、模拟器树带进去。
所以：**顶层白名单 + 前缀排除**，两侧都显式写在下面的常量里，任何人都能读懂"为什么这个文件在包里"。

## 用法

    python tools/env/build_devpack.py                 # 默认输出到 <仓库父目录>/_devpack/
    python tools/env/build_devpack.py --out-dir D:\\transfer
    python tools/env/build_devpack.py --no-git        # 不带 .git（只带工作区文件）
    python tools/env/build_devpack.py --dry-run       # 只统计，不写 zip

产物：
    <out-dir>/SpaceTraveler-devpack-YYYY-MM-DD.zip
    <out-dir>/SpaceTraveler-devpack-YYYY-MM-DD.zip.sha256.txt

包内布局：
    SpaceTraveler-devpack-YYYY-MM-DD/
      DEVPACK-README.md      ← 包内说明 +「新电脑环境构建提示词」全文
      MANIFEST.txt           ← 逐文件清单（相对路径 / 字节数 / 时间）+ 范围与排除说明
      SpaceTraveler/...      ← 仓库（不含任何模拟器、AVD、构建产物、密钥）
"""

from __future__ import annotations

import argparse
import datetime as _dt
import hashlib
import os
import sys
import zipfile
from dataclasses import dataclass, field
from pathlib import Path

# ---------------------------------------------------------------------------
# 清单规则。路径一律写成 POSIX 风格（`/` 分隔）并与小写形式比较：
# Windows 文件系统大小写不敏感，写死大写会在某些机器上漏排除。
# ---------------------------------------------------------------------------

#: 允许进包的顶层目录。白名单而不是黑名单，理由见模块 docstring。
INCLUDE_TOP_DIRS = (
    "app",
    "gradle",
    "tools",
    "docs",
    "editor-asset",
    ".cursor",
    ".agents",
    ".codex",
)

#: 允许进包的顶层文件（构建入口 + 说明 + git 属性）。都是小文件，逐个列比留通配安全。
INCLUDE_TOP_FILES = (
    ".gitattributes",
    ".gitignore",
    "build.gradle.kts",
    "settings.gradle.kts",
    "gradle.properties",
    "gradlew",
    "gradlew.bat",
    "README.md",
)

#: 任意层级出现就整棵跳过的目录名。`build` / `out` / `__pycache__` 是生成物；
#: `.tmp*` / `tmp*` / `artifacts` / `saved` 是本项目长期用来放取证截图的垃圾场
#: （2026-12-02 实测 `.tmp-shots` 单目录 17.4 GB）。
EXCLUDE_DIR_NAMES = (
    "build",
    "out",
    "artifacts",
    "saved",
    "tmp",
    "tmp-shots",
    ".gradle",
    ".kotlin",
    ".idea",
    "__pycache__",
    "node_modules",
    ".venv",
)

#: 前缀排除（POSIX 相对路径，小写）。这些**不是**垃圾，而是"太大 / 不应再分发 / 机器特定"。
#: 每条都写明理由，避免下一个人以为漏了什么。
EXCLUDE_PREFIXES = (
    # 模拟器运行时与 AVD：新机器按 README 自己装（7.30 GB + 12.5 GB，且 AVD 里有绝对路径）
    "docs/emulator/pico-sdk",
    "docs/emulator/pico-sdk-6.1.0",
    "docs/emulator/avd",
    "docs/emulator/installers",
    # 商业软件安装副本与提取资源：EULA 禁止再分发（见 .cursor/rules/algorithm-provenance.mdc）
    "docs/example",
    "reasource",
    # 官方 CLI 语料里的 6.2 是指向 %USERPROFILE%\\.pico\\6.2 的目录联接（实测 9.87 GB），
    # 跟过去会让包变成 10 GB；6.1 那层（187 MB）才是要带的正文语料
    "docs/pico-cli-corpus/pico-sdk/6.2",
)

#: 精确排除的文件（机器特定 / 密钥 / 旧截图）。
EXCLUDE_FILES = (
    # 写的是本机 SDK 与 .pico 的绝对路径，到新机器必然是错的
    "local.properties",
    # 真实 Tripo API key（`.env.example` 是模板，保留）
    "tools/tripo3d/.env",
    # 6.3 MB 的旧模拟器截图，对开发无用
    "docs/emulator/_live.png",
)

#: 包内仓库目录名。**故意只用 13 个字符**：官方 CLI 语料里有 200+ 字符的文件名，
#: 加前缀后总路径必须留在 Windows 默认 MAX_PATH=260 以内（2026-12-02 实测：
#: 用 `SpaceTraveler-devpack-YYYY-MM-DD/SpaceTraveler/` 时最长 279 字符，PowerShell 的
#: `Remove-Item` / 资源管理器解压会失败；缩到 13 字符后最长 249，普通解压也能过）。
ARCHIVE_ROOT = "SpaceTraveler"

#: 包内说明与清单的文件名（放在仓库根，与 `README.md` 并列）。
README_NAME = "DEVPACK-README.md"
MANIFEST_NAME = "DEVPACK-MANIFEST.txt"

#: 超过这个字符数就打印警告：换一个更深的解压目录仍可能踩 MAX_PATH。
MAX_PATH_WARN = 250

#: 包内要按 `.cursor/skills/` 覆盖同步的目录。
#: 实测 2026-12-02：`.agents/skills` 是 `.cursor/skills` 的**旧副本**
#: （emulator-screenshot 6548 B vs 17893 B、model-generation 54314 B vs 61459 B），
#: 带原样进包会让只认 `.agents` 的客户端读到过期步骤。同步只发生在 **zip 内**，
#: 不改工作区——避免"打包顺手改了仓库"这种隐性副作用。
SKILL_SYNC_FROM = ".cursor/skills"
SKILL_SYNC_TO = ".agents/skills"

#: 已经压缩过的扩展名：用 STORED 直接存，省 CPU 且体积几乎不变。
#: 2026-11-10 实测（旧整包）：`system.img` 能压到 48%，但 `userdata-qemu.img.qcow2` 只到 88%；
#: 本包里的 `.glb` / `.png` / `.jpg` / `.bin` 同类，deflate 只值 2–5%。
STORED_SUFFIXES = (
    ".png",
    ".jpg",
    ".jpeg",
    ".webp",
    ".glb",
    ".bin",
    ".zip",
    ".7z",
    ".gz",
    ".pack",
    ".idx",
    ".mp4",
    ".wav",
    ".bundle",
)

FILE_ATTRIBUTE_REPARSE_POINT = 0x400


@dataclass
class PackEntry:
    """一个待写入 zip 的条目。"""

    archive_name: str  #: zip 内的 POSIX 路径（含 `SpaceTraveler/` 前缀）
    source_path: Path  #: 磁盘上的真实来源（可能被 skill 同步改指到 `.cursor/`）
    relative_path: str  #: 相对仓库根的 POSIX 路径，用于统计与清单
    size: int


@dataclass
class PackPlan:
    """清单汇总，用于打包前的报告与断言。"""

    entries: list[PackEntry] = field(default_factory=list)
    skipped_reparse: list[str] = field(default_factory=list)
    git_dir_files: int = 0


def _is_reparse_point(path: Path) -> bool:
    """目录联接 / 符号链接 / OneDrive 占位文件都算 reparse point。

    必须跳过：`docs/pico-cli-corpus/pico-sdk/6.2` 实测是指向 `%USERPROFILE%\\.pico\\6.2`
    的联接（9.87 GB）。走进去会把整棵模拟器树打进包，而 zip 里存的是"链接指向的内容"，
    对方解出来是 10 GB 的假副本。
    """
    try:
        st = path.lstat()
    except OSError:
        return False
    return bool(getattr(st, "st_file_attributes", 0) & FILE_ATTRIBUTE_REPARSE_POINT)


def _excluded(relative: str, name: str) -> bool:
    """判断一个路径是否该排除（`relative` 是相对仓库根的 POSIX 小写路径）。"""
    if name.lower() in EXCLUDE_DIR_NAMES:
        return True
    if relative in EXCLUDE_FILES:
        return True
    return any(relative == p or relative.startswith(p + "/") for p in EXCLUDE_PREFIXES)


def _skill_source(relative: str, repo: Path) -> Path | None:
    """`.agents/skills/...` 改指到 `.cursor/skills/...`（存在才改）。"""
    prefix = SKILL_SYNC_TO + "/"
    if not relative.startswith(prefix):
        return None
    candidate = repo / SKILL_SYNC_FROM / relative[len(prefix):]
    return candidate if candidate.is_file() else None


def collect(repo: Path, include_git: bool) -> PackPlan:
    """按白名单收集待打包文件。"""
    plan = PackPlan()
    error: list[str] = []

    def walk(directory: Path, relative_dir: str) -> None:
        try:
            children = sorted(directory.iterdir(), key=lambda p: p.name.lower())
        except OSError as exc:
            error.append(f"{relative_dir}: {exc}")
            return
        for child in children:
            name = child.name
            relative = f"{relative_dir}/{name}" if relative_dir else name
            lowered = relative.lower()
            if child.is_dir():
                if _is_reparse_point(child):
                    plan.skipped_reparse.append(relative)
                    continue
                if _excluded(lowered, name):
                    continue
                walk(child, relative)
                continue
            if not child.is_file():
                continue
            if _excluded(lowered, name):
                continue
            source = _skill_source(lowered, repo) or child
            plan.entries.append(
                PackEntry(
                    archive_name=relative,
                    source_path=source,
                    relative_path=relative,
                    size=source.stat().st_size,
                )
            )

    for top in INCLUDE_TOP_DIRS:
        root = repo / top
        if not root.is_dir():
            continue
        if _is_reparse_point(root):
            plan.skipped_reparse.append(top)
            continue
        walk(root, top)

    for top in INCLUDE_TOP_FILES:
        path = repo / top
        if path.is_file() and not _excluded(top.lower(), top):
            plan.entries.append(
                PackEntry(
                    archive_name=top,
                    source_path=path,
                    relative_path=top,
                    size=path.stat().st_size,
                )
            )

    # 官方语料（gitignore，但属于"模拟器相关知识库"）。单独加，因为它不在顶层白名单里？
    # 不：`docs` 已在白名单，这里只是把 6.1 那层显式校验一下，缺了要能报出来。
    corpus = repo / "docs/pico-cli-corpus/pico-sdk/6.1"
    if not corpus.is_dir():
        print("[warn] 找不到 docs/pico-cli-corpus/pico-sdk/6.1（官方语料没随仓库携带？）")
    if not (repo / "docs/knowledge-base/pico-emulator").is_dir():
        print("[error] 找不到 docs/knowledge-base/pico-emulator：模拟器知识库缺失，拒绝出包")
        raise SystemExit(2)

    if include_git:
        git_dir = repo / ".git"
        if git_dir.is_dir():
            for path in sorted(git_dir.rglob("*")):
                if path.is_symlink() or not path.is_file():
                    continue
                relative = path.relative_to(repo).as_posix()
                plan.entries.append(
                    PackEntry(
                        archive_name=relative,
                        source_path=path,
                        relative_path=relative,
                        size=path.stat().st_size,
                    )
                )
                plan.git_dir_files += 1
        else:
            print("[warn] --include-git 默认开启但找不到 .git，按不带历史处理")

    for message in error:
        print(f"[warn] 读取失败（已跳过）：{message}")
    return plan


def _category(relative: str) -> str:
    """统计用的粗分类（报告里按它看体积都花在哪）。"""
    if relative.startswith(".git/"):
        return ".git 历史"
    if relative.startswith("docs/pico-cli-corpus/"):
        return "官方语料"
    if relative.startswith("docs/knowledge-base/"):
        return "知识库"
    if relative.startswith("docs/"):
        return "项目文档"
    if relative.startswith(("app/", "editor-asset/", "gradle/")):
        return "源码与资产"
    if relative.startswith("tools/"):
        return "工具脚本"
    if relative.startswith((".cursor/", ".agents/", ".codex/")):
        return "skill / rule"
    return "根文件"


def build_readme(repo: Path, plan: PackPlan, stamp: str) -> str:
    """包内 README：模板在 `tools/env/devpack/DEVPACK-README.md`，这里只做占位替换。"""
    template = repo / "tools/env/devpack/DEVPACK-README.md"
    if not template.is_file():
        raise SystemExit(f"[error] 找不到包内说明模板：{template}")
    text = template.read_text(encoding="utf-8")
    total_mb = sum(e.size for e in plan.entries) / (1024 * 1024)
    replacements = {
        "{{DATE}}": stamp,
        "{{FILE_COUNT}}": f"{len(plan.entries):,}",
        "{{TOTAL_MB}}": f"{total_mb:,.1f}",
    }
    for key, value in replacements.items():
        text = text.replace(key, value)
    return text


def build_manifest(plan: PackPlan, stamp: str, include_git: bool) -> str:
    """逐文件清单。用于对方解包后核对"我拿到的是不是打包时那批文件"。"""
    lines: list[str] = [
        f"# SpaceTraveler 开发包清单（{stamp}）",
        "",
        "## 范围",
        "",
        "- 顶层目录白名单：" + "、".join(f"`{d}`" for d in INCLUDE_TOP_DIRS),
        "- 顶层文件白名单：" + "、".join(f"`{f}`" for f in INCLUDE_TOP_FILES),
        "- `.git` 历史：" + ("包含" if include_git else "不包含"),
        "",
        "## 排除（逐条理由见 tools/env/build_devpack.py 的常量注释）",
        "",
    ]
    lines += [f"- `{item}`（目录联接 / 符号链接，跳过）" for item in plan.skipped_reparse]
    lines += [f"- `{item}`" for item in EXCLUDE_PREFIXES]
    lines += [f"- `{item}`（精确排除）" for item in EXCLUDE_FILES]
    lines += ["", f"## 文件（{len(plan.entries):,} 条）", "", "```"]
    for entry in sorted(plan.entries, key=lambda e: e.relative_path.lower()):
        lines.append(f"{entry.size:>12}  {entry.relative_path}")
    lines += ["```", ""]
    return "\n".join(lines)


def write_zip(
    repo: Path,
    plan: PackPlan,
    out_path: Path,
    stamp: str,
    include_git: bool,
) -> int:
    """写 zip。压缩级别 1：默认级别在几百 MB 上只换来 2–3% 体积，却慢数倍。

    @return 包内最长路径的字符数（用于 MAX_PATH 警告，见 [MAX_PATH_WARN]）。
    """
    longest = 0
    tmp_path = out_path.with_suffix(".zip.part")
    with zipfile.ZipFile(
        tmp_path, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=1, allowZip64=True
    ) as archive:
        readme_name = f"{ARCHIVE_ROOT}/{README_NAME}"
        manifest_name = f"{ARCHIVE_ROOT}/{MANIFEST_NAME}"
        archive.writestr(readme_name, build_readme(repo, plan, stamp))
        archive.writestr(manifest_name, build_manifest(plan, stamp, include_git))
        longest = max(longest, len(readme_name), len(manifest_name))
        for entry in plan.entries:
            arcname = f"{ARCHIVE_ROOT}/{entry.archive_name}"
            longest = max(longest, len(arcname))
            if entry.archive_name.lower().endswith(STORED_SUFFIXES):
                # 已经压缩过的：直接存，避免几百 MB 上白烧 CPU 却只省 2–5%
                info = zipfile.ZipInfo.from_file(entry.source_path, arcname)
                info.compress_type = zipfile.ZIP_STORED
                with entry.source_path.open("rb") as source, archive.open(info, "w") as target:
                    while True:
                        chunk = source.read(1 << 20)
                        if not chunk:
                            break
                        target.write(chunk)
            else:
                archive.write(entry.source_path, arcname, compresslevel=1)
    os.replace(tmp_path, out_path)
    return longest


def sha256_of(path: Path) -> str:
    """算 sha256（分块读，避免把几百 MB 一次性读进内存）。"""
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1 << 20), b""):
            digest.update(chunk)
    return digest.hexdigest()


def main() -> int:
    parser = argparse.ArgumentParser(description="打并行开发包（不含模拟器二进制）")
    parser.add_argument(
        "--out-dir",
        default="",
        help="输出目录；默认 <仓库父目录>/_devpack（放在仓库外，免得被 git / 索引看见）",
    )
    parser.add_argument("--no-git", action="store_true", help="不带 .git 历史")
    parser.add_argument("--dry-run", action="store_true", help="只统计体积，不写 zip")
    args = parser.parse_args()

    repo = Path(__file__).resolve().parents[2]
    stamp = _dt.date.today().isoformat()
    out_dir = Path(args.out_dir) if args.out_dir else repo.parent / "_devpack"
    out_path = out_dir / f"SpaceTraveler-devpack-{stamp}.zip"

    plan = collect(repo, include_git=not args.no_git)

    buckets: dict[str, list[int]] = {}
    for entry in plan.entries:
        bucket = buckets.setdefault(_category(entry.relative_path), [0, 0])
        bucket[0] += 1
        bucket[1] += entry.size

    print(f"仓库：{repo}")
    print(f"日期：{stamp}")
    print(f"条目：{len(plan.entries):,}（其中 .git {plan.git_dir_files:,} 个）")
    print("")
    print(f"{'分类':<16}{'文件数':>8}{'体积 MB':>12}")
    for name, (count, size) in sorted(buckets.items(), key=lambda kv: -kv[1][1]):
        print(f"{name:<16}{count:>8,}{size / 1048576:>12,.1f}")
    total = sum(e.size for e in plan.entries)
    print(f"{'合计':<16}{len(plan.entries):>8,}{total / 1048576:>12,.1f}")
    if plan.skipped_reparse:
        print("\n跳过的目录联接：")
        print("\n".join(f"  - {item}" for item in plan.skipped_reparse))

    # 出包前的硬断言：这几条混进去就等于把"不该给别人的东西"给出去了，
    # 事后没法从 zip 里悄悄删掉（对方可能已经拿到）。
    forbidden = [
        e.relative_path
        for e in plan.entries
        if e.relative_path.lower()
        in {"local.properties", "tools/tripo3d/.env", "docs/emulator/avd", "reasource"}
        or e.relative_path.lower().startswith(("docs/emulator/pico-sdk/", "docs/example/"))
    ]
    if forbidden:
        print("\n[error] 包里混进了禁止项，拒绝出包：")
        print("\n".join(f"  - {item}" for item in forbidden[:20]))
        return 2

    if args.dry_run:
        print("\n--dry-run：未写 zip。")
        return 0

    out_dir.mkdir(parents=True, exist_ok=True)
    if out_path.exists():
        out_path.unlink()
    print(f"\n写 zip：{out_path}")
    longest = write_zip(repo, plan, out_path, stamp, include_git=not args.no_git)
    if longest > MAX_PATH_WARN:
        # 官方语料里有 200+ 字符的文件名。这里只作提醒：真正的判据是"解压到短路径"，
        # 因为 MAX_PATH 算的是**解压目标**的绝对路径，不是 zip 内的相对路径。
        print(
            f"[warn] 包内最长相对路径 {longest} 字符；"
            f"解压目标目录请用短路径（建议 `D:\\SpaceTraveler`），否则 Windows 默认 260 会截断"
        )

    size = out_path.stat().st_size
    digest = sha256_of(out_path)
    sidecar = out_path.with_suffix(".zip.sha256.txt")
    sidecar.write_text(
        f"{digest}  {out_path.name}\n"
        f"# 生成：tools/env/build_devpack.py（{stamp}）\n"
        f"# 未压缩体积 {total / 1048576:,.1f} MB / {len(plan.entries):,} 条目；"
        f"压缩率 {size / max(total, 1) * 100:.1f}%\n",
        encoding="utf-8",
    )
    print(f"完成：{size / 1048576:,.1f} MB（压缩率 {size / max(total, 1) * 100:.1f}%）")
    print(f"SHA256：{digest}")
    print(f"校验文件：{sidecar}")
    return 0


if __name__ == "__main__":
    sys.exit(main())

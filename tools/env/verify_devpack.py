#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""校验 `tools/env/build_devpack.py` 打出来的开发包。

## 为什么要有它

zip 能解开 ≠ 包能用。2026-11-10 打整包搬机包时就踩过两次：
① 在模拟器运行中打包，qcow2 是"撕裂"镜像（CRC 一比对就露馅）；
② 只比 zip 的 sha256，那只证明"传输没坏"，不证明"内容对"。

本脚本判四件事，任何一条不过就退出码 1：

1. **禁止项没混进来**（密钥 / 机器配置 / EULA 禁再分发的副本 / 模拟器运行时）。
2. **必备条目齐全**（构建入口、skill、rule、模拟器知识库、官方语料）。
3. **CRC 自检通过**（`testzip()`：逐条目解压并校验 CRC，能抓出写坏 / 截断的条目）。
4. **`.agents/skills` 与 `.cursor/skills` 内容一致**（打包时做过的同步真的生效了）。

## 用法

    python tools/env/verify_devpack.py <zip>
    python tools/env/verify_devpack.py <zip> --fast        # 跳过逐条目 CRC（只查清单）
    python tools/env/verify_devpack.py <zip> --repo E:\\pico\\SpaceTraveler
                                                          # 额外与源仓库逐字节抽样比对
"""

from __future__ import annotations

import argparse
import hashlib
import sys
import zipfile
from pathlib import Path

#: 一旦在包里出现就拒绝的片段（相对 `SpaceTraveler/` 的 POSIX 路径，小写比较）。
FORBIDDEN_PREFIXES = (
    "local.properties",
    "tools/tripo3d/.env",
    "docs/emulator/pico-sdk/",
    "docs/emulator/pico-sdk-6.1.0/",
    "docs/emulator/avd/",
    "docs/emulator/installers/",
    "docs/example/",
    "reasource/",
    "docs/pico-cli-corpus/pico-sdk/6.2/",
)

#: 缺了就算包不完整（这些是"新机器能不能开工"的硬前置）。
#: 路径一律相对**仓库根**（包内是 `SpaceTraveler/` 这一层）。
REQUIRED_PATHS = (
    "DEVPACK-README.md",
    "DEVPACK-MANIFEST.txt",
    "README.md",
    "settings.gradle.kts",
    "build.gradle.kts",
    "gradle.properties",
    "gradlew.bat",
    "gradle/wrapper/gradle-wrapper.properties",
    "gradle/libs.versions.toml",
    "app/build.gradle.kts",
    "app/src/main/AndroidManifest.xml",
    "editor-asset/build.gradle",
    "tools/index/build_index.py",
    "tools/iteration/iteration_ledger.py",
    "tools/iteration/context_meter.py",
    "tools/emulator/restart-clean.ps1",
    "tools/emulator/shot.py",
    "tools/debug/send-command.ps1",
    "tools/env/build_devpack.py",
    ".cursor/rules/skill-triggers.mdc",
    ".cursor/skills/spatial-app-dev/SKILL.md",
    ".cursor/skills/emulator-screenshot/SKILL.md",
    ".cursor/skills/autonomous-iteration/SKILL.md",
    ".agents/skills/spatial-app-dev/SKILL.md",
    "docs/knowledge-base/pico-emulator/01-capability.md",
    "docs/knowledge-base/pico-emulator/02-environment.md",
    "docs/knowledge-base/pico-emulator/05-observed-limits.md",
    "docs/knowledge-base/pico-emulator/06-api-surface.md",
    "docs/knowledge-base/pico-spatial-runtime/05-toolchain.md",
    "docs/pico-cli-corpus/README.md",
    "docs/pico-cli-corpus/pico-sdk/6.1/agent-vault/spatial/experience/index.md",
    "docs/handover/portable-dev-environment.md",
)

#: 包内仓库目录名，与 `build_devpack.py` 的 `ARCHIVE_ROOT` 必须一致。
ARCHIVE_ROOT = "SpaceTraveler"

#: 要在包里保持逐字节一致的 skill（`.cursor` 是权威，`.agents` 是同步副本）。
SYNCED_SKILLS = (
    "autonomous-iteration",
    "emulator-screenshot",
    "emulator-video",
    "handoff-session",
    "maintain-index",
    "model-generation",
    "organize-requirements",
    "spatial-app-dev",
)

#: `--repo` 抽样比对的条目数上限（全量比对几百 MB 太慢，抽样已能发现"源改过没重打"）。
SAMPLE_COMPARE_COUNT = 40


def _hash_bytes(payload: bytes) -> str:
    """算一段字节的 sha256（只用于"两边是否同一份"的相等判断）。"""
    return hashlib.sha256(payload).hexdigest()


def main() -> int:
    parser = argparse.ArgumentParser(description="校验 SpaceTraveler 开发包")
    parser.add_argument("zip_path", help="开发包 zip 路径")
    parser.add_argument("--fast", action="store_true", help="跳过逐条目 CRC 自检")
    parser.add_argument("--repo", default="", help="源仓库根（可选）：抽样比对源文件哈希")
    args = parser.parse_args()

    problems: list[str] = []
    with zipfile.ZipFile(args.zip_path) as archive:
        names = set(archive.namelist())

        repo_prefix = f"{ARCHIVE_ROOT}/"
        if f"{repo_prefix}DEVPACK-README.md" not in names:
            print(f"[error] 找不到 {repo_prefix}DEVPACK-README.md：这不像 build_devpack.py 打的包")
            return 1

        def with_root(relative: str) -> str:
            """把相对仓库根的路径补上包内的仓库目录名。"""
            return f"{repo_prefix}{relative}"

        # 1) 禁止项。只检查仓库目录下面的条目：README / MANIFEST 正文里必然**提到**
        #    这些名字（说明"为什么不带"），不能把文档内容当成违规。
        for name in sorted(names):
            if not name.startswith(repo_prefix):
                continue
            stripped = name[len(repo_prefix):].lower()
            for forbidden in FORBIDDEN_PREFIXES:
                # 目录条目写成 `xxx/`（前缀匹配）；文件名条目写成 `xxx`（必须相等，
                # 否则 `.env` 会把模板 `.env.example` 一起判违规）。
                hit = stripped.startswith(forbidden) if forbidden.endswith("/") else stripped == forbidden
                if hit:
                    problems.append(f"[禁止项] {name}")
                    break

        # 2) 必备条目
        for path in REQUIRED_PATHS:
            if with_root(path) not in names:
                problems.append(f"[缺失] {path}")

        # 3) CRC 自检（逐条目解压校验，能抓出写坏 / 截断）
        if not args.fast:
            bad = archive.testzip()
            if bad is not None:
                problems.append(f"[CRC] 条目损坏：{bad}")

        # 4) skill 同步：`.agents/skills` 必须是 `.cursor/skills` 的同一份
        for skill in SYNCED_SKILLS:
            canonical = with_root(f".cursor/skills/{skill}/SKILL.md")
            mirrored = with_root(f".agents/skills/{skill}/SKILL.md")
            if canonical not in names or mirrored not in names:
                problems.append(f"[缺失] skill 副本不全：{skill}")
                continue
            if _hash_bytes(archive.read(canonical)) != _hash_bytes(archive.read(mirrored)):
                problems.append(f"[未同步] {skill}: .agents 与 .cursor 内容不一致")

        # 5) 可选：与源仓库抽样比对（抓"源改过但包没重打"）
        if args.repo:
            repo = Path(args.repo)
            compared = 0
            for name in sorted(names):
                if compared >= SAMPLE_COMPARE_COUNT:
                    break
                if not name.startswith(repo_prefix):
                    continue
                relative = name[len(repo_prefix):]
                # `.agents/skills` 在源仓库里是旧副本（打包时才同步），比它必然不一致；
                # `.git` 有大量被 git 自己改写的文件；包内说明与清单是打包时**生成**的，
                # 源仓库里没有。这三类都跳过。
                if relative.startswith((".agents/skills/", ".git/")):
                    continue
                if relative in ("DEVPACK-README.md", "DEVPACK-MANIFEST.txt"):
                    continue
                source = repo / relative
                if not source.is_file():
                    problems.append(f"[与源不一致] {relative}（源文件不存在）")
                elif _hash_bytes(archive.read(name)) != _hash_bytes(source.read_bytes()):
                    problems.append(f"[与源不一致] {relative}")
                compared += 1
            print(f"抽样比对：{compared} 条")

        entry_count = sum(1 for name in names if name.startswith(repo_prefix))
        payload = sum(info.file_size for info in archive.infolist())
        print(f"条目：{entry_count:,}（含说明与清单共 {len(names):,}）")
        print(f"解压后：{payload / 1048576:,.1f} MB")

    if problems:
        print("")
        print(f"校验失败：{len(problems)} 条问题")
        for item in problems[:40]:
            print(f"  {item}")
        if len(problems) > 40:
            print(f"  … 另有 {len(problems) - 40} 条")
        return 1

    print("校验通过：无禁止项、必备条目齐全、CRC 正常、skill 副本已同步。")
    return 0


if __name__ == "__main__":
    sys.exit(main())

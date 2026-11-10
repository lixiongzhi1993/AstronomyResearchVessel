"""校验搬运用的 zip 包：排除项没混进来、必备项在、大文件 CRC 与源文件一致。

为什么需要它：20 GB 的包手工检查不现实，而"文件生成了"不等于"内容对了"。
三件事必须机器判：
  1. 禁止分发的 / 含密钥的 / 纯产物目录是否真的没进包（漏一个就可能是合规事故）；
  2. 必备的运行文件（模拟器、AVD、知识库、源码）是否都在；
  3. 最大的几个文件 CRC32 是否与源文件一致（zip 的中央目录里存着 CRC，可直接比）。

用法：
    python tools/env/verify-transfer-zip.py E:\\st-transfer\\SpaceTraveler-2026-11-10.zip

退出码 0 = 全部通过；1 = 有问题（逐条打印）。
"""

from __future__ import annotations

import sys
import zipfile
import zlib
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]

# 这些片段出现在条目路径里就算"不该进包"。用片段而不是完整路径，
# 是因为 zip 条目带 `SpaceTraveler/` 前缀，且大小写由 bsdtar 原样保留。
FORBIDDEN = [
    "/.git/",                  # 用户明确要求不带历史
    "/REASource/",             # 商业游戏提取资源，禁止分发
    "/docs/example/",          # SpaceEngine 安装副本，EULA 禁止再分发
    "/local.properties",       # 本机 Android SDK 路径，换机器是错的
    "/.tmp-shots/",
    "/.tmp-sdk/",
    "/.tmp-sdk-core/",
    "/.tmp/",
    "/build/",                 # Gradle / Python 构建产物
    "/out/",                   # 预研工程的渲染产物（可再生）
    "/__pycache__/",
    "/snapshots/",             # AVD 快照：冷启动路径用不到，且可能带坏状态
    "/build-log.txt",
]

# 按**路径段**精确匹配的禁止项。上面用片段匹配，遇到 `.env` 这种会误伤
# `.env.example`，所以密钥文件单列在这里判。
FORBIDDEN_SEGMENTS = [
    ".env",                    # 真实 API 密钥（.env.example 是模板，允许）
    ".gradle",
    ".kotlin",
]

# 必须存在的条目（相对 `SpaceTraveler/`），断一个这个包就没法直接用。
REQUIRED = [
    "README.md",
    "app/build.gradle.kts",
    "app/src/main/java/com/spacetraveler/platform/SpatialApplication.kt",
    "gradlew.bat",
    "gradle/libs.versions.toml",
    "docs/handover/portable-dev-environment.md",
    "docs/handover/environment-setup.md",
    "docs/knowledge-base/README.md",
    "docs/knowledge-base/pico-emulator/05-observed-limits.md",
    "docs/pico-cli-corpus/.pico-env.json",
    "docs/pico-cli-corpus/pico-sdk/6.1/agent-vault/spatial/experience/index.md",
    "docs/emulator/README.md",
    "docs/emulator/pico-sdk/emulator/emulator.exe",
    "docs/emulator/pico-sdk/platform-tools/adb.exe",
    "docs/emulator/avd/Pico.ini",
    "docs/emulator/avd/Pico.avd/config.ini",
    "docs/emulator/avd/Pico.avd/userdata-qemu.img.qcow2",
    "tools/emulator/restart-clean.ps1",
    "tools/emulator/relocate-avd-paths.ps1",
]

# 逐字节校验的最大的几个文件（CRC32 从 zip 中央目录读，源文件现算）。
# 只挑"错了就一定用不了"的那几个：模拟器本体 + 系统盘 + 数据盘。
CRC_CHECK = [
    "docs/emulator/pico-sdk/emulator/emulator.exe",
    "docs/emulator/avd/Pico.avd/userdata-qemu.img.qcow2",
    "docs/emulator/avd/Pico.avd/system.img.qcow2",
    "docs/emulator/avd/Pico.ini",
]


def crc32_of_file(path: Path, chunk: int = 8 * 1024 * 1024) -> int:
    value = 0
    with path.open("rb") as handle:
        while True:
            block = handle.read(chunk)
            if not block:
                break
            value = zlib.crc32(block, value)
    return value & 0xFFFFFFFF


def main(argv: list[str]) -> int:
    if len(argv) != 2:
        print(__doc__)
        return 1
    archive_path = Path(argv[1])
    problems: list[str] = []

    with zipfile.ZipFile(archive_path) as archive:
        infos = archive.infolist()
        names = [info.filename for info in infos]
        print(f"包：{archive_path}")
        print(f"条目：{len(names)}   解压后合计：{sum(i.file_size for i in infos) / 1024 ** 3:.2f} GB")
        print(f"包体积：{archive_path.stat().st_size / 1024 ** 3:.2f} GB")

        lookup = {info.filename: info for info in infos}

        # 1) 禁止项
        leaked = []
        for name in names:
            normalized = "/" + name.replace("\\", "/").lstrip("/")
            hit = next((fragment for fragment in FORBIDDEN if fragment in normalized), None)
            if hit is None:
                segments = [part for part in normalized.split("/") if part]
                hit = next((seg for seg in FORBIDDEN_SEGMENTS if seg in segments), None)
                if hit is not None:
                    hit = f"/{hit}/"
            if hit is not None:
                leaked.append((name, hit))
        if leaked:
            problems.append(f"不该进包的条目 {len(leaked)} 个")
            for name, fragment in leaked[:10]:
                print(f"  [泄漏] {name}  (命中 {fragment})")
        else:
            print("[ok] 排除项全部生效（.git / REASource / docs/example / .env / build / out / snapshots 均无）")

        # 2) 必备项
        missing = [rel for rel in REQUIRED if f"SpaceTraveler/{rel}" not in lookup]
        if missing:
            problems.append(f"缺 {len(missing)} 个必备条目")
            for rel in missing:
                print(f"  [缺失] {rel}")
        else:
            print(f"[ok] {len(REQUIRED)} 个必备条目都在")

        # 3) CRC
        for rel in CRC_CHECK:
            entry = lookup.get(f"SpaceTraveler/{rel}")
            if entry is None:
                problems.append(f"CRC 检查目标缺失：{rel}")
                continue
            source = REPO / rel
            if not source.exists():
                print(f"[skip] 源文件不存在，跳过 CRC：{rel}")
                continue
            actual = crc32_of_file(source)
            if actual == entry.CRC:
                print(f"[ok] CRC 一致 {rel}  ({entry.CRC:08x})")
            else:
                problems.append(f"CRC 不一致：{rel}")
                print(f"[!!] CRC 不一致 {rel}  源={actual:08x} 包内={entry.CRC:08x}")

    print()
    if problems:
        print("结果：失败")
        for item in problems:
            print("  -", item)
        return 1
    print("结果：全部通过")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))

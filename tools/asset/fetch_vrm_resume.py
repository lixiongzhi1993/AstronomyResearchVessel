"""按 GLB 头里的总长度续传 VRM 文件，直到完整（网络经常在中途断开）。

用法：
    python tools/asset/fetch_vrm_resume.py <输出目录> <url> [<url> ...]

- 已完整则跳过；不完整用 HTTP Range 续传。
- 只校验 GLB 头部声明长度 == 实际大小，不做内容校验（内容校验交给使用方）。
"""

import os
import struct
import subprocess
import sys


# 单次请求的超时（秒）。镜像经常在 30–60 s 时断流，短一点能更快重试。
REQUEST_TIMEOUT_SECONDS = 60

# 单个文件最多重试次数。2 MB/s 时 20 MB 要 ~10 s，60 s 一刀一般 2–3 次能补齐。
MAX_ATTEMPTS_PER_FILE = 12


def glb_total_length(path):
    """返回 (实际字节数, 头部声明字节数)；头部不可解析时声明长度返回 None。"""
    actual = os.path.getsize(path) if os.path.exists(path) else 0
    if actual < 12:
        return actual, None
    with open(path, "rb") as handle:
        header = handle.read(12)
    magic, _version, total = struct.unpack("<4sII", header)
    if magic != b"glTF":
        return actual, None
    return actual, total


def fetch_one(target_path, url):
    for attempt in range(1, MAX_ATTEMPTS_PER_FILE + 1):
        actual, total = glb_total_length(target_path)
        if total is not None and actual == total:
            print(f"OK   {os.path.basename(target_path)} {actual} bytes")
            return True
        actual, total = glb_total_length(target_path)
        if total is not None and actual > total:
            # 服务器忽略了 Range 又把整个文件拼到已下载内容后面：只能从头来一遍。
            print(f"  restart {os.path.basename(target_path)}: {actual} > {total}")
            os.remove(target_path)
            actual, total = 0, None
        command = ["curl.exe", "-s", "-L", "--max-time", str(REQUEST_TIMEOUT_SECONDS)]
        if os.path.exists(target_path) and actual > 0:
            command += ["-C", "-"]
        command += ["-o", target_path, url]
        subprocess.run(command, check=False)
        actual, total = glb_total_length(target_path)
        print(f"  try {attempt}: {os.path.basename(target_path)} {actual}/{total}")
    actual, total = glb_total_length(target_path)
    print(f"FAIL {os.path.basename(target_path)} {actual}/{total}")
    return False


def main():
    if len(sys.argv) < 3:
        print(__doc__)
        return 1
    output_dir = sys.argv[1]
    os.makedirs(output_dir, exist_ok=True)
    results = []
    for url in sys.argv[2:]:
        target = os.path.join(output_dir, os.path.basename(url))
        results.append(fetch_one(target, url))
    return 0 if all(results) else 2


if __name__ == "__main__":
    sys.exit(main())

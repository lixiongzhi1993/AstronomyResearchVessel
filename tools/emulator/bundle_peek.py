# -*- coding: utf-8 -*-
"""只读：把 editor-asset.bundle（zip + zstd）里的条目解出来做检查。

用法：
  python tools/emulator/bundle_peek.py <条目名后缀> [--grep 关键词] [--list]
"""
import sys
import zipfile

import zstandard


def read_entry(path: str, info: zipfile.ZipInfo) -> bytes:
    """按 zip 本地文件头手工定位压缩块，再用 zstd 解（zipfile 不认 compress_type=93）。"""
    with open(path, "rb") as handle:
        handle.seek(info.header_offset)
        header = handle.read(30)
        name_length = int.from_bytes(header[26:28], "little")
        extra_length = int.from_bytes(header[28:30], "little")
        handle.seek(info.header_offset + 30 + name_length + extra_length)
        payload = handle.read(info.compress_size)
    return zstandard.ZstdDecompressor().decompress(payload, max_output_size=info.file_size)


def main() -> None:
    path = r"E:\pico\SpaceTraveler\editor-asset\build\spatial\bundle\editor-asset.bundle"
    args = sys.argv[1:]
    want = args[0] if args else "shader_origin_mtlx.data"
    keyword = None
    if "--grep" in args:
        keyword = args[args.index("--grep") + 1]
    exact = None
    if "--entry" in args:
        exact = args[args.index("--entry") + 1]

    with zipfile.ZipFile(path) as bundle:
        for info in bundle.infolist():
            if exact is not None:
                if info.filename != exact:
                    continue
            elif not info.filename.endswith(want):
                continue
            raw = read_entry(path, info)
            text = raw.decode("utf-8", errors="replace")
            if keyword and keyword not in text:
                continue
            print("=" * 20, info.filename, len(raw), "bytes")
            print(text)


if __name__ == "__main__":
    main()

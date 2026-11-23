"""把 `editor-asset.bundle`（zip + zstd）里的清单与参数表打出来。

为什么需要它：材质参数名**在运行期不可枚举**（`getParameterNames()` 返回空数组，
见 KB 06 §4.0.10），只能从打包产物的 `AssetInfo.json` / `*.parameterinfo` 里抄。
改完 `.usda` / `.glsl` 后，这两个文件是唯一能确认「节点是否进 bundle、参数名拼写、
贴图槽名」的地方。

用法：

    python tools/debug/bundle_info.py editor-asset/build/spatial/bundle/editor-asset.bundle
    python tools/debug/bundle_info.py <bundle> --grep horizon      # 只打含该词的条目
    python tools/debug/bundle_info.py <bundle> --paraminfo          # 打印每份材质的参数表全文

为什么不用 `zipfile`：bundle 是 zip 容器（method 93 = zstd），Python 3.12 的
`zipfile` 不认 93，读出来是坏数据；这里手工读 local header 再用 `zstandard` 解压。
"""

from __future__ import annotations

import struct
import sys

import zstandard

LOCAL_HEADER_SIGNATURE = 0x04034B50
STREAMING_SIZE = 0


def iter_entries(raw: bytes):
    """按 zip local header 逐个产出 (文件名, 内容解压后字节)。

    只支持本工具需要的两个压缩方法：0（store）与 93（zstd）。
    逐条向后走，遇到非法签名就停 —— bundle 里不会出现 data descriptor 的写法。
    """
    offset = 0
    total = len(raw)
    while offset + 30 <= total:
        (signature,) = struct.unpack_from("<I", raw, offset)
        if signature != LOCAL_HEADER_SIGNATURE:
            return
        (_, _, method, _, _, _, comp_size, uncomp_size, name_len, extra_len) = struct.unpack_from(
            "<HHHHHIIIHH", raw, offset + 4
        )
        name_start = offset + 30
        name = raw[name_start : name_start + name_len].decode("utf-8", "replace")
        data_start = name_start + name_len + extra_len
        # 本 bundle 的条目都是「尺寸写死」的，不走 data descriptor（bit 3 = 0），
        # 所以 comp_size 可直接用来切数据。
        if comp_size == STREAMING_SIZE:
            raise SystemExit(f"条目 {name} 用了 data descriptor，本工具不支持")
        blob = raw[data_start : data_start + comp_size]
        offset = data_start + comp_size
        if method == 0:
            yield name, blob
        elif method == 93:
            yield name, zstandard.ZstdDecompressor().decompress(blob, max_output_size=uncomp_size or 0)
        else:
            yield name, b""


def main(argv: list[str]) -> int:
    if len(argv) < 2:
        print(__doc__)
        return 2
    path = argv[1]
    grep = None
    show_paraminfo = False
    i = 2
    while i < len(argv):
        if argv[i] == "--grep" and i + 1 < len(argv):
            grep = argv[i + 1].lower()
            i += 2
        elif argv[i] == "--paraminfo":
            show_paraminfo = True
            i += 1
        else:
            i += 1

    with open(path, "rb") as handle:
        raw = handle.read()

    for name, content in iter_entries(raw):
        if not (name.endswith(".json") or name.endswith(".parameterinfo")):
            continue
        if grep and grep not in name.lower():
            continue
        print(f"=== {name} ({len(content)} B) ===")
        text = content.decode("utf-8", "replace")
        if name.endswith(".parameterinfo") and not show_paraminfo:
            # 参数表很长：默认只打它列到的材质名与参数名，全文要 --paraminfo。
            import json

            try:
                parsed = json.loads(text)
            except json.JSONDecodeError:
                print(text[:2000])
                continue
            for key in ("uniformValues", "samplerParameters"):
                block = parsed.get(key) or {}
                print(f"  {key}: {', '.join(sorted(block)) if block else '（空）'}")
        else:
            print(text)
        print()
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))

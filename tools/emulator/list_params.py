# -*- coding: utf-8 -*-
"""列出 editor-asset.bundle 里指定材质参数表（uniformValues）的键，用于确认哪些参数可写。

用法：python list_params.py            # 只列带 CustomFunction/Probe 参数的那几份
      python list_params.py Dem        # 只列键名包含 Dem 的
"""
import json
import os
import sys
import zipfile

import zstandard

BUNDLE = r"E:\pico\SpaceTraveler\editor-asset\build\spatial\bundle\editor-asset.bundle"
keyword = sys.argv[1] if len(sys.argv) > 1 else ""

with zipfile.ZipFile(BUNDLE) as bundle:
    infos = [info for info in bundle.infolist() if info.filename.endswith("shader_origin_parm_info.data")]
    for info in infos:
        with open(BUNDLE, "rb") as handle:
            handle.seek(info.header_offset)
            header = handle.read(30)
            name_length = int.from_bytes(header[26:28], "little")
            extra_length = int.from_bytes(header[28:30], "little")
            handle.seek(info.header_offset + 30 + name_length + extra_length)
            payload = handle.read(info.compress_size)
        data = json.loads(zstandard.ZstdDecompressor().decompress(payload, max_output_size=info.file_size))
        uniforms = data.get("uniformValues", {})
        keys = sorted(uniforms.keys())
        if not keys:
            continue
        if keyword:
            keys = [key for key in keys if keyword in key]
            if not keys:
                continue
        print("%s  共 %d 个参数" % (info.filename, len(uniforms)))
        print("  " + "  ".join(keys))

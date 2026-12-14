"""临时：打印 GLB 的 bufferView / image / material 细节（排查 INVALID_CONTENT 用）。"""
import json
import struct
import sys

path = sys.argv[1]
data = open(path, "rb").read()
_, _, length = struct.unpack("<III", data[:12])
offset = 12
json_chunk = None
while offset < length:
    clen, ctype = struct.unpack("<II", data[offset : offset + 8])
    if ctype == 0x4E4F534A:
        json_chunk = data[offset + 8 : offset + 8 + clen]
    offset += 8 + clen
j = json.loads(json_chunk.decode("utf-8"))
print("--- bufferViews")
for i, bv in enumerate(j["bufferViews"]):
    print(i, bv)
print("--- images")
for i, im in enumerate(j["images"]):
    print(i, {k: v for k, v in im.items() if k != "uri"}, "uri", (im.get("uri") or "")[:40])
print("--- samplers", j.get("samplers"))
print("--- textures", j.get("textures"))
print("--- materials")
for i, m in enumerate(j["materials"]):
    print(i, json.dumps(m, ensure_ascii=False))

import json
import struct
import sys

path = sys.argv[1]
data = open(path, "rb").read()
magic, ver, length = struct.unpack_from("<III", data, 0)
clen, ctype = struct.unpack_from("<II", data, 12)
j = json.loads(data[20:20 + clen])
print("size", len(data), "declared", length)
print("used", j.get("extensionsUsed"))
print("required", j.get("extensionsRequired"))
print("images", [(i.get("mimeType"), i.get("uri", "<buffer>")) for i in j.get("images", [])])
print("materials", [(m.get("name"), list(m.get("extensions", {}).keys())) for m in j.get("materials", [])])
print("animations", len(j.get("animations", [])))
print("skins", len(j.get("skins", [])))
print("meshes", len(j.get("meshes", [])), "nodes", len(j.get("nodes", [])))

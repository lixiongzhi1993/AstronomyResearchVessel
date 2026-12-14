import json, struct, sys
p = sys.argv[1]
data = open(p, "rb").read()
clen, ctype = struct.unpack_from("<II", data, 12)
j = json.loads(data[20:20+clen])
bad = []
for mi, m in enumerate(j.get("meshes", [])):
    for pi, prim in enumerate(m.get("primitives", [])):
        idx = prim.get("attributes", {}).get("POSITION")
        a = j["accessors"][idx]
        if "min" not in a or "max" not in a:
            bad.append((m.get("name"), pi, idx))
print("position accessors missing min/max:", bad)
print("sampler", j.get("samplers"))
print("buffers", [(b.get("byteLength"), "uri" in b) for b in j.get("buffers", [])])
print("bufferViews", len(j.get("bufferViews", [])))

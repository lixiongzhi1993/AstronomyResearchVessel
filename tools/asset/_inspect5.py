import json, struct, sys
p = sys.argv[1]
data = open(p, "rb").read()
clen, _ = struct.unpack_from("<II", data, 12)
j = json.loads(data[20:20+clen])
for m in j["meshes"]:
    for pi, prim in enumerate(m["primitives"]):
        print(m.get("name"), pi, sorted(prim["attributes"].keys()), "mode", prim.get("mode"), "indices", prim.get("indices"), "mat", prim.get("material"))
print("nodes:")
for i,n in enumerate(j["nodes"]):
    print(i, n.get("name"), "mesh", n.get("mesh"), "children", n.get("children"), "skin", n.get("skin"))

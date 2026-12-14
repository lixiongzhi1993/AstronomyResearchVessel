import json, struct, sys
p = sys.argv[1]
data = open(p, "rb").read()
clen, _ = struct.unpack_from("<II", data, 12)
j = json.loads(data[20:20+clen])
CS = {5120:1,5121:1,5122:2,5123:2,5125:4,5126:4}
NC = {"SCALAR":1,"VEC2":2,"VEC3":3,"VEC4":4,"MAT4":16}
issues=[]
for i,a in enumerate(j["accessors"]):
    bv = j["bufferViews"][a["bufferView"]]
    off = bv.get("byteOffset",0) + a.get("byteOffset",0)
    comp = CS[a["componentType"]]*NC[a["type"]]
    if off % CS[a["componentType"]]:
        issues.append((i,"offset-misaligned",off,a["componentType"]))
    stride = bv.get("byteStride")
    if stride is not None and stride < comp:
        issues.append((i,"bad-stride",stride,comp))
print("issues", issues[:10], "count", len(issues))
for i,bv in enumerate(j["bufferViews"]):
    if bv.get("byteOffset",0) % 4:
        print("bufferView misaligned", i, bv.get("byteOffset"))

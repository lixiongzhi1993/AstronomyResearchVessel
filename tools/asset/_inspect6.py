import zipfile, struct, json, sys
z = zipfile.ZipFile(r"E:\pico\SpaceTraveler\build\tmp_installed.apk")
data = z.read("assets/companion/props_flower_v1.glb")
print("size", len(data))
clen, _ = struct.unpack_from("<II", data, 12)
j = json.loads(data[20:20+clen])
for m in j["meshes"]:
    for pi, prim in enumerate(m["primitives"]):
        print(m.get("name"), pi, sorted(prim["attributes"].keys()))
print("nodes", [(n.get("name"), n.get("mesh"), n.get("children"), n.get("skin")) for n in j["nodes"]])

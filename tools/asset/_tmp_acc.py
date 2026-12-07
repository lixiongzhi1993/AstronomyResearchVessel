import sys, json
from pathlib import Path
sys.path.insert(0, str(Path("tools/asset").resolve()))
from merge_avatar_materials import read_glb
doc, binary = read_glb(sys.argv[1])
mesh = doc["meshes"][1]
for i in (0, 2):
    p = mesh["primitives"][i]
    print("prim", i, "mode", p.get("mode", 4), "material", p.get("material"), "indices", p["indices"])
    for name, acc in p["attributes"].items():
        a = doc["accessors"][acc]
        print("   ", name, "acc", acc, "type", a["type"], "ct", a["componentType"], "norm", a.get("normalized"), "count", a["count"])
    a = doc["accessors"][p["indices"]]
    print("    indices", a["type"], a["componentType"], a["count"])
print("bufferViews", len(doc["bufferViews"]), "buffers", doc["buffers"])
print("accessor count", len(doc["accessors"]))

import sys
from pathlib import Path
sys.path.insert(0, str(Path("tools/asset").resolve()))
from merge_avatar_materials import read_glb
doc, binary = read_glb(sys.argv[1])
for i in (129,130,131,132,133):
    n = doc["nodes"][i]
    print(i, n.get("name"), "mesh=", n.get("mesh"), "skin=", n.get("skin"), "t=", n.get("translation"), "r=", n.get("rotation"), "s=", n.get("scale"), "children=", (n.get("children") or [])[:5])
print("scene", doc["scenes"][0]["nodes"])
print("skins", [(i, len(s["joints"]), s.get("skeleton")) for i, s in enumerate(doc["skins"])])

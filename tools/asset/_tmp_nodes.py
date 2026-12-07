import sys, json
from pathlib import Path
sys.path.insert(0, str(Path("tools/asset").resolve()))
from merge_avatar_materials import read_glb
doc, binary = read_glb(sys.argv[1])
for i, node in enumerate(doc["nodes"][:12]):
    print(i, node.get("name"), "mesh=", node.get("mesh"), "skin=", node.get("skin"), "children=", node.get("children"))
print("scenes", doc.get("scenes"))
print("meshes", [(i, m.get("name"), len(m["primitives"])) for i, m in enumerate(doc["meshes"])])
print("materials", len(doc.get("materials", [])))
print("images", len(doc.get("images", [])))

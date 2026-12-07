import sys
from pathlib import Path
import numpy as np
sys.path.insert(0, str(Path("tools/asset").resolve()))
from merge_avatar_materials import read_glb
from preview_avatar_pose import read_vec_accessor
doc, binary = read_glb(sys.argv[1])
mesh = doc["meshes"][1]
def bounds(prim):
    pos = read_vec_accessor(doc, binary, prim["attributes"]["POSITION"], 3)
    idx = read_vec_accessor(doc, binary, prim["indices"], 1).astype(int)
    v = pos[idx]
    return v.min(0), v.max(0)
for i, prim in enumerate(mesh["primitives"]):
    lo, hi = bounds(prim)
    print(f"Body#{i} 材质={prim.get('material')} 面={len(read_vec_accessor(doc, binary, prim['indices'],1))//3} bboxY=({lo[1]:.3f},{hi[1]:.3f}) bboxX=({lo[0]:.3f},{hi[0]:.3f}) bboxZ=({lo[2]:.3f},{hi[2]:.3f})")
face = doc["meshes"][0]
for i, prim in enumerate(face["primitives"]):
    lo, hi = bounds(prim)
    print(f"Face#{i} 材质={prim.get('material')} bboxY=({lo[1]:.3f},{hi[1]:.3f})")

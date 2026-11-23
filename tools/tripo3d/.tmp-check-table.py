"""星图桌 GLB 的准入校验（一次性调用，等价于 validate_glb 的推荐参数组合）。"""
import sys
from pathlib import Path

sys.path.insert(0, r"tools/tripo3d")
import validate_glb as vg

path = Path(r"app/src/main/assets/starmap/hologram_table_v1.glb")
info = vg.inspect(path)
for key in ("triangles", "size_m", "materials", "texture_sizes", "skins"):
    print(key, "=", info.get(key))
problems = vg.check(info, max_triangles=8000, max_materials=1, max_texture=1024)
print("problems:", problems if problems else "无")

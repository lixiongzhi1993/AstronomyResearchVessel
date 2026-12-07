"""一次性：把 `docs/index/files.md` 里 20 个已搬进 `universe/adapter/` 的路径前缀改掉。

只改行首的路径列（`` | `app/src/main/java/com/spacetraveler/universe/X.kt` | ``），
探针与描述原样保留；搬走之后 "universe" 这个词仍然对，所以语义不变。
"""

from pathlib import Path

MOVED = """BodyImpostorMesh BodyImpostorTexture DeepSkyAtlas DeepSkyMesh EarthDiscRefresher
MeshProbe OrbitRingMesh PlaneProbe PortalMaterialProbe ResourcePoolProbe SkyBackdropCover
SkyDome StarGlareTexture StarPointMesh Starfield SunDiskMesh UniverseWorldDecorator
VoidGalaxyImpostor VoidGalaxyMesh VoidSkyBackdrop""".split()

path = Path("docs/index/files.md")
text = path.read_text(encoding="utf-8")
changed = 0
for name in MOVED:
    old = f"`app/src/main/java/com/spacetraveler/universe/{name}.kt`"
    new = f"`app/src/main/java/com/spacetraveler/universe/adapter/{name}.kt`"
    if old in text:
        text = text.replace(old, new)
        changed += 1
path.write_text(text, encoding="utf-8", newline="\n")
print(f"改路径 {changed} 条")

"""一次性：把**现行**文档里的 20 个 `universe/X.kt` 路径改成 `universe/adapter/X.kt`。

范围只含"描述当前设计"的目录：`docs/index` / `docs/design` / `docs/architecture` / `docs/requirements`。
**不含** `docs/changes` / `docs/review` / `docs/plans`（历史快照，按规则保留当时的路径）。
"""

from pathlib import Path

NAMES = """BodyImpostorMesh BodyImpostorTexture DeepSkyAtlas DeepSkyMesh EarthDiscRefresher
MeshProbe OrbitRingMesh PlaneProbe PortalMaterialProbe ResourcePoolProbe SkyBackdropCover
SkyDome StarGlareTexture StarPointMesh Starfield SunDiskMesh UniverseWorldDecorator
VoidGalaxyImpostor VoidGalaxyMesh VoidSkyBackdrop""".split()

DIRS = ["docs/index", "docs/design", "docs/architecture", "docs/requirements"]

total = 0
for directory in DIRS:
    for path in Path(directory).rglob("*.md"):
        text = path.read_text(encoding="utf-8")
        new = text
        for name in NAMES:
            # 已经写成 adapter/ 的不重复加
            new = new.replace(f"universe/{name}.kt", f"universe/adapter/{name}.kt")
        new = new.replace("universe/adapter/adapter/", "universe/adapter/")
        if new != text:
            count = sum(text.count(f"universe/{n}.kt") for n in NAMES)
            total += count
            print(f"{path.as_posix()}: {count}")
            path.write_text(new, encoding="utf-8", newline="\n")
print(f"共改 {total} 处")

"""Check product material keys against the real Spatial Editor bundle, optionally inside an APK.

python tools/emulator/verify_material_paths.py [path/to/app.apk]
Requires zstandard, like bundle_peek.py. Never inspects or changes a device.
"""
import argparse
import re
import tempfile
import zipfile
from pathlib import Path

from bundle_peek import read_entry

MAIN = Path(__file__).resolve().parents[2] / "app/src/main"
SOURCE = MAIN / "java/com/spacetraveler"
# Keep the list explicit so deleting or renaming a caller can't silently remove its checks.
CALLERS = {
    "surface/adapter/PlanetSurfaceShaderSurface.kt": 2,
    "surface/cdlod/adapter/CdlodSurfaceRig.kt": 1,
    "room/adapter/RoomMeshOccluder.kt": 1,
    "universe/adapter/GalaxyDiskShader.kt": 1,
    "porthole/ShaderDomeGpu.kt": 2,
    "tablet/PortholeEditorHostTuning.kt": 1,
}


def index_of(bundle):
    with zipfile.ZipFile(bundle) as archive:
        info = archive.getinfo("AssetInfo.json")
        # Despite its name, this entry is a binary AssetInfoMap. Read the complete
        # length-delimited materialinstance path, never a suffix of a longer key.
        data = read_entry(bundle, info) if info.compress_type == 93 else archive.read(info)
    if b"spatial::asset::AssetInfoMap" not in data:
        raise ValueError("Unrecognized Spatial Editor index format")
    paths = set()
    for match in re.finditer(rb'\x0a\x10materialinstance', data):
        start = match.end()
        path = re.match(rb'\x10[\x80-\xff]*[\x00-\x7f]\x1a([\x01-\x7f])', data[start:])
        if not path:
            continue
        pos = start + path.end() + path[1][0]
        if data[pos] == 0x22 and data[pos + 1] < 128:
            paths.add(data[pos + 2:pos + 2 + data[pos + 1]].decode("utf8"))
    return paths


def check(bundle):
    paths = index_of(bundle)
    errors = []
    for rel, count in CALLERS.items():
        text = (SOURCE / rel).read_text(encoding="utf8")
        keys = set(re.findall(r'"([^"\s]*Scene/Root/[^"\s]+Material)"', text))
        if len(keys) != count:
            errors.append(f"{rel}: expected {count} literal paths, found {len(keys)}")
        errors.extend(f"{rel}: NO_ENTRY {key}" for key in sorted(keys - paths))
    if errors:
        raise SystemExit("\n".join(errors))
    print(f"PASS: {sum(CALLERS.values())} product paths in {len(paths)} indexed materials")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", nargs="?", type=Path)
    args = parser.parse_args()
    if args.apk is None:
        check(MAIN / "assets/editor-asset.bundle")
    else:
        with zipfile.ZipFile(args.apk) as apk, tempfile.TemporaryDirectory() as tmp:
            entry = apk.getinfo("assets/editor-asset.bundle")
            if entry.compress_type != zipfile.ZIP_STORED:
                raise SystemExit("editor-asset.bundle must be stored without APK compression")
            bundle = Path(tmp) / "editor-asset.bundle"
            bundle.write_bytes(apk.read(entry))
            check(bundle)

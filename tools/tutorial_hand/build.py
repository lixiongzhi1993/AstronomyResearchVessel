"""Build the teaching hand from the pinned CC0 Godot XR Tools hand and poses."""
import argparse
import base64
import hashlib
import json
from pathlib import Path
import re
import struct
import urllib.request

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "app/src/main/assets/tutorial"
REV = "6fc5361db295c12b5e51ee5b9fee09751a4458e7"
URL = f"https://raw.githubusercontent.com/GodotVR/godot-xr-tools/{REV}/addons/godot-xr-tools/hands/"
SOURCES = {
    "model/Hand_low_R.gltf": "19cbbf3c2fd3b8f0a1319056854975b99cdb6dfe3caa9b09018bb865a3964de1",
    "animations/right/Grip.res": "f32e8d70d384732e8f5281b1eb4819e4ae5f1cd59228ec1f9d2587e1b6282966",
    "animations/right/Pinch Flat.res": "e8fd1e52eeab43ce9f5c7108e6ffa98f766f5d4b809e25a6683d87a8f613cbf5",
    "License.md": "cbe5dc22b073664e9f4412904c40de66dbc6742c9e7b8c2a8b82ecde54034c10",
}


def fetch(cache):
    cache.mkdir(parents=True, exist_ok=True)
    for name, digest in SOURCES.items():
        path = cache / Path(name).name
        if not path.exists():
            with urllib.request.urlopen(URL + name.replace(" ", "%20"), timeout=25) as response:
                raw = response.read()
        else:
            raw = path.read_bytes()
        if hashlib.sha256(raw).hexdigest() != digest:
            raise ValueError(name)
        if not path.exists():
            path.write_bytes(raw)


def pose(path):
    # These two specific Godot 4 RSRC assets contain only single rotation keys.
    # Read each track's node path and packed array (time, transition, xyzw).
    data = path.read_bytes()
    names = re.findall(rb"[a-zA-Z_]+_R(?=\x00)", data)
    keys = {}
    for track in data.split(b"rotation_3d\0")[1:]:
        ref = track.index(struct.pack("<IHHII", 22, 2, 1, 0, 1))
        bone = struct.unpack_from("<I", track, ref + 16)[0] - 2
        start = track.index(struct.pack("<IIff", 33, 6, 0, 1)) + 16
        q = struct.unpack_from("<4f", track, start)
        assert abs(sum(x*x for x in q) - 1) < .0001
        keys[names[bone].decode()] = q
    assert len(keys) == 19
    return keys


def build(cache):
    doc = json.loads((cache / "Hand_low_R.gltf").read_bytes())
    buf = bytearray(base64.b64decode(doc["buffers"][0].pop("uri").split(",")[1]))
    primitive = doc["meshes"][0]["primitives"][0]
    faces = doc["accessors"][primitive["indices"]]["count"] // 3
    assert faces <= 3000 and len(doc["skins"][0]["joints"]) == 26
    doc["materials"] = [dict(name="Amber", alphaMode="BLEND", emissiveFactor=[.48, .215, .028],
        pbrMetallicRoughness=dict(baseColorFactor=[1, .59, .115, .64], metallicFactor=.32, roughnessFactor=.39))]
    primitive["material"] = 0

    def floats(values, kind, **extra):
        raw = struct.pack(f"<{len(values)}f", *values)
        doc["bufferViews"].append(dict(buffer=0, byteOffset=len(buf), byteLength=len(raw)))
        buf.extend(raw)
        doc["accessors"].append(dict(bufferView=len(doc["bufferViews"])-1, componentType=5126,
            count=len(values) // (4 if kind == "VEC4" else 1), type=kind, **extra))
        return len(doc["accessors"]) - 1

    doc["animations"] = []
    timeline = floats([0, .28, .98, 3.98, 4.68, 4.8], "SCALAR", min=[0], max=[4.8])
    for clip, file in [("Fist", "Grip.res"), ("Pinch", "Pinch Flat.res"), ("Sword", "Grip.res")]:
        target = pose(cache / file)
        if clip == "Sword":
            # Bind pose splays the fingers into a V. Keep +Y of each phalanx parallel
            # along the finger, converging from 24.5 mm at MCP to 18.7 mm at the tips.
            target.update(
                Index_Proximal_R=(-.0148425, .0061347, -.0137674, .9997762),
                Index_Intermediate_R=(0, .0253819, 0, .9996778),
                Index_Distal_R=(0, .012102, 0, .9999268),
                Middle_Proximal_R=(.0483548, -.0001303, .0273918, .9984545),
                Middle_Intermediate_R=(0, -.0049802, 0, .9999876),
                Middle_Distal_R=(0, .0001445, 0, 1),
            )
        if clip == "Pinch":
            # Bring the finger pads into contact (tip joint separation 23 -> 12 mm).
            target.update(Index_Proximal_R=(.0154797, .024612, .3097085, .9503869),
                          Thumb_Metacarpal_R=(.2546555, -.2175867, .1478109, .9305689))
        channels, samplers = [], []
        for i, node in enumerate(doc["nodes"]):
            if node["name"] not in target:
                continue
            a = node.get("rotation", [0, 0, 0, 1])
            b = target[node["name"]]
            # Keep both fingers together even while the remaining fingers open.
            if clip == "Sword" and node["name"].startswith(("Index_", "Middle_")):
                a = b
            if sum(x*y for x, y in zip(a, b)) < 0:
                b = [-x for x in b]
            keys = floats([*a, *a, *b, *b, *a, *a], "VEC4")
            channels.append(dict(sampler=len(samplers), target=dict(node=i, path="rotation")))
            samplers.append(dict(input=timeline, output=keys, interpolation="LINEAR"))
        assert len(channels) == len(target)
        doc["animations"].append(dict(name=clip, channels=channels, samplers=samplers))
    doc["buffers"][0]["byteLength"] = len(buf)
    info = json.dumps(doc, separators=(",", ":")).encode()
    info += b" " * (-len(info) % 4)
    chunks = struct.pack("<I4s", len(info), b"JSON") + info + struct.pack("<I4s", len(buf), b"BIN\0") + buf
    print(f"{faces} triangles, 26 joints, {len(doc['animations'])} clips, {len(chunks)+12} bytes")
    return struct.pack("<4sII", b"glTF", 2, 12 + len(chunks)) + chunks


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--cache", type=Path, default=ROOT / "artifacts/tutorial-hand")
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    fetch(args.cache)
    OUT.mkdir(exist_ok=True, parents=True)
    for name, data in [("hand.glb", build(args.cache)), ("hand-CC0.txt", (args.cache / "License.md").read_bytes())]:
        if args.check:
            assert (OUT / name).read_bytes() == data, name
        else:
            (OUT / name).write_bytes(data)


if __name__ == "__main__":
    main()

"""Stage a verified local astronomy snapshot outside tracked Android sources."""
import hashlib
import json
from pathlib import Path
import shutil
import sys
from compile_pack import compile_pack

def stage(pack):
    dest = Path(__file__).resolve().parents[2] / "artifacts/local-assets/astronomy"
    manifest = json.loads((pack / "release/manifest.json").read_bytes())
    inputs = [pack / batch / "release/cards-0001.jsonl" for batch in "ABC"]
    for path, shard in zip(inputs, manifest["shards"], strict=True):
        if hashlib.sha256(path.read_bytes()).hexdigest() != shard["sha256"]:
            raise ValueError(f"Wrong shard: {path}")
    dest.mkdir(parents=True, exist_ok=True)
    for name in ("ATTRIBUTION.txt", "SOURCES.md"):
        shutil.copyfile(pack / "release" / name, dest / name)
    shutil.copyfile(pack / "B/release/ATTRIBUTION.txt", dest / "B-ATTRIBUTION.txt")
    output = dest / "knowledge.db"
    compile_pack(inputs, output)
    (dest / "sha256.txt").write_text(hashlib.sha256(output.read_bytes()).hexdigest(), encoding="ascii")

if __name__ == "__main__":
    stage(Path(sys.argv[1]))

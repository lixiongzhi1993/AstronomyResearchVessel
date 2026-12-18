"""Package the linear onboarding narration separately from searchable Q&A."""
import argparse
import json
import re
import sys
import wave
from pathlib import Path

from build import CACHE, DOC, OUT, STYLE, digest, encode, publish, require, validate


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--voice-dir", type=Path, default=Path(r"E:\pico\labs\voice"))
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    out = OUT.parent / "tutorial"
    if not args.check:
        sys.path.insert(0, str(args.voice_dir.resolve(strict=True)))
        from tts_core import synthesize
        from voice_presets import get_preset
        preset = get_preset(STYLE["preset"])
        for key in ("voice", "rate", "pitch", "volume"):
            require(getattr(preset, key) == STYLE[key], key)
        CACHE.mkdir(parents=True, exist_ok=True)
        out.mkdir(parents=True, exist_ok=True)
    records = {}
    for key, speech in json.loads((DOC / "tutorial.json").read_bytes()).items():
        require(re.fullmatch("[a-z]+", key) and 0 < len(speech) <= 45, key)
        dest = out / (key + ".wav")
        if not args.check:
            cache = CACHE / (digest(encode([STYLE, speech])) + ".wav")
            if not cache.exists():
                print("合成", key, flush=True)
                tmp = cache.with_suffix(".part.wav")
                synthesize(speech, tmp, preset=STYLE["preset"], audio_format="wav")
                validate(tmp)
                tmp.replace(cache)
            publish(dest, cache.read_bytes())
        with wave.open(str(dest)) as wav:
            ms = round(wav.getnframes() / 24)
        records[key] = dict(text=speech, ms=ms, sha256=validate(dest))
        print(key, ms, flush=True)
    require({p.stem for p in out.glob("*.wav")} == records.keys(), "tutorial assets")
    index = out / "script.json"
    if args.check:
        require(encode(records) == index.read_bytes(), "tutorial script")
    else:
        publish(index, encode(records))


if __name__ == "__main__":
    main()

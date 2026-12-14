"""Flight cues are not searchable tutorial answers."""
from array import array
import argparse
import json
import sys
import wave
from build import ROOT, CACHE, DOC, STYLE, digest, encode, publish, require, validate


def trim(src):
    with wave.open(str(src)) as wav:
        samples = array("h", wav.readframes(wav.getnframes()))
    start = next(i for i, v in enumerate(samples) if abs(v) > 160)
    end = next(i for i, v in enumerate(reversed(samples)) if abs(v) > 160)
    return samples[max(0, start-480):len(samples)-max(0, end-1200)]


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    clips = json.loads((DOC / "flight.json").read_bytes())
    out = ROOT / "app/src/main/res/raw"
    manifest = DOC / "flight-recordings.json"
    records = {}
    if not args.check:
        sys.path.insert(0, r"E:\pico\labs\voice")
        from tts_core import synthesize
        from voice_presets import get_preset
        preset = get_preset(STYLE["preset"])
        for k in ("voice", "rate", "pitch", "volume"):
            require(getattr(preset, k) == STYLE[k], k)
        CACHE.mkdir(parents=True, exist_ok=True)
        out.mkdir(parents=True, exist_ok=True)
    for key, speech in clips.items():
        fp = digest(encode([STYLE, speech]))
        dest = out / ("flight_" + key + ".wav")
        if not args.check:
            src = CACHE / (fp + ".wav")
            if not src.exists():
                tmp = CACHE / (fp + ".part.wav")
                synthesize(speech, tmp, preset=STYLE["preset"], audio_format="wav")
                validate(tmp)
                tmp.replace(src)
            samples = trim(src)
            part = CACHE / (fp + ".trim.wav")
            with wave.open(str(part), "wb") as wav:
                wav.setparams((1, 2, 24000, 0, "NONE", ""))
                wav.writeframes(samples.tobytes())
            publish(dest, part.read_bytes())
        with wave.open(str(dest)) as wav:
            frames = wav.getnframes()
        require(not key.startswith("digit") or frames < 24000, key)
        records[key] = dict(fingerprint=fp, sha256=validate(dest), frames=frames)
        print(key, round(frames / 24000, 3), flush=True)
    require(set(out.glob("flight_*.wav")) == {out / ("flight_" + k + ".wav") for k in clips}, "flight assets")
    if args.check:
        require(encode(records) == manifest.read_bytes(), "flight manifest")
    else:
        publish(manifest, encode(records))


if __name__ == "__main__":
    main()

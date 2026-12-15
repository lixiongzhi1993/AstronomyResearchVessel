"""Flight cues are not searchable tutorial answers."""
from array import array
import argparse
import json
import subprocess
import sys
import wave
from build import ROOT, CACHE, DOC, digest, encode, publish, require, validate

VOICE_DIR = r"E:\pico\labs\voice"
STYLE = dict(preset="airport_ethereal", voice="zh-CN-XiaoyiNeural",
             rate="+0%", pitch="+5Hz", volume="+0%", air_polish=True)
# FlightAnnouncements reserves 1600 ms at 1.2x and 3450 ms at 1x.
# At 1.6 s the first digit has 0.5 s before the transition to "two".
FRAME_LIMITS = {"prepare": 46080, "arrival": 82800, "digit3": 12000}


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
        sys.path.insert(0, VOICE_DIR)
        from voice_presets import get_preset
        preset = get_preset(STYLE["preset"])
        for k in ("voice", "rate", "pitch", "volume", "air_polish"):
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
                subprocess.run([sys.executable, "-X", "utf8", "tts.py", speech,
                                "--preset", STYLE["preset"], "-o", str(tmp.resolve()),
                                "--format", "wav"], cwd=VOICE_DIR, check=True)
                validate(tmp)
                tmp.replace(src)
            samples = trim(src)
            limit = FRAME_LIMITS.get(key)
            if limit and len(samples) > limit:
                # Only discard quiet reverb below -36 dBFS, never voiced speech.
                require(max(map(abs, samples[limit:])) < 520, key + " exceeds playback window")
                samples = samples[:limit]
                for i in range(120):
                    samples[-1-i] = round(samples[-1-i] * i / 120)
            part = CACHE / (fp + ".trim.wav")
            with wave.open(str(part), "wb") as wav:
                wav.setparams((1, 2, 24000, 0, "NONE", ""))
                wav.writeframes(samples.tobytes())
            publish(dest, part.read_bytes())
        with wave.open(str(dest)) as wav:
            frames = wav.getnframes()
        require(not key.startswith("digit") or frames < 24000, key)
        if key in FRAME_LIMITS:
            require(frames <= FRAME_LIMITS[key], key)
        records[key] = dict(fingerprint=fp, sha256=validate(dest), frames=frames)
        print(key, round(frames / 24000, 3), flush=True)
    require(set(out.glob("flight_*.wav")) == {out / ("flight_" + k + ".wav") for k in clips}, "flight assets")
    if args.check:
        require(encode(records) == manifest.read_bytes(), "flight manifest")
    else:
        publish(manifest, encode(records))


if __name__ == "__main__":
    main()

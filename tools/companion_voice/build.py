"""Compile object manuals, then synthesize only changed narration using SpaceVoice."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import sys
import wave

ROOT = Path(__file__).resolve().parents[2]
DOC = ROOT / "docs/voice"
OUT = ROOT / "app/src/main/assets/guide"
CACHE = ROOT / "artifacts/voice-cache"
MAX_ANSWERS = 3000  # 一个录音 id 算一条，多个问法共享同一条。
VOICE_BUDGET_BYTES = 200_000 * MAX_ANSWERS
STYLE = dict(preset="cute_girl", voice="zh-CN-XiaoxiaoNeural", pitch="+20Hz", rate="-2%", volume="+0%")


def require(ok, message):
    if not ok:
        raise ValueError(message)


def encode(value):
    return (json.dumps(value, ensure_ascii=False, indent=2) + "\n").encode()


def digest(data):
    return hashlib.sha256(data).hexdigest()


def compile_material():
    rows, clips, seen = [], {}, set()
    for path in sorted((DOC / "objects").glob("*.json")):
        obj = json.loads(path.read_text(encoding="utf-8-sig"))
        require(obj["instructions"] and obj["sources"] and obj["clips"], path)
        for source in obj["sources"]:
            require((ROOT / source).is_file(), source)
        for item in obj["clips"]:
            key, answer, questions = item["id"], item["answer"], item["questions"]
            require(re.fullmatch("[a-z]+", key) and key not in clips, key)
            require(0 < len(answer) <= 27 and questions, key)
            for q in questions:
                require(q and q not in seen, f"重复或空问法 {q}")
                seen.add(q)
            spoken = item.get("speech", answer)
            for s in [spoken, answer, *questions]:
                require(s.strip() == s and s and not re.search(r"[|\r\n]", s), key)
            for text in [answer, spoken, *questions]:
                # “啾啾”只用于明确提到名字，不能用作拟声、招呼或句尾助词。
                other = re.sub(r"(?:我叫|我是|我的名字是|蜂鸟叫|蜂鸟的名字是|名字叫|蜂鸟)啾啾", "", text)
                require("啾啾" not in other, f"{key} 请核对名字用法：{text}")
            require(len(spoken) <= 45, key)
            rows.append("|".join([key, answer, *questions]))
            clips[key] = dict(object=obj["object"], speech=spoken,
                              fingerprint=digest(encode([STYLE, spoken])))
    require(rows, "没有语料")
    require(len(clips) <= MAX_ANSWERS, f"问答超过 {MAX_ANSWERS} 条")
    return ("\n".join(rows) + "\n").encode(), clips


def validate(path):
    with wave.open(str(path)) as wav:
        require((wav.getframerate(), wav.getnchannels(), wav.getsampwidth()) == (24000, 1, 2), path)
        n = wav.getnframes()
        pcm = wav.readframes(n)
        require(4800 < n < 240000 and len(pcm) == n * 2 and any(pcm), path)
    return digest(path.read_bytes())


def publish(path, data):
    if path.exists() and path.read_bytes() == data:
        return
    tmp = path.with_suffix(path.suffix + ".tmp")
    tmp.write_bytes(data)
    tmp.replace(path)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--voice-dir", type=Path, default=Path(r"E:\pico\labs\voice"))
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--check", action="store_true")
    mode.add_argument("--prepare", action="store_true")
    mode.add_argument("--force", action="store_true")
    args = parser.parse_args()
    answers, clips = compile_material()
    cards = json.loads((DOC / "astronomy.json").read_bytes())
    aliases = set()
    for card in cards:
        require(card["url"].startswith("https://science.nasa.gov/") and card["body"] and card["kind"], card)
        require(card["domestic"].startswith(("https://www.bjp.org.cn/", "https://nao.cas.cn/")) and card["keyword"], card)
        for alias in card["names"]:
            require(alias and alias not in aliases, alias)
            aliases.add(alias)
    table = encode(cards)
    script = DOC / "materials.json"
    manifest = DOC / "recordings.json"
    material = encode(dict(style=STYLE, clips=clips))
    if args.check:
        require(script.read_bytes() == material, "语音素材过期")
    else:
        publish(script, material)
    if args.prepare:
        return
    old = json.loads(manifest.read_bytes()) if manifest.exists() else {}
    if not args.check:
        sys.path.insert(0, str(args.voice_dir.resolve(strict=True)))
        from tts_core import synthesize
        from voice_presets import get_preset
        preset = get_preset(STYLE["preset"])
        for k in ("voice", "rate", "pitch", "volume"):
            require(getattr(preset, k) == STYLE[k], f"请复核 SpaceVoice README 及预设 {k}")
        CACHE.mkdir(parents=True, exist_ok=True)
    records, staged = {}, {}
    for key, clip in clips.items():
        dest = OUT / (key + ".wav")
        fp = clip["fingerprint"]
        prior = old.get(key, {})
        if not args.force and dest.exists() and prior.get("fingerprint") == fp and digest(dest.read_bytes()) == prior["sha256"]:
            src = dest
        else:
            require(not args.check, f"录音过期或缺失 {key}")
            src = CACHE / (fp + ".wav")
            if args.force or not src.exists():
                print("合成", key, flush=True)
                tmp = CACHE / (fp + ".part.wav")
                synthesize(clip["speech"], tmp, preset=STYLE["preset"], audio_format="wav")
                validate(tmp)
                tmp.replace(src)
            staged[dest] = src
        records[key] = dict(fingerprint=fp, sha256=validate(src))
    guide_bytes = sum(staged.get(p, p).stat().st_size for p in (OUT / (k + ".wav") for k in clips))
    raw = ROOT / "app/src/main/res/raw"
    voice_bytes = guide_bytes + sum(p.stat().st_size for pattern in ("flight_*.wav", "sfx_bird_*.wav")
                                    for p in raw.glob(pattern))
    voice_bytes += sum(p.stat().st_size for p in (OUT.parent / "tutorial").glob("*.wav"))
    require(voice_bytes < VOICE_BUDGET_BYTES, f"语音超出 {VOICE_BUDGET_BYTES} 字节预算: {voice_bytes}")
    print(f"问答 {guide_bytes} 字节，含新手教程、飞行播报与蜂鸟音效 {voice_bytes} 字节")
    if args.check:
        require(table == (OUT / "astronomy.json").read_bytes(), "天文卡片过期")
        require(answers == (OUT / "answers.txt").read_bytes(), "问答表过期")
        require(records == old, "录音清单过期")
        require({p.stem for p in OUT.glob("*.wav")} == set(clips), "存在未登记音频")
    else:
        for dest, src in staged.items():
            publish(dest, src.read_bytes())
        publish(OUT / "answers.txt", answers)
        publish(OUT / "astronomy.json", table)
        for key in old.keys() - clips.keys():
            if re.fullmatch("[a-z]+", key):
                path = OUT / (key + ".wav")
                if path.exists() and digest(path.read_bytes()) == old[key]["sha256"]:
                    path.unlink()
        publish(manifest, encode(records))
    print(f"{len(records)} 条，更新 {len(staged)} 条")


if __name__ == "__main__":
    main()

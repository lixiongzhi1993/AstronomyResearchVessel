"""程序化合成蜂鸟「啾啾」的**鸟鸣**素材（五类）。

## 为什么程序化合成（asset-sourcing 优先级 1）

需求 2026-12-11 第 d 条要"按意义分类的鸟叫"。公开可商用（CC0）的蜂鸟素材要先检索、
再核对许可，而且风格不一定与机械蜂鸟一致；合成一件是：

- **零许可**（自研，无第三方条款）；
- **可复现**（同一个脚本跑出同一份 wav，参数就在下面）；
- **可控长度**（鸟鸣是 0.2–0.6 s 的短促脉冲，合成比剪接录音更干净）。

## 振翅嗡嗡**不在本脚本里**（2026-12-11 换素材）

合成版的振翅声（96 Hz 正弦谐波 + 7 Hz 颤音）被负责人判为"不像蜂鸟飞行的声音"：
只有 6 个谐波、缺真实翅膜振动的宽带成分。现在改由
[`build_wing_hum.py`](build_wing_hum.py) 从一段 CC BY 4.0 的实测录音加工，署名见
`app/src/main/assets/companion/SOURCE.md` §10。**不要**在这里再合成一条同名文件把它盖掉。

## 输出

写进 `app/src/main/res/raw/`（16-bit 单声道 PCM WAV）：

| 文件 | 时长 | 用途 |
| --- | --- | --- |
| `sfx_bird_chirp_greeting.wav` | ~0.34 s | 招呼「啾啾」 |
| `sfx_bird_chirp_happy.wav` | ~0.42 s | 吃饱三连音 |
| `sfx_bird_chirp_bored.wav` | ~0.22 s | 无聊低声单音 |
| `sfx_bird_chirp_hungry.wav` | ~0.46 s | 饿了的两声下行哀求 |
| `sfx_bird_chirp_anxious.wav` | ~0.62 s | 焦急的快速尖鸣 |

用 `--check` 只打印每份素材的时长 / 峰值 / 主频，不写文件。
"""

from __future__ import annotations

import argparse
import math
import wave
from pathlib import Path

import numpy as np

SAMPLE_RATE = 44_100
OUTPUT_DIR = Path(__file__).resolve().parents[2] / "app" / "src" / "main" / "res" / "raw"

# 峰值上限：留 6 dB 余量，避免叠着其它音效时削波
PEAK_CEILING = 0.5


def _t(seconds: float) -> np.ndarray:
    return np.arange(int(round(seconds * SAMPLE_RATE)), dtype=np.float64) / SAMPLE_RATE


def _adsr(n: int, attack: float, release: float) -> np.ndarray:
    """线性 ADSR 的简化版（只有 A / R）：鸟鸣是短促脉冲，不需要延音段。"""
    env = np.ones(n, dtype=np.float64)
    a = max(1, int(attack * SAMPLE_RATE))
    r = max(1, int(release * SAMPLE_RATE))
    a = min(a, n)
    r = min(r, n)
    env[:a] = np.linspace(0.0, 1.0, a, endpoint=False)
    env[n - r :] *= np.linspace(1.0, 0.0, r, endpoint=False)
    return env


def _sweep(
    duration: float,
    f_start: float,
    f_end: float,
    harmonics: tuple[float, ...] = (1.0,),
    vibrato_hz: float = 0.0,
    vibrato_depth: float = 0.0,
    attack: float = 0.004,
    release: float = 0.02,
) -> np.ndarray:
    """一段频率扫掠（鸟鸣的基本形态：短促的上下滑音）。

    @param duration 时长（秒）
    @param f_start 起始频率（Hz）
    @param f_end 结束频率（Hz）
    @param harmonics 各谐波的相对幅度（第 1 项是基频）
    @param vibrato_hz 颤音速率（0 = 不颤）
    @param vibrato_depth 颤音幅度（相对基频的比例）
    """
    t = _t(duration)
    progress = t / max(duration, 1e-6)
    # 二次插值：鸟鸣的上滑是"慢起快收"，线性听起来像电子音
    freq = f_start + (f_end - f_start) * (progress**1.6)
    if vibrato_hz > 0.0 and vibrato_depth > 0.0:
        freq = freq * (1.0 + vibrato_depth * np.sin(2.0 * math.pi * vibrato_hz * t))
    phase = 2.0 * math.pi * np.cumsum(freq) / SAMPLE_RATE
    signal = np.zeros_like(t)
    for index, amplitude in enumerate(harmonics, start=1):
        signal += amplitude * np.sin(phase * index)
    signal *= _adsr(signal.size, attack, release)
    return signal


def _note(duration: float, freq: float, harmonics: tuple[float, ...] = (1.0,), **kwargs) -> np.ndarray:
    """定音高中一段（`f_start == f_end` 的扫掠）。"""
    return _sweep(duration, freq, freq, harmonics=harmonics, **kwargs)


def _sequence(parts: list[tuple[float, np.ndarray]], total: float) -> np.ndarray:
    """把 (起始秒, 波形) 列表叠进一条总长 [total] 的缓冲。"""
    buffer = np.zeros(int(round(total * SAMPLE_RATE)), dtype=np.float64)
    for start_seconds, wave_data in parts:
        start = int(round(start_seconds * SAMPLE_RATE))
        end = min(buffer.size, start + wave_data.size)
        if start >= buffer.size:
            continue
        buffer[start:end] += wave_data[: end - start]
    return buffer


def _noise_burst(duration: float, level: float) -> np.ndarray:
    """极短的宽带噪声（模拟气流 / 喙部摩擦），让纯正弦不那么"电子"。"""
    n = int(round(duration * SAMPLE_RATE))
    rng = np.random.default_rng(seed=20261211)
    noise = rng.standard_normal(n)
    # 一阶高通：去掉低频隆隆声，只留"嘶"
    noise = np.diff(noise, prepend=0.0)
    return level * noise * _adsr(n, 0.002, duration * 0.7)


#: 振翅嗡嗡**不在本脚本里**：2026-12-11 换成一段真实蜂鸟录音的加工件，
#: 由 `build_wing_hum.py` 产出。这里保留说明，避免有人再合成一条同名文件把它盖掉。


def chirp_greeting() -> np.ndarray:
    """招呼：一声短「啾」+ 一声稍长的高音（"啾啾"）。"""
    parts = [
        (0.00, _sweep(0.10, 3_600.0, 4_600.0, harmonics=(1.0, 0.35, 0.12))),
        (0.05, _noise_burst(0.03, 0.10)),
        (0.13, _sweep(0.16, 4_200.0, 5_100.0, harmonics=(1.0, 0.30, 0.10), vibrato_hz=38.0, vibrato_depth=0.012)),
        (0.18, _noise_burst(0.03, 0.08)),
    ]
    return _sequence(parts, total=0.34)


def chirp_happy() -> np.ndarray:
    """吃饱：三连上行音（轻快）。"""
    parts = [
        (0.00, _sweep(0.08, 3_300.0, 3_900.0, harmonics=(1.0, 0.3))),
        (0.10, _sweep(0.08, 3_800.0, 4_500.0, harmonics=(1.0, 0.3))),
        (0.20, _sweep(0.14, 4_400.0, 5_200.0, harmonics=(1.0, 0.35, 0.12), vibrato_hz=34.0, vibrato_depth=0.01)),
        (0.22, _noise_burst(0.02, 0.06)),
    ]
    return _sequence(parts, total=0.42)


def chirp_bored() -> np.ndarray:
    """无聊：一声低而软的单音（音量也低）。"""
    parts = [
        (0.00, 0.55 * _sweep(0.18, 2_700.0, 2_250.0, harmonics=(1.0, 0.4, 0.15), attack=0.012, release=0.06)),
    ]
    return _sequence(parts, total=0.22)


def chirp_hungry() -> np.ndarray:
    """饿了：两声下行哀求，带一点鼻音（奇次谐波）。"""
    parts = [
        (0.00, _sweep(0.16, 3_400.0, 2_700.0, harmonics=(1.0, 0.15, 0.5, 0.1, 0.22), attack=0.01, release=0.05)),
        (0.20, 0.85 * _sweep(0.22, 3_000.0, 2_100.0, harmonics=(1.0, 0.15, 0.45, 0.1, 0.2), attack=0.01, release=0.08)),
        (0.20, 0.06 * _noise_burst(0.05, 1.0)),
    ]
    return _sequence(parts, total=0.46)


def chirp_anxious() -> np.ndarray:
    """焦急：五声快速上行的短促尖鸣（越叫越急、越叫越高）。"""
    parts: list[tuple[float, np.ndarray]] = []
    for index in range(5):
        start = index * 0.105
        level = 0.55 + 0.11 * index
        f0 = 4_600.0 + 260.0 * index
        parts.append(
            (
                start,
                level * _sweep(0.06, f0, f0 + 900.0, harmonics=(1.0, 0.25), attack=0.003, release=0.012),
            )
        )
    return _sequence(parts, total=0.62)


SOUNDS: dict[str, callable] = {
    "sfx_bird_chirp_greeting": chirp_greeting,
    "sfx_bird_chirp_happy": chirp_happy,
    "sfx_bird_chirp_bored": chirp_bored,
    "sfx_bird_chirp_hungry": chirp_hungry,
    "sfx_bird_chirp_anxious": chirp_anxious,
}


def _normalize(signal: np.ndarray) -> np.ndarray:
    """归一到 [PEAK_CEILING]，顺带去掉直流。"""
    signal = signal - signal.mean()
    peak = float(np.max(np.abs(signal))) if signal.size else 0.0
    if peak > 0.0:
        signal = signal * (PEAK_CEILING / peak)
    return signal


def _write_wav(path: Path, signal: np.ndarray) -> None:
    pcm = np.clip(signal, -1.0, 1.0)
    pcm16 = (pcm * 32_767.0).astype("<i2")
    with wave.open(str(path), "wb") as handle:
        handle.setnchannels(1)
        handle.setsampwidth(2)
        handle.setframerate(SAMPLE_RATE)
        handle.writeframes(pcm16.tobytes())


def _dominant_hz(signal: np.ndarray) -> float:
    """主频（只用于人读的体检输出，不做判据）。"""
    if signal.size < 64:
        return 0.0
    spectrum = np.abs(np.fft.rfft(signal * np.hanning(signal.size)))
    freqs = np.fft.rfftfreq(signal.size, d=1.0 / SAMPLE_RATE)
    return float(freqs[int(np.argmax(spectrum))])


def main() -> int:
    parser = argparse.ArgumentParser(description="合成蜂鸟声音素材")
    parser.add_argument("--check", action="store_true", help="只体检，不写文件")
    arguments = parser.parse_args()

    OUTPUT_DIR.mkdir(parents=True, exist_ok=True)
    for name, builder in SOUNDS.items():
        signal = _normalize(builder())
        duration = signal.size / SAMPLE_RATE
        rms = float(np.sqrt(np.mean(signal**2)))
        print(
            f"{name:28s} {duration:5.2f} s  RMS={rms:0.3f}  "
            f"主频={_dominant_hz(signal):6.0f} Hz  峰值={float(np.max(np.abs(signal))):0.2f}"
        )
        if not arguments.check:
            path = OUTPUT_DIR / f"{name}.wav"
            _write_wav(path, signal)
            print(f"  -> {path.relative_to(OUTPUT_DIR.parents[3])} ({path.stat().st_size} 字节)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

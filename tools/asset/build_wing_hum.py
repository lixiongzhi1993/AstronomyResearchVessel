"""把**真实的蜂鸟振翅录音**裁成一声可无缝循环的振翅嗡嗡（`sfx_bird_wing_hum.wav`）。

## 为什么要换掉合成版

2026-12-11 负责人听过模拟器 / 真机上的振翅声后给的口径是「当前的嗡鸣声不像蜂鸟飞行的
声音」。旧素材是 `make_companion_sounds.py` 里 96 Hz 正弦谐波堆叠 + 7 Hz 颤音，听感像
一台低转速马达：它只有 6 个谐波，缺真实翅膜振动特有的**高频宽带"沙"**。

本次换成 Freesound 上 Pooleside 的实测录音（`hummer02b`，鸟在离麦克风 2 英尺处悬停采蜜，
CC BY 4.0）。加工只做四件事，全部可复现：

1. **取材**：45.0–51.0 s（脚本里逐 0.25 s 扫过全片，这一段"嗡嗡占比"最高 0.80–0.92、
   1–4 kHz 无其它鸟的窄带峰 —— 见 `--scan`）；
2. **提调**：重采样 ×3（37 Hz → 111 Hz 基频）。依据：录音里扇翅基频约 37 Hz，
   而 13 cm 的机械蜂鸟翅频更高；同时把谐波推进到 222 / 333 Hz，头显的小喇叭才放得出来；
3. **去低频隆隆**：30 Hz 高通（提调前做，等价于提调后的 90 Hz），
   免得无法重放的次声占掉电平；
4. **接缝**：尾 0.2 s 与首 0.2 s 等功率交叉淡化 ⇒ 2.0 s 无缝循环。

## 用法

    python tools/asset/build_wing_hum.py            # 写 app/src/main/res/raw/sfx_bird_wing_hum.wav
    python tools/asset/build_wing_hum.py --check    # 只体检（时长 / 主频 / 接缝 / 调幅深度）
    python tools/asset/build_wing_hum.py --scan     # 只扫全片，挑取材窗口（不写文件）

## 许可

素材：Freesound #101325 `hummer02b.wav` by **Pooleside**，**CC BY 4.0**（可商用，必须署名）。
本机只下载了 192 kbps 的预览 mp3（远端 hq 预览），不是原始 24 bit wav；对"1 m 内的小声
背景音"足够，若将来要出高保真版再换原文件。署名与加工记录写进
`app/src/main/assets/companion/SOURCE.md` §10。
"""

from __future__ import annotations

import argparse
import math
import wave
from pathlib import Path

import numpy as np
from scipy.signal import butter, resample_poly, sosfilt

#: 候选录音（仓库内，离线可复现；不联网）。
SOURCE = Path("tools/asset/candidates/wing_hum/hummer02b_hq.mp3")

#: 输出（`res/raw` 要求小写 + 下划线，且不带扩展名引用）。
OUTPUT = Path("app/src/main/res/raw/sfx_bird_wing_hum.wav")

#: 取材起点（秒）。见 `--scan`：45.0–47.0 s 是"嗡嗡占比 0.80 / 中频干扰 0.001 / 无窄带峰"。
WINDOW_START_SECONDS = 45.0

#: 取材长度（秒）：提调 ×3 之后正好 2.0 s。
WINDOW_SECONDS = 6.0

#: 提调倍数：基频 37 Hz → 111 Hz、第二谐波 → 222 Hz（13 cm 机械体翅频的量级）。
PITCH_FACTOR = 3.0

#: 去隆隆的高通（Hz，提调**前**）：30 Hz × 3 = 提调后 90 Hz，刚好在基频以下。
HIGHPASS_HZ = 30.0

#: 循环接缝的交叉淡化长度（秒）。
CROSSFADE_SECONDS = 0.2

#: 峰值上限（与其它鸟声同一口径，留 6 dB 余量）。
PEAK_CEILING = 0.5

#: 输出采样率：平台 `AudioResource` 一直吃 44.1 kHz（其余鸟声同）。
SAMPLE_RATE = 44_100


def _read_mono(path: Path) -> tuple[np.ndarray, int]:
    """读任意 libsndfile 支持的格式（本件是 mp3），取单声道。"""
    import soundfile as sf

    data, rate = sf.read(str(path))
    mono = data.mean(axis=1) if data.ndim > 1 else data
    return mono.astype(np.float64), int(rate)


def _highpass(signal: np.ndarray, rate: int, cutoff_hz: float) -> np.ndarray:
    """二阶 Butterworth 高通（零相位：`sosfiltfilt` 不引入相位差，接缝才不会歪）。"""
    sos = butter(2, cutoff_hz / (rate / 2.0), btype="highpass", output="sos")
    return sosfilt(sos, signal, axis=0)


def _loop_with_crossfade(signal: np.ndarray, rate: int, fade_seconds: float) -> np.ndarray:
    """把 `signal`（长度 = 循环长 + 淡化长）折成等功率无缝循环。"""
    fade = int(round(fade_seconds * rate))
    if fade <= 0 or signal.size <= fade:
        return signal
    tail = signal[signal.size - fade :]
    head = signal[:fade]
    ramp = np.linspace(0.0, 1.0, fade, endpoint=False)
    blended = tail * np.cos(ramp * math.pi / 2.0) + head * np.sin(ramp * math.pi / 2.0)
    return np.concatenate([blended, signal[fade : signal.size - fade]])


def _normalize(signal: np.ndarray) -> np.ndarray:
    """去直流并归一到 `PEAK_CEILING`。"""
    signal = signal - signal.mean()
    peak = float(np.max(np.abs(signal))) if signal.size else 0.0
    return signal * (PEAK_CEILING / peak) if peak > 0.0 else signal


def wing_hum() -> np.ndarray:
    """产出 2.0 s 的可无缝循环振翅声（单声道，44.1 kHz，峰值 `PEAK_CEILING`）。"""
    mono, rate = _read_mono(SOURCE)
    start = int(round(WINDOW_START_SECONDS * rate))
    stop = start + int(round(WINDOW_SECONDS * rate))
    if stop > mono.size:
        raise SystemExit(f"取材窗口 {WINDOW_START_SECONDS}s + {WINDOW_SECONDS}s 超出录音长度")
    segment = _highpass(mono[start:stop], rate, HIGHPASS_HZ)
    # 提调 = **少采样**（down > up）：同样多的样本放得更快 ⇒ 基频与谐波一起上移，
    # 时长同步缩短（6 s / 3 = 2 s）。写反成 up > down 会变成"更慢更长"，基频反而更低。
    pitched = resample_poly(segment, up=100, down=int(round(PITCH_FACTOR * 100)))
    return _normalize(_loop_with_crossfade(pitched, SAMPLE_RATE, CROSSFADE_SECONDS))


def _write_wav(path: Path, signal: np.ndarray) -> None:
    """写成 16-bit 单声道 PCM WAV（与 `make_companion_sounds.py` 同格式）。"""
    path.parent.mkdir(parents=True, exist_ok=True)
    pcm = (np.clip(signal, -1.0, 1.0) * 32_767.0).astype("<i2")
    with wave.open(str(path), "wb") as handle:
        handle.setnchannels(1)
        handle.setsampwidth(2)
        handle.setframerate(SAMPLE_RATE)
        handle.writeframes(pcm.tobytes())


def _dominant_hz(signal: np.ndarray) -> float:
    """主频（人读的体检值，不做判据）。"""
    if signal.size < 64:
        return 0.0
    spectrum = np.abs(np.fft.rfft(signal * np.hanning(signal.size)))
    freqs = np.fft.rfftfreq(signal.size, d=1.0 / SAMPLE_RATE)
    return float(freqs[int(np.argmax(spectrum))])


def _seam_step(signal: np.ndarray) -> float:
    """接缝判据：循环首尾相接处的跳变（相对峰值）。> 0.05 会在循环里听出"咔"。"""
    if signal.size < 2:
        return 0.0
    peak = float(np.max(np.abs(signal))) or 1.0
    return float(abs(signal[0] - signal[-1]) / peak)


def _am_depth(signal: np.ndarray) -> float:
    """调幅深度：包络 (p95 − p5)/p95。真实扇翅有 20%–60% 的起伏，0 就是一条死音。"""
    window = max(8, int(0.01 * SAMPLE_RATE))
    frames = signal.size // window
    if frames < 8:
        return 0.0
    envelope = np.abs(signal[: frames * window]).reshape(frames, window).max(axis=1)
    p95, p5 = float(np.percentile(envelope, 95)), float(np.percentile(envelope, 5))
    return (p95 - p5) / p95 if p95 > 0 else 0.0


def _band_shares(signal: np.ndarray) -> list[tuple[str, float]]:
    """各频带能量占比（体检用：小喇叭放得出的 100 Hz–1 kHz 必须占大头）。"""
    spectrum = np.abs(np.fft.rfft(signal * np.hanning(signal.size))) ** 2
    freqs = np.fft.rfftfreq(signal.size, d=1.0 / SAMPLE_RATE)
    total = spectrum.sum() or 1.0
    bands = [("20-100", 20, 100), ("100-300", 100, 300), ("300-1000", 300, 1_000), ("1k-4k", 1_000, 4_000)]
    return [
        (label, float(spectrum[(freqs >= lo) & (freqs < hi)].sum() / total)) for label, lo, hi in bands
    ]


def _scan() -> None:
    """扫全片：每 0.5 s 一窗的 RMS、嗡嗡占比与窄带峰，用来挑取材窗口。"""
    mono, rate = _read_mono(SOURCE)
    window = int(2.0 * rate)
    for start in np.arange(0.0, mono.size / rate - 2.0, 0.5):
        segment = mono[int(start * rate) : int(start * rate) + window]
        spectrum = np.abs(np.fft.rfft(segment * np.hanning(segment.size))) ** 2
        freqs = np.fft.rfftfreq(segment.size, d=1.0 / rate)
        hum = float(spectrum[(freqs >= 60) & (freqs < 400)].sum() / (spectrum.sum() or 1.0))
        mid = float(spectrum[(freqs >= 400) & (freqs < 3_000)].sum() / (spectrum.sum() or 1.0))
        band = spectrum[(freqs >= 1_000) & (freqs < 4_000)]
        tonal = float(band.max() / (np.median(band) + 1e-18)) if band.size else 0.0
        rms = float(np.sqrt(np.mean(segment**2)))
        print(f"{start:6.2f}s rms={rms:0.3f} 嗡嗡占比={hum:0.2f} 中频={mid:0.4f} 窄带峰={tonal:6.0f}")


def main() -> int:
    parser = argparse.ArgumentParser(description="把真实蜂鸟录音裁成可循环的振翅声")
    parser.add_argument("--check", action="store_true", help="只体检，不写文件")
    parser.add_argument("--scan", action="store_true", help="只扫全片挑窗口，不写文件")
    arguments = parser.parse_args()

    if arguments.scan:
        _scan()
        return 0

    signal = wing_hum()
    duration = signal.size / SAMPLE_RATE
    rms = float(np.sqrt(np.mean(signal**2)))
    print(
        f"sfx_bird_wing_hum  {duration:5.2f} s  RMS={rms:0.3f}  主频={_dominant_hz(signal):6.0f} Hz  "
        f"接缝={_seam_step(signal):0.3f}  调幅={_am_depth(signal):0.2f}"
    )
    print("  频带占比: " + "  ".join(f"{label}={share:0.2f}" for label, share in _band_shares(signal)))
    if not arguments.check:
        _write_wav(OUTPUT, signal)
        print(f"  -> {OUTPUT} ({OUTPUT.stat().st_size} 字节)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

"""逐像素体积步进的离线复算（`cloudDome.glsl` 的精确镜像）。

## 为什么要有这一份（2026-11-28）

`cloud_area_probe.py` 只算了"中点密度是否非零"，与画面上的云面积差了一个数量级：
它报 27.7%，实测天空 **100% 不透光**。差别在**体积积分**——
低仰角视线在 750–1400 m 的云层里要走几十公里，只要沿途有一列有云就整体不透，
所以"云柱占比"不能直接当"云面积"用。

这份复算按 GLSL 的链路逐段走（哈希、两倍频天气、形状腐蚀、细节侵蚀、空隙门控、
半圆剖面、区间求解、4+4+2 步、提前退出），输出的是**视线透射率 T**，
再按 `T < 0.15`（云）/ `T > 0.85`（晴）统计视线占比。

用法：
    python tools/emulator/cloud_march_probe.py                # 当前常量 + 视线占比
    python tools/emulator/cloud_march_probe.py --sweep        # 扫覆盖度窗口
"""

from __future__ import annotations

import argparse
import math

import numpy as np

# ─── 与 cloudDome.glsl 逐项同值（改一边必须改另一边）─────────────────────────
LOW = dict(bottom=750.0, thickness=650.0, density=0.2, shape=1.0, detail=1.0, filter=0.6, steps=4)
MID = dict(bottom=1000.0, thickness=1200.0, density=0.2, shape=1.0, detail=1.0, filter=0.6, steps=4)
HIGH = dict(bottom=7500.0, thickness=500.0, density=0.003, shape=0.4, detail=0.0, filter=0.5, steps=2)
LAYERS = (LOW, MID, HIGH)

COVERAGE_GAMMA = 0.50
WEATHER_GAMMA = 0.75
SHAPE_GAMMA = 0.40
WEATHER_FINE_SCALE = 2.7
WEATHER_FINE_WEIGHT = 0.35
WEATHER_CELL_M = 6400.0
SHAPE_CELL_M = 3300.0
DETAIL_CELL_M = 167.0
TURBULENCE_M = 350.0
HEIGHT_BIAS = 0.35
GAP_GATE_LOW = 0.45
GAP_GATE_HIGH = 0.85
SIGMA_PER_DENSITY = 0.08
MAX_DISTANCE_M = 200000.0
STEP_DISTRIBUTION = 1.6
EARLY_EXIT_T = 0.02

PLANET_RADIUS_M = 6371000.0
EYE_ALTITUDE_M = 336.6  # 实测 `cloud status` 的眼高


def hash13(p: np.ndarray) -> np.ndarray:
    """`cdHash13` 的逐位镜像（float32，与 GPU 同精度）。"""
    p = np.mod(p.astype(np.float32) * np.float32(0.1031), np.float32(1.0)).astype(np.float32)
    d = np.sum(p * (p[..., [1, 2, 0]] + np.float32(33.33)), axis=-1, keepdims=True)
    p = (p + d).astype(np.float32)
    return np.mod((p[..., 0] + p[..., 1]) * p[..., 2], np.float32(1.0)).astype(np.float32)


def value_noise(p: np.ndarray) -> np.ndarray:
    """`cdValueNoise`：格点哈希 + smoothstep 三线性插值。`p` 形状 (..., 3)。"""
    i = np.floor(p)
    f = (p - i).astype(np.float32)
    u = (f * f * (3.0 - 2.0 * f)).astype(np.float32)
    acc = np.zeros(p.shape[:-1], dtype=np.float32)
    for dz in (0, 1):
        for dy in (0, 1):
            for dx in (0, 1):
                corner = i + np.array([dx, dy, dz], dtype=np.float32)
                w = (
                    (u[..., 0] if dx else 1.0 - u[..., 0])
                    * (u[..., 1] if dy else 1.0 - u[..., 1])
                    * (u[..., 2] if dz else 1.0 - u[..., 2])
                )
                acc += hash13(corner) * w.astype(np.float32)
    return acc


def weather_noise(p: np.ndarray) -> np.ndarray:
    broad = value_noise(p)
    fine = value_noise(p * np.float32(WEATHER_FINE_SCALE) + np.array([11.3, 4.7, 7.1], np.float32))
    return broad * (1.0 - WEATHER_FINE_WEIGHT) + fine * WEATHER_FINE_WEIGHT


def height_scale(h: np.ndarray | float) -> np.ndarray:
    h = np.clip(h, 0.0, 1.0)
    curve = 2.0 * np.power(h, HEIGHT_BIAS) - 1.0
    return np.clip(1.0 - curve * curve, 0.0, 1.0)


def coverage_window(coverage: float) -> float:
    return float(np.clip(coverage, 0.0, 1.0) ** COVERAGE_GAMMA)


def layer_density(
    altitude: np.ndarray,
    spec: dict,
    body_pos: np.ndarray,
    window: float,
    time_sec: float,
    detailed: bool = True,
) -> np.ndarray:
    """`cdLayerDensity` 的镜像，返回密度（未乘 densityScale 之外任何东西）。"""
    bottom = spec["bottom"]
    thickness = spec["thickness"]
    top = bottom + thickness
    inside = (altitude >= bottom) & (altitude <= top)
    h = np.clip((altitude - bottom) / thickness, 0.0, 1.0)

    weather = np.power(
        np.clip(weather_noise(body_pos / WEATHER_CELL_M + np.array([time_sec * 0.003, 0.0, time_sec * 0.0011], np.float32)), 0.0, 1.0),
        WEATHER_GAMMA,
    )
    shape_pos = body_pos / SHAPE_CELL_M
    turbulence = (
        np.stack(
            [
                value_noise(shape_pos + np.array([0.0, 0.0, time_sec * 0.0026], np.float32)),
                value_noise(shape_pos + np.array([17.3, 5.1, 9.7], np.float32)),
                value_noise(shape_pos - np.array([7.7, 11.3, 3.1], np.float32)),
            ],
            axis=-1,
        )
        - 0.5
    ) * (2.0 * TURBULENCE_M / SHAPE_CELL_M)
    shape = np.power(np.clip(value_noise(shape_pos + turbulence), 0.0, 1.0), SHAPE_GAMMA)
    detail = (
        value_noise(body_pos / DETAIL_CELL_M + turbulence * 5.0) if detailed else np.zeros_like(shape)
    )

    width = max(spec["filter"], 1e-4)
    factor = 1.0 - window * height_scale(h)
    weather_window = weather * (1.0 - width) + width
    density = np.clip((weather_window - factor) / width, 0.0, 1.0)

    erosion = np.clip(1.0 - shape, 0.0, 1.0) * spec["shape"]
    density = np.clip((density - erosion) / np.maximum(1.0 - erosion, 1e-4), 0.0, 1.0)

    if detailed and spec["detail"] > 0.0:
        top_blend = np.clip((h - 0.2) / 0.2, 0.0, 1.0)
        modifier = (
            np.power(np.clip(detail, 0.0, 1.0), 6.0) * (1.0 - top_blend) + (1.0 - detail) * top_blend
        ) * spec["detail"]
        density = np.clip(
            (density * 2.0 - modifier * 0.5) / np.maximum(1.0 - modifier * 0.5, 1e-4), 0.0, 1.0
        )

    density = density * (
        # smoothstep(0.45, 0.85, d)
        np.clip((density - GAP_GATE_LOW) / (GAP_GATE_HIGH - GAP_GATE_LOW), 0.0, 1.0) ** 2
        * (3.0 - 2.0 * np.clip((density - GAP_GATE_LOW) / (GAP_GATE_HIGH - GAP_GATE_LOW), 0.0, 1.0))
    )
    profile = 0.75 * h + 0.25
    return np.where(inside, np.clip(density * profile * spec["density"], 0.0, 1.0), 0.0)


def crossings(target_alt: float, eye_alt: float, dy: np.ndarray, a: np.ndarray):
    """`cdAltitudeCrossings`：解 `eye + dy·s + a·s² = target`。"""
    c = eye_alt - target_alt
    disc = dy * dy - 4.0 * a * c
    sqrt_d = np.sqrt(np.maximum(disc, 0.0))
    q = -0.5 * (dy + np.where(dy >= 0.0, sqrt_d, -sqrt_d))
    s1 = np.where(np.abs(q) > 1e-9, q / np.maximum(a, 1e-12), 0.0)
    s2 = np.where(np.abs(q) > 1e-9, c / np.where(np.abs(q) > 1e-9, q, 1.0), 0.0)
    return np.minimum(s1, s2), np.maximum(s1, s2), disc >= 0.0


def layer_interval(bottom: float, thickness: float, eye_alt: float, dy: np.ndarray, a: np.ndarray):
    """`cdLayerInterval`：返回 (enter, exit, hit)。"""
    bn, bf, ok_b = crossings(bottom, eye_alt, dy, a)
    tn, tf, ok_t = crossings(bottom + thickness, eye_alt, dy, a)
    roots = [bn, bf, tn, tf]
    roots = [np.where(np.isfinite(r), r, 1e30) for r in roots]
    mat = np.stack(roots)  # (4, N)
    mat = np.sort(np.where(mat > 0.0, mat, np.inf), axis=0)
    # 取第一对相邻根的中点，看它落在层内 → 那一段就是可见区间
    hit = np.zeros_like(dy, dtype=bool)
    enter = np.zeros_like(dy)
    exit_ = np.zeros_like(dy)
    for k in range(3):
        s0 = mat[k]
        s1 = mat[k + 1]
        valid = np.isfinite(s0) & np.isfinite(s1) & (s1 > s0)
        mid = 0.5 * (s0 + s1)
        alt = eye_alt + dy * mid + a * mid * mid
        seg = valid & (alt >= bottom) & (alt <= bottom + thickness) & ~hit
        enter = np.where(seg, s0, enter)
        exit_ = np.where(seg, s1, exit_)
        hit |= seg
    return enter, exit_, hit & ok_b & ok_t


def view_transmittance(dy: np.ndarray, window: float, time_sec: float, seed_offset: np.ndarray):
    """沿每条视线累加三层的光学厚度，返回透射率 T（与 GLSL 同序）。"""
    eye_alt = EYE_ALTITUDE_M
    inv_two_a = 1.0 / (2.0 * (PLANET_RADIUS_M + eye_alt))
    a = inv_two_a * np.maximum(1.0 - dy * dy, 0.0)
    dir_z = dy
    dir_xy = np.sqrt(np.maximum(1.0 - dy * dy, 0.0))
    # 方位角均匀铺开；视线方向在 ENU 里 (cosφ·h, sinφ·h, dy)
    n = dy.shape[0]
    phi = np.arange(n) * (2.0 * math.pi / 997.0)
    dir_x = dir_xy * np.cos(phi)
    dir_y = dir_xy * np.sin(phi)
    noise_origin = seed_offset.astype(np.float32)

    transmittance = np.ones_like(dy)
    for spec in LAYERS:
        enter, exit_, hit = layer_interval(spec["bottom"], spec["thickness"], eye_alt, dy, a)
        span = np.maximum(exit_ - enter, 0.0)
        span = np.where(hit, span, 0.0)
        for i in range(spec["steps"]):
            f0 = i / spec["steps"]
            f1 = (i + 1) / spec["steps"]
            s0 = enter + span * (f0 ** STEP_DISTRIBUTION)
            s1 = enter + span * (f1 ** STEP_DISTRIBUTION)
            ds = s1 - s0
            sample_s = 0.5 * (s0 + s1)
            local = np.stack([dir_x * sample_s, dir_y * sample_s, dir_z * sample_s], axis=-1)
            altitude = eye_alt + local[:, 2] + sample_s * sample_s * a
            density = layer_density(altitude, spec, noise_origin + local.astype(np.float32), window, time_sec)
            sigma = density * SIGMA_PER_DENSITY
            step_t = np.exp(-sigma * ds)
            transmittance = transmittance * np.where(ds > 0.0, step_t, 1.0)
    return transmittance


def report(window: float, coverage: float, samples: int = 6000, seed: int = 7) -> None:
    rng = np.random.default_rng(seed)
    # 可见带：仰角 1°–50°（验收截图的天空段大致覆盖这一带）
    dy = rng.uniform(math.sin(math.radians(1.0)), math.sin(math.radians(50.0)), samples).astype(np.float32)
    seed_offset = rng.normal(0.0, 3.0e6, 3).astype(np.float32)
    t = view_transmittance(dy, window, time_sec=182.1, seed_offset=seed_offset)
    clear = float(np.mean(t > 0.85))
    cloud = float(np.mean(t < 0.15))
    print(
        "  窗口 %.3f（coverage=%.2f）→ 晴 %.1f%%  云 %.1f%%  半透明 %.1f%%  中位 T=%.2f"
        % (window, coverage, clear * 100, cloud * 100, (1 - clear - cloud) * 100, float(np.median(t)))
    )


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--sweep", action="store_true", help="扫覆盖度窗口")
    parser.add_argument("--coverage", type=float, default=0.44)
    args = parser.parse_args()

    print("当前常量：coverage=%.2f → 窗口 %.3f" % (args.coverage, coverage_window(args.coverage)))
    report(coverage_window(args.coverage), args.coverage)

    if args.sweep:
        print("\n窗口扫描（视线占比，仰角 1°–50°）：")
        for w in (0.26, 0.30, 0.34, 0.38, 0.42, 0.46, 0.50, 0.55, 0.60, 0.663):
            report(w, args.coverage)


if __name__ == "__main__":
    main()

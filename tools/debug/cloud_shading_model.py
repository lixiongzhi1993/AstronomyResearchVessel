"""云穹顶**着色**的离线镜像：按 `cdMarchLayer` 逐样本累加，输出云像素的亮度统计。

## 为什么需要它

`cloud_layer_area_model.py` 只算透射率（面积），不看颜色。于是"云核一片白、没有梯度"
这类**着色**问题只能靠装包 → 截图 → 数直方图 → 改常量 → 再装包的循环，一次十几分钟。
本脚本把 `cdMarchLayer` 的散射累加照搬成 numpy：同一份噪声、同一组步进、同一组常量，
因此**改常量后可以在秒级看到云像素的 p5/p50/p95、标准差、饱和占比、蓝−红**。

它不能替代机上实测（相位 / 多散射 / 输出的 sRGB 编码仍有近似），但足以：
① 判"某个常量改动是把梯度拉开还是压平"；② 找到"饱和占比降下来"的参数区间。

## 与着色器的对应关系

| 本文件 | `cloudDome.glsl` |
| --- | --- |
| `SHADING` 字典 | `CD_*` 常量（除步进数） |
| `march_layer_shading` | `cdMarchLayer` 的循环体 |
| `shoulder` | 2026-11-29 新增的高光肩部（替代 `min(x, CD_MAX_SCATTER)`） |
| `composite` | `surfaceSky` 末尾的 alpha 合成 + 空气透视 |

用法：

    python tools/debug/cloud_shading_model.py
    python tools/debug/cloud_shading_model.py --cap-mode hard     # 复现改之前（硬夹）
"""

import argparse
import sys
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "emulator"))
sys.path.insert(0, str(Path(__file__).resolve().parent))

import cloud_layer_area_model as model  # noqa: E402
import cloud_relief_stats as relief  # noqa: E402

F32 = np.float32

# 与 `cloudDome.glsl` 的常量一一对应。改这里只影响离线预测，**改观感必须改 GLSL**。
SHADING = {
    "sigma_per_density": 0.08,
    "hg_forward": 0.70,
    "hg_backward": -0.20,
    "hg_blend": 0.5,
    "sun_gain": 4.2,
    "powder_strength": 0.8,
    "multi_rate": 0.62,
    "multi_extinction": 0.5,
    "multi_octaves": 3,
    "max_scatter": 0.93,
    "highlight_knee": 0.70,
    "albedo_gain": 1.15,
    "core_rate": 0.60,
    "core_sun": 0.74,
    "ambient_edge": 0.90,
    "ambient_core": 0.18,
    "base_shade": 0.55,
    "relief_mid": 0.44,
    "relief_gain": 1.00,
    "relief_min": 0.75,
    "relief_max": 1.25,
    "core_buried_low": 1.0,
    "core_buried_high": 5.0,
    "core_buried_shade": 0.80,
    "core_buried_ambient": 1.6,
    "aerial_wash_m": 45000.0,
    "aerial_wash_max": 0.8,
}

# 实测的一帧光照（2026-11-29 · `cloud status` + 关云参照帧反解的线性值）
SUN_LIGHT = np.array([1.000, 0.944, 0.914], dtype=F32)
AMBIENT_LIGHT = np.array([0.268, 0.291, 0.328], dtype=F32)
SUN_DIR = np.array([-0.520, 0.480, 0.707], dtype=F32)
SUN_DIR = SUN_DIR / np.linalg.norm(SUN_DIR)
HORIZON_SKY = np.array([0.40, 0.54, 0.76], dtype=F32)


def hg(cos_theta, g):
    """Henyey–Greenstein 相函数（与 `cdHenyeyGreenstein` 同式）。"""
    denom = np.maximum(1.0 + g * g - 2.0 * g * cos_theta, 1e-4)
    return (1.0 - g * g) / np.power(denom, F32(1.5))


def dual_lobe(cos_theta):
    return (1.0 - SHADING["hg_blend"]) * hg(cos_theta, SHADING["hg_forward"]) + (
        SHADING["hg_blend"]
    ) * hg(cos_theta, SHADING["hg_backward"])


def multiple_scatter(tau):
    """`cdMultipleScatter`：3 阶几何级数近似。"""
    total = np.zeros_like(tau)
    a, b = 1.0, 1.0
    for _ in range(SHADING["multi_octaves"]):
        total = total + a * np.exp(-tau * b)
        a *= SHADING["multi_rate"]
        b *= SHADING["multi_extinction"]
    return np.minimum(total, 2.004)


def shoulder(x, knee, cap):
    """高光肩部：≤ knee 线性保留，以上指数逼近 cap（永不越过 cap）。"""
    span = max(cap - knee, 1e-4)
    over = np.maximum(x - knee, 0.0)
    return np.minimum(x, knee) + span * (1.0 - np.exp(-over / span))


def cap_radiance(x, mode):
    if mode == "hard":
        return np.minimum(x, SHADING["max_scatter"])
    return shoulder(x, SHADING["highlight_knee"], SHADING["max_scatter"])


def march_layer_shading(layer, share, eye_alt, dirs, coverage, time_sec, steps, cap_mode):
    """返回 (云色 rgb, 不透明度) 两张 (N, 3) / (N,) 数组。"""
    dy = dirs[..., 2]
    inv_two_a = F32(1.0 / (2.0 * model.PLANET_RADIUS_M))
    a = inv_two_a * np.maximum(F32(1.0) - dy * dy, F32(0.0))
    specs = dict(layer)
    specs["share"] = share
    expanded = dict(specs)
    expanded["bottom"] = float(model.expanded_bottom(specs))
    expanded["thickness"] = float(model.expanded_thickness(specs))
    interval = model.layer_interval(expanded, F32(eye_alt), dy, a)
    count = dy.shape[0]
    if interval is None:
        return np.zeros((count, 3), dtype=F32), np.zeros(count, dtype=F32)
    enter, exit_, found = interval
    noise_origin = np.array([F32(1234567.0), F32(-987654.0), F32(337.0)], dtype=F32)
    transmittance = np.ones(count, dtype=F32)
    scatter = np.zeros((count, 3), dtype=F32)
    view_od = np.zeros(count, dtype=F32)
    phase = dual_lobe(np.clip(dirs @ SUN_DIR, -1.0, 1.0)) * SHADING["sun_gain"]
    bottom = F32(layer["bottom"])
    thickness = F32(layer["thickness"])
    for i in range(steps):
        f0 = F32(i) / F32(steps)
        f1 = F32(i + 1) / F32(steps)
        s0 = enter + (exit_ - enter) * np.power(f0, F32(model.CD_STEP_DISTRIBUTION))
        s1 = enter + (exit_ - enter) * np.power(f1, F32(model.CD_STEP_DISTRIBUTION))
        ds = s1 - s0
        sample_s = F32(0.5) * (s0 + s1)
        local = dirs * sample_s[..., None]
        altitude = F32(eye_alt) + local[..., 2] + sample_s * sample_s * a
        body_pos = noise_origin + local
        relative, inside = relief.layer_sample(
            altitude, specs, body_pos, F32(coverage * share), time_sec
        )
        density = relative * F32(specs["density"]) * found
        sigma = density * F32(SHADING["sigma_per_density"])
        view_od = view_od + sigma * ds
        sun_od = relief.sun_optical_depth(
            altitude, specs, body_pos, F32(coverage * share), time_sec, SUN_DIR
        )
        optical_step = 1.0 - np.exp(-sigma * ds)
        sun_t = np.exp(-sun_od)
        multi = multiple_scatter(sun_od * F32(SHADING["sigma_per_density"]))
        powder = np.clip(1.0 - np.exp(-2.0 * view_od * F32(SHADING["powder_strength"])), 0.0, 1.0)
        sun_direct = sun_t * multi * powder * phase
        core = 1.0 - np.exp(-view_od * F32(SHADING["core_rate"]))
        sun_share = sun_direct * (1.0 - core) + F32(SHADING["core_sun"]) * core
        rel_density = np.clip(relative, 0.0, 1.0)
        rel = 1.0 + (rel_density - F32(SHADING["relief_mid"])) * F32(SHADING["relief_gain"])
        sun_share = sun_share * np.clip(rel, F32(SHADING["relief_min"]), F32(SHADING["relief_max"]))
        height_fraction = np.clip((altitude - bottom) / thickness, F32(0.0), F32(1.0))
        sun_share = sun_share * (
            F32(SHADING["base_shade"]) + (1.0 - F32(SHADING["base_shade"])) * height_fraction
        )
        buried = np.clip(
            (sun_od - F32(SHADING["core_buried_low"]))
            / max(SHADING["core_buried_high"] - SHADING["core_buried_low"], 1e-4),
            0.0,
            1.0,
        )
        buried = buried * buried * (3.0 - 2.0 * buried)
        sun_share = sun_share * (1.0 - (1.0 - F32(SHADING["core_buried_shade"])) * buried * core)
        ambient_share = (
            F32(SHADING["ambient_edge"]) * (1.0 - core) + F32(SHADING["ambient_core"]) * core
        )
        ambient_share = ambient_share * (
            1.0 + (F32(SHADING["core_buried_ambient"]) - 1.0) * buried * core
        )
        light = (
            SUN_LIGHT * sun_share[..., None] + AMBIENT_LIGHT * ambient_share[..., None]
        ) * F32(SHADING["albedo_gain"])
        scatter = scatter + transmittance[..., None] * optical_step[..., None] * light
        transmittance = transmittance * (1.0 - optical_step)
    alpha = np.clip(1.0 - transmittance, 0.0, 1.0)
    radiance = np.where(alpha[..., None] > 1e-4, scatter / np.maximum(alpha[..., None], 1e-4), 0.0)
    radiance = cap_radiance(radiance, cap_mode)
    return radiance, alpha * found


def composite(radiance, alpha, dirs, eye_alt):
    """与 `surfaceSky` 末尾同构：空气透视洗色 + alpha 合成天空。"""
    dy = np.maximum(dirs[..., 2], 0.02)
    cloud_mid = model.LOW["bottom"] + 0.5 * model.LOW["thickness"]
    distance = np.clip((cloud_mid - eye_alt) / dy, 200.0, model.CD_MAX_DISTANCE_M)
    wash = np.clip(1.0 - np.exp(-distance / SHADING["aerial_wash_m"]), 0.0, SHADING["aerial_wash_max"])
    sky = np.broadcast_to(HORIZON_SKY, radiance.shape).copy()
    washed = radiance * (1.0 - wash[..., None]) + sky * wash[..., None]
    return sky * (1.0 - alpha[..., None]) + washed * alpha[..., None], sky


def to_srgb(x):
    return 255.0 * np.clip(x, 0.0, 1.0) ** (1.0 / 2.2)


def report(coverage, eye_alt, shares, cap_mode):
    dirs, _, _ = model.sky_directions()
    radiance = np.zeros((dirs.shape[0], 3), dtype=F32)
    alpha = np.zeros(dirs.shape[0], dtype=F32)
    transmittance = np.ones(dirs.shape[0], dtype=F32)
    for layer, share in zip((model.LOW, model.MID, model.HIGH), shares):
        steps = relief.LAYER_STEPS[layer["name"]]
        r, a = march_layer_shading(layer, share, eye_alt, dirs, coverage, 0.0, steps, cap_mode)
        # 层间按透射率叠加（与 `cdMarchLayer` 共用一个 `transmittance` 累加器同义）
        radiance = radiance + transmittance[..., None] * r * a[..., None]
        transmittance = transmittance * (1.0 - a)
        alpha = 1.0 - transmittance
    # 已按预乘累加，除以 alpha 得颜色
    color = np.where(alpha[..., None] > 1e-4, radiance / np.maximum(alpha[..., None], 1e-4), 0.0)
    color = cap_radiance(color, cap_mode)
    out, sky = composite(color, alpha, dirs, eye_alt)
    srgb = to_srgb(out)
    lum = srgb.mean(axis=1)
    blown = srgb.mean(axis=1) >= 250.0
    far = srgb[:, 2] - srgb[:, 0]
    print(f"云量 c={coverage:.2f} 眼高={eye_alt:.0f}m 份额={shares} 高光={cap_mode}")
    print(
        "  云像素亮度 p5/p50/p95 = {:.1f}/{:.1f}/{:.1f}  跨度={:.1f}  标准差={:.1f}".format(
            np.percentile(lum, 5),
            np.percentile(lum, 50),
            np.percentile(lum, 95),
            np.percentile(lum, 95) - np.percentile(lum, 5),
            lum.std(),
        )
    )
    print(
        "  ≥250（夹平）占比={:.1f}%   ≥240 占比={:.1f}%   平均蓝−红={:+.1f}   天空亮度={:.1f}".format(
            blown.mean() * 100.0,
            (lum >= 240).mean() * 100.0,
            float(far.mean()),
            float(to_srgb(sky).mean()),
        )
    )


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--coverage", type=float, default=0.44)
    parser.add_argument("--eye-alt", type=float, default=1.65)
    parser.add_argument("--cap-mode", choices=("shoulder", "hard"), default="shoulder")
    args = parser.parse_args()
    report(args.coverage, args.eye_alt, (1.0, 0.5, 0.80), args.cap_mode)


if __name__ == "__main__":
    main()

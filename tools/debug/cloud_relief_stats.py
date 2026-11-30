"""云内受光项的**加权分布**探针：为 `CD_RELIEF_MID` 与云核埋深阈值找标定点。

## 为什么需要它

`cloudDome.glsl` 的云内起伏着色（`CD_RELIEF_*`）与云核埋深（`CD_CORE_BURIED_*`）都是
"用已经算出来的量做便宜映射"，参数必须落在**真实分布的中间**才叫"加结构不加亮度"：

* `CD_RELIEF_MID` 若比实际中位数低太多，`1 + (relative − mid)·gain` 会整片撞上限
  ⇒ 所有云核被同一个系数乘，起伏变成"整体提亮 20%"，画面上仍是均匀白板；
* 埋深阈值若落在分布的尾巴上，`smoothstep` 对绝大多数样本恒 0 或恒 1，同样没有梯度。

2026-11-29 实测：`CD_RELIEF_MID = 0.33` 是**门控挪到相对密度之前**标的（那时加权中位数
0.31）。门控抬到 0.72/0.86 之后，幸存的样本相对密度全部 ≥ 0.72 ⇒ 中位数接近 0.9，
`MID = 0.33` 让 90% 的样本撞在上限 1.20。云像素 p5–p95 只有 24 级、标准差 8.4，
负责人观感是"白得发光、没有颜色梯度"。本脚本把新分布量出来。

## 口径

与 `cloud_layer_area_model.py` 同一套噪声 / 步进，但**按对像素颜色的贡献加权**
（`w = 透射率 × 该段遮蔽率`，与 `cdMarchLayer` 的 `transmittance * opticalStep` 同义），
只统计参考带（贴地 2–25° 仰角）。三层一起统计并按层分开打印。

用法：

    python tools/debug/cloud_relief_stats.py
    python tools/debug/cloud_relief_stats.py --coverage 0.44 --eye-alt 336
"""

import argparse
import math
import sys
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "emulator"))
import cloud_layer_area_model as model  # noqa: E402

F32 = np.float32

# 各层的步进数：必须与 `cloudDome.glsl` 的 `CD_LOW_STEPS` / `CD_MID_STEPS` / `CD_HIGH_STEPS` 一致
LAYER_STEPS = {"低云": 16, "中云": 12, "高云": 4}
# 向阳光学厚度的步数（`CD_LIGHT_STEPS`）
LIGHT_STEPS = 2


def layer_sample(altitude, layer, body_pos, coverage, time_sec):
    """返回 (合成密度 0..1, 相对密度 0..1)：相对密度 = 包络×门控×剖面（未乘 densityScale）。"""
    bottom = F32(layer["bottom"])
    thickness = F32(layer["thickness"])
    top = bottom + thickness
    height_fraction = np.clip((altitude - bottom) / thickness, F32(0.0), F32(1.0))
    weather, shape, detail = model.noise_channels(body_pos, time_sec, True)
    wobble = (weather - F32(0.5)) * F32(2.0)
    local_bottom = bottom + wobble * thickness * F32(model.CD_BASE_WOBBLE_FRACTION)
    local_top = top + wobble * thickness * F32(model.CD_TOP_WOBBLE_FRACTION)
    inside = (altitude >= local_bottom) & (altitude <= local_top)
    span = np.maximum(local_top - local_bottom, F32(1e-3))
    local_fraction = np.clip((altitude - local_bottom) / span, F32(0.0), F32(1.0))
    window = model.coverage_window(F32(coverage))
    factor = F32(1.0) - window * model.coverage_shape(height_fraction)
    density = np.clip(
        (weather - factor) / np.maximum(F32(layer["filter"]), F32(1e-4)), F32(0.0), F32(1.0)
    )
    erosion = np.clip(F32(1.0) - shape, F32(0.0), F32(1.0)) * F32(layer["shape_amount"])
    density = np.clip(density * (F32(1.0) - erosion), F32(0.0), F32(1.0))
    if layer["detail_amount"] > 0:
        top_blend = np.clip((height_fraction - F32(0.2)) / F32(0.2), F32(0.0), F32(1.0))
        modifier = (
            np.power(np.clip(detail, F32(0.0), F32(1.0)), F32(6.0)) * top_blend
            + (F32(1.0) - detail) * (F32(1.0) - top_blend)
        ) * F32(layer["detail_amount"])
        density = np.clip(
            density * (F32(1.0) - modifier * F32(model.CD_DETAIL_CARVE)), F32(0.0), F32(1.0)
        )
    envelope = model.smoothstep(F32(0.0), F32(model.CD_BASE_TAPER), local_fraction) * (
        F32(1.0) - model.smoothstep(F32(1.0) - F32(model.CD_TOP_TAPER), F32(1.0), local_fraction)
    )
    profile = F32(0.75) * height_fraction + F32(0.25)
    shaped = np.clip(density * envelope, F32(0.0), F32(1.0))
    shaped = shaped * model.smoothstep(
        F32(model.CD_GAP_GATE_LOW), F32(model.CD_GAP_GATE_HIGH), shaped
    )
    relative = np.clip(shaped * profile, F32(0.0), F32(1.0))
    return np.where(inside, relative, F32(0.0)), inside


def sun_optical_depth(altitude, layer, body_pos, coverage, time_sec, sun_dir):
    """沿太阳方向的 2 步光学厚度（与 `cdMarchLayer` 的光照步同构，粗密度）。"""
    thickness = F32(layer["thickness"])
    total = np.zeros_like(altitude)
    for k in range(LIGHT_STEPS):
        light_s = F32(k + 1) * thickness * F32(0.5)
        light_pos = body_pos + sun_dir * light_s
        light_alt = altitude + sun_dir[2] * light_s
        # 光照步用 detailed=False（`cdLayerDensityCoarse`）
        coarse = model.layer_density(light_alt, layer, light_pos, coverage, time_sec, detailed=False)
        total = total + coarse * light_s
    return total * F32(model.CD_SIGMA_PER_DENSITY)


def collect(coverage, eye_alt, shares, time_sec=0.0):
    """返回 (每层的 (相对密度数组, 权重数组, τ_sun 数组))。"""
    dirs, _, _ = model.sky_directions()
    inv_two_a = F32(1.0 / (2.0 * model.PLANET_RADIUS_M))
    dy = dirs[..., 2]
    a = inv_two_a * np.maximum(F32(1.0) - dy * dy, F32(0.0))
    sun_dir = np.array([0.52, -0.48, 0.7071], dtype=F32)
    noise_origin = np.array([F32(1234567.0), F32(-987654.0), F32(337.0)], dtype=F32)
    out = []
    for layer, share in zip((model.LOW, model.MID, model.HIGH), shares):
        specs = dict(layer)
        specs["share"] = share
        expanded = dict(specs)
        expanded["bottom"] = float(model.expanded_bottom(specs))
        expanded["thickness"] = float(model.expanded_thickness(specs))
        interval = model.layer_interval(expanded, F32(eye_alt), dy, a)
        steps = LAYER_STEPS[layer["name"]]
        if interval is None:
            out.append((np.zeros(1), np.zeros(1), np.zeros(1)))
            continue
        enter, exit_, found = interval
        transmittance = np.ones(dy.shape, dtype=F32)
        relatives, weights, taus = [], [], []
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
            relative, inside = layer_sample(
                altitude, specs, body_pos, F32(coverage * share), time_sec
            )
            sigma = relative * F32(specs["density"]) * F32(model.CD_SIGMA_PER_DENSITY)
            optical_step = 1.0 - np.exp(-sigma * ds)
            weight = transmittance * optical_step * found
            tau = sun_optical_depth(
                altitude, specs, body_pos, F32(coverage * share), time_sec, sun_dir
            )
            relatives.append(relative[found])
            weights.append(weight[found])
            taus.append(tau[found])
            transmittance = transmittance * (1.0 - optical_step)
        out.append(
            (
                np.concatenate(relatives) if relatives else np.zeros(1),
                np.concatenate(weights) if weights else np.zeros(1),
                np.concatenate(taus) if taus else np.zeros(1),
            )
        )
    return out


def weighted_percentile(values, weights, qs):
    """按权重求分位数（权重为 0 的样本不参与）。"""
    order = np.argsort(values)
    v = values[order]
    w = weights[order]
    total = w.sum()
    if total <= 0:
        return [float("nan")] * len(qs)
    cumulative = np.cumsum(w) / total
    return [float(v[np.searchsorted(cumulative, q)]) for q in qs]


def report(coverage, eye_alt, shares):
    print(f"云量 c={coverage:.2f} 眼高={eye_alt:.0f}m 份额={shares} 窗口=2–25° 仰角")
    merged_rel, merged_w, merged_tau = [], [], []
    for (layer, (relatives, weights, taus)) in zip((model.LOW, model.MID, model.HIGH), collect(coverage, eye_alt, shares)):
        if weights.sum() <= 0:
            print(f"  {layer['name']}: 无贡献样本")
            continue
        q = weighted_percentile(relatives, weights, [0.1, 0.25, 0.5, 0.75, 0.9])
        mean = float((relatives * weights).sum() / weights.sum())
        tq = weighted_percentile(taus, weights, [0.1, 0.5, 0.9])
        print(
            f"  {layer['name']}: 相对密度 加权均值={mean:.3f} p10/25/50/75/90="
            + "/".join(f"{x:.3f}" for x in q)
            + f"   τ_sun p10/50/90=" + "/".join(f"{x:.1f}" for x in tq)
        )
        merged_rel.append(relatives)
        merged_w.append(weights)
        merged_tau.append(taus)
    rel = np.concatenate(merged_rel)
    w = np.concatenate(merged_w)
    tau = np.concatenate(merged_tau)
    q = weighted_percentile(rel, w, [0.05, 0.1, 0.25, 0.5, 0.75, 0.9, 0.95])
    mean = float((rel * w).sum() / w.sum())
    tq = weighted_percentile(tau, w, [0.1, 0.25, 0.5, 0.75, 0.9])
    print(
        "  三层合并: 相对密度 加权均值={:.3f} p5/10/25/50/75/90/95=".format(mean)
        + "/".join(f"{x:.3f}" for x in q)
    )
    print("            τ_sun p10/25/50/75/90=" + "/".join(f"{x:.2f}" for x in tq))
    print()
    print("判据：`CD_RELIEF_MID` 取**中位数**；`CD_CORE_BURIED_LOW/HIGH` 取 τ_sun 的 p25/p75，")
    print("      让 smoothstep 对一半样本在动，而不是恒 0 / 恒 1。")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--coverage", type=float, default=0.44)
    parser.add_argument("--eye-alt", type=float, default=1.65)
    args = parser.parse_args()
    report(args.coverage, args.eye_alt, (1.0, 0.5, 0.80))


if __name__ == "__main__":
    main()

"""云层不透明度模型（`cloudDome.glsl` 密度链的 Python 逐行复刻，float32）。

## 为什么要有这个文件

`cloud debug 9/10/11` 能在模拟器上量出「单层不透光面积」，但**截图统计不稳**：
2026-11-28 同一档位在两次连拍之间量到 42% 与 69%，原因是切档后首帧可能落在过渡态
（`shot.py --burst` 按方差挑帧，挑出来的未必是稳态帧）。参数标定不能建立在会漂的
读数上，所以把判定搬到这里：同一条链（天气三倍频 → 对比度扩展 → 抬高位 → 覆盖度重映射
→ 形状腐蚀 → 细节侵蚀 → 空隙门控 → 竖直剖面 × 密度尺度 → 4 步体积步进 × 消光）
在 CPU 上用 float32 重放，方向固定、种子固定，**同一输入永远同一面积**。

它的档位是「模型」而不是「实测」：绝对面积与截图可能差几个百分点（相机视锥、云掩膜阈值、
色调映射都不同），最终判据仍是模拟器截图。这个口径与 `docs/knowledge-base` 的三档一致：
本文件的结论一律 `未验证`，除非同一轮有对应截图。

## 采样窗口必须与截图口径一致（2026-11-28 校准）

早期版本按"眼高 337 m、仰角 2–60°"取方向，与贴地取证的截图差 **3.6 倍**（并集 14.8% vs 54.0%）。
原因不是模型错，是**两个窗口不同**：截图只覆盖 0–25° 仰角带且眼高 1.65 m，斜径只有半边天的一半长。
改成参考带窗口（眼高 1.65 m、仰角 2–25°，见 `docs/design/tellux-visual-alignment.md` §2.4.1）后：

| 行星云量 | 模型（参考带） | 截图实测 | 差 |
| --- | --- | --- | --- |
| 0.30 | 38.4% | 35.1% | +3.3 |
| 0.44 | 51.6% | 54.0% | −2.4 |

⇒ 本模型的默认输出**就是设计里的参考带面积**，与截图差 ≤ 3.3 点。仍不当作实测，
但可以拿它来反解参数（例如"γ 调到哪里面积落到 44%"），再用一张截图确认。

## 用法

    python tools/emulator/cloud_layer_area_model.py            # 默认参数表（参考带窗口）
    python tools/emulator/cloud_layer_area_model.py --tune     # 反解份额

输出：每层的不透光面积（不透明度 > 0.5 的方向占比）、层并集面积、以及按云的
"蓝天保留率"。方向网格固定（方位 72 段 / 仰角 2–25°、按 tan 均匀）、种子固定。
"""

from __future__ import annotations

import argparse
import math

import numpy as np

F32 = np.float32

# ── 与 cloudDome.glsl 逐项同值（改这里必须同步着色器，反之亦然） ──────────────
# 2026-11-28：本表的 `CD_*` 常量由 `CloudDomeShaderParityTest` 的「模型常量必须与着色器逐项同值」
# 逐条比对（BUG-0221 之后加的锁）。此前 `CD_COVERAGE_GAMMA` 漂在旧的 0.94 上，
# 用这个模型反解云量会按**错误的窗口**算面积 —— 改一个常量忘了改另一处的代价是"方向对、幅度全错"。
CD_WEATHER_CELL_M = F32(6400.0)
CD_SHAPE_CELL_M = F32(3300.0)
CD_DETAIL_CELL_M = F32(167.0)
CD_TURBULENCE_M = F32(350.0)
CD_WEATHER_BROAD_WEIGHT = F32(0.30)
CD_WEATHER_FINE_WEIGHT = F32(0.42)
CD_WEATHER_MICRO_WEIGHT = F32(0.28)
CD_WEATHER_FINE_SCALE = F32(2.7)
CD_WEATHER_MICRO_SCALE = F32(8.0)
CD_WEATHER_CONTRAST = F32(3.0)
CD_WEATHER_GAMMA = F32(0.75)
CD_SHAPE_GAMMA = F32(0.40)
CD_COVERAGE_GAMMA = F32(1.21)  # 2026-11-28 第五次标定：0.94 → 1.21（曾漏改，见 BUG-0221）
CD_COVERAGE_SHAPE_BASE = F32(0.65)
CD_COVERAGE_SHAPE_TOP = F32(0.35)
CD_GAP_GATE_LOW = F32(0.72)
CD_GAP_GATE_HIGH = F32(0.86)
# 竖向形态（2026-11-28）：端点包络 + 逐列云底/云顶。与 `CloudProfile.BASE_TAPER` 等同值。
CD_BASE_TAPER = F32(0.06)
CD_TOP_TAPER = F32(0.20)
CD_BASE_WOBBLE_FRACTION = F32(0.08)
CD_TOP_WOBBLE_FRACTION = F32(0.25)
CD_DETAIL_CARVE = F32(0.50)
CD_SIGMA_PER_DENSITY = F32(0.08)
CD_EARLY_EXIT_TRANSMITTANCE = F32(0.02)
CD_MAX_DISTANCE_M = F32(200000.0)
CD_STEP_DISTRIBUTION = F32(1.6)
PLANET_RADIUS_M = 6.4e6


def fract(x):
    return x - np.floor(x)


def hash13(p: np.ndarray) -> np.ndarray:
    """`cdHash13`：Dave Hoskins 的整数混合写法（float32 逐位同序）。"""
    p = fract(p * F32(0.1031))
    p = p + np.sum(p * np.roll(p, -1, axis=-1) + F32(33.33), axis=-1, keepdims=True)
    return fract((p[..., 0] + p[..., 1]) * p[..., 2])


def value_noise(p: np.ndarray) -> np.ndarray:
    """`cdValueNoise`：格点哈希 + smoothstep 权重的三线性插值。"""
    i = np.floor(p)
    f = p - i
    u = f * f * (F32(3.0) - F32(2.0) * f)
    corners = {}
    for dx in (0, 1):
        for dy in (0, 1):
            for dz in (0, 1):
                corners[(dx, dy, dz)] = hash13(i + np.array([dx, dy, dz], dtype=F32))
    nx00 = corners[(0, 0, 0)] + (corners[(1, 0, 0)] - corners[(0, 0, 0)]) * u[..., 0]
    nx10 = corners[(0, 1, 0)] + (corners[(1, 1, 0)] - corners[(0, 1, 0)]) * u[..., 0]
    nx01 = corners[(0, 0, 1)] + (corners[(1, 0, 1)] - corners[(0, 0, 1)]) * u[..., 0]
    nx11 = corners[(0, 1, 1)] + (corners[(1, 1, 1)] - corners[(0, 1, 1)]) * u[..., 0]
    ny0 = nx00 + (nx10 - nx00) * u[..., 1]
    ny1 = nx01 + (nx11 - nx01) * u[..., 1]
    return ny0 + (ny1 - ny0) * u[..., 2]


def weather_noise(p: np.ndarray) -> np.ndarray:
    broad = value_noise(p)
    fine = value_noise(p * CD_WEATHER_FINE_SCALE + np.array([F32(11.3), F32(4.7), F32(7.1)], dtype=F32))
    micro = value_noise(p * CD_WEATHER_MICRO_SCALE + np.array([F32(-3.7), F32(19.1), F32(5.9)], dtype=F32))
    return broad * CD_WEATHER_BROAD_WEIGHT + fine * CD_WEATHER_FINE_WEIGHT + micro * CD_WEATHER_MICRO_WEIGHT


def noise_channels(body_pos: np.ndarray, time_sec: float, detailed: bool):
    """`cdNoiseChannels`：返回 (weather, shape, detail)。"""
    weather_pos = body_pos / CD_WEATHER_CELL_M + np.array(
        [F32(time_sec * 0.003), F32(0.0), F32(time_sec * 0.0011)], dtype=F32
    )
    raw = np.clip(weather_noise(weather_pos), F32(0.0), F32(1.0))
    expanded = np.clip((raw - F32(0.5)) * CD_WEATHER_CONTRAST + F32(0.5), F32(0.0), F32(1.0))
    weather = np.power(expanded, CD_WEATHER_GAMMA)

    shape_pos = body_pos / CD_SHAPE_CELL_M
    turbulence = (
        np.stack(
            [
                value_noise(shape_pos + np.array([F32(0.0), F32(0.0), F32(time_sec * 0.0026)], dtype=F32)),
                value_noise(shape_pos + np.array([F32(17.3), F32(5.1), F32(9.7)], dtype=F32)),
                value_noise(shape_pos - np.array([F32(7.7), F32(11.3), F32(3.1)], dtype=F32)),
            ],
            axis=-1,
        )
        - F32(0.5)
    ) * F32(2.0 * CD_TURBULENCE_M / CD_SHAPE_CELL_M)
    shape = np.power(np.clip(value_noise(shape_pos + turbulence), F32(0.0), F32(1.0)), CD_SHAPE_GAMMA)

    detail = (
        value_noise(body_pos / CD_DETAIL_CELL_M + turbulence * F32(5.0)) if detailed else np.zeros_like(weather)
    )
    return weather, shape, detail


def coverage_shape(height_fraction: np.ndarray) -> np.ndarray:
    h = np.clip(height_fraction, F32(0.0), F32(1.0))
    return CD_COVERAGE_SHAPE_BASE + CD_COVERAGE_SHAPE_TOP * h


def coverage_window(coverage):
    return np.power(np.clip(coverage, 0.0, 1.0), CD_COVERAGE_GAMMA)


def smoothstep(edge0, edge1, x):
    t = np.clip((x - edge0) / (edge1 - edge0), F32(0.0), F32(1.0))
    return t * t * (F32(3.0) - F32(2.0) * t)


def expanded_bottom(layer):
    """`cdExpandedBottom`：逐列云底可能低于名义云底的余量。"""
    return max(F32(layer["bottom"]) - F32(layer["thickness"]) * CD_BASE_WOBBLE_FRACTION, F32(0.0))


def expanded_thickness(layer):
    """`cdExpandedThickness`：名义厚度 + 上下起伏余量。"""
    return F32(layer["thickness"]) * (F32(1.0) + CD_BASE_WOBBLE_FRACTION + CD_TOP_WOBBLE_FRACTION)


def layer_density(altitude, layer, body_pos, coverage, time_sec, detailed=True):
    """`cdLayerDensity`：逐列云底/云顶 → 覆盖度 → 腐蚀 → 细节 → 门控 → 包络 → 剖面。"""
    bottom = F32(layer["bottom"])
    thickness = F32(layer["thickness"])
    top = bottom + thickness
    height_fraction = np.clip((altitude - bottom) / thickness, F32(0.0), F32(1.0))

    weather, shape, detail = noise_channels(body_pos, time_sec, detailed)

    # 逐列云底 / 云顶：天气值当对流强度（与着色器同式，均值 0.5 ⇒ wobble 均值 0）
    wobble = (weather - F32(0.5)) * F32(2.0)
    local_bottom = bottom + wobble * thickness * CD_BASE_WOBBLE_FRACTION
    local_top = top + wobble * thickness * CD_TOP_WOBBLE_FRACTION
    inside = (altitude >= local_bottom) & (altitude <= local_top)
    local_span = np.maximum(local_top - local_bottom, F32(1e-3))
    local_fraction = np.clip((altitude - local_bottom) / local_span, F32(0.0), F32(1.0))

    window = coverage_window(F32(coverage))
    factor = F32(1.0) - window * coverage_shape(height_fraction)
    # C-D（2026-11-28 晚）：绝对软宽 + 乘法腐蚀 + 乘法细节。
    # 旧写法 `(weather − factor) / (filter × headroom)` 在云底把分母压到 0.073，
    # 密度成 0/1 两值，腐蚀与细节全是空操作（云内一团团的东西不存在）。
    density = np.clip((weather - factor) / np.maximum(F32(layer["filter"]), F32(1e-4)), F32(0.0), F32(1.0))

    erosion = np.clip(F32(1.0) - shape, F32(0.0), F32(1.0)) * F32(layer["shape_amount"])
    density = np.clip(density * (F32(1.0) - erosion), F32(0.0), F32(1.0))

    if detailed and layer["detail_amount"] > 0:
        top_blend = np.clip((height_fraction - F32(0.2)) / F32(0.2), F32(0.0), F32(1.0))
        modifier = (
            (np.power(np.clip(detail, F32(0.0), F32(1.0)), F32(6.0)) * top_blend)
            + ((F32(1.0) - detail) * (F32(1.0) - top_blend))
        ) * F32(layer["detail_amount"])
        density = np.clip(density * (F32(1.0) - modifier * CD_DETAIL_CARVE), F32(0.0), F32(1.0))

    envelope = smoothstep(F32(0.0), CD_BASE_TAPER, local_fraction) * (
        F32(1.0) - smoothstep(F32(1.0) - CD_TOP_TAPER, F32(1.0), local_fraction)
    )
    profile = F32(0.75) * height_fraction + F32(0.25)
    # 2026-11-29：门控作用在**相对密度**（包络之后、剖面之前）上，与着色器 `cdLayerDensity` 同序。
    # 剖面**不进**相对密度：0.25–1.0 的剖面会把整层中部一起拖到门控线下。
    shaped = np.clip(density * envelope, F32(0.0), F32(1.0))
    shaped = shaped * smoothstep(CD_GAP_GATE_LOW, CD_GAP_GATE_HIGH, shaped)
    return np.where(
        inside,
        np.clip(shaped * profile * F32(layer["density"]), F32(0.0), F32(1.0)),
        F32(0.0),
    )


def altitude_crossings(target_alt, eye_alt, dy, a):
    """`cdAltitudeCrossings`：`eye + dy·s + a·s² = target` 的两个根。"""
    b = dy
    c = eye_alt - target_alt
    disc = b * b - F32(4.0) * a * c
    disc = np.maximum(disc, F32(0.0))
    sqrt_d = np.sqrt(disc)
    q = F32(-0.5) * (b + np.where(b >= 0, sqrt_d, -sqrt_d))
    with np.errstate(divide="ignore", invalid="ignore"):
        s1 = np.where(np.abs(q) > F32(1e-9), q / a, F32(0.0))
        s2 = np.where(np.abs(q) > F32(1e-9), c / q, F32(0.0))
    return np.minimum(s1, s2), np.maximum(s1, s2)


def layer_interval(layer, eye_alt, dy, a):
    """`cdLayerInterval`：视线穿过该层的 [enterS, exitS]；不穿过返回 None。"""
    bottom = F32(layer["bottom"])
    top = F32(layer["bottom"] + layer["thickness"])
    bottom_roots = altitude_crossings(bottom, eye_alt, dy, a)
    top_roots = altitude_crossings(top, eye_alt, dy, a)
    if bottom_roots is None or top_roots is None:
        return None
    candidates = []
    for near, far in (bottom_roots, top_roots):
        candidates.append(near)
        candidates.append(far)
    enter = np.zeros(np.broadcast(dy, a).shape, dtype=F32)
    exit_ = np.full(np.broadcast(dy, a).shape, F32(CD_MAX_DISTANCE_M), dtype=F32)
    # 与着色器同构：把 ≥0 的根排序后逐段取中点高度，落在层内的第一段即可见区间
    stacked = np.stack([np.broadcast_to(c, exit_.shape) for c in candidates], axis=0)
    stacked = np.where(stacked < 0, np.inf, stacked)
    stacked.sort(axis=0)
    found = np.zeros(exit_.shape, dtype=bool)
    for k in range(stacked.shape[0]):
        seg_start = stacked[k]
        seg_end = stacked[k + 1] if k + 1 < stacked.shape[0] else np.full(exit_.shape, F32(CD_MAX_DISTANCE_M))
        mid = F32(0.5) * (seg_start + seg_end)
        mid = np.where(np.isfinite(mid), mid, F32(0.0))
        alt_mid = eye_alt + dy * mid + a * mid * mid
        ok = (~found) & np.isfinite(seg_start) & (seg_end > seg_start + F32(1e-3)) & (alt_mid >= bottom) & (alt_mid <= top)
        enter = np.where(ok, seg_start, enter)
        exit_ = np.where(ok, seg_end, exit_)
        found = found | ok
    return enter, exit_, found


def march_layer(layer, eye_alt, dirs, noise_origin, coverage, time_sec, steps=4):
    """`cdMarchLayer` 的透射率部分（散射项与面积判据无关，这里略）。"""
    dy = dirs[..., 2]
    inv_two_a = F32(1.0 / (2.0 * PLANET_RADIUS_M))
    a = inv_two_a * np.maximum(F32(1.0) - dy * dy, F32(0.0))
    # 求交按展开后的区间（与着色器 `cdExpandedBottom/Thickness` 同义），
    # 否则逐列抬高的云顶那一截不会进入步进（画面上是"云顶被削平"）。
    expanded = dict(layer)
    expanded["bottom"] = float(expanded_bottom(layer))
    expanded["thickness"] = float(expanded_thickness(layer))
    interval = layer_interval(expanded, F32(eye_alt), dy, a)
    shape = dy.shape
    if interval is None:
        return np.ones(shape, dtype=F32)
    enter, exit_, found = interval
    transmittance = np.ones(shape, dtype=F32)
    for i in range(steps):
        f0 = F32(i) / F32(steps)
        f1 = F32(i + 1) / F32(steps)
        s0 = enter + (exit_ - enter) * np.power(f0, CD_STEP_DISTRIBUTION)
        s1 = enter + (exit_ - enter) * np.power(f1, CD_STEP_DISTRIBUTION)
        ds = s1 - s0
        sample_s = F32(0.5) * (s0 + s1)
        local = dirs * sample_s[..., None]
        altitude = F32(eye_alt) + local[..., 2] + sample_s * sample_s * a
        body_pos = noise_origin + local
        density = layer_density(altitude, layer, body_pos, coverage, time_sec) * found
        sigma = density * CD_SIGMA_PER_DENSITY
        transmittance = transmittance * np.exp(-sigma * ds)
    return transmittance


LOW = dict(name="低云", bottom=1500.0, thickness=900.0, density=0.2, shape_amount=1.0, detail_amount=1.0, filter=0.20, share=1.0)
MID = dict(name="中云", bottom=3200.0, thickness=1600.0, density=0.2, shape_amount=1.0, detail_amount=1.0, filter=0.20, share=0.70)
HIGH = dict(name="高云", bottom=7500.0, thickness=500.0, density=0.006, shape_amount=0.4, detail_amount=0.0, filter=0.30, share=0.90)


def sky_directions(azimuth_steps=72, elevation_steps=24, elevation_min_deg=2.0, elevation_max_deg=25.0):
    """固定方向网格。仰角按 `tan` 均匀取（贴近矩形视锥在天空里的立体角分布）。

    默认窗口 = 设计 §2.4.1 的**参考带**（贴地 0–25° 仰角）：截图只覆盖这一段，
    取到 60° 会把面积平均到"半边天"，与截图差 3.6 倍（2026-11-28 校准）。
    """
    azimuths = np.linspace(0.0, 2.0 * math.pi, azimuth_steps, endpoint=False)
    tan_min = math.tan(math.radians(elevation_min_deg))
    tan_max = math.tan(math.radians(elevation_max_deg))
    tans = np.linspace(tan_min, tan_max, elevation_steps)
    elevations = np.arctan(tans)
    az, el = np.meshgrid(azimuths, elevations, indexing="ij")
    dirs = np.stack([np.cos(el) * np.sin(az), np.cos(el) * np.cos(az), np.sin(el)], axis=-1).astype(F32)
    return dirs.reshape(-1, 3), az, el


def evaluate(coverage: float, shares=(1.0, 0.5, 0.25), eye_alt=1.65, time_sec=0.0, elevation_max_deg=25.0):
    """算三层各自与并集的不透明度。

    @param eye_alt 眼高（米）。默认 1.65 = 贴地取证机位；337 m 是旧的"飞行高度"默认值，
        会让斜径短一半、面积系统性偏小（2026-11-28 校准）。
    @param elevation_max_deg 采样仰角上限，默认 25°（参考带上沿）。
    @return (每层 alpha 数组, 并集 alpha 数组)，长度 = 方向网格数
    """
    dirs, _, _ = sky_directions(elevation_max_deg=elevation_max_deg)
    noise_origin = np.array([F32(1234567.0), F32(-987654.0), F32(337.0)], dtype=F32)
    layers = (LOW, MID, HIGH)
    alphas = []
    transmittance_all = np.ones(dirs.shape[0], dtype=F32)
    for layer, share in zip(layers, shares):
        specs = dict(layer)
        specs["share"] = share
        t = march_layer(specs, eye_alt, dirs, noise_origin, coverage * share, time_sec)
        alphas.append(1.0 - t)
        transmittance_all = transmittance_all * t
    union_alpha = 1.0 - transmittance_all
    return alphas, union_alpha


def report(coverage, shares):
    alphas, union_alpha = evaluate(coverage, shares)
    print(f"云量 c={coverage:.2f}  份额 low/mid/high = {shares[0]:.2f}/{shares[1]:.2f}/{shares[2]:.2f}  窗口=贴地 2–25°")
    for layer, alpha in zip((LOW, MID, HIGH), alphas):
        print(f"  {layer['name']}: 面积(>0.5)={np.mean(alpha > 0.5):.3f}  平均不透明度={alpha.mean():.3f}")
    print(f"  三层并集: 面积(>0.5)={np.mean(union_alpha > 0.5):.3f}  平均={union_alpha.mean():.3f}")
    print("  （口径见设计 §2.4.1：与截图实测差 ≤ 3.3 点；本文件结论仍属「未验证」）")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--tune", action="store_true", help="扫份额组合，找三层并集面积落在目标区间的一档")
    args = parser.parse_args()

    report(0.44, (1.0, 0.5, 0.80))

    if args.tune:
        print("\n目标：并集面积(>0.5)（参考带窗口）落在 0.40–0.50（蓝天为主、有洞的云被）")
        best = []
        for low_share in (1.0, 0.8, 0.6):
            for mid_share in (0.5, 0.35, 0.25, 0.15, 0.10):
                for high_share in (0.25, 0.15, 0.08, 0.05, 0.03):
                    alphas, union_alpha = evaluate(0.44, (low_share, mid_share, high_share))
                    area = float(np.mean(union_alpha > 0.5))
                    if 0.40 <= area <= 0.50:
                        best.append((abs(area - 0.45), area, low_share, mid_share, high_share, alphas))
        best.sort(key=lambda row: row[0])
        for _, area, low_share, mid_share, high_share, alphas in best[:8]:
            print(
                f"  low={low_share:.2f} mid={mid_share:.2f} high={high_share:.2f}"
                f" -> 并集 {area:.3f}  单层 {[round(float(np.mean(a > 0.5)), 3) for a in alphas]}"
            )


if __name__ == "__main__":
    main()

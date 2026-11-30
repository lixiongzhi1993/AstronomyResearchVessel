"""云面积离线探针（**已被 `cloud_march_probe.py` 取代，2026-11-28**）。

本脚本只统计"中点密度非零的云柱占比"，**低估云面积一个数量级**：它报窗口 0.663 →
27.7%，贴地实测是 100%（低仰角视线在层里走几十公里，沿途只要一列有云整条视线就不透）。
保留它只为记录当时的口径；**任何云面积标定都改用 `cloud_march_probe.py`**。

---

为什么需要
----------
`cloudDome.glsl` 的密度链是一条阈值链（`factor = 1 − 窗口·半圆剖面` →
`(天气 − factor) / 滤宽` → 腐蚀 → 空隙门控）。它对**噪声分布**极其敏感：
同样 `coverage = 0.44`，直接映射只让 4% 的天空成云，而 0.72 窗口能到 40%。
这类结论只能靠算 + 贴地实测，不能靠眼睛猜（截图里"云少"到底是参数错还是尺度错分不清）。

本脚本用 numpy 逐项复刻着色器的**低云层**密度链（4 步、透视步距），
在上半球上撒点，统计"光学厚度 > 0.15 的视线占比"。它是近似：
- 只算低云层（中云 / 高云另算会让面积再涨几个百分点）；
- 步数、相位、光照都略去（只关心"有没有云"）。

因此它给出的是**标定用的相对量**，不是画面验收数字；验收要贴地截图（见 `docs/handover/`）。

用法
----
    python tools/emulator/cloud_area_probe.py

输出当前常量下的云面积，以及窗口 / 形状幂次的扫描表 —— 改 `cloudDome.glsl` 的
`CD_*_GAMMA` 时应先把候选值填进下面的常量，看面积是否落在目标带内
（地球：`coverage = 0.44` 时低云约 37%，含中云接近 45%）。

算法全部自研（值噪声 + 盒式积分），无第三方来源，见 `algorithm-provenance.mdc` 档 0。
"""

import numpy as np

# 与 cloudDome.glsl 同步的常量（改那里必须改这里，否则探针结论会失真）。
HEIGHT_BIAS = 0.35          # CD_HEIGHT_BIAS
FILTER_WIDTH = 0.6          # CD_LOW_FILTER
SIGMA_PER_DENSITY = 0.08    # CD_SIGMA_PER_DENSITY
LOW_DENSITY = 0.2           # CD_LOW_DENSITY
LOW_SHAPE = 1.0             # CD_LOW_SHAPE（低云形状腐蚀振幅）
LOW_BOTTOM_M = 750.0        # CD_LOW_BOTTOM_M
LOW_THICKNESS_M = 650.0     # CD_LOW_THICKNESS_M
LOW_STEPS = 4               # CD_LOW_STEPS（探针只算低云）
STEP_DISTRIBUTION = 1.6     # CD_STEP_DISTRIBUTION
WEATHER_CELL_M = 6400.0     # CD_WEATHER_CELL_M
WEATHER_FINE_SCALE = 2.7    # CD_WEATHER_FINE_SCALE
WEATHER_FINE_WEIGHT = 0.35  # CD_WEATHER_FINE_WEIGHT
SHAPE_CELL_M = 3300.0       # CD_SHAPE_CELL_M
COVERAGE_GAMMA = 0.50       # CD_COVERAGE_GAMMA
WEATHER_GAMMA = 0.75        # CD_WEATHER_GAMMA
SHAPE_GAMMA = 0.40          # CD_SHAPE_GAMMA
GAP_GATE_LOW = 0.45         # CD_GAP_GATE_LOW
GAP_GATE_HIGH = 0.85        # CD_GAP_GATE_HIGH

# 贴地实测的眼高（m）：landing start 落在 337 m 的阶地上。
EYE_ALT_M = 337.0

# "这条视线算不算有云"的判据：τ > 0.15 时透过率 < 0.86，肉眼看得出偏白。
OPTICAL_DEPTH_VISIBLE = 0.15


def fract(value):
    """GLSL `fract` 的 numpy 版（对负数也取 [0,1)）。"""
    return value - np.floor(value)


def hash13(px, py, pz):
    """与 `cloudDome.glsl` 的 `cdHash13` 逐行等价的 3D 哈希。"""
    x = fract(px * 0.1031)
    y = fract(py * 0.1031)
    z = fract(pz * 0.1031)
    d = x * (y + 33.33) + y * (z + 33.33) + z * (x + 33.33)
    x, y, z = x + d, y + d, z + d
    return fract((x + y) * z)


def value_noise(px, py, pz):
    """三线性插值值噪声（与 `cdValueNoise` 一致；探针不叠加 FBM 的粗格）。"""
    ix, iy, iz = np.floor(px), np.floor(py), np.floor(pz)
    fx, fy, fz = px - ix, py - iy, pz - iz
    ux, uy, uz = fx * fx * (3 - 2 * fx), fy * fy * (3 - 2 * fy), fz * fz * (3 - 2 * fz)

    def corner(dx, dy, dz):
        return hash13(ix + dx, iy + dy, iz + dz)

    n000, n100 = corner(0, 0, 0), corner(1, 0, 0)
    n010, n110 = corner(0, 1, 0), corner(1, 1, 0)
    n001, n101 = corner(0, 0, 1), corner(1, 0, 1)
    n011, n111 = corner(0, 1, 1), corner(1, 1, 1)
    nx00 = n000 + (n100 - n000) * ux
    nx10 = n010 + (n110 - n010) * ux
    nx01 = n001 + (n101 - n001) * ux
    nx11 = n011 + (n111 - n011) * ux
    nxy0 = nx00 + (nx10 - nx00) * uy
    nxy1 = nx01 + (nx11 - nx01) * uy
    return nxy0 + (nxy1 - nxy0) * uz


def height_scale(height_fraction):
    """半圆剖面（`cdHeightScale`）：两端 0、中间 1，用来把覆盖度窗口往下推。"""
    h = np.clip(height_fraction, 0, 1)
    curve = 2 * np.power(h, HEIGHT_BIAS) - 1
    return np.clip(1 - curve * curve, 0, 1)


def low_layer_density(positions, coverage, shape_gamma, weather_gamma, gate):
    """低云层在某点的密度（`cdLayerDensity` 的单层简化版，含全部阈值与门控）。"""
    height_fraction = np.clip((positions[2] - LOW_BOTTOM_M) / LOW_THICKNESS_M, 0, 1)
    window = coverage ** COVERAGE_GAMMA

    weather_raw = (
        value_noise(
            positions[0] / WEATHER_CELL_M + 0.3,
            positions[1] / WEATHER_CELL_M,
            positions[2] / WEATHER_CELL_M + 0.11,
        ) * (1 - WEATHER_FINE_WEIGHT)
        + value_noise(
            positions[0] / WEATHER_CELL_M * WEATHER_FINE_SCALE + 0.3 * WEATHER_FINE_SCALE + 11.3,
            positions[1] / WEATHER_CELL_M * WEATHER_FINE_SCALE + 4.7,
            positions[2] / WEATHER_CELL_M * WEATHER_FINE_SCALE + 0.11 * WEATHER_FINE_SCALE + 7.1,
        ) * WEATHER_FINE_WEIGHT
    )
    weather = np.clip(weather_raw, 0, 1) ** weather_gamma
    shape = np.clip(value_noise(
        positions[0] / SHAPE_CELL_M,
        positions[1] / SHAPE_CELL_M,
        positions[2] / SHAPE_CELL_M,
    ), 0, 1) ** shape_gamma

    lower = 1 - window * height_scale(height_fraction)
    mixed = weather + (1 - weather) * FILTER_WIDTH
    density = np.clip((mixed - lower) / FILTER_WIDTH, 0, 1)

    erosion = (1 - shape) * LOW_SHAPE  # CD_LOW_SHAPE（低云形状振幅，2026-11-28 实测是 1.0）
    density = np.clip((density - erosion) / np.maximum(1 - erosion, 1e-4), 0, 1)

    t = np.clip((density - gate[0]) / max(gate[1] - gate[0], 1e-4), 0, 1)
    density = density * (t * t * (3 - 2 * t))
    return np.clip(density * (0.75 * height_fraction + 0.25) * LOW_DENSITY, 0, 1)


def cloud_sky_fraction(sample_count, coverage, shape_gamma, weather_gamma, gate):
    """在上半球均匀撒点，返回"低云层可见"的视线占比（%）。"""
    rng = np.random.default_rng(11)  # 固定种子：同参数必得同数字
    u = rng.uniform(0, 1, sample_count)
    elevation = np.arcsin(u)  # 球面均匀采样：仰角按 arcsin 分布
    azimuth = rng.uniform(0, 2 * np.pi, sample_count)
    dy = np.sin(elevation)
    horizontal = np.cos(elevation)
    dx = horizontal * np.cos(azimuth)
    dy_axis = horizontal * np.sin(azimuth)

    start = (LOW_BOTTOM_M - EYE_ALT_M) / np.maximum(dy, 1e-6)
    end = (LOW_BOTTOM_M + LOW_THICKNESS_M - EYE_ALT_M) / np.maximum(dy, 1e-6)

    optical_depth = np.zeros(sample_count)
    for index in range(LOW_STEPS):
        s0 = start + (end - start) * (index / LOW_STEPS) ** STEP_DISTRIBUTION
        s1 = start + (end - start) * ((index + 1) / LOW_STEPS) ** STEP_DISTRIBUTION
        s = 0.5 * (s0 + s1)
        positions = (dx * s, dy_axis * s, EYE_ALT_M + dy * s)
        density = low_layer_density(positions, coverage, shape_gamma, weather_gamma, gate)
        optical_depth += density * SIGMA_PER_DENSITY * (s1 - s0)

    return 100.0 * float(((1 - np.exp(-optical_depth)) > OPTICAL_DEPTH_VISIBLE).mean())


def main():
    print("当前常量：")
    for coverage in (0.30, 0.44, 0.60):
        window = coverage ** COVERAGE_GAMMA
        area = cloud_sky_fraction(
            5000, coverage, SHAPE_GAMMA, WEATHER_GAMMA, (GAP_GATE_LOW, GAP_GATE_HIGH)
        )
        print(f"  coverage={coverage:.2f} → 窗口 {window:.3f} → 低云占上半球 {area:5.1f}%")

    print("\n行星云量扫描（幂次与门控取当前值）：")
    for coverage in (0.20, 0.30, 0.44, 0.60, 0.80):
        area = cloud_sky_fraction(
            5000, coverage, SHAPE_GAMMA, WEATHER_GAMMA, (GAP_GATE_LOW, GAP_GATE_HIGH)
        )
        print(f"  coverage={coverage:.2f} → {area:5.1f}%")

    print("\n幂次扫描（coverage = 0.44，门控取当前值）：")
    for shape_gamma in (1.0, 0.6, 0.4, 0.25):
        row = []
        for weather_gamma in (1.0, 0.75):
            area = cloud_sky_fraction(
                5000, 0.44, shape_gamma, weather_gamma, (GAP_GATE_LOW, GAP_GATE_HIGH)
            )
            row.append(f"weather^{weather_gamma:.2f} → {area:4.1f}%")
        print(f"  shape^{shape_gamma:.2f}: " + "  ".join(row))


if __name__ == "__main__":
    main()

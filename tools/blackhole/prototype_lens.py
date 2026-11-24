"""史瓦西黑洞吸积盘的**离线光线追踪原型**（预研出图，不参与构建）。

用途：在没有把算法移植进 Kotlin 之前，先用 Python 把
「零测地线积分 + 吸积盘辐射 + 多普勒 + 引力红移 + 湍流纹理」跑出一张图，
判断观感是否值得移植；参数与将来 Kotlin 版**逐字对应**。

算法来源（公开教科书 / 文献做法，自研实现，无第三方代码移植）：
  - 史瓦西时空中的零测地线轨道方程  u'' + u = 3 M u²  （u = 1/r，G = c = 1）
    参考：Schutz《A First Course in General Relativity》第 11 章（光子轨道 / 偏折角）
  - 临界碰撞参数 b_crit = 3√3 M（阴影半径）
  - 薄盘温度剖面 T ∝ r^(-3/4) (1 - √(r_in/r))^(1/4)（Novikov–Thorne 的牛顿化近似）
  - 观测强度 I_obs = g⁴ I_emit，观测温度 T_obs = g T_emit（Liouville 定理）
  - 多普勒 + 引力红移 g = √(1 - R_s/r) / (γ (1 - β cosθ))
  - 黑体色：Wyman/Sloan/Shirley 2013 的 CIE 1931 拟合（与工程内 Blackbody.kt 同源）
  - 值噪声 / fBm：Perlin 1985 / Musgrave 公开做法（与工程内 SeededNoise.kt 同源）

单位：R_s = 1，因此 M = 0.5。
"""

import math
import os
import sys

import numpy as np
from PIL import Image

# ── 物理常数（几何单位 R_s = 1）─────────────────────────────────────────────
R_S = 1.0
M = 0.5
B_CRIT = 3.0 * math.sqrt(3.0) / 2.0  # 2.598076...

# ── 吸积盘 ─────────────────────────────────────────────────────────────────
DISK_INNER = 3.0    # ISCO = 3 R_s
DISK_OUTER = 8.5    # 外缘：再往外通量已降到峰值的 1/3 以下，且超出贴图板范围
T_PEAK_DISPLAY = 8000.0  # 画面温度峰值（K）：物理亮温 3e5 K 超出可见光色标定范围。
                         # 2026-11-25 从 24000 降到 8000：24000 时多普勒两侧都落在蓝色平台，
                         # 蓝移侧只更亮不更蓝（实测 blue_side_ratio≈1.00）；8000 时色相展布 +0.217。
DISPLAY_CHROMA = 1.8   # 盘面黑体色的色离度夸张（与 AccretionDiskLight.DISPLAY_CHROMA 同步）；
                       # 1.8 把左右两侧 B/R 差从 20% 提到 53%，2.6 时外侧发紫。
PATTERN_AMPLITUDE = 0.45  # 湍流对通量的调制幅度（±）
PATTERN_SHEAR_TIME = 55.0  # 差速转动的"曝光时间"（R_s/c）：把噪声剪成螺旋

# ── 成像 ───────────────────────────────────────────────────────────────────
SHADOW_RATIO = 0.28  # 阴影半径在贴图里的归一化半径（板半边长 = 1）
OBSERVER_RADIUS = 60.0
PHI_STEP = 0.02
PHI_MAX = 6.0 * math.pi
ESCAPE_RADIUS = 4000.0

# ── 黑体色（与 Blackbody.kt 同一套拟合）────────────────────────────────────
PLANCK = 6.62607015e-34
C_LIGHT = 2.99792458e8
BOLTZMANN = 1.380649e-23


def _planck_radiance(wavelength_m, kelvin):
    exponent = PLANCK * C_LIGHT / (wavelength_m * BOLTZMANN * kelvin)
    if exponent > 700.0:
        return 0.0
    numerator = 2.0 * PLANCK * C_LIGHT * C_LIGHT
    return (numerator / wavelength_m ** 5) / (math.exp(exponent) - 1.0)


def _gaussian(x, center, width):
    offset = (x - center) / width
    return math.exp(-0.5 * offset * offset)


def _log_gaussian(x, center, width):
    offset = (math.log(x) - math.log(center)) / width
    return math.exp(-0.5 * offset * offset)


def blackbody_linear(kelvin):
    """温度 → 线性 sRGB（最大通道归一化为 1）。"""
    kelvin = min(max(kelvin, 1500.0), 40000.0)
    x = y = z = 0.0
    wavelength = 380.0
    while wavelength <= 780.0:
        radiance = _planck_radiance(wavelength * 1e-9, kelvin)
        x_bar = 1.065 * _gaussian(wavelength, 595.8, 33.33) + 0.366 * _gaussian(wavelength, 446.8, 19.44)
        y_bar = 1.014 * _log_gaussian(wavelength, 556.3, 0.075)
        z_bar = 1.839 * _log_gaussian(wavelength, 449.8, 0.051)
        x += radiance * x_bar
        y += radiance * y_bar
        z += radiance * z_bar
        wavelength += 5.0
    red = max(3.2406 * x - 1.5372 * y - 0.4986 * z, 0.0)
    green = max(-0.9689 * x + 1.8758 * y + 0.0415 * z, 0.0)
    blue = max(0.0557 * x - 0.2040 * y + 1.0570 * z, 0.0)
    peak = max(red, green, blue)
    if peak <= 0.0:
        return (1.0, 1.0, 1.0)
    return (red / peak, green / peak, blue / peak)


_BLACKBODY_CACHE = {}


def blackbody(kelvin):
    key = int(min(max(kelvin, 1500.0), 40000.0))
    cached = _BLACKBODY_CACHE.get(key)
    if cached is None:
        cached = blackbody_linear(key)
        _BLACKBODY_CACHE[key] = cached
    return cached


def exaggerated_chroma(physical):
    """色离度按 DISPLAY_CHROMA 放大（保持色相角，最大通道归一化为 1）。与 Kotlin 版逐字对应。"""
    luma = 0.2126 * physical[0] + 0.7152 * physical[1] + 0.0722 * physical[2]
    channels = [max(0.0, luma + (c - luma) * DISPLAY_CHROMA) for c in physical]
    peak = max(channels)
    if peak <= 0.0:
        return physical
    return tuple(c / peak for c in channels)


# ── 值噪声（SeededNoise.kt 的逐位等价 Python 版）─────────────────────────────
MASK64 = (1 << 64) - 1
TWO53 = 1.0 / 9007199254740992.0
OCTAVE_SEED_STRIDE = 0x9E3779B9


def _to_signed(value):
    value &= MASK64
    return value - (1 << 64) if value >= (1 << 63) else value


def mix64(value):
    """splitmix64 的混淆函数。"""
    mixed = _to_signed(value)
    mixed = _to_signed((mixed ^ ((mixed & MASK64) >> 30)) * _to_signed(-0x40A7B892E31B1A47))
    mixed = _to_signed((mixed ^ ((mixed & MASK64) >> 27)) * _to_signed(-0x6B2FB644ECCEEE15))
    return _to_signed(mixed ^ ((mixed & MASK64) >> 31))


def hash_to_unit(seed, x, y, z):
    combined = (
        seed
        + x * 0x9E3779B97F4A7C15
        + y * 0xC2B2AE3D27D4EB4F
        + z * 0x165667B19E3779F9
    ) & MASK64
    bits = mix64(combined) & MASK64
    return ((bits >> 11) & MASK64) * TWO53


def lattice_value(seed, x, y, z):
    return hash_to_unit(seed, x, y, z) * 2.0 - 1.0


def _smoothstep(t):
    return t * t * (3.0 - 2.0 * t)


def _lerp(a, b, t):
    return a + (b - a) * t


def value3(seed, x, y, z):
    x0, y0, z0 = math.floor(x), math.floor(y), math.floor(z)
    fx, fy, fz = _smoothstep(x - x0), _smoothstep(y - y0), _smoothstep(z - z0)
    x0, y0, z0 = int(x0), int(y0), int(z0)
    c000 = lattice_value(seed, x0, y0, z0)
    c100 = lattice_value(seed, x0 + 1, y0, z0)
    c010 = lattice_value(seed, x0, y0 + 1, z0)
    c110 = lattice_value(seed, x0 + 1, y0 + 1, z0)
    c001 = lattice_value(seed, x0, y0, z0 + 1)
    c101 = lattice_value(seed, x0 + 1, y0, z0 + 1)
    c011 = lattice_value(seed, x0, y0 + 1, z0 + 1)
    c111 = lattice_value(seed, x0 + 1, y0 + 1, z0 + 1)
    bottom = _lerp(_lerp(c000, c100, fx), _lerp(c010, c110, fx), fy)
    top = _lerp(_lerp(c001, c101, fx), _lerp(c011, c111, fx), fy)
    return _lerp(bottom, top, fz)


def fbm(seed, x, y, z, frequency, octaves):
    total = 0.0
    weight_sum = 0.0
    current = frequency
    weight = 1.0
    for octave in range(octaves):
        total += value3(seed + octave * OCTAVE_SEED_STRIDE, x * current, y * current, z * current) * weight
        weight_sum += weight
        current *= 2.0
        weight *= 0.5
    return total / weight_sum


# ── 薄盘温度剖面 ────────────────────────────────────────────────────────────
def _profile(y):
    """T/T_peak 的形状，y = √(r_in/r)。峰值在 y = 6/7（r = 49/36 r_in）。"""
    return (y ** 1.5) * ((1.0 - y) ** 0.25) if 0.0 < y < 1.0 else 0.0


PROFILE_PEAK = _profile(6.0 / 7.0)


def disk_temperature(radius):
    if radius <= DISK_INNER or radius >= DISK_OUTER:
        return 0.0
    return T_PEAK_DISPLAY * _profile(math.sqrt(DISK_INNER / radius)) / PROFILE_PEAK


def disk_flux(radius):
    if radius <= DISK_INNER or radius >= DISK_OUTER:
        return 0.0
    ratio = _profile(math.sqrt(DISK_INNER / radius)) / PROFILE_PEAK
    return ratio ** 4


def disk_pattern(radius, azimuth, seed):
    """差速转动的湍流：把噪声在 (log r, φ + Ω(r)·T) 上采样。

    开普勒角速度 Ω = √(M/r³)。同一半径上整圈相位相同 ⇒ 图案是"被剪切的螺旋"，
    与真实盘里被差速转动拉长的等离子体条带同形。
    """
    omega = math.sqrt(M / (radius ** 3))
    sheared = azimuth + omega * PATTERN_SHEAR_TIME
    log_r = math.log(radius / DISK_INNER)
    return 1.0 + PATTERN_AMPLITUDE * fbm(
        seed,
        log_r * 4.5,
        math.cos(sheared) * 2.2,
        math.sin(sheared) * 2.2,
        frequency=3.4,
        octaves=5,
    )


# ── 向量小工具 ──────────────────────────────────────────────────────────────
def _normalize(v):
    length = math.sqrt(sum(c * c for c in v))
    if length <= 1e-12:
        return (0.0, 0.0, 0.0)
    return tuple(c / length for c in v)


def _cross(a, b):
    return (
        a[1] * b[2] - a[2] * b[1],
        a[2] * b[0] - a[0] * b[2],
        a[0] * b[1] - a[1] * b[0],
    )


def _dot(a, b):
    return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]


def _scale(a, s):
    return (a[0] * s, a[1] * s, a[2] * s)


def _add(a, b):
    return (a[0] + b[0], a[1] + b[1], a[2] + b[2])


# ── 单条光线 ────────────────────────────────────────────────────────────────
class LensResult:
    __slots__ = ("captured", "hit")

    def __init__(self, captured, hit=None):
        self.captured = captured
        self.hit = hit  # (phi, radius, u, du)


def trace_ray(radius_obs, e1, e2, normal, impact):
    """沿零测地线积分一条光线；返回首个有效盘面命中点（遮挡其余）。"""
    u = 1.0 / radius_obs
    radicand = 1.0 / (impact * impact) - u * u + u * u * u
    if radicand <= 0.0:
        return LensResult(True)
    du = math.sqrt(radicand)
    c1 = _dot(e1, normal)
    c2 = _dot(e2, normal)
    phi = 0.0
    s_prev = c1
    u_escape = 1.0 / ESCAPE_RADIUS

    def accel(uu):
        return -uu + 1.5 * uu * uu

    while phi < PHI_MAX:
        k1u, k1d = du, accel(u)
        k2u = du + 0.5 * PHI_STEP * k1d
        k2d = accel(u + 0.5 * PHI_STEP * k1u)
        k3u = du + 0.5 * PHI_STEP * k2d
        k3d = accel(u + 0.5 * PHI_STEP * k2u)
        k4u = du + PHI_STEP * k3d
        k4d = accel(u + PHI_STEP * k3u)
        u_next = u + PHI_STEP * (k1u + 2.0 * k2u + 2.0 * k3u + k4u) / 6.0
        du_next = du + PHI_STEP * (k1d + 2.0 * k2d + 2.0 * k3d + k4d) / 6.0
        phi_next = phi + PHI_STEP

        s_next = c1 * math.cos(phi_next) + c2 * math.sin(phi_next)
        if s_prev * s_next < 0.0:
            t = s_prev / (s_prev - s_next)
            u_cross = u + t * (u_next - u)
            if u_cross > 1e-9:
                radius = 1.0 / u_cross
                if DISK_INNER <= radius <= DISK_OUTER:
                    return LensResult(
                        False,
                        (phi + t * PHI_STEP, radius, u_cross, du + t * (du_next - du)),
                    )

        phi, u, du = phi_next, u_next, du_next
        s_prev = s_next
        if u >= 1.0:
            return LensResult(True)
        if u <= u_escape and du < 0.0:
            return LensResult(False)
    return LensResult(True)


def shade_hit(phi, radius, u, du, e1, e2, normal, seed):
    """命中点颜色：温度剖面 × 湍流 × 多普勒/引力红移 × 黑体色。"""
    cos_phi, sin_phi = math.cos(phi), math.sin(phi)
    e_dir = _add(_scale(e1, cos_phi), _scale(e2, sin_phi))
    e_perp = _add(_scale(e1, -sin_phi), _scale(e2, cos_phi))

    # 光子传播方向（坐标基），径向分量按局部静态观测者缩放
    radial = -du / (u * u)
    tangential = 1.0 / u
    lapse = math.sqrt(max(1.0 - R_S / radius, 1e-6))
    photon = _normalize(_add(_scale(e_dir, radial / lapse), _scale(e_perp, tangential)))

    # 开普勒速度方向（顺行）：n × r̂
    orbit = _normalize(_cross(normal, e_dir))
    beta = min(math.sqrt(M / max(radius - R_S, 1e-6)), 0.95)
    gamma = 1.0 / math.sqrt(1.0 - beta * beta)
    cos_theta = _dot(orbit, photon)

    doppler = 1.0 / (gamma * (1.0 - beta * cos_theta))
    gravity = math.sqrt(max(1.0 - R_S / radius, 1e-6))
    shift = doppler * gravity

    azimuth = math.atan2(e_dir[1], e_dir[0])
    pattern = max(disk_pattern(radius, azimuth, seed), 0.0)
    temperature = disk_temperature(radius) * shift
    flux = disk_flux(radius) * pattern * (shift ** 4)
    colour = exaggerated_chroma(blackbody(temperature))
    return (colour[0] * flux, colour[1] * flux, colour[2] * flux)


# ── 整幅图 ──────────────────────────────────────────────────────────────────
def render(inclination_deg, size=320, exposure=1.0, seed=0x5EA7):
    normal = (0.0, 0.0, 1.0)
    inc = math.radians(inclination_deg)
    p0 = _scale((math.sin(inc), 0.0, math.cos(inc)), OBSERVER_RADIUS)
    view = _normalize(_scale(p0, -1.0))
    right = _normalize(_cross(normal, view))
    if _dot(right, right) < 1e-12:
        right = (1.0, 0.0, 0.0)
    up = _normalize(_cross(view, right))
    if _dot(up, normal) < 0.0:
        up = _scale(up, -1.0)

    image = np.zeros((size, size, 3), dtype=np.float64)
    half = (size - 1) / 2.0
    scale = B_CRIT / SHADOW_RATIO
    hits_total = 0
    for py in range(size):
        dy = (py - half) / half
        for px in range(size):
            dx = (px - half) / half
            offset = _add(_scale(right, dx * scale), _scale(up, -dy * scale))
            b = math.sqrt(_dot(offset, offset))
            if b < 1e-6:
                continue
            sin_alpha = min(b / OBSERVER_RADIUS, 1.0)
            cos_alpha = math.sqrt(max(1.0 - sin_alpha * sin_alpha, 0.0))
            b_hat = _normalize(offset)
            direction = _add(_scale(view, cos_alpha), _scale(b_hat, sin_alpha))
            e1 = _normalize(p0)
            e2 = _normalize(_add(direction, _scale(e1, -_dot(direction, e1))))
            impact = math.sqrt(_dot(_cross(p0, direction), _cross(p0, direction)))
            if impact < 1e-6:
                continue
            result = trace_ray(OBSERVER_RADIUS, e1, e2, normal, impact)
            if result.captured or result.hit is None:
                continue
            hit = result.hit
            image[py, px] = shade_hit(hit[0], hit[1], hit[2], hit[3], e1, e2, normal, seed)
            hits_total += 1

    toned = image * exposure
    toned = toned / (1.0 + toned)
    toned = np.clip(toned, 0.0, 1.0) ** (1.0 / 2.2)
    return toned, hits_total


def main():
    out_dir = sys.argv[1] if len(sys.argv) > 1 else "out"
    os.makedirs(out_dir, exist_ok=True)
    size = int(os.environ.get("BH_SIZE", "320"))
    exposure = float(os.environ.get("BH_EXPOSURE", "1.10"))  # 与 BlackHoleImage.DEFAULT_EXPOSURE 同步
    inclinations = [float(v) for v in os.environ.get("BH_INC", "5,40,75,88").split(",")]
    for inc in inclinations:
        image, hits = render(inc, size=size, exposure=exposure)
        canvas = Image.fromarray((image * 255.0).astype(np.uint8))
        path = os.path.join(out_dir, f"blackhole-i{int(round(inc)):02d}.png")
        canvas.save(path)
        print(f"{path}  inclination={inc:5.1f}°  disc hits={hits}  "
              f"mean={image.mean():.4f} p99={np.percentile(image, 99):.4f}", flush=True)


if __name__ == "__main__":
    main()

"""粗算星云发射线谱 → sRGB，用来在写 Kotlin 前确认颜色是否可读（一次性草稿）。"""

import math

SECOND_RADIATION_CONSTANT_NM_K = 1.4388e7


def gaussian_lobe(wavelength, center, sigma_low, sigma_high):
    sigma = sigma_low if wavelength < center else sigma_high
    offset = (wavelength - center) / sigma
    return math.exp(-0.5 * offset * offset)


def cie_x(w):
    return (1.056 * gaussian_lobe(w, 599.8, 37.9, 31.0)
            + 0.362 * gaussian_lobe(w, 442.0, 16.0, 26.7)
            - 0.065 * gaussian_lobe(w, 501.1, 20.4, 26.2))


def cie_y(w):
    return (0.821 * gaussian_lobe(w, 568.8, 46.9, 40.5)
            + 0.286 * gaussian_lobe(w, 530.9, 16.3, 31.1))


def cie_z(w):
    return (1.217 * gaussian_lobe(w, 437.0, 11.8, 36.0)
            + 0.681 * gaussian_lobe(w, 459.0, 26.0, 13.8))


def srgb_encode(value):
    value = min(1.0, max(0.0, value))
    if value <= 0.0031308:
        return value * 12.92
    return 1.055 * value ** (1 / 2.4) - 0.055


def xyz_to_srgb(x, y, z):
    red = 3.2406 * x - 1.5372 * y - 0.4986 * z
    green = -0.9689 * x + 1.8758 * y + 0.0415 * z
    blue = 0.0557 * x - 0.2040 * y + 1.0570 * z
    red, green, blue = max(red, 0.0), max(green, 0.0), max(blue, 0.0)
    peak = max(red, green, blue)
    if peak <= 0:
        return (1.0, 1.0, 1.0)
    return tuple(srgb_encode(channel / peak) for channel in (red, green, blue))


def spectrum_srgb(lines, continuum_share=0.0, sigma_nm=1.2, step_nm=1.0):
    line_integral = sigma_nm * math.sqrt(2 * math.pi)
    strongest = max(intensity for _, intensity in lines)
    continuum = continuum_share * strongest * line_integral / (780 - 380)
    x = y = z = 0.0
    steps = int((780 - 380) / step_nm) + 1
    for index in range(steps):
        wavelength = 380 + index * step_nm
        radiance = continuum
        for center, intensity in lines:
            offset = (wavelength - center) / sigma_nm
            if abs(offset) < 6:
                radiance += intensity * math.exp(-0.5 * offset * offset)
        x += radiance * cie_x(wavelength)
        y += radiance * cie_y(wavelength)
        z += radiance * cie_z(wavelength)
    return xyz_to_srgb(x, y, z)


HII = [
    (656.28, 1.00), (658.34, 0.30), (671.64, 0.10), (673.08, 0.08),
    (486.13, 0.35), (500.68, 0.15), (495.89, 0.05), (434.05, 0.16),
]
PLANETARY = [
    (500.68, 1.00), (495.89, 0.34), (486.13, 0.25), (656.28, 0.30),
    (658.34, 0.20), (468.57, 0.08), (386.94, 0.15), (671.64, 0.05),
]
SNR = [
    (656.28, 0.60), (658.34, 0.30), (671.64, 0.30), (673.08, 0.25),
    (500.68, 0.45), (495.89, 0.15), (486.13, 0.20), (630.03, 0.12),
]
HII_ONLY = [(656.28, 1.00)]

for name, lines in [("HII", HII), ("PN", PLANETARY), ("SNR", SNR), ("Halpha only", HII_ONLY)]:
    for share in (0.0, 0.05, 0.10, 0.20):
        rgb = spectrum_srgb(lines, continuum_share=share)
        print(f"{name:12s} continuum={share:4.2f} -> "
              f"({rgb[0]:.3f}, {rgb[1]:.3f}, {rgb[2]:.3f})")

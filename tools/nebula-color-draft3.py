"""SNR / 反射星云候选配色试算（草稿，一次性）。"""

source = open("tools/nebula-color-draft.py", encoding="utf-8").read()
prefix = source.split("HII = [")[0]
namespace = {}
exec(prefix, namespace)
spectrum_srgb = namespace["spectrum_srgb"]
xyz_to_srgb = namespace["xyz_to_srgb"]
cie_x = namespace["cie_x"]
cie_y = namespace["cie_y"]
cie_z = namespace["cie_z"]

HII = [(656.28, 1.00), (658.34, 0.30), (671.64, 0.10), (673.08, 0.08),
       (486.13, 0.35), (500.68, 0.15), (495.89, 0.05), (434.05, 0.08)]
SNR_C = [(656.28, 1.00), (658.34, 0.35), (671.64, 0.45), (673.08, 0.35),
         (500.68, 0.18), (495.89, 0.06), (486.13, 0.22), (630.03, 0.12)]

for name, lines in [("HII-Hg008", HII), ("SNR-C", SNR_C)]:
    for share in (0.0, 0.10, 0.20):
        rgb = spectrum_srgb(lines, continuum_share=share)
        print(f"{name:10s} c={share:4.2f} -> ({rgb[0]:.3f}, {rgb[1]:.3f}, {rgb[2]:.3f})")


def blackbody_xyz(kelvin):
    x = y = z = 0.0
    for index in range(81):
        wavelength = 380 + index * 5.0
        exponent = 1.4388e7 / (wavelength * kelvin)
        radiance = 0.0 if exponent > 80 else 1.0 / (wavelength ** 5 * (math.exp(exponent) - 1))
        x += radiance * cie_x(wavelength)
        y += radiance * cie_y(wavelength)
        z += radiance * cie_z(wavelength)
    return x, y, z


import math

for kelvin in (9000, 12000, 15000, 20000):
    print(f"reflection {kelvin} K ->", tuple(round(v, 3) for v in xyz_to_srgb(*blackbody_xyz(kelvin))))

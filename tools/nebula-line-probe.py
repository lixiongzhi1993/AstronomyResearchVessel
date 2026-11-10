"""逐条谱线的 CIE 色度与 sRGB（草稿，一次性）。"""

source = open("tools/nebula-color-draft.py", encoding="utf-8").read().split("HII = [")[0]
namespace = {}
exec(source, namespace)
cie_x = namespace["cie_x"]
cie_y = namespace["cie_y"]
cie_z = namespace["cie_z"]
xyz_to_srgb = namespace["xyz_to_srgb"]

for wavelength in (656.28, 658.34, 671.64, 486.13, 500.68, 495.89, 434.05, 630.03, 386.94):
    x, y, z = cie_x(wavelength), cie_y(wavelength), cie_z(wavelength)
    red, green, blue = xyz_to_srgb(x, y, z)
    print(f"{wavelength:7.2f} XYZ=({x:.3f},{y:.3f},{z:.3f}) rgb=({red:.3f},{green:.3f},{blue:.3f})")

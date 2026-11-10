"""星云配色候选表试算（草稿，一次性）。"""

source = open("tools/nebula-color-draft.py", encoding="utf-8").read()
prefix = source.split("HII = [")[0]
namespace = {}
exec(prefix, namespace)
spectrum_srgb = namespace["spectrum_srgb"]

HII_A = [(656.28, 1.00), (658.34, 0.30), (671.64, 0.10), (673.08, 0.08),
         (486.13, 0.35), (500.68, 0.15), (495.89, 0.05)]
HII_B = HII_A + [(434.05, 0.16)]
PN = [(500.68, 1.00), (495.89, 0.34), (486.13, 0.25), (656.28, 0.30),
      (658.34, 0.20), (468.57, 0.08), (386.94, 0.15), (671.64, 0.05)]
SNR_A = [(656.28, 0.60), (658.34, 0.30), (671.64, 0.30), (673.08, 0.25),
         (500.68, 0.45), (495.89, 0.15), (486.13, 0.20), (630.03, 0.12)]
SNR_B = [(656.28, 1.00), (658.34, 0.35), (671.64, 0.40), (673.08, 0.30),
         (500.68, 0.25), (495.89, 0.08), (486.13, 0.25), (630.03, 0.15)]

for name, lines in [("HII-noHg", HII_A), ("HII-withHg", HII_B), ("PN", PN), ("SNR-A", SNR_A), ("SNR-B", SNR_B)]:
    for share in (0.0, 0.10):
        rgb = spectrum_srgb(lines, continuum_share=share)
        print(f"{name:11s} c={share:4.2f} -> ({rgb[0]:.3f}, {rgb[1]:.3f}, {rgb[2]:.3f})")

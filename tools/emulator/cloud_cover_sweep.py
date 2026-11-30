"""贴地云量标定：在**同一次安装、同一个机位**下扫 `cloud coverage`，量云面积与云像素亮度。

用法（需要已经在贴地机位，且 `cloud gpu` 为 on）：
    python tools/emulator/cloud_cover_sweep.py 0.44 0.50 0.55 0.60

每一步做两件事：开云截一张、`surface world cloud off` 再截一张，逐像素求差得到
"这条视线有没有云"的掩膜（判据与 `docs/bugs/` 里云的记录同一口径：差 > 8 DN）。

输出四列：
* 面积 = 天空带里差分 > 8 的像素占比（云 + 半透明）
* 白云 = 云像素里 `max−min < 14 且 亮度 > 195` 的占比（"真的是白云"而不是蓝雾）
* 云均值 / 云 p95 = 云像素的 RGB 均值与 95 分位（判据：核 225–245，不许顶到 250+）
* 蓝天 = 天空带里 `B−R > 18` 的占比（晴天参照）
"""

from __future__ import annotations

import atexit
import subprocess
import sys
from pathlib import Path

import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
SEND = ROOT / "tools" / "debug" / "send-command.ps1"
RESTORE = ROOT / "tools" / "debug" / "cloud-restore.ps1"
SHOT = ROOT / "tools" / "emulator" / "shot.py"
TMP = ROOT / ".tmp-shots"


def send(command: str) -> str:
    result = subprocess.run(
        ["powershell", "-ExecutionPolicy", "Bypass", "-File", str(SEND), command],
        capture_output=True,
        text=True,
        cwd=ROOT,
    )
    return (result.stdout or result.stderr).strip().replace("\n", " ")


def restore_cloud_state() -> None:
    """把图层可见性 / 云量覆盖 / 演化冻结一起收回产品值（与 PowerShell 侧同一入口）。"""
    subprocess.run(
        ["powershell", "-ExecutionPolicy", "Bypass", "-File", str(RESTORE)],
        capture_output=True,
        text=True,
        cwd=ROOT,
    )


def shoot(name: str) -> np.ndarray:
    subprocess.run(
        [sys.executable, str(SHOT), str(TMP / name), "--hide-panels"],
        capture_output=True,
        text=True,
        cwd=ROOT,
    )
    return np.asarray(Image.open(TMP / name).convert("RGB")).astype(np.float32)


def main() -> None:
    coverages = [float(v) for v in sys.argv[1:]] or [0.44, 0.50, 0.55, 0.60]
    # 收尾必须把云状态收回产品值：`surface world cloud off` 不会被 `cloud coverage off`
    # 恢复，脚本中途抛异常时更是直接留在"关云"状态 —— 现场就是"云层全部消失"（BUG-0226）。
    # 用 atexit 而不是 try/finally：任何退出路径（含 KeyboardInterrupt / 异常）都会执行。
    atexit.register(restore_cloud_state)
    print("云量   面积   白云   云均值          p95            蓝天")
    for coverage in coverages:
        print(send("cloud coverage %.2f" % coverage))
        with_cloud = shoot("sweep-%03d-cloud.png" % round(coverage * 100))
        print(send("surface world cloud off"))
        without = shoot("sweep-%03d-clear.png" % round(coverage * 100))
        print(send("surface world cloud on"))

        diff = np.abs(with_cloud - without).max(axis=2)
        # 天空带：优先用无云图里"蓝"的像素（B−R>18）占多数的行区间。
        #
        # 兜底：贴地机位的地平线被雾压得很白时，整行蓝度可能到不了 0.35，
        # 于是找不到天空带、每次都白扫（2026-11-28 实测）。这时改用「差分本身」
        # 圈出天空带：差值 > 8 的行占多数的连续区间就是云所在的那片天。
        blue_rows = (without[:, :, 2] - without[:, :, 0] > 18).mean(axis=1)
        sky_rows = np.where(blue_rows > 0.35)[0]
        if sky_rows.size < 50:
            diff_rows = (diff > 8).mean(axis=1)
            sky_rows = np.where(diff_rows > 0.15)[0]
            if sky_rows.size >= 50:
                print("  （蓝度不够，改用差分行 {0}–{1}）".format(
                    int(sky_rows.min()), int(sky_rows.max())))
                # 去掉地面带：差分最大的一片地面也会被云影 / 光照变化拉出差值
                sky_rows = sky_rows[(sky_rows >= 120) & (sky_rows <= 1450)]
        if sky_rows.size < 50:
            print("  （找不到天空带：blue_rows 峰值 %.2f）" % blue_rows.max())
            continue
        top, bottom = int(sky_rows.min()), int(sky_rows.max())
        a = with_cloud[top:bottom]
        d = diff[top:bottom]
        mask = d > 8
        area = 100.0 * mask.mean()
        blue = 100.0 * ((a[:, :, 2] - a[:, :, 0]) > 18).mean()
        if mask.any():
            pixels = a[mask]
            spread = pixels.max(axis=1) - pixels.min(axis=1)
            bright = pixels.mean(axis=1)
            white = 100.0 * ((spread < 14) & (bright > 195)).mean()
            print(
                "  %4.2f  %5.1f%%  %5.1f%%  %s  %s  %5.1f%%  （天空带 %d–%d）"
                % (
                    coverage,
                    area,
                    white,
                    pixels.mean(axis=0).round(0),
                    np.percentile(pixels, 95, axis=0).round(0),
                    blue,
                    top,
                    bottom,
                )
            )
        else:
            print("  %4.2f  %5.1f%%   ——   （没有云像素）                 %5.1f%%" % (coverage, area, blue))


if __name__ == "__main__":
    main()

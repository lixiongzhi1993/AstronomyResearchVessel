# 在"窗外区域"里数星点：用两帧差分定位窗内（天空会变），再在窗内找孤立亮点。
#
# 判据形态：
#   1. 差分掩膜 = |A-B| > 阈值 且 区域够大的像素 → 窗外区域（天空/星系带所在）。
#   2. 窗内亮点 = 亮度 > 窗内中位数 + 增量 的像素，按 4 邻域连通成块。
#   3. 报每块的像素数分布：几何星点层应当是 1–20 px 的小块（1–3 屏幕像素直径）；
#      贴图纹素被放大时会出现 30–80 px 的软方块。
#
# 用法：
#   python tools/emulator/star_blob_stats.py a.png b.png [--region x,y,w,h]
import argparse

import numpy as np
from PIL import Image
from scipy import ndimage


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("with_sky")
    parser.add_argument("without_sky")
    parser.add_argument("--region", default="", help="x,y,w,h；缺省用整图")
    parser.add_argument("--diff", type=int, default=12, help="两帧差分的通道阈值")
    parser.add_argument("--lift", type=int, default=45, help="高于窗内中位数多少算亮点")
    args = parser.parse_args()

    first = np.asarray(Image.open(args.with_sky).convert("RGB")).astype(np.int32)
    second = np.asarray(Image.open(args.without_sky).convert("RGB")).astype(np.int32)
    if args.region:
        x, y, w, h = (int(value) for value in args.region.split(","))
        first = first[y : y + h, x : x + w]
        second = second[y : y + h, x : x + w]

    luma = first.mean(axis=2)
    difference = np.abs(first - second).max(axis=2)
    sky = difference > args.diff
    if sky.sum() < 1000:
        print("窗外区域太小（%d px）：两帧差分没抓到天空，区域参数可能不对" % sky.sum())
        return 1

    # 只保留足够大的连通区域（丢掉抗锯齿边缘的碎点）
    labelled, count = ndimage.label(sky)
    sizes = ndimage.sum(sky, labelled, range(1, count + 1))
    keep = {index + 1 for index, size in enumerate(sizes) if size >= 400}
    sky = np.isin(labelled, list(keep))
    print("窗外掩膜 %d px（占区域 %.1f%%）" % (sky.sum(), sky.sum() * 100.0 / sky.size))

    values = luma[sky]
    median = float(np.median(values))
    print("窗内亮度 中位=%.1f 均值=%.1f 峰值=%.0f" % (median, values.mean(), values.max()))

    bright = sky & (luma > median + args.lift)
    blocks, block_count = ndimage.label(bright)
    block_sizes = ndimage.sum(bright, blocks, range(1, block_count + 1))
    if block_count == 0:
        print("窗内没有亮点（星点层没画出来，或这一片天空确实没有亮星）")
        return 0

    peaks = ndimage.maximum(luma, blocks, range(1, block_count + 1))
    order = np.argsort(block_sizes)[::-1]
    top = [(int(block_sizes[i]), int(peaks[i])) for i in order[:12]]
    print("亮点块 %d 个；最大 12 个（像素数, 峰值）：%s" % (block_count, top))
    print(
        "像素数中位=%d 90 分位=%d 最大=%d"
        % (
            int(np.median(block_sizes)),
            int(np.percentile(block_sizes, 90)),
            int(block_sizes.max()),
        )
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

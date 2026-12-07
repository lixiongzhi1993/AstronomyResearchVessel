"""天图星点分布取证：按行统计星点（亮度峰值）与弥散光，判"带"是否成形。"""
import sys

from PIL import Image


def load_stars(path: str):
    image = Image.open(path).convert("RGB")
    width, height = image.size
    pixels = image.load()
    stars = []
    for y in range(height):
        for x in range(width):
            r, g, b = pixels[x, y]
            # 星点：任一分量明显高于背景（背景最大约 60），且是尖峰
            if max(r, g, b) >= 150:
                stars.append((x, y, max(r, g, b)))
    return width, height, pixels, stars


def main() -> None:
    path = sys.argv[1]
    width, height, pixels, stars = load_stars(path)
    print(f"尺寸={width}x{height} 星点={len(stars)}")
    buckets = [0] * 16
    for _, y, _ in stars:
        buckets[min(15, y * 16 // height)] += 1
    print("银纬分桶（0=北极 15=南极）：")
    for index, count in enumerate(buckets):
        v = (index + 0.5) / 16
        latitude = 90 - v * 180
        print(f"  行桶{index:2d} b={latitude:+6.1f}° 星={count:5d} {'#' * (count // 20)}")
    band = sum(1 for _, y, _ in stars if abs(90 - (y + 0.5) / height * 180) <= 10)
    polar = sum(1 for _, y, _ in stars if abs(90 - (y + 0.5) / height * 180) >= 60)
    print(f"带内(|b|<=10°，天空 17.4%)={band} ({band / len(stars) * 100:.1f}%)")
    print(f"极区(|b|>=60°，天空 13.4%)={polar} ({polar / len(stars) * 100:.1f}%)")
    # 弥散光行剖面
    print("弥散光行均值：")
    for index in range(0, 16):
        y0 = index * height // 16
        y1 = (index + 1) * height // 16
        total = 0
        count = 0
        for y in range(y0, y1):
            for x in range(0, width, 7):
                total += sum(pixels[x, y][:3])
                count += 3
        print(f"  行桶{index:2d} 均值={total / max(1, count):6.2f}")


if __name__ == "__main__":
    main()

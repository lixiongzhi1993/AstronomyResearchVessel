"""截图取证：按颜色掩膜统计「画面里有没有某种颜色」，不依赖人眼看图。

为什么需要：空间层截图命中率低（KB C20），而且判断"准星画没画出来"只能靠颜色。
本脚本把一张图压到 1/4 分辨率后按阈值分类，输出各类像素数与包围盒，
可以直接做 A/B 对比（`nav portal on` vs `off`）。

用法：
    python tools/shot-colors.py shot.png
    python tools/shot-colors.py a.png b.png      # 两张对比，打印差值
"""

import sys

from PIL import Image

# 各类掩膜的判据（sRGB 0..255）。都取"颜色很纯"的区间，宁可漏也不要误报：
# 黄色准星是 (1.0, 0.86, 0.24) 加法混合，黑底上约 (255, 219, 61)。
MASKS = {
    "yellow": lambda r, g, b: r > 170 and g > 140 and b < 130 and (r - b) > 90,
    "dark": lambda r, g, b: r < 26 and g < 26 and b < 34,
    "gray": lambda r, g, b: 40 < r < 170 and abs(r - g) < 22 and abs(g - b) < 30,
    "white": lambda r, g, b: r > 200 and g > 200 and b > 200,
}


def load(path: str) -> Image.Image:
    image = Image.open(path).convert("RGB")
    # 1/4 降采样：2064x2208 → 516x552，够定位、快
    return image.resize((image.width // 4, image.height // 4), Image.NEAREST)


def analyze(image: Image.Image) -> dict:
    width, height = image.size
    pixels = image.load()
    stats = {name: {"count": 0, "min_x": width, "min_y": height, "max_x": -1, "max_y": -1}
             for name in MASKS}
    for y in range(height):
        for x in range(width):
            r, g, b = pixels[x, y]
            for name, test in MASKS.items():
                if test(r, g, b):
                    entry = stats[name]
                    entry["count"] += 1
                    if x < entry["min_x"]:
                        entry["min_x"] = x
                    if y < entry["min_y"]:
                        entry["min_y"] = y
                    if x > entry["max_x"]:
                        entry["max_x"] = x
                    if y > entry["max_y"]:
                        entry["max_y"] = y
    return {"size": (width, height), "stats": stats}


def report(path: str, result: dict) -> None:
    width, height = result["size"]
    total = width * height
    print(f"{path}  {width}x{height}（1/4 采样）")
    for name, entry in result["stats"].items():
        count = entry["count"]
        share = count * 100.0 / total
        box = "—"
        if count:
            box = (f"x {entry['min_x']}-{entry['max_x']} y {entry['min_y']}-{entry['max_y']}"
                   f"（{entry['max_x'] - entry['min_x'] + 1}x{entry['max_y'] - entry['min_y'] + 1}）")
        print(f"  {name:6s} {count:7d} 点 {share:6.2f}%  包围盒 {box}")


def main() -> int:
    paths = sys.argv[1:]
    if not paths:
        print(__doc__)
        return 2
    results = [(path, analyze(load(path))) for path in paths]
    for path, result in results:
        report(path, result)
    if len(results) == 2:
        left, right = results[0][1]["stats"], results[1][1]["stats"]
        print("差值（右 − 左）：")
        for name in MASKS:
            delta = right[name]["count"] - left[name]["count"]
            print(f"  {name:6s} {delta:+d}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

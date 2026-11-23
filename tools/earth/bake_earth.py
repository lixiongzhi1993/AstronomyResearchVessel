#!/usr/bin/env python3
"""把**公有领域**的真实地球数据烘成运行时贴图（等距圆柱 / equirectangular）。

## 为什么需要这个脚本，而不是让 CPU 每次开局算

皮肤的定义是 `skin(dir, footprint)`（见 `docs/architecture/ADR-0023-planet-skin-single-source.md`）。
真实数据只能**离线**烘一次：外星面 21600×10800（1/600 度）的原始图有 700 MB，
GeoTIFF 更是 466 MB，两者都不能进 APK，也不能在开机时解密。

## 数据来源与许可（只用公有领域）

| 层 | 源 | 许可 | 为什么是这个 |
| --- | --- | --- | --- |
| 反照率 | Natural Earth I 10m land cover（`NE1_HR_LC`） | **公有领域**（Natural Earth 声明） | NASA Blue Marble 的 `eoimages.gsfc.nasa.gov` 在本机不可达；NE1 是同一类全球自然色图，天然覆盖陆地 / 海洋 / 冰盖 |
| 高程 | AWS Open Data「Terrain Tiles」（Mapzen/joerd）**仅 z ≤ 4** | 见 `SOURCE.md`；z ≤ 4 的内容为 ETOPO1 / SRTM / GMTED2010，**均为公有领域** | NOAA 的 ETOPO 原始 GeoTIFF 在本机不可达。joerd 在**高空层级**只拼全球粗档，国家级 LiDAR（CC-BY / 保留权利）只在 z ≥ 10 出现，所以取 z ≤ 4 可以避开它们 |

> 改这里之前先读 `docs/knowledge-base/` 与 `asset-sourcing.mdc`。**不要**把 z ≥ 10 的瓦片混进来。

## 产物

| 文件 | 尺寸 | 编码 |
| --- | --- | --- |
| `app/src/main/assets/earth/albedo_4096.jpg` | 4096×2048 RGB | JPEG q90。等距圆柱，第 0 行 = 北极，第 0 列 = 西经 180° |
| `app/src/main/assets/earth/height_2048.png` | 2048×1024 灰度 | `值 = clamp((h + HEIGHT_OFFSET_M) / HEIGHT_RANGE_M) × 255`，量化 **78 m/级** |

量化到 8 位是有意的：GPU 侧走 `sampler2D` 的 8 位纹理（16 位 PNG 经 `BitmapFactory`
会退化成 ARGB_8888，白存一倍体积还拿不到精度）。行星尺度的海陆判据只需要 < 100 m 精度；
米级细节由程序化层叠加（`TerrainHeightField` 的 15 段频带），不从这张图取。

用法：
    python tools/earth/bake_earth.py                # 有缓存则跳过下载
    python tools/earth/bake_earth.py --force        # 重新下载
    python tools/earth/bake_earth.py --albedo-width 8192
"""

from __future__ import annotations

import argparse
import io
import math
import os
import shutil
import time
import sys
import urllib.request
import zipfile
from pathlib import Path

import numpy as np
from PIL import Image

# ─── 常量：改这些就等于改烘出来的资产，必须同步 Kotlin 侧的镜像 ──────────────
REPO_ROOT = Path(__file__).resolve().parents[2]

#: 下载缓存目录（已被 `.gitignore` 的 `/.tmp-*` 覆盖，绝不入库）
CACHE_DIR = REPO_ROOT / ".tmp-earth-src"

#: 产物目录（入库）
ASSET_DIR = REPO_ROOT / "app" / "src" / "main" / "assets" / "earth"

#: Natural Earth I 自然色陆地覆盖（10m = 1/600 度）。**只作备用**：
#: 它是制图用淡彩栅格，海洋近白、整体去饱和，从太空看像"水彩地图"而不是地球。
NE1_URL = "https://naciscdn.org/naturalearth/10m/raster/NE1_HR_LC.zip"

#: 首选的真实地球反照率：Solar System Scope 的 8K daymap（NASA Blue Marble 衍生素材）。
#: 许可 **CC BY 4.0**（必须署名），署名文本见本目录 `SOURCE.md`。
#: 为什么不直接用 NASA `eoimages.gsfc.nasa.gov`：本机不可达（2026-11-20 实测超时），
#: 而 Wikimedia 的 Blue Marble 镜像返回 429（共享出口被限流）。
SSS_DAYMAP_URL = "https://www.solarsystemscope.com/textures/download/8k_earth_daymap.jpg"

#: 高程瓦片的 z 层级。4 ⇒ 全局 16×16 = 256 块，拼成 4096×4096 墨卡托（正方形！）。
#: **不要调高到 10 以上**：那会把国家级 LiDAR（许可不统一）混进公有领域数据里。
TERRARIUM_ZOOM = 4
TERRARIUM_URL = "https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png"

#: Terrarium 编码的零点：`h = (R·256 + G + B/256) − 32768` 米
TERRARIUM_ZERO_M = 32768.0

#: 高程量化范围。地球最低（马里亚纳海沟 −10 935 m）与最高（珠峰 8 849 m）
#: 都要落进来，两端各留 1 km 余量；改范围等于改所有已烘贴图的含义。
HEIGHT_MIN_M = -11_500.0
HEIGHT_MAX_M = 9_500.0

#: 目标尺寸。反照率用 4096×2048（10m 源缩 5.3 倍，约 10 km/纹素）：
#: 12° 角径时可见半球约占屏幕 600 px，对应 2048 纹素，仍有 3 纹素/像素。
DEFAULT_ALBEDO_WIDTH = 4096

#: 高程用反照率的一半边长：海陆边界只差 1 个纹素（≈20 km），着色上看不出来，
#: 但显存从 33 MB 降到 8 MB（模拟器 / 一体机的贴图池很小，KB C30）。
DEFAULT_HEIGHT_WIDTH = 2048


def log(message: str) -> None:
    print(f"[bake-earth] {message}", flush=True)


def download(url: str, target: Path, force: bool = False) -> Path:
    """下载到缓存；已存在且非空就复用（单个文件最大 466 MB，重下代价很高）。

    S3 偶发 `RemoteDisconnected`（本次实测：128 块瓦片里有 1 块断连），
    所以按 3 次重试 + 递增等待；重试用尽才失败，避免整轮烘焙白跑。
    """
    if target.is_file() and target.stat().st_size > 0 and not force:
        return target
    target.parent.mkdir(parents=True, exist_ok=True)
    partial = target.with_suffix(target.suffix + ".part")
    last_error: Exception | None = None
    for attempt in range(1, 4):
        try:
            with urllib.request.urlopen(url, timeout=120) as response, partial.open("wb") as handle:
                total = int(response.headers.get("Content-Length") or 0)
                read = 0
                while True:
                    chunk = response.read(8 << 20)
                    if not chunk:
                        break
                    handle.write(chunk)
                    read += len(chunk)
                    if total and read >= total:
                        break
            if partial.stat().st_size == 0:
                raise IOError(f"下载结果为空：{url}")
            partial.replace(target)
            return target
        except Exception as error:  # noqa: BLE001 —— 网络异常形态太多，统一重试
            last_error = error
            log(f"  重试 {attempt}/3：{error}")
            time.sleep(1.0 * attempt)
    raise IOError(f"下载失败：{url}（{last_error}）")


def albedo_pyramid(source: Path, width: int) -> Image.Image:
    """把反照率源图降采样成等距圆柱 RGB（源图本身就是 2:1 等距圆柱）。

    @param source 本地源图（8K JPEG 或 NE1 的 TIFF 都已解到缓存）
    @param width 目标宽度（高度取一半，等距圆柱恒为 2:1）
    """
    log(f"读取反照率源 {source.name}")
    # 2.33 亿像素会超过 PIL 的「解压炸弹」阈值（1.79 亿）。这是我们自己下下来的
    # 公有领域 / CC-BY 全球栅格，不是不可信输入，所以显式放开上限而不是调小图。
    Image.MAX_IMAGE_PIXELS = 400_000_000
    with Image.open(source) as full:
        full.load()
        height = max(1, width // 2)
        # 先按整数倍 reduce 到接近目标（8192 → 4096 是 2 倍），再 LANCZOS 落到精确
        # 尺寸：既快，又不会出现最近邻的棋盘格。
        scale = max(1, full.width // width)
        reduced = full.reduce(scale) if scale > 1 else full
        log(f"降采样 {full.width}×{full.height} → {reduced.width}×{reduced.height} → {width}×{height}")
        return reduced.convert("RGB").resize((width, height), Image.LANCZOS)


def ne1_full_tiff(archive: Path) -> Path:
    """NE1 备用源：从 zip 里解出全幅 TIFF（约 700 MB，只需一次）。"""
    tiff = CACHE_DIR / "NE1_HR_LC.tif"
    if not tiff.is_file() or tiff.stat().st_size == 0:
        log("解压 NE1_HR_LC.tif（约 700 MB，只需一次）")
        with zipfile.ZipFile(archive) as bundle, bundle.open("NE1_HR_LC.tif") as source:
            with tiff.open("wb") as sink:
                shutil.copyfileobj(source, sink, length=8 << 20)
    return tiff


def terrarium_mosaic(zoom: int) -> np.ndarray:
    """拼出墨卡托高程镶嵌图（米，float32）。返回形状 (2^z·256, 2^z·256)。

    ## 墨卡托瓦片是**正方形**

    这一点踩过：等距圆柱是 2:1，很容易顺手把瓦片网格也当成 16×8。
    实际 z 级是 `2^z × 2^z` 块、覆盖 ±85.05° 的整个方框。取错行数会让
    "珠峰 71 m、撒哈拉 −2 688 m" 这种整盘错位，但**不报任何异常** ——
    所以脚本末尾的 `report()` 必须保留，它是唯一能看出来的地方。
    """
    count = 1 << zoom
    log(f"下载 Terrarium z={zoom}：{count}×{count} = {count * count} 块")
    rows = count * 256
    mosaic = np.zeros((rows, rows), dtype=np.float32)
    for ty in range(count):
        for tx in range(count):
            url = TERRARIUM_URL.format(z=zoom, x=tx, y=ty)
            target = CACHE_DIR / "terrarium" / str(zoom) / f"{tx}_{ty}.png"
            download(url, target)
            with Image.open(target) as tile:
                rgb = np.asarray(tile.convert("RGB"), dtype=np.float32)
            # Terrarium：`h = (R·256 + G + B/256) − 32768`
            meters = rgb[..., 0] * 256.0 + rgb[..., 1] + rgb[..., 2] / 256.0 - TERRARIUM_ZERO_M
            mosaic[ty * 256:(ty + 1) * 256, tx * 256:(tx + 1) * 256] = meters
        log(f"  y={ty}/{count - 1} 完成")
    return mosaic


def mercator_to_equirect(mosaic: np.ndarray, width: int, height: int) -> np.ndarray:
    """墨卡托镶嵌图 → 等距圆柱（最近邻）。坐标约定与反照率贴图逐行一致。

    @param mosaic 正方形墨卡托镶嵌图（第 0 行 = 北界 +85.05°，第 0 列 = 西经 180°）
    @param width 输出宽度（经度方向，等距圆柱）
    @param height 输出高度（纬度方向，= width/2）
    """
    source = mosaic.shape[0]  # 正方形
    # 输出每行中心对应的纬度（第 0 行 = +90°，最后一行贴近 −90°）
    lat_deg = 90.0 - (np.arange(height, dtype=np.float64) + 0.5) * (180.0 / height)
    # 墨卡托只覆盖 ±85.05°：越界的两极夹到界内（等于把极点拉伸，只在极盖边缘可见）
    lat_clamped = np.clip(lat_deg, -85.05112878, 85.05112878)
    # 墨卡托 y（0 = 北界）→ 源图行号
    y_norm = (1.0 - np.log(np.tan(np.pi / 4.0 + np.radians(lat_clamped) / 2.0)) / np.pi) / 2.0
    source_row = np.clip((y_norm * source).astype(np.int64), 0, source - 1)
    source_col = np.clip(
        ((np.arange(width, dtype=np.float64) + 0.5) * (source / width)).astype(np.int64),
        0,
        source - 1,
    )
    return mosaic[np.ix_(source_row, source_col)]


def write_height_png(meters: np.ndarray, target: Path) -> None:
    """把米制高程量化成 8 位灰度 PNG，并打印量化误差。"""
    normalized = (meters - HEIGHT_MIN_M) / (HEIGHT_MAX_M - HEIGHT_MIN_M)
    quantized = np.clip(np.rint(normalized * 255.0), 0, 255).astype(np.uint8)
    target.parent.mkdir(parents=True, exist_ok=True)
    Image.fromarray(quantized, mode="L").save(target, optimize=True)
    step = (HEIGHT_MAX_M - HEIGHT_MIN_M) / 255.0
    log(f"高程写盘 {target.name}（{step:.0f} m/级，{target.stat().st_size / 2**20:.1f} MiB）")


def report(meters: np.ndarray, albedo: Image.Image) -> list[str]:
    """打印并校验几条回归判据，返回失败项（空 = 全部通过）。

    这一步是脚本的**唯一**判据：整盘错位（例如瓦片网格取成 16×8）不会抛异常，
    只会让珠峰变成 71 m。所以宁可让烘焙失败，也不要悄悄产出一张错的高程图。
    """
    failures: list[str] = []
    rows, cols = meters.shape
    land = float((meters > 0.0).mean())
    log(f"陆地方向占比 {land * 100:.1f}%（地球实际约 29%；z=4 源约 10 km/纹素，"
        "最近邻会把海岸线整体外扩 1 个纹素，偏大 4–6 个百分点是正常的）")
    log(f"高程范围 {meters.min():.0f} … {meters.max():.0f} m")
    if not 0.28 <= land <= 0.40:
        failures.append(f"陆地占比 {land * 100:.1f}% 不在 28–40% 区间")
    # 10 km/纹素 + 最近邻重采样会漏掉孤立峰顶（珠峰只有几公里宽），
    # 所以最高点判据只要求 > 6 000 m；精确的峰顶由下面的定点检查负责。
    if meters.max() < 6_000 or meters.max() > 9_500:
        failures.append(f"最高点 {meters.max():.0f} m 不像珠峰（应 6 000–9 000）")

    def at(latitude: float, longitude: float) -> float:
        row = min(int((90.0 - latitude) / 180.0 * rows), rows - 1)
        col = int((longitude + 180.0) / 360.0 * cols) % cols
        return float(meters[row, col])

    checks = [
        ("珠峰 (27.99N 86.93E)", at(27.99, 86.93), 4_000.0, 9_500.0, "正且 > 4 000"),
        ("马里亚纳 (11.35N 142.2E)", at(11.35, 142.2), -11_500.0, -5_000.0, "负且 < −5 000"),
        ("撒哈拉 (23N 10E)", at(23.0, 10.0), 100.0, 1_200.0, "陆地低高原"),
        ("太平洋 (0N 160W)", at(0.0, -160.0), -6_000.0, -1_000.0, "深海"),
    ]
    for name, value, low, high, expectation in checks:
        ok = low <= value <= high
        log(f"{'✓' if ok else '✗'} {name} = {value:.0f} m（应{expectation}）")
        if not ok:
            failures.append(f"{name} = {value:.0f} m")

    # 反照率：撒哈拉偏暖（R > B），南大洋偏蓝（B > R）
    pixels = np.asarray(albedo.resize((360, 180), Image.BOX), dtype=np.float32)
    sahara = pixels[int((90.0 - 23.0) / 180.0 * 180), int((10.0 + 180.0) / 360.0 * 360)]
    ocean = pixels[int((90.0 + 55.0) / 180.0 * 180), int((0.0 + 180.0) / 360.0 * 360)]
    log(f"反照率 撒哈拉 RGB {sahara.round(0)}；南大洋 RGB {ocean.round(0)}")
    if not sahara[0] > sahara[2]:
        failures.append(f"撒哈拉不像沙漠：RGB {sahara.round(0)}")
    if not ocean[2] > ocean[0]:
        failures.append(f"南大洋不像海水：RGB {ocean.round(0)}")
    return failures


def main() -> int:
    parser = argparse.ArgumentParser(description="把公有领域地球数据烘成运行时贴图")
    parser.add_argument("--albedo-width", type=int, default=DEFAULT_ALBEDO_WIDTH)
    parser.add_argument("--height-width", type=int, default=DEFAULT_HEIGHT_WIDTH)
    parser.add_argument(
        "--albedo-source",
        choices=("sss", "ne1"),
        default="sss",
        help="sss = Solar System Scope 8K daymap（CC BY 4.0，默认）；ne1 = Natural Earth（公有领域，淡彩）",
    )
    parser.add_argument("--force", action="store_true", help="忽略缓存重新下载")
    args = parser.parse_args()

    CACHE_DIR.mkdir(parents=True, exist_ok=True)
    if args.albedo_source == "sss":
        albedo_source = download(SSS_DAYMAP_URL, CACHE_DIR / "sss_earth_daymap_8k.jpg", force=args.force)
    else:
        archive = download(NE1_URL, CACHE_DIR / "ne1_hr_lc.zip", force=args.force)
        albedo_source = ne1_full_tiff(archive)

    albedo = albedo_pyramid(albedo_source, args.albedo_width)
    ASSET_DIR.mkdir(parents=True, exist_ok=True)
    # 存 PNG 而不是 JPEG：JVM 单测里没有 `javax.imageio`（Android 单测跑在 android.jar 上），
    # 而 PNG 的 zlib 流能用 `java.util.zip.Inflater` 自己解 —— 测试才能直读仓库资产做定点断言。
    # 代价是体积（4096×2048 约 4.8 MiB，同图 JPEG 只有 0.9 MiB），换来一条不依赖第三方库的锁。
    albedo_path = ASSET_DIR / f"albedo_{albedo.width}.png"
    albedo.save(albedo_path, optimize=True)
    log(f"反照率写盘 {albedo_path.name}（{albedo_path.stat().st_size / 2**20:.1f} MiB）")

    mosaic = terrarium_mosaic(TERRARIUM_ZOOM)
    height_rows = args.height_width // 2
    meters = mercator_to_equirect(mosaic, args.height_width, height_rows)
    failures = report(meters, albedo)
    if failures:
        for failure in failures:
            log(f"校验失败：{failure}")
        return 1
    write_height_png(meters, ASSET_DIR / f"height_{args.height_width}.png")
    log("完成。改尺寸时同步 `EarthSkinGrid` 里的量化常量与单测。")
    return 0


if __name__ == "__main__":
    sys.exit(main())

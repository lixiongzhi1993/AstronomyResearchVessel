r"""将母星系无星积分图转到盘面坐标，生成弥散光细节，再对齐窗外的天球并按档导出。

## 为什么不直接用渲染器输出的 PNG

渲染器输出的是"**从观察者位置看到的整片天**"，它的经度零点由渲染器自己的约定决定，
与窗外那张照片（ESO 银河全景）的经度零点无关。直接替换会让"银河带横到哪、
核球在哪个方位"整体转一个说不清的角度 —— 玩家看到的画面与换天前不是一个朝向，
这一点没有任何日志能发现，只能靠人眼，属于最难查的一类问题。

先估计两张图的带平面法向与最亮方向。将积分图转到盘面坐标，在这里
生成云丝和尘带，再按参考朝向输出。三档共用同一次生成，换档时云团位置稳定。

## 为什么最亮方向的对齐不是"银心对齐"

照片里最亮的区域不是银河系中心（ESO 那张曝光与拼接线把南天某段推到了最亮），
而渲染图里最亮的区域**就是**它自己模型的银心。两者语义不同，所以这里只承诺
"最亮区域落在换天前的位置"，不承诺"银心落在真实银心" —— 后者需要先确定
穹顶网格的 UV 零点，本项目尚未验证（见 `docs/design/sky-backdrop-and-approach.md`）。

## 用法

```powershell
python tools/sky/bake_home_sky.py `
  --source <保存的无星积分图.png> `
  --reference tools/sky/reference/milkyway_equirect_2048.jpg
```

输出写到 `app/src/main/assets/stars/`：`home_galaxy_equirect_{2048,4096,8192}.jpg`。
**注意**：脚本会覆盖同名文件；`--check` 只做估计与残差报告，不写文件。

参考图是**换天前那张 ESO 全景的最小副本**，只作朝向参考、不随包发布
（许可与来源见 `tools/sky/reference/SOURCE.md`）。完整链路见 `tools/sky/README.md`。
"""

from __future__ import annotations

import argparse
import math
from pathlib import Path

import numpy as np
from PIL import Image

# 资产输出目录：与 JPEG 同级的 SOURCE.md 记来源与许可
ASSET_DIR = Path(__file__).resolve().parents[2] / "app" / "src" / "main" / "assets" / "stars"

# 三档输出宽度（高 = 宽 / 2）。与 `SkyPanoramaQuality` 的档位一一对应
OUTPUT_WIDTHS = (2048, 4096, 8192)

# JPEG 质量：与原来的 ESO 资产同档（92 在暗部噪点上比 85 干净得多，
# 而这张图 90% 的像素接近黑，暗部噪点会变成"满天脏点"，所以不能省）
JPEG_QUALITY = 92

# 估计"带平面"时取多亮以上的像素参与拟合：97% 分位 ≈ 只剩带脊，不会被银盘外缘拖偏
PLANE_QUANTILE = 0.97

# 估计"最亮方向"前的降采样倍数：单颗亮星会把 argmax 拉到随机位置，必须先抹平
SMOOTH_FACTOR = 8


def equirect_directions(width: int, height: int) -> np.ndarray:
    """等距柱面像素中心 → 单位方向。

    约定（与渲染器、PIL 的读图顺序一致）：`u = 0.5` 是经度 0，`v = 0` 是北极，
    方向用右手系 `(x, y, z)`，`y` 向上。

    @param width 图宽（像素）
    @param height 图高（像素）
    @return 形状 `(height, width, 3)` 的单位方向
    """
    row, column = np.ogrid[:height, :width]
    return pixel_directions(width, height, row, column)


def pixel_directions(width: int, height: int, row, column) -> np.ndarray:
    """支持只计算参与拟合的方向，避免为 8K 校验再分配整球方向数组。"""
    lon = ((column + 0.5) / width - 0.5) * (2 * math.pi)
    lat = (0.5 - (row + 0.5) / height) * math.pi
    x = np.cos(lat) * np.cos(lon)
    return np.stack([x, np.broadcast_to(np.sin(lat), x.shape), np.cos(lat) * np.sin(lon)], axis=-1)


def read_luminance(path: Path) -> np.ndarray:
    """读图并取逐像素亮度（取 RGB 最大值，不用加权亮度：带脊是彩色时最大值更稳）。"""
    image = Image.open(path).convert("RGB")
    return np.asarray(image).astype(np.float32).max(axis=2) / 255.0


def box_smoothed(luminance: np.ndarray, factor: int = SMOOTH_FACTOR) -> np.ndarray:
    """盒式降采样再放大：只留大尺度（带 / 核球），抹掉单颗星。

    @param luminance 0–1 亮度
    @param factor 降采样倍数；必须能整除图宽高（调用方保证 2 的幂尺寸）
    @return 与输入同形状的平滑亮度
    """
    height, width = luminance.shape
    rows = height // factor * factor
    columns = width // factor * factor
    blocks = luminance[:rows, :columns].reshape(
        rows // factor, factor, columns // factor, factor
    )
    small = blocks.mean(axis=(1, 3))
    return np.kron(small, np.ones((factor, factor), dtype=np.float32))


def unit(vector: np.ndarray) -> np.ndarray:
    """单位化；零向量返回 `(1, 0, 0)`（调用方不会遇到，但不返回 NaN）。"""
    length = float(np.linalg.norm(vector))
    if length < 1e-9:
        return np.array([1.0, 0.0, 0.0])
    return vector / length


def estimate_frame(path: Path) -> tuple[np.ndarray, np.ndarray]:
    """估计一张等距圆柱图的"最亮方向"与"带平面法向"。

    法向用最亮那 3% 像素的方向做 PCA，取方差最小的方向 —— 这些像素本来就沿着一条
    大圆排布，所以最小方差方向就是这条大圆的法向。比"取最亮的若干点拟合平面"稳，
    也不会被核球那一团的厚度带偏。

    @param path 等距圆柱图
    @return `(最亮方向, 带平面法向)`，都是单位向量
    """
    return estimate_luminance_frame(read_luminance(path))


def estimate_luminance_frame(luminance: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
    """直接在内存中测量烘焙结果，--check 与写出模式走相同的校验。"""
    height, width = luminance.shape
    smooth = box_smoothed(luminance)
    peak = np.unravel_index(int(np.argmax(smooth)), smooth.shape)

    center = unit(pixel_directions(width, height, *peak))

    threshold = float(np.quantile(smooth, PLANE_QUANTILE))
    mask = smooth >= threshold
    weighted = pixel_directions(width, height, *np.nonzero(mask)) * smooth[mask][:, None]
    covariance = weighted.T @ weighted / max(int(mask.sum()), 1)
    _, eigenvectors = np.linalg.eigh(covariance)
    # PCA 的法向有正负两解，统一选朝上的一支，防止跨平台重烘时翻转 180°。
    normal = unit(eigenvectors[:, 0])
    if normal[1] < 0:
        normal = -normal
    return center, normal


def frame_basis(center: np.ndarray, normal: np.ndarray) -> np.ndarray:
    """由"最亮方向 + 带平面法向"构造一组正交基（列向量）。

    法向先对 `center` 做 Gram-Schmidt：估计出的两者不会严格垂直，
    直接拼矩阵会得到非正交基，旋转矩阵就不是刚体旋转了。

    @return 形状 `(3, 3)` 的正交矩阵，列依次是 `center / 法向 / 两者叉积`
    """
    first = unit(center)
    second = unit(normal - np.dot(normal, first) * first)
    third = np.cross(first, second)
    return np.stack([first, second, third], axis=1)


def resample(image: np.ndarray, to_source: np.ndarray, width: int, height: int) -> np.ndarray:
    """把源等距柱面图按旋转重投影到目标分辨率（双线性，横向环绕）。

    逐行处理：8192×4096 的全浮点中间量约 400 MB，一次算完在 8 GB 的机器上会换页。

    @param image 源图 `(h, w, 3)`，0–255 浮点
    @param to_source 目标方向 → 源方向的旋转矩阵（`d_source = to_source @ d_target`）
    @param width 输出宽
    @param height 输出高
    @return 输出像素 `(height, width, 3)`，0–255 浮点
    """
    source_height, source_width = image.shape[:2]
    out = np.empty((height, width, 3), dtype=np.float32)
    u = (np.arange(width) + 0.5) / width
    longitude = (u - 0.5) * 2.0 * math.pi
    for row in range(height):
        latitude = (0.5 - (row + 0.5) / height) * math.pi
        cos_lat = math.cos(latitude)
        target = np.stack(
            [
                cos_lat * np.cos(longitude),
                np.full_like(longitude, math.sin(latitude)),
                cos_lat * np.sin(longitude),
            ],
            axis=-1,
        )
        source = target @ to_source.T
        source_lon = np.arctan2(source[:, 2], source[:, 0])
        source_lat = np.arcsin(np.clip(source[:, 1], -1.0, 1.0))
        fx = (source_lon / (2.0 * math.pi) + 0.5) * source_width - 0.5
        fy = (0.5 - source_lat / math.pi) * source_height - 0.5
        x0 = np.floor(fx)
        y0 = np.floor(fy)
        tx = (fx - x0)[:, None]
        ty = (fy - y0)[:, None]
        x0i = x0.astype(np.int64) % source_width
        x1i = (x0i + 1) % source_width
        y0i = np.clip(y0.astype(np.int64), 0, source_height - 1)
        y1i = np.clip(y0.astype(np.int64) + 1, 0, source_height - 1)
        top = image[y0i, x0i] * (1.0 - tx) + image[y0i, x1i] * tx
        bottom = image[y1i, x0i] * (1.0 - tx) + image[y1i, x1i] * tx
        out[row] = top * (1.0 - ty) + bottom * ty
    return out


def diffuse_band(image: np.ndarray) -> None:
    """在盘面坐标中原位生成弥散光。只处理无星底图，几何星、星云叠加图都不随之扭曲。

    积分器中薄盘、厚盘共用同一旋臂权重。沿臂相切的视线把亮度峰拉成跨越
    中线的直柱。先求平滑光照包络，再用细尺度气体和尘带重分布亮度。
    尺度单位为度，增益作用于渲染器已映射的 RGB，均为本项目美术参数。
    """
    from scipy.ndimage import gaussian_filter, map_coordinates

    height, width = image.shape[:2]
    if width != 2 * height:
        raise ValueError("母星系积分图必须是 2:1 等距柱面")
    px = width / 360.0
    # 纬度 18° 起淡出，30° 以外保留原图。额外 6° 留给滤波和位移。
    half_degrees = 36
    half = round(half_degrees * px)
    band = image[height // 2 - half : height // 2 + half]
    row, col = np.indices(band.shape[:2], dtype=np.float32)
    lat = (row + 0.5 - half) / px
    rng = np.random.default_rng(7)

    def field(scale: float, x: np.ndarray, y: np.ndarray, stretch: float = 1.0) -> np.ndarray:
        # 经度方向必须恰好绕行整数格。各级用同一固定随机序列中的不同格点。
        nx = round(360 / (stretch * scale))
        ny = math.ceil(2 * half_degrees / scale) + 8
        lattice = rng.standard_normal((ny, nx), dtype=np.float32)
        return map_coordinates(lattice, [y / scale + 4, x * (nx / 360)], mode="grid-wrap")

    x, y = (col + 0.5) / px, (row + 0.5) / px
    bend = field(7.0, x, y) + 0.38 * field(2.6, x, y)
    drift = field(9.0, x, y) + 0.44 * field(3.4, x, y)
    wx = x + 0.86 * drift
    wy = y + 0.68 * bend
    gas = field(4.2, wx, wy, 1.6)
    for scale, weight in ((2.0, 0.68), (0.94, 0.49), (0.46, 0.33), (0.23, 0.23)):
        gas += weight * field(scale, wx, wy, 1.4)
    # 尘丝随气体折转，深浅不对称。软限幅避免在亮核附近截成纯白色块。
    dust = field(2.4, wx, wy + 0.33 * gas, 2.6) + 0.48 * field(0.74, wx, wy)
    dust += 0.25 * field(0.31, x, y, 1.3)
    tau = np.clip(0.54 * (dust - 0.50), 0, 1.2)
    gain = (1.12 + 0.42 * np.tanh(gas * 0.64)) * np.exp(-tau)
    fade = np.clip((30 - np.abs(lat)) / 12, 0, 1)
    fade = fade * fade * (3 - 2 * fade)
    # 核球峰值用于天球对齐。最亮处保留原积分，三个通道共用同一过渡权重。
    disk = np.clip((235 - band.max(axis=2)) / 45, 0, 1)
    fade *= disk * disk * (3 - 2 * disk)
    shifted_row = np.clip(row + px * (0.78 * bend + 0.15 * gas), 0, len(band) - 1)
    coords = [shifted_row, col + px * 0.86 * drift]
    for channel, tint in enumerate((0.94, 0.98, 1.15)):
        base = band[:, :, channel]
        envelope = gaussian_filter(base, (0.92 * px, 3.7 * px), mode=("nearest", "wrap"))
        light = map_coordinates(envelope, coords, order=1, mode="grid-wrap")
        # 暗场不加噪，渐亮处偏蓝，暖核保留原有谱色。
        strength = np.clip((light - 8) / 22, 0, 1) * (1 - light / 255)
        result = light + (tint * gain - 1) * light * strength
        base += fade * (result - base)


def angle_between_degrees(a: np.ndarray, b: np.ndarray) -> float:
    """两个单位方向的角距（度）。"""
    cosine = float(np.clip(np.dot(unit(a), unit(b)), -1.0, 1.0))
    return math.degrees(math.acos(cosine))


def radec_of(direction: np.ndarray) -> tuple[float, float]:
    """方向 → 赤经 / 赤纬（度）。仅用于日志里的可读坐标，不参与对齐。"""
    ra = (math.degrees(math.atan2(-direction[2], direction[0])) + 360.0) % 360.0
    dec = math.degrees(math.asin(float(np.clip(direction[1], -1.0, 1.0))))
    return ra, dec


def main() -> int:
    parser = argparse.ArgumentParser(description="把渲染天球对齐到照片朝向并导出三档资产")
    parser.add_argument("--source", type=Path, required=True, help="渲染器输出的等距圆柱 PNG")
    parser.add_argument("--reference", type=Path, required=True, help="换天前的参考图（ESO 全景）")
    parser.add_argument("--out-dir", type=Path, default=ASSET_DIR, help="资产输出目录")
    parser.add_argument("--check", action="store_true", help="只报告残差，不写文件")
    parser.add_argument("--widths", type=int, nargs="+", default=list(OUTPUT_WIDTHS))
    args = parser.parse_args()

    source_center, source_normal = estimate_frame(args.source)
    target_center, target_normal = estimate_frame(args.reference)
    # 沿用原有对齐方向，seed 7 积分图的下极对应 ESO 参考图的上极。
    source_normal = -source_normal
    print(
        "朝向：源 最亮 RA=%.2f° Dec=%.2f° 法向 RA=%.2f° Dec=%.2f°"
        % (*radec_of(source_center), *radec_of(source_normal))
    )
    print(
        "      参考 最亮 RA=%.2f° Dec=%.2f° 法向 RA=%.2f° Dec=%.2f°"
        % (*radec_of(target_center), *radec_of(target_normal))
    )

    image = np.asarray(Image.open(args.source).convert("RGB")).astype(np.float32)
    width, height = image.shape[1], image.shape[0]
    # 在原始积分图上确定坐标系。新生成的亮边不能反过来改变银心或银极。
    image = resample(image, frame_basis(source_center, source_normal), width, height)
    diffuse_band(image)
    to_band = frame_basis(target_center, target_normal).T

    for out_width in args.widths:
        out_height = out_width // 2
        baked = resample(image, to_band, out_width, out_height)
        pixels = np.clip(baked, 0, 255).astype(np.uint8)
        got_center, got_normal = estimate_luminance_frame(pixels.max(axis=2).astype(np.float32) / 255)
        print(
            "      %dx%d：最亮残差 %.2f°，带平面残差 %.2f°"
            % (
                out_width,
                out_height,
                angle_between_degrees(got_center, target_center),
                angle_between_degrees(got_normal, target_normal),
            )
        )
        if args.check:
            continue
        luminance = baked.max(axis=2) / 255.0
        print(
            "      亮度：均值 %.4f p90 %.4f 饱和(>0.98) %.4f%%"
            % (
                float(luminance.mean()),
                float(np.percentile(luminance, 90)),
                float((luminance > 0.98).mean() * 100.0),
            )
        )
        output = args.out_dir / f"home_galaxy_equirect_{out_width}.jpg"
        args.out_dir.mkdir(parents=True, exist_ok=True)
        Image.fromarray(pixels).save(output, quality=JPEG_QUALITY, subsampling=0)
        print(f"      写出 {output}（{output.stat().st_size / 1_048_576:.2f} MB）")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

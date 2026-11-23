"""把 `pre_dev_sky_lab` 渲染的母星系天球，重投影成窗外那张**等距圆柱贴图**并按档导出。

## 为什么不直接用渲染器输出的 PNG

渲染器输出的是"**从观察者位置看到的整片天**"，它的经度零点由渲染器自己的约定决定，
与窗外那张照片（ESO 银河全景）的经度零点无关。直接替换会让"银河带横到哪、
核球在哪个方位"整体转一个说不清的角度 —— 玩家看到的画面与换天前不是一个朝向，
这一点没有任何日志能发现，只能靠人眼，属于最难查的一类问题。

所以这一步做的是**朝向对齐**：估计两张图的"带平面法向 + 最亮方向"，
求一个把渲染图转到照片坐标系里的旋转，再重投影。换天前后同一个方向看到的
仍是同一段银河，只有"照片"变成"程序化渲染"。

## 为什么最亮方向的对齐不是"银心对齐"

照片里最亮的区域不是银河系中心（ESO 那张曝光与拼接线把南天某段推到了最亮），
而渲染图里最亮的区域**就是**它自己模型的银心。两者语义不同，所以这里只承诺
"最亮区域落在换天前的位置"，不承诺"银心落在真实银心" —— 后者需要先确定
穹顶网格的 UV 零点，本项目尚未验证（见 `docs/design/sky-backdrop-and-approach.md`）。

## 用法

```powershell
python tools/sky/bake_home_sky.py `
  --source E:\pico\labs\pre_dev_sky_lab\out\sky-galaxy-seed7-4096x2048.png `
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
    u = (np.arange(width) + 0.5) / width
    v = (np.arange(height) + 0.5) / height
    longitude = (u - 0.5) * 2.0 * math.pi
    latitude = (0.5 - v) * math.pi
    cos_lat = np.cos(latitude)[:, None]
    x = cos_lat * np.cos(longitude)[None, :]
    y = np.sin(latitude)[:, None] * np.ones_like(longitude)[None, :]
    z = cos_lat * np.sin(longitude)[None, :]
    return np.stack([x, y, z], axis=-1)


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
    luminance = read_luminance(path)
    height, width = luminance.shape
    directions = equirect_directions(width, height)
    smooth = box_smoothed(luminance)
    peak = np.unravel_index(int(np.argmax(smooth)), smooth.shape)
    center = unit(directions[peak])

    threshold = float(np.quantile(smooth, PLANE_QUANTILE))
    mask = smooth >= threshold
    weighted = directions[mask] * smooth[mask][:, None]
    covariance = weighted.T @ weighted / max(int(mask.sum()), 1)
    values, eigenvectors = np.linalg.eigh(covariance)
    normal = unit(eigenvectors[:, 0])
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


def rotation_from_to(
    source_center: np.ndarray,
    source_normal: np.ndarray,
    target_center: np.ndarray,
    target_normal: np.ndarray,
) -> np.ndarray:
    """求把源坐标系转到目标坐标系的旋转矩阵（`R @ v_source = v_target`）。"""
    return (
        frame_basis(target_center, target_normal)
        @ frame_basis(source_center, source_normal).T
    )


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
        y1i = np.clip(y0i + 1, 0, source_height - 1)
        top = image[y0i, x0i] * (1.0 - tx) + image[y0i, x1i] * tx
        bottom = image[y1i, x0i] * (1.0 - tx) + image[y1i, x1i] * tx
        out[row] = top * (1.0 - ty) + bottom * ty
    return out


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
    rotation = rotation_from_to(source_center, source_normal, target_center, target_normal)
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

    for out_width in args.widths:
        out_height = out_width // 2
        baked = resample(image, rotation.T, out_width, out_height)
        # 对齐校验：把估计器跑在结果上，残差应当只剩重采样误差
        probe = args.out_dir / f"_probe_{out_width}.png" if not args.check else None
        if probe is not None:
            args.out_dir.mkdir(parents=True, exist_ok=True)
            Image.fromarray(np.clip(baked, 0, 255).astype(np.uint8)).save(probe)
            got_center, got_normal = estimate_frame(probe)
            probe.unlink()
        else:
            got_center, got_normal = target_center, target_normal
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
        Image.fromarray(np.clip(baked, 0, 255).astype(np.uint8)).save(
            output, quality=JPEG_QUALITY, subsampling=0
        )
        print(f"      写出 {output}（{output.stat().st_size / 1_048_576:.2f} MB）")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

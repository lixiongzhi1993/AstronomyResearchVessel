"""机腹单独像素判据：从「飞船层 A/B」与「太阳平行光 A/B」里取出船体轮廓、受光面与机腹。

## 为什么需要它

地表 Stage 的间接光由两路组成：`DirectionalLightComponent`（只有朝太阳的面吃）与
`StageEnvironmentLightingComponent`（IBL，整半球）。2026-11-24 起的结论一直是
「机腹缺的是环境光」，但当时只有**整船轮廓**的掩码均值（约 219 万像素，而飞船在
出舱机位下几乎填满画面），无法回答「机腹本身亮了多少」。本工具把机腹单独切出来。

## 三张掩码怎么来（全部是同一次会话内的 A/B，不能跨启动）

| 掩码 | 公式 | 含义 |
| --- | --- | --- |
| 轮廓 `silhouette` | `‖ship_on − ship_off‖∞ > 8` | 飞船层（含整机 / 接引光柱 / 出舱口光环）覆盖的像素 |
| 受光面 `sunlit` | `‖sun_on − sun_off‖∞ > 8` | 法线朝太阳、吃得到平行光的船体面 |
| 机腹 `belly` | `silhouette ∧ ¬sunlit` ∩ 取样框 | 站位于舱口下方时，**没有被太阳照到**的船体面 |

机腹用「轮廓减去受光面」而不是手画矩形，理由：机腹的判据是**法线朝下**，
而画面里唯一能证明"这一片没吃到平行光"的证据就是关灯的差分。取样框只用来
剥掉画面下缘的起落架 / 舱口光环 / 接引光柱（它们在低行位置，亮度可达 246）。

## 第四张掩码：`lower`（下半球掩码，2026-11-24 深夜追加）

机腹掩码（轮廓 ∧ ¬受光面）会把**侧向**船体也算进来，而侧向面采样的是**地平线**那一档冷色，
朝下的暖色被平均掉 —— 于是"下半球已经改用地形反照率着色"这件事在均值上看不出来。
要单独证明"朝下的面确实变暖"，需要用**只改下半球内容**的两帧做差分：

| 掩码 | 公式 | 含义 |
| --- | --- | --- |
| `lower` | `‖lower_on − lower_off‖∞ > 8` | 法线朝下、吃得到**下半球**（地面反弹）的面 |

取帧纪律：`lower_on` = 产品默认帧（`反弹=0.40`），`lower_off` = `surface world env bounce 0`
（下半球内容清零），**其余一切不动**。差分就是"下半球贡献了多少辐照"，
逐通道读它就能回答色相问题（R>B = 暖、B>R = 冷）。

- 差分里会混进**非船体**的 PBR 面（例如远处的地平线穹顶，实测只动 `+0.18/255`，
  低于阈值 8，进不来）；脚本把"船体轮廓内 / 轮廓外"分别报出来，不要混着引用。
- 这条掩码**依赖运行时旋钮**，所以夜间失效（夜面直射份额为 0，改 `bounce` 不产生差分）。
  拍这一组必须在**白天**（`sun phase 45`）。

## 一个必须做的反证

「隐藏飞船后这一片变亮」有两个可能解释：① 它原来是船体（遮挡天空）；② 隐藏飞船顺带把天空压暗了。
2026-11-24 用 `surface world dome off` 做了分离：取样框内（行 200–800）逐像素差 **0.00**
⇒ 这一片不是穹顶画的，只能是船体。**换了机位 / 换了 Stage 之后要重做这条反证**，
否则"机腹"可能悄悄变成"被别的图层压暗的天空"。

## 用法

```powershell
# 1. 在同一会话里拍四张：飞船开 / 关、太阳开 / 关（其余图层不动）
python tools/emulator/shot.py on.png  --burst 6
python tools/debug/send-command.ps1 "surface world ship off"   # 拍 off.png 后记得 ship on
python tools/debug/send-command.ps1 "surface world sun off"    # 拍 sun-off.png 后记得 sun on

# 2. 报告：把要做对比的帧逐个用 --frame 标签=路径 给出
python tools/emulator/ship_belly_stats.py `
  --ship-on  .tmp-shots/belly/d-base2.png `
  --ship-off .tmp-shots/belly/d-ship-off.png `
  --sun-on   .tmp-shots/belly/d-base2.png `
  --sun-off  .tmp-shots/belly/d-sun-off.png `
  --frame "环境光 off=.tmp-shots/belly/d-env-off.png" `
  --frame "环境光 on(7)=.tmp-shots/belly/d-env-on.png"

# 3. 只看下半球（法线朝下）那一片：产品默认帧 vs `surface world env bounce 0` 帧
python tools/emulator/ship_belly_stats.py `
  --ship-on  .tmp-shots/belly/d-base2.png `
  --ship-off .tmp-shots/belly/d-ship-off.png `
  --sun-on   .tmp-shots/belly/d-base2.png `
  --sun-off  .tmp-shots/belly/d-sun-off.png `
  --frame "白天默认=.tmp-shots/belly/d-base2.png" `
  --lower-on  .tmp-shots/belly/d-base2.png `
  --lower-off .tmp-shots/belly/d-bounce-0.png
```

判据纪律（与 `emulator-screenshot` 技能一致）：四张 A/B 必须在**同一次会话、同一机位**
拍完；跨启动或换机位后掩码会漂，数字不可比。
"""

from __future__ import annotations

import sys
from collections.abc import Iterator

import numpy as np
from PIL import Image

# 「有变化」的判据（0–255 的单通道绝对值上限）。8 的依据：同参数连拍两帧的逐像素差
# 实测为 0.000，而飞船 / 平行光带来的差异普遍在 +12 以上，取 8 留出量化余量。
CHANGE_THRESHOLD = 8

# 机腹取样框（像素坐标，左闭右开）：行 200–800、列 200–1864。
# 依据（2026-11-24 实测，出舱机位 looking forward）：行 0–800 的
# 「轮廓 ∧ ¬受光面」区域是均匀的一片船底（亮度中位 14.4、p99 21），
# 而行 888 起出现亮度 > 90 的舱口光环 / 接引光柱 / 起落架（单像素可达 246）。
# 列方向两侧各留 200 px，避免轮廓边缘与天空混色。
BELLY_ROW_START = 200
BELLY_ROW_END = 800
BELLY_COLUMN_START = 200
BELLY_COLUMN_END = 1864

# Rec.709 亮度权重（与项目其它取证脚本同口径）。
LUMA_WEIGHTS = np.array([0.2126, 0.7152, 0.0722], dtype=np.float32)


def load_rgb(path: str) -> np.ndarray:
    """读成 `float32` RGB 三维数组（0–255），只用于做差分与均值。"""
    with Image.open(path) as raw:
        return np.asarray(raw.convert("RGB")).astype(np.float32)


def changed(first: np.ndarray, second: np.ndarray) -> np.ndarray:
    """两帧之间单通道绝对差超过 [CHANGE_THRESHOLD] 的像素（`bool` 掩码）。"""
    return np.abs(first - second).max(axis=2) > CHANGE_THRESHOLD


def belly_rectangle(shape: tuple[int, int]) -> np.ndarray:
    """按 [BELLY_ROW_START] 等常量生成机腹取样框（越界自动夹取）。"""
    height, width = shape
    mask = np.zeros((height, width), dtype=bool)
    mask[
        max(0, BELLY_ROW_START) : min(height, BELLY_ROW_END),
        max(0, BELLY_COLUMN_START) : min(width, BELLY_COLUMN_END),
    ] = True
    return mask


def describe_color(values: np.ndarray) -> str:
    """把一个像素集合报成「均值 / 中位 / 亮度」三段（单位都是 0–255 的 8 位 sRGB 级）。"""
    mean = values.mean(axis=0)
    median = np.median(values, axis=0)
    luminance = values @ LUMA_WEIGHTS
    return (
        f"均值=({mean[0]:5.1f},{mean[1]:5.1f},{mean[2]:5.1f})"
        f"  中位=({median[0]:4.0f},{median[1]:4.0f},{median[2]:4.0f})"
        f"  亮度 均值={luminance.mean():5.2f} 中位={np.median(luminance):5.2f}"
    )


def horizontal_bands(mask: np.ndarray, band_height: int = 200) -> Iterator[tuple[int, int, np.ndarray]]:
    """把掩码切成若干条横向带，逐条返回 `(起行, 止行, 该带内的掩码)`。

    返回的掩码与 `mask` **同形**（只有这一段行为 `True`），这样调用方可以直接拿它去
    索引整帧图像 —— 切成长度只有 `band_height` 的窄数组会让布尔索引对不上。
    """
    height = mask.shape[0]
    for start in range(0, height, band_height):
        stop = min(height, start + band_height)
        if mask[start:stop].any():
            band = np.zeros_like(mask)
            band[start:stop] = mask[start:stop]
            yield start, stop, band


def parse_arguments(argv: list[str]) -> dict[str, object]:
    """解析 `--ship-*` / `--sun-*` / `--frame 标签=路径` / `--lower-on|--lower-off`。"""
    options: dict[str, object] = {"frames": []}
    index = 0
    while index < len(argv):
        key = argv[index]
        if index + 1 >= len(argv):
            raise SystemExit(f"参数 {key} 缺一个值")
        value = argv[index + 1]
        index += 2
        if key == "--frame":
            label, _, path = value.partition("=")
            if not path:
                raise SystemExit("--frame 需要写成「标签=路径」")
            options["frames"].append((label, path))
        elif key in (
            "--ship-on",
            "--ship-off",
            "--sun-on",
            "--sun-off",
            "--lower-on",
            "--lower-off",
        ):
            options[key[2:]] = value
        else:
            raise SystemExit(f"不认识的参数 {key}")
    for required in ("ship-on", "ship-off", "sun-on", "sun-off"):
        if required not in options:
            raise SystemExit(f"缺少 --{required}（四张 A/B 帧缺一不可）")
    if not options["frames"]:
        raise SystemExit("至少给一个 --frame 标签=路径")
    # 下半球掩码是**成对**的：只给一半无意义（差分会退化成空集或整帧）
    if ("lower-on" in options) != ("lower-off" in options):
        raise SystemExit("--lower-on 与 --lower-off 必须成对给出")
    return options


def describe_lower_hemisphere(
    lower_on: np.ndarray,
    lower_off: np.ndarray,
    silhouette: np.ndarray,
) -> None:
    """报告「下半球掩码」：只被下半球辐照照亮（法线朝下）的像素，以及下半球贡献的色相。

    两张帧只允许差在**下半球内容**上（`反弹` 基准 vs `bounce 0`），所以差分逐通道就是
    下半球贡献的辐照量。判据是 `R − B`：
      - `> 0` ⇒ 暖（下半球在按地面底色给光，正确）
      - `< 0` ⇒ 冷（下半球还在按天空色给光，就是本次要修的缺陷）

    为什么把"船体轮廓内 / 外"分开报：掩码按差分求，任何 PBR 实体都会进来。
    穹顶实测只动 `+0.18/255`（低于阈值 8），但换机位可能变；分开口径才不会把
    "天空被压暗一点"当成"机腹变暖"。
    """
    lower = changed(lower_on, lower_off)
    inside = lower & silhouette
    outside = lower & ~silhouette
    frame_pixels = lower.size
    print("\n下半球掩码（两帧只差在下半球内容：默认 vs `bounce 0`）：")
    print(
        f"  全部     {lower.sum():8d} px（占画面 {lower.mean() * 100:5.2f}%）；"
        f"其中船体轮廓内 {inside.sum()} px（占轮廓 {inside.sum() / max(1, silhouette.sum()) * 100:5.2f}%）、"
        f"轮廓外 {outside.sum()} px"
    )
    if inside.sum() == 0:
        print(
            "  轮廓内没有任何像素受下半球影响 —— 夜面（有效份额=0）时这是**预期结论**；"
            "白天出现则先查两张帧是否同一次会话、份额有没有真的改到 0"
        )
        return
    delta = lower_on[inside].mean(axis=0) - lower_off[inside].mean(axis=0)
    warm_cool = delta[0] - delta[2]
    # 掩码只收"变化超过阈值 8"的像素 ⇒ 再给一份**整船轮廓**的平均 Δ：
    # 这一份不挑亮像素，可以在 白天 / 暮光 / 夜面 之间横向比较（掩码面积差几个数量级时尤其需要）。
    silhouette_delta = lower_on[silhouette].mean(axis=0) - lower_off[silhouette].mean(axis=0)
    print(f"  轮廓内下半球贡献 Δ=({delta[0]:+5.2f},{delta[1]:+5.2f},{delta[2]:+5.2f})  亮度 Δ={float(delta @ LUMA_WEIGHTS):+5.2f}")
    print(
        f"  整船轮廓平均 Δ=({silhouette_delta[0]:+5.2f},{silhouette_delta[1]:+5.2f},{silhouette_delta[2]:+5.2f})"
        f"  亮度 Δ={float(silhouette_delta @ LUMA_WEIGHTS):+5.2f}（不挑像素，可跨时段比较）"
    )
    print(
        f"  色相判据 R−B = {warm_cool:+5.2f} ⇒ "
        + ("暖（下半球按地面底色给光）" if warm_cool > 0 else "冷（下半球仍按天空色给光）")
    )
    print(f"  开灯帧在这片上的读数：{describe_color(lower_on[inside])}")
    print(f"  关灯帧在这片上的读数：{describe_color(lower_off[inside])}")
    print("  按横带的 Δ（确认整片朝下的面一起变，不是局部补丁）：")
    for start, stop, band in horizontal_bands(inside):
        values = band & inside
        band_delta = lower_on[values].mean(axis=0) - lower_off[values].mean(axis=0)
        print(
            f"    行 {start:4d}-{stop:4d} {values.sum():7d} px  "
            f"Δ=({band_delta[0]:+5.2f},{band_delta[1]:+5.2f},{band_delta[2]:+5.2f})  R−B={band_delta[0] - band_delta[2]:+5.2f}"
        )


def main(argv: list[str]) -> int:
    options = parse_arguments(argv)
    ship_on = load_rgb(str(options["ship-on"]))
    ship_off = load_rgb(str(options["ship-off"]))
    sun_on = load_rgb(str(options["sun-on"]))
    sun_off = load_rgb(str(options["sun-off"]))

    silhouette = changed(ship_on, ship_off)
    sunlit = changed(sun_on, sun_off)
    rectangle = belly_rectangle(silhouette.shape)
    belly = silhouette & ~sunlit & rectangle

    print(f"帧尺寸 {silhouette.shape[1]}x{silhouette.shape[0]}（宽x高）")
    print(f"轮廓     {silhouette.sum():8d} px（{silhouette.mean() * 100:5.2f}% 画面）")
    print(f"受光面   {sunlit.sum():8d} px（轮廓内 {(silhouette & sunlit).sum()}）")
    print(
        f"机腹     {belly.sum():8d} px"
        f"（取样框内轮廓覆盖率 {(silhouette & rectangle).sum() / rectangle.sum() * 100:5.2f}%，"
        f"取样框占框内轮廓的 {belly.sum() / max(1, (silhouette & rectangle).sum()) * 100:5.2f}%）"
    )

    print("\n机腹候选按横带（用来确认取样框落在均匀船底上，而不是舱口 / 光柱）：")
    for start, stop, band in horizontal_bands(silhouette & ~sunlit):
        values = ship_on[band]
        print(f"  行 {start:4d}-{stop:4d} {band.sum():7d} px  {describe_color(values)}")

    print("\n各帧在机腹取样框内的读数：")
    baseline: np.ndarray | None = None
    for label, path in options["frames"]:  # type: ignore[misc]
        values = load_rgb(path)[belly]
        delta = ""
        if baseline is None:
            baseline = values.mean(axis=0)
        else:
            difference = values.mean(axis=0) - baseline
            delta = f"  Δ=({difference[0]:+5.1f},{difference[1]:+5.1f},{difference[2]:+5.1f})"
        print(f"  {label:22s} {describe_color(values)}{delta}")

    print("\n整船轮廓（旧口径，用来对比「为什么机腹单独看更淡」）：")
    for label, path in options["frames"]:  # type: ignore[misc]
        print(f"  {label:22s} {describe_color(load_rgb(path)[silhouette])}")

    if "lower-on" in options:
        describe_lower_hemisphere(
            load_rgb(str(options["lower-on"])),
            load_rgb(str(options["lower-off"])),
            silhouette,
        )
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

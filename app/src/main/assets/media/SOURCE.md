# 多媒体样例片源（assets/media）

本目录只放**测试用**的短片段源（每段 ≤ 8 s），用途是截图取证与投影判读，不是产品内容。

## 1. 实拍素材（来自 PICO 官方视频样例）

| 文件 | 内容 | 来源 | 许可 / 使用范围 |
| --- | --- | --- | --- |
| `sample_180_sbs.mp4` | 2048x1024，**VR180 左右立体**（每只眼 1024x1024 等距柱状），8 s | 由 `https://lf-devtools.picoxr.com/obj/spatial-toolbox/examples/cave_4096x2048_sbs.mp4` 截取 `00:06–00:14`，缩放到 2048x1024 | **PICO 官方示例素材，仅限在 PICO 平台运行的产品内使用**（见 `.cursor/rules/asset-sourcing.mdc` §2） |
| `sample_180_mono.mp4` | 1024x1024，取上一份的左眼（180° 单眼等距柱状），8 s | 同上 | 同上 |
| `sample_flat_sbs.mp4` | 2048x1024，从上一份每只眼的中央 90°×90° 裁出并左右拼接（**真实视差**的平面 3D），8 s | 同上 | 同上 |

原片 `cave_4096x2048_sbs.mp4` 为 4096x2048 / 42.8 s / 23.976 fps / H.264 + AAC，
截取与转码命令（可复现）。先把原片下到被 gitignore 的暂存目录（43.5 MB，不入库）：

```powershell
New-Item -ItemType Directory -Force .tmp-assets | Out-Null
Invoke-WebRequest "https://lf-devtools.picoxr.com/obj/spatial-toolbox/examples/cave_4096x2048_sbs.mp4" `
  -OutFile .tmp-assets\cave_180_sbs_src.mp4
```

```powershell
$ff = python -c "import imageio_ffmpeg;print(imageio_ffmpeg.get_ffmpeg_exe())"
# 180° 左右立体
& $ff -y -ss 6 -t 8 -i cave_4096x2048_sbs.mp4 -vf "scale=2048:1024:flags=lanczos" -r 24 -c:v libx264 -crf 24 -preset veryfast -pix_fmt yuv420p -an -movflags +faststart sample_180_sbs.mp4
# 180° 单眼
& $ff -y -ss 6 -t 8 -i cave_4096x2048_sbs.mp4 -vf "crop=2048:2048:0:0,scale=1024:1024:flags=lanczos" -r 24 -c:v libx264 -crf 24 -preset veryfast -pix_fmt yuv420p -an -movflags +faststart sample_180_mono.mp4
# 平面 3D（每只眼取中央 1024x1024 后左右拼）
& $ff -y -ss 6 -t 8 -i cave_4096x2048_sbs.mp4 -filter_complex "[0:v]crop=1024:1024:512:512[l];[0:v]crop=1024:1024:2560:512[r];[l][r]hstack" -r 24 -c:v libx264 -crf 24 -preset veryfast -pix_fmt yuv420p -an -movflags +faststart sample_flat_sbs.mp4
```

## 2. 自建素材（无第三方版权）

| 文件 | 内容 | 生成方式 |
| --- | --- | --- |
| `sample_2d.mp4` | 1280x720，整幅测试图，**12 s**（实测 12.00 s / 24 fps / 846 kb/s） | `ffmpeg -f lavfi -i testsrc2=size=1280x720:rate=24` |
| `sample_tb.mp4` | 1280x720，上半 `testsrc2` / 下半 `smptebars`，6 s | `ffmpeg -f lavfi ... -filter_complex vstack` |
| `sample_360.mp4` | 2048x1024（2:1）等距柱状方位网格，6 s | Python + Pillow 逐帧绘制（经线 / 纬线 / FRONT·BACK·LEFT·RIGHT / 赤道移动红点），见下面的方向约定 |

> 全部六段都经 `ffmpeg -i` 探针核对过：`sample_180_mono` 1024×1024 / 8.00 s、`sample_180_sbs` 2048×1024 / 8.00 s、
> `sample_flat_sbs` 2048×1024 / 8.00 s、`sample_2d` 1280×720 / 12.00 s、`sample_tb` 1280×720 / 6.00 s、
> `sample_360` 2048×1024 / 6.00 s，全部 24 fps / H.264 / 无音轨。改片源后请重跑这条探针并更新本行。

### `sample_360.mp4` 的方向约定（判读用）

服务对象是 `media/PanoMesh.kt` 的 UV 定义：

| 纹理位置 | 画面上应该看到的 |
| --- | --- |
| `u = 0.5` | 玩家**正前方**（世界 −Z），写着 `FRONT` |
| `u = 0.25` | 玩家**左方**（世界 −X），写着 `LEFT` |
| `u = 0.75` | 玩家**右方**（世界 +X），写着 `RIGHT` |
| `u = 0 / 1` | 正后方接缝，写着 `BACK`（接缝两侧字应能拼上） |
| `v = 0` | 天顶，写着 `TOP` |
| `v = 0.5` | 赤道 = 地平线（深色带） |
| `v = 1` | 脚底，写着 `BOTTOM` |

每一帧还有一个沿赤道移动的红点：它不动 = 没在播；它往左跑 = 纹理 u 方向反了。

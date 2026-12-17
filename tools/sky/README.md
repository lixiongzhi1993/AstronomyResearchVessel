# `tools/sky`：把程序化银河渲染成窗外那张天球

窗外（穹顶 + 舷窗）用的底图是 **`app/src/main/assets/stars/home_galaxy_equirect_{2048,4096,8192}.jpg`**。
`bake_home_sky.py` 对齐无星积分图的朝向，在盘面坐标里生成云丝和尘带，再导出三档贴图。
离线工具需要 NumPy、Pillow 和 SciPy（`ndimage` 支持 `grid-wrap`）。应用运行时直接加载 JPEG。

## 两步链路

```
E:\pico\labs\pre_dev_sky_lab（子项目，渲染器）
   │  .\gradlew.bat -q run --args="render galaxy --width 4096 --seed 7 --ss 1 --no-stars --no-galaxies --exposure-mul 1.05"
   ▼
out\sky-galaxy-seed7-4096x2048.png        （2048×1024 或 4096×2048 的等距柱面 PNG）
   │  python tools/sky/bake_home_sky.py --source <上面那个 PNG> --reference tools/sky/reference/milkyway_equirect_2048.jpg
   ▼
app/src/main/assets/stars/home_galaxy_equirect_{2048,4096,8192}.jpg
```

## 为什么不能直接把渲染器的输出丢进 assets

渲染器的经度零点由它自己的约定决定，与换天前那张照片（ESO 全景）的经度零点无关。
直接替换会让整条银河带、银心方位**整体转一个说不清的角度** —— 画面里没有任何东西
对不上，日志也不会报错，属于最难查的一类问题（"换天之后星空转了个方向"）。

1. **估计朝向**。对两张图最亮的 3% 像素做 PCA 求带平面法向，以平滑后的亮度峰确定经度零点。固定法向符号，保持 seed 7 的原有方向。
2. **生成盘面细节**。先把银河带展平。沿经度和纬度分别以 3.7° 和 0.92° 的标准差提取弥散光包络，减弱横贯薄盘的亮柱。用固定种子的多尺度扰动、发光气体和尘埃吸收生成不规则明暗。距盘面 18° 至 30° 逐渐淡出，最亮的核球保留积分值。见 [BUG-0395](../../docs/bugs/BUG-0395-home-sky-cross.md)。
3. **按参考朝向重投影**。三档共享同一份盘面细节。采用双线性采样、经度 360° 环绕，按 2048 / 4096 / 8192 三档写 JPEG，质量 92。

`--check` 只做估计与残差报告，不写文件；写文件时会把「最亮残差 / 带平面残差 / 亮度分位 / 饱和度」打出来。

## 当前成品与重烘检查

2026-12-15 起，三个分辨率统一从同一张无星 4096 原图重投影。渲染器对不同选项使用同一文件名，请单独保存源图，核实日志为 `星系=0 星点=0`。HYG 几何星核与深空图集单独提供点源和星系。8192 档只为兼容原选择器，不会增加源图细节。

本轮无星 PNG 的 SHA-256 为 `e264665523653b001f16b6ab67275918c02895924dc2206ed34cd2979578d7ef`。
用 `inspect_star_content.py` 检查成品。2K 和 4K 均值为 0.0465，p97 为 0.234，p99.9 为 0.8416。局部亮点像素占比分别为 0.0026% 与 0.0011%。该指标用于筛查烘入的点源，无法测量镜片中的清晰度。下方曝光标定记录属于旧版。

重烘后运行 `python tools/sky/inspect_band_orientation.py --check` 和 `python tools/sky/test_home_sky.py`，检查朝向、三档接缝、交叉亮带、暗场与核球保护。下方 `inspect_band_centerline.py` 使用预研渲染器坐标，传入重投影前的 PNG。

## 曝光怎么定（不要靠试）

天图亮度几乎只由 `--exposure-mul` 决定（`SkyParameters.exposure = 0.10` 乘上去，再走 ACES + gamma）。
512 宽三档标定就能反解出想要的曝光，不用等 17 分钟的 4096：

| `--exposure-mul` | 输出 mean | 输出 p97 |
| --- | --- | --- |
| 2.0 | 0.0493 | 0.441 |
| 2.5 | 0.0544 | 0.501 |
| 3.0 | 0.0600 | 0.552 |

按 ACES 反解：对齐"均值 0.0345"要 **1.04**，对齐"p97 0.235"只要 **0.79**。
两者不重合，是因为新模型的亮部/均值比例变了（核心不再被压暗）。取哪个取决于要保什么：
**保整片天的观感 → 对齐均值**（2026-11-25 取 1.05）；只想让带看起来和以前一样亮 → 对齐 p97。

## 体检脚本（重烤前后都要跑）

| 脚本 | 量什么 | 判据 |
| --- | --- | --- |
| `inspect_band_centerline.py` | 把出图按**银道坐标**重采样（天球姿态由 `--tilt/--roll` 给，默认 32°/18°），主判据是每条银经 `|b| ≤ 0.5°` 的中位数 **/** `1.5° ≤ |b| ≤ 3.5°` 两肩的中位数；另给"中心线/峰值"作参考 | 中心/两肩中位数 ≥ 0.90；低于 0.90 的经度越少越好 |
| `inspect_star_content.py` | 平均亮度 / p97 / p99.9 / **点星像素比** | 用来确认"烤进去的是带 + 星点还是只烤带"，以及重烤前后亮度是否走样 |

```powershell
python tools\sky\inspect_band_centerline.py app\src\main\assets\stars\home_galaxy_equirect_2048.jpg
python tools\sky\inspect_star_content.py app\src\main\assets\stars\*.jpg
```

`inspect_band_centerline.py` 的两个口径必须记住：

- **沿银经取中位数**：星点是单像素脉冲，`max/min` 会被一颗星带偏
  （实测同一张图，含星点 0.08、关星点 0.92），所以脚本先沿银经取中位数再统计；
- **固定 `b = 0`**：带脊本身沿经度起伏 ±1–2°（翘曲 + 真实暗带偏移），
  "先找最亮的一行再往两边看"会把真实暗带误判成缺陷。

## 重烤记录

| 日期 | 改动 | 源图 | 亮度基线（2048） | 中线比值 | 结论 |
| --- | --- | --- | --- | --- | --- |
| 2026-11-13 | 首次接入（父工程渲染器） | `--ss ?` 未记 | mean 0.0347 / p97 0.235 | 含星点 **0.57**（未沿经度取中位数时 0.20） | 星河正中有暗槽（[BUG-0189](../../docs/bugs/BUG-0189-galaxy-band-centerline-dark-trench.md)） |
| 2026-11-25 | 尘埃中面波纹 + 内景不透明度口径 | `--width 4096 --seed 7 --ss 2 --exposure-mul 1.05`（1025.6 s） | mean **0.0334** / p97 **0.281** / p99.9 0.864 / 饱和 0% | 含星点 **1.008**（p10 0.893、低于 0.90 的经度 11.9%） | 暗槽不再连续；成品层仍残留局部尘埃横带 |

**2026-11-25 重烤时的坑：曝光口径不能直接照搬。**

父工程的渲染器迁移到本工程后，同一组参数的**整体亮度不同**：`--exposure-mul 8.0`、
`--width 1024/2048 --ss 1` 出图的 `p97` 是 **0.58–0.79**，而 2026-11-13 那版成品的 `p97` 是 **0.235**。
所以重烤不能只看"有没有暗纹"，必须先用 `inspect_star_content.py` 把
mean / p97 对齐到上表基线，否则"修一条暗纹"会顺带换掉整片天的亮度（原则 2 的回归）。

重烤后要同时更新：本文件的基线、`docs/bugs/BUG-0189` 的验证档位、
以及 `docs/changes/2026-11-25-galaxy-dust-corrugation.md` 的验证表。

## 尘埃模型的同步义务

预研工程 `pre_dev_sky_lab` 与本工程**各存一份** `GalaxyModel` / `GalaxyParameters`（同源代码）。
改尘埃（`dustScaleHeightKpc` / `dustTauPerKpc` / `dustCorrugationKpc` / 内景 `dustOpacityScale`）
必须**两边同时改**，否则"进去看到的带"与"外面看到的盘"会分叉 —— 那条分叉在画面上看不出来，
只会让下一次重烤的天球与游戏内的程序化天图不一致。

## 相关

- 决定与背景：[ADR-0019](../../docs/architecture/ADR-0019-star-map-as-universe.md)
- 改了什么的账：[2026-11-13 星图接入修改报告](../../docs/changes/2026-11-13-star-map-integration.md)
- 参考图的许可：`reference/SOURCE.md`（CC BY 4.0，ESO/S. Brunier，**不随包发布**）
- 旧的"从照片生成全景"工具：`tools/eso/build_milkyway_panorama.py`（已无调用方，留作历史）

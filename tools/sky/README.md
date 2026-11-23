# `tools/sky`：把程序化银河渲染成窗外那张天球

窗外（穹顶 + 舷窗）用的底图是 **`app/src/main/assets/stars/home_galaxy_equirect_{2048,4096,8192}.jpg`**。
它不是照片，也不是渲染器的直接输出 —— 中间隔着一次**朝向对齐 + 重投影**，
就是本目录的 `bake_home_sky.py` 干的事。

## 两步链路

```
E:\pico\labs\pre_dev_sky_lab（子项目，渲染器）
   │  .\gradlew.bat -q run --args="render galaxy --width 4096 --seed 7 --ss 2 --no-stars --no-galaxies --exposure-mul 8.0"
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

所以 `bake_home_sky.py` 做三件事：

1. **估计两边的朝向**：取最亮 3% 像素，PCA 出「带平面法向」，平滑后 argmax 出「最亮方向」。
2. **求一个旋转**：把源的最亮方向 / 法向转到参考的对应量上，构成正交基 `R`。
3. **重投影 + 三档导出**：对目标分辨率的每个像素反算原图坐标，双线性采样、经度 360° 环绕，
   再按 2048 / 4096 / 8192 三档写 JPEG（质量 92，暗部噪点会变成"满天脏点"，不能省）。

`--check` 只做估计与残差报告，不写文件；写文件时会把「最亮残差 / 带平面残差 / 亮度分位 / 饱和度」打出来。

## 曝光为什么是 8.0

程序化渲染的原始亮度比照片低（照片里有一层大气 / 黄道光造成的弥散底噪）。
`--exposure-mul 8.0` 是实测选出来的档：银河带脊（最亮 3%）落在 0.34 左右，
与换天前照片的 0.38 基本持平；饱和度（>0.98 的像素）为 0，细节不糊。
更高（12 以上）会把尘埃带压成一片灰雾，更低（6 以下）在穹顶上几乎看不出带。

## 渲染输出的坑：**同一个文件名被不同参数共用**

渲染器**不管参数是什么，都写 `out\sky-galaxy-seed7-4096x2048.png`**。所以：

- 上面链路里的"带 + 曝光 8.0、不要星点 / 星系"那一版，与不带任何 flag 的完整版
  （`render galaxy --width 4096 --seed 7`）**是同一个路径**；
- 谁后跑谁覆盖，**文件名不会告诉你现在是哪一版**。

2026-11-13 就撞上过一次：先跑完整版（日志 `星系=27 星点=419430 耗时=1157 s`），
随后为了单独看银河带又跑 `--no-stars --no-galaxies`（`星系=0 星点=0`），
两次都写同一个 PNG。**再照上面链路直接 `--source` 去烤，就会把"没有星点的带"烤进 assets**，
画面上只是"星星变少了"，没有任何报错。

**烘焙前先核对渲染日志里的三个数**（缺哪个都不对）：

| 要烤哪一版 | 日志判据 |
| --- | --- |
| 带 + 星点（当前 assets 的来源，`星系=27 星点=419430`） | `星系=27（贴片=… 光点=…） 星点=419430` |
| 只烤带（`--no-stars --no-galaxies`） | `星系=0 星点=0` |

当前 built assets（2026-11-13 03:06 烘焙）的亮度基线，供以后 A/B：
`home_galaxy_equirect_2048.jpg` 整幅灰度 **mean 0.035 / p97 0.235**。

## 相关

- 决定与背景：[ADR-0019](../../docs/architecture/ADR-0019-star-map-as-universe.md)
- 改了什么的账：[2026-11-13 星图接入修改报告](../../docs/changes/2026-11-13-star-map-integration.md)
- 参考图的许可：`reference/SOURCE.md`（CC BY 4.0，ESO/S. Brunier，**不随包发布**）
- 旧的"从照片生成全景"工具：`tools/eso/build_milkyway_panorama.py`（已无调用方，留作历史）

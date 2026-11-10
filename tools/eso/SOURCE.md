# 真实银河全景（asset 来源与许可）

本目录的 `milkyway_equirect_2048.jpg` **不是原创素材**，必须保留本文件并履行署名义务。

| 项 | 内容 |
| --- | --- |
| 文件 | `milkyway_equirect_2048.jpg`（2048×1024，赤道等距柱面） |
| 原始素材 | ESO 图片 `eso0932a` — *The Milky Way panorama* |
| 作者 | **Serge Brunier**（拍摄）／ ESO（发布） |
| 原始地址 | https://www.eso.org/public/images/eso0932a/ |
| 下载地址 | https://cdn.eso.org/images/large/eso0932a.jpg（6000×3000，8.2 MB） |
| 获取日期 | 2026-10-31 |
| 许可证 | **CC BY 4.0**（https://creativecommons.org/licenses/by/4.0/） |
| 署名要求 | 使用时须注明 "ESO/S. Brunier"；本项目在同一屏幕/说明处提供署名 |

## 加工说明（这是二次创作，仍需署名）

原始素材是**银道坐标**等距柱面；工程需要**赤道坐标**等距柱面，因此做了重投影：

1. 坐标系标定：`tools/eso/calibrate_panorama_frame.py`
   （星表密度图与照片亮度图互相关 + LMC / SMC / 银心三处地标校验）
   结论：横向银经递减，第 0 列 = 银经 182.6°，纵向银纬向上；
2. 重投影与降采样：`tools/eso/build_milkyway_panorama.py --width 2048`

重投影**不改动对方作品的实质内容**（不增删天体、不拼接别的图），只改变投影方式与分辨率。

## 复现命令

```powershell
# 1) 下载（HTML 页面会被 400 拦，直接取 CDN 图片可用）
python -c "import urllib.request; open(r'.tmp-shots\eso\eso0932a.jpg','wb').write(urllib.request.urlopen('https://cdn.eso.org/images/large/eso0932a.jpg',timeout=120).read())"
# 2) 标定（可选，参数已写入构建脚本）
python tools\eso\calibrate_panorama_frame.py
# 3) 生成 asset
python tools\eso\build_milkyway_panorama.py --width 2048
```

## 换分辨率时的注意

4096 宽在本工程有**实测内存风险**：程序化 4096×2048 贴图曾把进程 RSS 顶到 539 MB
并被模拟器 lowmemorykiller 杀掉（见 `StarPointMesh.kt` 头部注释）。
换更大尺寸前必须实测 RSS，不能只看"文件更清晰"。

# 星表来源与许可

## 数据

| 项 | 值 |
| --- | --- |
| 名称 | HYG Database v4.1 |
| 维护者 | David Nash（astronexus） |
| 原始地址 | https://github.com/astronexus/HYG-Database |
| 文件 | `hyg/CURRENT/hygdata_v41.csv`（33 932 548 字节，119 626 行） |
| 获取日期 | 2026-10-30 |
| 许可 | **CC BY-SA 4.0**（[原文](https://github.com/astronexus/HYG-Database/blob/main/LICENSE)） |
| 上游数据 | Hipparcos（ESA）、Yale Bright Star Catalogue（第 5 修订版）、Gliese 近星表 的合并 |

## 许可对本项目的含义

CC BY-SA 4.0 **允许商用**，但要求两件事：

1. **署名**：注明数据来自 HYG v4.1 及其上游星表
2. **相同方式共享**：由该数据"改编"出的作品需以 CC BY-SA 4.0 授权

本项目的处理方式：

- 由星表**生成的星空贴图**视为改编作品，按 CC BY-SA 4.0 释出；
  署名写在应用内（舷窗场景的致谢面板 / README）与本文件
- **项目代码不受影响**：代码不是 HYG 数据的改编作品，按项目自己的许可发布
- 裁剪后的 `star_catalog.bin` 同样按 CC BY-SA 4.0 释出

> 如果后续要求"整仓单一许可、不引入 SA 义务"，替代路径是改用
> Hipparcos 原始星表（ESA 公开数据）自行合并 —— 但需要自己做 cross-index，
> 成本远高于用 HYG。当前按 CC BY-SA 4.0 履行为准。

## 为什么不用其他星表

| 候选 | 结论 | 原因 |
| --- | --- | --- |
| Gaia DR3 | ❌ | 许可为 CC BY-NC 3.0 IGO，**NC = 不可商用**，在项目黑名单里 |
| Yale BSC5（VizieR V/50） | ⚠️ 备选 | 约 9 110 颗亮星，公有领域；但只有亮星，没有更暗的一档，且需自行补色指数 |
| Stellarium 默认星表 | ❌ | 项目本身是 GPL，星表随项目分发时许可不清晰 |
| 自建随机星空 | ❌ | 就是当前要替换掉的方案：分布不真实、没有可辨认的亮星 |

## 裁剪规则（可复现）

`tools/star-catalog/build_star_catalog.ps1` 做三件事：

1. **排除太阳**：HYG 第 0 行是 `Sol`（视星等 −26.7）。不剔除会在
   RA 0h / Dec 0° 画出一颗盖住整片天区的大光斑 —— 这是本项目已经踩过的坑。
2. **按星等筛选**：保留 `mag ≤ 6.5`。这是人眼在理想暗空下（波特尔 1 级）
   的极限星等，全天约 8 900 颗；实测筛出 **8 920 颗**，与天文常识吻合。
3. **同时排除 mag < −1.6**：全天最亮恒星是天狼星（−1.46），比它更亮的只可能是
   太阳系天体或数据错误，一律不收。

产出 `app/src/main/assets/stars/star_catalog.bin`：**80 290 字节（78.4 KB）**，
格式见 [`star-catalog.md`](star-catalog.md)（`STC2`：每颗星 9 字节，含距离与光谱型）。

## 更新方式

```powershell
# 1) 下载原始 CSV（约 34 MB，不放进仓库）
Invoke-WebRequest `
  -Uri "https://raw.githubusercontent.com/astronexus/HYG-Database/main/hyg/CURRENT/hygdata_v41.csv" `
  -OutFile "E:\SpaceTraveler\build\hyg_v41.csv" -UseBasicParsing

# 2) 重新生成资产
powershell -ExecutionPolicy Bypass -File tools\star-catalog\build_star_catalog.ps1
```

`build/hyg_v41.csv` 在 `build/` 下，不进版本库；只有 78 KB 的二进制资产入库。

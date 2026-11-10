---
name: sky-cubemap-export
description: >-
  把天球配方导出为 6 面立方体贴图（±X / ±Y / ±Z），并做"接缝与朝向"自检。
  在给运行时准备 cube map 采样、或核对等距圆柱图与立方体贴图是否一致时使用。
---

# 立方体贴图导出

## 为什么需要它

父项目现在按球面 UV 采样天球；一旦改用 cube map（更均匀的角分辨率、更容易做 mip），
就必须保证**同一个方向**在两种表示里颜色一致。本技能负责导出与自检。

## 导出

```powershell
.\gradlew.bat -p . run --args="cubemap --face 512 --seed 7 --mode galaxy"
```

产物：

```
out/cubemap-galaxy-seed7-posX.png
out/cubemap-galaxy-seed7-negX.png
out/cubemap-galaxy-seed7-posY.png
out/cubemap-galaxy-seed7-negY.png
out/cubemap-galaxy-seed7-posZ.png
out/cubemap-galaxy-seed7-negZ.png
out/metrics-cubemap-galaxy-seed7-512.md
```

## 自检三件事

### 1. 面朝向

| 面 | 视线方向 | 图像中心应指向 |
| --- | --- | --- |
| `posX` | +X | 赤经 90° 方向 |
| `negX` | −X | 赤经 270° 方向 |
| `posY` | +Y | 天顶 |
| `negY` | −Y | 天底 |
| `posZ` | +Z | 赤经 0° 方向 |
| `negZ` | −Z | 赤经 180° 方向 |

判据：把 `posZ` 的中心像素与 `render galaxy` equirect 图在 `u = 0.5, v = 0.5` 附近的颜色比对，
应当接近（同一方向）。数值比较容差见单测 `SkyDirectionTest`。

### 2. 接缝

相邻面共享一条边。检查方式：对 `posX` 的右列与 `negZ` 的左列（或按你的方向约定）
逐像素求差，应只差在采样抖动上，**不能出现整条亮线 / 黑线**。

> 如果出现接缝，优先怀疑"面基向量与主方向不匹配"，而不是噪声参数。

### 3. 亮度一致性

六面的平均亮度应在同一量级（除非画面里正好有一片亮星云）。
某面明显偏亮 / 偏暗 ⇒ 方向映射的 y 轴向反了，或者面顺序对应的轴不对。

## 记录

写 `docs/findings/YYYY-MM-DD-cubemap-<主题>.md`：面尺寸、seed、三件自检的结论、
以及"和 equirect 图的比对方式"。

## 不要做

- ❌ 只导出不比对（朝向错了在单面上看不出来）
- ❌ 用 cubemap 的六面拼图去判断"天球好不好看"（先看 equirect 母图）
- ❌ 把 cubemap 当最终交付 —— 它只是运行时的一种采样形式

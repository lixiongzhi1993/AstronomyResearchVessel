---
name: sky-backdrop-sweep
description: >-
  星系 / 星系团天球背景的一轮迭代闭环：定目标（带纹 / 尘埃 / 星云 / 星场 / 成员星系）→
  改配方参数 → 离屏渲染 equirect 图 → 看指标与局部裁切 → 写 docs/findings 记录。
  在调整天球背景观感、做多 seed 稳定性检查时使用。
---

# 天球背景迭代

> 前置：[`sky-art-first.mdc`](../../rules/sky-art-first.mdc) ·
> [`sky-observable-truth.mdc`](../../rules/sky-observable-truth.mdc)

## 0. 先列清楚"这张天球里有什么"

改之前先写下当前分层与顺序（见 [README](../../README.md) §4）。
**层的顺序本身就是设计**：尘埃要吸收星光，团内弥漫光要在成员之下。

## 1. 一次只改一层

| 目标 | 动 | 别同时动 |
| --- | --- | --- |
| 银河带更"厚" | `bandWidthDegrees` / `bandFalloff` | 星场密度 |
| 旋臂更明显 | `armCount` / `armTightness` / `armContrast` | 尘埃 |
| 更有"深空感" | `starDensity` / `starBrightness` / 背景亮度 | 带纹参数 |
| 色彩更丰富 | `nebulaStrength` / `nebulaPalette` | 星点色温 |
| 尘埃更明显 | `dustStrength` / `dustScale` | 带纹宽度 |

## 2. 出图

```powershell
.\gradlew.bat -p . run --args="render galaxy --width 2048 --seed 7"
```

产物 `out/sky-galaxy-seed7-2048x1024.png` + 指标 md。

## 3. 看整图 + 看局部

整图判断**大结构**（带的位置、走向、明暗节奏）；局部判断**细节**（星点是否像方块、
尘埃是否成丝、星云是否有块状感）。

局部裁切用任意看图工具截取，或：

```powershell
python tools\...  # 本子项目没有内置裁切；用系统看图工具即可
```

> 不要只看缩略图：星点质量在缩略图上必然看不出来。

## 4. 稳定性

```powershell
.\gradlew.bat -p . run --args="sweep --count 6 --width 1024 --mode galaxy"
```

6 个 seed 应当"同一族天球"：带纹位置不同、但都有带、都有尘埃、星密度同量级。
如果某个 seed 完全没带 —— 说明参数对噪声分布太敏感，是结构问题，不是运气。

## 5. 记录

`docs/findings/YYYY-MM-DD-sky-<主题>.md`：

```markdown
## 这一轮
- 改了什么：bandWidthDegrees 12° → 16°；dustStrength 0.45 → 0.6
- 图：out/sky-galaxy-seed7-2048x1024.png
- 指标：平均亮度 0.008 → 0.010；对比度 0.021 → 0.028
- 观感：带更厚，尘埃切过亮带更明显；边缘出现生硬截断（下一步加 falloff）
- 未验证：4K 母图（本轮 2048）
```

## 6. 什么时候可以交给父项目

1. 配方一页纸写清，每个参数有物理含义；
2. 6 个 seed 稳定；
3. 有 2048 母图 + cubemap 六面；
4. 有明确的**降级顺序**（P0 星场 + 带 → P1 尘埃 → P2 星云细节 → P3 成员星系细节）。

## 不要做

- ❌ 只调亮度不看结构（"深空感"来自低亮度 + 高对比，不是整体调暗）
- ❌ 用不同 seed 做 A/B
- ❌ 在缩略图上判断星点质量
- ❌ 把 4096 母图当性能基线

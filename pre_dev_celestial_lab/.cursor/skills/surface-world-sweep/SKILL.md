---
name: surface-world-sweep
description: >-
  天体表面世界的一轮迭代闭环：高程 / 侵蚀 / 生物群系 / 近地面大气，先出俯视地形图，
  再出地平线视图，用指标 + 对比图判断。在调整地表地貌、配色、天空与雾时使用。
---

# 地表世界迭代

> 前置：[`art-first-quality-gate.mdc`](../../rules/art-first-quality-gate.mdc) ·
> [`deterministic-generation.mdc`](../../rules/deterministic-generation.mdc)

## 为什么要两种视图

| 视图 | 能发现的问题 | 发现不了 |
| --- | --- | --- |
| `map`（俯视） | 大陆形状、山脉走向、海岸线、生物群系分布 | 站在地面上的观感、天空、雾 |
| `horizon`（近地面） | 地形起伏的体量、天空渐变、雾的层次、日照角度 | 大尺度地貌走向 |

**两种都出**，否则会做出"俯视很好、走进去像平地"的地表。

## 步骤

### 1. 先出俯视图，定大结构

```powershell
.\gradlew.bat -p . run --args="render surface --size 1024 --seed 7 --view map"
```

看三件事：

1. **大陆/海洋比例**是否落在预期区间（默认目标：陆地 35–45%）
2. **山脉是否成链**（不是均匀噪点）
3. **气候带**（纬度 + 湿度）是否让生物群系有"地图感"

### 2. 再出地平线视图，验近地面

```powershell
.\gradlew.bat -p . run --args="render surface --size 1024 --seed 7 --view horizon"
```

看三件事：

1. 地平线是否**压在正确的高度**（相机高度 ≈ 人眼 1.7 m 的比例）
2. **雾**是否随距离变淡（近处清晰、远处发白），而不是一层灰膜
3. 天空渐变是否与太阳方位一致（太阳在哪边，天光就偏向哪边）

### 3. 双 seed 稳定性

```powershell
.\gradlew.bat -p . run --args="render surface --size 768 --seed 11 --view horizon"
```

同一个 seed 好看不算数；至少两个 seed 都要成立。

### 4. 记录

`docs/findings/YYYY-MM-DD-surface-<主题>.md`：

```markdown
## 结构
- 陆地占比：41%（目标 35–45%）
- 山脉：沿两条主脊分布，长度约 0.6 / 0.35 屏宽

## 近地面
- 相机高度 1.7 m（归一化后 0.0017）
- 雾：能见度约 2.5 km，地平线处亮度 +18%
- 问题：远山边缘有硬切（高度场步进太粗）—— 下一步加线性插值
```

## 参数改动的最小粒度

| 想改 | 动 | 别同时动 |
| --- | --- | --- |
| 地形更险峻 | `ridgeStrength` / `erosionIterations` | 生物群系颜色 |
| 海岸线更碎 | `coastWarp` | 相机高度 |
| 更干旱 | `moistureScale` / 沙漠阈值 | 太阳角度 |
| 雾更厚 | `fogDensity` | 地形高度 |

## 不要做

- ❌ 只出 `map` 就判断"地表好看"
- ❌ 用雾把地形问题盖住（雾是氛围，不是遮瑕）
- ❌ 改相机高度来"让画面好看" —— 相机高度是物理量（人眼 1.7 m 的比例），不是构图工具
- ❌ 把地平线图的天空当成独立背景层调（它必须由同一套大气参数驱动）

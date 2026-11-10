---
name: celestial-look-sweep
description: >-
  天体外观的一轮迭代闭环：选目标 → 改外观配方参数 → 离屏渲染 → 看客观指标与缩略拼图 →
  写进 docs/findings 对比记录。在调整行星颜色、大陆、云层、大气、气态带纹时使用。
---

# 天体外观迭代

> 前置：[`art-first-quality-gate.mdc`](../../rules/art-first-quality-gate.mdc) ·
> [`deterministic-generation.mdc`](../../rules/deterministic-generation.mdc)

## 0. 准备：先确认基线

```powershell
.\gradlew.bat -p . test
```

单测里有一条"同 seed 同像素"的锁。**它红了先修锁**，不要带着不确定的基线调美术。

## 1. 选一个明确的目标

一次只改一个维度，例如：

| 目标 | 该动的参数 | 不该动的 |
| --- | --- | --- |
| "大陆更像板块" | `continentWarp` / `ridgeStrength` / 八度 | 光照方向、大气 |
| "气态行星有急流" | `bandFrequency` / `bandTurbulence` | 球的半径、相机 |
| "大气更厚" | `atmosphere.strength` / `rimPower` | 地表配色 |
| "冰更通透" | `subsurfaceStrength` / 冰的色相 | 云层覆盖率 |

> 改两个以上维度，就无法判断是哪个参数起作用 —— 那等于重新猜。

## 2. 出图（同 seed、同分辨率，才好对比）

```powershell
.\gradlew.bat -p . run --args="render planet --size 1024 --seed 7 --preset earthlike"
```

产物：

- `out/planet-earthlike-seed7-1024.png`
- `out/metrics-planet-earthlike-seed7-1024.md`

## 3. 看指标，不只看图

| 指标 | 该怎么用 |
| --- | --- |
| 平均亮度 | 太暗（< 0.10）细节看不见；太亮（> 0.45）发灰 |
| 对比度（亮度标准差） | 低 = 平；但高不等于好（可能只剩噪声） |
| 饱和像素比 | 判断有没有"死白 / 死黑"区域 |
| 色域覆盖（色相直方图非空桶数） | 太单一 = 塑料感；过多 = 脏 |

指标只用来**发现异常**；"好不好看"仍然是人眼 + 同参数对比图。

## 4. 稳定性检查（改完参数后至少跑一次）

```powershell
.\gradlew.bat -p . run --args="sweep --count 8 --size 512 --preset earthlike"
```

看 8 个 seed 是不是都能出"同一族"的天体。**只在 seed 7 上好看 = 过拟合**。

## 5. 记录

写 `docs/findings/YYYY-MM-DD-<主题>.md`：

```markdown
## 这一轮
- 改了什么（参数名：旧值 → 新值）
- 出图：out/…png（同 seed 7 / 1024）
- 指标：平均亮度 0.21 → 0.24；对比度 0.08 → 0.09
- 观感：大陆边界更硬，但海岸线变得锯齿 —— 下一步考虑 coastWarp
- 未验证：8-seed sweep 还没跑（下一步）
```

## 6. 什么时候算"可以交给父项目"

不是"我觉得好看"，而是：

1. 参数表稳定（一页纸能写清，且每个参数有物理含义）
2. 8 个 seed 都成立
3. 有明确的**降级顺序**（集成时先砍什么）
4. `docs/decisions/` 里有一条 ADR 说明"为什么是这套公式"

## 不要做

- ❌ 一次改 5 个参数然后说"效果好多了"
- ❌ 用不同 seed 对比 A/B（那是在比两个不同的行星）
- ❌ 只看缩略图 —— 细节问题（锯齿、条带、噪声块）必须 1:1 看
- ❌ 用 512 出图后放大到 4K 交付

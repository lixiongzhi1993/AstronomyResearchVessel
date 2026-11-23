# 修改报告：云块按视距填实（实心云核），近景逐位不变

- 日期：2026-11-21
- 触发：用户反馈（「外部观察视角下云的效果很差」「云块像积云而不是糊斑」）
- 影响面：设计 · 代码（`surface`：`CloudField.kt`、`planetSurfaceLite.glsl`、`planetSurface.glsl`、`CloudFieldParityTest.kt`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计修正（云的浓淡语义） | 中层侵蚀是纯乘法 `density × κ`，`κ ∈ [0.30, 1.00]` ⇒ **云顶峰值被永久封顶** | 侵蚀改成"只削边、不封顶"，并按**足迹**分档：近景 `fill = 0`（逐位等于旧式），轨道 `fill = 1`（`density = 1` 处恒为 1） | 2026-11-21 实测：3 000 km 实心（>0.95）仅 2.6%，中间 40.9% |
| 2 | 新增常量 | — | `CORE_FILL_RAMP_NEAR_M = 800.0`、`CORE_FILL_RAMP_FULL_M = 4_000.0`（GLSL 侧 `PS_CLOUD_CORE_FILL_NEAR_M/FULL_M`） | 800 m 以下体积步进仍有 ≥ 3 层采样，够叠出不透明度 |
| 3 | 新增纯函数 | — | `CloudField.coreFill(footprintM)` + GLSL `psCloudCoreFill(footprintM)`（逐字同构） | 与 `presenceWeight` / `particleWeight` 同一个"按视距分档"的纪律 |
| 4 | 新增回归锁 | 只有近景足迹的密度/包络判据 | `实心云核权重近景为零轨道满档`（曲线）+ `轨道足迹上出现实心云核且云量不变`（实心 > 15%、晴空 ±3 pp）+ 两组常量镜像锁 | [BUG-0166](../bugs/BUG-0166-cloud-cores-never-saturate-at-orbit.md) |

## 2. 每条变更的展开

### 2.1 云顶不再被侵蚀封顶（按足迹分档）

**原来的设计**（`CloudField.shapeDensity`，与两份 GLSL 同构）：

```kotlin
val erosion = CLUSTER_EROSION_MIN + CLUSTER_EROSION_GAIN * smoothstep(LOW, HIGH, cluster)
density *= 1.0 + (erosion - 1.0) * clusterWeight   // 0.30–1.00 的纯乘法
```

这条乘子是 [BUG-0136](../bugs/BUG-0136-cloud-detail-flattened-by-erosion-floor.md) 的修复产物：
把下限从 0.775 压到 0.30，"把云系撕出缝隙"。但它**同时**削掉了云顶 —— 当时只在近景
（145–2 311 m 足迹）验证，那里体积步进沿射线累积多层，峰值被封顶不明显。

**新的设计**：

```kotlin
val blend = 1.0 + (erosion - 1.0) * clusterWeight          // 仍是 0.30–1.00
density *= blend + (1.0 - blend) * density * coreFill(footprintM)
```

- `coreFill = 0`（足迹 ≤ 800 m）：`density × blend` —— **逐位等于旧式**。
- `coreFill = 1`（足迹 ≥ 4 000 m）：`density × (blend + (1−blend) × density)` —— `density = 1` 处恒为 1，
  薄处照旧被压下去（"只削边"）。
- 中间是 smoothstep 过渡。

**为什么改**：轨道视距下一片云在屏幕上只剩几个像素，射线只穿 1–2 个采样，
**单层密度就是那个像素的不透明度**。峰值 0.6 画出来是掺了洋面颜色的灰白，永远白不起来 ——
用户说的"糊斑"。实测（3 000 km，足迹 18 482 m）：

| 指标 | 改前 | 改后 |
| --- | --- | --- |
| 实心（> 0.95） | 2.6% | **30.0%** |
| 中间（0.05–0.95） | 40.9% | 13.7% |
| 晴空（< 0.05） | 56.5% | 56.4% |
| 均值 | 0.217 | 0.363 |

**影响**：`surface` 模块的云浓淡链；`CloudWarpMeasure` 的基线数字；
两份 GLSL 与 `.mat` 需重新烘（缓存键不含 GLSL 内容，见 [BUG-0135](../bugs/BUG-0135-t2-porthole-white-wash-stale-shader-bundle.md)）。

**没覆盖的**：

- 真机九段版着色器（`planetSurface.glsl`）已镜像同一份函数，但**真机画面未验证**。
- 2 311 m 档从 1.7% 抬到 2.1%（`fill ≈ 0.20`），低空"云顶是否过硬"未复核。
- 77 802 m 档实心比例改前改后都是 30.8%（约束不在这一条），未继续追。

### 2.2 被否决的方案（留档，避免下次再试）

**"按足迹拉包络对比度"**（`env' = threshold + (env − threshold) × 1.8`）：

- 实测只把实心从 2.6% 抬到 **3.0%**，同时把 77 km 档的"整片发白"从 30.8% 抬到 **38.1%**
  —— 方向正确但力度错位，且把更远的一档推向 [BUG-0135](../bugs/BUG-0135-t2-porthole-white-wash-stale-shader-bundle.md) 的形状。
- 结论：瓶颈在**乘法链**（侵蚀封顶），不在阈值位置。已整段撤回，未留死代码。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/bugs/BUG-0166-cloud-cores-never-saturate-at-orbit.md` | 新建：现象 / 根因 / 修复 / 判据 / 教训 |
| `docs/bugs/README.md` | 症状表 + 索引表各补一行（BUG-0166） |
| `docs/changes/README.md` | 本报告一行索引 |
| `docs/changes/2026-11-21-planet-limb-halo.md` | 不改（光晕是另一条独立变更） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `CloudWarpMeasure`（18 482 m） | 实心 2.6% → 30.0%，晴空 56.5% → 56.4% | `模拟器已验证`（JVM 纯函数） |
| `CloudWarpMeasure`（145 / 1 081 m） | 1.4% / 1.4%，与改前逐位相同 | `模拟器已验证`（JVM 纯函数） |
| 全量单测 | 2 865 例 0 失败（含 BUG-0135 / BUG-0136 的全部旧锁） | `模拟器已验证`（JVM） |
| 打包 | 清 `MaterialCache` 后重烘，新 `.mat` 含 `psCloudCoreFill` 符号 | `模拟器已验证` |
| 模拟器截图 | 盘面 p50 125 → 157、> 200 占比 15.9% → 22.2%（**非受控 A/B**） | `模拟器已验证（数值）` |
| 真机 | 未跑 | `未验证` |

## 5. 未决问题

1. **人眼判据没有**：实心 30% 是不是"太硬"、云缝还看不看得见，只有静态截图，需要人在模拟器/真机上走一圈。
2. **低空是否过硬**：`CORE_FILL_RAMP_NEAR_M = 800 m` 是工程倒推值（不是实测最优拐点）。
   若真机低空云顶过硬，先抬到 2 000 m，再复核 2 311 m 档。
3. **截图 A/B 的纪律**：本轮改前那张帧的 2D 首页面板没收起，全帧亮度差 7 pp，
   不能作为"云变白"的证据；下次取证必须在同一场景状态下成对截。

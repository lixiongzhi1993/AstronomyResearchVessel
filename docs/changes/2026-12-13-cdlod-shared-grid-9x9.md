# 修改报告：CDLOD 共享网格从 17×17 降到 9×9（D2 网格密度按真机帧时拍板）

- 日期：2026-12-13
- 触发：自查发现（真机实测 CDLOD 顶点 ALU 饱和到 99.2%，19.3 fps，需降密度；执行 v3 §8 D2 已预留的「按帧时降密度」口径）
- 影响面：设计 · 代码（`surface/cdlod/` + `editor-asset/…/cdlodVertex.glsl`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来（v3 方案稿 D2） | 现在（实施后） | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计拍板 | 共享网格密度 A. 33×33 · B. 25×25 · C. 17×17，**A 起步**按帧时降 B/C | **9×9（81 顶点，8×8 格）**，一步到位 | 真机 17×17 时 GPU 99.2% / 19.3 fps；9×9 后 GPU 87.5% / 22.3 fps，且顶点 ALU 已不是主瓶颈 |

## 2. 每条变更的展开

### 2.1 共享网格密度降到 9×9

- **原来的设计**：v3 §8 D2「A 33×33（1089 顶点）起步，按 V 的帧时降 B/C（17×17 = 289）」。
  实际实施从 33×33 起步、上一轮已降到 17×17（289 顶点）。
- **新的设计**：**9×9（81 顶点，8×8 格）**。`RESOLUTION = 9`、`QUADS = 8`（2 的幂，保证奇偶顶点退化干净）。
- **为什么改**：真机实测（PICO 4 Ultra，Wi-Fi）17×17 时坡面法线每顶点 3 次 12 段 `cdHeight` 差分，
  367 实例 ≈ 10.6 万顶点 × 3 = 31.8 万次 12 段噪声，Adreno GPU ALU 饱和到 **99.2%**、**19.3 fps**。
  降到 9×9 后顶点数降 72%（→ 2.97 万），顶点间距 2.4 m → 4.8 m，`CdlodBandBudget.maxBand` 按奈奎斯特
  自动收紧一档（L18 从 band 10 收到 band 9）。实测 GPU **87.5%**、**22.3 fps**（+15%）。
- **为什么只提升 15%**：顶点 ALU 不再是主瓶颈。剩下的 87.5% 大头在片元阶段（火星大气穹全屏着色 +
  地表微法线逐像素 + Lambert）与 367 个远处实例仍逐实例算 morph/法线差分。这部分留待下一轮。
- **影响**：`CdlodSharedGrid.kt`（`RESOLUTION`/`QUADS`/`VERTEX_COUNT`/`TRIANGLE_COUNT`）、
  `cdlodVertex.glsl`（`round(position.x * 8.0 + 4.0)`、`u0 + 8·step`、中心 `u0 + 4·step`）、
  `CdlodBandBudget.kt`（QUADS_PER_EDGE 引用与注释）、`CdlodInstanceStreamer.kt`（`step = 2/2^level/8`）、
  `CdlodNodeSelector.kt`（顶点间距注释）、`CdlodSurfaceRig.kt`（共享网格注释）；
  测试 `CdlodSharedGridTest`（81 顶点 / 128 三角）、`CdlodInstanceStreamerTest`（`u0+8·step` 位对位）、
  `CdlodBandBudgetTest`（L18 maxBand 10→9）。
- **没覆盖的**：9×9 是否是最优密度（更小会丢近场几何细节、更大会回 ALU 瓶颈）未做扫值；
  片元阶段与实例数的瓶颈优化（真正把帧率推向 45 fps 的那一刀）留待下一轮。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/seamless-landing-v3-continuous-cdlod.md` | §3.2/§3.3 的「33×33 共享网格」改为 9×9；§8 D2 选项表补「最终拍板 9×9」 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 单测 `surface.cdlod.*` | 49 例 0 失败（网格 81 顶点 / 128 三角、`u0+8·step` 位对位、maxBand 奈奎斯特重算一致） | `模拟器已验证`（JVM） |
| 真机 `res` 读数（火星 200 m，沉浸模式） | 17×17：GPU 99.2% / 19.3 fps → 9×9：GPU 87.5% / 22.3 fps | `真机已验证` |

## 5. 未决问题

- 9×9 未做密度扫值（是否 9 就是最优）；片元与实例数瓶颈未动；22.3 fps 距 45 fps 目标仍差一倍。
- 真机截图（`surface cdlod rig on` + 沉浸模式）在 9×9 下的近场几何观感未做像素级 A/B。

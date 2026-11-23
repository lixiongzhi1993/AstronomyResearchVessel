# BUG-0177：GPU 地貌用的 64 位种子两半对调，画出来的坑与撞得到的坑不是同一处

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-23 |
| 最后更新 | 2026-11-23（当日修复：`seedLo` / `seedHi` 拼法改成 `seed0` 最高 16 位） |
| 状态 | 已修复 · 待真机（着色器在模拟器跑通；坑位逐点同源靠 JVM 锁与文本镜像） |
| 复现次数 | 1（AI 在 `P2-B5b` 移植地貌公式时自查发现） |
| 影响模块 | `surface`（`planetSurface.glsl` 的 `psLf*` 地貌块） |
| 回归锁 | [`PlanetSurfaceLandformParityTest`](../../app/src/test/java/com/spacetraveler/surface/gpu/PlanetSurfaceLandformParityTest.kt)（种子拼法 / 常量 / 槽位三项逐字比对） |
| 相关文档 | [`changes/2026-11-23-gpu-procedural-landforms.md`](../changes/2026-11-23-gpu-procedural-landforms.md) · [`design/landing-and-terrain.md`](../design/landing-and-terrain.md) §5.2.7 |

## 1. 现象（关键词优先，写用户原话）

> **来源**：AI 把 CPU 的 `TerrainLandform` 公式搬进 `planetSurface.glsl` 后，
> 用「坑在哪」做同源判据，发现 GPU 侧算出的坑心与 CPU 侧对不上。

| 关键词 | 说明 |
| --- | --- |
| `seedHi` / `seedLo` / `seed0` / `seed3` / 16 位字 | 拼 64 位种子的四个端口 |
| `seedWords` | Kotlin 侧同一条拼法（`PlanetSurfaceRecipe.seedWords`） |
| `psLfMixCell` / `CRATER_SALT_LARGE` | 地貌块里用种子的第一层 |
| 画出来的坑与撞到的坑不是一处 | 症状形态（视觉与碰撞不同源） |

**可观察的行为**：

- GPU 窗面画出的陨石坑 / 火山锥位置，与 CPU 高度场（网格 / 碰撞 / 地平线）给的坑位不同；
- 同一个 `(天体, 纬度, 经度)` 上，`debug 29`（地貌体检档）的亮暗分布与 `TerrainLandform.survey()`
  统计出的覆盖 / 峰 / 谷不是同一套。

**不成立的行为**（排除误解）：

- 不是噪声函数本身不同：`psLfNoise01` / `psLfMixCell` 与 Kotlin 逐位同式，单独喂同一个
  `uvec2` 时输出一致；
- 不是浮点精度：64 位种子是整数，对调两半后差的是**整整 2³²**，不是舍入；
- 不是槽位顺序错：五个槽 (大坑 / 中坑 / 峡谷 / 火山 / 沙丘) 各自进对了端口。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`planetSurface.glsl` 走 `spatialbundle` 编进真实材质）+ JVM（`PlanetSurfaceLandformParityTest` 文本比对的静态判据） |
| 前置 | 干旱档天体（火星）在 T2，GPU 窗面接管；地貌配方含大坑 / 中坑 |
| 步骤 | 1. `land 300000 3`；2. `surface gpu debug 29`；3. 对比 CPU `TerrainLandformField.survey()` 的坑覆盖与窗内亮暗分布 |
| 触发概率 | 必现（只要种子非同零） |

## 3. 根因

**一句话**：GLSL 主函数把四个 16 位段拼成 `uvec2(hi, lo)` 时写成了
`hi = (seed1 << 16) | seed0`、`lo = (seed3 << 16) | seed2`，
而 Kotlin 的 `seedWords` 是 `seed0` **最高** 16 位 ⇒ 同一个天体在两侧拿到两个不同的 64 位种子。

- 根因 A（路径：`planetSurface.glsl:planetSurface`）：入口处的 `seedLo` / `seedHi` 拼法对调。
  地貌块的每一次 `psLfMixCell(seed xor salt)` 都从这枚种子上开始分叉，所以**整片坑位整体平移**。
- 与 `shapeSeed` 无关：`shapeSeed` 只喂 15 段 fBm（模拟器版本就不与 CPU 同源），
  地貌种子必须**完整 64 位**且拼法与 CPU 一致 —— 这两件事在同一个函数里，很容易顺手复用错的那个。

**为什么以前没发现**：地貌块是本轮新增的，还没有"视觉 vs 碰撞"的同源判据；
`debug 29` 只画地貌偏移，不画"这个坑是不是 CPU 那个坑"，所以画面看着正常。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 拼法改成 `seedHi = (seed0 << 16) \| seed1`、`seedLo = (seed2 << 16) \| seed3`，与 `PlanetSurfaceRecipe.seedWords` 一致 | `editor-asset/.../Assets/planetSurface.glsl` |
| 2 | 模拟器版 `planetSurfaceLite.glsl` 的 `landformSeed` 用**同一拼法**并写明"高度场可以不求同源，坑位必须同源" | `editor-asset/.../Assets/planetSurfaceLite.glsl` |
| 3 | 把「种子拼法」写进镜像锁测试：两份着色器的地貌块逐字节相同，且常量 / 盐 / 槽位与 Kotlin 逐项相等 | `PlanetSurfaceLandformParityTest` |

**不变式**：

> 对任意天体，GPU 侧 `psLf*` 拿到的 64 位种子必须等于
> `seedWords(seed0, seed1, seed2, seed3)` 拼出的那个数（`seed0` 最高 16 位）。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `PlanetSurfaceLandformParityTest`（镜像锁 + 34 个常量 + 3 个盐 + 槽位顺序 + 端口号） | 全绿 | `JVM 已验证` |
| `PlanetSurfaceLandformPortsTest`（槽位映射 / 溢出 / 未知盐） | 全绿 | `JVM 已验证` |
| 模拟器 `surface gpu debug 29`（火星 300 km） | 地貌体检档出图：`0.5` 平地基线 + 亮暗起伏（窗内矩形均值 ≈ 134/255，p5 = 34、p95 = 159），说明 `psLf*` 真的在跑 | `模拟器已验证`（着色器生效） |
| 坑位与 CPU 逐点同源 | **未**用像素级判据取证（GPU 侧没有把种子回读出来的档位）；靠文本锁 + 常量逐项相等保证 | `未验证` |

**未验证的部分**：

- 真机（GPU 版着色器只在模拟器上跑过）；
- 像素级"同一个坑"的对拍（需要一条把 `landformSeed` 或坑心坐标输出成颜色的调试档，本次没做）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.surface.gpu.PlanetSurfaceLandformParityTest"
```

人工 / 日志判据（无法 JVM 化时）：

- 模拟器 `surface gpu debug 29`：窗内应是 `0.5` 灰底 + 亮暗起伏，不是整窗恒灰；
- 两个 `planetSurface*.glsl` 的地貌块 `md5` 必须相同（测试已锁）。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"拼 64 位"这类代码只有在两侧都写成同一句注释时才靠得住**：四个 `float` 端口没有类型约束，
   对调两半照样编译、照样出图，只是换了个世界。
2. **同一个函数里同时存在两个种子（`shapeSeed` 32 位混合值 / `landformSeed` 64 位同源）时，
   必须把"哪一个要求同源"写在变量声明旁边**，否则下一次改动一定复用错的那个。
3. 视觉验收看不出这一类错误：`debug 29` 只证明"地貌在画"，不证明"画的是 CPU 那一片"。

**如果只能留一句**：种子不是"随便拼一个数"，坑位同源是硬约束，拼法必须与 Kotlin 逐字相同。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-23 | 模拟器 + JVM | `P2-B5b` 移植地貌公式 | —（首次） | — |

## 9. 未决 / 边界

- 没有像素级坑位对拍档位；要做的话建议加 `debug 30`：把 `landformSeed` 的低/高 32 位各映射成
  R/G 通道，与 Kotlin 侧同一个数对拍（本次不在范围内）。
- 真机版 `planetSurface.glsl` 的 15 段 fBm 仍不与 CPU 同源（模拟器版 3 段），那是既定取舍；
  只有地貌块要求逐点同源。

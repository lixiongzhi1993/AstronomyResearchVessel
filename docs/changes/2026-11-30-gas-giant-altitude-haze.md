# 修改报告：气巨 / 冰巨海面雾距随眼高变化（3–20 km 段补足进度感）

- 日期：2026-11-30
- 触发：自查发现（承接 `P2-B10` 下降四段口径的验收复盘）
- 影响面：设计（`landing-and-terrain.md` §10.3 / §10.3.1）· 代码（`atmosphere/GasGiantDescent.kt`、`atmosphere/GasGiantSeaSkin.kt`、两份 GLSL）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计 · 海面雾 | 距离雾特征距离**恒为 900 m**（2026-11-23 第二版） | 特征距离**随眼高线性变化**：流体层顶 **4 500 m** → 云底 **900 m** | 3–20 km 段相邻两档窗区只差 **3.01/255**，刚过 `> 3/255` 门槛，玩家读不出下降进度 |
| 2 | 代码 · CPU 路径 | `seaColorInto` 用常量 `SEA_FOG_DISTANCE_M` | 用 `descent.seaFogDistanceM(eyeAltitudeM)` | 同上 |
| 3 | 代码 · GPU 路径 | `planetSurface*.glsl` 的 `psGasSea` 用 `PS_GAS_SEA_FOG_M` | 同式加 `PS_GAS_SEA_FOG_NEAR_GAIN = 4.0`，双份着色器同步 | `gpu-dual-path`：两版共用一个口径 |
| 4 | 判据 | 只有"相邻两档 > 3/255" | 追加：雾距在 3 km ∈ [3.5, 4.6] km、20 km ∈ [1.1, 1.5] km、随高程单调不增、贴地 5 m 雾占比 < 1% | 防止"把 `NEAR_GAIN` 调成 0.1"这类退化仍能过门槛 |

## 2. 每条变更的展开

### 2.1 雾距为什么必须随眼高变

- **原来的设计**：`GasGiantSeaSkin` 的 `fog = (1 − e^(−d/900)) × 0.94`。900 m 是为"5 m 停靠"这一档选的：
  贴地时窗面视程只有几米，雾不参与；而远处液面在 900 m 处并入云墙色，所以看不到硬地平线。

- **问题**：同一常量在**高空**变成了一把过强的刷子。20 km 眼高时，窗外 2.5 km 以外的液面全部是
  72% 云墙色 —— 而"液面看多远"正是 3–20 km 段唯一还能变化的量。离线光栅实测（木星 11 R⊕，
  同机位，只改眼高）20 km → 3 km 平均只差 **3.01/255**，恰好压在 `DESCENT_MEAN_DIFFERENCE_FLOOR = 3.0`
  上面；冰巨同级同理。这违反原则 2 的"逐帧渐变"：下降 17 km，画面几乎不动。

- **新的设计**（`GasGiantDescent`，纯函数）：

  ```
  deckRatio(h) = clamp(h / h_cloudBase, 0, 1)          // h_cloudBase：木星 22.2 km / 冰巨 18.4 km
  L(h)        = 900 m × (1 + 4.0 × (1 − deckRatio(h)))
  ```

  | 眼高 | 雾特征距离 | 观感 |
  | --- | --- | --- |
  | 0 m（流体层顶） | **4 500 m** | 液面看到 3 km 外，涟漪与色板主导 |
  | 3 km | **4 014 m** | 液面仍清晰，远处才并入云墙 |
  | 20 km | **1 289 m** | 贴近云底，液面被云打淡 |
  | ≥ 22.2 km（云底及以上） | **900 m** | 与改版前一致，保留柔化地平线 |
  | 停靠 5 m | 4 496 m（但命中距离只有米级） | 雾 < 1%，B9 的贴地涟漪判据不受影响 |

- **为什么是 NEAR_GAIN = 4.0 而不是更大**：再大会让流体层顶的液面一直看到 8 km 以外，
  在 22 km 云底处会与云墙出现一条可见的"雾墙边界"，破坏"云底附近没有硬地平线"的既有口径。
  4.0 让 3 km 处的雾距落在 4.0 km 量级，正好是"看得清液面、又看不到世界尽头"的区间。

- **为什么放在 `GasGiantDescent` 而不是 `GasGiantSeaSkin` 里**：眼高已经由 `GasGiantDescent.zoneOf`
  统一入口（`P2-B10`），雾距与白化 / 压暗一样是"眼高的函数"，放在同一处才不会有第二份眼高口径。

### 2.2 GPU 双路径

`planetSurface.glsl` 与 `planetSurfaceLite.glsl` 的 `psGasSea` 都改为：

```glsl
const float PS_GAS_SEA_FOG_NEAR_GAIN = 4.0;
float gasCloudBase = PS_GAS_DECK_TOP_M - PS_GAS_DECK_THICKNESS_SCALE * PS_GAS_DESCENT_SCALE_HEIGHT_M;
float gasDeckRatio = clamp(max(eyeAltitudeM, 0.0) / gasCloudBase, 0.0, 1.0);
float fogDistance = PS_GAS_SEA_FOG_M * (1.0 + PS_GAS_SEA_FOG_NEAR_GAIN * (1.0 - gasDeckRatio));
```

`GasGiantSeaSkinParityTest` 新增一条对照（`SEA_FOG_NEAR_GAIN` ↔ `PS_GAS_SEA_FOG_NEAR_GAIN`），
两份着色器与 Kotlin 任一改单边即失败。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/landing-and-terrain.md` §10.3 | "远处"一行的 900 m 常量改成随眼高的区间与公式 |
| `docs/design/landing-and-terrain.md` §10.3.1 | "云层之下"一行的判据补"雾距随眼高" |
| `docs/requirements/index.md` | 气巨画面口径里的"900 m 距离雾"改成"随眼高 900–4 500 m" |
| `docs/requirements/notes-2026-11-30.md` | 同上 |
| `docs/glossary.md` | 光谱海词条补雾距区间 |
| `docs/index/files.md` / `modules.md` | 探针补"雾距随高度"关键词 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `GasGiantDescentTest`（新增 1 例：雾距单调 / 取值区间 / 贴地 < 1%） | 7 例全绿 | JVM 已验证 |
| `GasGiantSeaSkinParityTest` | 双份 GLSL 常量与 Kotlin 同值 | JVM 已验证 |
| `GasGiantDetailProbeTest`（同机位只改眼高，木星 + 冰巨） | 20 km → 3 km：**3.01 → 11.97**（木星）/ **11.90**（冰巨）；3 km → 100 m：8.51 / 7.24；80→45、45→20 不变（45.58 / 48.18） | JVM 已验证 |
| `:app:testDebugUnitTest` 全量 | BUILD SUCCESSFUL，0 失败 | JVM 已验证 |
| 模拟器 A/B（`land 20000 5` 与 `land 3000 5`，同落点 23°N/10°E、同俯仰，各 6 连拍） | 整幅平均差 **17.14/255**、`>8` 像素 **51.65%**；差值集中在窗区（顶部室内带 1–5、窗区 9–74） | 模拟器已验证（**整幅**差；归因到雾仍以离线光栅为准） |
| 模拟器上"改前 vs 改后"同口径对照 | **拿不到**：改前那对帧（`gas-20000.png` / `gas-3000.png`）MD5 完全相同，是 KB **C93** 的冻结帧，0.000 差无意义 | 未验证（并记录为取证坑） |
| 真机 GPU 档 | 未跑（模拟器装包 `PlanetSurfaceLite` 报 `NO_ENTRY`，窗面退回 CPU 光栅） | 未验证 |

**取证过程的两条约束**（写给下一次）：

1. 长跑后截图通道会冻结（KB C93）。本轮第一次 A/B（`gg-haze-3km` / `gg-haze-20km`）差只有
   **0.086/255**，MD5 不同但画面实质是同一帧；`egress` + `board` 重建 Stage 之后连拍才逐帧变化
   （burst 内均值 104.24 → 101.07）。**做气巨高度 A/B 必须每个机位前重建一次 Stage。**
2. 窗面必须 `porthole side` 报 `显示=星空 Portal=开`。本轮重装后窗面是 `DETACHED_GLASS`，
   拍到的全是"玻璃 + 静态房间"，与高度无关 —— 与 `P2-B10` 报告里记的取证坑是同一条。

## 5. 未覆盖的 / 未决

- **未覆盖**：`GasGiantSeaSkin` 的**天空**（云墙）一支没有随眼高变化，本轮只动海面雾。云墙本身
  在 22 km 以下已完全不透明，改它没有观测价值。
- **未覆盖**：真机 GPU 档的读数（同一常数已锁进两份 GLSL，但没有设备验证）。
- **未决**：`SEA_FOG_NEAR_GAIN = 4.0` 只按离线光栅与一次模拟器 A/B 定，**人眼观感未判**。若
  "3 km 处还能看到太远"或"20 km 处液面消失太快"，只需改这一个常量（双路径各一处 + 一个测试常量），
  `seaFogDistanceM` 的区间断言需要同步调整。
- **未决**：冰巨云底更低（18.4 km），同一 `NEAR_GAIN` 让 18 km 处的雾距已降到 900 m 附近；
  是否需要按天体分别调增益，等真人眼在冰巨上看到一个可判的画面再决定。

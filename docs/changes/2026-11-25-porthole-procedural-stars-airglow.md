# 修改报告：夜面舷窗补程序化星点与地平线气辉

- 日期：2026-11-25
- 触发：负责人反复追问「舷窗是透明玻璃，是否有测试设置未关闭？」；排查确认**不是调试开关**，
  而是 T2 窗面不透明、`psSky` 夜面只剩近黑底色（[BUG-0137](../bugs/BUG-0137-gpu-porthole-sky-is-flat-placeholder.md) §10）。
- 影响面：需求（夜面画什么）· 设计（天空着色器的夜面口径）· 代码（`surface` 包 + 两份 GLSL）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 画面口径 | 夜面 `psSky` 只有 `PS_SKY_NIGHT_FLOOR = 0.012` 的均匀底色；背后星层被 OPAQUE 窗面挡住 ⇒ 窗内 0 颗星 | 着色器**自己画**星点：立方体面投影 + 32 位哈希 + 高斯核 | 负责人 2026-11-25 在三条候选里选定「着色器补程序化星点」（BUG-0137 §10.3） |
| 2 | 画面口径 | 无气辉；夜面地平线只有天空底色 | 新增**地平线气辉**：贴地平线、呈青绿色、60 km 以上随大气密度消失 | 同上（同轮追加，让夜面地平线有可读结构而不是一条硬边） |
| 3 | 可测性 | 纯 GLSL，无法在 JVM 断言 | 新增 Kotlin 镜像 `surface/SurfaceStars.kt`，常量与哈希逐值 / 逐位同源 | 本项目"模拟对不对"要用纯函数断言（`first-principles.mdc` §二） |
| 4 | 回归锁 | 只有天空亮度的旧锁 | `SurfaceStarsTest` 7 例 + `PlanetSurfaceShaderParityTest` 必选常量表扩充 | 防两份 GLSL 与 Kotlin 任一侧漂移 |

## 2. 展开

### 2.1 原设计是什么

- `psSky` 的夜面输出是 `max(sky, vec3(PS_SKY_NIGHT_FLOOR) * night)`，`PS_SKY_NIGHT_FLOOR = 0.012`；
- T2 窗面材质是 `BlendingMode.OPAQUE`（`PlanetSurfaceShaderSurface.show()` 的注释写明"行星占据的
  那一块必须挡住后面的星空"）；
- 因此夜面窗面 = 一块不透明、天光近零的矩形，`StarDustField` / 天球星点层在它后面，**整块被遮住**；
- 实测（BUG-0137 §10.1）：火星夜面 100 m、`T2=激活`、窗内均值 `(30.5, 20.6, 15.7)`、
  **72.3% 像素亮度 < 20、孤立亮点 0**；`porthole force back` 同框变 `(156.7,153.2,147.6)`
  证明窗面确实在画内容（不是玻璃材质）。

### 2.2 新设计（可执行细节）

| 项 | 值 / 规则 |
| --- | --- |
| 投影 | 视线 `rayBody` 落到 6 个立方体面之一，面内 UV ∈ `[0, 60)` 的格网（每格约 1.5°×1.5°） |
| 出星 | 每格 1 颗，概率 `PS_STAR_DENSITY = 0.10`（全天约 2.2 万格 ⇒ 约 2 000 颗） |
| 星等 | `mix(0.08, 1.0, (1−rank)³)`：暗星约 20/255，最亮几颗到满白 |
| 核 | 高斯 `exp(−d² · 4000)`，可见半径 ≈ 1.3 px |
| 消光 | `smoothstep(0.0, 0.25, rayBody.y)`：贴着地平线的星被大气吃掉 |
| 昼夜 | 整层乘 `night = 1 − smoothstep(−0.10, 0.08, sunDirBody.y)` ⇒ 白昼 / 暮光不出星 |
| 无大气天体 | 深空底色 `(0.02, 0.02, 0.03)` + 星点（没有气辉、没有太阳盘） |
| 气辉 | `PS_AIRGLOW_STRENGTH = 0.045`、`PS_AIRGLOW_FALLOFF = 6.0`、色 `(0.55, 1.0, 0.75)`；乘 `night` 与眼高密度 `exp(−h/8 500 m)` ⇒ 60 km 之上没有 |
| 顺序 | 两层都加在 `1−exp(−L)` 曝光**之后**（它们是显示域发光量，再进曝光会把暗星压没） |
| Kotlin 镜像 | `SurfaceStars.brightnessAt` / `starInto` / `airglowInto`；常量与两份 GLSL 逐值相同，哈希用 32 位无符号回绕 |

### 2.3 为什么这样改

- **不能靠"让星层透出来"**：T2 窗面的 OPAQUE 是"行星本体必须挡住星空"的正确行为，
  改成透明会让掠边处透出星点，破坏圆面剪影。
- **星点必须只依赖方向**：不含时间、不含帧号 ⇒ 转头时星不动、截图可做逐像素回归。
- **只查视线所在格**：相比 9 格邻域省 8 倍开销；代价是格边约 7% 的星被切掉一小块，肉眼不可见。
- **为什么不用 3D 格**：3D 格与球面不相切，星的径向偏差会把整颗星推出本格，出现"算出来但看不见"。

### 2.4 影响

| 文件 | 改了什么 |
| --- | --- |
| `editor-asset/src/main/res3d/probe/Sources/Assets/planetSurface.glsl` | 新增 `psStarHashU32` / `psStarHash01` / `psStarCellUv` / `psStarField` / `psAirglow`；`psSky` 计算 `night` / `starField` / 气辉并相加；无大气分支返回深空底色 + 星 |
| `editor-asset/src/main/res3d/probe/Sources/Assets/planetSurfaceLite.glsl` | 同一份实现（模拟器档），常量与函数体逐字相同 |
| `app/src/main/java/com/spacetraveler/surface/SurfaceStars.kt` | 新增 Kotlin 镜像（可 JVM 测） |
| `app/src/test/java/com/spacetraveler/surface/SurfaceStarsTest.kt` | 新增 7 例：常量镜像 / 函数体逐字 / 夜面数得出星 / 白昼与消光不出星 / 同向稳定 / 气辉贴地平线且高空消失 / 哈希范围 |
| `app/src/test/java/com/spacetraveler/surface/gpu/PlanetSurfaceShaderParityTest.kt` | 必选常量表追加 `PS_STAR_*` / `PS_AIRGLOW_*` |
| 资产包 | 需要重打 `spatialbundle`（`.mat` 缓存键不含 GLSL 内容，见 BUG-0135） |

### 2.5 没覆盖的

- **夜面画面取证**：当轮模拟器一直停在日面蓝天（`debug 6` 读到仰角 ≈44°，与 `sun phase` 指令不符，
  判据本身待查），夜面星点一张都没拍到。**这条是下一轮第一件事。**
- **CPU 天空链没换**：`AtmosphericSky` / T3 贴地天空 / `GroundSkyPalette` 三处消费仍是旧口径；
  本轮只动 GPU 窗面（与 BUG-0137 的"欠账 1"一致）。
- **星层仍然被窗面挡住**：本轮是"着色器另画一份"，不是在窗面上开洞。
- **观感调参**：密度 0.10 / 亮度 1.0 / 气辉 0.045 都是按"一屏约 140 颗、暗星 20/255"估的，
  没有真机与夜面截图标定。
- **闪烁 / 抗锯齿**：星核约 1.3 px，转头时会有轻微采样跳变；没有做时间抖动或亮度重采样。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/bugs/BUG-0137`](../bugs/BUG-0137-gpu-porthole-sky-is-flat-placeholder.md) | §10.3 从"三项候选未决"改成"已选 ① 并实现，夜面未取证"；头部状态同步 |
| [`docs/bugs/README.md`](../bugs/README.md) | BUG-0137 行的关键词已含"夜面舷窗像一块透明玻璃 / 夜面窗内没有星" |
| [`docs/requirements/notes-2026-11-25.md`](../requirements/notes-2026-11-25.md) | 本会话追加节：负责人提问 + 方案选择 + 实现状态 |
| [`docs/handover/handoff-2026-11-25.md`](../handover/handoff-2026-11-25.md) | §7 本轮交接 |
| `docs/index/*` | 新增 `SurfaceStars.kt` / `SurfaceStarsTest.kt` 的文件行与符号 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM（2026-11-25 15:57） | `SurfaceStarsTest` 7 / `SurfaceSkyTest` 11 / `PlanetSurfaceShaderParityTest` 12，**30 例 0 失败** | `未验证`（JVM 不计档） |
| 资产包 | 清 `.CacheData` 后 `PlanetSurface` 的 `.mat` 于 15:15 重编译，**字节内含 `psStarField` ×2 / `PS_STAR_DENSITY` ×3**；bundle `editor-asset.bundle` 1 207 870 B（15:17）在其后生成 ⇒ 新着色器确实进了包（不是 BUG-0135 的旧 `.mat`） | `未验证`（构建事实，不是画面） |
| 装机 | 模拟器 `dumpsys package com.spacetraveler` 的 `lastUpdateTime = 2026-11-25 15:17:15`，与 APK / bundle 构建同批 ⇒ 跑的是本轮包；`DEBUG_PLANET_SURFACE_PROBE` 未编译（不影响产品窗面） | `模拟器已验证`（仅指装机版本一致，不是画面） |
| 模拟器（日面） | 窗内 `debug 3` 曾读到 `mean (142.8, 195.3, 224.2)`、`p50 186.7` ⇒ 日面是亮蓝天空；但同一轮稍后 `debug 3` 与 `debug 0` 逐像素相同（BUG-0137 §9 第 4 条的已知失效），**这条读数只能用一次，不能当回归判据** | `未验证`（判据不可重复） |
| 模拟器（夜面） | `surface gpu` 报 `光向·视线=-1.00（夜面）`、`地距=434.9m`；窗内是**整片均匀 29/255**（与 `PS_SKY_NIGHT_FLOOR 0.012` 的 sRGB 编码同值，但也可能是夜面地面 / 未命中分支）、`>35` 仅 1 029 px、局部亮点 13 个（最大 175） | `未验证`（亮点可能是星，也可能是窗框 / 地面细节 / 陈旧帧；`debug 3 == debug 0`，无法把星层单独分离） |
| 真机 | 未上机 | `未验证` |

## 5. 未决问题

1. **`debug 6` 必须按 sRGB 解码**：直接 `×2−1` 会把夜面读成 +9.7°；按 `sRGB→linear` 解出
   `y ≈ −0.95`，才与 `surface gpu` 的 `光向·视线=-1.00（夜面）` 一致。`sun phase` 覆盖是否真的生效
   **仍未判定**（两次均值向量模长都 > 1，掩膜也可能不纯）。
2. **夜面窗口整片 29/255 + 13 个局部亮点**：无法判定亮点是星、窗框还是陈旧帧。
   需要一个**只输出星层**的 debug 模式（例如 `debug 30`），或 Kotlin 侧对同一批视线算一遍星并写日志；
   在此之前不要把"亮点数"当星点判据。
3. **帧约定矛盾（可能是本条没看到星的真正原因）**：`psSky` 注释说 `rayBody.y` 是"当地天顶分量"，
   但 T0/T2/T3 传进来的 `toBodyY` 来自 `SurfaceBandBodyFrame` 的**天体固定系**（`+Y` = 行星自转轴）。
   于是 `day = smoothstep(−0.10, 0.08, sunDirBody.y)`、`starHorizonFade`、气辉带都在读**纬度分量**，
   不是当地高度角。中低纬落点上，昼 / 夜与星点会出现"照理该黑却不黑 / 该有星却没有"。
   这一条**未证实、未修**；验法是先把方向旋到当地 ENU 再进 `psSky` 做 A/B。
4. 夜面星点密度 / 亮度是否合适；是否需要按视场角限流（远带窗面只占几十像素时星不会过密）。
5. 地平线气辉与大气亮带会不会在晨昏线上叠成一条假亮线。
6. 是否要在 CPU 天空链（`AtmosphericSky`）也补星点，还是让 CPU 窗面继续只画大气。

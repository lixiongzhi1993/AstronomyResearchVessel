# BUG-0377：真机进天体带时在主线程烘皮肤图集 19.17 s →「弹窗无响应」

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-12 |
| 最后更新 | 2026-12-12 |
| 状态 | 已修复 · 真机已验证（0 次新增 ANR、后台线程烘焙、自动升级；圆面档只能模拟器验） |
| 复现次数 | 1 |
| 影响模块 | `surface/adapter`（皮肤图集）、`porthole`（球面代理 / 天球圆面）、`surface/adapter`（S 壳） |
| 回归锁 | 无 JVM 锁（`TextureResource` / Android `Bitmap` 不可在 JVM 表达）；判据 = `am_anr` 无新增 + `FRAME:` 在烘焙期间不中断 + `SKIN-ATLAS: … 烘焙=` 晚于建件出现 |
| 相关文档 | [BUG-0342](BUG-0342-disc-atlas-baked-on-main-thread-anr.md)（同一失效类别，不同生产者）· [BUG-0049](BUG-0049-anr-startup-porthole-world-creation.md)（ANR 家族根记录）· [修改报告 2026-12-11-p1b](2026-12-11-p1b-disc-skin-atlas.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「app弹窗无响应」（2026-12-12 08:06，真机 PICO Space Pro 戴着头显）
> 上一轮上下文：用户正按「上真机复测地块缝隙 / 缺块」的授权在低空飞行。

| 关键词 | 说明 |
| --- | --- |
| `弹窗无响应` / `应用无响应` / `not responding` | 用户看到系统弹窗 |
| `Input dispatching timed out` / `SpatialStubActivity is not responding` / `Waited 5001ms` | `am_anr` 事件原文 |
| `SKIN-ATLAS: … 烘焙=19170.0ms` | 我们自己的耗时日志 —— **有它就说明这一次在主线程烘** |
| `SKIN-EQ` | 等距圆柱那一份（圆面用），同理 |

**可观察的行为**：

- 进天体带（天体半角跨过 1.2° / 12° 门槛）那一帧，画面与手柄输入一起冻住；
- 约 **19 s** 后自己恢复（`am_anr` 弹窗可能还在，进程没死，`pid` 不变）；
- `pidof` 与 `am_anr` 之间没有任何 `am_kill`：是**卡死**不是崩溃。

**不成立的行为**（用来排除误解）：

- 不是 OOM：`am_anr` 前后没有 `Kill self because of LowMemory`，`ram_free_size` 4.5 GB；
- 不是我们的新改动（地形接缝 / 缺块兜底）：ANR 栈里没有 `surface.tiled` 任何帧，
  且 ANR 发生在 08:06，接缝改动是在这之后才装的；
- 不是 GPU / 渲染卡住：主线程栈是 **Java 计算**（`ValueNoise3.fbm`），不是等 fence。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 真机 PICO Space Pro（`PB3110MGLB140225B`，debug APK），`bodySkinAtlas` 默认开 |
| 前置 | 程序化岩质天体（本机种子 `721619`）；`bodySkinAtlas = true`（`DebugSwitches` 默认值） |
| 步骤 | 1. 冷启动进 Stage；2. 在舷窗里接近某颗程序化岩质天体，直到球面代理 / 天球圆面接管；3. 该天体第一次建件的那一帧 |
| 触发概率 | 每颗天体**第一次**建件必现（缓存 4 颗，第 5 颗起淘汰旧的、重新烘）；冷启动后在舱内不动则不触发 |

## 3. 根因

**一句话**：P1/P1b 的皮肤图集（立方球 1548×258、等距圆柱 512×256）是"每纹素跑云场面积平均"的
程序化烘焙，真机实测 **19 170 ms**，而三个调用点全在**每帧建件路径**的主线程上。

主线程栈（`/data/anr/anr_2026-12-12-08-06-09-728`，`state=R`，`utm=2143 stm=109`）：

```
"main" prio=5 tid=1 Runnable
  at celestial.noise.ValueNoise3.fbm$default(ValueNoise3.kt:86)
  at celestial.noise.ValueNoise3.warpInto(ValueNoise3.kt:183)
  at celestial.appearance.CloudField$Sampler.envelopeField(CloudField.kt:1137)
  at celestial.appearance.CloudField$Sampler.envelopeDensity(CloudField.kt:1100)
  at celestial.appearance.CloudField$Sampler.proxyDensity(CloudField.kt:1078)
  at surface.SkinPainter.argbOf(BodySkinAtlas.kt:125)
  at surface.BodySkinAtlasBake.bake(BodySkinAtlas.kt:236)
  at surface.adapter.BodySkinAtlasTextures.textureOf(BodySkinAtlasAdapter.kt:72)
  at porthole.PortholeSpace.updatePlanetSphereProxies(PortholeSpace.kt:4732)
  at porthole.PortholeSpace.updateCruiseSkyBodies(PortholeSpace.kt:4318)
  at tablet.PortholeEditorHost.advanceSystemCruise(PortholeEditorHost.kt:22349)
  at content.UniverseStageKt$UniverseStage$14…      ← Compose 帧回调
```

- 根因 A（`surface/BodySkinAtlas.kt` 的 `BodySkinAtlasBake.bake` / `SkinPainter.argbOf`）：
  每纹素调 `CloudField.Sampler.proxyDensity`，内部 `PROXY_AVERAGE_SAMPLES = 5` 次
  `envelopeDensity`，每次再 `warpInto(2 阶)` + 5 层 fbm ⇒ 单纹素 ≈ **48 µs**（真机 debug）。
  1548×258 = 399 384 纹素 ⇒ **19.17 s**。
- 根因 B（三个调用点都在主线程的建件路径）：
  - `porthole/PortholeSpace.updatePlanetSphereProxies` → `textureOf`（球面代理）；
  - `porthole/PortholeSpace.ensureSkyDisc` → `equirectTextureOf`（512×256 ≈ 13 万纹素 ≈ 6 s）；
  - `surface/adapter/TerrainShellLayer.ensure` → `textureOf`（S 壳）。
  三者都**每帧可达**，而"每帧可达"意味着缓存未命中的那一帧就是主线程上的一次长任务。
- 根因 C（判据缺口）：`BodySkinAtlasTextures.textureOf` 的 KDoc 写的是
  「只在建件路径调用，不要放进每帧路径」，但**没有强制手段**；
  而 BUG-0342 建立的不变式「主线程上不存在每纹素跑噪声的建图」只覆盖了圆面图集（`createBodyDiscAtlas`），
  没有覆盖 2026-12-11 新加的皮肤图集。

三条同时成立才形成现象：A 给出 19 s 的量，B 让它在主线程上，C 让它没被拦。

**为什么以前没发现**：P1 / P1b 两次修改报告的验证栏都只有 JVM（`BodySkinAtlasBakeTest`）与
「模拟器像素 A/B 未做」；模拟器上同样面积的烘焙快数倍，而 JVM 单测**根本不测耗时**。
`SKIN-ATLAS … 烘焙=` 这行日志一直存在，但只有真机跑一次才知道它是 19 s。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增 `cachedTextureOf` / `cachedEquirectOf`：**主线程只取已烘好的**，未命中就排一次后台烘焙并返回 `null` | `surface/adapter/BodySkinAtlasAdapter.kt` |
| 2 | 后台烘焙走单线程守护线程 `ST-BodySkin`（与 BUG-0342 的 `ST-T0-EarthDisc` 同形）；同键去重、失败不重排（`forget()` 才允许重试） | 同上 |
| 3 | 新增**图集版本号** `versionOf(seed)`：每烘好一张 +1。调用方把版本号放进**建件缓存键** ⇒ 图集晚到那一帧键变化，自动重建一次并绑上图集 | 同上 · `porthole/PortholeSpace.kt`（代理键 `#atlas:vN`）· `surface/adapter/TerrainShellLayer.kt`（`ShellKey.atlasVersion`） |
| 4 | 天球圆面：记 `skyDiscSkinVersions[label]`，版本不一致就关掉重建一次（`skinAtlas` 是材质参数，不能事后切） | `porthole/PortholeSpace.kt`（`ensureSkyDisc`） |
| 5 | 拿不到图集时退回**顶点色 / 程序化色板**（不是黑球）：代理 `shadeOnly=false`、圆面 `skinAtlasEnabled=false`、S 壳顶点色路径 | 三个调用点 |

**不变式**（修复后必须一直成立的那句话，写成可断言的形式）：

> 主线程上不存在任何一次 `BodySkinAtlasBake.bake*` 调用（等价于：任何一帧的主线程耗时里
> 不含"每纹素跑云场"的循环）；
> 图集就绪前后画面都成立 —— 未就绪时画顶点色 / 程序化色板，就绪后**同一帧内**换成图集，中间不留空壳。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| ANR trace 取证 | 主线程 `state=R`、栈落在 `SkinPainter.argbOf → BodySkinAtlasBake.bake` | `真机已验证` |
| 耗时日志 | `SKIN-ATLAS: 天体远景图集 · 每面 256 · 图集 1548x258 种子=721619 烘焙=19170.0ms 上传=42.8ms` | `真机已验证` |
| 进程存活 | `am_anr` 一次、无 `am_kill`、`pidof` 不变 ⇒ 是卡死不是崩溃 | `真机已验证` |
| 修复后冷启动 | 编译 + 安装 + 启动正常（`STAGE-OPEN[调试入口]: 平台接受`、`FRAME:` 出现） | `真机已验证`（仅链路） |
| 修复后进天体带（真机） | `SKIN-ATLAS … 烘焙=23824.2ms 上传=41.2ms` 出现在 **tid=25935（`ST-BodySkin`）**，主线程随后 `BAND-FADE: 地球 球面代理 重建 … 皮肤图集=开`（版本号自动升级）；`am_anr` 仍为 1（只有修复前那次）、`pid` 不变；烘焙期帧间隔最长 356 ms（进场冷启动另有一次 2222 ms，属首启） | `真机已验证` |
| 修复后贴近天体（60° / 965 km） | 皮肤图集来自缓存（`皮肤图集=开`），无新烘焙；`PERF-PROBE: 帧=240 间隔均=22.2ms p95=22.2 帧体均=12.7ms 最大=26.7 → 45.0fps` | `真机已验证` |
| JVM 单测 | 不适用（`TextureResource` / `Bitmap` 不可在 JVM 表达）；用 §6 的日志判据 | — |

**未验证的部分**（不许省略）：

- **天球圆面那条（`SKIN-EQ` / `equirectVersionOf`）在真机上验不了**：真机按 BUG-0343 的策略
  **不预热着色器图**（`真机不预热着色器图（会冻住渲染线程 -> 运行时重启）`），于是
  `PlanetSurfaceShaderSurface.show()` 永远返回 false ⇒ 圆面从不接管、恒退回球面代理。
  这条只能在模拟器（Lite 材质会预热）上验。
- 后台烘焙那 19–24 s 对帧率的影响：单线程抢核，8 核无小核，未单独 A/B；
- 图集烘焙成本本身是否要降（见 §9）。

## 6. 复测清单（每次编译后 / 每次改图集）

日志判据（真机，`adb -s <IP:8020> logcat`）：

1. 进天体带前后 `adb logcat -d -b events | Select-String am_anr` **无新增**；
2. 烘焙期间 `FRAME:` 行**继续出现**（间隔可以变差，但不许断 5 s 以上）；
3. 顺序必须是：`球面代理建网格 … 皮肤图集=关` →（烘焙中）→
   `SKIN-ATLAS: … 烘焙=…ms` → `球面代理建网格 … 皮肤图集=开`（或 `T3-SHELL … 皮肤图集=开`、
   `SURFACE-DISC: 圆面已接管`）；
4. 反判据：若出现 `SKIN-ATLAS: … 烘焙=` 但**没有**后续 `皮肤图集=开` 的建件行，
   说明版本号没进缓存键（键没变 ⇒ 永远升不了级），读 `#atlas:v` 那一段代码。

人眼判据：进天体带时画面**先按顶点色出现**（能看见天体），几秒后**变成带云的地表图**，
中间不出现黑球 / 空壳 / 整层消失。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **「不要放进每帧路径」写进 KDoc 不算约束**。这条注释 2026-12-11 就写了，
   而三个调用点全在每帧路径上，一年内没人被挡。凡是"性能上不许"的地方，
   要么让它在类型上不可能（后台 API 只暴露非阻塞版），要么让它在日志上可观测（本 bug 的 `烘焙=` 行）。
2. **同一不变式要问"还有哪些生产者"**：BUG-0342 只把 `createBodyDiscAtlas` 挪走了，
   两天后新加的 `BodySkinAtlasBake` 又落回同一个坑。修 ANR 时应当顺手把所有"每纹素跑噪声"的
   入口列成清单（本 bug §9 给了清单），否则下一个新图集必然复发。
3. **模拟器快 ≠ 真机不越线**：模拟器上同一份烘焙远快于真机，而 JVM 单测不测耗时。
   "每纹素跑噪声"的建图，必须按真机口径（`ValueNoise3` 实测成本）估算，不能拿模拟器读数外推。
4. **晚到的资源需要"版本号"才能升级**：图集异步化之后，"先按顶点色建、后换图集"必须有
   **进缓存键的东西**来打破缓存命中，否则异步化只是把问题从"冻住"变成"永远没有图集"。
   别指望 `by lazy` 或"下一帧再试一次"，缓存键不变就永远不会再看一眼。

**如果只能留一句**：主线程连一次皮肤图集都不许烘；晚到的图集必须能用**版本号**打破缓存命中。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-12 08:06 | 真机 `PB3110MGLB140225B`（debug） | 进天体带、程序化岩质天体首次建件 | BUG-0342 只修了圆面图集那条链，没覆盖 2026-12-11 新增的皮肤图集；`textureOf` 的"不要在每帧路径调用"只是注释 | 生产者换成 `BodySkinAtlasBake`（19.17 s），栈不同、修复位置不同 ⇒ 按 ANR 家族的"新成员"建档（与 BUG-0342 相对 BUG-0049 同一处理） |

> ANR 家族索引：BUG-0049（建窗几何）→ BUG-0342（圆面图集 5.0 s）→ **BUG-0377（皮肤图集 19.2 s）**。
> 三次都是"主线程同步建资源越过 5 s 输入派发超时"，每次的生产者与修复位置都不同。

## 9. 未决 / 边界

- **烘焙成本本身没降**：19.17 s / 6 s 只是从主线程挪到了后台线程。同一份云场在
  `PROXY_AVERAGE_SAMPLES = 5` 下每纹素 5 次面积平均，而图集纹素角只有 0.35°（立方球）/
  0.70°（等距圆柱），远小于云带特征尺度（约 0.67°）⇒ 这 5 次采样几乎落在同一个点上。
  若把它改成"足迹远小于云带尺度时用 1 次"，预计省 4–5×，但会改动 `BodySkinAtlasBakeTest`
  的同源断言，需要单独一轮实测（本轮**没动**）。
- **所有"每纹素跑噪声"的入口清单**（下次加图集必须先查这张表）：
  `universe/adapter/createBodyDiscAtlas`（已异步）、`surface/BodySkinAtlasBake.bake`（本轮异步）、
  `surface/BodySkinAtlasBake.bakeEquirect`（本轮异步）、
  `universe` 的黑洞透镜图（每张 9.7 s，已自带"拆场不重烘"策略）。
- 后台烘焙抢核：单线程 + 8 核无小核，烘焙期间帧率会掉。是否要加"分批 yield"或降优先级，待真机读数。
- 缓存 4 颗天体，第 5 颗起淘汰并重烘（19 s）⇒ 跨行星系来回会反复烘。是否要落盘缓存，未定。

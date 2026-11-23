# 修改报告：T2 窗面片元接真实反照率（撒哈拉不再画成绿灰地）

- 日期：2026-11-23
- 触发：执行缺口补全计划 `P2-B4`（缺口 #17b）+ [BUG-0154](../bugs/BUG-0154-low-altitude-window-shows-sky-only.md) §10.6.6 提 1「地面颜色偏绿偏暗」
- 影响面：需求（T2 段底色口径）· 设计（片元端口 42 → 43）· 代码（`surface/adapter` · `porthole` · `tablet` · `debug/probe/surface` · `editor-asset`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计修正 | T2 曲壳窗面片元的**陆地底色只能按 `heightRatio` 查 5 段程序化色板**（`psBiome`），撒哈拉 `heightRatio=+0.018` 落进"低地绿" `srgb(42,92,52)` | DEM 途径（`demRealElevation > 0.5`）的陆地底色改为**真实反照率贴图** `probeAlbedoColor × psLandDetail(...)`；程序化色板只留给无真实数据的途径 | BUG-0154 §10.6.6：`debug 0` 中央块 `(10.4, 36.1, 16.9)`、`R−B=−6.5`，而同帧 `光向·视线=+0.57(日面)` |
| 2 | 接口 | `planetSurface.glsl` / `planetSurfaceLite.glsl` 的参数表没有反照率输入 | 新增参数 `vec3 probeAlbedoColor`（线性光，来自新增端口 `AlbedoImage_file`） | ADR-0024 的"一条通道一张图"延伸：DEM 已走贴图，底色也该走同源的贴图 |
| 3 | 资产管线 | MaterialX 图 `CustomFunction` 出口是 `outputs:Default_42`，`UnlitSurface.inputs:color` 直接吃它 | 新增 `AlbedoImage`（`ND_image_color3`）节点 + `inputs:Default_42` 插口；出口改名 `outputs:Default_43`，`UnlitSurface.inputs:color` 改接它 | 端口序号是 bundle 里的唯一连接键，插一列必须整体顺移，否则接错线 |
| 4 | 取证工具 | 只有 `debug 0`（成图）；想判断"底色到底取到谁"只能靠猜 | 新增 `debug 28`：命中地表时**原样输出**采样到的线性反照率；`DEBUG_MODE_MAX` 27 → 28 | 颜色问题必须能分开"底色错"与"光照 / 雾错"，否则又会拿成图去反推 |
| 5 | 资源预算 | 全尺寸解码 `assets/earth/albedo_4096.png`（4096×2048 RGBA）≈ **33.5 MB** 显存 | 解码时 `inSampleSize = 2`（2048×1024，≈ **8.4 MB**），进程级缓存于 `EarthAlbedoTexture` | KB C30：贴图池是进程级独立预算，超了直接 `NO_MEMORY`；2048 级已覆盖 T2 窗面 7.9 m – 9 km 的纹素足迹 |
| 6 | 组合根 | 窗面 / 圆面着色面只拿到 DEM 贴图提供者 | 新增 `albedoTextureProvider`，由组合根注入 `EarthAlbedoTexture.texture(context)` | `modular-decoupling.mdc`：开关与实现选择只许出现在组合根 |

## 2. 每条变更的展开

### 2.1 陆地底色改读真实反照率

- **原来的设计**：`planetSurface.glsl` 的成图分支先算 `biome = psBiome(heightRatio, seaLevel01, ...)`，
  再由 `psLandAlbedo(biome, ...)` 上细节。也就是说**几何**由 DEM 决定，**颜色**却由高度比查表 ——
  撒哈拉（DEM +334.9 m，`heightRatio=+0.018`）因此落到色带宽轴的低端，画成低地绿。
  同一个"山在太空是褐色、落地变灰绿"的症状先前在 T3 顶点色上已经修过（`ElevationDemTerrainRelief.albedoInto`）。
- **新的设计**：`demRealElevation > 0.5` 时

  ```
  albedo = probeAlbedoColor × psLandDetail(hitLocalBody, footprintM, shapeSeed)
  ```

  无真实反照率的途径（程序化天体）**逐位不变**，仍走 `psLandAlbedo(psBiome(...))`。
  水面、天空、云、调试档都不变。
- **为什么改**：第一性原理第 1 条（模拟效果）要求"同一片地表"保色；第 2 条（画面表现）要求
  在天体在远带就应是"它"。用高度比冒充底色，等于用程序生成顶替真实观测数据。
- **影响**：`app/src/main/res/raw/planetSurface.glsl`、`planetSurfaceLite.glsl` 两个变体；
  `PlanetSurfaceShaderSurface.applyParameters` 多绑一张贴图；`PlanetSurfaceShaderParityTest`
  的端口数断言 42 → 43。
- **没覆盖的**：T3 地形块的**片元**仍然用顶点色当底色（`usesVertexAlbedo`，端口 30），
  没有逐片元采样反照率贴图。当前噪声源不是它（见 §4 的 5 m 读数），但"贴图级细节"要等
  下一次 bundle 回合才可能上。

### 2.2 为什么端口序号要整体顺移

`spatialbundle` 里的材质连线是**按插口名字**连的（`inputs:Default_42.connect = </.../AlbedoImage.outputs:out>`）。
新增一列就必须把旧出口从 `Default_42` 改名成 `Default_43` 并同步 `UnlitSurface.inputs:color`，
否则 bundle 能编译、能加载，但颜色接到上一列（= 高度比灰阶）—— 这正是 [BUG-0124](../bugs/BUG-0124-silent-material-drop-on-shader-compile-failure.md)
那类"打得出包、画得出来、但是错的"故障形态。`PlanetSurfaceShaderParityTest` 因此同时锁
"16 个 `ND_image_color3`（每份材质 8 个）""`AlbedoImage` 存在""`Default_42` 接的是 `AlbedoImage`"
"出口是 `Default_43`"四条。

### 2.3 `debug 28` 与标定口径

`debug 28` 在命中地表后**只输出 `clamp(probeAlbedoColor, 0, 1)`**，不乘细节、不乘光照、不乘雾。
于是屏幕像素 → 线性反照率是一条可逆的标定链：
`屏幕 sRGB 均值 → 线性 = ((v + 0.055)/1.055)^2.4`，再与资产像素的同一变换对比。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/bugs/BUG-0154-low-altitude-window-shows-sky-only.md`](../bugs/BUG-0154-low-altitude-window-shows-sky-only.md) §10.6.6 | 提 1「地面颜色偏绿偏暗」由"仍未闭合"改为**已闭合**，附本轮读数 |
| [`docs/plans/2026-11-22-gap-closure-plan.md`](../plans/2026-11-22-gap-closure-plan.md) `P2-B4` 行 | 补本轮的完成部分与**仍卡住的 A/B 取证入口** |
| 同上，缺口表 #17 | 旁注从"`17b` 片元贴图端口仍未做"改为"T2 侧已接，T3 侧同源已确认，A/B 入口缺失" |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `surface gpu debug 0` + 截图（地球 23°N 10°E，离地 100 m，日面） | 窗口均值 `[128.3, 119.0, 104.4]`、**R−B = +24.0**、暖像素占 **82%**；改前同机位中央块 `R−B = −6.5`（绿灰） | `模拟器已验证` |
| `surface gpu debug 28` + 截图（同一机位） | 窗口均值 sRGB `[206.2, 189.7, 168.9]` → 线性 `(0.618, 0.508, 0.393)`，通道比 `1 : 0.82 : 0.64`；资产 `albedo_4096.png` 撒哈拉像素 `(230, 209, 180)` 线性 `(0.792, 0.706, 0.500)`，比值 `1 : 0.89 : 0.63`。窗口均值比资产低约 22%（边缘暗角 + 含少量非 DEM 像素），**色相一致** | `模拟器已验证` |
| **冷启动**（`am force-stop` → `LaunchActivity --ez OPEN_STAGE true`）后复测 | 端口 / 贴图在新进程里照样绑上：`debug 0` `R−B=+24.0`、`debug 28` 输出与上两行同值 ⇒ 不是"暖机会话残留" | `模拟器已验证` |
| 87 m 换层边界 | 上升时 `T3-GATE 退：视距不够 离地=87.2m … 需要视距=40000m`；下一次 `87.3 m`。与 `SurfaceDrawDistance.canUseTerrainBand` 的 `k·D(h) ≤ 40 km` 反解出的 **87 m** 一致（两次独立复现） | `模拟器已验证` |
| 5 m 停靠（T3 全接管） | `SURFACE-VIEW: T3 地形接管 天体=地球`；窗内近景为暖沙（下缘 `[198, 178, 158]`），不是绿灰 | `模拟器已验证` |
| 87 m 上下的**同高度** A/B | **未做到**（见 §5 未决 1） | `未验证` |
| 人眼观感 / 真机 | 未做 | `未验证` |

## 5. 未决问题

1. **同高度 A/B 无入口**：`P2-B4` 的验收口径是"87 m 上下底色一致（同一落点 A/B 平均差 < 阈值）"，
   现有调试入口**造不出**这个 A/B：
   - `land <h>` 在停靠态被停靠保持挡回（`land 86` 之后 `surface where` 仍是 5.0 m）；
   - 在 `TAKEOFF` 阶段摆位能成功，但起飞剖面在 `h/5` 速度下 1 s 就冲过 87 m（实测摆到 86.0 m 后
     0.4 s 已经 87.2 m 被 `T3-GATE` 退出）；
   - `far` 连拍 2.3 s/帧，分不出 86 / 88 m。

   建议新增一个调试后门 `surface hover <m>`（仅 `LANDING` 模式，允许 `5 m ≤ m` 且**暂停下降剖面**），
   它只改"摆在哪个高度"，不绕飞控判据，符合 [`first-principles.mdc`](../../.cursor/rules/first-principles.mdc) §四。
   在它有之前，本条只能按"边界位置 + 两侧各自的底色"给结论，不能给"逐像素平均差"。
2. **5 m 与 100 m 的窗口均值差 38%**（T3 近景 `[198,178,158]` vs T2 `[128,119,104]`）：
   两者看的不是同一块内容（离地差 20 倍、地平线占比不同），因此**不能**据此判"两条路径不一致"。
   要做定量判据必须先解决第 1 条。
3. **T3 换层抖动**：下降途中 23.3 m 与 12.0 m 各出现一次 `T3-GATE 退 已上屏=0/9` → 2–3 s 后重新接管。
   这是 [BUG-0160](../bugs/BUG-0160-autoland-two-jumps-ocean-to-land.md) 的**根因 E**（换级时整份计划作废），
   2026-11-21 已决定挂账单独立项（[设计稿](../design/t3-terrain-lod-level-switch.md)），本轮不动流式器。

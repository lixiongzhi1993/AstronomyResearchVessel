# 画面效果优化待办（2026-11-27 盘点，下一轮起手用）

- 日期：2026-11-27
- 触发：负责人「本轮会话不继续开发，将可做的画面效果优化工作记录下来，并关联相关资料和参考开源项目，
  留到下一轮会话继续」
- 范围：**地形生成 / 渲染优化 / 光照优化**三类，只记「可做的画面效果」；
  交互（手柄、虚拟操纵杆）与音频不在本文件
- 本文件只写**要做什么、怎么算做完、参考谁**；「现在是什么」看
  [`docs/design/`](../design/README.md)，「哪里错了」看 [`docs/bugs/`](../bugs/README.md)

> 一句话：**当前最大的欠账不是"少一个效果"，而是"同一个世界有两套口径"** ——
> Kotlin 侧已经把云带高度、云形状核、云受光、天空臭氧/多散射/阴天都做完了，
> 两份 GLSL 里一项都没有。所以下一轮最先做的是**一次构建回合把它们对齐**，
> 而不是再加新形态。

---

## 0. 口径（先看这一节，避免把三类事情混在一起）

| 类别 | 含义 | 本文件怎么处理 |
| --- | --- | --- |
| **未做** | 设计/调研已定，代码没有 | 进 §2 清单，带判据与前置 |
| **未验证** | 代码有，但只有模拟器读数或只有 JVM 锁 | 进 §2 的「未验证」小节，不标成"未做" |
| **文档漂移** | 文档与代码不一致 | 进 §1.3，先订正文档，不排开发 |

排序一律按 [`first-principles.mdc`](../../.cursor/rules/first-principles.mdc)：
**原则 1 模拟效果 > 原则 2 画面表现 > 原则 3 交互体验**。工作量不参与排序。

> 性能不在这三条原则里，但它是**门槛**：任何"画面已达标"的结论都要先过 **V13** 的帧体判据，
> 且**模拟器帧率不能当真机帧率**（`shared-knowledge-base.mdc`）。

---

## 1. 现状盘点

### 1.1 已达标，下一轮**不要重做**（否则会推翻既有锁）

| 能力 | 现状 | 锁 / 证据 |
| --- | --- | --- |
| 云带逐天体高度（Kotlin 三条路径） | `CloudDeck.of(AtmosphereProfile)`，地球档 2/6/9/13 km 逐值不变 | `CloudDeckTest` 9 例、`CloudFieldParityTest` |
| T3 云团仰角上限 | **80°**（`MAX_ELEVATION_RAD = 1.3963`），76° 机位云开/关差 >8 占 **40.65%** | [BUG-0167 §20](../bugs/BUG-0167-t3-has-no-volumetric-clouds.md) |
| 云穹顶角分辨率 | **已经是 128×96**（约 2.8°×1.9°，12 513 顶点） | `CloudDomeMesh.kt` 常量；调研 §W3 的「升到 128×96」目标已达 |
| 地形流式 | `TerrainStreamer`：每帧生成/上传/在飞上限、每秒新块令牌桶、LRU 归还、失败冷却；槽位 36 | `T3-DIAG` 的 `在飞/待传/失败/常驻`；`TerrainStreamerTest` |
| 地形自阴影 | `HorizonMap` + `BakedHorizonShadowSource`，实测 42.8% 单向变暗 | `design/terrain-horizon-shadow.md` |
| 地貌公式上 GPU | 两份 `.glsl` 各有一份自足 `psLf*` 块，`supportsGpuPath` 的地貌闸门已删 | `PlanetSurfaceLandformParityTest`、`P2-B5b` |
| 逐天体大气剖面 | `AtmosphereProfile`（标高/τ/云壳/臭氧），地球与火星地平线色 R−B 差 0.40 | `AtmosphereProfileTest`、`AtmosphericSkyProfileTest` |
| 真实高程 DEM 链 | 贴图行序镜像已修，87 m 上下底色 A/B 逐通道差 0.0/255 | `P2-B4`、[BUG-0154 §10.9](../bugs/BUG-0154-low-altitude-window-shows-sky-only.md) |
| 天空光学（Kotlin 一半） | 臭氧 Chappuis、多次散射 +12% 封顶、阴天 26% 压暗 / 38% 去饱和 | `SkyOpticsTest` 9 例 |

### 1.2 明确的"只记账、暂不处理"

| 项 | 依据 |
| --- | --- |
| 气态行星画面细节（涟漪可辨 / 贴身云团轮廓 / 尺度随半径 / 风暴演化） | `P2-B9`，负责人 2026-11-23「先不做处理」 |
| 出舱「保持全景」 | 2026-11-27 负责人搁置，见 [修改报告](../changes/2026-11-27-egress-panorama-kept-and-forensic-view.md) |
| 空间音频 | 2026-11-21 决定不排期（等主体功能完成） |

### 1.3 文档漂移（本轮已订正，零开发成本）

| 文档 | 漂移 | 已改成 |
| --- | --- | --- |
| [`design/landing-and-terrain.md`](../design/landing-and-terrain.md) §10 | **S5 流式**行没有 ✅，但代码已有 `TerrainStreamer`（预算 / 令牌桶 / LRU / 失败冷却） | 标为「🔶 代码 + 单测已实现；`以 50 m/s 飞 3 min` 这条验收未测」 |
| [`design/petalwake-and-star-citizen-research.md`](../design/petalwake-and-star-citizen-research.md) §W3 | 写「穹顶可以升到 128×96」，暗示现状是 64×48 | 改成「现状已是 128×96 / 12 513 顶点；再抬高需先量建件时间与帧体」 |
| 同上 §W6 + §9 第 1 条 | 「云的动还是静」仍列未决，但已按「云与云影保持静止」实施 | 标注「已定：静止；W6 云影漂移暂不做」 |

---

## 2. 待做清单

每条格式：**服务原则 / 现状与缺口 / 判据（可判定）/ 前置 / 代价 / 关联资料 / 参考实现**。

### V1 · 一次构建回合把四件事镜像进两份 GLSL（✅ 2026-11-27 晚已做）

> **已完成**：四项（云带端口 48–50、W1 形状核、W2 受光、W7 天空）都进了
> `planetSurface.glsl` / `planetSurfaceLite.glsl`；bundle 1 268 719 B 含两个 `*Material`，
> 装机后 `GPU 窗面已接管窗 1 … 云量 0.44`、无 `NO_ENTRY`；同机位 A/B 云调制
> **2.952 / 3.33%**（基线 3.392 / 3.40%）。**未覆盖**：火星 / 金星的真实云带高度机位、真机。
> 证据与踩坑：[修改报告 §6](../changes/2026-11-27-cloud-deck-and-sky-optics.md)、
> [BUG-0167 §21](../bugs/BUG-0167-t3-has-no-volumetric-clouds.md)、
> [BUG-0124](../bugs/BUG-0124-silent-material-drop-on-shader-compile-failure.md)（第 2 次复现）。

> 以下为立项时的原文，保留以便对照判据。

- **原则**：P1（同一颗天体在两条画路必须是同一个世界）+ P2（换带不跳变）
- **现状与缺口**：Kotlin 侧四项全做完，GLSL 侧一项都没有 ——
  `planetSurface.glsl:1227` / `planetSurfaceLite.glsl:877` 仍是
  `PS_CLOUD_VOLUME_BASE_M = 2000.0`、`PS_CLOUD_VOLUME_TOP_M = 13000.0`；
  `PS_SKY_SCALE_HEIGHT_M = 8500.0`；两份文件里 grep 不到 `worley` / `ozone` / `overcast` / `multipleScatter`。
  后果：T2 GPU 窗面在火星（云 15–25 km）、金星（45–70 km）上把云画在地球高度；
  换带时"云的高度与天色"会跳一次（T1/T2-CPU/T3 是一套，T2-GPU 是另一套）。
- **要镜像的四项**：
  1. 云壳上下沿 → 走端口（`float3` 或两个 `float`），不要在 GLSL 里写常数；
  2. W1 形状核（反相 worley + 每格塔高 + 垂直剖面收顶）→ 与 `CloudField.Sampler` 同参数
     （含 `WORLEY_WEIGHT`、上下阈值两对）；
  3. W2 受光模型（多散射 + 高度环境光 + HG 相位）→ 与 `CloudField` 的纯函数逐项一致；
  4. W7 天空项（臭氧 `exp(−τ·airMass)`、多散射增益、阴天压暗/去饱和）→ 与 `SkyOptics` 逐项一致。
- **判据**：
  - 常量 / 公式镜像锁：照 `PlanetSurfaceLandformParityTest` 的先例，解析 `.glsl` 逐项比对
    Kotlin 常量（臭氧三通道、worley 权重与阈值、壳高度端口名）；
  - 模拟器同一机位（同一 `relief`、同一太阳高度角）：T2 GPU 窗面与 T2 CPU 回退光栅
    的**云首次出现高度**一致，并与 `T3-RIG: 大气剖面` 的 `云 15037–25062 m`（火星）落在同一档；
    窗面底色逐通道差 < 8/255 **只作参考** —— 两侧高度场不同源，这条不能单独当判据
    （P2-B5b 已修订过同一问题）；
  - bundle 打包无 `NO_ENTRY`；`.usda` 端口数量顺延不冲突。
- **前置**：`gpu-dual-path.mdc` 的两版纪律；先读
  [`knowledge-base/pico-emulator/06-api-surface.md`](../knowledge-base/pico-emulator/06-api-surface.md) §4.0.3（着色器图通道）
  与 `editor-asset/` 现有 `.usda` 的端口写法。
- **代价**：一次 bundle 打包回合（改 `.usda` → `gradlew.bat :editor-asset:packageDebugAssets`
  → `installDebug`，内部调 `spatialbundle.exe pack`；**不需要打开 Spatial Editor**）；
  四件事合并做才划算（否则四次回合）。
- **关联资料**：[`design/landing-and-terrain.md`](../design/landing-and-terrain.md) §8.5、
  [调研 §W1/W2/W7](../design/petalwake-and-star-citizen-research.md)、
  [BUG-0167 §20](../bugs/BUG-0167-t3-has-no-volumetric-clouds.md)、
  [`changes/2026-11-27-cloud-deck-and-sky-optics.md`](../changes/2026-11-27-cloud-deck-and-sky-optics.md) §5 未决 1
- **参考实现（许可已核）**：

  | 来源 | 许可 | 取什么 | 怎么取 |
  | --- | --- | --- | --- |
  | [`jjcm/petalwake`](https://github.com/jjcm/petalwake) | **MIT** | `CLOUD_FRAG` 的形状核、tower rise、多散射与相位写法 | 可移植代码；文件头写算法名 + URL + MIT + 日期，常量按我们的天空**重标定** |
  | [`shff/opengl_sky`](https://github.com/shff/opengl_sky) | **MIT** | Rayleigh/Mie 系数、云层 `smoothstep` 结构 | 已在用（`AtmosphericSky`）；GLSL 侧可对照 |
  | [`sixthsurge/volume-noise-generator`](https://github.com/sixthsurge/volume-noise-generator) | **MIT** | 3D 噪声 → flipbook PNG（`sampler2D` 三线性） | **只在真需要 3D 噪声时**用；平台无 `sampler3D` |
  | Hillaire 2020「A Scalable and Production Ready Sky and Atmosphere Rendering Technique」 | 公开论文 | 多散射解析近似（一条 `exp` 链，不需要 LUT） | 按论文实现，注释写出处 |

### V2 · 云可见度 vs 高度曲线（便宜，先量再调）— ✅ 已结案（2026-11-27 晚）

- **原则**：P2（"看得见"要有数字，不是感觉）
- **现状与缺口**：只有 30 km（68.7% 像素被调制）与 100 m（20.9%、净 **2.8/255**）两个点；
  高度与可见度的关系没有曲线，因此"该不该继续调 T2 云"没有依据。
- **判据**：同一落点、同一太阳相位，在 **87 / 100 / 300 / 1000 / 3000 m** 各做一次
  `surface gpu debug 0` vs `debug 3`（纯天空）A/B，记 `(平均调制量, >6/255 占比, p90)`，
  画成随高度单调的曲线；同时记 `足迹` 与 `云量`。
- **前置**：`surface gpu` 探针需 `DEBUG_PLANET_SURFACE_PROBE`；
  抬头/换机位纪律见 [`emulator-screenshot` §4.3](../../.cursor/skills/emulator-screenshot/SKILL.md)
  （**出舱后先 `avatar travel` ≥ 15 m**，否则看到船底）。
- **代价**：纯取证，约半小时；无代码改动。
- **关联资料**：[BUG-0167 §16.3–16.5](../bugs/BUG-0167-t3-has-no-volumetric-clouds.md)
- **参考实现**：无（这是本项目自己的量测）。

#### V2 结果（2026-11-27 晚，地球 23°N 10°E、抬头 30°、`sun phase 45`）

| 离地 | 足迹 | 天空占比 | 整窗均值（旧口径） | 整窗 `>6` | **天空像素均值** | 地面云影均值 |
| --- | --- | --- | --- | --- | --- | --- |
| 87 → 100 m | 5.889 m | 69.1% | 7.41 | 7.25% | **0.000** | 19.65（max 97） |
| 300 m | 17.67 m | 69.4% | 6.99 | 6.94% | **0.000** | 19.22（max 97） |
| 1 000 m | 58.888 m | 70.2% | 6.02 | 6.11% | **0.000** | 单调降 |
| 3 000 m | 176.7 m | 71.6% | 4.65 | 4.65% | **0.000** | 11.98（max 96） |
| 30 000 m | 1 766.7 m | 76.0% | 0.00 | 0.00% | **0.000** | 0.00（眼在云带之上） |

云量端口 0.44（`debug 7` 反解，见 §23.7）。

**三条结论**：

1. **旧口径的曲线不是云**：`debug 3` 把地面也画成天空，整窗相减在地面像素上量到的是
   "地面被替换"，所以它随高度下降只是**地面在画面里的占比**变化。
2. **天空像素上的云贡献在六个高度恒为 0（逐字节相同）**，地面只剩云影（12–20/255）。
   ⇒ 云影在、体积云体不在 —— 详见 [BUG-0167 §23](../bugs/BUG-0167-t3-has-no-volumetric-clouds.md)。
3. **不是"这个落点没云"**：同一套云场在 15°N 0°E 的 JVM 镜像给 0.72 平均不透明度，
   设备同机位仍是 0.000；换太阳相位（45 / 90）也不变。缺陷在 GLSL 侧。

⇒ **"继续调 T2 云"没有意义，先修"天空根本不画云体"**（新增 V2b）。

- **锁**：`SkyCloudRayVisibilityTest`（2 例）：过云站点天空平均不透明度 > 0.40、晴空站点 < 0.05、
  两者差 > 0.30。它绿而设备仍 0 ⇒ GLSL 侧；它红 ⇒ Kotlin 侧。

### V2b · T2 天空射线**不画体积云体**（V2 查出来的缺陷，必须先修）—— ✅ 已结案（2026-11-27 深夜）

> **结案**：根因是**基不一致** —— `sunDirectionBody` 用 `bodyFrameOf(到站船头)` 换进天体固定系，
> 而 `toBodyX/Y/Z` 一直在用默认的单位阵；两边差 180° 偏航 ⇒ 正午被判成夜面
> （`debug 35` 读 `dot = −0.885`），`day <= 0` 把天空射线的云整片丢掉。
> 修完同一机位（45°N 0°E、100 m、`sun phase 90`）天空像素 `debug 0` vs `debug 3`
> **99.2% 像素差 > 2/255，中位 14、p90 33、max 44**（修前 0.0%）。
> 详见 [BUG-0167 §25](../bugs/BUG-0167-t3-has-no-volumetric-clouds.md)；回归锁
> `SurfaceBandBodyAxesTest`（3 例）。
> **另一个副产品**：15°N 那一片本来就在副热带干区（`psCloudLatitudeGain` 给近 0），
> 修好后仍是"几乎晴空" —— 这是**对的**，不是没修好；取证要挑 45°N 这类湿区。

- **原则**：P2（画面）· 但根因在 P1 的"机制真的在跑"——积分器没跑
- **现象**：见 [BUG-0167 §23](../bugs/BUG-0167-t3-has-no-volumetric-clouds.md)。
  `debug 0` vs `debug 3` 在天空像素上**逐字节相同**（六个高度 / 两个站点 / 两个太阳相位）；
  云影正常（地面 12–20/255、max 97 ≈ `SHADOW_STRENGTH × 255`）；云量端口 0.44 正常；
  而 Kotlin 镜像 `GpuCloudMarch.compositeVolumeInto` 在同一几何下给 0.72。
- **已知的排除项**：云量早退、昼夜因子早退、`slabSpan`（手算 20° 仰角进入 5.8 km / 离开 37 km 有效）。
- **判决量**：`psCloudVolumeDensity` 的 8 个采样点是否全为 0。
- **做法**（需要构建回合）：
  1. `planetSurfaceLite.glsl` 加 **debug 29 = 天空射线云不透明度**（在 `psApplySkyCloudDecks`
     里把 `alpha` 直接输出，**放在 `day` 判据之前**），同样加进 `planetSurface.glsl`；
  2. `gradlew.bat :editor-asset:packageDebugAssets` → `installDebug`；
  3. 15°N 0°E、100 m、`sun phase 45` 读 debug 29：非零 ⇒ 问题在合成（颜色/透明度写回），
     全零 ⇒ 问题在密度（剖面 / 塔顶截断 / 形状场与 Kotlin 的某一处分叉）；
  4. 修完用同一机位 A/B：天空像素均值必须 > 0.5/255，且 23°N 10°E 仍为 0.000。
- **实际走的诊断档**（都已留在树里，`DEBUG_MODE_MAX = 32`）：
  `debug 30` = 云带 uniform 本身；`debug 31` = 视线在云带里的区间（R 进入 / G 离开 / B 长度）；
  `debug 32` = 天空射线 8 步中点密度（R 平均 / G 峰值 / B 昼夜因子）。
  三档合起来把 §23.9 的五个早退位逐个钉死：30 通 ⇒ 端口在；31 通 ⇒ 区间有效；
  32 的 **B 恒 0** ⇒ 昼夜因子 —— 这才是根因。
- **代价**：一次构建回合 + 一次机位取证；改动集中在两份 GLSL 的早退与 debug 档。
- **不做**：先别动云量 / 云带高度 / 受光参数 —— 现在读数不成立，调什么都归不了因。

### V3 · T3 天空穹顶改逐通道份额（让臭氧在落地视角真的可见）—— ✅ 已结案（2026-11-28 凌晨）

> **结案**：份额从标量改成**逐通道**，公式 `share_c = 0.18 × (τRayleigh_c + τMie) / luminance(w)`；
> 地球 `(0.105, 0.182, 0.378)`（B/R = 3.6）、火星 `(0.179, 0.180, 0.181)`（尘埃主导，**没有**地球蓝）、
> 无大气 / 缺剖面逐值退回 `(0.18, 0.18, 0.18)`。与计划的一处偏离：份额**不随太阳高度角变化**
> （它要被烘进顶点色，平台建网格 0.5–1 s/次，KB 06 §7.4），暮光的色相变化仍由地平线基色承担。
>
> **画面判据（模拟器已验证，地表 Stage 整幅）**：地球贴地出舱、`surface world ship off` + `terrain off`
> ⇒ 天顶 `(34.1, 63.0, 110.0)` **B/R = 3.23**、近地平线 `(139.9, 156.1, 171.6)` **B/R = 1.23**，
> 关掉穹顶后地平线以上逐条带 ≤ 0.4/255（这些像素全部来自穹顶）；火星同姿势天顶 B/R = 0.29 /
> 地平线 0.35 ⇒ 同色相压暗。旧标量口径下天顶 B/R 会与地平线相同（≈1.2），只暗不蓝。
>
> **取证坑**：贴地出舱后**飞船船体占满上半屏**（天顶像素其实是深绿近黑的船壳 `(7.5, 10.8, 6.4)`，
> 关穹顶画面也不变）。看天顶必须先 `surface world ship off`（必要时再 `terrain off`）。
>
> **未覆盖**：暮光臭氧的逐帧成分、窗内（舷窗）天顶读数（属 BUG-0164 复测）、真机。
> 详见 [`changes/2026-11-28-t3-dome-per-channel-shares.md`](../changes/2026-11-28-t3-dome-per-channel-shares.md)。

### V4 · W4 地形水滴侵蚀（离线烘偏移图，**叠加**到解析高度场）

- **原则**：P1（地形"怎么长"要成立；现在只有噪声起伏，没有水力成因）
- **现状与缺口**：未开始。
- **做法**：新增 `TerrainErosionOffset`（纯数据 + 双线性采样），
  在 `TerrainHeightField` 高度函数**末端加一项**；组合根一行注册。
  **不替换高度场**（几何 / 碰撞同源是不变量）。
- **判据**：沟谷深度分布出现长尾（p99 / 中位 > 3）；汇水线方向与坡向一致；
  `surface where` 高度变化 ≤ 8 m（上限常量可调）；侵蚀块与未侵蚀块交界**无台阶**（相邻采样差 < 0.5 m）。
- **前置**：① **范围拍板**（常用落点 4 km / 全球低分图）；② 与
  [`terrain-horizon-shadow.md`](../design/terrain-horizon-shadow.md) 的顺序（侵蚀改高度 ⇒ 地平线图必须后烘）。
- **代价**：新离线工具链（Python 或 JVM）+ 每天体每块一张图；只做 4 km 时成本可控。
- **关联资料**：[调研 §W4 / §9.3](../design/petalwake-and-star-citizen-research.md)
- **参考实现**：`jjcm/petalwake` **MIT** 的 `tools/terrain/bake.py`（`erode` / `thermal`）；
  算法本身是公开文献（Musgrave 1989 / Beyer droplet erosion），文件头写清出处。

### V5 · W5 地层悬崖 + 海岸剖面

- **原则**：P1（形态成因）+ P2（辨识度）
- **现状与缺口**：`TerrainRelief` 只有坑 / 谷 / 锥 / 丘；没有"地层"这一成因，
  悬崖是当前最缺、辨识度最高的形态；海岸只有高度阈值，没有沙滩/湿沙带与崖下陡降。
- **做法**：地貌类型加一档"地层崖"（厚度不等的岩层序列积分 → 阶梯崖 + 岩檐）；
  海岸由到岸距离场驱动海床剖面。**纯函数**，JVM 可测。
- **判据**：崖面坡度直方图出现峰（单峰，峰位 60–85°）；沙滩坡角上限 ≤ 8°；
  同一 `(天体, 纬度, 经度)` 在 T2/T3 两条路径的崖顶高度差 < 1 m。
- **前置**：V4 若先做，崖面必须在侵蚀之后叠加（否则侵蚀把崖面刻平）。
- **关联资料**：[调研 §W5](../design/petalwake-and-star-citizen-research.md)、
  [`design/landing-and-terrain.md`](../design/landing-and-terrain.md) §5.2
- **参考实现**：`jjcm/petalwake` **MIT**（`cliff_slope()` 的岩层序列积分）。

### V6 · 云色偏暗 / T2 云净贡献过小（读数口径 ✅ 2026-11-27 晚结案：**误诊**）

- **原则**：P2
- **结论（先看这条）**：「`光向·视线=-0.85(夜面)` 与几何反号」**不成立**，读数一直是对的。
  同一机位只改 `sun phase`：`90` → `1.00(日面)`、`45` → `0.71(日面)`、`-60` → `-0.87(夜面)`，
  与 `sin(相位)` 逐档吻合；`auto` 的 `-0.85` 说明**该落点真实几何下就在深夜**。
  当时被当作旁证的三帧亮度（默认 137.3 > `sun phase -60` 109.1）不足为据 ——
  同一次测量里 `sun phase 45` 的帧反而更暗（131.9），三帧自相矛盾。
  证据：[BUG-0167 §22](../bugs/BUG-0167-t3-has-no-volumetric-clouds.md)；锁：`SurfaceBandSunFacingTest`（4 例）。
- **已改的**：只修负零格式（正对晨昏线时 `-0.00` → `0.00`）+ 把符号推导写进 `sunFacingText` 的 KDoc，
  并注明本读数的分档阈值（0.05 / 0.5）**不是**接管门的夜面判据（`T2TakeoverGate.isNightSide`，`< −0.20`）。
- **剩下的一半（仍未做）**：T2 侧 100 m 云净贡献 **2.82/255**（20.9% 像素被调制）本身是真的，
  但"按夜面调亮"这个动机**不存在**了 —— 要加对比度必须先在**日面机位**（`sun phase 45`）量，
  夜面帧的云本来就该压暗。T3 侧基色用 `sunUp = sun·up`（本来就是对的）。
- **判据（改写后）**：`sun phase 45` 机位下云带区净贡献与「仰角」一同记录；
  同一机位 `sun phase 90` 不得读成夜面（已被 `SurfaceBandSunFacingTest` 锁死）。

#### 立项原文（保留对照，其中"反号"一条已被推翻）
- **关联资料**：[BUG-0167 §16.4](../bugs/BUG-0167-t3-has-no-volumetric-clouds.md)、
  [BUG-0158](../bugs/BUG-0158-surface-gpu-debug-modes-silent.md)（归因复核）
- **参考实现**：`jjcm/petalwake` MIT 的 powder 项 —— **但不要直接套**：
  本项目密度是 0–1 归一化，套上去整片发白（调研 §W2 已记）。

### V7 · 日盘 / 眩光尺寸口径（BUG-0168）—— ✅ 已完成（2026-11-28，方案 A 物理优先）

- **原则**：P2（"两个太阳"与角径漂移会直接毁掉真实感）
- **立项时的缺口**：`SunDisk.HALF_ANGLE_DEG` 与 `StarGlare` 的地板值是两套，近距离时不一致；
  T2 片元日盘另有一套写死的 `smoothstep(0.9990, 0.9997, mu)`。
- **判据（已满足的）**：同一恒星在 3 个距离上，日盘角径与 `2·asin(R/d)` 的相对误差 < 5%；
  窗内只出现一个亮核。判据原文写 `atan`，实现用 `asin`（真实投影是 `asin`，1 AU 处两者差 0.002°）。
- **实施摘要**：新增 `universe/SunAngularSize.kt` 作唯一来源；显示下限 0.6° → **0.15°**（生效边界 1.78 AU）；
  眩光改 `Θ = max(θ, G)` 只压亮度（`L·Θ² = G²`）；T2 加端口 `Default_51`（默认 0.26644）；
  T3 太阳盘换 `sharedBodyImpostorTexture` 并逐天体现算。
- **验证**：全量 4 218 例 / 0 失败（新增 `SunAngularSizeTest` 8 例）；bundle 解包含 `Default_51=0.26644`；
  `light` 读数 `视半角=0.27°`。**T3 太阳盘画面已于同日晚补取证**：贴图路线被
  [BUG-0216](../bugs/BUG-0216-t3-sun-disk-not-rendered.md) 推翻（平台对绑定基色贴图的 `UnlitMaterial`
  整批不画），改成 169 顶点径向扇面后，钉点机位量到圆形亮斑峰值 239、外径 ≈1.40°（与 `四边形=1.39°` 吻合）、
  径向剖面平滑单调、转 −6.5° 移 +139 px（21.4 px/°）⇒ `模拟器已验证`。
  **T2 舷窗内的地表着色器日盘仍未取证**（舷窗当前显示星空面）。
- **关联资料**：[BUG-0168](../bugs/BUG-0168-sun-glare-size-jumps-between-bands.md) ·
  [修改报告](../changes/2026-11-28-sun-disk-and-glare-angular-diameter.md)
- **参考实现**：无（本项目的角径口径自己定）。

### V8 · 夜面气辉 / 有大气与真空的区分（BUG-0161，待真机人眼）

- **原则**：P2
- **现状与缺口**：判据已定（有大气夜面 sRGB 36–51、真空 < 2/255），模拟器侧读数成立，
  **人眼未确认**；穹顶被别的东西遮挡时该判据会失效（BUG-0164 家族）。
- **判据**：真机夜面窗内取样：有大气 36–51、真空 ≤ 2；同帧星点仍可见。
- **关联资料**：[BUG-0161](../bugs/BUG-0161-night-ground-sky-looks-airless.md)、
  [BUG-0164](../bugs/BUG-0164-window-sky-ignores-dome-color.md)
- **参考实现**：无（气辉量级按 OI 557.7 nm 公开资料取值，已在常量注释里）。

### V9 · 阴天是全局还是逐方向（**待决策**）

- **原则**：P2
- **现状与缺口**：现在是按天体云量**全局**压暗 26% / 去饱和 38%；
  逐方向（云正下方更暗）更真实，但会与云穹顶**双重计数**，除非把云穹顶从"叠加"改成"替换天空"。
- **判据（若做）**：同一太阳高度角，云量 0→0.9 时天空辐照单调下降；
  云正下方与晴区的地面亮度差落在设计档（避免"补丁状明暗"）；无双计（把云穹顶关掉时地面亮度不变）。
- **前置**：**必须先定口径**，否则两边都做、代价都付。
- **关联资料**：[`SkyOptics.kt`](../../app/src/main/java/com/spacetraveler/surface/SkyOptics.kt)、
  [修改报告 §5 未决 3](../changes/2026-11-27-cloud-deck-and-sky-optics.md)

### V10 · 云穹顶角分辨率再升 —— ✅ **量完不改（2026-11-28）**

- **原则**：P2
- **结论**：**保持 128×96（12 513 顶点，格 2.8°×1.9°）**。折线边当前**测不出来**，
  整体翻倍要付 2.24× 建件代价却只把弦长 ~55 px → ~37 px（仍高于 30 px 判据）。
- **实测**（钉点 60°S / 30°E，云量 0.44，5 m 停靠出舱、抬头 21°）：

  | 量 | 值 |
  | --- | --- |
  | 云穹顶顶点 / 后台烘焙 | 12 513 / 6 582、10 429、16 099 ms（三次，均不进帧） |
  | 云团粒子 | 44 400 顶点 / 7 644–8 505 ms |
  | 云开/关 A/B | Δ 均值 **49.2 级**、云区 **35.7%** 像素 |
  | 云边等高线拐角 | 中位 **10.1°**，76% < 20°，> 50° 仅 **4%**（网格折角会是 30°–90° 簇） |
  | 二阶差分自相关 | 预测的 2.8° 弦长（~50–60 px）处**无峰**，单调 0.55 → 0.37 |
  | 直线段长度 × 屏幕仰角 | 相关 **−0.35**（越靠天顶越长）= 真实斜距几何，网格应当相反 |

- **为什么不升**：轮廓已交给云团层（`CLOUD_DOME_BASE_ALPHA_SHARE = 0.2` 的穹顶只当底色）。
  若将来真机 / 用户报"云边是折线"，正确的下一步是**只加方位段**（128 → 240）或继续把轮廓移给云团层，
  不是两个方向一起翻倍。
- **关联资料**：[修改报告](../changes/2026-11-28-cloud-dome-resolution-measured.md)、
  [BUG-0167 §25](../bugs/BUG-0167-t3-has-no-volumetric-clouds.md)

### V14 · 云场最低频尺度 > 可视天空 ⇒ 落点处云量"非零即满"（V10 副产品）

- **原则**：P1（模拟口径）/ P2（观感）
- **现状与缺口**：`CloudField.envelopeField` 最低频 **2 715 km** 一格，而贴地可视天空半径约 1 000 km
  ⇒ 整片天空的包络近似常数：同一云量 0.44 下，一个落点要么**满天是云**（60°S/30°E），
  要么**整片晴空**（0°N/180°E，实测 0/16 380 方向有云），几乎没有"半片天有云"。
  这与 T1 轨道视图**因果一致**（同种子同包络），所以不是缺陷，是配方尺度问题。
- **判据**：贴地抬头，云区占画面比例落在 **10%–60%** 的落点占比 ≥ 50%（当前约三成落点落在两个极端）。
- **代价**：改包络的频率构成会同时影响 T1 / T2 CPU / T2 GPU / T3 穹顶 / T3 云团五条路径 ⇒
  必须一次配方级 A/B（同种子对比轨道与贴地）。
- **列在这里的理由**：不要在 V10 这种"收口"里顺手改它（属于 P1 级配方改动）。
- **关联资料**：[BUG-0167 §25](../bugs/BUG-0167-t3-has-no-volumetric-clouds.md)、
  [修改报告 §2.3](../changes/2026-11-28-cloud-dome-resolution-measured.md)

### V15 · 远云缺失 + 边缘半透明（P1/P2/P3/P4份额 **全部落地**，远带**形状**待做）

- **原则**：P2（画面）/ P1（云的远近因果）
- **结论**：用户「云太近、天空太远」的根因不是粒子不够，而是云穹顶的 **8° 仰角门**
  把 90 km 以外的云整条裁掉（仰角就是距离：`d = 云高 / sin ε`）。8° = 2 km 云底在 14.4 km、
  13 km 云顶在 93.4 km；地平线极限在 0.72°–1.83°。云团粒子的 `MIN_ELEVATION_RAD = 2.5°`
  是死参数（2.5°–8° 被同一个包络判晴空）。
- **本轮已落地（2026-11-28）**：
  1. **P1 远云带** ✅ 1.2°→3.0° 开门 + `farBandOpacityCap`（3° 0.36 → 24° 1.0）；
  2. **P2 顶点地平线偏置** ✅ 0–8° 行数 4 → 17（0.45°/行），同 12 513 顶点、烘制成本不变；
  3. **P4 份额部分** ✅ `domeAlphaShare`（≤6° 为 1.0、6°–12° 退到 0.2）—— P1 能看见的前提；
  4. **P3 云团软边** ✅ 4 环 49 顶点、alpha 上限 0.94、逐顶点细节密度
     （[`changes/2026-11-28-cloud-puff-translucent-edges.md`](../changes/2026-11-28-cloud-puff-translucent-edges.md)）。
  5. **P0 探针**：仍未做（「绑贴图整层不画」是否只由缺 `uv0` 引起）。
- **判据达成情况**：
  - 0–8° 连续云带：**达成**（条带 alpha 0.25–0.45、p50 0.42、饱和 0%）；
  - 云斑可辨：**未达成** —— 行内 p90−p50 ≈ 8 级、水平剖面 134–136 逐像素几乎常数 ⇒
    整条带是一片薄纱。根因是**云场最低频 2715 km（V14）+ 方位 2.8° 带限**，不是顶点数
    （P2 已经把 0.45°/行备好，没有内容可分辨）；
  - 云片沿半径 alpha 严格递减：**已锁**；逆光侧更亮：**未做**。
- **下一步（按收益排序）**：(a) 给 `CloudField` 加一档 1–3° 尺度的远场细节倍频
  （改配方，须按 V14 单独 A/B）；(b) 只在地平线带加密方位顶点（变密度网格，三角形数上涨）。
  建议 (a)：顶点已经够了，缺的是内容。
  ⇒ **"白墙"那一半已由下文 V16（空气透视层）解决**（远云被洗向天空色）；
  本项剩下的只是"远带有没有可辨的云斑"，与空气透视正交。
- **P3 的取证缺口**：T3 的分流白名单不含 `sky puffs`，粒子层单独 A/B 拿不到 ⇒
  「实心 / 半透明**像素**份额」仍未量化（只有几何侧 18.4% / 45.7%）。
- **关联资料**：[`design/cloud-lod-and-translucency-research.md`](../design/cloud-lod-and-translucency-research.md)、
  [`changes/2026-11-28-far-cloud-band-and-horizon-vertex-bias.md`](../changes/2026-11-28-far-cloud-band-and-horizon-vertex-bias.md)、
  [BUG-0167 §28–30](../bugs/BUG-0167-t3-has-no-volumetric-clouds.md)

### V16 · 空气透视层（T3 云前那段空气）—— ✅ T3 已落地（2026-11-28），T2 未接

- **原则**：P2（画面）→ P1（云的远近因果）
- **结论**：远云"白墙"的另一半根因是**云前面那段空气没画**（`compositeVolumeInto` 的 haze 在
  云穹顶路径上传 0）。补法不是给云加颜色，而是单独一层"天空色薄片"：
  颜色 = `地平线色 × 份额`，α = 沿视线到云带中面的消光。
  **空白天区逐像素不变**（`天空·(1−α) + 天空·α = 天空`），云被洗淡 —— 这是本层的验收前提。
- **本轮已落地**：
  1. `surface/AerialPerspective.kt`（4 个纯函数）+ `surface/adapter/AirDomeMesh.kt`（3185 顶点）；
  2. 半径份额 **0.25**（比云团粒子最内壳 0.27 靠内 ⇒ 画在所有云之后；比地形远）；
  3. **剖分必须与天穹逐段相同**（64×48）—— 用云穹顶的地平线加密剖分会在地平线差 3–4/255；
  4. `MAX_ALPHA = 0.62`、路径只到云带中面、`MIN_SIN_ELEVATION = 0.03`（与 `SkyOptics` 同档）；
  5. 独立开关 `sky air` / `surface world air`（不跟云联动，否则恒等没法量）；
  6. 夜间整层退场（`SkyDome.setOpacity(dayFactor)`，否则气辉底光洗灰星星）。
- **判据达成情况**：
  - 空白天区恒等：**达成**（云关、白昼、`avatar travel 25` + `ship off`，均差 **0.008**、>8 级 0.00%）；
  - 远云被洗淡：**达成**（云开同机位，均差 **5.910**、>8 级 30.67%，差分布在云带行块）；
  - α 上限生效：**达成**（`alpha>0.02 占比=100.0% max=0.620 mean=0.412`）。
- **缺口**：
  - **T2 窗面没接**（`planetSurface*.glsl` 一行没动）⇒ 舷窗内外不一致，要一轮构建；
  - `MAX_ALPHA` 只有推理依据，未做 0.55 / 0.62 / 0.72 三档 A/B；
  - 地形远景的"雾洗"不归这一层（地形在它前面），仍走 `SkyOptics` 雾饱和色；
  - 没有多次散射、没有 LUT（与 V10 的结论一致：当前没有性能理由）。
- **关联资料**：[`changes/2026-11-28-aerial-perspective-air-dome.md`](../changes/2026-11-28-aerial-perspective-air-dome.md)、
  [`design/sky-scattering-and-ambient-research.md`](../design/sky-scattering-and-ambient-research.md) §3.2 / §7 候选 B、
  [BUG-0167 §31](../bugs/BUG-0167-t3-has-no-volumetric-clouds.md)

### V11 · 星系底盘烘焙搬 GPU（ADR-0022 第一项，仍未执行）

- **原则**：P2
- **现状与缺口**：`GalaxyModelBake.PLATE_SIZE_PX = 32`，被 CPU 成本倒逼
  （模拟器 128² 需 15 s、256² 需 79 s，只有 32² 的 1.3 s 能塞进光斑窗口）⇒ 底盘分辨率受限，
  近看只剩"一格一格的亮斑"。
- **判据**：128² 烘焙 ≤ 3 s（光斑窗口）或整体挪后台不阻塞进档；
  30 m 外底盘旋臂可辨（连拍 A/B）；退档时无空窗帧。
- **前置**：平台离屏/后处理入口的既有结论（KB 06 §4.0.2）—— 先确认能出图再谈分辨率。
- **关联资料**：[ADR-0022](../architecture/ADR-0022-gpu-render-share-order.md)、
  [`changes/2026-11-16-gpu-render-share-order.md`](../changes/2026-11-16-gpu-render-share-order.md)
- **参考实现**：[`OpenSpace/OpenSpace`](https://github.com/OpenSpace/OpenSpace) **MIT**
  （impostor / 按距离淡入淡出的思路，**只读思路不拷代码**：C++/OpenGL 与 Spatial SDK 不通用）。

### V12 · T2 CPU 回退光栅的单次成本（BUG-0116，已量化未修）

- **原则**：P2 的兜底（主路径已走 GPU；只在足迹太小 / 眼在球内 / 材质加载失败时回退）
- **现状与缺口**：单次光栅化 15–20 ms → **约 80 ms**；`normalAt` 占八成（45 层噪声 / 180 次采样）。
- **判据**：单次光栅化 ≤ 25 ms（`ST/t2Raster`）；回退路径下的帧体 < 40 ms。
- **做法候选**：法线改解析式（与高度函数同源求导）或按块缓存；先把 `normalAt` 的采样数与
  LOD 频带对齐（现在按最外层频带全算）。
- **关联资料**：[BUG-0116](../bugs/BUG-0116-terrain-field-replacement-quadruples-t2-raster-cost.md)
- **参考实现**：无（成本优化，不引外部代码）。

### V13 · 性能门槛与真机预算（不是"效果"，但是验收前提）

- **现状**：`design/landing-and-terrain.md` §9 四项**仍空**：单块生成耗时、地形 GPU 占用（SPR 池）、
  同屏地形顶点 ≤ 8 万、**真机帧率 / 发热**。
- **本轮已知的模拟器读数（不可当真机预算）**：火星 300 km GPU 路径帧体均 **21.8 ms** /
  26.8 fps（2026-11-23）；T3 36 块时 `FRAME: 帧体=12 ms`（2026-11-18）；
  4K 贴图后台注册 **6.4 s**；`porthole list` 排队 **1.8 s**。
- **判据**：真机上按 `res` + `perf` 采 3 档（舱内 / T2 / T3），每档 ≥ 60 s；
  帧体 p95 与发热写进 §9 表。
- **关联资料**：[`loop2-audit`](../review/loop2-audit-2026-11-27.md) §四、
  [`loop3-audit`](../review/loop3-audit-2026-11-27.md) §四、
  [ADR-0030](../architecture/ADR-0030-kotlin-vs-native-hot-paths.md)（Kotlin→C++ 迁移时机）

### 2.x 未验证清单（有代码，缺判据；不要重复实现）

| 项 | 缺什么 | 判据在哪 |
| --- | --- | --- |
| 云团塔高 / 银边（W2 形态） | 模拟器分辨率不够，人眼判读 | [BUG-0167 §19.4 第 3 条](../bugs/BUG-0167-t3-has-no-volumetric-clouds.md) |
| 火星云带 15–25 km 的画面后果 | 斜距更长、足迹更大；`MIN/MAX_FOOTPRINT_M` / `MARCH_STEPS` 按地球标定 | 修改报告 §5 未决 4 |
| 地形自阴影真烘焙的常驻成本 | 只验过单向变暗比例 | `design/terrain-horizon-shadow.md` |
| 海面 / 水面观感 | 观察中（`BUG-0153`） | 该记录 §复测清单 |
| 地形跟随 / 旧场景清除 | 观察中（`BUG-0127`） | 该记录 §复测清单 |
| 云细节（侵蚀地板） | 观察中（`BUG-0136`） | 该记录 §复测清单 |

---

## 3. 建议批次与顺序

| 批 | 内容 | 为什么这个顺序 | 状态 |
| --- | --- | --- | --- |
| **A 一致性** | V1（四项 GLSL 镜像 ✅）→ **V3（逐通道穹顶 ✅ 已结案：地球天顶 B/R 3.23 vs 地平线 1.23）** | 先把"同一个世界两套口径"消掉，否则后面每个效果都要做两遍 | V1 ✅ / **V3 ✅** |
| **B 度量** | V2（云可见度-高度曲线 ✅ 已结案：**天空像素恒 0，缺陷在 GLSL**）→ **V2b（✅ 已结案：根因 = `toBodyX/Y/Z` 与 `sunDirectionBody` 不同基）** + V6（`光向·视线` 读数口径 ✅ 已结案：**读数本来就对**，只修了负零） | 便宜、无代码风险；结论是"先修云体，别调参"（V2b 排到 A 之前） | V1 ✅ / V6 ✅ / V2 ✅ / **V2b ✅** |
| **C 地形形态** | V4（侵蚀，需先定范围）→ V5（地层崖/海岸） | 需求方明确要"地形生成"；两者叠加顺序必须先定 | 未开始 |
| **D 画面收口** | **V7（日盘口径 ✅ 已结案 2026-11-28）→ V10（穹顶分辨率 ✅ 量完不改 2026-11-28）**→ V8（真机气辉）→ V9（阴天逐方向，待决） | 都是小改动，但要有 A/B 判据 | V7 ✅ / V10 ✅ / 其余未开始 |
| **E 性能** | V13（真机预算）→ V11（星系底盘 GPU）→ V12（回退光栅） | 真机预算决定后面所有"能不能加"的结论 | 未开始 |

---

## 4. 待决策（下一轮开工前需要拍板）

| # | 决策 | 影响 | 建议 |
| --- | --- | --- | --- |
| 1 | **W4 的范围**：常用落点 4 km / 全球低分图 | 成本与一致性（走到边缘会不会看到"没刻过的地"） | 先做 4 km，判据通过再谈全球 |
| 2 | **云的动 / 静**（W6 前置） | 若云永远静止，云影漂移**不做**（会出现"云不动、影在跑"） | 保持静止（已按此实施） |
| 3 | **阴天全局 / 逐方向**（V9） | 逐方向要改云穹顶的合成方式（叠加→替换） | 先全局；逐方向等 V1 之后再说 |
| 4 | **W1 的 worley 用在哪几层** | 四层全开会让 T2 片元成本涨 3–4 倍 | 只在 T3 顶点 + T2 最低两层 |
| 5 | **W2 的标定基准**：地平线色 / 天顶色 | 决定阴天时云偏灰蓝还是偏暖 | 地平线色（与 `groundSkyLook` 同源） |
| 6 | **C++ 迁移时机**（ADR-0030） | 决定 V12 / 星图主线程残留 / 4K 注册是否值得先做 Kotlin 优化 | 等真机预算采完再定 |

---

## 5. 明确不做 / 风险（下一轮不要踩）

| 不要 | 理由 |
| --- | --- |
| 把 T3 云改成贴图层 | 平台实测绑 `setBaseColorTexture` 后整层不画（BUG-0167） |
| 照抄 Petalwake 的 4096² 离线高度场 / 7 环 229 k clipmap | 会推翻"几何 / 碰撞同源"；面向桌面独显，XR 立体渲染带宽不同量级 |
| 做 VDB / 体积纹理（`sampler3D`） | 平台无 `sampler3D`（KB 06 §4.0.2） |
| 引入 Bloom / Vignette / 色调映射 | 主画面后处理**没有入口**（`gpu-dual-path.mdc`） |
| 移植 `CelestiaProject/Celestia` 的代码 | **GPL-2.0**，强传染，与参赛/商业化冲突（只可读公开说明） |
| 用 [`holooooo/webgl-seascape-video`](https://github.com/holooooo/webgl-seascape-video) 的代码 | **许可未确认**，按"不可商用"处理（只可作观感参照） |
| 从 `REASource/` 或任何商业游戏提取资源 / 常量 | `algorithm-provenance.mdc` 硬约束 |
| 拿模拟器帧率填真机预算 | 模拟器数字只能当调试记录 |
| 出舱后不 `avatar travel` 就抬头取证 | 看到的是船底（BUG-0167 §20.5），会把"视线被挡"误判成"没渲染" |
| 拿 `debug 0` 减 `debug 3` 的**整窗**均值当"云的调制量" | `debug 3` 把地面也画成天空，地面像素上量到的是"地面被替换"，与云无关（BUG-0167 §23.4） |
| 把 `debug 7` 的像素值直接当线性云量 | 窗面输出经线性 → sRGB 编码，174/255 是线性 0.44，不是 0.68（BUG-0167 §23.7） |

---

## 6. 下一轮起手动作（可直接照做）

**V3 已于 2026-11-28 凌晨结案**（逐通道穹顶：地球天顶 B/R = 3.23 vs 地平线 1.23，火星同色相压暗，
见 [`changes/2026-11-28-t3-dome-per-channel-shares.md`](../changes/2026-11-28-t3-dome-per-channel-shares.md)）。
V2b 已于 2026-11-27 深夜结案（根因 = `toBodyX/Y/Z` 与 `sunDirectionBody` 不同基，见
[BUG-0167 §25](../bugs/BUG-0167-t3-has-no-volumetric-clouds.md)）。
A / B 两批的"同一个世界两套口径"到这里只剩**臭氧的逐帧成分**（份额是会话级常量，未做逐帧）。

**V7 已于 2026-11-28 凌晨结案**（角径三带统一到 `SunAngularSize` 的物理值，显示下限 0.6° → 0.15°，
眩光只压亮度不放大几何，见 [`changes/2026-11-28-sun-disk-and-glare-angular-diameter.md`](../changes/2026-11-28-sun-disk-and-glare-angular-diameter.md)）。
它的**画面侧**（T2 / T3 屏幕直径 A/B）仍未取证，是下一轮顺手可以补的一件小事。

**V10 也已在 2026-11-28 结案为「量完不改」**：128×96 的云边折痕测不出来（拐角中位 10.1°、
2.8° 弦长处自相关无峰、段长与仰角负相关 0.35），整体翻倍要付 2.24× 建件代价却换不到判据达标，
见 [`changes/2026-11-28-cloud-dome-resolution-measured.md`](../changes/2026-11-28-cloud-dome-resolution-measured.md)。

按原则排序（P1 模拟 → P2 画面 → P3 交互），**没有真机时**的下一步候选：

| 候选 | 为什么它可以排下一项 | 代价 |
| --- | --- | --- |
| **V7 尾项 · T2/T3 日盘画面取证** | 端口与读数已对，缺一次"窗内量屏幕直径"；判据是数值 | 小；先解决"舷窗当前显示星空面"的取景问题 |
| **W6 剩余 · 云量重标定**（W 系列，不在 V 里） | P2 画面；V2b 修好后云"真的画出来了"，现在才有归因条件 | 中；要连拍多机位 |
| **V14 · 云场包络尺度**（V10 副产品，新） | P2 画面；现在知道"非零即满"是尺度问题而不是通道问题 | 中；配方级 A/B，同时影响轨道与贴地五条路径 |
| **V15 · 远云带 + 边缘半透明**（新，2026-11-28 调研） | P2 画面；用户直接反馈，且 P1 步是纯函数、无构建回合 | 小→中；先做远云带（alpha 封顶 + 门下探） |
| **V12 · 回退光栅（CPU 路径）** | P1/P2 的代价项；没有真机预算时先不动 | 大；等 V13 真机预算 |

**如果还是先做 V 系列画面收口**：V10 已结案，剩下最小的是 **V7 的 T2/T3 屏幕直径取证**，
顺带可用同一套连拍流程量 V14 的"云区占画面比例"基线。

1. 读本文件 §2 对应条目，按 `gpu-dual-path.mdc` 先判"这条改动是不是非要着色器图"
   —— 只要能落在 Kotlin 建网格 / 常量上，就**不需要** asset bundle 构建回合；
2. 先跑相关锁（`AtmosphereSkyTest` / `SurfaceAmbientLightTest` / `SkyCloudRayVisibilityTest`）
   确认基线全绿，再在同一机位留基线帧；
3. 取证一律带"穹顶 A/B"：`surface world dome on|off`、`ship on|off`、`terrain on|off`
   —— 不做 A/B 时，船壳 / 地形会伪装成天空（本轮已踩过一次）；
4. 收尾：设计改动按 `design-change-report.mdc` 写修改报告，
   按 `maintain-index.mdc` 跑 `python tools/index/build_index.py --check`。

---

## 7. 相关位置

| 内容 | 去哪看 |
| --- | --- |
| 体积云 / 地表 / 环境光照的对标调研（W1–W7、许可判定） | [`design/petalwake-and-star-citizen-research.md`](../design/petalwake-and-star-citizen-research.md) |
| 地形数据模型、分带、流式、预算 | [`design/landing-and-terrain.md`](../design/landing-and-terrain.md) |
| 云的历次实测与调参 | [`bugs/BUG-0167`](../bugs/BUG-0167-t3-has-no-volumetric-clouds.md) |
| 缺口补全计划（P2-B9 等） | [`plans/2026-11-22-gap-closure-plan.md`](2026-11-22-gap-closure-plan.md) |
| 本轮改动（云带高度 / 仰角 / W7 Kotlin 一半） | [`changes/2026-11-27-cloud-deck-and-sky-optics.md`](../changes/2026-11-27-cloud-deck-and-sky-optics.md) |
| 抬头 / 位移取证纪律 | [`.cursor/skills/emulator-screenshot/SKILL.md`](../../.cursor/skills/emulator-screenshot/SKILL.md) §4.3 |
| 热路径迁移（Kotlin vs 原生） | [`architecture/ADR-0030`](../architecture/ADR-0030-kotlin-vs-native-hot-paths.md) |

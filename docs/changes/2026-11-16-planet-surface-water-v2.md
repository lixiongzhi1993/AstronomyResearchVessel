# 修改报告：行星表面 painter 转到 GPU（水面 v2 + 陆地 v2）

- 日期：2026-11-16
- 触发：负责人要求「"星系底盘 → 行星表面 painter → 地形"渲染工作交由 GPU 处理，并参考
  [`webgl-seascape-video`](https://github.com/holooooo/webgl-seascape-video/blob/main/episodes/01-realistic-seascape/interactive.html)
  做星体地表渲染升级」
- 影响面：设计（地表着色口径）· 代码（`editor-asset` 的 GLSL、`surface` 的探针与配方、`debug` 的指令档位）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计 | 地表颜色 = 高度查色板 + Lambert（CPU 光栅与 GPU 同构） | GPU 档在色板之上再加**足迹带限细节 / 坡度岩石 / 峰顶 / 软终结线 / 临边大气**五项；CPU 档不跟进（只保证几何与分段配色可比） | 参考工程四项做法 + 本项目足迹量级（64 m–184 km/px） |
| 2 | 设计 | 水面 = 反射天空 × 菲涅尔（v1 极简） | 水面 v2：波浪法线按足迹带限、Schlick 菲涅尔、双叶太阳高光（窄叶直反射 + 宽叶碎光）、深度吸收、近岸泡沫 | 参考工程 §①–④ |
| 3 | 设计 | 水深按「占高程振幅的比例」归一化 | 水深用**米**（`depthM = max(−height, 0)`），水色按 `1 − exp(−depthM / 220 m)` 饱和 | [BUG-0121](../bugs/BUG-0121-water-depth-normalized-by-amplitude.md)：比例归一化把整片大陆架压在浅水 ⇒ 岸带橙褐 |
| 4 | 设计 | 水下底质 = 陆地反照率 | 水下底质 = `mix(陆地反照率, 湿沙常数色, 0.65)`，再按同一套光照受光 | 色板是给陆地配的，直接用水下必然出泥色 |
| 5 | 设计 | 命中点法线 = 视线方向（错） | 法线 = 球心 → 命中点；视线单独保留 | [BUG-0120](../bugs/BUG-0120-hit-direction-used-view-vector.md) |
| 6 | 接口 | `surface gpu debug 0..8` | 扩到 `0..9`，新增 **9 = 陆地细节体检**（R 细节倍率 / G 坡度岩石 / B 临边大气） | 五项新做法需要能单独出图验收 |

## 2. 每条变更的展开

### 2.1 陆地 v2 的五项做法（GPU 档独有）

- **原来的设计**：`docs/design/landing-and-terrain.md` §5.5 的 B 方案只说"片元着色器可选"，
  没有写清片元里到底算什么；实际实现只有"高度 → 色板 → Lambert"。
  在 3R 视距（9 km/px）下，整颗行星的陆地是**一块平涂的绿色**。
- **新的设计**（`planetSurface.glsl` 的"陆地表面 v2"一节，`planetSurfaceLite.glsl` 同构）：

  | 做法 | 参数 | 为什么是这个值 |
  | --- | --- | --- |
  | 足迹带限细节 `psLandDetail` | 三档单元 16 / 7 / 3 **像素**，权重 0.28 / 0.42 / 0.30，倍率 1 ± 0.28 | 采样频率写成 `radiusM / footprintM / 单元数` ⇒ 任何视距下颗粒都是同样像素密度，不会闪 |
  | 坡度岩石 | `slope = 1 − cos(法线偏离径向)`，0.06（≈20°）起、0.35（≈49°）饱和；岩石去饱和 0.45、亮度 × 0.82 | 用坡度而不是高度决定材质：陡坡露岩、平顶才有雪 |
  | 峰顶 | `heightRatio > 0.62` 起掺 `p4`，0.95 掺满，混比 0.55 × `(1 − rockiness)` | 陡崖不长雪（真实雪线按坡度让位） |
  | 软终结线 `psShadeTerrain` | `smoothstep(−0.06, 0.22, n·l)` | 真实大气让明暗过渡跨 10–20°，硬 `max(0, n·l)` 是"真空里的球" |
  | 临边大气 `psLimbHaze` | `mu = dot(法线, 视线)`，0.45 → 0.02 渐强，最大混比 0.80，散射色 `(0.42, 0.56, 0.80)` | 几何空气量 ∝ 1/μ；0.80 上限是为了不让地平线被雾吃成纯天空色 |

- **为什么改**：负责人明确要求按参考工程升级地表；而五项里"细节必须绑定像素足迹"这一条
  是**参考工程不能直接照搬、必须新增**的（它是一屏固定海面，波长是米级；
  本项目一像素 64 m–184 km，照搬米级波长就是满屏摩尔纹）。
- **影响**：GPU 档画面与 CPU 档不再逐像素可比（`SurfaceColorizer` 没有这五项）。
  A/B 只能比几何与配色分段，这一点写进了两份着色器的文件头。
- **没覆盖的**：体积云、Bloom（平台没有 `sampler3D`、没有主画面后处理入口，见 ADR-0022）；
  地形 v2 的"草丛 / 石块"级细节只在足迹 < 2 m 时由 CPU 路径负责，GPU 档不参与。

### 2.2 水面 v2

- **原来的设计**：`psShadeWater` 第一版只有 `mix(水体色, 反射天空, fresnel)`，且菲涅尔符号写反
  （[BUG-0119](../bugs/BUG-0119-water-fresnel-sign-inverted.md)），实际恒等于反射天空。
- **新的设计**：
  - 波浪法线 `psWaveNormal`：切平面四组波，波长 = `footprint × 3.2 × 1.78^i`、坡度 = `0.055 × 0.82^i`，
    坡度总和上限 ≈ 0.17（最大倾角 9.6°），再乘 0.55–1.35 的低频分组噪声避免规则网纹；
  - 菲涅尔：Schlick，`F0 = 0.02`，入射角余弦 = `dot(法线, 视线)`；
  - 太阳高光：`pow(n·h, 300) × 8`（直反射）+ `pow(n·h, 30) × 0.45`（碎光）；
  - 深度吸收：`shallowWater (0.06, 0.22, 0.26)` → `deepWater (0.012, 0.055, 0.095)`；
  - 近岸泡沫：`shore = 1 − smoothstep(0, 12 m, depthM)`，再用 4 足迹波长的带限噪声打碎。
- **为什么改**：负责人指定参考工程的写实海景；四项都是参考工程的核心做法。
- **影响**：只影响 GPU 档；CPU 降级路径（`surface gpu product off`）仍是平面色块。
- **没覆盖的**：水下折射（没有场景深度）、风力 / 洋流驱动（`waveStrength` 恒传 1.0）。

### 2.3 水深改用米（推翻 v1 的比例归一化）

- **原来的设计**：`depth01 = (seaRatio − heightRatio) / (seaRatio + 1)`，即"占整个振幅的比例"；
  水体最少掺 0.55、最多 0.92。
- **新的设计**：`depthM = max(−height, 0)`（`height` 本身就是"相对海平面的米数"），
  `waterFrac = 1 − exp(−depthM / 220)`，混合比 `mix(底质, 水色, mix(0.45, 0.97, waterFrac))`。
- **为什么改**：振幅约 1.2e4 m，而"看不见底"只需 200 m 级水深 ⇒ 真实过渡只占 `depth01` 的前 2%，
  其余 98% 的大陆架都停在"掺一半水"⇒ 海面读成橙褐泥地（[BUG-0121](../bugs/BUG-0121-water-depth-normalized-by-amplitude.md)，
  实测海面蓝>红+20 只有 59.1%）。改成米之后同一视距下 96.8%。
- **影响**：近岸带在 9 km/px 的远视距下被压到亚像素（这是**正确**的：远看就该整片蓝）；
  64 m 足迹下 220 m ≈ 3 像素，仍能看见浅滩。
- **没覆盖的**：220 m 是观感参数、不是物理量，真机上觉得"浅滩太少"就调小（见 BUG-0121 §9）。

### 2.4 命中点法线改用「球心 → 命中点」

见 [BUG-0120](../bugs/BUG-0120-hit-direction-used-view-vector.md)。这里只记设计含义：
**法线与视线是两条不同的向量**，任何"用视线当法线"的写法都会让
临边大气、水面菲涅尔、气巨临边昏暗同时静默失效。

### 2.5 调试档扩到 9

- `PlanetSurfaceShaderSurface.DEBUG_MODE_MAX`、`DebugCommandParser.DEBUG_MODE_MAX`：`8f → 9f`；
- `DebugCommand.kt` / `DebugSwitches.kt` / `PlanetSurfaceGpuProbe.kt` 的文档同步；
- 档 9 语义：`R = 细节倍率 − 0.72`（0.23–0.56 之间正常）、`G = 坡度岩石`、`B = 临边大气`。
  **全黑 = 三项都没生效**（参数没进来 / 被夹死），是"改了代码但画面没变"的第一道判据。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/design/landing-and-terrain.md`](../design/landing-and-terrain.md) | §5.5 补"GPU 档的五项做法"与"CPU 档不跟进、A/B 只能比分段" |
| [`docs/bugs/BUG-0119-water-fresnel-sign-inverted.md`](../bugs/BUG-0119-water-fresnel-sign-inverted.md) | 新增（同日自查） |
| [`docs/bugs/BUG-0120-hit-direction-used-view-vector.md`](../bugs/BUG-0120-hit-direction-used-view-vector.md) | 新增 |
| [`docs/bugs/BUG-0121-water-depth-normalized-by-amplitude.md`](../bugs/BUG-0121-water-depth-normalized-by-amplitude.md) | 新增 |
| [`docs/knowledge-base/pico-emulator/06-api-surface.md`](../knowledge-base/pico-emulator/06-api-surface.md) | §4.0.3 补"改 GLSL 后必须清 `.CacheData/MaterialCache`，否则 bundle 里还是旧二进制" |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 同会话五档掩膜（`debug 4 / 7 / 1 / 9 / 0`，`far` 预置） | 四边形 58.2%、命中 20.6%（水 14.7% / 陆 5.9%）；水面 RGB (49.0, 82.1, 99.5)、蓝>红+20 **96.8%**；临边 B 陆地均值 0.060、>0.25 仅 8.7% | `模拟器已验证` |
| 按深度分 8 箱（`far`） | 每箱蓝>红+20 在 93.6%–99.3%（修复前岸带是橙褐） | `模拟器已验证` |
| `near` 预置（96 m 足迹） | 4 箱蓝>红+20 在 95.1%–100%；细节倍率 mean 0.345（线性）、p5/p95 = 0.238/0.456 | `模拟器已验证` |
| CPU / GPU 产品路径来回切 | `surface gpu product off/on` 实时切换，无崩溃、无 ANR | `模拟器已验证` |
| JVM 单测（2026-11-16 补） | 新增 `PlanetSurfaceShaderParityTest`（4 条：常量同名同值 / 法线相对球心 / 米制水深 / 1–9 号调试分支）；`:app:testDebugUnitTest --rerun-tasks` 全量 **226 个 suite / 2177 条**，失败 0、跳过 0 | `JVM 已验证` |
| 真机（`planetSurface.glsl`） | 未跑 | `未验证` |

**未验证的部分**：

- 真机正式版着色器（模拟器一挂就冻渲染线程，KB C73）；
- 人眼观感（细节强度 0.28、岩石阈值 20° 是否合适）；
- 帧代价：五项新做法全在片元里，合计约多 20 次噪声求值/像素，模拟器上没有掉帧，**真机预算未测**。

## 5. 未决问题

1. **细节强度与岩石阈值要不要按天体类型分**：类地（湿润）岩少、荒漠（干）岩多，
   现在两处共用一套常数。要分就得给 `PlanetSurfaceRecipe` 加两个端口（改接口）。
2. **水下底质要不要分区**（沙 / 礁 / 泥）：现在是一个常数湿沙色。真要分区得给色板加第六段。
3. **临边大气在夜侧的强度**：现在由 `daylight = smoothstep(−0.15, 0.40, n·l)` 压暗，
   避免夜侧边缘发光；系数是否合适只能真机判断。

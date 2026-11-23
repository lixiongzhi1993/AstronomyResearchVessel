# 修改报告：气巨 / 冰巨外观分家 + 冰巨云顶拦落（阶段 2.3）

- 日期：2026-11-18
- 触发：用户反馈（新需求「太阳系内找对应天体直接做测试开发」的逐颗验证，见阶段 2.3）
- 影响面：需求 · 设计 · 代码（`celestial/appearance` / `surface` / `universe` / `tablet`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计修正 | 冰巨（天王星 / 海王星）没有独立外观预设，`surfaceKindOf` 只判 `GAS_GIANT`，冰巨落进 `TerrainHeightField`（被当成岩质，会长山脉 / 大陆 / 海岸线） | 冰巨单独映射 `PlanetKind.ICE_GIANT → PlanetSurfaceKind.ICE_GIANT`，外观走青蓝冰巨色板，降落停在云顶（禁位移） | 用户 2026-11-18「太阳系内找对应天体测试」+ 天文事实（冰巨是甲烷大气、青蓝色） |
| 2 | 需求新增 | 气巨与冰巨共用暖棕气巨色板，画面上无法区分木星 / 土星与天王星 / 海王星 | 新增 `PlanetPreset.ICE_GIANT`：青蓝主导色板（深蓝 / 青蓝 / 淡青 / 深海军蓝），几何仍复用气巨的纬向条带 + fBm 扰动 + 涡旋 | 天文事实（海王星 / 天王星甲烷大气呈青蓝）+ 阶段 2.3 验收口径 |
| 3 | 实现接线 | `GasGiantSurfacePainter` / `SphereProxy.buildBandedShell` 固定画暖棕气巨 | 二者新增 `kind: PlanetSurfaceKind` 入参，`PortholeSpace.ProxyBodySource` 携带 `surfaceKind` 一路传入 | 让「同一套条带公式、换一配色板」可复用，不复制一份冰巨着色器 |
| 4 | 降落模型 | `LandingVisualProfiles.forPlanet` 没有冰巨分支 | `ICE_GIANT` 与 `GAS_GIANT` 一起映射到 `cloudDeck(radiusM)`（最低带 = 参考壳 × 1.02，`displacementEnabled = false`） | 冰巨与气巨同为「云顶即表面」、无固体地表 |

## 2. 每条变更的展开

### 2.1 冰巨外观分家（`PlanetPreset.ICE_GIANT`）

- **原来的设计**：`PlanetPreset` 只有 `GAS_GIANT("gas-giant")`，冰巨天体（`PlanetKind.ICE_GIANT`）在外观侧没有对应预设，`PlanetAppearanceSource` / 球面代理一律走气巨暖棕色板。
- **新的设计**：新增 `PlanetPreset.ICE_GIANT("ice-giant")`，关键字段：
  - `kind = SurfaceKind.GAS`（仍用条带几何，不落到固体 `SurfaceKind.ICE` 的冰壳画法）；
  - 色板 `palette = [srgb(28,70,110) 暗带 · srgb(60,130,168) 中间调 · srgb(150,205,225) 亮带 · srgb(20,42,82) 涡旋]`，蓝主导（`蓝 ≥ 绿 ≥ 红`，与气巨 `红 ≥ 绿 ≥ 蓝` 方向相反）；
  - `bandFrequency = 6.0` / `bandTurbulence = 1.2` / `stormStrength = 0.4`（条带几何与气巨同构，只换配色与大气）；
  - `atmosphere = AtmosphereSpec(srgb(120,200,240), strength 0.7, rimPower 3.4)`（青蓝大气）。
- **为什么改**：冰巨的甲烷大气在可见光下呈青蓝色（海王星大暗斑、天王星高层雾带），沿用气巨暖棕会让天王星 / 海王星在舷窗里与木星 / 土星无法区分，违背「太阳系内找对应天体测试」的验收意图。
- **影响**：`PlanetAppearanceSource.appearanceOf(ICE_GIANT, …)`、`GasGiantSurfacePainter`（T2 曲壳）、`SphereProxy.buildBandedShell`（T1 球面代理）三处消费方全部吃到新色板。
- **没覆盖的**：天王星 / 海王星之间的进一步区分（如海王星大暗斑的具体形态、天王星的极向环带倾角）留待后续；本轮只保证「青蓝 vs 暖棕」这一档区分。

### 2.2 冰巨不再是岩质（`surfaceKindOf` 修正）

- **原来的实现**：`PlanetLanding.surfaceKindOf(planet)` 的 `when` 只写了 `GAS_GIANT → GAS_GIANT`，`ICE_GIANT` 没有分支，落到 `TERRESTRIAL / SUPER_EARTH / DWARF_PLANET → ROCKY` 那一档。后果：冰巨被 T3 地形带当成岩质，能长出山脉 / 大陆 / 海岸线，`advanceTerrainBand` 的 `if (surfaceKindOf != ROCKY) return null` 拦不住它。
- **新的实现**：`when (planet.kind)` 补 `PlanetKind.ICE_GIANT -> PlanetSurfaceKind.ICE_GIANT`。于是既有 T3 门（`PortholeEditorHost` 第 3258 行 `if (surfaceKindOf != ROCKY) return null` 与第 8315 行 `T3-GATE 退：<天体> 不是岩质（<kind>）`）从「漏拦」变成「正确拦截」。
- **为什么改**：冰巨与气巨同为无固体地表，不该进地形带；之前是 `surfaceKindOf` 的映射缺口，不是 T3 门的问题。
- **影响**：`land` / `planet` 摆位到天王星 / 海王星时，船停在云顶（`CloudLayer` 云带视觉档），不再生成岩质地表网格。
- **没覆盖的**：云顶「薄壳」内的近距视觉（云顶甲板下方的体量感）属气巨 / 冰巨共同的后续课题，本轮不展开。

### 2.3 着色器与球面代理带 `kind` 入参

- **原来的实现**：`GasGiantSurfacePainter` 与 `SphereProxy.buildBandedShell` / `bandedShellColorAt` 只接受天体与光照，配色固定取气巨。
- **新的实现**：三者新增 `kind: PlanetSurfaceKind = GAS_GIANT` 默认参数，内部经 `PlanetAppearanceSource.appearanceOf(kind, body)` 取对应色板。`PortholeSpace.ProxyBodySource` 增加 `surfaceKind` 字段，`proxyBodiesOf` 里填 `PlanetLanding.surfaceKindOf(planet)`，构建球面代理时透传。
- **为什么改**：冰巨与气巨共用同一套「纬向条带 + fBm + 涡旋」的零分配 `sampleInto` 公式，唯一差异是配色；复制一份冰巨着色器会让以后改条带公式要改两处（违反「删掉某功能模块其他不用改」的解耦判据）。
- **影响**：T1 球面代理与 T2 曲壳着色统一吃到 `ICE_GIANT` 色板，`symbols.md` 无需新着色器文件。
- **没覆盖的**：无。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/changes/2026-11-18-real-solar-system-and-black-hole-test.md` | §2.3 与分阶段计划表「阶段 2.3」由「待做」改「✅ 已实施」 |
| `docs/changes/README.md` | 追加本报告一行索引 |
| `docs/index/files.md` | 追加 `IceGiantSurfacePainterTest.kt` 一行（见 `maintain-index` 结账） |
| `docs/glossary.md` | 无需改（「冰巨星」口径已在 §7 覆盖） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 单测 `IceGiantSurfacePainterTest`（4 例） | ①冰巨映射 `ICE_GIANT` 预设且仍是 `SurfaceKind.GAS`；②色板每段 `蓝 ≥ 绿 ≥ 红`；③球面代理同方向下冰巨 `blue > red`、气巨 `red > blue`（方向相反）；④视觉档 = `CLOUD_DECK` 且 `displacementEnabled = false` | 模拟器已验证（JVM 纯函数锁） |
| JVM 单测 `LandingVisualProfileTest` / `SolarSystemTest` 更新 | 木星 / 土星 → `GAS_GIANT`，天王星 / 海王星 → `ICE_GIANT` | 模拟器已验证（JVM） |
| 模拟器 T3 门拦截 | `planet 60 8`（海王星，index 8）后 logcat 逐帧 `T3-GATE 退：海王星 不是岩质（ICE_GIANT）`，船不进地形带 | 模拟器已验证（日志） |
| 模拟器球面代理出图 | `planet 60 8` 实拍中心区像素：出现蓝主导暗色（`rgb(0,32,64)` / `rgb(0,48,64)`，对应海王星暗带 / 涡旋在 Lambert 暗侧的压暗值），与气巨暖棕（`rgb(92..238, 64..214, 46..178)`）方向相反；同帧右下角暖棕 `rgb(128..192, 32..80, 0)` 为舱室 / 眩光暖色，非气巨色板（其 `蓝 ≥ 46` 且 `绿 ≥ 64`，观测值为 `蓝=0`） | 模拟器已验证（像素判据，暗侧） |

## 5. 未决问题

- 海王星**亮侧**（青蓝 `srgb(60,130,168)` / 淡青 `srgb(150,205,225)`）的干净人眼截图本轮未拍全：实拍落在暗侧（Lambert 压暗到 `rgb(0,32,64)`），蓝主导成立但未覆盖「亮带淡青」观感。留到需要「气巨 / 冰巨逐颗人眼对比」时补拍，不影响本轮代码结论（配色方向已被纯函数锁死）。
- 冰巨云顶甲板近距体量感（进云顶薄壳后的观感）与气巨共用同一后续课题，本轮不单独展开。

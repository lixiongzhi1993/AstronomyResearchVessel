# 修改报告：新增太阳系场景（全景 + 特写）

- 日期：2026-11-08
- 触发：用户 2026-11-08 请求"理解当前子项目，结合天文资料，先尝试构建一个太阳系场景 demo"
- 影响面：需求（新增 `render system`）· 设计（显示变换 / 数据目录 / 环 / 深空）·
  代码（`system`、`planet`、`render`、`Main`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 新功能 | 只有单颗行星 `render planet` 与地表 `render surface` | 新增 `render system --view orrery / detail` | 用户请求 |
| 2 | 数据 | 外观预置（`PlanetPreset`），没有真实轨道 | 只读 `SolarSystemCatalog`：JPL Table 1 轨道 + NASA NSSDCA 半径 / 极轴 / 环 | NASA/JPL 公开资料 |
| 3 | 显示 | 天体半径归一化为 1，相机固定 | 全景：对数径向压缩 + 幂次半径；特写：真实尺度 + 自动拉远 | 真实尺度差 10⁴ 量级 |
| 4 | 天体细节 | 只有表面配色与大气边缘光 | 解析环（D/C/B/卡西尼缝/A/F + 天王星窄环）、环影、日冕、深空星场 | NASA 环表 |
| 5 | 指标 | 饱和像素比按线性值 ≥0.98 | 按显示 sRGB ≥250 | ACES 后线性 0.98≈0.80，旧口径误报 |
| 6 | 外观 | 地球云量阈值 0.42、水高光 0.55/指数 72 | 0.50、0.22/110 | 旧版整盘发白 |

## 2. 每条变更的展开

### 2.1 新增 `render system`

- **原来的设计**：`Main.kt` 只有 `render planet` / `render surface` / `sweep`；
  `PlanetRenderer` 把一颗行星放在半径归一化为 1 的球面上，没有多天体、没有轨道。
- **新的设计**：
  - `render system --view orrery`：太阳 + 八大行星（可选冥王星）+ 小行星带 + 柯伊伯带，
    默认 epoch 距 J2000.0 10 000 日；
  - `render system --view detail --body <id>`：一颗天体放原点，真实半径，太阳光按真实
    日心方向取平行光；有环天体的相机自动拉远；
  - 两种视图共用 `PlanetSurfaceShader`，不存在"全景一套、特写另一套"的配色漂移；
  - `--epoch-days` 显式传时间，**不读系统时钟**。
- **为什么改**：用户要一个太阳系场景；单颗行星无法表达轨道、相位与环的关系。
- **影响**：`Main.kt`、新增 `system/` 6 个文件、`SolarSystemTest`；README / AGENTS 命令表。
- **没覆盖的**：卫星、标签 / HUD、从全景到特写的连续镜头、真实比例开关。

### 2.2 显示变换：物理量与显示量分离

- **原来的设计**：只有一个归一化球，不存在"压缩"。
- **新的设计**：
  `r_display = 30·ln(1+r_AU/0.5)/ln(61)`；`planet_display_radius = 1.3·(R/R⊕)^0.45`；
  默认相机距离 90、仰角 26°、方位 18°、FOV 40°。
  光照、相位、阴影仍用真实 AU 坐标；只有投影用显示坐标。
- **为什么改**：真实比例下地球 <0.001 px，无法评审；线性压缩会把外行星挤出画幅。
- **影响**：`SolarSystemScene.kt` 的 `SolarDisplayStyle` / `SceneCamera`；
  `ADR-0002`；README §3.1。
- **没覆盖的**：真实比例全景、距离的非线性时间动画。

### 2.3 饱和指标口径

- **原来的设计**：`ImageBuffer.metrics()` 直接看线性 RGB 是否 ≥0.98。
- **新的设计**：先 `toDisplaySrgb()`，任一通道 ≥250 才算饱和。
- **为什么改**：ACES 把线性 0.98 压到约 0.80 sRGB，地球 / 木星被误报"过曝"；
  这会误导评审去压暗本身正常的高光。
- **影响**：所有 `metrics-*.md` 的饱和比数值；旧指标不能与新指标直接相减。
- **没覆盖的**：直方图 / 局部过曝检测（当前只有全图比例）。

### 2.4 地球预置与系统目录的地球外观

- **原来的设计**：云量阈值 0.42、水高光强度 0.55、指数 72；太阳在正前方时云 + 高光
  把整盘洗成白色。
- **新的设计**：云量阈值 0.50、高光 0.22、指数 110；系统目录的地球同样用 0.50。
- **为什么改**：新图 `planet-earthlike-seed7-1024.png` 与 `system-detail-earth` 都出现
  "白球"，海洋只在边缘露出；这是可观察的缺陷，不是风格选择。
- **影响**：`PlanetAppearance.EARTHLIKE`、`SolarSystemCatalog.earth`、
  `PlanetSurfaceShader` 云层混合、`SystemRenderer` / `PlanetRenderer` 高光。
- **没覆盖的**：晨昏线构图；云层的分形结构仍偏"团块"。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `README.md` | 加 `render system` 命令、产物、§3.1 数据与尺度、目录、短板、§7 本轮交付 |
| `AGENTS.md` | 构建命令加 orrery / detail 两行 |
| `docs/decisions/ADR-0002-solar-system-scene.md` | 新增：数据源、显示变换、时间、渲染、备选方案、影响、复核条件 |
| `docs/findings/2026-11-08-solar-system-demo.md` | 新增：本轮参数、四张图与指标、观察、下一步、未验证 |
| `docs/changes/README.md` | 新增索引行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `.\gradlew.bat -p pre_dev_celestial_lab test` | 36 项通过；含轨道 a(1±e) 区间、J2000 地球黄经、环几何、视锥、显示变换单调、同 seed 同像素、饱和口径 | 未验证（平台无关；本子项目不依赖模拟器 / 真机） |
| `render system --view orrery --size 1024 --seed 7` | 9 颗天体全部在视锥内；平均亮度 0.025 / 对比度 0.198 / 色相 12/12 | 未验证（JVM 离屏） |
| `render system --view detail --body saturn` | 相机 8.91 个半径；环完整；卡西尼缝与环影可辨 | 未验证（JVM 离屏） |
| `render system --view detail --body earth` | 海 / 陆 / 云可辨；饱和比 0（不再误报过曝） | 未验证（JVM 离屏） |

## 5. 未决问题

1. 卫星、标签 / HUD 未做；CPU 字体渲染与"同 seed 同像素"的跨平台要求需要单独方案。
2. 全景与特写是两套尺度，尚无连续推近镜头；切换点是否跳变未验证。
3. 银河带仍偏"底光"，没有达到可见尘埃带；需要下一轮单独调。
4. 性能预算只写了降级顺序（超采样 → 星点 → 环采样），未在目标设备量数字；
   按约定，这属于父项目集成课题。

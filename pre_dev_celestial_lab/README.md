# pre_dev_celestial_lab —— 天体外观与地表世界预研

父项目当前的天体"不够好看"：气态行星像贴了噪声球、岩石行星缺少大气与地貌层次、
地表世界还没有成型的美术方向。本子项目把这两件事单独拎出来，**以观感为第一目标**做预研，
不背一体机性能预算。

## 1. 范围

| 做 | 不做 |
| --- | --- |
| 天体外观：岩石 / 气态 / 冰质行星的**离屏静帧** | 实时帧率、面数预算、显存 |
| 天体表面世界：地形、生物群系、近地面视角 | 与父项目 SDK 的实体 / 材质绑定 |
| 参数化的"外观配方"（可复现、可对比） | 联网下载贴图或用第三方资产（见 [asset-sourcing](../.cursor/rules/asset-sourcing.mdc)） |
| 客观指标（亮度 / 对比度 / 色域 / 边缘能量） | 主观评分的自动化（人眼仍是最终判据） |

## 2. 为什么用离屏 CPU 渲染

| 理由 | 说明 |
| --- | --- |
| 判据是静帧 | 选美术方向时看的是图，不是帧率；4K + 16× 采样才看得清细节 |
| 确定性 | 同 seed 同像素，能用单测锁"这版没被意外改坏" |
| 不抢资源 | 父项目模拟器只跑一个实例，预研不占用 |
| 与集成解耦 | 生成算法的**参数与公式**才是交付物；运行时用 SDK 材质重写同一套公式 |

替代方案（Compose Desktop 交互预览 / LWJGL 实时渲染）的取舍见
[`docs/decisions/ADR-0001-offline-cpu-renderer.md`](docs/decisions/ADR-0001-offline-cpu-renderer.md)。

## 3. 命令

```powershell
# 单测（含"同 seed 同像素"的回归锁）
.\gradlew.bat -p pre_dev_celestial_lab test

# 一颗行星：默认 1024×1024，2×2 超采样
.\gradlew.bat -p pre_dev_celestial_lab run --args="render planet --size 1024 --seed 7 --preset earthlike"
.\gradlew.bat -p pre_dev_celestial_lab run --args="render planet --size 1024 --seed 11 --preset gas-giant"
.\gradlew.bat -p pre_dev_celestial_lab run --args="render planet --size 1024 --seed 23 --preset ice"

# 地表：俯视地形图 / 近地面地平线
.\gradlew.bat -p pre_dev_celestial_lab run --args="render surface --size 1024 --seed 7 --view map"
.\gradlew.bat -p pre_dev_celestial_lab run --args="render surface --size 1024 --seed 7 --view horizon"

# 太阳系：全景（orrery）/ 单颗天体特写（detail）
.\gradlew.bat -p pre_dev_celestial_lab run --args="render system --size 1024 --seed 7 --view orrery"
.\gradlew.bat -p pre_dev_celestial_lab run --args="render system --size 1024 --seed 7 --view detail --body saturn"
.\gradlew.bat -p pre_dev_celestial_lab run --args="render system --size 1024 --seed 7 --view detail --body earth"

# 换一个真实时刻（距 J2000.0 的天数；不读系统时钟）
.\gradlew.bat -p pre_dev_celestial_lab run --args="render system --epoch-days 10000 --view orrery"

# 批量出图（多 seed 同参数），用来看稳定性
.\gradlew.bat -p pre_dev_celestial_lab run --args="sweep --count 8 --size 512 --preset earthlike"
```

产物：

```
out/planet-earthlike-seed7-1024.png
out/metrics-planet-earthlike-seed7-1024.md
out/surface-map-seed7-1024.png
out/surface-horizon-seed7-1024.png
out/system-orrery-seed7-1024.png
out/system-detail-saturn-seed7-1024.png
out/system-detail-earth-seed7-1024.png
```

## 3.1 太阳系场景的数据与尺度

| 内容 | 来源 / 处理 |
| --- | --- |
| 轨道根数与每世纪变化率 | JPL SSD *Approximate Positions of the Planets*（Standish 1992，Table 1），有效期 1800–2050 |
| 半径 / 自转 / 反照率 / 极轴 | NASA NSSDCA *Planetary Fact Sheet*（逐天体分页） |
| 土星环 / 天王星环 | NASA NSSDCA *Saturnian Rings / Uranian Rings Fact Sheet* |
| 真实尺度 | 距离与半径相差上万倍；全景用 `r_display = R_ref·ln(1+r/r_inner)/ln(1+R_ref/r_inner)` 做径向压缩，行星半径按 `(R/R⊕)^0.45` 压缩 |
| 特写尺度 | 回到真实比例，只放大相机；环外缘自动拉远到能装下整圈环 |

**全景不是真实比例**：所有压缩只发生在显示空间，光照方向与相位仍按真实 AU 位置计算。
集成到父项目时，全景沿用这套显示参数，近距视图必须换回真实尺度。取舍见
[`docs/decisions/ADR-0002-solar-system-scene.md`](docs/decisions/ADR-0002-solar-system-scene.md)。

## 4. 目录

```
pre_dev_celestial_lab/
├── src/main/kotlin/com/spacetraveler/predev/celestial/
│   ├── Main.kt                     CLI：render planet / surface / system / sweep
│   ├── math/Vec3.kt                向量（单位：无量纲，天体半径归一化为 1）
│   ├── math/SplitMix64.kt          确定性 PRNG（显式 seed）
│   ├── color/LinearColor.kt        线性光 + ACES 曲线 + sRGB 编码
│   ├── color/Blackbody.kt          普朗克黑体色（恒星 / 星点）
│   ├── render/ImageBuffer.kt       浮点帧缓冲 + PNG 输出 + 客观指标
│   ├── noise/ValueNoise3.kt        值噪声 / fbm / ridged / 域扭曲（全确定性）
│   ├── planet/PlanetAppearance.kt  外观配方（预置 + 参数）
│   ├── planet/PlanetSurfaceShader.kt 与几何无关的表面配色（单行星与太阳系共用）
│   ├── planet/PlanetRenderer.kt    球体光线求交 + 大气边缘光 + 云层
│   ├── surface/SurfaceWorld.kt     高程场 + 生物群系 + 俯视图 / 地平线视图
│   └── system/                     太阳系：JPL 轨道 / 真实半径 / 环 / 深空 / 渲染
├── src/test/…                      确定性 / 轨道几何 / 数学 / 输出锁
├── docs/decisions/                 取舍记录（ADR）
├── docs/changes/                   设计 / 需求变更报告
├── docs/findings/                  迭代记录（含图）
└── out/                            可重跑产物（不入库）
```

## 5. 与父项目的技术对齐

| 维度 | 父项目 | 本子项目 |
| --- | --- | --- |
| 语言 | Kotlin 2.0.0 | 同 |
| 构建 | Gradle 8.10.2 wrapper | 同一份 wrapper（`-p`） |
| 随机性 | 显式 `seed` | 同（且额外要求"同 seed 同像素"） |
| 坐标/单位 | 米；天体半径以米计 | 归一化半径 = 1，物理量用无量纲比值；**集成时乘回真实半径** |
| 渲染 | PICO Spatial SDK 材质 | CPU 光栅化，无 SDK 依赖 |

## 6. 当前已知短板（下一步该做什么）

1. **岩石行星的大陆形状**仍像噪声斑块，缺板块边界与海岸线细节；地球特写的云层还会
   盖住大片海洋（本轮把云量阈值从 0.42 提到 0.50，云更少，但仍有改进空间）。
2. **气态行星的纬向急流**只有亮度带，涡旋仍偏弱；木星大红斑只是噪声极值处的暖斑。
3. **地表地平线**的大气散射是线性雾，缺高度雾与米氏散射的色彩渐变。
4. **太阳系没有卫星、没有标签 / HUD**：目前只能靠命令行打印的日心距与黄经识别天体。
5. **全景与特写是两套尺度**：还没有"真实比例"开关，也没有从全景推近到特写的连续镜头。
6. **冰质行星**缺少次表面散射感（冰的蓝绿色通透）。

## 7. 本轮交付（2026-11-08）

- 新图：`out/system-orrery-seed7-1024.png`、`out/system-detail-{saturn,earth,jupiter}-seed7-1024.png`
- 数据：JPL Table 1 + NASA NSSDCA fact sheets（见 `docs/decisions/ADR-0002-solar-system-scene.md`）
- 单测：`SolarSystemTest` 锁轨道几何、视锥、显示变换与像素确定性
- 记录：`docs/findings/2026-11-08-solar-system-demo.md`、
  `docs/changes/2026-11-08-solar-system-scene.md`

# 调研 R1：卫星目录与生成及显示入口

- 日期：2026-12-27
- 对应任务：T1

## 1. 问题定义

PlanetarySystemSources 先选 Sol 和具名遗迹，再用程序生成。具名遗迹没有已知行星。Sol 只录月球。SystemSkyFromCruise 已用母行星中心加卫星偏移，SystemOrbitRings 仅画恒星中心轨道。旧星图和停用的桌面资源不启用。

## 2. 检索记录

检索词为 JPL planetary satellite mean elements and physical parameters、exomoon Hill radius Roche、Haumea moons、Dysnomia orbit、MK2 NASA。2026-12-27 查阅。下列仅用天文事实和公式，不复制文章、图片或外部代码。

| 来源 | 用途与限制 |
| --- | --- |
| NASA/JPL [轨道](https://ssd.jpl.nasa.gov/sats/elem/) 与 [物理参数](https://ssd.jpl.nasa.gov/sats/phys_par/) | 主要卫星的半长轴、周期、平均半径和 GM。采用公开数值，GM 为零或仅上限时保留缺项 |
| [Ragozzine & Brown 2009](https://web.gps.caltech.edu/~mbrown/papers/ps/darin_orbits.pdf)、[Holler 等 2020](https://arxiv.org/pdf/2009.13733)、[NASA 鸟神星](https://science.nasa.gov/dwarf-planets/Makemake/) | 具名矮行星的卫星和轨道。MK 2 半径为估算，轨道取 [2025 初步解](https://arxiv.org/abs/2509.05880) |
| [Weidner & Horne 2010](https://www.aanda.org/articles/aa/pdf/2010/13/aa14955-10.pdf)、[Rosario-Franco 等 2020](https://iopscience.iop.org/article/10.3847/1538-3881/ab89a7) | Roche 下界与 Hill 上界。圆轨道启发式筛选，非长期稳定性证明 |
| [PICO Spatial SDK](https://developer.picoxr.com/document/spatial-sdk/?v=6.3.x) 与本地知识库 pico-spatial-runtime/02-emulator | 复用现有 Stage 和网格，模拟器仅验功能 |

## 3. 候选方案

A 在各显示端各自造点，成本低但图、船位和存档无法共用身份，排除。B 在已有 Moon 模型补目录与生成器，示意图另取可读比例，共享同一目标与母行星。渲染需处理多个小轨道，采用 B 并以命中和位置单测约束。

## 4. 第一性原理裁决

保留静态确定相位与 AU 实景，程序卫星单独取种，目录顺序不消耗原行星随机流。基础视图按用户指定比例。窗口、着陆、采集和导航沿用同一天体 id，展示名与生产名分开。

## 5. 结论与验收判据

| 入口 | 核查结果与处理 |
| --- | --- |
| 舷窗及太空、抵达、锁定、降落 | SystemSkyFromCruise / SystemSkyLayout / SystemBodyTargets / SystemBodyTable / OrbitPreparation。补围绕母行星的投影及虚拟名称对齐 |
| 沉浸式星图预览、展开与航点 | ChartFlightMap 给所有卫星相同偏移和半径。ImmersiveSystem 与网格需支持非零圆心，保留 ChartRoute 命中比例 |
| HUD 平面及立体、教程示意 | HudCelestial、HudDeckRasterizer、HudCelestialModelRig、TutorialHud 共用天体表 |
| 驾驶控制台定位 | ConsoleNavBody 与 ConsoleScreenLayout 共用绘制和点选，原先只放行星 |
| 商城卡片 | StoreHost、StoreCardDiagram、StoreAppScreen 原先只列卫星文字，保留列表并加入图 |
| 天体唱片机与独立球 | NearbyCollectTarget 与模型核对卫星外观。槽位代表用户的唱片，不是母行星轨道。导航球方向、望远镜和列表同样不单造行星系 |

见 [阶段计划](../../../plans/2026-12-27-moons-and-tutorial.md)。

## 6. 未采纳与风险

不导入大量仅有轨道编号的小卫星。选取太阳系主要卫星，按真值、估计和外观推断区分。圆轨道遵循项目模型，不提供实时星历。

# 修改报告：尘埃盘加波纹 + 内景尘埃不透明度单独口径（消除星河中线暗槽）

- 日期：2026-11-25
- 触发：负责人报告「当前项目中星系模型渲染生成出来的背景天空球，星河中间会有一条明显的暗条纹」
- 影响面：设计（尘埃模型）· 代码（`galaxy` 包 · 预研渲染器 `pre_dev_sky_lab` 同源代码）· 资产（母星系天球三档）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计（尘埃模型） | 尘埃中面 = 翘曲（`warpHeightKpc`） | 中面 = 翘曲 + **三组平面波纹**，振幅 0.30 kpc，`R > 1.2 kpc` 起 | 负责人 2026-11-24 报告；[BUG-0189](../bugs/BUG-0189-galaxy-band-centerline-dark-trench.md) |
| 2 | 设计（内景口径） | 内景与外部共用 `dustTauPerKpc = 20` | 内景乘 `dustOpacityScale = 0.10`，外部视角不变 | 穿行长度差 100 倍（0.2 kpc vs 16 kpc） |
| 3 | 新增参数 | — | `GalaxyParameters.dustCorrugationKpc = 0.30` · `InteriorSkyParameters.dustOpacityScale = 0.10` | 同上 |
| 4 | 新增判据 | 只有"带 : 极对比度" | **同一经线上银纬绝对值 ≤ 0.5° 的最暗值 ≥ 峰值 × 0.90** | 该判据才能拦住"正中一条槽" |
| 5 | 新增工具 | — | `tools/sky/inspect_band_centerline.py`（对最终出图按银道坐标反投影） | 出图与人眼之间的量化桥梁 |
| 6 | 预研渲染器 | 同源代码，未同步 | 同步 1–2 与同一份判据 | 成品贴图由它生成 |
| 7 | 资产 | `home_galaxy_equirect_*` 停在 2026-11-13 那版（含暗槽） | 2026-11-25 重烤三档（4096 / `ss 2` / `--exposure-mul 1.05`） | 修了模型不重烤等于没修 |
| 8 | 判据（出图） | 只量渲染器坐标系 | 增加对**成品贴图**的同口径量法，并写明它的口径局限 | 成品与渲染图不是同一个坐标系 |
| 9 | 工具 | — | `tools/sky/inspect_star_content.py`（亮度基线 / 点星占比） | 重烤前必须先对齐亮度，否则顺带换掉整片天 |

## 2. 每条变更的展开

### 2.1 尘埃中面加波纹（corrugation）

- **原来的设计**：`GalaxyModel.dustDensityAt` 用 `exp(-|y − warp(R, θ)| / 0.075)`，
  即"以翘曲为中面的、标高 75 pc 的解析薄片"。参数注释里写的是"0.075 让侧视时暗带极锐"，
  这个判断只对**外部视角**成立。
- **新的设计**：新增 `GalaxyModel.dustMidplaneHeightKpc(R, θ) = warp + 0.30 × onset(R) × ripple(x, z)`，
  其中 `ripple` 是波长 6.7 / 4.1 / 2.6 kpc、方向互成约 60° 的三组平面波（8° / 68° / 128°），
  权重 1 : 0.55 : 0.30 归一后求和。`onset = smoothstep(1.2, 3.0, R)`：内盘的棒前缘尘带不叠波纹。
  恒星盘仍只叠翘曲，不改。
- **为什么改**：观察者在 `y = 0`，`b = 0°` 的视线在盘里走 16–30 kpc，全程落在薄片核心里。
  中面既然会上下起伏 ±0.3 kpc（= 4 倍标高），这条视线就只能**断续**进入核，暗纹于是变成团块。
  用平面波而不是 `sin(kθ)`：方位角频率在盘心会无限快，`R < 1 kpc` 会抖出比纹素还细的丝。
- **影响**：`GalaxyParameters`（新增一个参数）、`GalaxyModel`（新增函数 + 尘埃密度换用），
  外部视角的侧视暗带变得**更斑驳**（列密度不变，只是中面起伏），正视图不受影响。
- **没覆盖的**：没有引入真实的尘埃云团 3D 结构（那条路要采样量级更大的三维噪声，
  与"贴图烘焙 350 s"的预算冲突）。

### 2.2 内景尘埃不透明度单独一份口径

- **原来的设计**：`InteriorGalaxySky.integrate` 里 `opticalDepth += dust × step × dustTauPerKpc`，
  与 `GalaxySceneRenderer` 共用同一个 `dustTauPerKpc`。
- **新的设计**：新增 `InteriorSkyParameters.dustOpacityScale`（默认 0.10），乘在**内景**的累积上；
  外部视角一行不改。0.10 不是"把尘埃去掉"：`l = 0°` 的 A_V 仍有 **0.85 mag**，是一条看得见的暗带。
- **为什么改**：同一个光学系数被两个差 100 倍的路径长度共用，必然一边太淡一边太黑。
  这是**显示口径**问题，不是物理问题，所以只压内景。与 2.1 配合：波纹负责"打碎"，
  这一项负责"别让碎片之间整片陷到透射率下限"。
- **影响**：`InteriorSkyParameters`、`InteriorGalaxySky`；
  `InteriorGalaxySkyTest` 的带-极倍率锁从 150–700 更新到 1800–6000（中心不再被人为压暗），
  北银极实测星等 29.36 → 31.74；`InteriorSkyRadianceTest` 的"盘面消光"改测**朝银心**方向
  （`l = 0°`：0.85 mag；`l = 90°` 只是从太阳轨道切过薄片，0.01 mag，属几何事实）。
- **没覆盖的**：没有做"随视线路径长度自适应"的连续口径（那需要按 A_V 反解，
  在贴图烘焙里没有可靠的路径长度先验）。

### 2.3 预研渲染器同步

- 为什么：`app/src/main/assets/stars/home_galaxy_equirect_*.jpg` 由
  `E:\pico\labs\pre_dev_sky_lab` 渲染 + `tools/sky/bake_home_sky.py` 重投影生成。
  两份 `GalaxyModel` / `GalaxyParameters` 是同源代码，只改父工程等于没改资产。
- 同步内容：2.1、2.2、同一份 `SkyBandCenterlineTest`。
- 长期解（本轮不做）：让预研工程直接依赖父工程的 `galaxy` 包，而不是各存一份。

### 2.4 重烤三档贴图（2026-11-25）

- **原来的状态**：`app/src/main/assets/stars/home_galaxy_equirect_{2048,4096,8192}.jpg`
  是 2026-11-13 那版，贴着暗槽。
- **新的做法**：
  1. `render galaxy --width 4096 --seed 7 --ss 2 --exposure-mul 1.05`（1025.6 s）；
  2. `python tools\sky\bake_home_sky.py --source <上面那张> --reference tools/sky/reference/milkyway_equirect_2048.jpg`
     → 三档 0.62 / 1.92 / 4.70 MB（旧 0.60 / 1.91 / 4.78）。
- **曝光为什么是 1.05**：旧资产 p97 0.235、均值 0.0345。先用 512 宽三档标定得到
  "输出 p97 与曝光"的映射（2.0 → 0.441、2.5 → 0.501、3.0 → 0.552），按 ACES + gamma 反解，
  对齐"均值"的曝光是 1.04、对齐"p97"的是 0.79 —— 取 1.05，即**对齐整片天的亮度**，
  带脊比旧版亮 21%（这正是"去掉 72% 消光"应有的后果，不是过曝：饱和像素 0%）。
- **朝向**：本次带平面残差 **0.43–0.46°**、最亮方向 ≤2.5°；旧版带平面残差 2.18°。
  新旧两版之间差 1.26°（最亮方向）/ 2.65°（带平面法向） —— 见 BUG-0189 §9 的边界说明。
- **没覆盖的**：没有让烘焙对齐"上一版资产"或引擎 `GalacticFrame`，
  所以每次重烤都会让天球转一点点（本次 ≤2.65°）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/bugs/BUG-0189`](../bugs/BUG-0189-galaxy-band-centerline-dark-trench.md) | 新建：现象 / 三条根因 / 修复 / 不变式 / 教训 |
| [`docs/bugs/README.md`](../bugs/README.md) | 症状表与索引表各加一行 |
| [`docs/changes/README.md`](README.md) | 本报告一行索引 |
| [`tools/sky/README.md`](../../tools/sky/README.md) | 重烤链路、曝光口径、两个体检脚本、亮度基线 |
| `app/src/main/java/com/spacetraveler/galaxy/GalaxyParameters.kt` | `dustCorrugationKpc` 的取值为什么是 0.30 |
| `app/src/main/java/com/spacetraveler/galaxy/InteriorSkyParameters.kt` | `dustOpacityScale` 的取值为什么是 0.10 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `SkyBandCenterlineTest`（本工程 + 预研工程） | 8 条经线全过；本工程最低 0.94 | JVM 已验证 |
| `:app:testDebugUnitTest` 全量 | 通过 | JVM 已验证 |
| `inspect_band_centerline.py`（预研出图，A/B 同参数） | 只留弥散层：0.08 → 0.92；含星点：0.63 → 0.74 | 预研渲染已验证 |
| `inspect_band_centerline.py`（最终 4096 / `ss 2`） | 中心线/两肩中位数 1.349、p10 1.063、低于 0.90 的经度 0.5% | 预研渲染已验证 |
| 成品三档重烤 + 朝向残差 + 亮度基线 | 均值 0.0334（旧 0.0345）、p97 0.281（旧 0.233）、饱和 0%、带平面残差 0.46° | 预研渲染已验证 |
| 成品贴图同口径 A/B | 中心线/两肩 0.985 → 1.008，低于 0.90 的经度 20.8% → 11.9%（口径有局限，见 BUG-0189 §5） | 预研渲染已验证 |
| 重烤后的人眼 / 模拟器观感 | `band-ab.png` / `equirect-ab.png` 已生成，未做人眼确认 | 未验证 |

## 5. 未决问题

- **重烤会换一次天球朝向**（本次 ≤2.65°）：`bake_home_sky.py` 每次都对齐参考照片，
  而不是对齐上一版资产 / 引擎 `GalacticFrame`。游戏内是否可察觉（带与星表带星是否还对得上）
  `未验证`。
- 两份同源代码的分叉风险（见 §2.3）。
- 星点层对暗槽的贡献没有独立判据（它按弥散层的透射率图衰减，理论上同源）。
- 成品贴图的"中线比值"A/B 口径受重烤旋转影响（§2.4），只当回归护栏用。

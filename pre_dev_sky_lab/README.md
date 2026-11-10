# pre_dev_sky_lab —— 星系 / 星系团天球背景预研

父项目目前只有银河系的天球背景勉强可用；**其他星系与星系团的天空背景球效果太差**，
需要单独预研。本子项目在"不考虑设备性能"的前提下，先把"好看"做出来。

## 1. 范围

| 做 | 不做 |
| --- | --- |
| 星系天球：银河带、尘埃带、星云、星场 | 实时渲染 / 运行时 shader |
| 星系团天球：多个星系、团内弥漫光、成员分布 | 与真实星表的逐点对齐（预研是"像"，不是"准"） |
| 等距圆柱（equirect）母图 + 立方体贴图导出 | 贴图压缩格式（KTX / ASTC）——集成时再说 |
| 参数化配方（seed → 同一片天） | 下载第三方天空盒贴图 |

## 2. 为什么是"天球贴图"而不是"天空盒"

父项目已经是"天球"（sphere + 内向材质），不是六面天空盒；这里导出的是
**equirect 母图**，需要立方体贴图时再由它转（[`cubemap`](#3-命令)）。
两者都保留，因为运行时可能走球面 UV，也可能走 cube map 采样。

## 3. 命令

```powershell
# 星系：银河带 + 尘埃 + 星云 + 星场
.\gradlew.bat -p pre_dev_sky_lab run --args="render galaxy --width 2048 --seed 7"

# 星系团：成员星系 + 团内弥漫光 + 更暗的星场
.\gradlew.bat -p pre_dev_sky_lab run --args="render cluster --width 2048 --seed 7 --galaxies 240"

# 立方体贴图（6 面，供运行时 cube map 采样）
.\gradlew.bat -p pre_dev_sky_lab run --args="cubemap --face 512 --seed 7 --mode cluster"

# 多 seed 稳定性
.\gradlew.bat -p pre_dev_sky_lab run --args="sweep --count 6 --width 1024 --mode galaxy"

# 只看数不看图：臂脊 / 臂间 / 暗纹的透射率与发光比（不写文件）
.\gradlew.bat -p pre_dev_sky_lab run --args="galaxy-probe --seed 7 --radius 9"
# 天球亮度分位数与纬度剖面（不写文件，只判断"带内到底比银极亮多少"）
.\gradlew.bat -p pre_dev_sky_lab run --args="sky-probe --width 256 --seed 7 --mode galaxy"

# 飞行：粒子星场 + 飞出银河时的天空切换（离线帧序列）
.\gradlew.bat -p pre_dev_sky_lab run --args="flight-frames --width 800 --height 450 --fps 10 --duration 30 --mode physical --seed 7 --face 288"

# 飞行：交互窗口（W/S 油门，方向键转向，1/2/3 切策略，R 重置，T 跳到边界前）
.\gradlew.bat -p pre_dev_sky_lab run --args="flight-demo --width 640 --height 360 --seed 7"
```

产物：

```
out/sky-galaxy-seed7-2048x1024.png
out/metrics-sky-galaxy-seed7-2048x1024.md
out/cubemap-cluster-seed7-posX.png … negZ.png

# 飞行 demo（frame-####.png 可重编任意帧率）
out/flight-physical-800/frame-0000.png …
out/flight-physical-800/metrics.md
out/flight-physical-800-contact.png
out/flight-<mode>-800.mp4 / .gif
out/flight-transition-compare.mp4 / .gif / .png
python tools/make_demo_assets.py   # 由帧序列生成上面的 mp4 / gif / 对比图
```

## 4. 天球里有什么（分层）

| 层 | 作用 | 关键参数 |
| --- | --- | --- |
| 星场 | 亮度分布 / 色温 / 密度；撑起"深空"的底 | `starDensity` / `starBrightness` |
| 银河带 | 大尺度结构，决定"这是哪个星系" | `bandWidthDegrees` / `armCount` / `armTightness` |
| 星云 | 色彩与体积感，避免带纹太"平" | `nebulaStrength` / `nebulaScale` / `nebulaPalette` |
| 尘埃带 | 暗纹；没有它银河会像发光的云而不是盘 | `dustStrength` / `dustScale` |
| 成员星系 | 只在星系团模式出现 | `clusterGalaxyCount` / `clusterConcentration` |
| 团内弥漫光 | 把成员"粘"在一起；只围绕**团核心方向**，不是整条带 | `intraClusterGlow` / `clusterCoreGlowDegrees` |
| 星点 PSF | 决定"星是点还是糊"；半径 0.1 格左右，过大会把天空刷成灰白 | `StarField` 的 `radius` 与 `brightStarFraction` |

> 顺序敏感：尘埃**压在**星场与星云之上（吸收），团内弥漫光在成员星系**之下**（背景光）。

## 4.1 飞行时：弥散天 + 世界星点

静态天球满足"停着看"，但相机一移动就会露馅：贴图里的星钉在球面上，平移时一颗都不动。
飞行 demo 把天拆成两层：

| 层 | 位置 | 平移时 | 负责 |
| --- | --- | --- | --- |
| 弥散天（cubemap） | 无限远 | 完全不动 | 银河带 / 尘埃 / 星云 / 团内弥漫光 |
| 世界星点（3D 粒子） | 真实光年坐标 | 近星横移快、远星慢 | "星辰倒退"的视差 |

- 星点按 Jurić 2008 的薄盘 + 厚盘 + 晕密度，用 30 ly 网格**流式生成**；离开银河后自然变稀。
- 烘焙弥散天时 `starBrightness = 0`，否则贴图一颗、粒子一颗，双重计数。
- 拖影 = 同一颗星在上一帧 / 当前帧屏幕位置之间连一条加法高斯线，长度随速度增加。
- 飞出 55,000 ly 时三种切换策略可对比：`physical`（不换星表，弥散天渐变）、
  `flash`（父项目的 0.3 s 闪光换天）、`cut`（硬切，负面对照）。

结论与指标见 [`docs/findings/2026-11-08-sky-particles-and-range-transition.md`](docs/findings/2026-11-08-sky-particles-and-range-transition.md)。

## 4.2 从外部看一颗星系（`galaxy-scene`）

天球是"站在银河里抬头看"；`galaxy-scene` 是"飞出去回望"——一颗完整的棒旋星系，
有旋臂、棒、尘埃带与能逐颗数出来的星点。

```powershell
# 主视觉（默认 2560×1440）
.\gradlew.bat -p pre_dev_sky_lab run --args="galaxy-scene --seed 7 --tag hero"

# 换机位：仰角 55° / 近俯视 74°
.\gradlew.bat -p pre_dev_sky_lab run --args="galaxy-scene --seed 7 --tag tilt55 --inclination 55 --azimuth 30 --distance 40 --fov 34"
.\gradlew.bat -p pre_dev_sky_lab run --args="galaxy-scene --seed 7 --tag faceon --inclination 74 --azimuth 0 --distance 46 --fov 40"

# 只看弥散光与尘埃（对照）
.\gradlew.bat -p pre_dev_sky_lab run --args="galaxy-scene --seed 7 --no-particles"

# 有实测资料的星系（结构按星表写死，seed 只决定星点 / 尘埃抖动）
.\gradlew.bat -p pre_dev_sky_lab run --args="galaxy-scene --seed 7 --catalogue m51 --inclination 22"
.\gradlew.bat -p pre_dev_sky_lab run --args="galaxy-scene --seed 7 --catalogue m104 --inclination 78"

# 资料不全、按形态 + seed 随机二级结构
.\gradlew.bat -p pre_dev_sky_lab run --args="galaxy-scene --seed 10 --shape barred_spiral --inclination 42 --azimuth 140 --tag macro"
# 同一 seed / 机位，关掉内环 / 外环 / 臂刺 / 核球形状，只看主旋臂
.\gradlew.bat -p pre_dev_sky_lab run --args="galaxy-scene --seed 10 --shape barred_spiral --inclination 42 --azimuth 140 --no-features --tag baseline"
```

主旋臂之外还有一层**二级宏观结构**（内 / 外 / 核环、臂刺 / 羽毛、m=1 不对称、外盘增厚、
盒状 / 花生状核球、棒端亮结、核星团、HII 链、潮汐尾）。有星表资料的星系按实测写死，
资料不全的按形态 + 观测频率随机，**同一个 seed 恒定给出同一组结构**。见
[`docs/findings/2026-11-08-galaxy-secondary-structures.md`](docs/findings/2026-11-08-galaxy-secondary-structures.md)
与 [ADR-0006](docs/decisions/ADR-0006-galaxy-secondary-structures.md)。

| 层 | 做法 | 决定的东西 |
| --- | --- | --- |
| 弥散光 | 沿视线在 `\|y\| < 3 kpc` 的薄层里做光线步进（sinh 采样） | 盘面 / 棒 / 核球 / 晕的连续亮度 |
| 尘埃 | 解析吸收系数（对数螺线暗带）+ 8.5 万个尘埃团块 | 暗纹能不能"切"进亮区 |
| 离散天体 | 32 万盘面星 + 3 万超巨星 + 9 万核球星 + HII 区 / 星团 / 伴星系 | "粒子感" |

两条关键约定（详见 [ADR-0003](docs/decisions/ADR-0003-external-galaxy-layers-and-normalization.md)）：

- **点光源与扩展天体分开归一化**：星点固定 0.62 px 的 PSF，亮度体现在峰值；
  星云用"面亮度 × πr²"，换分辨率不会变暗。
- **离散层不重复计弥散层的光**：星点数按像素数缩放（1600×900 基准 32 万），
  堆到每像素几颗只会糊成一片亮雾。

结论与指标见 [`docs/findings/2026-11-08-galaxy-exterior-particle-scene.md`](docs/findings/2026-11-08-galaxy-exterior-particle-scene.md)。

## 5. 目录

```
pre_dev_sky_lab/
├── src/main/kotlin/com/spacetraveler/predev/sky/
│   ├── Main.kt               CLI：render / cubemap / sweep / flight-frames / flight-demo
│   ├── math/Vec3.kt
│   ├── color/LinearColor.kt
│   ├── render/ImageBuffer.kt
│   ├── noise/ValueNoise3.kt
│   ├── flight/
│   │   ├── FlightCamera.kt          双精度飞行相机与投影
│   │   ├── StarParticleField.kt     30 ly 网格流式星场（Jurić 密度）
│   │   ├── SkyEnvironment.kt        弥散天烘焙 / 采样 / 混合
│   │   ├── SkyRangeTransition.kt    physical / flash / cut 三态切换机
│   │   ├── LeaveGalaxyScenario.kt   可复现轨迹 + 交互飞行状态
│   │   ├── FlightRenderer.kt        单帧合成（天图 + 星点 + 拖影 + 闪光）
│   │   └── FlightDemoApp.kt         Swing 交互窗口
│   ├── galaxy/
│   │   ├── GalaxyParameters.kt      配方（SBbc 棒旋；seed 决定棒角 / 螺距 / 相位）
│   │   ├── GalaxyStructure.kt       二级结构：星表写死 + 按形态随机（环 / 臂刺 / 核球形状 / 潮汐）
│   │   ├── GalaxySeeds.kt           唯一 seed：SplitMix64 + FNV-1a，近邻 / 团 / 走廊三个域
│   │   ├── GalaxyFactory.kt         星表 id 或形态 + seed → 完整配方（含二级结构）
│   │   ├── GalaxyModel.kt           连续密度：盘 / 臂 / 棒 / 核球 / 晕 / 尘埃 + 环 / 臂刺 / 潮汐
│   │   ├── GalaxyCamera.kt          kpc 尺度针孔相机
│   │   ├── GalaxySampler.kt         离散天体：星 / 超巨星 / HII / 尘埃团 / 伴星系（按结构加权）
│   │   └── GalaxySceneRenderer.kt   步进 + 尘埃 + 光点 + 泛光 + 色调映射
│   └── sky/
│       ├── SkyParameters.kt  配方 + 预置
│       ├── StarField.kt      确定性星场（3D 网格哈希 + 高斯 PSF）
│       ├── SkyModel.kt       分层合成（带 / 星云 / 尘埃 / 成员星系）
│       └── SkyRenderer.kt    equirect + cubemap
├── tools/make_demo_assets.py  帧序列 → mp4 / gif / 对比图
├── tools/feature_diff.py      二级结构 A/B：逐像素差 + 径向差剖面
├── tools/seed_sheet.py        多 seed 渲染图 → 带标注联系表
└── docs/ …
```

## 6. 与父项目的技术对齐

| 维度 | 父项目 | 本子项目 |
| --- | --- | --- |
| 语言 / 构建 | Kotlin 2.0.0 / Gradle 8.10.2 | 同（同一份 wrapper） |
| 天球坐标 | 球面 UV / 方向向量 | 同（方向向量为主，UV 只在导出时用） |
| 随机性 | 显式 seed | 同；额外要求"同 seed 同像素" |
| 渲染 | SDK 材质 / 天球实体 | CPU 离屏，无 SDK 依赖 |

## 7. 当前已知短板

1. **星场分辨率**：极亮星的 PSF 只有高斯，没有衍射十字（望远镜感）与光晕溢出。
2. **星云**只有单次 fbm 位移，缺"电离前沿"那种硬边。
3. **星系团的成员**是椭圆轮廓贴片，没有各自的旋臂与尘埃。
4. **银河带**的分形细节到 2048 宽已接近像素级，再大需要提高噪声八度。
5. 没有做**色差 / 色温分布**的物理约束（只有艺术配比）。
6. 星点在高分辨率下可能仍偏"软"：PSF 以格为单位，不随出图分辨率自适应
   （2048 宽合适，4096 宽会显得略粗）。集成前若要更大母图，应把 PSF 半径
   改成"按角分辨率给出"的参数。
7. **拖影长度依赖帧率**：离线帧按 10 fps 输出，拖影 = 0.1 s 的角位移；
   集成到 72 Hz 后同一速度的拖影会短约 7 倍。是否需要按速度补艺术系数，未决定。
8. **飞行 demo 的星点亮度不是物理光度**：距离衰减用 \((r/(d+r))^{1.15}\) 压平动态范围，
   星数上限也有意放大（见 findings §5），只保证"好看与可复现"，不对应真实星等。

## 8. 已修掉的坑（防止再踩）

- **星点 PSF 半径 0.5 格**：单星积分面积大 25 倍，整片天空被加亮到平均亮度 0.40，
  看起来像阴天。现在 0.10 格起，平均亮度落在 0.01–0.06。
- **星系团成员按"银河带"分布**：会画出一条"星系组成的河"，与星系模式难以区分。
  现在改为向 `clusterCore` 聚集（`clusterConcentration`）。
- **成员星系角径 0.16–2°**：2048 宽母图上多数只有 3 px，看起来就是星点。
  现在 0.3–6.6°，多数约 8 px，能认出椭圆 / 旋臂。


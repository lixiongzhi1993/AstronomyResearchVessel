# 天体外观生成算法包 · SpaceTraveler（2026-12-06 快照）

本包把本项目里**"一颗天体长什么样"**这条链路的源代码、着色器、贴图素材与设计文档
整包抽出来，交给第三方阅读或迁移。范围是 **外观生成**（远域圆面 / impostor、近域光球
与表面、致密天体射流与吸积盘、星空与深空背景），**不含**飞行控制、导航、房间扫描、
自动降落、UI 与存档。

- 来源仓库：`com.spacetraveler`（Kotlin + PICO Spatial SDK / Compose）
- 快照日期：**2026-12-06**
- 源码文件：**127 个 Kotlin**（`source/`），外加 **8 份 GLSL** 与 **9 份 `.usda` 场景**
- 素材：11 个贴图 / 二进制资产（约 12.8 MB；8K 银河全景与 24 MB 星图延续数据**未收录**，见 §5.1）
- 平台：PICO Spatial SDK。**只有 `adapter/` 与少数 `*Mesh.kt` 直接 import SDK 类型**，
  其余全部是可单测的纯函数（这是本包能脱离工程阅读的前提）

> 这不是一个可独立编译的 Gradle 工程：它保留了原来的包路径 `com.spacetraveler.*`，
> 以便与源仓库逐文件对照。要接进别的工程看 §6。

---

## 1. 先说三条读法（不然容易看错）

1. **"外观"由两层组成**：纯函数层（`compact/`、`blackhole/`、`celestial/`、`star/` 的非
   `adapter` 文件）算出"某个方向 / 某个像素应该是多亮、什么颜色"，适配层
   （`*/adapter/`、`surface/adapter/`）把它变成网格、贴图、材质。**算法只在前一层**，
   迁移时应只摘前一层，适配层按目标平台重写。
2. **同一个天体会被画成两种东西**：远看是贴在天空上的**圆面公告板**（T0/T1），
   近看是**曲壳带逐纹素光栅**（T2）。两条通道必须输出同一个亮度，否则"接管那一帧会
   换一张脸"——本包里 `StarExposure.applyDisplayGain` 就是这个教训的产物
   （详见 `docs/bugs/BUG-0279`）。
3. **单位是星体半径**（致密天体与射流）、**史瓦西半径**（黑洞，几何单位 `G=c=1`）、
   或**归一化天球方向**（星空）。每个文件头的 KDoc 都写了单位约定，迁移前先读那一段。

---

## 2. 目录结构

```
celestial-appearance/
├── README.md                     ← 本文件
├── source/com/spacetraveler/
│   ├── star/                     ← 恒星与中子星：光球、日冕、射流、曝光
│   ├── compact/                  ← 致密天体结构尺度 + 射流形状（纯函数）
│   ├── blackhole/                ← 黑洞：零测地线、吸积盘辐射、视界天空
│   ├── celestial/                ← 通用外观配方、颜色、噪声、表面着色、星环
│   ├── universe/                 ← 圆面图集 / impostor、天球排布、星空、星系、深空
│   ├── atmosphere/               ← 气巨 / 冰巨（光谱海、云墙、天气场、下降口径）
│   ├── skin/                     ← 真实地球皮肤（反照率 + 高程）
│   ├── planet/                   ← 行星物理量、气候档、大气剖面、太阳光学
│   └── surface/                  ← T2 近域窗面着色、云场、雾、环、大气临边
├── shaders/
│   ├── glsl/                     ← 9 份着色器源码（编辑器资产管线的输入）
│   └── scenes/                   ← 8 份 .usda 场景（着色器 ← 端口的绑定声明）
├── textures/
│   ├── earth/ ground/ stars/ universe/ deepsky/ starmap/
│   └── ASSETS.md + 各目录 SOURCE.md   ← 来源与许可（务必连同素材一起转交）
├── docs/design/                  ← 算法调研与口径（11 份）
├── docs/architecture/            ← ADR-0026（圆面走表面着色器的决策）
├── docs/bugs/BUG-0279…           ← 一个值得读的缺陷：跨通道亮度台阶
├── docs/changes/                 ← 射流四轮改版的修改报告
└── tools/pack-shaders.ps1        ← 着色器重新打包脚本（参考）
```

---

## 3. 源码文件清单与作用

下表的路径省略 `source/com/spacetraveler/` 前缀。★ = 外观算法核心，建议优先读。

### 3.1 `star/` · 恒星与中子星（18 个文件）

| 文件 | 作用 | 关键算法 / 常量 |
| --- | --- | --- |
| ★ `StarAppearance.kt` | 一颗恒星"长什么样"的四个输入 | 色调 / 种子 / 米粒幅度 / 黑子覆盖率 |
| ★ `StarPhotosphere.kt` | 光球的程序化着色 | 逐通道**二次律临边昏暗** `I(μ)/I(1)=1−u₁(1−μ)−u₂(1−μ)²`；三档尺度米粒（超米粒 / 中米粒 / 米粒）用 `Σ|valueNoise|` 的零交叉形成暗纹网络；黑子 = 低频噪声阈值化的"本影 + 半影" |
| ★ `StarSurfaceDisc.kt` | 圆面贴图（512²）的程序化配方 | `颜色 = 基色 × 临边(μ) × (1−2a+2a·米粒) × 黑子 × 光斑`，`μ = sqrt(1−r²)`；输出 sRGB 字节 |
| ★ `StarCorona.kt` | 日冕强度函数 | 贴边高斯亮环 + 指数冕流 `e^{−(r−1)/0.18}` + 5 条**质数谐波**射线 + 赤道偏置（极区压到 35%）+ 盔状冕流 + 针状体毛边。**刻意不用** Baumbach 幂律（尾部 `r⁻¹` 让整扇窗糊成灰雾） |
| ★ `StarLimbStructures.kt` | 圆面之外的立体结构 | 日珥 / 喷射 / 针状体：一张柔边加法贴图，弧由多股细丝组成（不是几块硬边抛物线板） |
| `StarMesh.kt` | 纯网格数据 | 64 段圆盘（65 顶点，线性 UV 无接缝）+ 日冕公告板四边形 |
| `StarLayerLayout.kt` | 各层几何换算与放置 | 方向经船姿态旋转定位置；两板法线对准摄像机；`atan(R/d)` 算半径；抵达时半径恒定、只有距离变 |
| `StarApproach.kt` | 抵达逼近时间线 | 光球半径恒定，眼到中心距离从起点单调收到到站，三次缓出 |
| ★ `StarExposure.kt` | **视觉光照自适应** | `log(θ)` 插值：半角 ≤2° 增益 1.0 → ≥25° 增益 0.55；`applyDisplayGain()` 把增益乘在**显示域**（sRGB 编码→乘→解码），保证 T1 圆面与 T2 窗面同口径 |
| `StarAnimationCadence.kt` | 自转/脉动写 ECS 的节流 | 12 Hz，只降写频不改动画速度 |
| ★ `PhotosphereSurfacePainter.kt` | T2 曲壳带的恒星光球光栅 | 同一份临边昏暗 + 带限米粒；曝光走 `applyDisplayGain` |
| `AccretionRing.kt` | 黑洞吸积盘的**平面示意**版强度 | 阴影内恒 0、0.45 处高斯光子环、环外 `r^-2.2` 衰减。**已被 `blackhole/AccretionDiskLight` 的三维模型取代**，保留供对照 |
| ★ `JetMesh.kt` | 射流**脊柱**网格 | 等径细管（28 边形），蛇形中心线 ±0.043 rad / 周期 0.60 L，末端 7% 羽化成针 |
| ★ `JetPlumeMesh.kt` | 射流**羽**网格 | 6 条绕轴细丝合并成 1 份网格：轴环 `5.2R·t^1.15` 连续外扩、±32% 编织、1/6 圈相位差、0.78–1.00 长短错落 |
| `adapter/StarAdapter.kt` | 星域唯一碰 SDK 的地方 | 建圆盘 + 日冕板两层网格与材质；程序化生成圆面 / 日冕 / 吸积盘贴图 |
| `adapter/StarLayer.kt` | 两层实体装配 | 每帧重摆位置、把两板法线转向眼睛、推进自转/脉动/逼近；**有贴图时材质基色取白**（贴图已含基色，再乘一次会暗 1.8 倍） |
| `adapter/StarSurfaceBakeJob.kt` | 贴图后台烘焙作业 | 主线程先挂 96² 占位，后台烘 512²，成品到达后热替换；换星不再停 1.3 s |
| `adapter/JetLayer.kt` | 射流实体 | 脊柱 + 羽挂同一中心；亮度只改基色（不切 `isVisible`），可见性另给入口 |

### 3.2 `compact/` · 致密天体结构尺度（1 个文件）

| 文件 | 作用 | 关键算法 |
| --- | --- | --- |
| ★ `CompactStructure.kt` | "看得见的结构有多大" + 射流形状 | 三个尺度分开：`structureRadii`（含锥口的包络球，用于近域安全）、`framingRadii`（轴向长度，用于构图 / 抵达距离）、本体 1.0。射流分**脊柱**（直径 ≈ 长度/76）与**羽**（6 条丝）两层；沿长度的面亮度 `emissionLevel`：中段恒定 0.86 → 散射前亮结 1.00 → 尾段按 `1/宽度` 稀释到 ≈0.35 → 端面只收最后 1.2%。依据 **Blandford & Königl 1979** 锥形喷流（面亮度 ∝ 1/宽度、近端光学厚 / 远端光学薄） |

### 3.3 `blackhole/` · 黑洞（11 个文件）

| 文件 | 作用 | 关键算法 |
| --- | --- | --- |
| ★ `SchwarzschildLens.kt` | 零测地线积分 | 几何单位 `G=c=1`、`M=0.5`、长度以 `R_s` 为单位。平面内 Binet 型方程 `u'' + u = 3Mu²`（`u=1/r`，对 φ 求导）+ RK4；临界碰撞参数 `b_crit = 3√3 M = 2.598 R_s`；薄盘光学厚 ⇒ **遇到第一个有效盘面交点就停**（这正是"阴影边缘上方卷起的次级像"的成因） |
| ★ `BlackHoleImage.kt` | 像平面 → 碰撞参数 → 盘面辐射 | `b = (像素归一化半径 / 0.28) × b_crit`，于是阴影边缘恰好落在贴图半径 0.28；观察者 `D = 60 R_s`、倾角 72°；正交投影（`tanθ` 与 `θ` 差 <0.5%）。**模拟器烘焙与真机着色器共用的算法定义** |
| ★ `AccretionDiskLight.kt` | 吸积盘辐射 | `T(r) ∝ (r_in/r)^{3/4}(1−√(r_in/r))^{1/4}`（Shakura–Sunyaev 1973 / Novikov–Thorne 牛顿化），峰值在 `1.361 r_in`；`I ∝ T⁴`；频移 `T_obs = g·T`、`I_obs = g⁴·I`（同一个 `g` 两处相乘，蓝侧才不会"很亮但不蓝"）；`g` = 引力红移 × 开普勒多普勒 |
| `BlackHoleLensPixels.kt` | 逐像素烘焙（纯函数） | `radianceAt` → 曝光 + sRGB → ARGB 数组；每行检查取消；同种子可复算 |
| `BlackHoleGlowPaths.kt` | 两条渲染通道 | `EMULATOR_BAKED`（512² 贴图）/ `DEVICE_GPU`（片元着色器）；共用常量：倾角 72°、边缘比例 0.28；模式只在组合根选一次 |
| `GravitationalLens.kt` | 背景星点的透镜偏折 | 纯几何：正后方恒星搬到爱因斯坦环上并按放大率提亮 |
| `HdrRgb.kt` | 烘焙循环复用的可变 HDR 颜色 | 分量可 >1；26 万次循环里避免几十万个短命对象 |
| `HorizonSky.kt` | 站在事件视界上的天空模型 | 逃逸锥（锥外纯黑）、光子环、临界碰撞参数、眼高钳位 |
| `HorizonSurfacePainter.kt` | 视界 T2 窗面着色器 | 纯黑地面 + 逃逸锥天穹，恒不透明 |
| `adapter/BlackHoleLensBakeJob.kt` | 把烘焙放后台 | 守护线程、逐行取消、成功/失败/取消都置 `finished`；避免 9.7 s 冻一帧 |
| `adapter/BlackHoleLensTexture.kt` | ARGB → 平台贴图 | 只允许帧线程：建位图 → `setPixels` → `TextureResource.create` → 回收位图 |

### 3.4 `celestial/` · 通用外观配方（12 个文件）

| 文件 | 作用 | 关键算法 |
| --- | --- | --- |
| ★ `appearance/PlanetAppearance.kt` | 一颗天体的外观配方 | `SurfaceKind`（ROCKY / GAS / ICE）+ 预置参数 + 大气/光照；半径归一化为 1。**迁入自 `pre_dev_celestial_lab` 子项目，公式与参数逐字一致，不要在这里调** |
| `appearance/CloudLatitudeBands.kt` | 云的纬度带 | 把"到处一样密"改成地球那种纬向分区：ITCZ 增益、副热带干旱、中纬风暴带；切比雪夫拟合 |
| ★ `shading/PlanetSurfaceShader.kt` | 与几何无关的程序化表面配色 | 法向 + 配方 + 噪声 → 颜色 + "是否水面"；`sampleInto` 零分配入口（T2 一帧 7,552 纹素，每纹素新建颜色对象约 1 MB/帧）；分支：大陆 / 海洋 / 极冠 / 云 / 带纹 / 涡旋 / 裂隙 |
| `shading/SurfaceScratch.kt` | `sampleInto` 的复用容器 | 颜色输出 + 域扭曲坐标 + 水面标志，逐纹素复用 |
| `color/Blackbody.kt` | 有效温度 → 线性色 | 380–780 nm 积分普朗克谱 × CIE 1931 配色函数；主序星夸张、最大通道归一 |
| `color/LinearColor.kt` | 线性光三通道 | 允许 HDR >1；混合 / 亮度 / 到显示 sRGB |
| `color/MutableLinearColor.kt` | 可变版本 | 热循环零分配 |
| `noise/ValueNoise3.kt` | 确定性三维值噪声 | fBm / 脊状 / 域扭曲 / smootherstep；整数哈希 |
| ★ `ring/RingDistribution.kt` | 星环分布 | 环带参数 + 径向环纹 LUT + 扇形权重 + 垂直软边 + 光学深度 |
| ★ `ring/RingOptics.kt` | 星环体积光学 | 沿光线区间积分尘埃雾与颗粒 → 颜色 + 透射率（含自吸收、阴影透射、LOD 计数） |
| `ring/RingParticles.kt` | 环内颗粒三档画法 | 雾 / 亮点 / 陨石，按投影半径分档；覆盖率与岩石色调 |
| `orbit/SolarRingTable.kt` | 真实环数据表 | 内外半径、法向光学厚度、反照率、环带、扇形弧（土星 / 天王星） |

### 3.5 `universe/` · 窗外圆面、天球、星空、星系、深空（43 个文件）

| 文件 | 作用 | 关键算法 / 常量 |
| --- | --- | --- |
| ★ `BodyImpostorTexture.kt` | 天体圆面 + 发光贴图 | 两种口径：**加法圆面**把亮度写 RGB、alpha 恒 1；**实体圆面**把覆盖度写 alpha（256²、4×4 超采样、过渡带以物理半径为中心），配 alpha over 才不会半透明或切方块。不能复用星点 PSF 贴图（到站后只剩一个亮点） |
| `BodyImpostorMesh.kt` | 天体列表 → 一个 mesh | 四边形放大到视半径 2.6 倍（圆面只占中间），顶点色，一次 draw call |
| ★ `BodyDiscSkinRules.kt` | 圆面用哪个图集槽 | 地球认名、巨行星按类型、矮行星按**平衡温度**分冰质/荒漠，其余按气候归类 |
| `BodyDiscAtlasFile.kt` | 图集静态槽编解码 | `assets/universe/body_disc_static.bin`：`BDSC` magic、版本 1、裸 ARGB；真机冷进程烘 6 404 ms ⇒ 改离线资产（BUG-0049 第 21 次） |
| `CenterBodySurface.kt` | 中心天体该画什么表面 | 光球（1024² 圆面）/ 平滑高温面 / 吸积盘阴影，以及光晕色 |
| `StarColor.kt` | 恒星颜色的物理链路 | 普朗克 × CIE 1931 → sRGB |
| ★ `StarGlare.kt` | 眼底眩光 | 由真实角径 + 色温算视觉适应后的光斑（半角/颜色/亮度）：远看是平面光源、靠近放大变暗、到 2° 交给 3D 恒星球时归零 |
| `StarGlareTexture.kt` | 晕圈 / 拖尾贴图 | 程序化径向衰减，进程级缓存 |
| `Starfield.kt` / `StarPointMesh.kt` | 星空球与星点 | 星点用几何四边形（角尺寸/亮度按星等），共用一份球网格 |
| ★ `SkyBody.kt` | 窗外几何天体的纯数据 | 方向 + 半角 + 颜色 + 类型；`isSystemCenter` 是"能不能走真球与逼近"的唯一判据 |
| ★ `SystemSkyLayout.kt` | 行星系 → 窗外天体列表 | 角距 / 方位角是**显示约定**，不是轨道相位；半角下限防亚像素抖动 |
| ★ `GalacticSkyLayout.kt` | 星系 / 星系团 → 窗外天体列表 | 形态三档（旋涡/棒旋/椭圆）+ 阶段码 0–7，由 id 派生 |
| `SkySpherical.kt` | 球面排布小工具 | 切平面基 / 偏角 / 方位角 / 等分 |
| `SkyBodyImpostorGate.kt` | impostor 重建门控 | 方向/半角/颜色/相位太阳方向/条数任一明显变化才重传；超巡平飞挡掉约 96% 的帧 |
| `SkyLayerDrawStyle.kt` / `SkyLayerRadii.kt` | 图层混合与球半径 | 天体用 alpha over、星点用加法；星点球必须在背景球之内 |
| ★ `SunAngularSize.kt` | 太阳角径的唯一来源 | 三带都读 `asin(R/d)`；`DISPLAY_FLOOR_HALF_ANGLE_DEG = 0.15°` 只压亚像素抖动（生效到 1.78 AU）；`radiusSolarOfLuminosity` 用 Stefan–Boltzmann 从光度+温度反解半径 |
| ★ `SunDiskMesh.kt` | 地面太阳盘 | 169 顶点径向扇面，圆面 + 亮边 + 外晕**全由顶点色承担**——绑贴图的 `UnlitMaterial` 会被平台整批跳过（BUG-0216） |
| `PlanetPhase.kt` | 行星圆面昼夜相位 | 球面法线 · 恒星方向；夜面留 6% 环境底；光晕顶点钳到单位圆防夜面亮环 |
| `PlanetRings.kt` | 有环行星的环来源 | 土星 `RingPresets("saturn")`、天王星内联窄暗环 1.72–2.03 R，其余无环 |
| `PlanetObliquity.kt` | 自转轴倾角 → 环面法线 | `(sinθcosφ, cosθ, sinθsinφ)`；数值取 NASA Planetary Fact Sheet（土星 26.73°、天王星 97.77°） |
| `PlanetModel.kt` | 行星物理量 | 半径→质量→重力；轨道→平衡温度；雪线与宜居带 |
| `PlanetLanding.kt` | 生成侧行星 → 表面类别 | 天体尺度 / 降落视觉档 / 最低带 AU 半径的唯一映射 |
| `StarCatalog.kt` | 星表加载 | 赤经/赤纬/星等/距离/光谱型解码 |
| ★ `DeepSkyAppearance.kt` | 深空天体外观规则 | 星表形态 + 表面亮度决定画成什么样；de Vaucouleurs / 旋臂 / 星团颗粒 |
| `DeepSkyAtlas.kt` / `DeepSkyAtlasFile.kt` / `DeepSkyTileColor.kt` | 32 格形态图集 | 优先读离线烘焙资产，缺失时回退解析函数；格号 → UV 的唯一入口 |
| `DeepSkyCatalog.kt` / `DeepSkyGalaxyRecipe.kt` | 深空星表与配方接缝 | OpenNGC + Abell；别名折叠、形态映射、角径缩放 |
| `DeepSkyMesh.kt` | 深空一次 draw call | 公告板 + 亮度按星等 |
| `GalaxySkyTexture.kt` / `GalaxySkySample.kt` / `GalaxySkyRadianceSource.kt` | 程序化银河天图 | 契约：给定银道坐标返回亮度/颜色/消光；等距柱面烘图 = 低分辨率包络放大 + 4 阶球面值噪声 |
| `NebulaSpectrum.kt` | 星云显示色 | 按发射线（Hα / O III / S II）波长与相对强度积分出 CIE 色度，而不是手挑 tint |
| `HomeGalaxyPanorama.kt` | 母星系烘好天球的加载器 | 解码失败返回 null（上层降级到 2K） |
| `VoidGalaxyImpostor.kt` / `VoidGalaxyMesh.kt` | 跃迁逼近的单颗/多颗星系占位 | 单位四边形：角径走实体缩放、亮度走材质基色，整段逼近零网格重建 |
| `ProceduralSkyFallback.kt` | 天图烘不出来时拿什么当底 | 三态 `READY/BAKING/FAILED` → 换图 / 保留 / 黑底 |
| `CompactRemnantCatalog.kt` | 具名致密天体目录 | 天文学里有专名的黑洞 / 中子星 / 白矮星登记成可搜索目标 |
| `BlackHoleTestSystem.kt` | 黑洞测试床 | 10 M☉ 母星 → 3 M☉ 残骸 + 中子星 0.5 AU + 白矮星 2.0 AU；只由 debug 指令直达 |
| `SkyDome.kt` | 地面天空穹顶实体 | 切片 H，与地表世界共用 |

### 3.6 `atmosphere/` · 气巨与冰巨（4 个文件）

| 文件 | 作用 | 关键算法 |
| --- | --- | --- |
| `DeepAtmosphereProfile.kt` | 高程剖面 | 只回答"高程 ↔ 气压"（10 bar → 1 bar）、标高、可见光光学厚度倍数；不再决定画面 |
| ★ `GasGiantSeaSkin.kt` | 画面配方 | `seaColorInto`（光谱海 + 解析涟漪 + **眼高相关的距离雾**）、`skyColorInto`（不透明云墙 + 贴身云团）、`cloudAlpha`（84 m 格 × 8 团解析球）；`palette.p0..p4` 同时是 GPU 窗面的色板端口 |
| ★ `GasGiantWeather.kt` | 天气场 | 纬向风 + 行波 + 涡旋，密度 = (种子, 东, 北, 时间) 的纯函数；热路径零分配 |
| `GasGiantDescent.kt` | 下降口径 | 眼在高程轴上的位置 → 白化 / 压暗 / 偏暖 + 海面距离雾特征距离（4 500 m → 900 m） |

### 3.7 `skin/` · 真实地球（3 个文件）

| 文件 | 作用 | 关键算法 |
| --- | --- | --- |
| ★ `EarthSkin.kt` | 真实地球皮肤 | 等距圆柱反照率（sRGB）+ 高程（米）按方向双线性采样，**按采样足迹选 mip**；`OceanGlint` 给洋面镜面斑；标量重载供地形热循环零分配 |
| ★ `EarthDiscBake.kt` | 窗外圆面（T0）的地球 | 正交投影：圆面归一化坐标 → 线性色；圆外（半径 ≥1）返大气色；固定足迹 ≈80 km |
| `EarthIdentity.kt` | "哪颗是地球"的唯一判据 | 显示名 `地球`，三处调用点共用 |

### 3.8 `planet/` · 行星物理与气候（5 个文件）

| 文件 | 作用 |
| --- | --- |
| `AtmosphereProfile.kt` | 逐天体大气剖面：成分/温度/重力/标高/`τR(G/B)`/`τM`/`mieG`/云壳上下沿/云量；按气候档取原型再按**该天体重力**缩放标高与光学厚度 |
| `SurfaceClimate.kt` | 岩石天体的气候档：决定色板 / 海平面 / 云量 / 大气色 |
| `PlanetSurfaceKind.kt` | 表面类别：有没有固体地表、有没有云顶 |
| `LandingVisualProfile.kt` | 降落近域按哪套规则被对待（阶段 L0） |
| `SunPathOptics.kt` | 太阳越低、气柱越长 ⇒ 逐通道相对透过率；闭合式空气质量（天顶 1 / 地平线 37.90）+ Rayleigh/Mie/臭氧垂直厚度；GLSL 同源 |

### 3.9 `surface/` · T2 近域窗面、云、雾、环、临边（30 个文件）

| 文件 | 作用 | 关键算法 |
| --- | --- | --- |
| ★ `CloudField.kt` | 云的**唯一**细节场定义 | 四条路径（T1 顶点色 / T2 CPU 光栅 / T2 GPU 窗面 / T3 贴地穹顶）共用同一套频带与阈值；四层高斯**垂直剖面** + 一根连续柱取 max（中段密度 0.62）；五档频带 22…85000；`cellPx` 淡入；24→56 px 颗粒退场；消光 1/2000 m、单步视线 120 km、自阴影步长 1.2 km |
| `CloudDeck.kt` | 逐天体的云层高度表 | 地球档 2 / 6 / 9 / 13 km，半宽 1.2 km |
| `CloudRenderMode.kt` | 云载体三选一 | `TEXTURE`（预烘位图 768×193）/ `GPU_SKY`（片元体积步进）/ `VERTEX`（12k 顶点色）；换载体不许换云形 |
| `cloud/CloudProfile.kt` / `CloudLayerSpec.kt` | 云剖面与层规格 | 与 GLSL 逐条镜像 |
| ★ `cloud/CloudDomeTexture.kt` | 云贴图烘焙 | 把"不透明度 + 相对亮度"烘成 RGBA 位图；真机实测体积云 2.4 fps vs 顶点色 32.7 fps，贴图是折中 |
| `cloud/CloudDomeParams.kt` | GPU 云穹顶参数打包 | 端口顺序与 GLSL 形参一一对应（改顺序 = 静默失效） |
| `cloud/CloudDomeAnchorKey.kt` | 缓存键的落点格 | 量化到约 1.8°（火星约 106 km），格内换基误差远小于云斑角尺度 |
| ★ `gpu/PlanetSurfaceRecipe.kt` | 表面着色器的参数配方 | 足迹（屏幕像素口径）× 世界波长细节梯 400 km / 100 km / 25 km / 6.25 km / 1.56 km + 三个起伏波长 |
| ★ `adapter/PlanetSurfaceShaderSurface.kt` | 表面着色器的**模拟器版** | 把配方喂给 CPU 光栅 / 顶点色 |
| ★ `adapter/PlanetLimbHalo.kt` | 剪影外的大气临边光晕 | 352 顶点环网，径向亮度烘进**顶点色**（绑贴图会被平台整批丢）；昼夜改成"均匀层 + 方向层"两层刚性图案 |
| ★ `GasGiantSurfacePainter.kt` | 气巨 T2 窗面 | 投影 → 天体方向（三行点积）；视线 → 当地 ENU；颜色交给 `GasGiantSeaSkin` |
| `EarthSkinSurfacePainter.kt` | 地球 T2 窗面 | 采样 `EarthSkin`，加临边雾与云 |
| `TerrainSurfacePainter.kt` / `SurfaceColorizer.kt` | 地形着色 | 高度带 → 底色族 → 斑驳度；同一片地表在 T0–T3 落同一底色族 |
| `WaterShading.kt` | 水面 | 反射 + 菲涅尔 + 波纹 |
| `DistanceHaze.kt` / `AerialPerspective.kt` | 距离雾 / 空气透视 | 远景消隐与色偏 |
| `SkyOptics.kt` / `GroundSkyPalette.kt` | 天空光学的调色 | 天顶/地平/太阳侧的色板 |
| `RingProxy.kt` / `adapter/RingProxyAdapter.kt` | 星环的球面代理 | 把 `celestial/ring` 的光学积分变成实体 |
| `SphereProxy.kt` / `adapter/SphereProxyAdapter.kt` | 球面代理（T1） | CPU 顶点色版的球面天体 |
| `adapter/EarthAlbedoTexture.kt` / `EarthDemTexture.kt` | 地球贴图加载 | 等距圆柱反照率 + 高程 |
| `adapter/CloudDomeMesh.kt` / `adapter/CloudDomeTextureLayer.kt` / `CloudPuffMesh.kt` / `AtmosphereDomeMesh.kt` | 云的三种载体网格 + 大气穹顶 | 顶点色云穹顶（128×96 段）/ 贴图云穹顶（uv0 球面）/ 云团粒子 / 大气壳 |

> `surface/` 里**没有**收录地形流式加载、LOD 切换、分块与接管门（`TerrainStreamer`、`tiled/`、
> `T2TakeoverGate` 等）：那是"地表世界生成与运行"，不属于"天体外观"，见 `docs/design/tiled-terrain-path.md`。

---

## 4. 算法详解（六条最容易读错的）

### 4.1 恒星圆面：为什么是"贴图"而不是"球 + 顶点色"

顶点网格的分辨率上限就是"看得见几颗米粒"的上限。L6 球（40 962 顶点、顶点间距 1.08°）
在 25° 的圆面上只有约 20 px 一粒，采样出来是一层奶油色渐变。改成 512² 圆面贴图后，
每颗米粒是一个纹素。附带两个好处：临边昏暗天然正确（贴图就是"从眼睛看到的样子"，
公告板每帧正对眼睛）；不存在球面 UV 经线接缝。代价是没有球体的近侧遮挡——在舱内 14 m
看 25° 圆面，球面近极点与圆面中心深度差 4.7 m，观感无差。

```
颜色 = 基色 × 临边昏暗逐通道(μ) × (1 − 2a + 2a·米粒) × 黑子 × 光斑
μ    = sqrt(1 − r²)               （r = 圆面归一化半径，直接由屏幕坐标给出）
米粒  = 归一化的 Σ|valueNoise|     （零交叉形成暗纹网络，格子内部是亮斑）
```

### 4.2 日冕：从"幂律雾"改成"指数冕流"

Baumbach (1937) 的三项幂律是给 1–10 R☉ 的真实观测拟合的，尾巴很长（`r⁻¹` 项）。
在本项目的公告板上，它只剩一件事：整扇窗糊上一层没有结构的灰雾。现在改成两层：

| 层 | 公式 | 作用 |
| --- | --- | --- |
| 贴边亮环 | 高斯，`σ = RIM_SIGMA_RADII` | 色球 / 内冕的陡降 |
| 指数冕流 | `e^{−(r−1)/0.18}` | 1.5 R 处降到边缘的 6%，2 R 处 1.6%——亮度集中在轮廓外 0.1–0.3 R |
| 角向调制 | 5 条**质数**谐波 `cos(nθ)` | 避免谐波重合出周期性斑块 |
| 赤道偏置 | 极区压到 35% | 极区冕洞 |
| 盔状冕流 | 少量宽瓣 + 侧向暗腔 | 底部宽、顶端尖 |
| 针状体 | 亮环上的高次谐波 | 轮廓不是干净的正圆 |

### 4.3 中子星射流：脊柱 + 羽（2026-12-06 第七轮）

前六轮都在调"一根管子 + 末端张开一把伞"，参照图的语言其实不同：**一根极细极亮、
几乎笔直的脊柱，外面缠着几条柔软、互相穿插、末端逐渐化开的丝**。所以这一版是两层：

| 层 | 几何 | 观感 |
| --- | --- | --- |
| 脊柱 | 直径 ≈ 长度/76 的等径圆管（28 边形），蛇形中心线 ±0.043 rad、周期 0.60 L，末端 7% 羽化 | 极细极亮的一根针 |
| 羽 | 6 条绕轴细丝，轴环 `5.2R·t^1.15` 连续外扩（**没有"恒定段 → 突张"的台阶**），±32% 编织、1/6 圈相位差、0.78–1.00 长短错落、两端化开 | 越往外越散、末端化开的丝 |

关键约束：
- **两极严格逐位镜像**（`p` 与 `n` 同时取反），不允许"两条各建一套参数"；
- 单位 = 星体半径，同一份网格给任何半径的中子星用；
- 面亮度沿长度：中段 0.86 → 散射前亮结 1.00 → 尾段 `1/宽度` 稀释 ≈0.35 → 端面只收 1.2%；
  依据 Blandford & Königl 1979（面亮度 ∝ 1/宽度，近端光学厚、远端光学薄）；
- 6 条丝**合并成一份网格**（1 个实体、1 次绘制，约 2160 顶点），否则是 12 次绘制、12 份材质。

### 4.4 黑洞：为什么用 `u = 1/r` 的标量轨道方程

光子轨迹一定落在"初始位置 × 初始方向"张成的平面内。平面内用
`u'' + u = 3Mu²`（`u = 1/r`，对 φ 求导）描述就够：每步 4 次加速度求值、十几个浮点运算。
三维版每步维护 6 个状态量还要归一化，成本 3–4 倍——而贴图烘焙是**逐像素**跑。

`b_crit = 3√3 M = 2.598 R_s` 由有效势极大点给出；单测用二分法复核偏折角
`α ≈ 4GM/(c²b) = 2R_s/b` 与 `b_crit`。

命中判定：盘面是无限薄平面，射线每穿过一次就有一次"盘面命中"，命中点半径落在
`[r_in, r_out]` 才算真打在盘上。真实薄盘光学厚会挡住后面所有内容，所以**第一个有效命中就停**
——这正是"盘的前缘 + 阴影边缘上方卷起来的次级像"那张经典构图的成因，不需要额外区分主像/次级像。

### 4.5 吸积盘：`g` 要同时改温度和强度

`T_obs = g·T`、`I_obs = g⁴·I`，用同一个 `g` 两处相乘，蓝色一侧才不会出现
"很亮但不蓝"或"很蓝但不亮"的假象。`g` = 引力红移 × 开普勒多普勒，其中多普勒项用
盘面物质切向速度 `β` 与"光子离开方向"的夹角。温度剖面
`T(r) ∝ (r_in/r)^{3/4}(1−√(r_in/r))^{1/4}` 在 `1.361 r_in` 取极大——这就是"内缘不是最亮"的
物理原因。

### 4.6 同一个天体两条通道：亮度必须同口径

远看是圆面公告板（材质基色乘在**编码后的显示值**上），近看是 CPU 逐纹素光栅
（直接写线性值）。同一个 `surfaceGain = 0.55` 在两边相差 `0.55^(1−1/2.2) ≈ 1.4` 倍，
接管那一帧整块亮一截。修法：

```kotlin
// StarExposure.applyDisplayGain：sRGB 编码 → 乘增益 → 解码回线性
encoded = srgbEncode(linear)
dimmed  = encoded * gain
return   srgbDecode(dimmed)      // 屏幕值 = sRGB(linear) × gain，与 T1 逐字节相同
```

实测（同一机位、冷色掩膜量均色）：4.0 km `118.7` → 3.6 km `120.7` → 100 m `122.0`，
差 <2%，与"增益=1 时两通道差 1.7%"同量级。详见 `docs/bugs/BUG-0279`。

---

## 5. 贴图与材质素材的引用说明

### 5.1 打包内的素材（11 个）

| 包内路径 | 尺寸 / 大小 | 用途 | 生成方式 / 来源 | 许可 |
| --- | --- | --- | --- | --- |
| `textures/earth/albedo_4096.png` | 4096×2048 RGB, 4.9 MB | 真实地球反照率（T0 圆面 / T1 球 / T2 窗面） | Solar System Scope 8K Earth Daymap（NASA Blue Marble 衍生） | **CC BY 4.0，必须署名** |
| `textures/earth/height_2048.png` | 2048×1024 灰度, 694 KB | 地球高程（米），地形与海岸线 | AWS Terrain Tiles (Mapzen/joerd) **只取 z ≤ 4** | 公有领域（ETOPO1 / SRTM / GMTED2010） |
| `textures/ground/detail_albedo_512.png` | 512², 315 KB | 地表细节反照率 | ambientCG **Ground103**（PBRPhotogrammetry 实拍） | **CC0 1.0** |
| `textures/ground/detail_normal_512.png` | 512², 544 KB | 地表细节法线（OpenGL 约定） | 同上 | **CC0 1.0** |
| `textures/universe/body_disc_static.bin` | 1792×256 ARGB, 1.75 MB | 圆面图集 7 槽中 6 个固定槽（通用/气巨/冰巨/荒漠/冰质/月面） | **本项目自建**：离线跑同一份 `computeStaticDiscSlotPixels()` | 项目自有 |
| `textures/deepsky/deep_sky_atlas.bin` | 32 格 × 64 px, 384 KB | 深空形态图集（椭圆/旋涡/棒旋/星团/星云） | **本项目自建**：星系生成器在 JVM 上渲出 | 项目自有 |
| `textures/deepsky/deep_sky_catalog.bin` | 2 068 个天体, 62 KB | 深空星表 | OpenNGC (CC BY-SA 4.0) + Abell (NASA 公共领域) | **数据 CC BY-SA 4.0**（代码不受影响） |
| `textures/stars/home_galaxy_equirect_2048.jpg` | 2048×1024, 638 KB | 母星系窗外天球（低档） | **本项目自研**程序化银河渲染 + 重投影 | 项目自有 |
| `textures/stars/home_galaxy_equirect_4096.jpg` | 4096×2048, 1.9 MB | 同上（中档） | 同上 | 项目自有 |
| `textures/stars/star_catalog.bin` | 78 KB | 恒星数据（赤经/赤纬/星等/距离/光谱型） | HYG Database v4.1 | **CC BY-SA 4.0**（数据；代码不受影响） |
| `textures/starmap/cmb-planck2013.jpg` | 1.5 MB | 星图的微波背景全天图 | ESA / Planck Collaboration（NASA 分发） | 公共领域 |

**未收录**：`home_galaxy_equirect_8192.jpg`（4.8 MB，画质档最高一级）、
`starmap/observable-tracers.bin`（24 MB，属星图而非天体外观）。需要时按 §5.3 的脚本重新生成。

### 5.2 署名义务（转交时必须一起给）

```
地球表面影像：Solar System Scope (solarsystemscope.com), CC BY 4.0
基于 NASA Visible Earth / Blue Marble（公有领域）

恒星数据：HYG Database v4.1 (astronexus) 及其上游 Hipparcos / Yale BSC5 / Gliese，
          按 CC BY-SA 4.0 释出（数据；项目代码不受影响）

深空星表：OpenNGC (Mattia Verga), CC BY-SA 4.0；
          Abell 星系团 (Abell, Corwin & Olowin 1989；NASA/GSFC HEASARC)，公共领域

微波背景：ESA / Planck Collaboration，NASA Planck Science Center 分发，公共领域

地表细节：ambientCG Ground103 (Lennart Demes), CC0 1.0
```

各目录自带的 `SOURCE.md` 是**权威版本**（含下载 URL、获取日期、许可核实日期、
为什么不用 NASA 原始地址等），本表只是摘要。**单独拷走 `textures/` 时不要丢掉这些文件**。

### 5.3 重新生成素材的脚本（在源仓库里，不在本包）

| 素材 | 脚本 / 入口 | 命令 |
| --- | --- | --- |
| 地球反照率 + 高程 | `tools/earth/bake_earth.py` | `python tools\earth\bake_earth.py`（有缓存则跳过下载） |
| 圆面图集静态槽 | `BodyDiscStaticBakeTest` | `$env:BODY_DISC_BAKE_DIR="…/assets/universe"; .\gradlew.bat :app:testDebugUnitTest --tests "*BodyDiscStaticBakeTest*"` |
| 深空形态图集 | `GalaxyAtlasBakeTest` | `$env:DEEPSKY_BAKE_DIR="…/assets/deepsky"; … --tests "*GalaxyAtlasBakeTest*"` |
| 母星系全景 | `tools/sky/bake_home_sky.py` | 见 `tools/sky/README.md` |
| 深空星表 | `tools/deep-sky/build_deep_sky_catalog.py` | `python tools\deep-sky\build_deep_sky_catalog.py` |
| 着色器 bundle | `tools/asset/pack-shaders.ps1` | 本包 `tools/pack-shaders.ps1`（需 PICO Spatial Editor 环境） |

### 5.4 贴图与代码的对应关系（改图先看这张表）

| 贴图 / 资产 | 谁读它 | 读它的代码 |
| --- | --- | --- |
| `earth/albedo_4096.png` | 地球反照率 | `skin/EarthSkin.kt`、`surface/adapter/EarthAlbedoTexture.kt` |
| `earth/height_2048.png` | 地球高程 | `skin/EarthSkin.kt`、`surface/adapter/EarthDemTexture.kt` |
| `ground/detail_*.png` | 地表细节 | `surface/adapter/GroundDetailTextures.kt`（未收录，属地形外观） |
| `universe/body_disc_static.bin` | 圆面图集固定槽 | `universe/BodyDiscAtlasFile.kt` → `BodyDiscSkinRules` 选槽 |
| `deepsky/deep_sky_atlas.bin` | 深空 32 格形态 | `universe/DeepSkyAtlas.kt` |
| `deepsky/deep_sky_catalog.bin` | 深空星表 | `universe/DeepSkyCatalog.kt` |
| `stars/home_galaxy_equirect_*.jpg` | 母星系天球 | `universe/HomeGalaxyPanorama.kt` |
| `stars/star_catalog.bin` | 恒星数据 | `universe/StarCatalog.kt` |
| `starmap/cmb-planck2013.jpg` | 微波背景（星图） | `starmap/`（未收录，属星图） |

**运行时程序化生成、不在包里的贴图**（都由代码现算，所以没有文件）：

| 贴图 | 生成者 | 尺寸 |
| --- | --- | --- |
| 恒星圆面 | `star/StarSurfaceDisc.kt` + `adapter/StarSurfaceBakeJob.kt` | 512²（占位 96²） |
| 日冕 | `star/StarCorona.kt` + `StarAdapter` | 1024² |
| 吸积盘（平面示意） | `star/AccretionRing.kt` | 1024² |
| 黑洞透镜 | `blackhole/BlackHoleLensPixels.kt` + `BlackHoleLensTexture` | 512² |
| 天体圆面 / 发光（impostor） | `universe/BodyImpostorTexture.kt` | 256²（4×4 超采样） |
| 星点晕圈 / 拖尾 | `universe/StarGlareTexture.kt` | 进程级缓存 |
| 云穹顶贴图 | `surface/cloud/CloudDomeTexture.kt` | 768×193 |
| 圆面图集的**地球槽** | `BodyDiscAtlasFile.fillEarthDiscSlot` | 256²，运行时填 |

### 5.5 着色器 → 材质 → 网格的绑定点

着色器不是直接被 Kotlin 加载的：它们先进 PICO Spatial Editor 的资产管线
（`.usda` 场景声明材质，`.glsl` 提供实现），打包成 `editor-asset.bundle`，
运行时用 `ShaderGraphMaterial.loadFromAssetBundle(...)` 取。

| 着色器 | 场景 | 用在哪 | Kotlin 侧 |
| --- | --- | --- | --- |
| `planetSurface.glsl` | `PlanetSurfaceScene.usda` | T2 球面（完整版：体积云 + 起伏光照） | `surface/adapter/PlanetSurfaceShaderSurface.kt` |
| `planetSurfaceLite.glsl` | `PlanetSurfaceScene.usda` | 圆面 / 轻量路径（同一算法、少采样） | 同上 |
| `cloudDome.glsl` | `CloudDomeScene.usda`、`SurfaceSkyScene.usda` | 贴地云穹顶 / 合成天空 | `surface/cloud/CloudDomeGpuSteps.kt`（步数唯一副本） |
| `galaxyDisk.glsl` | `GalaxyDiskScene.usda` | 星系盘 | `universe/adapter/GalaxyDiskShader.kt` |
| `terrainChunk.glsl` | `TerrainChunkScene.usda` | 地形分块 | 未收录（地形） |
| `horizonWiring.glsl` | `VertexTextureScene.usda` | 顶点纹理探针 | 未收录（探针） |
| `terrainProbe.glsl` / `vertexProbe.glsl` | 探针场景 | 管线自测 | 未收录 |

> **Kotlin 侧有一份常量副本**（步数、阈值）。改 GLSL 不改 Kotlin，`*ShaderParityTest`
> 会红；改 Kotlin 不改 GLSL 则是静默失效。这是本项目刻意保留的"两份必须同值"。

---

## 6. 接进别的工程需要什么

| 依赖 | 内容 | 缺了会怎样 |
| --- | --- | --- |
| 数学类型 | `com.spacetraveler.math` 的 `DoubleVec3`、`LinearRgb`、`MutableLinearRgb`、`Vec3`、`SeededNoise`、`PoleGuard` | 纯函数层全部编译不过（本包未收录，见源仓库 `math/`） |
| 平台类型 | `com.pico.spatial.*` 的 `MeshModel`、`ModelEntity`、`UnlitMaterial`、`TextureResource`、`Color4`、`Vector3` | 只有 `adapter/` 与 `*Mesh.kt` 需要；纯函数层零依赖 |
| 着色器管线 | PICO Spatial Editor + `spatialbundle` | T2 GPU 窗面、云穹顶、星系盘不可用（可退回 CPU 光栅） |
| 平台行为约束 | ① `UnlitMaterial` 绑基色贴图会导致**整个实体不画**；② 材质基色乘在**显示域** | 前者表现为"太阳盘/云团整层消失"，后者表现为"换带亮度台阶" |

平台两条约束都有实测记录，见 `docs/bugs/BUG-0279`（显示域）与源仓库 BUG-0216（绑贴图不画）。
若目标平台没有这两条限制，`applyDisplayGain` 可以退化成直接相乘，但**两条通道必须一起改**。

---

## 7. 已知边界与坑（读代码前先知道）

| 现象 | 原因 | 在哪 |
| --- | --- | --- |
| 贴近恒星时"亮一下" | 增益乘在显示域 vs 线性域 | `docs/bugs/BUG-0279` |
| 太阳盘 / 云团整层不画 | 给 `UnlitMaterial` 绑基色贴图 | `universe/SunDiskMesh.kt` 文件头 |
| 星系圆面糊成一张脸 | 顶点网格分辨率上限 | `star/StarSurfaceDisc.kt` 文件头 |
| 气巨太空外观灰白 | `planetSurface.glsl` 的 `kind>0.5` 只有大气内口径 | 源仓库 BUG-0278 |
| 体积云出现同心色带 | 形状场边界细于 8 步 raymarch 的步长 | 源仓库 BUG-0276 |
| 圆面图集首启 ANR | 真机冷进程主线程烘 6 404 ms | `universe/BodyDiscAtlasFile.kt` 文件头 |

---

## 8. 文档索引（包内）

| 文档 | 读它解决什么 |
| --- | --- |
| `docs/design/celestial-generation-params.md` | 各类天体的生成参数表（唯一权威） |
| `docs/design/celestial-generation-research.md` | 外观生成的调研与参考实现对比 |
| `docs/design/universe-visuals.md` | 宇宙视觉的现行设计（最长、最全） |
| `docs/design/space-appearance-non-earth-bodies.md` | 非地球天体的太空外观口径 |
| `docs/design/planet-surface-visual-benchmark.md` | 行星表面视觉基准 |
| `docs/design/generation-paths-inventory.md` | 生成路径盘点（哪条路径画什么） |
| `docs/design/sky-generation-research.md` | 星空 / 银河天图生成调研 |
| `docs/design/cloud-lod-and-translucency-research.md` | 云的分级与半透明调研 |
| `docs/design/sky-scattering-and-ambient-research.md` | 天空散射与环境光调研 |
| `docs/architecture/ADR-0026-…md` | 为什么圆面走表面着色器（而不是独立 impostor） |
| `docs/changes/2026-12-06-neutron-star-jet-reference-style.md` | 射流第七轮的参照图实测剖面与取舍 |
| `docs/changes/2026-12-06-neutron-star-jet-emission-profile.md` | 射流面亮度口径（Blandford & Königl） |
| `docs/bugs/BUG-0279-…md` | 跨通道亮度台阶的完整根因与判据 |

---

## 9. 快照与变更

- 快照对应源仓库提交：`feature/tiered-rendering` 分支（2026-12-06 工作区状态，含未提交改动）。
- 源仓库的 `docs/index/` 是文件级的权威索引；本包的文件清单是它的**子集**，
  删掉了飞行、导航、房间、UI、存档与地形流式加载。
- 命名与注释规范：全项目使用"完整英文单词组合 + 写清单位与坐标系"的约定；
  想理解为什么某个常量是这个值，直接读它的 KDoc——本项目要求每个常量都写实测依据。





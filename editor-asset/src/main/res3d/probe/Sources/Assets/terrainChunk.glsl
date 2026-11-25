// ─── T3 地形块网格表面着色器（Custom Function 源文件）───────────────────────
//
// 来源：本项目自写。思路是公开的数值方法（Lambert 光照 / 距离雾 / 分带配色 /
// 值噪声细节 / 有限差分微法线），没有拷贝任何第三方实现。
//
// 用途：把 T3 真几何地形块（`ChunkMesh`）的**插值顶点位置与法线**读进片元，
// 逐像素做 Lambert 光照 + 距离雾 + 色板配色（F1），再叠反照率细节与微法线（F2）。
// 它替代"窗面光线追踪"那条 T2 路径（`planetSurface.glsl`），让地表成为真正的 3D 网格
// （R-T3-1 / R-T3-2）。
//
// 与 `planetSurface.glsl` 的关系：那边是**球面光线追踪器**，从窗面片元坐标反推视线、
// 求交球面、再中心差分求法线，**不读网格顶点属性**；本文件正相反——顶点位置与法线
// 由网格插值进来，片元只做光照、配色与细节。两者**不是**同一份代码的两版，不能互相替换。
//
// ## 平台限制（照抄官方文档，改这段代码时不能违反）
// * 不能用 `uniform`：所有外部数据走节点 Input 端口（Kotlin `setParameter` 喂）；
// * 不能用 `half`；
// * 不能 `samplerCube`，`sampler2D` 可以。
//
// ## 坐标系约定（必须与 Kotlin 侧 `TerrainMeshPool` / `ChunkMesh` 一致）
// * 顶点位置 / 法线都是 **object 空间**（`ND_position_vector3 space="object"` /
//   `ND_normal_vector3 space="object"`），即**网格原始数据**（不含 terrainRoot 的
//   ENU→Stage 旋转，也不含块实体 Transform）。这些原始数据是**天体坐标系（body frame）**：
//   `ChunkMesh.normals` 来自 `TerrainHeightField.normalAt`（天体坐标单位法线），
//   `positionsM` 是 `direction*(R+h) - anchorPosition`（块中心为原点的 body frame 向量）。
// * 因此太阳方向、锚点方向、眼睛偏移都按**天体坐标系**传入，与法线同框点积。

// ─── 光照 / 雾 / 天空常量：与 `SurfaceColorizer` 同名同值（两侧不能漂）────────
const float TC_AMBIENT_WITH_ATMOSPHERE = 0.30;
const float TC_AMBIENT_AIRLESS = 0.22;
// ─── 环境光随太阳仰角衰减（2026-11-24）────────────────────────────────────────
//
// **为什么必须做**：环境光这一项代表"天光"（大气散射 + 气辉 + 星光），它只可能在
// 太阳照到这片天顶时存在。把它写成常量 0.30 的后果是**夜面地面和正午一样亮**
// （实测脚下仍 `92/255`，太阳仰角 −14° 时 `lightFactor` 恒 0.30）——
// 于是"夜面"只体现在天空色上，地面永远是一块均匀的暖沙。
//
// 曲线：`sunUp`（当地太阳仰角的正弦）在 `TC_AMBIENT_SUN_LOW … TC_AMBIENT_SUN_FULL`
// （−12.7° … +12.7°）之间平滑过渡，两端外各自夹住。**满昼取原值**（白天一格不变），
// 只有晨昏线与夜面变暗 —— 这样不需要重新标定白天的任何配色。
//
// 夜面地板（不是 0）：
//   * 有大气 → `0.06`，代表气辉 + 星光散射（天空底色本身是 `TC_SKY_NIGHT_AIRGLOW`）；
//   * 无大气 → `0.03`，代表纯星光（天空底色是 `TC_SKY_NIGHT`，比地面更黑才对）。
// 地板值只影响"夜里能看清多少"，不影响白天的画面；调它也只需改这两个数。
const float TC_AMBIENT_NIGHT_WITH_ATMOSPHERE = 0.06;
const float TC_AMBIENT_NIGHT_AIRLESS = 0.03;
const float TC_AMBIENT_SUN_LOW = -0.22;
const float TC_AMBIENT_SUN_FULL = 0.22;
const float TC_DIFFUSE = 0.70;
// 雾从"本带边缘"的哪一段开始起雾 / 到哪一段完全饱和（都是 `viewDistanceM` 的倍数）。
//
// 2026-11-17 晚改：原来是 `haze = d / (0.6 · V)`，即 0.6V 处就饱和、0 m 起就线性吃雾。
// 贴地时 V 只有 0.97 km（3 环 × 325 m），于是 300 m 处已糊掉 51%、584 m 外全是天空色 ——
// 屏幕上唯一有结构的中近景被雾自己抹平，用户看到的是"一块渐变"。
// 现在 0.55V 以内一点也不吃雾，只在 [0.55V, V] 这一段收边：地面保住了反照率与细节，
// 带边缘仍然过渡到大天气色（不露"世界尽头"）。
const float TC_HAZE_START_FRACTION = 0.55;
const float TC_HAZE_FULL_FRACTION = 1.0;

// ─── 地形自阴影（地平线图 / Horizon Mapping，Nelson Max 1988）───────────────
//
// 数据是 CPU 在玩家周围 4 km 烘的一张 512×512、8 个方位的**地平线仰角**图，
// 8 个方位按 R/G/B 分装在 3 张贴图里（`HorizonMap.packArgb`）。本文件只做
// 「查两个方位 + 插值 + 与太阳仰角比较」，**不扫地形**。
//
// 方位约定必须与 `HorizonMap.AZIMUTH_OFFSETS` 逐项一致：
//   0 = 东、45 = 东北、90 = 北、135 = 西北、180 = 西、225 = 西南、270 = 南、315 = 东南
// 即**从"东"往"北"量**（俯视逆时针）。写成"从北顺时针"只会得到整体转 90° 的阴影，
// 画面看起来"有阴影"，很难第一眼认出是错的 —— 这就是这条注释存在的理由。
const float TC_HORIZON_AZIMUTH_STEP_DEG = 45.0;
// 软边半宽（度）：必须与 `HorizonMap.SOFT_EDGE_DEG` 同值。太阳角半径 0.27°
// + 量化 0.353° + 双线性平滑，1.0° 是"看不出硬边、也不糊掉山影"的下限。
const float TC_HORIZON_SOFT_DEG = 1.0;
// 编码量程：字节 0..255 ↔ 仰角 0..90 度（`HorizonMap.encodeElevationDeg`）。
// 取样值 s（0..1）直接乘这个数就是仰角，**前提是贴图按线性色解码**
// （`.usda` 里 `samplerParameters.colorSpace` 为空 = 不转换）。若哪天被当成 sRGB，
// 这条乘法会失效，表现为"低仰角的影子偏深、高仰角几乎没影"。
const float TC_HORIZON_MAX_ELEVATION_DEG = 90.0;

// 天空色（雾的饱和目标）：**逐值镜像** `AtmosphereSky` 的 DAY_SKY / NIGHT_SKY /
// SUN_UP_LOW / SUN_UP_FULL。着色器读不到 Kotlin 常量，而加端口要走一遍 USDA 重建回合，
// 所以在这里复制一份，并由 `AtmosphereSkyGlslConstantsTest` 解析本文件比对 —— 改一边不同步，测试就红。
//
// 为什么必须随太阳高度变化：贴地窗口常落在晨昏线一侧（`sunUp ≈ 0.24`），夜面 / 无大气时
// 若仍把地面拉向浅蓝，地平线会在黑天上发亮，看起来像"地面自己会发光"。
//
// **TC_SKY_DAY 只作温带默认值的镜像**：真正生效的白昼天空色由第 22 号端口 `daySky` 传入
// （`GroundSkyPalette.daySkyOf(body.climate)`）。写死地球蓝的后果实测过 —— 火星落地后
// 地面被雾压成青绿色（2026-11-18，R−B = −35.5），见 `GroundSkyPalette` 的类注释。
//
// **夜空分两档**（2026-11-21，BUG-0161）：有大气 → 气辉底色；无大气 → 近黑。
// 判据取已存在的 `hasAtmosphere` 端口，不再新增端口（加端口要多走一遍 USDA 重建回合）。
// 真空必须真的接近黑：旧值 0.02（sRGB ≈ 39）比"有大气夜面"还亮，导致两条档位无法区分。
// 数值是 `AtmosphereSky.NIGHT_SKY` / `NIGHT_SKY_AIRGLOW` 的逐值镜像，
// `AtmosphereSkyTest.glsl里的天空常量必须与Kotlin侧同值` 会解析这两个常量。
// 注意雾只吃"地平线总色"：气辉层的均匀剖面不进 GLSL（雾到地平线就饱和，没有天顶可言）。
// 0.140 / 0.160 / 0.200 是 2026-11-21 实测反推的：`UnlitMaterial` 基色直接出现在
// 8 位缓冲里（0.52 → 133/255），所以"屏幕读数 = 基色 × 255"。这一档 ⇒ 36–51/255。
const vec3 TC_SKY_DAY = vec3(0.52, 0.62, 0.78);
const vec3 TC_SKY_NIGHT = vec3(0.0008, 0.0009, 0.0012);
const vec3 TC_SKY_NIGHT_AIRGLOW = vec3(0.140, 0.160, 0.200);
const float TC_SKY_SUN_LOW = -0.18;
const float TC_SKY_SUN_FULL = 0.10;

// ─── 细节常量（F2）──────────────────────────────────────────────────────────
//
// 格宽必须与 Kotlin `TerrainChunkDetailFrame.FINE_CELL_M` / `COARSE_CELL_M` 同值：
// CPU 用它们算「整数格号 + 格内小数」，片元用它们算块内偏移的格数 —— 差一点整块纹理就相对地面滑移。
// `TerrainChunkDetailFrameTest` 会读本文件校验这两个数。
const float TC_DETAIL_CELL_FINE_M = 2.0;
const float TC_DETAIL_CELL_COARSE_M = 8.0;

// ─── 值噪声的统计量：所有"±X%"的幅度都必须先除它（2026-11-17，BUG-0123 §16.2）───
//
// `tcCellNoise` 是 8 个均匀随机格点的**三线性插值**：格心处 8 个权重都是 1/8，
// 方差只有均匀分布的 1/12 × 1 → 1σ ≈ 0.102；格角处权重集中，最大 0.29。
// 整片平均下来实测/复算 ≈ 0.15 —— **不是 0.29**。
// 直接拿 (noise − 0.5) × 2 × 幅度 当"±幅度"，实际只有一半多一点，这是"细节看不见"的根因。
const float TC_VALUE_NOISE_SIGMA = 0.15;
// 细/粗两八度按 0.55 / 0.45 混合后的 1σ：sqrt(0.55² + 0.45²) × σ = 0.71 × 0.15。
// 两路噪声独立同分布 ⇒ 方差相加；这个系数也让"两八度互相抵消"这件事显式化。
const float TC_OCTAVE_COMBINED_SIGMA = 0.107;

// 细节强度 / 岩石 / 山顶阈值：与 `planetSurfaceLite.glsl` 的 `PS_*` 系列同值同义，
// 让 T3 网格地表与 T2 窗面的近地观感一致（`docs/design/landing-and-terrain.md` §5.5）。
//
// **2026-11-17 晚重标定（BUG-0123 §16.2）**：这里的 0.35 原来是按「wobble ∈ [−0.5, 0.5]」
// 写的，即期望反照率倍率 ±35%。但 wobble 是**三线性插值的值噪声**，8 角平均后 1σ 只有
// 0.15（均匀量才是 0.29），细/粗两八度按 0.55/0.45 合起来再乘 0.71 ⇒ 实际 1σ ≈ 0.035，
// 现场反算 4–7%，肉眼看不出（实测地面 32×32 块内 R 标准差中位 8.98/255）。
// 现在把 wobble 先**归一化到 1σ = 1**，再乘这个常量，取值就是「倍率的 1σ」：
// 0.22 ⇒ ±22%（15% 是能看出起伏的经验门槛），clamp 在 ±2σ 附近防止过冲。
const float TC_DETAIL_STRENGTH = 0.22;
// 岩石坡度：**线性坡度**（√(2(1−cosθ)) ≈ 倾角，水平 1 m 抬升多少 m），不是 1−cosθ。
// 贴地可见的地形起伏主要来自 1.4 km(60 m)/340 m(20 m) 频带，局部坡度 3–15%。
// 4% 起（≈2.3°，缓丘开始露岩）、18% 饱和（≈10°，陡坡全岩）。
// 旧值 0.06/0.35 是按 1−cosθ 写的（≈20°/49°），在 2–5% 的缓坡上 1−cosθ ≈ 0.0014，
// 岩石层从不出现（BUG-0123 §16 重标定，与 F4 的 TC_TINT_TILT_* 同一量纲）。
const float TC_ROCK_SLOPE_START = 0.04;
const float TC_ROCK_SLOPE_FULL = 0.18;
const float TC_ROCK_BRIGHTNESS = 0.82;
const float TC_ROCK_DESATURATE = 0.45;
const float TC_PEAK_START = 0.62;
const float TC_PEAK_FULL = 0.95;
const float TC_PEAK_MIX = 0.55;

// ─── 局部起伏尺度（陆地配色分带的横轴，2026-11-18，BUG-0123 §16 重标定）────────
//
// 为什么需要它：旧配色 `heightRatio = heightM / amplitudeM`，amplitudeM = 6000 m，
// 贴地 5 m 眼高时 heightM 只有几十米 ⇒ heightRatio ≈ 0.002，整片可见地表全压进
// 「低地」第一段色板 ⇒ 只剩一个基色（平涂）。
//
// 局部起伏尺度 = amplitudeM × 本比例。比例 = 贴地可见中频带(1.4 km/340 m/85 m…)的
// 1σ 相对全球 1σ 的份额。中频带 1σ = sqrt(60²+20²+5.5²+1.4²+…) ≈ 63 m，
// 全球 1σ = reliefSigmaMeters ≈ 3959 m，两者经 metersPerNormalizedUnit 同比例缩放 ⇒
// 63/3959 ≈ 0.016，再加 6 km 频带在 2 km 视距内的部分贡献，取 0.02
// （≈ 120 m @ 6000 m 振幅）。它随振幅线性缩放：月球(3000 m)自动得到 60 m。
const float TC_LOCAL_RELIEF_FRACTION = 0.02;

// 细节按距离淡出：近处满强度，远处几乎为 0。
// **绝对距离**（米），不是本带视距的比例：切片 H 把 `viewDistanceM` 改成"地面画到多远"
// （贴地时只有几百米），再按比例淡出会让 60 m 外就没有细节 —— 细节淡出的依据是
// "2 m 的格子还占不占得到一个像素"，与地面画到多远无关。
// 4000 / 14000：0.03°/像素的窗面上，2 m 格子在 4 km 处约 1.6 像素，14 km 处约 0.45 像素。
const float TC_DETAIL_FADE_START_M = 4000.0;
const float TC_DETAIL_FADE_END_M = 14000.0;

// 微法线的有限差分：步长按格宽计（0.6 格 = 1.2 m），强度是法线倾斜上限的经验值。
// 太大（> 1）会在低太阳角下把地面打成碎玻璃，太小则看不出起伏。
const float TC_DETAIL_BUMP_STEP_CELLS = 0.6;
const float TC_DETAIL_BUMP_STRENGTH = 0.55;

// ── 近场颗粒（F3）────────────────────────────────────────────────────────────
//
// 为什么还要更细的一档：贴地时看得最清楚的一段是 **57–500 m**（5 m 眼高、10° 窗），
// 2 m / 8 m 两个八度在这一段各自占到 1–3°（30–90 px），看上去是"色块拼布"而不是土面。
// 再加一档 0.5 m 格（0.5/57 ≈ 0.5° ≈ 14 px）才有"土"的颗粒感。
//
// 格宽必须是 2 m 的整数分之一，且**先转成整数再乘 4**：`detailFineBase` 在天体坐标下
// 可以达到 6.7e6（13 544 km / 2 m），乘 4 会越过 float32 的 24 位尾数 → 相邻块格号错位（§9 禁止项）。
const float TC_GRAIN_CELL_M = 0.5;
// 颗粒强度（相对反照率的乘性幅度）。
// 0.5 m 格噪声的 1σ 实测 0.223（比 2 m 那档高：格比像素小，采样更接近原始格点值），
// 所以 `(grain − 0.5) × 2 × 0.30` 的 1σ ≈ 13% —— 干土那种细颗粒感，再大就成雪花了。
const float TC_GRAIN_STRENGTH = 0.30;
// 颗粒按距离淡出：0.5 m 格在 0.03°/px 的窗面上超过 600 m 就不到 1 px，留着只会闪。
const float TC_GRAIN_FADE_START_M = 150.0;
const float TC_GRAIN_FADE_END_M = 900.0;

// 假遮蔽（ambient occlusion）：真实遮蔽要阴影贴图，模拟器这条通道没有。
// 用 8 m 噪声当"局部高度"，低处压暗、高处提亮 —— 即使太阳仰角只有十几度、Lambert
// 变化几个百分点，地面也能读出一层起伏（实测依据见 BUG-0123 §14：4.2 m / 100 m 的起伏
// 在 14° 太阳下 Lambert 只变 4%，没有这一项整片就是一块平色）。
//
// **2026-11-17 晚重标定**：原来是 `mix(0.78, 1.10, mound)` 直接吃噪声原值，
// mound 的 1σ 只有 0.15 ⇒ 实际只变 ±5%（§16.2）。现在先把 mound 归一化到 [0,1]（±1.5σ），
// 再取 0.80…1.12 —— 倍率 1σ ≈ 0.33 × 0.32 ≈ 11%，比原来大一倍且仍然"柔和"。
const float TC_FAKE_AO_DARKEN = 0.80;
const float TC_FAKE_AO_BRIGHTEN = 1.12;
// mound → [0,1] 的归一化跨度：1.5σ 折叠进 0.5 个区间宽度 ⇒ 系数 1/(2 × 1.5σ) = 1/(3σ)。
const float TC_FAKE_AO_SPAN_SIGMAS = 3.0;

// ── 近地色层（F4）：与高度无关的色相 / 亮度层次 ───────────────────────────────
//
// 为什么还要这一层：`heightRatio` = 高度 / 振幅，贴地 5 m 时只有 ≈ 0.0022，
// 整个 11 km 地面全落在**同一段**色板带 ⇒ 只剩一个基色。前面几条（细节倍率、颗粒、
// 假 AO）都只是同一色的明暗，读不出"坡是石、壑是土"的层次（2026-11-17 现场反馈）。
//
// 这一层吃两样东西，都是已有的量，**不改色板常量 p0..p4**：
//   ① 线性坡度（几何真实，带方向性：脊线偏暖偏亮、沟谷偏冷偏暗）；
//   ② 24 m 粗噪声（成片：同一坡度上也有成片的冷暖块）。
// 格宽 24 m：贴地 5 m 眼高时占 1–4°，与 8 m 那档（假 AO）不是一个尺度，
// 不会把 8 m 的起伏重复画两遍；比 2 m 细节档大一个数量级，负责"成片"而不是"颗粒"。
const float TC_TINT_CELL_M = 24.0;
// 线性坡度门槛（米/米）。**必须是线性坡度而不是 1−cos**：1−cosθ 在 3° 只有 0.0014，
// 没法写成与实测对照的百分比；√(2(1−cosθ)) 才是"水平位移 1 m 抬升多少 m"。
// 实测贴地局部坡度 2–5%，所以 1.2% 起算、9% 饱和（≈ 0.7° 到 5°）。
const float TC_TINT_TILT_START = 0.012;
const float TC_TINT_TILT_FULL = 0.090;
// 两个来源的幅度：坡度给方向性（0.75），噪声给成片色差（0.65）。
// 归一化后两者 1σ 合计 ≈ 1.0 个"色阶单位"（tint ∈ 约 ±2），再映射到端点色。
const float TC_TINT_TILT_WEIGHT = 0.75;
const float TC_TINT_NOISE_WEIGHT = 0.65;
// 端点色（**乘性**，与反照率相乘）：暖 = 缓坡 / 土（略亮、偏红），冷 = 陡坡 / 岩（略暗、偏蓝）。
// 幅度刻意压在 ±10%：再大就变成"彩色地形"，会与色板本身（植被 / 岩石 / 雪线）打架。
const vec3 TC_TINT_WARM = vec3(1.10, 1.03, 0.95);
const vec3 TC_TINT_COOL = vec3(0.90, 0.95, 1.05);

// ─── 水面常量（T3 移植自 `planetSurface.glsl` 的 PS_WATER_*，同源口径）────────
//
// 吸收长度 / 泡沫深度 / 底质与 T2 的 PS_* 同值：T2/T3 交接处水色不跳。
// 浅水 / 深水色与 T2 `psShadeWater` 的 shallowWater / deepWater 同值同义。
// 这些量是观感参数：吸收长度决定"多深看不到底"，泡沫深度决定岸线白边多宽。
const float TC_WATER_ABSORPTION_M = 220.0;
const float TC_FOAM_DEPTH_M = 12.0;
const vec3 TC_WATER_SEABED = vec3(0.34, 0.33, 0.26);
const vec3 TC_WATER_SHALLOW = vec3(0.06, 0.22, 0.26);
const vec3 TC_WATER_DEEP = vec3(0.012, 0.055, 0.095);
// 波纹法线：细格（2 m）有限差分，步长与陆地微法线相同、强度更弱（水面比土面光滑）。
// 强度 0.25 ⇒ 波纹倾角约 5°：够在高光里看到碎光，又不会把水面画成"波纹钢"。
const float TC_WATER_RIPPLE_STEP_CELLS = 0.6;
const float TC_WATER_RIPPLE_STRENGTH = 0.25;

/**
 * 掠射菲涅尔的**上限**（BUG-0153 §10，2026-11-21）。
 *
 * ## 为什么真实海面需要这个上限
 *
 * Schlick 公式在掠射角给出 `F → 1`，那是对**理想平面**、且反射**真实天空梯度**成立的。
 * 本项目的水面反射色只有一个常数 `sky`（地平线天空色），于是 `F → 1` 等于
 * "整片海逐像素贴上天顶色"：平视时海面比天空还亮，读起来是灰白地面而不是水。
 *
 * 0.55 的来源：真实海面有 ±5°–20° 的波面斜率，一个像素覆盖的是一簇法线，
 * 平均反射率永远到不了 1（粗糙海面的等效 Fresnel 上限约 0.5–0.7）。
 * 取 0.55 让掠射角仍保留 45% 的水体色，同时近天底（0.02）完全不受影响。
 *
 * **不要**为了"看起来更像水"继续往下调：调到 0.3 以下时，太阳高光会与水体脱开，
 * 海面变成一块深蓝塑料（`.tmp-shots` 上有过这一版）。
 */
const float TC_WATER_MAX_FRESNEL = 0.38f;

// ─── 水面专用的雾（BUG-0153 根因 D / 修复 2B，2026-11-21）────────────────────
//
// 为什么水面不能共用陆地的雾曲线：陆地的雾是**收边**手段（本带真实覆盖之外就该
// 融进大气色，否则露"世界尽头"），而海面在真实世界里一直到地平线都是有色的水体 +
// 天空反射，不会在 1.8 km 处变成大气色。
// 实测（深洋 `land 5 2 0 180`，5 m 眼高，产品包）：`雾饱和=1832m`，
// 而 5 m 眼高的几何地平线是 7980 m ⇒ 可见海面的 **77% 距离段**被画成 100% 天空色，
// 海与天逐像素同色，画面读起来是"灰白地面"。
//
// 两条改动：
//   ① 水面雾的起点推后（[TC_WATER_HAZE_START_FRACTION]），只让最外一圈收边 ——
//      中景保住水体色，才有"水"的层次；
//   ② 水面雾的**饱和目标**不是天空色，而是 [TC_WATER_FAR_SKY_GAIN] × 天空色：比天空暗、
//      比天空更蓝。这样带边缘仍然是"过渡到大气色"，但在视觉地平线处留下一道
//      可辨认的明暗分界（天空比海面亮），而不是让海直接消失在天里。
//
// 增益的来历：真实海面在掠射角反射的是**低空**，且波面斜率让平均反射率到不了 1，
// 加上长路径气溶胶让"地平线以上的天"更白 ⇒ 远海比天空暗 30–40%，蓝通道保留最多。
const float TC_WATER_HAZE_START_FRACTION = 0.72f;
const vec3 TC_WATER_FAR_SKY_GAIN = vec3(0.50, 0.60, 0.76);

// ─── 阶段 F1·探针：顶点法线通道自检 ────────────────────────────────────────
// 只接一个输入端口（object 空间法线）+ 一个颜色输出，没有端口顺序歧义。
// 判据：立方体 6 面出现 6 种方向色（+X 红 / -X 青 / +Y 绿 / -Y 紫 / +Z 蓝 / -Z 黄）
// = ND_normal_vector3 编译进 Custom Function 且方向正确。
// **2026-11-17 已验完**（KB 06 §4.0.4.3），运行时开关 `TerrainChunkShaderProbe.ATTACHED = false`；
// 保留函数体是因为材质 `TerrainNormalProbeMaterial` 仍引用它（删了打包会失败）。
//
// @param objectNormal 片元 object 空间法线（插值顶点法线，未经过全局变换）
// @param colorOut 输出颜色，法线 `n` 映射到 `n*0.5 + 0.5`（各分量落在 [0,1]）
void normalProbe(vec3 objectNormal, out vec3 colorOut)
{
    colorOut = objectNormal * 0.5 + vec3(0.5);
}

// ─── 色板分带（T3 局部起伏版）──────────────────────────────────────────────
//
// 旧版与 `planetSurfaceLite.glsl` 的 `psBiome` 同构（heightRatio = h/6000 m 分带），
// 但那套分带是给 T2 球面射线追踪的**陡峭山脉**用的：雪线 0.62 ≈ 3700 m、
// 岩石带 0.06 ≈ 20°。T3 真几何地形贴地时局部坡度只有 2–5%、heightRatio ≈ 0.002，
// 整片可见地表全落在「低地」第一段 ⇒ 平涂。所以这里改成**局部起伏**归一化（见
// TC_LOCAL_RELIEF_FRACTION）：heightM 是「相对海平面」的高度（0 = 海平面），
//   0 → 低地(p2)、localReliefM/3 → 高地(p3)、localReliefM → 峰顶(p4)；
// 海陆分界直接看 heightM 符号（海平面是全球概念，不随局部起伏漂）。
vec3 tcBiome(float heightM, float localReliefM, vec3 p0, vec3 p1, vec3 p2, vec3 p3, vec3 p4)
{
    float scale = max(localReliefM, 1e-6);
    if (heightM < 0.0)
    {
        // 海洋：0 → 浅海(p1)，-scale 及更深 → 深海(p0)。
        float depth = clamp(-heightM / scale, 0.0, 1.0);
        return mix(p1, p0, depth);
    }
    // 陆地三段：与旧 psBiome 的 3 段同形，只是横轴从「全球高度比」换成「局部高度」。
    float land = clamp(heightM / scale, 0.0, 1.0);
    float scaled = land * 3.0;
    float band = floor(clamp(scaled, 0.0, 2.999));
    float local = clamp(scaled - band, 0.0, 1.0);
    if (band < 0.5) return mix(p2, p3, local);
    if (band < 1.5) return mix(p3, p4, local);
    return p4;
}

// ─── 32 位哈希 + 值噪声（F2）───────────────────────────────────────────────
//
// 与 `planetSurfaceLite.glsl` 的 `psHashU32` / `psCellNoise` 同构（同一个混洗常数表），
// 但**输入是绝对整数格号**而不是 `direction × (R/λ)`：
// 整数格号在 CPU 侧算好、片元只做整数加法，所以相邻块还原出同一个格号 ⇒ 细节无缝
// （详见 `TerrainChunkDetailFrame` 的注释与 §9 禁止项）。
//
// 不用 64 位 `uvec2` 模拟：真机版那样内联进循环会让模拟器的 ANGLE/D3D 编译爆掉
// （KB 05 C73）。这里只要"看起来像地形"，32 位足够。

uint tcHashU32(ivec3 cell, uint seed)
{
    uint h = seed;
    h ^= uint(cell.x) * 0x9E3779B1u;
    h ^= uint(cell.y) * 0x85EBCA77u;
    h ^= uint(cell.z) * 0xC2B2AE3Du;
    h ^= h >> 15;
    h *= 0x2C1B3C6Du;
    h ^= h >> 12;
    h *= 0x297A2D39u;
    h ^= h >> 15;
    return h;
}

// 取低 24 位：float32 尾数正好 24 位，除法不引入额外量化。
float tcHash01(ivec3 cell, uint seed)
{
    return float(tcHashU32(cell, seed) & 0xFFFFFFu) / 16777216.0;
}

float tcSmooth(float t) { return t * t * t * (t * (t * 6.0 - 15.0) + 10.0); }

// 三线性插值的值噪声（格点哈希 → smoothstep 混合 → 8 角插值）。
float tcCellNoise(ivec3 cell, vec3 f, uint seed)
{
    vec3 s = vec3(tcSmooth(f.x), tcSmooth(f.y), tcSmooth(f.z));

    float c000 = tcHash01(cell + ivec3(0, 0, 0), seed);
    float c100 = tcHash01(cell + ivec3(1, 0, 0), seed);
    float c010 = tcHash01(cell + ivec3(0, 1, 0), seed);
    float c110 = tcHash01(cell + ivec3(1, 1, 0), seed);
    float c001 = tcHash01(cell + ivec3(0, 0, 1), seed);
    float c101 = tcHash01(cell + ivec3(1, 0, 1), seed);
    float c011 = tcHash01(cell + ivec3(0, 1, 1), seed);
    float c111 = tcHash01(cell + ivec3(1, 1, 1), seed);

    float x00 = mix(c000, c100, s.x);
    float x10 = mix(c010, c110, s.x);
    float x01 = mix(c001, c101, s.x);
    float x11 = mix(c011, c111, s.x);
    return mix(mix(x00, x10, s.y), mix(x01, x11, s.y), s.z);
}

// ─── 细节采样：绝对格号 = CPU 整数格号 + CPU 格内小数 + 片元块内偏移 ─────────
//
// @param cellBase 整数格号（CPU 传，值本身是整数；float32 精确）
// @param cellFraction 块锚点在格内的位置（CPU 传，[0,1)）
// @param localCells 片元相对块锚点的偏移，换算成格数（fragPos / 格宽）
// @return 0–1 的值噪声
float tcDetailAt(vec3 cellBase, vec3 cellFraction, vec3 localCells, uint seed)
{
    vec3 q = cellFraction + localCells;
    // 整数格号用整数加法（精确）；格内位置用 fract（q 为负时 GLSL 的 fract 仍是 [0,1)）。
    ivec3 cell = ivec3(cellBase) + ivec3(floor(q));
    return tcCellNoise(cell, fract(q), seed);
}

// 反照率细节倍率：细 / 粗两个八度混合，**先归一化到 1σ = 1** 再乘强度。
//
// 返回值区间 [0.55, 1.45] 是 ±2σ 的截断（0.22 × 2 = 0.44），不是"最大振幅"：
// 值噪声的分布集中在中间，截断截掉的是很稀的尾部，不会出现整片硬边。
float tcDetailMultiplier(
    vec3 fineBase,
    vec3 fineFraction,
    vec3 coarseBase,
    vec3 coarseFraction,
    vec3 fragPos,
    uint seed)
{
    float fine = tcDetailAt(fineBase, fineFraction, fragPos / TC_DETAIL_CELL_FINE_M, seed ^ 0x9E3779B1u);
    float coarse = tcDetailAt(coarseBase, coarseFraction, fragPos / TC_DETAIL_CELL_COARSE_M, seed ^ 0xC2B2AE35u);
    // 归一化后 wobble 的 1σ = 1（见 TC_OCTAVE_COMBINED_SIGMA 的注释）
    float wobble = ((coarse - 0.5) * 0.55 + (fine - 0.5) * 0.45) / TC_OCTAVE_COMBINED_SIGMA;
    return clamp(1.0 + wobble * TC_DETAIL_STRENGTH, 0.55, 1.45);
}

// 0.5 m 颗粒（F3）：由 2 m 格号细分 4×4×4 得到。
//
// ## 为什么必须"先转整数、再乘 4"
//
// `fineBase` 是绝对格号，13 544 km 半径下可到 6.7e6。若写成 `ivec3(fineBase * 4.0)`，
// 乘法先溢出 float32 的 24 位尾数（16 777 216），相邻块的格号会差 1–4 格
// ⇒ 块边界上颗粒错位、肉眼看得见接缝（`t3-terrain-implementation-plan.md` §9）。
// 这里 `ivec3(fineBase) * 4` 是 int32 乘法，精确。
//
// @param fineBase 2 m 格整数格号（CPU 传）
// @param fineFraction 2 m 格格内小数（CPU 传）
// @param fragPos 片元 object 空间位置（米，块中心为原点）
// @return 0–1 的值噪声
float tcGrainAt(vec3 fineBase, vec3 fineFraction, vec3 fragPos, uint seed)
{
    // 以 2 m 格为单位的块内偏移（小量，fragPos 只有几米到几十米）
    vec3 cellUnits = fineFraction + fragPos / TC_DETAIL_CELL_FINE_M;
    // 细分倍数必须是整数常量，才能安全地落到整数乘法上
    const float SUBDIVISION = TC_DETAIL_CELL_FINE_M / TC_GRAIN_CELL_M;
    vec3 subUnits = cellUnits * SUBDIVISION;
    ivec3 cell = ivec3(fineBase) * int(SUBDIVISION) + ivec3(floor(subUnits));
    return tcCellNoise(cell, fract(subUnits), seed);
}

// 微法线：在切平面里沿两个方向各取一个噪声样本，用有限差分得到坡度，// 把插值顶点法线按坡度倾斜。片元级的"顶点之间"的起伏，不影响真实几何。
vec3 tcPerturbNormal(vec3 n, vec3 fineBase, vec3 fineFraction, vec3 fragPos, uint seed)
{
    // 切平面基：辅助轴取与法线最不平行的坐标轴，避免叉积退化。
    vec3 helper = (abs(n.y) < 0.9) ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
    vec3 tangent = normalize(cross(n, helper));
    vec3 bitangent = cross(n, tangent);

    vec3 cellPos = fragPos / TC_DETAIL_CELL_FINE_M;
    float h0 = tcDetailAt(fineBase, fineFraction, cellPos, seed);
    float h1 = tcDetailAt(fineBase, fineFraction, cellPos + tangent * TC_DETAIL_BUMP_STEP_CELLS, seed);
    float h2 = tcDetailAt(fineBase, fineFraction, cellPos + bitangent * TC_DETAIL_BUMP_STEP_CELLS, seed);

    vec3 gradient =
        ((h1 - h0) * tangent + (h2 - h0) * bitangent) / TC_DETAIL_BUMP_STEP_CELLS;
    return normalize(n - gradient * TC_DETAIL_BUMP_STRENGTH);
}

// ─── 水面波纹法线：与 tcPerturbNormal 同构（细格有限差分），强度更弱 ────────
//
// 复用细格**绝对整数格号**（fineBase / fineFraction）保证跨块无缝 —— 不另起坐标通道，
// 也不引入 6.4e6 绝对量（§9 禁止项）。水面比土面光滑，所以步长与陆地一致、
// 强度单独调小。
//
// @param n 插值顶点法线（body frame，单位）
// @param fineBase / fineFraction 细格（2 m）绝对格坐标基准（CPU 传）
// @param fragPos 片元 object 空间位置（米，块中心为原点）
// @param seed 噪声种子
// @return 加了波纹坡度的单位法线
vec3 tcWaterRippleNormal(vec3 n, vec3 fineBase, vec3 fineFraction, vec3 fragPos, uint seed)
{
    vec3 helper = (abs(n.y) < 0.9) ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
    vec3 tangent = normalize(cross(n, helper));
    vec3 bitangent = cross(n, tangent);

    vec3 cellPos = fragPos / TC_DETAIL_CELL_FINE_M;
    float h0 = tcDetailAt(fineBase, fineFraction, cellPos, seed);
    float h1 = tcDetailAt(fineBase, fineFraction, cellPos + tangent * TC_WATER_RIPPLE_STEP_CELLS, seed);
    float h2 = tcDetailAt(fineBase, fineFraction, cellPos + bitangent * TC_WATER_RIPPLE_STEP_CELLS, seed);

    vec3 gradient =
        ((h1 - h0) * tangent + (h2 - h0) * bitangent) / TC_WATER_RIPPLE_STEP_CELLS;
    return normalize(n - gradient * TC_WATER_RIPPLE_STRENGTH);
}

// ─── 水面着色（T3 网格版）：移植自 `planetSurface.glsl` 的 psShadeWater ──────
//
// 四项观感：波纹法线（上）、Schlick 菲涅尔、双叶太阳高光（窄直反射 + 宽碎光）、
// 深度吸收。方向约定照抄 BUG-0119 的教训：`viewDir` = 命中点 → 眼睛（朝外），
// 所以菲涅尔入射角余弦是 `dot(n, viewDir)`（不加负号），半程向量是
// `normalize(sunDir + viewDir)`（两项都朝外，相加）。
//
// @param n 插值顶点法线（body frame，单位）
// @param viewDir 命中点 → 眼睛（body frame，单位）
// @param sunDir 命中点 → 主星（body frame，单位）
// @param depth01 水色饱和比：0 = 岸线，1 = 深到看不见底
// @param foam 近岸泡沫强度 0–1
// @param sky 反射天空色（已随太阳高度）
// @return 线性颜色（未色调映射，未乘距离雾）
vec3 tcShadeWater(
    vec3 n,
    vec3 viewDir,
    vec3 sunDir,
    float depth01,
    float foam,
    vec3 sky,
    vec3 fineBase,
    vec3 fineFraction,
    vec3 fragPos,
    uint seed)
{
    vec3 nw = tcWaterRippleNormal(n, fineBase, fineFraction, fragPos, seed);
    // Schlick：F0 = 0.02（水折射率 1.33）。正对水面 ≈ 0.02（看得见水体），掠射趋近上限。
    // 上限 0.55 而不是 1.0：本项目反射色是常数天空色，真到 1 就是"整片海 = 天空"（BUG-0153 §10）。
    float cosTheta = clamp(dot(nw, viewDir), 0.0, 1.0);
    float fresnel = min(0.02 + 0.98 * pow(1.0 - cosTheta, 5.0), TC_WATER_MAX_FRESNEL);

    // 水体颜色按深度吸收：浅水趋向浅水色，深水趋向深蓝黑（指数 0.45 让"变深"来得早）。
    vec3 body = mix(TC_WATER_SHALLOW, TC_WATER_DEEP, pow(clamp(depth01, 0.0, 1.0), 0.45));
    // 水体亮度随本地太阳仰角（用几何法线 n，不用波纹法线：背光面暗是几何事实，不是噪声）。
    body *= 0.55 + 0.45 * max(dot(sunDir, n), 0.0);

    // 半程向量：光源与视线都从表面朝外，相加（BUG-0119）。窄叶直反射 + 宽叶碎光。
    vec3 halfDir = normalize(sunDir + viewDir);
    float nDotH = max(dot(nw, halfDir), 0.0);
    float specular = pow(nDotH, 300.0) * 8.0;
    float glitter = pow(nDotH, 30.0) * 0.45;

    vec3 water = mix(body, sky, fresnel);
    water += vec3(1.0, 0.95, 0.85) * (specular + glitter);
    // 近岸泡沫：白色薄带，强度由调用方的噪声打碎。
    water = mix(water, vec3(0.92, 0.95, 0.97), clamp(foam, 0.0, 1.0) * 0.75);
    return clamp(water, vec3(0.0), vec3(1.0));
}

// ─── 地形自阴影：地平线图查询 ───────────────────────────────────────────────
//
// @param mapA/mapB/mapC 三张地平线图的取样颜色（节点图 `ND_image_color3` 喂进来）。
//   8 个方位依次是 A.r/A.g/A.b/B.r/B.g/B.b/C.r/C.g，C.b 是空槽（填 0）。
// @param azimuthIndex 方位下标，0..7（会被 `& 7` 夹住）
// @return 该方位的地平线仰角（度）
float tcHorizonElevationDeg(vec3 mapA, vec3 mapB, vec3 mapC, int azimuthIndex)
{
    // 用局部数组而不是 8 条 if：顺序只在一处定义，改方位布局时只动这个表。
    // GLES3 / Vulkan 都允许对局部数组做动态下标（ES2 不允许，本项目不用 ES2）。
    float channels[8];
    channels[0] = mapA.r;
    channels[1] = mapA.g;
    channels[2] = mapA.b;
    channels[3] = mapB.r;
    channels[4] = mapB.g;
    channels[5] = mapB.b;
    channels[6] = mapC.r;
    channels[7] = mapC.g;
    return channels[azimuthIndex & 7] * TC_HORIZON_MAX_ELEVATION_DEG;
}

// 查一次自阴影：太阳方位落在两个方位通道之间，**先插角、后比较**。
//
// 顺序不能反。反过来（两边各自算 0/1 阴影再插值）会得到半透明阴影边，
// 那不是软边，是两条 45° 折线的接缝（设计文档 §2.4）。
//
// @param sunDirBody 指向主星的方向（天体坐标系，单位）
// @param anchorDirectionBody 块中心方向 = 本地"上"（天体坐标系，单位）
// @param horizonEastBody/horizonNorthBody 地平线图的两条水平轴（天体坐标系，单位）
// @param horizonDegOut 本次查到的地平线仰角（度），调试探针用
// @param azimuthDegOut 太阳方位角（度，0 = 东、90 = 北），调试探针用
// @return 1 = 完全照到，0 = 完全挡住
float tcTerrainShadow(
    vec3 sunDirBody,
    vec3 anchorDirectionBody,
    vec3 horizonEastBody,
    vec3 horizonNorthBody,
    vec3 mapA,
    vec3 mapB,
    vec3 mapC,
    out float horizonDegOut,
    out float azimuthDegOut)
{
    vec3 sunDir = normalize(sunDirBody);
    vec3 up = normalize(anchorDirectionBody);
    float sunUp = clamp(dot(sunDir, up), -1.0, 1.0);
    float sunElevationDeg = degrees(asin(sunUp));

    // 方位：atan2(北分量, 东分量) ⇒ 0 = 东、+90 = 北，与 `AZIMUTH_OFFSETS` 同向。
    float azimuthDeg = degrees(atan2(dot(sunDir, horizonNorthBody), dot(sunDir, horizonEastBody)));
    azimuthDeg = azimuthDeg < 0.0 ? azimuthDeg + 360.0 : azimuthDeg;
    azimuthDegOut = azimuthDeg;

    float position = azimuthDeg / TC_HORIZON_AZIMUTH_STEP_DEG;
    int lower = int(floor(position)) & 7;
    int upper = (lower + 1) & 7;
    float fraction = position - floor(position);

    float horizonLower = tcHorizonElevationDeg(mapA, mapB, mapC, lower);
    float horizonUpper = tcHorizonElevationDeg(mapA, mapB, mapC, upper);
    float horizonDeg = mix(horizonLower, horizonUpper, fraction);
    horizonDegOut = horizonDeg;

    // 与 `HorizonMap.shadowTerm` 同一个式子（smoothstep 的等价写法），
    // 两侧数值一致这件事由 `HorizonShadowTermTest` 这类纯函数锁守着。
    return smoothstep(-TC_HORIZON_SOFT_DEG, TC_HORIZON_SOFT_DEG, sunElevationDeg - horizonDeg);
}

// ─── 环境光：随当地太阳仰角衰减 ────────────────────────────────────────────
//
// @param sunUp 当地太阳仰角的正弦 = `dot(sunDirBody, anchorDirectionBody)`（−1…1）
// @param hasAtmosphere 1 = 有大气（天光更强、夜面地板是气辉而不是纯黑）
// @return 环境光占比（满昼 0.30 / 0.22，夜面 0.06 / 0.03）
//
// 为什么单独成函数而不是写在调用点：CPU 顶点色路径（`SurfaceColorizer.ambientOf`）
// 必须与本函数逐值一致，否则同一个点在 T2 ↔ T3 之间换带时会跳明暗。
float tcAmbientAt(float sunUp, float hasAtmosphere)
{
    float dayAmbient = (hasAtmosphere > 0.5) ? TC_AMBIENT_WITH_ATMOSPHERE : TC_AMBIENT_AIRLESS;
    float nightAmbient =
        (hasAtmosphere > 0.5) ? TC_AMBIENT_NIGHT_WITH_ATMOSPHERE : TC_AMBIENT_NIGHT_AIRLESS;
    return mix(nightAmbient, dayAmbient, smoothstep(TC_AMBIENT_SUN_LOW, TC_AMBIENT_SUN_FULL, sunUp));
}

// ─── 主函数：端口顺序必须与 `TerrainChunkScene.usda` 的声明顺序一致 ──────
// 端口 1–2 由节点图连线喂（`ND_position_vector3` / `ND_normal_vector3`），
// 其余 3–20 是材质参数（Kotlin `setParameter("CustomFunction_Default_N")` 写）。
// 写错一位不会报错，只会画错画面（KB 06 §4.0.4 第 2 条）。
//
// @param fragPos 片元 object 空间位置（块内相对坐标，天体坐标系，块中心为原点）
// @param normal 片元 object 空间法线（插值顶点法线，天体坐标系）
// @param sunDirBody 指向主星的方向（天体坐标系，单位）
// @param anchorDirectionBody 块中心方向（天体坐标系，单位），用于还原高度径向分量
// @param eyeOffsetFromAnchorBody 观察者位置 − 块锚点（天体坐标系，米），用于距离雾
// @param p0..p4 外观色板 5 段（线性光）
// @param anchorHeightM 块中心高度（米，相对海平面），高度基线
// @param seaLevel01 海平面归一化位置（0–1）
// @param amplitudeM 高程振幅（米，3σ），heightRatio 的分母
// @param viewDistanceM 本带**画到多远**（米）：雾在 0.6× 处饱和。细节淡出改用绝对距离，见上方常量
// @param hasAtmosphere 1 = 有大气（环境光更强、天空偏蓝）
// @param invTwoRadiusM 1/(2R)（1/米），曲率项；**不是** `radiusM`
// @param detailFineBase 细格（2 m）整数格号，见 `TerrainChunkDetailFrame`
// @param detailFineFraction 细格格内小数（[0,1)）
// @param detailCoarseBase 粗格（8 m）整数格号
// @param detailCoarseFraction 粗格格内小数（[0,1)）
// @param detailSeed 细节噪声种子（0–16777215，float32 精确）
// @param daySky 白昼天空色（线性光，按气候档取 `GroundSkyPalette.daySkyOf`）：
//   雾的饱和目标。夜面 / 无大气由 `sunUp` 判据把它混向 `TC_SKY_NIGHT`，
//   所以这里只传"满白昼"那一个颜色，不要预先按昼夜调暗。
// @param horizonEastBody 地平线图"东"轴（天体坐标系，单位）：算太阳方位角用
// @param horizonNorthBody 地平线图"北"轴（天体坐标系，单位），同上
// @param horizonMapA/B/C 三张地平线图的取样颜色（节点图连进来，**不是**参数）：
//   8 个方位的仰角字节按 R/G/B 依次装在这 3 张图里，见 `tcHorizonElevationDeg`
// @param hasLiquidWater 1 = 天体有液态水（`heightM < 0` 走水面分支），0 = 干天体（永远陆地）。
//   `heightM < 0` 只表示"低于基准面"，**不等于有海**：干天体的海平面在
//   `height01 = (h/振幅+1)/2 < seaLevel01` 处（火星 0.22 ⇒ −0.56×振幅），
//   若按 0 m 判水，火星整片可见地面会被画成深水，而水面分支不含自阴影（BUG-0142）。
// @param vertexAlbedo 顶点色（几何体颜色，节点图 `GeomColor` 连进来，**不是**参数）：
//   途径有真实反照率时，构建侧把顶点色写成**未受光的线性原色**（`ChunkVertexColorRole.PURE_ALBEDO`），
//   于是这里拿到的就是"外太空看到的那张地表贴图"在大地测量上的采样值。
//   为什么走顶点色而不是再加一张贴图：T3 块边长 19 m–4.9 km，而 4096×2048 的地球反照率
//   一个纹素 ≈ 9.8 km —— 贴图在贴地视场里是一整块纯色，逐顶点采样反而更接近真实（近环 1.2 m 一点），
//   而且省掉一张 33 MB 的 GPU 贴图与每次 0.8 s 的 `TextureResource.create`（KB C50）。
// @param usesVertexAlbedo 1 = 用 `vertexAlbedo` 当底色（真实贴图途径），0 = 程序化色板（默认）。
//   只替换**底色**：岩石化 / 峰顶 / 细节 / 假 AO / 光照 / 雾一律照旧作用在它上面，
//   否则上半段（程序化）与下半段（真实）在 87 m 带边界上会跳色。
// @param colorOut 输出线性色（0–1）
void terrainChunk(
    vec3 fragPos,
    vec3 normal,
    vec3 sunDirBody,
    vec3 anchorDirectionBody,
    vec3 eyeOffsetFromAnchorBody,
    vec3 p0,
    vec3 p1,
    vec3 p2,
    vec3 p3,
    vec3 p4,
    float anchorHeightM,
    float seaLevel01,
    float amplitudeM,
    float viewDistanceM,
    float hasAtmosphere,
    float invTwoRadiusM,
    vec3 detailFineBase,
    vec3 detailFineFraction,
    vec3 detailCoarseBase,
    vec3 detailCoarseFraction,
    float detailSeed,
    vec3 daySky,
    vec3 horizonEastBody,
    vec3 horizonNorthBody,
    vec3 horizonMapA,
    vec3 horizonMapB,
    vec3 horizonMapC,
    float hasLiquidWater,
    vec3 vertexAlbedo,
    float usesVertexAlbedo,
    out vec3 colorOut)
{
    // 高度：块内径向分量 + 块中心高度 + 球面曲率项。
    // 曲率项 ρ²/(2R) 是"切平面到球面的下沉量"的反面：法线方向上的分量因为球面弯曲
    // 少了 ρ²/(2R)，所以要加回去。近环块（19 m）只有 2.8e-5 m，远环块（4.9 km）1.9 m，
    // 对 heightRatio 影响 ≤ 0.03%，但水岸线与山顶判据靠它才在远块上不漂。
    float radialM = dot(fragPos, anchorDirectionBody);
    float rhoSquared = max(dot(fragPos, fragPos) - radialM * radialM, 0.0);
    float heightM = anchorHeightM + radialM + rhoSquared * invTwoRadiusM;
    float heightRatio = heightM / max(amplitudeM, 1e-6);

    // 陆地配色改用局部起伏归一化（TC_LOCAL_RELIEF_FRACTION）；heightRatio 仍保留，
    // 给下方的峰顶(peak)与调试探针用。min 10 m 兜底，防振幅极小的天体除零/分带全挤一段。
    float localReliefM = max(amplitudeM * TC_LOCAL_RELIEF_FRACTION, 10.0);
    vec3 biome = tcBiome(heightM, localReliefM, p0, p1, p2, p3, p4);

    // 真实反照率途径（地球 DEM）：顶点色里是**未受光**的线性原色（构建侧
    // `ChunkVertexColorRole.PURE_ALBEDO`），直接替换程序化底色。
    // 后面的岩石化 / 峰顶 / 细节 / 假 AO / 光照 / 雾一律照旧作用在 `biome` 上，
    // 这样上下两段（> 87 m 走 T2 贴图、< 87 m 走这里）在带边界上不会跳色。
    if (usesVertexAlbedo > 0.5)
    {
        biome = vertexAlbedo;
    }

    // 插值顶点法线长度可能 < 1（陡坡处），点积前归一化，否则 Lambert 被系统性地压低。
    vec3 n = normalize(normal);

    // 距离（雾与细节淡出共用）：观察者在 body frame 的位置 − 块锚点 = eyeOffset，
    // 片元相对块锚点 = fragPos，所以两者之差就是"片元到眼睛"的向量。
    float distanceM = length(fragPos - eyeOffsetFromAnchorBody);
    float detailFade =
        1.0 - smoothstep(TC_DETAIL_FADE_START_M,
                         TC_DETAIL_FADE_END_M,
                         distanceM);
    // 近场颗粒的淡出：放在 `if` 外面是为了让链路判据（`DEBUG_PASS_FACTS`）也能读到它。
    float grainFade = 1.0 - smoothstep(TC_GRAIN_FADE_START_M, TC_GRAIN_FADE_END_M, distanceM);

    vec3 albedo = biome;
    // 探针用：细节分支是否真的进入、以及它算出来的倍率（`DEBUG_PASS_FACTS == 3` 时输出）。
    // 为什么要单独记这两个：`DEBUG_PASS_FACTS == 2` 走的是**无条件**的 `tcDetailMultiplier` 调用，
    // 只能证明"噪声函数有起伏"，证不了"这一支真的执行了"。分支条件是 `heightM >= 0.0`
    // （陆地才做细节）：若某次把陆地判成海、或高度算错成负，地面就是一块**没有细节的平色**，
    // 与"细节做得弱"在画面上长得一模一样。
    float detailBranchFlag = 0.0;
    float detailMulProbe = 1.0;
    // 陆地细节：水下不做（海底不该有陆地纹理），远块按距离淡出（避免满屏摩尔纹）。
    if (detailFade > 0.002 && heightM >= 0.0)
    {
        detailBranchFlag = 1.0;
        uint seed = uint(detailSeed);
        // 岩石化：坡度越大越去饱和、越暗。坡度用**线性坡度**（√(2(1−cosθ))，
        // 与 F4 的 tiltLinear 同一个量纲）；旧用 1−cosθ，在 2–5% 缓坡上只有 0.0014，
        // 永远进不了阈值 0.06（=20°），岩石层从不出现（BUG-0123 §16）。
        float linearSlope =
            sqrt(max(2.0 * (1.0 - clamp(dot(n, anchorDirectionBody), 0.0, 1.0)), 0.0));
        float rockiness = smoothstep(TC_ROCK_SLOPE_START, TC_ROCK_SLOPE_FULL, linearSlope);
        float luminance = dot(biome, vec3(0.299, 0.587, 0.114));
        vec3 rock = mix(biome, vec3(luminance), TC_ROCK_DESATURATE) * TC_ROCK_BRIGHTNESS;
        albedo = mix(biome, rock, rockiness);

        // 山顶：高度到顶段时向色板末段（雪线 / 峰顶色）过渡，岩石区不叠。
        float peak = smoothstep(TC_PEAK_START, TC_PEAK_FULL, heightRatio) * (1.0 - rockiness);
        albedo = mix(albedo, p4, peak * TC_PEAK_MIX);

        // 反照率细节：两个八度的值噪声，按淡出权重而非直接乘（硬切会看到一圈色阶）。
        float detailMul =
            tcDetailMultiplier(detailFineBase, detailFineFraction, detailCoarseBase, detailCoarseFraction, fragPos, seed);
        detailMulProbe = detailMul;
        albedo = mix(albedo, albedo * detailMul, detailFade);

        // 近场颗粒（F3）：0.5 m 格，只在 < 900 m 起作用（更远不到 1 px，留着只会闪）。
        // 为什么单独一档而不是把 2 m 那档调强：2 m 格在 57–500 m 这一段占到 30–90 px，
        // 调强只会变成更大的色块；颗粒必须是"比像素略大"的那一档。
        if (grainFade > 0.002)
        {
            float grain = tcGrainAt(detailFineBase, detailFineFraction, fragPos, seed ^ 0x1B873593u);
            float grainMul = 1.0 + (grain - 0.5) * 2.0 * TC_GRAIN_STRENGTH;
            albedo = mix(albedo, albedo * grainMul, grainFade);
        }

        // 假遮蔽（AO）：真实阴影要阴影贴图，这条通道没有。用 8 m 粗噪声当局部高度，
        // 低处压暗、高处提亮 —— 太阳仰角十几度时 Lambert 只差 4%，没有这一项整片是平色。
        float mound = tcDetailAt(
            detailCoarseBase,
            detailCoarseFraction,
            fragPos / TC_DETAIL_CELL_COARSE_M,
            seed ^ 0xC2B2AE35u);
        // 归一到 [0,1]：mound 的 1σ 只有 0.15，直接用等于把假 AO 的强度削掉三分之二。
        float mound01 =
            clamp(0.5 + (mound - 0.5) / (TC_VALUE_NOISE_SIGMA * TC_FAKE_AO_SPAN_SIGMAS), 0.0, 1.0);
        float fakeAo = mix(TC_FAKE_AO_DARKEN, TC_FAKE_AO_BRIGHTEN, mound01);
        albedo *= mix(1.0, fakeAo, detailFade);

        // 近地色层（F4）：坡度 + 24 m 粗噪声 ⇒ 暖（缓坡 / 土）/ 冷（陡坡 / 岩）。
        // 坡度用**网格法线**（不是扰动的微法线）：这一层要的是真实地形的方向性，
        // 用微法线会变成"跟着噪声走的色斑"，反而看不出坡。坡度就是上面的 linearSlope。
        float tilt01 = smoothstep(TC_TINT_TILT_START, TC_TINT_TILT_FULL, linearSlope);
        float tintNoise = (tcDetailAt(
                               detailCoarseBase,
                               detailCoarseFraction,
                               fragPos / TC_TINT_CELL_M,
                               seed ^ 0x27D4EB2Fu) - 0.5) / TC_VALUE_NOISE_SIGMA;
        // tint > 0 = 暖（平缓 + 噪声高点），tint < 0 = 冷（陡 + 噪声低点）。
        // 坡度项按 (2·tilt01 − 1) 展开到 ±1，所以"平"是 +0.75、"陡"是 −0.75。
        float tint = clamp(
            tintNoise * TC_TINT_NOISE_WEIGHT - (tilt01 * 2.0 - 1.0) * TC_TINT_TILT_WEIGHT,
            -2.0,
            2.0);
        vec3 tintMul = mix(TC_TINT_COOL, TC_TINT_WARM, clamp(tint * 0.5 + 0.5, 0.0, 1.0));
        albedo = mix(albedo, albedo * tintMul, detailFade);

        // 微法线：只改光照用的法线，不改真实几何（碰撞与轮廓仍由网格决定）。
        vec3 shadedNormal = tcPerturbNormal(n, detailFineBase, detailFineFraction, fragPos, seed);
        n = mix(n, shadedNormal, detailFade);
    }

    // 当地太阳仰角（正弦）：环境光（天光）只在太阳照到这片天顶时才存在。
    // 用**锚点方向**（当地天顶）而不是表面法线 n：昼夜是"这块地方转没转到向阳面"，
    // 与脚下这一小片坡朝哪边无关（用 n 的话背阴坡会在大白天被判成夜里）。
    float sunUp = dot(normalize(sunDirBody), normalize(anchorDirectionBody));
    float ambient = tcAmbientAt(sunUp, hasAtmosphere);
    float lambert = max(0.0, dot(n, sunDirBody));

    // 地形自阴影：只乘**直射项**，不乘环境光。山影里还有天光与散射，
    // 乘环境光会变成"夜里更黑"，那是另一回事（设计文档 §4.2）。
    // 贴图绑不上 / 未烘焙时取样为 0 ⇒ 仰角 0° ⇒ term = 1，与没有这个功能时一致。
    float horizonDeg = 0.0;
    float sunAzimuthDeg = 0.0;
    float terrainShadow = tcTerrainShadow(
        sunDirBody,
        anchorDirectionBody,
        horizonEastBody,
        horizonNorthBody,
        horizonMapA,
        horizonMapB,
        horizonMapC,
        horizonDeg,
        sunAzimuthDeg);
    float lightFactor = ambient + TC_DIFFUSE * lambert * terrainShadow;

    // 距离雾：与 CPU `SurfaceColorizer.shadeInto` 同公式（距离 / 0.6×视距，向天空插值）。
    // 天空色随太阳高度（与 `AtmosphereSky.horizonColor` 同常量、同 smoothstep），
    // 白昼色由 `daySky` 端口按气候档给（火星暖、地球蓝）。
    float sunUpSky = dot(normalize(sunDirBody), normalize(anchorDirectionBody));
    float skyFactor = smoothstep(TC_SKY_SUN_LOW, TC_SKY_SUN_FULL, sunUpSky);
    if (hasAtmosphere < 0.5) skyFactor = 0.0;
    // 夜空底色按大气有无分档（与 Kotlin `AtmosphereSky.nightSkyOf` 同值）：
    // 有大气 → 气辉微光；无大气 → 近黑。两条都必须与穹顶基色一致，否则地面边缘出现色阶缝。
    vec3 nightSky = mix(TC_SKY_NIGHT, TC_SKY_NIGHT_AIRGLOW, step(0.5, hasAtmosphere));
    vec3 sky = mix(nightSky, daySky, skyFactor);
    float hazeDistance = max(viewDistanceM, 1.0);
    // 近处完全不吃雾、只在带边缘收边（见 TC_HAZE_START_FRACTION 的注释）。
    // smoothstep 而不是线性 clamp：线性在 0.55V 处有一道斜率折点，扫视时能看出"地面忽然开始发白"。
    float haze = smoothstep(hazeDistance * TC_HAZE_START_FRACTION,
                            hazeDistance * TC_HAZE_FULL_FRACTION,
                            distanceM);
    // 水面专用雾（见 TC_WATER_HAZE_START_FRACTION 的注释）：起点更远、目标色是**暗化的天空**。
    // 两条都在这里一次算完，避免片元里出现"水面 if 里再算一次雾"的分支。
    float hazeWater = smoothstep(hazeDistance * TC_WATER_HAZE_START_FRACTION,
                                 hazeDistance * TC_HAZE_FULL_FRACTION,
                                 distanceM);
    vec3 waterSky = sky * TC_WATER_FAR_SKY_GAIN;
    // ── 水面分支（heightM < 0）：波纹 + 菲涅尔 + 高光 + 深度吸收 + 近岸泡沫 ──
    // 陆地分支仍走 albedo × lightFactor；两条路径最后统一乘 (1-haze) + sky*haze。
    // 水深用米算（BUG-0121：不许按振幅归一化），指数吸收与 T2 同值。
    vec3 lit;
    // 分支探针（`DEBUG_LIGHT_FACTS == 2` 用）。**不加 `#if`**：那个宏定义在本文件更靠后的位置，
    // 在此处还没定义，`#if` 会把它当成 0，于是下面的 `#elif` 引用了没声明的变量 ——
    // 实测后果是**材质编译失败、整个 TerrainChunkMaterial 从 bundle 里消失**
    // （运行期报 `NO_ENTRY: TerrainChunkScene/.../TerrainChunkMaterial`，日志里没有编译错误）。
    // 两个变量在产品构建里只有死写入，编译器直接消掉，不留寄存器。
    float waterBranchFlag = 1.0;
    float waterFracProbe = 0.0;
    if (heightM < 0.0 && hasLiquidWater > 0.5)
    {
        uint waterSeed = uint(detailSeed);
        vec3 viewDir = normalize(eyeOffsetFromAnchorBody - fragPos);
        float depthM = -heightM;
        float waterFrac = 1.0 - exp(-depthM / TC_WATER_ABSORPTION_M);
        waterBranchFlag = 0.0;
        waterFracProbe = waterFrac;
        // 近岸泡沫：TC_FOAM_DEPTH_M 以内，再用 0.5 m 颗粒噪声打碎（不是一圈平滑白边）。
        float shore = 1.0 - smoothstep(0.0, TC_FOAM_DEPTH_M, depthM);
        float foamNoise = tcGrainAt(detailFineBase, detailFineFraction, fragPos, waterSeed ^ 0x5BD1E995u);
        float foam = shore * smoothstep(0.35, 0.75, foamNoise);
        vec3 water = tcShadeWater(
            n, viewDir, sunDirBody, waterFrac, foam, sky,
            detailFineBase, detailFineFraction, fragPos, waterSeed);
        // 浅水保留水底（近岸能看见沙底起伏），深水几乎纯水。
        // 沙底的直射项也吃同一份地形自阴影：湖边落在山影里时，水底不该比水面亮。
        vec3 seabed = TC_WATER_SEABED * (ambient + TC_DIFFUSE * max(dot(n, sunDirBody), 0.0) * terrainShadow);
        lit = mix(seabed, water, mix(0.45, 0.97, waterFrac));
    }
    else
    {
        lit = albedo * lightFactor;
    }

    // ── 层归属探针（`DEBUG_TERRAIN_MARK_COLOR`，验证完必须改回 0）────────────
    // 洋红在自然画面里不存在：置 1 时地形块一律输出纯洋红，窗内只要出现洋红，
    // 就证明"地形网格 ⇒ terrainRoot ⇒ Portal ⇒ 窗内像素"这条链是通的；
    // 不出现则说明窗内那块地面不是地形画的（BUG-0123 §12.3）。
    // **必须开在片元路径上**：顶点色路径已被 2026-11-17 的探针证伪——切路径会同时改掉
    // 两个变量（颜色 + 材质），得到的结论不能用。
#define DEBUG_TERRAIN_MARK 0
// ── 画面事实探针（`DEBUG_SURFACE_FACTS`，验证完必须改回 0）─────────────────
// 一次出三件事，避免为每个问题各打一次包：
//   R = detailFade（1 = 细节满强度，0 = 细节完全没参与）
//   G = clamp(distanceM / 2000)（0 = 脚下，1 = 2 km 外）
//   B = 海陆掩码（1 = height01 ≥ seaLevel01 走陆地分支，0 = 走海洋分支）
#define DEBUG_SURFACE_FACTS 0
// ── 链路判据（`DEBUG_PASS_FACTS`，验证完必须改回 0）───────────────────────
// 与 `DEBUG_SURFACE_FACTS` 的区别：那一条依赖 detailFade > 0 才看得见内容，无法区分
// "着色器没进 bundle" 和 "detailFade 恰好是 0"。这一条**无条件**输出三通道，
// 只要画面出现纯 0/1 的三色就说明新着色器生效；屏幕上仍是地形色 = 改动没进 bundle。
//   R = detailFade（距离淡出）
//   G = grainFade（近场颗粒的淡出）
//   B = haze（距离雾权重）
//
// 2026-11-17 23:0x 第二轮（`DEBUG_PASS_FACTS 2`）：上一轮已经证明「链路通、贴地整段
// detailFade=1 / grainFade=1 / haze=0」。于是问题只剩一个：既然淡出权重是满的，
// 为什么地面局部标准差只有 1.2/255（等于一块平色）。这一档把**噪声的实际取值**打出来：
//   R = 反照率细节倍率（0.60–1.40 线性映射到 0–1，0.5 = 没有扰动）
//   G = 0.5 m 颗粒噪声原值（0–1）
//   B = haze
// 判据：地面若出现斑驳（R、G 都不是常数）⇒ 噪声在跑，扁平来自下游（配色/光照/玻璃）；
// 若 R、G 是常数 ⇒ 噪声函数拿到的坐标是死的（端口 / 坐标系 / 精度），那才是真缺陷。
// **2026-11-17 23:10 已测**：地面 R∈[0.44,0.82]、G 逐像素大幅变化 ⇒ 噪声在跑，
// 但换算回反照率倍率只有 1σ ≈ 4–7%（设计意图 ±35%）。见 BUG-0123 §16。
#define DEBUG_PASS_FACTS 0
// ── 地形自阴影判据（`DEBUG_HORIZON_FACTS`，验证完必须改回 0）─────────────────
// 三通道无条件输出，用来把"阴影算得对不对"拆成三个数，而不是看画面亮暗猜：
//   R = 阴影项（1 = 完全照到，0 = 完全挡住）
//   G = 本次查到的地平线仰角 / 90
//   B = 太阳方位角 / 360（0 = 东、0.25 = 北、0.5 = 西、0.75 = 南）
// 判据：R 全 1 ⇒ 贴图里没有遮挡（贴图没绑上，或太阳确实很高）；R 有明暗分块
// ⇒ 阴影在跑。B 随太阳走向变化 ⇒ 方位约定没写反（反过来会是 0.75 − az）。
//
// **2026-11-19 已测（火星 `land 20 3` / `sun phase 8`，真烘焙图 序号=4）**：
// 探针色要经过舷窗玻璃混合，绝对值不能直接当阴影项读 —— 必须先用
// `horizon off`（仰角 0）与 `horizon 90`（仰角 90）两帧在**同一机位**做仿射标定，
// 再按 sRGB→线性反解（`((v+0.055)/1.055)^2.4`）。标定后地形带内：
// 地平线中位数 **1.5°**、p95 **7.9°**，只有 **4.7%** 的像素仰角 > 8°；
// 阴影项 >0.95 的占 **95.9%**。两者一致 ⇒ 阴影项与地平线是同一套数在跑，
// 「太阳 8° 却几乎不暗」是这个落点周围的地平线本来就低，不是链路断了。
// 详细取证见 `docs/design/terrain-horizon-shadow.md` §7 B4。
#define DEBUG_HORIZON_FACTS 0
// ── 光照通道拆解探针（`DEBUG_LIGHT_FACTS`，验证完必须改回 0）─────────────────
// 阴影项算对了、画面却没变时，问题只可能在这条式子里的另外两项：
//   `lit = albedo × (ambient + TC_DIFFUSE × lambert × shadow)`，再混雾
//   `colorOut = lit × (1 − haze) + sky × haze`
// 三通道：
//   1 档：R = lambert（n·太阳；0 = 这块地面根本没被直射光照到，乘 shadow 当然没差别）
//         G = haze（1 = 该像素几乎全是天空色，前面的 lit 乘什么都不影响画面）
//         B = terrainShadow（1 = 完全照到，0 = 完全挡住）
//   2 档：R = 走的是哪条分支（1 = 陆地 `albedo × lightFactor`，0 = 水面 `mix(seabed, water, …)`）
//         G = waterFrac（1 = 深水，水色完全盖住沙底 ⇒ 阴影只作用于被混掉的那一项）
//         B = terrainShadow
// 判据：B 从 1 变 0 而画面不变时，1 档看 R 与 G 哪个接近 0 / 1 就是"被谁压平"的答案；
// 若 1 档里 R 很高、G 很低（本该看得见）却仍然不变，就切 2 档看是不是走了水面分支。
//
// **2026-11-19 已测（火星 `land 100 3`）**：1 档 R≈0.9、G≈0.11（本该看得见），
// 2 档 R 全 0 ⇒ 视场内 100% 走水面分支，B 从 1 变 0 画面逐像素只差 0.14/255。
// 根因是 `heightM < 0` 被当成"有海"（火星基准面 −1667.9 m），已由端口 27
// `hasLiquidWater` 修正，见 BUG-0142。
//
// **2026-11-21 夜（`2` 档）：地球深洋 5 m 处 R 读水面分支是否进入**（BUG-0153 §11）。
// 判据只看 R：R≈1（红）⇒ 走陆地分支（假设 A，海面块被判成陆地）；
//             R≈0（黑/暗）⇒ 走水面分支（假设 B，水色被雾与菲涅尔压平）。
// **取证结束必须改回 0**：2 档会把整片地面替换成探针色，画面不可用于其它判据。
#define DEBUG_LIGHT_FACTS 0
// ── 水面颜色判据（`DEBUG_LIT_FACTS`，验证完必须改回 0）────────────────────────
// 2026-11-21 夜：`DEBUG_LIGHT_FACTS == 2` 已证明海面块**走的是水面分支**（R≈0），
// 但画面仍是暖灰 ⇒ 问题在 `lit` 本身或它下游的玻璃/雾。这一档无条件输出 `lit`
// （水面分支 = `mix(seabed, water, …)`，陆地分支 = `albedo × lightFactor`），**不含雾**。
// 判据：若这一帧的近场海面仍是暖灰 ⇒ `lit` 就是暖的（水色公式/端口有错）；
//       若这一帧是深蓝而正常帧发白 ⇒ 责任在下游（雾 / 舷窗玻璃）。
#define DEBUG_LIT_FACTS 0
#if DEBUG_TERRAIN_MARK
    colorOut = vec3(1.0, 0.0, 1.0);
#elif DEBUG_HORIZON_FACTS
    // 阴影项 / 地平线仰角 / 太阳方位角：三个数都在 [0,1]，判据见宏定义的注释。
    // **不能**用 `DEBUG_PASS_FACTS` 顶替：那一条要先过 `detailFade`/`haze`，
    // 而阴影最先要排除的恰恰是"这段地面到底有没有进着色器"。
    colorOut = vec3(terrainShadow, clamp(horizonDeg / 90.0, 0.0, 1.0), sunAzimuthDeg / 360.0);
#elif DEBUG_LIGHT_FACTS == 2
    // 1 档查完（lambert 高、haze 低）仍不变时，这里判"是不是走了水面分支"：
    //   R = 陆地分支（1）/ 水面分支（0），G = waterFrac，B = terrainShadow。
    // 水面分支里 `lit = mix(seabed, water, mix(0.45, 0.97, waterFrac))`，`water` **不含**
    // terrainShadow —— 所以干天体上误判成水面时，阴影必然看不见。判据见宏定义。
    colorOut = vec3(waterBranchFlag, waterFracProbe, terrainShadow);
#elif DEBUG_LIGHT_FACTS
    // lambert / haze / terrainShadow：判据见宏定义的注释。
    colorOut = vec3(clamp(lambert, 0.0, 1.0), clamp(haze, 0.0, 1.0), terrainShadow);
#elif DEBUG_PASS_FACTS == 3
    // R = 细节分支是否进入（1 = 进入）  G = 该分支算出的细节倍率（0.6–1.4 → 0–1）
    // B = haze。判据：R 全 0 ⇒ 地面走的是"没有细节"的平色路径（问题在分支条件，不在幅度）；
    // R 全 1 而画面仍平 ⇒ 倍率在跑但幅度不够，或者被下游压平（雾 / 色调映射 / 玻璃）。
    colorOut = vec3(detailBranchFlag, clamp((detailMulProbe - 0.6) / 0.8, 0.0, 1.0), haze);
#elif DEBUG_PASS_FACTS == 4
    // R/G/B = 反照率原值（线性，未乘光照 / 未混雾）。
    // 判据：这一帧的三通道就是 `p0..p4` 端口 + 细节层的真实结果 —— 用来分辨
    // "色板传进来的值不对（端口 / 量纲）"和"色板对、但被光照与雾压平"。
    colorOut = clamp(albedo, vec3(0.0), vec3(1.0));
#elif DEBUG_PASS_FACTS == 2
    uint probeSeed = uint(detailSeed);
    float probeMul = tcDetailMultiplier(
        detailFineBase,
        detailFineFraction,
        detailCoarseBase,
        detailCoarseFraction,
        fragPos,
        probeSeed);
    float probeGrain = tcGrainAt(detailFineBase, detailFineFraction, fragPos, probeSeed ^ 0x1B873593u);
    colorOut = vec3(clamp((probeMul - 0.6) / 0.8, 0.0, 1.0), probeGrain, haze);
#elif DEBUG_PASS_FACTS == 1
    colorOut = vec3(detailFade, grainFade, haze);
#elif DEBUG_SURFACE_FACTS
    float factFade = 1.0 - smoothstep(TC_DETAIL_FADE_START_M, TC_DETAIL_FADE_END_M, distanceM);
    float factDist = clamp(distanceM / 2000.0, 0.0, 1.0);
    float factLand = (clamp(heightRatio, -1.0, 1.0) * 0.5 + 0.5) >= clamp(seaLevel01, 0.0, 1.0) ? 1.0 : 0.0;
    colorOut = vec3(factFade, factDist, factLand);
#elif DEBUG_LIT_FACTS
    // 不含雾的水色/地色（判据见宏定义处）
    colorOut = clamp(lit, vec3(0.0), vec3(1.0));
#else
    // 水面与陆地共用同一句混合，但**雾的权重与目标色各一套**（BUG-0153 修复 2B）：
    // 陆地的雾把带边缘收进大气色；水面不吃同一条曲线，否则 1.83 km 之外整片海等于天空。
    vec3 fogTarget = (waterBranchFlag < 0.5) ? waterSky : sky;
    float fogWeight = (waterBranchFlag < 0.5) ? hazeWater : haze;
    colorOut = clamp(lit * (1.0 - fogWeight) + fogTarget * fogWeight, vec3(0.0), vec3(1.0));
#endif
}


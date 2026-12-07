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
// ─── 辐亮度 → 显示值编码（2026-12-03，对齐星际公民的白天曝光）───────────────
//
// ## 为什么必须有这一步
//
// 本平台把材质基色**直接当显示值**写进 8 位缓冲（`0.52 → 133/255`，见 `TC_SKY_DAY`
// 的注释，2026-11-21 实测反推）。天空的常量就是按这个口径定的（0.60–0.88 ⇒ 153–224），
// 而地面的 `lit = albedo × lightFactor` 是**物理辐亮度**（草地反照率 0.12–0.18）。
//
// 两者直接相加 / 相混的后果是量纲错位：同一帧里天空 154–215、地面 35–55
// （2026-12-03 贴地实测，见 `docs/changes/2026-12-03-surface-display-encode.md`），
// 地面比天空暗 4–5 倍，画面读起来像黄昏而不是白天 —— 这正是"对标星际公民不够"
// 的第一大量化差距（星际公民白天草地 / 天空的显示值比约 0.5，本项目 0.2）。
//
// ## 为什么是 sRGB 传输函数而不是 pow(x, 1/2.2)
//
// 幂律在暗部抬得太多：辐亮度 0.02 会到 0.21（54/255），山影与夜面会被洗白。
// sRGB 的线性段（≤0.0031308 走 12.92x）让夜面仍接近 0，暗部只抬到 0.17。
// 这也是"显示值"这个说法本身的定义，不是经验曲线。
//
// ## 为什么乘一个曝光系数
//
// 反照率是**天体自己的**（灰岩 0.30、草地 0.15、雪 0.75），不同天体的绝对亮度差就该保留。
// 曝光系数只承担"同一个渲染管线怎么落到同一台显示设备"，所以它是全局常量、按档位统一调，
// 不许按天体 / 按生物群系给不同值（那会变成手调画面，第一性原理原则 1 不允许）。
const float TC_DISPLAY_EXPOSURE = 1.0;
const float TC_SRGB_KNEE = 0.0031308;
const float TC_SRGB_SLOPE = 12.92;
const float TC_SRGB_SCALE = 1.055;
const float TC_SRGB_OFFSET = 0.055;
const float TC_SRGB_POWER = 1.0 / 2.4;

// 单通道 sRGB 编码（线性辐亮度 → 显示值，0–1）。
// @param linearRadiance 辐亮度；负值按 0 处理（法线 / 阴影项的小负误差不该出 NaN）
// @return 显示值（0–1），可直接写进 `colorOut`
float tcSrgbEncode(float linearRadiance)
{
    float x = max(linearRadiance, 0.0);
    if (x <= TC_SRGB_KNEE) { return x * TC_SRGB_SLOPE; }
    return TC_SRGB_SCALE * pow(x, TC_SRGB_POWER) - TC_SRGB_OFFSET;
}

// 三通道版本；逐通道编码（色相在编码前后不变，因为三个通道用同一条曲线）。
vec3 tcToDisplay(vec3 linearRadiance)
{
    return vec3(
        tcSrgbEncode(linearRadiance.r),
        tcSrgbEncode(linearRadiance.g),
        tcSrgbEncode(linearRadiance.b));
}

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
const vec3 TC_SKY_DAY = vec3(0.60, 0.71, 0.88);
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
// ─── 材质家族权重（T13，2026-12-03）─────────────────────────────────────────
//
// 三族：沉积（sediment）/ 岩石（rock）/ 冰雪（peak）。三者权重互补、和恒为 1，
// 与省掩码 `mesaMask + flatMask + screeMask = 1` 同一形态 —— 不会"谁都没盖住"或"叠两层变脏"。
//
// 为什么要有这两条：旧的岩石化只在 `biome` 上做**去饱和 + 压暗**，所有坡面都是
// "同一块颜色变灰"，坡度换的是明度不是材质（设计判据「坡度 45° 与 0° 的材质分布必须不同」
// 在画面上读不出来）。改成"低地色 ⇄ 中地色"的替换之后，坡面真的在换材质家族：
//  - 沉积色向 `p2`（低地色）收：坡积物来自上方母岩被冲刷后的细粒，色调偏低地；
//  - 岩石色向 `p3`（中地色）收：陡坡露出的是母岩本身。
// 两者在低地/高地各自收敛到 `biome`（低处 biome≈p2、高处 biome≈p3），所以只在**坡面**上分岔，
// 平地观感基本不变 —— 这也是跨构建 A/B 时"差异集中在坡面"的来源。
//
// 0.55 / 0.70 的取值：`biome` 本身已经是 p2→p3→p4 的插值，混合比例再高就会把
// `p4`（峰顶）也拉回 `p3`，山顶与中坡失去层次；0.70 在陡坡上仍保留 30% 原地高度信息。
const float TC_MATERIAL_SEDIMENT_MIX = 0.55;
const float TC_MATERIAL_ROCK_MIX = 0.70;
const float TC_PEAK_START = 0.62;
const float TC_PEAK_FULL = 0.95;
const float TC_PEAK_MIX = 0.55;

// ─── 纬度气候带（T-C1，2026-12-03）─────────────────────────────────────────
//
// 为什么要有：T13 之前地面材质只有三个轴 —— **高度**（`tcBiome` 三段）、**坡度**（岩石族）、
// **省**（台地 / 平地 / 坡积）。这三根轴在整颗星上是平移对称的：从赤道走到极地，
// 同一高度同一坡度的地面**一模一样**，只有太阳角在变。真实行星的第三个轴是**纬度气候**：
//  - 极地是冰雪盖（雪线压到海平面）；
//  - 副热带是干旱带（撒哈拉 / 阿塔卡马 / 塔尔，全球沙漠基本落在 20–35°）；
//  - 温带低地才长植被。
// 所以缺了这一维时，"从太空降落到极地"与"降落到赤道"看到的地表是同一张脸 —— 这是
// 原则 2（同一片地表在不同尺度下必须读成同一片地表，但**不同纬度必须读成不同地方**）的缺陷。
//
// 判据轴用 **sin(纬度)** 而不是角度：片元手里直接有（`anchorDirectionBody.y + 北向位移/R`），
// 省一次 `asin`，而且 60° 以上自然被压缩（极地雪盖的边界对相机抖动更稳）。
//
// 取值依据（都是产品取舍，不是物理常数；改它们必须同步
// `docs/changes/2026-12-03-terrain-latitude-climate.md` 的对照表）：
//  - 雪盖 0.87 → 0.95 = 60° → 72°：地球的连续雪线在中纬 60° 附近起、极圈内满；
//    取满值 0.82 而不是 1.0 —— 极地平地也要留一点原地色的层次，否则极区是一张白纸。
//  - 干旱带中心 0.42 ≈ 25°、半宽 0.13 ≈ ±8°：全球沙漠带的实测中心约 24–27°；
//    高斯而不是 smoothstep，两侧必须连续回落（硬边读成色块）。
//  - 干旱带只在**有液态水**的天体上开：干旱行星整颗都干，再叠一条带只会让中纬莫名其妙变脏。
//  - 干旱色 = 按原地色亮度换成**沙色**（`TC_ARID_SAND_RATIO`，色相 ≈ 35–50°、偏暖）。
//    **相对原地色**：不引入写死的地球色，也不用色板别的段 —— 早先那版按
//    `mix(p2, p3, 0.72)` 造干旱色，实测在偏亮的岩地上会**整体压暗**
//    （2026-12-03 22° 机位：地面三通道同时 −5%，是纯亮度下降、不是色相变化）。
//    换沙色只改色相与色度、不改明暗结构，所以干旱带上的沙原省与岩壁省仍读得出两种材质。
const float TC_POLAR_SIN_START = 0.87;
const float TC_POLAR_SIN_FULL = 0.95;
const float TC_POLAR_MIX = 0.82;
const float TC_ARID_BELT_CENTER_SIN = 0.42;
const float TC_ARID_BELT_WIDTH_SIN = 0.13;
const float TC_ARID_BELT_MIX = 0.90;
// 沙色替换度：1 = 完全丢掉原地色相换成沙色，0 = 不动。
//
// **为什么从 0.55 提到 0.90**（2026-12-03 实测）：上一版是"去饱和 55% + 提亮 12% +
// 轻微偏暖"，在 22°N 机位做同机位 A/B（`surface climate 0/1`）只读到逐像素平均差
// **0.63 级、最大 16 级**，接近连拍噪声 —— 画面上读不出"这里变成沙漠"。
// 根因是去饱和只是把绿往灰推，色相角只转 4.7°（去饱和到接近亮度时色相角本身不稳定），
// 而"沙漠"这个观感靠的是**色相到黄褐**（撒哈拉 / 塔克拉玛干的 a*/b* 都在暖黄区）。
// 现在改成"按原地色亮度换成沙色"，色相一次转 ~50° 以上，判据可用色相角断言。
const float TC_ARID_SAND_BLEND = 0.90;
// 沙色的乘性比例（相对原地色亮度的**线性光**倍数）：R 抬 38%、B 压 42% ⇒ 色相 ≈ 35–50°、
// 亮度 ×1.066（0.299×1.38 + 0.587×1.00 + 0.114×0.58 = 1.066）。
//
// 三系数都是**相对原地色**的：只换色相与色度，不改这片地的明暗结构（坡向、AO、细节噪声
// 全部保留）—— 所以同一个干旱带盖在沙原省与岩壁省上仍然读得出两种材质，
// 不会变成"整条带一块平色"。绝对亮度仍由天体自己的反照率决定（原则 1：不按天体手调）。
const vec3 TC_ARID_SAND_RATIO = vec3(1.38, 1.00, 0.58);
// 干旱带盖沙的**坡度门**（`linearSlope` = 网格法线的水平分量长度，≈ sin(坡角)）。
// 0.35 ≈ 20°、0.70 ≈ 44°：沙原 / 沙丘 / 缓坡铺满沙，只有近垂直的岩壁露基岩。
//
// 为什么不用材质族那条 `TC_ROCK_SLOPE_*`（0.04 → 0.18，≈2.3° → 10.4°）：
// 那条是"沉积 / 岩石"的**分色**门，阈值本来就低；同一把尺子拿去当"盖不盖沙"的门，
// 17° 的坡就算满岩石权重（2026-12-03 25°N/20°E 机位实测：落点坡度 17° ⇒
// `rockiness=1` ⇒ 干旱带整片被乘成 0，同机位 A/B 只剩 +1R/−1B，等于没做）。
// 沙漠里 20° 以下的坡面本来就被沙覆盖，露岩只在陡崖 —— 物理上也该是两把尺子。
const float TC_ARID_SAND_SLOPE_START = 0.35;
const float TC_ARID_SAND_SLOPE_FULL = 0.70;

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

// ─── 近景材质分层（2026-11-28，用户反馈「地面材质非常粗糙」）─────────────────
//
// 现状的 2 m / 8 m 两档细节都是**同一种材质的明暗起伏**：整片地面只有一个基色，
// 噪声只改亮度 ⇒ 贴地看是"一块被磨花的平色"，读不出"这里有砾石、那里是细沙"。
// tellux 的近景信息量来自逐瓦片影像（真实地表的多材质混合），我们没有采样通道，
// 只能用**程序化的地貌单元**去追它的信息量：多一种颜色、多一点结构，而不是把噪声调强。
//
// 三样东西，都只在近场起作用：
//   1. 6 m 砾石斑块：在基色与去饱和压暗的"砾石色"之间按噪声切换（换材质，不只换亮度）；
//   2. 2 m 脊线：ridged noise 把圆丘状的值噪声变成有方向感的脊 / 沟，贴地看像风蚀纹；
//   3. 0.5 m 微法线：颗粒级法线起伏（原来只有 2 m 一档），低太阳角下才显形。
//
// 为什么 p 值取这些：
// * 斑块 6 m：贴地 1.65 m 眼高时 6 m 在屏上约 2–8°，是"一眼能看出成片"的尺度；
// * 斑块强度 0.18、砾石压暗 0.82：再强会与岩石化（坡度 4% 起）抢同一条视觉通道；
// * 脊线 0.12：只当细节纹理，不能压过地形本身的明暗；
// * 颗粒法线强度 0.45：0.5 m 起伏在 2 m 眼高下是"脚边的沙粒"，大了像碎玻璃。
const float TC_PATCH_CELL_M = 6.0;
// 2026-11-28：原来 0.18。加入 24 m 地貌带（T-A1）之后，6 m 砾石与 24 m 岩屑带是**同色系**，
// 两档都开满会叠成"噪点状的脏斑"；降到 0.12 让 6 m 只做带内的颗粒质感。
const float TC_PATCH_STRENGTH = 0.12;
const float TC_PATCH_DARKEN = 0.82;
const float TC_PATCH_DESATURATE = 0.35;
const float TC_RIDGE_STRENGTH = 0.12;
const float TC_GRAIN_BUMP_STEP_CELLS = 0.6;
const float TC_GRAIN_BUMP_STRENGTH = 0.45;

// ─── 近场对比度（B1 / B2 / B3）──────────────────────────────────────────────
//
// 依据：同机位三支探针（`docs/plans/2026-11-29-terrain-nearfield-contrast.md`）——
// `detailFade = 1`、`grainFade = 1`、`detailMul` 真实起伏，但**原始反照率的逐像素水平
// 梯度只有 0.03–0.69 / 255**。原因是每层振幅摊到像素 ≤1 级，且过渡都是宽 smoothstep：
// "有材质、没边界"。
//
// ## 门禁：2026-11-29 改过一版足迹门，当天已回退
//
// 当天曾把门写成 `1 − smoothstep(0.08, 0.30, footprintM)`，理由是"观感由像素采样密度
// 决定，与距离无关"。A/B 读数**不支持**：近景带横向梯度 0.72 → 0.25（0.35×），均值只动
// 2.7 级，画面从"豹纹"变成"更平"。而同一轮另两支探针互相矛盾（距离读 400–2000 m，
// 足迹按窗面张角反推只对应 85–95 m），说明这些读数本身还不可信，不足以当门的依据。
// 见 `docs/plans/2026-11-29-nearfield-relief-techniques.md` §1 / §8。
//
// 所以回到已标定的距离门；"凹凸"交给下一轮的视差方案（同文档 §5 R1），
// 不再继续调软噪声的强度 —— 那条路已经走到头（8 m 格的梯度在格心恒为 0）。
const float TC_NEAR_CONTRAST_START_M = 30.0;
const float TC_NEAR_CONTRAST_FULL_M = 120.0;
// 近场斑块：边沿与强度。**第一次试做（0.28）实测把近景整体压暗 9 级、梯度只涨 0.13**
// （`docs/plans/2026-11-29-terrain-nearfield-contrast.md` §7），所以斑块这一档不再承担
// 近场对比度：6 m 格的边沿天生宽（10 m 距离上占 30–60 px），提强度只会得到"大片变暗"。
const float TC_PATCH_STRENGTH_NEAR = 0.12;
const float TC_PATCH_EDGE_NEAR_LOW = 0.50;
const float TC_PATCH_EDGE_NEAR_HIGH = 0.62;

// 近场颗粒：0.30 → 0.55。1σ 0.223 ⇒ ±12%（原来 ±6.7%），仍在"干土颗粒"范围，
// 超过 0.7 会读成"雪花噪点"（2026-11-28 的 0.30 就是按这条上限定的）。
const float TC_GRAIN_STRENGTH_NEAR = 0.55;
// 脚边砾石（B2）：与沙色**换色相**的冷灰石。单靠压暗/去饱和会把近景色度拉平
// （2026-11-28 实测 `a*`/`b*` 标准差掉了 14%/19%），所以 R<G<B 的冷灰是必须的。
// 压暗只到 0.90：**第一次试做 0.88 + 覆盖 15% 就把近景带压暗 9 级**，超过了 ≤8 级的验收线，
// 所以明暗交给"石头 / 石缝"两侧的对称调制（见 TC_NEAR_SAND_BRIGHTEN），平均亮度不靠压暗换对比度。
const vec3 TC_STONE_TINT = vec3(0.90, 0.97, 1.08);
const float TC_STONE_DESATURATE = 0.68;
const float TC_STONE_DARKEN = 0.90;
// 石头阈值：噪声标准化后取高段成片（约 30% 面积），边沿窄到读成"一颗颗"。
// 第一次试做是 0.56→0.64（边沿 0.08），实测边沿仍宽到 8 px；收到 0.03 才是逐像素硬边。
const float TC_STONE_THRESHOLD_LOW = 0.545;
const float TC_STONE_THRESHOLD_HIGH = 0.575;
// 石缝提亮：石头压暗多少，石缝就按补集提亮多少，保证近景带**平均亮度不漂**
// （验收判据是 ±8 级；只压不补的话 30% 面积 × 10% 压暗 ≈ 3% ⇒ 5 级，再加颗粒就超）。
const float TC_NEAR_SAND_BRIGHTEN = 1.05;

// ─── 视差遮挡（R1，2026-11-29）────────────────────────────────────────────────
//
// 依据：`docs/plans/2026-11-29-nearfield-relief-techniques.md` §5 R1。值噪声的梯度在
// 格心恒为 0，调幅度只得到更大或更小的软斑（"豹纹"）；有边的起伏要靠**沿视线在高度场里
// 步进**，再在交点处重算材质 —— 这就是业界的视差遮挡映射（POM）。平台片元不能任意采样
// 贴图（KB 06 §4.0.4.1），所以高度场是程序化的，算法结构照 Filament（Apache-2.0）的 POM 实现。
//
// 高度场格宽必须是 2 m 格号（CPU 给的整数）的**整数分频**：走 `tcMacroAt` 的
// "绝对格号 × 系数"在 13 544 km 处格号已到 6.7e6（float32 间距 0.5），乘完会跳格，
// 噪声整片碎掉。1 m = 2/2，与 `tcGrainAt` 的 0.5 m 同一手法。
// A/B 开关：1 = 关掉视差与自阴影（`reliefWeight` 强制 0，代码路径与 R1 之前逐位相同）。
// 为什么还留这个编译期宏：它证明的是"整段代码不存在"时的基准帧；日常 A/B 用运行期的
// `surface relief <倍率>`（形参 30 `reliefDepthScale`），不必重打 bundle。
// **验证完必须改回 0。**
#define DEBUG_RELIEF_OFF 0

const float TC_RELIEF_CELL_M = 1.0;
// 挤出深度（米，倍率 1 时）：碎石 / 沙脊的真实起伏是 3–10 cm，取上限才有可见位移。
// 掠射时的平面位移 ≈ 深度 / 视线仰角余弦（下限 0.15 截断）⇒ 10 cm 给约 0.6 m。
// 为什么是 0.10 而不是更深的 0.20：0.20 那一版跑出过"整幅提亮 + 近景梯度反降"的读数，
// 而当时跨构建的机位不可复现（同一构建连拍两张近景带均值 175.8 / 189.1），不能判定是深度
// 本身的问题；先回到文档写明的 3–15 cm 区间内，用运行期倍率在同一机位上扫。
const float TC_RELIEF_DEPTH_M = 0.10;
// 位移上限（米，倍率 1 时）：按物理上限截断，避免纹理在掠射时"甩出去"。
const float TC_RELIEF_MAX_OFFSET_M = 0.60;
// 视线步数：5 步 + 层间线性插值。4 步开始出现层状条带，6 步以上收益递减。
const int TC_RELIEF_VIEW_STEPS = 5;
// 自阴影步数：从可见点朝太阳走 3 步，每步上升 5 cm（覆盖 15 cm，约两个深度）。
const int TC_RELIEF_SHADOW_STEPS = 3;
const float TC_RELIEF_SHADOW_STEP_M = 0.05;
// 遮蔽上限：只压直射项，最暗到 0.45（全黑会让碎石区读成"洞"，与土质不符）。
const float TC_RELIEF_SHADOW_STRENGTH = 0.55;

// ─── 照片细节贴图（T4，2026-11-29）──────────────────────────────────────────
//
// 为什么加这一层（用户 2026-11-29「地面没有真实的土质或者岩质贴图，而是类似豹纹的纹路」）：
// 值噪声是**标量场**，一阶差分的期望在格心恒为 0 ⇒ 无论叠多少档、怎么调强度，
// 得到的都是"更大或更小的软斑"，也就是豹纹。真实土石的信息量在**逐像素的高频边界**上
// （砾石棱边、砂粒、裂隙），这是噪声给不出来的，只有贴图能给。
//
// 平台通道（KB 06 §4.0.11 / §4.0.14）：`Custom Function` 里没有 `sampler`，贴图只能在
// **节点图**里按 "object 空间位置 × 基向量" 算出的 UV 采样，再把 `color3f` 当端口传进来。
// 所以本函数拿到的是"这个片元处的贴图颜色"，平铺与逐块对齐在节点图 + Kotlin 侧完成
// （做法与地平线图相同，只是地址模式必须是 `periodic` 而不是 `clamp`）。
//
// 用法是**乘性细节**，不替换底色：底色仍由生物群系 / 顶点色 / 地貌省决定，贴图只贡献
// 相对起伏 ⇒ 同一张灰岩图能同时用在暖沙与冷岩上（火星不会变成灰地球）。
const float TC_TEX_FADE_START_M = 10.0;
// 关闭距离按"一个纹素还占不占得到半个像素"定：1.5 m 贴图 512² ⇒ 2.9 mm/纹素，
// 屏幕 1137 px/rad ⇒ 纹素在 d 米处占 3.3/d 像素，d = 160 m 时约 0.02 px。
// 这个范围远小于"纹素/像素 = 1"，所以**必须依赖 mipmap**（`TextureCreateOption.mipmapMode`
// 默认 `GENERATE_ALL`，见 KB 06 §4.0.10 与 `TextureResource` 伴生对象）。
// 若实测发现在 60–160 m 出现摩尔纹，说明 sampler 没走 mip，先把这里收到 60 再谈 LOD 链。
const float TC_TEX_FADE_END_M = 160.0;
// 细节强度：1.0 = 完全按贴图的相对亮度调制。超过 1.3 会在低太阳角下读成"脏"。
const float TC_TEX_ALBEDO_STRENGTH = 1.0;
// 法线强度：贴图法线的 xy 放大倍数。1.0 是贴图原始起伏；碎石图在 2 m 眼高下按 1.0 用。
const float TC_TEX_NORMAL_STRENGTH = 1.0;

// ─── 反重复（T16，2026-12-03）：逐 4 m 格随机权重混合 4 路同图取样 ─────────
//
// ## 为什么不是「逐格随机 uv 偏移」
//
// 目标口径（`docs/design/planet-surface-visual-benchmark.md` §3 第 2 条）是
// 「把地表切成 4×4 m 格，逐格随机 uv 偏移后混合 4 张地表图」。**前半句在本平台做不到**：
// `Custom Function` 拿不到 `sampler`（KB 06 §4.0.3），贴图只能由**节点图**按固定公式给的
// uv 采样，而节点图没有 floor / fract / hash 这类节点（可用节点表见 `TerrainChunkScene.usda`
// 里实际用到的 `ND_*`），所以片元无法在采样点处改 uv。
//
// 于是把随机化从 **uv 域**搬到 **权重域**：4 路取样各自是同一张图的固定尺度
// （3.00 / 3.37 / 2.69 / 4.13 m，互不成整数比 ⇒ 相位互不重合），
// 再由一张 4 m 格的平滑值噪声给出 4 个权重并混合。效果等价于"逐格换一张错开相位的同款地表"：
// 任一路的严格 3 m 周期在混合结果里的占比 ≤ 该路权重，权重按 4 m 格随机化后
// 自相关峰值被打散（判据见 `TerrainAntiTileShaderTest` 的合成信号与截图读数）。
//
// ## 为什么权重是余弦四点组
//
// w_i = 0.25 + a·cos(2πh + i·π/2)，h ∈ [0,1) 是 4 m 格值噪声的插值结果。
// 四个余弦在四等分相位上求和**恒为 0** ⇒ Σw 恒为 1（不必再归一化，省 3 次除法），
// 且 a ≤ 0.25 时每个权重都 ≥ 0（a = 0.25 时某一格可以被单一一路占满，打散最强）。
//
// ## 为什么不给法线层也做
//
// 法线贴图只进光照项，高频且不带色相；重复感在画面上主要来自**反照率**的斑点与颗粒
// （用户 2026-11-29「类似豹纹的纹路」）。再加 3 路法线采样 = 每像素多 3 次纹理取值，
// 收益在画面上读不出来，所以只对反照率做。这条是**有意的取舍**，不是漏做。
const float TC_ANTITILE_CELL_M = 4.0;
const float TC_ANTITILE_WAVE = 0.25;
// 4 路相对亮度（rel = lum/mean）混合后的方差补偿上下限。
// 4 路独立同分布时 Var(Σw·rel) = σ²·Σw²；权重均分时 Σw² = 0.25 ⇒ 标准差减半，
// 不补偿会让贴图层的对比度掉一半（"地面越看越平"）。上限 1.8：权重极不均匀时
// 1/√Σw² 会超过 2，放大过头会把亮像素削顶进 clamp。
const float TC_ANTITILE_GAIN_MIN = 1.0;
const float TC_ANTITILE_GAIN_MAX = 1.8;

// ─── 中尺度地貌带（T-A1，2026-11-28）────────────────────────────────────────
//
// 用户反馈「近景材质非常粗糙」，参考 tellux 的近地效果（图 2）后判定：
// 缺的不是更细的噪声（0.5 / 2 / 6 / 8 / 24 m 五档已做满，见计划 §4 的不做清单），
// 而是**中尺度上"两种材质贴在一起"**。tellux 那里由逐瓦片影像提供，我们没有采样通道，
// 所以复用 24 m 暖冷色层**已经采过的那一个噪声**当"材质族选择器"：
//
// * 高段（> 0.66）→ **砾石族**：去饱和 + 压暗 + 与 6 m 斑块同色系（岩屑 / 碎石地面）；
// * 低段（< 0.34）→ **细沙族**：略亮、偏暖（风吹沉积的细颗粒）；
// * 中间段不动 —— 三种地貌单元交替，才有"信息量"，而不是整片一个色。
//
// **零新增噪声采样**：`tint01` 是 tintNoise 的反归一化（`raw = 0.5 + n·σ`），只用两次乘加。
// 这是本项能"零成本提高近景信息量"的原因，也是它排在 T-A2 之前做的理由。
const float TC_BELT_HIGH_START = 0.66;
const float TC_BELT_HIGH_FULL = 0.80;
const float TC_BELT_LOW_START = 0.34;
const float TC_BELT_LOW_FULL = 0.22;
// 砾石族：去饱和 0.42、压暗 0.78，并把色相拉向**冷灰**（`TC_BELT_RUBBLE_TINT`）。
// 为什么必须换色相而不只是压暗：只压暗/去饱和会把色度**拉平**（实测近景带
// `a*`/`b*` 标准差 5.6/6.5 → 4.2/4.1），画面更"单色"；tellux 图 2 的信息量来自
// "暖白沙 + 冷灰岩"两种**色相**贴在一起。
const vec3 TC_BELT_RUBBLE_TINT = vec3(0.88, 0.95, 1.06);
const float TC_BELT_RUBBLE_DESATURATE = 0.55;
const float TC_BELT_RUBBLE_DARKEN = 0.84;
// 细沙族：只提亮偏暖 4–6%，再大会与色层（F4）的冷暖通道抢同一件事。
const vec3 TC_BELT_SAND_WARM = vec3(1.05, 1.02, 0.96);
// 地貌带总强度：1.0 = 完全换成另一族。0.85 留一点基色，避免两种颜色硬拼成"贴纸"。
const float TC_BELT_STRENGTH = 0.80;
// 24 m 格在 0.03°/px 的窗面上约 1500 m 处降到 6 px、4000 m 处约 2 px；
// 带是成片的色差（对比比噪声大），再远就会闪，所以 1.5 km 起淡、4 km 关闭。
const float TC_BELT_FADE_START_M = 1500.0;
const float TC_BELT_FADE_FULL_M = 4000.0;

// ─── 大尺度地貌省（T-A3，2026-11-28）────────────────────────────────────────
//
// 参考图 2（tellux `ground-clamp`）判读：画面里**不是**一整片随机噪声，而是
// "一大片浅色细沙平原 + 地平线上一道层理分明的白色台地 + 坡脚灰岩屑"三种单元
// 各自成片。本项目 T-A1 的 24 m 地貌带只到"几十米见方"的斑块，再大就没有选择器了
// ⇒ 近景读起来是"到处一样的粗糙"，这正是用户说的"非常粗糙"。
//
// 做法：两个**宏观**格宽的噪声（2.5 km 主 + 0.7 km 打碎边界）合成一个 z 值，
// 按 z 切成三段：高段 = 岩 / 台地省、低段 = 沙原省、中段 = 坡积省（岩屑）。
// 省只换**材质族**（底色 / 饱和度 / 层理 / 细节强度），不改高度场 ——
// 高度参与碰撞与地平线，这里一格都不动（与 `NearSurfaceDetail` 的同一条边界）。
const float TC_PROVINCE_CELL_COARSE_M = 2500.0;
const float TC_PROVINCE_CELL_FINE_M = 700.0;
// 主 / 次权重：主格决定"这一片是什么"，次格只把边界打碎成不规则形状。
// 0.65 / 0.35 的比例让边界的蜿蜒幅度约等于 0.7 km 格的两个格点间距，
// 再大就会把省切得太碎（一屏里出现三种单元，反而回到"斑驳"）。
const float TC_PROVINCE_COARSE_WEIGHT = 0.65;
const float TC_PROVINCE_FINE_WEIGHT = 0.35;
// 合成 z 的标准差：两个独立值噪声各 1σ = `TC_VALUE_NOISE_SIGMA`，
// 加权合成后 1σ = 0.15 × √(0.65² + 0.35²) = 0.1107。阈值全部按 z 写，
// 所以这个数**必须**随权重一起改（权重不独立于它）。
const float TC_PROVINCE_SIGMA = 0.1107;
// 岩 / 台地省：z ∈ [0.50, 1.05] 渐入 ⇒ 面积约 20%（z 近似正态，0.5σ 以上约 31%，
// 渐入取一半约 20%），与参考图里"台地占远景一道"的量级一致。
const float TC_PROVINCE_MESA_START = 0.50;
const float TC_PROVINCE_MESA_FULL = 1.05;
// 沙原省：z < 0.10 全量、−0.45 以上渐出 ⇒ 面积约 40%。
const float TC_PROVINCE_FLAT_START = -0.45;
const float TC_PROVINCE_FLAT_FULL = 0.10;
// 省总强度：0.72 留 28% 基色，避免三个色族硬拼成"贴纸"（与地貌带同一条理由）。
const float TC_PROVINCE_STRENGTH = 0.72;
// 沙原省：提亮 + 去饱和 + 偏暖。参考图 2 的平地是**低对比**的浅色细沙，
// 当前实现平地也吃满 2/8/24 m 三层噪声，所以读起来"脏"。
const vec3 TC_PROVINCE_FLAT_TINT = vec3(1.06, 1.02, 0.95);
const float TC_PROVINCE_FLAT_DESATURATE = 0.12;
const float TC_PROVINCE_FLAT_BRIGHTEN = 1.06;
// 沙原省把反照率细节压到 55%：这是"近景不再粗糙"的主项，不是靠再加一层噪声。
const float TC_PROVINCE_FLAT_DETAIL_SCALE = 0.55;
// 沙原省压低 6 m 砾石斑块：沙原上没有成片碎石（有的话就成"砾石平原"了）。
const float TC_PROVINCE_FLAT_PATCH_SCALE = 0.35;
// ─── 风成沙纹（B3，2026-11-29）──────────────────────────────────────────────
//
// 为什么需要这一层：贴地机位实测（`DEBUG_FOOTPRINT_PROBE`）显示可见地面是**沙平原**，
// 而沙原上原有的三档细节全部读不出来 ——
//   * 0.5 m 颗粒档：掠射视角下横向足迹 ≥ 0.7 m/px，`grainOctaveFade` 实测恒为 0（已过采样）；
//   * 2 m 细格：只剩 2–3 px，读成噪点而不是材质；
//   * 6 m 斑块：被沙原省压到 0.35，且沙原本就不该有成片碎石。
// 结果是整片读成"平涂纸"。沙原上真正该看见的是**风成波纹**：沿风向拉长的脊，
// 这是"沙地"与"平色"的区别，也是参考图 2 里最显眼的近景线索。
//
// 只在近场（`nearContrast`）加，且只乘反照率、不碰法线：掠射下法线扰动会被光照
// 放大成条纹噪声。远带读数因此逐位不变。
const float TC_RIPPLE_CELL_M = 4.0;
// 沿风向的拉伸比：风成波纹长宽比常见 2–4，取 2.4（横向 4 m、顺风 9.6 m）。
const float TC_RIPPLE_STRETCH = 2.4;
// 幅度 0.18 ⇒ 反照率 ±18%（160 级底色上约 ±29 级），能读出脊线又不至于变成搓板。
const float TC_RIPPLE_STRENGTH = 0.18;
// 风向（XZ 平面单位向量，天体本地坐标）。固定值即可：同一片沙原上风向一致才读得出来。
const vec2 TC_RIPPLE_WIND = vec2(0.82, 0.57);
// 岩 / 台地省：去饱和的浅色沉积岩，略压暗，色相偏暖白。
const vec3 TC_PROVINCE_MESA_TINT = vec3(1.02, 0.98, 0.92);
const float TC_PROVINCE_MESA_DESATURATE = 0.30;
const float TC_PROVINCE_MESA_DARKEN = 0.94;
// 坡积省：直接复用 T-A1 的砾石族色相（冷灰），压暗更多 ⇒ 坡脚比岩壁更暗。
const float TC_PROVINCE_SCREE_STRENGTH = 0.60;
const float TC_PROVINCE_SCREE_DARKEN = 0.88;

// ─── 层理条带（T-A3）────────────────────────────────────────────────────────
//
// 参考图 2 的台地立面有一条条**水平**色带（沉积岩层理），这是"岩"与"土"最直观的
// 区别，也是远景里唯一能读出"这是岩石"的线索。程序化地面没有竖向纹理通道，
// 所以用**绝对高度**切带：同一高度在整个天体上是同一条带，跨块无缝（与细节噪声
// 靠绝对格号对齐同一个理由）。
const float TC_STRATA_BAND_M = 9.0;
// 条带明暗幅度：±16%。再大就成了"斑马纹"（参考图 2 的层理对比约 10–20%）。
const float TC_STRATA_CONTRAST = 0.16;
// 层理只在**陡壁**露出来：坡度 < 0.06（≈3.4°）时看不到 —— 岩层顶面被风化成土。
const float TC_STRATA_SLOPE_START = 0.06;
const float TC_STRATA_SLOPE_FULL = 0.22;
// 9 m 带在 0.03°/px 的窗面上 1.2 km 处约 2 px、3.5 km 处不到 1 px；
// 越过 1 px 就会闪，所以 1.2 km 起淡、3.5 km 关闭（比地貌带的 1.5/4 km 更早）。
const float TC_STRATA_FADE_START_M = 1200.0;
const float TC_STRATA_FADE_FULL_M = 3500.0;

// ─── 细节八度的带宽限制（M1，`design/tiled-terrain-path.md` §8.2）─────────────
//
// **为什么需要它**：远处一个像素覆盖的是一大片格子，2 m / 8 m 两个八度在该距离上
// 已经"采样不足"。此时继续把噪声值当反照率倍率用，画面上不会变细腻，而是出现
// **摩尔纹 / 闪烁**（相机一动，成片纹理在跳动）。这是程序化细节相对影像 mip 的
// 天然劣势：影像有 mip 链，噪声没有。
//
// 判据（与设计文档同一条）：一个像素跨过的格数 `footprint = min(|dFdx|, |dFdy|)`
// （各向异性，见 `tcOctaveFade` 的注释），超过 1 格就没有信息了。0.7 起淡出、
// 1.4 完全淡出 —— 两端都留了余量，避免"正好 1 格"那条像素上出现硬边。
//
// 副作用（接受）：中景的局部对比会略降 —— 那正是"不再抖"的代价，与 tellux 的
// mip 在远处变糊是同一件事。
const float TC_OCTAVE_FADE_START = 0.7;
const float TC_OCTAVE_FADE_END = 1.4;

// 某八度的可见权重：1 = 每格还有 ≥ 1.4 px（信息充分），0 = 每像素已经跨 > 1 格。
//
// **必须在一致控制流里调用**（不要放进 `if (detailFade > ...)` 之类的逐像素分支）：
// `fwidth` / `dFdx` 是屏幕导数，GLSL 要求导数在一致控制流中取值，否则同一 quad 里
// 相邻像素可能拿到脏值 —— 表现是细节淡出边界上一条随镜头抖动的细带。
//
// ## 为什么取两个方向的**较小**者，而不是 `fwidth`（= |dFdx| + |dFdy|）
//
// 贴地看地面时，地面在屏幕上沿竖直方向被极度压缩（掠射）：`|dFdy|` 会爆到几十格/像素，
// 而 `|dFdx|` 往往还很小。若按 `fwidth` 判，近处整片地面都会被判成"过采样"⇒
// 微法线、反照率细节、颗粒全部退出，近景从"有颗粒的沙地"退化成"平涂色块"
// （2026-11-28 模拟器实测：近景带均值从 230 掉到 174、标准差从 12 掉到 14→11，
// 属于**画面倒退**，不是去摩尔纹）。
//
// 取较小者 = "只要能沿某一个屏幕方向分辨出这一格，就保留这一格"。代价是细节在被压缩的
// 那一维上被拉长（呈条纹）—— 这比把近景压平要好：远处真正的摩尔纹来自两个方向都过采样，
// 那时较小者同样会变大，淡出照常发生。
//
// @param cellCoord 以该八度格宽为单位的坐标（即 fragPos / 格宽）
// @return 0…1
float tcOctaveFade(vec3 cellCoord)
{
    float footprintX = length(dFdx(cellCoord));
    float footprintY = length(dFdy(cellCoord));
    float footprint = min(footprintX, footprintY);
    return 1.0 - smoothstep(TC_OCTAVE_FADE_START, TC_OCTAVE_FADE_END, footprint);
}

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

// ─── 真实曲率遮蔽（T-A2，2026-11-28）────────────────────────────────────────
//
// 上一条假 AO 吃的是 **8 m 噪声当高度**：它只知道"这一片噪声低"，不知道"这里是个沟"。
// 山体与沟壑的体积感要的是几何关系：凹处向上能看到的天更少 ⇒ 更暗。
//
// 做法：`tcPerturbNormal` 本来就在 2 m 高度场上采了中心 + 两个正向邻点求坡度，
// 补两个反向邻点就能得到有限差分**拉普拉斯**（二阶导的离散版）：
//
//   lap = (h(+T) + h(−T) + h(+B) + h(−B) − 4·h0) / 步长²
//
// lap > 0 ⇒ 局部低点（沟 / 缝）⇒ 压暗；lap < 0 ⇒ 局部高点（脊 / 丘）⇒ 不压。
// 只遮蔽、不增益：真实 AO 不会让凸起比无遮蔽更亮（那是假 AO 的提亮项在干的事）。
//
// 代价：近场 +2 次 2 m 噪声采样（远处的 `slopeFade` 权重为 0 时整段早退，不付这个代价）。
const float TC_CURVATURE_DARKEN = 0.70;
// 拉普拉斯 → [0,1] 的放大倍数：lap 以 1σ（0.15）为单位，×1.5 让 1σ 的凹凸占半档，
// 既不会在平坦沙地上闪出斑点，也能在山脊 / 沟底拉开一档明暗。**这个数未经实测标定**，
// 判据是"同机位曲率 AO 开 / 关的行均值差在 6–20 级之间"（<6 看不出，>20 变成脏斑）。
const float TC_CURVATURE_SCALE = 1.5;
// 近场权重：< 120 m 全额、420 m 之后交给 8 m 假 AO（两者权重互补，不叠乘两次遮蔽）。
const float TC_CURVATURE_FADE_START_M = 120.0;
const float TC_CURVATURE_FADE_FULL_M = 420.0;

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

// ─── 纬度气候带（T-C1）：副热带干旱带 + 极地雪盖 ─────────────────────────────
//
// 干旱带与雪盖都叠在**材质族 / 省块 / 细节之后**（调用点在省块之后），原因同一条：
// 遮在最后的一层"覆盖物"必须先让底下的分色算完，否则会被下游插值冲掉。
//  - 干旱带：早期版本改的是 `biome`（"改母质"），但在真实反照率途径（地球 DEM）下
//    `biome` 被 `vertexAlbedo` 整块替换，再经材料族 55% + 省块 72% 两道去饱和插值，
//    同机位实测色相只转了 4° 量级、画面差 1–3 级（2026-12-03）。改成省块之后按
//    **沙坡坡度门**（`TC_ARID_SAND_SLOPE_*`）盖一层干沙：平缓的沙原读成干沙，陡壁露岩。
//  - 雪盖：乘 `(1 − 岩石权重)`；否则 `sedimentTone = mix(biome, p2, 0.55)` 会把极地
//    平地拉回 55% 的低地色（"极地长草"，比没有雪盖更错）。
//
// @param biome 高度分带得到的原地色（`tcBiome`、真实反照率顶点色，或省块之后的底色）
// @param latitudeSin 片元所在**纬度正弦**（−1…1，北正南负；见主函数 `fragmentLatitudeSin`）
// @param hasLiquidWater 1 = 有液态水海洋（只有这类天体才有"副热带干旱带"这一说）
// @param climateMix 强度倍率（0–1）。0 时混合比例是 0 ⇒ 精确返回 `biome`
vec3 tcAridBeltBiome(vec3 biome, float latitudeSin, float hasLiquidWater, float climateMix)
{
    float weight = clamp(climateMix, 0.0, 1.0) * (hasLiquidWater > 0.5 ? 1.0 : 0.0);
    if (weight <= 1e-5)
    {
        return biome;
    }
    // 副热带干旱带：中心 25°、高斯半宽 8°。用高斯而不是 smoothstep：
    // 两侧都要连续回落到植被，硬边在画面上读成一条色块边界。
    float beltOffset =
        (abs(clamp(latitudeSin, -1.0, 1.0)) - TC_ARID_BELT_CENTER_SIN) / TC_ARID_BELT_WIDTH_SIN;
    float arid = exp(-beltOffset * beltOffset) * weight;

    // 干旱色 = **相对原地色亮度**换成沙色（见常量处的说明：不引用色板别的段，
    // 否则在偏亮的岩地上会整体压暗 —— 2026-12-03 22° 机位实测到过）。
    // `mix(biome, sandTone, TC_ARID_SAND_BLEND)` 保留 10% 原地色相：同一片沙漠里
    // 铁质沙与石英沙仍有差别，不是一块纯色贴纸。
    float biomeLuminance = dot(biome, vec3(0.299, 0.587, 0.114));
    vec3 sandTone = biomeLuminance * TC_ARID_SAND_RATIO;
    vec3 dryTone = mix(biome, sandTone, TC_ARID_SAND_BLEND);
    return mix(biome, dryTone, arid * TC_ARID_BELT_MIX);
}

// 极地雪盖的混合权重（0–1，已含 `TC_POLAR_MIX`；调用方再乘 `(1 − 岩石权重)`）。
//
// @param latitudeSin 纬度正弦（−1…1）
// @param hasAtmosphere 1 = 有大气。无大气天体不加雪盖：月面极地只有永久阴影坑的霜，
//   在贴地视场里读不出来，加了反而把整个极区刷白 —— 那是错的观感
// @param climateMix 强度倍率（0–1）
// @return 向 `p4` 混合的权重。0 时调用点的 `mix(albedo, p4, 0)` 逐位返回原色
float tcPolarSnowWeight(float latitudeSin, float hasAtmosphere, float climateMix)
{
    float weight = clamp(climateMix, 0.0, 1.0) * (hasAtmosphere > 0.5 ? 1.0 : 0.0);
    return smoothstep(TC_POLAR_SIN_START, TC_POLAR_SIN_FULL, abs(clamp(latitudeSin, -1.0, 1.0))) *
        TC_POLAR_MIX * weight;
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

// ─── 宏观采样（T-A3）：任意格宽的噪声 ────────────────────────────────────────
//
// `tcDetailAt` 只能查"2 m 格号 + 块内偏移"，格宽被 `TC_DETAIL_CELL_FINE_M` 写死。
// 省要的是 2.5 km / 0.7 km 两档，所以先把片元换算回**绝对 2 m 格坐标**再乘到目标格宽：
//
//     absCells = fineBase + fineFraction + fragPos / 2          （天体绝对 2 m 格）
//     q        = absCells × (2 / cellM)
//
// ## 精度（必须保住的一条）
//
// `absCells` 在地球赤道可达 6.7e6（13 544 km / 2 m），float32 在该量级的间距是 0.5
// ⇒ 换算成 2.5 km 格后误差 4e-4 格 ≈ **1 m**。省的特征尺度是 700–2500 m，
// 1 m 的采样抖动在画面上不可见（噪声在 1 m 内的变化 < 0.001）。
// 这与 §9「先转整数再乘」那条不冲突：那条防的是**格号本身**相乘溢出尾数导致错格，
// 这里乘完直接取 floor，误差只落在格内小数的末位，不会跳格。
//
// @param fineBase 2 m 格整数格号（CPU 传）
// @param fineFraction 2 m 格格内小数（CPU 传）
// @param fragPos 片元 object 空间位置（米）
// @param cellM 目标格宽（米）
// @return 0–1 的值噪声
float tcMacroAt(vec3 fineBase, vec3 fineFraction, vec3 fragPos, float cellM, uint seed)
{
    vec3 absCells = fineBase + fineFraction + fragPos * (1.0 / TC_DETAIL_CELL_FINE_M);
    vec3 q = absCells * (TC_DETAIL_CELL_FINE_M / cellM);
    ivec3 cell = ivec3(floor(q));
    return tcCellNoise(cell, fract(q), seed);
}

// 地貌省的合成 z 值：两个宏观八度加权后除以合成 1σ。
//
// @return 近似标准正态（负 = 沙原一侧，正 = 岩 / 台地一侧）
float tcProvinceValue(vec3 fineBase, vec3 fineFraction, vec3 fragPos, uint seed)
{
    float coarse =
        tcMacroAt(fineBase, fineFraction, fragPos, TC_PROVINCE_CELL_COARSE_M, seed ^ 0x2545F491u);
    float fine =
        tcMacroAt(fineBase, fineFraction, fragPos, TC_PROVINCE_CELL_FINE_M, seed ^ 0x1B873593u);
    float combined =
        (coarse - 0.5) * TC_PROVINCE_COARSE_WEIGHT + (fine - 0.5) * TC_PROVINCE_FINE_WEIGHT;
    return combined / TC_PROVINCE_SIGMA;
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
    uint seed,
    float fineFade,
    float coarseFade)
{
    float fine = tcDetailAt(fineBase, fineFraction, fragPos / TC_DETAIL_CELL_FINE_M, seed ^ 0x9E3779B1u);
    float coarse = tcDetailAt(coarseBase, coarseFraction, fragPos / TC_DETAIL_CELL_COARSE_M, seed ^ 0xC2B2AE35u);
    // 归一化后 wobble 的 1σ = 1（见 TC_OCTAVE_COMBINED_SIGMA 的注释）
    //
    // M1：每个八度先乘自己的带宽权重再合成。两个权重都到 0 时 wobble = 0 ⇒ 倍率 = 1，
    // 也就是"该距离上不再往反照率里加任何噪声"，而不是"加一个常数偏移"。
    float wobble =
        ((coarse - 0.5) * 0.55 * coarseFade + (fine - 0.5) * 0.45 * fineFade) / TC_OCTAVE_COMBINED_SIGMA;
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
//
// @param slopeFade 该八度的带宽权重（M1）：趋 0 时坡度也归零，否则远处的微法线
//        会在像素内来回跳，表现成"远处地面有沙沙的噪点"。插值顶点法线本身是
//        逐顶点的、天然做过 LOD，不需要这条保护。
// @param curvatureOcclusion 出参：曲率遮蔽倍率（T-A2）。1 = 不遮蔽。**未计算时必须是 1**，
//        不能让早退把"没算"读成"全暗"（那会让远处整片地面无故压暗 38%）。
vec3 tcPerturbNormal(vec3 n, vec3 fineBase, vec3 fineFraction, vec3 fragPos, uint seed,
                     float slopeFade, out float curvatureOcclusion)
{
    curvatureOcclusion = 1.0;
    if (slopeFade <= 0.001)
    {
        return n;
    }
    // 切平面基：辅助轴取与法线最不平行的坐标轴，避免叉积退化。
    vec3 helper = (abs(n.y) < 0.9) ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
    vec3 tangent = normalize(cross(n, helper));
    vec3 bitangent = cross(n, tangent);

    vec3 cellPos = fragPos / TC_DETAIL_CELL_FINE_M;
    float h0 = tcDetailAt(fineBase, fineFraction, cellPos, seed);
    float h1 = tcDetailAt(fineBase, fineFraction, cellPos + tangent * TC_DETAIL_BUMP_STEP_CELLS, seed);
    float h2 = tcDetailAt(fineBase, fineFraction, cellPos + bitangent * TC_DETAIL_BUMP_STEP_CELLS, seed);
    // 反向邻点：坡度只用到正向的两个，这两次采样**只为曲率**（T-A2）。
    float h3 = tcDetailAt(fineBase, fineFraction, cellPos - tangent * TC_DETAIL_BUMP_STEP_CELLS, seed);
    float h4 = tcDetailAt(fineBase, fineFraction, cellPos - bitangent * TC_DETAIL_BUMP_STEP_CELLS, seed);

    vec3 gradient =
        ((h1 - h0) * tangent + (h2 - h0) * bitangent) / TC_DETAIL_BUMP_STEP_CELLS;

    // 曲率：拉普拉斯 / 步长² 再按高度场 1σ 归一（`TC_CURVATURE_SCALE` 是标定倍数）。
    // 用 `convexity` 而不是 `concavity`：凸（lap < 0）→ 1（不遮蔽），凹（lap > 0）→ 0。
    float laplacian =
        (h1 + h3 + h2 + h4 - 4.0 * h0) /
        (TC_DETAIL_BUMP_STEP_CELLS * TC_DETAIL_BUMP_STEP_CELLS);
    float convexity =
        clamp(0.5 - laplacian / TC_VALUE_NOISE_SIGMA * TC_CURVATURE_SCALE, 0.0, 1.0);
    curvatureOcclusion = mix(TC_CURVATURE_DARKEN, 1.0, convexity);

    return normalize(n - gradient * TC_DETAIL_BUMP_STRENGTH * slopeFade);
}

// 脊状噪声：`1 − |2n − 1|` 把值噪声的圆丘变成有方向感的脊 / 沟（公开常用变换）。
//
// 用途：贴地看地面时，值噪声只给出"哪里亮一点"，ridged 给出"哪里是一条脊"，
// 后者才是沙丘 / 风蚀纹的形态。均值仍是 0.5 左右，所以调用侧照常用 `(r − 0.5)`。
float tcRidgedAt(vec3 cellBase, vec3 cellFraction, vec3 localCells, uint seed)
{
    float n = tcDetailAt(cellBase, cellFraction, localCells, seed);
    return 1.0 - abs(2.0 * n - 1.0);
}

// ─── 视差遮挡（R1）：程序化高度场 + 视线步进 + 自阴影 ────────────────────────
//
// 三段分工：
//   * `tcReliefHeightAt` —— 1 m 格的值噪声，当"挤出高度"；
//   * `tcReliefMarch`    —— 沿视线步进，返回切平面内的位移（让细节随视点滑动）；
//   * `tcReliefShadow`   —— 从可见点朝太阳步进，返回直射项的遮挡倍率（让背光面暗下去）。
//
// 三者都只读、无副作用；调用侧负责近场门（`weight`）与把位移应用到采样位置。

// 地形切平面基：与 `tcPerturbNormal` 同一取轴规则（辅助轴取与法线最不平行的坐标轴）。
void tcTerrainTangent(vec3 n, out vec3 tangent, out vec3 bitangent)
{
    vec3 helper = (abs(n.y) < 0.9) ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
    tangent = normalize(cross(n, helper));
    bitangent = cross(n, tangent);
}

// ─── 反重复（T16）：4 m 格的平滑值噪声 + 四点余弦权重 ────────────────────────
//
// 用**切平面**上的 2D 格而不是 body 三轴格：4 m 格必须贴着地表走，否则陡坡上
// 3D 格被压成沿法线方向的细条，权重会随坡度变化（画面表现为"坡上的斑块被拉长"）。
//
// @param pos 片元位置（天体坐标系，米）
// @param tangent/bitangent 切平面两条正交基（`tcTerrainTangent` 给）
// @param seed 噪声种子（用块级 `provinceSeed`，同一块同一种子 ⇒ 跨块也不会整片重掷）
// @return [0,1) 的平滑值噪声（4 个角各一次 hash + smoothstep 双线性）
float tcAntiTileNoise(vec3 pos, vec3 tangent, vec3 bitangent, uint seed)
{
    vec2 cell = vec2(dot(pos, tangent), dot(pos, bitangent)) / TC_ANTITILE_CELL_M;
    vec2 base = floor(cell);
    vec2 f = cell - base;
    vec2 s = vec2(tcSmooth(f.x), tcSmooth(f.y));
    ivec2 i = ivec2(base);
    // z 通道固定 101：与其它层的 hash 域分开，避免两个不同尺度的噪声偶然同相。
    float h00 = tcHash01(ivec3(i.x, i.y, 101), seed);
    float h10 = tcHash01(ivec3(i.x + 1, i.y, 101), seed);
    float h01 = tcHash01(ivec3(i.x, i.y + 1, 101), seed);
    float h11 = tcHash01(ivec3(i.x + 1, i.y + 1, 101), seed);
    return mix(mix(h00, h10, s.x), mix(h01, h11, s.x), s.y);
}

// 4 路权重：和恒为 1、各 ≥ 0（四等分余弦求和为 0，见 `TC_ANTITILE_WAVE` 的推导）。
// @param weights 依次对应取样尺度 3.00 / 3.37 / 2.69 / 4.13 m
void tcAntiTileWeights(vec3 pos, vec3 tangent, vec3 bitangent, uint seed, out vec4 weights)
{
    float h = tcAntiTileNoise(pos, tangent, bitangent, seed);
    float phase = 6.28318530718 * h;
    weights = vec4(
        0.25 + TC_ANTITILE_WAVE * cos(phase),
        0.25 + TC_ANTITILE_WAVE * cos(phase + 1.57079632679),
        0.25 + TC_ANTITILE_WAVE * cos(phase + 3.14159265359),
        0.25 + TC_ANTITILE_WAVE * cos(phase + 4.71238898038));
}

// 4 路相对亮度（以 1.0 为中心的倍率）→ 方差补偿后的合成倍率。
//
// @param rel 4 路的相对亮度（各自已除以贴图均值并夹住）
// @param weights 4 个权重（和 = 1）
// @return 合成倍率，夹在与单路相同的 [0.30, 2.20]：超界会把沙地打成白点 / 黑斑
float tcAntiTileBlend(vec4 rel, vec4 weights)
{
    float blended = dot(rel, weights);
    float energy = sqrt(dot(weights, weights));
    float gain = clamp(1.0 / max(energy, 1e-3), TC_ANTITILE_GAIN_MIN, TC_ANTITILE_GAIN_MAX);
    return clamp(1.0 + (blended - 1.0) * gain, 0.30, 2.20);
}

// 视差高度场：2 m 格号细分 2× 得到 1 m 格的值噪声（整数乘法，见 `TC_RELIEF_CELL_M`）。
//
// @param p 世界（body）空间的采样点，米
// @return 0–1 的高度（1 = 最高），再乘 `TC_RELIEF_DEPTH_M` 换成米
float tcReliefHeightAt(vec3 fineBase, vec3 fineFraction, vec3 p, uint seed)
{
    const float SUBDIVISION = TC_DETAIL_CELL_FINE_M / TC_RELIEF_CELL_M;
    vec3 cellUnits = fineFraction + p / TC_DETAIL_CELL_FINE_M;
    vec3 subUnits = cellUnits * SUBDIVISION;
    ivec3 cell = ivec3(fineBase) * int(SUBDIVISION) + ivec3(floor(subUnits));
    return tcCellNoise(cell, fract(subUnits), seed);
}

// 视差遮挡：沿视线在高度场里步进，返回切平面内的位移（米；x 沿 tangent，y 沿 bitangent）。
//
// 结构照 Filament `samples/sample_full_pbr.cpp` 的 POM（Apache-2.0）：层深线性递进、
// 命中即早退、在"前一层"与"命中层"之间线性插值，避免固定层数的阶梯。差别只有一处 ——
// 高度采样是程序化噪声而不是贴图（平台没有片元贴图采样通道）。
//
// 方向推导：眼睛在 (0, H)，凸起顶端在 (X, d)。视线打到顶端的射线与地面的交点在
// X·H/(H−d) > X，即**比顶端更远**。所以采样点要往"远离眼睛"的方向挪，也就是 −v 的切平面分量。
//
// @param weight 近场 × 带宽权重；≤0.002 直接返回 0，一次也不采样
// @param depthM 挤出深度（米）= `TC_RELIEF_DEPTH_M × 运行期倍率`；≤0 由调用侧置权重 0
// @return 平面位移（米），长度已按 `TC_RELIEF_MAX_OFFSET_M` 截断
vec2 tcReliefMarch(
    vec3 p, vec3 n, vec3 eyePos,
    vec3 tangent, vec3 bitangent,
    vec3 fineBase, vec3 fineFraction, uint seed, float weight, float depthM)
{
    if (weight <= 0.002)
    {
        return vec2(0.0);
    }
    vec3 v = normalize(eyePos - p);
    // 视线仰角余弦：掠射时位移发散，夹到 0.15（≈8.6°）把位移限制在约 6.7×深度以内。
    float vz = max(dot(v, n), 0.15);
    vec2 vTangent = vec2(dot(v, tangent), dot(v, bitangent));
    float stepDepth = 1.0 / float(TC_RELIEF_VIEW_STEPS);
    vec2 stepOffset = -vTangent * (depthM / (vz * float(TC_RELIEF_VIEW_STEPS)));

    float rayDepth = 0.0;
    float surfaceDepth = 1.0 - tcReliefHeightAt(fineBase, fineFraction, p, seed);
    vec2 offset = vec2(0.0);
    float prevRayDepth = 0.0;
    float prevSurfaceDepth = surfaceDepth;
    vec2 prevOffset = vec2(0.0);
    bool hit = false;
    for (int i = 0; i < TC_RELIEF_VIEW_STEPS; ++i)
    {
        prevRayDepth = rayDepth;
        prevSurfaceDepth = surfaceDepth;
        prevOffset = offset;
        rayDepth += stepDepth;
        offset += stepOffset;
        surfaceDepth =
            1.0 -
            tcReliefHeightAt(
                fineBase, fineFraction, p + offset.x * tangent + offset.y * bitangent, seed);
        if (surfaceDepth < rayDepth)
        {
            hit = true;
            break;
        }
    }
    vec2 result = prevOffset;
    if (hit)
    {
        // 层间线性插值：前一层光线还在表面上方，这一层已经在下方，按两段间隙的比例取交点。
        float aboveGap = prevSurfaceDepth - prevRayDepth;
        float belowGap = rayDepth - surfaceDepth;
        float span = aboveGap + belowGap;
        float w = span > 1e-4 ? clamp(aboveGap / span, 0.0, 1.0) : 1.0;
        result = mix(prevOffset, offset, w);
    }
    // 物理上限截断：掠射时 `stepOffset` 会被 vz 拉得很大，不截断会看到纹理整片甩动。
    float len = length(result);
    if (len > TC_RELIEF_MAX_OFFSET_M)
    {
        result *= TC_RELIEF_MAX_OFFSET_M / len;
    }
    return result;
}

// 视差自阴影：从可见点朝太阳步进，返回**直射项**的遮挡倍率（1 = 不遮挡）。
//
// 每一步沿水平方向挪 `(L 的切平面分量 / L·n) × 上升米数`，即"光线在这段水平距离里升多高"；
// 该处高度场比光线高 ⇒ 被邻近凸起挡住。做法同 Tatarchuk, I3D 2006 的 soft shadow 前半段
// （只取硬遮蔽的加权和，不采样可见性滤波 —— 3 步也不够做滤波）。
//
// 只压直射项、不压环境光：山影 / 碎石阴影里仍有天光，乘环境光会变成"夜里更黑"。
//
// @param lightDir 指向太阳的单位向量（body 空间）
// @param weight 近场 × 带宽权重；≤0.002 直接返回 1
// @param depthM 挤出深度（米）：与 `tcReliefMarch` 同一值，两条通道必须看同一个高度场
float tcReliefShadow(
    vec3 p, vec3 n, vec3 lightDir,
    vec3 tangent, vec3 bitangent,
    vec3 fineBase, vec3 fineFraction, uint seed, float weight, float depthM)
{
    if (weight <= 0.002)
    {
        return 1.0;
    }
    float lightUp = dot(lightDir, n);
    // 背光面由 `lambert` 处理；这里只管"迎光面被邻近凸起挡住"。
    if (lightUp <= 0.05)
    {
        return 1.0;
    }
    vec2 lightTangent = vec2(dot(lightDir, tangent), dot(lightDir, bitangent));
    float surfaceHeightM = tcReliefHeightAt(fineBase, fineFraction, p, seed) * depthM;
    float occluded = 0.0;
    for (int i = 1; i <= TC_RELIEF_SHADOW_STEPS; ++i)
    {
        float riseM = float(i) * TC_RELIEF_SHADOW_STEP_M;
        vec2 stepM = lightTangent / lightUp * riseM;
        float heightM =
            tcReliefHeightAt(
                fineBase, fineFraction, p + stepM.x * tangent + stepM.y * bitangent, seed) *
            depthM;
        occluded += clamp((heightM - (surfaceHeightM + riseM)) / max(depthM, 1e-4), 0.0, 1.0);
    }
    occluded /= float(TC_RELIEF_SHADOW_STEPS);
    return 1.0 - TC_RELIEF_SHADOW_STRENGTH * occluded * weight;
}

// 0.5 m 颗粒级微法线：与 `tcPerturbNormal` 同构，只是高度样本换成 0.5 m 格。
//
// 为什么单独一档：2 m 那一档在脚边（1.65 m 眼高、正下方）跨 30–60°，是"色块"而不是
// "颗粒"；真正让近景不"平"的是比像素略大的那一档。只在 `TC_GRAIN_FADE_*` 内使用
// （900 m 外 0.5 m 已在亚像素，继续算就是闪）。
vec3 tcPerturbNormalFine(vec3 n, vec3 fineBase, vec3 fineFraction, vec3 fragPos, uint seed, float slopeFade)
{
    if (slopeFade <= 0.001)
    {
        return n;
    }
    vec3 helper = (abs(n.y) < 0.9) ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
    vec3 tangent = normalize(cross(n, helper));
    vec3 bitangent = cross(n, tangent);
    float stepM = TC_GRAIN_BUMP_STEP_CELLS * TC_GRAIN_CELL_M;
    float h0 = tcGrainAt(fineBase, fineFraction, fragPos, seed);
    float h1 = tcGrainAt(fineBase, fineFraction, fragPos + tangent * stepM, seed);
    float h2 = tcGrainAt(fineBase, fineFraction, fragPos + bitangent * stepM, seed);
    // 导数按"格"归一（与 2 m 那档同量纲），所以强度常数可以直接比大小
    vec3 gradient =
        ((h1 - h0) * tangent + (h2 - h0) * bitangent) / TC_GRAIN_BUMP_STEP_CELLS;
    return normalize(n - gradient * TC_GRAIN_BUMP_STRENGTH * slopeFade);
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
// @param reliefDepthScale 近景视差（R1）的**深度倍率**（0–2，1 = `TC_RELIEF_DEPTH_M`）。
//   0 = 位移与自阴影都关掉，且与 `DEBUG_RELIEF_OFF` 同一条早退路径（逐位相同的基准帧）。
//   产品写 1.0（`TerrainMeshPool.setShaderParams`）；只有调试指令 `surface relief` 改它。
// @param detailTexMix 照片细节贴图的混合权重（0–1）。0 = 这一层完全不存在（逐位等于旧帧），
//   产品写 1.0；调试指令 `surface texture <权重>` 在**同一机位**上扫它（BUG-0220 纪律）。
// @param detailTexAlbedo 节点图按 object 空间 UV 采样出来的**反照率**（线性色），
//   由 2 m 平铺、`periodic` 地址模式的 image 节点提供；未绑定时是中性灰占位图。
// @param detailTexNormal 同一 UV 采样的**切线空间法线**（0–1 编码，OpenGL 约定）。
// @param detailTexMean 反照率贴图的亮度均值（离线量的，运行期可写）：用来把贴图
//   归一化成"以 1.0 为中心的相对起伏"，否则换一张明暗不同的图会整体变亮 / 变暗。
// @param detailMacroAlbedo **宏观层**的反照率取样：同一张图、3.7× 尺度（≈11 m 一格）。
//   与细节层分开只是为了打散重复 —— 两层乘在一起才构成"这张地表"。
// @param detailMacroStrength 宏观层强度（0–1）。0 = 这一层不存在（与只有细节层时逐位相同）；
//   产品写 0.55，调试指令 `surface macro` 扫它（同机位 A/B，BUG-0220 纪律）。
// @param materialFamilyMix 材质家族（T13）的**强度倍率**（0–1）。乘在沉积 / 岩石两条混合比例上，
//   0 时两条家族色精确退回 `biome` ⇒ 与 T13 之前逐位相同；产品写 1.0。
//   只给调试指令 `surface material` 用：同机位 A/B 才能判定差异是否集中在坡面。
// @param detailTexAlbedoB/C/D 反重复（T16）的第 2/3/4 路取样：**同一张**细节反照率图，
//   由节点图按 3.37 / 2.69 / 4.13 m 三种尺度采样（与细节层的 3.00 m 互不成整数比）。
//   连线端口、不进参数表；未绑定时是同一张中性灰占位（4 路全等 ⇒ 混合结果 = 单路）。
// @param detailAntiTileMix 反重复的混合权重（0–1）。0 = 只走单路（与 T16 之前逐位相同，
//   A/B 的基准帧）；产品写 1.0；调试指令 `surface antirepeat <0-1>` 扫它。
// @param climateMix 纬度气候带（T-C1）的**强度倍率**（0–1）。0 = 只输出 `biome` 原色
//   （与 T-C1 之前逐位相同，A/B 的基准帧）；产品写 1.0；调试指令 `surface climate <0-1>` 扫它。
//   为什么也要运行期倍率：极地雪盖 / 副热带干旱带是**大幅改色**，跨构建 A/B 连自转与机位
//   一起换掉（BUG-0220），只有同一构建同机位扫这一个数，才能判定差异是否落在纬度带里。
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
    float reliefDepthScale,
    float detailTexMix,
    vec3 detailTexAlbedo,
    vec3 detailTexNormal,
    float detailTexMean,
    vec3 detailMacroAlbedo,
    float detailMacroStrength,
    float materialFamilyMix,
    vec3 detailTexAlbedoB,
    vec3 detailTexAlbedoC,
    vec3 detailTexAlbedoD,
    float detailAntiTileMix,
    float climateMix,
    // 地貌省（T-A3）的**强度倍率**（0–1，1 = 产品值）。0 时三段色族与"沙原压低细节"
    // 两项都精确退回 1.0 ⇒ 与 T-A3 之前逐位相同。为什么必须是运行期量：
    // 跨构建 A/B 会连机位与天体自转一起换掉（BUG-0220），只有同一构建内改一个 uniform
    // 才能量出"省块到底吃掉了多少底下的真实反照率"。调试指令 `surface province <倍率>`。
    float provinceMix,
    out vec3 colorOut)
{
    // 地貌省（T-A3）的强度倍率，钳到 0–1。放在函数最前面是因为它有三处作用点
    // （沙原压低细节 / 压低砾石斑块 / 三段色族混色），分散 clamp 容易漏一处 ⇒
    // `provinceMix = 0` 就不再是"逐位退回 T-A3 之前"，A/B 基准帧也就不可信。
    float provinceWeight = clamp(provinceMix, 0.0, 1.0);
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

    // ── 纬度气候带（T-C1，2026-12-03）：极地雪盖 + 副热带干旱带 ────────────────
    // 纬度**逐片元**求，不用块中心的标量：块边长 19 m–4.9 km，块中心一个数会在块边界
    // 留下一条直线色阶（相邻两块分属"有雪 / 无雪"），而片元级纬度在相邻块上是同一个函数。
    // 天体固定系的 +Y 是极轴（`SurfaceGeo` 的定义），所以：
    //   纬度正弦 ≈ 块中心纬度正弦 + 片元沿极轴的位移 / 半径
    // 一阶近似足够：块最大 4.9 km，半径 ≥ 100 km 时误差 < 2%（且是连续量，不会跳）。
    // `invTwoRadiusM = 1/(2R)` ⇒ 1/R 写成 `2 * invTwoRadiusM`，不把 6.4e6 带进片元
    // （ADR-0003 §2.2.1：float32 装不下半径，会让相邻块还原出不同的量）。
    float fragmentLatitudeSin =
        clamp(anchorDirectionBody.y + fragPos.y * 2.0 * invTwoRadiusM, -1.0, 1.0);
    // 只在陆地（含海面块以外的全部地表）上做：水下底色是 `tcBiome` 的海洋段，
    // 极地海冰等到水面分支单独处理（现在没有，见修改报告 §5「没覆盖的」）。
    //
    // **2026-12-03 从「改母质」改成「省块之后盖一层干沙」**：真实反照率途径（地球 DEM）
    // 下 `biome` 被 `vertexAlbedo` 整块替换，随后还要过 `材料族 → 省块` 两道
    // 55% / 72% 的去饱和插值，干旱带的色相被冲掉约 2/3（同机位实测：`surface climate 1`
    // 相对 0 只让反照率 R +9.8 / B −4.1，色相角只转 4° 量级）。改到省块之后按
    // `(1 − 岩石权重)` 混合（与雪盖同一条坡度判据），沙原/平地读成干沙、峭壁仍露岩。
    // 函数本身不变（它对任意底色都成立），只是调用点后移 —— 见
    // `docs/changes/2026-12-03-terrain-climate-arid-belt.md`。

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
    // 近场对比度门（B1）：30 m 内全额、120 m 外归零。
    // 用**距离**而不是像素足迹：2026-11-29 试过足迹门，A/B 读数不支持（见常量处的说明）。
    float nearContrast =
        1.0 - smoothstep(TC_NEAR_CONTRAST_START_M, TC_NEAR_CONTRAST_FULL_M, distanceM);

    // M1 八度带宽权重：**必须在这里（无分支路径上）算**，见 `tcOctaveFade` 的注释。
    // 四个八度各一份：0.5 m 颗粒、2 m 细格、6 m 斑块、8 m 粗格。
    float grainOctaveFade = tcOctaveFade(fragPos / TC_GRAIN_CELL_M);
    float fineOctaveFade = tcOctaveFade(fragPos / TC_DETAIL_CELL_FINE_M);
    float patchOctaveFade = tcOctaveFade(fragPos / TC_PATCH_CELL_M);
    // 风成沙纹的带宽权重（B3）：4 m 格在 0.7 m/px 的掠射带仍占 5–6 px，不该淡出；
    // 与其它八度同样必须在本函数无分支路径上算（见 `tcOctaveFade` 的导数约束）。
    float rippleOctaveFade = tcOctaveFade(fragPos / TC_RIPPLE_CELL_M);
    // 1 m 视差高度场的带宽权重（R1）：与其它八度同样必须在本函数无分支路径上算。
    float reliefOctaveFade = tcOctaveFade(fragPos / TC_RELIEF_CELL_M);
    float coarseOctaveFade = tcOctaveFade(fragPos / TC_DETAIL_CELL_COARSE_M);
    // 曲率遮蔽（T-A2）的近场权重：< 120 m 全额、420 m 之后归零。
    // 必须在这里（无分支路径上）算：它与下面的 8 m 假 AO 分同一件事，两者权重互补，
    // 近场只吃真实曲率、远处只吃假 AO，避免同一片地面被遮蔽两次（变成脏斑）。
    float curvatureFade =
        1.0 - smoothstep(TC_CURVATURE_FADE_START_M, TC_CURVATURE_FADE_FULL_M, distanceM);

    // ── 大尺度地貌省（T-A3）：掩码在这里算，反照率混色在细节分支之后 ─────────────
    // 为什么掩码在分支外：①省是**宏观材质分布**，10 km 外那道台地也必须读成"岩"，
    // 不能随细节淡出变回一块平色；②噪声采样必须在统一控制流里（与八度带宽权重同一条）。
    uint provinceSeed = uint(detailSeed);
    float provinceZ = tcProvinceValue(detailFineBase, detailFineFraction, fragPos, provinceSeed);
    float mesaMask = smoothstep(TC_PROVINCE_MESA_START, TC_PROVINCE_MESA_FULL, provinceZ);
    float flatMask = 1.0 - smoothstep(TC_PROVINCE_FLAT_START, TC_PROVINCE_FLAT_FULL, provinceZ);
    // 坡积省 = 中段；用补集算，三段权重加起来恒为 1（不会出现"谁都没盖住"的缝）。
    float screeMask = clamp(1.0 - mesaMask - flatMask, 0.0, 1.0);
    // 坡度（线性坡度 √(2(1−cosθ))）：省、层理、岩石化共用，提到分支外只算一次。
    // 旧用 1−cosθ，在 2–5% 缓坡上只有 0.0014，永远进不了阈值（BUG-0123 §16）。
    float linearSlope =
        sqrt(max(2.0 * (1.0 - clamp(dot(n, anchorDirectionBody), 0.0, 1.0)), 0.0));

    vec3 albedo = biome;
    // 探针用：细节分支是否真的进入、以及它算出来的倍率（`DEBUG_PASS_FACTS == 3` 时输出）。
    // 为什么要单独记这两个：`DEBUG_PASS_FACTS == 2` 走的是**无条件**的 `tcDetailMultiplier` 调用，
    // 只能证明"噪声函数有起伏"，证不了"这一支真的执行了"。分支条件是 `heightM >= 0.0`
    // （陆地才做细节）：若某次把陆地判成海、或高度算错成负，地面就是一块**没有细节的平色**，
    // 与"细节做得弱"在画面上长得一模一样。
    float detailBranchFlag = 0.0;
    float detailMulProbe = 1.0;
    // 坡度掩码探针（`surface material -1` 用）：材质块算出的岩石权重。
    // 放在这里是因为**材质块在这个变量之前**；与 `detailBranchFlag` 同一纪律 ——
    // 产品路径只有死写入，编译器消掉，不留寄存器。白 = 陡坡（岩石族满权重），黑 = 平地。
    float rockinessProbe = 0.0;
    // 视差遮挡（R1）的两个出口：位移后的采样点、自阴影倍率。
    // 分支外先给"不变"值（1 / 原位），这样水面分支、远块、陆地早退都走原路径。
    vec3 detailPos = fragPos;
    float reliefShadow = 1.0;
    // 陆地细节：水下不做（海底不该有陆地纹理），远块按距离淡出（避免满屏摩尔纹）。
    if (detailFade > 0.002 && heightM >= 0.0)
    {
        detailBranchFlag = 1.0;
        uint seed = uint(detailSeed);
        float rockiness = smoothstep(TC_ROCK_SLOPE_START, TC_ROCK_SLOPE_FULL, linearSlope);
        rockinessProbe = rockiness;
        // 材质家族三选一（T13）：沉积 / 岩石 / 冰雪，权重互补（见常量处说明）。
        // 岩石继续沿用旧的"去饱和 + 压暗"：岩石的观感是灰、暗，不是"另一块更鲜的花岗岩"；
        // 换的只是**色相来源**（从原地色 → 中地色），明度处理与改动前一致。
        //
        // 家族强度（形参 37，`surface material <0–1>` 写）：乘在两条混合比例上。
        // 0 时两条家族色都精确退回 `biome`（`mix(b, x, 0) == b`）⇒ 下面整段与 T13 之前
        // 逐位相同。为什么必须是运行期量：跨构建 A/B 会连机位与自转一起换掉（BUG-0220），
        // 只有同一构建内扫这一个数，才能判定"差异是否落在坡面上"。
        float familyMix = clamp(materialFamilyMix, 0.0, 1.0);
        vec3 sedimentTone = mix(biome, p2, TC_MATERIAL_SEDIMENT_MIX * familyMix);
        vec3 rockTone = mix(biome, p3, TC_MATERIAL_ROCK_MIX * familyMix);
        // `luminance`（原基色亮度）后面砾石族（`TC_BELT_RUBBLE_*`）还要用，保持同名同义。
        float luminance = dot(biome, vec3(0.299, 0.587, 0.114));
        float rockLuminance = dot(rockTone, vec3(0.299, 0.587, 0.114));
        vec3 rock = mix(rockTone, vec3(rockLuminance), TC_ROCK_DESATURATE) * TC_ROCK_BRIGHTNESS;
        albedo = mix(sedimentTone, rock, rockiness);

        // ── 视差遮挡（R1）：先求"视线真正看到的高度面"，再在那里采样材质 ──────────
        // 权重 = 近场门 × 1 m 格的带宽权重（后者在分支外算，见 `reliefOctaveFade`）：
        // 远处 1 m 已在亚像素，步进只会变成抖动。
        // `DEBUG_RELIEF_OFF` 为 1 时整块不执行，`detailPos` / `reliefShadow` 保持初值 ⇒
        // 与 R1 之前逐位相同（A/B 判据用）。
#if DEBUG_RELIEF_OFF == 0
        float reliefWeight = nearContrast * reliefOctaveFade;
        // 运行期倍率（形参 30，`surface relief <倍率>` 写）：0 = 与关掉逐位相同，
        // 1 = `TC_RELIEF_DEPTH_M` 原值。为什么必须有这个口子：跨构建 A/B 时摆位重来一次，
        // 机位就会变（同一构建连拍两张近景带均值 175.8 / 189.1），差值里混进了机位差。
        // 倍率在同一机位上一次写完，两张图的唯一差别就是视差深度。
        float reliefDepthM = TC_RELIEF_DEPTH_M * clamp(reliefDepthScale, 0.0, 2.0);
        if (reliefDepthM <= 1e-5)
        {
            reliefWeight = 0.0;
        }
        vec3 reliefTangent;
        vec3 reliefBitangent;
        tcTerrainTangent(n, reliefTangent, reliefBitangent);
        vec2 reliefOffsetM =
            tcReliefMarch(
                fragPos,
                n,
                eyeOffsetFromAnchorBody,
                reliefTangent,
                reliefBitangent,
                detailFineBase,
                detailFineFraction,
                seed,
                reliefWeight,
                reliefDepthM);
        detailPos = fragPos + reliefOffsetM.x * reliefTangent + reliefOffsetM.y * reliefBitangent;
        // 阴影从**可见点**起算（那才是眼睛看到的那一层），再从几何法线 n 判仰角。
        reliefShadow =
            tcReliefShadow(
                detailPos,
                n,
                sunDirBody,
                reliefTangent,
                reliefBitangent,
                detailFineBase,
                detailFineFraction,
                seed,
                reliefWeight,
                reliefDepthM);
#endif

        // 山顶：高度到顶段时向色板末段（雪线 / 峰顶色）过渡，岩石区不叠。
        float peak = smoothstep(TC_PEAK_START, TC_PEAK_FULL, heightRatio) * (1.0 - rockiness);
        albedo = mix(albedo, p4, peak * TC_PEAK_MIX);

        // 反照率细节：两个八度的值噪声，按淡出权重而非直接乘（硬切会看到一圈色阶）。
        // 采样点用 `detailPos`（视差后的位置）而不是 `fragPos`：这就是"纹理随视点滑动"。
        float detailMul =
            tcDetailMultiplier(
                detailFineBase,
                detailFineFraction,
                detailCoarseBase,
                detailCoarseFraction,
                detailPos,
                seed,
                fineOctaveFade,
                coarseOctaveFade);
        detailMulProbe = detailMul;
        // 沙原省把反照率细节往 1.0 收（缩到 55%）：参考图 2 的平地是**低对比**细沙，
        // 当前实现平地也吃满 2/8/24 m 三层噪声，所以读起来"脏 / 粗糙"。
        // 乘 `provinceWeight`：`surface province 0` 时这一项必须**也**退回 1.0，
        // 否则基准帧里仍留着省块压细节的效果，A/B 差值就不是省块的账。
        detailMul =
            mix(detailMul, 1.0, flatMask * provinceWeight * (1.0 - TC_PROVINCE_FLAT_DETAIL_SCALE));
        albedo = mix(albedo, albedo * detailMul, detailFade);

        // 砾石斑块：6 m 格，在基色与"砾石色"（去饱和 + 压暗）之间切换。
        // 与上面那两档的区别是**换材质**而不是换亮度 —— 单色地面加噪声永远只是
        // "一块被磨花的平色"，加一层第二种材质才有"地表"的信息量。
        // 归一化口径与 TC_DETAIL_STRENGTH 相同：先除 1σ，再按 smoothstep 取成片。
        float patchNoise = tcDetailAt(
            detailCoarseBase,
            detailCoarseFraction,
            detailPos / TC_PATCH_CELL_M,
            seed ^ 0x68E31DA4u);
        float patch01 =
            clamp(0.5 + (patchNoise - 0.5) / (TC_VALUE_NOISE_SIGMA * 2.0), 0.0, 1.0);
        // 近场把边沿收窄、强度抬高（B1）；120 m 外 `patchContrast = 0`，读数与改动前逐位相同。
        float patchContrast = nearContrast;
        float patchLow = mix(0.45, TC_PATCH_EDGE_NEAR_LOW, patchContrast);
        float patchHigh = mix(0.85, TC_PATCH_EDGE_NEAR_HIGH, patchContrast);
        float patchStrength = mix(TC_PATCH_STRENGTH, TC_PATCH_STRENGTH_NEAR, patchContrast);
        float patchMask =
            smoothstep(patchLow, patchHigh, patch01) * detailFade * patchOctaveFade * patchStrength *
            mix(1.0, TC_PROVINCE_FLAT_PATCH_SCALE, flatMask * provinceWeight);
        vec3 gravel =
            mix(albedo, vec3(dot(albedo, vec3(0.299, 0.587, 0.114))), TC_PATCH_DESATURATE) *
            TC_PATCH_DARKEN;
        albedo = mix(albedo, gravel, patchMask);

        // 2 m 脊线（沙丘 / 风蚀纹的方向感）：ridged noise 只在细节可见时叠，
        // 幅度小到不改变地形的明暗关系（±0.12 的亮度起伏）。
        float ridge = tcRidgedAt(
            detailFineBase,
            detailFineFraction,
            detailPos / TC_DETAIL_CELL_FINE_M,
            seed ^ 0x7FEB352Du);
        float ridgeMul = 1.0 + (ridge - 0.5) * 2.0 * TC_RIDGE_STRENGTH;
        albedo *= mix(1.0, ridgeMul, detailFade * fineOctaveFade);

        // 风成沙纹（B3，2026-11-29）：沙平原上唯一能在掠射带读出"材质"的一层。
        // 坐标系沿风向压 1/STRETCH ⇒ 同一条脊沿风向被拉长（风成波纹的真实形态）；
        // 高度分量只留一点相干，避免同一平面高度的脊线完全对齐成横条。
        // 幅度门 = 近场门 × 带宽权重 × 沙原加权：岩壁 / 坡积仍以省色为主。
        if (nearContrast > 0.002 && rippleOctaveFade > 0.002)
        {
            vec2 windDir = normalize(TC_RIPPLE_WIND);
            vec2 crossDir = vec2(-windDir.y, windDir.x);
            vec3 rippleCells =
                vec3(dot(detailPos.xz, windDir) / TC_RIPPLE_STRETCH,
                     detailPos.y * 0.25,
                     dot(detailPos.xz, crossDir)) /
                TC_RIPPLE_CELL_M;
            float ripple =
                tcRidgedAt(detailFineBase, detailFineFraction, rippleCells, seed ^ 0x7FEB352Du);
            float rippleWeight =
                nearContrast * rippleOctaveFade * mix(0.45, 1.0, flatMask);
            float rippleMul = 1.0 + (ripple - 0.5) * 2.0 * TC_RIPPLE_STRENGTH * rippleWeight;
            albedo *= rippleMul;
        }

        // 近场颗粒（F3）：0.5 m 格，只在 < 900 m 起作用（更远不到 1 px，留着只会闪）。
        // 为什么单独一档而不是把 2 m 那档调强：2 m 格在 57–500 m 这一段占到 30–90 px，
        // 调强只会变成更大的色块；颗粒必须是"比像素略大"的那一档。
        if (grainFade > 0.002 && grainOctaveFade > 0.002)
        {
            float grain = tcGrainAt(detailFineBase, detailFineFraction, detailPos, seed ^ 0x1B873593u);
            // 近场 0.55、远处 0.30（B1）：`nearContrast` 120 m 外恒 0，远段读数不变。
            float grainStrength = mix(TC_GRAIN_STRENGTH, TC_GRAIN_STRENGTH_NEAR, nearContrast);
            float grainMul = 1.0 + (grain - 0.5) * 2.0 * grainStrength;
            albedo = mix(albedo, albedo * grainMul, grainFade * grainOctaveFade);
        }

        // 脚边砾石（B2）：同一 0.5 m 格换一个 seed，取高段阈值成"一颗颗"，
        // 用**冷灰色相**与暖沙区分（只压暗会把近景色度拉平，见常量处的说明）。
        // 只在 `nearContrast > 0` 的近场生效；0.5 m 格在 120 m 外本来就不到 2 px，叠加没有意义。
        if (nearContrast > 0.002 && grainOctaveFade > 0.002)
        {
            float stone = tcGrainAt(detailFineBase, detailFineFraction, detailPos, seed ^ 0x2545F491u);
            float stone01 = clamp(0.5 + (stone - 0.5) / (TC_VALUE_NOISE_SIGMA * 2.0), 0.0, 1.0);
            float stoneWeight = nearContrast * grainOctaveFade * grainFade;
            float stoneMask =
                smoothstep(TC_STONE_THRESHOLD_LOW, TC_STONE_THRESHOLD_HIGH, stone01) * stoneWeight;
            vec3 stoneColor =
                mix(albedo, vec3(dot(albedo, vec3(0.299, 0.587, 0.114))), TC_STONE_DESATURATE) *
                TC_STONE_TINT * TC_STONE_DARKEN;
            albedo = mix(albedo, stoneColor, stoneMask);
            // 石缝提亮（补集）：与石头的压暗对称，保证近景带平均亮度不漂（验收线 ±8 级）。
            float gapMask =
                smoothstep(TC_STONE_THRESHOLD_HIGH, TC_STONE_THRESHOLD_LOW, stone01) * stoneWeight;
            albedo *= mix(1.0, TC_NEAR_SAND_BRIGHTEN, gapMask);
        }

        // 假遮蔽（AO）：真实阴影要阴影贴图，这条通道没有。用 8 m 粗噪声当局部高度，
        // 低处压暗、高处提亮 —— 太阳仰角十几度时 Lambert 只差 4%，没有这一项整片是平色。
        float mound = tcDetailAt(
            detailCoarseBase,
            detailCoarseFraction,
            detailPos / TC_DETAIL_CELL_COARSE_M,
            seed ^ 0xC2B2AE35u);
        // 归一到 [0,1]：mound 的 1σ 只有 0.15，直接用等于把假 AO 的强度削掉三分之二。
        float mound01 =
            clamp(0.5 + (mound - 0.5) / (TC_VALUE_NOISE_SIGMA * TC_FAKE_AO_SPAN_SIGMAS), 0.0, 1.0);
        float fakeAo = mix(TC_FAKE_AO_DARKEN, TC_FAKE_AO_BRIGHTEN, mound01);
        // 与曲率遮蔽（T-A2）**互补**：近场交给真实曲率，远处才用这条 8 m 假 AO。
        // 直接相乘会让近场同时吃两层遮蔽（最暗 0.80 × 0.62 ≈ 0.50），看起来是脏斑。
        albedo *= mix(1.0, fakeAo, detailFade * (1.0 - curvatureFade));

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

        // 中尺度地貌带（T-A1）：把上面那个 24 m 噪声当**材质族选择器**（零新增采样）。
        // `tintNoise` 是归一化值（(raw − 0.5)/σ），反归一化回 0..1 才与阈值可比。
        float tint01 = clamp(0.5 + tintNoise * TC_VALUE_NOISE_SIGMA, 0.0, 1.0);
        float beltFade =
            (1.0 - smoothstep(TC_BELT_FADE_START_M, TC_BELT_FADE_FULL_M, distanceM)) *
            detailFade * TC_BELT_STRENGTH;
        float beltHigh = smoothstep(TC_BELT_HIGH_START, TC_BELT_HIGH_FULL, tint01);
        float beltLow = 1.0 - smoothstep(TC_BELT_LOW_FULL, TC_BELT_LOW_START, tint01);
        // 砾石族：复用上面的 `luminance`（同一片基色的亮度）换成冷灰的灰度基底，再压暗。
        vec3 rubbleFamily =
            mix(albedo, vec3(luminance) * TC_BELT_RUBBLE_TINT, TC_BELT_RUBBLE_DESATURATE) *
            TC_BELT_RUBBLE_DARKEN;
        albedo = mix(albedo, rubbleFamily, beltHigh * beltFade);
        // 细沙族：只提亮偏暖一档（乘性），保持地形的明暗关系不被改写。
        albedo *= mix(vec3(1.0), TC_BELT_SAND_WARM, beltLow * beltFade);

        // 微法线：只改光照用的法线，不改真实几何（碰撞与轮廓仍由网格决定）。
        // 同一次调用顺带给出曲率遮蔽（T-A2）的倍率 —— 复用中心与四个邻点，不另起采样。
        float curvatureOcclusion = 1.0;
        vec3 shadedNormal = tcPerturbNormal(
            n, detailFineBase, detailFineFraction, detailPos, seed, fineOctaveFade, curvatureOcclusion);
        n = mix(n, shadedNormal, detailFade);
        // 曲率遮蔽只乘反照率（不改法线与光照）：沟底 / 石缝里天空可见度低 ⇒ 更暗。
        albedo *= mix(1.0, curvatureOcclusion, curvatureFade * detailFade);

        // 0.5 m 颗粒级微法线：只在近场（< 900 m，见 TC_GRAIN_FADE_*）叠一层，
        // 让脚边的地面在低太阳角下也有法线起伏，而不是只靠颜色噪声。
        if (grainFade > 0.002 && grainOctaveFade > 0.002)
        {
            vec3 grainNormal =
                tcPerturbNormalFine(n, detailFineBase, detailFineFraction, detailPos, seed ^ 0x1B873593u, grainOctaveFade);
            n = mix(n, grainNormal, grainFade);
        }
    }

    // ── 地貌省换材质（T-A3）：三段色族按掩码混入，**在细节之后** ────────────────
    // 放在分支外的原因：省是宏观分布，10 km 外也要读得出来；放在细节之后的
    // 原因：岩石化 / 峰顶 / 细节都是"这一片的材质表现"，省是"这一片是哪一种材质"，
    // 后者是底，但它要覆盖前者在平地与陡壁上留下的统一噪声感，所以在最后压一次。
    // 混色用线性插值而不是相乘：三个族各有自己的亮度基准（沙原亮、坡积暗），
    // 相乘会变成"同一块地越叠越暗"，看得出叠了三层。
    //
    // **三处混色都乘 `provinceWeight`**（形参 43，`surface province <0–1>` 写）：
    // 0 时三个 `mix(..., 0)` 都精确返回 `albedo`，连同上面的"压细节 / 压斑块"一起退回
    // T-A3 之前 ⇒ 同机位 A/B 的基准帧可信。为什么必须量：真实反照率途径（地球 DEM）下
    // 省块吃掉的正是 `vertexAlbedo` 的色相，前面两轮给省块前后都试过，读数差 1–3 级时
    // 分不清"省块太强"与"底色本来就淡"。
    float provinceLuminance = dot(albedo, vec3(0.299, 0.587, 0.114));

    // 沙原省：去饱和 → 提亮 → 偏暖。平地不换色相（否则整片变黄）。
    vec3 flatFamily =
        mix(albedo, vec3(provinceLuminance), TC_PROVINCE_FLAT_DESATURATE) *
        TC_PROVINCE_FLAT_BRIGHTEN * TC_PROVINCE_FLAT_TINT;
    albedo = mix(albedo, flatFamily, flatMask * TC_PROVINCE_STRENGTH * provinceWeight);

    // 岩 / 台地省：去饱和的浅色沉积岩 + **层理条带**。
    // 条带按绝对高度切：同一天体同一高度是同一条带 ⇒ 跨块无缝。
    float strataCoord = heightM / TC_STRATA_BAND_M;
    float strataBand = tcHash01(ivec3(int(floor(strataCoord)), 11, 23), provinceSeed ^ 0x68E31DA4u);
    float strataTone = 1.0 + (strataBand - 0.5) * 2.0 * TC_STRATA_CONTRAST;
    // 层理只在陡壁露出（缓坡上岩层顶面已被风化成土），并按距离淡出（9 m 带会闪）。
    float strataWeight =
        smoothstep(TC_STRATA_SLOPE_START, TC_STRATA_SLOPE_FULL, linearSlope) *
        (1.0 - smoothstep(TC_STRATA_FADE_START_M, TC_STRATA_FADE_FULL_M, distanceM));
    vec3 mesaFamily =
        mix(albedo, vec3(provinceLuminance), TC_PROVINCE_MESA_DESATURATE) *
        TC_PROVINCE_MESA_DARKEN * TC_PROVINCE_MESA_TINT;
    mesaFamily *= mix(1.0, strataTone, strataWeight);
    albedo = mix(albedo, mesaFamily, mesaMask * TC_PROVINCE_STRENGTH * provinceWeight);

    // 坡积省：坡脚的灰岩屑（复用 T-A1 砾石族色相），比岩壁更暗。
    vec3 screeFamily =
        mix(albedo, vec3(provinceLuminance) * TC_BELT_RUBBLE_TINT, TC_BELT_RUBBLE_DESATURATE) *
        TC_PROVINCE_SCREE_DARKEN;
    albedo =
        mix(
            albedo,
            screeFamily,
            screeMask * TC_PROVINCE_STRENGTH * TC_PROVINCE_SCREE_STRENGTH * provinceWeight);

    // ── 副热带干旱带（T-C1）：盖在材质族 / 省 / 细节**之后** ──────────────────────
    // 见主函数上半段（`fragmentLatitudeSin` 之后）那段注释：调用点从 `biome` 后移到
    // 这里，是因为真实反照率途径（地球 DEM）会把 `biome` 整块换掉，再经材料族 55% 与
    // 省块 72% 两道去饱和插值，干旱色相在最终反照率里只剩 1/3 量级。
    // 陡坡不盖沙：用**沙坡门**（`TC_ARID_SAND_SLOPE_*`，≈20°→44°），不是材质族那条
    // 2.3°→10.4° 的岩石门 —— 后者会把 17° 的缓坡判成满岩石，干旱带整片失效。
    if (heightM >= 0.0)
    {
        float aridRockFade =
            1.0 - smoothstep(TC_ARID_SAND_SLOPE_START, TC_ARID_SAND_SLOPE_FULL, linearSlope);
        vec3 aridAlbedo = tcAridBeltBiome(albedo, fragmentLatitudeSin, hasLiquidWater, climateMix);
        albedo = mix(albedo, aridAlbedo, aridRockFade);
    }

    // ── 极地雪盖（T-C1）：盖在材质 / 省 / 细节**之后** ─────────────────────────
    // 顺序是这条判据的全部：雪是最后覆盖上去的一层，不参与"沉积 / 岩石"的分色
    // （先叠雪就会被 `mix(biome, p2, 0.55)` 拉回 55% 的低地绿 ⇒ 极地长草）。
    // 陡坡不积雪：乘 `(1 − 岩石权重)`，岩石权重与材质块同一个 `linearSlope` 判据
    // （雪挂在缓坡与平地上、峭壁露岩 —— 这是极地山地的实际形态）。
    // 放在省块之后、光照之前：与照片细节 / 省块同一条纪律（是反照率的一部分，
    // 要一起吃阳光、雾与地形自阴影）。
    if (heightM >= 0.0)
    {
        float snowRockFade =
            1.0 - smoothstep(TC_ROCK_SLOPE_START, TC_ROCK_SLOPE_FULL, linearSlope);
        albedo =
            mix(
                albedo,
                p4,
                tcPolarSnowWeight(fragmentLatitudeSin, hasAtmosphere, climateMix) * snowRockFade);
    }

    // ── 照片细节贴图（T4）：乘在底色上，**在省之后、光照之前** ──────────────────
    // 放在省之后的原因：省是"这一片是沙原 / 台地 / 坡积"，它会用插值把底下所有细节
    // 冲淡 70%（`TC_PROVINCE_STRENGTH`）—— 照片细节必须活过这一层才看得见。
    // 放在光照之前的原因：它是**反照率**的一部分，要一起吃阳光、雾、地形自阴影。
    float texFade = 1.0 - smoothstep(TC_TEX_FADE_START_M, TC_TEX_FADE_END_M, distanceM);
    float texWeight = clamp(detailTexMix, 0.0, 1.0) * texFade * detailFade;
    if (texWeight > 0.002)
    {
        // 只调亮度、不改色相：`detailTexMean` 是贴图亮度的均值（离线量，运行期可写），
        // 除它之后相对起伏以 1.0 为中心 ⇒ 平均亮度不随贴图明暗漂移（验收线 ±8 级）。
        float texLum = dot(detailTexAlbedo, vec3(0.299, 0.587, 0.114));
        float texRel = clamp(texLum / max(detailTexMean, 0.02), 0.30, 2.20);

        // 反重复（T16，`surface antirepeat <0–1>`）：4 路同图取样按 4 m 格随机权重混合。
        // 权重 0 时**整段不执行** ⇒ 与 T16 之前逐位相同（同机位 A/B 的基准帧）。
        // 为什么要夹 0–1 而不是允许负数当调试掩码：这一层的输出已经被 clamp 到
        // [0.30, 2.20]，负数没有可用的探针语义（材质族那条负值是输出独立掩码，这条不是）。
        float antiTileMix = clamp(detailAntiTileMix, 0.0, 1.0);
        if (antiTileMix > 0.002)
        {
            vec3 antiTangent;
            vec3 antiBitangent;
            tcTerrainTangent(n, antiTangent, antiBitangent);
            vec4 antiWeights;
            tcAntiTileWeights(fragPos, antiTangent, antiBitangent, provinceSeed, antiWeights);
            // 4 路的均值相同（同一个文件、同一个 `detailTexMean`），所以相对亮度可以直接比。
            vec4 antiRel = vec4(
                texRel,
                clamp(dot(detailTexAlbedoB, vec3(0.299, 0.587, 0.114)) / max(detailTexMean, 0.02), 0.30, 2.20),
                clamp(dot(detailTexAlbedoC, vec3(0.299, 0.587, 0.114)) / max(detailTexMean, 0.02), 0.30, 2.20),
                clamp(dot(detailTexAlbedoD, vec3(0.299, 0.587, 0.114)) / max(detailTexMean, 0.02), 0.30, 2.20));
            // 用 mix 而不是直接替换：中间值是合法的（0.5 = 一半单路、一半四路混合），
            // 调试时能把"重复感"当连续量扫，不用在 0/1 之间跳。
            texRel = mix(texRel, tcAntiTileBlend(antiRel, antiWeights), antiTileMix);
        }
        albedo *= mix(1.0, texRel, texWeight * TC_TEX_ALBEDO_STRENGTH);

        // 宏观层（2026-11-29）：同一张图放大到 3.7 倍再乘一层，专治 3 m 网格在 30 m 外的
        // 重复感。夹得比细节层紧（0.60–1.70）：它的职责是"这片土深浅略不同"，
        // 放开会变成大块斑驳 —— 比规则网格更假。
        float macroWeight = texWeight * clamp(detailMacroStrength, 0.0, 1.0);
        if (macroWeight > 0.002)
        {
            float macroLum = dot(detailMacroAlbedo, vec3(0.299, 0.587, 0.114));
            float macroRel = clamp(macroLum / max(detailTexMean, 0.02), 0.60, 1.70);
            albedo *= mix(1.0, macroRel, macroWeight);
        }

        // 切线空间法线（OpenGL 约定：+Y 指向 V 增大方向）。切线与副切线复用 POM 那一套，
        // 保证位移与法线不打架。`max(nTex.z, 0.15)` 防止纯朝侧面的法线把面翻黑。
        vec3 nTex = detailTexNormal * 2.0 - 1.0;
        nTex.xy *= TC_TEX_NORMAL_STRENGTH;
        vec3 texTangent;
        vec3 texBitangent;
        tcTerrainTangent(n, texTangent, texBitangent);
        vec3 texNormal =
            normalize(texTangent * nTex.x + texBitangent * nTex.y + n * max(nTex.z, 0.15));
        n = normalize(mix(n, texNormal, texWeight));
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
    float lightFactor = ambient + TC_DIFFUSE * lambert * terrainShadow * reliefShadow;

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
//
// **2026-12-03（4 档，T-C1 干旱带取证）**：地面反照率接近中性（`sub-on` 与 `sub-off`
// 只差 1–3 级），需要判定"是干旱带没跑，还是跑了但被下游压平"。4 档直接出 albedo。
// **已测**：25°N/20°E（地球，DEM 反照率途径）albedo 中段 (189.4,183.2,176.0) →
// (199.2,185.9,171.9)，即干旱带**确实在跑**（R +9.8、B −4.1），但底色本身是"撒哈拉
// 沙原的真实反照率"(≈0.74,0.72,0.69)，色相变化只能落在 ±10 级量级。结论：真实反照率
// 途径上，程序化母质改动天然被 DEM 压住，判据应改用"色相角/色度差"而不是绝对通道差。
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
// ── 近景材质定位探针（`DEBUG_NEAR_PROBE`，验证完必须改回 0）──────────────────
// 2026-11-29：改善贴地近景材质时，前两轮改动（B1 距离门 / B2 砾石层）在取证帧里
// 只把横向梯度抬了 1.05 倍，等于白做。要判「是不是改错了地方」，必须先知道
// **画面里哪几行真的是近场、近场被雾吃掉多少、0.5 m 颗粒档还剩多少**，
// 而不是再猜一次相机与坡度。
//
// 一轮同时给三个量（都是线性色，`screencap` 的 sRGB 编码会让读数略偏，
// 判距离只看量级，不要读到 0.1 m）：
//   R = distanceM / 1000   （0 = 脚下，1 = 1 km；每级 ≈ 3.9 m）
//   G = haze               （距离雾权重，1 = 该像素几乎全是天空色）
//   B = grainFade          （`TC_GRAIN_FADE_*` 150–900 m 的淡出权重，0.5 m 档还剩多少）
// 读法：取某行 R 的中位数 → 该行的真实距离；G 高而 B 低 ⇒ 那一带本来就没有 0.5 m 档，
// 加颗粒/砾石不可能出细节，问题在"近景根本不在画面上"或"被雾压平"。
#define DEBUG_NEAR_PROBE 0
// ── 可见带材质定位探针（`DEBUG_BAND_PROBE`，验证完必须改回 0）──────────────
// 2026-11-29 第二轮：贴地机位的可见地面其实在 200–500 m（`DEBUG_NEAR_PROBE` 量到的），
// 而那一带**几乎看不出任何材质起伏**（1:1 看是纯平色，|dx| 0.04–0.10 级/px）。
// 名义幅度（细节 0.22 / 斑块 0.12 / 脊线 0.12 乘到 160 级底色）本该有几十级起伏，
// 实测差了 30–50 倍 —— 必须在「细节倍率真的算出来了」与「这一段走的是水面分支 /
// 八度被带宽淡出」之间二选一，不能继续猜。
//
//   R = waterBranchFlag   （1 = 陆地分支，0 = 水面分支：水面分支里没有陆地细节层）
//   G = (detailMul − 0.6) / 0.8   （细节倍率 → 0…1，0.5 = 倍率 1.0 = 没有起伏）
//   B = haze
// 判据：G 在底部行带的**分布宽度**就是真实幅度；G 恒为 128（0.5）⇒ 倍率恒 1，
//       细节没进画面；R 恒为 0 ⇒ 那一片是水面，陆地细节本来就不该有。
#define DEBUG_BAND_PROBE 0
// ── 可见带像素足迹探针（`DEBUG_FOOTPRINT_PROBE`，验证完必须改回 0）──────────
// 2026-11-29 第三轮：前两轮探针给出了互相矛盾的读数 —— 机位据称在眼高（`avatar status`
// 脚下地面 0.00 m），但画面底部行带的 `distanceM` 读出 400–500 m、`haze` 0.37。
// 二者不可能同时成立，除非底部那一带其实是**远处地面**。要靠一个量分清：
// 每像素在地面上跨多少米（footprint）。它会同时决定两件事：
//   * 地面到底在多远（footprint ≈ distanceM × 每像素张角）；
//   * 0.5 m / 2 m / 6 m 三个八度在屏幕上各占几像素 —— 也就决定了**能不能**有细节。
//
//   R = min(footprintM × 10, 1)   （0.1 m/px 到顶；0.03 = 3 cm/px）
//   G = min(distanceM / 200, 1)   （0–200 m 内分辨率 0.8 m/级，比 /1000 那版细 5 倍）
//   B = grainOctaveFade           （0.5 m 八度还剩多少权重，0 = 已过采样被淡出）
// 判据：底部行带 R 若 ≈ 0.3（0.03 m/px 量级）⇒ 地面在十几米内，`distanceM` 的读数是错的；
//       若 R ≈ 1（≥0.1 m/px）⇒ 地面确实在几十米外，`distanceM` 可信。
#define DEBUG_FOOTPRINT_PROBE 0
// ── 水面颜色判据（`DEBUG_LIT_FACTS`，验证完必须改回 0）────────────────────────
// 2026-11-21 夜：`DEBUG_LIGHT_FACTS == 2` 已证明海面块**走的是水面分支**（R≈0），
// 但画面仍是暖灰 ⇒ 问题在 `lit` 本身或它下游的玻璃/雾。这一档无条件输出 `lit`
// （水面分支 = `mix(seabed, water, …)`，陆地分支 = `albedo × lightFactor`），**不含雾**。
// 判据：若这一帧的近场海面仍是暖灰 ⇒ `lit` 就是暖的（水色公式/端口有错）；
//       若这一帧是深蓝而正常帧发白 ⇒ 责任在下游（雾 / 舷窗玻璃）。
#define DEBUG_LIT_FACTS 0
#if DEBUG_FOOTPRINT_PROBE
    // 像素足迹 / 距离 / 0.5 m 八度权重：判据见宏定义处。
    // 编码（2026-11-29 第三版，前两版被 clamp 与 8 位量化毁掉）：
    //   R = log2(足迹 / 1 mm) / 8   ⇒ 0.001…0.256 m/px，每级 2.2%
    //   G = 距离 / 4000 m           ⇒ 每级 15.7 m，0…4 km
    //   B = grainOctaveFade
    // 读法：R 每级乘 1.0157；G 乘 15.7。**不要**再 clamp 到 0.1 m/px（上一版就是这么
    // 把「≥0.1」读成「正好 0.1」的）。
    float footprintProbeM = max(length(dFdx(fragPos)), 1e-5);
    colorOut = vec3(clamp(log2(footprintProbeM / 0.001) / 8.0, 0.0, 1.0),
                    clamp(distanceM / 4000.0, 0.0, 1.0),
                    grainOctaveFade);
#elif DEBUG_BAND_PROBE
    // 可见带材质定位：判据见宏定义处。
    colorOut = vec3(waterBranchFlag, clamp((detailMulProbe - 0.6) / 0.8, 0.0, 1.0), clamp(haze, 0.0, 1.0));
#elif DEBUG_NEAR_PROBE
    // 距离 / 雾权重 / 0.5 m 档剩余权重：判据见宏定义处。
    colorOut = vec3(clamp(distanceM / 1000.0, 0.0, 1.0), clamp(haze, 0.0, 1.0), grainFade);
#elif DEBUG_TERRAIN_MARK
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
        probeSeed,
        fineOctaveFade,
        coarseOctaveFade);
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
    // ── 坡度掩码（运行期，`surface material -1`）─────────────────────────────
    // 负倍率不是"更弱的材质族"，而是调试专用的**掩码输出**：R = G = B = 岩石权重。
    // 为什么必须有它：T13 的画面判据是"两次截图的差异集中在坡面"。没有独立掩码时，
    // 只能拿 A/B 差异自己当掩码，判据退化成同义反复。掩码在**同一机位、同一指数字**
    // 下拍第三张，才构成独立证据（白 = 陡坡满岩石权重，黑 = 平地）。
    if (materialFamilyMix < -0.5)
    {
        colorOut = vec3(rockinessProbe);
        return;
    }
    // ── 辐亮度 → 显示值（sRGB 传输函数）──────────────────────────────────────
    // 必须先编码再混雾：`sky` 两条分支给的都是**显示值**（见 TC_SKY_DAY 的注释：
    // 平台把基色直接写进 8 位缓冲，0.52 → 133/255），而 `lit` 是物理辐亮度
    // （albedo × lightFactor）。直接相加等于把两个不同量纲的数混在一起。
    vec3 displayLit = tcToDisplay(lit * TC_DISPLAY_EXPOSURE);
    colorOut = clamp(displayLit * (1.0 - fogWeight) + fogTarget * fogWeight, vec3(0.0), vec3(1.0));
#endif
}


// ─── 行星表面着色器 · **模拟器可编译版**（Custom Function 源文件）─────────────
//
// ## 这个文件和 `planetSurface.glsl` 是什么关系
//
// 两版**端口完全相同**（顺序与类型一致，同一份 `PlanetSurfaceShaderSurface` 能喂），
// 区别只有算术：
//
// | | `planetSurface.glsl`（真机版） | 本文件（模拟器版） |
// | --- | --- | --- |
// | 哈希 | `uvec2` 手工模拟 64 位，**逐位等于** CPU 的 `ValueNoise3.hash` | 32 位混洗，**不等于** CPU |
// | 频带 | 9 段（波长 ≥ 85 m） | 3 段（波长 ≥ 26 km） |
// | fBm 层数 | 3–6 | 2 |
// | 用途 | 真机、与碰撞高度场同源 | 模拟器上判**布局 / 配色 / 光照 / 水平线** |
//
// ## 为什么必须有这一版（2026-11-16 实测）
//
// 真机版一挂上就**冻住模拟器的渲染线程**：`RenderWatchdog` 的
// `lastRenderTime` 停在探针挂上的那一帧不再前进，30 s 后平台连同 systemui 一起重启
// （日志判据见 KB `05-observed-limits.md` C73）。同一进程里 `terrainProbe.glsl`
// （含 256 次循环的步进）能正常出图，所以不是"模拟器跑不了自定义函数"，
// 而是这份**把 64 位模拟内联进多层循环**的代码让 ANGLE/D3D 的着色器编译爆掉。
//
// ## 硬约束：产品路径**不许**用这一版
//
// 它的高度场与 `TerrainHeightField` 不同源 —— "看得见的山"和"撞得到的山"会分家
// （`landing-and-terrain.md` §5.5）。它只服务于调试探针与视觉回归。
//
// 其余约定（坐标系 / 端口语义 / 平台限制）与 `planetSurface.glsl` 完全一致，
// 改端口时**两个文件必须一起改**。

const float PS_TAU = 6.283185307179586;
const float PS_PI = 3.141592653589793;
const float PS_EARTH_RADIUS_M = 6371000.0;
const float PS_AMBIENT_WITH_ATMOSPHERE = 0.30;
const float PS_AMBIENT_AIRLESS = 0.22;
const float PS_DIFFUSE = 0.70;
const float PS_HAZE_DISTANCE_FRACTION = 0.6;

// ─── 陆地表面 v2 的观感常量（与真机版 `planetSurface.glsl` 同名同值）────────
const float PS_DETAIL_STRENGTH = 0.28;
const float PS_DETAIL_CELLS_COARSE = 16.0;
const float PS_DETAIL_CELLS_MEDIUM = 7.0;
const float PS_DETAIL_CELLS_FINE = 3.0;

// ─── 世界尺度固定倍频梯（2026-12-05，T7）─────────────────────────────────
//
// 为什么要有这一组：原来的 `psLandDetail` 三档波长都是 `footprint × 16/7/3`，
// 即"永远落在 16/7/3 个像素上"。后果有两条，用户报的「天体表面贴图模糊」正是第一条：
//   ① 花纹锚在**相机**上而不是天体上 —— 视距一变，整片地貌就换一次相位（画面在"呼吸"）；
//   ② 任何视距看到的细节密度都一样 ⇒ 靠近时不会长出新细节，远看只有一团软斑。
//
// 现在的做法（参考 `ZyFou/ProceduralPlanets` 的分层做法）：波长写死成**米**，
// 相位用 `direction × (R / λ)` 锚在天体上；每层按足迹单独淡出（`psLfBandWeight`），
// 于是同一片地形在任何视距都长在同一条经纬上，只是"看不看得见"在变。
//
// 相邻层 4 倍：5 层覆盖 400 km → 1.56 km，正好接上贴地那三档（足迹 ×16/7/3）。
// 增益 0.72（不是 0.5）：0.5 时第 3 层只剩 0.25，盘面尺度上就看不出中频起伏。
const float PS_DETAIL_BAND_1_M = 400000.0;
const float PS_DETAIL_BAND_2_M = 100000.0;
const float PS_DETAIL_BAND_3_M = 25000.0;
const float PS_DETAIL_BAND_4_M = 6250.0;
const float PS_DETAIL_BAND_5_M = 1562.5;
const float PS_DETAIL_BAND_GAIN = 0.72;
// 贴地三档（足迹相对）：波长 = 足迹 × 16/7/3，**永远参与**。
// 它们是"像素尺度的颗粒"，尺度随足迹走是刻意的 —— 3 像素的颗粒在任何视距都不会闪，
// 而换成固定米数就必然在某段视距上掉到亚像素（那才是摩尔纹的来源）。
// 代价是相位锚在相机上（走动时颗粒会跟着滑），所以大结构的稳定感由上面那条
// 世界尺度梯子负责：梯子不动、颗粒滑动，眼睛看到的是"地貌稳定 + 表面有质感"。

// ─── 轨道盘面的地形起伏光照（2026-12-05，T8）──────────────────────────────
//
// 为什么要有这一组：T7 把细节做进了**反照率**（±2%），但在日面上几乎看不见。原因是
// 光照项 `smoothstep(-0.06, 0.22, N·L)` 在 N·L ≥ 0.22 之后恒等于 1 —— 整个日面没有
// 明暗响应，地形起伏再多也被压成一片平色（2026-12-05 实测：`debug 9` 细节场 3 px 高频
// std 只有 0.69/255，而同一帧的盘面 mean|dx| 已经在 1.36）。
//
// 参考 `ZyFou/ProceduralPlanets` 的做法，把起伏做成**三个世界波长的法线扰动**：
//   ① 光照改回 `max(N·L, 0)`（只在终线附近用 smoothstep 收口，日面保留完整斜率）；
//   ② 法线叠一层高度层的梯度（下面 `psReliefHeightM`），让盘面出现亮面 / 暗面。
//
// 振幅取「波长 × 0.12」：真实山地坡度约 7–12°，这一档给出的坡度 ≈ 0.12/层，
// 三层叠加后约 0.15–0.20（≈ 9–11°），在 3–20 px 尺度上正好能看出明暗而不变成噪点。
// 只影响**着色法线**，不进 `height` —— 否则 1 km 的起伏会改写海拔比、挪动海岸线。
const float PS_RELIEF_BAND_1_M = 6250.0;
const float PS_RELIEF_BAND_1_AMP_M = 1100.0;
const float PS_RELIEF_BAND_2_M = 2500.0;
const float PS_RELIEF_BAND_2_AMP_M = 430.0;
const float PS_RELIEF_BAND_3_M = 1000.0;
const float PS_RELIEF_BAND_3_AMP_M = 175.0;
// 0.62：三层坡度合成后约 0.12 + 0.075 + 0.046，正落在"看得见但不噪"的区间。
const float PS_RELIEF_BAND_GAIN = 0.62;
// 终线收口的上端：N·L 超过它就完全是 Lambert（0.06 ≈ 3.4°）。
const float PS_TERMINATOR_KNEE = 0.06;

const float PS_ROCK_SLOPE_START = 0.06;
const float PS_ROCK_SLOPE_FULL = 0.35;
const float PS_ROCK_BRIGHTNESS = 0.82;
const float PS_ROCK_DESATURATE = 0.45;
const float PS_PEAK_START = 0.62;
const float PS_PEAK_FULL = 0.95;
const float PS_PEAK_MIX = 0.55;
const float PS_TERMINATOR_START = -0.06;
const float PS_TERMINATOR_FULL = 0.22;
const float PS_LIMB_HAZE_START = 0.45;
const float PS_LIMB_HAZE_FULL = 0.02;
const float PS_LIMB_HAZE_MAX = 0.80;
// 临边散射色不是常量：由端口 `hazeColor` 按气候档传入（与真机版同名端口同序）。

// ─── 晨昏暖色（终结线散射，2026-12-05）────────────────────────────────────
// 太阳高度低时，光线穿过的大气路径长，蓝光先被散射掉，剩下橙红 —— 这就是
// 地球从轨道上看到的那圈"日落色"边缘。参考实现同构：Bruneton 单次散射里
// 透射率 T = exp(−τ·(1/μs + 1/μv))，两个余弦都小时红光占优。
// 判据只看太阳高度（`dot(方向, 太阳)`），不需要完整散射积分：
//   `PS_LIMB_SUNSET_START` 以下（夜面 / 刚过终结线）不暖 —— 那里没有散射光；
//   `PS_LIMB_SUNSET_FULL` 以上是正午，也不暖。
// 3 个通道的比值就是"红光留得多、蓝光被吃掉"：R 略涨（前向散射增强）、G 压到 0.78、B 压到 0.48。
const float PS_LIMB_SUNSET_START = 0.02;
const float PS_LIMB_SUNSET_FULL = 0.42;
const vec3 PS_LIMB_SUNSET_TINT = vec3(1.30, 0.78, 0.48);

// 水面：吸收特征长度（米）。取值理由与 `planetSurface.glsl` 同一段注释，两侧必须同值。
const float PS_WATER_ABSORPTION_M = 220.0;
const float PS_FOAM_DEPTH_M = 12.0;
const vec3 PS_SEABED_ALBEDO = vec3(0.34, 0.33, 0.26);

// ─── 32 位哈希 + 值噪声（便宜版；与 CPU 不同源）────────────────────────────
//
// 只保留"看起来像地形"需要的性质：同输入同输出、逐格连续、0–1 均匀。
// 不做 64 位模拟，也就不需要 16 位分块乘法 —— 这是本文件能编译的主要原因。

uint psHashU32(ivec3 cell, uint seed)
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

float psHash01(ivec3 cell, uint seed)
{
    // 取低 24 位：float32 的尾数正好 24 位，除法不引入额外量化。
    return float(psHashU32(cell, seed) & 0xFFFFFFu) / 16777216.0;
}

float psSmooth(float t) { return t * t * t * (t * (t * 6.0 - 15.0) + 10.0); }

float psValueNoise(vec3 p, uint seed)
{
    vec3 f = floor(p);
    ivec3 c = ivec3(f);
    vec3 s = vec3(psSmooth(p.x - f.x), psSmooth(p.y - f.y), psSmooth(p.z - f.z));

    float c000 = psHash01(c + ivec3(0, 0, 0), seed);
    float c100 = psHash01(c + ivec3(1, 0, 0), seed);
    float c010 = psHash01(c + ivec3(0, 1, 0), seed);
    float c110 = psHash01(c + ivec3(1, 1, 0), seed);
    float c001 = psHash01(c + ivec3(0, 0, 1), seed);
    float c101 = psHash01(c + ivec3(1, 0, 1), seed);
    float c011 = psHash01(c + ivec3(0, 1, 1), seed);
    float c111 = psHash01(c + ivec3(1, 1, 1), seed);

    float x00 = mix(c000, c100, s.x);
    float x10 = mix(c010, c110, s.x);
    float x01 = mix(c001, c101, s.x);
    float x11 = mix(c011, c111, s.x);
    return mix(mix(x00, x10, s.y), mix(x01, x11, s.y), s.z);
}

// 两层 fBm（gain 0.5 / lacunarity 2，与 CPU 同构，只是层数少）。
float psFbm2(vec3 p, uint seed)
{
    return (psValueNoise(p, seed) + 0.5 * psValueNoise(p * 2.0 + vec3(17.13), seed)) / 1.5;
}

// 两层脊状。
float psRidged2(vec3 p, uint seed)
{
    float a = 1.0 - abs(2.0 * psValueNoise(p, seed) - 1.0);
    float b = 1.0 - abs(2.0 * psValueNoise(p * 2.0 + vec3(31.7), seed) - 1.0);
    return (a * a + 0.5 * b * b) / 1.5;
}

// ─── 高度场：3 段频带（大陆 / 山脉 / 丘陵）──────────────────────────────────
//
// 波长与振幅取自 `SurfaceTerrain.BANDS` 的前三段与第 5 段，量级一致，
// 具体数不是同源值（这一版只求观感）。

float psHeightM(
    vec3 direction,
    float footprintM,
    float metersPerUnit,
    float seaLevelM,
    float amplitudeM,
    uint shapeSeed,
    uint ridgeSeed)
{
    float height = 0.0;

    float w1 = smoothstep(0.6, 2.4, 2800000.0 / max(footprintM, 1.0));
    if (w1 > 0.0)
    {
        height += 3000.0 * w1 * (psFbm2(direction * (PS_EARTH_RADIUS_M / 2800000.0), shapeSeed) - 0.5) / 0.125;
    }
    float w2 = smoothstep(0.6, 2.4, 360000.0 / max(footprintM, 1.0));
    if (w2 > 0.0)
    {
        height += 1600.0 * w2 * (psRidged2(direction * (PS_EARTH_RADIUS_M / 360000.0), ridgeSeed) - 0.5) / 0.175;
    }
    float w3 = smoothstep(0.6, 2.4, 26000.0 / max(footprintM, 1.0));
    if (w3 > 0.0)
    {
        height += 550.0 * w3 * (psFbm2(direction * (PS_EARTH_RADIUS_M / 26000.0), shapeSeed) - 0.5) / 0.125;
    }

    return (height - seaLevelM) * metersPerUnit;
}

float psClampHeight(float meters, float amplitudeM)
{
    return clamp(meters, -amplitudeM, amplitudeM);
}

// ─── 真实高程（DEM）通道（P3）─────────────────────────────────────────────
//
// 采样值已经是**线性色**（`ND_image_color3` 采出后做了 sRGB→线性解码，KB 06 §4.0.16），
// 所以要还原成贴图里的原始字节必须再编码回 sRGB；直接把 0.5 当 0.5 用会得到 0.214。
const float PS_DEM_MIN_M = -11500.0;   // 与 `EarthSkin.ELEVATION_MIN_M` 同值（马里亚纳 −10.9 km 留余量）
const float PS_DEM_MAX_M = 9500.0;     // 与 `EarthSkin.ELEVATION_MAX_M` 同值（珠峰 8.85 km 留余量）

// 一个 DEM 纹素对应的**经度**角步长：等距柱状图宽 2048 ⇒ 2π / 2048。
const float PS_DEM_TEXEL_LON_RAD = 0.0030680;

// 一个 DEM 纹素对应的**纬度**角步长：高 1024 ⇒ π / 1024（数值上同上，分开写便于改分辨率）。
const float PS_DEM_TEXEL_LAT_RAD = 0.0030680;

float psSrgbEncode(float linearValue)
{
    float clamped = clamp(linearValue, 0.0, 1.0);
    return (clamped <= 0.0031308)
        ? (clamped * 12.92)
        : (1.055 * pow(clamped, 1.0 / 2.4) - 0.055);
}

// DEM 采样色 → 高程（米，相对真实海平面）。
float psDemMeters(vec3 demColor)
{
    return mix(PS_DEM_MIN_M, PS_DEM_MAX_M, clamp(psSrgbEncode(demColor.r), 0.0, 1.0));
}

// DEM 通道的**细节项**：只留最短的一段（波长 26 km，与 19.5 km 纹素同量级）。
// 大陆（2.8 Mm）与山脉（360 km）两段由 DEM 提供，再叠一次就是双计。
float psDemDetailM(vec3 direction, float footprintM, float metersPerUnit, uint noiseSeed)
{
    float weight = smoothstep(0.6, 2.4, 26000.0 / max(footprintM, 1.0));
    if (weight <= 0.0) return 0.0;
    float band = 550.0 * weight * (psFbm2(direction * (PS_EARTH_RADIUS_M / 26000.0), noiseSeed) - 0.5) / 0.125;
    return band * metersPerUnit;
}

// 海岸线护栏：与 CPU 侧 `terrainRelief.taperDetailToDemSide` 同式
// （`d' = d · |dem| / (|dem| + |d|)`，保证海陆符号永不翻转）。
float psTaperDetailToDem(float demMeters, float detailMeters)
{
    float demAbs = abs(demMeters);
    float detailAbs = abs(detailMeters);
    if (!(demAbs > 0.0) || !(detailAbs > 0.0)) return 0.0;
    return detailMeters * (demAbs / (demAbs + detailAbs));
}

// 法线：DEM 的四向中心差分（一个纹素）+ 细节项的足迹差分。
//
// DEM 的坡度只能用纹素尺度算：近景一个像素只有几米，换算成 uv 远小于一个纹素，
// 四向采样会全部落回中心纹素、法线完全变平（2026-11-20 实测，debug 23 满屏恒灰）。
vec3 psDemNormalAt(
    vec3 direction,
    float radiusM,
    float footprintM,
    float metersPerUnit,
    uint noiseSeed,
    vec3 demNorth,
    vec3 demSouth,
    vec3 demEast,
    vec3 demWest)
{
    vec3 east = vec3(direction.z, 0.0, -direction.x);
    if (dot(east, east) < 1e-12) east = vec3(0.0, -direction.z, direction.y);
    east = normalize(east);
    vec3 north = normalize(cross(direction, east));

    // 东向纹素随纬度收窄；极点附近钳到 5%，避免除零放大噪声。
    float cosLatitude = max(sqrt(max(1.0 - direction.y * direction.y, 0.0)), 0.05);
    float stepEastM = max(PS_DEM_TEXEL_LON_RAD * radiusM * cosLatitude, 1.0);
    float stepNorthM = max(PS_DEM_TEXEL_LAT_RAD * radiusM, 1.0);

    float demSlopeEast = (psDemMeters(demEast) - psDemMeters(demWest)) / (2.0 * stepEastM);
    float demSlopeNorth = (psDemMeters(demNorth) - psDemMeters(demSouth)) / (2.0 * stepNorthM);

    float stepM = max(footprintM * 1.5, 0.05);
    float angularStep = stepM / max(radiusM, 1.0);
    float detailEastPlus = psDemDetailM(normalize(direction + east * angularStep), footprintM, metersPerUnit, noiseSeed);
    float detailEastMinus = psDemDetailM(normalize(direction - east * angularStep), footprintM, metersPerUnit, noiseSeed);
    float detailNorthPlus = psDemDetailM(normalize(direction + north * angularStep), footprintM, metersPerUnit, noiseSeed);
    float detailNorthMinus = psDemDetailM(normalize(direction - north * angularStep), footprintM, metersPerUnit, noiseSeed);

    float detailSlopeEast = (detailEastPlus - detailEastMinus) / (2.0 * stepM);
    float detailSlopeNorth = (detailNorthPlus - detailNorthMinus) / (2.0 * stepM);

    vec3 result = direction - east * (demSlopeEast + detailSlopeEast) - north * (demSlopeNorth + detailSlopeNorth);
    float length2 = dot(result, result);
    return (length2 > 1e-12) ? normalize(result) : direction;
}

// ─── [LANDFORM-BLOCK-BEGIN] 地貌（Gap #19 / P2-B5b）：四类成形公式 ───────────
//
// **同源硬约束**：这一段是 CPU 侧 `celestial/terrain/TerrainLandform.kt` 的逐项移植。
// 同输入必须同输出，否则"看得见的坑"与"撞得到的坑"会分家（`landing-and-terrain.md` §5.5）。
// 两版着色器（`planetSurface.glsl` / `planetSurfaceLite.glsl`）里**这一段逐字相同**，
// `PlanetSurfaceLandformParityTest` 按 BEGIN/END 标记逐字节比对 —— 改一处必须改两处。
//
// ## 为什么自带一套 64 位模拟，而不是用文件顶部的 `psHash3`
//
// 模拟器版（Lite）为了能编译，故意只做 32 位哈希、没有 `uvec2` 那一套（见该文件头）。
// 但地貌是"看得见 = 撞得到"的硬约束，两版都必须与 CPU 的 `Long` 混洗**逐位一致**
// （坑的位置差一格，落地就是另一个地方）。所以这一段自带 `psLf*` 前缀的 64 位整数运算：
// 整段自足、两版逐字可比，镜像漏改不可能悄悄发生。代价是 ~30 行重复的整数运算。
//
// ## 端口（5 个 vec3，按**槽位**固定顺序）
//
// | 槽位 | 内容 | 盐 |
// | --- | --- | --- |
// | 大坑 `landformCraterLarge` | `(strength01, featureScaleM, density01)` | `CRATER_SALT_LARGE` |
// | 中坑 `landformCraterSmall` | 同上 | `CRATER_SALT_SMALL` |
// | 峡谷 `landformCanyon` | `(strength01, featureScaleM, 密度不读)` | 噪声种子 `fnv1a64("landform:canyon")` |
// | 火山 `landformVolcano` | `(strength01, featureScaleM, density01)` | `VOLCANO_SALT` |
// | 沙丘 `landformDune` | `(strength01, featureScaleM, 密度不读)` | 遮罩 / 摆动各有种子 |
//
// 槽位顺序是**组合根契约**（`Landforms.of` 的产出顺序：大坑 → 中坑 → 峡谷 → 火山 → 沙丘），
// 所以盐能写成常量而不必走端口。`strength01 <= 0` 表示这一槽没有地貌
// （配方的强度恒在 `(0, 0.5]`，见 `LandformRecipe.init`）。
//
// ## 与 CPU 的数值差异只在 float32 舍入
//
// 哈希、晶格搜索、8 格完备性全部是整数运算，逐位相同；只有 `unit01` 取 16 位字段后的
// 除法（65535）与最后的 `× amplitudeM` 是浮点。换算到 6 km 振幅是毫米级。

// ── 常量：逐项等于 `TerrainLandform.Companion`（改一处必须改两处）──
const float PS_LF_MAX_TOTAL_UNIT = 2.0;
const float PS_LF_JITTER_MIN = 0.15;
const float PS_LF_JITTER_SPAN = 0.70;
const float PS_LF_CRATER_RADIUS_MIN = 0.18;
const float PS_LF_CRATER_RADIUS_SPAN = 0.32;
const float PS_LF_CRATER_BOWL_EDGE = 0.72;
const float PS_LF_CRATER_RIM_SHARE = 0.22;
const float PS_LF_DEPTH_MIN_SHARE = 0.65;
const float PS_LF_DEPTH_SPAN_SHARE = 0.35;
const int PS_LF_CANYON_OCTAVES = 6;
const float PS_LF_CANYON_LEVEL = 0.5;
const float PS_LF_CANYON_WIDTH = 0.012;
const float PS_LF_CANYON_OFFSET_X = 12.7;
const float PS_LF_CANYON_OFFSET_Y = 4.3;
const float PS_LF_CANYON_OFFSET_Z = 28.9;
const float PS_LF_CANYON_DEPTH_OFFSET_X = 91.1;
const float PS_LF_CANYON_DEPTH_OFFSET_Y = 33.5;
const float PS_LF_CANYON_DEPTH_OFFSET_Z = 57.2;
const float PS_LF_VOLCANO_DENSITY = 0.04;
const float PS_LF_VOLCANO_RADIUS_MIN = 0.28;
const float PS_LF_VOLCANO_RADIUS_SPAN = 0.18;
const float PS_LF_VOLCANO_SUMMIT_SHARE = 0.12;
const float PS_LF_VOLCANO_SUMMIT_DEPTH_SHARE = 0.30;
const float PS_LF_DUNE_MASK_SCALE_RATIO = 600.0;
const float PS_LF_DUNE_MASK_LOW = 0.545;
const float PS_LF_DUNE_MASK_HIGH = 0.625;
const float PS_LF_DUNE_WIGGLE_SCALE_RATIO = 8.0;
const float PS_LF_DUNE_WIGGLE_STRENGTH = 0.55;
const float PS_LF_DUNE_LEE_SHARE = 0.72;
const float PS_LF_DUNE_MASK_OFFSET_X = 5.1;
const float PS_LF_DUNE_MASK_OFFSET_Y = 71.3;
const float PS_LF_DUNE_MASK_OFFSET_Z = 19.7;
const float PS_LF_DUNE_WIGGLE_OFFSET_X = 43.9;
const float PS_LF_DUNE_WIGGLE_OFFSET_Y = 8.3;
const float PS_LF_DUNE_WIGGLE_OFFSET_Z = 66.1;

// 盐与种子：逐项等于 Kotlin 的 `Landforms.CRATER_SALT_*` / `VOLCANO_SALT` 与
// `fnv1a64("landform:…")`（十六进制已用 Python 按 Kotlin 的 FNV-1a 复算，
// `descent:ridge` = 0x7bc69f2040046aa8 与既有常量吻合，说明复算口径对）。
const uvec2 PS_LF_SALT_CRATER_LARGE = uvec2(0u, 0x43524C47u);
const uvec2 PS_LF_SALT_CRATER_SMALL = uvec2(0u, 0x4352534Du);
const uvec2 PS_LF_SALT_VOLCANO = uvec2(0u, 0x564F4C43u);
const uvec2 PS_LF_SEED_CANYON = uvec2(0x3C9EDF04u, 0x98CF33FCu);
const uvec2 PS_LF_SEED_DUNE_MASK = uvec2(0x20DE55D2u, 0xF1CB1A85u);
const uvec2 PS_LF_SEED_DUNE_WIGGLE = uvec2(0xED40EBD9u, 0x10288F6Cu);
const uvec2 PS_LF_SEED_WIND = uvec2(0xF224E1D2u, 0xB31888FEu);

// ── 64 位整数（uvec2 高位在前）：与文件头那组 `ps*` 同一套算法，只是换了前缀 ──
uvec2 psLfSe64(int v)
{
    uint lo = uint(v);
    uint hi = (v < 0) ? 0xFFFFFFFFu : 0u;
    return uvec2(hi, lo);
}

uvec2 psLfXor(uvec2 a, uvec2 b) { return uvec2(a.x ^ b.x, a.y ^ b.y); }

uvec2 psLfMul32To64(uint a, uint b)
{
    uint al = a & 0xFFFFu;
    uint ah = a >> 16u;
    uint bl = b & 0xFFFFu;
    uint bh = b >> 16u;

    uint ll = al * bl;
    uint lh = al * bh;
    uint hl = ah * bl;
    uint hh = ah * bh;

    uint mid = (ll >> 16u) + (lh & 0xFFFFu) + (hl & 0xFFFFu);
    uint midHi = (mid >> 16u) + (lh >> 16u) + (hl >> 16u) + hh;
    uint low = (mid << 16u) | (ll & 0xFFFFu);
    return uvec2(midHi, low);
}

uvec2 psLfMul32(uvec2 a, uint c)
{
    uvec2 lo = psLfMul32To64(a.y, c);
    uvec2 hi = psLfMul32To64(a.x, c);
    return uvec2(lo.x + hi.y, lo.y);
}

uvec2 psLfShr(uvec2 a, uint n)
{
    if (n == 0u) return a;
    if (n >= 64u) return uvec2(0u, 0u);
    if (n >= 32u) return uvec2(0u, a.x >> (n - 32u));
    return uvec2(a.x >> n, (a.y >> n) | (a.x << (32u - n)));
}

// `TerrainLandform.mix` 的整数部分：`h = seed xor salt`，再逐轴 xor、乘法混洗。
uvec2 psLfMixCell(ivec3 cell, uvec2 seed, uvec2 salt)
{
    uvec2 h = psLfXor(seed, salt);
    h = psLfXor(h, psLfMul32(psLfSe64(cell.x), 0x9E3779B1u));
    h = psLfXor(h, psLfMul32(psLfSe64(cell.y), 0x85EBCA77u));
    h = psLfXor(h, psLfMul32(psLfSe64(cell.z), 0xC2B2AE3Du));
    h = psLfMul32(psLfXor(h, psLfShr(h, 33u)), 0x7FEB352Du);
    h = psLfMul32(psLfXor(h, psLfShr(h, 29u)), 0x846CA68Bu);
    return psLfXor(h, psLfShr(h, 32u));
}

// `TerrainLandform.unit01`：取第 shift 个 16 位字段，除以 65535。
float psLfField01(uvec2 hash, uint shift)
{
    return float(psLfShr(hash, shift).y & 0xFFFFu) / 65535.0;
}

// `ValueNoise3.hash` 的整数部分（注意与 `psLfMixCell` 的**第一步不同**：
// 这里没有盐，而是 `seed * 0x27D4EB2F` 先乘一次）。
uvec2 psLfNoiseCell(ivec3 cell, uvec2 seed)
{
    uvec2 h = psLfMul32(seed, 0x27D4EB2Fu);
    h = psLfXor(h, psLfMul32(psLfSe64(cell.x), 0x9E3779B1u));
    h = psLfXor(h, psLfMul32(psLfSe64(cell.y), 0x85EBCA77u));
    h = psLfXor(h, psLfMul32(psLfSe64(cell.z), 0xC2B2AE3Du));
    h = psLfMul32(psLfXor(h, psLfShr(h, 33u)), 0x7FEB352Du);
    h = psLfMul32(psLfXor(h, psLfShr(h, 29u)), 0x846CA68Bu);
    return psLfXor(h, psLfShr(h, 32u));
}

// `ValueNoise3.hash` 的取值部分：`(h ushr 11) / 2^53`。
float psLfNoise01(ivec3 cell, uvec2 seed)
{
    uvec2 shifted = psLfShr(psLfNoiseCell(cell, seed), 11u);
    return (float(shifted.x) * 4294967296.0 + float(shifted.y)) / 9007199254740992.0;
}

float psLfSmooth(float t) { return t * t * t * (t * (t * 6.0 - 15.0) + 10.0); }

float psLfValueNoise(vec3 p, uvec2 seed)
{
    vec3 f = floor(p);
    ivec3 c = ivec3(f);
    vec3 s = vec3(psLfSmooth(p.x - f.x), psLfSmooth(p.y - f.y), psLfSmooth(p.z - f.z));

    float c000 = psLfNoise01(c + ivec3(0, 0, 0), seed);
    float c100 = psLfNoise01(c + ivec3(1, 0, 0), seed);
    float c010 = psLfNoise01(c + ivec3(0, 1, 0), seed);
    float c110 = psLfNoise01(c + ivec3(1, 1, 0), seed);
    float c001 = psLfNoise01(c + ivec3(0, 0, 1), seed);
    float c101 = psLfNoise01(c + ivec3(1, 0, 1), seed);
    float c011 = psLfNoise01(c + ivec3(0, 1, 1), seed);
    float c111 = psLfNoise01(c + ivec3(1, 1, 1), seed);

    float x00 = mix(c000, c100, s.x);
    float x10 = mix(c010, c110, s.x);
    float x01 = mix(c001, c101, s.x);
    float x11 = mix(c011, c111, s.x);
    return mix(mix(x00, x10, s.y), mix(x01, x11, s.y), s.z);
}

// `ValueNoise3.fbm`：每层坐标加 `octave * 17.13`，gain 0.5 / lacunarity 2。
float psLfFbm(vec3 p, uvec2 seed, int octaves)
{
    float amplitude = 1.0;
    float frequency = 1.0;
    float sum = 0.0;
    float normalization = 0.0;
    for (int octave = 0; octave < 8; octave++)
    {
        if (octave >= octaves) break;
        float offset = float(octave) * 17.13;
        sum += amplitude * psLfValueNoise(p * frequency + vec3(offset), seed);
        normalization += amplitude;
        amplitude *= 0.5;
        frequency *= 2.0;
    }
    return (normalization <= 0.0) ? 0.0 : sum / normalization;
}

// `SurfaceTerrain.bandWeightFor`：足迹远大于波长时精确归零。
float psLfBandWeight(float wavelengthM, float footprintM)
{
    if (footprintM <= 0.0) return 1.0;
    return smoothstep(0.6, 2.4, wavelengthM / footprintM);
}

// 陨石坑场：碗（`t < 0.72`）→ 正弦坑缘（`0.72..1`）→ 0；重叠取**绝对值更大者**。
float psLfCrater(vec3 direction, float footprintM, float bodyRadiusM, vec3 recipe, uvec2 salt, uvec2 seed)
{
    float strength = recipe.x;
    if (!(strength > 0.0)) return 0.0;
    float featureScaleM = recipe.y;
    float weight = psLfBandWeight(featureScaleM, footprintM);
    if (weight <= 0.0) return 0.0;
    float density = recipe.z;
    float scale = bodyRadiusM / featureScaleM;
    vec3 p = direction * scale;
    ivec3 base = ivec3(floor(p));
    // 坑心锁在本格内（抖动 [0.15, 0.85]、半径 ≤ 0.5 格）⇒ 只需查"本格 + 每个轴上更近的一格"。
    ivec3 stepDir = ivec3(
        (p.x - float(base.x) > 0.5) ? 1 : -1,
        (p.y - float(base.y) > 0.5) ? 1 : -1,
        (p.z - float(base.z) > 0.5) ? 1 : -1);
    float result = 0.0;
    for (int ix = 0; ix < 2; ix++)
    {
        for (int iy = 0; iy < 2; iy++)
        {
            for (int iz = 0; iz < 2; iz++)
            {
                ivec3 cell = base + ivec3(
                    ix == 0 ? 0 : stepDir.x,
                    iy == 0 ? 0 : stepDir.y,
                    iz == 0 ? 0 : stepDir.z);
                uvec2 hash = psLfMixCell(cell, seed, salt);
                if (density < 1.0 && psLfField01(hash, 4u) >= density) continue;
                float centerX = float(cell.x) + PS_LF_JITTER_MIN + PS_LF_JITTER_SPAN * psLfField01(hash, 0u);
                float centerY = float(cell.y) + PS_LF_JITTER_MIN + PS_LF_JITTER_SPAN * psLfField01(hash, 16u);
                float centerZ = float(cell.z) + PS_LF_JITTER_MIN + PS_LF_JITTER_SPAN * psLfField01(hash, 32u);
                float radius = PS_LF_CRATER_RADIUS_MIN + PS_LF_CRATER_RADIUS_SPAN * psLfField01(hash, 48u);
                float distanceToCenter = length(p - vec3(centerX, centerY, centerZ));
                if (distanceToCenter >= radius) continue;
                float t = distanceToCenter / radius;
                float depth = strength * weight * (PS_LF_DEPTH_MIN_SHARE + PS_LF_DEPTH_SPAN_SHARE * psLfField01(hash, 8u));
                float value;
                if (t < PS_LF_CRATER_BOWL_EDGE)
                {
                    float normalized = t / PS_LF_CRATER_BOWL_EDGE;
                    value = -depth * (1.0 - normalized * normalized);
                }
                else
                {
                    float rimT = (t - PS_LF_CRATER_BOWL_EDGE) / (1.0 - PS_LF_CRATER_BOWL_EDGE);
                    value = depth * PS_LF_CRATER_RIM_SHARE * sin(PS_PI * rimT);
                }
                if (abs(value) > abs(result)) result = value;
            }
        }
    }
    return result;
}

// 峡谷：低频噪声等值面附近的窄带凹槽（谷底深沿谷变化 0.55–1.0）。
float psLfCanyon(vec3 direction, float footprintM, float bodyRadiusM, vec3 recipe, uvec2 seed)
{
    float strength = recipe.x;
    if (!(strength > 0.0)) return 0.0;
    float featureScaleM = recipe.y;
    float weight = psLfBandWeight(featureScaleM, footprintM);
    if (weight <= 0.0) return 0.0;
    float scale = bodyRadiusM / featureScaleM;
    uvec2 canyonSeed = psLfXor(seed, PS_LF_SEED_CANYON);
    float network = psLfFbm(
        direction * scale + vec3(PS_LF_CANYON_OFFSET_X, PS_LF_CANYON_OFFSET_Y, PS_LF_CANYON_OFFSET_Z),
        canyonSeed,
        PS_LF_CANYON_OCTAVES);
    float distanceToLevel = abs(network - PS_LF_CANYON_LEVEL);
    if (distanceToLevel >= PS_LF_CANYON_WIDTH) return 0.0;
    float band = 1.0 - distanceToLevel / PS_LF_CANYON_WIDTH;
    float shape = band * band * (3.0 - 2.0 * band);
    float depthVariation = 0.55 + 0.45 * psLfFbm(
        direction * scale * 3.1 + vec3(
            PS_LF_CANYON_DEPTH_OFFSET_X,
            PS_LF_CANYON_DEPTH_OFFSET_Y,
            PS_LF_CANYON_DEPTH_OFFSET_Z),
        canyonSeed,
        3);
    return -strength * weight * shape * depthVariation;
}

// 火山：稀疏锥体 `(1−t)²` + 顶部火山口（最内侧 12%、深 30% 锥高）。
float psLfVolcano(vec3 direction, float footprintM, float bodyRadiusM, vec3 recipe, uvec2 seed)
{
    float strength = recipe.x;
    if (!(strength > 0.0)) return 0.0;
    float featureScaleM = recipe.y;
    float weight = psLfBandWeight(featureScaleM, footprintM);
    if (weight <= 0.0) return 0.0;
    float scale = bodyRadiusM / featureScaleM;
    vec3 p = direction * scale;
    ivec3 base = ivec3(floor(p));
    ivec3 stepDir = ivec3(
        (p.x - float(base.x) > 0.5) ? 1 : -1,
        (p.y - float(base.y) > 0.5) ? 1 : -1,
        (p.z - float(base.z) > 0.5) ? 1 : -1);
    float result = 0.0;
    for (int ix = 0; ix < 2; ix++)
    {
        for (int iy = 0; iy < 2; iy++)
        {
            for (int iz = 0; iz < 2; iz++)
            {
                ivec3 cell = base + ivec3(
                    ix == 0 ? 0 : stepDir.x,
                    iy == 0 ? 0 : stepDir.y,
                    iz == 0 ? 0 : stepDir.z);
                uvec2 hash = psLfMixCell(cell, seed, PS_LF_SALT_VOLCANO);
                if (psLfField01(hash, 0u) >= PS_LF_VOLCANO_DENSITY * recipe.z) continue;
                float centerX = float(cell.x) + PS_LF_JITTER_MIN + PS_LF_JITTER_SPAN * psLfField01(hash, 16u);
                float centerY = float(cell.y) + PS_LF_JITTER_MIN + PS_LF_JITTER_SPAN * psLfField01(hash, 32u);
                float centerZ = float(cell.z) + PS_LF_JITTER_MIN + PS_LF_JITTER_SPAN * psLfField01(hash, 48u);
                float radius = PS_LF_VOLCANO_RADIUS_MIN + PS_LF_VOLCANO_RADIUS_SPAN * psLfField01(hash, 8u);
                float distanceToCenter = length(p - vec3(centerX, centerY, centerZ));
                if (distanceToCenter >= radius) continue;
                float t = distanceToCenter / radius;
                float height = strength * weight * (1.0 - t) * (1.0 - t);
                float summitCrater = 0.0;
                if (t < PS_LF_VOLCANO_SUMMIT_SHARE)
                {
                    summitCrater = -strength * weight * PS_LF_VOLCANO_SUMMIT_DEPTH_SHARE
                        * (1.0 - t / PS_LF_VOLCANO_SUMMIT_SHARE);
                }
                float value = height + summitCrater;
                if (value > result) result = value;
            }
        }
    }
    return result;
}

// 沙丘：沿种子派生风向的**不对称**锯齿脊（迎风 72% / 背风 28%），只覆盖低频遮罩内。
float psLfDune(vec3 direction, float footprintM, float bodyRadiusM, vec3 recipe, uvec2 seed)
{
    float strength = recipe.x;
    if (!(strength > 0.0)) return 0.0;
    float featureScaleM = recipe.y;
    float weight = psLfBandWeight(featureScaleM, footprintM);
    if (weight <= 0.0) return 0.0;
    float maskScale = bodyRadiusM / (featureScaleM * PS_LF_DUNE_MASK_SCALE_RATIO);
    float maskNoise = psLfFbm(
        direction * maskScale + vec3(
            PS_LF_DUNE_MASK_OFFSET_X,
            PS_LF_DUNE_MASK_OFFSET_Y,
            PS_LF_DUNE_MASK_OFFSET_Z),
        psLfXor(seed, PS_LF_SEED_DUNE_MASK),
        4);
    float mask = smoothstep(PS_LF_DUNE_MASK_LOW, PS_LF_DUNE_MASK_HIGH, maskNoise);
    if (mask <= 0.0) return 0.0;
    // 风向：CPU 在构造期由 `mix(0, 0, 0, fnv1a64("landform:wind"))` 派生（整颗星一致）。
    uvec2 windHash = psLfMixCell(ivec3(0), seed, PS_LF_SEED_WIND);
    float azimuth = 2.0 * PS_PI * psLfField01(windHash, 0u);
    float zComponent = 2.0 * psLfField01(windHash, 16u) - 1.0;
    float radial = sqrt(max(1.0 - zComponent * zComponent, 0.0));
    vec3 wind = vec3(radial * cos(azimuth), zComponent, radial * sin(azimuth));
    float along = dot(direction, wind);
    float wiggleScale = bodyRadiusM / (featureScaleM * PS_LF_DUNE_WIGGLE_SCALE_RATIO);
    float wiggle = psLfFbm(
        direction * wiggleScale + vec3(
            PS_LF_DUNE_WIGGLE_OFFSET_X,
            PS_LF_DUNE_WIGGLE_OFFSET_Y,
            PS_LF_DUNE_WIGGLE_OFFSET_Z),
        psLfXor(seed, PS_LF_SEED_DUNE_WIGGLE),
        3) - 0.5;
    float phase = along * (bodyRadiusM / featureScaleM) + wiggle * PS_LF_DUNE_WIGGLE_STRENGTH;
    float fraction = phase - floor(phase);
    float profile = (fraction < PS_LF_DUNE_LEE_SHARE)
        ? (fraction / PS_LF_DUNE_LEE_SHARE)
        : ((1.0 - fraction) / (1.0 - PS_LF_DUNE_LEE_SHARE));
    return strength * weight * mask * profile * profile;
}

/**
 * 五槽地貌偏移之和（单位：天体振幅的比例，夹到 ±PS_LF_MAX_TOTAL_UNIT）。
 *
 * @param direction 天体坐标系方向（晶格坐标直接乘它，必须归一化）
 * @param footprintM 本次采样覆盖的地表米数（LOD 判据，与 CPU 同一个数）
 * @param bodyRadiusM 天体半径（米）：把米制特征尺度换成晶格坐标
 * @param seed 天体地形种子（64 位，与 CPU `TerrainLandformField` 同一个）
 * @param craterLarge 大坑槽 `(strength01, featureScaleM, density01)`
 * @param craterSmall 中坑槽，同上
 * @param canyon 峡谷槽 `(strength01, featureScaleM, 密度不读)`
 * @param volcano 火山槽 `(strength01, featureScaleM, density01)`
 * @param dune 沙丘槽 `(strength01, featureScaleM, 密度不读)`
 * @return 归一化偏移；五槽都关闭时精确返回 0
 */
float psLfUnit(
    vec3 direction,
    float footprintM,
    float bodyRadiusM,
    uvec2 seed,
    vec3 craterLarge,
    vec3 craterSmall,
    vec3 canyon,
    vec3 volcano,
    vec3 dune)
{
    if (craterLarge.x <= 0.0 && craterSmall.x <= 0.0 && canyon.x <= 0.0
        && volcano.x <= 0.0 && dune.x <= 0.0)
    {
        return 0.0;
    }
    float offset = 0.0;
    offset += psLfCrater(direction, footprintM, bodyRadiusM, craterLarge, PS_LF_SALT_CRATER_LARGE, seed);
    offset += psLfCrater(direction, footprintM, bodyRadiusM, craterSmall, PS_LF_SALT_CRATER_SMALL, seed);
    offset += psLfCanyon(direction, footprintM, bodyRadiusM, canyon, seed);
    offset += psLfVolcano(direction, footprintM, bodyRadiusM, volcano, seed);
    offset += psLfDune(direction, footprintM, bodyRadiusM, dune, seed);
    return clamp(offset, -PS_LF_MAX_TOTAL_UNIT, PS_LF_MAX_TOTAL_UNIT);
}

// 地貌偏移换算成**米**（CPU `LandformTerrainRelief.heightMetersAt`：`unit × 天体振幅`）。
// 高度与法线两条链都加这一项，所以"看着有坑"与"撞得到坑"是同一份场。
float psLfMeters(
    vec3 direction,
    float footprintM,
    float bodyRadiusM,
    float amplitudeM,
    uvec2 seed,
    vec3 craterLarge,
    vec3 craterSmall,
    vec3 canyon,
    vec3 volcano,
    vec3 dune)
{
    return psLfUnit(
        direction,
        footprintM,
        bodyRadiusM,
        seed,
        craterLarge,
        craterSmall,
        canyon,
        volcano,
        dune) * amplitudeM;
}

// ─── [LANDFORM-BLOCK-END] ─────────────────────────────────────────────────

// 中心差分法线：与真机版同一个表达式（步长、退化处理都一致）。
//
// 四个邻域高度都**带上地貌**（`psLfMeters`）：模拟器版的高度场本身不与 CPU 同源
// （3 段 vs 15 段，见文件头），但地貌是"看得见 = 撞得到"的硬约束，
// 所以这一段与真机版逐字相同、且用**完整 64 位种子**（`landformSeed`，不是 `shapeSeed`）。
vec3 psNormalAt(
    vec3 direction,
    float radiusM,
    float footprintM,
    float metersPerUnit,
    float seaLevelM,
    float amplitudeM,
    uint shapeSeed,
    uint ridgeSeed,
    uvec2 landformSeed,
    vec3 landformCraterLarge,
    vec3 landformCraterSmall,
    vec3 landformCanyon,
    vec3 landformVolcano,
    vec3 landformDune)
{
    vec3 east = vec3(direction.z, 0.0, -direction.x);
    if (dot(east, east) < 1e-12) east = vec3(0.0, -direction.z, direction.y);
    east = normalize(east);
    vec3 north = normalize(cross(direction, east));

    float stepM = max(footprintM * 1.5, 0.05);
    float angularStep = stepM / max(radiusM, 1.0);

    vec3 eastPlus = normalize(direction + east * angularStep);
    vec3 eastMinus = normalize(direction - east * angularStep);
    vec3 northPlus = normalize(direction + north * angularStep);
    vec3 northMinus = normalize(direction - north * angularStep);

    float hEastPlus = psHeightM(eastPlus, footprintM, metersPerUnit, seaLevelM, amplitudeM, shapeSeed, ridgeSeed)
        + psLfMeters(eastPlus, footprintM, radiusM, amplitudeM, landformSeed,
            landformCraterLarge, landformCraterSmall, landformCanyon, landformVolcano, landformDune);
    float hEastMinus = psHeightM(eastMinus, footprintM, metersPerUnit, seaLevelM, amplitudeM, shapeSeed, ridgeSeed)
        + psLfMeters(eastMinus, footprintM, radiusM, amplitudeM, landformSeed,
            landformCraterLarge, landformCraterSmall, landformCanyon, landformVolcano, landformDune);
    float hNorthPlus = psHeightM(northPlus, footprintM, metersPerUnit, seaLevelM, amplitudeM, shapeSeed, ridgeSeed)
        + psLfMeters(northPlus, footprintM, radiusM, amplitudeM, landformSeed,
            landformCraterLarge, landformCraterSmall, landformCanyon, landformVolcano, landformDune);
    float hNorthMinus = psHeightM(northMinus, footprintM, metersPerUnit, seaLevelM, amplitudeM, shapeSeed, ridgeSeed)
        + psLfMeters(northMinus, footprintM, radiusM, amplitudeM, landformSeed,
            landformCraterLarge, landformCraterSmall, landformCanyon, landformVolcano, landformDune);

    float slopeEast = (hEastPlus - hEastMinus) / (2.0 * stepM);
    float slopeNorth = (hNorthPlus - hNorthMinus) / (2.0 * stepM);

    vec3 result = direction - east * slopeEast - north * slopeNorth;
    float length2 = dot(result, result);
    if (length2 < 1e-12) return direction;
    return result / sqrt(length2);
}

// ─── 轨道盘面的起伏层：只扰动**着色法线**（T8）──────────────────────────────
//
// 与 `psLandDetail` 共用同一套世界波长与同一个 `psLfBandWeight` 带限曲线，
// 所以"反照率看到的脊"和"光照看到的脊"是同一处（否则会出现"花纹在这、亮暗在那"）。
//
// 为什么不复用 `psHeightM`：后者参与海拔比（海岸线 / 生物群系），塞进 1 km 的起伏
// 会挪动海岸线；这里只回答"这一小块地表让法线偏多少度"。
//
// 返回该层的**米**高度（±amp）。`weight` 已含带限：波长小于 0.6 像素时整层消失。
float psReliefBandM(vec3 direction, float wavelengthM, float footprintM, float amplitudeM, uint seed)
{
    float weight = psLfBandWeight(wavelengthM, footprintM);
    if (!(weight > 0.0)) return 0.0;
    float phase = PS_EARTH_RADIUS_M / max(wavelengthM, 1.0);
    // ×2：`psValueNoise` 在 [0,1]，减 0.5 后峰到谷正好是 ±amplitudeM。
    return amplitudeM * weight * (psValueNoise(direction * phase, seed) - 0.5) * 2.0;
}

// 三层起伏的高度和（米）。最细一层 1 km 在 300 km 轨道上约 3 px，正好给出盘面颗粒。
float psReliefHeightM(vec3 direction, float footprintM, uint seed)
{
    float height = 0.0;
    height += psReliefBandM(
        direction, PS_RELIEF_BAND_1_M, footprintM, PS_RELIEF_BAND_1_AMP_M, seed ^ 0x1F3D5B7Fu);
    height += psReliefBandM(
        direction, PS_RELIEF_BAND_2_M, footprintM, PS_RELIEF_BAND_2_AMP_M * PS_RELIEF_BAND_GAIN,
        seed ^ 0x2B4E6C82u);
    height += psReliefBandM(
        direction, PS_RELIEF_BAND_3_M, footprintM,
        PS_RELIEF_BAND_3_AMP_M * PS_RELIEF_BAND_GAIN * PS_RELIEF_BAND_GAIN, seed ^ 0x3C5F7D93u);
    return height;
}

// 把起伏层折进着色法线：四个邻域取高度差，得到东西 / 南北两条坡度，再把法线往坡下压。
//
// `stepM` 与 `psNormalAt` 同一个口径（1.5 像素）：步长比一层波长还大时这一层会被差分
// 抹平，但那一层本来也已经淡出（带限曲线保证），所以不会出现"看不出也没消失"的空层。
vec3 psApplyRelief(vec3 normal, vec3 direction, float radiusM, float footprintM, uint seed)
{
    vec3 east = vec3(direction.z, 0.0, -direction.x);
    if (dot(east, east) < 1e-12) east = vec3(0.0, -direction.z, direction.y);
    east = normalize(east);
    vec3 north = normalize(cross(direction, east));

    float stepM = max(footprintM * 1.5, 0.05);
    float angularStep = stepM / max(radiusM, 1.0);
    float hEastPlus = psReliefHeightM(normalize(direction + east * angularStep), footprintM, seed);
    float hEastMinus = psReliefHeightM(normalize(direction - east * angularStep), footprintM, seed);
    float hNorthPlus = psReliefHeightM(normalize(direction + north * angularStep), footprintM, seed);
    float hNorthMinus = psReliefHeightM(normalize(direction - north * angularStep), footprintM, seed);

    float slopeEast = (hEastPlus - hEastMinus) / (2.0 * stepM);
    float slopeNorth = (hNorthPlus - hNorthMinus) / (2.0 * stepM);
    vec3 result = normal - east * slopeEast - north * slopeNorth;
    float length2 = dot(result, result);
    if (length2 < 1e-12) return normal;
    return result / sqrt(length2);
}

// ─── 配色 / 光照 / 天空 / 水面 / 气巨：与真机版逐行一致 ────────────────────

vec3 psBiome(float heightRatio, float seaLevel, vec3 p0, vec3 p1, vec3 p2, vec3 p3, vec3 p4)
{
    float height01 = clamp(heightRatio, -1.0, 1.0) * 0.5 + 0.5;
    float sea = clamp(seaLevel, 0.0, 1.0);
    if (height01 < sea)
    {
        float depth = clamp(height01 / max(sea, 1e-9), 0.0, 1.0);
        return mix(p0, p1, depth);
    }
    float land = clamp((height01 - sea) / max(1.0 - sea, 1e-9), 0.0, 1.0);
    float scaled = land * 3.0;
    float band = floor(clamp(scaled, 0.0, 2.999));
    float local = clamp(scaled - band, 0.0, 1.0);
    if (band < 0.5) return mix(p2, p3, local);
    if (band < 1.5) return mix(p3, p4, local);
    return p4;
}

vec3 psShade(
    vec3 biome,
    vec3 normal,
    vec3 sunDir,
    float distanceM,
    float viewDistanceM,
    float hasAtmosphere)
{
    float ambient = (hasAtmosphere > 0.5) ? PS_AMBIENT_WITH_ATMOSPHERE : PS_AMBIENT_AIRLESS;
    float lambert = max(0.0, dot(normal, sunDir));
    float lightFactor = ambient + PS_DIFFUSE * lambert;
    vec3 sky = (hasAtmosphere > 0.5) ? vec3(0.52, 0.62, 0.78) : vec3(0.02, 0.02, 0.03);
    float hazeDistance = max(viewDistanceM * PS_HAZE_DISTANCE_FRACTION, 1.0);
    float haze = clamp(distanceM / hazeDistance, 0.0, 1.0);
    return clamp(biome * lightFactor * (1.0 - haze) + sky * haze, vec3(0.0), vec3(1.0));
}

// ─── 陆地表面 v2（与真机版 `planetSurface.glsl` 的同名函数逐行对应）───────
//
// 公式与常量必须两文件一致，只有种子类型不同（这里 32 位）。改公式时一起改。

// 单层世界尺度细节：`wavelengthM` 决定"这块花纹长在哪"（固定米数、锚在天体方向上），
// 足迹决定"这一层还看不看得见"。返回 `(权重, 加权噪声)`。
//
// 为什么返回 vec2 而不是 `inout` 参数：模拟器侧的着色器图编译器对 `inout` 的支持没验过，
// 而 `vec2` 是纯值传递，任何编译器都吃。
vec2 psDetailBand(vec3 direction, float wavelengthM, float footprintM, float gain, uint seed)
{
    float weight = psLfBandWeight(wavelengthM, footprintM) * gain;
    if (!(weight > 0.0)) return vec2(0.0);
    // 相位 = 「方向 × (参考半径 / 波长)」= 沿赤道走了多少个波长。锚在天体固定系上，
    // 所以相机怎么飞，花纹都长在同一条经纬上（这是与旧式最本质的区别）。
    float phase = PS_EARTH_RADIUS_M / max(wavelengthM, 1.0);
    return vec2(weight, weight * (psValueNoise(direction * phase, seed) - 0.5));
}

float psLandDetail(vec3 direction, vec3 hitLocalBody, float footprintM, uint seed)
{
    // ① 世界尺度倍频梯：固定波长，按足迹逐层淡出。
    //    为什么不用 `direction × (R/(footprint×N))`：那个相位随足迹变，等于把花纹钉在相机上
    //    （旧注释里记的 BUG-0123 根因 B 是精度问题，这里是**语义**问题，两者不冲突）。
    float weightSum = 0.0;
    float wobble = 0.0;
    float gain = 1.0;
    vec2 band = psDetailBand(direction, PS_DETAIL_BAND_1_M, footprintM, gain, seed ^ 0x1F3D5B7Fu);
    weightSum += band.x;
    wobble += band.y;
    gain *= PS_DETAIL_BAND_GAIN;
    band = psDetailBand(direction, PS_DETAIL_BAND_2_M, footprintM, gain, seed ^ 0x2B4E6C82u);
    weightSum += band.x;
    wobble += band.y;
    gain *= PS_DETAIL_BAND_GAIN;
    band = psDetailBand(direction, PS_DETAIL_BAND_3_M, footprintM, gain, seed ^ 0x3C5F7D93u);
    weightSum += band.x;
    wobble += band.y;
    gain *= PS_DETAIL_BAND_GAIN;
    band = psDetailBand(direction, PS_DETAIL_BAND_4_M, footprintM, gain, seed ^ 0x4D70888Fu);
    weightSum += band.x;
    wobble += band.y;
    gain *= PS_DETAIL_BAND_GAIN;
    band = psDetailBand(direction, PS_DETAIL_BAND_5_M, footprintM, gain, seed ^ 0x5E81979Bu);
    weightSum += band.x;
    wobble += band.y;

    // ② 像素尺度颗粒（波长 = 足迹 × 16/7/3，永远参与）：坐标用「锚点相对米」。
    //    这一档必须用锚点相对坐标：波长小到 0.45 m 时 `direction × (R/λ)` 会到 1.4e7，
    //    float32 没有小数位（BUG-0123 根因 B）。世界梯子的最短一层是 1.56 km，
    //    相位只有 4 077，精度绰绰有余。
    {
        float cellM = max(footprintM, 0.05);
        float coarse = psValueNoise(hitLocalBody / (cellM * PS_DETAIL_CELLS_COARSE), seed ^ 0xC2B2AE35u);
        float medium = psValueNoise(hitLocalBody / (cellM * PS_DETAIL_CELLS_MEDIUM), seed ^ 0x85EBCA6Bu);
        float fine = psValueNoise(hitLocalBody / (cellM * PS_DETAIL_CELLS_FINE), seed ^ 0x9E3779B1u);
        wobble += (coarse - 0.5) * 0.28 + (medium - 0.5) * 0.42 + (fine - 0.5) * 0.30;
        weightSum += 1.0;
    }

    // 全部层都淡出（视距远到每一层都小于 0.6 像素）= 中性 1.0，不要除零也不要留噪点。
    if (weightSum <= 0.0) return 1.0;
    return clamp(1.0 + (wobble / weightSum) * 2.0 * PS_DETAIL_STRENGTH, 0.60, 1.40);
}

vec3 psLandAlbedo(
    vec3 biome,
    vec3 normal,
    vec3 direction,
    vec3 hitLocalBody,
    float heightRatio,
    vec3 peakColor,
    float footprintM,
    uint seed,
    out float rockiness)
{
    float slope = 1.0 - clamp(dot(normal, direction), 0.0, 1.0);
    rockiness = smoothstep(PS_ROCK_SLOPE_START, PS_ROCK_SLOPE_FULL, slope);

    float luminance = dot(biome, vec3(0.299, 0.587, 0.114));
    vec3 rock = mix(biome, vec3(luminance), PS_ROCK_DESATURATE) * PS_ROCK_BRIGHTNESS;
    vec3 color = mix(biome, rock, rockiness);

    float peak = smoothstep(PS_PEAK_START, PS_PEAK_FULL, heightRatio) * (1.0 - rockiness);
    color = mix(color, peakColor, peak * PS_PEAK_MIX);

    return color * psLandDetail(direction, hitLocalBody, footprintM, seed);
}

vec3 psShadeTerrain(vec3 albedo, vec3 normal, vec3 sunDir, float hasAtmosphere)
{
    float ambient = (hasAtmosphere > 0.5) ? PS_AMBIENT_WITH_ATMOSPHERE : PS_AMBIENT_AIRLESS;
    float ndl = dot(normal, sunDir);
    // 2026-12-05（T8）：原来这里以 `PS_TERMINATOR_FULL` 作 Lambert 的上端（ndl ≥ 0.22 之后恒为 1），
    // 日面没有明暗响应，地形起伏完全看不出来（盘面像一块平色）。
    // 现在只在终线附近收口，日面保留完整的 Lambert 斜率：`ndl ≤ 0.06` 用 smoothstep 平滑到 0，
    // 再乘 `max(ndl, 0)`，于是 ndl = 0.5 时只有一半亮度、1.0 时满亮，起伏立刻有明暗。
    float lambert = smoothstep(PS_TERMINATOR_START, PS_TERMINATOR_KNEE, ndl) * max(ndl, 0.0);
    return clamp(albedo * (ambient + PS_DIFFUSE * lambert), vec3(0.0), vec3(1.0));
}

float psLimbHaze(float mu)
{
    return 1.0 - smoothstep(PS_LIMB_HAZE_FULL, PS_LIMB_HAZE_START, clamp(mu, 0.0, 1.0));
}

vec3 psApplyLimbHaze(vec3 color, float haze, vec3 direction, vec3 sunDir, vec3 hazeColor)
{
    if (haze <= 0.0) return color;
    float sunAlt = dot(direction, sunDir);
    float daylight = smoothstep(-0.15, 0.40, sunAlt);
    // 晨昏带：`daylight > 0`（有散射光）且太阳高度低 ⇒ 光程长 ⇒ 偏橙红。
    // 只在这一段加暖色，正午与夜面都保持原来的散射色（夜面掺暖色会把暗边画成"晚霞"）。
    float sunset = daylight * (1.0 - smoothstep(PS_LIMB_SUNSET_START, PS_LIMB_SUNSET_FULL, sunAlt));
    vec3 scattered = hazeColor * (0.10 + 0.90 * daylight);
    scattered *= mix(vec3(1.0), PS_LIMB_SUNSET_TINT, sunset);
    return mix(color, scattered, clamp(haze, 0.0, 1.0) * PS_LIMB_HAZE_MAX);
}

// ─── 轨道视角的临边辉光（P2 画面，2026-12-05）────────────────────────────
//
// 为什么需要：从轨道看一颗有大气的地球，最醒目的特征是**盘边外那圈薄蓝**。`psSky` 是按
// "眼睛所在高度的大气密度"算的（density = exp(−眼高/标高)）：300 km 高度上 ≈ exp(−25)，
// 于是盘外只剩星场，行星看起来像一颗裸球（2026-12-05 实测：盘外 r=1.03 处 RGB≈30/36/41，
// 与星空同量级，没有蓝边）。
//
// 真正的成因是：射线虽然没打到球面，但它**从大气壳里穿过**，沿切线路径的散射光都投向
// 观察者。这一项就是那条路径的解析近似（不新增球壳求交，lite 版的片元预算不能涨）。
//
// 常量口径（全部按半径比例）：
//   1.0500 ⇒ 地球约 320 km 的可见散射层；
//   1.60   ⇒ 向外衰减的软度（越大越"贴边即消失"）；
//   0.90   ⇒ 正午满强度时加到天空色上的量。
//
// 为什么不是真实 8 km 标高：真实标高在地球 15 700 km 视距下只有 **1.5 px**，
// 1080p 截图里量不出来（2026-12-05 实测：整圈只有 1900 px 超过亮度 8，肉眼看不到）。
// 这里用"贴边最亮、向外平滑到 0"的同一条曲线族（弦长 × 密度的解析近似），
// 把可视厚度标定到本项目的视距（6–10 px），形状仍随视距 / 半径 / 太阳高度变化。
//
// 2026-12-05 第二次标定（原值 1.030 / 2.20 / 0.50）：12° 机位（盘面 405 px）逐像素扫描
// 盘缘外侧，实测只有 16 px 从 (11,13,17) 爬到 (70,83,104)、再往外立刻归零 —— 换算成线性
// 峰值 ≈0.14，是"一层灰边"而不是"大气"。用户反馈的正是"大气效果缺失"。
// 壳厚 3%→5%、软度 2.20→1.60、峰值 0.50→0.90 之后同一扫描应读到：外侧约 10 px 全是
// 蓝分量占优、峰值 B ≈ 160–200（与盘面亮云同量级 ⇒ 肉眼能认出这是一圈大气）。
const float PS_LIMB_GLOW_SHELL = 1.0500;
const float PS_LIMB_GLOW_SOFTNESS = 1.60;
const float PS_LIMB_GLOW_GAIN = 0.90;

/**
 * 射线从大气壳里穿过时投向观察者的散射光。
 *
 * @param rayBody 单位视线（天体固定系）
 * @param camBody 眼睛相对球心的位置（米，天体固定系）
 * @param radiusM 天体半径（米）
 * @param sunDir 指向主星的方向（天体固定系，单位）
 * @param hazeTint 大气配色（气候档的昼天顶色，与临边雾同一个来源）
 * @return 需要**加到**天空色上的散射光（线性）；0 表示这条视线没穿过大气壳
 */
vec3 psOrbitLimbGlow(vec3 rayBody, vec3 camBody, float radiusM, vec3 sunDir, vec3 hazeTint)
{
    // 视线到球心的最近点：closest <= R 说明打到了球面，交给地表分支，这里不重复加光。
    vec3 reach = camBody - rayBody * dot(camBody, rayBody);
    float closest = length(reach);
    float shellTop = radiusM * PS_LIMB_GLOW_SHELL;
    if (closest >= shellTop || closest <= radiusM) return vec3(0.0);
    // u = 0 贴着剪影、1 = 壳顶。剖面 (1−u)²·exp(−u·softness)：贴边最亮、向外平滑衰减。
    // 不用 `弦长 / 标高` 那种除法：它在中段会饱和成一条**硬白线**，去掉除法才有渐变。
    float u = (closest - radiusM) / max(shellTop - radiusM, 1.0);
    float profile = (1.0 - u) * (1.0 - u) * exp(-u * PS_LIMB_GLOW_SOFTNESS);
    // 切点当地法线的太阳高度：夜面那一段不发光，晨昏那一段偏暖（与临边雾同一套口径）。
    float sunAlt = dot(normalize(reach), sunDir);
    float daylight = smoothstep(-0.25, 0.30, sunAlt);
    float sunset = daylight * (1.0 - smoothstep(PS_LIMB_SUNSET_START, PS_LIMB_SUNSET_FULL, sunAlt));
    vec3 tint = hazeTint / max(max(hazeTint.r, max(hazeTint.g, hazeTint.b)), 1e-3);
    vec3 scattered = mix(tint, tint * PS_LIMB_SUNSET_TINT, sunset);
    return scattered * (profile * PS_LIMB_GLOW_GAIN * daylight);
}

// ─── 云层：同心球壳 + 频带 + 云团颗粒（lite 版，与 `planetSurface.glsl` 同构）──
//
// 与真机版的差别只有两处：噪声核是 32 位（`psFbm2` / `psHash01`，便宜版）与
// 层数固定 2（`psFbm2` 本来就只有 2 层）。几何、频带、权重、阈值**必须完全一致**，
// 否则 T2 在模拟器（lite）与真机（full）上会看到两套云。
const float PS_CLOUD_SHELL_GAP_MIN_PX = 2.0;   // 补层（2 km / 9 km）开始出现：与主层的视差
const float PS_CLOUD_SHELL_GAP_FULL_PX = 6.0;  // 补层满权重处（像素）
const float PS_CLOUD_SHADOW_STRENGTH = 0.34;   // 云影压暗地表的比例
// 2026-11-28 起云影走太阳方向光程（与真机版同一式），不再乘 0.80 的云量系数。

// ─── 体积云（与真机版同名同值，只有步数不同） ────────────────────────────
// 步数少一半（8 / 2）、自阴影少一步：模拟器版必须保住帧率，浓淡差由
// `CloudFieldVolumeTest` 断言（5 / 8 / 16 步的不透明度差 < 0.12）。
//
// 云带的**上下沿与垂直剖面尺度**不再是常量：它们由端口 `cloudDeck` /
// `cloudDeckEdge` 每颗天体写一次（V1，2026-11-27）——
// `cloudDeck` = (下沿米, 上沿米, 高斯半宽米)、`cloudDeckEdge` = (带边软起落米, 塔顶软边米)。
// 地球档 (2000, 13000, 1200) / (600, 800) 与下面四个 `PS_CLOUD_VOLUME_*` 常量逐值相同，
// 所以地球画面不变；火星 15–25 km、金星 45–70 km 由 `CloudDeck.of(profile)` 给出。
// 这四个常量保留成**地球档镜像值**：它们不再参与计算，但 `CloudFieldParityTest`
// 逐值锁它们（与 `CloudField.VOLUME_*` 的对照基准）。
const float PS_CLOUD_VOLUME_BASE_M = 2000.0;
const float PS_CLOUD_VOLUME_TOP_M = 13000.0;
const float PS_CLOUD_VOLUME_LOBE_HALF_WIDTH_M = 1200.0;
const float PS_CLOUD_VOLUME_EDGE_RAMP_M = 600.0;
const float PS_CLOUD_EXTINCTION_PER_M = 0.0005;
const float PS_CLOUD_MARCH_MAX_LENGTH_M = 120000.0;
const float PS_CLOUD_LIGHT_STEP_M = 1200.0;
const float PS_CLOUD_MAX_STEP_ALPHA = 0.35;
const float PS_CLOUD_MIN_TRANSMITTANCE = 0.01;
// 旧式受光 `(0.30 + 0.70·T) · mix(0.45, 1.0, facing)` 已于 V1（2026-11-27）换成
// `psCloudLight`（多散射 + 高度环境光 + 归一化相位）。这个常量不再参与计算，
// 保留只为与 `GpuCloudMarch.CLOUD_BASE_BRIGHTNESS` 的镜像锁（`CloudFieldParityTest`）。
const float PS_CLOUD_BASE_BRIGHTNESS = 0.45;
const int PS_CLOUD_MARCH_STEPS = 8;    // = `GpuCloudMarch.STEPS_LITE`

// ─── 云顶起伏（T10，2026-12-05）：假法线明暗 ─────────────────────────────
// 正视轨道下云的顶面是一整片同亮度的白（密度在云顶变化很慢，受光项跟着变化很慢），
// 眼睛读不到起伏就只能读成"糊"。这里用密度沿**太阳切向**的两点差造一个假法线，
// 只取倾斜在太阳方向上的投影 ⇒ 平地严格为 0，不改变整体亮度。
// 六个常量与 `CloudField.TOP_SHADE_*` 逐值相同（`CloudFieldParityTest` 锁）。
//
// 0.12：密度和的下限（压噪声）。两边都是薄云丝时比值会被噪声主导 ⇒ 白云边缘一圈黑白点。
const float PS_CLOUD_TOP_SHADE_CONTRAST_EPS = 0.12;
// 0.55：明暗幅度上限，再大白云会读成脏点（不是起伏）；乘子夹在 [1−0.55, 1+0.55]。
const float PS_CLOUD_TOP_SHADE_GAIN = 0.55;
// 0.55：只给"还没被自己挡住"的那几层加（≈ 前 1–3 个不透明步长），云内部深处不叠。
const float PS_CLOUD_TOP_SHADE_GATE = 0.55;
// 2 个像素足迹的采样偏移 = 带限；比一个像素细的起伏看不见，只会闪。309 km 视距下 ≈ 9 km。
const float PS_CLOUD_TOP_SHADE_OFFSET_FOOTPRINTS = 2.0;
// 贴地时足迹很小，太小的偏移会把噪声当起伏。
const float PS_CLOUD_TOP_SHADE_MIN_OFFSET_M = 120.0;
// 平地受光余弦下限：不设时晨昏线附近一点点坡度就烧成黑白条纹。
const float PS_CLOUD_TOP_SHADE_MIN_SUN_NORMAL = 0.25;

/**
 * 天空射线也积分云层的高度上限（米）：与真机版同值，理由见 `planetSurface.glsl` 同名常量。
 */
const float PS_SKY_CLOUD_MAX_ALTITUDE_M = 60000.0;
const int PS_CLOUD_LIGHT_STEPS = 2;    // = `GpuCloudMarch.LIGHT_STEPS_LITE`
// 昼夜因子：与 `AtmosphereSky.SUN_UP_LOW / SUN_UP_FULL` 同值（云与天空同一时刻亮起来）。
const float PS_CLOUD_DAY_LOW = -0.18;
const float PS_CLOUD_DAY_FULL = 0.10;
// 包络频率 / 软边 / 域扭曲 / 中层侵蚀：与真机版逐字一致（单测锁这些常量）。
// 6.0 ≈ 1 060 km 一格（云系尺度）；2026-12-05 从 2.35（≈2 715 km）改过来，依据是
// **轨道视角的悬崖实测**：2 715 km 比整片盘面（12° 半角 ≈ 2 400 km）还大，盘面里只有
// 一个包络值，`cloud coverage 0.0–0.5` 与 `0.6–1.0` 两组帧逐像素相同（云像素占比
// 1.7% → 81.8%）。1 060 km 让盘面容下约 2.3 格，配合 6 层倍频（1 060 → 33 km）才有云系形态。
// 更旧的 22（≈290 km）是另一头的问题：没有更大的尺度托底，云像"撒了一把白斑"。
const float PS_CLOUD_ENVELOPE_SCALE = 6.0;
const int PS_CLOUD_ENVELOPE_OCTAVES = 6;        // 包络倍频层数（1 060 → 33 km）
const float PS_CLOUD_ENVELOPE_GAIN = 0.58;      // 每层振幅衰减（0.5 时第 3 层起就看不出结构）
const float PS_CLOUD_ENVELOPE_OCTAVE_OFFSET = 17.13; // 每层坐标偏移（避免三轴对齐）
const float PS_CLOUD_WARP_STRENGTH = 0.6;       // 域扭曲强度（基础格比例）
const int PS_CLOUD_WARP_OCTAVES = 2;            // 位移场层数（lite 的 psFbm2 正好 2 层）
const float PS_CLOUD_EDGE_SOFTNESS = 0.06;      // ≈ 包络场（6 层，σ≈0.15）的 0.4σ
const float PS_CLOUD_EROSION_MIN = 0.30;       // 中层只压不抬：能压出晴空
const float PS_CLOUD_EROSION_GAIN = 0.70;      // 范围 0.30–1.00（旧 0.55–1.10 会把对比度抵回去）
const float PS_CLOUD_EROSION_NOISE_LOW = 0.30;
const float PS_CLOUD_EROSION_NOISE_HIGH = 0.80;
/** 实心云核：足迹从 800 m 起抬、4 000 m 满档（与 `CloudField.CORE_FILL_RAMP_*` 同值）。 */
const float PS_CLOUD_CORE_FILL_NEAR_M = 800.0;
const float PS_CLOUD_CORE_FILL_FULL_M = 4000.0;
const float PS_CLOUD_BAND_PRESENCE_MIN_PX = 1.5;   // 频带出现门槛（像素）
const float PS_CLOUD_BAND_PRESENCE_FULL_PX = 4.0;  // 频带满权重处（像素）
const float PS_CLOUD_BAND_PARTICLE_FADE_PX = 24.0; // 颗粒量化开始退场（像素）
const float PS_CLOUD_BAND_PARTICLE_GONE_PX = 56.0; // 颗粒量化完全退场（像素）
const float PS_CLOUD_PUFF_NOISE_LOW = 0.27;         // 云团遮罩噪声低阈值（0–1，跨格连续）
const float PS_CLOUD_PUFF_NOISE_HIGH = 0.47;       // 云团遮罩噪声高阈值（0–1）
const float PS_CLOUD_CLEAR_MAX = 0.98;             // 晴空阈值上限
// ─── 成片与风蚀（2026-12-05，T11；与 `CloudField` 同名常量逐值相同）────────────
// 旧行为把 6 层倍频一起过阈值，最细那层（≈33 km ≈ 7 px）也在决定"这段是不是云" ⇒
// 画面读成"一堆 7 像素的小块叠加"。现在只有前 3 层（1 060 / 530 / 265 km）决定云的存在，
// 后 3 层只调制浓淡（下限 PS_CLOUD_DETAIL_FLOOR），于是云系是**成片**的。
// 2026-12-05 晚间：一度改成 4 层（+132 km），体积云在 8 步粗采样下变成浓淡台阶，
// 负责人判"更差" ⇒ 已回退到 3 层，与软边 0.12 成对，不要单独调整其中一个。
const int PS_CLOUD_ENVELOPE_PRESENCE_OCTAVES = 3;
const float PS_CLOUD_PRESENCE_EDGE_SOFTNESS = 0.12; // 只剩 3 层时软边要更宽，否则边界像剪纸
const float PS_CLOUD_DETAIL_FLOOR = 0.50;           // 细结构只能压到 50% 浓淡，不能压空
const float PS_CLOUD_DETAIL_LOW = 0.30;             // 细结构映射低阈值
const float PS_CLOUD_DETAIL_HIGH = 0.55;            // 细结构映射高阈值
const float PS_CLOUD_DETAIL_MEAN_SHARE = 0.5;       // 细结构均值（给不能表达细节的路径折算云量）
// 风切位移（方向单位；0.02 ≈ 127 km）：沿东向推开采样方向 ⇒ 云被拉成丝、边缘有撕口。
// 2026-12-05 晚间：一度提到 0.045（≈287 km），体积云被抹成糊状条带 ⇒ 已回退到 0.02。
const float PS_CLOUD_WIND_SHEAR_DIRECTION_UNITS = 0.02;
const float PS_CLOUD_PUFF_ERODE_MIN = 0.25;         // 云团之间保留 25% 底色（不再断成珠子）
// 云的纬度带（与 `CloudLatitudeBands` 同值）：六倍角 / 二倍角振幅与增益安全夹。
const float PS_CLOUD_LATITUDE_SIXFOLD = 0.20;
const float PS_CLOUD_LATITUDE_TWOFOLD = -0.08;
const float PS_CLOUD_LATITUDE_GAIN_MIN = 0.60;
const float PS_CLOUD_LATITUDE_GAIN_MAX = 1.40;

// ─── W1 形状核（2026-11-27，与 `CloudField` 的 TOWER_* / WORLEY_* 同值）──────
// 方法出处：`github.com/jjcm/petalwake` `src/world/clouds.js`（MIT）的"反相 worley +
// 每格塔高"结构；常量按本项目云带重新标定（见 `CloudField` 各常量的注释）。
// 改这里必须同步 `CloudField`，`PlanetSurfaceCloudParityTest` 逐值锁。
/** 云塔高度噪声的格尺度（米）：一格 3.4 km。 */
const float PS_CLOUD_TOWER_CELL_M = 3400.0;
/** 塔高下限占云带厚度的比例：0.24 × (13−2) km + 2 km ≈ 4.6 km。 */
const float PS_CLOUD_TOWER_TOP_SHARE_MIN = 0.24;
// ─── 柱体与"按覆盖定塔高"（2026-12-05，T9；与 `CloudField` 的同名常量逐值相同）───
// 四层高斯在 2/6/9/13 km 各是一张厚 1.2 km 的薄片，带边软起落又把 2 km 与 13 km 两层
// 乘成 0 ⇒ 实际只剩 6 km 与 9 km 两片，中间密度仅约 8%。那条剖面画出来是"两块平云板"。
const float PS_CLOUD_BODY_BASE_RAMP_SHARE = 0.06;   // 柱体从云底起满的厚度比例
const float PS_CLOUD_BODY_TOP_START_SHARE = 0.62;   // 柱体开始上收的厚度比例
const float PS_CLOUD_BODY_SHARE = 0.0;             // 柱体中段密度（相对满密度）
const float PS_CLOUD_TOWER_CORE_LOW = 0.35;         // 形状值到这里以下是"薄边"
const float PS_CLOUD_TOWER_CORE_HIGH = 0.95;        // 形状值到这里长到满塔高
const float PS_CLOUD_TOWER_COVERAGE_MIX = 0.75;     // 塔高由这一列密度决定的比例
/** 反相 worley 在云团遮罩里的权重（0 = 旧的值噪声，1 = 纯 worley）。 */
const float PS_CLOUD_WORLEY_WEIGHT = 0.32;
/** worley 遮罩的下 / 上阈值：与值噪声那对不同（两者分布均值不同）。 */
const float PS_CLOUD_WORLEY_LOW = 0.16;
const float PS_CLOUD_WORLEY_HIGH = 0.58;

// ─── W2 受光模型（与 `CloudField.cloudLight` 逐项一致）──────────────────────
// 旧式 `0.30 + 0.70·T` 只有一个透射项：厚云顶压到 0.62、云底一律 0.30 的灰。
// 现在拆成多散射（厚处下限）+ 高度环境光（底蓝紫、顶亮白）+ 归一化相位（银边）。
/** 多散射下限：厚处按 `0.62 × T^0.22` 衰减，而不是直接归零。 */
const float PS_CLOUD_MULTI_SCATTER_FLOOR = 0.62;
/** 多散射衰减指数。 */
const float PS_CLOUD_MULTI_SCATTER_DECAY = 0.22;
/** 前向 / 后向 HG 的 g。 */
const float PS_CLOUD_HG_G_FORWARD = 0.80;
const float PS_CLOUD_HG_G_BACK = -0.30;
/** 三叶相位的基准与两叶权重。 */
const float PS_CLOUD_PHASE_BASE = 0.74;
const float PS_CLOUD_PHASE_FORWARD = 2.30;
const float PS_CLOUD_PHASE_BACK = 0.50;
/** 相位归一化基准（mu = 0 处的相位值）：我们输出线性色、无 bloom，必须归一到 1 附近。 */
const float PS_CLOUD_PHASE_REFERENCE = 0.79;
/** 相位夹取区间：上限 1.35 而不是 Petalwake 的 9（没有后处理兜底）。 */
const float PS_CLOUD_PHASE_MIN = 0.75;
const float PS_CLOUD_PHASE_MAX = 1.35;
/** 环境光：云底 / 云顶相对亮度，以及云底的蓝通道偏置。 */
const float PS_CLOUD_AMBIENT_BOTTOM = 0.55;
const float PS_CLOUD_AMBIENT_TOP = 1.00;
const float PS_CLOUD_AMBIENT_BLUE_BIAS = 0.18;
/** 太阳项 / 环境项在最终系数里的份额（相加为 1）。 */
const float PS_CLOUD_LIGHT_SUN_SHARE = 0.62;
const float PS_CLOUD_LIGHT_AMB_SHARE = 0.38;

// ─── W7 天空光学（与 `SkyOptics` 同值）────────────────────────────────────
/** 全阴时天空的最大压暗比例（只算天空 / 环境光那一半）。 */
const float PS_SKY_OVERCAST_DIMMING = 0.26;
/** 全阴时的最大去饱和混比。 */
const float PS_SKY_OVERCAST_GRAY_MIX = 0.38;
/** 云量 → 压暗指数的幂：云越满，边际效果越陡。 */
const float PS_SKY_OVERCAST_DIMMING_EXPONENT = 1.4;
/** 多次散射补偿的最大增益（1 之上再加多少）。 */
const float PS_SKY_MULTIPLE_SCATTER_GAIN = 0.12;
/** 最小仰角正弦（约 1.7°）与 airMass 上限（33 ≈ 87.7°）：平面平行大气的常用夹取。 */
const float PS_SKY_OZONE_MIN_SIN = 0.03;
const float PS_SKY_OZONE_MAX_AIR_MASS = 33.0;

/**
 * 四层云壳在地球云带内的相对位置：`0 / 4/11 / 7/11 / 1`（`CloudDeck.SHELL_SHARES`）。
 *
 * 换天体时只换上下沿、保留这四个相对位置（地球档反解出来的比例），
 * 于是地球 2 / 6 / 9 / 13 km 逐值不变。
 */
float psCloudShellShare(int shell)
{
    if (shell == 0) return 0.0;
    if (shell == 1) return 4.0 / 11.0;
    if (shell == 2) return 7.0 / 11.0;
    return 1.0;
}

/** 壳高度（米，相对平均半径）：`下沿 + 份额 × 厚度`（`CloudDeck.altitudesM`）。 */
float psCloudShellAltitude(vec3 deck, int shell)
{
    return deck.x + psCloudShellShare(shell) * max(deck.y - deck.x, 0.0);
}

// 各壳不透明度上限 / 背光亮度 / 云量系数：与真机版同名同值。
float psCloudShellAlpha(int shell)
{
    if (shell == 0) return 0.42;
    if (shell == 1) return 0.92;
    if (shell == 2) return 0.62;
    return 0.34;
}

float psCloudShellBright(int shell)
{
    if (shell == 0) return 0.48;
    if (shell == 1) return 0.55;
    if (shell == 2) return 0.68;
    return 0.78;
}

float psCloudShellCoverage(int shell, float coverage)
{
    if (shell == 0) return coverage * 0.80;
    if (shell == 1) return coverage;
    if (shell == 2) return coverage * 0.65;
    return coverage * 0.55;
}

// 细带频率：下标 0..2 对应 850 / 8500 / 85000。
float psCloudFineBandScale(int band)
{
    if (band == 0) return 850.0;
    if (band == 1) return 8500.0;
    return 85000.0;
}

/**
 * 视线与一张云壳的最近交点（解 |camBody + t·rayBody|² = r²）。
 *
 * @return 交点距离 t（米）；< 0 = 没打到这张壳，或眼睛在壳内
 */
float psCloudShellHit(vec3 camBody, vec3 rayBody, float shellRadiusM)
{
    float b = dot(camBody, rayBody);
    float c = dot(camBody, camBody) - shellRadiusM * shellRadiusM;
    float discriminant = b * b - c;
    if (discriminant <= 0.0) return -1.0;
    float t = -b - sqrt(discriminant);
    return (t > 0.0) ? t : -1.0;
}

/** 一格在屏上几个像素（`CloudField.cellPixels` 同一条公式）。 */
float psCloudCellPixels(float bandScale, float radiusM, float footprintM)
{
    if (bandScale <= 0.0 || radiusM <= 0.0 || footprintM <= 0.0) return 0.0;
    return radiusM / (bandScale * footprintM);
}

/** 频带出现权重：1.5 像素以下不画，4 像素以上全权重。 */
float psCloudPresence(float cellPx)
{
    return smoothstep(PS_CLOUD_BAND_PRESENCE_MIN_PX, PS_CLOUD_BAND_PRESENCE_FULL_PX, cellPx);
}

/** 频带颗粒量化权重：3 像素以下满权重，24 像素起退，56 像素以外退成连续云体。 */
float psCloudParticle(float cellPx)
{
    return psCloudPresence(cellPx) *
        (1.0 - smoothstep(PS_CLOUD_BAND_PARTICLE_FADE_PX, PS_CLOUD_BAND_PARTICLE_GONE_PX, cellPx));
}

/** 实心云核权重：近景 0（保留体积浓淡），轨道 1（云顶不封顶 ⇒ 实心亮核）。
 *
 * 与 `CloudField.coreFill` 逐字同构（`CloudFieldParityTest` 锁常量）。
 */
float psCloudCoreFill(float footprintM)
{
    if (!(footprintM > PS_CLOUD_CORE_FILL_NEAR_M)) return 0.0;
    float t = clamp((footprintM - PS_CLOUD_CORE_FILL_NEAR_M) /
        (PS_CLOUD_CORE_FILL_FULL_M - PS_CLOUD_CORE_FILL_NEAR_M), 0.0, 1.0);
    return t * t * (3.0 - 2.0 * t);
}

/** 包络的域扭曲位移（基础格单位）：三轴各一次 fBm，减去 0.5 后乘 2×强度。
 *
 * 与真机版 `psCloudWarp` 同构，只有噪声核不同（这里是 32 位便宜版 `psFbm2`）。
 * 每轴带自己的常数偏移（11.3 / 27.1 / 41.9），否则三个分量相同 = 整体平移，揉不出旋涡。
 */
vec3 psCloudWarp(vec3 base, uint seed)
{
    vec3 offset = vec3(
        psFbm2(base + vec3(11.3, 0.0, 0.0), seed) - 0.5,
        psFbm2(base + vec3(0.0, 27.1, 0.0), seed) - 0.5,
        psFbm2(base + vec3(0.0, 0.0, 41.9), seed) - 0.5);
    return offset * (2.0 * PS_CLOUD_WARP_STRENGTH);
}

/** 包络场的**两个分量**：`Presence`（有没有云）与 `细结构`（浓淡）。
 *
 * 多层倍频，逐层按像素宽度淡入（`CloudField.envelopeFields` 的同源实现）。
 * 淡出用加权归一：某层权重退到 0 时它从分子分母同时退出 ⇒ 场的均值（0.5）不变，
 * "细节消失"不会变成"云量变多"。
 *
 * ## 为什么要切分（2026-12-05 实测）
 * 6 层倍频一起过阈值时，最细一层（≈33 km ≈ 7 px）也在决定"这一段是不是云"，
 * 轨道正视读成"一堆小块叠加"。只用前 `PS_CLOUD_ENVELOPE_PRESENCE_OCTAVES` 层
 * 决定存在，其余层只调制浓淡（下限 `PS_CLOUD_DETAIL_FLOOR`）⇒ 云系成片。
 *
 * @param warped 已加上域扭曲位移的采样坐标（基础格空间）
 * @param footprintM 一个像素覆盖的地表米数（米）；`<= 0` = 全部层满权重
 * @param detail 输出：细结构包络值（0–1，均值 0.5；不可见时回 0.5）
 * @return Presence 包络值（0–1，均值 0.5）
 */
float psCloudEnvelopeSplit(vec3 warped, float radiusM, float footprintM, uint seed, out float detail)
{
    float presenceSum = 0.0;
    float presenceWeightSum = 0.0;
    float detailSum = 0.0;
    float detailWeightSum = 0.0;
    float amplitude = 1.0;
    float scale = 1.0;
    for (int octave = 0; octave < PS_CLOUD_ENVELOPE_OCTAVES; octave++)
    {
        float weight = 1.0;
        if (footprintM > 0.0)
        {
            weight = psCloudPresence(
                psCloudCellPixels(PS_CLOUD_ENVELOPE_SCALE * scale, radiusM, footprintM));
        }
        if (weight > 0.0)
        {
            float offset = float(octave) * PS_CLOUD_ENVELOPE_OCTAVE_OFFSET;
            float sampleValue = psValueNoise(warped * scale + vec3(offset), seed);
            if (octave < PS_CLOUD_ENVELOPE_PRESENCE_OCTAVES)
            {
                presenceSum += weight * amplitude * sampleValue;
                presenceWeightSum += weight * amplitude;
            }
            else
            {
                detailSum += weight * amplitude * sampleValue;
                detailWeightSum += weight * amplitude;
            }
        }
        amplitude *= PS_CLOUD_ENVELOPE_GAIN;
        scale *= 2.0;
    }
    detail = (detailWeightSum <= 0.0) ? 0.5 : detailSum / detailWeightSum;
    return (presenceWeightSum <= 0.0) ? 0.5 : presenceSum / presenceWeightSum;
}

/** 只要 Presence 的便捷入口（取证档 12 与 T1 代理用量）：细结构丢掉。 */
float psCloudEnvelope(vec3 warped, float radiusM, float footprintM, uint seed)
{
    float detail;
    return psCloudEnvelopeSplit(warped, radiusM, footprintM, seed, detail);
}

/**
 * 细结构折算成浓淡乘子（与 `CloudField.Sampler.sheetDetailFactor` 逐行镜像）。
 *
 * 这是"成片"的关键：细结构只能在 `[PS_CLOUD_DETAIL_FLOOR, 1]` 之间调制，
 * 永远不能把云压成 0，否则云系内部会被打出许多小孔（远看就是"小块叠加"）。
 */
float psCloudSheetDetailFactor(float detail)
{
    float share = smoothstep(PS_CLOUD_DETAIL_LOW, PS_CLOUD_DETAIL_HIGH, detail);
    return PS_CLOUD_DETAIL_FLOOR + (1.0 - PS_CLOUD_DETAIL_FLOOR) * share;
}

/**
 * 风切位移（与 `CloudField.Sampler.windShearDisplacement` 逐行镜像）。
 *
 * 东向切向取自自转轴（天体坐标系的 Y）：`east = normalize(Y × dir)`；极点处长度趋 0，
 * 返回零位移（归一化到零长度会得到 NaN，云会变成一片黑）。
 */
vec3 psCloudWindShear(vec3 dir, float shearUnits)
{
    vec3 east = vec3(dir.z, 0.0, -dir.x);   // = Y × dir
    float eastLength = length(east);
    if (eastLength <= 1.0e-9) return vec3(0.0);
    return east * (shearUnits / eastLength);
}

/**
 * 反相 worley（cellular）遮罩：0 = 格边（凹槽），1 = 团心（凸起）。
 *
 * 为什么需要它：值噪声的等值面在 2–3 个倍频之后仍是"云絮"，没有明确的团边界；
 * 反相 worley 的等值面天然是球状凸起 —— 人眼读成"积云"的正是这个形状。
 *
 * 方法出处：Steven Worley, *A Cellular Texture Basis Function*, SIGGRAPH 1996
 * （公开文献，按 `algorithm-provenance.mdc` 第 1 档就地实现）。
 * 与 `CloudField.Sampler.worleyMask` 同一条公式：3×3×3 邻域里取最近特征点的距离，
 * 返回 `1 − sqrt(最近距离²)`。**晶格哈希不同源**（这边是 32 位混洗），
 * 所以同一坐标的云团位置与 CPU 不逐位相同 —— 这是 KB 06 §4.0.2 的平台差异，
 * 不构成"两套云"（形状统计与阈值一致）。
 *
 * @param samplePoint 已乘频率的采样坐标（格单位）
 * @param seed 该壳的噪声种子
 */
float psCloudWorley(vec3 samplePoint, uint seed)
{
    vec3 base = floor(samplePoint);
    ivec3 cell = ivec3(base);
    vec3 fractional = samplePoint - base;
    float nearest = 1e9;
    for (int offsetZ = -1; offsetZ <= 1; offsetZ++)
    {
        for (int offsetY = -1; offsetY <= 1; offsetY++)
        {
            for (int offsetX = -1; offsetX <= 1; offsetX++)
            {
                ivec3 neighbor = cell + ivec3(offsetX, offsetY, offsetZ);
                // 一次哈希取三个 8 位分量当特征点抖动：比三次哈希便宜 2/3，
                // 相关性对"团块形状"足够低（云团内仍是单峰）。
                uint h = psHashU32(neighbor, seed);
                vec3 jitter = vec3(
                    float(h & 0xFFu),
                    float((h >> 8) & 0xFFu),
                    float((h >> 16) & 0xFFu)) / 255.0;
                vec3 delta = vec3(float(offsetX), float(offsetY), float(offsetZ)) + jitter - fractional;
                nearest = min(nearest, dot(delta, delta));
            }
        }
    }
    return clamp(1.0 - sqrt(nearest), 0.0, 1.0);
}

/** 云团遮罩：**跨格连续**的三维值噪声阈值场（与真机版 `psCloudPuff` 同源同值）。
 *
 * 旧实现"每格一个圆团、半径 0.60–0.95 > 半格 0.5"在格界面上从 1 硬跳到 0，
 * 云的轮廓变成被立方格裁掉的直线段（BUG-0156 根因 A）。值噪声跨格插值 ⇒ 处处连续。
 *
 * W1（2026-11-27）：与 `CloudField.Sampler.puffMask` 同一条混合 —— 值噪声保证云系的
 * 低频走向，反相 worley 只把云块内部改成圆润凸起，权重 `PS_CLOUD_WORLEY_WEIGHT = 0.32`。
 * 两者用**不同的阈值**：反相 worley 的分布均值比值噪声低（格边多、团心少）。
 */
float psCloudPuff(vec3 direction, float scale, uint shellSeed)
{
    vec3 samplePoint = direction * scale;
    float valueMask =
        smoothstep(PS_CLOUD_PUFF_NOISE_LOW, PS_CLOUD_PUFF_NOISE_HIGH, psValueNoise(samplePoint, shellSeed));
    float worleyMask =
        smoothstep(PS_CLOUD_WORLEY_LOW, PS_CLOUD_WORLEY_HIGH, psCloudWorley(samplePoint, shellSeed ^ 0x51ED270Bu));
    return mix(valueMask, worleyMask, PS_CLOUD_WORLEY_WEIGHT);
}

/**
 * 这一格的云塔顶占云带厚度的比例（`CloudField.Sampler.towerTopShare`，W1）。
 *
 * 纯函数：同一 `(天体, 方向)` 在 T1 / T2 / T3 上得到同一个塔高，换带时云的起伏不重洗。
 * 没有它，四层壳各自是常数高度，同一片云看起来像一块等厚的板。
 *
 * @param direction 单位方向（天体坐标系）
 * @param radiusM 天体半径（米）：把 3.4 km 换成"一格多少弧度"
 */
float psCloudTowerTopShare(vec3 direction, float radiusM, uint towerSeed)
{
    if (radiusM <= 0.0) return 1.0;
    float scale = radiusM / PS_CLOUD_TOWER_CELL_M;
    // 变量名不能叫 `sample`：它是 GLSL ES 的保留字，物化编译会报 "Reserved word"
    // （2026-11-27 实测：材质被静默跳过、bundle 里没有 materialinstance，见 BUG-0124）。
    float towerNoise = psValueNoise(direction * scale, towerSeed);
    return mix(PS_CLOUD_TOWER_TOP_SHARE_MIN, 1.0, towerNoise);
}

/** 云的**纬度带**增益（与真机版 `psCloudLatitudeGain` / `CloudLatitudeBands.coverageGain` 同构）。 */
float psCloudLatitudeGain(float directionY)
{
    float y = clamp(directionY, -1.0, 1.0);
    float y2 = y * y;
    float y4 = y2 * y2;
    float sixfold = 1.0 - 18.0 * y2 + 48.0 * y4 - 32.0 * y4 * y2;
    float twofold = 1.0 - 2.0 * y2;
    return clamp(
        1.0 + PS_CLOUD_LATITUDE_SIXFOLD * sixfold + PS_CLOUD_LATITUDE_TWOFOLD * twofold,
        PS_CLOUD_LATITUDE_GAIN_MIN,
        PS_CLOUD_LATITUDE_GAIN_MAX);
}

/** 与 [psCloudDensity] 同一条公式，位移场由调用方给（体积步进每像素只算一次）。 */
float psCloudDensityWarped(
    vec3 direction,
    vec3 warp,
    float radiusM,
    float footprintM,
    float coverage,
    uint shellSeed)
{
    // 云量 → 晴空阈值的取反必须在着色器里做一次：直接当阈值会让火星反成全云。
    // 云量再按纬度分区（赤道辐合带 / 副热带干旱 / 中纬风暴带），与真机版同一条。
    float threshold = clamp(1.0 - coverage * psCloudLatitudeGain(direction.y), 0.0, PS_CLOUD_CLEAR_MAX);

    // 中层噪声（85 档）：先算，因为它同时决定风切位移（见下）。
    float clusterWeight = psCloudPresence(psCloudCellPixels(85.0, radiusM, footprintM));
    float cluster = (clusterWeight > 0.0) ? psFbm2(direction * 85.0, shellSeed) : 0.5;

    // 风切：把包络的采样方向沿东向推开，幅度由中层噪声决定 ⇒ 云被剪成沿东向拉长的丝。
    // 幅度乘 `clusterWeight`：这一档在屏上看不清时自动退化成各向同性（位移连续收到 0，不是硬切）。
    vec3 sheared = direction;
    if (clusterWeight > 0.0)
    {
        float shearUnits = PS_CLOUD_WIND_SHEAR_DIRECTION_UNITS * clusterWeight * (cluster * 2.0 - 1.0);
        sheared = direction + psCloudWindShear(normalize(direction), shearUnits);
    }

    float detail;
    float presence = psCloudEnvelopeSplit(
        sheared * PS_CLOUD_ENVELOPE_SCALE + warp, radiusM, footprintM, shellSeed, detail);
    float density = smoothstep(threshold, threshold + PS_CLOUD_PRESENCE_EDGE_SOFTNESS, presence);
    if (density <= 0.0) return 0.0;
    // 细结构只调制浓淡（下限 PS_CLOUD_DETAIL_FLOOR），不允许把云压空 —— 这是"成片"的关键。
    density *= psCloudSheetDetailFactor(detail);

    if (clusterWeight > 0.0)
    {
        float erosion = PS_CLOUD_EROSION_MIN +
            PS_CLOUD_EROSION_GAIN * smoothstep(PS_CLOUD_EROSION_NOISE_LOW, PS_CLOUD_EROSION_NOISE_HIGH, cluster);
        // 侵蚀只削"边"，不封顶"云顶"：κ + (1−κ)·density·fill。fill=0（近景）逐位等于旧式。
        // 与 `CloudField.shapeDensity` 逐字同构（`CloudFieldParityTest` 锁）。
        float blend = 1.0 + (erosion - 1.0) * clusterWeight;
        density *= blend + (1.0 - blend) * density * psCloudCoreFill(footprintM);
    }

    for (int band = 0; band < 3; band++)
    {
        float scale = psCloudFineBandScale(band);
        float weight = psCloudParticle(psCloudCellPixels(scale, radiusM, footprintM));
        if (weight <= 0.0) continue;
        float puff = psCloudPuff(direction, scale, shellSeed);
        // 遮罩**不再直接相乘**（旧行为把云切成彼此断开的珠子，近距离就是"小块叠加"）：
        // 云团之间保留 PS_CLOUD_PUFF_ERODE_MIN 的底色，成为成片云体上的凸起。
        float puffDepth = PS_CLOUD_PUFF_ERODE_MIN + (1.0 - PS_CLOUD_PUFF_ERODE_MIN) * puff;
        density *= 1.0 + (puffDepth - 1.0) * weight;
    }
    return clamp(density, 0.0, 1.0);
}

/**
 * 一张云壳在某方向上的覆盖度（0 = 晴，1 = 满云）：包络 → 中层 → 细带云团。
 *
 * 必须定义在 [psCloudDensityWarped] **之后**：GLSL 没有隐式前向声明，
 * 先调用后定义会报 `no matching overloaded function found`，
 * 而 `spatialbundle pack` 会把这条错误吞掉、只把材质从 bundle 里删掉（BUG-0124）。
 *
 * 自己算一次域扭曲再走 [psCloudDensityWarped]：壳路径与取证档每条视线只采一次，
 * 体积步进那条路径改用「每像素算一次、传进去」的版本（见 `psApplyCloudDecks`）。
 */
float psCloudDensity(vec3 direction, float radiusM, float footprintM, float coverage, uint shellSeed)
{
    vec3 warp = psCloudWarp(direction * PS_CLOUD_ENVELOPE_SCALE, shellSeed);
    return psCloudDensityWarped(direction, warp, radiusM, footprintM, coverage, shellSeed);
}

/** 补层权重：与最近主层（第 1 / 第 3 层）的高度差在屏上要够几个像素。 */
float psCloudShellWeight(int shell, float footprintM, vec3 deck)
{
    if (shell == 1 || shell == 3) return 1.0;
    if (footprintM <= 0.0) return 0.0;
    float nearestM = (shell == 0) ? psCloudShellAltitude(deck, 1) : psCloudShellAltitude(deck, 3);
    float gapPx = abs(nearestM - psCloudShellAltitude(deck, shell)) / footprintM;
    return smoothstep(PS_CLOUD_SHELL_GAP_MIN_PX, PS_CLOUD_SHELL_GAP_FULL_PX, gapPx);
}

/**
 * 体积云的垂直密度剖面（0–1）：四层高斯取最大值 + 带边软起落（与真机版同源）。
 *
 * @param deck 云带高度表（下沿 / 上沿 / 高斯半宽，米）
 * @param deckEdge 带边软起落与塔顶软边（米）
 */
float psCloudVerticalProfile(float altitudeM, vec3 deck, vec2 deckEdge)
{
    if (altitudeM <= deck.x || altitudeM >= deck.y) return 0.0;
    float peak = 0.0;
    for (int shell = 0; shell < 4; shell++)
    {
        float normalized = (altitudeM - psCloudShellAltitude(deck, shell)) / max(deck.z, 1.0);
        if (abs(normalized) > 3.5) continue;
        peak = max(peak, psCloudShellAlpha(shell) * exp(-normalized * normalized));
    }
    // 带边软起落：不然下沿与上沿处的密度会从 0 直接跳到一个非零值。
    float ramp = smoothstep(deck.x, deck.x + deckEdge.x, altitudeM) *
        (1.0 - smoothstep(deck.y - deckEdge.x, deck.y, altitudeM));
    // 连续柱体（2026-12-05，T9，与 `CloudField.verticalProfile` 同一条）：
    // 四层高斯之间只有约 8% 的密度，画面读成"两张平云板"。柱体把整段云带撑起来
    // （中段 PS_CLOUD_BODY_SHARE），云顶在 BODY_TOP_START_SHARE 之后上收。
    // 取 `max` 而不是相加：相加会让 6 km 主层的峰值冲破 1.0（alpha 层次被削平）。
    float thicknessM = max(deck.y - deck.x, 1.0);
    float heightShare = clamp((altitudeM - deck.x) / thicknessM, 0.0, 1.0);
    float topTaper = 1.0 - smoothstep(PS_CLOUD_BODY_TOP_START_SHARE, 1.0, heightShare);
    float body = smoothstep(0.0, PS_CLOUD_BODY_BASE_RAMP_SHARE, heightShare) * topTaper * PS_CLOUD_BODY_SHARE;
    // 高斯峰值**不**乘顶收：13 km 那一层是卷云档（alpha 0.34），保留它云带顶才有
    // "积云上方还有一层薄云"的深度（`CloudDeckTest` 锁着"每层壳都有自己的密度峰"）。
    return clamp(max(peak, body) * ramp, 0.0, 1.0);
}

/** 体积云在一点上的密度：垂直剖面 × 形状场 × 云塔截断（采样坐标按 `(R + h) / R` 放大）。
 *
 * @param warp 该像素的域扭曲位移（每像素只算一次，由 `psApplyCloudDecks` 传入）
 * @param deck 云带高度表（下沿 / 上沿 / 高斯半宽，米）
 * @param deckEdge 带边软起落与塔顶软边（米）
 * @param towerSeed 塔高噪声种子（与体积场种子异或过，避免两者同相）
 */
float psCloudVolumeDensity(
    vec3 direction,
    float altitudeM,
    float radiusM,
    float footprintM,
    float coverage,
    vec3 warp,
    uint volumeSeed,
    vec3 deck,
    vec2 deckEdge,
    uint towerSeed)
{
    if (coverage <= 0.0 || radiusM <= 0.0) return 0.0;
    float profile = psCloudVerticalProfile(altitudeM, deck, deckEdge);
    if (profile <= 0.0) return 0.0;
    float radiusScale = (radiusM + altitudeM) / radiusM;
    float shape = psCloudDensityWarped(
        direction * radiusScale, warp, radiusM, footprintM, coverage, volumeSeed);
    if (!(shape > 0.0)) return 0.0;
    // 云塔（W1，与 `CloudField.Sampler.volumeDensity` 同一条）：这一格自己有一个
    // "能长多高"的上限，塔顶在 `deckEdge.y` 内收到 0。没有它，四层壳各自是常数高度，
    // 同一片云看起来像一块等厚的板。
    //
    // 2026-12-05（T9）：塔高改为**主要由这一列自己的形状决定** —— 密处成塔、稀处压扁。
    // 旧式只读独立的塔高噪声，"高"与"密"不相关，云读成"被随机刀切过的板"而不是积云。
    // 参考 `ZyFou/ProceduralPlanets` 的 `topH = mix(TopMin, 1, sat(cov·0.85 + …))`
    // 与 `leoawen/volumetric_cloud_atmosphere_scattering` 的
    // `localCloudHeight = max × pow(mapCoverage, curve)`。
    float coreTop = mix(
        PS_CLOUD_TOWER_TOP_SHARE_MIN,
        1.0,
        smoothstep(PS_CLOUD_TOWER_CORE_LOW, PS_CLOUD_TOWER_CORE_HIGH, shape));
    float towerTopShare = mix(
        psCloudTowerTopShare(direction, radiusM, towerSeed), coreTop, PS_CLOUD_TOWER_COVERAGE_MIX);
    float towerTopM = deck.x + max(deck.y - deck.x, 0.0) * towerTopShare;
    float towerCut = 1.0 - smoothstep(towerTopM - deckEdge.y, towerTopM, altitudeM);
    if (towerCut <= 0.0) return 0.0;
    return clamp(shape * profile * towerCut, 0.0, 1.0);
}

/** 视线在云带里的区间：`x` = 进入距离（米）、`y` = 离开距离（米）；`x < 0` = 不进云带。 */
vec2 psCloudSlabSpan(vec3 camBody, vec3 rayBody, float radiusM, vec3 deck)
{
    float topRadiusM = radiusM + deck.y;
    float bottomRadiusM = radiusM + deck.x;
    float camRadiusM = length(camBody);
    if (camRadiusM <= 0.0) return vec2(-1.0);

    float b = dot(camBody, rayBody);
    float cameraSquared = camRadiusM * camRadiusM;

    float discTop = b * b - (cameraSquared - topRadiusM * topRadiusM);
    if (discTop <= 0.0) return vec2(-1.0);
    float rootTop = sqrt(discTop);
    float nearTop = -b - rootTop;
    float farTop = -b + rootTop;

    float discBottom = b * b - (cameraSquared - bottomRadiusM * bottomRadiusM);
    bool bottomHit = discBottom > 0.0;
    float rootBottom = bottomHit ? sqrt(discBottom) : 0.0;
    float nearBottom = -b - rootBottom;
    float farBottom = -b + rootBottom;

    float enterM;
    float exitM;
    if (camRadiusM < bottomRadiusM)
    {
        if (!bottomHit) return vec2(-1.0);
        enterM = farBottom;
        exitM = farTop;
    }
    else if (camRadiusM < topRadiusM)
    {
        enterM = 0.0;
        exitM = max(bottomHit ? farBottom : 0.0, farTop);
    }
    else
    {
        if (!bottomHit) return vec2(-1.0);
        enterM = nearTop;
        exitM = nearBottom;
    }
    if (enterM < 0.0 || exitM <= enterM) return vec2(-1.0);

    // 地面遮挡（与 CPU 版 `GpuCloudMarch.slabSpan` 同一条防线）：
    // 贴地**向下**看时，底壳"远交点"在对跖点上空（≈ 2R 之外），
    // 不在这里截断就会把对跖点的云积分到脚下。只看视线正前方的地面交点。
    float discGround = b * b - (cameraSquared - radiusM * radiusM);
    if (discGround > 0.0)
    {
        float nearGround = -b - sqrt(discGround);
        if (nearGround > 0.0) exitM = min(exitM, nearGround);
    }
    if (exitM <= enterM) return vec2(-1.0);
    return vec2(enterM, exitM);
}

/**
 * Henyey–Greenstein 相位函数（归一化到 `1/(4π)` 口径，与 `CloudField.hgPhase` 同式）。
 */
float psCloudHgPhase(float mu, float g)
{
    float g2 = g * g;
    float denominator = 1.0 + g2 - 2.0 * g * clamp(mu, -1.0, 1.0);
    return (1.0 - g2) / (12.566 * pow(denominator, 1.5));
}

/**
 * 一段云样本的受光系数 rgb（`CloudField.cloudLight` 的逐行镜像，W2）。
 *
 * @param sunTransmittance 朝太阳方向的透射率（0 = 全挡，1 = 无遮挡）
 * @param altitudeShare 采样点在云带内的归一化高度（0 = 下沿，1 = 上沿）
 * @param sunDot 云点方向 · 太阳方向（−1 背光 / +1 正对）
 */
vec3 psCloudLight(float sunTransmittance, float altitudeShare, float sunDot)
{
    float transmission = clamp(sunTransmittance, 0.0, 1.0);
    // 多散射：厚处不是归零，而是按 0.22 倍的光学厚度继续衰减。
    float beer = max(transmission, PS_CLOUD_MULTI_SCATTER_FLOOR * pow(transmission, PS_CLOUD_MULTI_SCATTER_DECAY));
    float heightShare = clamp(altitudeShare, 0.0, 1.0);
    float phaseRaw = PS_CLOUD_PHASE_BASE +
        PS_CLOUD_PHASE_FORWARD * psCloudHgPhase(sunDot, PS_CLOUD_HG_G_FORWARD) +
        PS_CLOUD_PHASE_BACK * psCloudHgPhase(sunDot, PS_CLOUD_HG_G_BACK);
    float phase = clamp(phaseRaw / PS_CLOUD_PHASE_REFERENCE, PS_CLOUD_PHASE_MIN, PS_CLOUD_PHASE_MAX);
    // 峰值必须 ≤ 1：本函数输出的是**乘到云白上的受光系数**，超过 1 就只是过曝
    // （2026-11-27 实测：不钳时薄云方向系数可达 1.21，穹顶归一化亮度全被压成 1.0）。
    float sunTerm = min(beer * phase, 1.0);
    float ambientBase = mix(PS_CLOUD_AMBIENT_BOTTOM, PS_CLOUD_AMBIENT_TOP, heightShare);
    float lowShare = 1.0 - heightShare;
    return vec3(
        PS_CLOUD_LIGHT_SUN_SHARE * sunTerm + PS_CLOUD_LIGHT_AMB_SHARE * ambientBase,
        PS_CLOUD_LIGHT_SUN_SHARE * sunTerm + PS_CLOUD_LIGHT_AMB_SHARE * ambientBase,
        PS_CLOUD_LIGHT_SUN_SHARE * sunTerm +
            PS_CLOUD_LIGHT_AMB_SHARE * (ambientBase + PS_CLOUD_AMBIENT_BLUE_BIAS * lowShare));
}

/** 采样点朝太阳方向的透过率（0–1）：1 = 云没被自己挡住。
 *
 * @param stepM 步长（米）：云自阴影传 `PS_CLOUD_LIGHT_STEP_M`，地表云影按太阳仰角放大。
 */
float psCloudSunTransmittance(
    vec3 point,
    float pointRadiusM,
    float radiusM,
    float footprintM,
    float coverage,
    vec3 sunDirBody,
    vec3 warp,
    uint volumeSeed,
    vec3 deck,
    vec2 deckEdge,
    uint towerSeed,
    float stepM)
{
    float opticalDepth = 0.0;
    for (int step = 0; step < PS_CLOUD_LIGHT_STEPS; step++)
    {
        float distanceM = (float(step) + 0.5) * stepM;
        vec3 samplePoint = point + sunDirBody * distanceM;
        float sampleRadiusM = length(samplePoint);
        if (sampleRadiusM <= 0.0) continue;
        float density = psCloudVolumeDensity(
            samplePoint / sampleRadiusM,
            sampleRadiusM - radiusM,
            radiusM,
            footprintM,
            coverage,
            warp,
            volumeSeed,
            deck,
            deckEdge,
            towerSeed);
        if (density <= 0.0) continue;
        opticalDepth += density * PS_CLOUD_EXTINCTION_PER_M * stepM;
    }
    return exp(-opticalDepth);
}

/**
 * 云顶假法线的**朝太阳侧密度对比**（与 `CloudField.topShadeContrast` 逐行镜像）。
 *
 * 为什么不用"每米梯度"（2026-12-05 实测教训）：309 km 视距下足迹 ≈ 4.5 km，
 * 采样偏移 6 个足迹 ≈ 27 km，密度差被 27 km 一除只剩 1e-6 /m 量级，
 * 增益 0.55 与 0 在同一机位取到**逐像素相同**的帧 —— 那版模型对画面完全无效。
 * 改为"左右两点的密度差除以它们的和"：跨步长的无量纲坡度，与视距 / 足迹无关。
 */
float psCloudTopShadeContrast(float towardSunDensity, float awayFromSunDensity)
{
    float densitySum = max(towardSunDensity + awayFromSunDensity, 0.0);
    return clamp(
        (towardSunDensity - awayFromSunDensity) / (densitySum + PS_CLOUD_TOP_SHADE_CONTRAST_EPS),
        -1.0, 1.0);
}

/**
 * 云顶假法线的明暗增量（与 `CloudField.topShadeDelta` 逐行镜像）。
 *
 * @param contrast 朝太阳侧密度对比（见 `psCloudTopShadeContrast`，正 = 朝太阳一侧更厚）
 * @param sunTangentShare 太阳方向在切向的分量（= √(1 − sunNormalShare²)）
 * @param sunNormalShare 太阳方向在法向的分量（该点朝太阳的余弦）
 */
float psCloudTopShadeDelta(float contrast, float sunTangentShare, float sunNormalShare)
{
    // 只取切向投影：法向项会让起伏整体压暗（白云整片变灰），眼睛要的是亮面 / 暗面。
    float tiltLight = contrast * sunTangentShare;
    float baseline = max(sunNormalShare, PS_CLOUD_TOP_SHADE_MIN_SUN_NORMAL);
    return clamp(tiltLight / baseline, -1.0, 1.0);
}

/**
 * 采样点所在位置的云顶明暗增量：在太阳切向上做一阶差分。
 *
 * 代价是两次额外的密度求值（每次多组噪声），所以调用方必须先用透射率门槛
 * `PS_CLOUD_TOP_SHADE_GATE` 把"已经被挡住"的深处挡掉 —— 那里本来就看不见起伏。
 */
float psCloudTopShadeAt(
    vec3 point,
    float pointRadiusM,
    float altitudeM,
    float sunDot,
    vec3 sunDirBody,
    float radiusM,
    float footprintM,
    float coverage,
    vec3 warp,
    uint volumeSeed,
    vec3 deck,
    vec2 deckEdge,
    uint towerSeed)
{
    vec3 outward = point / pointRadiusM;
    vec3 sunTangent = sunDirBody - outward * sunDot;
    float tangentLength = length(sunTangent);
    if (tangentLength < 1.0e-4) return 0.0;
    vec3 offsetDirection = sunTangent / tangentLength;
    float offsetM =
        max(footprintM * PS_CLOUD_TOP_SHADE_OFFSET_FOOTPRINTS, PS_CLOUD_TOP_SHADE_MIN_OFFSET_M);
    vec3 plusDirection = normalize(point + offsetDirection * offsetM);
    vec3 minusDirection = normalize(point - offsetDirection * offsetM);
    float plusDensity = psCloudVolumeDensity(
        plusDirection, altitudeM, radiusM, footprintM, coverage, warp, volumeSeed, deck, deckEdge,
        towerSeed);
    float minusDensity = psCloudVolumeDensity(
        minusDirection, altitudeM, radiusM, footprintM, coverage, warp, volumeSeed, deck, deckEdge,
        towerSeed);
    return psCloudTopShadeDelta(
        psCloudTopShadeContrast(plusDensity, minusDensity), tangentLength, sunDot);
}

/**
 * 把云合成到地表色上（含云影），返回线性光颜色。参数语义同真机版。
 *
 * 2026-11-21 起与真机版同一条路径：**沿视线积分体积密度**，不再叠四张薄壳。
 * 模拟器版只是步数少一半，浓淡差被 `CloudFieldVolumeTest` 卡在 0.12 以内。
 */
vec3 psCompositeCloudDecks(
    vec3 color,
    vec3 camBody,
    vec3 rayBody,
    vec3 anchorDir,
    float shadowAmount,
    float radiusM,
    float footprintM,
    float coverage,
    vec3 sunDirBody,
    vec3 hazeColor,
    uint cloudSeed,
    vec3 deck,
    vec2 deckEdge)
{
    if (coverage <= 0.001) return color;

    // 体积场与最低那层壳共用一个种子（第 0 层 ⇒ 异或 `1u`）。
    uint volumeSeed = cloudSeed ^ (1u * 0x9E3779B9u);
    // 塔高噪声另起一个种子：与体积场同相会让"云高"和"云形"绑死（塔顶永远在云团中心）。
    uint towerSeed = volumeSeed ^ 0x27D4EB2Fu;

    // 云影：从地表点沿**太阳方向**求云带透过率（与真机版同一条式子，2026-11-28 起）。
    // 旧式是 `psCloudDensity(anchorDir)` 的垂直投影：影子与云形逐像素同形。
    vec3 warp = psCloudWarp(anchorDir * PS_CLOUD_ENVELOPE_SCALE, volumeSeed);
    vec3 shadowPoint = anchorDir * radiusM;
    float sunUp = dot(anchorDir, sunDirBody);
    float shadowStepM = PS_CLOUD_LIGHT_STEP_M * clamp(1.0 / max(sunUp, 0.08), 1.0, 3.0);
    float sunT = psCloudSunTransmittance(
        shadowPoint,
        radiusM,
        radiusM,
        footprintM,
        coverage,
        sunDirBody,
        warp,
        volumeSeed,
        deck,
        deckEdge,
        towerSeed,
        shadowStepM);
    vec3 base = color * (1.0 - shadowAmount * PS_CLOUD_SHADOW_STRENGTH * (1.0 - sunT));

    vec2 span = psCloudSlabSpan(camBody, rayBody, radiusM, deck);
    if (span.x < 0.0) return base;
    // 昼夜因子：地表命中点 / 眼位的当地太阳仰角（与真机版同一条判据）。
    float day = smoothstep(PS_CLOUD_DAY_LOW, PS_CLOUD_DAY_FULL, dot(anchorDir, sunDirBody));
    if (day <= 0.0) return base;
    float spanM = min(span.y - span.x, PS_CLOUD_MARCH_MAX_LENGTH_M);
    if (spanM <= 0.0) return base;
    float stepM = spanM / float(PS_CLOUD_MARCH_STEPS);

    vec3 litColor = mix(vec3(0.94, 0.95, 0.97), hazeColor * 1.5 + 0.25, 0.35);

    float deckThicknessM = max(deck.y - deck.x, 1.0);
    vec3 accumulated = vec3(0.0);
    float transmittance = 1.0;
    for (int step = 0; step < PS_CLOUD_MARCH_STEPS; step++)
    {
        float distanceM = span.x + (float(step) + 0.5) * stepM;
        vec3 point = camBody + rayBody * distanceM;
        float pointRadiusM = length(point);
        if (pointRadiusM <= 0.0) continue;
        float altitudeM = pointRadiusM - radiusM;
        float density = psCloudVolumeDensity(
            point / pointRadiusM,
            altitudeM,
            radiusM,
            footprintM,
            coverage,
            warp,
            volumeSeed,
            deck,
            deckEdge,
            towerSeed);
        if (density <= 0.0) continue;

        float stepAlpha = min(
            1.0 - exp(-density * PS_CLOUD_EXTINCTION_PER_M * stepM),
            PS_CLOUD_MAX_STEP_ALPHA);
        if (stepAlpha <= 0.0) continue;

        float sunT = psCloudSunTransmittance(
            point, pointRadiusM, radiusM, footprintM, coverage, sunDirBody, warp, volumeSeed, deck, deckEdge,
            towerSeed, PS_CLOUD_LIGHT_STEP_M);
        float sunDot = dot(point, sunDirBody) / pointRadiusM;
        // 受光模型（W2）：多散射 + 高度环境光 + 归一化相位。
        // 旧式 `(0.30 + 0.70·T) · mix(0.45, 1.0, facing)` 只有一个透射项，
        // 厚云顶压到 0.30 的灰，是"云整体偏暗"的另一半原因（BUG-0167 §18.5）。
        float altitudeShare = clamp(altitudeM / deckThicknessM, 0.0, 1.0);
        vec3 light = psCloudLight(sunT, altitudeShare, sunDot) * day;
        // 云顶起伏（T10）：只给还没被自己挡住的那几层加假法线明暗。
        if (transmittance > PS_CLOUD_TOP_SHADE_GATE)
        {
            float topBump = psCloudTopShadeAt(
                point, pointRadiusM, altitudeM, sunDot, sunDirBody, radiusM, footprintM, coverage,
                warp, volumeSeed, deck, deckEdge, towerSeed);
            light *= clamp(
                1.0 + PS_CLOUD_TOP_SHADE_GAIN * topBump,
                1.0 - PS_CLOUD_TOP_SHADE_GAIN,
                1.0 + PS_CLOUD_TOP_SHADE_GAIN);
        }

        accumulated += transmittance * stepAlpha * litColor * light;
        transmittance *= 1.0 - stepAlpha;
        if (transmittance < PS_CLOUD_MIN_TRANSMITTANCE) break;
    }
    return base * transmittance + accumulated;
}

/**
 * 地表命中点的云合成（原有入口，签名与语义不变）。
 */
vec3 psApplyCloudDecks(
    vec3 color,
    vec3 camBody,
    vec3 rayBody,
    vec3 surfaceDir,
    float radiusM,
    float footprintM,
    float coverage,
    vec3 sunDirBody,
    vec3 hazeColor,
    uint cloudSeed,
    vec3 deck,
    vec2 deckEdge)
{
    return psCompositeCloudDecks(
        color, camBody, rayBody, surfaceDir, 1.0,
        radiusM, footprintM, coverage, sunDirBody, hazeColor, cloudSeed, deck, deckEdge);
}

/**
 * **天空射线**上的云（T2 → T3 之间那一段，BUG-0167 根因 D）。语义与真机版同名函数一致。
 */
vec3 psApplySkyCloudDecks(
    vec3 skyColor,
    vec3 camBody,
    vec3 rayBody,
    float radiusM,
    float footprintM,
    float coverage,
    vec3 sunDirBody,
    vec3 hazeColor,
    uint cloudSeed,
    vec3 deck,
    vec2 deckEdge)
{
    vec3 upBody = camBody;
    float upLength = length(upBody);
    if (upLength < 1e-6) return skyColor;
    upBody /= upLength;
    return psCompositeCloudDecks(
        skyColor, camBody, rayBody, upBody, 0.0,
        radiusM, footprintM, coverage, sunDirBody, hazeColor, cloudSeed, deck, deckEdge);
}

/**
 * 取证用（debugMode 30）：云带端口的三个标量，各自按满量程归一。
 *
 * 地球档 `deck = (2000, 13000, 1200)`、`deckEdge = (600, 800)` ⇒ 读线性 `(0.10, 0.325, 0.15)`。
 * **全黑说明端口没到**（V1 的 `cloudDeck` / `cloudDeckEdge` 没写进材质），
 * 而不是"这颗天体的云带在地面"—— 后者会读成 `(0, 0, 0)` 之外的组合。
 */
vec3 psCloudDeckPortDebug(vec3 deck, vec2 deckEdge)
{
    return vec3(
        clamp(deck.x / 20000.0, 0.0, 1.0),
        clamp(deck.y / 40000.0, 0.0, 1.0),
        clamp(deckEdge.x / 4000.0, 0.0, 1.0));
}

/**
 * 取证用（debugMode 31）：一条视线在云带（下沿–上沿两层球壳）里的区间。
 *
 * R = 进入距离 / 60 km、G = 区间长度 / 120 km、B = 1 表示区间无效（`span.x < 0`）。
 * 100 m 高度、仰角 20° 的地球应读约 `(0.10, 0.26, 0)`；
 * B = 1（纯蓝）说明 `psCloudSlabSpan` 认为这条视线根本不穿云带。
 */
vec3 psCloudSlabDebug(vec3 camBody, vec3 rayBody, float radiusM, vec3 deck)
{
    vec2 span = psCloudSlabSpan(camBody, rayBody, radiusM, deck);
    if (span.x < 0.0) return vec3(0.0, 0.0, 1.0);
    return vec3(
        clamp(span.x / 60000.0, 0.0, 1.0),
        clamp((span.y - span.x) / 120000.0, 0.0, 1.0),
        0.0);
}

/**
 * 取证用（debugMode 32）：天空射线 8 个步中点的体积密度。
 *
 * R = 平均、G = 最大、B = 昼夜因子（`smoothstep(PS_CLOUD_DAY_LOW, PS_CLOUD_DAY_FULL, 天顶·太阳)`）。
 * 这一档把"区间有效却采不到云"分成两半：
 * - R = G = 0 而 B > 0 ⇒ 密度链（剖面 / 云塔 / 包络）在设备上返回 0；
 * - B = 0 ⇒ 昼夜因子把整条视线判成夜面（`shouldDrawCloud` 的早退，不是密度问题）。
 */
vec3 psCloudRaySampleDebug(
    vec3 camBody,
    vec3 rayBody,
    float radiusM,
    float footprintM,
    float coverage,
    uint volumeSeed,
    vec3 deck,
    vec2 deckEdge,
    vec3 sunDirBody)
{
    float camLength = length(camBody);
    vec3 anchorDir = (camLength > 1e-6) ? camBody / camLength : vec3(0.0, 1.0, 0.0);
    float day = smoothstep(PS_CLOUD_DAY_LOW, PS_CLOUD_DAY_FULL, dot(anchorDir, sunDirBody));
    vec2 span = psCloudSlabSpan(camBody, rayBody, radiusM, deck);
    if (span.x < 0.0) return vec3(0.0, 0.0, day);
    float spanM = min(span.y - span.x, PS_CLOUD_MARCH_MAX_LENGTH_M);
    if (spanM <= 0.0) return vec3(0.0, 0.0, day);
    float stepM = spanM / float(PS_CLOUD_MARCH_STEPS);
    vec3 warp = psCloudWarp(anchorDir * PS_CLOUD_ENVELOPE_SCALE, volumeSeed);
    uint towerSeed = volumeSeed ^ 0x27D4EB2Fu;
    float sum = 0.0;
    float peak = 0.0;
    for (int step = 0; step < PS_CLOUD_MARCH_STEPS; step++)
    {
        float distanceM = span.x + (float(step) + 0.5) * stepM;
        vec3 point = camBody + rayBody * distanceM;
        float pointRadiusM = length(point);
        if (pointRadiusM <= 0.0) continue;
        float density = psCloudVolumeDensity(
            point / pointRadiusM,
            pointRadiusM - radiusM,
            radiusM,
            footprintM,
            coverage,
            warp,
            volumeSeed,
            deck,
            deckEdge,
            towerSeed);
        sum += density;
        peak = max(peak, density);
    }
    return vec3(sum / float(PS_CLOUD_MARCH_STEPS), peak, day);
}

/**
 * 取证用（debugMode 11）：四层云壳实际写进画面的不透明度。
 *
 * 装箱：R = 2 km（补层）、G = 6 km（主层）、B = 13 km（主层）；9 km 那一层从画面里丢掉
 * 是因为一次只能装三个通道，而 9 km 与 2 km 的权重同源（都按壳高差算），看 2 km 就够。
 *
 * 为什么要这一档：窗面「整片发白」时，光看最终色无法区分「云饱和」与「底色本身白」。
 */
vec3 psCloudAlphaDebug(
    vec3 camBody,
    vec3 rayBody,
    float radiusM,
    float footprintM,
    float coverage,
    uint cloudSeed,
    vec3 deck)
{
    vec3 alphas = vec3(0.0);
    for (int layer = 0; layer < 4; layer++)
    {
        float shellWeight = psCloudShellWeight(layer, footprintM, deck);
        if (shellWeight <= 0.0) continue;
        float t = psCloudShellHit(camBody, rayBody, radiusM + psCloudShellAltitude(deck, layer));
        if (t < 0.0) continue;
        vec3 cloudDir = normalize(camBody + rayBody * t);
        uint layerSeed = cloudSeed ^ (uint(layer) + 1u) * 0x9E3779B9u;
        float density = psCloudDensity(
            cloudDir, radiusM, footprintM, psCloudShellCoverage(layer, coverage), layerSeed);
        float alpha = clamp(density * psCloudShellAlpha(layer) * shellWeight, 0.0, 1.0);
        if (layer == 0) { alphas.r = alpha; }
        else if (layer == 1) { alphas.g = alpha; }
        else if (layer == 3) { alphas.b = alpha; }
    }
    return alphas;
}

/**
 * 取证用（debugMode 12）：6 km 主层的密度分解。
 *
 * 装箱：R = 该层最终密度、G = 只算包络（不含中层侵蚀与云团）、B = 850 档格子像素宽 / 56。
 * 三者的关系就是「包络 → 侵蚀 → 云团」这条链：R≈0 而 G≈1 说明是被细节带乘掉的，
 * R≈G≈1 说明包络在该方向本来就满云，B 说明 850 档到底有没有参与。
 */
vec3 psCloudDensityDebug(
    vec3 camBody,
    vec3 rayBody,
    float radiusM,
    float footprintM,
    float coverage,
    uint cloudSeed,
    vec3 deck)
{
    float t = psCloudShellHit(camBody, rayBody, radiusM + psCloudShellAltitude(deck, 1));
    if (t < 0.0) return vec3(0.0);
    vec3 cloudDir = normalize(camBody + rayBody * t);
    uint layerSeed = cloudSeed ^ 2u * 0x9E3779B9u;
    float shellCoverage = psCloudShellCoverage(1, coverage);
    float threshold = clamp(1.0 - shellCoverage * psCloudLatitudeGain(cloudDir.y), 0.0, PS_CLOUD_CLEAR_MAX);
    vec3 warp = psCloudWarp(cloudDir * PS_CLOUD_ENVELOPE_SCALE, layerSeed);
    float envelope = psCloudEnvelope(cloudDir * PS_CLOUD_ENVELOPE_SCALE + warp, radiusM, footprintM, layerSeed);
    float envelopeDensity = smoothstep(threshold, threshold + PS_CLOUD_PRESENCE_EDGE_SOFTNESS, envelope);
    float density = psCloudDensityWarped(cloudDir, warp, radiusM, footprintM, shellCoverage, layerSeed);
    float bandPixels = clamp(psCloudCellPixels(850.0, radiusM, footprintM) / 56.0, 0.0, 1.0);
    return vec3(density, envelopeDensity, bandPixels);
}

/**
 * 取证用（debugMode 13）：细节链的三个权重（6 km 主层）。
 *
 * 装箱：R = 850 档颗粒权重 `psCloudParticle`、G = 850 档云团遮罩 `psCloudPuff`、
 * B = 85 档中层权重 `psCloudPresence`。三通道一起看才能区分「这一档没参与」与「乘成了 1」。
 */
vec3 psCloudDetailDebug(vec3 camBody, vec3 rayBody, float radiusM, float footprintM, uint cloudSeed, vec3 deck)
{
    float t = psCloudShellHit(camBody, rayBody, radiusM + psCloudShellAltitude(deck, 1));
    if (t < 0.0) return vec3(0.0);
    vec3 cloudDir = normalize(camBody + rayBody * t);
    uint layerSeed = cloudSeed ^ 2u * 0x9E3779B9u;
    float particleWeight = psCloudParticle(psCloudCellPixels(850.0, radiusM, footprintM));
    float puff = psCloudPuff(cloudDir, 850.0, layerSeed);
    float clusterWeight = psCloudPresence(psCloudCellPixels(85.0, radiusM, footprintM));
    return vec3(particleWeight, puff, clusterWeight);
}

// ─── 天空 v2：高度衰减的 Rayleigh + Mie 单次散射 ──────────────────────────
// 与真机版 `planetSurface.glsl` 的同名函数**逐行对应**（算法来源与许可证见那边）。
// v1 是"有大气就恒亮的天蓝"，没有视点高度项 ⇒ 60 km 与 0 m 同色（BUG-0137）。

/** 大气标高（米）：密度每上升 8.5 km 衰减到 1/e。 */
const float PS_SKY_SCALE_HEIGHT_M = 8500.0;

/** 斜程下限（天顶余弦）：1/0.03 ≈ 33 倍垂直柱，≈ 真实地平线的空气质量。 */
const float PS_SKY_MIN_COS = 0.03;

/** 海平面**垂直**光学厚度（βR × H，逐通道）。蓝是红的 5.7 倍 ⇒ 长斜程先丢蓝。 */
const vec3 PS_SKY_TAU_RAYLEIGH = vec3(0.049, 0.115, 0.281);

/** 海平面垂直光学厚度（Mie，标量）：悬浮尘 / 气溶胶。 */
const float PS_SKY_TAU_MIE = 0.040;

/** HG 各向异性：0.76 给出约 15° 的日晕。 */
const float PS_SKY_MIE_G = 0.76;

/** Rayleigh 项标定：天顶 (1−T) × 6 量出显示色 (0.35, 0.62, 0.89)。 */
const float PS_SKY_GAIN_RAYLEIGH = 6.0;

/** Mie 项标定：已含 `1/(4π)` 相位归一化的倒数。 */
const float PS_SKY_GAIN_MIE = 15.0;

/** 尘霾色混进天空的比例：火星靠这一项从蓝变奶油色。 */
const float PS_SKY_HAZE_MIX = 0.45;

/** 夜间天空底：不许纯黑。 */
const float PS_SKY_NIGHT_FLOOR = 0.012;

/** 太阳路径消光对天空的染色权重。 */
const float PS_SKY_SUN_TINT_MIX = 0.85;

// ─── 夜空 v1：程序化星点 + 地平线气辉（BUG-0137 §11）──────────────────────
//
// ## 为什么要有这一层
//
// v2 的 `psSky` 在夜面只剩 `PS_SKY_NIGHT_FLOOR = 0.012` 一块**均匀**的近黑，
// 而 T2 窗面四边形是 OPAQUE（`PlanetSurfaceShaderSurface`），把背后的
// `starPoints` / `SkyDome` 全遮住 ⇒ 实测窗内 0 颗星、平均 (30, 21, 16)，
// 肉眼像"一块透明黑玻璃"。所以星空必须在**着色器里**现画。
//
// ## 三条不变式
//
// 1. 只依赖方向（不含时间）⇒ 视线转动时星不动、不闪；
// 2. 亮度来自格哈希 ⇒ 同一方向永远是同一颗星，截图可回归；
// 3. 先判"出不出星"再算偏移 ⇒ 90% 的像素只花一次哈希，不与地形噪声抢预算。
//
// ## 网格与代价
//
// 视线经**立方体面投影**落到 6 个面 × 60×60 的 2D 格上，每格至多一颗星，**只查视线所在格**。
// 为什么不用 `dir * N` 的 3D 格：格子与球面不相切，星的径向偏差（±0.5 格）会把整颗星
// 推离本格，出现"星算出来了但永远看不见"。面投影的格与球面一一对应，没有这个问题。
// 格边上的星会被切掉一小块（约占 7%），肉眼不可见，换来常数开销而不是 9 格邻域。

/** 每个立方体面的格数：60 ⇒ 每格 1.5°×1.5°，全天约 2.2 万格。 */
const float PS_STAR_CELLS = 60.0;

/** 每格出星概率：0.10 ⇒ 全天约 2000 颗，舷窗一屏（≈60°×45°）约 140 颗。 */
const float PS_STAR_DENSITY = 0.10;

/** 星点核心锐度（格单位平方的倒数）：4000 ⇒ 可见半径 ≈ 0.024 格 ≈ 0.036° ≈ 1.3 像素。 */
const float PS_STAR_SHARPNESS = 4000.0;

/** 星点峰值亮度（显示域）：1.0 = 满白，只有最亮的那几颗到顶。 */
const float PS_STAR_GAIN = 1.0;

/** 地平线消光带（天顶余弦）：0 → 0.25 渐显；贴地的星被大气吃掉。 */
const float PS_STAR_HORIZON_FADE = 0.25;

/** 最暗星的相对亮度：0.08 ⇒ 峰值约 20/255，在近黑底上仍数得出来。 */
const float PS_STAR_MIN_MAGNITUDE = 0.08;

/** 星点色：略偏蓝白（比纯白更像真空里的恒星，也不会在近黑底上发灰）。 */
const vec3 PS_STAR_TINT = vec3(0.92, 0.96, 1.0);

/** 气辉带峰值亮度（显示域）：0.045 ≈ 11/255，能看出"地平线不是纯黑"又不抢星。 */
const float PS_AIRGLOW_STRENGTH = 0.045;

/** 气辉带衰减指数：6 ⇒ 地平线 1、仰角 30° 剩 2%、天顶基本为 0。 */
const float PS_AIRGLOW_FALLOFF = 6.0;

/** 气辉色：青绿（氧原子 557.7 nm 夜气辉的方向），比夜面底色亮一档。 */
const vec3 PS_AIRGLOW_TINT = vec3(0.55, 1.0, 0.75);

// ─── V7（2026-11-28）：太阳盘 = 物理角径 + 天体圆面同一套外形 ────────────────
//
// 旧实现把角径写死在 `smoothstep(0.9990, 0.9997, mu)` 里（满亮 1.404°、归零 2.562°），
// 1 AU 处物理半角只有 0.266574° ⇒ 大 5.3–9.6 倍，T2 与 T3 之间跳变（BUG-0168）。
// 现在角径由 Kotlin 端口 `sunHalfAngleDeg` 逐天体逐帧给（地球 0.2666°、火星 0.1752°）。
//
// 外形与 Kotlin `bodyImpostorIntensityAt` 逐段同源：地面太阳盘与巡航天体圆面都读同一条
// 曲线，所以换带时"太阳的形状"不会变（只有方向的坐标系在换）。改这五个常量必须两边一起改，
// `PlanetSurfaceShaderParityTest` 会在 JVM 上先炸。
/** 四边形相对物理半径的放大倍数（= 1 份圆面 + 1.6 份发光裙）：与 `BODY_HALO_SCALE` 同值。 */
const float PS_SUN_HALO_SCALE = 2.6;

/** 圆面内的临边昏暗（r = 圆面半径处剩 1 − 0.30）：与 `LIMB_DARKENING` 同值。 */
const float PS_SUN_LIMB_DARKENING = 0.30;

/** 临边昏暗起点的归一化半径份额：与 `RIM_START_SHARE` 同值。 */
const float PS_SUN_RIM_START = 0.92;

/** 圆面边缘处的外发光强度：与 `GLOW_EDGE_BRIGHTNESS` 同值。 */
const float PS_SUN_GLOW_EDGE = 0.30;

/** 太阳盘峰值增益（显示域）：圆面内部乘 6 后饱和成白，边缘保持临边昏暗的层次。 */
const float PS_SUN_GAIN = 6.0;

/**
 * 太阳圆面 / 外发光的强度曲线（归一化半径 0 = 中心，1 = 四边形边界）。
 *
 * 与 Kotlin `bodyImpostorIntensityAt` 逐段同源：圆面占 1/PS_SUN_HALO_SCALE、内部按 r²
 * 临边昏暗、圆面边缘平滑落到 PS_SUN_GLOW_EDGE、外侧按二次幂归零。
 *
 * @param r 归一化半径（视角距 / 四边形角半径）
 * @return 强度 0–1；`r >= 1` 时为 0（四边形边界必须归零，否则会看到方框）
 */
float psSunDiscIntensity(float r)
{
    if (r >= 1.0) return 0.0;
    float edge = 1.0 / PS_SUN_HALO_SCALE;
    float rimStart = edge * PS_SUN_RIM_START;
    if (r <= rimStart)
    {
        float t = r / edge;
        return clamp(1.0 - PS_SUN_LIMB_DARKENING * t * t, 0.0, 1.0);
    }
    if (r < edge)
    {
        float t = (r - rimStart) / (edge - rimStart);
        float s = t * t * (3.0 - 2.0 * t);
        float rim = 1.0 - PS_SUN_LIMB_DARKENING * PS_SUN_RIM_START * PS_SUN_RIM_START;
        return rim + (PS_SUN_GLOW_EDGE - rim) * s;
    }
    float t = (r - edge) / (1.0 - edge);
    return PS_SUN_GLOW_EDGE * (1.0 - t) * (1.0 - t);
}

/**
 * 星点专用 32 位混洗：与 Kotlin `SurfaceStars.hash01` **逐位一致**。
 *
 * 与地形噪声的哈希分开命名，改地形哈希不会把星空打乱（星图要能稳定截图回归）。
 */
uint psStarHashU32(ivec3 cell, uint seed)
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

/** [0,1) 均匀：取低 24 位，正好是 float32 的尾数位数，除法不引入额外量化。 */
float psStarHash01(ivec3 cell, uint seed)
{
    return float(psStarHashU32(cell, seed) & 0xFFFFFFu) / 16777216.0;
}

/**
 * 把单位视线映射到立方体面网格：`cell.xy` = 面内格坐标，`cell.z` = 面号（0–5），
 * `local` = 格内坐标 [0,1)²。
 *
 * 六个面各自独立成图（面间会有接缝，星在接缝处会被切一半 —— 概率极低且看不出来）。
 */
void psStarCellUv(vec3 dirBody, out ivec3 cell, out vec2 local)
{
    vec3 a = abs(dirBody);
    vec2 uv;
    int face;
    if (a.x >= a.y && a.x >= a.z)
    {
        face = dirBody.x >= 0.0 ? 0 : 1;
        uv = dirBody.zy / a.x;
    }
    else if (a.y >= a.z)
    {
        face = dirBody.y >= 0.0 ? 2 : 3;
        uv = dirBody.xz / a.y;
    }
    else
    {
        face = dirBody.z >= 0.0 ? 4 : 5;
        uv = dirBody.xy / a.z;
    }
    // uv ∈ [−1,1] → 格坐标 [0, PS_STAR_CELLS)；夹一下防止面边处出现第 61 格。
    vec2 grid = clamp((uv * 0.5 + 0.5) * PS_STAR_CELLS, vec2(0.0), vec2(PS_STAR_CELLS - 0.001));
    cell = ivec3(ivec2(floor(grid)), face);
    local = grid - floor(grid);
}

/**
 * 程序化星点亮度（显示域，0–PS_STAR_GAIN）。
 *
 * @param dirBody     单位视线（天体坐标）
 * @param night       1 = 完全入夜，0 = 白天（= `1 − day`）
 * @param horizonFade 地平线消光：1 = 不受影响，0 = 完全吃掉
 */
float psStarField(vec3 dirBody, float night, float horizonFade)
{
    if (night <= 0.001) return 0.0;

    ivec3 cell;
    vec2 local;
    psStarCellUv(dirBody, cell, local);
    // 先判"这格有没有星"：约 90% 的格没有 ⇒ 到此为止，不再算两个偏移。
    float lottery = psStarHash01(cell, 0x1B873593u);
    if (lottery > PS_STAR_DENSITY) return 0.0;

    // 星在格内 [0.2, 0.8]：避开格边，减少被邻格裁掉的比例。
    vec2 offset = vec2(
        psStarHash01(cell + ivec3(0, 0, 1), 0x9E3779B9u),
        psStarHash01(cell + ivec3(0, 0, 2), 0x85EBCA77u));
    vec2 delta = local - (0.2 + 0.6 * offset);
    float core = exp(-dot(delta, delta) * PS_STAR_SHARPNESS);
    if (core < 0.01) return 0.0;

    // 星等：lottery 越小越亮（0 ⇒ 1.0，DENSITY ⇒ 0.08）；三次方把大多数压暗。
    float rank = clamp(lottery / PS_STAR_DENSITY, 0.0, 1.0);
    float magnitude = mix(PS_STAR_MIN_MAGNITUDE, 1.0, pow(1.0 - rank, 3.0));
    return core * magnitude * PS_STAR_GAIN * night * horizonFade;
}

/**
 * 气辉带（显示域 RGB）：夜面地平线上方的薄发光层。
 *
 * 简化成一条按天顶余弦 `(1−y)^6` 衰减的带，色偏青绿；再乘眼高处密度
 * ⇒ 60 km 之上没有气辉（那里已经没有大气）。
 *
 * @param upness  单位视线在当地天顶上的分量（−1–1，内部夹到 0–1）
 * @param density 眼高处相对海平面的密度（0–1）
 * @param night   1 = 完全入夜，0 = 白天
 */
vec3 psAirglow(float upness, float density, float night)
{
    float band = pow(1.0 - clamp(upness, 0.0, 1.0), PS_AIRGLOW_FALLOFF);
    return PS_AIRGLOW_TINT * (PS_AIRGLOW_STRENGTH * band * density * night);
}

/**
 * 阴天修正（`SkyOptics.overcastOf` + `applyOvercast` 的镜像，W7）。
 *
 * 两步：先**压暗**（乘 `1 − dimming`，亮度与色度一起降），再朝"同亮度灰"**去饱和**。
 * 顺序不能反：先灰后压暗会让压暗量被灰的亮度掩盖，全阴时降不到位。
 */
vec3 psApplyOvercastSky(vec3 color, float coverage)
{
    float c = clamp(coverage, 0.0, 1.0);
    if (c <= 0.0) return color;
    float dimming = PS_SKY_OVERCAST_DIMMING * pow(c, PS_SKY_OVERCAST_DIMMING_EXPONENT);
    float grayMix = PS_SKY_OVERCAST_GRAY_MIX * c;
    vec3 dimmed = color * (1.0 - dimming);
    float luminance = dot(dimmed, vec3(0.2126, 0.7152, 0.0722));
    return mix(dimmed, vec3(luminance), grayMix);
}

/** 天空色（显示域）。参数含义见真机版同名函数的文档注释（含夜空两层）。
 *
 * @param ozoneTau 垂直光学厚度（R/G/B，来自 `AtmosphereProfile.tauOzoneRgb`）；
 *   全 0 = 没有臭氧（真空 / 无大气档照常返回旧画面）
 * @param coverage 云量（0–1）：只用于阴天压暗 / 去饱和
 */
vec3 psSky(
    vec3 rayBody,
    vec3 sunDirBody,
    float eyeAltitudeM,
    float hasAtmosphere,
    vec3 hazeTint,
    vec3 ozoneTau,
    float sunHalfAngleDeg,
    float coverage)
{
    float day = smoothstep(-0.10, 0.08, sunDirBody.y);
    float night = 1.0 - day;
    float starHorizonFade = smoothstep(0.0, PS_STAR_HORIZON_FADE, rayBody.y);
    vec3 starField = PS_STAR_TINT * psStarField(rayBody, night, starHorizonFade);

    if (hasAtmosphere < 0.5) return vec3(0.02, 0.02, 0.03) + starField;

    float density = exp(-max(eyeAltitudeM, 0.0) / PS_SKY_SCALE_HEIGHT_M);
    float up = clamp(rayBody.y, 0.0, 1.0);
    float column = density / max(up, PS_SKY_MIN_COS);

    vec3 rayleighIn = vec3(1.0) - exp(-(PS_SKY_TAU_RAYLEIGH * column));
    float mieIn = 1.0 - exp(-(PS_SKY_TAU_MIE * column));

    float mu = clamp(dot(rayBody, sunDirBody), -1.0, 1.0);
    float phaseRayleigh = 1.0 + mu * mu;
    float mieDenom = max(1.0 + PS_SKY_MIE_G * PS_SKY_MIE_G - 2.0 * PS_SKY_MIE_G * mu, 1e-4);
    float phaseMie = (1.0 - PS_SKY_MIE_G * PS_SKY_MIE_G) / (4.0 * PS_PI * pow(mieDenom, 1.5));

    vec3 sunTransmit = exp(-(PS_SKY_TAU_RAYLEIGH / max(sunDirBody.y, PS_SKY_MIN_COS)));
    vec3 sunTint = mix(vec3(1.0), sunTransmit, PS_SKY_SUN_TINT_MIX);

    vec3 hazeUnit = hazeTint / max(max(hazeTint.r, max(hazeTint.g, hazeTint.b)), 1e-3);
    vec3 rayleighTint = mix(vec3(1.0), hazeUnit * 1.35, PS_SKY_HAZE_MIX);
    vec3 mieTint = mix(vec3(1.0), hazeUnit * 1.15, PS_SKY_HAZE_MIX);

    vec3 radiance = vec3(0.0);
    radiance += PS_SKY_GAIN_RAYLEIGH * rayleighIn * phaseRayleigh * rayleighTint;
    radiance += PS_SKY_GAIN_MIE * mieIn * phaseMie * mieTint;
    radiance *= sunTint * day;

    // ─── W7：臭氧（Chappuis 带）+ 多次散射补偿（与 `SkyOptics` 同一条公式）───
    // airMass = 1/sin(仰角)（夹 [1, 33]）再乘密度：高空空气稀薄，臭氧柱按 density 缩。
    // 长斜程把红抽掉 ⇒ 天顶更蓝、暮光不越过紫红（V1 之前 GLSL 侧完全没有这一项）。
    float airMass = clamp(1.0 / max(up, PS_SKY_OZONE_MIN_SIN), 1.0, PS_SKY_OZONE_MAX_AIR_MASS) * density;
    vec3 ozoneTransmit = exp(-max(ozoneTau, vec3(0.0)) * airMass);
    // 多次散射：单次散射在暮光 / 地平线偏暗，按光学厚度饱和补回一小部分能量（三通道同乘）。
    float opticalDepth =
        PS_SKY_TAU_RAYLEIGH.r + PS_SKY_TAU_RAYLEIGH.g + PS_SKY_TAU_RAYLEIGH.b + PS_SKY_TAU_MIE;
    float multipleScatter = 1.0 + PS_SKY_MULTIPLE_SCATTER_GAIN * (1.0 - exp(-opticalDepth * airMass));
    radiance *= ozoneTransmit * multipleScatter;

    vec3 sky = vec3(1.0) - exp(-radiance);
    sky = max(sky, vec3(PS_SKY_NIGHT_FLOOR) * night);
    // 阴天：压暗 + 去饱和只作用在天空散射那一层，不碰气辉与星点（云不该让星星变暗）。
    sky = psApplyOvercastSky(sky, coverage);
    // 夜空两层：气辉带（乘眼高密度 ⇒ 60 km 之上没有）与星点；都在曝光之后相加。
    sky += psAirglow(clamp(rayBody.y, 0.0, 1.0), density, night) + starField;

    // 太阳盘（V7）：**物理角径**，逐天体由端口 `sunHalfAngleDeg` 给；形状与地面太阳盘 /
    // 巡航天体圆面同一条曲线（`psSunDiscIntensity`），所以换带只换坐标系、不换大小。
    // mu 夹到 [−1,1] 后 acos 得视角距（弧度），再除以四边形角半径即归一化半径。
    float sunR = acos(mu) / max(radians(sunHalfAngleDeg) * PS_SUN_HALO_SCALE, 1e-6);
    float sunDisc = psSunDiscIntensity(sunR) * day;
    return sky + vec3(1.0, 0.95, 0.85) * sunTransmit * sunDisc * PS_SUN_GAIN;
}

// ─── 水面 v2：足迹带限波浪法线 + 深度吸收 + 近岸泡沫 + 双叶太阳高光 ──────────
//
// 与真机版 `planetSurface.glsl` 的同名函数**逐行对应**（只有种子类型不同：
// 那边是 `uvec2` 64 位模拟，这边是 32 位混洗）。改公式时两个文件必须一起改。
//
// 波长绑定像素足迹的理由见真机版注释：一个像素可能覆盖 184 km，
// 米级波长会立刻变成满屏摩尔纹（与高度场按足迹带限同一个理由）。

vec3 psWaveNormal(
    vec3 direction,
    vec3 baseNormal,
    vec3 hitLocalBody,
    float footprintM,
    uint seed)
{
    vec3 east = vec3(direction.z, 0.0, -direction.x);
    if (dot(east, east) < 1e-12) east = vec3(0.0, -direction.z, direction.y);
    east = normalize(east);
    vec3 north = normalize(cross(direction, east));

    // 锚点相对米：贴地 footprint 小时波长 = footprint×3.2 ≈ 0.48 m，waveNumber ≈ 13，
    // 若还用 dot(direction,east)×radiusM（≈ 6.4e6）乘 waveNumber 会涨到 8e7，float32 崩。
    float planeX = dot(hitLocalBody, east);
    float planeY = dot(hitLocalBody, north);

    // 涌浪分组：低频噪声把坡度整体乘 0.55–1.35，避免四组固定方向形成规则网纹。
    float grouping = 0.55 + psValueNoise(direction * 5.0, seed ^ 0x2F1B3C6Du) * 0.80;
    float seedPhase = float(seed & 0xFFFFu) * (PS_TAU / 65536.0);

    float slopeX = 0.0;
    float slopeY = 0.0;
    // 常数上界 4（GLSL ES 1.00 要求可静态展开）；参数用 float(i) 推导，不查表。
    for (int i = 0; i < 4; i++)
    {
        float fi = float(i);
        float angle = 0.37 + fi * 1.31;
        float wavelengthM = footprintM * 3.2 * pow(1.78, fi);
        float slopeAmp = 0.055 * pow(0.82, fi);
        float waveNumber = PS_TAU / max(wavelengthM, 1.0);
        float phase = (planeX * cos(angle) + planeY * sin(angle)) * waveNumber + fi * 2.399 + seedPhase;
        float slope = slopeAmp * cos(phase);
        slopeX += slope * cos(angle);
        slopeY += slope * sin(angle);
    }

    vec3 tilted = baseNormal - east * (slopeX * grouping) - north * (slopeY * grouping);
    float length2 = dot(tilted, tilted);
    if (length2 < 1e-12) return baseNormal;
    return tilted / sqrt(length2);
}

vec3 psShadeWater(
    vec3 hitDirection,
    vec3 normal,
    vec3 viewDirBody,
    vec3 sunDirBody,
    vec3 hitLocalBody,
    float depth01,
    float foam,
    float waveStrength,
    float footprintM,
    uint seed)
{
    vec3 n = psWaveNormal(hitDirection, normal, hitLocalBody, footprintM, seed);
    // 视线约定见真机版：`viewDirBody` 是"命中点 → 眼睛"，与朝外法线同侧。
    // BUG-0119：这里原先写成 `dot(n, -viewDirBody)`，菲涅尔恒为 1，海面永远是天空镜面。
    float cosTheta = clamp(dot(n, viewDirBody), 0.0, 1.0);
    float fresnel = 0.02 + 0.98 * pow(1.0 - cosTheta, 5.0);

    vec3 skyZenith = vec3(0.20, 0.32, 0.52);
    vec3 skyHorizon = vec3(0.62, 0.70, 0.82);
    vec3 skyReflect = mix(skyHorizon, skyZenith, cosTheta);

    vec3 shallowWater = vec3(0.06, 0.22, 0.26);
    vec3 deepWater = vec3(0.012, 0.055, 0.095);
    vec3 body = mix(shallowWater, deepWater, pow(clamp(depth01, 0.0, 1.0), 0.45));
    body *= 0.55 + 0.45 * max(sunDirBody.y, 0.0);

    // 半程向量 = normalize(L + V)，两项都从表面朝外（BUG-0119：原先写成了相减）。
    vec3 halfDir = normalize(sunDirBody + viewDirBody);
    float nDotH = max(dot(n, halfDir), 0.0);
    float specular = pow(nDotH, 300.0) * 8.0;
    float glitter = pow(nDotH, 30.0) * 0.45 * waveStrength;

    vec3 water = mix(body, skyReflect, fresnel);
    water += vec3(1.0, 0.95, 0.85) * (specular + glitter);
    water = mix(water, vec3(0.92, 0.95, 0.97), clamp(foam, 0.0, 1.0) * 0.75);
    return clamp(water, vec3(0.0), vec3(1.0));
}

vec3 psGas(
    vec3 direction,
    uint shapeSeed,
    float bandFrequency,
    float bandTurbulence,
    float stormStrength,
    float detailScale,
    vec3 p0, vec3 p1, vec3 p2, vec3 p3)
{
    float turbulence = psFbm2(vec3(direction.x * 3.1, direction.y * 2.4, direction.z * 3.1) * detailScale, shapeSeed) - 0.5;
    float latitude = direction.y + turbulence * bandTurbulence * 0.16;

    float band = clamp(sin(latitude * bandFrequency * PS_PI) * 0.5 + 0.5, 0.0, 1.0);
    vec3 color;
    if (band < 0.35)
    {
        color = mix(p0, p1, band / 0.35);
    }
    else if (band < 0.75)
    {
        color = mix(p1, p2, (band - 0.35) / 0.40);
    }
    else
    {
        color = mix(p2, p1, (band - 0.75) / 0.25);
    }

    if (stormStrength > 0.0)
    {
        float stormNoise = psFbm2(vec3(direction.x * 4.6 + 13.1, direction.y * 9.2, direction.z * 4.6) * detailScale, shapeSeed);
        float storm = smoothstep(0.62, 0.80, stormNoise) * stormStrength;
        color = mix(color, p3, storm);
    }
    color *= 1.0 + turbulence * 0.10;
    return color;
}

// ─── 气巨 / 冰巨：光谱海 + 全云天空 + 贴身云团（2026-11-23 第二次改口径）────────
//
// 与真机版 `planetSurface.glsl` **同一套公式与常量**，只把 64 位哈希换成 32 位
// （`psHash01`）：模拟器 Lite 版的云团抖动与真机版不是同一组数，但**同形同量级**，
// 画面性质一致（云团大小 / 密度 / 衰减相同，位置不同）。
//
// 常量必须与 `GasGiantSeaSkin` 同值 —— 改一处要三处一起改，`GasGiantSeaSkinParityTest`
// 会核对 Kotlin 与两份 GLSL 的常量表。

/** 海面到云墙的雾特征距离（米）。 */
const float PS_GAS_SEA_FOG_M = 900.0;

/** 雾的最强混合比：与 `SEA_FOG_MAX` 同值（0.94 会把远处液面连涟漪一起刷平）。 */
const float PS_GAS_SEA_FOG_MAX = 0.72;

/**
 * 流体层顶相对云底的雾距放大倍数（与 `GasGiantDescent.SEA_FOG_NEAR_GAIN` 同值）。
 *
 * 雾距 `L(h) = PS_GAS_SEA_FOG_M · (1 + GAIN · (1 − h/cloudBase))`：眼高越高，眼到液面
 * 之间的气柱越长 ⇒ 液面被云打淡得越厉害。写死 900 m 时 3 km 与 20 km 的窗面几乎同色
 * （CPU 侧实测只差 3.01/255）。
 */
const float PS_GAS_SEA_FOG_NEAR_GAIN = 4.0;

/** 最粗 / 最细一档涟漪波长（米）：与 `RIPPLE_COARSEST_M` / `RIPPLE_FINEST_M` 同值。 */
const float PS_GAS_RIPPLE_COARSEST_M = 450.0;
const float PS_GAS_RIPPLE_FINEST_M = 0.45;

/** 每档比上一档细多少倍：与 `RIPPLE_OCTAVE_RATIO` 同值。 */
const float PS_GAS_RIPPLE_RATIO = 0.1;

/** 相邻档的方向错角（弧度，37°）：与 `RIPPLE_OCTAVE_TURN_RAD` 同值。 */
const float PS_GAS_RIPPLE_TURN_RAD = 0.6457718;

/** T2 窗面中心一个像素的张角（弧度）：与 `RIPPLE_PIXEL_RAD` 同值。 */
const float PS_GAS_RIPPLE_PIXEL_RAD = 0.00417;

/** LOD 细端门限（像素）：1.5 px 以下关掉，3 px 全量。与 `RIPPLE_LOD_*` 同值。 */
const float PS_GAS_RIPPLE_LOD_MIN_PX = 1.5;
const float PS_GAS_RIPPLE_LOD_FULL_PX = 3.0;

/** LOD 粗端门限（像素）：一个波超过 150 px 只是整片明暗，210 px 处关掉。 */
const float PS_GAS_RIPPLE_LOD_COARSE_PX = 150.0;
const float PS_GAS_RIPPLE_LOD_COARSE_SPAN_PX = 60.0;

/** 单档内主 / 副正弦权重：与 `RIPPLE_OCTAVE_MAIN` / `RIPPLE_OCTAVE_FINE` 同值。 */
const float PS_GAS_RIPPLE_OCTAVE_MAIN = 0.68;
const float PS_GAS_RIPPLE_OCTAVE_FINE = 0.32;

/** 波谷相对海面深色的比例：与 `RIPPLE_TROUGH_SHARE` 同值。 */
const float PS_GAS_RIPPLE_TROUGH = 0.68;

/** 受光坡度：步长比例 / 量程 / 基准 / 幅度。与 `RIPPLE_SLOPE_*` / `SHEEN_*` 同值。 */
const float PS_GAS_RIPPLE_SLOPE_STEP = 0.25;
const float PS_GAS_RIPPLE_SLOPE_SCALE = 1.2;
const float PS_GAS_SHEEN_BASE = 0.88;
const float PS_GAS_SHEEN_RANGE = 0.24;

/** 云团分级：参考眼高 / 参考格边长（米）。与 `BLOB_REFERENCE_ALTITUDE_M` / `BLOB_CELL_NEAR_M` 同值。 */
const float PS_GAS_BLOB_REF_ALT_M = 6.0;
const float PS_GAS_BLOB_CELL_NEAR_M = 18.0;

/** 云团半径占格边长的下限 / 上限：与 `BLOB_RADIUS_MIN_SHARE` / `BLOB_RADIUS_MAX_SHARE` 同值。 */
const float PS_GAS_BLOB_RADIUS_MIN = 0.35;
const float PS_GAS_BLOB_RADIUS_MAX = 0.70;

/** 单团云不透明度基准 / 距离衰减（格边长倍数）：与 `CLOUD_OPACITY` / `BLOB_VISIBILITY_SHARE` 同值。 */
const float PS_GAS_CLOUD_OPACITY = 0.62;
const float PS_GAS_BLOB_VIS_SHARE = 6.2;

/** 逐团明暗：基准 / 幅度 / 背光系数 / 下限。与 `SHADE_*` / `BLOB_UNDERSIDE_SHADE` 同值。 */
const float PS_GAS_SHADE_BASE = 0.66;
const float PS_GAS_SHADE_RANGE = 0.60;
const float PS_GAS_SHADE_UNDERSIDE = 0.80;
const float PS_GAS_SHADE_FLOOR = 0.45;

/** 云墙噪声采样频率：与 `SKY_NOISE_CELLS` 同值。 */
const float PS_GAS_SKY_CELLS = 3.5;

/** 云墙亮度基准 / 随噪声起伏幅度：与 `SKY_LEVEL_BASE` / `SKY_LEVEL_RANGE` 同值。 */
const float PS_GAS_SKY_LEVEL_BASE = 0.82;
const float PS_GAS_SKY_LEVEL_RANGE = 0.34;

/** 云团受光亮度基准 / 起伏幅度：与 `BLOB_LIT_BASE` / `BLOB_LIT_RANGE` 同值。 */
const float PS_GAS_BLOB_LIT_BASE = 0.92;
const float PS_GAS_BLOB_LIT_RANGE = 0.16;

/** 海面上叠加的云团透明度份额：与 `SEA_BLOB_SHARE` 同值（海面要看得见）。 */
const float PS_GAS_SEA_BLOB_SHARE = 0.85;

/** 海面云团受光系数：与 `SEA_BLOB_LIT_LEVEL` 同值（它们挡住了向上的光）。 */
const float PS_GAS_SEA_BLOB_LIT = 0.86;

/** 抖动用途之间的整数步长：与 `SALT_STRIDE` 同值。 */
const int PS_GAS_SALT_STRIDE = 131;

/**
 * 云团格子的用途哈希（`[0,1)`）：同一格子按 `channel` 取到 5 个**互不相关**的抖动。
 *
 * 与 CPU 侧 `GasGiantSeaSkin.cellHash` 同形的**便宜版**：用途换成整数格偏移
 * （`x + s·131`、`y − s·262`、`z + s·393`）再走本文件已有的 32 位哈希。
 *
 * 为什么不用 64 位那条：本文件是"能在模拟器上编译"的简化版（见文件头的同源说明），
 * 云团抖动只需要"同输入同输出、均匀、互不相关"，不需要与 CPU 逐位相同 ——
 * 判据是同一颗天体在同一档换带时**云团不跳位**，那由 `channel` 的偏移量保证。
 *
 * @param cell 绝对格坐标（含眼高分级与平流偏移）
 * @param channel 用途编号：1 东 / 2 北 / 3 天顶 / 4 半径 / 5 不透明度
 * @param seed 天体种子
 * @return `[0, 1)` 的抖动
 */
float psGasCellHash(ivec3 cell, int channel, uint seed)
{
    ivec3 shifted = ivec3(
        cell.x + channel * PS_GAS_SALT_STRIDE,
        cell.y - channel * (PS_GAS_SALT_STRIDE * 2),
        cell.z + channel * PS_GAS_SALT_STRIDE * 3);
    return psHash01(shifted, seed);
}

/**
 * 命中点的当地 ENU 基（天体固定系）：`up` 归一化，`east = 极轴 × up`，`north = up × east`。
 *
 * 与 CPU 侧 `SurfaceGeo.enuOf` 同一个定义（`+Y` 极轴、`+Z` 本初子午线），
 * 极区按同一个 `PoleGuard.PARALLEL_DOT` 阈值（`cos 1.81° ≈ 0.9995`）换参考轴，
 * 否则 `cross` 在极点附近长度趋于 0、除零会得到 NaN 并把整片云染黑。
 *
 * @param upBody 当地天顶（天体固定系；不必单位化）
 * @param eastOut 输出东向单位向量
 * @param northOut 输出北向单位向量
 * @param upOut 输出天顶单位向量
 */
void psGasEnu(vec3 upBody, out vec3 eastOut, out vec3 northOut, out vec3 upOut)
{
    vec3 up = normalize(upBody);
    vec3 axis = vec3(0.0, 1.0, 0.0);
    if (abs(dot(axis, up)) > 0.9995)
    {
        // 极区没有绝对意义上的"东"：换 +X，再退到 +Z（与 CPU 的候选顺序一致）
        axis = vec3(1.0, 0.0, 0.0);
        if (abs(dot(axis, up)) > 0.9995) axis = vec3(0.0, 0.0, 1.0);
    }
    vec3 east = normalize(cross(axis, up));
    upOut = up;
    eastOut = east;
    northOut = cross(up, east);
}

// ─── 下降剖面（P2-B10，2026-11-30）──────────────────────────────────────────
//
// 与 CPU 侧 `atmosphere/GasGiantDescent.kt` 同式；只按气巨的数字（着色器拿不到
// 天体类别）。`planetSurface.glsl` 里有同名常量与函数，两处必须同值。

/** 云顶高程（米）：与 `GAS_GIANT_ONE_BAR_ALTITUDE_M` 同值。 */
const float PS_GAS_DECK_TOP_M = 85000.0;

/** 等温标高（米）：与 `DeepAtmosphereProfile.scaleHeightM` 的气巨值同值。 */
const float PS_GAS_DESCENT_SCALE_HEIGHT_M = 36900.0;

/** 云层厚度折合标高数：与 `DECK_THICKNESS_SCALE` 同值。 */
const float PS_GAS_DECK_THICKNESS_SCALE = 1.7;

/** 压暗比例：与 `DEPTH_DROP` / `BLUE_DROP` 同值。 */
const float PS_GAS_DESCENT_DEPTH_DROP = 0.25;
const float PS_GAS_DESCENT_BLUE_DROP = 0.18;

/** 云内的"白"（线性光）：与 `WHITEOUT_COLOR` 同值。 */
const float PS_GAS_WHITEOUT_R = 0.84;
const float PS_GAS_WHITEOUT_G = 0.86;
const float PS_GAS_WHITEOUT_B = 0.90;

/** 下降剖面：`vec3(亮度系数, 蓝通道系数, 白化比例)`。 */
vec3 psGasDescent(float eyeAltitudeM)
{
    float h = max(eyeAltitudeM, 0.0);
    float column = exp(-h / PS_GAS_DESCENT_SCALE_HEIGHT_M);
    float cloudBase = PS_GAS_DECK_TOP_M - PS_GAS_DECK_THICKNESS_SCALE * PS_GAS_DESCENT_SCALE_HEIGHT_M;
    float white = clamp((h - cloudBase) / (PS_GAS_DECK_TOP_M - cloudBase), 0.0, 1.0);
    return vec3(
        1.0 - PS_GAS_DESCENT_DEPTH_DROP * column,
        1.0 - (PS_GAS_DESCENT_DEPTH_DROP + PS_GAS_DESCENT_BLUE_DROP) * column,
        white);
}

/** 把下降剖面作用到颜色上（先衰减再白化）。 */
vec3 psGasApplyDescent(vec3 color, float eyeAltitudeM)
{
    vec3 descent = psGasDescent(eyeAltitudeM);
    vec3 dimmed = color * vec3(descent.x, descent.x, descent.y);
    vec3 white = vec3(PS_GAS_WHITEOUT_R, PS_GAS_WHITEOUT_G, PS_GAS_WHITEOUT_B);
    return mix(dimmed, white, descent.z);
}

/**
 * 单档涟漪波高（−1–1）：两对互相斜交的正弦，档与档之间方向转 37°。
 *
 * @param hitEN 命中点相对眼的东 / 北米数
 * @param wavelengthM 该档波长（米）
 * @param octave 档位序号
 */
float psGasRippleOctave(vec2 hitEN, float wavelengthM, int octave)
{
    vec2 uv = hitEN / wavelengthM;
    float angle = float(octave) * PS_GAS_RIPPLE_TURN_RAD;
    float cosTurn = cos(angle);
    float sinTurn = sin(angle);
    vec2 turned = vec2(uv.x * cosTurn - uv.y * sinTurn, uv.x * sinTurn + uv.y * cosTurn);
    float waveA = sin(turned.x * 3.1 + turned.y * 1.7) * sin(turned.y * 2.9 - turned.x * 1.3);
    float waveB = sin(turned.x * 6.7 - turned.y * 4.3) * sin(turned.y * 5.3 + turned.x * 3.9);
    return PS_GAS_RIPPLE_OCTAVE_MAIN * waveA + PS_GAS_RIPPLE_OCTAVE_FINE * waveB;
}

/**
 * 波高场（−1–1）：四档**固定物理波长**（450 / 45 / 4.5 / 0.45 m），按"占几个屏幕像素"做 LOD。
 *
 * 与 CPU 侧 `GasGiantSeaSkin.rippleHeight` 同形：细端亚像素关掉（闪烁源），
 * 粗端一个波占满窗面也关掉（否则只是整片明暗，还会抢走归一化权重）。
 *
 * @param hitEN 命中点相对眼的东 / 北米数
 * @param distanceM 眼到命中点的距离（米）
 */
float psGasRippleHeight(vec2 hitEN, float distanceM)
{
    float sum = 0.0;
    float weightSum = 0.0;
    float wavelength = PS_GAS_RIPPLE_COARSEST_M;
    for (int octave = 0; octave < 4; octave++)
    {
        float featurePixels = wavelength / max(distanceM, 1e-3) / PS_GAS_RIPPLE_PIXEL_RAD;
        float fineIn = clamp(
            (featurePixels - PS_GAS_RIPPLE_LOD_MIN_PX) /
                (PS_GAS_RIPPLE_LOD_FULL_PX - PS_GAS_RIPPLE_LOD_MIN_PX),
            0.0,
            1.0);
        float coarseOut = clamp(
            (PS_GAS_RIPPLE_LOD_COARSE_PX - featurePixels) / PS_GAS_RIPPLE_LOD_COARSE_SPAN_PX,
            0.0,
            1.0);
        float weight = fineIn * coarseOut;
        if (weight > 0.0)
        {
            sum += weight * psGasRippleOctave(hitEN, wavelength, octave);
            weightSum += weight;
        }
        wavelength *= PS_GAS_RIPPLE_RATIO;
    }
    return (weightSum <= 0.0) ? 0.0 : clamp(sum / weightSum, -1.0, 1.0);
}

/**
 * 单级云团（8 片格子）的累积不透明度与逐团明暗。
 *
 * @param rayLocal 单位视线（当地 ENU）
 * @param eyeAltitudeM 眼相对流体层顶的高程（米）
 * @param seed 天体种子
 * @param cellM 该级的格边长（米）
 * @param alphaOut 输出累积不透明度
 * @param shadeOut 输出逐团明暗（未归一化时为 1）
 */
void psGasBlobOctave(
    vec3 rayLocal,
    float eyeAltitudeM,
    uint seed,
    float cellM,
    out float alphaOut,
    out float shadeOut)
{
    int baseZ = int(floor(eyeAltitudeM / cellM));
    float accumulated = 0.0;
    float shadeSum = 0.0;
    float shadeWeight = 0.0;
    for (int cellX = -1; cellX <= 0; cellX++)
    {
        for (int cellY = -1; cellY <= 0; cellY++)
        {
            for (int cellZOffset = -1; cellZOffset <= 0; cellZOffset++)
            {
                ivec3 cell = ivec3(cellX, cellY, baseZ + cellZOffset);
                float jitterEast = 0.15 + 0.70 * psGasCellHash(cell, 1, seed);
                float jitterNorth = 0.15 + 0.70 * psGasCellHash(cell, 2, seed);
                float jitterUp = 0.15 + 0.70 * psGasCellHash(cell, 3, seed);
                float centerEast = (float(cellX) + jitterEast) * cellM;
                float centerNorth = (float(cellY) + jitterNorth) * cellM;
                // 格心用绝对高程再减眼高：云团不跟着玩家升降，而是玩家穿过它们
                float centerUp = (float(baseZ + cellZOffset) + jitterUp) * cellM - eyeAltitudeM;
                float radius =
                    mix(PS_GAS_BLOB_RADIUS_MIN, PS_GAS_BLOB_RADIUS_MAX, psGasCellHash(cell, 4, seed)) * cellM;
                float alongM = centerEast * rayLocal.x + centerNorth * rayLocal.y + centerUp * rayLocal.z;
                // 整团在眼睛背后：跳过（否则"背后的云"会被算进不透明度）
                if (alongM <= 0.0) continue;
                float perpendicularSquared =
                    centerEast * centerEast + centerNorth * centerNorth + centerUp * centerUp - alongM * alongM;
                float radiusSquared = radius * radius;
                if (perpendicularSquared >= radiusSquared) continue;
                float q = sqrt(max(perpendicularSquared, 0.0) / radiusSquared);
                float core = 1.0 - q * q;
                float visibility = exp(-alongM / (cellM * PS_GAS_BLOB_VIS_SHARE));
                float opacityJitter = psGasCellHash(cell, 5, seed);
                float alpha = core * core * (PS_GAS_CLOUD_OPACITY * (0.7 + 0.6 * opacityJitter)) * visibility;
                // 逐团明暗：团心最亮、往边缘压暗；团在眼上方时是背光面
                float facing = (centerUp >= 0.0) ? PS_GAS_SHADE_UNDERSIDE : 1.0;
                float shade = (PS_GAS_SHADE_BASE + PS_GAS_SHADE_RANGE * core) * facing;
                accumulated += alpha * (1.0 - accumulated);
                shadeSum += shade * alpha;
                shadeWeight += alpha;
            }
        }
    }
    alphaOut = clamp(accumulated, 0.0, 1.0);
    shadeOut = (shadeWeight <= 1e-9) ? 1.0 : clamp(shadeSum / shadeWeight, PS_GAS_SHADE_FLOOR, 1.0);
}

/**
 * 云团场：按眼高做 2 的幂分级 + 两级交叉淡化（与 CPU 侧 `GasGiantSeaSkin.blobField` 同形）。
 *
 * @param rayLocal 单位视线（当地 ENU）
 * @param eyeAltitudeM 眼相对流体层顶的高程（米）
 * @param seed 天体种子
 * @param alphaOut 输出累积不透明度
 * @param shadeOut 输出逐团明暗
 */
void psGasBlobField(
    vec3 rayLocal,
    float eyeAltitudeM,
    uint seed,
    out float alphaOut,
    out float shadeOut)
{
    float altitude = max(eyeAltitudeM, PS_GAS_BLOB_REF_ALT_M);
    float level = log2(altitude / PS_GAS_BLOB_REF_ALT_M);
    float levelIndex = floor(level);
    float blend = clamp(level - levelIndex, 0.0, 1.0);
    float cellNear = PS_GAS_BLOB_CELL_NEAR_M * pow(2.0, levelIndex);

    float accumulated = 0.0;
    float shadeSum = 0.0;
    float shadeWeight = 0.0;

    float weightNear = 1.0 - blend;
    if (weightNear > 0.0)
    {
        float octaveAlpha;
        float octaveShade;
        psGasBlobOctave(rayLocal, eyeAltitudeM, seed, cellNear, octaveAlpha, octaveShade);
        float alpha = octaveAlpha * weightNear;
        if (alpha > 0.0)
        {
            accumulated = alpha + accumulated * (1.0 - alpha);
            shadeSum += octaveShade * alpha;
            shadeWeight += alpha;
        }
    }
    if (blend > 0.0)
    {
        float octaveAlpha;
        float octaveShade;
        psGasBlobOctave(rayLocal, eyeAltitudeM, seed, cellNear * 2.0, octaveAlpha, octaveShade);
        float alpha = octaveAlpha * blend;
        if (alpha > 0.0)
        {
            accumulated = alpha + accumulated * (1.0 - alpha);
            shadeSum += octaveShade * alpha;
            shadeWeight += alpha;
        }
    }
    alphaOut = clamp(accumulated, 0.0, 1.0);
    shadeOut = (shadeWeight <= 1e-9) ? 1.0 : clamp(shadeSum / shadeWeight, PS_GAS_SHADE_FLOOR, 1.0);
}

/**
 * 贴身云团的累积不透明度（0–1）：`psGasBlobField` 的薄封装（保留旧签名）。
 *
 * @param rayLocal 单位视线（当地 ENU）
 * @param eyeAltitudeM 眼相对流体层顶的高程（米）
 * @param seed 天体种子
 */
float psGasCloudAlpha(vec3 rayLocal, float eyeAltitudeM, uint seed)
{
    float alpha;
    float shade;
    psGasBlobField(rayLocal, eyeAltitudeM, seed, alpha, shade);
    return alpha;
}

/**
 * 光谱液态海面（脚下 / 到地平线）：与 CPU 侧 `GasGiantSeaSkin.seaColorInto` 同形。
 *
 * @param rayLocal 单位视线（当地 ENU）
 * @param distanceM 眼到命中点的距离（米）
 * @param eyeAltitudeM 眼相对流体层顶的高程（米）
 * @param seaColor 海面深色（p0）
 * @param highlightColor 涟漪亮部（p1）
 * @param cloudLitColor 云受光色（p2）
 * @param cloudWallColor 云墙色（p4）
 * @param seed 天体种子
 */
vec3 psGasSea(
    vec3 rayLocal,
    float distanceM,
    float eyeAltitudeM,
    vec3 seaColor,
    vec3 highlightColor,
    vec3 cloudLitColor,
    vec3 cloudWallColor,
    uint seed)
{
    // 涟漪用"命中点相对眼的米数"而不是 direction × R/λ：贴地时后者是 1e6 量级，
    // float32 在那个量级没有小数位（与 CPU 侧同一条理由）。
    vec2 hitEN = rayLocal.xy * distanceM;
    float crest = 0.5 + 0.5 * psGasRippleHeight(hitEN, distanceM);
    float slopeStep = PS_GAS_RIPPLE_FINEST_M * PS_GAS_RIPPLE_SLOPE_STEP;
    float slope =
        psGasRippleHeight(hitEN + vec2(slopeStep, 0.0), distanceM) -
        psGasRippleHeight(hitEN - vec2(slopeStep, 0.0), distanceM);
    float sheen = 0.5 + 0.5 * clamp(slope / PS_GAS_RIPPLE_SLOPE_SCALE, -1.0, 1.0);

    // 波谷 → 波峰两档颜色，再乘受光系数（旧版只混 34% 向亮部，sRGB 差 6 级 ⇒ 看不出波）
    vec3 trough = seaColor * PS_GAS_RIPPLE_TROUGH;
    float light = PS_GAS_SHEEN_BASE + PS_GAS_SHEEN_RANGE * sheen;
    vec3 sea = (trough + (highlightColor - trough) * crest) * light;
    // 距离雾：远处液面渐进成云墙色 —— 它同时承担"液面与气体之间没有硬地平线"这一条。
    // 特征距离随眼高缩短（与 `GasGiantDescent.seaFogDistanceM` 同式）：越靠云底，气柱越长，
    // 液面被云打淡得越厉害。写死 900 m 时 3 km 与 20 km 几乎同色。
    float gasCloudBase = PS_GAS_DECK_TOP_M - PS_GAS_DECK_THICKNESS_SCALE * PS_GAS_DESCENT_SCALE_HEIGHT_M;
    float gasDeckRatio = clamp(max(eyeAltitudeM, 0.0) / gasCloudBase, 0.0, 1.0);
    float fogDistance = PS_GAS_SEA_FOG_M * (1.0 + PS_GAS_SEA_FOG_NEAR_GAIN * (1.0 - gasDeckRatio));
    float fog = (1.0 - exp(-distanceM / fogDistance)) * PS_GAS_SEA_FOG_MAX;
    sea = mix(sea, cloudWallColor, fog);
    // 眼与海面之间的云团：低头也要看见云，所以海面路径也要叠一次（带逐团明暗）。
    float blobAlpha;
    float blobShade;
    psGasBlobField(rayLocal, eyeAltitudeM, seed, blobAlpha, blobShade);
    float alpha = blobAlpha * PS_GAS_SEA_BLOB_SHARE;
    vec3 result = mix(sea, cloudLitColor * PS_GAS_SEA_BLOB_LIT * blobShade, alpha);
    return psGasApplyDescent(result, eyeAltitudeM);
}

/**
 * 地平线以上的天空：**完全不透明的云墙** + 贴身云团（与 CPU 侧 `skyColorInto` 同形）。
 *
 * 返回值恒不透明 ⇒ 气巨的天空里没有星空、没有太阳。这是用户口径的硬要求
 * （"天空完全被体积云遮盖"），不是漏画。
 *
 * @param rayBody 视线（天体坐标系，单位）
 * @param rayLocal 同一视线在当地的 ENU 分量
 * @param eyeAltitudeM 眼相对流体层顶的高程（米）
 * @param cloudLitColor 云受光色（p2）
 * @param cloudWallColor 云墙色（p4）
 * @param seed 天体种子
 */
vec3 psGasSky(
    vec3 rayBody,
    vec3 rayLocal,
    float eyeAltitudeM,
    vec3 cloudLitColor,
    vec3 cloudWallColor,
    uint seed)
{
    float variation = psFbm2(rayBody * PS_GAS_SKY_CELLS, seed);
    float level = PS_GAS_SKY_LEVEL_BASE + PS_GAS_SKY_LEVEL_RANGE * variation;
    vec3 sky = cloudWallColor * level;
    float blobAlpha;
    float blobShade;
    psGasBlobField(rayLocal, eyeAltitudeM, seed, blobAlpha, blobShade);
    float lit = (PS_GAS_BLOB_LIT_BASE + PS_GAS_BLOB_LIT_RANGE * variation) * blobShade;
    return psGasApplyDescent(mix(sky, cloudLitColor * lit, blobAlpha), eyeAltitudeM);
}

// ─── 主函数：端口顺序与 `planetSurface.glsl` **完全一致** ────────────────────
// V1（2026-11-27）：末尾 `cloudDeck / cloudDeckEdge / ozoneTau` 对应 `.usda` 的
// `Default_48 / 49 / 50`；形参之间不留注释，`PlanetSurfaceShaderParityTest` 按正则锁顺序。
void planetSurface(
    vec3 fragPos,
    vec3 quadCenterRel,
    vec3 quadRight,
    vec3 quadUp,
    vec3 centerDirStage,
    vec3 toBodyX,
    vec3 toBodyY,
    vec3 toBodyZ,
    vec3 sunDirBody,
    vec3 p0,
    vec3 p1,
    vec3 p2,
    vec3 p3,
    vec3 p4,
    float radiusM,
    float eyeDistanceM,
    float footprintM,
    float amplitudeM,
    float metersPerUnit,
    float seaLevel01,
    float seaLevelM,
    float cloudCoverage,
    float seed0,
    float seed1,
    float seed2,
    float seed3,
    float kind,
    float bandFrequency,
    float bandTurbulence,
    float stormStrength,
    float hasAtmosphere,
    float debugMode,
    vec3 hazeColor,
    vec3 probeTexColor,
    vec3 probeUvColor,
    vec3 probeDemColor,
    vec3 probeDemMapColor,
    vec3 probeDemNorth,
    vec3 probeDemSouth,
    vec3 probeDemEast,
    vec3 probeDemWest,
    float demRealElevation,
    vec3 probeAlbedoColor,
    vec3 landformCraterLarge,
    vec3 landformCraterSmall,
    vec3 landformCanyon,
    vec3 landformVolcano,
    vec3 landformDune,
    vec3 cloudDeck,
    vec3 cloudDeckEdge,
    vec3 ozoneTau,
    float sunHalfAngleDeg,
    out vec3 colorOut)
{
    // 种子：真机版拼 4×16 位。这里只取 32 位的混合值即可（不求同源）。
    uint shapeSeed = (uint(seed3) << 16u) | uint(seed2);
    shapeSeed ^= ((uint(seed1) << 16u) | uint(seed0)) * 0x9E3779B1u;
    uint ridgeSeed = shapeSeed ^ 0x40046AA8u;
    // 地貌种子必须**完整 64 位**、且拼法与真机版 / CPU 一致（seed0 最高 16 位）：
    // 高度场可以不求同源，但"坑在哪"必须与 CPU 撞到的是同一处（P2-B5b）。
    uvec2 landformSeed = uvec2(
        (uint(seed0) << 16u) | uint(seed1),
        (uint(seed2) << 16u) | uint(seed3));

    vec3 rayStage = normalize(quadCenterRel + fragPos.x * 2.0 * quadRight + fragPos.y * 2.0 * quadUp);
    // ─── 26：逐片元参数 `fragPos` 本身（BUG-0154 §10.6 取证档）─────────────
    // R = fragPos.x + 0.5、G = fragPos.y + 0.5、B = 1（标记"这一档真的跑了"）。
    // 正常：单位四边形 ⇒ R/G 各自在窗内从 0 连续变到 1（窗内是二维渐变）。
    // 整窗恒一个值 ⇒ 端口 0（节点图 `Position`）给到 Custom Function 的不是逐片元量，
    // 此时 15/16 两档的"视线恒定"都是它的下游症状，不是求交算错。
    if (debugMode > 25.5 && debugMode < 26.5)
    {
        colorOut = vec3(fragPos.x + 0.5, fragPos.y + 0.5, 1.0);
        return;
    }

    // ─── 27：`gl_FragCoord` 是不是逐片元的（BUG-0154 §10.7 通道体检）─────────────
    // R = x/1024、G = y/1024、B = 0.25。满窗平滑斜坡 ⇒ 片元坐标可用；
    // 整窗一个值 ⇒ 连它都拿不到，这一版 GPU 路径只能放弃。
    if (debugMode > 26.5 && debugMode < 27.5)
    {
        colorOut = vec3(gl_FragCoord.x / 1024.0, gl_FragCoord.y / 1024.0, 0.25);
        return;
    }
    vec3 centerStage = centerDirStage * eyeDistanceM;
    float radius = max(radiusM, 1.0);
    // 眼睛离地表的高度（米）：天空亮度 ∝ exp(−h/H)，没有这一项 60 km 与 0 m 同色（BUG-0137）。
    float eyeAltitudeM = max(eyeDistanceM - radius, 0.0);
    // 眼睛在天体坐标系下的位置（米）：云壳求交要用它。
    // `centerStage` 是「眼 → 天体中心」，眼睛相对球心的位置是它的反向（少个负号云就永远求不到交点）。
    // 2026-11-21 上移到求交之前：**天空射线也要积分云**（BUG-0167 根因 D）。
    vec3 camBody = -vec3(dot(centerStage, toBodyX), dot(centerStage, toBodyY), dot(centerStage, toBodyZ));
    // 云噪声种子（与 `planetSurface.glsl` 同一条 xor 约定，换带时不换云形）。
    uint cloudSeed = shapeSeed ^ 0x9E3779B9u;

    float b = dot(rayStage, centerStage);
    vec3 oc = centerStage;
    float cTerm = dot(oc, oc) - radius * radius;
    float discriminant = b * b - cTerm;

    vec3 rayBody = normalize(vec3(dot(rayStage, toBodyX), dot(rayStage, toBodyY), dot(rayStage, toBodyZ)));

    // ─── 调试档（与真机版同一套语义）───
    if (debugMode > 3.5 && debugMode < 4.5)
    {
        colorOut = vec3(1.0, 0.0, 1.0);
        return;
    }
    if (debugMode > 4.5 && debugMode < 5.5)
    {
        colorOut = clamp(vec3(footprintM / 256.0, amplitudeM / 8000.0, metersPerUnit * 3.0), vec3(0.0), vec3(1.0));
        return;
    }
    if (debugMode > 5.5 && debugMode < 6.5)
    {
        colorOut = sunDirBody * 0.5 + vec3(0.5);
        return;
    }
    if (debugMode > 6.5 && debugMode < 7.5)
    {
        colorOut = clamp(vec3(cloudCoverage, seaLevel01, kind), vec3(0.0), vec3(1.0));
        return;
    }
    if (debugMode > 2.5 && debugMode < 3.5)
    {
        colorOut = psSky(rayBody, sunDirBody, eyeAltitudeM, hasAtmosphere, hazeColor, ozoneTau, sunHalfAngleDeg, cloudCoverage);
        return;
    }
    // 33 = **轨道临边辉光项本身**（P2 取证，2026-12-05）：
    // 盘外那圈大气散射单独出图，其余一律黑。它与 `debug 3`（纯天空）的差只来自这一项，
    // 所以"这圈多厚、多亮、昼面有没有、夜面是不是黑的"都能直接读数，不用再猜盘面边缘在哪。
    if (debugMode > 32.5 && debugMode < 33.5)
    {
        colorOut = (hasAtmosphere > 0.5 && kind < 0.5)
            ? psOrbitLimbGlow(rayBody, camBody, radius, sunDirBody, hazeColor)
            : vec3(0.0);
        return;
    }

    // ─── 30–32：云带 / 天空射线的三道体检（V2b，2026-11-27）───────────────
    // 为什么必须有这三档：`debug 0` 与 `debug 3` 在天空像素上**逐字节相同**（BUG-0167 §23），
    // 而地面像素有云影 ⇒ 云带区间或体积密度这两步里有一处在设备上返回了 0。
    // 只看最终色分不开"端口没到 / 区间无效 / 密度为 0"，所以三档各给一段中间量。
    // 三档都在求交之前，天空像素（没打到球）同样能读到。
    // 30 = 云带端口：R = 下沿 / 20 km、G = 上沿 / 40 km、B = 带边软起落 / 4 km。
    //      地球档应读线性 (0.10, 0.325, 0.15)；全黑 = 端口没到（不是"云带在地面"）。
    if (debugMode > 29.5 && debugMode < 30.5)
    {
        colorOut = psCloudDeckPortDebug(cloudDeck, cloudDeckEdge.xy);
        return;
    }
    // 31 = 天空射线在云带里的区间：R = 进入距离 / 60 km、G = 区间长度 / 120 km、B = 1 = 区间无效。
    if (debugMode > 30.5 && debugMode < 31.5)
    {
        colorOut = psCloudSlabDebug(camBody, rayBody, radius, cloudDeck);
        return;
    }
    // 32 = 天空射线 8 个步中点的体积密度：R = 平均、G = 最大、B = 昼夜因子。
    //      这一档把"区间有效但采不到云"分成剖面（云带高度）与形状场（包络 / 云塔）两半。
    if (debugMode > 31.5 && debugMode < 32.5)
    {
        colorOut = psCloudRaySampleDebug(
            camBody, rayBody, radius, footprintM, cloudCoverage, cloudSeed ^ (1u * 0x9E3779B9u),
            cloudDeck, cloudDeckEdge.xy, sunDirBody);
        return;
    }
    // ─── 14–16：求交输入体检（BUG-0154：贴地时"整窗都判成没打到球"）───
    // 这三档必须在**求交之前**返回，否则"没命中"这件事本身会把读数藏起来。
    // ─── 14–17：求交输入体检（BUG-0154：贴地时"整窗都判成没打到球"）───
    // 这四档必须在**求交之前**返回，否则"没命中"这件事本身会把读数藏起来。
    // 读数约定：颜色 = 分量 × 0.5 + 0.5（0.5 = 0、1.0 = +1、0.0 = −1）。
    if (debugMode > 13.5 && debugMode < 14.5)
    {
        // 14 = 常量色（0.25, 0.5, 0.75）：判"设备上跑的是不是这份源码"+"输出有没有走色彩管线"。
        // 正常读法：约 (137, 188, 226)（线性 → sRGB 编码后）；若是纯 (64,128,191) 说明没做编码。
        colorOut = vec3(0.25, 0.5, 0.75);
        return;
    }
    if (debugMode > 14.5 && debugMode < 15.5)
    {
        // 15 = 每像素视线方向（Stage，单位向量）：R=x、G=y、B=z。
        // 正常读法：窗朝前 ⇒ B 接近 0（−z 方向）；G < 0.5 说明在往下看（能打到地面）。
        colorOut = rayStage * 0.5 + vec3(0.5);
        return;
    }
    if (debugMode > 15.5 && debugMode < 16.5)
    {
        // 16 = 「眼→球心」方向（Stage，单位向量）：R=x、G=y、B=z。
        // 正常读法：贴地站在星球上 ⇒ 球心在正下方 ⇒ G ≈ 0（y=−1）。
        colorOut = centerDirStage * 0.5 + vec3(0.5);
        return;
    }
    if (debugMode > 16.5 && debugMode < 17.5)
    {
        // 17 = 窗心方向（眼→窗心，归一化）× 0.5 + 0.5，以及 B = disc ≥ 0。
        // 正常读法：窗心在正前方 ⇒ R≈0.5、G≈0.5、B 看这一像素打没打到球。
        vec3 windowCenterDir = normalize(quadCenterRel) * 0.5 + vec3(0.5);
        colorOut = vec3(
            clamp(windowCenterDir.x, 0.0, 1.0),
            clamp(windowCenterDir.y, 0.0, 1.0),
            (discriminant >= 0.0) ? 1.0 : 0.0);
        return;
    }

    // ─── 18：贴图 → Custom Function 连线的**求值阶段**（ADR-0024 §4 的 P0）───
    // 颜色原样输出的是**经连线**进来的 `ProbeImage` 采样结果，UV 由 object 空间 position 现造。
    // 判据：窗内出现**逐像素棋盘** ⇒ 这条连线在片元阶段求值 ⇒ 方案 C 成立；
    //       只出现四角之间的**平滑渐变** ⇒ 退化成顶点插值 ⇒ 转 ADR-0024 §6 的 P0′。
    // 也必须写在求交之前（这条出口与命中与否无关）。
    if (debugMode > 17.5 && debugMode < 18.5)
    {
        colorOut = probeTexColor;
        return;
    }

    // ─── 19：节点图算的 uv 与着色器自己的 uv **逐像素对拍**（ADR-0024 §4 的 P1 第一步）───
    // 单帧即可判定，不需要另拍一张参考图：
    //   纯绿 = 命中，且两侧 uv 差 ≤ 5e-4（≈ 2048 宽等距柱状图的 1 个纹素）
    //   红   = 命中但差超阈值，R = clamp(差值 × 1000)
    //   深蓝 = 这一像素没打到球（不参与对拍）
    //   品红 = 节点图给的不是有限值（常量没写进来 / 节点链断了 / 除零）
    // 阈值 5e-4 对应 `EarthSkin` 的 2048 宽 DEM：1 / 2048 = 4.88e-4。
    if (debugMode > 18.5 && debugMode < 19.5)
    {
        vec2 uvGraph = probeUvColor.xy;
        bool graphFinite = (uvGraph.x == uvGraph.x) && (uvGraph.y == uvGraph.y) &&
            abs(uvGraph.x) < 4.0 && abs(uvGraph.y) < 4.0;
        float tDebug = b - sqrt(max(discriminant, 0.0));
        if (discriminant < 0.0 || tDebug <= 0.0)
        {
            colorOut = vec3(0.02, 0.02, 0.35);
            return;
        }
        if (!graphFinite)
        {
            colorOut = vec3(1.0, 0.0, 1.0);
            return;
        }
        // 与主路径同一个算式（同一套 float32 运算、同一个经纬度口径）：
        // 节点图侧算错一项，这里就会整窗发红。
        vec3 toCenterDebug = rayStage * tDebug - centerStage;
        vec3 dirBody = normalize(vec3(
            dot(toCenterDebug, toBodyX), dot(toCenterDebug, toBodyY), dot(toCenterDebug, toBodyZ)));
        float latDebug = asin(clamp(dirBody.y, -1.0, 1.0));
        float lonDebug = atan(dirBody.x, dirBody.z);
        vec2 uvShader = vec2(lonDebug / (2.0 * PS_PI) + 0.5, 0.5 - latDebug / PS_PI);
        float du = abs(uvGraph.x - uvShader.x);
        du = min(du, 1.0 - du);
        float dv = abs(uvGraph.y - uvShader.y);
        float errUv = max(du, dv);
        colorOut = (errUv <= 5e-4)
            ? vec3(0.0, 1.0, 0.0)
            : vec3(clamp(errUv * 1000.0, 0.0, 1.0), 0.0, 0.0);
        return;
    }

    // ─── 20：P2 —— 节点图**采到的** DEM 灰度（ADR-0024 §4 的 P2）───────────────
    // 这一档不参与命中判定，所以只按"打到球没有"分色：
    //   打到球 = 灰度（0 = DEM 最低点、1 = 最高点）
    //   未命中 = 深蓝（与 19 同一个色，便于两块窗并排时区分"没画"与"画了黑的"）
    // 判据写在 ADR-0024 §12：形状要能认出大陆 / 海盆；南北颠倒或左右镜像 = uv 链或采样器方向错。
    if (debugMode > 19.5 && debugMode < 20.5)
    {
        if (discriminant < 0.0 || b - sqrt(max(discriminant, 0.0)) <= 0.0)
        {
            colorOut = vec3(0.02, 0.02, 0.35);
            return;
        }
        colorOut = vec3(probeDemColor.r);
        return;
    }

    // ─── 21：贴图灰度是不是**sRGB→线性解码**过的（标定档，只验一次）───────────
    // 采样值原样输出时，"采样解码 sRGB + 输出编码 sRGB"两次变换互相抵消，看不出中间做过什么。
    // 乘 0.5 把两次变换分开：
    //   原始字节直通   ⇒ 屏幕 ≈ 255·srgb(0.5·g)
    //   sRGB→线性解码 ⇒ 屏幕 ≈ 255·srgb(0.5·srgb_to_linear(g))
    // 用 `probeDemRamp.png`（0/36/73/109/146/182/219/255 八条灰带）读一次即可定论，
    // 结论写进 `DEM_GRAY_IS_SRGB`。
    if (debugMode > 20.5 && debugMode < 21.5)
    {
        colorOut = vec3(probeDemColor.r * 0.5);
        return;
    }

    // ─── 22：整幅 DEM 预览（P2 追加档）─────────────────────────────────────
    // 与 20 档同一张图、同一个采样器，但 uv 由 object 空间 position 铺满整张等距柱状图
    // （节点图里 `DemMapPreview` 那条链）。20 档用的是**物理 uv**，探针只有 1.6 m 宽，
    // 近地 / 整星预置下都只覆盖不到一个纹素 ⇒ 必然是一块纯灰，判不出海陆。
    // 判据：能认出大陆 / 海盆，且北半球在上、经度自左向右增大；
    //       出现南北颠倒或左右镜像 ⇒ `DemMapV` 的 0.5 − y 或 `EarthSkin.uvOf` 口径不一致。
    if (debugMode > 21.5 && debugMode < 22.5)
    {
        colorOut = vec3(probeDemMapColor.r);
        return;
    }

    // ─── 23：N1 的四个邻域采样是否真的采到了**不同的**纹素（P3 铺设验收）──────
    // 输出 `0.5 + 40·(北 − 中心)`：恒灰 128 = 四个采样点落在同一个纹素（偏移没生效），
    // 出现明暗块 = 邻域真的采到了别处。缩放 40 是因为一个纹素内的灰度差只有几个字节。
    if (debugMode > 22.5 && debugMode < 23.5)
    {
        if (discriminant < 0.0 || b - sqrt(max(discriminant, 0.0)) <= 0.0)
        {
            colorOut = vec3(0.02, 0.02, 0.35);
            return;
        }
        float delta = probeDemNorth.r - probeDemColor.r;
        colorOut = vec3(clamp(0.5 + delta * 40.0, 0.0, 1.0));
        return;
    }

    // ─── 24：`demRealElevation` 是否真的写进了着色器（P3 连线判据）───────────
    // 纯白 = 1（真实高程档）/ 纯黑 = 0（程序化档）。写错端口或没写时两者都不会出现。
    if (debugMode > 23.5 && debugMode < 24.5)
    {
        colorOut = vec3(demRealElevation);
        return;
    }

    // ─── 25：中心 / 北 / 东三个 DEM 采样原样输出（R / G / B）─────────────────
    // 用来核对"邻域采样是否正好落在相邻纹素"：屏上字节按 §4.0.16 解回线性值，
    // 与 Python 直接读同一张高程图在 (u, v ± 1/1024) / (u + 1/2048, v) 处的字节对比。
    // 三通道相同 = 邻域偏移没生效；三通道互不相同且与真值一致 = 偏移与 5 次绑定都对。
    if (debugMode > 24.5 && debugMode < 25.5)
    {
        colorOut = vec3(probeDemColor.r, probeDemNorth.r, probeDemEast.r);
        return;
    }

    // 没打到球：天空。
    if (discriminant < 0.0)
    {
        if (debugMode > 0.5 && debugMode < 1.5) { colorOut = vec3(0.0); return; }
        // 气巨 / 冰巨：天空是**完全不透明的云墙**（气巨外观的 `cloudCoverage` 是 0，
        // 套 `psApplySkyCloudDecks` 等于没云，所以必须在它之前 return）。
        if (kind > 0.5)
        {
            if (eyeAltitudeM > PS_GAS_DECK_TOP_M)
            {
                // 太空：盘外是真空 + 贴着剪影的一圈散射光（BUG-0278 修复，与主版逐行同义）。
                colorOut = psOrbitLimbGlow(rayBody, camBody, radius, sunDirBody, hazeColor);
                return;
            }
            vec3 eastG;
            vec3 northG;
            vec3 upG;
            psGasEnu(-camBody, eastG, northG, upG);
            vec3 rayLocalG = vec3(dot(rayBody, eastG), dot(rayBody, northG), dot(rayBody, upG));
            colorOut = psGasSky(rayBody, rayLocalG, eyeAltitudeM, p2, p4, shapeSeed);
            return;
        }
        colorOut = psSky(rayBody, sunDirBody, eyeAltitudeM, hasAtmosphere, hazeColor, ozoneTau, sunHalfAngleDeg, cloudCoverage);
        // 轨道视角：盘边外那圈薄蓝（只在有大气时加）。放在云之前：云是盘面上的东西，
        // 不该盖住盘外那圈大气；这一项只对"没打到球"的射线有值。
        if (hasAtmosphere > 0.5)
        {
            colorOut += psOrbitLimbGlow(rayBody, camBody, radius, sunDirBody, hazeColor);
        }
        // 大气内的天空射线也积分云（BUG-0167 根因 D）。
        if (eyeAltitudeM < PS_SKY_CLOUD_MAX_ALTITUDE_M)
        {
            colorOut = psApplySkyCloudDecks(
                colorOut, camBody, rayBody, radius, footprintM, cloudCoverage, sunDirBody, hazeColor, cloudSeed, cloudDeck, cloudDeckEdge.xy);
        }
        return;
    }

    float tHit = b - sqrt(discriminant);
    if (tHit <= 0.0)
    {
        if (debugMode > 0.5 && debugMode < 1.5) { colorOut = vec3(0.0); return; }
        // 气巨 / 冰巨：天空是**完全不透明的云墙**（气巨外观的 `cloudCoverage` 是 0，
        // 套 `psApplySkyCloudDecks` 等于没云，所以必须在它之前 return）。
        if (kind > 0.5)
        {
            if (eyeAltitudeM > PS_GAS_DECK_TOP_M)
            {
                // 太空：盘外是真空 + 贴着剪影的一圈散射光（BUG-0278 修复，与主版逐行同义）。
                colorOut = psOrbitLimbGlow(rayBody, camBody, radius, sunDirBody, hazeColor);
                return;
            }
            vec3 eastG;
            vec3 northG;
            vec3 upG;
            psGasEnu(-camBody, eastG, northG, upG);
            vec3 rayLocalG = vec3(dot(rayBody, eastG), dot(rayBody, northG), dot(rayBody, upG));
            colorOut = psGasSky(rayBody, rayLocalG, eyeAltitudeM, p2, p4, shapeSeed);
            return;
        }
        colorOut = psSky(rayBody, sunDirBody, eyeAltitudeM, hasAtmosphere, hazeColor, ozoneTau, sunHalfAngleDeg, cloudCoverage);
        // 同上：大气内的天空射线也积分云（BUG-0167 根因 D）。
        if (eyeAltitudeM < PS_SKY_CLOUD_MAX_ALTITUDE_M)
        {
            colorOut = psApplySkyCloudDecks(
                colorOut, camBody, rayBody, radius, footprintM, cloudCoverage, sunDirBody, hazeColor, cloudSeed, cloudDeck, cloudDeckEdge.xy);
        }
        return;
    }

    vec3 hitStage = rayStage * tHit;
    // 球面法线 = 球心 → 命中点（BUG-0120：不减球心会把"视线"当法线）。
    vec3 toSurfaceStage = hitStage - centerStage;
    vec3 hitDirection = normalize(vec3(
        dot(toSurfaceStage, toBodyX), dot(toSurfaceStage, toBodyY), dot(toSurfaceStage, toBodyZ)));
    vec3 viewDirBody = normalize(vec3(dot(-rayStage, toBodyX), dot(-rayStage, toBodyY), dot(-rayStage, toBodyZ)));
    // 眼睛位置 `camBody` 与云种子 `cloudSeed` 已在求交前算好（天空射线也要用）。

    // ─── 28：真实反照率采样原样输出（P2-B4 标定，语义同完整版同名档）───────────
    if (debugMode > 27.5 && debugMode < 28.5)
    {
        colorOut = clamp(probeAlbedoColor, 0.0, 1.0);
        return;
    }

    // 锚点相对坐标（浮点原点重定）：命中点相对「眼正下方地表点」的 body 米。
    // 高频项（psLandDetail / psWaveNormal）用它除以波长，而不是 direction × (R/λ)：
    // 贴地时 R/λ 涨到 1e6–1e8，float32 没有小数位（BUG-0123 根因 B 的着色器侧）。
    // 两个量都相对眼睛（hitStage 与 anchorStage），没有大数相减，精度 ≤ 视距的 float ulp。
    vec3 anchorStage = centerDirStage * (eyeDistanceM - radius);
    vec3 hitLocalStage = hitStage - anchorStage;
    vec3 hitLocalBody = vec3(
        dot(hitLocalStage, toBodyX), dot(hitLocalStage, toBodyY), dot(hitLocalStage, toBodyZ));


    if (debugMode > 7.5 && debugMode < 8.5)
    {
        float ratio = clamp(tHit / max(eyeDistanceM, 1.0), 0.0, 1.0);
        colorOut = vec3(ratio);
        return;
    }
    if (debugMode > 1.5 && debugMode < 2.5)
    {
        // P3：真实高程档必须用 **DEM 法线**，否则这一档画的是程序化地形的坡向，
        // 与 `debug 0` 的明暗来源不是同一套，无法用来给 DEM 法线取证（2026-11-20）。
        vec3 n = (demRealElevation > 0.5)
            ? psDemNormalAt(
                hitDirection,
                radius,
                footprintM,
                metersPerUnit,
                shapeSeed,
                probeDemNorth,
                probeDemSouth,
                probeDemEast,
                probeDemWest)
            : psNormalAt(
                hitDirection,
                radius,
                footprintM,
                metersPerUnit,
                seaLevelM,
                amplitudeM,
                shapeSeed,
                ridgeSeed,
                landformSeed,
                landformCraterLarge,
                landformCraterSmall,
                landformCanyon,
                landformVolcano,
                landformDune);
        colorOut = n * 0.5 + vec3(0.5);
        return;
    }

    // ─── 气巨 / 冰巨 ────────────────────────────────────────────────────
    // 两套口径按眼在云顶之上还是之下分（BUG-0278，与主版逐行同义）：
    // 太空 / 高空看云**顶**（纬向条带 + Lambert + 临边大气）；贴进云里看云层**下方**的液面。
    if (kind > 0.5)
    {
        if (eyeAltitudeM > PS_GAS_DECK_TOP_M)
        {
            vec3 bands = psGas(
                hitDirection, shapeSeed, bandFrequency, bandTurbulence, stormStrength, 1.0, p0, p1, p2, p3);
            float lambert = smoothstep(-0.06, 0.22, dot(hitDirection, sunDirBody));
            bands *= 0.14 + 0.86 * lambert;
            float muG = clamp(dot(hitDirection, viewDirBody), 0.0, 1.0);
            float limbHazeG = (hasAtmosphere > 0.5) ? psLimbHaze(muG) : 0.0;
            colorOut = psApplyLimbHaze(bands, limbHazeG, hitDirection, sunDirBody, hazeColor);
            return;
        }
        vec3 eastG;
        vec3 northG;
        vec3 upG;
        psGasEnu(-camBody, eastG, northG, upG);
        vec3 rayLocalG = vec3(dot(rayBody, eastG), dot(rayBody, northG), dot(rayBody, upG));
        colorOut = psGasSea(rayLocalG, tHit, eyeAltitudeM, p0, p1, p2, p4, shapeSeed);
        return;
    }

    vec3 normal;
    float height;
    if (demRealElevation > 0.5)
    {
        // 真实高程：DEM 米 + 26 km 细节（护栏后），海平面就是 DEM 的零高程。
        float demMeters = psDemMeters(probeDemColor);
        float detailMeters = psTaperDetailToDem(
            demMeters,
            psDemDetailM(hitDirection, footprintM, metersPerUnit, shapeSeed));
        height = psClampHeight(demMeters + detailMeters, amplitudeM);
        normal = psDemNormalAt(
            hitDirection,
            radius,
            footprintM,
            metersPerUnit,
            shapeSeed,
            probeDemNorth,
            probeDemSouth,
            probeDemEast,
            probeDemWest);
    }
    else
    {
        normal = psNormalAt(
            hitDirection,
            radius,
            footprintM,
            metersPerUnit,
            seaLevelM,
            amplitudeM,
            shapeSeed,
            ridgeSeed,
            landformSeed,
            landformCraterLarge,
            landformCraterSmall,
            landformCanyon,
            landformVolcano,
            landformDune);
        height = psClampHeight(
            psHeightM(hitDirection, footprintM, metersPerUnit, seaLevelM, amplitudeM, shapeSeed, ridgeSeed)
                + psLfMeters(hitDirection, footprintM, radius, amplitudeM, landformSeed,
                    landformCraterLarge, landformCraterSmall, landformCanyon, landformVolcano, landformDune),
            amplitudeM);
    }
    float heightRatio = height / max(amplitudeM, 1e-6);
    // 起伏层只进着色法线（T8）：3–20 px 尺度的亮面 / 暗面，不改海拔比。
    normal = psApplyRelief(normal, hitDirection, radius, footprintM, shapeSeed);

    if (debugMode > 28.5 && debugMode < 29.5)
    {
        // 29 = 地貌偏移体检（P2-B5b）：0.5 = 无地貌，亮 = 抬升（坑缘 / 火山锥），暗 = 挖低（碗 / 谷）。
        float landformUnit = psLfUnit(
            hitDirection,
            footprintM,
            radius,
            landformSeed,
            landformCraterLarge,
            landformCraterSmall,
            landformCanyon,
            landformVolcano,
            landformDune);
        colorOut = vec3(clamp(landformUnit * 2.0 + 0.5, 0.0, 1.0));
        return;
    }

    if (debugMode > 0.5 && debugMode < 1.5)
    {
        colorOut = vec3(clamp(heightRatio * 0.5 + 0.5, 0.0, 1.0));
        return;
    }

    vec3 biome = psBiome(heightRatio, seaLevel01, p0, p1, p2, p3, p4);
    float rockiness = 0.0;
    vec3 albedo;
    if (demRealElevation > 0.5)
    {
        // DEM 途径的陆地底色取自真实反照率贴图（语义同完整版：只换底色，不叠第二次岩石压暗）。
        albedo = clamp(probeAlbedoColor, 0.0, 1.0) * psLandDetail(hitDirection, hitLocalBody, footprintM, shapeSeed);
    }
    else
    {
        albedo = psLandAlbedo(
            biome, normal, hitDirection, hitLocalBody, heightRatio, p4, footprintM, shapeSeed, rockiness);
    }
    vec3 shaded = psShadeTerrain(albedo, normal, sunDirBody, hasAtmosphere);

    float mu = clamp(dot(hitDirection, viewDirBody), 0.0, 1.0);
    float limbHaze = (hasAtmosphere > 0.5) ? psLimbHaze(mu) : 0.0;

    if (debugMode > 8.5 && debugMode < 9.5)
    {
        // 9 = 陆地细节体检（与真机版同语义）：R = 细节倍率、G = 坡度岩石、B = 临边大气。
        float detail = psLandDetail(hitDirection, hitLocalBody, footprintM, shapeSeed);
        colorOut = clamp(vec3(detail - 0.72, rockiness, limbHaze), vec3(0.0), vec3(1.0));
        return;
    }

    float seaRatio = seaLevel01 * 2.0 - 1.0;
    if (heightRatio < seaRatio)
    {
        // 水深用米算（`height` 相对海平面，负 = 水下）；与 `planetSurface.glsl` 同一条修法。
        float depthM = max(-height, 0.0);
        float waterFrac = 1.0 - exp(-depthM / PS_WATER_ABSORPTION_M);
        float shore = 1.0 - smoothstep(0.0, PS_FOAM_DEPTH_M, depthM);
        // 泡沫噪声同样按足迹带限（波长 ≈ 4 足迹），远视距下不会闪。
        float foamNoise = psValueNoise(
            hitDirection * (radius / max(footprintM * 4.0, 1.0)),
            shapeSeed ^ 0x5BD1E995u);
        float foam = shore * smoothstep(0.35, 0.75, foamNoise);
        vec3 water = psShadeWater(
            hitDirection, normal, viewDirBody, sunDirBody, hitLocalBody, waterFrac, foam, 1.0, footprintM, shapeSeed);
        vec3 seabedAlbedo = mix(albedo, PS_SEABED_ALBEDO, 0.65);
        vec3 seabed = psShadeTerrain(seabedAlbedo, normal, sunDirBody, hasAtmosphere);
        // 海面同样要被云盖住（真机版同一条修法：云只写在陆地分支里会导致"整片海无云"）。
        vec3 ocean = mix(seabed, water, mix(0.45, 0.97, waterFrac));
        // 取证档 10–12（水面分支）：放在上云之前，量的是"云之前"的底色。
        if (debugMode > 9.5 && debugMode < 10.5) { colorOut = ocean; return; }
        if (debugMode > 10.5 && debugMode < 11.5)
        {
            colorOut = psCloudAlphaDebug(camBody, rayBody, radius, footprintM, cloudCoverage, cloudSeed, cloudDeck);
            return;
        }
        if (debugMode > 11.5 && debugMode < 12.5)
        {
            colorOut = psCloudDensityDebug(camBody, rayBody, radius, footprintM, cloudCoverage, cloudSeed, cloudDeck);
            return;
        }
        if (debugMode > 12.5 && debugMode < 13.5)
        {
            colorOut = psCloudDetailDebug(camBody, rayBody, radius, footprintM, cloudSeed, cloudDeck);
            return;
        }
        ocean = psApplyCloudDecks(
            ocean, camBody, rayBody, hitDirection, radius, footprintM, cloudCoverage, sunDirBody, hazeColor, cloudSeed,
            cloudDeck, cloudDeckEdge.xy);
        colorOut = psApplyLimbHaze(ocean, limbHaze, hitDirection, sunDirBody, hazeColor);
        return;
    }

    // 取证档 10–12（陆地分支）：与水面分支同语义，只是底色换成受光后的地表色。
    if (debugMode > 9.5 && debugMode < 10.5) { colorOut = shaded; return; }
    if (debugMode > 10.5 && debugMode < 11.5)
    {
        colorOut = psCloudAlphaDebug(camBody, rayBody, radius, footprintM, cloudCoverage, cloudSeed, cloudDeck);
        return;
    }
    if (debugMode > 11.5 && debugMode < 12.5)
    {
        colorOut = psCloudDensityDebug(camBody, rayBody, radius, footprintM, cloudCoverage, cloudSeed, cloudDeck);
        return;
    }
    if (debugMode > 12.5 && debugMode < 13.5)
    {
        colorOut = psCloudDetailDebug(camBody, rayBody, radius, footprintM, cloudSeed, cloudDeck);
        return;
    }

    shaded = psApplyCloudDecks(
        shaded, camBody, rayBody, hitDirection, radius, footprintM, cloudCoverage, sunDirBody, hazeColor, cloudSeed,
        cloudDeck, cloudDeckEdge.xy);

    colorOut = psApplyLimbHaze(shaded, limbHaze, hitDirection, sunDirBody, hazeColor);
}

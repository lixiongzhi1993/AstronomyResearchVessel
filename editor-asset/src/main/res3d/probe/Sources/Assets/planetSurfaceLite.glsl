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

float psLandDetail(vec3 hitLocalBody, float footprintM, uint seed)
{
    // 细节坐标用「锚点相对米 / 格宽」，而不是 direction × (R/λ)：贴地 footprint 小到
    // 0.15 m 时格宽 = footprint × 16 = 2.4 m，k = 视距/2.4 ≈ 4e3，float32 安全；
    // 旧式 direction × (R/(footprint×16)) 会涨到 2.6e6，没有小数位（BUG-0123 根因 B）。
    float cellM = max(footprintM, 1.0);
    float coarse = psValueNoise(hitLocalBody / (cellM * PS_DETAIL_CELLS_COARSE), seed ^ 0xC2B2AE35u);
    float medium = psValueNoise(hitLocalBody / (cellM * PS_DETAIL_CELLS_MEDIUM), seed ^ 0x85EBCA6Bu);
    float fine = psValueNoise(hitLocalBody / (cellM * PS_DETAIL_CELLS_FINE), seed ^ 0x9E3779B1u);
    float wobble = (coarse - 0.5) * 0.28 + (medium - 0.5) * 0.42 + (fine - 0.5) * 0.30;
    return clamp(1.0 + wobble * 2.0 * PS_DETAIL_STRENGTH, 0.60, 1.40);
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

    return color * psLandDetail(hitLocalBody, footprintM, seed);
}

vec3 psShadeTerrain(vec3 albedo, vec3 normal, vec3 sunDir, float hasAtmosphere)
{
    float ambient = (hasAtmosphere > 0.5) ? PS_AMBIENT_WITH_ATMOSPHERE : PS_AMBIENT_AIRLESS;
    float lambert = smoothstep(PS_TERMINATOR_START, PS_TERMINATOR_FULL, dot(normal, sunDir));
    return clamp(albedo * (ambient + PS_DIFFUSE * lambert), vec3(0.0), vec3(1.0));
}

float psLimbHaze(float mu)
{
    return 1.0 - smoothstep(PS_LIMB_HAZE_FULL, PS_LIMB_HAZE_START, clamp(mu, 0.0, 1.0));
}

vec3 psApplyLimbHaze(vec3 color, float haze, vec3 direction, vec3 sunDir, vec3 hazeColor)
{
    if (haze <= 0.0) return color;
    float daylight = smoothstep(-0.15, 0.40, dot(direction, sunDir));
    vec3 scattered = hazeColor * (0.10 + 0.90 * daylight);
    return mix(color, scattered, clamp(haze, 0.0, 1.0) * PS_LIMB_HAZE_MAX);
}

// ─── 云层：同心球壳 + 频带 + 云团颗粒（lite 版，与 `planetSurface.glsl` 同构）──
//
// 与真机版的差别只有两处：噪声核是 32 位（`psFbm2` / `psHash01`，便宜版）与
// 层数固定 2（`psFbm2` 本来就只有 2 层）。几何、频带、权重、阈值**必须完全一致**，
// 否则 T2 在模拟器（lite）与真机（full）上会看到两套云。
const float PS_CLOUD_SHELL_GAP_MIN_PX = 2.0;   // 补层（2 km / 9 km）开始出现：与主层的视差
const float PS_CLOUD_SHELL_GAP_FULL_PX = 6.0;  // 补层满权重处（像素）
const float PS_CLOUD_SHADOW_STRENGTH = 0.34;   // 云影压暗地表的比例
const float PS_CLOUD_SHADOW_COVERAGE = 0.80;   // 云影只算最低那层的一部分天（与真机版同值）

// ─── 体积云（与真机版同名同值，只有步数不同） ────────────────────────────
// 步数少一半（8 / 2）、自阴影少一步：模拟器版必须保住帧率，浓淡差由
// `CloudFieldVolumeTest` 断言（5 / 8 / 16 步的不透明度差 < 0.12）。
const float PS_CLOUD_VOLUME_BASE_M = 2000.0;
const float PS_CLOUD_VOLUME_TOP_M = 13000.0;
const float PS_CLOUD_VOLUME_LOBE_HALF_WIDTH_M = 1200.0;
const float PS_CLOUD_VOLUME_EDGE_RAMP_M = 600.0;
const float PS_CLOUD_EXTINCTION_PER_M = 0.0005;
const float PS_CLOUD_MARCH_MAX_LENGTH_M = 120000.0;
const float PS_CLOUD_LIGHT_STEP_M = 1200.0;
const float PS_CLOUD_MAX_STEP_ALPHA = 0.35;
const float PS_CLOUD_MIN_TRANSMITTANCE = 0.01;
const float PS_CLOUD_BASE_BRIGHTNESS = 0.45;
const int PS_CLOUD_MARCH_STEPS = 8;    // = `GpuCloudMarch.STEPS_LITE`

/**
 * 天空射线也积分云层的高度上限（米）：与真机版同值，理由见 `planetSurface.glsl` 同名常量。
 */
const float PS_SKY_CLOUD_MAX_ALTITUDE_M = 60000.0;
const int PS_CLOUD_LIGHT_STEPS = 2;    // = `GpuCloudMarch.LIGHT_STEPS_LITE`
// 昼夜因子：与 `AtmosphereSky.SUN_UP_LOW / SUN_UP_FULL` 同值（云与天空同一时刻亮起来）。
const float PS_CLOUD_DAY_LOW = -0.18;
const float PS_CLOUD_DAY_FULL = 0.10;
// 包络频率 / 软边 / 域扭曲 / 中层侵蚀：与真机版逐字一致（单测锁这些常量）。
// 2.35 ≈ 2 715 km 一格（行星天气尺度）；2026-11-21 从 22（≈290 km）改过来，
// 理由与真机版同一条：外部观察视角下 290 km 的噪声只能给出各向同性糊斑。
const float PS_CLOUD_ENVELOPE_SCALE = 2.35;
const int PS_CLOUD_ENVELOPE_OCTAVES = 5;        // 包络倍频层数（2715 → 170 km）
const float PS_CLOUD_ENVELOPE_GAIN = 0.5;       // 每层振幅衰减
const float PS_CLOUD_ENVELOPE_OCTAVE_OFFSET = 17.13; // 每层坐标偏移（避免三轴对齐）
const float PS_CLOUD_WARP_STRENGTH = 0.6;       // 域扭曲强度（基础格比例）
const int PS_CLOUD_WARP_OCTAVES = 2;            // 位移场层数（lite 的 psFbm2 正好 2 层）
const float PS_CLOUD_EDGE_SOFTNESS = 0.06;      // 0.06 ≈ 包络场（5 层，σ≈0.118）的半个标准差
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
// 云的纬度带（与 `CloudLatitudeBands` 同值）：六倍角 / 二倍角振幅与增益安全夹。
const float PS_CLOUD_LATITUDE_SIXFOLD = 0.20;
const float PS_CLOUD_LATITUDE_TWOFOLD = -0.08;
const float PS_CLOUD_LATITUDE_GAIN_MIN = 0.60;
const float PS_CLOUD_LATITUDE_GAIN_MAX = 1.40;

// 壳高度（米，相对平均半径）：与 `CloudField.SHELL_ALTITUDES_M` 一致。
float psCloudShellAltitude(int shell)
{
    if (shell == 0) return 2000.0;
    if (shell == 1) return 6000.0;
    if (shell == 2) return 9000.0;
    return 13000.0;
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

/** 包络场（0–1）：多层倍频，逐层按像素宽度淡入（`CloudField.envelopeField` 的同源实现）。
 *
 * 淡出用加权归一：某层权重退到 0 时它从分子分母同时退出 ⇒ 场的均值（0.5）不变，
 * "细节消失"不会变成"云量变多"。
 *
 * @param warped 已加上域扭曲位移的采样坐标（基础格空间）
 * @param footprintM 一个像素覆盖的地表米数（米）；`<= 0` = 全部层满权重
 */
float psCloudEnvelope(vec3 warped, float radiusM, float footprintM, uint seed)
{
    float sum = 0.0;
    float weightSum = 0.0;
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
            sum += weight * amplitude * psValueNoise(warped * scale + vec3(offset), seed);
            weightSum += weight * amplitude;
        }
        amplitude *= PS_CLOUD_ENVELOPE_GAIN;
        scale *= 2.0;
    }
    return (weightSum <= 0.0) ? 0.5 : sum / weightSum;
}

/** 云团遮罩：**跨格连续**的三维值噪声阈值场（与真机版 `psCloudPuff` 同源同值）。
 *
 * 旧实现"每格一个圆团、半径 0.60–0.95 > 半格 0.5"在格界面上从 1 硬跳到 0，
 * 云的轮廓变成被立方格裁掉的直线段（BUG-0156 根因 A）。值噪声跨格插值 ⇒ 处处连续。
 */
float psCloudPuff(vec3 direction, float scale, uint shellSeed)
{
    float n = psValueNoise(direction * scale, shellSeed);
    return smoothstep(PS_CLOUD_PUFF_NOISE_LOW, PS_CLOUD_PUFF_NOISE_HIGH, n);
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
    float envelope = psCloudEnvelope(direction * PS_CLOUD_ENVELOPE_SCALE + warp, radiusM, footprintM, shellSeed);
    float density = smoothstep(threshold, threshold + PS_CLOUD_EDGE_SOFTNESS, envelope);
    if (density <= 0.0) return 0.0;

    float clusterWeight = psCloudPresence(psCloudCellPixels(85.0, radiusM, footprintM));
    if (clusterWeight > 0.0)
    {
        float cluster = psFbm2(direction * 85.0, shellSeed);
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
        // 遮罩直接相乘：云团之间就是晴空（侵蚀下限已被撤掉，理由见 BUG-0136）。
        density *= 1.0 + (puff - 1.0) * weight;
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

/** 补层权重：与最近主层（6 km / 13 km）的高度差在屏上要够几个像素。 */
float psCloudShellWeight(int shell, float footprintM)
{
    if (shell == 1 || shell == 3) return 1.0;
    if (footprintM <= 0.0) return 0.0;
    float nearestM = (shell == 0) ? 6000.0 : 13000.0;
    float gapPx = abs(nearestM - psCloudShellAltitude(shell)) / footprintM;
    return smoothstep(PS_CLOUD_SHELL_GAP_MIN_PX, PS_CLOUD_SHELL_GAP_FULL_PX, gapPx);
}

/** 体积云的垂直密度剖面（0–1）：四层高斯取最大值 + 带边软起落（与真机版同源）。 */
float psCloudVerticalProfile(float altitudeM)
{
    if (altitudeM <= PS_CLOUD_VOLUME_BASE_M || altitudeM >= PS_CLOUD_VOLUME_TOP_M) return 0.0;
    float peak = 0.0;
    for (int shell = 0; shell < 4; shell++)
    {
        float normalized = (altitudeM - psCloudShellAltitude(shell)) / PS_CLOUD_VOLUME_LOBE_HALF_WIDTH_M;
        if (abs(normalized) > 3.5) continue;
        peak = max(peak, psCloudShellAlpha(shell) * exp(-normalized * normalized));
    }
    if (peak <= 0.0) return 0.0;
    float ramp = smoothstep(PS_CLOUD_VOLUME_BASE_M, PS_CLOUD_VOLUME_BASE_M + PS_CLOUD_VOLUME_EDGE_RAMP_M, altitudeM) *
        (1.0 - smoothstep(PS_CLOUD_VOLUME_TOP_M - PS_CLOUD_VOLUME_EDGE_RAMP_M, PS_CLOUD_VOLUME_TOP_M, altitudeM));
    return clamp(peak * ramp, 0.0, 1.0);
}

/** 体积云在一点上的密度：垂直剖面 × 形状场（采样坐标按 `(R + h) / R` 放大，与真机版同源）。
 *
 * @param warp 该像素的域扭曲位移（每像素只算一次，由 `psApplyCloudDecks` 传入）
 */
float psCloudVolumeDensity(
    vec3 direction,
    float altitudeM,
    float radiusM,
    float footprintM,
    float coverage,
    vec3 warp,
    uint volumeSeed)
{
    if (coverage <= 0.0 || radiusM <= 0.0) return 0.0;
    float profile = psCloudVerticalProfile(altitudeM);
    if (profile <= 0.0) return 0.0;
    float radiusScale = (radiusM + altitudeM) / radiusM;
    return clamp(
        psCloudDensityWarped(direction * radiusScale, warp, radiusM, footprintM, coverage, volumeSeed) * profile,
        0.0,
        1.0);
}

/** 视线在云带里的区间：`x` = 进入距离（米）、`y` = 离开距离（米）；`x < 0` = 不进云带。 */
vec2 psCloudSlabSpan(vec3 camBody, vec3 rayBody, float radiusM)
{
    float topRadiusM = radiusM + PS_CLOUD_VOLUME_TOP_M;
    float bottomRadiusM = radiusM + PS_CLOUD_VOLUME_BASE_M;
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

/** 采样点朝太阳方向的透过率（0–1）：1 = 云没被自己挡住。 */
float psCloudSunTransmittance(
    vec3 point,
    float pointRadiusM,
    float radiusM,
    float footprintM,
    float coverage,
    vec3 sunDirBody,
    vec3 warp,
    uint volumeSeed)
{
    float opticalDepth = 0.0;
    for (int step = 0; step < PS_CLOUD_LIGHT_STEPS; step++)
    {
        float distanceM = (float(step) + 0.5) * PS_CLOUD_LIGHT_STEP_M;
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
            volumeSeed);
        if (density <= 0.0) continue;
        opticalDepth += density * PS_CLOUD_EXTINCTION_PER_M * PS_CLOUD_LIGHT_STEP_M;
    }
    return exp(-opticalDepth);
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
    uint cloudSeed)
{
    if (coverage <= 0.001) return color;

    // 体积场与最低那层壳共用一个种子（第 0 层 ⇒ 异或 `1u`）。
    uint volumeSeed = cloudSeed ^ (1u * 0x9E3779B9u);

    float overhead = psCloudDensity(anchorDir, radiusM, footprintM, coverage * PS_CLOUD_SHADOW_COVERAGE, volumeSeed);
    vec3 base = color * (1.0 - shadowAmount * PS_CLOUD_SHADOW_STRENGTH * overhead);

    vec2 span = psCloudSlabSpan(camBody, rayBody, radiusM);
    if (span.x < 0.0) return base;
    // 昼夜因子：地表命中点 / 眼位的当地太阳仰角（与真机版同一条判据）。
    float day = smoothstep(PS_CLOUD_DAY_LOW, PS_CLOUD_DAY_FULL, dot(anchorDir, sunDirBody));
    if (day <= 0.0) return base;
    float spanM = min(span.y - span.x, PS_CLOUD_MARCH_MAX_LENGTH_M);
    if (spanM <= 0.0) return base;
    float stepM = spanM / float(PS_CLOUD_MARCH_STEPS);

    // 域扭曲每像素只算一次（3 次 fBm）：整条视线的采样点都在 < 1e-3 弧度内，
    // 而一格是 0.39 弧度 ⇒ 位移场在视线范围内是常量。放进步进循环等于白付 6 倍噪声。
    vec3 warp = psCloudWarp(anchorDir * PS_CLOUD_ENVELOPE_SCALE, volumeSeed);

    vec3 litColor = mix(vec3(0.94, 0.95, 0.97), hazeColor * 1.5 + 0.25, 0.35);

    vec3 accumulated = vec3(0.0);
    float transmittance = 1.0;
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
            volumeSeed);
        if (density <= 0.0) continue;

        float stepAlpha = min(
            1.0 - exp(-density * PS_CLOUD_EXTINCTION_PER_M * stepM),
            PS_CLOUD_MAX_STEP_ALPHA);
        if (stepAlpha <= 0.0) continue;

        float sunT = psCloudSunTransmittance(
            point, pointRadiusM, radiusM, footprintM, coverage, sunDirBody, warp, volumeSeed);
        float sunDot = dot(point, sunDirBody) / pointRadiusM;
        float facing = smoothstep(-0.25, 0.75, sunDot);
        float brightness = (0.30 + 0.70 * sunT) * mix(PS_CLOUD_BASE_BRIGHTNESS, 1.0, facing) * day;

        accumulated += transmittance * stepAlpha * litColor * brightness;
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
    uint cloudSeed)
{
    return psCompositeCloudDecks(
        color, camBody, rayBody, surfaceDir, 1.0,
        radiusM, footprintM, coverage, sunDirBody, hazeColor, cloudSeed);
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
    uint cloudSeed)
{
    vec3 upBody = camBody;
    float upLength = length(upBody);
    if (upLength < 1e-6) return skyColor;
    upBody /= upLength;
    return psCompositeCloudDecks(
        skyColor, camBody, rayBody, upBody, 0.0,
        radiusM, footprintM, coverage, sunDirBody, hazeColor, cloudSeed);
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
    uint cloudSeed)
{
    vec3 alphas = vec3(0.0);
    for (int layer = 0; layer < 4; layer++)
    {
        float shellWeight = psCloudShellWeight(layer, footprintM);
        if (shellWeight <= 0.0) continue;
        float t = psCloudShellHit(camBody, rayBody, radiusM + psCloudShellAltitude(layer));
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
    uint cloudSeed)
{
    float t = psCloudShellHit(camBody, rayBody, radiusM + psCloudShellAltitude(1));
    if (t < 0.0) return vec3(0.0);
    vec3 cloudDir = normalize(camBody + rayBody * t);
    uint layerSeed = cloudSeed ^ 2u * 0x9E3779B9u;
    float shellCoverage = psCloudShellCoverage(1, coverage);
    float threshold = clamp(1.0 - shellCoverage * psCloudLatitudeGain(cloudDir.y), 0.0, PS_CLOUD_CLEAR_MAX);
    vec3 warp = psCloudWarp(cloudDir * PS_CLOUD_ENVELOPE_SCALE, layerSeed);
    float envelope = psCloudEnvelope(cloudDir * PS_CLOUD_ENVELOPE_SCALE + warp, radiusM, footprintM, layerSeed);
    float envelopeDensity = smoothstep(threshold, threshold + PS_CLOUD_EDGE_SOFTNESS, envelope);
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
vec3 psCloudDetailDebug(vec3 camBody, vec3 rayBody, float radiusM, float footprintM, uint cloudSeed)
{
    float t = psCloudShellHit(camBody, rayBody, radiusM + psCloudShellAltitude(1));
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

/** 天空色（显示域）。参数含义见真机版同名函数的文档注释（含夜空两层）。 */
vec3 psSky(vec3 rayBody, vec3 sunDirBody, float eyeAltitudeM, float hasAtmosphere, vec3 hazeTint)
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

    vec3 sky = vec3(1.0) - exp(-radiance);
    sky = max(sky, vec3(PS_SKY_NIGHT_FLOOR) * night);
    // 夜空两层：气辉带（乘眼高密度 ⇒ 60 km 之上没有）与星点；都在曝光之后相加。
    sky += psAirglow(clamp(rayBody.y, 0.0, 1.0), density, night) + starField;

    float sunDisc = smoothstep(0.9990, 0.9997, mu) * day;
    return sky + vec3(1.0, 0.95, 0.85) * sunTransmit * sunDisc * 6.0;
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

/** 雾的最强混合比。 */
const float PS_GAS_SEA_FOG_MAX = 0.94;

/** 海面涟漪波长（米）。 */
const float PS_GAS_RIPPLE_M = 45.0;

/** 涟漪对比度。 */
const float PS_GAS_RIPPLE_MIX = 0.34;

/** 云团格边长（米）。 */
const float PS_GAS_CLOUD_CELL_M = 84.0;

/** 云团半径下限 / 上限（米）。 */
const float PS_GAS_CLOUD_RADIUS_MIN_M = 26.0;
const float PS_GAS_CLOUD_RADIUS_MAX_M = 62.0;

/** 单团云的不透明度基准。 */
const float PS_GAS_CLOUD_OPACITY = 0.62;

/** 云团距离衰减长度（米）。 */
const float PS_GAS_CLOUD_VISIBILITY_M = 520.0;

/** 云墙噪声采样频率。 */
const float PS_GAS_SKY_CELLS = 3.5;

/** 云墙亮度基准 / 起伏幅度。 */
const float PS_GAS_SKY_LEVEL_BASE = 0.82;
const float PS_GAS_SKY_LEVEL_RANGE = 0.34;

/** 云团受光亮度基准 / 起伏幅度。 */
const float PS_GAS_BLOB_LIT_BASE = 0.92;
const float PS_GAS_BLOB_LIT_RANGE = 0.16;

/** 海面云团透明度份额 / 受光系数。 */
const float PS_GAS_SEA_BLOB_SHARE = 0.85;
const float PS_GAS_SEA_BLOB_LIT = 0.86;

/** 抖动用途之间的整数步长。 */
const int PS_GAS_SALT_STRIDE = 131;

/**
 * 当地 ENU（东 / 北 / 天顶）：规则与 `GasGiantSeaSkin` 的 `LocalEnu.of` 相同。
 *
 * @param up 当地天顶（单位，天体坐标系）
 * @param east 输出东向
 * @param north 输出北向
 * @param upOut 输出归一化天顶
 */
void psGasEnu(vec3 up, out vec3 east, out vec3 north, out vec3 upOut)
{
    upOut = normalize(up);
    vec3 axis = (abs(upOut.y) > 0.99) ? vec3(1.0, 0.0, 0.0) : vec3(0.0, 1.0, 0.0);
    east = cross(upOut, axis);
    float eastLength = length(east);
    east = (eastLength > 1e-6) ? east / eastLength : vec3(1.0, 0.0, 0.0);
    north = cross(upOut, east);
}

/**
 * 一片云团格子的抖动值（0–1）：与 CPU 同形的格子偏移，哈希用 32 位版。
 *
 * @param cell 格子坐标
 * @param salt 用途偏移（1 东 / 2 北 / 3 高 / 4 半径 / 5 不透明度）
 * @param seed 天体种子
 */
float psGasCellHash(ivec3 cell, int salt, uint seed)
{
    return psHash01(ivec3(
        cell.x + salt * PS_GAS_SALT_STRIDE,
        cell.y - salt * (PS_GAS_SALT_STRIDE * 2),
        cell.z + salt * PS_GAS_SALT_STRIDE * 3), seed);
}

/**
 * 贴身云团的累积不透明度（0–1）：2×2×2 格 × 每格一颗解析球。
 *
 * @param rayLocal 单位视线（当地 ENU）
 * @param eyeAltitudeM 眼相对流体层顶的高程（米）
 * @param seed 天体种子
 */
float psGasCloudAlpha(vec3 rayLocal, float eyeAltitudeM, uint seed)
{
    int baseZ = int(floor(eyeAltitudeM / PS_GAS_CLOUD_CELL_M));
    float accumulated = 0.0;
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
                float centerEast = (float(cellX) + jitterEast) * PS_GAS_CLOUD_CELL_M;
                float centerNorth = (float(cellY) + jitterNorth) * PS_GAS_CLOUD_CELL_M;
                float centerUp =
                    (float(baseZ + cellZOffset) + jitterUp) * PS_GAS_CLOUD_CELL_M - eyeAltitudeM;
                float radius = mix(
                    PS_GAS_CLOUD_RADIUS_MIN_M,
                    PS_GAS_CLOUD_RADIUS_MAX_M,
                    psGasCellHash(cell, 4, seed));
                float alongM = centerEast * rayLocal.x + centerNorth * rayLocal.y + centerUp * rayLocal.z;
                if (alongM <= 0.0) continue;
                float perpendicularSquared =
                    centerEast * centerEast + centerNorth * centerNorth + centerUp * centerUp - alongM * alongM;
                float radiusSquared = radius * radius;
                if (perpendicularSquared >= radiusSquared) continue;
                float q = sqrt(max(perpendicularSquared, 0.0) / radiusSquared);
                float core = 1.0 - q * q;
                float visibility = exp(-alongM / PS_GAS_CLOUD_VISIBILITY_M);
                float opacityJitter = psGasCellHash(cell, 5, seed);
                float alpha = core * core * (PS_GAS_CLOUD_OPACITY * (0.7 + 0.6 * opacityJitter)) * visibility;
                accumulated += alpha * (1.0 - accumulated);
            }
        }
    }
    return clamp(accumulated, 0.0, 1.0);
}

/**
 * 光谱液态海面（脚下 / 到地平线）。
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
    float u = rayLocal.x * distanceM / PS_GAS_RIPPLE_M;
    float v = rayLocal.y * distanceM / PS_GAS_RIPPLE_M;
    float waveA = sin(u * 3.1 + v * 1.7) * sin(v * 2.9 - u * 1.3);
    float waveB = sin(u * 7.3 - v * 5.1) * sin(v * 6.1 + u * 4.3);
    float ripple = 0.5 + 0.5 * (0.65 * waveA + 0.35 * waveB);
    vec3 sea = mix(seaColor, highlightColor, PS_GAS_RIPPLE_MIX * ripple);
    float fog = (1.0 - exp(-distanceM / PS_GAS_SEA_FOG_M)) * PS_GAS_SEA_FOG_MAX;
    sea = mix(sea, cloudWallColor, fog);
    float alpha = psGasCloudAlpha(rayLocal, eyeAltitudeM, seed) * PS_GAS_SEA_BLOB_SHARE;
    return mix(sea, cloudLitColor * PS_GAS_SEA_BLOB_LIT, alpha);
}

/**
 * 地平线以上的天空：不透明云墙 + 贴身云团（气巨天空里没有星空、没有太阳）。
 *
 * @param rayBody 视线（天体坐标系，单位）
 * @param rayLocal 同一视线的当地 ENU 分量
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
    float alpha = psGasCloudAlpha(rayLocal, eyeAltitudeM, seed);
    float lit = PS_GAS_BLOB_LIT_BASE + PS_GAS_BLOB_LIT_RANGE * variation;
    return mix(sky, cloudLitColor * lit, alpha);
}

// ─── 主函数：端口顺序与 `planetSurface.glsl` **完全一致** ────────────────────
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
        colorOut = psSky(rayBody, sunDirBody, eyeAltitudeM, hasAtmosphere, hazeColor);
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
            vec3 eastG;
            vec3 northG;
            vec3 upG;
            psGasEnu(-camBody, eastG, northG, upG);
            vec3 rayLocalG = vec3(dot(rayBody, eastG), dot(rayBody, northG), dot(rayBody, upG));
            colorOut = psGasSky(rayBody, rayLocalG, eyeAltitudeM, p2, p4, shapeSeed);
            return;
        }
        colorOut = psSky(rayBody, sunDirBody, eyeAltitudeM, hasAtmosphere, hazeColor);
        // 大气内的天空射线也积分云（BUG-0167 根因 D）。
        if (eyeAltitudeM < PS_SKY_CLOUD_MAX_ALTITUDE_M)
        {
            colorOut = psApplySkyCloudDecks(
                colorOut, camBody, rayBody, radius, footprintM, cloudCoverage, sunDirBody, hazeColor, cloudSeed);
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
            vec3 eastG;
            vec3 northG;
            vec3 upG;
            psGasEnu(-camBody, eastG, northG, upG);
            vec3 rayLocalG = vec3(dot(rayBody, eastG), dot(rayBody, northG), dot(rayBody, upG));
            colorOut = psGasSky(rayBody, rayLocalG, eyeAltitudeM, p2, p4, shapeSeed);
            return;
        }
        colorOut = psSky(rayBody, sunDirBody, eyeAltitudeM, hasAtmosphere, hazeColor);
        // 同上：大气内的天空射线也积分云（BUG-0167 根因 D）。
        if (eyeAltitudeM < PS_SKY_CLOUD_MAX_ALTITUDE_M)
        {
            colorOut = psApplySkyCloudDecks(
                colorOut, camBody, rayBody, radius, footprintM, cloudCoverage, sunDirBody, hazeColor, cloudSeed);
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

    // ─── 气巨 / 冰巨：光谱液态海面（不采样高度场）──────────────────────────
    // 2026-11-23 第二次改口径：大气内看到的是云层下方的液面，不再是云顶条带。
    // 所以不走 `psGas` + `psShade` + 临边昏暗（没有直射光可算），
    // 光照烘在 `psGasSea` 的两层色里。
    if (kind > 0.5)
    {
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
        albedo = clamp(probeAlbedoColor, 0.0, 1.0) * psLandDetail(hitLocalBody, footprintM, shapeSeed);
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
        float detail = psLandDetail(hitLocalBody, footprintM, shapeSeed);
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
            colorOut = psCloudAlphaDebug(camBody, rayBody, radius, footprintM, cloudCoverage, cloudSeed);
            return;
        }
        if (debugMode > 11.5 && debugMode < 12.5)
        {
            colorOut = psCloudDensityDebug(camBody, rayBody, radius, footprintM, cloudCoverage, cloudSeed);
            return;
        }
        if (debugMode > 12.5 && debugMode < 13.5)
        {
            colorOut = psCloudDetailDebug(camBody, rayBody, radius, footprintM, cloudSeed);
            return;
        }
        ocean = psApplyCloudDecks(
            ocean, camBody, rayBody, hitDirection, radius, footprintM, cloudCoverage, sunDirBody, hazeColor, cloudSeed);
        colorOut = psApplyLimbHaze(ocean, limbHaze, hitDirection, sunDirBody, hazeColor);
        return;
    }

    // 取证档 10–12（陆地分支）：与水面分支同语义，只是底色换成受光后的地表色。
    if (debugMode > 9.5 && debugMode < 10.5) { colorOut = shaded; return; }
    if (debugMode > 10.5 && debugMode < 11.5)
    {
        colorOut = psCloudAlphaDebug(camBody, rayBody, radius, footprintM, cloudCoverage, cloudSeed);
        return;
    }
    if (debugMode > 11.5 && debugMode < 12.5)
    {
        colorOut = psCloudDensityDebug(camBody, rayBody, radius, footprintM, cloudCoverage, cloudSeed);
        return;
    }
    if (debugMode > 12.5 && debugMode < 13.5)
    {
        colorOut = psCloudDetailDebug(camBody, rayBody, radius, footprintM, cloudSeed);
        return;
    }

    shaded = psApplyCloudDecks(
        shaded, camBody, rayBody, hitDirection, radius, footprintM, cloudCoverage, sunDirBody, hazeColor, cloudSeed);

    colorOut = psApplyLimbHaze(shaded, limbHaze, hitDirection, sunDirBody, hazeColor);
}

// ─── 行星表面着色器（Custom Function 源文件，路径 B）─────────────────────
//
// 来源：**本项目自写**。用到的都是公开的数值方法（多频带自仿射地形 / 值噪声 fBm /
// 脊状噪声 / Lambert + 环境光 + 距离雾 / Schlick 菲涅尔 / Blinn-Phong 太阳高光）。
// 公式与常量**逐项照抄**同仓库的 CPU 实现，见下面「同源」一节，不抄任何第三方代码。
//
// ## 它替代了什么
//
// 原来 T2 曲壳带的窗面由 `TerrainSurfacePainter` / `GasGiantSurfacePainter` 在 CPU 上
// **逐纹素** `colorInto`（光栅循环在主线程分片跑），再上传成贴图。
// 现在同一批像素由本文件在片元阶段算，CPU 侧不再跑光栅（`SurfaceViewRasterizer` 可整段跳过）。
//
// ## 同源（硬约束，见 `gpu-dual-path.mdc` 与 `landing-and-terrain.md` §5.5）
//
// 高度场必须与 CPU 的碰撞高度场**是同一个函数**，否则"看得见的山"和"撞得到的山"会分家。
// 本文件的做法是**把 CPU 的哈希逐位重写**，而不是另起一套噪声：
//
// | 本文件 | CPU 侧 |
// | --- | --- |
// | `psHash3` | `ValueNoise3.hash`（64 位乘法溢出混洗） |
// | `psValueNoise` | `ValueNoise3.value` |
// | `psFbm` / `psRidged` | `ValueNoise3.fbm` / `ridged` |
// | `psBandHeight` | `SurfaceTerrain.heightMeters`（15 段频带） |
// | `psBiome` | `SurfaceColorizer.biomeColorInto` |
// | `psShade` | `SurfaceColorizer.shadeInto` |
//
// 下面四个是 **GPU 路径独有**的（CPU 光栅没有对应物，A/B 只能比几何与配色分段）：
// `psLandDetail`（足迹带限细节）、`psLandAlbedo`（坡度岩石 / 峰顶）、
// `psShadeTerrain`（软终结线）、`psLimbHaze` / `psApplyLimbHaze`（临边大气）。
//
// ### 64 位整数怎么办：uvec2 手工模拟
//
// CPU 的哈希是 `Long` 运算（乘法按 2⁶⁴ 环绕、`ushr` 是逻辑右移）。GLSL 没有 64 位整数，
// 所以这里用 `uvec2`(高位, 低位) 手工模拟：乘法只需**乘 32 位常量**，所以
// `(hi,lo) × c = (lo*c 的低 64 位) + ((lo*c 的高 32 位 + hi*c 的低 32 位) << 32)`，
// 一次只要 3 个 32 位乘法。结果**逐位等于** CPU 的 `Long` 乘法。
//
// ### 精度边界（必须遵守，否则会画出随机噪声）
//
// 噪声采样坐标是 `direction * k`，`k = 6 371 000 / 波长`：
// 最细的四段频带（1.8 m 及以下）`k ≈ 3.5e6`，float32 在该量级上根本没有小数位，
// 采出来是垃圾。本文件因此**只对波长 ≥ GPU_MIN_WAVELENGTH_M 的频带求值**，
// 与之对应，调用方（`PlanetSurfaceRecipe`）在 `footprintM` 小于
// `GPU_MIN_FOOTPRINT_M` 时**不许走本路径**（退回 CPU 光栅，日志写明退了什么）。
// 而在这种远视距下，细频带的带限权重本来就已经是 0 —— 所以"砍掉细频带"不改变画面。
//
// ## 平台限制（照抄 KB 06 §4.0.4，改这段代码时不能违反）
// * 不能用 `uniform`：外部数据全走节点 Input 端口（Kotlin `setParameter` 喂）；
// * 不能用 `half`；不能用 `samplerCube`；
// * 每个端口都必须有值或连线，留空会让整份材质**静默退化成空壳**；
// * 端口声明顺序 = 本文件形参顺序（`inputs:Default_N` 依次对应）。
//
// ## 坐标系（必须与 Kotlin 侧一致）
//
// * 四边形是单位四边形（object 空间顶点 ±0.5），`fragPos.xy` 就是窗面归一化坐标；
// * 光线在 **Stage 坐标系**里构造：`quadCenterRel/quadRight/quadUp` 都是**相对眼睛**的向量
//   （米），所以 `ray = normalize(quadCenterRel + fragPos.x*2*quadRight + fragPos.y*2*quadUp)`；
// * 天体中心在 `centerDirStage * eyeDistanceM`（相对眼睛）；
// * 命中点法线用 `toBodyX/Y/Z` 三行点积翻到**天体坐标系**，之后一切按天体坐标算。
//
// 输出是**未做色调映射的线性颜色**。

const float PS_TAU = 6.283185307179586;
const float PS_PI = 3.141592653589793;

// 与 CPU 侧 `SurfaceTerrain.EARTH_RADIUS_METERS` 必须是同一个数（噪声频率换算基准）。
const float PS_EARTH_RADIUS_M = 6371000.0;

// 3σ 覆盖高斯分布 99.7% 的样本（CPU 侧 `TerrainHeightField.PEAK_SIGMAS`）。
const float PS_PEAK_SIGMAS = 3.0;

// CPU 侧 `SurfaceTerrain.FBM_MEAN / FBM_SIGMA / RIDGED_MEAN / RIDGED_SIGMA`。
const float PS_FBM_MEAN = 0.5;
const float PS_FBM_SIGMA = 0.125;
const float PS_RIDGED_MEAN = 0.5;
const float PS_RIDGED_SIGMA = 0.175;

// CPU 侧 `SurfaceColorizer` 的光照常量。
const float PS_AMBIENT_WITH_ATMOSPHERE = 0.30;
const float PS_AMBIENT_AIRLESS = 0.22;
const float PS_DIFFUSE = 0.70;
const float PS_HAZE_DISTANCE_FRACTION = 0.6;

// ─── 陆地表面 v2 的观感常量（v2 新增，与 CPU 侧 `SurfaceColorizer` 无关）─────
//
// 这一段是 GPU 路径**比 CPU 版多出来**的部分（CPU 只有"高度 → 色板 + Lambert"）：
// 细节反照率、坡度岩石、峰顶、软终结线、临边大气。五个量都是观感参数，
// 改之前先想清楚它挂在哪个物理量上（注释里都写了）。

/** 细节反照率的倍率幅度：结果落在 1 ± 0.28。再大就成了"噪点纸"。 */
const float PS_DETAIL_STRENGTH = 0.28;

/** 细节噪声的单元尺寸（像素足迹）。3 = 3 像素一个颗粒，是可见细节的下限。 */
const float PS_DETAIL_CELLS_COARSE = 16.0;
const float PS_DETAIL_CELLS_MEDIUM = 7.0;
const float PS_DETAIL_CELLS_FINE = 3.0;

// ─── 世界尺度固定倍频梯（2026-12-05，T7；与 `planetSurfaceLite.glsl` 同名同值）──
//
// 为什么要这一组：旧的 `psLandDetail` 三档波长都是 `footprint × 16/7/3`，即"永远落在
// 16/7/3 个像素上"。后果是花纹锚在**相机**上而不是天体上（视距一变整片地貌换相位，
// 画面在"呼吸"），且任何视距的细节密度都一样（靠近不长新细节，远看只有软斑）。
//
// 现在波长写死成**米**，相位 `direction × (R / λ)` 锚在天体固定系；每层按足迹淡出，
// 于是同一片地形在任何视距都长在同一条经纬上，只是"看不看得见"在变。
//
// 相邻层 4 倍：5 层覆盖 400 km → 1.56 km，接上贴地那三档（足迹 ×16/7/3）。
// 增益 0.72（不是 0.5）：0.5 时第 3 层只剩 0.25，盘面尺度上看不出中频起伏。
//
// 相位一律按 `PS_EARTH_RADIUS_M` 换算（不是本天体半径）：这样"400 km"在任何天体上
// 都是同一个米数；小天体的细节相对其尺寸变细，不会变成一片糊。
const float PS_DETAIL_BAND_1_M = 400000.0;
const float PS_DETAIL_BAND_2_M = 100000.0;
const float PS_DETAIL_BAND_3_M = 25000.0;
const float PS_DETAIL_BAND_4_M = 6250.0;
const float PS_DETAIL_BAND_5_M = 1562.5;
const float PS_DETAIL_BAND_GAIN = 0.72;

// 贴地三档（足迹相对）：波长 = 足迹 × 16/7/3，**永远参与**。
// 它们是"像素尺度的颗粒"：尺度随足迹走是刻意的 —— 3 像素的颗粒在任何视距都不会闪，
// 换成固定米数就必然在某段视距掉到亚像素（那才是摩尔纹的来源）。
// 代价是相位锚在相机上（走动时颗粒会滑），所以"大结构不动"由上面那条梯子负责。

/** 坡度岩石的起始 / 饱和。`slope = 1 − cosθ`：0.06 ≈ 20°，0.35 ≈ 49°。 */
const float PS_ROCK_SLOPE_START = 0.06;
const float PS_ROCK_SLOPE_FULL = 0.35;

/** 陡坡相对平地的亮度（岩石比植被 / 沙土暗）。 */
const float PS_ROCK_BRIGHTNESS = 0.82;

/** 陡坡的灰度化比例（0 = 保留色相，1 = 全灰）。 */
const float PS_ROCK_DESATURATE = 0.45;

/** 峰顶的起始 / 饱和高度比（`h / amp`）：0.62 起掺顶色，0.95 掺满。 */
const float PS_PEAK_START = 0.62;
const float PS_PEAK_FULL = 0.95;

/** 峰顶混向色板顶色的比例；乘 `1 − rockiness`，陡坡不长雪。 */
const float PS_PEAK_MIX = 0.55;

// ─── 轨道盘面的地形起伏光照（2026-12-05，T8）──────────────────────────────
// 与 `planetSurfaceLite.glsl` 同名同值；那边有完整推导，这里只保留结论：
// 细节做进反照率（±2%）后日面仍看不出起伏，因为旧光照 `smoothstep(-0.06, 0.22, N·L)`
// 在 `N·L ≥ 0.22` 之后恒为 1。现在只在终线附近收口，日面保留完整 Lambert 斜率，
// 再叠三个世界波长的法线扰动（`psApplyRelief`），盘面才有亮面 / 暗面。
const float PS_RELIEF_BAND_1_M = 6250.0;
const float PS_RELIEF_BAND_1_AMP_M = 1100.0;
const float PS_RELIEF_BAND_2_M = 2500.0;
const float PS_RELIEF_BAND_2_AMP_M = 430.0;
const float PS_RELIEF_BAND_3_M = 1000.0;
const float PS_RELIEF_BAND_3_AMP_M = 175.0;
const float PS_RELIEF_BAND_GAIN = 0.62;
/** 终线收口的上端：`N·L` 超过它就是纯 Lambert（0.06 ≈ 3.4°）。 */
const float PS_TERMINATOR_KNEE = 0.06;

/** 软终结线：`dot(n, sun)` 的两个边。−0.06 之下只剩环境光。 */
const float PS_TERMINATOR_START = -0.06;
const float PS_TERMINATOR_FULL = 0.22;

/** 临边大气：视线天底角余弦 `mu` 的起止。0.45 ≈ 离天底 63°，0.02 ≈ 89°（边缘）。 */
const float PS_LIMB_HAZE_START = 0.45;
const float PS_LIMB_HAZE_FULL = 0.02;

/**
 * 临边大气的最大混合比。1.0 会把地平线吃成纯天空色（只剩雾，没有地面）。
 */
const float PS_LIMB_HAZE_MAX = 0.80;

// 临边大气的散射色**不再是常量**：它按天体气候档由端口 `hazeColor` 传入
// （`GroundSkyPalette.daySkyOf(body.climate)`）。写死地球蓝 `(0.42, 0.56, 0.80)` 时，
// 火星整圈临边是蓝的（2026-11-18，与地面被压成青绿是同一个根因）。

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

// ─── 水面 v2 的观感常量 ─────────────────────────────────────────────────────
//
// 唯一一条硬约束：**水的深度必须用米算，不能用"占全振幅的比例"算**。
// 一像素 9 km 的远视距下，海面从岸线到深海要跨 1–2 千像素，按振幅归一化
// 会把整片大陆架留在 0.2–0.4 的"浅水"，于是海面一半是"橙色泥地 + 一点水色"。

/**
 * 水体吸收特征长度（米）：`depthM → 水色` 的指数饱和尺度。
 *
 * 220 m 的取值依据：0.63 的水色在 220 m、0.95 在 660 m。
 * 真实海水 10–50 m 就看不见底，这里放宽是因为**本项目一像素覆盖 64 m–184 km**，
 * 更短的尺度在远视距下会退化成一条硬边（反而更像"贴了张蓝纸"）。
 * 拉近到足迹 64 m 时，220 m 岸带 ≈ 3 像素，仍能看见浅滩。
 */
const float PS_WATER_ABSORPTION_M = 220.0;

/** 近岸泡沫的深度范围（米）：0 倍在岸线，12 m 之外泡沫消失。 */
const float PS_FOAM_DEPTH_M = 12.0;

/**
 * 水下底质反照率（线性光）：湿沙 / 青灰。
 *
 * 色板（`p0..p4`）是给**陆地**配的，浅海直接用它就是"水下橙色泥地"。
 * 这里不再引入第六段色板，只在海水分支里把底质往湿沙拉，
 * 让浅滩读成"能看见底的浅水"，而不是"陆地被半透明塑料盖住"。
 */
const vec3 PS_SEABED_ALBEDO = vec3(0.34, 0.33, 0.26);

// ─── 64 位（uvec2 高位在前）模拟：逐位对齐 Kotlin 的 Long 运算 ──────────────

// 有符号 32 位 → 64 位（符号扩展）。Kotlin 的 `Int * Long` 就是把 Int 符号扩展成 Long。
uvec2 psSe64(int v)
{
    uint lo = uint(v);
    uint hi = (v < 0) ? 0xFFFFFFFFu : 0u;
    return uvec2(hi, lo);
}

// 无符号 32 位 → 64 位（高位补 0）。
uvec2 psU64(uint v) { return uvec2(0u, v); }

uvec2 psXor64(uvec2 a, uvec2 b) { return uvec2(a.x ^ b.x, a.y ^ b.y); }

// ─── 32×32 → 64 位乘法（只用 16 位分块，任何中间量都不溢出）──────────────
//
// GLSL ES 的 uint 乘法是**模 2³²** 的，所以 `a*b` 只拿到低 32 位。
// 要拿到 64 位乘积，把 a、b 各拆成高低 16 位：
//   a = ah·2¹⁶ + al,  b = bh·2¹⁶ + bl
//   a·b = al·bl + (al·bh + ah·bl)·2¹⁶ + ah·bh·2³²
// 低 64 位 = al·bl + ((al·bh + ah·bl) + (ah·bh << 16)) << 16
// （ah·bh·2³² 已经在 64 位之外，丢掉）
uvec2 psMul32To64(uint a, uint b)
{
    uint al = a & 0xFFFFu;
    uint ah = a >> 16u;
    uint bl = b & 0xFFFFu;
    uint bh = b >> 16u;

    uint ll = al * bl;                       // < 2³²
    uint lh = al * bh;                       // < 2³²
    uint hl = ah * bl;                       // < 2³²
    uint hh = ah * bh;                       // < 2³²

    // 中段 = ll 的高 16 位 + lh + hl（可能溢出 32 位，所以拆成 16 位加）
    uint mid = (ll >> 16u) + (lh & 0xFFFFu) + (hl & 0xFFFFu);
    uint midHi = (mid >> 16u) + (lh >> 16u) + (hl >> 16u) + hh;
    uint low = (mid << 16u) | (ll & 0xFFFFu);
    return uvec2(midHi, low);
}

// 64 位 × 32 位常量 → 低 64 位。
uvec2 psMul32(uvec2 a, uint c)
{
    uvec2 lo = psMul32To64(a.y, c);          // a.y·c
    uvec2 hi = psMul32To64(a.x, c);          // a.x·c 的低 32 位参与 2³² 位
    return uvec2(lo.x + hi.y, lo.y);
}

// 64 位逻辑右移（Kotlin 的 `ushr`）。
uvec2 psShr(uvec2 a, uint n)
{
    if (n == 0u) return a;
    if (n >= 64u) return uvec2(0u, 0u);
    if (n >= 32u)
    {
        return uvec2(0u, a.x >> (n - 32u));
    }
    return uvec2(a.x >> n, (a.y >> n) | (a.x << (32u - n)));
}

// 与 CPU 的 `ValueNoise3.hash` 逐位一致。
//
// Kotlin 原文：
//   var h = seed * 0x27D4EB2F ; h ^= ix*0x9E3779B1 ; h ^= iy*0x85EBCA77 ; h ^= iz*0xC2B2AE3D
//   h = (h xor (h ushr 33)) * 0x7FEB352D ; h = (h xor (h ushr 29)) * 0x846CA68B
//   h = h xor (h ushr 32) ; return (h ushr 11) / 2⁵³
float psHash3(ivec3 cell, uvec2 seed)
{
    uvec2 h = psMul32(seed, 0x27D4EB2Fu);
    h = psXor64(h, psMul32(psSe64(cell.x), 0x9E3779B1u));
    h = psXor64(h, psMul32(psSe64(cell.y), 0x85EBCA77u));
    h = psXor64(h, psMul32(psSe64(cell.z), 0xC2B2AE3Du));

    h = psMul32(psXor64(h, psShr(h, 33u)), 0x7FEB352Du);
    h = psMul32(psXor64(h, psShr(h, 29u)), 0x846CA68Bu);
    h = psXor64(h, psShr(h, 32u));

    // `h ushr 11` 只剩 53 位：低 32 位取 a.y>>11 与 a.x<<21 的拼接，高 21 位是 a.x>>11。
    uvec2 shifted = psShr(h, 11u);
    // 2⁵³ = 9007199254740992；float32 只有 24 位有效位，所以这里必然有 ≤1e−7 的舍入，
    // 换算到高程是毫米级（见文件头的「同源」一节）。
    return (float(shifted.x) * 4294967296.0 + float(shifted.y)) / 9007199254740992.0;
}

// smootherstep（CPU `ValueNoise3.smooth`）。
float psSmooth(float t) { return t * t * t * (t * (t * 6.0 - 15.0) + 10.0); }

// 三维值噪声，[0,1)。CPU `ValueNoise3.value`。
float psValueNoise(vec3 p, uvec2 seed)
{
    vec3 f = floor(p);
    ivec3 c = ivec3(f);
    vec3 s = vec3(psSmooth(p.x - f.x), psSmooth(p.y - f.y), psSmooth(p.z - f.z));

    float c000 = psHash3(c + ivec3(0, 0, 0), seed);
    float c100 = psHash3(c + ivec3(1, 0, 0), seed);
    float c010 = psHash3(c + ivec3(0, 1, 0), seed);
    float c110 = psHash3(c + ivec3(1, 1, 0), seed);
    float c001 = psHash3(c + ivec3(0, 0, 1), seed);
    float c101 = psHash3(c + ivec3(1, 0, 1), seed);
    float c011 = psHash3(c + ivec3(0, 1, 1), seed);
    float c111 = psHash3(c + ivec3(1, 1, 1), seed);

    float x00 = mix(c000, c100, s.x);
    float x10 = mix(c010, c110, s.x);
    float x01 = mix(c001, c101, s.x);
    float x11 = mix(c011, c111, s.x);
    return mix(mix(x00, x10, s.y), mix(x01, x11, s.y), s.z);
}

// fBm（CPU `ValueNoise3.fbm`：每层坐标加 `octave*17.13` 的偏移，gain 0.5 / lacunarity 2）。
float psFbm(vec3 p, uvec2 seed, int octaves)
{
    float amplitude = 1.0;
    float frequency = 1.0;
    float sum = 0.0;
    float normalization = 0.0;
    for (int octave = 0; octave < 8; octave++)
    {
        if (octave >= octaves) break;
        float offset = float(octave) * 17.13;
        sum += amplitude * psValueNoise(p * frequency + vec3(offset), seed);
        normalization += amplitude;
        amplitude *= 0.5;
        frequency *= 2.0;
    }
    return (normalization <= 0.0) ? 0.0 : sum / normalization;
}

// 脊状噪声（CPU `ValueNoise3.ridged`：offet 每层 31.7，ridge = 1−|2v−1|，再平方）。
float psRidged(vec3 p, uvec2 seed, int octaves)
{
    float amplitude = 1.0;
    float frequency = 1.0;
    float sum = 0.0;
    float normalization = 0.0;
    for (int octave = 0; octave < 8; octave++)
    {
        if (octave >= octaves) break;
        float offset = float(octave) * 31.7;
        float raw = psValueNoise(p * frequency + vec3(offset), seed);
        float ridge = 1.0 - abs(2.0 * raw - 1.0);
        sum += amplitude * ridge * ridge;
        normalization += amplitude;
        amplitude *= 0.5;
        frequency *= 2.0;
    }
    return (normalization <= 0.0) ? 0.0 : sum / normalization;
}

// ─── 高度场：15 段频带（逐项照抄 `SurfaceTerrain.BANDS`）─────────────────
//
// 每段：波长（米）、振幅（1σ，米）、fBm 层数、是否脊状。
// **顺序与数值必须与 Kotlin 的 BANDS 完全一致**，改一处就要改两处（同源约束）。

// 带限权重（CPU `SurfaceTerrain.bandWeightFor`：smoothstep(0.6, 2.4, λ/footprint)）。
float psBandWeight(float wavelengthM, float footprintM)
{
    if (footprintM <= 0.0) return 1.0;
    return smoothstep(0.6, 2.4, wavelengthM / footprintM);
}

// 单段频带的带符号噪声（CPU `SurfaceTerrain.signedNoise`：归一到 1σ）。
float psSignedNoise(vec3 direction, float k, int octaves, bool ridged, uvec2 shapeSeed, uvec2 ridgeSeed)
{
    vec3 p = direction * k;
    if (ridged)
    {
        return (psRidged(p, ridgeSeed, octaves) - PS_RIDGED_MEAN) / PS_RIDGED_SIGMA;
    }
    return (psFbm(p, shapeSeed, octaves) - PS_FBM_MEAN) / PS_FBM_SIGMA;
}

// 高度（米，相对基准海平面；正 = 陆地）。
//
// CPU 侧 `SurfaceTerrain.heightMeters` 返回的是"相对海平面"的米数，
// `TerrainHeightField` 再乘 `metersPerNormalizedUnit` 并夹到 ±amplitudeM。
// 这里把两步合在一起，`metersPerNormalizedUnit` 由调用方通过 `amplitudeM` 传进来
// （= amplitudeM / (3 × reliefSigmaMeters)），见 Kotlin 侧 `PlanetSurfaceRecipe`。
float psHeightM(
    vec3 direction,
    float footprintM,
    float metersPerNormalizedUnit,
    float seaLevelM,
    float amplitudeM,
    uvec2 shapeSeed,
    uvec2 ridgeSeed)
{
    // 只对波长 ≥ GPU_MIN_WAVELENGTH_M 的频带求值（float32 精度边界，见文件头）。
    const float minWavelength = 64.0;

    float height = 0.0;

    // 1) 大陆与洋盆
    if (2800000.0 >= minWavelength)
    {
        float w = psBandWeight(2800000.0, footprintM);
        if (w > 0.0) height += 3000.0 * w * psSignedNoise(direction, PS_EARTH_RADIUS_M / 2800000.0, 6, false, shapeSeed, ridgeSeed);
    }
    // 2) 大区起伏
    if (900000.0 >= minWavelength)
    {
        float w = psBandWeight(900000.0, footprintM);
        if (w > 0.0) height += 1600.0 * w * psSignedNoise(direction, PS_EARTH_RADIUS_M / 900000.0, 5, false, shapeSeed, ridgeSeed);
    }
    // 3) 山脉带（脊状）
    if (360000.0 >= minWavelength)
    {
        float w = psBandWeight(360000.0, footprintM);
        if (w > 0.0) height += 1600.0 * w * psSignedNoise(direction, PS_EARTH_RADIUS_M / 360000.0, 4, true, shapeSeed, ridgeSeed);
    }
    // 4) 山脊（脊状）
    if (95000.0 >= minWavelength)
    {
        float w = psBandWeight(95000.0, footprintM);
        if (w > 0.0) height += 1100.0 * w * psSignedNoise(direction, PS_EARTH_RADIUS_M / 95000.0, 4, true, shapeSeed, ridgeSeed);
    }
    // 5) 丘陵
    if (26000.0 >= minWavelength)
    {
        float w = psBandWeight(26000.0, footprintM);
        if (w > 0.0) height += 550.0 * w * psSignedNoise(direction, PS_EARTH_RADIUS_M / 26000.0, 4, false, shapeSeed, ridgeSeed);
    }
    // 6) 谷地与台地
    if (6000.0 >= minWavelength)
    {
        float w = psBandWeight(6000.0, footprintM);
        if (w > 0.0) height += 200.0 * w * psSignedNoise(direction, PS_EARTH_RADIUS_M / 6000.0, 4, false, shapeSeed, ridgeSeed);
    }
    // 7) 坡面
    if (1400.0 >= minWavelength)
    {
        float w = psBandWeight(1400.0, footprintM);
        if (w > 0.0) height += 60.0 * w * psSignedNoise(direction, PS_EARTH_RADIUS_M / 1400.0, 3, false, shapeSeed, ridgeSeed);
    }
    // 8) 冲沟
    if (340.0 >= minWavelength)
    {
        float w = psBandWeight(340.0, footprintM);
        if (w > 0.0) height += 20.0 * w * psSignedNoise(direction, PS_EARTH_RADIUS_M / 340.0, 3, false, shapeSeed, ridgeSeed);
    }
    // 9) 石块
    if (85.0 >= minWavelength)
    {
        float w = psBandWeight(85.0, footprintM);
        if (w > 0.0) height += 5.5 * w * psSignedNoise(direction, PS_EARTH_RADIUS_M / 85.0, 3, false, shapeSeed, ridgeSeed);
    }
    // 10) 草丛级及以下（21 / 5.5 / 1.8 / 0.42 / 0.12 / 0.035 m）：
    //     全部短于 GPU_MIN_WAVELENGTH_M，在 GPU 路径适用的视距下权重已为 0，
    //     故不求值（CPU 侧在这些视距下也一样被带限压成 0）。

    return (height - seaLevelM) * metersPerNormalizedUnit;
}

// 夹到 ±amplitudeM（CPU `TerrainHeightField.clampToAmplitude`）。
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
//
// 种子类型是 `uvec2`（48 位哈希的质量要求，见 `psHash3`）：本文件所有噪声入口都是 `uvec2`，
// 2026-11-21 之前这里错误地沿用了模拟器版的 `uint`，导致**整份真机版材质编译失败、
// 被 `spatialbundle pack` 静默从 bundle 里删掉**（BUG-0124 第 2 次复现）。
float psDemDetailM(vec3 direction, float footprintM, float metersPerUnit, uvec2 noiseSeed)
{
    float weight = smoothstep(0.6, 2.4, 26000.0 / max(footprintM, 1.0));
    if (weight <= 0.0) return 0.0;
    // 两倍频的值噪声（与模拟器版 `psFbm2` 同式：`(n(p) + 0.5·n(2p+17.13)) / 1.5`，
    // 正是 `psFbm(p, seed, 2)` 的归一化结果）。
    float band = 550.0 * weight * (psFbm(direction * (PS_EARTH_RADIUS_M / 26000.0), noiseSeed, 2) - 0.5) / 0.125;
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
    uvec2 noiseSeed,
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

// 中心差分法线（CPU `TerrainHeightField.normalAtInto` 的标量版）。
//
// 四个邻域高度都**带上地貌**（`psLfMeters`）：P2-B5b 之前这里只有 15 段频带，
// 于是"画出来的坑缘没有亮边、撞得到的坑有" —— 那是闸门必须存在的原因。
// 现在地貌是高度场的一部分，坡向 / 明暗 / 碰撞读的是同一份。
vec3 psNormalAt(
    vec3 direction,
    float radiusM,
    float footprintM,
    float metersPerNormalizedUnit,
    float seaLevelM,
    float amplitudeM,
    uvec2 shapeSeed,
    uvec2 ridgeSeed,
    vec3 landformCraterLarge,
    vec3 landformCraterSmall,
    vec3 landformCanyon,
    vec3 landformVolcano,
    vec3 landformDune)
{
    // east = normalize(cross(北极, 径向))；极点附近换 +X（与 CPU 同一套退化处理）。
    vec3 east = vec3(direction.z, 0.0, -direction.x);
    if (dot(east, east) < 1e-12) east = vec3(0.0, -direction.z, direction.y);
    east = normalize(east);
    vec3 north = normalize(cross(direction, east));

    // 差分步长 = 足迹 × 1.5，下限 0.05 m（与 CPU 的同名常量一致）。
    float stepM = max(footprintM * 1.5, 0.05);
    float angularStep = stepM / max(radiusM, 1.0);

    vec3 eastPlus = normalize(direction + east * angularStep);
    vec3 eastMinus = normalize(direction - east * angularStep);
    vec3 northPlus = normalize(direction + north * angularStep);
    vec3 northMinus = normalize(direction - north * angularStep);

    float hEastPlus = psHeightM(eastPlus, footprintM, metersPerNormalizedUnit, seaLevelM, amplitudeM, shapeSeed, ridgeSeed)
        + psLfMeters(eastPlus, footprintM, radiusM, amplitudeM, shapeSeed,
            landformCraterLarge, landformCraterSmall, landformCanyon, landformVolcano, landformDune);
    float hEastMinus = psHeightM(eastMinus, footprintM, metersPerNormalizedUnit, seaLevelM, amplitudeM, shapeSeed, ridgeSeed)
        + psLfMeters(eastMinus, footprintM, radiusM, amplitudeM, shapeSeed,
            landformCraterLarge, landformCraterSmall, landformCanyon, landformVolcano, landformDune);
    float hNorthPlus = psHeightM(northPlus, footprintM, metersPerNormalizedUnit, seaLevelM, amplitudeM, shapeSeed, ridgeSeed)
        + psLfMeters(northPlus, footprintM, radiusM, amplitudeM, shapeSeed,
            landformCraterLarge, landformCraterSmall, landformCanyon, landformVolcano, landformDune);
    float hNorthMinus = psHeightM(northMinus, footprintM, metersPerNormalizedUnit, seaLevelM, amplitudeM, shapeSeed, ridgeSeed)
        + psLfMeters(northMinus, footprintM, radiusM, amplitudeM, shapeSeed,
            landformCraterLarge, landformCraterSmall, landformCanyon, landformVolcano, landformDune);

    float slopeEast = (hEastPlus - hEastMinus) / (2.0 * stepM);
    float slopeNorth = (hNorthPlus - hNorthMinus) / (2.0 * stepM);

    vec3 result = direction - east * slopeEast - north * slopeNorth;
    float length2 = dot(result, result);
    if (length2 < 1e-12) return direction;
    return result / sqrt(length2);
}

// ─── 轨道盘面的起伏层：只扰动**着色法线**（T8，与 Lite 版逐行对应）──────────
//
// 与 `psLandDetail` 共用同一套世界波长与同一个 `psLfBandWeight` 带限曲线，
// 所以"反照率看到的脊"和"光照看到的脊"是同一处。
// 不进 `psHeightM`：那里参与海拔比（海岸线 / 生物群系），塞进 1 km 起伏会挪动海岸线。
float psReliefBandM(vec3 direction, float wavelengthM, float footprintM, float amplitudeM, uint seed)
{
    float weight = psLfBandWeight(wavelengthM, footprintM);
    if (!(weight > 0.0)) return 0.0;
    float phase = PS_EARTH_RADIUS_M / max(wavelengthM, 1.0);
    return amplitudeM * weight * (psValueNoise(direction * phase, seed) - 0.5) * 2.0;
}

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

// ─── 配色：色板分段（CPU `SurfaceColorizer.biomeColorInto`）───────────────
//
// 高度比 h01 = (h/amp + 1)/2；h01 < seaLevel 走第 0→1 段，否则从第 2 段起等分。
vec3 psBiome(float heightRatio, float seaLevel, vec3 p0, vec3 p1, vec3 p2, vec3 p3, vec3 p4)
{
    float height01 = clamp(heightRatio, -1.0, 1.0) * 0.5 + 0.5;
    float sea = clamp(seaLevel, 0.0, 1.0);
    if (height01 < sea)
    {
        float depth = clamp(height01 / max(sea, 1e-9), 0.0, 1.0);
        return mix(p0, p1, depth);
    }
    // 陆地一律从第 2 段起（第 1 段在类地色板里是"浅海"，见 CPU 侧同名注释）。
    float land = clamp((height01 - sea) / max(1.0 - sea, 1e-9), 0.0, 1.0);
    float scaled = land * 3.0;                       // landBands = highest - 2 + 1 = 3（5 色板）
    float band = floor(clamp(scaled, 0.0, 2.999));
    float local = clamp(scaled - band, 0.0, 1.0);
    if (band < 0.5) return mix(p2, p3, local);
    if (band < 1.5) return mix(p3, p4, local);
    return p4;
}

// 光照 + 距离雾（CPU `SurfaceColorizer.shadeInto`）。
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

// ─── 陆地表面 v2：足迹带限的细节 + 坡度岩石 + 峰顶 + 软终结线 + 临边大气 ────
//
// 参考工程 `webgl-seascape-video` 的四条做法搬到陆地上：
// ① 细节必须**绑定像素足迹**（参考工程是一屏固定海面，本项目一像素覆盖 64 m–184 km，
//    固定米级的噪声在远视距下就是逐像素随机点，等同摩尔纹）；
// ② 用**坡度**而不是高度决定材质（岩石在陡坡上，雪在平顶）；
// ③ 光照要**软终结线**（真实大气让明暗过渡跨 10–20°，硬 `max(0, n·l)` 是"真空里的球"）；
// ④ **临边大气**：视线越掠射，穿过的大气越厚（几何空气量 ∝ 1/μ）。
//
// 这一节全部是 GPU 路径独有的；CPU 光栅（`SurfaceColorizer`）没有对应物，
// 所以 A/B 对比时**只能比几何与配色分段，不能逐像素比**。

// 单层世界尺度细节：`wavelengthM` 决定"这块花纹长在哪"（固定米数、锚在天体方向上），
// 足迹决定"这一层还看不看得见"。返回 `(权重, 加权噪声)`（用 vec2 而不是 `inout`，
// 与 lite 版逐字同构，避免两边编译器差异）。
vec2 psDetailBand(vec3 direction, float wavelengthM, float footprintM, float gain, uvec2 seed)
{
    float weight = psLfBandWeight(wavelengthM, footprintM) * gain;
    if (!(weight > 0.0)) return vec2(0.0);
    float phase = PS_EARTH_RADIUS_M / max(wavelengthM, 1.0);
    return vec2(weight, weight * (psValueNoise(direction * phase, seed) - 0.5));
}

/**
 * 地表细节反照率倍率（0.60–1.40）。
 *
 * 两层结构，与 `planetSurfaceLite.glsl` 同构：
 * 1. **世界尺度倍频梯**：5 个固定波长（400 km / 100 km / 25 km / 6.25 km / 1.56 km），
 *    相位锚在天体固定系（`direction × (R / λ)`），每层按足迹淡出。同一片地形在任何视距
 *    都长在同一条经纬上，靠近时长出更细的层。
 * 2. **贴地细粒**：波长 = 足迹 × 16 / 7 / 3，只在足迹 ≤ 120 m 时参与（40→120 m 淡出）。
 *    用天体锚定的相位（`direction × radius / (footprint × 单元)`）—— 64 位模拟没有
 *    float32 的小数位问题（lite 版因此改用锚点相对坐标，见 BUG-0123 根因 B）。
 *
 * @param direction 命中点单位方向（天体坐标）
 * @param radiusM 天体半径（米）—— 只给贴地那一档用；世界梯子的相位固定按地球半径换算
 * @param footprintM 一像素覆盖的地表米数（必须 > 0，调用方已按 64 m 卡门槛）
 * @param seed 形状种子（同一天体同一点细节稳定；不同天体颗粒不同）
 * @return 反照率倍率
 */
float psLandDetail(vec3 direction, float radiusM, float footprintM, uvec2 seed)
{
    // ① 世界尺度倍频梯
    float weightSum = 0.0;
    float wobble = 0.0;
    float gain = 1.0;
    vec2 band = psDetailBand(direction, PS_DETAIL_BAND_1_M, footprintM, gain, psXor64(seed, psU64(0x1F3D5B7Fu)));
    weightSum += band.x;
    wobble += band.y;
    gain *= PS_DETAIL_BAND_GAIN;
    band = psDetailBand(direction, PS_DETAIL_BAND_2_M, footprintM, gain, psXor64(seed, psU64(0x2B4E6C82u)));
    weightSum += band.x;
    wobble += band.y;
    gain *= PS_DETAIL_BAND_GAIN;
    band = psDetailBand(direction, PS_DETAIL_BAND_3_M, footprintM, gain, psXor64(seed, psU64(0x3C5F7D93u)));
    weightSum += band.x;
    wobble += band.y;
    gain *= PS_DETAIL_BAND_GAIN;
    band = psDetailBand(direction, PS_DETAIL_BAND_4_M, footprintM, gain, psXor64(seed, psU64(0x4D70888Fu)));
    weightSum += band.x;
    wobble += band.y;
    gain *= PS_DETAIL_BAND_GAIN;
    band = psDetailBand(direction, PS_DETAIL_BAND_5_M, footprintM, gain, psXor64(seed, psU64(0x5E81979Bu)));
    weightSum += band.x;
    wobble += band.y;

    // ② 像素尺度颗粒（波长 = 足迹 × 16/7/3，永远参与）
    {
        // `radius / footprint` = 沿一圈有多少个像素；除以单元尺寸得到噪声频率。
        float pixelsPerRadian = radiusM / max(footprintM, 0.05);
        float coarse = psValueNoise(direction * (pixelsPerRadian / PS_DETAIL_CELLS_COARSE), psXor64(seed, psU64(0xC2B2AE35u)));
        float medium = psValueNoise(direction * (pixelsPerRadian / PS_DETAIL_CELLS_MEDIUM), psXor64(seed, psU64(0x85EBCA6Bu)));
        float fine = psValueNoise(direction * (pixelsPerRadian / PS_DETAIL_CELLS_FINE), psXor64(seed, psU64(0x9E3779B1u)));
        wobble += (coarse - 0.5) * 0.28 + (medium - 0.5) * 0.42 + (fine - 0.5) * 0.30;
        weightSum += 1.0;
    }

    // 全部层都淡出 = 中性 1.0，不要除零也不要留噪点。
    if (weightSum <= 0.0) return 1.0;
    return clamp(1.0 + (wobble / weightSum) * 2.0 * PS_DETAIL_STRENGTH, 0.60, 1.40);
}

/**
 * 陆地反照率：色板底色 × 细节，再按坡度掺岩石、按高度掺峰顶色。
 *
 * @param biome 高度分段的色板底色（[psBiome]，未受光）
 * @param normal 高度场法线（[psNormalAt]）
 * @param direction 命中点单位方向（天体坐标，≈ 该点的"上"）
 * @param heightRatio `h / amp`（−1 最低，+1 最高）
 * @param peakColor 色板顶色（`p4`）：峰顶向它靠，类地是雪白、荒漠是亮砂
 * @param radiusM 天体半径（米）
 * @param footprintM 一像素覆盖的地表米数（细节噪声的频率基准）
 * @param seed 形状种子
 * @param rockiness 输出：坡度岩石强度 0–1（调试档 9 用它，也决定是否长雪）
 * @return 未受光的反照率（线性光）
 */
vec3 psLandAlbedo(
    vec3 biome,
    vec3 normal,
    vec3 direction,
    float heightRatio,
    vec3 peakColor,
    float radiusM,
    float footprintM,
    uvec2 seed,
    out float rockiness)
{
    // 坡度 = 1 − cos(法线偏离径向的角度)。平地 0，45° 坡 ≈ 0.29。
    float slope = 1.0 - clamp(dot(normal, direction), 0.0, 1.0);
    rockiness = smoothstep(PS_ROCK_SLOPE_START, PS_ROCK_SLOPE_FULL, slope);

    // 岩石 = 去饱和 + 压暗。去饱和用 Rec.601 亮度，不引入新色板（色板仍是唯一配色来源）。
    float luminance = dot(biome, vec3(0.299, 0.587, 0.114));
    vec3 rock = mix(biome, vec3(luminance), PS_ROCK_DESATURATE) * PS_ROCK_BRIGHTNESS;
    vec3 color = mix(biome, rock, rockiness);

    // 峰顶：只有"高且平"才掺顶色（`1 − rockiness`），山脊线因此是深色岩石夹亮顶。
    float peak = smoothstep(PS_PEAK_START, PS_PEAK_FULL, heightRatio) * (1.0 - rockiness);
    color = mix(color, peakColor, peak * PS_PEAK_MIX);

    // 细节乘在最后：岩石与峰顶一样有颗粒感（不是只让草地有噪点）。
    return color * psLandDetail(direction, radiusM, footprintM, seed);
}

/**
 * 岩质 / 冰质地表的最终光照（`psShade` 的地表版，多一条软终结线）。
 *
 * @param albedo 未受光反照率（[psLandAlbedo]）
 * @param normal 高度场法线
 * @param sunDir 指向主星的方向（天体坐标，单位）
 * @param hasAtmosphere 1 = 有大气（环境光更高）
 * @return 线性颜色（未色调映射）
 */
vec3 psShadeTerrain(vec3 albedo, vec3 normal, vec3 sunDir, float hasAtmosphere)
{
    float ambient = (hasAtmosphere > 0.5) ? PS_AMBIENT_WITH_ATMOSPHERE : PS_AMBIENT_AIRLESS;
    float ndl = dot(normal, sunDir);
    // 2026-12-05（T8）：旧式以 `PS_TERMINATOR_FULL` 作 Lambert 的上端，ndl ≥ 0.22 之后恒为 1，
    // 日面没有明暗响应，任何地形起伏都被压成一片平色。现在只在终线附近收口，
    // 日面保留完整 Lambert 斜率（中间调一半亮度），起伏因此有亮面与暗面。
    float lambert = smoothstep(PS_TERMINATOR_START, PS_TERMINATOR_KNEE, ndl) * max(ndl, 0.0);
    return clamp(albedo * (ambient + PS_DIFFUSE * lambert), vec3(0.0), vec3(1.0));
}

/**
 * 临边大气强度（0 = 天底方向，1 = 圆盘边缘）。
 *
 * 几何空气量近似：视线天底角余弦 `mu = dot(径向, 命中点→眼)`，光程 ∝ 1/μ。
 * 这里用 `1 − smoothstep` 代替 1/μ —— 1/μ 在 μ→0 发散，边缘会烧成白环。
 * 用 `1 − smoothstep(小, 大)` 而不是 `smoothstep(大, 小)`：后者两端点顺序反了，
 * GLSL 规范对 `edge0 >= edge1` **不保证结果**。
 *
 * @param mu 视线天底角余弦（0 掠射 / 1 正对）
 */
float psLimbHaze(float mu)
{
    return 1.0 - smoothstep(PS_LIMB_HAZE_FULL, PS_LIMB_HAZE_START, clamp(mu, 0.0, 1.0));
}

/**
 * 把临边大气掺进地表色。夜面的边缘是暗的（散射光来自主星），所以散射色先按日照加权。
 *
 * @param color 受光后的地表色
 * @param haze 临边强度（[psLimbHaze]；调用方在无大气天体上传 0）
 * @param direction 命中点单位方向（天体坐标）
 * @param sunDir 指向主星的方向（天体坐标，单位）
 * @param hazeColor 大气散射色（线性光，按气候档由端口给；见 `PS_LIMB_HAZE_MAX` 上方注释）
 */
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
// 与 `planetSurfaceLite.glsl` 的同名函数逐行一致（公式与常量必须两文件相同，
// 否则 T2 在模拟器与真机上会看到两套大气）。
//
// 为什么需要：`psSky` 按"眼睛所在高度的大气密度"算（density = exp(−眼高/标高)），
// 300 km 高度上 ≈ 0，于是盘外只剩星场，行星像一颗裸球。
// 真正的成因是射线虽然没打到球面，但它**从大气壳里穿过**，沿切线路径的散射光投向观察者。
// 这一项是那条路径的解析近似（不新增球壳求交，片元预算不能涨）。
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
// 壳厚同 lite 版：3%→5%、软度 2.20→1.60、峰值 0.50→0.90。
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

// ─── 云层：同心球壳 + 频带 + 云团颗粒 ─────────────────────────────────────
//
// 与 CPU 侧 `surface/CloudField.kt` **同源**：同一组常量、同一个种子派生
// （`psXor64(seed, uvec2(0x51ED270B, 0x9E3779B9))`）、同一条 `ValueNoise3` 噪声核。
// 四层同心球壳给视差，五个细节频带按"这一档在这个视距下占几个像素"依次淡入：
// 远景只剩最粗的包络（球面上的云系），靠近后更细的一档从 0 像素涨到可分辨，
// 最细那档被画成一颗颗圆团（粒子点云）；进大气时格子涨到几十像素，
// 颗粒量化退场，几层壳叠成连续云体 —— 这就是"越近越细"的全部机制。
//
// 为什么 2026-11-21 从"多层壳"改成**体积步进**：
// 球壳版把云压成四张零厚度的球面 —— 沿一条视线只有四个采样点，云的边缘由这四个
// 离散交点决定，云体没有上下沿也没有内部自阴影。改成沿视线积分之后（`psCloudSlabSpan`
// → `psCloudVolumeDensity` 逐步），云有了真正的厚度与"云顶亮 / 云底暗"。
// 球壳那套常量（层高 / 各层 alpha）没有废：它们现在定义体积剖面的**四个高斯中心与峰值**
// （`psCloudVerticalProfile`），所以换绘制方式时云的高度与浓淡都不跳。
//
// 平台限制仍然成立：这里没有 `sampler3D`，也没有主画面后处理入口（KB 06 §4.0.2），
// 所以三维噪声是**算出来的**（`psCloudDensity` 的五个频带），步进用的是解析密度。
//
// 代价：16 步 × 每步 1 次密度（包络 fBm + 中层 fBm + 最多 2 档颗粒）+ 3 步自阴影。
// 密度为 0 的步与降到透过率下限之后的步都 `break`，太空视角的实际步数远小于 16。
const float PS_CLOUD_SHELL_GAP_MIN_PX = 2.0;   // 补层（2 km / 9 km）开始出现：与主层的视差
const float PS_CLOUD_SHELL_GAP_FULL_PX = 6.0;  // 补层满权重处（像素）
const float PS_CLOUD_SHADOW_STRENGTH = 0.34;   // 云影压暗地表的比例（0 = 无影，1 = 全黑）
// 2026-11-28 起云影不再单独乘云量系数（`PS_CLOUD_SHADOW_COVERAGE` 已删）：
// 它改成与云自阴影同一条太阳方向光程，用与可见云**相同的 `coverage`**，影子才对得上画出来的云。

// ─── 体积云 ───────────────────────────────────────────────────────────────
// 与 `CloudField` 的 `VOLUME_* / EXTINCTION_PER_M / MARCH_MAX_LENGTH_M / LIGHT_STEP_M`
// 逐个同值（`CloudFieldParityTest` 锁）。步数另锁 `GpuCloudMarch.STEPS_FULL` / `LIGHT_STEPS_FULL`。
//
// 前四个是**地球档**：V1（2026-11-27）起云带的上下沿与剖面尺度由端口 `cloudDeck` /
// `cloudDeckEdge` 逐天体写入（火星 15–25 km、金星 45–70 km 以前全被画在 2–13 km）。
// 常量本身保留：它们是 `CloudDeck.EARTH` 的镜像值，也是单测的对照基准。
const float PS_CLOUD_VOLUME_BASE_M = 2000.0;            // 云带下沿（米，相对平均半径）＝地球档
const float PS_CLOUD_VOLUME_TOP_M = 13000.0;            // 云带上沿（米）＝地球档
const float PS_CLOUD_VOLUME_LOBE_HALF_WIDTH_M = 1200.0; // 单层高斯半宽（米）＝地球档
const float PS_CLOUD_VOLUME_EDGE_RAMP_M = 600.0;        // 上下沿软起落厚度（米）＝地球档
const float PS_CLOUD_EXTINCTION_PER_M = 0.0005;         // 消光系数（1/米）= 1/2000
const float PS_CLOUD_MARCH_MAX_LENGTH_M = 120000.0;     // 单次步进的最大视线长度（米）
const float PS_CLOUD_LIGHT_STEP_M = 1200.0;             // 自阴影步长（米）
const float PS_CLOUD_MAX_STEP_ALPHA = 0.35;             // 单步不透明度上限
const float PS_CLOUD_MIN_TRANSMITTANCE = 0.01;          // 低于它提前结束
// V1（2026-11-27）：旧式受光 `(0.30 + 0.70·T) · mix(0.45, 1.0, facing)` 已换成
// `psCloudLight`（多散射 + 高度环境光 + 归一化相位）。这个常量不再参与计算，
// 保留只为与 `GpuCloudMarch.CLOUD_BASE_BRIGHTNESS` 的镜像锁（`CloudFieldParityTest`）。
const float PS_CLOUD_BASE_BRIGHTNESS = 0.45;            // 旧式顶光亮度下限（不再使用）
const int PS_CLOUD_MARCH_STEPS = 16;                    // = `GpuCloudMarch.STEPS_FULL`

// ─── 云顶起伏（T10，2026-12-05）：假法线明暗 ─────────────────────────────
// 正视轨道下云的顶面是一整片同亮度的白（密度在云顶变化很慢，受光项跟着变化很慢），
// 眼睛读不到起伏就只能读成"糊"。这里用密度沿**太阳切向**的两点差造一个假法线，
// 只取倾斜在太阳方向上的投影 ⇒ 平地严格为 0，不改变整体亮度。
// 六个常量与 `CloudField.TOP_SHADE_*` 逐值相同（`CloudFieldParityTest` 锁），
// 且与模拟器版 `planetSurfaceLite.glsl` 逐字一致。
const float PS_CLOUD_TOP_SHADE_CONTRAST_EPS = 0.12;     // 密度和下限（压薄云丝噪声）
const float PS_CLOUD_TOP_SHADE_GAIN = 0.55;            // 明暗幅度上限
const float PS_CLOUD_TOP_SHADE_GATE = 0.55;             // 只给还没被自己挡住的那几层加
const float PS_CLOUD_TOP_SHADE_OFFSET_FOOTPRINTS = 2.0; // 差分偏移（像素足迹倍数，带限）
const float PS_CLOUD_TOP_SHADE_MIN_OFFSET_M = 120.0;    // 差分偏移下限（米）
const float PS_CLOUD_TOP_SHADE_MIN_SUN_NORMAL = 0.25;   // 平地受光余弦下限（防晨昏线烧黑）

/**
 * 天空射线也积分云层的**高度上限**（米）：60 km（= 大气标高 8 km 的 7.5 倍）。
 *
 * 为什么要有上限而不是无条件积分：
 * - 60 km 以上行星圆面几乎占满窗，天空像素少，但**轨道视角**（20 000 km）天空占八成，
 *   每像素再走 16 步 × 每步 3 次自阴影 = 十几倍噪声开销；
 * - 那个高度上"云在天上"的观感本来由**打过球面**的路径承担，天空射线多积一次是重复。
 *
 * 60 km 以下（正是降落最后一段）天空占比可观、开销可接受，且这一段原本**一片云都没有**
 * （T2 只画天光、T3 云穹顶还没接管，BUG-0167 根因 D）。
 */
const float PS_SKY_CLOUD_MAX_ALTITUDE_M = 60000.0;
const int PS_CLOUD_LIGHT_STEPS = 3;                     // = `GpuCloudMarch.LIGHT_STEPS_FULL`
// 昼夜因子：与 `AtmosphereSky.SUN_UP_LOW / SUN_UP_FULL` 同值（云与天空同一时刻亮起来）。
const float PS_CLOUD_DAY_LOW = -0.18;
const float PS_CLOUD_DAY_FULL = 0.10;
// 包络频率：一格约 1/6 弧度（≈1 060 km，云系尺度）。与 `CloudField.BAND_SCALES[0]` 同值。
// 2026-12-05 由 2.35（2 715 km）改来，依据是**轨道视角的悬崖实测**：2 715 km 比整片盘面
// （12° 半角 ≈ 2 400 km）还大，盘面里只有一个包络值，云量阈值整片同时跨过 ——
// `cloud coverage 0.0–0.5` 与 `0.6–1.0` 两组帧逐像素相同（云像素占比 1.7% → 81.8%）。
// 1 060 km 让盘面容下约 2.3 格。更旧的 22（≈290 km）是另一头的问题：没有大尺度托底，
// 云看起来像"撒了一把白斑"（2026-11-21 的结论）。
const float PS_CLOUD_ENVELOPE_SCALE = 6.0;
// 包络的倍频层数 / 振幅衰减 / 每层坐标偏移（与 `CloudField.ENVELOPE_OCTAVES / _GAIN / _OFFSET` 同值）。
// 6 层把 1 060 km 一路接到 33 km；gain 0.58（不是 0.5）让 265 / 132 km 两层仍带 0.34 / 0.20
// 的振幅，云系边缘才有团块轮廓（参考 `ZyFou/ProceduralPlanets` 的多尺度云场）。
const int PS_CLOUD_ENVELOPE_OCTAVES = 6;
const float PS_CLOUD_ENVELOPE_GAIN = 0.58;
const float PS_CLOUD_ENVELOPE_OCTAVE_OFFSET = 17.13;
// 域扭曲强度（基础格比例）与位移场层数（与 `CloudField.WARP_STRENGTH / WARP_OCTAVES` 同值）。
// 位移场只算一次 / 像素（`psCloudWarp`），步进循环里共用 —— 否则每步多 6 次噪声。
const float PS_CLOUD_WARP_STRENGTH = 0.6;
const int PS_CLOUD_WARP_OCTAVES = 2;
// 云边软过渡（噪声值域单位）：0.06 ≈ 包络场（6 层倍频，σ≈0.15）的 0.4σ，
// 云边才是"边"而不是"整片渐变"。0.22（旧值）在 σ≈0.09 的场上是 2.4σ ⇒ 云与晴空之间
// 铺了几百像素的过渡，这是"整窗一块淡蓝板"的直接原因。换层数必须重算（见 `CloudField.EDGE_SOFTNESS`）。
const float PS_CLOUD_EDGE_SOFTNESS = 0.06;
// 中层侵蚀：只压不抬。下限 0.30 让 85 档（30–500 px 的云块）能真的压出晴空；
// 上限 1.00 不再放大 —— 旧值 1.10 会把细节链压出来的对比度原样抵回去（BUG-0136 根因 B）。
const float PS_CLOUD_EROSION_MIN = 0.30;
const float PS_CLOUD_EROSION_GAIN = 0.70;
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
const float PS_CLOUD_CLEAR_MAX = 0.98;             // 晴空阈值上限（云量 0 时也不到 1）
// ─── 成片与风蚀（2026-12-05，T11；与 `CloudField` 同名常量逐值相同）────────────
// 6 层倍频一起过阈值时，最细一层（≈33 km ≈ 7 px）也在决定"这段是不是云" ⇒
// 轨道正视读成"一堆小块叠加"。现在只有前 3 层（1 060 / 530 / 265 km）决定云的存在，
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
// 云的纬度带（与 `CloudLatitudeBands` 同值）：六倍角 / 二倍角振幅，以及增益安全夹。
// 赤道与中纬多云（cos 6φ = +1）、副热带干（−1）；二倍角把极区从"最干"抬回中等偏少。
const float PS_CLOUD_LATITUDE_SIXFOLD = 0.20;
const float PS_CLOUD_LATITUDE_TWOFOLD = -0.08;
const float PS_CLOUD_LATITUDE_GAIN_MIN = 0.60;
const float PS_CLOUD_LATITUDE_GAIN_MAX = 1.40;

// ─── W1 形状核（2026-11-27，与 `CloudField` 的 TOWER_* / WORLEY_* 同值）──────
// 方法出处：`github.com/jjcm/petalwake` `src/world/clouds.js`（MIT）的"反相 worley +
// 每格塔高"结构；常量按本项目云带重新标定（见 `CloudField` 各常量的注释）。
/** 云塔高度噪声的格尺度（米）：一格 3.4 km。 */
const float PS_CLOUD_TOWER_CELL_M = 3400.0;
/** 塔高下限占云带厚度的比例：0.24 × (13−2) km + 2 km ≈ 4.6 km（地球档）。 */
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
/** 相位归一化基准（mu = 0 处的相位值）：输出是线性色、没有 bloom，必须归一到 1 附近。 */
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

/**
 * 壳高度（米，相对平均半径）：`下沿 + 份额 × 厚度`（`CloudDeck.altitudesM`）。
 *
 * V1（2026-11-27）：不再返回地球常数 —— 云带由端口给，火星 / 金星的云才落在正确高度。
 *
 * @param deck `(下沿米, 上沿米, 高斯半宽米)`：端口 `cloudDeck`
 * @param shell 壳序号 0..3（低云 / 主积云 / 中高云 / 卷云）
 */
float psCloudShellAltitude(vec3 deck, int shell)
{
    return deck.x + psCloudShellShare(shell) * max(deck.y - deck.x, 0.0);
}

// 各壳不透明度上限：低层厚、卷云薄。与 `CloudField.SHELL_ALPHA_MAX` 一致。
float psCloudShellAlpha(int shell)
{
    if (shell == 0) return 0.42;
    if (shell == 1) return 0.92;
    if (shell == 2) return 0.62;
    return 0.34;
}

// 各壳背光侧亮度系数：云底灰、云顶亮。与 `CloudField.SHELL_BASE_BRIGHT` 一致。
float psCloudShellBright(int shell)
{
    if (shell == 0) return 0.48;
    if (shell == 1) return 0.55;
    if (shell == 2) return 0.68;
    return 0.78;
}

// 各壳的云量系数：薄层（卷云）只覆盖一部分，2 km 层云铺得更满。
float psCloudShellCoverage(int shell, float coverage)
{
    if (shell == 0) return coverage * 0.80;
    if (shell == 1) return coverage;
    if (shell == 2) return coverage * 0.65;
    return coverage * 0.55;
}

// 细带频率：下标 0..2 对应 850 / 8500 / 85000（与 `CloudField.BAND_SCALES[2..4]` 一致）。
float psCloudFineBandScale(int band)
{
    if (band == 0) return 850.0;
    if (band == 1) return 8500.0;
    return 85000.0;
}

/**
 * 视线与一张云壳的最近交点。
 *
 * 眼睛在天体坐标系里的位置是 `camBody`（米），视线单位方向 `rayBody`；
 * 解 |camBody + t·rayBody|² = shellRadiusM²。
 *
 * @return 交点沿视线的距离 t（米）；< 0 = 这条视线没打到这张壳（或眼睛在壳内）
 */
float psCloudShellHit(vec3 camBody, vec3 rayBody, float shellRadiusM)
{
    float b = dot(camBody, rayBody);
    float c = dot(camBody, camBody) - shellRadiusM * shellRadiusM;
    float discriminant = b * b - c;
    if (discriminant <= 0.0) return -1.0;
    float t = -b - sqrt(discriminant);
    // 眼睛在壳内（贴地看天）时近交点为负：云在天上，不该盖到脚下。
    return (t > 0.0) ? t : -1.0;
}

/**
 * 一个细节频带的一格在屏幕上占几个像素。
 *
 * 推导：噪声坐标是 `方向 × scale`，一格对应 `1/scale` 弧度；天体表面 `1` 弧度
 * 约 `radiusM` 米，一个像素覆盖 `footprintM` 米 ⇒ `radiusM / (scale × footprintM)`。
 * 与云壳高度无关（壳上半径与像素足迹同比放大）。CPU 侧同一条公式：
 * `CloudField.cellPixels`。
 *
 * @param bandScale 频带频率（22 / 85 / 850 / 8500 / 85000）
 * @param radiusM   天体半径（米）
 * @param footprintM 一个像素覆盖的地表米数（米）
 */
float psCloudCellPixels(float bandScale, float radiusM, float footprintM)
{
    if (bandScale <= 0.0 || radiusM <= 0.0 || footprintM <= 0.0) return 0.0;
    return radiusM / (bandScale * footprintM);
}

/** 频带出现权重：1.5 像素以下不画，4 像素以上全权重（`CloudField.presenceWeight`）。 */
float psCloudPresence(float cellPx)
{
    return smoothstep(PS_CLOUD_BAND_PRESENCE_MIN_PX, PS_CLOUD_BAND_PRESENCE_FULL_PX, cellPx);
}

/**
 * 频带的颗粒量化权重：该档的格子该不该画成"一颗颗圆团"（`CloudField.particleWeight`）。
 *
 * 3 像素以下满权重（小格上圆团就是点），24 像素起退，56 像素以外完全退成连续云体。
 */
float psCloudParticle(float cellPx)
{
    return psCloudPresence(cellPx) *
        (1.0 - smoothstep(PS_CLOUD_BAND_PARTICLE_FADE_PX, PS_CLOUD_BAND_PARTICLE_GONE_PX, cellPx));
}

/**
 * 实心云核权重：近景 0（保留体积浓淡），轨道 1（云顶不封顶 ⇒ 实心亮核）。
 *
 * 与 `CloudField.coreFill` 逐字同构（`CloudFieldParityTest` 锁常量）：
 * 一片云在屏幕上只剩几个像素时，单层密度就是那个像素的不透明度，
 * 不填实就只能画出掺了洋面色的灰白薄纱。
 */
float psCloudCoreFill(float footprintM)
{
    if (!(footprintM > PS_CLOUD_CORE_FILL_NEAR_M)) return 0.0;
    float t = clamp((footprintM - PS_CLOUD_CORE_FILL_NEAR_M) /
        (PS_CLOUD_CORE_FILL_FULL_M - PS_CLOUD_CORE_FILL_NEAR_M), 0.0, 1.0);
    return t * t * (3.0 - 2.0 * t);
}

/**
 * 包络的域扭曲位移（噪声空间，单位 = 包络基础格）。
 *
 * 与 `ValueNoise3.warpInto`（lab `ValueNoise3.warp` 的移植）同构：三轴各一次 fBm，
 * 减去 0.5 后乘 `2 × 强度`。**每轴带自己的常数偏移**（11.3 / 27.1 / 41.9），
 * 否则三个分量的位移场相同，等于沿对角线整体平移，揉不出旋涡。
 *
 * 只在每个像素算一次（`psApplyCloudDecks` 里算好传进步进循环）。
 *
 * @param base `direction × PS_CLOUD_ENVELOPE_SCALE`（基础格空间）
 * @return 位移量（基础格单位，正负各 `PS_CLOUD_WARP_STRENGTH`）
 */
vec3 psCloudWarp(vec3 base, uvec2 seed)
{
    vec3 offset = vec3(
        psFbm(base + vec3(11.3, 0.0, 0.0), seed, PS_CLOUD_WARP_OCTAVES) - 0.5,
        psFbm(base + vec3(0.0, 27.1, 0.0), seed, PS_CLOUD_WARP_OCTAVES) - 0.5,
        psFbm(base + vec3(0.0, 0.0, 41.9), seed, PS_CLOUD_WARP_OCTAVES) - 0.5);
    return offset * (2.0 * PS_CLOUD_WARP_STRENGTH);
}

/**
 * 包络场（0–1，`CloudField.envelopeField` 的同源实现）：多层倍频，逐层按像素宽度淡入。
 *
 * ```
 * n = Σ wₖ · 0.5ᵏ · value(p · 2ᵏ + 17.13k) / Σ wₖ · 0.5ᵏ
 * ```
 *
 * 淡出是**加权归一**的：`wₖ → 0` 时该层从分子分母同时退出，场的均值（0.5）不变，
 * 于是"细节消失"不会变成"云量变多"。
 *
 * @param warped 已经加上域扭曲位移的采样坐标（基础格空间）
 * @param footprintM 一个像素覆盖的地表米数（米）；`<= 0` = 不知道视距，全部层满权重
 * @param detail 输出：细结构包络值（0–1，均值 0.5；不可见时回 0.5）
 */
float psCloudEnvelopeSplit(vec3 warped, float radiusM, float footprintM, uvec2 seed, out float detail)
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
            // 前 PS_CLOUD_ENVELOPE_PRESENCE_OCTAVES 层决定"有没有云"（成片的骨架），
            // 其余只调制浓淡 —— 让最细那层也去决定云的存在，就是把云切成小块。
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
float psCloudEnvelope(vec3 warped, float radiusM, float footprintM, uvec2 seed)
{
    float detail;
    return psCloudEnvelopeSplit(warped, radiusM, footprintM, seed, detail);
}

/**
 * 细结构折算成浓淡乘子（与 `CloudField.Sampler.sheetDetailFactor` 逐行镜像）。
 *
 * 细结构只能在 `[PS_CLOUD_DETAIL_FLOOR, 1]` 之间调制，永远不能把云压成 0，
 * 否则云系内部会被打出许多小孔（远看就是"小块叠加"）。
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
 * 晶格哈希的**原始 64 位**版本（`psHash3` 会把它压成 53 位浮点，取不出三个 8 位抖动分量）。
 *
 * 混淆步骤与 `psHash3` 逐行相同，只是不除以 2⁵³ —— 所以 worley 的特征点抖动
 * 与值噪声用的是同一套晶格哈希，换 `CloudField` 的哈希时两边一起变。
 */
uvec2 psCellHash64(ivec3 cell, uvec2 seed)
{
    uvec2 h = psMul32(seed, 0x27D4EB2Fu);
    h = psXor64(h, psMul32(psSe64(cell.x), 0x9E3779B1u));
    h = psXor64(h, psMul32(psSe64(cell.y), 0x85EBCA77u));
    h = psXor64(h, psMul32(psSe64(cell.z), 0xC2B2AE3Du));
    h = psMul32(psXor64(h, psShr(h, 33u)), 0x7FEB352Du);
    h = psMul32(psXor64(h, psShr(h, 29u)), 0x846CA68Bu);
    return psXor64(h, psShr(h, 32u));
}

/**
 * 反相 worley（细胞）噪声：3×3×3 邻域里取最近特征点的距离，返回 `1 − sqrt(d²)`。
 *
 * 方法出处：`github.com/jjcm/petalwake` `src/world/clouds.js`（MIT）的
 * "反相 worley + 每格塔高"结构（公开实现，按 `algorithm-provenance.mdc` 第 1 档就地实现）。
 * 与 `CloudField.Sampler.worleyMask` 同一条公式：连续、单峰，用来把值噪声的低频云系
 * 改成圆润的云块。两侧晶格哈希不同源（64 位 vs CPU 的 `ValueNoise3`），
 * 所以云团位置不逐位相同 —— 形状统计与阈值一致即可（KB 06 §4.0.2）。
 *
 * @param samplePoint 已乘频率的采样坐标（格单位）
 * @param seed 该壳的噪声种子
 */
float psCloudWorley(vec3 samplePoint, uvec2 seed)
{
    vec3 base = floor(samplePoint);
    ivec3 latticeCell = ivec3(base);
    vec3 fractional = samplePoint - base;
    float nearest = 1e9;
    for (int offsetZ = -1; offsetZ <= 1; offsetZ++)
    {
        for (int offsetY = -1; offsetY <= 1; offsetY++)
        {
            for (int offsetX = -1; offsetX <= 1; offsetX++)
            {
                ivec3 neighbor = latticeCell + ivec3(offsetX, offsetY, offsetZ);
                // 一次 64 位哈希取三个 8 位分量当特征点抖动（比三次哈希便宜 2/3）。
                uvec2 h = psCellHash64(neighbor, seed);
                vec3 jitter = vec3(
                    float(h.x & 0xFFu),
                    float((h.x >> 8) & 0xFFu),
                    float((h.y & 0xFFu))) / 255.0;
                vec3 delta = vec3(float(offsetX), float(offsetY), float(offsetZ)) + jitter - fractional;
                nearest = min(nearest, dot(delta, delta));
            }
        }
    }
    return clamp(1.0 - sqrt(nearest), 0.0, 1.0);
}

/**
 * 云团遮罩：**跨格连续**的三维值噪声阈值场（`CloudField.puffMask` 的同源实现）。
 *
 * 旧实现是"每格一个中心略偏、半径 0.60–0.95 的圆团"：半径大于半格宽 0.5，球面探进邻格，
 * 而邻格只用自己的哈希看不见它 ⇒ 格界面上遮罩从 1 硬跳到 0，云的轮廓变成被立方格
 * 裁掉的直线段（BUG-0156 根因 A）。值噪声在晶格点之间做 smootherstep 插值，
 * 格界面两侧是同一条等值面，遮罩处处连续。
 *
 * W1（2026-11-27）：与 `CloudField.Sampler.puffMask` 同一条混合 —— 值噪声保证云系的
 * 低频走向，反相 worley 只把云块内部改成圆润凸起，权重 `PS_CLOUD_WORLEY_WEIGHT = 0.32`。
 * 两者用**不同的阈值**：反相 worley 的分布均值比值噪声低（格边多、团心少）。
 */
float psCloudPuff(vec3 direction, float scale, uvec2 shellSeed)
{
    vec3 samplePoint = direction * scale;
    float valueMask =
        smoothstep(PS_CLOUD_PUFF_NOISE_LOW, PS_CLOUD_PUFF_NOISE_HIGH, psValueNoise(samplePoint, shellSeed));
    float worleyMask =
        smoothstep(PS_CLOUD_WORLEY_LOW, PS_CLOUD_WORLEY_HIGH, psCloudWorley(samplePoint, psXor64(shellSeed, psU64(0x51ED270Bu))));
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
 * @param towerSeed 塔高噪声种子（与体积场种子异或，避免塔高与云形绑死）
 */
float psCloudTowerTopShare(vec3 direction, float radiusM, uvec2 towerSeed)
{
    if (radiusM <= 0.0) return 1.0;
    float scale = radiusM / PS_CLOUD_TOWER_CELL_M;
    // 变量名不能叫 `sample`：它是 GLSL ES 的保留字，物化编译会报 "Reserved word"
    // （2026-11-27 实测：材质被静默跳过、bundle 里没有 materialinstance，见 BUG-0124）。
    float towerNoise = psValueNoise(direction * scale, towerSeed);
    return mix(PS_CLOUD_TOWER_TOP_SHARE_MIN, 1.0, towerNoise);
}

/**
 * 与 [psCloudDensity] 同一条公式，但**位移场由调用方给**（体积步进路径每像素只算一次）。
 *
 * 三层：包络（云系在哪）→ 中层（撕出云块）→ 细带（把云块切成云团）。
 * 后两层只在"该档看得见"时参与，所以远景的代价比近景低、观感也不会跳。
 *
 * @param direction 天体坐标下的单位方向
 * @param warp 该方向的域扭曲位移（`psCloudWarp(direction × PS_CLOUD_ENVELOPE_SCALE, seed)`）
 * @param radiusM   天体半径（米），用于把频带频率换成屏幕像素
 * @param footprintM 一个像素覆盖的地表米数（米）
 * @param coverage  云量（`PlanetAppearance.cloudCoverage`：0 = 无云、1 = 全云）
 * @param shellSeed 该壳的噪声种子（`CloudField.shellSeed`）
 */
/**
 * 云的**纬度带**增益（1 = 标称云量）：与 `CloudLatitudeBands.coverageGain` 逐字同构。
 *
 * 地球的纬向平均云量可粗拟合为六倍角余弦：赤道（ITCZ）与 ±60°（风暴带）多云、
 * ±30°（副热带下沉）最干；再叠二倍角把极区抬回"中等偏少"。
 * 只按纬度、不按经度，所以同一颗天体在四条绘制路径上取到的云量一致。
 *
 * @param directionY 天体坐标系单位方向的 y 分量（极轴 +Y），即 `sin(纬度)`
 */
float psCloudLatitudeGain(float directionY)
{
    float y = clamp(directionY, -1.0, 1.0);
    float y2 = y * y;
    float y4 = y2 * y2;
    // cos(6φ) = 1 − 18y² + 48y⁴ − 32y⁶、cos(2φ) = 1 − 2y²（y = sinφ 的切比雪夫形式）
    float sixfold = 1.0 - 18.0 * y2 + 48.0 * y4 - 32.0 * y4 * y2;
    float twofold = 1.0 - 2.0 * y2;
    return clamp(
        1.0 + PS_CLOUD_LATITUDE_SIXFOLD * sixfold + PS_CLOUD_LATITUDE_TWOFOLD * twofold,
        PS_CLOUD_LATITUDE_GAIN_MIN,
        PS_CLOUD_LATITUDE_GAIN_MAX);
}

float psCloudDensityWarped(vec3 direction, vec3 warp, float radiusM, float footprintM, float coverage, uvec2 shellSeed)
{
    // 云量是"多少云"，阈值是"多少晴" —— 必须取反。
    // 直接拿云量当阈值会让干旱天体反向变成全云（火星 0.07 ⇒ 阈值 0.07 ⇒ 近满云）。
    // 云量再按纬度分区（赤道辐合带 / 副热带干旱 / 中纬风暴带），否则整颗行星是一层均匀云毯。
    float threshold = clamp(1.0 - coverage * psCloudLatitudeGain(direction.y), 0.0, PS_CLOUD_CLEAR_MAX);

    // 中层噪声（85 档）：先算，因为它同时决定风切位移（见下）。
    float clusterWeight = psCloudPresence(psCloudCellPixels(85.0, radiusM, footprintM));
    float cluster = (clusterWeight > 0.0) ? psFbm(direction * 85.0, shellSeed, 2) : 0.5;

    // 风切：把包络的采样方向沿东向推开，幅度由中层噪声决定 ⇒ 云被剪成沿东向拉长的丝。
    // 幅度乘 clusterWeight：这一档在屏上看不清时自动退化成各向同性（连续收到 0，不是硬切）。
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

    // 中层：把云系撕出缝隙。侵蚀**只压不抬**（0.30–1.00）：上限 1.00 不再放大，
    // 因为旧值 1.10 会把细带压出来的对比度原样抵回去（BUG-0136 根因 B）。
    if (clusterWeight > 0.0)
    {
        float cluster = psFbm(direction * 85.0, shellSeed, 2);
        float erosion = PS_CLOUD_EROSION_MIN +
            PS_CLOUD_EROSION_GAIN * smoothstep(PS_CLOUD_EROSION_NOISE_LOW, PS_CLOUD_EROSION_NOISE_HIGH, cluster);
        // 侵蚀只削"边"，不封顶"云顶"：κ + (1−κ)·density·fill。fill=0（近景）逐位等于旧式。
        // 与 `CloudField.shapeDensity` 逐字同构（`CloudFieldParityTest` 锁）。
        float blend = 1.0 + (erosion - 1.0) * clusterWeight;
        density *= blend + (1.0 - blend) * density * psCloudCoreFill(footprintM);
    }

    // 细带：把云块改成一颗粒子。三档按各自像素宽度依次接上（权重 0 时跳过，不付采样）。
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
 * 一张云壳在某方向上的覆盖度（0 = 晴，1 = 满云）：自己算一次域扭曲，再走 [psCloudDensityWarped]。
 *
 * 必须定义在 [psCloudDensityWarped] **之后**：GLSL 没有隐式前向声明，
 * 先调用后定义会报 `no matching overloaded function found`，
 * 而 `spatialbundle pack` 会把这条错误吞掉、只把材质从 bundle 里删掉（BUG-0124）。
 *
 * 壳路径 / 取证档每条视线只采一次，所以在这里算位移场（3 次 fBm）不会放大；
 * 体积步进那条路径**不能**用它 —— 每步重算位移场要多付 6 次噪声，
 * 那边由 `psApplyCloudDecks` 算好一次传进去（见 [psCloudDensityWarped]）。
 */
float psCloudDensity(vec3 direction, float radiusM, float footprintM, float coverage, uvec2 shellSeed)
{
    vec3 warp = psCloudWarp(direction * PS_CLOUD_ENVELOPE_SCALE, shellSeed);
    return psCloudDensityWarped(direction, warp, radiusM, footprintM, coverage, shellSeed);
}

/**
 * 补层权重：与最近主层（主积云 / 卷云）的高度差在屏上要够几个像素才让这层参与。
 *
 * 主层恒为 1。补层在极高空 / 极大足迹时退到 0，免得四层云叠成一层还白付三次求交。
 */
float psCloudShellWeight(int shell, float footprintM, vec3 deck)
{
    if (shell == 1 || shell == 3) return 1.0;
    if (footprintM <= 0.0) return 0.0;
    float nearestM = (shell == 0) ? psCloudShellAltitude(deck, 1) : psCloudShellAltitude(deck, 3);
    float gapPx = abs(nearestM - psCloudShellAltitude(deck, shell)) / footprintM;
    return smoothstep(PS_CLOUD_SHELL_GAP_MIN_PX, PS_CLOUD_SHELL_GAP_FULL_PX, gapPx);
}

/**
 * 体积云的**垂直密度剖面**（0–1，`CloudField.verticalProfile` 的同源实现）。
 *
 * 四层云壳（地球档 2 / 6 / 9 / 13 km；换天体时由端口给）摊成四团高斯：
 * 中心取壳高、峰值取该壳的 `alpha` 上限、半宽取 `deck.z`。取**最大值**而不是求和：
 * 四团高斯在相邻层之间有重叠，求和会让两层之间出现一条比任何一层都厚的假云。
 *
 * 带边再乘一条软起落（宽度 `deckEdge.x`），否则下沿与上沿处的密度会从 0 直接跳到非零
 * （云底成薄板）。
 *
 * @param deck `(下沿米, 上沿米, 高斯半宽米)`：端口 `cloudDeck`
 * @param deckEdge `(带边软起落米, 塔顶软边米)`：端口 `cloudDeckEdge` 的前两个分量
 */
float psCloudVerticalProfile(float altitudeM, vec3 deck, vec2 deckEdge)
{
    if (altitudeM <= deck.x || altitudeM >= deck.y) return 0.0;
    float peak = 0.0;
    for (int shell = 0; shell < 4; shell++)
    {
        float normalized = (altitudeM - psCloudShellAltitude(deck, shell)) / max(deck.z, 1.0);
        // 超出 3.5 个半宽的层对峰值的贡献 < e^-12 ≈ 6e-6，直接跳过省一次 exp。
        if (abs(normalized) > 3.5) continue;
        peak = max(peak, psCloudShellAlpha(shell) * exp(-normalized * normalized));
    }
    if (peak <= 0.0) return 0.0;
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

/**
 * 体积云在一点上的密度（0–1）：垂直剖面 × 三维形状场 × 云塔截断
 * （`CloudField.volumeDensity` 同源）。
 *
 * 采样坐标乘 `(R + h) / R`：噪声是三维的，只拿单位方向当坐标的话垂直方向是常量，
 * 沿高度积分会得到一根上下同密度的柱子（没有云顶 / 云底）。放大之后细频带
 * （850 / 8 500 / 85 000）才真的带上垂直结构 —— 85 000 档一格 75 m。
 *
 * 云塔（W1）：这一格自己有一个"能长多高"的上限，塔顶在 `deckEdge.y` 内收到 0。
 * 没有它，同一片云看起来像一块等厚的板（四层壳各自是常数高度）。
 *
 * @param direction 单位方向（天体坐标系，**未**按高度放大）
 * @param altitudeM 采样点相对平均半径的高度（米）
 * @param warp 该像素的域扭曲位移（每像素只算一次，由 `psApplyCloudDecks` 传入）
 * @param volumeSeed 体积场的种子：必须与最低那层壳同一个（否则换绘制路径时云换位置）
 * @param deck `(下沿米, 上沿米, 高斯半宽米)`
 * @param deckEdge `(带边软起落米, 塔顶软边米)`
 * @param towerSeed 塔高噪声种子
 */
float psCloudVolumeDensity(
    vec3 direction,
    float altitudeM,
    float radiusM,
    float footprintM,
    float coverage,
    vec3 warp,
    uvec2 volumeSeed,
    vec3 deck,
    vec2 deckEdge,
    uvec2 towerSeed)
{
    if (coverage <= 0.0 || radiusM <= 0.0) return 0.0;
    float profile = psCloudVerticalProfile(altitudeM, deck, deckEdge);
    if (profile <= 0.0) return 0.0;
    float radiusScale = (radiusM + altitudeM) / radiusM;
    float shape = psCloudDensityWarped(
        direction * radiusScale, warp, radiusM, footprintM, coverage, volumeSeed);
    if (!(shape > 0.0)) return 0.0;
    // 2026-12-05（T9）：塔高改为**主要由这一列自己的形状决定** —— 密处成塔、稀处压扁。
    // 旧式只读独立的塔高噪声，"高"与"密"不相关，云读成"被随机刀切过的板"而不是积云。
    // 与 `CloudField.volumeDensity` 同一条式子。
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

/**
 * 视线在云带里的区间：`x` = 进入距离（米）、`y` = 离开距离（米）；`x < 0` = 不进云带。
 *
 * 三种眼睛位置必须分开处理（否则贴地看天、或从云带内部往上看都会算错）：
 * 云带上方（太空 / 高空）走"顶壳近交点 → 底壳近交点"；
 * 云带内部从 0 开始走到"向下底壳远交点 / 向上顶壳远交点"；
 * 云带下方（贴地）走"底壳远交点 → 顶壳远交点"。
 *
 * 这就是球壳版 `psCloudShellHit`（只取近根，眼在壳内返回 −1）不能直接用的原因：
 * 贴地时云会被整层丢掉。
 */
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
        // 眼在云带下方：只有向上的视线能进云（向下的视线远交点 <= 0）。
        if (!bottomHit) return vec2(-1.0);
        enterM = farBottom;
        exitM = farTop;
    }
    else if (camRadiusM < topRadiusM)
    {
        // 眼在云带内部：从眼睛出发，向下走到底壳远交点、向上走到顶壳远交点。
        enterM = 0.0;
        exitM = max(bottomHit ? farBottom : 0.0, farTop);
    }
    else
    {
        // 眼在云带上方：顶壳近交点进、底壳近交点出（掠射不碰底壳 = 没有云）。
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
 * 采样点朝太阳方向的透过率（0–1）：1 = 这一段云没有被自己挡住。
 *
 * 走 `stepM` 的固定步长，走完 [PS_CLOUD_LIGHT_STEPS] 步就停 ——
 * "越远越暗"由 `exp` 自然给出，不需要额外归一化。
 *
 * @param stepM 步长（米）。云自阴影传 [PS_CLOUD_LIGHT_STEP_M]；**地表云影**按太阳
 *   仰角放大（`1 / sin`），否则低日角时 3 步还没升到云底，影子会整块消失。
 */
float psCloudSunTransmittance(
    vec3 point,
    float pointRadiusM,
    float radiusM,
    float footprintM,
    float coverage,
    vec3 sunDirBody,
    vec3 warp,
    uvec2 volumeSeed,
    vec3 deck,
    vec2 deckEdge,
    uvec2 towerSeed,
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
 * 把云合成到地表色上（含云影），返回线性光颜色。
 *
 * 顺序：先按"该点上空最低那层的覆盖"压暗地表（云影），再沿视线**由近到远积分**云体。
 * 积分是标准的体积合成：每步 `ΔT = exp(−σ·Δs)`、贡献 `T·ΔT·云色·亮度`，
 * 所以云的前后遮挡、厚度、自阴影都由同一个循环给出 —— 不再有"四张薄片叠起来"的
 * 那种边缘离散（BUG-0156 根因 B 的 GPU 侧同一条修法）。
 *
 * 云影走**太阳方向的光程**（`psCloudSunTransmittance`，与云自阴影同一段代码）：
 * 影子因此落在云的背光侧（偏移 = 云高 / tan 太阳仰角）、厚云更暗、低日角随光程变长而变淡。
 * 2026-11-28 之前这里是"地表径向取一次密度"的垂直投影，影子与云形逐像素同形
 * （见 `docs/plans/2026-11-28-cloud-shadow-option-analysis.md`）。
 *
 * @param color    地表（或水面）已经受光后的颜色
 * @param camBody  眼睛在天体坐标系下的位置（米）
 * @param rayBody  视线（天体坐标系，单位）
 * @param surfaceDir 地表命中点的单位方向（天体坐标系）
 * @param radiusM  天体平均半径（米）
 * @param footprintM 一个像素覆盖的地表米数（米）：决定哪些频带参与
 * @param coverage 云量（`PlanetSurfaceRecipe.cloudCoverage`，0 = 无云）
 * @param sunDirBody 指向主星的方向（天体坐标系，单位）
 * @param hazeColor 大气散射色（给云染色，火星上不是纯白）
 * @param cloudSeed 该天体的云噪声种子（`CloudField.cloudSeed`）
 */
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
 * 旧式 `0.30 + 0.70·T` 只有一个透射项：厚云顶压到 0.62、云底一律 0.30 的灰。现在拆成
 * 多散射（厚处下限）+ 高度环境光（底偏蓝、顶亮白）+ 归一化相位（银边）。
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
 * 沿一条视线积分云体并把结果合成到给定底色上（**地表与天空共用这一段**）。
 *
 * @param color        底色（地表已受光色 / 天空色）
 * @param anchorDir    合成参照方向：地表 = 命中点方向；天空 = 眼位当地天顶（`normalize(camBody)`）
 * @param shadowAmount 云影强度倍率：地表 1、天空 0（天空射线没有地表，不该被云影压暗）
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
    uvec2 cloudSeed,
    vec3 deck,
    vec2 deckEdge)
{
    if (coverage <= 0.001) return color;

    // 体积场与最低那层壳共用一个种子（第 0 层 ⇒ 异或 `1u`）。
    uvec2 volumeSeed = psXor64(cloudSeed, uvec2(1u, 0x9E3779B9u));
    // 塔高噪声另起一个种子：与体积场同相会让"云高"和"云形"绑死（塔顶永远在云团中心）。
    uvec2 towerSeed = psXor64(volumeSeed, uvec2(0u, 0x27D4EB2Fu));

    // 域扭曲位移**每像素只算一次**（3 次 fBm）：整条视线上的采样点都在同一个 0.001 弧度
    // 量级里，位移场在这个尺度上是常量（一格 0.39 弧度）。放进步进循环等于白付 6 倍噪声。
    // 用 anchorDir 而不是首个步进点：两者差 < 1e-3 弧度，落在同一个格内。
    // 云影也用这一份位移（影子射线的起点就是 anchorDir，频率极低，共用不会跳）。
    vec3 warp = psCloudWarp(anchorDir * PS_CLOUD_ENVELOPE_SCALE, volumeSeed);

    // ── 云影：从地表点沿**太阳方向**求云带的透过率（2026-11-28，替换旧的"径向单点密度"）──
    // 旧式 `psCloudDensity(anchorDir)` 是垂直投影：影子永远在云正下方、强度与云厚无关，
    // 低日角时与云形逐像素同形（实测同形 IoU 恒为 1.000，见
    // `docs/plans/2026-11-28-cloud-shadow-option-analysis.md`）。
    // 现在直接复用云自阴影的同一段光程积分：偏移、厚度、层间错位、晨昏淡出全部由几何给出。
    // 步长按太阳仰角放大（1/sin，封顶 3 倍）：否则低日角时 3 步还没升到云底，影子会整块消失。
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
    // 天空射线（shadowAmount = 0）没有地表，不该被影子压暗：乘以倍率即可。
    vec3 base = color * (1.0 - shadowAmount * PS_CLOUD_SHADOW_STRENGTH * (1.0 - sunT));

    vec2 span = psCloudSlabSpan(camBody, rayBody, radiusM, deck);
    if (span.x < 0.0) return base;
    // 昼夜因子：地表 = 命中点的当地太阳仰角；天空 = 眼位的当地太阳仰角（云被太阳照亮，与看向哪无关）。
    float day = smoothstep(PS_CLOUD_DAY_LOW, PS_CLOUD_DAY_FULL, dot(anchorDir, sunDirBody));
    if (day <= 0.0) return base;
    float spanM = min(span.y - span.x, PS_CLOUD_MARCH_MAX_LENGTH_M);
    if (spanM <= 0.0) return base;
    float stepM = spanM / float(PS_CLOUD_MARCH_STEPS);

    // 云色：白，但往大气散射色拉一截 —— 火星的尘云/水冰云是暖白，不是地球那种纯白。
    // 与 `CloudField.litCloudColor` 的 `mix(白, haze × 1.5 + 0.25, 0.35)` 同一条口径。
    vec3 litColor = mix(vec3(0.94, 0.95, 0.97), hazeColor * 1.5 + 0.25, 0.35);

    vec3 accumulated = vec3(0.0);
    float transmittance = 1.0;
    float deckThicknessM = max(deck.y - deck.x, 1.0);
    for (int step = 0; step < PS_CLOUD_MARCH_STEPS; step++)
    {
        // 取步中点：两端各让半步，云的进入 / 离开不会被系统性提前或推后。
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
    uvec2 cloudSeed,
    vec3 deck,
    vec2 deckEdge)
{
    return psCompositeCloudDecks(
        color, camBody, rayBody, surfaceDir, 1.0,
        radiusM, footprintM, coverage, sunDirBody, hazeColor, cloudSeed, deck, deckEdge);
}

/**
 * **天空射线**上的云（T2 → T3 之间那一段，BUG-0167 根因 D）。
 *
 * 为什么必须单独一条：`psApplyCloudDecks` 只在地表命中点调用，打向天空的射线走
 * `psSky` 直接返回 —— 于是从 24.3 km 降到 87 m 的整段里天上没有一片云
 * （T2 的天空不出云，T3 的云穹顶又还没接管）。画面读起来就是"穿进大气后云没了"。
 *
 * 与地表版的差别只有一处：没有地表命中点，所以云影强度传 0、昼夜因子改用
 * **眼位当地天顶** `normalize(camBody)` —— 云被太阳照亮与看向哪边无关。
 *
 * @param skyColor `psSky` 的输出（已含天光与日盘）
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
    uvec2 cloudSeed,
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
 * 而不是"这颗天体的云带在地面"。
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
 * R = 平均、G = 最大、B = 昼夜因子。把"区间有效却采不到云"分成
 * 密度链（剖面 / 云塔 / 包络）与昼夜因子两半。
 */
vec3 psCloudRaySampleDebug(
    vec3 camBody,
    vec3 rayBody,
    float radiusM,
    float footprintM,
    float coverage,
    uvec2 volumeSeed,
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
    uvec2 towerSeed = psXor64(volumeSeed, uvec2(0u, 0x27D4EB2Fu));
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
 * 取证用（debugMode 11）：四层云壳在同一视线上的**形状场覆盖度**。
 *
 * 2026-11-21 改成体积步进之后，最终 alpha 由积分给出（`psApplyCloudDecks`），
 * 这一档报告的仍是逐层的 `density × alpha 上限` —— 它现在的作用是"这一条视线上
 * 每层云到底有多少云"，用来区分「云饱和」与「底色本身白」。
 *
 * 装箱：R = 2 km（补层）、G = 6 km（主层）、B = 13 km（主层）。9 km 层与 2 km 层权重同源，
 * 看 2 km 就够。
 */
vec3 psCloudAlphaDebug(
    vec3 camBody,
    vec3 rayBody,
    float radiusM,
    float footprintM,
    float coverage,
    uvec2 cloudSeed,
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
        uvec2 layerSeed = psXor64(cloudSeed, uvec2(uint(layer) + 1u, 0x9E3779B9u));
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
 * 装箱：R = 该层最终密度、G = 只算包络、B = 850 档格子像素宽 / 56。
 * R≈0 而 G≈1 ⇒ 被细节带乘掉；R≈G≈1 ⇒ 包络本来就满云。
 */
vec3 psCloudDensityDebug(
    vec3 camBody,
    vec3 rayBody,
    float radiusM,
    float footprintM,
    float coverage,
    uvec2 cloudSeed,
    vec3 deck)
{
    float t = psCloudShellHit(camBody, rayBody, radiusM + psCloudShellAltitude(deck, 1));
    if (t < 0.0) return vec3(0.0);
    vec3 cloudDir = normalize(camBody + rayBody * t);
    uvec2 layerSeed = psXor64(cloudSeed, uvec2(2u, 0x9E3779B9u));
    float shellCoverage = psCloudShellCoverage(1, coverage);
    // 与 `psCloudDensityWarped` 同一条纬度带增益，否则副热带干旱带里"包络"与"密度"不同口径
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
 * B = 85 档中层权重 `psCloudPresence`。
 *
 * 为什么要这一档：12 档只能看出「最终密度 ≈ 包络」，说不出是被跳过还是被乘成 1。
 * 三通道一起看就能判定：R=0 是这一档根本没参与，R≈B≈1 而 G 有团块才是正常形态。
 */
vec3 psCloudDetailDebug(
    vec3 camBody,
    vec3 rayBody,
    float radiusM,
    float footprintM,
    uvec2 cloudSeed,
    vec3 deck)
{
    float t = psCloudShellHit(camBody, rayBody, radiusM + psCloudShellAltitude(deck, 1));
    if (t < 0.0) return vec3(0.0);
    vec3 cloudDir = normalize(camBody + rayBody * t);
    uvec2 layerSeed = psXor64(cloudSeed, uvec2(2u, 0x9E3779B9u));
    float particleWeight = psCloudParticle(psCloudCellPixels(850.0, radiusM, footprintM));
    float puff = psCloudPuff(cloudDir, 850.0, layerSeed);
    float clusterWeight = psCloudPresence(psCloudCellPixels(85.0, radiusM, footprintM));
    return vec3(particleWeight, puff, clusterWeight);
}

// ─── 天空 v2：高度衰减的 Rayleigh + Mie 单次散射 ──────────────────────────
//
// ## 算法来源（算法许可见 `algorithm-provenance.mdc`）
//
// | 部分 | 出处 | 许可 |
// | --- | --- | --- |
// | Rayleigh 相位 `3/(16π)(1+μ²)`、Mie 相位 Henyey–Greenstein | Nishita et al. 1993（公开文献，档 1） | — |
// | 斜程 `H / max(cosθ, x)` 近似、`βR/βM` 数量级 | [shff/opengl_sky](https://github.com/shff/opengl_sky)（与 CPU 侧 `AtmosphericSky` 同一来源） | MIT |
//
// ## 为什么必须重写（BUG-0137）
//
// v1 是"有大气就恒亮的天蓝 + `pow(upness, 0.6)`"，**没有任何视点高度项**：
// 60 km（已在大气之上）与 0 m 抬头同色，窗内 56% 的像素是同一块 (203,218,236)、
// 亮度 std 只有 0.5。这里把天空辐亮度挂到眼高处密度 `exp(-h/H)` 上 ——
// 60 km ⇒ 8.6e-4（近太空黑）、20 km ⇒ 0.095、地面 ⇒ 1。
//
// 斜程乘数同时给出**地平线亮带**：`1/cosθ` 封顶 33 倍垂直柱，蓝通道先被散射掉，
// 于是地平线自然发白、天顶保持深蓝（这是"一块平板"与"一片天空"的分界）。

/** 大气标高（米）：地球 8.5 km，密度每上升 8.5 km 衰减到 1/e。 */
const float PS_SKY_SCALE_HEIGHT_M = 8500.0;

/** 斜程下限（天顶余弦）：1/0.03 ≈ 33 倍垂直柱，≈ 真实地平线的空气质量。 */
const float PS_SKY_MIN_COS = 0.03;

/** 海平面**垂直**光学厚度（βR × H，逐通道）。蓝是红的 5.7 倍 ⇒ 长斜程先丢蓝。 */
const vec3 PS_SKY_TAU_RAYLEIGH = vec3(0.049, 0.115, 0.281);

/** 海平面垂直光学厚度（Mie，标量）：悬浮尘 / 气溶胶。 */
const float PS_SKY_TAU_MIE = 0.040;

/** HG 各向异性：0.76 给出约 15° 的日晕（0 = 各向同性，1 = 纯前向）。 */
const float PS_SKY_MIE_G = 0.76;

/** Rayleigh 项标定：天顶 (1−T) × 6 量出显示色 (0.35, 0.62, 0.89)。 */
const float PS_SKY_GAIN_RAYLEIGH = 6.0;

/** Mie 项标定：已含 `1/(4π)` 相位归一化的倒数，正对太阳时压到近白。 */
const float PS_SKY_GAIN_MIE = 15.0;

/** 尘霾色（`hazeColor` 端口）混进天空的比例：火星靠这一项从蓝变奶油色。 */
const float PS_SKY_HAZE_MIX = 0.45;

/** 夜间天空底：不许纯黑，否则"入夜瞬间"窗面会像断片一样掉一档。 */
const float PS_SKY_NIGHT_FLOOR = 0.012;

/** 太阳路径消光对天空的染色权重：1 = 整片天随落日变橙（过火），0.85 接近真实。 */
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
 * 天空色（显示域，已在函数内做 `1−exp(−L)` 曝光）。
 *
 * @param rayBody      单位视线（天体坐标；`.y` = 当地天顶分量）
 * @param sunDirBody   指向太阳的单位方向（天体坐标）
 * @param eyeAltitudeM 眼睛离地表高度（米）：60 km 应由"天蓝"变成"太空黑"
 * @param hasAtmosphere 1 = 有大气；<0.5 走深空底色与星点，不留太阳盘与气辉
 * @param hazeTint     该天体气候档的白昼天空色（线性光）：只用来偏色，不改亮度
 *
 * 夜空额外两层（BUG-0137 §11）：气辉带（只在大气内）+ 星点（无大气天体也有）。
 * 两层都乘 `night` ⇒ 白昼与暮光里不会冒星。
 */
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

/**
 * 天空色（显示域）。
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
    // 昼夜：太阳落到地平线下 0.10 完全入夜（−0.10 → 0.08 是暮光带）。
    float day = smoothstep(-0.10, 0.08, sunDirBody.y);
    float night = 1.0 - day;
    // 星点：贴地视线被大气消光吃掉（真实夜空里地平线附近也基本没有星）。
    float starHorizonFade = smoothstep(0.0, PS_STAR_HORIZON_FADE, rayBody.y);
    vec3 starField = PS_STAR_TINT * psStarField(rayBody, night, starHorizonFade);

    if (hasAtmosphere < 0.5)
    {
        // 无大气：天空是深空底色（CPU 侧 `SKY_AIRLESS` 同一口径）+ 星点；
        // 不留太阳盘（太阳由天体表面自己画），也没有气辉。
        return vec3(0.02, 0.02, 0.03) + starField;
    }

    // 眼高处相对海平面的密度：60 km ⇒ 8.6e-4，20 km ⇒ 0.095。
    float density = exp(-max(eyeAltitudeM, 0.0) / PS_SKY_SCALE_HEIGHT_M);
    // 斜程：垂直柱 / cosθ，平视封顶 33 倍（`up` 夹到 0 ⇒ 平视也走地平线分支）。
    float up = clamp(rayBody.y, 0.0, 1.0);
    float column = density / max(up, PS_SKY_MIN_COS);

    // 逐通道单次散射占比。长斜程下蓝先被散射掉 ⇒ 地平线发白。
    vec3 rayleighIn = vec3(1.0) - exp(-(PS_SKY_TAU_RAYLEIGH * column));
    float mieIn = 1.0 - exp(-(PS_SKY_TAU_MIE * column));

    // 相位：Rayleigh 前后对称（去掉 3/(16π) 后剩 [1,2]），Mie 前向尖峰。
    float mu = clamp(dot(rayBody, sunDirBody), -1.0, 1.0);
    float phaseRayleigh = 1.0 + mu * mu;
    float mieDenom = max(1.0 + PS_SKY_MIE_G * PS_SKY_MIE_G - 2.0 * PS_SKY_MIE_G * mu, 1e-4);
    float phaseMie =
        (1.0 - PS_SKY_MIE_G * PS_SKY_MIE_G) / (4.0 * PS_PI * pow(mieDenom, 1.5));

    // 太阳自身路径的消光：落日时只剩红通道 ⇒ 天空被染暖。
    vec3 sunTransmit = exp(-(PS_SKY_TAU_RAYLEIGH / max(sunDirBody.y, PS_SKY_MIN_COS)));
    vec3 sunTint = mix(vec3(1.0), sunTransmit, PS_SKY_SUN_TINT_MIX);

    // 尘霾色只改**偏色**不改亮度：先归一化到峰值 1，避免亮气候把天空点爆。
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

    // 曝光：与 CPU 侧 `AtmosphericSky` 同为 `1−exp(−L)`，把 HDR 压回显示区间。
    vec3 sky = vec3(1.0) - exp(-radiance);
    sky = max(sky, vec3(PS_SKY_NIGHT_FLOOR) * night);
    // 阴天：压暗 + 去饱和只作用在天空散射那一层，不碰气辉与星点（云不该让星星变暗）。
    sky = psApplyOvercastSky(sky, coverage);

    // 夜空补两层：气辉带（乘眼高密度 ⇒ 60 km 之上没有）与星点。
    // 放在曝光之后是有意的：两者是**显示域**的发光量，参与 `1−exp` 会把暗星光压没。
    sky += psAirglow(clamp(rayBody.y, 0.0, 1.0), density, night) + starField;

    // 太阳盘（V7）：**物理角径**，逐天体由端口 `sunHalfAngleDeg` 给；形状与地面太阳盘 /
    // 巡航天体圆面同一条曲线（`psSunDiscIntensity`），所以换带只换坐标系、不换大小。
    // mu 夹到 [−1,1] 后 acos 得视角距（弧度），再除以四边形角半径即归一化半径。
    float sunR = acos(mu) / max(radians(sunHalfAngleDeg) * PS_SUN_HALO_SCALE, 1e-6);
    float sunDisc = psSunDiscIntensity(sunR) * day;
    return sky + vec3(1.0, 0.95, 0.85) * sunTransmit * sunDisc * PS_SUN_GAIN;
}

// ─── 水面 v2：足迹带限的波浪法线 + 深度吸收 + 近岸泡沫 + 双叶太阳高光 ──────
//
// 参考工程 `webgl-seascape-video`（episodes/01-realistic-seascape）的四个要点：
// ① 法线来自**解析导数**而不是几何法线；② 菲涅尔按视线掠射角（Schlick）；
// ③ 太阳高光 = 窄叶直反射 + 宽叶"碎光"；④ 深水按深度向深色吸收。
//
// **这里必须比参考工程多一条：波长绑定像素足迹。**
// 参考工程是"一屏固定海面"，波长是米的量级；本项目一个像素可能覆盖 184 km
// （远视距 T2 窗面），照搬米级波长会立刻变成满屏摩尔纹 —— 这与高度场必须按足迹
// 带限是同一个理由（`TerrainHeightField` 的频带权重）。
// 所以：第 i 组波的波长取 `footprintM × 3.2 × 1.78^i`，坡度取 `0.055 × 0.82^i`。
// 结果是**自相似**的海面：拉远看到大涌，拉近看到碎浪，任何视距下都在 3–18 个像素/周期。
//
// 参数量级（决定观感，改之前先想清楚）：
// * 坡度总和上限 ≈ 0.055 + 0.045 + 0.037 + 0.030 ≈ 0.17 ⇒ 最大倾角 ≈ 9.6°，
//   不会把海面画成"波纹钢"；也不至于小到看不出反光方向；
// * 涌浪分组低噪声把坡度整体乘 0.55–1.35：一片海更皱、另一片更平，
//   避免四组固定方向形成规则网纹。

/**
 * 水面波浪法线（切平面四组波叠加）。
 *
 * @param direction 命中点在天体坐标系的单位方向（≈ 该点的"上"）
 * @param baseNormal 高度场给的地形法线（水面下基本等于 `direction`）
 * @param radiusM 天体半径（米）：把方向分量换成切平面米坐标
 * @param footprintM 一像素覆盖的米数（**波长基准**，必须 > 0）
 * @param seed 形状种子（决定相位，同一天体同一点的波纹稳定）
 * @return 加了波浪坡度的单位法线
 */
vec3 psWaveNormal(
    vec3 direction,
    vec3 baseNormal,
    float radiusM,
    float footprintM,
    uvec2 seed)
{
    // 切平面基：与 `psNormalAt` 完全同一套极点退化处理（两侧画出的波纹方向才一致）。
    vec3 east = vec3(direction.z, 0.0, -direction.x);
    if (dot(east, east) < 1e-12) east = vec3(0.0, -direction.z, direction.y);
    east = normalize(east);
    vec3 north = normalize(cross(direction, east));

    // 命中点在切平面上的米坐标。量级 ~6.4e6 m，除以波长 ~1e6 m 后相位精度足够
    // （float32 在该量级的绝对误差约 0.5 m，远小于波长）。
    float planeX = dot(direction, east) * radiusM;
    float planeY = dot(direction, north) * radiusM;

    // 涌浪分组：低频噪声（波长约 radius/5 ≈ 1.3e6 m）调制度整体坡度。
    float grouping = 0.55 + psValueNoise(direction * 5.0, psXor64(seed, psU64(0x2F1B3C6Du))) * 0.80;

    // 相位偏置取自种子低 16 位：同一天体的不同种子得到不同的波向排列。
    float seedPhase = float(seed.y & 0xFFFFu) * (PS_TAU / 65536.0);

    float slopeX = 0.0;
    float slopeY = 0.0;
    // 常数上界 4：GLSL ES 1.00 要求循环可静态展开；参数用 float(i) 推导，
    // 不依赖"常量数组 + 动态下标"（平台对后者没有保证）。
    for (int i = 0; i < 4; i++)
    {
        float fi = float(i);
        float angle = 0.37 + fi * 1.31;                        // 0.37 / 1.68 / 2.99 / 4.30 rad
        float wavelengthM = footprintM * 3.2 * pow(1.78, fi);  // 3.2× / 5.7× / 10.1× / 18.0× 足迹
        float slopeAmp = 0.055 * pow(0.82, fi);                // 0.055 / 0.045 / 0.037 / 0.030
        float waveNumber = PS_TAU / max(wavelengthM, 1.0);
        float phase = (planeX * cos(angle) + planeY * sin(angle)) * waveNumber + fi * 2.399 + seedPhase;
        float slope = slopeAmp * cos(phase);
        slopeX += slope * cos(angle);
        slopeY += slope * sin(angle);
    }

    // 与 `psNormalAt` 同一写法：从单位径向减去坡度分量（坡度即倾角的正切）。
    vec3 tilted = baseNormal - east * (slopeX * grouping) - north * (slopeY * grouping);
    float length2 = dot(tilted, tilted);
    if (length2 < 1e-12) return baseNormal;
    return tilted / sqrt(length2);
}

/**
 * 水面着色。
 *
 * ## 视线与光源的**方向约定**（两个符号都容易写反，改之前先看这段）
 *
 * | 量 | 方向 |
 * | --- | --- |
 * | `normal` / `hitDirection` | 表面朝外（≈ 径向） |
 * | `viewDirBody` | **命中点 → 眼睛**（调用方传 `-rayBody`） |
 * | `sunDirBody` | 命中点 → 主星 |
 *
 * 所以菲涅尔的入射角余弦是 `dot(n, viewDirBody)`（**不加负号**），
 * Blinn-Phong 的半程向量是 `normalize(sunDirBody + viewDirBody)`（**两个都朝外，相加**）。
 * 2026-11-16 修 BUG-0119：这两处原先各差一个符号，海面恒为"天空镜面"、
 * 高光落在背光面，深浅/泡沫项被 `1 - fresnel ≈ 0` 完全压掉。
 *
 * @param hitDirection 命中点单位方向（天体坐标）
 * @param normal 高度场法线（`psNormalAt`；水面下≈径向）
 * @param viewDirBody 命中点 → 眼睛的单位方向
 * @param sunDirBody 指向主星的方向（天体坐标，单位）
 * @param depth01 水色饱和比：0 = 岸线，1 = 深到看不见底（调用方按 `1 − exp(−depthM / 220)` 算）
 * @param foam 近岸泡沫强度 0–1（0 = 不画）
 * @param waveStrength 波浪强度倍率（1 = 常态）
 * @param footprintM 一像素覆盖的米数（波长基准）
 * @param radiusM 天体半径（米）
 * @param seed 形状种子
 * @return 线性颜色（未色调映射）
 */
vec3 psShadeWater(
    vec3 hitDirection,
    vec3 normal,
    vec3 viewDirBody,
    vec3 sunDirBody,
    float depth01,
    float foam,
    float waveStrength,
    float footprintM,
    float radiusM,
    uvec2 seed)
{
    vec3 n = psWaveNormal(hitDirection, normal, radiusM, footprintM, seed);
    // 入射角余弦：`viewDirBody` 是"命中点 → 眼睛"，与朝外的法线同侧，直接点乘（BUG-0119）。
    float cosTheta = clamp(dot(n, viewDirBody), 0.0, 1.0);
    // Schlick：F0 = 0.02（水的折射率 1.33）。正对水面 ≈ 0.02（看得见水体），掠射 → 1（镜面天空）。
    float fresnel = 0.02 + 0.98 * pow(1.0 - cosTheta, 5.0);

    // 反射的天空：正对水面时反射天顶（深蓝），掠射时反射地平线（亮）。与 `psSky` 同色系。
    vec3 skyZenith = vec3(0.20, 0.32, 0.52);
    vec3 skyHorizon = vec3(0.62, 0.70, 0.82);
    vec3 skyReflect = mix(skyHorizon, skyZenith, cosTheta);

    // 水体颜色按深度吸收：浅水保留底质色，深水趋向深蓝黑（指数取 0.45 让"变深"来得早一点）。
    vec3 shallowWater = vec3(0.06, 0.22, 0.26);
    vec3 deepWater = vec3(0.012, 0.055, 0.095);
    vec3 body = mix(shallowWater, deepWater, pow(clamp(depth01, 0.0, 1.0), 0.45));
    // 太阳高度只影响水体亮度（背光面更暗），不参与颜色来源。
    body *= 0.55 + 0.45 * max(sunDirBody.y, 0.0);

    // 半程向量：光源与视线**都从表面朝外**，所以是相加（BUG-0119）。
    vec3 halfDir = normalize(sunDirBody + viewDirBody);
    float nDotH = max(dot(n, halfDir), 0.0);
    // 窄叶 = 日照直反射（只在水面很平时出现一条亮带，指数 300）；
    // 宽叶 = 碎光（指数 30、强度随 waveStrength 放大）—— 这两项就是参考工程的"glitter"。
    float specular = pow(nDotH, 300.0) * 8.0;
    float glitter = pow(nDotH, 30.0) * 0.45 * waveStrength;

    vec3 water = mix(body, skyReflect, fresnel);
    water += vec3(1.0, 0.95, 0.85) * (specular + glitter);
    // 近岸泡沫：白色薄带，强度由调用方的噪声打碎，不是一圈平滑的白边。
    water = mix(water, vec3(0.92, 0.95, 0.97), clamp(foam, 0.0, 1.0) * 0.75);
    return clamp(water, vec3(0.0), vec3(1.0));
}

// 气巨：纬向带纹 + 湍流 + 涡旋（CPU `PlanetSurfaceShader.gasSurfaceInto`）。
vec3 psGas(
    vec3 direction,
    uvec2 shapeSeed,
    float bandFrequency,
    float bandTurbulence,
    float stormStrength,
    float detailScale,
    vec3 p0, vec3 p1, vec3 p2, vec3 p3)
{
    // 湍流：三个轴的频率不同（CPU 侧 3.1 / 2.4 / 3.1），让带纹"流动"而不是水平直线。
    float turbulence = psFbm(vec3(direction.x * 3.1, direction.y * 2.4, direction.z * 3.1) * detailScale, shapeSeed, 5) - 0.5;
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
        float stormNoise = psFbm(
            vec3(direction.x * 4.6 + 13.1, direction.y * 9.2, direction.z * 4.6) * detailScale,
            shapeSeed,
            4);
        float storm = smoothstep(0.62, 0.80, stormNoise) * stormStrength;
        color = mix(color, p3, storm);
    }
    // 湍流项另有一条低频成分只让带纹"波浪化"，不参与配色（与 CPU 侧一致）。
    color *= 1.0 + turbulence * 0.10;
    return color;
}

// ─── 气巨 / 冰巨：光谱海 + 全云天空 + 贴身云团（2026-11-23 第二次改口径）────────
//
// 与 CPU 侧 `atmosphere/GasGiantSeaSkin.kt` **逐项对应**：常量同值、公式同形、
// 色板同源。`p0..p4` 的顺序由 `GasGiantSeaSkin.palette` 固定为
// p0 海面深色 / p1 涟漪亮部 / p2 云受光 / p3 云暗部 / p4 云墙。
//
// 为什么整段都在**当地 ENU**（东 / 北 / 天顶）里算：玩家可以在球面任何位置降落，
// 天体固定系的"上"只对赤道成立；云团格子和涟漪必须跟着当地水平面走。
//
// 旧实现（`psGas` 的纬向带纹）保留给 T0 圆盘与 T1 代理用，T2 窗面不再走它：
// 大气内看到的不是云顶，而是云层下方的液面。

/** 海面到云墙的雾特征距离（米）：与 `GasGiantSeaSkin.SEA_FOG_DISTANCE_M` 同值。 */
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

// ─── 下降剖面（P2-B10，2026-11-30）──────────────────────────────────────────
//
// 与 CPU 侧 `atmosphere/GasGiantDescent.kt` 同式。着色器拿不到天体类别，所以这里
// 只按**气巨**的数字：云顶 = 1 bar 层 85 km、标高 36.9 km。冰巨在 GPU 窗面会沿用
// 这组数（云顶偏高 15 km），差在一条过渡带里，CPU 光栅路径仍是精确值。
//
// 为什么要镜像而不是只改 CPU：贴地走 CPU、稍高走 GPU，两段的"亮多少、白多少"
// 必须同值，否则抬一次头就换一种大气。

/** 云顶高程（米，相对流体层顶）：与 `GAS_GIANT_ONE_BAR_ALTITUDE_M` 同值。 */
const float PS_GAS_DECK_TOP_M = 85000.0;

/** 等温标高（米）：与 `DeepAtmosphereProfile.scaleHeightM` 的气巨值同值（85 km / ln10）。 */
const float PS_GAS_DESCENT_SCALE_HEIGHT_M = 36900.0;

/** 云层厚度折合标高数：与 `GasGiantDescent.DECK_THICKNESS_SCALE` 同值。 */
const float PS_GAS_DECK_THICKNESS_SCALE = 1.7;

/** 流体层顶的压暗比例 / 蓝通道额外压暗：与 `DEPTH_DROP` / `BLUE_DROP` 同值。 */
const float PS_GAS_DESCENT_DEPTH_DROP = 0.25;
const float PS_GAS_DESCENT_BLUE_DROP = 0.18;

/** 云内的"白"（线性光）：与 `GasGiantDescent.WHITEOUT_COLOR` 同值。 */
const float PS_GAS_WHITEOUT_R = 0.84;
const float PS_GAS_WHITEOUT_G = 0.86;
const float PS_GAS_WHITEOUT_B = 0.90;

/**
 * 下降剖面：返回 `vec3(亮度系数, 蓝通道系数, 白化比例)`。
 *
 * @param eyeAltitudeM 眼相对流体层顶的高程（米，≥ 0）
 */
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

/** 把下降剖面作用到颜色上：先衰减（越深越暗越暖），再朝云白白化。 */
vec3 psGasApplyDescent(vec3 color, float eyeAltitudeM)
{
    vec3 descent = psGasDescent(eyeAltitudeM);
    vec3 dimmed = color * vec3(descent.x, descent.x, descent.y);
    vec3 white = vec3(PS_GAS_WHITEOUT_R, PS_GAS_WHITEOUT_G, PS_GAS_WHITEOUT_B);
    return mix(dimmed, white, descent.z);
}

/** 海面上叠加的云团透明度份额：与 `SEA_BLOB_SHARE` 同值（海面要看得见）。 */
const float PS_GAS_SEA_BLOB_SHARE = 0.85;

/** 海面云团受光系数：与 `SEA_BLOB_LIT_LEVEL` 同值（它们挡住了向上的光）。 */
const float PS_GAS_SEA_BLOB_LIT = 0.86;

/** 抖动用途之间的整数步长：与 `SALT_STRIDE` 同值。 */
const int PS_GAS_SALT_STRIDE = 131;

/**
 * 云团格子的用途哈希（`[0,1)`）：同一格子按 `channel` 取到 5 个**互不相关**的抖动。
 *
 * 与 CPU 侧 `GasGiantSeaSkin.cellHash` 同形：用途不参与哈希混洗，而是换成整数格偏移
 * （`x + s·131`、`y − s·262`、`z + s·393`）再走同一个 64 位哈希 —— 因为 `psHash3`
 * 与 CPU 的 `ValueNoise3.hash` 逐位一致，所以同一 `channel` 在两条路径上给出**同一个值**，
 * 换带时云团不会整体跳位。
 *
 * @param cell 绝对格坐标（含眼高分级与平流偏移）
 * @param channel 用途编号：1 东 / 2 北 / 3 天顶 / 4 半径 / 5 不透明度
 * @param seed 天体种子（64 位，与 `psHash3` 同一份）
 * @return `[0, 1)` 的抖动
 */
float psGasCellHash(ivec3 cell, int channel, uvec2 seed)
{
    ivec3 shifted = ivec3(
        cell.x + channel * PS_GAS_SALT_STRIDE,
        cell.y - channel * (PS_GAS_SALT_STRIDE * 2),
        cell.z + channel * PS_GAS_SALT_STRIDE * 3);
    return psHash3(shifted, seed);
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
    uvec2 seed,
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
    uvec2 seed,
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
float psGasCloudAlpha(vec3 rayLocal, float eyeAltitudeM, uvec2 seed)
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
    uvec2 seed)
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
    uvec2 seed)
{
    float variation = psFbm(rayBody * PS_GAS_SKY_CELLS, seed, 2);
    float level = PS_GAS_SKY_LEVEL_BASE + PS_GAS_SKY_LEVEL_RANGE * variation;
    vec3 sky = cloudWallColor * level;
    float blobAlpha;
    float blobShade;
    psGasBlobField(rayLocal, eyeAltitudeM, seed, blobAlpha, blobShade);
    float lit = (PS_GAS_BLOB_LIT_BASE + PS_GAS_BLOB_LIT_RANGE * variation) * blobShade;
    return psGasApplyDescent(mix(sky, cloudLitColor * lit, blobAlpha), eyeAltitudeM);
}

// ─── 主函数（Custom Function 节点调用的入口）────────────────────────────────
//
// 参数顺序 = `.usda` 里 `inputs:Default` … 的声明顺序（KB 06 §4.0.4 第 2 条）。
//
// @param fragPos          片元在四边形本地坐标（单位四边形，x,y ∈ [-0.5,0.5]，z = 0）
// @param quadCenterRel    窗面中心**相对眼睛**的向量（Stage 坐标，米）
// @param quadRight       窗面半宽向量（Stage 坐标，米）：x 方向单位长度的位移
// @param quadUp          窗面半高向量（Stage 坐标，米）
// @param centerDirStage  眼睛 → 天体中心的单位方向（Stage 坐标）
// @param toBodyX         投影坐标 → 天体坐标的行向量（Stage → 天体）
// @param toBodyY         同上（天体 Y）
// @param toBodyZ         同上（天体 Z）
// @param sunDirBody      指向主星的方向（天体坐标系，单位）
// @param p0..p4          外观色板（5 段，线性光）
// @param radiusM         天体半径（米）
// @param eyeDistanceM    眼睛到天体中心的距离（米）
// @param footprintM      一个像素覆盖的地表米数（米）——低于 64 m 时调用方不许走本路径
// @param amplitudeM      高程振幅（米，3σ）
// @param metersPerUnit   归一化高程 → 米 的系数（= amplitudeM / (3·reliefSigma)）
// @param seaLevel01      海平面的归一化位置（0–1）
// @param seaLevelM       相对高程场零点的海平面偏移（米，= 0.55·reliefSigma）
// @param cloudCoverage   云量（0 = 无云）
// @param seed0..seed3    天体种子的 4 段 16 位（float32 精确表示，拼回 64 位）
// @param kind            0 = 岩质 / 冰质，1 = 气巨
// @param bandFrequency   气巨带频（0 = 不是气巨）
// @param bandTurbulence  气巨带纹湍流强度
// @param stormStrength   气巨涡旋强度
// @param hasAtmosphere   1 = 有大气（影响环境光与天空色）
// @param debugMode       0 正常；1 高度灰度；2 法线色；3 天空；4 纯品红；
//                        5 参数体检；6 光源方向；7 云量；8 命中距离；9 陆地细节体检；
//                        10–17 云 / 求交输入体检；18 贴图连线的求值阶段；19 节点图 uv 对拍
//                        （完整语义见各分支的注释，上限与 Kotlin 侧 `DEBUG_MODE_MAX` 对齐）
// @param hazeColor       临边大气散射色（线性光，按气候档取 `GroundSkyPalette.daySkyOf`）：
//   火星暖尘、类地青蓝。夜面加权在 `psApplyLimbHaze` 里做，这里只给满白昼色。
// @param probeTexColor   **连线**端口（不是参数）：节点图里 `ND_image_color3` 按 object 空间
//   位置造 UV 采样 64×64 棋盘的结果。只给 debug 18 用（ADR-0024 §4 的 P0：
//   判它是在片元阶段逐像素求值，还是退化成顶点插值）。
// @param probeUvColor    **连线**端口（不是参数）：节点图自己算出的等距柱状 uv（r/g，b 恒 1）。
//   只给 debug 19 用（ADR-0024 §4 的 P1 第一步：与着色器自己的 uv 逐像素对拍）。
// @param probeAlbedoColor **连线**端口（不是参数）：节点图里 `AlbedoImage` 按 `DemUv` 采到的
//   真实反照率（线性、未受光）。它只替换 **DEM 途径的陆地底色**，不参与明暗：
//   坡度岩石 / 峰顶 / 细节倍率 / 临边大气仍走原来的程序化链（见 debug 28 与 albedo 分支）。
// @param cloudDeck        云带高度 `(下沿米, 上沿米, 高斯半宽米)`（端口 48，来自 `CloudDeck`）
// @param cloudDeckEdge    云带软边 `(带边软起落米, 塔顶软边米, 0)`（端口 49）
// @param ozoneTau         臭氧柱光学厚度 `(τR, τG, τB)`（端口 50，来自 `AtmosphereProfile.tauOzoneRgb`）
// @param colorOut        输出线性颜色（未做色调映射）
//
// 端口顺序：`cloudDeck / cloudDeckEdge / ozoneTau` 必须紧接五个地貌槽、在 `colorOut` 之前，
// 且与 `PlanetSurfaceShaderSurface.PARAMETER_CLOUD_DECK / _EDGE / _OZONE_TAU` 一一对应
// （形参之间不留注释：`PlanetSurfaceShaderParityTest` 按正则锁这条顺序）。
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
    // 种子：4 段 16 位拼成 64 位（顺序与 Kotlin 侧 `PlanetSurfaceRecipe.seedWords` 一致：
    // seed0 = 最高 16 位、seed3 = 最低 16 位）。
    //
    // 2026-11-23 修正：这里曾经写成 `seedHi = (seed1 << 16) | seed0`（高低字对调），
    // 于是 GPU 程序化地形用的 64 位种子与 CPU / 碰撞侧**不是同一个数** ——
    // 山的位置整体换了一套，"看得见的山"与"撞得到的山"对不上（见 BUG-0177）。
    uint seedLo = (uint(seed2) << 16u) | uint(seed3);
    uint seedHi = (uint(seed0) << 16u) | uint(seed1);
    uvec2 seed = uvec2(seedHi, seedLo);
    // 山脊种子：CPU 侧是 `seed xor fnv1a64("descent:ridge")`，常量已在这里写死
    // （`fnv1a64` 的 64 位结果 = 0x7bc69f2040046aa8，见 `PlanetarySystem.kt` 的 FNV 常量）。
    uvec2 ridgeSeed = psXor64(seed, uvec2(0x7BC69F20u, 0x40046AA8u));

    // ─── 光线（Stage 坐标系）与球面求交 ───────────────────────────────────
    vec3 rayStage = normalize(quadCenterRel + fragPos.x * 2.0 * quadRight + fragPos.y * 2.0 * quadUp);
    vec3 centerStage = centerDirStage * eyeDistanceM;
    float radius = max(radiusM, 1.0);
    // 眼睛离地表的高度（米）：天空亮度 ∝ exp(−h/H)，没有这一项 60 km 与 0 m 同色（BUG-0137）。
    float eyeAltitudeM = max(eyeDistanceM - radius, 0.0);
    // 眼睛在天体坐标系下的位置（米）：云壳求交要用它，只有视线方向不够。
    // `centerStage` 是「眼 → 天体中心」，所以眼睛相对**球心**的位置是它的反向。
    // 少取这一个负号，眼睛会被放到星球背面，云壳永远求不到交点（云静默消失）。
    // 2026-11-21 上移到求交之前：**天空射线也要积分云**（BUG-0167 根因 D）。
    vec3 camBody = -vec3(dot(centerStage, toBodyX), dot(centerStage, toBodyY), dot(centerStage, toBodyZ));
    // 云噪声种子：与 CPU 侧同一条 xor 约定（`descent:cloud`），换天体就换云形。
    uvec2 cloudSeed = psXor64(seed, uvec2(0x51ED270Bu, 0x9E3779B9u));

    // 标准二次方程：|o + t·d − c|² = R²，其中 o = 0（眼睛在原点，所有向量都相对眼睛）。
    float b = dot(rayStage, centerStage);
    vec3 oc = centerStage;
    float cTerm = dot(oc, oc) - radius * radius;
    float discriminant = b * b - cTerm;

    // 翻到天体坐标系（三行点积，与 CPU 侧 `toBodyDirection` 同一个表达式）。
    vec3 rayBody = normalize(vec3(dot(rayStage, toBodyX), dot(rayStage, toBodyY), dot(rayStage, toBodyZ)));

    // ─── 调试档 ───────────────────────────────────────────────────────────
    if (debugMode > 3.5 && debugMode < 4.5)
    {
        // 4 = 纯品红：画面里不可能自然出现，用来回答"这块四边形到底有没有画"。
        colorOut = vec3(1.0, 0.0, 1.0);
        return;
    }
    if (debugMode > 4.5 && debugMode < 5.5)
    {
        // 5 = 参数体检：R = footprint/256、G = amplitude/8000、B = metersPerUnit×3。
        // 正确参数应给出可分辨的非零三色；**全黑 = 参数根本没写进材质**。
        colorOut = clamp(vec3(footprintM / 256.0, amplitudeM / 8000.0, metersPerUnit * 3.0), vec3(0.0), vec3(1.0));
        return;
    }
    if (debugMode > 5.5 && debugMode < 6.5)
    {
        // 6 = 太阳方向编码：R/G/B = (sunDirBody*0.5+0.5)。用于确认 vec3 端口真的写进去了。
        colorOut = sunDirBody * 0.5 + vec3(0.5);
        return;
    }
    if (debugMode > 6.5 && debugMode < 7.5)
    {
        // 7 = 云量 / 海平面体检：R = cloudCoverage、G = seaLevel01、B = kind。
        colorOut = clamp(vec3(cloudCoverage, seaLevel01, kind), vec3(0.0), vec3(1.0));
        return;
    }
    if (debugMode > 2.5 && debugMode < 3.5)
    {
        // 3 = 只有天空：确认"没打到球"的分支能出图（与 0 档对比可分开球面与天空）。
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
    // 与 `planetSurfaceLite.glsl` 同名同义。三档都在求交之前，天空像素同样能读到。
    // 30 = 云带端口：R = 下沿 / 20 km、G = 上沿 / 40 km、B = 带边软起落 / 4 km。
    if (debugMode > 29.5 && debugMode < 30.5)
    {
        colorOut = psCloudDeckPortDebug(cloudDeck, cloudDeckEdge.xy);
        return;
    }
    // 31 = 天空射线在云带里的区间：R = 进入 / 60 km、G = 长度 / 120 km、B = 1 = 区间无效。
    if (debugMode > 30.5 && debugMode < 31.5)
    {
        colorOut = psCloudSlabDebug(camBody, rayBody, radius, cloudDeck);
        return;
    }
    // 32 = 8 个步中点的体积密度：R = 平均、G = 最大、B = 昼夜因子。
    if (debugMode > 31.5 && debugMode < 32.5)
    {
        colorOut = psCloudRaySampleDebug(
            camBody, rayBody, radius, footprintM, cloudCoverage,
            psXor64(cloudSeed, uvec2(1u, 0x9E3779B9u)),
            cloudDeck, cloudDeckEdge.xy, sunDirBody);
        return;
    }
    // ─── 14–16：求交输入体检（BUG-0154：贴地时"整窗都判成没打到球"）───
    // 与 `planetSurfaceLite.glsl` 同名同义：必须在求交之前返回，否则"没命中"会把读数藏起来。
    if (debugMode > 13.5 && debugMode < 14.5)
    {
        // 14 = 求交输入：R = radiusM/7e6、G = 眼高/2000 m、B = disc ≥ 0（1 = 打到球）。
        float altitudeM = eyeDistanceM - radiusM;
        colorOut = clamp(
            vec3(radiusM / 7000000.0, altitudeM / 2000.0, (discriminant >= 0.0) ? 1.0 : 0.0),
            vec3(0.0), vec3(1.0));
        return;
    }
    if (debugMode > 14.5 && debugMode < 15.5)
    {
        // 15 = 视线基：R = |quadCenterRel|/10 m、G = |quadRight|/10 m、B = |quadUp|/10 m。
        colorOut = clamp(
            vec3(length(quadCenterRel) / 10.0, length(quadRight) / 10.0, length(quadUp) / 10.0),
            vec3(0.0), vec3(1.0));
        return;
    }
    if (debugMode > 15.5 && debugMode < 16.5)
    {
        // 16 = 窗心方向 · 「眼→球心」方向（映射到 0..1）：0.5 = 相差 90°，1.0 = 正对地心。
        colorOut = vec3(clamp(dot(normalize(quadCenterRel), centerDirStage) * 0.5 + 0.5, 0.0, 1.0));
        return;
    }
    if (debugMode > 1.5 && debugMode < 2.5)
    {
        // 2 = 命中点法线编码：R/G/B = n*0.5+0.5。没命中给黑。
        if (discriminant < 0.0 || kind > 0.5)
        {
            colorOut = vec3(0.0);
            return;
        }
        float tHit = b - sqrt(max(discriminant, 0.0));
        if (tHit <= 0.0) { colorOut = vec3(0.0); return; }
        vec3 hitStage = rayStage * tHit;
        // 与主路径同一个修法（BUG-0120）：法线必须用"球心 → 命中点"。
        vec3 toSurfaceStage = hitStage - centerStage;
        vec3 hitDirection = normalize(vec3(
            dot(toSurfaceStage, toBodyX), dot(toSurfaceStage, toBodyY), dot(toSurfaceStage, toBodyZ)));
        // P3：真实高程档必须用 **DEM 法线**，否则这一档画的是程序化地形的坡向，
        // 与 `debug 0` 的明暗来源不是同一套，无法用来给 DEM 法线取证（2026-11-20）。
        vec3 n = (demRealElevation > 0.5)
            ? psDemNormalAt(
                hitDirection,
                radius,
                footprintM,
                metersPerUnit,
                seed,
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
                seed,
                ridgeSeed,
                landformCraterLarge,
                landformCraterSmall,
                landformCanyon,
                landformVolcano,
                landformDune);
        colorOut = n * 0.5 + vec3(0.5);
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

    // ─── 26：逐片元窗面参数 `fragPos` 本身（BUG-0154 §10.6 取证档）─────────────
    // 编成 `(x + 0.5, y + 0.5, 1)`：单位四边形上应当是**满窗平滑斜坡**，
    // 左上角 ≈ (0, 1)、右下角 ≈ (1, 0)。整窗恒 0.5/0.5 = `fragPos` 恒 (0,0)，
    // 那就说明这一帧所有像素共用一条视线（DEM 只采到窗心一点，海陆判不出来）。
    if (debugMode > 25.5 && debugMode < 26.5)
    {
        colorOut = vec3(fragPos.x + 0.5, fragPos.y + 0.5, 1.0);
        return;
    }

    // ─── 27：`gl_FragCoord` 是不是逐片元的（BUG-0154 §10.7 通道体检）─────────────
    // 除以 1024 只为让斜坡在屏上铺得开：R = x/1024、G = y/1024、B 固定 0.25。
    // 判据：满窗平滑斜坡 = `gl_FragCoord` 可用（它就是逐片元的，能当最后一条通道）；
    //       整窗一个值 = 连片元坐标都拿不到，那这一版 GPU 路径只能放弃。
    // 顺带读出渲染目标分辨率：R 饱和处的 x 就是渲染宽度（屏幕分辨率是 2064×2208，
    // 若饱和得更早，说明空间层是缩分辨率渲染的，还原射线时要按那个宽度换算）。
    if (debugMode > 26.5 && debugMode < 27.5)
    {
        colorOut = vec3(gl_FragCoord.x / 1024.0, gl_FragCoord.y / 1024.0, 0.25);
        return;
    }

    // 没打到球：天空。
    if (discriminant < 0.0)
    {
        if (debugMode > 0.5 && debugMode < 1.5) { colorOut = vec3(0.0); return; }
        // 气巨 / 冰巨：天空是**完全不透明的云墙**，不是 psSky 的灰蓝天。
        // 必须在 psApplySkyCloudDecks 之前 return：那套球壳云是给岩质天体用的，
        // 它的云量与气巨配方无关（气巨外观的 `cloudCoverage` 是 0，套上去等于没云）。
        if (kind > 0.5)
        {
            if (eyeAltitudeM > PS_GAS_DECK_TOP_M)
            {
                // 太空：盘外是**真空 + 贴着剪影的一圈散射光**，不是"完全不透明的云墙"。
                // 底为 0 而不是 `psSky`：气巨在这个高度上没有"天空"可画，
                // 圆面网格之外才是星空层，这一层只需贡献那圈光。
                // `PS_LIMB_GLOW_SHELL / SOFTNESS / GAIN` 是按**本项目视距**标定的可视厚度
                // （见 `psOrbitLimbGlow` 的注释），对气巨同样按可视厚度成立，不是物理标高。
                colorOut = psOrbitLimbGlow(rayBody, camBody, radius, sunDirBody, hazeColor);
                return;
            }
            vec3 eastG;
            vec3 northG;
            vec3 upG;
            psGasEnu(-camBody, eastG, northG, upG);
            vec3 rayLocalG = vec3(dot(rayBody, eastG), dot(rayBody, northG), dot(rayBody, upG));
            colorOut = psGasSky(rayBody, rayLocalG, eyeAltitudeM, p2, p4, seed);
            return;
        }
        colorOut = psSky(rayBody, sunDirBody, eyeAltitudeM, hasAtmosphere, hazeColor, ozoneTau, sunHalfAngleDeg, cloudCoverage);
        // 轨道视角：盘边外那圈薄蓝（只在有大气时加）。放在云之前：云是盘面上的东西，
        // 不该盖住盘外那圈大气；这一项只对"没打到球"的射线有值。
        if (hasAtmosphere > 0.5)
        {
            colorOut += psOrbitLimbGlow(rayBody, camBody, radius, sunDirBody, hazeColor);
        }
        // 大气内（h < 60 km）的天空射线也积分云：否则降落最后一段天上没有一片云（BUG-0167）。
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
        // 球在身后（或眼睛在球内）：按"没命中"处理，画天空而不是黑。
        if (debugMode > 0.5 && debugMode < 1.5) { colorOut = vec3(0.0); return; }
        // 气巨 / 冰巨：天空是**完全不透明的云墙**，不是 psSky 的灰蓝天。
        // 必须在 psApplySkyCloudDecks 之前 return：那套球壳云是给岩质天体用的，
        // 它的云量与气巨配方无关（气巨外观的 `cloudCoverage` 是 0，套上去等于没云）。
        if (kind > 0.5)
        {
            if (eyeAltitudeM > PS_GAS_DECK_TOP_M)
            {
                // 太空：盘外是**真空 + 贴着剪影的一圈散射光**，不是"完全不透明的云墙"。
                // 底为 0 而不是 `psSky`：气巨在这个高度上没有"天空"可画，
                // 圆面网格之外才是星空层，这一层只需贡献那圈光。
                // `PS_LIMB_GLOW_SHELL / SOFTNESS / GAIN` 是按**本项目视距**标定的可视厚度
                // （见 `psOrbitLimbGlow` 的注释），对气巨同样按可视厚度成立，不是物理标高。
                colorOut = psOrbitLimbGlow(rayBody, camBody, radius, sunDirBody, hazeColor);
                return;
            }
            vec3 eastG;
            vec3 northG;
            vec3 upG;
            psGasEnu(-camBody, eastG, northG, upG);
            vec3 rayLocalG = vec3(dot(rayBody, eastG), dot(rayBody, northG), dot(rayBody, upG));
            colorOut = psGasSky(rayBody, rayLocalG, eyeAltitudeM, p2, p4, seed);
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
    // 命中点的**球面法线** = 球心 → 命中点（Stage，米），再翻到天体轴。
    //
    // 这里必须减 `centerStage`：只把 `hitStage` 转轴得到的是"眼睛 → 命中点"的方向
    // （视线），不是法线（BUG-0120）。两者在 3R 视距下差到 19°，于是所有 mu 相关项
    // （水面菲涅尔 / 临边大气 / 气巨临边昏暗）都算错，高度场也被采在偏 19° 的方向上。
    //
    // 精度：`hitStage` 与 `centerStage` 同为"相对眼睛"的大数，相减会丢有效位，
    // 误差 ≈ eyeDistance × 2⁻²⁴ / radius（比例上等于"一个 float32 ulp 覆盖几个像素"）。
    // GPU 路径只在足迹 ≥ 64 m 时启用，此时行星在窗里至多几百像素，误差 < 1 像素。
    vec3 toSurfaceStage = hitStage - centerStage;
    vec3 hitDirection = normalize(vec3(
        dot(toSurfaceStage, toBodyX), dot(toSurfaceStage, toBodyY), dot(toSurfaceStage, toBodyZ)));
    vec3 viewDirBody = normalize(vec3(dot(-rayStage, toBodyX), dot(-rayStage, toBodyY), dot(-rayStage, toBodyZ)));
    // 眼睛位置 `camBody` 与云种子 `cloudSeed` 已在求交前算好（天空射线也要用，见上方）。


    // ─── 28：真实反照率采样原样输出（P2-B4 标定）──────────────────────────────
    // 判据：整窗是"地球的陆地色"，且与 debug 0 的差别只应来自光照 / 雾 / 云。
    // 全黑 = `AlbedoImage` 没连上或贴图没换上；8 条灰带 = 换上的是占位图。
    if (debugMode > 27.5 && debugMode < 28.5)
    {
        colorOut = clamp(probeAlbedoColor, 0.0, 1.0);
        return;
    }

    if (debugMode > 7.5 && debugMode < 8.5)
    {
        // 8 = 命中距离灰度：R = t/eyeDistance（≈1 = 球面正中）。
        float ratio = clamp(tHit / max(eyeDistanceM, 1.0), 0.0, 1.0);
        colorOut = vec3(ratio);
        return;
    }

    // ─── 气巨 / 冰巨 ────────────────────────────────────────────────────
    //
    // 两套口径，按**眼在云顶之上还是之下**分（BUG-0278，2026-12-06）：
    //
    // | 眼高 | 看得见什么 | 走哪支 |
    // | --- | --- | --- |
    // | `h > PS_GAS_DECK_TOP_M`（太空 / 高空） | 云**顶**：纬向条带 + 极区 + 涡旋 + 临边大气 | `psGas` + Lambert + `psApplyLimbHaze` |
    // | 否则（贴进云里） | 云层**下方**的液面 + 云墙 | `psGasSea`（2026-11-23 用户口径） |
    //
    // 为什么必须分：`psGasSea` / `psGasSky` 都过 `psGasApplyDescent(h)`，而
    // `white = clamp((h − 22 270)/(85 000 − 22 270))` —— 太空里 `h ≈ 3.6×10⁸ m`
    // 顶到 1，盘面被 100% 混成云白 `(0.84,0.86,0.90)`，与种子 / 带频 / 涡旋全部无关。
    // 判据用 `PS_GAS_DECK_TOP_M` 而不是另造一个数字：它就是"云顶"的定义，
    // 两套口径的切换点与"云顶高度"在物理上必须是同一个量。
    if (kind > 0.5)
    {
        if (eyeAltitudeM > PS_GAS_DECK_TOP_M)
        {
            // 色板语义天然对齐：`PlanetAppearance` 给气巨的 palette 0..3 就是
            // 暗带 / 中间调 / 亮带 / 涡旋（`PlanetPreset.GAS_GIANT`），`psGas` 正是按这个顺序取。
            vec3 bands = psGas(
                hitDirection, seed, bandFrequency, bandTurbulence, stormStrength, 1.0, p0, p1, p2, p3);
            // 昼夜：气巨没有地形、云顶近似球面 ⇒ 直接按方向点积。
            // `smoothstep(-0.06, 0.22, ·)` 而不是 `max(dot, 0)`：云顶有散射，
            // 硬截断会把球画成"一半黑"（终结线应该是一条有宽度的带）。
            float sunDot = dot(hitDirection, sunDirBody);
            float lambert = smoothstep(-0.06, 0.22, sunDot);
            // 夜面不是纯黑：云顶被行星环 / 卫星 / 高层雾照着的残余亮度，取 0.14。
            bands *= 0.14 + 0.86 * lambert;
            // 盘内临边大气：与岩质天体同一个函数、同一个 `mu` 口径（`psLimbHaze` 按掠射厚度）。
            // 气巨的 `hasAtmosphere` 恒为 true，所以这条恒生效。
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
        colorOut = psGasSea(rayLocalG, tHit, eyeAltitudeM, p0, p1, p2, p4, seed);
        return;
    }

    // ─── 岩质 / 冰质 ─────────────────────────────────────────────────────
    vec3 normal;
    float height;
    if (demRealElevation > 0.5)
    {
        // 真实高程：DEM 米 + 26 km 细节（护栏后），海平面就是 DEM 的零高程。
        float demMeters = psDemMeters(probeDemColor);
        float detailMeters = psTaperDetailToDem(
            demMeters,
            psDemDetailM(hitDirection, footprintM, metersPerUnit, seed));
        height = psClampHeight(demMeters + detailMeters, amplitudeM);
        normal = psDemNormalAt(
            hitDirection,
            radius,
            footprintM,
            metersPerUnit,
            seed,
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
            seed,
            ridgeSeed,
            landformCraterLarge,
            landformCraterSmall,
            landformCanyon,
            landformVolcano,
            landformDune);
        height = psClampHeight(
            psHeightM(hitDirection, footprintM, metersPerUnit, seaLevelM, amplitudeM, seed, ridgeSeed)
                + psLfMeters(hitDirection, footprintM, radius, amplitudeM, seed,
                    landformCraterLarge, landformCraterSmall, landformCanyon, landformVolcano, landformDune),
            amplitudeM);
    }
    float heightRatio = height / max(amplitudeM, 1e-6);
    // 起伏层只进着色法线（T8，与 Lite 版同一条修法）：3–20 px 尺度的亮面 / 暗面。
    normal = psApplyRelief(normal, hitDirection, radius, footprintM, seed);

    if (debugMode > 28.5 && debugMode < 29.5)
    {
        // 29 = 地貌偏移体检（P2-B5b）：0.5 = 无地貌，亮 = 抬升（坑缘 / 火山锥），暗 = 挖低（碗 / 谷）。
        // 判据：整窗恒 0.5 ⇒ 地貌要么没写进端口、要么公式提前返回；有起伏 = 这一段真的在算。
        float landformUnit = psLfUnit(
            hitDirection,
            footprintM,
            radius,
            seed,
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
        // 1 = 高度灰度：0.5 = 海平面，白 = 最高，黑 = 最低。
        colorOut = vec3(clamp(heightRatio * 0.5 + 0.5, 0.0, 1.0));
        return;
    }

    vec3 biome = psBiome(heightRatio, seaLevel01, p0, p1, p2, p3, p4);
    float rockiness = 0.0;
    vec3 albedo;
    if (demRealElevation > 0.5)
    {
        // DEM 途径的陆地底色取自真实反照率贴图（`AlbedoImage` × 细节倍率），
        // 不再按 `heightRatio` 查 5 段色板：撒哈拉 +334.9 m 的 heightRatio 只有 +0.018，
        // 查表必落"低地绿"（BUG-0154 §10.6.6，修改报告 2026-11-23）。
        //
        // 不叠 `psLandAlbedo` 的坡度岩石项：贴图里已经有岩石色，再乘一次等于同一处被压暗两次；
        // 明暗仍来自 `psShadeTerrain`（法线 / 太阳 / 临边大气都没动），所以这一支只换"底色来源"。
        albedo = clamp(probeAlbedoColor, 0.0, 1.0) * psLandDetail(hitDirection, radius, footprintM, seed);
    }
    else
    {
        albedo = psLandAlbedo(
            biome, normal, hitDirection, heightRatio, p4, radius, footprintM, seed, rockiness);
    }
    vec3 shaded = psShadeTerrain(albedo, normal, sunDirBody, hasAtmosphere);

    // 临边大气：视线越掠射空气层越厚。无大气天体不做这一项（月面边缘不该有雾）。
    float mu = clamp(dot(hitDirection, viewDirBody), 0.0, 1.0);
    float limbHaze = (hasAtmosphere > 0.5) ? psLimbHaze(mu) : 0.0;

    if (debugMode > 8.5 && debugMode < 9.5)
    {
        // 9 = 陆地细节体检：R = 细节倍率（−0.72 → 0，+0.28 → 0.56）、G = 坡度岩石、B = 临边大气。
        // 全黑 = 三项都没生效（参数没进来 / 被夹死），是"改了代码但画面没变"的第一道判据。
        float detail = psLandDetail(hitDirection, radius, footprintM, seed);
        colorOut = clamp(vec3(detail - 0.72, rockiness, limbHaze), vec3(0.0), vec3(1.0));
        return;
    }

    // 水面：高度比低于海平面 → 水下地形之上的一层水（波浪法线 + 深度吸收 + 近岸泡沫）。
    float seaRatio = seaLevel01 * 2.0 - 1.0;
    if (heightRatio < seaRatio)
    {
        // 水深用**米**算：`height` 是相对海平面的米数（负 = 水下），见 `psHeightM`。
        // 早先按"占全振幅的比例"归一化，9 km/px 下整片大陆架都停在 0.2–0.4，
        // 于是海面一半是橙色泥地（见 PS_WATER_ABSORPTION_M 的注释）。
        float depthM = max(-height, 0.0);
        float waterFrac = 1.0 - exp(-depthM / PS_WATER_ABSORPTION_M);
        // 近岸泡沫：`PS_FOAM_DEPTH_M` 以内的一条带，再用**带限噪声**打碎（波长 ≈ 4 足迹，
        // 与波浪同一个带限理由：更细的噪声在远视距下只会闪）。
        float shore = 1.0 - smoothstep(0.0, PS_FOAM_DEPTH_M, depthM);
        float foamNoise = psValueNoise(
            hitDirection * (radius / max(footprintM * 4.0, 1.0)),
            psXor64(seed, psU64(0x5BD1E995u)));
        float foam = shore * smoothstep(0.35, 0.75, foamNoise);
        vec3 water = psShadeWater(
            hitDirection, normal, viewDirBody, sunDirBody, waterFrac, foam, 1.0, footprintM, radius, seed);
        // 水底：底质反照率往湿沙拉（色板是给陆地配的），法线与细节仍来自地形，
        // 所以浅滩有明暗起伏，不是一块纯色。
        vec3 seabedAlbedo = mix(albedo, PS_SEABED_ALBEDO, 0.65);
        vec3 seabed = psShadeTerrain(seabedAlbedo, normal, sunDirBody, hasAtmosphere);
        // 海面同样要被云盖住：早先云只写在陆地分支里，于是"整片海无云" ⇒ 从外太空看
        // 云层与地面没有任何耦合（用户 2026-11-18「云层/地面没有层次感」）。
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

    // 云：多层球壳叠在地表之上（见 `psApplyCloudDecks` 的注释）。
    shaded = psApplyCloudDecks(
        shaded, camBody, rayBody, hitDirection, radius, footprintM, cloudCoverage, sunDirBody, hazeColor, cloudSeed,
        cloudDeck, cloudDeckEdge.xy);

    colorOut = psApplyLimbHaze(shaded, limbHaze, hitDirection, sunDirBody, hazeColor);
}

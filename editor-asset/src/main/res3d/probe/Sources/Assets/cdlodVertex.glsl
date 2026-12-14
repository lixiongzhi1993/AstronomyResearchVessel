// ─── v3 单一树 CDLOD 双阶段着色器（Custom Function 源文件）───────────────────
//
// 用途：把**共享 9×9 平面网格**的每个顶点投影到该节点覆盖的球面片，做高度位移
// 与 morph，并在**同一个 Custom Function** 里用 `#ifdef HAS_MODIFIER_POSITION` 开两条
// 阶段分支：顶点分支算几何位移 + 坡面法线，片元分支算有限差分微法线 + 光照。
// 这是 v3「一棵树 + morph」几何连续（C1）的唯一来源（`seamless-landing-v3-continuous-cdlod.md` §3.3）。
//
// ## 为什么是双阶段（ADR-0034）
//
// 「一份材质只能一个 Custom Function」（KB 06 §4.0.8 第 3 条）曾经挡住片元微法线：
// 坡面法线只能顶点差分、插值，4.8 m quad 内法线线性插值 = 96.4% 平坦块状观感。
// ADR-0034 裁决用**一个** Custom Function 双输出：顶点分支输出 `offset`（位移）+
// `normalOut`（坡面法线）+ `color`（节点局部坐标回传），片元分支读回这些、算微法线 +
// 光照、输出 `litColor`。函数体用 `#ifdef HAS_MODIFIER_POSITION` 隔离，两个分支会分别被
// inline 进 `materialVertex`（有 `#define HAS_MODIFIER_POSITION`）与 `material`（没有）。
//
// ## 坐标系与精度（必须与 Kotlin 侧 `CdlodVertexProject` / `CdlodSharedGrid` 一致）
//
// * 输入 `position` 是 object 空间共享网格坐标：`(i/8 − 0.5, 0, j/8 − 0.5)`，
//   顶点 (i,j) 行优先（i=列 0..8，j=行 0..8）。`position.x*8 + 4` 精确还原整数 i
//   （i/8 是 2 的幂次方的倒数，Float32 精确表示），奇偶判定用整数位运算，不受浮点误差影响。
// * `u0/v0/step` 是**绝对面内坐标**（u,v ∈ [−1,1]）：顶点面内坐标 `u = u0 + i*step`。
// * 高度场是**球面方向 dir 的纯函数**（C2）：同一方向同一高度，与块地址 / 级别无关。
// * 所有实例共用天底接触点。共享平面保持原尺寸，只有最终几何按显示比例缩放；
//   GeometryModifier 在场景根坐标系叠加位移，必须减掉未缩放的平面位置。
//
// ## 法线空间（重要，写错这里微法线与光照就转歪）
//
// 顶点先用 skyToStage 把坡面法线转到场景根坐标系。mx_geometrymodifier 的
// inverse(getWorldToRootMatrix()) 只处理平台根变换，不代做 cdlodRoot 的天体姿态旋转。
// 片元用 ND_normal_vector3 space="world" 读回旋转后的法线。
// 而 `sunDir` / `cameraBody` / `localBody` / 绝对格号都是**天体固定系**，所以片元分支
// 先用 `stageToSky`（= skyToStage 的共轭，Stage→天体固定系）把 world normal 转回天体固定系，
// 再与其余天体固定系量做点积 / 采样。`cdRotateByQuat` 与 Kotlin `FlightQuat.rotate` 逐位同构。
//
// ## 微法线的绝对格号（跨节点连续 + 32 位精度，ADR-0034 §2）
//
// 高频细节噪声不能用 `dir × 频率`（band 12–14 的 fract 在 Float32 下崩坏）。片元用
// 「CPU 整数格号 + 格内小数 + 片元块内偏移」还原绝对 2 m 格坐标（复用 T3 已验证的
// `TerrainChunkDetailFrame`）：
//
//     片元格坐标 = ivec3(fineBase) + ivec3(floor(fineFraction + localBody / 2m))
//
// 整数部分 ivec3 加法精确，小数部分在 [−几十, +几十] 小量级里算，相邻节点还原同一格号，
// 微法线逐像素连续，无接缝。
//
// ## 平台限制（照抄 `terrainChunk.glsl`，改这段代码不能违反）
// * 不能用 `uniform`：外部数据走节点 Input 端口（Kotlin `setParameter` / 节点图连线）；
// * 不能用 `half`、`samplerCube`。频带噪声只用 32 位；地貌定位保留原种子混洗，
//   用一个采样循环避免四份内联（BUG-0343 §10–11；新图真机编译仍待测）。
//
// ## 参数顺序
// 必须与 `CdlodVertexScene.usda` 里 `CustomFunction` 的端口顺序严格一致
// （KB 06 §4.0.4 第 2 条：顺序错了不报错，只读错量）。

// ─── 32 位哈希 + 值噪声（逐字同 `vertexNoise18.glsl` / `terrainChunk.glsl` 的 tcHashU32）──
uint cdHashU32(ivec3 cell, uint seed)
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

// 取低 24 位：float32 尾数正好 24 位，除法不引入额外量化（CPU/GPU 位对位，见 v3 §3.3）。
float cdHash01(ivec3 cell, uint seed)
{
    return float(cdHashU32(cell, seed) & 0xFFFFFFu) / 16777216.0;
}

float cdSmooth(float t) { return t * t * t * (t * (t * 6.0 - 15.0) + 10.0); }

float cdCellNoise(ivec3 cell, vec3 f, uint seed)
{
    vec3 s = vec3(cdSmooth(f.x), cdSmooth(f.y), cdSmooth(f.z));
    float c000 = cdHash01(cell + ivec3(0, 0, 0), seed);
    float c100 = cdHash01(cell + ivec3(1, 0, 0), seed);
    float c010 = cdHash01(cell + ivec3(0, 1, 0), seed);
    float c110 = cdHash01(cell + ivec3(1, 1, 0), seed);
    float c001 = cdHash01(cell + ivec3(0, 0, 1), seed);
    float c101 = cdHash01(cell + ivec3(1, 0, 1), seed);
    float c011 = cdHash01(cell + ivec3(0, 1, 1), seed);
    float c111 = cdHash01(cell + ivec3(1, 1, 1), seed);
    float x00 = mix(c000, c100, s.x);
    float x10 = mix(c010, c110, s.x);
    float x01 = mix(c001, c101, s.x);
    float x11 = mix(c011, c111, s.x);
    return mix(mix(x00, x10, s.y), mix(x01, x11, s.y), s.z);
}

// 单段频带 3 octave fBm（字面量 3，让编译器确定展开次数，冷编时间才是真实成本）。
float cdFbm3(vec3 dir, float freq, uint seed)
{
    float sum = 0.0;
    float amp = 0.5;
    float f = freq;
    for (int i = 0; i < 3; i++)
    {
        vec3 q = dir * f;
        ivec3 cell = ivec3(floor(q));
        sum += amp * cdCellNoise(cell, fract(q), seed + uint(i));
        f *= 2.0;
        amp *= 0.5;
    }
    return sum;
}

// ─── R2 高度：几何段 12 段（2,800 km → 1.8 m，36 octave，含山脊 band 2/3）─────
//
// R2 频带分解（2026-12-12 全顶点算修正）：几何段（BANDS 0..11）**全部**在本顶点着色器里算，
// 高频（BANDS 12..14）走片元微法线（本文件片元分支）。本函数就是几何段 12 段，
// 与 `SurfaceTerrain.BANDS[0..11]` / `TcHashU32.VERTEX_BANDS` 逐项一致。
//
// ## 归一化（与 CPU `TcHashU32` 位对位，v3 §3.3 碰撞同源硬约束）
const float CD_FBM3_MEAN = 0.43717607;
const float CD_FBM3_SIGMA = 0.11469925;
const float CD_RIDGED3_MEAN = 0.43616120;
const float CD_RIDGED3_SIGMA = 0.15880185;

// 基准海平面（米，相对几何段高程场零点）：`0.55 × sqrt(Σ A²)`（15 段振幅表推导，
// Float32 字面量与 `SurfaceTerrain.seaLevelMeters` 一致）。渲染 `h = cdHeight(dir) − CD_SEA_LEVEL_M`。
const float CD_SEA_LEVEL_M = 2177.648;

// 由 24 位天体种子 + 频带下标派生该频带的 32 位种子（与 `TcHashU32.bandSeed32` 逐位一致）。
uint cdBandSeed(uint bodySeed, uint bandIndex)
{
    uint h = bodySeed ^ (bandIndex * 0x9E3779B1u);
    h ^= h >> 16;
    h *= 0x85EBCA6Bu;
    h ^= h >> 13;
    return h;
}

float cdSignedFbm3(vec3 dir, float freq, uint seed)
{
    return (cdFbm3(dir, freq, seed) - CD_FBM3_MEAN) / CD_FBM3_SIGMA;
}

// 单段频带 3 octave 脊状噪声（与 `TcHashU32.ridged3` / `ValueNoise3.ridged` 同公式）。
float cdRidged3(vec3 dir, float freq, uint seed)
{
    float sum = 0.0;
    float amp = 0.5;
    float f = freq;
    for (int i = 0; i < 3; i++)
    {
        vec3 q = dir * f;
        ivec3 cell = ivec3(floor(q));
        float n = cdCellNoise(cell, fract(q), seed + uint(i));
        float ridge = 1.0 - abs(2.0 * n - 1.0);
        sum += amp * ridge * ridge;
        f *= 2.0;
        amp *= 0.5;
    }
    return sum;
}

float cdSignedRidged3(vec3 dir, float freq, uint seed)
{
    return (cdRidged3(dir, freq, seed) - CD_RIDGED3_MEAN) / CD_RIDGED3_SIGMA;
}

// ─── 频带预算（maxBand 裁剪，OVGrid「距离决定 octave」）────────────────────
//
// 距离连续频带上限：cdMaxBand(dist) 把「顶点到相机的球面距离」映射成该算到的最高频带下标。
// 旧实现按节点 level 离散（相邻 level 的 maxBand 差 1，共享边界上高度悬崖）；新实现按
// **逐顶点距离**连续决定：相邻节点共享边顶点的 dist 逐位一致 → maxBand 一致 → 高度一致（C2）。
//
// nyquist = dist × 0.1：节点选择 leaf 边界 dist ≈ levelSize × 2.5（LOD_DIST_SCALE=5 的 0.5 系数），
// 顶点间距 = levelSize / 8，奈奎斯特 = levelSize / 4 = dist / 10。波长阈值与
// TcHashU32.VERTEX_BANDS 逐项一致（CdlodVertexShaderParityTest 锁）。
const float PS_PI = 3.141592653589793;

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

float cdMaxBand(float dist)
{
    float nyquist = dist * 0.1;
    float mb = 0.0;
    if (nyquist <= 900000.0) mb = 1.0;  // band 1: 900 km
    if (nyquist <= 360000.0) mb = 2.0;  // band 2: 360 km
    if (nyquist <= 95000.0)  mb = 3.0;  // band 3: 95 km
    if (nyquist <= 26000.0)  mb = 4.0;  // band 4: 26 km
    if (nyquist <= 6000.0)   mb = 5.0;  // band 5: 6 km
    if (nyquist <= 1400.0)   mb = 6.0;  // band 6: 1.4 km
    if (nyquist <= 340.0)    mb = 7.0;  // band 7: 340 m
    if (nyquist <= 85.0)     mb = 8.0;  // band 8: 85 m
    if (nyquist <= 21.0)     mb = 9.0;  // band 9: 21 m
    if (nyquist <= 5.5)      mb = 10.0; // band 10: 5.5 m
    if (nyquist <= 1.8)      mb = 11.0; // band 11: 1.8 m
    return mb;
}

// 距奈奎斯特界线最后一倍距离内平滑加入新频带；临界两侧的贡献都从零开始。
float cdWeight(float wavelength, float dist)
{
    return 1.0 - smoothstep(0.5 * wavelength, wavelength, dist * 0.1);
}

// EarthSkin：先还原四个原始灰度字节再插值，不能插值 sRGB 解码后的线性光。
float cdDemByte(ivec2 pixel, ivec2 size)
{
    pixel.x = (pixel.x + size.x) % size.x;
    // EarthDemTexture 上传前翻过行。texelFetch 绕过图节点的 UV 变换，须显式还原行号。
    pixel.y = size.y - 1 - clamp(pixel.y, 0, size.y - 1);
    float linear = texelFetch(materialParams_DemElevationImage_file, pixel, 0).r;
    float encoded = linear <= 0.0031308 ? linear * 12.92 : 1.055 * pow(linear, 1.0 / 2.4) - 0.055;
    return round(encoded * 255.0);
}

// 等距柱状图，北极在第 0 行；经度环绕、纬度夹紧。atan(y, xz) 避免极点 asin 精度损失。
float cdDemMeters(vec3 dir)
{
    float horizontal = length(dir.xz);
    float lon = horizontal > 0.0 ? atan(dir.x, dir.z) : 0.0;
    vec2 uv = vec2(0.5 + lon / (2.0 * PS_PI), 0.5 - atan(dir.y, horizontal) / PS_PI);
    ivec2 size = textureSize(materialParams_DemElevationImage_file, 0);
    vec2 p = uv * vec2(size) - 0.5;
    ivec2 cell = ivec2(floor(p));
    vec2 f = fract(p);
    float north = mix(cdDemByte(cell, size), cdDemByte(cell + ivec2(1, 0), size), f.x);
    float south = mix(cdDemByte(cell + ivec2(0, 1), size), cdDemByte(cell + ivec2(1), size), f.x);
    return -11500.0 + (21000.0 / 255.0) * mix(north, south, f.y);
}

// 与 TerrainHeightField / ElevationDemTerrainRelief 同源。先在 3σ 内归一化，再按本天体振幅换米。
float cdHeight(vec3 dir, uint bodySeed, float dist, vec3 relief, float peakM)
{
    float maxBand = cdMaxBand(dist);
    float h = 0.0;
    if (maxBand >= 0.0)  h += 3000.0 * cdSignedFbm3(dir, 2.2753572, cdBandSeed(bodySeed, 0u));
    if (maxBand >= 1.0)  h += 1600.0 * cdSignedFbm3(dir, 7.0788889, cdBandSeed(bodySeed, 1u)) * cdWeight(900000.0, dist);
    if (maxBand >= 2.0)  h += 1600.0 * cdSignedRidged3(dir, 17.697222, cdBandSeed(bodySeed, 2u)) * cdWeight(360000.0, dist);
    if (maxBand >= 3.0)  h += 1100.0 * cdSignedRidged3(dir, 67.063156, cdBandSeed(bodySeed, 3u)) * cdWeight(95000.0, dist);
    // 30 km 足迹下 0..3 段全在，4 段部分保留，其余全退；1 m 足迹仅最后一段部分保留。
    float coarse = h;
    if (maxBand >= 4.0) {
        float band4 = 550.0 * cdSignedFbm3(dir, 245.03847, cdBandSeed(bodySeed, 4u)) * cdWeight(26000.0, dist);
        h += band4;
        coarse += band4 * smoothstep(0.6, 2.4, 26000.0 / 30000.0);
    }
    if (maxBand >= 5.0)  h += 200.0 * cdSignedFbm3(dir, 1061.8334, cdBandSeed(bodySeed, 5u)) * cdWeight(6000.0, dist);
    if (maxBand >= 6.0)  h += 60.0 * cdSignedFbm3(dir, 4550.71, cdBandSeed(bodySeed, 6u)) * cdWeight(1400.0, dist);
    if (maxBand >= 7.0)  h += 20.0 * cdSignedFbm3(dir, 18738.24, cdBandSeed(bodySeed, 7u)) * cdWeight(340.0, dist);
    if (maxBand >= 8.0)  h += 5.5 * cdSignedFbm3(dir, 74952.94, cdBandSeed(bodySeed, 8u)) * cdWeight(85.0, dist);
    if (maxBand >= 9.0)  h += 1.4 * cdSignedFbm3(dir, 303380.95, cdBandSeed(bodySeed, 9u)) * cdWeight(21.0, dist);
    if (maxBand >= 10.0) h += 0.35 * cdSignedFbm3(dir, 1158363.64, cdBandSeed(bodySeed, 10u)) * cdWeight(5.5, dist);
    if (maxBand >= 11.0) h += 0.060 * cdSignedFbm3(dir, 3539444.44, cdBandSeed(bodySeed, 11u)) * cdWeight(1.8, dist) * smoothstep(0.6, 2.4, 1.8);
    float fine = clamp(h - CD_SEA_LEVEL_M, -peakM, peakM);
    float procedural = fine * (relief.x / peakM);
    if (relief.z <= 0.0) return procedural;
    float dem = cdDemMeters(dir);
    float detail = fine - clamp(coarse - CD_SEA_LEVEL_M, -peakM, peakM);
    float tapered = detail * abs(dem) / max(abs(dem) + abs(detail), 1e-6);
    return mix(procedural, clamp(dem + tapered, -11500.0, 11500.0), relief.z);
}

// ─── R2-D 高度分层反照率（P2 状态色，非观感定稿）────────────────────────────
vec3 cdBiomeElevation(float h, float hasWater)
{
    vec3 deepWater = vec3(0.05, 0.12, 0.30);
    vec3 shallow   = vec3(0.10, 0.35, 0.55);
    vec3 beach     = vec3(0.72, 0.68, 0.52);
    vec3 lowland   = vec3(0.28, 0.52, 0.26);
    vec3 mountain  = vec3(0.42, 0.38, 0.34);
    vec3 snow      = vec3(0.95, 0.96, 0.98);

    vec3 dryDeep   = vec3(0.025, 0.008, 0.004);
    vec3 dryLow    = vec3(0.107, 0.023, 0.008);
    vec3 drySand   = vec3(0.303, 0.066, 0.019);
    vec3 dryRock   = vec3(0.513, 0.176, 0.070);
    vec3 dryHigh   = vec3(0.761, 0.580, 0.439);
    vec3 dryCrest  = vec3(0.90, 0.86, 0.82);

    vec3 c;
    if (hasWater < 0.5)
    {
        c = dryDeep;
        c = mix(c, dryLow,   smoothstep(-1500.0, -400.0, h));
        c = mix(c, drySand,  smoothstep(-400.0, -100.0, h));
        c = mix(c, dryRock,  smoothstep(-100.0, 300.0, h));
        c = mix(c, dryHigh,  smoothstep(300.0, 1200.0, h));
        c = mix(c, dryCrest, smoothstep(1200.0, 2200.0, h));
    }
    else
    {
        c = deepWater;
        c = mix(c, shallow,  smoothstep(-1500.0, -400.0, h));
        c = mix(c, beach,    smoothstep(-400.0, -100.0, h));
        c = mix(c, lowland,  smoothstep(-100.0, 300.0, h));
        c = mix(c, mountain, smoothstep(300.0, 1200.0, h));
        c = mix(c, snow,     smoothstep(1200.0, 2200.0, h));
    }
    return c;
}

// ─── R2-D 光照：对齐 T3（terrainChunk.glsl 的 tcAmbientAt / tcShipLampAt）────
const float CD_AMBIENT_WITH_ATMOSPHERE = 0.30;
const float CD_AMBIENT_AIRLESS = 0.22;
const float CD_AMBIENT_NIGHT_WITH_ATMOSPHERE = 0.10;
const float CD_AMBIENT_NIGHT_AIRLESS = 0.03;
const float CD_AMBIENT_SUN_LOW = -0.22;
const float CD_AMBIENT_SUN_FULL = 0.22;
const float CD_DIFFUSE = 0.70;
const float CD_SHIP_LAMP_FALLOFF_M = 600.0;
const float CD_SHIP_LAMP_FACING_FLOOR = 0.25;

// 环境光占比：满昼 0.30/0.22，夜面 0.10/0.03，中间按 sunUp 平滑过渡。
float cdAmbientAt(float sunUp, float hasAtmosphere)
{
    float dayAmbient = (hasAtmosphere > 0.5) ? CD_AMBIENT_WITH_ATMOSPHERE : CD_AMBIENT_AIRLESS;
    float nightAmbient = (hasAtmosphere > 0.5) ? CD_AMBIENT_NIGHT_WITH_ATMOSPHERE : CD_AMBIENT_NIGHT_AIRLESS;
    float t = clamp((sunUp - CD_AMBIENT_SUN_LOW) / (CD_AMBIENT_SUN_FULL - CD_AMBIENT_SUN_LOW), 0.0, 1.0);
    float smoothT = t * t * (3.0 - 2.0 * t);
    return mix(nightAmbient, dayAmbient, smoothT);
}

// 载具照明灯照度：灯心 = 相机（天体坐标系，米），照度加到 lightFactor 上（0…gain）。
float cdShipLampAt(vec3 fragPos, vec3 n, vec3 lampPos, float gain)
{
    if (gain <= 0.0001) return 0.0;
    vec3 toLamp = lampPos - fragPos;
    float dist = length(toLamp);
    if (dist <= 0.001) return gain;
    float ratio = dist / CD_SHIP_LAMP_FALLOFF_M;
    float fall = 1.0 / (1.0 + ratio * ratio);
    float facing = clamp(dot(n, toLamp / dist), 0.0, 1.0);
    facing = CD_SHIP_LAMP_FACING_FLOOR + (1.0 - CD_SHIP_LAMP_FACING_FLOOR) * facing;
    return gain * fall * facing;
}

// ─── 立方球面六面映射：面内 (u,v) ∈ [−1,1] → 单位方向 ────────────────────────
vec3 cdFaceDirection(float face, float u, float v)
{
    vec3 raw;
    if (face < 0.5)      raw = vec3(1.0, v, -u);
    else if (face < 1.5) raw = vec3(-1.0, v, u);
    else if (face < 2.5) raw = vec3(u, 1.0, -v);
    else if (face < 3.5) raw = vec3(u, -1.0, v);
    else if (face < 4.5) raw = vec3(u, v, 1.0);
    else                 raw = vec3(-u, v, -1.0);
    return normalize(raw);
}

// ─── 片元微法线：绝对格号细节噪声 + 有限差分坡度（ADR-0034）─────────────────
//
// 细节格宽 2 m，与 T3 `terrainChunk.glsl` 的 `TC_DETAIL_CELL_FINE_M` / Kotlin
// `TerrainChunkDetailFrame.FINE_CELL_M` 同值（有单测锁）。微法线的采样步长 / 强度
// 与 T3 `TC_DETAIL_BUMP_*` 同口径：步长 0.6 格（1.2 m）、强度 0.55。
const float CD_DETAIL_CELL_FINE_M = 2.0;
const float CD_DETAIL_BUMP_STEP_CELLS = 0.6;
const float CD_DETAIL_BUMP_STRENGTH = 0.55;

// 微法线随相机距离淡出：远处高频落进亚像素，不退掉会闪（噪点）。贴地 5 m 内满强度。
const float CD_MICRO_FADE_START_M = 5.0;
const float CD_MICRO_FADE_END_M = 50.0;

// 绝对格号细节噪声：`ivec3(fineBase) + ivec3(floor(fineFraction + localCells))`。
// 与 T3 `tcDetailAt` 同构；整数部分 ivec3 加法精确，小数部分在小量级算（跨节点连续）。
float cdDetailAt(vec3 fineBase, vec3 fineFraction, vec3 localCells, uint seed)
{
    vec3 q = fineFraction + localCells;
    ivec3 cell = ivec3(fineBase) + ivec3(floor(q));
    return cdCellNoise(cell, fract(q), seed);
}

// 微法线：在坡面法线 n 的切平面里沿两个方向各取一个噪声样本求有限差分坡度，
// 把 n 按坡度倾斜。这是「顶点之间的微起伏」，不改真实几何（碰撞与轮廓仍由网格决定）。
//
// @param n 坡面法线（天体固定系，单位）
// @param fineBase / fineFraction CPU 传的绝对 2 m 格号（节点球面中心）
// @param localBody 片元相对节点球面中心的天体坐标（米）
// @param seed 细节噪声种子（由 bodySeed 派生，全星一致）
// @param strengthFade 强度淡出（0..1；远处淡出）
// @return 叠加微法线后的单位法线
vec3 cdPerturbNormal(vec3 n, vec3 fineBase, vec3 fineFraction, vec3 localBody, uint seed, float strengthFade)
{
    vec3 helper = (abs(n.y) < 0.9) ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
    vec3 tangent = normalize(cross(n, helper));
    vec3 bitangent = cross(n, tangent);
    vec3 cellPos = localBody / CD_DETAIL_CELL_FINE_M;
    float h0 = cdDetailAt(fineBase, fineFraction, cellPos, seed);
    float h1 = cdDetailAt(fineBase, fineFraction, cellPos + tangent * CD_DETAIL_BUMP_STEP_CELLS, seed);
    float h2 = cdDetailAt(fineBase, fineFraction, cellPos + bitangent * CD_DETAIL_BUMP_STEP_CELLS, seed);
    vec3 gradient = ((h1 - h0) * tangent + (h2 - h0) * bitangent) / CD_DETAIL_BUMP_STEP_CELLS;
    return normalize(n - gradient * CD_DETAIL_BUMP_STRENGTH * strengthFade);
}

// ─── 四元数旋转（与 Kotlin `FlightQuat.rotate` 逐位同构：`q * v * q⁻¹`）────────
//
// 片元把 Stage 空间 world normal 转回天体固定系：`q = stageToSky`（Stage→天体固定系）。
// 分量顺序 (x, y, z, w) 与 `FlightQuat` / SDK `Quat` 一致。
vec3 cdRotateByQuat(vec3 v, vec4 q)
{
    vec3 t = 2.0 * cross(q.xyz, v);
    return v + q.w * t + cross(q.xyz, t);
}

/**
 * v3 单一树 CDLOD 双阶段函数。
 *
 * ## 阶段分工
 * * 顶点分支（`#ifdef HAS_MODIFIER_POSITION`）：几何位移 + 坡面法线 + 局部坐标回传。
 * * 片元分支（`#else`）：读回坡面法线（转回天体固定系）+ 微法线 + 光照，输出 litColor。
 *
 * @param position object 空间共享网格坐标（连线 ND_position_vector3 object）
 * @param faceIndex 立方球面编号 0..5（instancecustomdata index 0）
 * @param u0/v0 块左下角绝对面内 u/v（instancecustomdata index 1/2）
 * @param step 每格面内步长（instancecustomdata index 3）
 * @param lodStart/lodEnd morph 开始/结束距离（instancecustomdata index 4/5）
 * @param maxBand 频带上限（instancecustomdata index 6，**已废弃**：顶点分支改用逐顶点距离
 *   `cdMaxBand(dist)` 连续决定频带，此形参仅保留占位以维持 USDA 端口顺序）
 * @param cameraBody 相机天体坐标系位置（材质参数 vec3）
 * @param radiusM 天体半径（材质参数 float）
 * @param sunDir 主星方向天体固定系单位向量（材质参数 vec3）
 * @param bodySeed 24 位折叠天体种子（材质参数 float）
 * @param hasWater 有无液态水海洋（材质参数 float 0/1）
 * @param hasAtmosphere 有无大气（材质参数 float 0/1）
 * @param lampGain 载具照明灯增益（材质参数 float）
 * @param worldNormal world 空间法线（连线 ND_normal_vector3 world；片元读顶点写出的坡面法线）
 * @param vertexColor 顶点写出的颜色回传（连线 ND_geomcolor_color4；= vec4(localBody, h)）
 * @param stageToSkyX/Y/Z/W Stage→天体固定系四元数（材质参数 float×4）
 * @param fineBaseX/Y/Z 绝对 2 m 格号整数部分（instancecustomdata index 7/8/9）
 * @param fineFractionX/Y/Z 绝对 2 m 格号小数部分（instancecustomdata index 10/11/12）
 * @param offset 输出：场景根坐标系位移（米，连 modelPositionOffset）
 * @param normalOut 输出：场景根坐标系坡面法线（连 GeometryModifier.normal）
 * @param color 输出：顶点局部坐标回传 vec4(localBody, h)（连 GeometryModifier.color）
 * @param litColor 输出：片元光照颜色（连 UnlitSurface.inputs:color）
 */
void cdlodVertex(
    vec3 position,
    float faceIndex,
    float u0,
    float v0,
    float step,
    float lodStart,
    float lodEnd,
    float maxBand,
    vec3 cameraBody,
    float radiusM,
    vec3 sunDir,
    float bodySeed,
    float hasWater,
    float hasAtmosphere,
    float lampGain,
    vec3 worldNormal,
    vec4 vertexColor,
    float stageToSkyX,
    float stageToSkyY,
    float stageToSkyZ,
    float stageToSkyW,
    float fineBaseX,
    float fineBaseY,
    float fineBaseZ,
    float fineFractionX,
    float fineFractionY,
    float fineFractionZ,
    vec3 relief,
    vec3 frameData,
    vec3 demBinding,
    vec3 seedWords,
    float seedLow,
    vec3 craterLarge,
    vec3 craterSmall,
    vec3 canyon,
    vec3 volcano,
    vec3 dune,
    out vec3 offset,
    out vec3 normalOut,
    out vec4 color,
    out vec3 litColor)
{
#ifdef HAS_MODIFIER_POSITION
    // ── 顶点分支：几何位移 + 坡面法线 + 局部坐标回传 ─────────────────────────
    // 1. 反推整数格坐标（i/8 是 2 的幂次方倒数，Float32 精确；round 吸收末位误差）
    int i = int(round(position.x * 8.0 + 4.0));
    int j = int(round(position.z * 8.0 + 4.0));

    // 2. 绝对面内坐标（相邻块边界顶点位对位一致，见文件头）
    float u = u0 + float(i) * step;
    float v = v0 + float(j) * step;

    // 3. 细级球面位置（h 已是海平面相对高程：cdHeight 减 CD_SEA_LEVEL_M）。
    //    dist 先算（球面位置 dir×radiusM，不含地形高度，BUG-0382），频带上限由「顶点到相机
    //    距离」连续决定（cdMaxBand），替代旧的 per-instance maxBand 离散裁剪。
    vec3 dir = cdFaceDirection(faceIndex, u, v);
    float dist = distance(cameraBody, dir * radiusM);
    float morphK = smoothstep(lodStart, lodEnd, dist);
    vec3 evenDir = cdFaceDirection(faceIndex, u0 + float(i - (i & 1)) * step, v0 + float(j - (j & 1)) * step);
    vec3 dirU = cdFaceDirection(faceIndex, u + step, v);
    vec3 dirV = cdFaceDirection(faceIndex, u, v + step);
    uvec2 terrainSeed = uvec2((uint(seedWords.x) << 16u) | uint(seedWords.y),
                              (uint(seedWords.z) << 16u) | uint(seedLow));
    // 一份求值循环，避免把整棵地貌噪声树内联四次。偶点按自己的距离取频带。
    vec4 heights = vec4(0.0);
    int sampleCount = morphK > 0.0 && ((i | j) & 1) != 0 ? 4 : 3;
    // 先取几何需要的细点和偶点，再决定是否需要坡度。海面法线固定为径向，
    // 不必为最终会丢弃的 U/V 邻点再跑两遍高度与地貌。跨岸仍以混合后的海床高度判断。
    for (int passIndex = 0; passIndex < sampleCount; ++passIndex) {
        int sampleIndex = sampleCount == 4 && passIndex > 0 ? (passIndex == 1 ? 3 : passIndex - 1) : passIndex;
        if (sampleIndex == 1 && hasWater > 0.5) {
            if (sampleCount == 3) heights.w = heights.x;
            if (mix(heights.x, heights.w, morphK) < 0.0) break;
        }
        vec3 d = sampleIndex == 0 ? dir : (sampleIndex == 1 ? dirU : (sampleIndex == 2 ? dirV : evenDir));
        float distanceM = sampleIndex == 3 ? distance(cameraBody, evenDir * radiusM) : dist;
        float base = cdHeight(d, uint(bodySeed), distanceM, relief, frameData.x);
        float forms = psLfMeters(d, max(1.0, distanceM * 0.05), radiusM, relief.x, terrainSeed,
                                 craterLarge, craterSmall, canyon, volcano, dune);
        heights[sampleIndex] = clamp(base + forms, -relief.y, relief.y);
    }
    if (sampleCount == 3) heights.w = heights.x;
    // 海床高用于分色，水面才是飞控接触面。干天体负高程不能被削平。
    float h = mix(heights.x, heights.w, morphK);
    vec4 contact = hasWater > 0.5 ? max(heights, vec4(0.0)) : heights;
    vec3 n = dir;
    if (!(hasWater > 0.5 && h < 0.0)) {
        vec3 tangentU = (dirU - dir) * radiusM + dir * (contact.y - contact.x);
        vec3 tangentV = (dirV - dir) * radiusM + dir * (contact.z - contact.x);
        n = normalize(cross(tangentU, tangentV));
        if (dot(n, dir) < 0.0) n = -n;
    }

    // 5. 节点球面中心仅用于片元细节格，不参与几何定位。
    float cu = u0 + 4.0 * step;
    float cv = v0 + 4.0 * step;
    vec3 centerDir = cdFaceDirection(faceIndex, cu, cv);

    // 6. 相对节点中心的偏移 + 局部天体坐标（喂片元微法线/光照）。
    //    不能写 finalPos − centerPos：两个 6.4e6 量级大数相减，Float32 灾难性抵消，
    //    顶点位置误差可达 ~0.5 m，相邻节点边界出现裂缝（「破损缺块」的根因之一）。
    //    正确展开（数学等价、只避免抵消）：
    //      finalPos = mix(dir*(R+h), evenDir*(R+eh), k) = morphDir*R + mix(dir*h, evenDir*eh, k)
    //      localBody = finalPos − centerDir*R = (morphDir − centerDir)*R + mix(dir*h, evenDir*eh, k)
    //    方向差 (morphDir − centerDir) 是节点内小量（≤ ~1e-5 rad），×R 后几十米，位对位。
    vec3 displacement = mix(dir * contact.x, evenDir * contact.w, morphK);
    vec3 localBody = mix(dir - centerDir, evenDir - centerDir, morphK) * radiusM + displacement;
    // 所有实例以同一锚点为原点。用单位球弦长恢复径向分量，避免归一化舍入造成分米级竖缝。
    vec3 anchor = normalize(cameraBody);
    vec3 delta = dir - anchor;
    vec3 evenDelta = evenDir - anchor;
    delta -= anchor * (dot(delta, anchor) + 0.5 * dot(delta, delta));
    evenDelta -= anchor * (dot(evenDelta, anchor) + 0.5 * dot(evenDelta, evenDelta));
    vec3 relative = mix(delta, evenDelta, morphK) * radiusM + displacement - anchor * frameData.y;
    // 单位四元数的共轭：天体固定系 → 场景根。原网格位置也受父旋转，必须在旋转前扣除。
    vec4 skyToStage = vec4(-stageToSkyX, -stageToSkyY, -stageToSkyZ, stageToSkyW);
    offset = cdRotateByQuat(relative * frameData.z - position, skyToStage);

    // 7. 顶点输出：坡面法线 + 局部坐标回传（片元读回做微法线 + 光照）。
    normalOut = cdRotateByQuat(n, skyToStage);
    // 大块局部坐标超过半精度插值器量程，按块距离缩小后再传，近处保留米制。
    color = vec4(localBody / max(1.0, lodEnd / 32768.0), h);

    // 片元输出占位（matc 要求所有 out 参数在两个分支都被写）。
    litColor = vec3(0.0);
#else
    // ── 片元分支：读回坡面法线 + 微法线 + 光照 ───────────────────────────────
    // 1. 读回顶点写出的坡面法线（Stage 空间），转回天体固定系（见文件头「法线空间」）。
    vec4 stageToSky = vec4(stageToSkyX, stageToSkyY, stageToSkyZ, stageToSkyW);
    vec3 n = normalize(cdRotateByQuat(normalize(worldNormal), stageToSky));

    // 2. 拆局部坐标 + 高度（顶点写在 GeometryModifier.color 里，GeomColor 读回插值）。
    vec3 localBody = vertexColor.rgb * max(1.0, lodEnd / 32768.0);
    float h = vertexColor.a;

    // 3. 重建节点中心方向 + 片元径向方向（sunUp 用径向 dir，与坡度无关，同顶点口径）。
    float cu = u0 + 4.0 * step;
    float cv = v0 + 4.0 * step;
    vec3 centerDir = cdFaceDirection(faceIndex, cu, cv);
    vec3 dir = normalize(centerDir + localBody / radiusM);
    // cameraBody 是按离地高度构造的选级相机，光照距离要恢复真实锚点高。
    vec3 finePos = (centerDir - normalize(cameraBody)) * radiusM + localBody;
    vec3 lampPosition = cameraBody - normalize(cameraBody) * (radiusM - frameData.y);

    // 4. 微法线（有限差分，距相机近才启用；远处高频落进亚像素会闪）。
    vec3 fineBase = vec3(fineBaseX, fineBaseY, fineBaseZ);
    vec3 fineFraction = vec3(fineFractionX, fineFractionY, fineFractionZ);
    float distCam = distance(lampPosition, finePos);
    float microFade = 1.0 - smoothstep(CD_MICRO_FADE_START_M, CD_MICRO_FADE_END_M, distCam);
    if (microFade > 0.001) {
        // 细节种子 = 第 13 个频带种子（band 12 的种子派生，全星一致、跨节点连续）。
        n = cdPerturbNormal(n, fineBase, fineFraction, localBody, cdBandSeed(uint(bodySeed), 12u), microFade);
    }

    // 5. 光照（与顶点现公式同形，但 ndl 用扰动后的微法线 —— 96.4% 平坦消除的关键）。
    vec3 albedo = cdBiomeElevation(h, hasWater);
    float ndl = max(dot(n, sunDir), 0.0);
    float sunUp = dot(dir, sunDir);
    float ambient = cdAmbientAt(sunUp, hasAtmosphere);
    float shipLamp = cdShipLampAt(finePos, n, lampPosition, lampGain);
    litColor = albedo * (ambient + CD_DIFFUSE * ndl + shipLamp);

    // 顶点输出占位（matc 要求所有 out 参数在两个分支都被写）。
    offset = vec3(0.0);
    normalOut = vec3(0.0);
    color = vec4(0.0);
#endif
}

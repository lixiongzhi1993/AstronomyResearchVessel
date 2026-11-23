// ─── GPU 地表探针着色器（Custom Function 源文件）────────────────────────────
//
// 来源：本项目自写。思路是公开的数值方法（高度场安全步进求交 / 四点差分求法线 /
// Schlick 菲涅尔），**没有**拷贝任何第三方实现；参考工程只用于确认"这样一种画面
// 可以靠单像素光线步进做出来"这件事本身。
//
// 用途：只回答两个问题，不追求最终画质：
//   1. 平台的 Custom Function 节点能不能编译并运行**带循环**的 GLSL（光线步进必须有循环）；
//   2. 在舷窗那点像素数上，每像素步进 N 步的代价是多少（用 `steps` 参数扫出成本曲线）。
//
// ## 平台限制（照抄官方文档，改这段代码时不能违反）
// * 不能用 `uniform`：所有外部数据走节点 Input 端口（本项目由 Kotlin `setParameter` 喂）；
// * 不能用 `half`；
// * 不能 `samplerCube`，`sampler2D` 可以（本探针暂不采样贴图）。
//
// ## 局部坐标系约定（**必须与 Kotlin 侧一致**）
// * 原点 = 天体的**标准球面下点**（即正下方地表的平均球面处，高度 0 = 海平面）；
// * +Y 向上（天顶），XZ 为水平切平面，单位米；
// * 观察者 eye 位于 `(0, eyeAltitudeM, 0)`；
// * 四边形的本地坐标 `fragPos` 由 Geometry Position 节点给出（单位米，同一坐标系）。
//   本文件假设四边形是一个"窗户"，其顶点坐标已经是米制的本地坐标。
//
// ## 与最终实现的关系
// 探针里的地形**不是** `com.spacetraveler.celestial.terrain.SurfaceTerrain` 的高度场，
// 只是一个形状相近的 3 频带 fBm（哈希是本文件内的 `tpHash`）。等通道与成本验证通过后，
// 才做"GLSL 高度场 = CPU 碰撞高度场"的同源移植（含 64 位哈希按 uvec2 重写 + JVM 对拍）。
// 在那之前，探针出图**不能**用来判断"地形对不对"，只能判断"通道通不通、快不快"。

// ─── 哈希：值噪声用 ─────────────────────────────────────────────────────────
// 探针只要求确定性、不追求与 CPU 一致；用整数 PCG 变体，避免 sin 哈希的浮点抖动。
uint tpHashU(uint x)
{
    x = x * 747796405u + 2891336453u;
    x = ((x >> ((x >> 28u) + 4u)) ^ x) * 277803737u;
    return (x >> 22u) ^ x;
}

// 三个整数坐标 → [0,1)。晶格点哈希。
float tpHash3(ivec3 c)
{
    uint h = tpHashU(uint(c.x));
    h = tpHashU(h ^ uint(c.y) * 0x9E3779B1u);
    h = tpHashU(h ^ uint(c.z) * 0x85EBCA77u);
    return float(h) * (1.0 / 4294967296.0);
}

// smootherstep：与 CPU 侧 `ValueNoise3.smooth` 同形，减少晶格感。
float tpSmooth(float t) { return t * t * t * (t * (t * 6.0 - 15.0) + 10.0); }

// 三维值噪声，[0,1)。
float tpValueNoise(vec3 p)
{
    vec3 f = floor(p);
    ivec3 c = ivec3(f);
    vec3 s = vec3(tpSmooth(p.x - f.x), tpSmooth(p.y - f.y), tpSmooth(p.z - f.z));

    float c000 = tpHash3(c + ivec3(0, 0, 0));
    float c100 = tpHash3(c + ivec3(1, 0, 0));
    float c010 = tpHash3(c + ivec3(0, 1, 0));
    float c110 = tpHash3(c + ivec3(1, 1, 0));
    float c001 = tpHash3(c + ivec3(0, 0, 1));
    float c101 = tpHash3(c + ivec3(1, 0, 1));
    float c011 = tpHash3(c + ivec3(0, 1, 1));
    float c111 = tpHash3(c + ivec3(1, 1, 1));

    float x00 = mix(c000, c100, s.x);
    float x10 = mix(c010, c110, s.x);
    float x01 = mix(c001, c101, s.x);
    float x11 = mix(c011, c111, s.x);
    return mix(mix(x00, x10, s.y), mix(x01, x11, s.y), s.z);
}

// ─── 地形高度 ───────────────────────────────────────────────────────────────
// 3 个频带的 fBm，波长按米给（与 CPU 侧 `TerrainBand.wavelengthMeters` 同一口径：
// `k = 地球半径 / 波长`，这里用探针的 `planetRadiusM`，只影响"几公里一个山头"的量级）。
// 返回值是相对海平面的米数。
float tpTerrainBase(vec2 xz, float radiusM, float seedOffset)
{
    float h = 0.0;

    // 每一档 = 一个波长 + 一个振幅；三档足够看出"大陆 / 丘陵 / 坡面"的层次。
    // 波长以**米**为单位，采样坐标 = 切平面米数 / 波长，所以一格噪声 = 一个波长。
    // 波长按天体半径等比缩放：探针的 9 km 是按地球半径标定的比例（9000 / 6 371 000）。
    float wavelength = radiusM * (9000.0 / 6371000.0);
    float bandAmplitude = 420.0;
    for (int band = 0; band < 3; band++)
    {
        vec3 p = vec3(xz.x, 0.0, xz.y) / wavelength + vec3(seedOffset, 0.0, seedOffset);
        h += bandAmplitude * (tpValueNoise(p) * 2.0 - 1.0);
        wavelength *= 0.28;
        bandAmplitude *= 0.42;
    }
    return h;
}

// 曲率项：把切平面"压弯"成球面。远处地面下沉 r²/(2R)，这是能把地平线放对的关键；
// 少了它，8000 m 外会看到一条本该沉到地平线以下的地面。
float tpCurvatureDrop(vec2 xz, float radiusM)
{
    float r2 = dot(xz, xz);
    return -(r2 / (2.0 * radiusM));
}

// 地表高度（米，相对标准球面），已含曲率。
float tpGroundHeight(vec2 xz, float radiusM, float seedOffset)
{
    return tpTerrainBase(xz, radiusM, seedOffset) + tpCurvatureDrop(xz, radiusM);
}

// 把 3D 本地坐标翻成"高度场坐标"。前进方向是 -Z，所以取 (x, -z)，让 +z 就是"前方"。
vec2 tpGroundXZ(vec3 p) { return vec2(p.x, -p.z); }

// ─── 求交 ───────────────────────────────────────────────────────────────────
// 返回沿射线的命中距离；`t < 0` 表示没打到地面（射线飞向天空）。
// 安全步进：每一步前进 `0.45 * 离地高度`，不会穿模，也不需要预先知道地形斜率上界。
float tpMarch(vec3 origin, vec3 dir, float radiusM, float seedOffset, float maxSteps, out int usedSteps)
{
    // 从 0.5 m 起算：eye 可能在离地几米处，从 0 开始会在脚下立刻命中。
    float t = 0.5;
    usedSteps = 0;
    for (int i = 0; i < 256; i++)
    {
        if (float(i) >= maxSteps) break;
        usedSteps = i;
        vec3 p = origin + dir * t;
        // 抬得比 eye 还高 20 km 仍没东西 → 一定是天空（避免朝上时白跑满 256 步）。
        if (p.y > origin.y + 20000.0) return -1.0;
        float gap = p.y - tpGroundHeight(tpGroundXZ(p), radiusM, seedOffset);
        if (gap < 0.02 * t) return t;
        // 安全步进：步长正比于离地高度，既不会穿模，也不需要地形斜率上界。
        t += max(0.45 * gap, 0.02 * t);
        if (t > 40000.0) return -1.0;
    }
    return -1.0;
}

// 四点差分法线。步长随距离放大（远处一个像素覆盖几十米，再细也没意义）。
vec3 tpNormal(vec2 xz, float radiusM, float seedOffset, float distanceM)
{
    float e = max(0.05, distanceM * 0.0015);
    float hx = tpGroundHeight(xz + vec2(e, 0.0), radiusM, seedOffset)
             - tpGroundHeight(xz - vec2(e, 0.0), radiusM, seedOffset);
    float hz = tpGroundHeight(xz + vec2(0.0, e), radiusM, seedOffset)
             - tpGroundHeight(xz - vec2(0.0, e), radiusM, seedOffset);
    return normalize(vec3(-hx, 2.0 * e, -hz));
}

// ─── 着色 ───────────────────────────────────────────────────────────────────
// 按高度与坡度给岩石 / 沙滩 / 植被三色，再走 Lambert + 天空环境光。
vec3 tpShadeGround(vec3 p, vec3 n, vec3 sunDir)
{
    float slope = n.y;
    float height = p.y;

    vec3 rock = vec3(0.20, 0.18, 0.16);
    vec3 sand = vec3(0.55, 0.47, 0.33);
    vec3 grass = vec3(0.16, 0.22, 0.10);

    // 高度越低越像沙滩，越陡越像岩石，其余是植被。
    // 注意 smoothstep 的两端必须从小到大，反向会落进"未定义行为"，所以低处用 1-x 表达。
    float sandW = (1.0 - smoothstep(0.0, 6.0, height)) * smoothstep(0.55, 0.85, slope);
    float rockW = 1.0 - smoothstep(0.42, 0.72, slope);
    vec3 albedo = mix(mix(grass, sand, sandW), rock, rockW);

    float sunUp = max(sunDir.y, 0.08);
    vec3 sunColor = vec3(1.0, 0.93, 0.82) * (2.6 * sunUp);
    vec3 skyColor = mix(vec3(0.42, 0.50, 0.62), vec3(0.16, 0.26, 0.42), 0.5 + 0.5 * n.y);

    float lambert = max(dot(n, sunDir), 0.0);
    return albedo * (sunColor * lambert + skyColor * 0.85);
}

// 水面：菲涅尔反光 + 太阳高光 + 深浅吸收。探针不做波浪（要波浪得等真实法线方案定）。
vec3 tpShadeWater(vec3 p, vec3 dir, vec3 sunDir)
{
    vec3 n = vec3(0.0, 1.0, 0.0);
    vec3 viewDir = -dir;
    float cosTheta = max(dot(n, viewDir), 0.0);
    float fresnel = 0.02 + 0.98 * pow(1.0 - cosTheta, 5.0);

    vec3 skyReflect = mix(vec3(0.55, 0.62, 0.72), vec3(0.20, 0.32, 0.52), 0.6);
    vec3 deepWater = vec3(0.02, 0.09, 0.13);

    vec3 h = normalize(sunDir + viewDir);
    vec3 spec = vec3(1.0, 0.95, 0.85) * pow(max(dot(n, h), 0.0), 180.0) * 3.0;

    return mix(deepWater, skyReflect, fresnel) + spec;
}

// ─── 主函数（Custom Function 节点调用的入口）────────────────────────────────
//
// 返回值必须是 void；Input 参数在前，Output 参数在后，顺序与类型必须与节点端口一致。
//
// ## 坐标系（**必须与 Kotlin 探针一致，改一处就要改另一处**）
// * 四边形网格是单位四边形（顶点 ±0.5，z = 0），由实体缩放到窗面尺寸；
//   所以 `fragPos` 恒在 [-0.5, 0.5]²，乘以 `quadWidthM` / `quadHeightM` 才是米；
// * 地面坐标系以**正下方地表的标准球面点**为原点，+Y 天顶；
//   眼睛在 `(0, eyeAltitudeM, 0)`，窗面在 `z = -quadDistanceM` 的平面上、正对眼睛；
// * 因此视线方向 = `normalize(片元米制位置 − 眼睛)`，前进方向是 **-Z**，
//   地面高度场取 `xz = (p.x, -p.z)`（把"向前的 -Z"翻成"向前的 +Z"，好读）。
//
// @param fragPos       片元在四边形本地坐标（单位四边形：x,y ∈ [-0.5,0.5]，z = 0）
// @param quadWidthM    窗面宽度（米）
// @param quadHeightM   窗面高度（米）
// @param quadDistanceM 窗面到眼睛的距离（米）
// @param eyeAltitudeM  眼睛离地高度（米，相对标准球面）
// @param sunDirLocal   太阳方向单位向量（地面坐标系，指向太阳）
// @param radiusM       天体半径（米）
// @param seedOffset    地形种子偏移（探针用；最终版改成真实种子派生）
// @param maxSteps      光线步进上限（性能旋钮；扫 16/32/64/128 得到成本曲线）
// @param debugMode     0 = 正常上色，1 = 步数热力图（看哪里最贵）
// @param colorOut      输出线性颜色（未做色调映射）

// ─── 阶段 1：通道自检（只有一个输入端口，没有端口顺序歧义）──────────────────
// 把本地坐标直接编码成颜色。判据：
// * 看到**平滑的三向渐变** → Position 节点接进来了、端口类型对、GLSL 编过了；
// * 整块纯色 / 全黑 → 端口没接上（或类型不匹配），此时先别碰 terrainProbe。
//
// @param localPos 片元本地坐标（object 空间，米）
// @param colorOut 输出颜色，`p` 映射到 [0,1]
void probePosition(vec3 localPos, out vec3 colorOut)
{
    colorOut = clamp(localPos * 0.5 + vec3(0.5), vec3(0.0), vec3(1.0));
}

void terrainProbe(
    vec3 fragPos,
    float quadWidthM,
    float quadHeightM,
    float quadDistanceM,
    float eyeAltitudeM,
    vec3 sunDirLocal,
    float radiusM,
    float seedOffset,
    float maxSteps,
    float debugMode,
    out vec3 colorOut)
{
    vec3 eye = vec3(0.0, eyeAltitudeM, 0.0);
    // 单位四边形 → 米。窗口**中心与眼睛同高**、在正前方 quadDistanceM 处：
    // 少加这个 eyeAltitudeM，窗口会落在海平面上，相当于"从高处俯视一块贴在海面的板"，
    // 地平线位置会整体偏掉。
    vec3 fragLocalM = vec3(
        fragPos.x * quadWidthM,
        eyeAltitudeM + fragPos.y * quadHeightM,
        -quadDistanceM);
    vec3 dir = normalize(fragLocalM - eye);

    // 天空底色（探针用简单梯度；最终版换成 AtmosphericSky 的 Rayleigh/Mie 拟合）。
    float upness = clamp(dir.y, 0.0, 1.0);
    vec3 sky = mix(vec3(0.62, 0.70, 0.82), vec3(0.20, 0.38, 0.68), pow(upness, 0.6));
    float sunDisc = smoothstep(0.9985, 0.9995, dot(dir, sunDirLocal));
    sky += vec3(1.0, 0.95, 0.85) * sunDisc * 6.0;

    int usedSteps = 0;
    float t = tpMarch(eye, dir, radiusM, seedOffset, maxSteps, usedSteps);

    if (debugMode > 0.5)
    {
        // 热力图：没打到 = 黑，打到了按步数从蓝到黄。
        if (t < 0.0) { colorOut = vec3(0.0); return; }
        float f = clamp(float(usedSteps) / max(maxSteps, 1.0), 0.0, 1.0);
        colorOut = mix(vec3(0.05, 0.15, 0.9), vec3(1.0, 0.85, 0.15), f);
        return;
    }

    if (t < 0.0) { colorOut = sky; return; }

    vec3 hit = eye + dir * t;
    vec3 n = tpNormal(tpGroundXZ(hit), radiusM, seedOffset, t);

    // 海平面 0 m：命中点低于海平面就是水。探针用平面求交，不做水下折射。
    if (hit.y < 0.0)
    {
        // 地面在海底：找水面 y=0 的交点，从那里开始算水色。
        if (dir.y < 0.0)
        {
            float tWater = -eye.y / dir.y;
            vec3 waterHit = eye + dir * tWater;
            colorOut = tpShadeWater(waterHit, dir, sunDirLocal);
            return;
        }
        colorOut = tpShadeWater(hit, dir, sunDirLocal);
        return;
    }

    vec3 ground = tpShadeGround(hit, n, sunDirLocal);

    // 距离雾：把 8–20 km 外的地面压向天空色，避免地平线出现硬边。
    float fog = 1.0 - exp(-t * 0.00012);
    colorOut = mix(ground, sky, clamp(fog, 0.0, 1.0));
}

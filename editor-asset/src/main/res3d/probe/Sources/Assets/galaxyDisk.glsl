// ─── 星系底盘着色器（Custom Function 源文件）────────────────────────────────
//
// 来源：**本项目自写**。用到的都是公开的数值与着色方法（指数盘面亮度分布 /
// 对数螺线旋臂 / 值噪声 / 高斯核球 / 解析点扩散函数），没有拷贝任何第三方实现。
//
// ## 它替代了什么
//
// 原来盘面由 `GalaxyBake.impostor` 在 CPU 上烘成一张 32² 贴片（设备实测 1.3 s，
// 32² 是唯一能塞进 3 s 光斑窗口的档 —— KB C67）。32² 铺满整扇窗就是"一块糊掉的饼"。
// 现在盘面由本文件逐像素现算，分辨率等于窗面像素数，且**烘焙不再发生**。
//
// ## 平台限制（照抄 KB 06 §4.0.4，改这段代码时不能违反）
// * 不能用 `uniform`：所有外部数据走节点 Input 端口（Kotlin 侧 `setParameter` 喂）；
// * 不能用 `half`；不能用 `samplerCube`；
// * 每个端口都必须有值或连线，留空会让整份材质**静默退化成空壳**；
// * 端口声明顺序 = 本文件形参顺序（`inputs:Default_N` 依次对应）。
//
// ## 坐标系（必须与 Kotlin 侧一致）
//
// 四边形是单位四边形（object 空间顶点 ±0.5），由实体缩放到盘直径。
// 因此 `fragPos.xy ∈ [-0.5, 0.5]`，乘 2 得到**盘半径 = 1** 的归一化坐标。
//
// 盘面倾角**不烘在像素里**（那是贴片时代的做法），而是这里显式压扁：
// `disk.y /= axisRatio` 之后再算圆盘，于是画面上看到的是短轴/长轴 = axisRatio 的椭圆。
// 这样 `axisRatio` 与星点网格（`createGalaxyModelMeshModel` 的 `sinTilt`）共用同一个量，
// 星点才会落在盘内。
//
// 输出是**未做色调映射的线性颜色**，材质按加法混合叠加（与星点同一约定）。

const float GD_TAU = 6.28318530718;

// ─── 哈希：整数 PCG 变体（与 CPU 侧无关，只要求确定性）──────────────────────
uint gdHashU(uint x)
{
    x = x * 747796405u + 2891336453u;
    x = ((x >> ((x >> 28u) + 4u)) ^ x) * 277803737u;
    return (x >> 22u) ^ x;
}

// 二维晶格坐标 + 种子 → [0,1)
float gdHash2(vec2 c, float seedOffset)
{
    ivec2 i = ivec2(floor(c));
    uint h = gdHashU(uint(i.x) * 0x9E3779B1u + 0x85EBCA77u);
    h = gdHashU(h ^ uint(i.y) * 0xC2B2AE3Du);
    h = gdHashU(h ^ uint(int(seedOffset * 7919.0)));
    return float(h) * (1.0 / 4294967296.0);
}

float gdSmooth(float t) { return t * t * (3.0 - 2.0 * t); }

// 二维值噪声，[0,1)。用于盘面絮状起伏与尘埃团块。
float gdValueNoise(vec2 p, float seedOffset)
{
    vec2 f = floor(p);
    vec2 s = vec2(gdSmooth(p.x - f.x), gdSmooth(p.y - f.y));
    float c00 = gdHash2(f, seedOffset);
    float c10 = gdHash2(f + vec2(1.0, 0.0), seedOffset);
    float c01 = gdHash2(f + vec2(0.0, 1.0), seedOffset);
    float c11 = gdHash2(f + vec2(1.0, 1.0), seedOffset);
    return mix(mix(c00, c10, s.x), mix(c01, c11, s.x), s.y);
}

// 两档 fBm：盘面的"絮"与尘埃的"团"，只需要低频轮廓，不需要精细八度。
float gdFbm(vec2 p, float seedOffset)
{
    return 0.62 * gdValueNoise(p, seedOffset) + 0.38 * gdValueNoise(p * 2.37 + vec2(11.3, 7.9), seedOffset);
}

// ─── 主函数（Custom Function 节点调用的入口）────────────────────────────────
//
// 参数顺序 = `.usda` 里 `inputs:Default` … `inputs:Default_15` 的声明顺序。
//
// @param fragPos        片元在四边形本地坐标（单位四边形，x,y ∈ [-0.5,0.5]，z = 0）
// @param axisRatio      短轴 / 长轴（0.02–1）。与星点网格的 sinTilt 必须是同一个值
// @param diskScaleNorm  盘标长 / 盘半径（银河系量级 2.6 / 16 ≈ 0.163）
// @param bulgeNorm      核球有效半径 / 盘半径（≈ 0.06）
// @param barLengthNorm  棒半长 / 盘半径（≈ 0.31；0 = 无棒）
// @param barWidthNorm   棒半宽 / 盘半径（≈ 0.072）
// @param barAngleDeg    棒在盘面内的方位角（度）
// @param armCount       主旋臂条数（0 = 无旋臂，椭圆星系）
// @param armPitchDeg    旋臂螺距角（度，正数）
// @param armStartNorm   旋臂起始半径 / 盘半径（≈ 0.26）
// @param armWidthNorm   旋臂半宽 / 盘半径（≈ 0.084）
// @param armBoost       臂脊相对臂间的亮度增量（2.1 ≈ 5.5 倍）
// @param dustStrength   尘埃暗带强度（0 = 无暗带）
// @param seedOffset     种子偏移：换星系换盘面（同一 id 必须给同一个值）
// @param exposure       整体曝光倍率（逼近第 ③ 段从过曝降到正常）
// @param debugMode      0 = 正常；1 = 亮度灰度；2 = 只有星点；3 = 半径分档；4 = 纯品红（画没画）；
//                       5 = 本地坐标分档；6 = 纯绿（"包换新了没"的判据）
// @param colorOut       输出线性颜色（未做色调映射）
void galaxyDisk(
    vec3 fragPos,
    float axisRatio,
    float diskScaleNorm,
    float bulgeNorm,
    float barLengthNorm,
    float barWidthNorm,
    float barAngleDeg,
    float armCount,
    float armPitchDeg,
    float armStartNorm,
    float armWidthNorm,
    float armBoost,
    float dustStrength,
    float seedOffset,
    float exposure,
    float debugMode,
    float lensStrength,
    out vec3 colorOut)
{
    // 单位四边形 → 盘归一化坐标：1.0 = 盘半径。
    vec2 uv = fragPos.xy * 2.0;
    // Inverse of WarpLens.projectedScale. Ordinary and docked disks use zero.
    float denom = 1.0 + lensStrength * (1.0 - dot(uv, uv));
    if (denom <= 0.0) {
        colorOut = vec3(0.0);
        return;
    }
    uv *= inversesqrt(denom);

    // 压扁：y 除以轴比之后在"圆盘坐标"里算，画面上的椭圆短轴/长轴就是 axisRatio。
    // 下限 0.05：轴比趋 0（完全侧视）时除法会放大到无意义，交给 clamp 收住。
    float squash = clamp(axisRatio, 0.05, 1.0);
    vec2 disk = vec2(uv.x, uv.y / squash);

    float r = length(disk);
    float ang = atan(disk.y, disk.x);

    // ─── 盘面弥散光：指数盘 ────────────────────────────────────────────────
    // 截断项用 `1 - smoothstep(小, 大)`：smoothstep 的两端必须从小到大，
    // 反着写在 GLSL 里是未定义行为（探针踩过）。
    float edgeFade = 1.0 - smoothstep(0.86, 1.0, r);
    float diskLight = exp(-r / max(diskScaleNorm, 0.02)) * edgeFade;

    // ─── 核球：一个偏扁的高斯 ──────────────────────────────────────────────
    float bulgeArg = min(r / max(bulgeNorm, 0.015), 8.0);
    float bulge = exp(-bulgeArg * bulgeArg * 0.85) * edgeFade;

    // ─── 棒：盘面内旋转之后的一个长条高斯 ──────────────────────────────────
    float barAngle = radians(barAngleDeg);
    vec2 barFrame = vec2(
        disk.x * cos(barAngle) + disk.y * sin(barAngle),
        -disk.x * sin(barAngle) + disk.y * cos(barAngle));
    float barX = barFrame.x / max(barLengthNorm, 0.02);
    float barY = barFrame.y / max(barWidthNorm, 0.008);
    // 棒两端要收口，所以用 (x^2 + y^2) 的指数；1.6 是"端点不硬切"的软度。
    float bar = exp(-1.6 * (barX * barX + barY * barY)) * edgeFade;
    if (barLengthNorm <= 0.001) bar = 0.0;

    // ─── 旋臂：对数螺线 ────────────────────────────────────────────────────
    // 臂脊满足 `θ(R) = θ0 + ln(R/Rstart) / tan(pitch)`（公开的密度波旋臂表述）。
    // 这里不算绝对相位，只算"到最近一条臂脊的角距残差"，再按角宽做高斯。
    float m = max(armCount, 1.0);
    float pitch = max(radians(armPitchDeg), 0.05);
    float lnRatio = log(max(r, max(armStartNorm, 0.02)) / max(armStartNorm, 0.02));
    float ridge = lnRatio / tan(pitch);
    float residual = ang - ridge - seedOffset * GD_TAU;
    float nearest = floor(residual * m / GD_TAU + 0.5);
    float delta = residual - nearest * GD_TAU / m;

    // 角宽随半径收：同样的线宽 = 更大的角宽（内圈"更细"是物理事实，也是观感需要）。
    float sigma = max(armWidthNorm / max(r, 0.07), 0.30 / m);
    float arm = exp(-0.5 * (delta / sigma) * (delta / sigma));
    // 臂从臂根开始、到盘缘前淡出。
    float armGate = smoothstep(armStartNorm * 0.75, armStartNorm * 1.35, r)
                  * (1.0 - smoothstep(0.92, 1.0, r));
    if (armCount < 0.5) arm = 0.0;

    // ─── 尘埃：贴着臂脊内侧的暗带 ──────────────────────────────────────────
    // 偏移 0.55σ 让暗纹落在亮带**边上**而不是压在正中（压在正中会把亮带劈成黑线）。
    float dustSigma = sigma * 0.55;
    float dustDelta = delta + dustSigma * 0.9;
    float dust = exp(-0.5 * (dustDelta / dustSigma) * (dustDelta / dustSigma)) * armGate;
    // 团块：把连续暗带打散成"暗云 + 缝隙"。
    float clump = 0.45 + 0.85 * gdFbm(disk * 26.0, seedOffset + 3.0);
    float transmission = exp(-dust * clump * dustStrength * 1.35);

    // ─── 颜色 ──────────────────────────────────────────────────────────────
    // 色板自 CPI：核球偏黄（老星）、臂偏蓝（年轻星）、盘面居中。
    vec3 bulgeColor = vec3(1.00, 0.84, 0.58);
    vec3 diskColor = vec3(0.86, 0.74, 0.60);
    vec3 armColor = vec3(0.52, 0.70, 1.00);
    vec3 barColor = vec3(1.00, 0.82, 0.55);

    // 盘面絮状起伏：低频噪声乘在弥散光上，避免"数学完美的同心圆"。
    float mottle = 0.80 + 0.40 * gdFbm(disk * 3.1, seedOffset + 7.0);

    vec3 color = vec3(0.0);
    color += diskColor * diskLight * mottle;
    color += bulgeColor * bulge * 3.4;
    color += barColor * bar * 1.7;
    color += armColor * arm * armGate * armBoost * diskLight * 1.5;

    // 尘埃只吸光、不加光：整片颜色乘透射率。
    color *= transmission;

    // ─── 星点：与 CPU 点云同一族形状的解析 PSF ─────────────────────────────
    // 网格里每格一颗（`STAR_CELL` 单位 = 盘半径），9 邻域求和。
    // PSF 是解析的 `exp(-k·d²)` —— **不需要图集贴图**，这正是第 1 项决定的理由之一。
    const float starCell = 0.031;
    vec2 cellCoords = disk / starCell;
    vec2 baseCell = floor(cellCoords);
    vec3 starColor = vec3(0.0);
    for (int i = -1; i <= 1; i++)
    {
        for (int j = -1; j <= 1; j++)
        {
            vec2 cell = baseCell + vec2(float(i), float(j));
            float jx = gdHash2(cell, seedOffset + 1.0);
            float jy = gdHash2(cell + vec2(17.0, 3.0), seedOffset + 1.0);
            float flux = gdHash2(cell + vec2(5.0, 29.0), seedOffset + 1.0);
            float tint = gdHash2(cell + vec2(41.0, 11.0), seedOffset + 1.0);

            // 光度幂律：只有极少数很亮 —— 与 CPU 侧 `starBrightness` 的 1/4 次幂同族。
            float brightness = pow(flux, 9.0);
            vec2 starPos = cell + vec2(jx, jy);
            vec2 offset = cellCoords - starPos;
            float radiusInCells = length(offset);
            // 星点半径随亮度略增（亮星占地方），0.08–0.20 格。
            float radius = 0.08 + 0.12 * brightness;
            float psf = exp(-2.0 * (radiusInCells / radius) * (radiusInCells / radius));

            // 盘外不放星；盘缘淡出，避免"星星浮在盘外"。
            float inDisk = 1.0 - smoothstep(0.90, 1.0, length(starPos * starCell));
            float amount = brightness * psf * inDisk;
            // 色相：0 = 蓝白热星，1 = 偏黄。旋臂里的星偏蓝，臂外的偏黄。
            vec3 tintColor = mix(vec3(0.72, 0.84, 1.00), vec3(1.00, 0.90, 0.72), tint);
            starColor += tintColor * amount;
        }
    }
    color += starColor * 1.35;

    // ─── 调试档（用于取证归因，不参与产品画面）────────────────────────────
    if (debugMode > 9.5)
    {
        // 10 = 三轴绝对读数：R/G/B = fragPos.xyz + 0.5（直接夹到 [0,1]，不乘 2）。
        // 9 档乘 2 之后只要 |fragPos| > 0.25 就饱和，"偏移了多少"看不出来；
        // 这一档不放大，于是 **偏 0.425 这种量级会读成 0.075 的暗值**，能直接反解出偏移量。
        colorOut = vec3(
            clamp(fragPos.x + 0.5, 0.0, 1.0),
            clamp(fragPos.y + 0.5, 0.0, 1.0),
            clamp(fragPos.z + 0.5, 0.0, 1.0));
        return;
    }
    if (debugMode > 8.5)
    {
        // 9 = 连续坐标读数：R = fragPos.x×2+0.5、G = fragPos.y×2+0.5、B = 0.5。
        // 与 5 档（fract 分档）互补：这一档**没有周期歧义**，屏幕上任何一点都能直接反解
        // 出 `fragPos`，再用它算 `r`，就能判断"盘心到底在不在视野里"。
        colorOut = vec3(
            fragPos.x * 2.0 + 0.5,
            fragPos.y * 2.0 + 0.5,
            0.5);
        return;
    }
    if (debugMode > 7.5)
    {
        // 8 = 半径体检：R = r/2、G = squash（压扁后的轴比）、B = diskScaleNorm×4。
        // 正确参数应给出 R 从中心 0 渐亮、G ≈ 0.45、B ≈ 0.65。
        // 若 G 趋 0 ⇒ 轴比没写进着色器（r 会被放大 20 倍，整盘变黑）。
        colorOut = vec3(
            clamp(r * 0.5, 0.0, 1.0),
            clamp(squash, 0.0, 1.0),
            clamp(diskScaleNorm * 4.0, 0.0, 1.0));
        return;
    }
    if (debugMode > 6.5)
    {
        // 7 = 参数体检：R = diskScaleNorm×4、G = bulgeNorm×4、B = exposure/3。
        // 正确参数应给出 (0.65, 0.24, 0.33)；**全黑 = 参数根本没写进材质**。
        colorOut = vec3(
            diskScaleNorm * 4.0,
            bulgeNorm * 4.0,
            clamp(exposure / 3.0, 0.0, 1.0));
        return;
    }
    if (debugMode > 5.5)
    {
        // 6 = 纯绿。**包换新了没**的判据：设备上如果还是旧包，
        // 这一档不存在，debugMode=6 会落进 4 档出成品红。
        colorOut = vec3(0.0, 1.0, 0.0);
        return;
    }
    if (debugMode > 4.5)
    {
        // 5 = 本地坐标可视化：R = |x|、G = |y|、B = 0.5。
        // 单位四边形（object 空间 ±0.5）应从中心黑渐变到边缘 (1,1,·)；
        // 若整块偏黄说明 `fragPos` 根本不是 object 空间（是世界坐标），盘面半径就全错了。
        colorOut = vec3(fract(fragPos.x * 4.0), fract(fragPos.y * 4.0), 0.5);
        return;
    }
    if (debugMode > 3.5)
    {
        // 4 = 纯品红：画面里不可能自然出现的颜色，用来回答"这块四边形到底有没有画"。
        // （房间、星空、HUD 都没有品红；只数品红像素就能判定，不受合成器两类帧干扰。）
        colorOut = vec3(1.0, 0.0, 1.0);
        return;
    }
    if (debugMode > 2.5)
    {
        // 3 = 半径分档：每 0.1 盘半径一档，便于量"亮度随半径的分布"。
        float band = floor(r * 10.0) / 10.0;
        colorOut = vec3(0.15 + 0.85 * band) * edgeFade;
        return;
    }
    if (debugMode > 1.5)
    {
        // 2 = 只有星点：量"星点是否都在盘内"。
        colorOut = vec3(dot(starColor, vec3(0.299, 0.587, 0.114))) * vec3(3.0);
        return;
    }
    if (debugMode > 0.5)
    {
        // 1 = 亮度灰度：量椭圆压扁与径向亮度分布（色相不干扰阈值）。
        float luminance = dot(color, vec3(0.299, 0.587, 0.114));
        colorOut = vec3(luminance);
        return;
    }

    // Preserve the bulge hue and leave headroom for the additive point cloud.
    vec3 exposed = color * max(exposure, 0.0);
    float peak = max(exposed.r, max(exposed.g, exposed.b));
    colorOut = exposed / (1.0 + peak);
}

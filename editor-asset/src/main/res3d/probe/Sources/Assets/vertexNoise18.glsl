// ─── V3 探针：顶点阶段 18 octave（中 6 段频带）32 位哈希噪声 ──────────────
//
// 用途：R0 取证 V3（`seamless-landing-v3-continuous-cdlod.md` §7）——
// 量"中频顶点算"（16 万顶点 × 18 octave × 8 格点 = 144 次哈希/顶点）的
// **冷编译时间**与**运行时帧时**。真机判据：冷编 ≤ 2 s、帧时占预算 < 20%。
//
// ## 频带口径（与 `SurfaceTerrain.BANDS` 中 6 段 = 索引 6..11 逐项一致）
//
// | 波长(m) | 振幅 1σ(m) | octaves | 频率 = R/波长（R=6 371 000 m） |
// | --- | --- | --- | --- |
// | 1400 | 60.0 | 3 | 4550.7 |
// | 340  | 20.0 | 3 | 18738.2 |
// | 85   | 5.5  | 3 | 74952.9 |
// | 21   | 1.4  | 3 | 303381.0 |
// | 5.5  | 0.35 | 3 | 1158363.6 |
// | 1.8  | 0.060| 3 | 3539444.4 |
//
// 合计 6 段 × 3 octave = 18 octave。每 octave 三线性插值 8 格点哈希 ⇒ 144 次哈希/顶点。
//
// ## 为什么 32 位哈希（不能换成 64 位 `uvec2`）
//
// BUG-0343 实测：64 位 `umulExtended` 在 Adreno 上 ≥ 7 min 挂死；32 位 `tcHashU32`
// 同款（~12 条/次）是"编得过也跑得动"的唯一形态。这里逐字复用
// `terrainChunk.glsl` 的 `tcHashU32`（同一个混洗常数表）。
//
// ## 频率精度（不影响本探针结论，但要知道）
//
// 最高频 3 539 444.4 在 float32 里间距 ≈ 0.42，`dir * freq` 后 `floor` 会跳格，
// 噪声形态在高频段会失真。**V3 只量编译与帧时**（ALU 成本与坐标语义无关），
// 所以这不算缺陷；几何正确性由 R1 用"先转整数再乘"的手法另解（见
// `terrainChunk.glsl` §9 的禁止项与 `tcGrainAt` 的整数细分）。
//
// ## 参数顺序
//
// 必须与 `VertexNoise18Scene.usda` 里 `CustomFunction` 的端口顺序严格一致
// （KB 06 §4.0.4 第 2 条：顺序错了不报错，只读错量）。
// 本函数只有 1 个连线输入（position）+ 1 个输出（color4），无歧义。

// ─── 32 位哈希 + 值噪声（逐字同 `terrainChunk.glsl` 的 `tcHashU32`/`tcCellNoise`）──
uint vnHashU32(ivec3 cell, uint seed)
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
float vnHash01(ivec3 cell, uint seed)
{
    return float(vnHashU32(cell, seed) & 0xFFFFFFu) / 16777216.0;
}

float vnSmooth(float t) { return t * t * t * (t * (t * 6.0 - 15.0) + 10.0); }

// 三线性插值的值噪声（格点哈希 → smoothstep 混合 → 8 角插值）。
float vnCellNoise(ivec3 cell, vec3 f, uint seed)
{
    vec3 s = vec3(vnSmooth(f.x), vnSmooth(f.y), vnSmooth(f.z));

    float c000 = vnHash01(cell + ivec3(0, 0, 0), seed);
    float c100 = vnHash01(cell + ivec3(1, 0, 0), seed);
    float c010 = vnHash01(cell + ivec3(0, 1, 0), seed);
    float c110 = vnHash01(cell + ivec3(1, 1, 0), seed);
    float c001 = vnHash01(cell + ivec3(0, 0, 1), seed);
    float c101 = vnHash01(cell + ivec3(1, 0, 1), seed);
    float c011 = vnHash01(cell + ivec3(0, 1, 1), seed);
    float c111 = vnHash01(cell + ivec3(1, 1, 1), seed);

    float x00 = mix(c000, c100, s.x);
    float x10 = mix(c010, c110, s.x);
    float x01 = mix(c001, c101, s.x);
    float x11 = mix(c011, c111, s.x);
    return mix(mix(x00, x10, s.y), mix(x01, x11, s.y), s.z);
}

// 单段频带的 3 octave fBm。循环次数用**字面量 3**（不是参数）：让编译器能确定
// 展开次数，冷编译时间才等于"这段代码真实存在"的成本，而不是一次动态循环的跳转。
//
// @param dir 采样坐标（本探针用 object 空间顶点位置，见文件头"频率精度"）
// @param freq 基频（R/波长，见文件头频带表）
// @param seed 本段频带的种子（octave 下标叠加在 seed 上打散）
float vnFbm3(vec3 dir, float freq, uint seed)
{
    float sum = 0.0;
    float amp = 0.5;
    float f = freq;
    for (int i = 0; i < 3; i++)
    {
        vec3 q = dir * f;
        ivec3 cell = ivec3(floor(q));
        sum += amp * vnCellNoise(cell, fract(q), seed + uint(i));
        f *= 2.0;
        amp *= 0.5;
    }
    return sum;
}

/**
 * 顶点阶段 18 octave 中频高度。
 *
 * @param position object 空间顶点位置（米）。本探针直接用它当噪声坐标（不归一化、
 *        不做球面投影）：V3 只量编译与帧时，ALU 成本与坐标语义无关（见文件头）。
 * @param color 输出颜色（r=g=b=归一化高度，a=1）：只用于"顶点阶段在算"的可视化判据。
 */
void vertexNoise18(vec3 position, out vec4 color)
{
    // 中 6 段频带，每段 3 octave，共 18 octave。振幅与波长见文件头频带表。
    float height =
        60.0 * vnFbm3(position, 4550.71, 0x9E3779B1u) +
        20.0 * vnFbm3(position, 18738.24, 0x85EBCA77u) +
        5.5 * vnFbm3(position, 74952.94, 0xC2B2AE3Du) +
        1.4 * vnFbm3(position, 303380.95, 0x2C1B3C6Du) +
        0.35 * vnFbm3(position, 1158363.64, 0x297A2D39u) +
        0.060 * vnFbm3(position, 3539444.44, 0x1B873593u);

    // 3 octave fBm 输出约 [0, 0.875]，加权和上限 ≈ 76 m；÷80 归一化到约 [0,1]。
    float normalized = clamp(height / 80.0, 0.0, 1.0);
    color = vec4(normalized, normalized, normalized, 1.0);
}
